package com.esports.dto.arena;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
public class ArenaAuditLogDto {
    private UUID id;
    private UUID arenaId;
    private String actorEmail;
    private String action;
    private String beforeJson;
    private String afterJson;
    private String reason;
    private LocalDateTime createdAt;
}
