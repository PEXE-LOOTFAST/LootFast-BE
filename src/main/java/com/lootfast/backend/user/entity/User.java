package com.lootfast.backend.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(
        name = "users",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_users_email", columnNames = "email"),
                @UniqueConstraint(name = "uk_users_phone_number", columnNames = "phone_number")
        }
)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false)
    private UUID publicId;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash")
    private String passwordHash;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "phone_number", length = 9)
    private String phoneNumber;

    @ElementCollection(fetch = FetchType.LAZY)
    @BatchSize(size = 50)
    @CollectionTable(
            name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id")
    )
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 32)
    private Set<UserRole> roles = EnumSet.noneOf(UserRole.class);

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name="locked_at")
    private Instant lockedAt;
    @Column(name="lock_reason", length=500)
    private String lockReason;
    @Column(name="authentication_version", nullable=false)
    private long authenticationVersion;

    public boolean isLocked(){return lockedAt!=null;}
    public Instant getLockedAt(){return lockedAt;}
    public String getLockReason(){return lockReason;}
    public long getAuthenticationVersion(){return authenticationVersion;}
    public void lockAccount(String reason,Instant now){
        if(isLocked())return;
        lockedAt=now;lockReason=reason;authenticationVersion++;
    }
    public void unlockAccount(){lockedAt=null;lockReason=null;}

    protected User() {
    }

    public User(
            String firstName,
            String lastName,
            String email,
            String phoneNumber,
            String passwordHash,
            UserRole role,
            UserStatus status
    ) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.passwordHash = passwordHash;
        this.roles.add(role);
        this.status = status;
    }

    @PrePersist
    private void beforeInsert() {
        createdAt = Instant.now();
        publicId = UUID.randomUUID();
    }

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public UserRole getRole() {
        if (roles.contains(UserRole.ADMIN)) {
            return UserRole.ADMIN;
        }
        if (roles.contains(UserRole.STAFF)) {
            return UserRole.STAFF;
        }
        if (roles.contains(UserRole.MERCHANT)) {
            return UserRole.MERCHANT;
        }
        return UserRole.BUYER;
    }

    public Set<UserRole> getRoles() {
        return Set.copyOf(roles);
    }

    public boolean hasRole(UserRole role) {
        return roles.contains(role);
    }

    /** Quyền được suy ra từ role qua {@link com.lootfast.backend.security.RolePermissions}. */
    public boolean can(com.lootfast.backend.security.Permission permission) {
        return com.lootfast.backend.security.RolePermissions.grants(roles, permission);
    }

    /** Tài khoản nội bộ của LootFast (ADMIN hoặc STAFF): không tự xóa, không đăng nhập Google. */
    public boolean isBackOfficeAccount() {
        return roles.contains(UserRole.ADMIN) || roles.contains(UserRole.STAFF);
    }

    public void addRole(UserRole role) {
        roles.add(role);
    }

    public UserStatus getStatus() {
        return status;
    }

    public void verify() {
        this.status = UserStatus.VERIFIED;
    }

    /** Discard credentials supplied before email ownership was proven. */
    public void verifyWithGoogle() {
        if (status != UserStatus.UNVERIFIED || isLocked()) {
            throw new IllegalStateException("Only an unlocked pending account can be verified with Google");
        }
        passwordHash = null;
        authenticationVersion++;
        verify();
    }

    /** Lock reason ghi trên tài khoản đã xóa; admin không thể mở khóa tài khoản DELETED. */
    public static final String DELETED_LOCK_REASON = "ACCOUNT_DELETED";

    public boolean isDeleted() {
        return status == UserStatus.DELETED;
    }

    /**
     * Ẩn danh hóa tài khoản đã được duyệt xóa. Dòng users được giữ lại vì đơn hàng, đánh giá và
     * audit tham chiếu tới nó, nhưng không còn dữ liệu định danh và không thể đăng nhập lại:
     * không mật khẩu, email không nhận được thư, bị khóa và mọi JWT cũ mất hiệu lực.
     */
    public void anonymize(String placeholderEmail, Instant now) {
        email = placeholderEmail;
        firstName = "";
        lastName = "";
        phoneNumber = null;
        passwordHash = null;
        status = UserStatus.DELETED;
        if (lockedAt == null) {
            lockedAt = now;
        }
        lockReason = DELETED_LOCK_REASON;
        authenticationVersion++;
    }

    public void changePassword(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /**
     * Cập nhật thông tin cơ bản. Email không đổi ở đây (cần luồng xác thực riêng).
     * Caller chịu trách nhiệm kiểm tra trùng số điện thoại trước khi gọi.
     */
    public void updateBasicInfo(String firstName, String lastName, String phoneNumber) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.phoneNumber = phoneNumber;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
