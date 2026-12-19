package com.esports.dto.arena;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdvancementProposalDto {
    private UUID arenaId;
    private UUID roundId;
    private Integer roundNo;
    private Boolean arenaCompletable;
    private Boolean finalLobbyNext;
    private UUID proposedChampionTeamId;
    private String proposedChampionTeamName;
    private List<CandidateTeamDto> advancingTeams;
    private List<CandidateTeamDto> eliminatedTeams;
    private String stageType; // LEAGUE_CONTINUE, TIE_BREAKER, TOP4_QUALIFICATION, PLAYOFF_STAGE_1..3, PLAYOFF_FINAL
    private Boolean tieBreakerRecommended;
    private List<UUID> tiedCandidateIds;
    private String tieBreakerNote;
    private String summary;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CandidateTeamDto {
        private UUID arenaTeamId;
        private String teamName;
        private Integer rank;
        private BigDecimal totalPoints;
        private Integer booyahs;
        private Integer kills;
        private BigDecimal roundPoints;
        private String reason;
    }
}
