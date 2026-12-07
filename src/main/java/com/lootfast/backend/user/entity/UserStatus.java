package com.lootfast.backend.user.entity;

public enum UserStatus {
    UNVERIFIED,
    VERIFIED,
    /** Đã xóa theo yêu cầu: thông tin cá nhân đã bị ẩn danh hóa, không thể đăng nhập lại. */
    DELETED
}
