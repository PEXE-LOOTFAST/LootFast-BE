package com.lootfast.backend.staff.dto;

import com.lootfast.backend.staff.entity.StaffAccount;
import com.lootfast.backend.user.entity.User;
import java.time.Instant;
import java.util.UUID;

/**
 * Nhân viên như admin thấy. Không bao giờ chứa mật khẩu tạm; {@code invitationEmailSent} chỉ có
 * giá trị ở phản hồi tạo mới và gửi lại mật khẩu tạm.
 */
public record StaffResponse(
    UUID staffId,
    String email,
    String firstName,
    String lastName,
    StaffStatus status,
    String invitationEmail,
    LinkedAccount linkedAccount,
    Instant temporaryPasswordExpiresAt,
    Instant createdAt,
    Boolean invitationEmailSent) {

  public enum StaffStatus {
    /** Chưa đổi mật khẩu tạm. */
    PENDING_PASSWORD_CHANGE,
    ACTIVE,
    DEACTIVATED
  }

  public record LinkedAccount(UUID userId, String email) {}

  public static StaffResponse from(StaffAccount account) {
    return from(account, null);
  }

  public static StaffResponse from(StaffAccount account, Boolean invitationEmailSent) {
    User user = account.getUser();
    User linked = account.getLinkedUser();
    StaffStatus status =
        user.isLocked()
            ? StaffStatus.DEACTIVATED
            : user.isPasswordChangeRequired() ? StaffStatus.PENDING_PASSWORD_CHANGE : StaffStatus.ACTIVE;
    return new StaffResponse(
        user.getPublicId(),
        user.getEmail(),
        user.getFirstName(),
        user.getLastName(),
        status,
        account.getInvitationEmail(),
        linked == null ? null : new LinkedAccount(linked.getPublicId(), linked.getEmail()),
        user.getPasswordExpiresAt(),
        account.getCreatedAt(),
        invitationEmailSent);
  }
}
