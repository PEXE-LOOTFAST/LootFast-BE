package com.lootfast.backend.user.deletion.service;

import com.lootfast.backend.notification.outbox.EmailOutboxService;
import com.lootfast.backend.user.deletion.entity.AccountDeletionRequest;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

/**
 * Soạn và xếp hàng mail liên quan tới xóa tài khoản vào outbox. Mọi method chạy trong transaction
 * của nghiệp vụ, nên mail chỉ được gửi khi thay đổi trạng thái đã commit.
 */
@Component
public class AccountDeletionMailer {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final EmailOutboxService outbox;
    private final JdbcTemplate jdbc;

    public AccountDeletionMailer(EmailOutboxService outbox, JdbcTemplate jdbc) {
        this.outbox = outbox;
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void otp(String email, String otp) {
        outbox.enqueueAccountEmail(email, "Mã xác nhận xóa tài khoản LootFast",
                "<p>Mã xác nhận yêu cầu xóa tài khoản LootFast của bạn là:</p>"
                        + "<h2>" + HtmlUtils.htmlEscape(otp) + "</h2>"
                        + "<p>Mã có hiệu lực trong 5 phút. Nếu bạn không yêu cầu xóa tài khoản,"
                        + " hãy bỏ qua email này; tài khoản của bạn vẫn an toàn.</p>");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void received(String email, AccountDeletionRequest request) {
        outbox.enqueueAccountEmail(email, "LootFast đã nhận yêu cầu xóa tài khoản",
                "<p>Chúng tôi đã nhận yêu cầu xóa tài khoản LootFast của bạn vào ngày "
                        + DATE.format(request.getRequestedAt()) + ".</p>"
                        + "<p>Yêu cầu sẽ được xử lý chậm nhất vào ngày " + DATE.format(request.getDueAt())
                        + ". Trong thời gian chờ, bạn không thể đặt đơn hoặc đăng deal mới.</p>"
                        + "<p>Nếu đổi ý, bạn có thể đăng nhập ứng dụng LootFast và hủy yêu cầu"
                        + " trước khi yêu cầu được xử lý.</p>");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void rejected(String email, String reason) {
        outbox.enqueueAccountEmail(email, "Yêu cầu xóa tài khoản LootFast chưa được thực hiện",
                "<p>Yêu cầu xóa tài khoản LootFast của bạn chưa thể thực hiện vì lý do sau:</p>"
                        + "<blockquote>" + HtmlUtils.htmlEscape(reason) + "</blockquote>"
                        + "<p>Sau khi xử lý xong vấn đề trên, bạn có thể gửi lại yêu cầu xóa tài khoản.</p>");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void completed(String email) {
        outbox.enqueueAccountEmail(email, "Tài khoản LootFast của bạn đã được xóa",
                "<p>Tài khoản LootFast của bạn đã được xóa. Thông tin cá nhân đã bị xóa hoặc ẩn danh hóa"
                        + " và bạn không thể đăng nhập lại bằng tài khoản này.</p>"
                        + "<p>Một số dữ liệu giao dịch không định danh được giữ lại theo chính sách"
                        + " quyền riêng tư để phục vụ đối soát và nghĩa vụ pháp lý.</p>");
    }

    /** Không đưa email người dùng vào mail báo admin; admin xem chi tiết trong trang quản trị. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void notifyAdmins(AccountDeletionRequest request) {
        List<String> admins = jdbc.queryForList("""
                select u.email from users u join user_roles r on r.user_id = u.id
                where r.role = 'ADMIN' and u.locked_at is null and u.status = 'VERIFIED'
                """, String.class);
        String body = "<p>Có yêu cầu xóa tài khoản mới cần xử lý.</p>"
                + "<p>Mã yêu cầu: " + request.getPublicId() + "<br>"
                + "Nguồn: " + request.getSource() + "<br>"
                + "Hạn xử lý: " + DATE.format(request.getDueAt()) + "</p>";
        for (String admin : admins) {
            outbox.enqueueAccountEmail(admin, "[LootFast] Yêu cầu xóa tài khoản mới", body);
        }
    }

}
