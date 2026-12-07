package com.lootfast.backend.user.deletion.repository;

import com.lootfast.backend.user.deletion.entity.AccountDeletionRequest;
import com.lootfast.backend.user.deletion.entity.AccountDeletionStatus;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountDeletionRequestRepository extends JpaRepository<AccountDeletionRequest, Long> {

    boolean existsByUserIdAndStatus(Long userId, AccountDeletionStatus status);

    Optional<AccountDeletionRequest> findByUserIdAndStatus(Long userId, AccountDeletionStatus status);

    Optional<AccountDeletionRequest> findFirstByUserIdOrderByRequestedAtDescIdDesc(Long userId);

    @EntityGraph(attributePaths = {"user", "handledBy"})
    Optional<AccountDeletionRequest> findByPublicId(UUID publicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AccountDeletionRequest r where r.publicId = :publicId")
    Optional<AccountDeletionRequest> findByPublicIdForUpdate(@Param("publicId") UUID publicId);

    @EntityGraph(attributePaths = "user")
    @Query("""
            select r from AccountDeletionRequest r
            where (:status is null or r.status = :status)
            """)
    Page<AccountDeletionRequest> search(@Param("status") AccountDeletionStatus status, Pageable pageable);
}
