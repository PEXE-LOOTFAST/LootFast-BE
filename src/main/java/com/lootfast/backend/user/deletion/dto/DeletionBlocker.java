package com.lootfast.backend.user.deletion.dto;

/** Một lý do chưa thể xóa tài khoản; admin phải xử lý xong trước khi duyệt. */
public record DeletionBlocker(String type, long count, String description) {
}
