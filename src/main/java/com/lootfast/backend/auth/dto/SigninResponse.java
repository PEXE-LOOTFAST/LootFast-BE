package com.lootfast.backend.auth.dto;

import com.lootfast.backend.user.entity.UserRole;

import java.util.Set;

public record SigninResponse(
        String accessToken,
        String refreshToken,
        String tokenType,
        long expiresIn,
        long refreshExpiresIn,
        String firstName,
        String lastName,
        String email,
        UserRole role,
        Set<UserRole> roles,
        /** true: chỉ được gọi API đổi mật khẩu cho tới khi đổi xong (mật khẩu tạm của nhân viên). */
        boolean passwordChangeRequired
) {
}
