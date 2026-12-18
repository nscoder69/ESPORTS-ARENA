package com.esports.dto.arena;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ArenaPlayerMatchViewDto {
    private Boolean registered;
    private ArenaTeamDto myTeam;
    private ArenaStandingDto myStanding;
    private Boolean eliminated;
    private Integer eliminatedInRound;
    private Integer currentRoundNo;
    private List<ArenaMatchDto> myMatches;
    private ArenaMatchDto activeMatch;
}
