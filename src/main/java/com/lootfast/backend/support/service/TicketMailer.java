package com.lootfast.backend.support.service;

import com.lootfast.backend.notification.outbox.EmailOutboxService;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.user.admin.service.AdminRecipients;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

/**
 * Mail báo việc về ticket, xếp hàng vào outbox trong transaction của nghiệp vụ.
 *
 * <p>Ticket thường báo về hộp thư hỗ trợ chung. Ticket admin-only (tranh chấp tiền, khiếu nại về
 * nhân viên) chỉ báo cho admin, vì nhân viên đọc hộp thư hỗ trợ. Mail không chứa email hay nội
 * dung người dùng viết, chỉ mã ticket để mở trong trang quản trị.
 */
@Component
public class TicketMailer {
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

  private final EmailOutboxService outbox;
  private final AdminRecipients adminRecipients;
  private final String supportInbox;

  public TicketMailer(
      EmailOutboxService outbox,
      AdminRecipients adminRecipients,
      @Value("${lootfast.support.inbox-email}") String supportInbox) {
    this.outbox = outbox;
    this.adminRecipients = adminRecipients;
    this.supportInbox = supportInbox;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void ticketCreated(SupportTicket ticket) {
    String subject = "[LootFast] Ticket mới: " + ticket.getCategory();
    String body =
        "<p>Có ticket hỗ trợ mới cần xử lý.</p>"
            + "<p>Mã ticket: " + ticket.getPublicId() + "<br>"
            + "Loại: " + ticket.getCategory() + "<br>"
            + "Thời gian: " + TIME.format(ticket.getCreatedAt()) + "</p>";
    if (ticket.getCategory().adminOnly()) {
      for (String admin : adminRecipients.activeAdminEmails()) {
        outbox.enqueueAccountEmail(admin, subject, body);
      }
    } else {
      outbox.enqueueAccountEmail(supportInbox, subject, body);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void ticketEscalated(SupportTicket ticket, String staffName) {
    String body =
        "<p>Nhân viên " + HtmlUtils.htmlEscape(staffName) + " đã chuyển một ticket lên admin.</p>"
            + "<p>Mã ticket: " + ticket.getPublicId() + "<br>"
            + "Loại: " + ticket.getCategory() + "</p>"
            + "<p>Lý do:</p><blockquote>" + HtmlUtils.htmlEscape(ticket.getEscalationReason())
            + "</blockquote>";
    for (String admin : adminRecipients.activeAdminEmails()) {
      outbox.enqueueAccountEmail(admin, "[LootFast] Ticket được chuyển lên admin", body);
    }
  }
}
