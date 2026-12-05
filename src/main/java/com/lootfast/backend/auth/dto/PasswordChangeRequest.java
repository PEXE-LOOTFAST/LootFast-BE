package com.lootfast.backend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordChangeRequest(
        @NotBlank @Size(max = 72) String currentPassword,
        @NotBlank @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String newPassword,
        @NotBlank @Size(min = 8, max = 72) String confirmPassword
) {
}
