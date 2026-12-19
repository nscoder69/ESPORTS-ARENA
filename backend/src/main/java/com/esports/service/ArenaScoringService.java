package com.esports.service;

import com.esports.dto.arena.ArenaScoreSubmitRequest;
import com.esports.dto.arena.ArenaScoringConfig;
import com.esports.dto.arena.ArenaStandingDto;
import com.esports.dto.arena.ArenaMatchDto;
import com.esports.entity.*;
import com.esports.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArenaScoringService {

    private final ArenaRepository arenaRepository;
    private final ArenaTeamRepository arenaTeamRepository;
    private final ArenaRoundRepository arenaRoundRepository;
    private final ArenaMatchRepository arenaMatchRepository;
    private final ArenaMatchParticipantRepository participantRepository;
    private final ArenaMatchResultRepository resultRepository;
    private final ArenaStandingRepository standingRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final ArenaAuditService auditService;

    @Transactional
    public ArenaMatchDto updateMatchRoom(
            UUID matchId,
            String roomId,
            String roomPassword,
            LocalDateTime scheduledAt,
            String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaMatch match = arenaMatchRepository.findByIdAndIsDeletedFalse(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));

        boolean hasRoom = roomId != null && !roomId.isBlank();
        boolean hasSchedule = scheduledAt != null;
        if (!hasRoom && !hasSchedule) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a Scheduled Time or Room ID to update");
        }
        Map<String, Object> before = Map.of(
                "roomId", String.valueOf(match.getRoomId()),
                "scheduledAt", String.valueOf(match.getScheduledAt())
        );

        if (hasRoom) {
            match.setRoomId(roomId.trim());
            match.setRoomPassword(roomPassword != null ? roomPassword.trim() : "");
        }
        if (hasSchedule) {
            match.setScheduledAt(scheduledAt);
            match.setIsSchedulePublished(true);
        }
        ArenaMatch saved = arenaMatchRepository.save(match);

        auditService.log(saved.getArena(), admin, hasRoom ? "MATCH_ROOM_UPDATED" : "MATCH_SCHEDULE_UPDATED", before,
                Map.of("matchId", matchId, "lobbyNo", saved.getLobbyNo(),
                        "roomId", String.valueOf(saved.getRoomId()),
                        "scheduledAt", String.valueOf(saved.getScheduledAt())), null);

        List<ArenaMatchParticipant> participants = participantRepository.findByMatchIdOrderBySlotNoAsc(matchId);
        for (ArenaMatchParticipant p : participants) {
            try {
                User captain = p.getArenaTeam().getCaptain();
                if (captain != null) {
                    if (hasRoom) {
                        notificationService.createNotification(
                                captain,
                                "Room Details: " + saved.getArena().getName() + " R" + saved.getRound().getRoundNo(),
                                "Lobby #" + saved.getLobbyNo() + " Room ID: " + saved.getRoomId()
                                        + (saved.getRoomPassword() == null || saved.getRoomPassword().isEmpty() ? "" : " | Password: " + saved.getRoomPassword()));
                    } else if (hasSchedule) {
                        notificationService.createNotification(
                                captain,
                                "Match Scheduled: " + saved.getArena().getName() + " R" + saved.getRound().getRoundNo(),
                                "Lobby #" + saved.getLobbyNo() + " is scheduled for " + saved.getScheduledAt()
                                        + ". Room ID & Password will be shared before match start.");
                    }
                }
            } catch (Exception ignored) {}
        }

        ArenaMatchDto dto = auditService.mapMatchDto(saved, true);
        realtimeEventPublisher.publishArenaMatchRoomUpdate(saved.getArena().getId(), matchId, dto);
        return dto;
    }

    @Transactional
    public ArenaMatchDto submitMatchResults(UUID matchId, ArenaScoreSubmitRequest req, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaMatch match = arenaMatchRepository.findByIdAndIsDeletedFalse(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));
        Arena arena = arenaRepository.findByIdForUpdate(match.getArena().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (match.getRound().getStatus() == ArenaRoundStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Rollback the completed round before modifying locked match scores");
        }
        if (req == null || req.getResults() == null || req.getResults().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Match result entries are required");
        }

        List<ArenaMatchParticipant> participants = participantRepository.findByMatchIdOrderBySlotNoAsc(matchId);
        Map<UUID, ArenaTeam> participantMap = participants.stream()
                .collect(Collectors.toMap(p -> p.getArenaTeam().getId(), ArenaMatchParticipant::getArenaTeam));
        for (ArenaScoreSubmitRequest.TeamScoreEntry entry : req.getResults()) {
            if (entry.getArenaTeamId() == null || !participantMap.containsKey(entry.getArenaTeamId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Score entry references a team not participating in this match: " + entry.getArenaTeamId());
            }
        }

        ArenaScoringConfig config = auditService.parseScoringConfig(
                match.getRound().getScoringSnapshotJson() != null
                        ? match.getRound().getScoringSnapshotJson()
                        : arena.getScoringConfigJson());

        Map<UUID, ArenaMatchResult> existingResults = resultRepository.findByMatchIdAndIsDeletedFalse(matchId)
                .stream()
                .collect(Collectors.toMap(r -> r.getArenaTeam().getId(), r -> r));
        String beforeJson = auditService.toJson(existingResults.values().stream()
                .map(r -> Map.of("team", r.getArenaTeam().getTeamName(), "points", r.getPoints(),
                        "placement", String.valueOf(r.getPlacement()), "kills", r.getKills(), "roundsWon", r.getRoundsWon()))
                .toList());

        boolean verifyNow = req.getVerifyImmediately() == null || Boolean.TRUE.equals(req.getVerifyImmediately());

        if (arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
            scoreClashSquadMatch(match, req, participantMap, existingResults, config, admin, verifyNow);
        } else {
            scoreFullMapMatch(match, req, participantMap, existingResults, config, admin, verifyNow);
        }

        match.setForfeitTeamId(req.getForfeitTeamId());
        match.setDisputeReason(null);
        match.setStatus(verifyNow ? ArenaMatchStatus.VERIFIED : ArenaMatchStatus.RESULTS_SUBMITTED);
        ArenaMatch saved = arenaMatchRepository.save(match);

        if (verifyNow) {
            recomputeStandings(arena.getId());
        }

        auditService.log(arena, admin,
                existingResults.isEmpty() ? "MATCH_RESULTS_SUBMITTED" : "MATCH_RESULTS_UPDATED",
                beforeJson,
                Map.of("matchId", matchId, "verified", verifyNow, "winnerId", String.valueOf(saved.getWinner() != null ? saved.getWinner().getId() : null)),
                req.getEditReason());

        ArenaMatchDto dto = auditService.mapMatchDto(saved, true);
        realtimeEventPublisher.publishArenaUpdate(arena.getId(), "ARENA_MATCH_UPDATED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_MATCH_UPDATED", dto);
        return dto;
    }

    @Transactional
    public ArenaMatchDto verifyMatch(UUID matchId, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaMatch match = arenaMatchRepository.findByIdAndIsDeletedFalse(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));
        List<ArenaMatchResult> results = resultRepository.findByMatchIdAndIsDeletedFalse(matchId);
        if (results.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Submit match scores before verifying");
        }

        LocalDateTime now = LocalDateTime.now();
        for (ArenaMatchResult r : results) {
            r.setVerifiedBy(admin);
            r.setVerifiedAt(now);
            resultRepository.save(r);
        }
        match.setDisputeReason(null);
        match.setStatus(ArenaMatchStatus.VERIFIED);
        ArenaMatch saved = arenaMatchRepository.save(match);

        recomputeStandings(saved.getArena().getId());
        auditService.log(saved.getArena(), admin, "MATCH_VERIFIED", null, Map.of("matchId", matchId), null);

        ArenaMatchDto dto = auditService.mapMatchDto(saved, true);
        realtimeEventPublisher.publishArenaUpdate(saved.getArena().getId(), "ARENA_MATCH_VERIFIED", dto);
        return dto;
    }

    @Transactional
    public ArenaMatchDto disputeMatch(UUID matchId, String reason, String userEmail) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dispute reason is required");
        }
        User actor = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        ArenaMatch match = arenaMatchRepository.findByIdAndIsDeletedFalse(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));
        if (match.getRound().getStatus() == ArenaRoundStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Round is already completed");
        }

        boolean isAdmin = auditService.isAdminOrNull(userEmail);
        if (!isAdmin) {
            List<ArenaMatchParticipant> ps = participantRepository.findByMatchIdOrderBySlotNoAsc(matchId);
            boolean isCaptainInMatch = ps.stream()
                    .anyMatch(p -> p.getArenaTeam().getCaptain() != null
                            && p.getArenaTeam().getCaptain().getId().equals(actor.getId()));
            if (!isCaptainInMatch) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only Admins or participating captains can flag a dispute");
            }
        }

        String beforeStatus = match.getStatus().name();
        match.setStatus(ArenaMatchStatus.DISPUTED);
        match.setDisputeReason(reason.trim());
        ArenaMatch saved = arenaMatchRepository.save(match);

        auditService.log(saved.getArena(), actor, "MATCH_DISPUTED", Map.of("status", beforeStatus),
                Map.of("matchId", matchId, "status", "DISPUTED"), reason.trim());

        ArenaMatchDto dto = auditService.mapMatchDto(saved, isAdmin);
        realtimeEventPublisher.publishAdminUpdate("ARENA_MATCH_DISPUTED", dto);
        realtimeEventPublisher.publishArenaUpdate(saved.getArena().getId(), "ARENA_MATCH_DISPUTED", dto);
        return dto;
    }

    @Transactional
    public ArenaMatchDto forfeitTeam(UUID matchId, UUID forfeitTeamId, String reason, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaMatch match = arenaMatchRepository.findByIdAndIsDeletedFalse(matchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Match not found"));
        if (match.getRound().getStatus() == ArenaRoundStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Round is already completed");
        }
        List<ArenaMatchParticipant> participants = participantRepository.findByMatchIdOrderBySlotNoAsc(matchId);
        boolean belongs = participants.stream().anyMatch(p -> p.getArenaTeam().getId().equals(forfeitTeamId));
        if (!belongs) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Forfeit team is not in this match");
        }

        ArenaScoreSubmitRequest req = new ArenaScoreSubmitRequest();
        req.setForfeitTeamId(forfeitTeamId);
        req.setEditReason(reason != null && !reason.isBlank() ? reason : "Admin declared team forfeit");
        req.setVerifyImmediately(true);

        ArenaScoringConfig csConfig = auditService.parseScoringConfig(
                match.getRound().getScoringSnapshotJson() != null
                        ? match.getRound().getScoringSnapshotJson()
                        : match.getArena().getScoringConfigJson());
        int forfeitWinRounds = isPointBasedClashSquad(match.getArena())
                ? CS_POINT_BASED_TARGET_ROUNDS
                : (csConfig.getCsTargetRounds() != null && csConfig.getCsTargetRounds() > 0
                        ? csConfig.getCsTargetRounds()
                        : CS_POINT_BASED_TARGET_ROUNDS);

        List<ArenaScoreSubmitRequest.TeamScoreEntry> entries = new ArrayList<>();
        int slotPlacement = 1;
        for (ArenaMatchParticipant p : participants) {
            ArenaScoreSubmitRequest.TeamScoreEntry entry = new ArenaScoreSubmitRequest.TeamScoreEntry();
            entry.setArenaTeamId(p.getArenaTeam().getId());
            if (p.getArenaTeam().getId().equals(forfeitTeamId)) {
                entry.setIsForfeit(true);
                entry.setRoundsWon(0);
                entry.setKills(0);
                entry.setPlacement(participants.size());
            } else {
                entry.setIsForfeit(false);
                if (match.getArena().getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
                    entry.setRoundsWon(forfeitWinRounds);
                    entry.setPlacement(1);
                } else {
                    entry.setPlacement(slotPlacement++);
                }
            }
            entries.add(entry);
        }
        req.setResults(entries);

        ArenaMatchDto dto = submitMatchResults(matchId, req, admin.getEmail());
        auditService.log(match.getArena(), admin, "MATCH_FORFEITED", null,
                Map.of("matchId", matchId, "forfeitTeamId", forfeitTeamId), req.getEditReason());
        return dto;
    }

    @Transactional
    public List<ArenaStandingDto> recomputeStandings(UUID arenaId) {
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);
        List<ArenaMatch> allMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);

        Map<UUID, ArenaMatch> verifiedMatchById = allMatches.stream()
                .filter(m -> m.getStatus() == ArenaMatchStatus.VERIFIED
                        && (m.getRound() == null || !Boolean.TRUE.equals(m.getRound().getIsDeleted())))
                .collect(Collectors.toMap(ArenaMatch::getId, m -> m));

        List<ArenaMatchResult> verifiedResults = verifiedMatchById.isEmpty()
                ? List.of()
                : resultRepository.findByMatchIdInAndIsDeletedFalse(verifiedMatchById.keySet());

        Map<UUID, List<ArenaMatchResult>> resultsByMatch = verifiedResults.stream()
                .collect(Collectors.groupingBy(r -> r.getMatch().getId()));
        Map<UUID, List<ArenaMatchResult>> countingResultsByTeam = new HashMap<>();
        for (ArenaMatchResult r : verifiedResults) {
            if (Boolean.TRUE.equals(r.getCountsForStandings())) {
                countingResultsByTeam.computeIfAbsent(r.getArenaTeam().getId(), k -> new ArrayList<>()).add(r);
            }
        }

        List<ArenaStanding> savedList = new ArrayList<>();
        for (ArenaTeam team : teams) {
            List<ArenaMatchResult> teamResults = countingResultsByTeam.getOrDefault(team.getId(), List.of());
            BigDecimal totalPts = BigDecimal.ZERO;
            int booyahs = 0;
            int kills = 0;
            int roundDiff = 0;
            Integer latestPlacement = null;
            int latestRoundNo = -1;

            for (ArenaMatchResult r : teamResults) {
                totalPts = totalPts.add(r.getPoints() != null ? r.getPoints() : BigDecimal.ZERO);
                if (Boolean.TRUE.equals(r.getIsBooyah())) booyahs++;
                kills += r.getKills() != null ? r.getKills() : 0;

                ArenaMatch m = verifiedMatchById.get(r.getMatch().getId());
                if (m != null && arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
                    int myRounds = r.getRoundsWon() != null ? r.getRoundsWon() : 0;
                    int oppRounds = resultsByMatch.getOrDefault(m.getId(), List.of()).stream()
                            .filter(or -> !or.getArenaTeam().getId().equals(team.getId()))
                            .mapToInt(or -> or.getRoundsWon() != null ? or.getRoundsWon() : 0)
                            .sum();
                    roundDiff += (myRounds - oppRounds);
                }

                int roundNo = m != null ? m.getRound().getRoundNo() : 0;
                if (r.getPlacement() != null && roundNo >= latestRoundNo) {
                    latestRoundNo = roundNo;
                    latestPlacement = r.getPlacement();
                }
            }

            ArenaStanding standing = standingRepository.findByArenaIdAndArenaTeamId(arenaId, team.getId())
                    .orElseGet(() -> {
                        ArenaStanding s = new ArenaStanding();
                        s.setArena(arena);
                        s.setArenaTeam(team);
                        return s;
                    });
            standing.setTotalPoints(totalPts.setScale(2, RoundingMode.HALF_UP));
            standing.setBooyahs(booyahs);
            standing.setKills(kills);
            standing.setRoundDiff(roundDiff);
            standing.setMatchesPlayed(teamResults.size());
            standing.setBestLastPlacement(latestPlacement);
            savedList.add(standingRepository.save(standing));
        }

        sortStandingsWithTieBreakers(savedList, verifiedMatchById.values());
        List<ArenaStandingDto> dtos = new ArrayList<>(savedList.size());
        for (int i = 0; i < savedList.size(); i++) {
            ArenaStanding s = savedList.get(i);
            s.setTeamRank(i + 1);
            standingRepository.save(s);
            dtos.add(mapStandingDto(s));
        }
        return dtos;
    }

    @Transactional(readOnly = true)
    public List<ArenaStandingDto> getLeaderboard(UUID arenaId, String view, Integer roundNo) {
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getStatus() == ArenaStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not published yet");
        }

        if ("ROUND".equalsIgnoreCase(view) && roundNo != null) {
            return computePerRoundStandings(arena, roundNo);
        }

        List<ArenaStanding> ordered = new ArrayList<>(standingRepository.findOrderedByArenaId(arenaId));
        List<ArenaMatch> verifiedMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId)
                .stream()
                .filter(m -> m.getStatus() == ArenaMatchStatus.VERIFIED)
                .toList();
        sortStandingsWithTieBreakers(ordered, verifiedMatches);
        return ordered.stream()
                .filter(s -> !"REMAINING".equalsIgnoreCase(view)
                        || s.getArenaTeam().getStatus() != ArenaTeamStatus.ELIMINATED)
                .map(this::mapStandingDto)
                .collect(Collectors.toList());
    }

    // ---- Internal Helpers ----

    private void scoreClashSquadMatch(
            ArenaMatch match,
            ArenaScoreSubmitRequest req,
            Map<UUID, ArenaTeam> participantMap,
            Map<UUID, ArenaMatchResult> existingResults,
            ArenaScoringConfig config,
            User admin,
            boolean verifyNow) {

        if (req.getResults().size() != 2 || participantMap.size() != 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Clash Squad match requires scores for both teams");
        }

        ArenaScoreSubmitRequest.TeamScoreEntry e1 = req.getResults().get(0);
        ArenaScoreSubmitRequest.TeamScoreEntry e2 = req.getResults().get(1);

        boolean e1Forfeit = Boolean.TRUE.equals(e1.getIsForfeit()) || Objects.equals(req.getForfeitTeamId(), e1.getArenaTeamId());
        boolean e2Forfeit = Boolean.TRUE.equals(e2.getIsForfeit()) || Objects.equals(req.getForfeitTeamId(), e2.getArenaTeamId());

        int r1 = e1.getRoundsWon() != null ? e1.getRoundsWon() : 0;
        int r2 = e2.getRoundsWon() != null ? e2.getRoundsWon() : 0;

        if (isPointBasedClashSquad(match.getArena())
                && (r1 < 0 || r1 > CS_POINT_BASED_TARGET_ROUNDS || r2 < 0 || r2 > CS_POINT_BASED_TARGET_ROUNDS)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Clash Squad (Point Based) rounds won must be between 0 and " + CS_POINT_BASED_TARGET_ROUNDS + ".");
        }

        boolean e1Wins;
        if (e1Forfeit && !e2Forfeit) {
            e1Wins = false;
        } else if (e2Forfeit && !e1Forfeit) {
            e1Wins = true;
        } else if (r1 != r2) {
            e1Wins = r1 > r2;
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Clash Squad match cannot end in a tie (" + r1 + "-" + r2 + "); enter the final Rounds Won for each team.");
        }

        ArenaTeam winner = participantMap.get(e1Wins ? e1.getArenaTeamId() : e2.getArenaTeamId());
        match.setWinner(winner);

        saveCsEntryResult(match, e1, e1Wins, e1Forfeit, participantMap.get(e1.getArenaTeamId()), existingResults, config, req.getEditReason(), admin, verifyNow);
        saveCsEntryResult(match, e2, !e1Wins, e2Forfeit, participantMap.get(e2.getArenaTeamId()), existingResults, config, req.getEditReason(), admin, verifyNow);
    }

    private void saveCsEntryResult(
            ArenaMatch match,
            ArenaScoreSubmitRequest.TeamScoreEntry entry,
            boolean isWinner,
            boolean isForfeit,
            ArenaTeam team,
            Map<UUID, ArenaMatchResult> existingResults,
            ArenaScoringConfig config,
            String editReason,
            User admin,
            boolean verifyNow) {

        int roundsWon = entry.getRoundsWon() != null ? Math.max(0, entry.getRoundsWon()) : 0;
        int kills = entry.getKills() != null ? Math.max(0, entry.getKills()) : 0;
        BigDecimal bonus = entry.getBonusPoints() != null ? entry.getBonusPoints() : BigDecimal.ZERO;

        BigDecimal basePoints;
        if (isForfeit) {
            basePoints = BigDecimal.ZERO;
        } else if (isWinner) {
            basePoints = nvl(config.getCsWinPoints(), new BigDecimal("2.00"));
        } else if (isPointBasedClashSquad(match.getArena())) {
            basePoints = resolveCsPointBasedLossPoints(roundsWon);
        } else {
            int closeThreshold = config.getCsCloseLossMinRounds() != null ? config.getCsCloseLossMinRounds() : 3;
            basePoints = roundsWon >= closeThreshold
                    ? nvl(config.getCsCloseLossPoints(), new BigDecimal("0.50"))
                    : nvl(config.getCsLossPoints(), BigDecimal.ZERO);
        }

        BigDecimal total = basePoints.add(bonus).setScale(2, RoundingMode.HALF_UP);
        boolean isLeague = match.getMatchKind() == null || match.getMatchKind().isLeagueMatch();
        boolean counts = isLeague && (match.getCountsForTeam() == null || match.getCountsForTeam().getId().equals(team.getId()));

        ArenaMatchResult res = existingResults.getOrDefault(team.getId(), new ArenaMatchResult());
        res.setMatch(match);
        res.setArenaTeam(team);
        res.setPlacement(isWinner ? 1 : 2);
        res.setKills(kills);
        res.setRoundsWon(roundsWon);
        res.setDeciderWinner(Boolean.TRUE.equals(entry.getDeciderWinner()));
        res.setIsBooyah(isWinner);
        res.setIsForfeit(isForfeit);
        res.setBonusPoints(bonus);
        res.setPoints(total);
        res.setCountsForStandings(counts);
        res.setScreenshotUrl(entry.getScreenshotUrl());
        res.setEditReason(editReason);
        if (verifyNow) {
            res.setVerifiedBy(admin);
            res.setVerifiedAt(LocalDateTime.now());
        }
        resultRepository.save(res);
    }

    private void scoreFullMapMatch(
            ArenaMatch match,
            ArenaScoreSubmitRequest req,
            Map<UUID, ArenaTeam> participantMap,
            Map<UUID, ArenaMatchResult> existingResults,
            ArenaScoringConfig config,
            User admin,
            boolean verifyNow) {

        Set<Integer> usedPlacements = new HashSet<>();
        ArenaTeam booyahTeam = null;

        for (ArenaScoreSubmitRequest.TeamScoreEntry entry : req.getResults()) {
            ArenaTeam team = participantMap.get(entry.getArenaTeamId());
            boolean isForfeit = Boolean.TRUE.equals(entry.getIsForfeit()) || Objects.equals(req.getForfeitTeamId(), team.getId());
            Integer placement = entry.getPlacement();
            if (!isForfeit) {
                if (placement == null || placement < 1) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid placement (>=1) required for " + team.getTeamName());
                }
                if (!usedPlacements.add(placement)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate placement #" + placement + " in Lobby #" + match.getLobbyNo());
                }
            }

            int kills = entry.getKills() != null ? Math.max(0, entry.getKills()) : 0;
            BigDecimal bonus = entry.getBonusPoints() != null ? entry.getBonusPoints() : BigDecimal.ZERO;
            boolean isBooyah = !isForfeit && placement != null && placement == 1;
            if (isBooyah) booyahTeam = team;

            BigDecimal points;
            if (isForfeit) {
                points = BigDecimal.ZERO;
            } else {
                BigDecimal placePts = config.getPlacementPoints().getOrDefault(placement, BigDecimal.ZERO);
                BigDecimal killPts = nvl(config.getKillPoints(), BigDecimal.ONE).multiply(BigDecimal.valueOf(kills));
                BigDecimal booyahPts = isBooyah ? nvl(config.getBooyahBonus(), BigDecimal.ZERO) : BigDecimal.ZERO;
                points = placePts.add(killPts).add(booyahPts).add(bonus);
            }

            ArenaMatchResult res = existingResults.getOrDefault(team.getId(), new ArenaMatchResult());
            res.setMatch(match);
            res.setArenaTeam(team);
            res.setPlacement(placement);
            res.setKills(kills);
            res.setRoundsWon(entry.getRoundsWon() != null ? entry.getRoundsWon() : 0);
            res.setDeciderWinner(false);
            res.setIsBooyah(isBooyah);
            res.setIsForfeit(isForfeit);
            res.setBonusPoints(bonus);
            res.setPoints(points.setScale(2, RoundingMode.HALF_UP));
            res.setCountsForStandings(true);
            res.setScreenshotUrl(entry.getScreenshotUrl());
            res.setEditReason(req.getEditReason());
            if (verifyNow) {
                res.setVerifiedBy(admin);
                res.setVerifiedAt(LocalDateTime.now());
            }
            resultRepository.save(res);
        }
        match.setWinner(booyahTeam);
    }

    private List<ArenaStandingDto> computePerRoundStandings(Arena arena, int roundNo) {
        ArenaRound round = arenaRoundRepository.findByArenaIdAndRoundNoAndIsDeletedFalse(arena.getId(), roundNo)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Round " + roundNo + " not found"));
        List<ArenaMatch> roundMatches = arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(round.getId());
        if (roundMatches.isEmpty()) return List.of();

        List<UUID> matchIds = roundMatches.stream().map(ArenaMatch::getId).toList();
        List<ArenaMatchResult> results = resultRepository.findByMatchIdInAndIsDeletedFalse(matchIds);
        Map<UUID, List<ArenaMatchResult>> resultsByMatch = results.stream()
                .collect(Collectors.groupingBy(r -> r.getMatch().getId()));

        Map<UUID, ArenaStandingDto> byTeam = new HashMap<>();
        for (ArenaMatchResult r : results) {
            if (!Boolean.TRUE.equals(r.getCountsForStandings())) continue;
            ArenaTeam team = r.getArenaTeam();
            ArenaStandingDto current = byTeam.getOrDefault(team.getId(), ArenaStandingDto.builder()
                    .arenaTeamId(team.getId())
                    .teamName(team.getTeamName())
                    .teamStatus(team.getStatus())
                    .eliminatedInRound(team.getEliminatedInRound())
                    .totalPoints(BigDecimal.ZERO)
                    .booyahs(0)
                    .kills(0)
                    .roundDiff(0)
                    .matchesPlayed(0)
                    .bestLastPlacement(r.getPlacement())
                    .unpairedCount(team.getUnpairedCount())
                    .fillerCount(team.getFillerCount())
                    .challengeCount(team.getChallengeCount())
                    .build());

            current.setTotalPoints(current.getTotalPoints().add(nvl(r.getPoints(), BigDecimal.ZERO)));
            current.setBooyahs(current.getBooyahs() + (Boolean.TRUE.equals(r.getIsBooyah()) ? 1 : 0));
            current.setKills(current.getKills() + (r.getKills() != null ? r.getKills() : 0));
            if (arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD && r.getMatch() != null) {
                int myRounds = r.getRoundsWon() != null ? r.getRoundsWon() : 0;
                int oppRounds = resultsByMatch.getOrDefault(r.getMatch().getId(), List.of()).stream()
                        .filter(or -> !or.getArenaTeam().getId().equals(team.getId()))
                        .mapToInt(or -> or.getRoundsWon() != null ? or.getRoundsWon() : 0)
                        .sum();
                current.setRoundDiff((current.getRoundDiff() != null ? current.getRoundDiff() : 0) + (myRounds - oppRounds));
            }
            current.setMatchesPlayed(current.getMatchesPlayed() + 1);
            if (r.getPlacement() != null && (current.getBestLastPlacement() == null || r.getPlacement() < current.getBestLastPlacement())) {
                current.setBestLastPlacement(r.getPlacement());
            }
            byTeam.put(team.getId(), current);
        }

        List<ArenaStandingDto> list = new ArrayList<>(byTeam.values());
        list.sort(Comparator
                .comparing(ArenaStandingDto::getTotalPoints, Comparator.reverseOrder())
                .thenComparing(ArenaStandingDto::getBooyahs, Comparator.reverseOrder())
                .thenComparing(ArenaStandingDto::getKills, Comparator.reverseOrder())
                .thenComparing(s -> s.getRoundDiff() != null ? s.getRoundDiff() : 0, Comparator.reverseOrder())
                .thenComparing(s -> s.getBestLastPlacement() != null ? s.getBestLastPlacement() : 9999));
        for (int i = 0; i < list.size(); i++) {
            list.get(i).setTeamRank(i + 1);
        }
        return list;
    }

    public static Comparator<ArenaStanding> standingComparator() {
        return Comparator
                .comparing((ArenaStanding s) -> s.getTotalPoints() != null ? s.getTotalPoints() : BigDecimal.ZERO, Comparator.reverseOrder())
                .thenComparingInt((ArenaStanding s) -> -(s.getBooyahs() != null ? s.getBooyahs() : 0))
                .thenComparingInt((ArenaStanding s) -> -(s.getKills() != null ? s.getKills() : 0))
                .thenComparingInt((ArenaStanding s) -> -(s.getRoundDiff() != null ? s.getRoundDiff() : 0))
                .thenComparingInt((ArenaStanding s) -> s.getBestLastPlacement() != null ? s.getBestLastPlacement() : 9999)
                .thenComparing(s -> s.getArenaTeam().getCreatedAt(), Comparator.nullsLast(Comparator.naturalOrder()));
    }

    /**
     * Sorts standings deterministically with Tie-Breaker Match wins and Head-to-Head bucket refinement
     * while preserving strict weak ordering for TimSort.
     */
    public static void sortStandingsWithTieBreakers(List<ArenaStanding> list, Collection<ArenaMatch> verifiedMatches) {
        if (list == null || list.size() <= 1) return;
        list.sort(Comparator
                .comparing((ArenaStanding s) -> s.getTotalPoints() != null ? s.getTotalPoints() : BigDecimal.ZERO, Comparator.reverseOrder())
                .thenComparingInt((ArenaStanding s) -> -(s.getBooyahs() != null ? s.getBooyahs() : 0))
                .thenComparingInt((ArenaStanding s) -> -(s.getKills() != null ? s.getKills() : 0)));

        int start = 0;
        while (start < list.size()) {
            int end = start + 1;
            while (end < list.size() && samePrimaryMetrics(list.get(start), list.get(end))) {
                end++;
            }
            if (end - start > 1) {
                List<ArenaStanding> bucket = list.subList(start, end);
                Set<UUID> bucketIds = bucket.stream()
                        .map(s -> s.getArenaTeam().getId())
                        .collect(Collectors.toSet());
                Map<UUID, Integer> tbWins = countMatchWinsWithinGroup(verifiedMatches, bucketIds, true);
                bucket.sort(Comparator
                        .comparingInt((ArenaStanding s) -> -tbWins.getOrDefault(s.getArenaTeam().getId(), 0))
                        .thenComparingInt((ArenaStanding s) -> -(s.getRoundDiff() != null ? s.getRoundDiff() : 0)));

                int subStart = 0;
                while (subStart < bucket.size()) {
                    ArenaStanding ref = bucket.get(subStart);
                    int refTb = tbWins.getOrDefault(ref.getArenaTeam().getId(), 0);
                    int refRd = ref.getRoundDiff() != null ? ref.getRoundDiff() : 0;
                    int subEnd = subStart + 1;
                    while (subEnd < bucket.size()) {
                        ArenaStanding next = bucket.get(subEnd);
                        int nextTb = tbWins.getOrDefault(next.getArenaTeam().getId(), 0);
                        int nextRd = next.getRoundDiff() != null ? next.getRoundDiff() : 0;
                        if (refTb != nextTb || refRd != nextRd) break;
                        subEnd++;
                    }
                    if (subEnd - subStart > 1) {
                        List<ArenaStanding> subBucket = bucket.subList(subStart, subEnd);
                        Set<UUID> subIds = subBucket.stream()
                                .map(s -> s.getArenaTeam().getId())
                                .collect(Collectors.toSet());
                        Map<UUID, Integer> h2hWins = countMatchWinsWithinGroup(verifiedMatches, subIds, false);
                        subBucket.sort(Comparator
                                .comparingInt((ArenaStanding s) -> -h2hWins.getOrDefault(s.getArenaTeam().getId(), 0))
                                .thenComparingInt((ArenaStanding s) -> s.getBestLastPlacement() != null ? s.getBestLastPlacement() : 9999)
                                .thenComparing(s -> s.getArenaTeam().getCreatedAt(), Comparator.nullsLast(Comparator.naturalOrder())));
                    }
                    subStart = subEnd;
                }
            }
            start = end;
        }
    }

    public static Map<UUID, Integer> countMatchWinsWithinGroup(
            Collection<ArenaMatch> verifiedMatches,
            Set<UUID> groupIds,
            boolean tieBreakerOnly) {
        Map<UUID, Integer> wins = new HashMap<>();
        if (verifiedMatches == null || groupIds == null || groupIds.size() < 2) {
            return wins;
        }
        for (ArenaMatch m : verifiedMatches) {
            if (m == null || m.getStatus() != ArenaMatchStatus.VERIFIED || m.getWinner() == null) continue;
            if (m.getTeamA() == null || m.getTeamB() == null) continue;
            ArenaMatchKind kind = m.getMatchKind();
            if (tieBreakerOnly) {
                if (kind != ArenaMatchKind.TIE_BREAKER) continue;
            } else {
                if (kind != null && !kind.isLeagueMatch()) continue;
                if (m.getCountsForTeam() != null && !m.getCountsForTeam().getId().equals(m.getWinner().getId())) continue;
            }
            UUID aId = m.getTeamA().getId();
            UUID bId = m.getTeamB().getId();
            UUID wId = m.getWinner().getId();
            if (groupIds.contains(aId) && groupIds.contains(bId) && groupIds.contains(wId)) {
                wins.merge(wId, 1, Integer::sum);
            }
        }
        return wins;
    }

    public static boolean samePrimaryMetrics(ArenaStanding a, ArenaStanding b) {
        if (a == null || b == null) return false;
        BigDecimal ptsA = a.getTotalPoints() != null ? a.getTotalPoints() : BigDecimal.ZERO;
        BigDecimal ptsB = b.getTotalPoints() != null ? b.getTotalPoints() : BigDecimal.ZERO;
        int booyahA = a.getBooyahs() != null ? a.getBooyahs() : 0;
        int booyahB = b.getBooyahs() != null ? b.getBooyahs() : 0;
        int killsA = a.getKills() != null ? a.getKills() : 0;
        int killsB = b.getKills() != null ? b.getKills() : 0;
        return ptsA.compareTo(ptsB) == 0 && booyahA == booyahB && killsA == killsB;
    }

    private static final int CS_POINT_BASED_TARGET_ROUNDS = 8;

    private boolean isPointBasedClashSquad(Arena arena) {
        return arena != null
                && arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD
                && arena.getAdvancementType() == ArenaAdvancementType.POINT_BASED;
    }

    private BigDecimal resolveCsPointBasedLossPoints(int roundsWon) {
        return switch (roundsWon) {
            case 4 -> new BigDecimal("0.20");
            case 5 -> new BigDecimal("0.30");
            case 6 -> new BigDecimal("0.40");
            case 7 -> new BigDecimal("0.50");
            default -> BigDecimal.ZERO;
        };
    }

    public ArenaStandingDto mapStandingDto(ArenaStanding s) {
        ArenaTeam team = s.getArenaTeam();
        return ArenaStandingDto.builder()
                .arenaTeamId(team.getId())
                .teamName(team.getTeamName())
                .teamStatus(team.getStatus())
                .eliminatedInRound(team.getEliminatedInRound())
                .totalPoints(s.getTotalPoints())
                .booyahs(s.getBooyahs())
                .kills(s.getKills())
                .roundDiff(s.getRoundDiff())
                .matchesPlayed(s.getMatchesPlayed())
                .bestLastPlacement(s.getBestLastPlacement())
                .teamRank(s.getTeamRank())
                .unpairedCount(team.getUnpairedCount())
                .fillerCount(team.getFillerCount())
                .challengeCount(team.getChallengeCount())
                .build();
    }

    private BigDecimal nvl(BigDecimal v, BigDecimal fallback) {
        return v != null ? v : fallback;
    }
}
