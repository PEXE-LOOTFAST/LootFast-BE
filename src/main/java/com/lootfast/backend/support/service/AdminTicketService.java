package com.lootfast.backend.support.service;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.security.Permission;
import com.lootfast.backend.support.dto.AdminTicketResponse;
import com.lootfast.backend.support.dto.TicketDetailResponse;
import com.lootfast.backend.support.dto.TicketEventResponse;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketEvent;
import com.lootfast.backend.support.entity.TicketEventAction;
import com.lootfast.backend.support.entity.TicketOutcome;
import com.lootfast.backend.support.entity.TicketStatus;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.support.repository.TicketEventRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Back-office xử lý ticket theo luồng Mới → Đã nhận → Đang xử lý → (Chuyển admin) → Xong; mọi
 * thao tác ghi lịch sử bất biến (074).
 *
 * <p>Quy tắc truy cập:
 *
 * <ul>
 *   <li>Ticket admin-only ({@link TicketCategory#ADMIN_ONLY}) và ticket đã chuyển admin chỉ hiện
 *       với người có {@link Permission#SUPPORT_TICKET_ADMIN_QUEUE}; người khác nhận 404 như thể
 *       ticket không tồn tại.
 *   <li>Chỉ người đang giữ ticket được bắt đầu, chuyển admin, trả lại hoặc đóng ticket đó. Admin
 *       được thao tác thay trên mọi ticket.
 * </ul>
 */
@Service
public class AdminTicketService {
  private final SupportTicketRepository tickets;
  private final TicketEventRepository events;
  private final UserRepository users;
  private final TicketMailer mailer;
  private final Clock clock;

  public AdminTicketService(
      SupportTicketRepository tickets,
      TicketEventRepository events,
      UserRepository users,
      TicketMailer mailer,
      Clock clock) {
    this.tickets = tickets;
    this.events = events;
    this.users = users;
    this.mailer = mailer;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PagedResponse<AdminTicketResponse> list(
      BackOfficeActor actor, TicketStatus status, int page, int size) {
    var pageable =
        PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
    var result =
        tickets.findQueue(
            status, seesAdminQueue(actor), seesLinkedCases(actor), TicketCategory.ADMIN_ONLY, pageable);
    // Một truy vấn cho cả trang thay vì một truy vấn mỗi ticket.
    Set<Long> linked =
        result.isEmpty()
            ? Set.of()
            : new HashSet<>(
                tickets.findLinkedAccountTicketIds(
                    result.getContent().stream().map(SupportTicket::getId).toList()));
    return PagedResponse.from(
        result.map(ticket -> AdminTicketResponse.from(ticket, linked.contains(ticket.getId()))));
  }

  @Transactional(readOnly = true)
  public TicketDetailResponse getDetail(BackOfficeActor actor, UUID ticketId) {
    SupportTicket ticket =
        visible(actor, tickets.findByPublicId(ticketId).orElseThrow(AdminTicketService::notFound));
    var history =
        events.findByTicketIdOrderByCreatedAtAscIdAsc(ticket.getId()).stream()
            .map(TicketEventResponse::from)
            .toList();
    return new TicketDetailResponse(response(ticket), history);
  }

  /** Nhận ticket ở hàng đợi; ghi người nhận. */
  @Transactional
  public AdminTicketResponse acknowledge(BackOfficeActor actor, UUID ticketId) {
    User actorUser = lockActiveActor(actor);
    SupportTicket ticket = lockVisible(actor, ticketId);
    requireTransition(ticket, TicketStatus.ACKNOWLEDGED);
    Instant now = clock.instant();
    ticket.acknowledge(actorUser, now);
    record(ticket, actorUser, TicketEventAction.ACKNOWLEDGED, null, now);
    return response(ticket);
  }

  @Transactional
  public AdminTicketResponse start(BackOfficeActor actor, UUID ticketId) {
    User actorUser = lockActiveActor(actor);
    SupportTicket ticket = lockHeld(actor, ticketId);
    requireTransition(ticket, TicketStatus.IN_PROGRESS);
    Instant now = clock.instant();
    ticket.start(now);
    record(ticket, actorUser, TicketEventAction.STARTED, null, now);
    return response(ticket);
  }

  /** Nhân viên chuyển ticket lên admin kèm lý do bắt buộc; mail báo admin sau khi commit. */
  @Transactional
  public AdminTicketResponse escalate(BackOfficeActor actor, UUID ticketId, String reason) {
    User actorUser = lockActiveActor(actor);
    SupportTicket ticket = lockHeld(actor, ticketId);
    if (ticket.getCategory().adminOnly()) {
      throw new ApiException(
          ErrorCode.INVALID_TICKET_TRANSITION, "Ticket is already handled by admins");
    }
    requireTransition(ticket, TicketStatus.ESCALATED);
    Instant now = clock.instant();
    String trimmed = reason.trim();
    ticket.escalate(trimmed, now);
    record(ticket, actorUser, TicketEventAction.ESCALATED, trimmed, now);
    mailer.ticketEscalated(
        ticket, (actorUser.getFirstName() + " " + actorUser.getLastName()).trim());
    return response(ticket);
  }

  /** Người giữ trả ticket về hàng đợi để người khác nhận. */
  @Transactional
  public AdminTicketResponse release(BackOfficeActor actor, UUID ticketId) {
    User actorUser = lockActiveActor(actor);
    SupportTicket ticket = lockHeld(actor, ticketId);
    requireTransition(ticket, TicketStatus.NEW);
    Instant now = clock.instant();
    ticket.release(now);
    record(ticket, actorUser, TicketEventAction.RELEASED, null, now);
    return response(ticket);
  }

  /**
   * Đóng ticket. Ticket đang xử lý do người giữ đóng; ticket đã chuyển admin do admin đóng ({@link
   * #lockVisible} đã chặn người không thấy hàng đợi admin).
   */
  @Transactional
  public AdminTicketResponse complete(
      BackOfficeActor actor, UUID ticketId, TicketOutcome outcome, String note) {
    User actorUser = lockActiveActor(actor);
    SupportTicket ticket = lockVisible(actor, ticketId);
    if (ticket.getStatus() != TicketStatus.ESCALATED) requireHolder(actor, ticket);
    requireTransition(ticket, TicketStatus.DONE);
    Instant now = clock.instant();
    String trimmed = note.trim();
    ticket.complete(actorUser, outcome, trimmed, now);
    record(ticket, actorUser, TicketEventAction.COMPLETED, outcome + ": " + trimmed, now);
    return response(ticket);
  }

  private static boolean seesAdminQueue(BackOfficeActor actor) {
    return actor.can(Permission.SUPPORT_TICKET_ADMIN_QUEUE);
  }

  /** Nhân viên được gán quyền xử lý việc của tài khoản cá nhân liên kết với nhân viên hay không. */
  private static boolean seesLinkedCases(BackOfficeActor actor) {
    return actor.can(Permission.LINKED_ACCOUNT_CASES);
  }

  private boolean isLinkedAccountCase(SupportTicket ticket) {
    return !tickets.findLinkedAccountTicketIds(List.of(ticket.getId())).isEmpty();
  }

  /**
   * Ticket admin-only, đã chuyển admin, hoặc liên quan tới tài khoản cá nhân của nhân viên: người
   * không có quyền tương ứng nhận 404 như thể ticket không tồn tại.
   */
  private SupportTicket visible(BackOfficeActor actor, SupportTicket ticket) {
    if (ticket.inAdminQueue() && !seesAdminQueue(actor)) throw notFound();
    if (!seesLinkedCases(actor) && isLinkedAccountCase(ticket)) throw notFound();
    return ticket;
  }

  private AdminTicketResponse response(SupportTicket ticket) {
    return AdminTicketResponse.from(ticket, isLinkedAccountCase(ticket));
  }

  private SupportTicket lockVisible(BackOfficeActor actor, UUID ticketId) {
    return visible(actor, tickets.findForUpdate(ticketId).orElseThrow(AdminTicketService::notFound));
  }

  /** Ticket phải đang được chính người này giữ; admin được thao tác thay. */
  private SupportTicket lockHeld(BackOfficeActor actor, UUID ticketId) {
    SupportTicket ticket = lockVisible(actor, ticketId);
    requireHolder(actor, ticket);
    return ticket;
  }

  private static void requireHolder(BackOfficeActor actor, SupportTicket ticket) {
    if (ticket.getStatus().isHeld()
        && !ticket.isHeldBy(actor.userId())
        && !seesAdminQueue(actor)) {
      throw new ApiException(ErrorCode.TICKET_HELD_BY_OTHER, "Ticket is held by another staff");
    }
  }

  private static void requireTransition(SupportTicket ticket, TicketStatus target) {
    if (!ticket.getStatus().canTransitionTo(target))
      throw new ApiException(
          ErrorCode.INVALID_TICKET_TRANSITION,
          "Cannot move ticket from " + ticket.getStatus() + " to " + target);
  }

  private static ApiException notFound() {
    return new ApiException(ErrorCode.TICKET_NOT_FOUND, "Ticket was not found");
  }

  /**
   * Khóa đọc dòng user của người thao tác <em>trước</em> khi khóa ticket, rồi kiểm tra tài khoản
   * còn hoạt động. Vô hiệu hóa nhân viên khóa ghi cùng dòng này rồi mới trả ticket về hàng đợi, nên
   * một thao tác nhận ticket chạy song song hoặc xong trước (và ticket được trả lại), hoặc chờ rồi
   * bị từ chối. Thứ tự khóa luôn là user rồi ticket nên không gây deadlock.
   */
  private User lockActiveActor(BackOfficeActor actor) {
    User user =
        users
            .findByIdForShare(actor.userId())
            .orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND, "User is unavailable"));
    if (user.isLocked()) throw new ApiException(ErrorCode.ACCOUNT_LOCKED);
    return user;
  }

  /**
   * Trả mọi ticket {@code staff} đang giữ về hàng đợi khi nhân viên bị vô hiệu hóa. Lịch sử ghi
   * admin thực hiện. Caller phải đang khóa ghi dòng user của {@code staff}.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public int releaseAllHeldBy(User staff, User admin, Instant now) {
    List<SupportTicket> held = tickets.findHeldForUpdate(staff.getId());
    for (SupportTicket ticket : held) {
      ticket.release(now);
      record(ticket, admin, TicketEventAction.RELEASED, "Nhân viên giữ ticket đã bị vô hiệu hóa", now);
    }
    return held.size();
  }

  private void record(
      SupportTicket ticket, User actor, TicketEventAction action, String note, Instant now) {
    events.save(new TicketEvent(ticket, actor, action, note, now));
  }
}
