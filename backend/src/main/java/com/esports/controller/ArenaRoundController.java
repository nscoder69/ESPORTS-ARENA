package com.esports.controller;

import com.esports.dto.arena.*;
import com.esports.entity.ArenaAdvancementType;
import com.esports.entity.ArenaMatchMode;
import com.esports.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/arenas")
@RequiredArgsConstructor
public class ArenaRoundController {

    private final ArenaCalculatorService calculatorService;
    private final ArenaShuffleService shuffleService;
    private final ArenaScoringService scoringService;
    private final ArenaEliminationService eliminationService;
    private final ArenaService arenaService;
    private final RealtimeEventPublisher realtimeEventPublisher;

    @GetMapping("/{id}/preview")
    public ResponseEntity<ArenaRoundPreviewDto> previewSchedule(
            @PathVariable UUID id,
            @RequestParam(required = false) ArenaMatchMode matchMode,
            @RequestParam(required = false) ArenaAdvancementType advancementType,
            @RequestParam(required = false) Integer matchesPerTeam,
            @RequestParam(required = false) Integer lobbySize,
            @RequestParam(required = false) Integer totalRounds,
            Authentication authentication) {
        return ResponseEntity.ok(calculatorService.previewSchedule(
                id, matchMode, advancementType, matchesPerTeam, lobbySize, totalRounds, authentication.getName()));
    }

    @PostMapping("/{id}/select-mode")
    public ResponseEntity<ArenaDto> selectMode(
            @PathVariable UUID id,
            @RequestBody ArenaSelectModeRequest request,
            Authentication authentication) {
        calculatorService.selectMode(id, request, authentication.getName());
        ArenaDto dto = arenaService.getArenaById(id, authentication.getName());
        realtimeEventPublisher.publishArenaUpdate(id, "ARENA_MODE_SELECTED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        return ResponseEntity.ok(dto);
    }

    @PostMapping("/{id}/rounds/generate")
    public ResponseEntity<ArenaRoundDto> generateNextRound(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        Long seed = null;
        if (body != null && body.get("seed") != null && !String.valueOf(body.get("seed")).isBlank()) {
            seed = Long.parseLong(String.valueOf(body.get("seed")));
        }
        boolean forceTieBreaker = body != null && Boolean.TRUE.equals(body.get("forceTieBreaker"));
        return ResponseEntity.ok(shuffleService.generateNextRound(id, seed, authentication.getName(), forceTieBreaker));
    }

    @PostMapping("/{id}/playoffs/configure")
    public ResponseEntity<ArenaDto> configurePlayoffs(
            @PathVariable UUID id,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        boolean enabled = body != null && Boolean.TRUE.equals(body.get("playoffsEnabled"));
        String tieBreakerMode = body != null && body.get("tieBreakerMode") != null
                ? String.valueOf(body.get("tieBreakerMode"))
                : "STATS_FIRST";
        return ResponseEntity.ok(eliminationService.configurePlayoffs(id, enabled, tieBreakerMode, authentication.getName()));
    }

    @GetMapping("/public/{id}/rounds")
    public ResponseEntity<List<ArenaRoundDto>> getRoundsPublic(
            @PathVariable UUID id,
            Authentication authentication) {
        String email = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(eliminationService.getRounds(id, email));
    }

    @GetMapping("/{id}/my-match")
    public ResponseEntity<ArenaPlayerMatchViewDto> getMyMatch(
            @PathVariable UUID id,
            Authentication authentication) {
        return ResponseEntity.ok(eliminationService.getPlayerMatchView(id, authentication.getName()));
    }

    @GetMapping("/{id}/leaderboard")
    public ResponseEntity<List<ArenaStandingDto>> getLeaderboard(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "OVERALL") String view,
            @RequestParam(required = false) Integer roundNo) {
        return ResponseEntity.ok(scoringService.getLeaderboard(id, view, roundNo));
    }

    @PostMapping("/matches/{matchId}/room")
    public ResponseEntity<ArenaMatchDto> updateRoomCredentials(
            @PathVariable UUID matchId,
            @RequestBody Map<String, String> body,
            Authentication authentication) {
        String rawScheduled = body != null ? body.get("scheduledAt") : null;
        LocalDateTime scheduledAt = rawScheduled != null && !rawScheduled.isBlank()
                ? LocalDateTime.parse(rawScheduled)
                : null;
        return ResponseEntity.ok(scoringService.updateMatchRoom(
                matchId,
                body != null ? body.get("roomId") : null,
                body != null ? body.get("roomPassword") : null,
                scheduledAt,
                authentication.getName()));
    }

    @PostMapping("/matches/{matchId}/results")
    public ResponseEntity<ArenaMatchDto> submitResults(
            @PathVariable UUID matchId,
            @RequestBody ArenaScoreSubmitRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(scoringService.submitMatchResults(matchId, request, authentication.getName()));
    }

    @PostMapping("/matches/{matchId}/verify")
    public ResponseEntity<ArenaMatchDto> verifyMatch(
            @PathVariable UUID matchId,
            Authentication authentication) {
        return ResponseEntity.ok(scoringService.verifyMatch(matchId, authentication.getName()));
    }

    @PostMapping("/matches/{matchId}/dispute")
    public ResponseEntity<ArenaMatchDto> disputeMatch(
            @PathVariable UUID matchId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        return ResponseEntity.ok(scoringService.disputeMatch(
                matchId, body != null ? body.get("reason") : null, authentication.getName()));
    }

    @PostMapping("/matches/{matchId}/forfeit")
    public ResponseEntity<ArenaMatchDto> forfeitTeam(
            @PathVariable UUID matchId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        String rawTeamId = body != null ? body.get("forfeitTeamId") : null;
        if (rawTeamId == null || rawTeamId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "forfeitTeamId is required");
        }
        UUID teamId = UUID.fromString(rawTeamId);
        return ResponseEntity.ok(scoringService.forfeitTeam(matchId, teamId, body.get("reason"), authentication.getName()));
    }

    @PostMapping("/rounds/{roundId}/complete")
    public ResponseEntity<AdvancementProposalDto> completeRound(
            @PathVariable UUID roundId,
            Authentication authentication) {
        return ResponseEntity.ok(eliminationService.completeRound(roundId, authentication.getName()));
    }

    @PostMapping("/rounds/{roundId}/advancement/confirm")
    public ResponseEntity<ArenaDto> confirmAdvancement(
            @PathVariable UUID roundId,
            @RequestBody(required = false) AdvancementConfirmRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(eliminationService.confirmAdvancement(roundId, request, authentication.getName()));
    }

    @PostMapping("/rounds/{roundId}/rollback")
    public ResponseEntity<ArenaDto> rollbackRound(
            @PathVariable UUID roundId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        return ResponseEntity.ok(eliminationService.rollbackRound(
                roundId, body != null ? body.get("reason") : null, authentication.getName()));
    }
}
