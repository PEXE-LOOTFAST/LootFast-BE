package com.lootfast.backend.support.service;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.security.BackOfficeActor;
import com.lootfast.backend.security.Permission;
import com.lootfast.backend.support.dto.TicketDetailResponse;
import com.lootfast.backend.support.dto.TicketEventResponse;
import com.lootfast.backend.support.dto.TicketResponse;
import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketEvent;
import com.lootfast.backend.support.entity.TicketEventAction;
import com.lootfast.backend.support.entity.TicketStatus;
import com.lootfast.backend.support.repository.SupportTicketRepository;
import com.lootfast.backend.support.repository.TicketEventRepository;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Back-office phân loại, quyết định và đóng ticket (070); mọi thao tác ghi lịch sử bất biến (074).
 *
 * <p>Ticket thuộc {@link TicketCategory#ADMIN_ONLY} chỉ hiện với người có {@link
 * Permission#SUPPORT_TICKET_ADMIN_QUEUE}. Người khác nhận 404 như thể ticket không tồn tại, để
 * nhân viên không biết có khiếu nại nào về mình.
 */
@Service
public class AdminTicketService {
  private final SupportTicketRepository tickets;
  private final TicketEventRepository events;
  private final UserRepository users;
  private final Clock clock;

  public AdminTicketService(
      SupportTicketRepository tickets,
      TicketEventRepository events,
      UserRepository users,
      Clock clock) {
    this.tickets = tickets;
    this.events = events;
    this.users = users;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PagedResponse<TicketResponse> list(
      BackOfficeActor actor, TicketStatus status, int page, int size) {
    var pageable =
        PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
    Page<SupportTicket> result;
    if (seesAdminQueue(actor)) {
      result = status == null ? tickets.findAllWithRefs(pageable) : tickets.findByStatus(status, pageable);
    } else {
      result =
          status == null
              ? tickets.findByCategoryNotIn(TicketCategory.ADMIN_ONLY, pageable)
              : tickets.findByStatusAndCategoryNotIn(status, TicketCategory.ADMIN_ONLY, pageable);
    }
    return PagedResponse.from(result.map(TicketResponse::from));
  }

  @Transactional(readOnly = true)
  public TicketDetailResponse getDetail(BackOfficeActor actor, UUID ticketId) {
    SupportTicket ticket = requireTicket(actor, ticketId);
    var history =
        events.findByTicketIdOrderByCreatedAtAscIdAsc(ticket.getId()).stream()
            .map(TicketEventResponse::from)
            .toList();
    return new TicketDetailResponse(TicketResponse.from(ticket), history);
  }

  @Transactional
  public TicketResponse review(BackOfficeActor actor, UUID ticketId) {
    SupportTicket ticket = requireTransitionable(actor, ticketId, TicketStatus.IN_REVIEW);
    Instant now = clock.instant();
    ticket.markInReview(now);
    record(ticket, actor, TicketEventAction.STATUS_CHANGED, null, now);
    return TicketResponse.from(ticket);
  }

  @Transactional
  public TicketResponse resolve(BackOfficeActor actor, UUID ticketId, String note) {
    SupportTicket ticket = requireTransitionable(actor, ticketId, TicketStatus.RESOLVED);
    Instant now = clock.instant();
    ticket.resolve(note, now);
    record(ticket, actor, TicketEventAction.RESOLVED, note, now);
    return TicketResponse.from(ticket);
  }

  @Transactional
  public TicketResponse reject(BackOfficeActor actor, UUID ticketId, String note) {
    SupportTicket ticket = requireTransitionable(actor, ticketId, TicketStatus.REJECTED);
    Instant now = clock.instant();
    ticket.reject(note, now);
    record(ticket, actor, TicketEventAction.REJECTED, note, now);
    return TicketResponse.from(ticket);
  }

  @Transactional
  public TicketResponse close(BackOfficeActor actor, UUID ticketId) {
    SupportTicket ticket = requireTransitionable(actor, ticketId, TicketStatus.CLOSED);
    Instant now = clock.instant();
    ticket.close(now);
    record(ticket, actor, TicketEventAction.CLOSED, null, now);
    return TicketResponse.from(ticket);
  }

  private static boolean seesAdminQueue(BackOfficeActor actor) {
    return actor.can(Permission.SUPPORT_TICKET_ADMIN_QUEUE);
  }

  private SupportTicket requireTicket(BackOfficeActor actor, UUID ticketId) {
    return tickets
        .findByPublicId(ticketId)
        .filter(ticket -> !ticket.getCategory().adminOnly() || seesAdminQueue(actor))
        .orElseThrow(() -> new ApiException(ErrorCode.TICKET_NOT_FOUND, "Ticket was not found"));
  }

  private SupportTicket requireTransitionable(
      BackOfficeActor actor, UUID ticketId, TicketStatus target) {
    SupportTicket ticket = requireTicket(actor, ticketId);
    if (!ticket.getStatus().canTransitionTo(target))
      throw new ApiException(
          ErrorCode.INVALID_TICKET_TRANSITION,
          "Cannot move ticket from " + ticket.getStatus() + " to " + target);
    return ticket;
  }

  private void record(
      SupportTicket ticket,
      BackOfficeActor actor,
      TicketEventAction action,
      String note,
      Instant now) {
    User actorRef = users.getReferenceById(actor.userId());
    events.save(new TicketEvent(ticket, actorRef, action, note, now));
  }
}
