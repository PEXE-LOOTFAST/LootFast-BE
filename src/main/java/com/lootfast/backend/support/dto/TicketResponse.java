package com.lootfast.backend.support.dto;

import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketOrigin;
import com.lootfast.backend.support.entity.TicketOutcome;
import com.lootfast.backend.support.entity.TicketStatus;
import java.time.Instant;
import java.util.UUID;

/** Ticket như người mở ticket thấy; không chứa thông tin xử lý nội bộ. */
public record TicketResponse(
    UUID ticketId,
    TicketOrigin origin,
    TicketCategory category,
    UUID orderId,
    UUID storeId,
    String title,
    String description,
    String evidenceImageUrl,
    TicketStatus status,
    TicketOutcome outcome,
    String resolutionNote,
    Instant createdAt) {
  public static TicketResponse from(SupportTicket t) {
    return new TicketResponse(
        t.getPublicId(),
        t.getOrigin(),
        t.getCategory(),
        t.getOrder() == null ? null : t.getOrder().getPublicId(),
        t.getMerchant() == null ? null : t.getMerchant().getUser().getPublicId(),
        t.getTitle(),
        t.getDescription(),
        t.getEvidenceImageUrl(),
        t.getStatus(),
        t.getOutcome(),
        t.getResolutionNote(),
        t.getCreatedAt());
  }
}
