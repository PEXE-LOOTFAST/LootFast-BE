package com.lootfast.backend.support.dto;

import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.user.entity.User;
import java.time.Instant;
import java.util.UUID;

/** Ticket ở back-office: thêm người nhận và lý do chuyển admin. */
public record AdminTicketResponse(
    TicketResponse ticket,
    boolean adminQueue,
    UUID assigneeId,
    String assigneeName,
    Instant acknowledgedAt,
    String escalationReason,
    Instant escalatedAt) {
  /**
   * @param linkedAccountCase ticket liên quan tới tài khoản cá nhân của một nhân viên nên thuộc
   *     hàng đợi admin
   */
  public static AdminTicketResponse from(SupportTicket t, boolean linkedAccountCase) {
    User assignee = t.getAssignee();
    return new AdminTicketResponse(
        TicketResponse.from(t),
        t.inAdminQueue() || linkedAccountCase,
        assignee == null ? null : assignee.getPublicId(),
        assignee == null ? null : (assignee.getFirstName() + " " + assignee.getLastName()).trim(),
        t.getAcknowledgedAt(),
        t.getEscalationReason(),
        t.getEscalatedAt());
  }
}
