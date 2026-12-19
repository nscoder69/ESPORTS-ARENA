package com.esports.service;

import com.esports.dto.arena.*;
import com.esports.entity.*;
import com.esports.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArenaEliminationService {

    private final ArenaRepository arenaRepository;
    private final ArenaTeamRepository arenaTeamRepository;
    private final ArenaTeamMemberRepository arenaTeamMemberRepository;
    private final ArenaRoundRepository arenaRoundRepository;
    private final ArenaMatchRepository arenaMatchRepository;
    private final ArenaMatchParticipantRepository participantRepository;
    private final ArenaMatchResultRepository resultRepository;
    private final ArenaStandingRepository standingRepository;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final NotificationService notificationService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final ArenaAuditService auditService;
    private final ArenaScoringService scoringService;
    private final ArenaShuffleService shuffleService;
    private final ArenaPlayoffService playoffService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public List<ArenaRoundDto> getRounds(UUID arenaId, String userEmail) {
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        boolean isAdmin = auditService.isAdminOrNull(userEmail);
        if (!isAdmin && (arena.getStatus() == ArenaStatus.DRAFT || arena.getStatus() == ArenaStatus.CANCELLED)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not available");
        }
        List<ArenaRound> rounds = arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arenaId);
        return rounds.stream().map(round -> {
            List<ArenaMatch> matches = arenaMatchRepository
                    .findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(round.getId());
            return ArenaRoundDto.builder()
                    .id(round.getId())
                    .arenaId(arenaId)
                    .roundNo(round.getRoundNo())
                    .status(round.getStatus())
                    .shuffleSeed(round.getShuffleSeed())
                    .finalLobby(round.getFinalLobby())
                    .matches(matches.stream().map(m -> auditService.mapMatchDto(m, isAdmin)).collect(Collectors.toList()))
                    .proposedAdvancementJson(isAdmin ? round.getProposedAdvancementJson() : null)
                    .createdAt(round.getCreatedAt())
                    .updatedAt(round.getUpdatedAt())
                    .build();
        }).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ArenaPlayerMatchViewDto getPlayerMatchView(UUID arenaId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        ArenaTeamMember membership = arenaTeamMemberRepository.findByArenaIdAndUserId(arenaId, user.getId()).orElse(null);
        if (membership == null || Boolean.TRUE.equals(membership.getArenaTeam().getIsDeleted())) {
            return ArenaPlayerMatchViewDto.builder().registered(false).build();
        }

        ArenaTeam myTeam = membership.getArenaTeam();
        boolean eliminated = myTeam.getStatus() == ArenaTeamStatus.ELIMINATED;
        boolean canSeeRoom = myTeam.getStatus() == ArenaTeamStatus.ACTIVE || myTeam.getStatus() == ArenaTeamStatus.FINALIST;

        List<ArenaMatchParticipant> participations = participantRepository.findByArenaTeamId(myTeam.getId());
        List<ArenaMatch> myMatches = participations.stream()
                .map(ArenaMatchParticipant::getMatch)
                .filter(m -> !Boolean.TRUE.equals(m.getIsDeleted()) && !Boolean.TRUE.equals(m.getRound().getIsDeleted()))
                .sorted(Comparator
                        .comparingInt((ArenaMatch m) -> m.getRound().getRoundNo()).reversed()
                        .thenComparingInt(ArenaMatch::getLobbyNo))
                .toList();

        List<ArenaMatchDto> matchDtos = myMatches.stream()
                .map(m -> {
                    boolean activeMatch = canSeeRoom && m.getRound().getStatus() == ArenaRoundStatus.IN_PROGRESS;
                    return auditService.mapMatchDto(m, activeMatch);
                })
                .collect(Collectors.toList());

        ArenaStandingDto myStanding = standingRepository.findByArenaIdAndArenaTeamId(arenaId, myTeam.getId())
                .map(scoringService::mapStandingDto)
                .orElse(null);

        Integer currentRound = arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arenaId)
                .map(ArenaRound::getRoundNo)
                .orElse(0);

        return ArenaPlayerMatchViewDto.builder()
                .registered(true)
                .myTeam(auditService.mapTeamDto(myTeam, true))
                .myStanding(myStanding)
                .eliminated(eliminated)
                .eliminatedInRound(myTeam.getEliminatedInRound())
                .currentRoundNo(currentRound)
                .myMatches(matchDtos)
                .activeMatch(matchDtos.isEmpty() ? null : matchDtos.get(0))
                .build();
    }

    @Transactional
    public AdvancementProposalDto completeRound(UUID roundId, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaRound round = arenaRoundRepository.findByIdAndIsDeletedFalse(roundId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Round not found"));
        Arena arena = arenaRepository.findByIdForUpdate(round.getArena().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (round.getStatus() == ArenaRoundStatus.COMPLETED) {
            return parseProposalOrBuild(arena, round);
        }

        List<ArenaMatch> matches = arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(roundId);
        List<ArenaMatch> unverified = matches.stream()
                .filter(m -> m.getStatus() != ArenaMatchStatus.VERIFIED)
                .toList();
        if (!unverified.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    unverified.size() + " match(es) are not yet VERIFIED (resolve all pending/disputed matches first).");
        }

        scoringService.recomputeStandings(arena.getId());

        AdvancementProposalDto proposal = buildProposal(arena, round, matches);
        round.setProposedAdvancementJson(auditService.toJson(proposal));
        round.setStatus(ArenaRoundStatus.COMPLETED);
        arenaRoundRepository.save(round);

        arena.setStatus(ArenaStatus.ROUND_COMPLETED);
        arenaRepository.save(arena);

        auditService.log(arena, admin, "ROUND_COMPLETED", Map.of("roundNo", round.getRoundNo()),
                Map.of("advancing", proposal.getAdvancingTeams().size(), "eliminated", proposal.getEliminatedTeams().size()), null);

        realtimeEventPublisher.publishArenaUpdate(arena.getId(), "ARENA_ROUND_COMPLETED",
                shuffleService.toRoundDto(round, matches));
        return proposal;
    }

    @Transactional
    public ArenaDto confirmAdvancement(UUID roundId, AdvancementConfirmRequest req, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaRound round = arenaRoundRepository.findByIdAndIsDeletedFalse(roundId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Round not found"));
        Arena arena = arenaRepository.findByIdForUpdate(round.getArena().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (round.getStatus() != ArenaRoundStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Complete round & verify matches before confirming advancement");
        }

        List<ArenaMatch> roundMatches = arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(roundId);
        AdvancementProposalDto proposed = parseProposalOrBuild(arena, round);
        Set<UUID> proposedAdvIds = proposed.getAdvancingTeams().stream()
                .map(AdvancementProposalDto.CandidateTeamDto::getArenaTeamId)
                .collect(Collectors.toSet());
        Set<UUID> proposedElimIds = proposed.getEliminatedTeams().stream()
                .map(AdvancementProposalDto.CandidateTeamDto::getArenaTeamId)
                .collect(Collectors.toSet());

        Set<UUID> chosenAdvIds = req != null && req.getAdvancingTeamIds() != null
                ? new LinkedHashSet<>(req.getAdvancingTeamIds())
                : proposedAdvIds;
        Set<UUID> chosenElimIds = req != null && req.getEliminatedTeamIds() != null
                ? new LinkedHashSet<>(req.getEliminatedTeamIds())
                : proposedElimIds;

        boolean isOverridden = !chosenAdvIds.equals(proposedAdvIds) || !chosenElimIds.equals(proposedElimIds);
        if (isOverridden && (req == null || req.getOverrideReason() == null || req.getOverrideReason().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Override reason is mandatory when altering automatic advancement/elimination results");
        }

        List<ArenaTeam> arenaTeams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId());
        Map<UUID, ArenaTeam> teamMap = arenaTeams.stream().collect(Collectors.toMap(ArenaTeam::getId, t -> t));

        boolean finishArena = req != null && req.getCompleteArena() != null
                ? Boolean.TRUE.equals(req.getCompleteArena())
                : (Boolean.TRUE.equals(proposed.getArenaCompletable())
                || (arena.getAdvancementType() == ArenaAdvancementType.ELIMINATION && chosenAdvIds.size() <= 1 && !chosenAdvIds.isEmpty()));

        boolean lockingTop4Playoffs = !finishArena && "TOP4_QUALIFICATION".equals(proposed.getStageType()) && chosenAdvIds.size() == 4;
        boolean lockingPlayoffSemiThird = "PLAYOFF_STAGE_3".equals(proposed.getStageType()) && chosenElimIds.size() == 1;

        UUID championId = req != null && req.getChampionTeamId() != null
                ? req.getChampionTeamId()
                : proposed.getProposedChampionTeamId();
        if (finishArena && championId == null) {
            championId = chosenAdvIds.stream().findFirst().orElseGet(() ->
                    standingRepository.findOrderedByArenaId(arena.getId()).stream()
                            .map(s -> s.getArenaTeam().getId())
                            .findFirst().orElse(null));
        }

        int finalistCap = arena.getFinalistCount() != null ? arena.getFinalistCount() : arena.getLobbySize();
        boolean nextFinalLobby = !finishArena
                && arena.getAdvancementType() == ArenaAdvancementType.ELIMINATION
                && arena.getMatchMode() == ArenaMatchMode.FULL_MAP
                && chosenAdvIds.size() > 1
                && chosenAdvIds.size() <= finalistCap;

        for (UUID elimId : chosenElimIds) {
            ArenaTeam t = teamMap.get(elimId);
            if (t != null && !elimId.equals(championId)) {
                t.setStatus(ArenaTeamStatus.ELIMINATED);
                t.setEliminatedInRound(round.getRoundNo());
                arenaTeamRepository.save(t);
                if (lockingPlayoffSemiThird) {
                    arena.setThirdPlaceTeamId(t.getId());
                }
                safeNotify(t.getCaptain(),
                        "Arena Update: Eliminated in Round " + round.getRoundNo(),
                        "Your team '" + t.getTeamName() + "' was eliminated in Round " + round.getRoundNo()
                                + " of '" + arena.getName() + "'. Standings remain visible.");
            }
        }

        // Preserve exact advancing seed ordering when Top 4 locks into Playoffs
        List<UUID> advOrder = new ArrayList<>();
        if (lockingTop4Playoffs && proposed.getAdvancingTeams() != null) {
            for (var c : proposed.getAdvancingTeams()) {
                if (chosenAdvIds.contains(c.getArenaTeamId())) advOrder.add(c.getArenaTeamId());
            }
            for (UUID id : chosenAdvIds) {
                if (!advOrder.contains(id)) advOrder.add(id);
            }
        } else {
            advOrder.addAll(chosenAdvIds);
        }

        int seedCounter = 1;
        for (UUID advId : advOrder) {
            ArenaTeam t = teamMap.get(advId);
            if (t == null) continue;
            if (finishArena) {
                t.setStatus(advId.equals(championId) ? ArenaTeamStatus.CHAMPION : ArenaTeamStatus.COMPLETED);
            } else if (lockingTop4Playoffs) {
                t.setStatus(ArenaTeamStatus.FINALIST);
                t.setSeed(seedCounter++);
            } else if (t.getStatus() == ArenaTeamStatus.FINALIST) {
                // Keep FINALIST seed preserved during ongoing Playoff stages
                t.setStatus(ArenaTeamStatus.FINALIST);
            } else {
                t.setStatus(nextFinalLobby ? ArenaTeamStatus.FINALIST : ArenaTeamStatus.ACTIVE);
            }
            t.setEliminatedInRound(null);
            arenaTeamRepository.save(t);
            if (!finishArena) {
                safeNotify(t.getCaptain(),
                        "Qualified for Next Round: " + arena.getName(),
                        "'" + t.getTeamName() + "' advanced past Round " + round.getRoundNo()
                                + (nextFinalLobby ? " into the Grand Final Lobby!"
                                : lockingTop4Playoffs ? " into the Top-4 Playoff Bracket!" : "!"));
            }
        }

        if (finishArena) {
            List<ArenaTeam> podium = resolveFinalPodium(arena, round, roundMatches, arenaTeams, championId);
            ArenaTeam first = !podium.isEmpty() ? podium.get(0) : null;
            ArenaTeam second = podium.size() > 1 ? podium.get(1) : null;
            ArenaTeam third = podium.size() > 2 ? podium.get(2) : null;

            if (first != null) {
                first.setStatus(ArenaTeamStatus.CHAMPION);
                arenaTeamRepository.save(first);
                safeNotify(first.getCaptain(),
                        "Arena Champion: " + arena.getName(),
                        "BOOYAH! '" + first.getTeamName() + "' won 1st Place in '" + arena.getName() + "'!");
            }
            if (second != null) {
                safeNotify(second.getCaptain(),
                        "2nd Place Finish: " + arena.getName(),
                        "Great run! '" + second.getTeamName() + "' finished 2nd in '" + arena.getName() + "'!");
            }
            if (third != null) {
                safeNotify(third.getCaptain(),
                        "3rd Place Finish: " + arena.getName(),
                        "Well played! '" + third.getTeamName() + "' finished 3rd in '" + arena.getName() + "'!");
            }

            arena.setWinnerTeamId(first != null ? first.getId() : null);
            arena.setSecondPlaceTeamId(second != null ? second.getId() : null);
            arena.setThirdPlaceTeamId(third != null ? third.getId() : null);
            if (arena.getCompletedAt() == null) {
                arena.setCompletedAt(LocalDateTime.now());
            }
            arena.setStatus(ArenaStatus.ARENA_COMPLETED);
            distributeArenaPrizes(arena, first, second, third);
        } else {
            arena.setStatus(ArenaStatus.ROUND_COMPLETED);
        }
        Arena saved = arenaRepository.save(arena);

        auditService.log(saved, admin,
                isOverridden ? "ADVANCEMENT_OVERRIDDEN" : "ADVANCEMENT_CONFIRMED",
                Map.of("proposedAdvancing", proposedAdvIds.size(), "proposedEliminated", proposedElimIds.size()),
                Map.of("confirmedAdvancing", chosenAdvIds.size(), "confirmedEliminated", chosenElimIds.size(),
                        "arenaCompleted", finishArena, "championId", String.valueOf(saved.getWinnerTeamId()),
                        "prizesDistributed", Boolean.TRUE.equals(saved.getPrizesDistributed())),
                req != null ? req.getOverrideReason() : null);

        ArenaDto savedDto = arenaDtoForAdmin(saved);
        realtimeEventPublisher.publishArenaUpdate(saved.getId(),
                finishArena ? "ARENA_COMPLETED" : "ARENA_ADVANCEMENT_CONFIRMED", savedDto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", savedDto);

        return savedDto;
    }

    @Transactional
    public ArenaDto rollbackRound(UUID roundId, String reason, String adminEmail) {
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reason is required to roll back a round");
        }
        User admin = auditService.verifyAdmin(adminEmail);
        ArenaRound round = arenaRoundRepository.findByIdAndIsDeletedFalse(roundId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Round not found"));
        Arena arena = arenaRepository.findByIdForUpdate(round.getArena().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (arena.getStatus() == ArenaStatus.ARENA_COMPLETED && Boolean.TRUE.equals(arena.getPrizesDistributed())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cannot roll back final round after Arena prizes have been distributed to player wallets");
        }

        ArenaRound latest = arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No rounds found"));
        if (!latest.getId().equals(roundId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only the latest round (Round " + latest.getRoundNo() + ") can be rolled back");
        }

        List<ArenaMatch> matches = arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(roundId);
        List<UUID> matchIds = matches.stream().map(ArenaMatch::getId).toList();

        // Snapshot before deletion
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("roundNo", round.getRoundNo());
        snapshot.put("seed", round.getShuffleSeed());
        snapshot.put("matchCount", matches.size());
        snapshot.put("arenaStatusBefore", arena.getStatus().name());

        boolean wasPlayoffBracketRound = matches.stream()
                .anyMatch(m -> m.getMatchKind() != null && m.getMatchKind().isPlayoffBracketMatch());
        boolean wasSemiFinal = matches.stream().anyMatch(m -> m.getMatchKind() == ArenaMatchKind.SEMI_FINAL);

        // Revert team eliminations from this round and revert unpaired/filler/challenge counters
        List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId());
        for (ArenaTeam t : teams) {
            boolean dirty = false;
            if (Objects.equals(t.getEliminatedInRound(), round.getRoundNo())) {
                t.setStatus(wasPlayoffBracketRound ? ArenaTeamStatus.FINALIST : ArenaTeamStatus.ACTIVE);
                t.setEliminatedInRound(null);
                dirty = true;
            } else if (t.getStatus() == ArenaTeamStatus.CHAMPION || t.getStatus() == ArenaTeamStatus.COMPLETED) {
                t.setStatus(wasPlayoffBracketRound ? ArenaTeamStatus.FINALIST : ArenaTeamStatus.ACTIVE);
                dirty = true;
            } else if (!wasPlayoffBracketRound && t.getStatus() == ArenaTeamStatus.FINALIST) {
                t.setStatus(ArenaTeamStatus.ACTIVE);
                t.setSeed(null);
                dirty = true;
            }
            if (dirty) {
                arenaTeamRepository.save(t);
            }
        }

        if (wasSemiFinal) {
            arena.setThirdPlaceTeamId(null);
        }

        for (ArenaMatch m : matches) {
            if (m.getMatchKind() == ArenaMatchKind.FILLER) {
                if (matches.size() > 1 && m.getTeamA() != null && m.getTeamA().getUnpairedCount() > 0) {
                    m.getTeamA().setUnpairedCount(m.getTeamA().getUnpairedCount() - 1);
                    arenaTeamRepository.save(m.getTeamA());
                }
                if (m.getTeamB() != null && m.getTeamB().getFillerCount() > 0) {
                    m.getTeamB().setFillerCount(m.getTeamB().getFillerCount() - 1);
                    arenaTeamRepository.save(m.getTeamB());
                }
            } else if (m.getMatchKind() == ArenaMatchKind.CHALLENGE) {
                if (m.getTeamA() != null && m.getTeamA().getUnpairedCount() > 0) {
                    m.getTeamA().setUnpairedCount(m.getTeamA().getUnpairedCount() - 1);
                    arenaTeamRepository.save(m.getTeamA());
                }
                if (m.getTeamB() != null && m.getTeamB().getChallengeCount() > 0) {
                    int nextChallengeCount = m.getTeamB().getChallengeCount() - 1;
                    m.getTeamB().setChallengeCount(nextChallengeCount);
                    m.getTeamB().setHasBeenChallenged(nextChallengeCount > 0);
                    arenaTeamRepository.save(m.getTeamB());
                }
            }
        }

        if (!matchIds.isEmpty()) {
            resultRepository.deleteByMatchIdIn(matchIds);
            participantRepository.deleteByMatchIdIn(matchIds);
            arenaMatchRepository.deleteAll(matches);
        }
        arenaRoundRepository.delete(round);

        long remainingRounds = arenaRoundRepository.countByArenaIdAndIsDeletedFalse(arena.getId());
        arena.setWinnerTeamId(null);
        arena.setSecondPlaceTeamId(null);
        if (!wasPlayoffBracketRound || wasSemiFinal) {
            arena.setThirdPlaceTeamId(null);
        }
        arena.setCompletedAt(null);
        arena.setStatus(remainingRounds > 0 ? ArenaStatus.ROUND_COMPLETED : ArenaStatus.MODE_SELECTED);
        Arena saved = arenaRepository.save(arena);

        scoringService.recomputeStandings(arena.getId());
        auditService.log(saved, admin, "ROUND_ROLLED_BACK", snapshot,
                Map.of("newStatus", saved.getStatus().name(), "remainingRounds", remainingRounds), reason.trim());

        realtimeEventPublisher.publishArenaUpdate(arena.getId(), "ARENA_ROUND_ROLLED_BACK",
                Map.of("rolledBackRoundNo", round.getRoundNo()));
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", Map.of("id", saved.getId(), "status", saved.getStatus()));
        return arenaDtoForAdmin(saved);
    }

    // ---- Internal Proposal & Helper Logic ----

    private AdvancementProposalDto buildProposal(Arena arena, ArenaRound round, List<ArenaMatch> matches) {
        List<ArenaTeam> allTeams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId());
        List<ArenaTeam> activeTeams = allTeams.stream()
                .filter(t -> t.getStatus() == ArenaTeamStatus.ACTIVE || t.getStatus() == ArenaTeamStatus.FINALIST)
                .toList();

        List<ArenaStanding> standings = new ArrayList<>(standingRepository.findOrderedByArenaId(arena.getId()));
        List<ArenaMatch> allMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()).stream()
                .filter(m -> m.getRound() == null || !Boolean.TRUE.equals(m.getRound().getIsDeleted()))
                .toList();
        List<ArenaMatch> verifiedMatches = allMatches.stream()
                .filter(m -> m.getStatus() == ArenaMatchStatus.VERIFIED)
                .toList();
        ArenaScoringService.sortStandingsWithTieBreakers(standings, verifiedMatches);
        Map<UUID, ArenaStanding> standingMap = standings.stream()
                .collect(Collectors.toMap(s -> s.getArenaTeam().getId(), s -> s));

        Map<UUID, BigDecimal> roundPointsMap = computeRoundPointsMap(matches);
        ArenaEliminationRules rules = auditService.parseEliminationRules(
                round.getRulesSnapshotJson() != null ? round.getRulesSnapshotJson() : arena.getRulesJson());

        if (arena.getAdvancementType() == ArenaAdvancementType.POINT_BASED) {
            if (playoffService.isPlayoffsActive(arena, rules, allMatches)) {
                return buildPlayoffAwareProposal(arena, round, matches, allMatches, verifiedMatches, activeTeams, standingMap, roundPointsMap, rules);
            }
            List<AdvancementProposalDto.CandidateTeamDto> advancing = activeTeams.stream()
                    .sorted(Comparator.comparing(t -> {
                        ArenaStanding s = standingMap.get(t.getId());
                        return s != null && s.getTeamRank() != null ? s.getTeamRank() : Integer.MAX_VALUE;
                    }))
                    .map(t -> toCandidate(t, standingMap.get(t.getId()), roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO),
                            "Continues in Point-Based league"))
                    .toList();

            Integer targetRounds = arena.getTotalRounds() != null ? arena.getTotalRounds() : arena.getMatchesPerTeam();
            Integer quota = arena.getMatchesPerTeam();
            boolean allReachedQuota = arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD
                    && quota != null && quota >= 1
                    && !activeTeams.isEmpty() && !standingMap.isEmpty()
                    && activeTeams.stream().allMatch(t -> {
                        ArenaStanding s = standingMap.get(t.getId());
                        return s != null && s.getMatchesPlayed() >= quota;
                    });
            boolean lastRoundReached = allReachedQuota || (targetRounds != null && round.getRoundNo() >= targetRounds);
            AdvancementProposalDto.CandidateTeamDto top = advancing.isEmpty() ? null : advancing.get(0);

            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(lastRoundReached)
                    .finalLobbyNext(false)
                    .proposedChampionTeamId(lastRoundReached && top != null ? top.getArenaTeamId() : null)
                    .proposedChampionTeamName(lastRoundReached && top != null ? top.getTeamName() : null)
                    .advancingTeams(advancing)
                    .eliminatedTeams(List.of())
                    .summary(lastRoundReached ? "Final Point-Based round finished; ready to crown Champion." : "All active teams continue to next round.")
                    .build();
        }

        if (arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
            return buildCsEliminationProposal(arena, round, matches, activeTeams, standingMap, roundPointsMap);
        }
        return buildFullMapEliminationProposal(arena, round, matches, activeTeams, standingMap, roundPointsMap, rules);
    }

    private AdvancementProposalDto buildCsEliminationProposal(
            Arena arena,
            ArenaRound round,
            List<ArenaMatch> matches,
            List<ArenaTeam> activeTeams,
            Map<UUID, ArenaStanding> standingMap,
            Map<UUID, BigDecimal> roundPointsMap) {

        Set<UUID> advancingIds = new LinkedHashSet<>();
        Set<UUID> eliminatedIds = new LinkedHashSet<>();

        for (ArenaMatch m : matches) {
            if (m.getWinner() == null) continue;
            UUID winId = m.getWinner().getId();
            if (m.getMatchKind() == ArenaMatchKind.REGULAR) {
                advancingIds.add(winId);
                if (m.getTeamA() != null && !m.getTeamA().getId().equals(winId)) eliminatedIds.add(m.getTeamA().getId());
                if (m.getTeamB() != null && !m.getTeamB().getId().equals(winId)) eliminatedIds.add(m.getTeamB().getId());
            } else if (m.getMatchKind() == ArenaMatchKind.CHALLENGE && m.getCountsForTeam() != null) {
                UUID oddId = m.getCountsForTeam().getId();
                if (oddId.equals(winId)) {
                    advancingIds.add(oddId);
                } else {
                    eliminatedIds.add(oddId);
                }
            }
        }
        // Challenged opponent only advances/eliminates per its REGULAR match result above; never overwrite eliminated->advancing unless won regular match
        eliminatedIds.removeAll(advancingIds);
        for (ArenaTeam t : activeTeams) {
            if (!advancingIds.contains(t.getId()) && !eliminatedIds.contains(t.getId())) {
                advancingIds.add(t.getId());
            }
        }

        List<AdvancementProposalDto.CandidateTeamDto> advancing = advancingIds.stream()
                .map(id -> activeTeams.stream().filter(t -> t.getId().equals(id)).findFirst().orElse(null))
                .filter(Objects::nonNull)
                .map(t -> toCandidate(t, standingMap.get(t.getId()), roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO), "Won Round " + round.getRoundNo() + " match"))
                .toList();
        List<AdvancementProposalDto.CandidateTeamDto> eliminated = eliminatedIds.stream()
                .map(id -> activeTeams.stream().filter(t -> t.getId().equals(id)).findFirst().orElse(null))
                .filter(Objects::nonNull)
                .map(t -> toCandidate(t, standingMap.get(t.getId()), roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO), "Lost Round " + round.getRoundNo() + " elimination match"))
                .toList();

        boolean completable = advancing.size() == 1;
        AdvancementProposalDto.CandidateTeamDto champ = completable ? advancing.get(0) : null;

        return AdvancementProposalDto.builder()
                .arenaId(arena.getId())
                .roundId(round.getId())
                .roundNo(round.getRoundNo())
                .arenaCompletable(completable)
                .finalLobbyNext(advancing.size() == 2)
                .proposedChampionTeamId(champ != null ? champ.getArenaTeamId() : null)
                .proposedChampionTeamName(champ != null ? champ.getTeamName() : null)
                .advancingTeams(advancing)
                .eliminatedTeams(eliminated)
                .summary(completable ? "1 team remains undefeated — ready to crown Champion!" : advancing.size() + " teams advance, " + eliminated.size() + " eliminated.")
                .build();
    }

    private AdvancementProposalDto buildFullMapEliminationProposal(
            Arena arena,
            ArenaRound round,
            List<ArenaMatch> matches,
            List<ArenaTeam> activeTeams,
            Map<UUID, ArenaStanding> standingMap,
            Map<UUID, BigDecimal> roundPointsMap,
            ArenaEliminationRules rules) {

        List<ArenaTeam> rankedActive = activeTeams.stream()
                .sorted(Comparator
                        .comparing((ArenaTeam t) -> roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO), Comparator.reverseOrder())
                        .thenComparing(t -> {
                            ArenaStanding s = standingMap.get(t.getId());
                            return s != null && s.getTeamRank() != null ? s.getTeamRank() : Integer.MAX_VALUE;
                        }))
                .toList();

        if (Boolean.TRUE.equals(round.getFinalLobby())) {
            ArenaTeam winner = rankedActive.isEmpty() ? null : rankedActive.get(0);
            List<AdvancementProposalDto.CandidateTeamDto> adv = winner != null
                    ? List.of(toCandidate(winner, standingMap.get(winner.getId()), roundPointsMap.getOrDefault(winner.getId(), BigDecimal.ZERO), "Grand Final Lobby Winner"))
                    : List.of();
            List<AdvancementProposalDto.CandidateTeamDto> elim = rankedActive.stream().skip(1)
                    .map(t -> toCandidate(t, standingMap.get(t.getId()), roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO), "Finalist"))
                    .toList();
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(true)
                    .finalLobbyNext(false)
                    .proposedChampionTeamId(winner != null ? winner.getId() : null)
                    .proposedChampionTeamName(winner != null ? winner.getTeamName() : null)
                    .advancingTeams(adv)
                    .eliminatedTeams(elim)
                    .summary("Grand Final Lobby finished! Ready to crown Arena Champion.")
                    .build();
        }

        Set<UUID> advancingIds = new LinkedHashSet<>();
        if (rules.getTopKPerLobby() != null && rules.getTopKPerLobby() > 0) {
            int k = rules.getTopKPerLobby();
            for (ArenaMatch m : matches) {
                List<ArenaMatchResult> mRes = resultRepository.findByMatchIdAndIsDeletedFalse(m.getId());
                mRes.stream()
                        .filter(r -> !Boolean.TRUE.equals(r.getIsForfeit()))
                        .sorted(Comparator
                                .comparing(ArenaMatchResult::getPoints, Comparator.reverseOrder())
                                .thenComparingInt(r -> r.getPlacement() != null ? r.getPlacement() : 999))
                        .limit(k)
                        .forEach(r -> advancingIds.add(r.getArenaTeam().getId()));
            }
        } else if (rules.getAdvanceTopN() != null && rules.getAdvanceTopN() > 0) {
            rankedActive.stream().limit(rules.getAdvanceTopN()).forEach(t -> advancingIds.add(t.getId()));
        } else if (rules.getAdvancePercentage() != null && rules.getAdvancePercentage().doubleValue() > 0) {
            int keep = Math.max(1, (int) Math.ceil(rankedActive.size() * (rules.getAdvancePercentage().doubleValue() / 100.0)));
            rankedActive.stream().limit(keep).forEach(t -> advancingIds.add(t.getId()));
        } else if (rules.getEliminateBottomN() != null && rules.getEliminateBottomN() > 0) {
            int keep = Math.max(1, rankedActive.size() - rules.getEliminateBottomN());
            rankedActive.stream().limit(keep).forEach(t -> advancingIds.add(t.getId()));
        } else if (rules.getMinPointsThreshold() != null) {
            BigDecimal threshold = rules.getMinPointsThreshold();
            rankedActive.stream()
                    .filter(t -> {
                        BigDecimal rp = roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO);
                        return rp.compareTo(threshold) >= 0;
                    })
                    .forEach(t -> advancingIds.add(t.getId()));
            if (advancingIds.isEmpty() && !rankedActive.isEmpty()) {
                advancingIds.add(rankedActive.get(0).getId());
            }
        } else {
            int finalistCap = arena.getFinalistCount() != null ? arena.getFinalistCount() : arena.getLobbySize();
            int keep = Math.max(Math.min(rankedActive.size(), finalistCap), Math.max(1, rankedActive.size() / 2));
            rankedActive.stream().limit(keep).forEach(t -> advancingIds.add(t.getId()));
        }

        if (Boolean.TRUE.equals(rules.getAutoEliminateZeroPoints())) {
            advancingIds.removeIf(id -> roundPointsMap.getOrDefault(id, BigDecimal.ZERO).compareTo(BigDecimal.ZERO) <= 0);
        }

        List<AdvancementProposalDto.CandidateTeamDto> advancing = new ArrayList<>();
        List<AdvancementProposalDto.CandidateTeamDto> eliminated = new ArrayList<>();
        for (ArenaTeam t : rankedActive) {
            ArenaStanding st = standingMap.get(t.getId());
            BigDecimal rp = roundPointsMap.getOrDefault(t.getId(), BigDecimal.ZERO);
            if (advancingIds.contains(t.getId())) {
                advancing.add(toCandidate(t, st, rp, "Qualified by Round " + round.getRoundNo() + " standings"));
            } else {
                eliminated.add(toCandidate(t, st, rp, "Below elimination cutoff"));
            }
        }

        int finalistCap = arena.getFinalistCount() != null ? arena.getFinalistCount() : arena.getLobbySize();
        boolean completable = advancing.size() == 1 || (matches.size() == 1 && rankedActive.size() <= finalistCap && round.getRoundNo() > 1);
        boolean finalNext = !completable && advancing.size() > 1 && advancing.size() <= finalistCap;
        AdvancementProposalDto.CandidateTeamDto top = advancing.isEmpty() ? null : advancing.get(0);

        return AdvancementProposalDto.builder()
                .arenaId(arena.getId())
                .roundId(round.getId())
                .roundNo(round.getRoundNo())
                .arenaCompletable(completable)
                .finalLobbyNext(finalNext)
                .proposedChampionTeamId(completable && top != null ? top.getArenaTeamId() : null)
                .proposedChampionTeamName(completable && top != null ? top.getTeamName() : null)
                .advancingTeams(advancing)
                .eliminatedTeams(eliminated)
                .summary(finalNext
                        ? advancing.size() + " finalists qualified for the Grand Final Lobby!"
                        : advancing.size() + " advancing, " + eliminated.size() + " eliminated.")
                .build();
    }

    private AdvancementProposalDto parseProposalOrBuild(Arena arena, ArenaRound round) {
        if (round.getProposedAdvancementJson() != null && !round.getProposedAdvancementJson().isBlank()) {
            try {
                return objectMapper.readValue(round.getProposedAdvancementJson(), AdvancementProposalDto.class);
            } catch (Exception ignored) {}
        }
        List<ArenaMatch> matches = arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(round.getId());
        return buildProposal(arena, round, matches);
    }

    private Map<UUID, BigDecimal> computeRoundPointsMap(List<ArenaMatch> matches) {
        Map<UUID, BigDecimal> pts = new HashMap<>();
        if (matches.isEmpty()) return pts;
        List<UUID> matchIds = matches.stream().map(ArenaMatch::getId).toList();
        for (ArenaMatchResult r : resultRepository.findByMatchIdInAndIsDeletedFalse(matchIds)) {
            if (!Boolean.TRUE.equals(r.getCountsForStandings())) continue;
            pts.merge(r.getArenaTeam().getId(), r.getPoints() != null ? r.getPoints() : BigDecimal.ZERO, BigDecimal::add);
        }
        return pts;
    }

    private AdvancementProposalDto.CandidateTeamDto toCandidate(
            ArenaTeam team,
            ArenaStanding standing,
            BigDecimal roundPoints,
            String reason) {
        return AdvancementProposalDto.CandidateTeamDto.builder()
                .arenaTeamId(team.getId())
                .teamName(team.getTeamName())
                .rank(standing != null ? standing.getTeamRank() : null)
                .totalPoints(standing != null ? standing.getTotalPoints() : BigDecimal.ZERO)
                .booyahs(standing != null ? standing.getBooyahs() : 0)
                .kills(standing != null ? standing.getKills() : 0)
                .roundPoints(roundPoints)
                .reason(reason)
                .build();
    }

    private List<ArenaTeam> resolveFinalPodium(
            Arena arena,
            ArenaRound finalRound,
            List<ArenaMatch> roundMatches,
            List<ArenaTeam> allTeams,
            UUID championId) {
        if (allTeams.isEmpty()) return List.of();
        List<ArenaMatch> allArenaMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()).stream()
                .filter(m -> m.getRound() == null || !Boolean.TRUE.equals(m.getRound().getIsDeleted()))
                .toList();
        ArenaMatch grandFinal = ArenaPlayoffService.latestMatchOfKind(allArenaMatches, ArenaMatchKind.GRAND_FINAL);
        if (grandFinal != null && grandFinal.getStatus() == ArenaMatchStatus.VERIFIED && grandFinal.getWinner() != null) {
            List<ArenaTeam> playoffPodium = new ArrayList<>(3);
            ArenaTeam first = grandFinal.getWinner();
            ArenaTeam second = ArenaPlayoffService.loserOf(grandFinal);
            ArenaMatch semiFinal = ArenaPlayoffService.latestMatchOfKind(allArenaMatches, ArenaMatchKind.SEMI_FINAL);
            ArenaTeam third = ArenaPlayoffService.loserOf(semiFinal);
            if (first != null) playoffPodium.add(first);
            if (second != null && !second.getId().equals(first != null ? first.getId() : null)) playoffPodium.add(second);
            if (third != null) playoffPodium.add(third);
            return playoffPodium;
        }

        Set<UUID> finalParticipantIds = new HashSet<>();
        for (ArenaMatch m : roundMatches) {
            for (ArenaMatchParticipant p : participantRepository.findByMatchIdOrderBySlotNoAsc(m.getId())) {
                if (p.getArenaTeam() != null) {
                    finalParticipantIds.add(p.getArenaTeam().getId());
                }
            }
        }
        Map<UUID, BigDecimal> roundPointsMap = computeRoundPointsMap(roundMatches);
        Map<UUID, ArenaStanding> standingMap = new HashMap<>();
        for (ArenaStanding s : standingRepository.findOrderedByArenaId(arena.getId())) {
            if (s.getArenaTeam() != null) {
                standingMap.put(s.getArenaTeam().getId(), s);
            }
        }
        Comparator<ArenaStanding> standingCmp = ArenaScoringService.standingComparator();
        boolean isElimination = arena.getAdvancementType() == ArenaAdvancementType.ELIMINATION;

        return allTeams.stream()
                .sorted((a, b) -> {
                    boolean aChamp = Objects.equals(a.getId(), championId);
                    boolean bChamp = Objects.equals(b.getId(), championId);
                    if (aChamp != bChamp) return aChamp ? -1 : 1;

                    if (isElimination) {
                        boolean aFinal = finalParticipantIds.contains(a.getId());
                        boolean bFinal = finalParticipantIds.contains(b.getId());
                        if (aFinal != bFinal) return aFinal ? -1 : 1;

                        int rpCmp = roundPointsMap.getOrDefault(b.getId(), BigDecimal.ZERO)
                                .compareTo(roundPointsMap.getOrDefault(a.getId(), BigDecimal.ZERO));
                        if (rpCmp != 0) return rpCmp;

                        int aElim = a.getEliminatedInRound() != null ? a.getEliminatedInRound() : Integer.MAX_VALUE;
                        int bElim = b.getEliminatedInRound() != null ? b.getEliminatedInRound() : Integer.MAX_VALUE;
                        if (aElim != bElim) return Integer.compare(bElim, aElim);
                    }

                    ArenaStanding sa = standingMap.get(a.getId());
                    ArenaStanding sb = standingMap.get(b.getId());
                    if (sa != null && sb != null) {
                        int sCmp = standingCmp.compare(sa, sb);
                        if (sCmp != 0) return sCmp;
                    } else if (sa != null || sb != null) {
                        return sa != null ? -1 : 1;
                    }

                    int rpFallback = roundPointsMap.getOrDefault(b.getId(), BigDecimal.ZERO)
                            .compareTo(roundPointsMap.getOrDefault(a.getId(), BigDecimal.ZERO));
                    if (rpFallback != 0) return rpFallback;
                    return 0;
                })
                .limit(3)
                .toList();
    }

    private void distributeArenaPrizes(Arena arena, ArenaTeam first, ArenaTeam second, ArenaTeam third) {
        BigDecimal firstAmt = positiveOrZero(arena.getFirstPrize());
        BigDecimal secondAmt = positiveOrZero(arena.getSecondPrize());
        BigDecimal thirdAmt = positiveOrZero(arena.getThirdPrize());
        BigDecimal pool = positiveOrZero(arena.getPrizePool());
        if (firstAmt.compareTo(BigDecimal.ZERO) <= 0
                && secondAmt.compareTo(BigDecimal.ZERO) <= 0
                && thirdAmt.compareTo(BigDecimal.ZERO) <= 0
                && pool.compareTo(BigDecimal.ZERO) > 0) {
            firstAmt = pool;
        }
        creditRankPrize(arena, 1, first, firstAmt);
        creditRankPrize(arena, 2, second, secondAmt);
        creditRankPrize(arena, 3, third, thirdAmt);
        arena.setPrizesDistributed(true);
    }

    private void creditRankPrize(Arena arena, int rank, ArenaTeam team, BigDecimal amount) {
        if (team == null || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0 || team.getCaptain() == null) {
            return;
        }
        String ref = "ARENA_PRIZE_" + arena.getId().toString().substring(0, 8)
                + "_R" + rank + "_" + team.getId().toString().substring(0, 8);
        if (transactionRepository.existsByPaymentReference(ref)) {
            return;
        }
        User captain = team.getCaptain();
        Wallet wallet = walletRepository.findByUserId(captain.getId()).orElseGet(() -> {
            Wallet w = new Wallet();
            w.setUser(captain);
            w.setBalance(BigDecimal.ZERO);
            return w;
        });
        BigDecimal currentBal = wallet.getBalance() != null ? wallet.getBalance() : BigDecimal.ZERO;
        wallet.setBalance(currentBal.add(amount));
        Wallet savedWallet = walletRepository.save(wallet);

        Transaction tx = new Transaction();
        tx.setWallet(savedWallet);
        tx.setAmount(amount);
        tx.setTransactionType(TransactionType.PRIZE);
        tx.setStatus(TransactionStatus.SUCCESS);
        tx.setPaymentReference(ref);
        tx.setDescription("Arena Prize Won (Rank #" + rank + "): " + arena.getName() + " [" + team.getTeamName() + "]");
        transactionRepository.save(tx);

        realtimeEventPublisher.publishUserWalletUpdate(
                captain.getEmail(),
                savedWallet.getBalance(),
                "Prize of ₹" + amount + " credited for Rank #" + rank + " in " + arena.getName());
        safeNotify(captain,
                "Arena Prize Credited: ₹" + amount,
                "₹" + amount + " has been credited to your wallet for finishing #" + rank + " in '" + arena.getName() + "'!");
    }

    private BigDecimal positiveOrZero(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) > 0 ? value : BigDecimal.ZERO;
    }

    private void safeNotify(User user, String title, String msg) {
        try {
            if (user != null) {
                notificationService.createNotification(user, title, msg);
            }
        } catch (Exception ignored) {}
    }

    private ArenaDto arenaDtoForAdmin(Arena arena) {
        List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId());
        long activeCount = teams.stream().filter(t -> t.getStatus() != ArenaTeamStatus.ELIMINATED).count();
        Integer roundNo = arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId())
                .map(ArenaRound::getRoundNo).orElse(0);
        ArenaDto.ArenaDtoBuilder builder = ArenaDto.builder()
                .id(arena.getId())
                .name(arena.getName())
                .description(arena.getDescription())
                .posterUrl(arena.getPosterUrl())
                .teamType(arena.getTeamType())
                .status(arena.getStatus())
                .matchMode(arena.getMatchMode())
                .advancementType(arena.getAdvancementType())
                .entryFee(arena.getEntryFee())
                .prizePool(arena.getPrizePool())
                .minLevel(arena.getMinLevel())
                .minTeams(arena.getMinTeams())
                .maxTeams(arena.getMaxTeams())
                .matchesPerTeam(arena.getMatchesPerTeam())
                .lobbySize(arena.getLobbySize())
                .finalistCount(arena.getFinalistCount())
                .totalRounds(arena.getTotalRounds())
                .currentRoundNo(roundNo)
                .restGapMinutes(arena.getRestGapMinutes())
                .shuffleStrategy(arena.getShuffleStrategy())
                .scoringConfig(auditService.parseScoringConfig(arena.getScoringConfigJson()))
                .eliminationRules(auditService.parseEliminationRules(arena.getRulesJson()))
                .registeredTeamCount((long) teams.size())
                .activeTeamCount(activeCount);
        auditService.applyPrizeAndCompletionFields(arena, teams, builder);
        builder.playoffBracket(playoffService.buildBracketDto(arena, true));
        return builder.build();
    }

    @Transactional
    public ArenaDto configurePlayoffs(UUID arenaId, Boolean enabled, String tieBreakerMode, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getMatchMode() != ArenaMatchMode.CLASH_SQUAD || arena.getAdvancementType() != ArenaAdvancementType.POINT_BASED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Top-4 Playoff Brackets are only supported for Point-Based Clash Squad Arenas");
        }
        if (arena.getStatus() == ArenaStatus.ARENA_COMPLETED || arena.getStatus() == ArenaStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot change playoff settings after Arena completion");
        }

        List<ArenaMatch> allMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId)
                .stream()
                .filter(m -> m.getRound() == null || !Boolean.TRUE.equals(m.getRound().getIsDeleted()))
                .toList();
        boolean playoffMatchesStarted = allMatches.stream()
                .anyMatch(m -> m.getMatchKind() == ArenaMatchKind.TIE_BREAKER
                        || (m.getMatchKind() != null && m.getMatchKind().isPlayoffBracketMatch()));
        if (!Boolean.TRUE.equals(enabled) && playoffMatchesStarted) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Roll back existing Playoff / Tie-Breaker rounds before disabling Top-4 Playoffs");
        }

        ArenaEliminationRules rules = auditService.parseEliminationRules(arena.getRulesJson());
        rules.setPlayoffsEnabled(Boolean.TRUE.equals(enabled));
        if (tieBreakerMode != null && !tieBreakerMode.isBlank()) {
            rules.setTieBreakerMode("MATCH_ON_POINTS_TIE".equalsIgnoreCase(tieBreakerMode.trim()) ? "MATCH_ON_POINTS_TIE" : "STATS_FIRST");
        }
        arena.setRulesJson(auditService.toJson(rules));
        Arena saved = arenaRepository.save(arena);

        if (!allMatches.isEmpty()) {
            scoringService.recomputeStandings(arenaId);
        }
        Optional<ArenaRound> latestOpt = arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arenaId);
        if (latestOpt.isPresent() && latestOpt.get().getStatus() == ArenaRoundStatus.COMPLETED && !playoffMatchesStarted) {
            ArenaRound latest = latestOpt.get();
            List<ArenaMatch> latestMatches = arenaMatchRepository
                    .findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(latest.getId());
            AdvancementProposalDto refreshed = buildProposal(saved, latest, latestMatches);
            latest.setProposedAdvancementJson(auditService.toJson(refreshed));
            arenaRoundRepository.save(latest);
        }

        auditService.log(saved, admin, "PLAYOFF_CONFIG_UPDATED", null,
                Map.of("playoffsEnabled", rules.getPlayoffsEnabled(), "tieBreakerMode", String.valueOf(rules.getTieBreakerMode())),
                "Updated Top-4 Playoff configuration");
        ArenaDto dto = arenaDtoForAdmin(saved);
        realtimeEventPublisher.publishArenaUpdate(arenaId, "ARENA_UPDATED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        return dto;
    }

    private AdvancementProposalDto buildPlayoffAwareProposal(
            Arena arena,
            ArenaRound round,
            List<ArenaMatch> roundMatches,
            List<ArenaMatch> allMatches,
            List<ArenaMatch> verifiedMatches,
            List<ArenaTeam> activeTeams,
            Map<UUID, ArenaStanding> standingMap,
            Map<UUID, BigDecimal> roundPointsMap,
            ArenaEliminationRules rules) {

        ArenaMatch gf = roundMatches.stream().filter(m -> m.getMatchKind() == ArenaMatchKind.GRAND_FINAL).findFirst().orElse(null);
        if (gf != null && gf.getWinner() != null) {
            ArenaTeam winner = gf.getWinner();
            ArenaTeam runnerUp = ArenaPlayoffService.loserOf(gf);
            ArenaMatch sf = ArenaPlayoffService.latestMatchOfKind(allMatches, ArenaMatchKind.SEMI_FINAL);
            ArenaTeam third = ArenaPlayoffService.loserOf(sf);
            List<AdvancementProposalDto.CandidateTeamDto> adv = List.of(
                    toCandidate(winner, standingMap.get(winner.getId()), roundPointsMap.getOrDefault(winner.getId(), BigDecimal.ZERO),
                            "Won Grand Final — 1st Place Champion (BOOYAH!)"));
            List<AdvancementProposalDto.CandidateTeamDto> elim = runnerUp != null
                    ? List.of(toCandidate(runnerUp, standingMap.get(runnerUp.getId()), roundPointsMap.getOrDefault(runnerUp.getId(), BigDecimal.ZERO),
                            "Grand Final Runner-Up — 2nd Place"))
                    : List.of();
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(true)
                    .finalLobbyNext(false)
                    .stageType("PLAYOFF_FINAL")
                    .proposedChampionTeamId(winner.getId())
                    .proposedChampionTeamName(winner.getTeamName())
                    .advancingTeams(adv)
                    .eliminatedTeams(elim)
                    .summary("Grand Final finished! 1st: " + winner.getTeamName()
                            + (runnerUp != null ? ", 2nd: " + runnerUp.getTeamName() : "")
                            + (third != null ? ", 3rd: " + third.getTeamName() : "") + ". Confirm to distribute prizes.")
                    .build();
        }

        ArenaMatch sf = roundMatches.stream().filter(m -> m.getMatchKind() == ArenaMatchKind.SEMI_FINAL).findFirst().orElse(null);
        if (sf != null && sf.getWinner() != null) {
            ArenaTeam q1Winner = ArenaPlayoffService.latestMatchOfKind(allMatches, ArenaMatchKind.QUALIFIER_1).getWinner();
            ArenaTeam sfWinner = sf.getWinner();
            ArenaTeam sfLoser = ArenaPlayoffService.loserOf(sf);
            List<AdvancementProposalDto.CandidateTeamDto> adv = new ArrayList<>();
            if (q1Winner != null) {
                adv.add(toCandidate(q1Winner, standingMap.get(q1Winner.getId()), BigDecimal.ZERO, "Qualifier 1 Winner (Awaiting in Grand Final)"));
            }
            adv.add(toCandidate(sfWinner, standingMap.get(sfWinner.getId()), roundPointsMap.getOrDefault(sfWinner.getId(), BigDecimal.ZERO),
                    "Won Semi-Final -> Advances to Grand Final"));
            List<AdvancementProposalDto.CandidateTeamDto> elim = sfLoser != null
                    ? List.of(toCandidate(sfLoser, standingMap.get(sfLoser.getId()), roundPointsMap.getOrDefault(sfLoser.getId(), BigDecimal.ZERO),
                            "Semi-Final Exit — Holds 3rd Place"))
                    : List.of();
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(false)
                    .finalLobbyNext(true)
                    .stageType("PLAYOFF_STAGE_3")
                    .advancingTeams(adv)
                    .eliminatedTeams(elim)
                    .summary("Semi-Final complete! " + sfWinner.getTeamName() + " faces "
                            + (q1Winner != null ? q1Winner.getTeamName() : "Qualifier 1 Winner") + " in the Grand Final.")
                    .build();
        }

        ArenaMatch wp = roundMatches.stream().filter(m -> m.getMatchKind() == ArenaMatchKind.WAITING_PLAYOFF).findFirst().orElse(null);
        if (wp != null && wp.getWinner() != null) {
            ArenaTeam q1Winner = ArenaPlayoffService.latestMatchOfKind(allMatches, ArenaMatchKind.QUALIFIER_1).getWinner();
            ArenaTeam elimWinner = ArenaPlayoffService.latestMatchOfKind(allMatches, ArenaMatchKind.ELIMINATOR).getWinner();
            ArenaTeam wpWinner = wp.getWinner();
            ArenaTeam wpLoser = ArenaPlayoffService.loserOf(wp);
            List<AdvancementProposalDto.CandidateTeamDto> adv = new ArrayList<>();
            if (q1Winner != null) adv.add(toCandidate(q1Winner, standingMap.get(q1Winner.getId()), BigDecimal.ZERO, "1st Qualified Finalist"));
            if (elimWinner != null) adv.add(toCandidate(elimWinner, standingMap.get(elimWinner.getId()), BigDecimal.ZERO, "Won 3v4 -> Plays Semi-Final"));
            adv.add(toCandidate(wpWinner, standingMap.get(wpWinner.getId()), roundPointsMap.getOrDefault(wpWinner.getId(), BigDecimal.ZERO),
                    "Won WT1 vs WT2 -> Advances to Semi-Final"));
            List<AdvancementProposalDto.CandidateTeamDto> elim = wpLoser != null
                    ? List.of(toCandidate(wpLoser, standingMap.get(wpLoser.getId()), roundPointsMap.getOrDefault(wpLoser.getId(), BigDecimal.ZERO),
                            "Eliminated in WT1 vs WT2 — Holds 4th Place"))
                    : List.of();
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(false)
                    .finalLobbyNext(false)
                    .stageType("PLAYOFF_STAGE_2")
                    .advancingTeams(adv)
                    .eliminatedTeams(elim)
                    .summary("Waiting Match (WT1 vs WT2) complete! " + wpWinner.getTeamName() + " advances to Semi-Final; "
                            + (wpLoser != null ? wpLoser.getTeamName() : "loser") + " holds 4th Place.")
                    .build();
        }

        boolean isStage1 = roundMatches.stream().anyMatch(m -> m.getMatchKind() == ArenaMatchKind.QUALIFIER_1 || m.getMatchKind() == ArenaMatchKind.ELIMINATOR);
        if (isStage1) {
            ArenaMatch q1 = roundMatches.stream().filter(m -> m.getMatchKind() == ArenaMatchKind.QUALIFIER_1).findFirst().orElse(null);
            ArenaMatch e1 = roundMatches.stream().filter(m -> m.getMatchKind() == ArenaMatchKind.ELIMINATOR).findFirst().orElse(null);
            List<AdvancementProposalDto.CandidateTeamDto> adv = new ArrayList<>();
            if (q1 != null && q1.getWinner() != null) {
                ArenaTeam wt1 = ArenaPlayoffService.loserOf(q1);
                adv.add(toCandidate(q1.getWinner(), standingMap.get(q1.getWinner().getId()), BigDecimal.ZERO, "Qualified directly for Grand Final"));
                if (wt1 != null) adv.add(toCandidate(wt1, standingMap.get(wt1.getId()), BigDecimal.ZERO, "Waiting List WT1 -> Plays WT1 vs WT2"));
            }
            if (e1 != null && e1.getWinner() != null) {
                ArenaTeam wt2 = ArenaPlayoffService.loserOf(e1);
                adv.add(toCandidate(e1.getWinner(), standingMap.get(e1.getWinner().getId()), BigDecimal.ZERO, "Advances directly to Semi-Final"));
                if (wt2 != null) adv.add(toCandidate(wt2, standingMap.get(wt2.getId()), BigDecimal.ZERO, "Waiting List WT2 -> Plays WT1 vs WT2"));
            }
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(false)
                    .finalLobbyNext(false)
                    .stageType("PLAYOFF_STAGE_1")
                    .advancingTeams(adv)
                    .eliminatedTeams(List.of())
                    .summary("Opening Playoffs complete! Next match: WT1 vs WT2.")
                    .build();
        }

        // League / Tie-Breaker evaluation
        List<ArenaStanding> sortedActiveStandings = activeTeams.stream()
                .map(t -> standingMap.get(t.getId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(ArrayList::new));
        ArenaScoringService.sortStandingsWithTieBreakers(sortedActiveStandings, verifiedMatches);

        boolean hasTbMatches = roundMatches.stream().anyMatch(m -> m.getMatchKind() == ArenaMatchKind.TIE_BREAKER);
        List<ArenaRound> rounds = arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arena.getId());
        boolean leagueFinished = hasTbMatches || playoffService.isLeagueQuotaCompleted(arena, activeTeams, standingMap, rounds, round);

        if (!leagueFinished) {
            List<AdvancementProposalDto.CandidateTeamDto> advancing = sortedActiveStandings.stream()
                    .map(s -> toCandidate(s.getArenaTeam(), s, roundPointsMap.getOrDefault(s.getArenaTeam().getId(), BigDecimal.ZERO),
                            "Continues in League stage"))
                    .toList();
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(false)
                    .finalLobbyNext(false)
                    .stageType("LEAGUE_CONTINUE")
                    .advancingTeams(advancing)
                    .eliminatedTeams(List.of())
                    .summary("League round finished; teams continue toward Top-4 Playoff cutoff.")
                    .build();
        }

        ArenaPlayoffService.CutoffTieAnalysis tie = playoffService.analyzeCutoffTies(
                activeTeams, sortedActiveStandings, verifiedMatches, rules, false);

        if (tie.isHasUnresolvedCutoffTie()) {
            List<AdvancementProposalDto.CandidateTeamDto> adv = new ArrayList<>();
            for (ArenaTeam t : tie.getSafeQualifiers()) {
                adv.add(toCandidate(t, standingMap.get(t.getId()), BigDecimal.ZERO, "Safely qualified for Top 4"));
            }
            for (ArenaTeam t : tie.getTiedCandidates()) {
                adv.add(toCandidate(t, standingMap.get(t.getId()), BigDecimal.ZERO, "Tied at Cutoff -> Plays Tie-Breaker"));
            }
            List<AdvancementProposalDto.CandidateTeamDto> elim = tie.getDefiniteEliminated().stream()
                    .map(t -> toCandidate(t, standingMap.get(t.getId()), BigDecimal.ZERO, "Outside Top-4 cutoff"))
                    .toList();
            return AdvancementProposalDto.builder()
                    .arenaId(arena.getId())
                    .roundId(round.getId())
                    .roundNo(round.getRoundNo())
                    .arenaCompletable(false)
                    .finalLobbyNext(false)
                    .stageType("TIE_BREAKER")
                    .tieBreakerRecommended(true)
                    .tiedCandidateIds(tie.getTiedCandidates().stream().map(ArenaTeam::getId).toList())
                    .tieBreakerNote(tie.getSummary())
                    .advancingTeams(adv)
                    .eliminatedTeams(elim)
                    .summary("Cutoff tie detected! Confirm below and generate the Tie-Breaker round before starting Top-4 Playoffs.")
                    .build();
        }

        List<ArenaTeam> top4 = tie.getSafeQualifiers();
        List<AdvancementProposalDto.CandidateTeamDto> adv = new ArrayList<>();
        for (int i = 0; i < top4.size(); i++) {
            ArenaTeam t = top4.get(i);
            String label = i < 2 ? ("#" + (i + 1) + " Seed -> Qualifier 1 (1v2)") : ("#" + (i + 1) + " Seed -> Eliminator (3v4)");
            adv.add(toCandidate(t, standingMap.get(t.getId()), BigDecimal.ZERO, label));
        }
        List<AdvancementProposalDto.CandidateTeamDto> elim = tie.getDefiniteEliminated().stream()
                .map(t -> toCandidate(t, standingMap.get(t.getId()), BigDecimal.ZERO, "Eliminated — outside Top 4"))
                .toList();
        return AdvancementProposalDto.builder()
                .arenaId(arena.getId())
                .roundId(round.getId())
                .roundNo(round.getRoundNo())
                .arenaCompletable(false)
                .finalLobbyNext(false)
                .stageType("TOP4_QUALIFICATION")
                .tieBreakerRecommended(tie.isHasCutoffPointsTie())
                .tieBreakerNote(tie.getSummary())
                .advancingTeams(adv)
                .eliminatedTeams(elim)
                .summary("League complete! Confirm Top 4 seeds to unlock Playoff Stage 1 (#1 vs #2 & #3 vs #4).")
                .build();
    }
}
