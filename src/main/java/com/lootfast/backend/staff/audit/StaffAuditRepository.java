package com.lootfast.backend.staff.audit;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StaffAuditRepository extends JpaRepository<StaffAuditEntry, UUID> {

  /** {@code actorUserId = null}: toàn bộ log. */
  @Query(
      """
      select e from StaffAuditEntry e
      where (:actorUserId is null or e.actorUserId = :actorUserId)
      """)
  Page<StaffAuditEntry> search(@Param("actorUserId") Long actorUserId, Pageable pageable);
}
