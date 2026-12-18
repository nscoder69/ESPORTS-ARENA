package com.esports.service;

import com.esports.dto.arena.*;
import com.esports.entity.*;
import com.esports.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ArenaAuditService {

    private final ArenaAuditLogRepository auditLogRepository;
    private final ArenaTeamMemberRepository teamMemberRepository;
    private final ArenaMatchParticipantRepository matchParticipantRepository;
    private final ArenaMatchResultRepository matchResultRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public User verifyAdmin(String email) {
        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        User admin = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        String role = admin.getRole() != null ? admin.getRole().getName() : null;
        if (!"ROLE_ADMIN".equals(role) && !"ROLE_SUPER_ADMIN".equals(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin privileges required");
        }
        if ("ROLE_ADMIN".equals(role)
                && !admin.hasPermission("MANAGE_TOURNAMENTS")
                && !admin.hasPermission("MANAGE_ARENAS")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access Denied: Missing tournament/arena management permission");
        }
        return admin;
    }

    public boolean isAdminOrNull(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        return userRepository.findByEmail(email)
                .map(user -> {
                    String role = user.getRole() != null ? user.getRole().getName() : null;
                    return "ROLE_SUPER_ADMIN".equals(role)
                            || ("ROLE_ADMIN".equals(role)
                            && (user.hasPermission("MANAGE_TOURNAMENTS") || user.hasPermission("MANAGE_ARENAS")));
                })
                .orElse(false);
    }

    public void log(Arena arena, User actor, String action, Object beforeObj, Object afterObj, String reason) {
        if (arena == null) return;
        ArenaAuditLog entry = new ArenaAuditLog();
        entry.setArena(arena);
        entry.setActor(actor);
        entry.setActorEmail(actor != null ? actor.getEmail() : "SYSTEM");
        entry.setAction(action);
        entry.setBeforeJson(toJson(beforeObj));
        entry.setAfterJson(toJson(afterObj));
        entry.setReason(reason);
        auditLogRepository.save(entry);
    }

    public List<ArenaAuditLogDto> getAuditLogs(UUID arenaId, String adminEmail) {
        verifyAdmin(adminEmail);
        return auditLogRepository.findByArenaIdOrderByCreatedAtDesc(arenaId).stream()
                .map(a -> ArenaAuditLogDto.builder()
                        .id(a.getId())
                        .arenaId(arenaId)
                        .actorEmail(a.getActorEmail())
                        .action(a.getAction())
                        .beforeJson(a.getBeforeJson())
                        .afterJson(a.getAfterJson())
                        .reason(a.getReason())
                        .createdAt(a.getCreatedAt())
                        .build())
                .collect(Collectors.toList());
    }

    public String toJson(Object value) {
        if (value == null) return null;
        if (value instanceof String str) return str;
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("Failed to serialize audit payload", e);
            return String.valueOf(value);
        }
    }

    public ArenaScoringConfig parseScoringConfig(String json) {
        if (json == null || json.isBlank()) {
            return ArenaScoringConfig.defaults();
        }
        try {
            ArenaScoringConfig cfg = objectMapper.readValue(json, ArenaScoringConfig.class);
            if (cfg.getPlacementPoints() == null || cfg.getPlacementPoints().isEmpty()) {
                cfg.setPlacementPoints(ArenaScoringConfig.defaultPlacementTable());
            }
            return cfg;
        } catch (Exception e) {
            log.warn("Invalid scoring_config_json, using defaults", e);
            return ArenaScoringConfig.defaults();
        }
    }

    public ArenaEliminationRules parseEliminationRules(String json) {
        if (json == null || json.isBlank()) {
            return ArenaEliminationRules.defaults();
        }
        try {
            return objectMapper.readValue(json, ArenaEliminationRules.class);
        } catch (Exception e) {
            log.warn("Invalid rules_json, using defaults", e);
            return ArenaEliminationRules.defaults();
        }
    }

    public ArenaTeamDto mapTeamDto(ArenaTeam team, boolean includeInviteCode) {
        List<ArenaMemberDto> members = teamMemberRepository.findByArenaTeamId(team.getId()).stream()
                .map(m -> ArenaMemberDto.builder()
                        .userId(m.getUser().getId())
                        .gameName(m.getUser().getGameName())
                        .freeFireUid(m.getUser().getFreeFireUid())
                        .gameLevel(m.getUser().getGameLevel())
                        .avatarUrl(m.getUser().getAvatarUrl())
                        .memberRole(m.getMemberRole())
                        .joinedAt(m.getJoinedAt())
                        .build())
                .collect(Collectors.toList());

        return ArenaTeamDto.builder()
                .id(team.getId())
                .arenaId(team.getArena().getId())
                .sourceTeamId(team.getSourceTeam() != null ? team.getSourceTeam().getId() : null)
                .captainId(team.getCaptain() != null ? team.getCaptain().getId() : null)
                .captainName(team.getCaptain() != null ? team.getCaptain().getGameName() : null)
                .teamName(team.getTeamName())
                .inviteCode(includeInviteCode ? team.getInviteCode() : null)
                .status(team.getStatus())
                .paymentStatus(team.getPaymentStatus())
                .entryFeePaid(team.getEntryFeePaid())
                .eliminatedInRound(team.getEliminatedInRound())
                .seed(team.getSeed())
                .unpairedCount(team.getUnpairedCount())
                .fillerCount(team.getFillerCount())
                .challengeCount(team.getChallengeCount())
                .hasBeenChallenged(team.getHasBeenChallenged())
                .members(members)
                .createdAt(team.getCreatedAt())
                .build();
    }

    public ArenaMatchDto mapMatchDto(ArenaMatch match, boolean includeRoomCredentials) {
        List<ArenaMatchParticipant> participants = matchParticipantRepository.findByMatchIdOrderBySlotNoAsc(match.getId());
        List<ArenaMatchResult> results = matchResultRepository.findByMatchIdAndIsDeletedFalse(match.getId());

        List<ArenaMatchDto.ParticipantSlotDto> slotDtos = participants.stream()
                .map(p -> ArenaMatchDto.ParticipantSlotDto.builder()
                        .arenaTeamId(p.getArenaTeam().getId())
                        .teamName(p.getArenaTeam().getTeamName())
                        .slotNo(p.getSlotNo())
                        .teamStatus(p.getArenaTeam().getStatus().name())
                        .build())
                .collect(Collectors.toList());

        List<ArenaMatchResultDto> resultDtos = results.stream()
                .map(r -> ArenaMatchResultDto.builder()
                        .id(r.getId())
                        .matchId(match.getId())
                        .arenaTeamId(r.getArenaTeam().getId())
                        .teamName(r.getArenaTeam().getTeamName())
                        .placement(r.getPlacement())
                        .kills(r.getKills())
                        .roundsWon(r.getRoundsWon())
                        .deciderWinner(r.getDeciderWinner())
                        .isBooyah(r.getIsBooyah())
                        .isForfeit(r.getIsForfeit())
                        .bonusPoints(r.getBonusPoints())
                        .points(r.getPoints())
                        .countsForStandings(r.getCountsForStandings())
                        .screenshotUrl(r.getScreenshotUrl())
                        .verifiedByEmail(r.getVerifiedBy() != null ? r.getVerifiedBy().getEmail() : null)
                        .verifiedAt(r.getVerifiedAt())
                        .editReason(r.getEditReason())
                        .build())
                .collect(Collectors.toList());

        return ArenaMatchDto.builder()
                .id(match.getId())
                .arenaId(match.getArena().getId())
                .roundId(match.getRound().getId())
                .roundNo(match.getRound().getRoundNo())
                .lobbyNo(match.getLobbyNo())
                .matchKind(match.getMatchKind())
                .teamAId(match.getTeamA() != null ? match.getTeamA().getId() : null)
                .teamAName(match.getTeamA() != null ? match.getTeamA().getTeamName() : null)
                .teamBId(match.getTeamB() != null ? match.getTeamB().getId() : null)
                .teamBName(match.getTeamB() != null ? match.getTeamB().getTeamName() : null)
                .countsForTeamId(match.getCountsForTeam() != null ? match.getCountsForTeam().getId() : null)
                .countsForTeamName(match.getCountsForTeam() != null ? match.getCountsForTeam().getTeamName() : null)
                .winnerId(match.getWinner() != null ? match.getWinner().getId() : null)
                .winnerName(match.getWinner() != null ? match.getWinner().getTeamName() : null)
                .roomId(includeRoomCredentials ? match.getRoomId() : null)
                .roomPassword(includeRoomCredentials ? match.getRoomPassword() : null)
                .scheduledAt(match.getScheduledAt())
                .isSchedulePublished(Boolean.TRUE.equals(match.getIsSchedulePublished()))
                .status(match.getStatus())
                .disputeReason(match.getDisputeReason())
                .forfeitTeamId(match.getForfeitTeamId())
                .participants(slotDtos)
                .results(resultDtos)
                .build();
    }

    public void applyPrizeAndCompletionFields(Arena arena, List<ArenaTeam> teams, ArenaDto.ArenaDtoBuilder builder) {
        Map<UUID, String> namesById = teams.stream()
                .collect(Collectors.toMap(ArenaTeam::getId, ArenaTeam::getTeamName, (a, b) -> a));

        UUID w1 = arena.getWinnerTeamId();
        if (w1 == null && arena.getStatus() == ArenaStatus.ARENA_COMPLETED) {
            w1 = teams.stream()
                    .filter(t -> t.getStatus() == ArenaTeamStatus.CHAMPION)
                    .map(ArenaTeam::getId)
                    .findFirst()
                    .orElse(null);
        }
        UUID w2 = arena.getSecondPlaceTeamId();
        UUID w3 = arena.getThirdPlaceTeamId();

        LocalDateTime effectiveCompletedAt = arena.getStatus() == ArenaStatus.ARENA_COMPLETED
                ? (arena.getCompletedAt() != null ? arena.getCompletedAt() : arena.getUpdatedAt())
                : null;
        Long completedAtEpochMs = effectiveCompletedAt != null
                ? effectiveCompletedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : null;
        boolean hiddenFromHome = effectiveCompletedAt != null
                && Duration.between(effectiveCompletedAt, LocalDateTime.now()).toSeconds() >= 12 * 3600L;

        builder.startAt(arena.getStartAt())
                .firstPrize(arena.getFirstPrize())
                .secondPrize(arena.getSecondPrize())
                .thirdPrize(arena.getThirdPrize())
                .prizesDistributed(Boolean.TRUE.equals(arena.getPrizesDistributed()))
                .winnerTeamId(w1)
                .winnerTeamName(w1 != null ? namesById.get(w1) : null)
                .secondPlaceTeamId(w2)
                .secondPlaceTeamName(w2 != null ? namesById.get(w2) : null)
                .thirdPlaceTeamId(w3)
                .thirdPlaceTeamName(w3 != null ? namesById.get(w3) : null)
                .completedAt(effectiveCompletedAt)
                .completedAtEpochMs(completedAtEpochMs)
                .hiddenFromHome(hiddenFromHome);
    }

    public Optional<ArenaMatch> findLatestScheduledMatchForTeam(UUID arenaTeamId) {
        if (arenaTeamId == null) return Optional.empty();
        return matchParticipantRepository.findByArenaTeamId(arenaTeamId).stream()
                .map(ArenaMatchParticipant::getMatch)
                .filter(m -> m != null
                        && !Boolean.TRUE.equals(m.getIsDeleted())
                        && m.getRound() != null
                        && !Boolean.TRUE.equals(m.getRound().getIsDeleted())
                        && Boolean.TRUE.equals(m.getIsSchedulePublished())
                        && m.getScheduledAt() != null)
                .max(Comparator
                        .comparingInt((ArenaMatch m) -> m.getRound().getRoundNo())
                        .thenComparing(ArenaMatch::getScheduledAt));
    }
}
