package com.lootfast.backend.user.deletion.entity;

import com.lootfast.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Yêu cầu xóa tài khoản. Trạng thái chỉ đi một chiều: PENDING → COMPLETED | REJECTED | CANCELLED.
 * Mọi chuyển trạng thái phải đi qua các method bên dưới để giữ đúng ràng buộc của bảng.
 */
@Entity
@Table(name = "account_deletion_requests")
public class AccountDeletionRequest {

    /** Thời hạn xử lý cam kết với người dùng. */
    public static final Duration PROCESSING_WINDOW = Duration.ofDays(30);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AccountDeletionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8, updatable = false)
    private AccountDeletionSource source;

    @Column(length = 500)
    private String reason;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "due_at", nullable = false, updatable = false)
    private Instant dueAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "handled_by")
    private User handledBy;

    @Column(name = "handled_at")
    private Instant handledAt;

    @Column(name = "reject_reason", length = 500)
    private String rejectReason;

    protected AccountDeletionRequest() {
    }

    public AccountDeletionRequest(User user, AccountDeletionSource source, String reason, Instant now) {
        this.publicId = UUID.randomUUID();
        this.user = user;
        this.source = source;
        this.reason = reason;
        this.status = AccountDeletionStatus.PENDING;
        this.requestedAt = now;
        this.dueAt = now.plus(PROCESSING_WINDOW);
    }

    public boolean isPending() {
        return status == AccountDeletionStatus.PENDING;
    }

    public void cancel(Instant now) {
        requirePending();
        status = AccountDeletionStatus.CANCELLED;
        handledAt = now;
    }

    public void reject(User admin, String rejectReason, Instant now) {
        requirePending();
        status = AccountDeletionStatus.REJECTED;
        handledBy = admin;
        handledAt = now;
        this.rejectReason = rejectReason;
    }

    /** Lý do người dùng nhập có thể chứa thông tin cá nhân nên bị xóa cùng tài khoản. */
    public void complete(User admin, Instant now) {
        requirePending();
        status = AccountDeletionStatus.COMPLETED;
        handledBy = admin;
        handledAt = now;
        reason = null;
    }

    private void requirePending() {
        if (!isPending()) {
            throw new IllegalStateException("Only a pending deletion request can change state");
        }
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public User getUser() {
        return user;
    }

    public AccountDeletionStatus getStatus() {
        return status;
    }

    public AccountDeletionSource getSource() {
        return source;
    }

    public String getReason() {
        return reason;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getDueAt() {
        return dueAt;
    }

    public User getHandledBy() {
        return handledBy;
    }

    public Instant getHandledAt() {
        return handledAt;
    }

    public String getRejectReason() {
        return rejectReason;
    }
}
