package com.lootfast.backend.staff.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * Gửi lại mật khẩu tạm. {@code invitationEmail} (tùy chọn) đổi email cá nhân nhận thư trước khi
 * gửi; bỏ trống thì gửi tới email đã lưu.
 */
public record ResendTemporaryPasswordRequest(@Email @Size(max = 254) String invitationEmail) {}
