package com.lootfast.backend.auth.controller;

import com.lootfast.backend.auth.dto.PasswordChangeRequest;
import com.lootfast.backend.auth.dto.SigninResponse;
import com.lootfast.backend.auth.password.PasswordChangeService;
import com.lootfast.backend.common.response.ApiResponse;
import com.lootfast.backend.security.PasswordChangeGate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Authentication")
@RestController
public class PasswordChangeController {
    private final PasswordChangeService service;

    public PasswordChangeController(PasswordChangeService service) {
        this.service = service;
    }

    @Operation(
            summary = "Đổi mật khẩu khi đã đăng nhập",
            description = "Bắt buộc ở lần đăng nhập đầu bằng mật khẩu tạm: trước khi đổi, mọi API khác"
                    + " trả 403 PASSWORD_CHANGE_REQUIRED. Đổi xong, các phiên cũ bị thu hồi và phản hồi"
                    + " trả cặp token mới.",
            security = @SecurityRequirement(name = "bearerAuth"))
    @PostMapping(PasswordChangeGate.CHANGE_PASSWORD_PATH)
    public ApiResponse<SigninResponse> change(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PasswordChangeRequest request) {
        return ApiResponse.success(service.change(Long.valueOf(jwt.getSubject()), request));
    }
}
