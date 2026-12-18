package com.esports.dto.arena;

import com.esports.entity.ArenaTeamStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
@Builder
public class ArenaStandingDto {
    private UUID arenaTeamId;
    private String teamName;
    private ArenaTeamStatus teamStatus;
    private Integer eliminatedInRound;
    private BigDecimal totalPoints;
    private Integer booyahs;
    private Integer kills;
    private Integer roundDiff;
    private Integer matchesPlayed;
    private Integer bestLastPlacement;
    private Integer teamRank;
    private Integer unpairedCount;
    private Integer fillerCount;
    private Integer challengeCount;
}
