package com.lootfast.backend.support.repository;

import com.lootfast.backend.support.entity.SupportTicket;
import com.lootfast.backend.support.entity.TicketCategory;
import com.lootfast.backend.support.entity.TicketStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, Long> {

  @EntityGraph(attributePaths = {"order", "merchant", "merchant.user"})
  Optional<SupportTicket> findByPublicIdAndReporterId(UUID publicId, Long reporterId);

  @EntityGraph(attributePaths = {"order", "merchant", "merchant.user"})
  Page<SupportTicket> findByReporterId(Long reporterId, Pageable pageable);

  @EntityGraph(attributePaths = {"order", "merchant", "merchant.user", "assignee"})
  Optional<SupportTicket> findByPublicId(UUID publicId);

  /**
   * Khóa dòng ticket trước khi đổi trạng thái, để hai người bấm "Nhận" cùng lúc không cùng giữ một
   * ticket: người thứ hai chờ, đọc lại trạng thái đã đổi và nhận lỗi chuyển trạng thái.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from SupportTicket t where t.publicId = :publicId")
  Optional<SupportTicket> findForUpdate(@Param("publicId") UUID publicId);

  /**
   * Hàng đợi back-office. Khi {@code adminQueue = false}, bỏ ticket loại admin-only và ticket đã
   * chuyển admin. Khi {@code linkedCases = false}, bỏ ticket liên quan tới tài khoản cá nhân đã
   * liên kết với nhân viên (người mở, chủ quán hoặc người mua của đơn).
   */
  @EntityGraph(attributePaths = {"order", "merchant", "merchant.user", "assignee"})
  @Query(
      """
      select t from SupportTicket t
      where (:status is null or t.status = :status)
        and (:adminQueue = true
             or (t.category not in :adminOnly
                 and t.status <> com.lootfast.backend.support.entity.TicketStatus.ESCALATED))
        and (:linkedCases = true or not exists (
             select 1 from StaffAccount s
             where s.linkedUser.id = t.reporter.id
                or s.linkedUser.id = (select m.user.id from MerchantProfile m where m.id = t.merchant.id)
                or s.linkedUser.id = (select o.buyer.id from CustomerOrder o where o.id = t.order.id)))
      """)
  Page<SupportTicket> findQueue(
      @Param("status") TicketStatus status,
      @Param("adminQueue") boolean adminQueue,
      @Param("linkedCases") boolean linkedCases,
      @Param("adminOnly") Collection<TicketCategory> adminOnly,
      Pageable pageable);

  /** Id các ticket (trong {@code ids}) liên quan tới tài khoản cá nhân đã liên kết với nhân viên. */
  @Query(
      """
      select t.id from SupportTicket t
      where t.id in :ids and exists (
             select 1 from StaffAccount s
             where s.linkedUser.id = t.reporter.id
                or s.linkedUser.id = (select m.user.id from MerchantProfile m where m.id = t.merchant.id)
                or s.linkedUser.id = (select o.buyer.id from CustomerOrder o where o.id = t.order.id))
      """)
  java.util.List<Long> findLinkedAccountTicketIds(@Param("ids") Collection<Long> ids);

  /** Ticket một người đang giữ, khóa để trả về hàng đợi. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      """
      select t from SupportTicket t
      where t.assignee.id = :assigneeId
        and t.status in (com.lootfast.backend.support.entity.TicketStatus.ACKNOWLEDGED,
                         com.lootfast.backend.support.entity.TicketStatus.IN_PROGRESS)
      order by t.id
      """)
  java.util.List<SupportTicket> findHeldForUpdate(@Param("assigneeId") Long assigneeId);

  boolean existsByOrderIdAndCategory(Long orderId, TicketCategory category);
}
