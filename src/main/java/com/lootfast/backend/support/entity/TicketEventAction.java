package com.lootfast.backend.support.entity;

/** Loại thao tác ghi vào lịch sử bất biến của ticket (FR-AD-04). */
public enum TicketEventAction {
  CREATED,
  ACKNOWLEDGED,
  STARTED,
  ESCALATED,
  /** Trả ticket đang giữ về hàng đợi (bỏ nhận hoặc người giữ bị vô hiệu hóa). */
  RELEASED,
  COMPLETED,
  NOTE,
  // Giá trị cũ trước V52, chỉ còn trong lịch sử đã ghi.
  STATUS_CHANGED,
  RESOLVED,
  REJECTED,
  CLOSED
}
