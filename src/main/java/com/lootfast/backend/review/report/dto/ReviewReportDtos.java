package com.lootfast.backend.review.report.dto;

import com.lootfast.backend.review.dto.ReviewResponses.ManagedReview;
import com.lootfast.backend.review.report.entity.ReviewReportAction;
import com.lootfast.backend.review.report.entity.ReviewReportReason;
import com.lootfast.backend.review.report.entity.ReviewReportStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ReviewReportDtos {

    private ReviewReportDtos() {
    }

    public record CreateReport(@NotNull ReviewReportReason reason, @Size(max = 500) String note) {
    }

    public record Resolve(@NotNull ReviewReportAction action, @Size(max = 500) String note) {
    }

    public record ReportResponse(UUID reviewId, ReviewReportReason reason, ReviewReportStatus status,
                                 Instant createdAt) {
    }

    public record ReportEntry(UUID reporterId, ReviewReportReason reason, String note, Instant createdAt) {
    }

    /** Một đánh giá bị báo cáo, gom mọi báo cáo cùng trạng thái. */
    public record ReportedReview(
            UUID reviewId,
            ManagedReview review,
            long reportCount,
            Map<ReviewReportReason, Long> reasons,
            Instant firstReportedAt,
            Instant lastReportedAt,
            List<ReportEntry> reports
    ) {
    }

    public record ResolveResponse(UUID reviewId, ReviewReportAction action, boolean reviewHidden,
                                  int resolvedReports) {
    }
}
