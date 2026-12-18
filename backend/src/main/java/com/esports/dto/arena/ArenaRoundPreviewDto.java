package com.esports.dto.arena;

import com.esports.entity.ArenaAdvancementType;
import com.esports.entity.ArenaMatchMode;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ArenaRoundPreviewDto {
    private Integer activeTeamCount;
    private ArenaMatchMode matchMode;
    private ArenaAdvancementType advancementType;
    private Integer lobbySize;
    private Integer matchesPerTeam;
    private Integer suggestedRounds;
    private Integer lobbiesPerRound;
    private Integer regularMatchesPerRound;
    private Boolean willHaveUnpairedTeam;
    private Boolean willCreateFillerMatch;
    private Boolean willCreateChallengeMatch;
    private List<Integer> lobbySizesPreview;
    private Integer estimatedDurationMinutes;
    private List<String> warnings;
}
