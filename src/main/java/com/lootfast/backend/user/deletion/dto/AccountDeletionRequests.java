package com.lootfast.backend.user.deletion.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AccountDeletionRequests {

    private AccountDeletionRequests() {
    }

    public record Create(@Size(max = 500) String reason) {
    }

    public record PublicOtp(@NotBlank @Email @Size(max = 254) String email) {
    }

    /** OTP chỉ giới hạn độ dài; sai định dạng vẫn trả OTP_INVALID như hợp đồng API. */
    public record PublicCreate(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 16) String otp,
            @Size(max = 500) String reason
    ) {
    }

    public record Reject(@NotBlank @Size(max = 500) String reason) {
    }
}
