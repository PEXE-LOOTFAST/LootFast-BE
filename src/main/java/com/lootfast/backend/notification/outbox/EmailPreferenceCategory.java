package com.lootfast.backend.notification.outbox;

public enum EmailPreferenceCategory {
  MATCHING_DEALS,
  SAVED_FILTER_DEALS,
  BUYER_ORDER_UPDATES,
  MERCHANT_ORDER_UPDATES,
  PICKUP_REMINDERS,
  /**
   * Mail giao dịch của tài khoản (OTP xóa tài khoản, trạng thái yêu cầu xóa, báo admin). Luôn
   * được gửi, không gắn với thông báo trong app; nội dung bị xóa khỏi outbox sau khi gửi xong.
   */
  ACCOUNT
}
