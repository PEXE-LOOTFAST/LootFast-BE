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
   * chuyển admin.
   */
  @EntityGraph(attributePaths = {"order", "merchant", "merchant.user", "assignee"})
  @Query(
      """
      select t from SupportTicket t
      where (:status is null or t.status = :status)
        and (:adminQueue = true
             or (t.category not in :adminOnly
                 and t.status <> com.lootfast.backend.support.entity.TicketStatus.ESCALATED))
      """)
  Page<SupportTicket> findQueue(
      @Param("status") TicketStatus status,
      @Param("adminQueue") boolean adminQueue,
      @Param("adminOnly") Collection<TicketCategory> adminOnly,
      Pageable pageable);

  boolean existsByOrderIdAndCategory(Long orderId, TicketCategory category);
}
