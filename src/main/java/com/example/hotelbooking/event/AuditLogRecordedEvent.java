package com.example.hotelbooking.event;

public record AuditLogRecordedEvent(
        Long auditId,
        Long actorId,
        String action,
        String entityType,
        String entityId,
        String traceId) {
}
