package com.esports.dto.arena;

import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class AdvancementConfirmRequest {
    private List<UUID> advancingTeamIds;
    private List<UUID> eliminatedTeamIds;
    private UUID championTeamId;
    private Boolean completeArena = false;
    private String overrideReason;
}
