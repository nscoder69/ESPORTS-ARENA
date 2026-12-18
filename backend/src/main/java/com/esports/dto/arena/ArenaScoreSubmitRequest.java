package com.esports.dto.arena;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
public class ArenaScoreSubmitRequest {
    private UUID forfeitTeamId;
    private String editReason;
    private Boolean verifyImmediately = true;
    private List<TeamScoreEntry> results;

    @Data
    public static class TeamScoreEntry {
        private UUID arenaTeamId;
        private Integer placement;
        private Integer kills = 0;
        private Integer roundsWon = 0;
        private Boolean deciderWinner = false;
        private Boolean isForfeit = false;
        private BigDecimal bonusPoints = BigDecimal.ZERO;
        private String screenshotUrl;
    }
}
