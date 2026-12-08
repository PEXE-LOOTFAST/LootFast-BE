package com.lootfast.backend.review.report.entity;

import com.lootfast.backend.review.entity.StoreReview;
import com.lootfast.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

@Entity
@Table(name = "review_reports", uniqueConstraints = @UniqueConstraint(
        name = "uk_review_reports_review_reporter", columnNames = {"review_id", "reporter_id"}))
public class ReviewReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "review_id", nullable = false, updatable = false)
    private StoreReview review;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reporter_id", nullable = false, updatable = false)
    private User reporter;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, updatable = false)
    private ReviewReportReason reason;

    @Column(length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReviewReportStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by")
    private User resolvedBy;

    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private ReviewReportAction resolution;

    @Column(name = "resolution_note", length = 500)
    private String resolutionNote;

    protected ReviewReport() {
    }

    public ReviewReport(StoreReview review, User reporter, ReviewReportReason reason, String note, Instant now) {
        this.review = review;
        this.reporter = reporter;
        this.reason = reason;
        this.note = note;
        this.status = ReviewReportStatus.OPEN;
        this.createdAt = now;
    }

    public Long getId() {
        return id;
    }

    public StoreReview getReview() {
        return review;
    }

    public User getReporter() {
        return reporter;
    }

    public ReviewReportReason getReason() {
        return reason;
    }

    public String getNote() {
        return note;
    }

    public ReviewReportStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public ReviewReportAction getResolution() {
        return resolution;
    }

    public String getResolutionNote() {
        return resolutionNote;
    }
}
