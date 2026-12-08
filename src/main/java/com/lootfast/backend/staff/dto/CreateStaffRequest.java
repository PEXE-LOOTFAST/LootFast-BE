package com.lootfast.backend.staff.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Admin tạo nhân viên. Email đăng nhập phải thuộc miền {@code lootfast.id.vn}; {@code
 * invitationEmail} là email cá nhân nhận thư mời và mật khẩu tạm (bỏ trống thì gửi về email đăng
 * nhập); {@code linkedAccountEmail} (tùy chọn) là email tài khoản cá nhân của nhân viên trên
 * LootFast.
 */
public record CreateStaffRequest(
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(max = 100) String firstName,
    @NotBlank @Size(max = 100) String lastName,
    @Email @Size(max = 254) String invitationEmail,
    @Email @Size(max = 254) String linkedAccountEmail) {}
