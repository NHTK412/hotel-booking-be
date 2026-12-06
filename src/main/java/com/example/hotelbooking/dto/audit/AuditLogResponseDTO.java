package com.example.hotelbooking.dto.audit;

import java.time.LocalDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogResponseDTO {
    private Long auditId;
    private Long actorId;
    private String actorRole;
    private String action;
    private String entityType;
    private String entityId;
    private String beforeState;
    private String afterState;
    private String traceId;
    private String ipAddress;
    private LocalDateTime createdAt;
}
