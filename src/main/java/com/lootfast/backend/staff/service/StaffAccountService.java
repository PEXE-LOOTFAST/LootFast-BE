package com.lootfast.backend.staff.service;

import com.lootfast.backend.auth.session.AuthSessionRepository;
import com.lootfast.backend.common.email.EmailSender;
import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.staff.dto.CreateStaffRequest;
import com.lootfast.backend.support.service.AdminTicketService;
import com.lootfast.backend.user.admin.entity.AccountAudit;
import com.lootfast.backend.user.admin.repository.AccountAuditRepository;
import com.lootfast.backend.staff.dto.StaffResponse;
import com.lootfast.backend.staff.entity.StaffAccount;
import com.lootfast.backend.staff.repository.StaffAccountRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Admin tạo nhân viên và gửi lại mật khẩu tạm.
 *
 * <p>Mật khẩu tạm chỉ tồn tại trong biến cục bộ: được băm BCrypt trước khi mở transaction, lưu bản
 * băm, rồi gửi mail <em>sau khi</em> transaction commit. Vì vậy mật khẩu rõ không nằm trong
 * database, outbox, log hay phản hồi API, và mail chỉ đi khi tài khoản đã thực sự được lưu. Đổi
 * lại, nếu gửi mail lỗi thì không tự thử lại; phản hồi báo {@code invitationEmailSent=false} và
 * admin bấm gửi lại.
 *
 * <p>Thư đi tới email cá nhân admin nhập ({@code invitationEmail}), không phải email đăng nhập
 * {@code @lootfast.id.vn}: miền này không có hộp thư thật, chỉ chuyển tiếp qua Cloudflare cho địa
 * chỉ đã khai báo, nên thư tới email đăng nhập thường bị từ chối dù Brevo đã nhận.
 */
@Service
public class StaffAccountService {
  public static final String STAFF_EMAIL_DOMAIN = "lootfast.id.vn";
  public static final Duration TEMPORARY_PASSWORD_TTL = Duration.ofHours(72);
  private static final Pattern STAFF_EMAIL =
      Pattern.compile("^[a-z0-9._%+-]+@" + Pattern.quote(STAFF_EMAIL_DOMAIN) + "$");

  private final UserRepository users;
  private final StaffAccountRepository staffAccounts;
  private final AuthSessionRepository sessions;
  private final PasswordEncoder passwordEncoder;
  private final TemporaryPasswordGenerator passwords;
  private final EmailSender emailSender;
  private final TransactionTemplate transaction;
  private final AdminTicketService tickets;
  private final AccountAuditRepository accountAudits;
  private final Clock clock;

  public StaffAccountService(
      UserRepository users,
      StaffAccountRepository staffAccounts,
      AuthSessionRepository sessions,
      PasswordEncoder passwordEncoder,
      TemporaryPasswordGenerator passwords,
      EmailSender emailSender,
      TransactionTemplate transaction,
      AdminTicketService tickets,
      AccountAuditRepository accountAudits,
      Clock clock) {
    this.users = users;
    this.staffAccounts = staffAccounts;
    this.sessions = sessions;
    this.passwordEncoder = passwordEncoder;
    this.passwords = passwords;
    this.emailSender = emailSender;
    this.transaction = transaction;
    this.tickets = tickets;
    this.accountAudits = accountAudits;
    this.clock = clock;
  }

  public StaffResponse create(Long adminUserId, CreateStaffRequest request) {
    String email = normalize(request.email());
    if (!STAFF_EMAIL.matcher(email).matches()) {
      throw new ApiException(
          ErrorCode.STAFF_EMAIL_DOMAIN_INVALID,
          "Staff email must look like name@" + STAFF_EMAIL_DOMAIN);
    }
    String invitationEmail = normalizeOptional(request.invitationEmail());
    String firstName = request.firstName().trim();
    String lastName = request.lastName().trim();
    String temporaryPassword = passwords.generate();
    String hash = passwordEncoder.encode(temporaryPassword);
    Instant now = clock.instant();
    Instant expiresAt = now.plus(TEMPORARY_PASSWORD_TTL);

    StaffResponse created =
        transaction.execute(
            status -> {
              if (users.existsByEmailIgnoreCase(email)) {
                throw new ApiException(ErrorCode.DUPLICATE_EMAIL, "Email is already in use");
              }
              User linked = resolveLinkedAccount(request.linkedAccountEmail());
              User staff =
                  new User(firstName, lastName, email, null, hash, UserRole.STAFF, UserStatus.VERIFIED);
              staff.issueTemporaryPassword(hash, expiresAt);
              users.saveAndFlush(staff);
              StaffAccount account =
                  staffAccounts.saveAndFlush(
                      new StaffAccount(
                          staff, linked, users.getReferenceById(adminUserId), invitationEmail, now));
              return StaffResponse.from(account);
            });

    boolean sent = sendTemporaryPassword(created, temporaryPassword, expiresAt);
    return withEmailResult(created, sent);
  }

