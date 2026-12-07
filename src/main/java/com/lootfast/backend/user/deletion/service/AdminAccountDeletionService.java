package com.lootfast.backend.user.deletion.service;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.config.DatabaseLockTimeout;
import com.lootfast.backend.user.admin.entity.AccountAudit;
import com.lootfast.backend.user.admin.repository.AccountAuditRepository;
import com.lootfast.backend.user.deletion.dto.AdminAccountDeletionResponses.Detail;
import com.lootfast.backend.user.deletion.dto.AdminAccountDeletionResponses.Item;
import com.lootfast.backend.user.deletion.dto.DeletionBlocker;
import com.lootfast.backend.user.deletion.entity.AccountDeletionRequest;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import com.lootfast.backend.user.deletion.repository.AccountDeletionRequestRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Admin duyệt hoặc từ chối yêu cầu xóa tài khoản. */
@Service
public class AdminAccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountDeletionService.class);

    private final AccountDeletionRequestRepository requests;
    private final UserRepository users;
    private final AccountDeletionBlockers blockers;
    private final AccountAnonymizer anonymizer;
    private final AccountAuditRepository audits;
    private final AccountDeletionMailer mailer;
    private final DatabaseLockTimeout locks;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public AdminAccountDeletionService(
            AccountDeletionRequestRepository requests,
            UserRepository users,
            AccountDeletionBlockers blockers,
            AccountAnonymizer anonymizer,
            AccountAuditRepository audits,
            AccountDeletionMailer mailer,
            DatabaseLockTimeout locks,
            JdbcTemplate jdbc,
            Clock clock
    ) {
        this.requests = requests;
        this.users = users;
        this.blockers = blockers;
        this.anonymizer = anonymizer;
        this.audits = audits;
        this.mailer = mailer;
        this.locks = locks;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true, timeout = 10)
    public PagedResponse<Item> list(String subject, AccountDeletionStatus status, int page, int size) {
        admin(subject);
        if (page < 0 || size < 1 || size > 50) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Invalid pagination; size must be 1 to 50");
        }
        Instant now = now();
        var pageable = PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "requestedAt").and(Sort.by(Sort.Direction.DESC, "id")));
        return PagedResponse.from(requests.search(status, pageable)
                .map(request -> Item.from(request, blockersOf(request, now))));
    }

    @Transactional(readOnly = true)
    public Detail get(String subject, UUID id) {
        admin(subject);
        AccountDeletionRequest request = requests.findByPublicId(id).orElseThrow(this::notFound);
        return Detail.from(request, blockersOf(request, now()));
    }

    /**
     * Một transaction: khóa user + cửa hàng, kiểm tra lại blockers, ẩn danh hóa, đóng yêu cầu, ghi
     * audit và xếp mail. Lỗi ở bất kỳ bước nào thì không có gì bị thay đổi.
     */
    @Transactional(timeout = 30)
    public Detail approve(String subject, UUID id) {
        User admin = admin(subject);
        AccountDeletionRequest request = lockPending(id);
        User user = request.getUser();
        // Khóa cửa hàng để không có đơn mới đặt vào giữa lúc kiểm tra blockers và ẩn danh hóa.
        jdbc.queryForList("select id from merchant_profiles where user_id = ? for update", Long.class, user.getId());

        Instant now = now();
        List<DeletionBlocker> open = blockers.find(user.getId(), now);
        if (!open.isEmpty()) {
            throw new ApiException(ErrorCode.DELETION_BLOCKED, "Account still has open obligations: "
                    + String.join(", ", open.stream().map(DeletionBlocker::type).toList()));
        }

        String originalEmail = user.getEmail();
        user.anonymize("deleted-" + UUID.randomUUID() + "@deleted.invalid", now);
        users.flush();
        anonymizer.anonymize(user.getId(), admin.getId(), now);
        request.complete(admin, now);
        audits.save(new AccountAudit(user.getPublicId(), admin.getPublicId(), "DELETION_APPROVED",
                "Account deletion request " + request.getPublicId() + " approved", now));
        mailer.completed(originalEmail);
        log.info("Account deletion request {} completed by admin {}", request.getPublicId(), admin.getPublicId());
        return Detail.from(request, List.of());
    }

    @Transactional(timeout = 10)
    public Detail reject(String subject, UUID id, String reason) {
        User admin = admin(subject);
        if (reason == null || reason.isBlank() || reason.length() > 500) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A rejection reason of at most 500 characters is required");
        }
        String normalized = reason.strip();
        AccountDeletionRequest request = lockPending(id);
        Instant now = now();
        request.reject(admin, normalized, now);
        User user = request.getUser();
        audits.save(new AccountAudit(user.getPublicId(), admin.getPublicId(), "DELETION_REJECTED", normalized, now));
        mailer.rejected(user.getEmail(), normalized);
        return Detail.from(request, blockers.find(user.getId(), now));
    }

    /**
     * Khóa dòng users trước rồi mới khóa yêu cầu, cùng thứ tự với luồng người dùng tạo/hủy yêu cầu,
     * để hai bên không chờ nhau thành deadlock.
     */
    private AccountDeletionRequest lockPending(UUID id) {
        locks.apply();
        AccountDeletionRequest snapshot = requests.findByPublicId(id).orElseThrow(this::notFound);
        users.findByIdForUpdate(snapshot.getUser().getId()).orElseThrow(this::notFound);
        AccountDeletionRequest request = requests.findByPublicIdForUpdate(id).orElseThrow(this::notFound);
        if (!request.isPending()) {
            throw new ApiException(ErrorCode.ACCOUNT_DELETION_NOT_PENDING,
                    "Only a pending deletion request can be approved or rejected");
        }
        return request;
    }

    private List<DeletionBlocker> blockersOf(AccountDeletionRequest request, Instant now) {
        return request.isPending() ? blockers.find(request.getUser().getId(), now) : List.of();
    }

    private User admin(String subject) {
        User admin = users.findByIdWithRoles(AccountDeletionService.userId(subject))
                .orElseThrow(() -> new ApiException(ErrorCode.ACCESS_DENIED));
        if (!admin.hasRole(UserRole.ADMIN) || admin.isLocked() || admin.getStatus() != UserStatus.VERIFIED) {
            throw new ApiException(ErrorCode.ACCESS_DENIED);
        }
        return admin;
    }

    private ApiException notFound() {
        return new ApiException(ErrorCode.ACCOUNT_DELETION_NOT_FOUND, "Account deletion request was not found");
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
