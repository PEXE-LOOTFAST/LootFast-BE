package com.lootfast.backend.support.entity;

import java.util.EnumSet;
import java.util.Set;

/** Phân loại nội dung ticket hỗ trợ/tranh chấp. */
public enum TicketCategory {
  /** Tranh chấp thanh toán (khách báo đã chuyển nhưng chưa được xác nhận). Dùng cho 045. */
  PAYMENT_DISPUTE,
  OUT_OF_STOCK,
  WRONG_DESCRIPTION,
  CLOSED_EARLY,
  /** Khiếu nại về nhân viên LootFast; nhân viên không được tự xử lý khiếu nại về chính mình. */
  STAFF_COMPLAINT,
  OTHER;

  /** Loại ticket đi thẳng tới admin: tranh chấp tiền và khiếu nại về nhân viên. */
  public static final Set<TicketCategory> ADMIN_ONLY = EnumSet.of(PAYMENT_DISPUTE, STAFF_COMPLAINT);

  public boolean adminOnly() {
    return ADMIN_ONLY.contains(this);
  }
}
