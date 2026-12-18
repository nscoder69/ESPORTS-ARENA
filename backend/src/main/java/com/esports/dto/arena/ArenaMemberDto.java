package com.esports.dto.arena;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
public class ArenaMemberDto {
    private UUID userId;
    private String gameName;
    private String freeFireUid;
    private Integer gameLevel;
    private String avatarUrl;
    private String memberRole;
    private LocalDateTime joinedAt;
}
