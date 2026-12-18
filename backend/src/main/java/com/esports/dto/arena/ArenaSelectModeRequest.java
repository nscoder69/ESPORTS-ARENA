package com.esports.dto.arena;

import com.esports.entity.ArenaAdvancementType;
import com.esports.entity.ArenaMatchMode;
import com.esports.entity.ArenaShuffleStrategy;
import lombok.Data;

@Data
public class ArenaSelectModeRequest {
    private ArenaMatchMode matchMode;
    private ArenaAdvancementType advancementType;
    private Integer matchesPerTeam;
    private Integer lobbySize;
    private Integer finalistCount;
    private Integer totalRounds;
    private Integer restGapMinutes;
    private ArenaShuffleStrategy shuffleStrategy;
    private ArenaScoringConfig scoringConfig;
    private ArenaEliminationRules eliminationRules;
}
