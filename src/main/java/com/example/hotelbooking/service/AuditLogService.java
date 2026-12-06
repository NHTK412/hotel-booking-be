package com.example.hotelbooking.service;

import java.time.LocalDateTime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.example.hotelbooking.dto.audit.AuditLogResponseDTO;
import com.example.hotelbooking.dto.common.PagedResponse;
import com.example.hotelbooking.event.AuditLogRecordedEvent;
import com.example.hotelbooking.model.AuditLog;
import com.example.hotelbooking.repository.AuditLogRepository;
import com.example.hotelbooking.util.PaginationUtil;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);
    public static final boolean AUDIT_LOG_IMMUTABLE = true;

    private final AuditLogRepository auditLogRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public AuditLog record(
            Long actorId,
            String actorRole,
            String action,
            String entityType,
            String entityId,
            Object beforeState,
            Object afterState) {
        String traceId = resolveTraceId();
        String ipAddress = resolveClientIp();

        AuditLog entry = AuditLog.builder()
                .actorId(actorId)
                .actorRole(actorRole)
                .action(action)
                .entityType(entityType)
                .entityId(entityId)
                .beforeState(toJsonSafely(beforeState))
                .afterState(toJsonSafely(afterState))
                .traceId(traceId)
                .ipAddress(ipAddress)
                .build();

        AuditLog saved = auditLogRepository.save(entry);
        eventPublisher.publishEvent(new AuditLogRecordedEvent(
                saved.getAuditId(),
                saved.getActorId(),
                saved.getAction(),
                saved.getEntityType(),
                saved.getEntityId(),
                saved.getTraceId()));
        return saved;
    }

    @Transactional(readOnly = true)
    public PagedResponse<AuditLogResponseDTO> searchAuditLogs(
            Long actorId,
            String action,
            String entityType,
            LocalDateTime fromDate,
            LocalDateTime toDate,
            int page,
            int size) {
        Pageable pageable = PaginationUtil.of(page, size);
        String normalizedAction = (action != null && !action.isBlank()) ? action.trim() : null;
        String normalizedEntity = (entityType != null && !entityType.isBlank()) ? entityType.trim() : null;

        Page<AuditLogResponseDTO> result = auditLogRepository
                .searchAuditLogs(actorId, normalizedAction, normalizedEntity, fromDate, toDate, pageable)
                .map(this::toDto);
        return PagedResponse.from(result);
    }

    private String toJsonSafely(Object obj) {
        if (obj == null) {
            return null;
        }
        if (obj instanceof String s) {
            return s;
        }
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            log.warn("Không thể serialize trạng thái AuditLog sang JSON: {}", ex.getMessage());
            return null;
        }
    }

    private String resolveTraceId() {
        String mdcTrace = MDC.get("traceId");
        if (mdcTrace != null && !mdcTrace.isBlank()) {
            return mdcTrace;
        }
        HttpServletRequest req = currentRequest();
        if (req != null) {
            String headerTrace = req.getHeader("X-Trace-Id");
            if (headerTrace != null && !headerTrace.isBlank()) {
                return headerTrace;
            }
        }
        return null;
    }

    private String resolveClientIp() {
        HttpServletRequest req = currentRequest();
        if (req == null) {
            return null;
        }
        String forwarded = req.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }

    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            return servletAttrs.getRequest();
        }
        return null;
    }

    private AuditLogResponseDTO toDto(AuditLog a) {
        return AuditLogResponseDTO.builder()
                .auditId(a.getAuditId())
                .actorId(a.getActorId())
                .actorRole(a.getActorRole())
                .action(a.getAction())
                .entityType(a.getEntityType())
                .entityId(a.getEntityId())
                .beforeState(a.getBeforeState())
                .afterState(a.getAfterState())
                .traceId(a.getTraceId())
                .ipAddress(a.getIpAddress())
                .createdAt(a.getCreatedAt())
                .build();
    }
}
