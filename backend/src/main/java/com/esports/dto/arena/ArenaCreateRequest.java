package com.esports.dto.arena;

import com.esports.entity.ArenaAdvancementType;
import com.esports.entity.ArenaMatchMode;
import com.esports.entity.ArenaShuffleStrategy;
import com.esports.entity.ArenaTeamType;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class ArenaCreateRequest {
    private String name;
    private String description;
    private String posterUrl;
    private ArenaTeamType teamType;
    private ArenaMatchMode matchMode;
    private ArenaAdvancementType advancementType = ArenaAdvancementType.ELIMINATION;
    private BigDecimal entryFee = BigDecimal.ZERO;
    private BigDecimal prizePool = BigDecimal.ZERO;
    private BigDecimal firstPrize = BigDecimal.ZERO;
    private BigDecimal secondPrize = BigDecimal.ZERO;
    private BigDecimal thirdPrize = BigDecimal.ZERO;
    private Integer minLevel = 1;
    private Integer minTeams = 2;
    private Integer maxTeams;
    private Integer matchesPerTeam;
    private Integer lobbySize;
    private Integer finalistCount;
    private Integer totalRounds;
    private Integer restGapMinutes = 10;
    private ArenaShuffleStrategy shuffleStrategy = ArenaShuffleStrategy.RANDOM;
    private ArenaScoringConfig scoringConfig;
    private ArenaEliminationRules eliminationRules;
    private LocalDateTime regOpenAt;
    private LocalDateTime regCloseAt;
    private LocalDateTime startAt;
    private Boolean publishNow = false;
}
