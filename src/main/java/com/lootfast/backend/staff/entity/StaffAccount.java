package com.lootfast.backend.staff.entity;

import com.lootfast.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Hồ sơ nhân viên do admin tạo, dùng chung khóa chính với {@code users}. Thông tin đăng nhập vẫn
 * nằm ở {@link User}; bảng này giữ phần riêng của nhân viên như tài khoản cá nhân liên kết.
 */
@Entity
@Table(name = "staff_accounts")
public class StaffAccount {
  @Id
  @Column(name = "user_id")
  private Long userId;

  @MapsId
  @OneToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id")
  private User user;

  /** Tài khoản cá nhân của nhân viên; ticket và đơn của tài khoản này chuyển cho admin. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "linked_user_id", updatable = false)
  private User linkedUser;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "created_by", updatable = false)
  private User createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "temporary_password_issued_at")
  private Instant temporaryPasswordIssuedAt;

  /**
   * Email cá nhân nhận thư mời và mật khẩu tạm. {@code null} với tài khoản tạo trước khi có cột
   * này: thư gửi về email đăng nhập.
   */
  @Column(name = "invitation_email", length = 254)
  private String invitationEmail;

  protected StaffAccount() {}

  public StaffAccount(
      User user, User linkedUser, User createdBy, String invitationEmail, Instant now) {
    this.user = user;
    this.linkedUser = linkedUser;
    this.createdBy = createdBy;
    this.invitationEmail = invitationEmail;
    this.createdAt = now;
    this.temporaryPasswordIssuedAt = now;
  }

  public void changeInvitationEmail(String invitationEmail) {
    this.invitationEmail = invitationEmail;
  }

  public void markTemporaryPasswordIssued(Instant now) {
    this.temporaryPasswordIssuedAt = now;
  }

  public Long getUserId() {
    return userId;
  }

  public User getUser() {
    return user;
  }

  public User getLinkedUser() {
    return linkedUser;
  }

  public User getCreatedBy() {
    return createdBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getTemporaryPasswordIssuedAt() {
    return temporaryPasswordIssuedAt;
  }

  public String getInvitationEmail() {
    return invitationEmail;
  }
}
