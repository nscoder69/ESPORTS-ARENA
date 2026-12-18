package com.esports.dto.arena;

import com.esports.entity.ArenaRoundStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class ArenaRoundDto {
    private UUID id;
    private UUID arenaId;
    private Integer roundNo;
    private ArenaRoundStatus status;
    private Long shuffleSeed;
    private Boolean finalLobby;
    private List<ArenaMatchDto> matches;
    private String proposedAdvancementJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
