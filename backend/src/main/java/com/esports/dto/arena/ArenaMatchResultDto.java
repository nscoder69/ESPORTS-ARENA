package com.esports.dto.arena;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
public class ArenaMatchResultDto {
    private UUID id;
    private UUID matchId;
    private UUID arenaTeamId;
    private String teamName;
    private Integer placement;
    private Integer kills;
    private Integer roundsWon;
    private Boolean deciderWinner;
    private Boolean isBooyah;
    private Boolean isForfeit;
    private BigDecimal bonusPoints;
    private BigDecimal points;
    private Boolean countsForStandings;
    private String screenshotUrl;
    private String verifiedByEmail;
    private LocalDateTime verifiedAt;
    private String editReason;
}
