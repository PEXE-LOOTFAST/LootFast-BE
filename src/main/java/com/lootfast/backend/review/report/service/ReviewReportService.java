package com.lootfast.backend.review.report.service;

import com.lootfast.backend.common.exception.ApiException;
import com.lootfast.backend.common.exception.ErrorCode;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.review.dto.ReviewResponses.ManagedReview;
import com.lootfast.backend.review.entity.StoreReview;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.CreateReport;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ReportEntry;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ReportResponse;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ReportedReview;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ResolveResponse;
import com.lootfast.backend.review.report.entity.ReviewReport;
import com.lootfast.backend.review.report.entity.ReviewReportAction;
import com.lootfast.backend.review.report.entity.ReviewReportReason;
import com.lootfast.backend.review.report.entity.ReviewReportStatus;
import com.lootfast.backend.review.report.repository.ReviewReportRepository;
import com.lootfast.backend.review.repository.StoreReviewRepository;
import com.lootfast.backend.review.service.StoreReviewService;
import com.lootfast.backend.user.entity.User;
import com.lootfast.backend.user.entity.UserRole;
import com.lootfast.backend.user.entity.UserStatus;
import com.lootfast.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Người dùng báo cáo đánh giá vi phạm; admin gom theo đánh giá và xử lý một lần. */
@Service
public class ReviewReportService {

    static final String DEFAULT_HIDE_REASON = "Ẩn do báo cáo vi phạm";

    private final ReviewReportRepository reports;
    private final StoreReviewRepository reviews;
    private final StoreReviewService reviewService;
    private final UserRepository users;
    private final Clock clock;

    public ReviewReportService(ReviewReportRepository reports, StoreReviewRepository reviews,
                               StoreReviewService reviewService, UserRepository users, Clock clock) {
        this.reports = reports;
        this.reviews = reviews;
        this.reviewService = reviewService;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(timeout = 5)
    public ReportResponse report(String subject, UUID reviewId, CreateReport request) {
        User reporter = actor(subject);
        StoreReview review = reviews.findByPublicId(reviewId)
                .filter(candidate -> !candidate.isHidden())
                .orElseThrow(() -> new ApiException(ErrorCode.REVIEW_NOT_FOUND));
        if (review.getBuyer().getId().equals(reporter.getId())) {
            throw new ApiException(ErrorCode.REVIEW_NOT_ALLOWED, "You cannot report your own review");
        }
        if (reports.existsByReviewIdAndReporterId(review.getId(), reporter.getId())) {
            throw alreadyReported();
        }
        ReviewReport saved;
        try {
            saved = reports.saveAndFlush(new ReviewReport(review, reporter, request.reason(),
                    normalize(request.note()), now()));
        } catch (DataIntegrityViolationException exception) {
            // Hai request đồng thời: unique (review_id, reporter_id) quyết định request nào thắng.
            throw alreadyReported();
        }
        return new ReportResponse(review.getPublicId(), saved.getReason(), saved.getStatus(), saved.getCreatedAt());
    }

    @Transactional(readOnly = true, timeout = 10)
    public PagedResponse<ReportedReview> list(String subject, ReviewReportStatus status, int page, int size) {
        admin(subject);
        if (page < 0 || size < 1 || size > 50) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Invalid pagination; size must be 1 to 50");
        }
        ReviewReportStatus effective = status == null ? ReviewReportStatus.OPEN : status;
        var groups = reports.groupByReview(effective, PageRequest.of(page, size));
        List<Long> ids = groups.getContent().stream().map(ReviewReportRepository.ReviewGroup::getReviewId).toList();
        Map<Long, StoreReview> byId = ids.isEmpty() ? Map.of() : reviews.findByIdIn(ids).stream()
                .collect(Collectors.toMap(StoreReview::getId, Function.identity()));
        Map<Long, List<ReviewReport>> entries = ids.isEmpty() ? Map.of() : reports.findForReviews(effective, ids)
                .stream().collect(Collectors.groupingBy(report -> report.getReview().getId(),
                        LinkedHashMap::new, Collectors.toList()));
        return PagedResponse.from(groups.map(group -> {
            List<ReviewReport> items = entries.getOrDefault(group.getReviewId(), List.of());
            Map<ReviewReportReason, Long> reasons = new EnumMap<>(ReviewReportReason.class);
            items.forEach(item -> reasons.merge(item.getReason(), 1L, Long::sum));
            StoreReview review = byId.get(group.getReviewId());
            return new ReportedReview(review.getPublicId(), ManagedReview.from(review), group.getReportCount(),
                    reasons, group.getFirstReportedAt(), group.getLastReportedAt(),
                    items.stream().map(item -> new ReportEntry(item.getReporter().getPublicId(), item.getReason(),
                            item.getNote(), item.getCreatedAt())).toList());
        }));
    }

    /**
     * HIDE_REVIEW dùng chung logic ẩn đánh giá + {@code ReviewModerationEvent}; cả hai hành động
     * đều đóng mọi báo cáo OPEN của đánh giá trong cùng transaction.
     */
    @Transactional(timeout = 5)
    public ResolveResponse resolve(String subject, UUID reviewId, ReviewReportAction action, String note) {
        User admin = admin(subject);
        StoreReview review = reviewService.lockForModeration(reviewId);
        String normalizedNote = normalize(note);
        if (action == ReviewReportAction.HIDE_REVIEW) {
            reviewService.moderate(admin, review, true, normalizedNote == null ? DEFAULT_HIDE_REASON : normalizedNote);
        }
        boolean hidden = review.isHidden();
        int resolved = reports.resolveOpen(review.getId(), admin, action, normalizedNote, now());
        return new ResolveResponse(reviewId, action, hidden, resolved);
    }

    private User actor(String subject) {
        User user = users.findById(userId(subject)).orElseThrow(() -> new ApiException(ErrorCode.USER_NOT_FOUND));
        if (user.isLocked()) {
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED);
        }
        if (user.getStatus() != UserStatus.VERIFIED) {
            throw new ApiException(ErrorCode.ACCOUNT_NOT_VERIFIED);
        }
        return user;
    }

    private User admin(String subject) {
        User admin = actor(subject);
        if (!admin.hasRole(UserRole.ADMIN)) {
            throw new ApiException(ErrorCode.ACCESS_DENIED);
        }
        return admin;
    }

    private static Long userId(String subject) {
        try {
            return Long.valueOf(subject);
        } catch (NumberFormatException | NullPointerException exception) {
            throw new ApiException(ErrorCode.USER_NOT_FOUND);
        }
    }

    private static ApiException alreadyReported() {
        return new ApiException(ErrorCode.ALREADY_REPORTED, "You have already reported this review");
    }

    private static String normalize(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
