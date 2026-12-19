package com.esports.dto.arena;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArenaPlayoffBracketDto {
    private Boolean enabled;
    private String tieBreakerMode;
    private String stage; // LEAGUE, TIE_BREAKER, TOP4_READY, STAGE_1, STAGE_2_WAITING, STAGE_3_SEMI, STAGE_4_FINAL, COMPLETED
    private Boolean hasCutoffPointsTie;
    private Boolean hasUnresolvedCutoffTie;
    private String cutoffTieSummary;
    private List<SeedSlot> seeds;
    private ArenaMatchDto qualifier1;   // #1 vs #2
    private ArenaMatchDto eliminator;   // #3 vs #4
    private ArenaMatchDto waitingMatch; // WT1 (Loser Q1) vs WT2 (Loser Elim)
    private ArenaMatchDto semiFinal;    // Winner(Elim) vs Winner(Waiting)
    private ArenaMatchDto grandFinal;   // Winner(Q1) vs Winner(Semi)
    private UUID wt1TeamId;
    private String wt1TeamName;
    private UUID wt2TeamId;
    private String wt2TeamName;
    private UUID thirdPlaceTeamId;
    private String thirdPlaceTeamName;
    private UUID fourthPlaceTeamId;
    private String fourthPlaceTeamName;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SeedSlot {
        private Integer seed;
        private UUID arenaTeamId;
        private String teamName;
    }
}
