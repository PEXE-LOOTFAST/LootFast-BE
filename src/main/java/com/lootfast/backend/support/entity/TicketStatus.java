package com.lootfast.backend.support.entity;

import java.util.Set;

/**
 * Vòng đời ticket: Mới → Đã nhận (ghi người nhận) → Đang xử lý → (Chuyển admin) → Xong.
 *
 * <p>Nguồn chân lý duy nhất cho chuyển trạng thái; mọi thay đổi đi qua {@link SupportTicket}.
 * Ticket đang giữ ({@link #ACKNOWLEDGED}, {@link #IN_PROGRESS}) có thể được trả về {@link #NEW}
 * khi người giữ bỏ nhận hoặc bị vô hiệu hóa.
 */
public enum TicketStatus {
  /** Chưa ai nhận. */
  NEW,
  /** Đã có người nhận; {@code assignee} bắt buộc. */
  ACKNOWLEDGED,
  /** Người nhận đang xử lý. */
  IN_PROGRESS,
  /** Nhân viên chuyển lên admin kèm lý do; chỉ admin thấy và xử lý tiếp. */
  ESCALATED,
  /** Đã xong, kèm {@link TicketOutcome}. */
  DONE;

  static {
    NEW.allowedNext = Set.of(ACKNOWLEDGED);
    ACKNOWLEDGED.allowedNext = Set.of(IN_PROGRESS, ESCALATED, NEW);
    IN_PROGRESS.allowedNext = Set.of(ESCALATED, DONE, NEW);
    ESCALATED.allowedNext = Set.of(DONE);
    DONE.allowedNext = Set.of();
  }

  private Set<TicketStatus> allowedNext;

  public boolean canTransitionTo(TicketStatus next) {
    return allowedNext.contains(next);
  }

  public boolean isTerminal() {
    return allowedNext.isEmpty();
  }

  /** Ticket đang có người giữ. */
  public boolean isHeld() {
    return this == ACKNOWLEDGED || this == IN_PROGRESS;
  }
}
