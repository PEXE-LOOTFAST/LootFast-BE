package com.lootfast.backend.security;

/**
 * Thao tác back-office có thể được cấp cho một role. Controller và service kiểm tra permission
 * thay vì role, nên khi thêm role mới chỉ cần sửa {@link RolePermissions}.
 *
 * <p>Spring Security nhận permission dưới dạng authority {@code PERM_<TÊN>}; ví dụ
 * {@code @PreAuthorize("hasAuthority('PERM_SUPPORT_TICKET_HANDLE')")}.
 */
public enum Permission {
    // --- STAFF và ADMIN ---
    /** Nhận và xử lý ticket hỗ trợ thông thường. */
    SUPPORT_TICKET_HANDLE,
    /** Duyệt đơn mở quán và tải giấy phép kinh doanh. */
    MERCHANT_APPLICATION_REVIEW,
    /** Gỡ ảnh deal vi phạm. */
    DEAL_IMAGE_MODERATE,
    /** Xử lý báo cáo đánh giá và ẩn/hiện đánh giá. */
    REVIEW_MODERATE,

    // --- Chỉ ADMIN ---
    /** Ticket chỉ admin xử lý: tranh chấp tiền, khiếu nại nhân viên, ticket bị chuyển lên. */
    SUPPORT_TICKET_ADMIN_QUEUE,
    /**
     * Ticket và đơn mở quán liên quan tới tài khoản cá nhân đã liên kết với một nhân viên. Không
     * nhân viên nào xử lý việc của đồng nghiệp hay của chính mình; những việc này chuyển cho admin.
     */
    LINKED_ACCOUNT_CASES,
    /** Xem, khóa và mở khóa tài khoản người dùng. */
    ACCOUNT_MANAGE,
    /** Xem và duyệt yêu cầu xóa tài khoản. */
    ACCOUNT_DELETION_MANAGE,
    /** Cảnh cáo, đình chỉ quán. */
    MERCHANT_SANCTION,
    /** Hoàn tiền và quyết định tranh chấp thanh toán. */
    REFUND_MANAGE,
    /** Gói Premium, cấp quyền lợi Premium. */
    PREMIUM_MANAGE,
    /** Cấu hình nội dung hệ thống: danh mục, banner, văn bản pháp lý. */
    SYSTEM_CONFIG,
    /** Báo cáo tổng quan hệ thống. */
    SYSTEM_REPORT_VIEW,
    /** Tạo, gửi lại mật khẩu tạm, vô hiệu hóa nhân viên và xem audit log. */
    STAFF_MANAGE;

    public static final String AUTHORITY_PREFIX = "PERM_";

    public String authority() {
        return AUTHORITY_PREFIX + name();
    }
}
