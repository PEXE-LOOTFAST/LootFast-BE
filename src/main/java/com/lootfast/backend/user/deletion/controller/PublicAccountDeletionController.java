package com.lootfast.backend.user.deletion.controller;

import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.user.deletion.dto.AccountDeletionRequests.PublicCreate;
import com.lootfast.backend.user.deletion.dto.AccountDeletionRequests.PublicOtp;
import com.lootfast.backend.user.deletion.dto.PublicAccountDeletionResponse;
import com.lootfast.backend.user.deletion.service.AccountDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public/account-deletion")
@Tag(name = "Account deletion", description = "Người dùng yêu cầu xóa tài khoản (Google Play)")
public class PublicAccountDeletionController {

    private final AccountDeletionService service;

    public PublicAccountDeletionController(AccountDeletionService service) {
        this.service = service;
    }

    @PostMapping("/otp")
    @Operation(summary = "Gửi OTP xác nhận xóa tài khoản qua email (trang web, không cần đăng nhập)",
            description = "Luôn trả 202, kể cả khi email không tồn tại hoặc đã vượt giới hạn tần suất"
                    + " (60 giây giữa hai mã, tối đa 3 mã/15 phút mỗi email, 10 yêu cầu/giờ mỗi IP)."
                    + " OTP có hiệu lực 5 phút.")
    public ResponseEntity<ApiResponse<Map<String, String>>> otp(
            @Valid @RequestBody PublicOtp request,
            HttpServletRequest http
    ) {
        service.requestOtp(request.email(), http.getRemoteAddr());
        return ResponseEntity.accepted().body(ApiResponse.success(Map.of(
                "message", "If the account exists, a verification code has been sent.")));
    }

    @PostMapping("/requests")
    @Operation(summary = "Xác nhận OTP và tạo yêu cầu xóa tài khoản (trang web)",
            description = "OTP sai, hết hạn hoặc nhập sai quá 5 lần trả 400 OTP_INVALID. Đúng trả 202"
                    + " { status, dueAt }; đã có yêu cầu PENDING thì trả lại yêu cầu đó.")
    public ResponseEntity<ApiResponse<PublicAccountDeletionResponse>> create(
            @Valid @RequestBody PublicCreate request
    ) {
        return ResponseEntity.accepted().body(ApiResponse.success(
                service.requestViaWeb(request.email(), request.otp(), request.reason())));
    }
}
