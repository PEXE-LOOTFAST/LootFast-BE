package com.lootfast.backend.user.entity;

public enum UserRole {
    BUYER,
    MERCHANT,
    ADMIN,
    /** Nhân viên vận hành: chỉ có các quyền back-office được liệt kê trong RolePermissions. */
    STAFF
}