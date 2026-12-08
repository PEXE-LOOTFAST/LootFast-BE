package com.lootfast.backend.staff.repository;

import com.lootfast.backend.staff.entity.StaffAccount;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StaffAccountRepository extends JpaRepository<StaffAccount, Long> {

  @EntityGraph(attributePaths = {"user", "linkedUser"})
  @Query("select s from StaffAccount s")
  Page<StaffAccount> findAllWithUsers(Pageable pageable);

  @EntityGraph(attributePaths = {"user", "linkedUser"})
  @Query("select s from StaffAccount s where s.user.publicId = :publicId")
  Optional<StaffAccount> findByUserPublicId(@Param("publicId") UUID publicId);

  @EntityGraph(attributePaths = {"user", "linkedUser"})
  @Query("select s from StaffAccount s where s.userId = :userId")
  Optional<StaffAccount> findWithUsersByUserId(@Param("userId") Long userId);

  boolean existsByLinkedUserId(Long linkedUserId);
}
