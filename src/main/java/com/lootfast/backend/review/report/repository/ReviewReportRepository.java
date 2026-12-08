package com.lootfast.backend.review.report.repository;

import com.lootfast.backend.review.report.entity.ReviewReport;
import com.lootfast.backend.review.report.entity.ReviewReportAction;
import com.lootfast.backend.review.report.entity.ReviewReportStatus;
import com.lootfast.backend.user.entity.User;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReviewReportRepository extends JpaRepository<ReviewReport, Long> {

    boolean existsByReviewIdAndReporterId(Long reviewId, Long reporterId);

    interface ReviewGroup {
        Long getReviewId();

        long getReportCount();

        Instant getFirstReportedAt();

        Instant getLastReportedAt();
    }

    /** Mỗi dòng là một đánh giá có báo cáo ở trạng thái đã chọn; đánh giá bị báo cáo gần nhất lên đầu. */
    @Query(value = """
            select r.review.id as reviewId, count(r) as reportCount,
                   min(r.createdAt) as firstReportedAt, max(r.createdAt) as lastReportedAt
            from ReviewReport r
            where r.status = :status
            group by r.review.id
            order by max(r.createdAt) desc, r.review.id desc
            """,
            countQuery = "select count(distinct r.review.id) from ReviewReport r where r.status = :status")
    Page<ReviewGroup> groupByReview(@Param("status") ReviewReportStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "reporter")
    @Query("""
            select r from ReviewReport r
            where r.status = :status and r.review.id in :reviewIds
            order by r.createdAt desc, r.id desc
            """)
    List<ReviewReport> findForReviews(@Param("status") ReviewReportStatus status,
                                      @Param("reviewIds") Collection<Long> reviewIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update ReviewReport r
            set r.status = com.lootfast.backend.review.report.entity.ReviewReportStatus.RESOLVED,
                r.resolvedAt = :now, r.resolvedBy = :admin, r.resolution = :action, r.resolutionNote = :note
            where r.review.id = :reviewId
              and r.status = com.lootfast.backend.review.report.entity.ReviewReportStatus.OPEN
            """)
    int resolveOpen(@Param("reviewId") Long reviewId, @Param("admin") User admin,
                    @Param("action") ReviewReportAction action, @Param("note") String note,
                    @Param("now") Instant now);
}
