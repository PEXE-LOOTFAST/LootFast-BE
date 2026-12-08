package com.lootfast.backend.review.report.controller;

import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.common.response.PagedResponse;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.CreateReport;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ReportResponse;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ReportedReview;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.Resolve;
import com.lootfast.backend.review.report.dto.ReviewReportDtos.ResolveResponse;
import com.lootfast.backend.review.report.entity.ReviewReportStatus;
import com.lootfast.backend.review.report.service.ReviewReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Review reports", description = "Báo cáo đánh giá vi phạm và kiểm duyệt")
public class ReviewReportController {

    private final ReviewReportService service;

    public ReviewReportController(ReviewReportService service) {
        this.service = service;
    }

    @PostMapping("/reviews/{reviewId}/reports")
    @Operation(summary = "Báo cáo một đánh giá công khai",
            description = "reason: SPAM, OFFENSIVE, FALSE_INFORMATION, PERSONAL_INFORMATION, OTHER."
                    + " Báo cáo lần 2 trả 409 ALREADY_REPORTED; báo cáo đánh giá của chính mình trả 409"
                    + " REVIEW_NOT_ALLOWED; đánh giá không tồn tại hoặc đã ẩn trả 404 REVIEW_NOT_FOUND.")
    public ApiResponse<ReportResponse> report(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID reviewId,
            @Valid @RequestBody CreateReport request
    ) {
        return ApiResponse.success(service.report(jwt.getSubject(), reviewId, request));
    }

    @GetMapping("/admin/review-reports")
    @PreAuthorize("hasAuthority('PERM_REVIEW_MODERATE')")
    @Operation(summary = "Danh sách đánh giá bị báo cáo, gom theo đánh giá kèm số lượt báo cáo",
            description = "status mặc định OPEN; đánh giá bị báo cáo gần nhất lên đầu.")
    public ApiResponse<PagedResponse<ReportedReview>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "OPEN") ReviewReportStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size
    ) {
        return ApiResponse.success(service.list(jwt.getSubject(), status, page, size));
    }

    @PostMapping("/admin/review-reports/{reviewId}/resolve")
    @PreAuthorize("hasAuthority('PERM_REVIEW_MODERATE')")
    @Operation(summary = "Xử lý mọi báo cáo OPEN của một đánh giá",
            description = "HIDE_REVIEW ẩn đánh giá (ghi lịch sử kiểm duyệt, note làm lý do) rồi đóng báo cáo;"
                    + " DISMISS chỉ đóng báo cáo.")
    public ApiResponse<ResolveResponse> resolve(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID reviewId,
            @Valid @RequestBody Resolve request
    ) {
        return ApiResponse.success(service.resolve(jwt.getSubject(), reviewId, request.action(), request.note()));
    }
}
