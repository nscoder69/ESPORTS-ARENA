package com.esports.dto.arena;

import com.esports.entity.ArenaAdvancementType;
import com.esports.entity.ArenaMatchMode;
import com.esports.entity.ArenaShuffleStrategy;
import com.esports.entity.ArenaStatus;
import com.esports.entity.ArenaTeamType;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
public class ArenaDto {
    private UUID id;
    private String name;
    private String description;
    private String posterUrl;
    private ArenaTeamType teamType;
    private ArenaStatus status;
    private ArenaMatchMode matchMode;
    private ArenaAdvancementType advancementType;
    private BigDecimal entryFee;
    private BigDecimal prizePool;
    private Integer minLevel;
    private Integer minTeams;
    private Integer maxTeams;
    private Integer matchesPerTeam;
    private Integer lobbySize;
    private Integer finalistCount;
    private Integer totalRounds;
    private Integer currentRoundNo;
    private Integer restGapMinutes;
    private ArenaShuffleStrategy shuffleStrategy;
    private ArenaScoringConfig scoringConfig;
    private ArenaEliminationRules eliminationRules;
    private LocalDateTime regOpenAt;
    private LocalDateTime regCloseAt;
    private Long registeredTeamCount;
    private Long activeTeamCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Boolean isUserRegistered;
    private UUID myArenaTeamId;
    private String myTeamStatus;
    private Integer myEliminatedInRound;
}
