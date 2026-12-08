package com.lootfast.backend.support.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Lý do bắt buộc khi nhân viên chuyển ticket lên admin. */
public record TicketEscalationRequest(@NotBlank @Size(max = 1000) String reason) {}