  /**
   * Cấp mật khẩu tạm mới khi nhân viên chưa đổi mật khẩu (mail trước bị lạc hoặc đã hết hạn). Mật
   * khẩu tạm cũ và mọi phiên đang mở mất hiệu lực ngay. {@code invitationEmail} khác rỗng thì
   * thay email nhận thư đã lưu trước khi gửi.
   */
  public StaffResponse resendTemporaryPassword(UUID staffId, String newInvitationEmail) {
    String invitationEmail = normalizeOptional(newInvitationEmail);
    String temporaryPassword = passwords.generate();
    String hash = passwordEncoder.encode(temporaryPassword);
    Instant now = clock.instant();
    Instant expiresAt = now.plus(TEMPORARY_PASSWORD_TTL);

    StaffResponse updated =
        transaction.execute(
            status -> {
              // Khóa user trước session, cùng thứ tự với khóa tài khoản và tạo phiên đăng nhập.
              User user = users.findByPublicIdForUpdate(staffId).orElseThrow(this::staffNotFound);
              StaffAccount account =
                  staffAccounts.findWithUsersByUserId(user.getId()).orElseThrow(this::staffNotFound);
              if (user.isLocked()) {
                throw new ApiException(
                    ErrorCode.ACCOUNT_ACTION_FORBIDDEN, "Staff account is deactivated");
              }
              if (!user.isPasswordChangeRequired()) {
                throw new ApiException(
                    ErrorCode.STAFF_PASSWORD_ALREADY_CHANGED,
                    "Staff already set a password; use password reset instead");
              }
              user.issueTemporaryPassword(hash, expiresAt);
              account.markTemporaryPasswordIssued(now);
              if (invitationEmail != null) account.changeInvitationEmail(invitationEmail);
              sessions.revokeActiveSessions(user.getId(), now);
              return StaffResponse.from(account);
            });

    boolean sent = sendTemporaryPassword(updated, temporaryPassword, expiresAt);
    return withEmailResult(updated, sent);
  }

  /**
   * Vô hiệu hóa nhân viên trong một transaction: khóa tài khoản (access token mất hiệu lực ngay vì
   * {@code authentication_version} tăng), thu hồi mọi refresh token, trả ticket đang giữ về hàng
   * đợi. Audit log và lịch sử ticket được giữ nguyên. Gọi lại khi đã vô hiệu hóa không làm gì thêm.
   */
  @Transactional
  public StaffResponse deactivate(Long adminUserId, UUID staffId, String reason) {
    // Khóa user trước ticket và session, cùng thứ tự với các thao tác ticket của nhân viên.
    User staff = users.findByPublicIdForUpdate(staffId).orElseThrow(this::staffNotFound);
    StaffAccount account =
        staffAccounts.findWithUsersByUserId(staff.getId()).orElseThrow(this::staffNotFound);
    if (staff.isLocked()) return StaffResponse.from(account);

    Instant now = clock.instant();
    String trimmed = reason.trim();
    User admin = users.findById(adminUserId).orElseThrow(this::staffNotFound);
    staff.lockAccount(trimmed, now);
    sessions.revokeActiveSessions(staff.getId(), now);
    tickets.releaseAllHeldBy(staff, admin, now);
    accountAudits.save(
        new AccountAudit(
            staff.getPublicId(), admin.getPublicId(), "LOCK", "Vô hiệu hóa nhân viên: " + trimmed, now));
    return StaffResponse.from(account);
  }

  @Transactional(readOnly = true)
  public PagedResponse<StaffResponse> list(int page, int size) {
    var pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
    return PagedResponse.from(staffAccounts.findAllWithUsers(pageable).map(StaffResponse::from));
  }

  @Transactional(readOnly = true)
  public StaffResponse get(UUID staffId) {
    return StaffResponse.from(
        staffAccounts.findByUserPublicId(staffId).orElseThrow(this::staffNotFound));
  }

  private User resolveLinkedAccount(String linkedAccountEmail) {
    if (linkedAccountEmail == null || linkedAccountEmail.isBlank()) return null;
    User linked =
        users
            .findByEmailIgnoreCase(normalize(linkedAccountEmail))
            .orElseThrow(
                () ->
                    new ApiException(
                        ErrorCode.LINKED_ACCOUNT_NOT_FOUND, "Linked account was not found"));
    if (linked.isBackOfficeAccount() || linked.isDeleted()) {
      throw new ApiException(
          ErrorCode.LINKED_ACCOUNT_INVALID, "Linked account must be a personal account");
    }
    if (staffAccounts.existsByLinkedUserId(linked.getId())) {
      throw new ApiException(
          ErrorCode.LINKED_ACCOUNT_INVALID, "Account is already linked to another staff");
    }
    return linked;
  }

  private boolean sendTemporaryPassword(
      StaffResponse staff, String temporaryPassword, Instant expiresAt) {
    String fullName = (staff.firstName() + " " + staff.lastName()).trim();
    String recipient = staff.invitationEmail() != null ? staff.invitationEmail() : staff.email();
    return emailSender.sendStaffTemporaryPassword(
        recipient, staff.email(), fullName, temporaryPassword, expiresAt);
  }

  private static StaffResponse withEmailResult(StaffResponse staff, boolean sent) {
    return new StaffResponse(
        staff.staffId(),
        staff.email(),
        staff.firstName(),
        staff.lastName(),
        staff.status(),
        staff.invitationEmail(),
        staff.linkedAccount(),
        staff.temporaryPasswordExpiresAt(),
        staff.createdAt(),
        sent);
  }

  private ApiException staffNotFound() {
    return new ApiException(ErrorCode.STAFF_NOT_FOUND, "Staff was not found");
  }

  private static String normalize(String email) {
    return email.trim().toLowerCase(Locale.ROOT);
  }

  private static String normalizeOptional(String email) {
    return email == null || email.isBlank() ? null : normalize(email);
  }
}
