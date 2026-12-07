package com.lootfast.backend.support.dto;

import com.lootfast.backend.support.entity.TicketOutcome;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Kết quả và lý do khi đóng ticket (lưu vào lịch sử và hiện cho người mở ticket). */
public record TicketDecisionRequest(
    @NotNull TicketOutcome outcome, @NotBlank @Size(max = 2000) String note) {}
