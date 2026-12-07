package com.lootfast.backend.user.deletion.entity;

/** Nơi người dùng gửi yêu cầu: trong ứng dụng (đã đăng nhập) hoặc trang web (xác minh OTP email). */
public enum AccountDeletionSource {
    APP,
    WEB
}
