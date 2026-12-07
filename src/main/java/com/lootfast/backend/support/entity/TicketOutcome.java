package com.lootfast.backend.support.entity;

/** Kết quả của ticket đã {@link TicketStatus#DONE}. */
public enum TicketOutcome {
  /** Đã giải quyết yêu cầu. */
  RESOLVED,
  /** Từ chối yêu cầu (ví dụ không đủ bằng chứng). */
  REJECTED
}
