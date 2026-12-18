package com.esports.dto.arena;

import com.esports.entity.ArenaTeamStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class ArenaTeamDto {
    private UUID id;
    private UUID arenaId;
    private UUID sourceTeamId;
    private UUID captainId;
    private String captainName;
    private String teamName;
    private String inviteCode;
    private ArenaTeamStatus status;
    private String paymentStatus;
    private BigDecimal entryFeePaid;
    private Integer eliminatedInRound;
    private Integer seed;
    private Integer unpairedCount;
    private Integer fillerCount;
    private Integer challengeCount;
    private Boolean hasBeenChallenged;
    private List<ArenaMemberDto> members;
    private LocalDateTime createdAt;
}
