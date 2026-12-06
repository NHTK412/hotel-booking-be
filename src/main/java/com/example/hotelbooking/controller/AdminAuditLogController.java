package com.example.hotelbooking.controller;

import java.time.LocalDateTime;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.hotelbooking.dto.audit.AuditLogResponseDTO;
import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.service.AuditLogService;
import com.example.hotelbooking.util.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "14. Nhật Ký Kiểm Toán (Admin Audit Logs)", description = "API tra cứu nhật ký kiểm toán bất biến (append-only) dành riêng cho Quản trị viên")
@RestController
@RequestMapping("/admin/audit-logs")
@RequiredArgsConstructor
public class AdminAuditLogController {

    private final AuditLogService auditLogService;

    @Operation(summary = "Tra cứu Audit Logs (Chỉ Admin)", description = "Hỗ trợ lọc theo actorId, action, entityType và khoảng thời gian (ISO-8601)")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<AuditLogResponseDTO>>> searchAuditLogs(
            @RequestParam(required = false) Long actorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        PagedResponse<AuditLogResponseDTO> data = auditLogService.searchAuditLogs(
                actorId, action, entityType, from, to, page, size);
        return ResponseEntity.ok(new ApiResponse<>(true, "Lấy nhật ký kiểm toán thành công", data));
    }
}
