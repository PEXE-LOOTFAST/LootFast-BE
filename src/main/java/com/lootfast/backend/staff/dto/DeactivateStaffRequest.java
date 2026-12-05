package com.lootfast.backend.staff.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Lý do vô hiệu hóa nhân viên; lưu vào lịch sử khóa tài khoản. */
public record DeactivateStaffRequest(@NotBlank @Size(max = 400) String reason) {}
