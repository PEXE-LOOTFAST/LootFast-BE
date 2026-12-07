package com.lootfast.backend.user.deletion.service;

import com.lootfast.backend.auth.otp.OtpPurpose;
import com.lootfast.backend.auth.service.OtpService;
import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.user.deletion.dto.AccountDeletionResponse;
import com.lootfast.backend.user.deletion.dto.PublicAccountDeletionResponse;
import com.lootfast.backend.user.deletion.entity.AccountDeletionRequest;
import com.lootfast.backend.user.deletion.entity.AccountDeletionSource;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import com.lootfast.backend.user.deletion.repository.AccountDeletionRequestRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Luồng người dùng tự yêu cầu xóa tài khoản: trong app (đã đăng nhập) và trên web (xác minh email
 * bằng OTP). Việc xóa thật (ẩn danh hóa) do admin duyệt ở {@code AdminAccountDeletionService}.
 */
@Service
public class AccountDeletionService {

    private final AccountDeletionRequestRepository requests;
    private final UserRepository users;
    private final OtpService otpService;
    private final AccountDeletionOtpRateLimiter ipLimiter;
    private final AccountDeletionMailer mailer;
    private final Clock clock;

    public AccountDeletionService(
            AccountDeletionRequestRepository requests,
            UserRepository users,
            OtpService otpService,
            AccountDeletionOtpRateLimiter ipLimiter,
            AccountDeletionMailer mailer,
            Clock clock
    ) {
        this.requests = requests;
        this.users = users;
        this.otpService = otpService;
        this.ipLimiter = ipLimiter;
        this.mailer = mailer;
        this.clock = clock;
    }

    /** Đã có yêu cầu PENDING thì trả lại chính yêu cầu đó (idempotent), không tạo mới. */
    @Transactional(timeout = 10)
    public AccountDeletionResponse request(String subject, String reason) {
        User user = users.findByIdForUpdate(userId(subject))
                .orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND));
        return AccountDeletionResponse.from(createOrGetPending(user, AccountDeletionSource.APP, reason));
    }

    @Transactional(readOnly = true)
    public Optional<AccountDeletionResponse> latest(String subject) {
        return requests.findFirstByUserIdOrderByRequestedAtDescIdDesc(userId(subject))
                .map(AccountDeletionResponse::from);
    }

    @Transactional(timeout = 10)
    public AccountDeletionResponse cancel(String subject) {
        User user = users.findByIdForUpdate(userId(subject))
                .orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND));
        AccountDeletionRequest pending = requests.findByUserIdAndStatus(user.getId(), AccountDeletionStatus.PENDING)
                .orElseThrow(() -> new ApiException(ErrorCode.ACCOUNT_DELETION_NOT_FOUND,
                        "There is no pending account deletion request"));
        pending.cancel(now());
        return AccountDeletionResponse.from(pending);
    }

    /**
     * Luôn kết thúc bình thường để controller trả 202 như nhau: email không tồn tại, tài khoản
     * không đủ điều kiện hay bị giới hạn tần suất đều không được phân biệt với trường hợp thành công.
     */
    @Transactional(timeout = 10)
    public void requestOtp(String email, String ip) {
        if (!ipLimiter.tryAcquire(ip)) {
            return;
        }
        String normalized = normalize(email);
        User user = users.findByEmailIgnoreCase(normalized).filter(this::eligible).orElse(null);
        if (user == null) {
            return;
        }
        otpService.issueOtp(OtpPurpose.ACCOUNT_DELETION, normalized)
                .ifPresent(otp -> mailer.otp(user.getEmail(), otp));
    }

    /**
     * OTP chỉ được cấp cho tài khoản đủ điều kiện, nên email không tồn tại cũng chỉ nhận
     * {@code OTP_INVALID} giống hệt mã sai.
     */
    @Transactional(timeout = 10)
    public PublicAccountDeletionResponse requestViaWeb(String email, String otp, String reason) {
        String normalized = normalize(email);
        otpService.consumeOtp(OtpPurpose.ACCOUNT_DELETION, normalized, otp);
        User user = users.findByEmailForUpdate(normalized).filter(this::eligible)
                .orElseThrow(() -> new ApiException(ErrorCode.OTP_INVALID, "OTP is invalid or has expired"));
        AccountDeletionRequest request = createOrGetPending(user, AccountDeletionSource.WEB, reason);
        return new PublicAccountDeletionResponse(request.getStatus(), request.getDueAt());
    }

    private AccountDeletionRequest createOrGetPending(User user, AccountDeletionSource source, String reason) {
        if (user.hasRole(UserRole.ADMIN)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Admin accounts cannot request self-deletion");
        }
        // Caller giữ khóa dòng users, nên hai yêu cầu đồng thời (app + web) không tạo được hai PENDING.
        Optional<AccountDeletionRequest> pending =
                requests.findByUserIdAndStatus(user.getId(), AccountDeletionStatus.PENDING);
        if (pending.isPresent()) {
            return pending.get();
        }
        AccountDeletionRequest created = requests.saveAndFlush(
                new AccountDeletionRequest(user, source, normalizeReason(reason), now()));
        mailer.received(user.getEmail(), created);
        mailer.notifyAdmins(created);
        return created;
    }

    private boolean eligible(User user) {
        return !user.hasRole(UserRole.ADMIN) && !user.isDeleted();
    }

    private Instant now() {
        // PostgreSQL lưu tới micro giây; cắt trước để response tạo mới và đọc lại giống hệt nhau.
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeReason(String reason) {
        return reason == null || reason.isBlank() ? null : reason.strip();
    }

    static Long userId(String subject) {
        try {
            return Long.valueOf(subject);
        } catch (NumberFormatException | NullPointerException exception) {
            throw new ApiException(ErrorCode.USER_NOT_FOUND);
        }
    }
}
