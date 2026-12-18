package com.esports.dto.arena;

import com.esports.entity.ArenaMatchKind;
import com.esports.entity.ArenaMatchStatus;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class ArenaMatchDto {
    private UUID id;
    private UUID arenaId;
    private UUID roundId;
    private Integer roundNo;
    private Integer lobbyNo;
    private ArenaMatchKind matchKind;
    private UUID teamAId;
    private String teamAName;
    private UUID teamBId;
    private String teamBName;
    private UUID countsForTeamId;
    private String countsForTeamName;
    private UUID winnerId;
    private String winnerName;
    private String roomId;
    private String roomPassword;
    private LocalDateTime scheduledAt;
    private Boolean isSchedulePublished;
    private ArenaMatchStatus status;
    private String disputeReason;
    private UUID forfeitTeamId;
    private List<ParticipantSlotDto> participants;
    private List<ArenaMatchResultDto> results;

    @Data
    @Builder
    public static class ParticipantSlotDto {
        private UUID arenaTeamId;
        private String teamName;
        private Integer slotNo;
        private String teamStatus;
    }
}
