package com.esports.service;

import com.esports.dto.arena.ArenaRoundDto;
import com.esports.entity.*;
import com.esports.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArenaShuffleService {

    private static final int SHUFFLE_CANDIDATE_PLANS = 500;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ArenaRepository arenaRepository;
    private final ArenaTeamRepository arenaTeamRepository;
    private final ArenaRoundRepository arenaRoundRepository;
    private final ArenaMatchRepository arenaMatchRepository;
    private final ArenaMatchParticipantRepository participantRepository;
    private final ArenaStandingRepository standingRepository;
    private final NotificationService notificationService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final ArenaAuditService auditService;

    /**
     * Generates and persists the next round for an Arena under a pessimistic DB
     * write lock
     * so simultaneous admin clicks cannot create duplicate rounds.
     */
    @Transactional
    public ArenaRoundDto generateNextRound(UUID arenaId, Long optionalSeed, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (arena.getMatchMode() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select Match Mode before generating rounds");
        }
        if (arena.getStatus() != ArenaStatus.MODE_SELECTED && arena.getStatus() != ArenaStatus.ROUND_COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Rounds can only be generated from MODE_SELECTED or ROUND_COMPLETED status (current: "
                            + arena.getStatus() + ")");
        }

        List<ArenaRound> existingRounds = arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arenaId);
        boolean hasOpenRound = existingRounds.stream().anyMatch(r -> r.getStatus() == ArenaRoundStatus.IN_PROGRESS);
        if (hasOpenRound) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Current round is still IN_PROGRESS. Complete it first.");
        }

        List<ArenaTeam> activeTeams = arenaTeamRepository.findByArenaIdAndStatusInAndIsDeletedFalseOrderByCreatedAtAsc(
                arenaId, List.of(ArenaTeamStatus.ACTIVE, ArenaTeamStatus.FINALIST));
        if (activeTeams.size() < 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At least 2 active teams are required to generate another round (active: " + activeTeams.size()
                            + ")");
        }

        int nextRoundNo = existingRounds.isEmpty() ? 1 : existingRounds.get(existingRounds.size() - 1).getRoundNo() + 1;
        long seed = optionalSeed != null ? optionalSeed : SECURE_RANDOM.nextLong();

        Map<UUID, Map<UUID, Integer>> metBefore = buildMetBeforeMatrix(arenaId);
        List<ArenaTeam> orderedTeams = orderByStrategy(arena, activeTeams, seed);

        ArenaRound round = new ArenaRound();
        round.setArena(arena);
        round.setRoundNo(nextRoundNo);
        round.setStatus(ArenaRoundStatus.IN_PROGRESS);
        round.setShuffleSeed(seed);
        round.setRulesSnapshotJson(arena.getRulesJson());
        round.setScoringSnapshotJson(arena.getScoringConfigJson());
        round.setMetBeforeSnapshot(auditService.toJson(serializeMetBefore(metBefore)));
        round.setFinalLobby(isFinalEliminationLobby(arena, activeTeams.size(), nextRoundNo));
        round = arenaRoundRepository.save(round);

        List<ArenaMatch> createdMatches;
        if (arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
            createdMatches = scheduleClashSquadRound(arena, round, orderedTeams, metBefore, seed);
        } else {
            createdMatches = scheduleFullMapRound(arena, round, orderedTeams, metBefore, seed);
        }

        arena.setStatus(ArenaStatus.ROUND_IN_PROGRESS);
        arenaRepository.save(arena);

        auditService.log(arena, admin, "ROUND_GENERATED", null, Map.of(
                "roundNo", nextRoundNo,
                "seed", seed,
                "activeTeams", activeTeams.size(),
                "matchCount", createdMatches.size(),
                "finalLobby", round.getFinalLobby()),
                "Generated Round " + nextRoundNo + " (" + arena.getMatchMode() + ")");

        notifyTeamsOfRound(arena, nextRoundNo, activeTeams);
        ArenaRoundDto dto = toRoundDto(round, createdMatches);
        realtimeEventPublisher.publishArenaUpdate(arenaId, "ARENA_ROUND_GENERATED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_ROUND_GENERATED", dto);
        return dto;
    }

    private List<ArenaTeam> orderByStrategy(Arena arena, List<ArenaTeam> activeTeams, long seed) {
        if (arena.getShuffleStrategy() == ArenaShuffleStrategy.STRENGTH_BALANCED) {
            List<ArenaStanding> standings = standingRepository.findOrderedByArenaId(arena.getId());
            Map<UUID, Integer> rankOrder = new HashMap<>();
            for (int i = 0; i < standings.size(); i++) {
                rankOrder.put(standings.get(i).getArenaTeam().getId(), i);
            }
            // Pre-shuffle lightly so identical rank ties randomize deterministically with
            // seed
            List<ArenaTeam> ranked = new ArrayList<>(activeTeams);
            Collections.shuffle(ranked, new Random(seed));
            ranked.sort(Comparator.comparingInt(t -> rankOrder.getOrDefault(t.getId(), Integer.MAX_VALUE)));
            for (int i = 0; i < ranked.size(); i++) {
                ranked.get(i).setSeed(i + 1);
                arenaTeamRepository.save(ranked.get(i));
            }
            return ranked;
        }
        return new ArrayList<>(activeTeams);
    }

    private List<ArenaMatch> scheduleFullMapRound(
            Arena arena,
            ArenaRound round,
            List<ArenaTeam> teams,
            Map<UUID, Map<UUID, Integer>> metBefore,
            long seed) {

        int lobbyCap = arena.getLobbySize() != null && arena.getLobbySize() >= 2 ? arena.getLobbySize() : 13;
        List<Integer> sizes = ArenaCalculatorService.computeBalancedLobbySizes(teams.size(), lobbyCap);
        List<List<ArenaTeam>> lobbies;

        if (arena.getShuffleStrategy() == ArenaShuffleStrategy.STRENGTH_BALANCED && round.getRoundNo() > 1) {
            lobbies = assignSnakeDraftLobbies(teams, sizes);
        } else {
            lobbies = findBestFullMapPartition(teams, sizes, metBefore, seed);
        }

        LocalDateTime now = LocalDateTime.now();
        List<ArenaMatch> matches = new ArrayList<>();
        for (int i = 0; i < lobbies.size(); i++) {
            List<ArenaTeam> lobbyTeams = lobbies.get(i);
            ArenaMatch match = new ArenaMatch();
            match.setArena(arena);
            match.setRound(round);
            match.setLobbyNo(i + 1);
            match.setMatchKind(ArenaMatchKind.REGULAR);
            match.setScheduledAt(now);
            match.setStatus(ArenaMatchStatus.SCHEDULED);
            match = arenaMatchRepository.save(match);

            for (int s = 0; s < lobbyTeams.size(); s++) {
                ArenaMatchParticipant p = new ArenaMatchParticipant();
                p.setMatch(match);
                p.setArenaTeam(lobbyTeams.get(s));
                p.setSlotNo(s + 1);
                participantRepository.save(p);
            }
            matches.add(match);
        }
        return matches;
    }

    private List<List<ArenaTeam>> assignSnakeDraftLobbies(List<ArenaTeam> seededTeams, List<Integer> sizes) {
        int L = sizes.size();
        List<List<ArenaTeam>> lobbies = new ArrayList<>(L);
        for (int i = 0; i < L; i++) {
            lobbies.add(new ArrayList<>(sizes.get(i)));
        }
        int idx = 0;
        boolean forward = true;
        while (idx < seededTeams.size()) {
            for (int pass = 0; pass < L && idx < seededTeams.size(); pass++) {
                int target = forward ? pass : (L - 1 - pass);
                if (lobbies.get(target).size() < sizes.get(target)) {
                    lobbies.get(target).add(seededTeams.get(idx++));
                }
            }
            forward = !forward;
        }
        return lobbies;
    }

    private List<List<ArenaTeam>> findBestFullMapPartition(
            List<ArenaTeam> teams,
            List<Integer> sizes,
            Map<UUID, Map<UUID, Integer>> metBefore,
            long baseSeed) {

        List<List<ArenaTeam>> best = null;
        long bestPenalty = Long.MAX_VALUE;

        for (int attempt = 0; attempt < SHUFFLE_CANDIDATE_PLANS; attempt++) {
            List<ArenaTeam> candidate = new ArrayList<>(teams);
            Collections.shuffle(candidate, new Random(baseSeed + attempt * 31L));

            List<List<ArenaTeam>> partition = new ArrayList<>(sizes.size());
            int cursor = 0;
            long penalty = 0L;
            for (int size : sizes) {
                List<ArenaTeam> group = candidate.subList(cursor, cursor + size);
                cursor += size;
                penalty += computeGroupRepeatPenalty(group, metBefore);
                partition.add(new ArrayList<>(group));
            }

            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                best = partition;
                if (penalty == 0L) {
                    break;
                }
            }
        }
        return best != null ? best : List.of(new ArrayList<>(teams));
    }

    private List<ArenaMatch> scheduleClashSquadRound(
            Arena arena,
            ArenaRound round,
            List<ArenaTeam> teams,
            Map<UUID, Map<UUID, Integer>> metBefore,
            long baseSeed) {

        Random rng = new Random(baseSeed);
        List<ArenaTeam> working = new ArrayList<>(teams);
        ArenaTeam unpairedTeam = null;

        if (working.size() >= 3 && working.size() % 2 != 0) {
            // Rotate fairly: shuffle ties randomly then pick minimum unpairedCount
            Collections.shuffle(working, rng);
            unpairedTeam = working.stream()
                    .min(Comparator.comparingInt(ArenaTeam::getUnpairedCount))
                    .orElse(working.get(0));
            working.remove(unpairedTeam);
            unpairedTeam.setUnpairedCount(unpairedTeam.getUnpairedCount() + 1);
            arenaTeamRepository.save(unpairedTeam);
        }

        List<ArenaTeam[]> bestPairs = findBestCsPairs(arena, working, metBefore, baseSeed);
        LocalDateTime now = LocalDateTime.now();
        int restGap = arena.getRestGapMinutes() != null ? arena.getRestGapMinutes() : 10;

        List<ArenaMatch> matches = new ArrayList<>();
        int lobbyNo = 1;
        for (ArenaTeam[] pair : bestPairs) {
            matches.add(saveCsMatch(arena, round, lobbyNo++, ArenaMatchKind.REGULAR, pair[0], pair[1], null, now));
        }

        if (unpairedTeam != null && !working.isEmpty()) {
            ArenaTeam partner = selectOddManPartner(arena, unpairedTeam, working, metBefore, rng);
            ArenaMatchKind kind = arena.getAdvancementType() == ArenaAdvancementType.POINT_BASED
                    ? ArenaMatchKind.FILLER
                    : ArenaMatchKind.CHALLENGE;

            if (kind == ArenaMatchKind.FILLER) {
                partner.setFillerCount(partner.getFillerCount() + 1);
            } else {
                partner.setHasBeenChallenged(true);
                partner.setChallengeCount(partner.getChallengeCount() + 1);
            }
            arenaTeamRepository.save(partner);

            // Challenge & filler partner plays regular match first, gets restGap cooldown
            // before extra match
            matches.add(saveCsMatch(
                    arena, round, lobbyNo, kind, unpairedTeam, partner, unpairedTeam, now.plusMinutes(restGap)));
        }

        return matches;
    }

    private List<ArenaTeam[]> findBestCsPairs(
            Arena arena,
            List<ArenaTeam> pairedPool,
            Map<UUID, Map<UUID, Integer>> metBefore,
            long baseSeed) {

        if (arena.getShuffleStrategy() == ArenaShuffleStrategy.STRENGTH_BALANCED
                && arena.getStatus() != ArenaStatus.MODE_SELECTED) {
            // Swiss fold pairing (1 vs N/2+1, etc.) avoiding repeats where possible
            int half = pairedPool.size() / 2;
            List<ArenaTeam> topHalf = new ArrayList<>(pairedPool.subList(0, half));
            List<ArenaTeam> bottomHalf = new ArrayList<>(pairedPool.subList(half, pairedPool.size()));
            List<ArenaTeam[]> best = null;
            long bestPenalty = Long.MAX_VALUE;
            for (int attempt = 0; attempt < 120; attempt++) {
                if (attempt > 0) {
                    Collections.shuffle(bottomHalf, new Random(baseSeed + attempt * 17L));
                }
                long penalty = 0;
                List<ArenaTeam[]> candidate = new ArrayList<>(half);
                for (int i = 0; i < half; i++) {
                    ArenaTeam a = topHalf.get(i);
                    ArenaTeam b = bottomHalf.get(i);
                    int met = getMetCount(metBefore, a.getId(), b.getId());
                    penalty += (long) met * met * 10L;
                    candidate.add(new ArenaTeam[] { a, b });
                }
                if (penalty < bestPenalty) {
                    bestPenalty = penalty;
                    best = candidate;
                    if (penalty == 0)
                        break;
                }
            }
            return best != null ? best : List.of();
        }

        List<ArenaTeam[]> best = null;
        long bestPenalty = Long.MAX_VALUE;
        for (int attempt = 0; attempt < SHUFFLE_CANDIDATE_PLANS; attempt++) {
            List<ArenaTeam> shuffled = new ArrayList<>(pairedPool);
            Collections.shuffle(shuffled, new Random(baseSeed + attempt * 31L));
            long penalty = 0;
            List<ArenaTeam[]> candidate = new ArrayList<>(shuffled.size() / 2);
            for (int i = 0; i + 1 < shuffled.size(); i += 2) {
                ArenaTeam a = shuffled.get(i);
                ArenaTeam b = shuffled.get(i + 1);
                int met = getMetCount(metBefore, a.getId(), b.getId());
                penalty += (long) met * met * 10L;
                candidate.add(new ArenaTeam[] { a, b });
            }
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                best = candidate;
                if (penalty == 0)
                    break;
            }
        }
        return best != null ? best : List.of();
    }

    private ArenaTeam selectOddManPartner(
            Arena arena,
            ArenaTeam unpairedTeam,
            List<ArenaTeam> regularPool,
            Map<UUID, Map<UUID, Integer>> metBefore,
            Random rng) {

        List<ArenaTeam> candidates = new ArrayList<>(regularPool);
        Collections.shuffle(candidates, rng);

        if (arena.getAdvancementType() == ArenaAdvancementType.POINT_BASED) {
            return candidates.stream()
                    .min(Comparator
                            .comparingInt(ArenaTeam::getFillerCount)
                            .thenComparingInt(t -> getMetCount(metBefore, unpairedTeam.getId(), t.getId())))
                    .orElse(candidates.get(0));
        }
        // Elimination CHALLENGE: prioritize unchallenged teams first, then lowest
        // challengeCount & unmet opponent
        return candidates.stream()
                .min(Comparator
                        .comparing(ArenaTeam::getHasBeenChallenged)
                        .thenComparingInt(ArenaTeam::getChallengeCount)
                        .thenComparingInt(t -> getMetCount(metBefore, unpairedTeam.getId(), t.getId())))
                .orElse(candidates.get(0));
    }

    private ArenaMatch saveCsMatch(
            Arena arena,
            ArenaRound round,
            int lobbyNo,
            ArenaMatchKind kind,
            ArenaTeam teamA,
            ArenaTeam teamB,
            ArenaTeam countsFor,
            LocalDateTime scheduledAt) {
        ArenaMatch m = new ArenaMatch();
        m.setArena(arena);
        m.setRound(round);
        m.setLobbyNo(lobbyNo);
        m.setMatchKind(kind);
        m.setTeamA(teamA);
        m.setTeamB(teamB);
        m.setCountsForTeam(countsFor);
        m.setScheduledAt(scheduledAt);
        m.setStatus(ArenaMatchStatus.SCHEDULED);
        ArenaMatch saved = arenaMatchRepository.save(m);

        saveParticipant(saved, teamA, 1);
        saveParticipant(saved, teamB, 2);
        return saved;
    }

    private void saveParticipant(ArenaMatch match, ArenaTeam team, int slotNo) {
        ArenaMatchParticipant p = new ArenaMatchParticipant();
        p.setMatch(match);
        p.setArenaTeam(team);
        p.setSlotNo(slotNo);
        participantRepository.save(p);
    }

    private boolean isFinalEliminationLobby(Arena arena, int activeCount, int nextRoundNo) {
        if (arena.getAdvancementType() != ArenaAdvancementType.ELIMINATION) {
            return false;
        }
        if (arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD) {
            return activeCount == 2;
        }
        int finalistCap = arena.getFinalistCount() != null ? arena.getFinalistCount() : arena.getLobbySize();
        return nextRoundNo > 1 && activeCount <= finalistCap;
    }

    private Map<UUID, Map<UUID, Integer>> buildMetBeforeMatrix(UUID arenaId) {
        Map<UUID, Map<UUID, Integer>> matrix = new HashMap<>();
        List<ArenaMatch> priorMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);
        if (priorMatches.isEmpty()) {
            return matrix;
        }
        List<UUID> matchIds = priorMatches.stream().map(ArenaMatch::getId).toList();
        Map<UUID, List<ArenaMatchParticipant>> byMatch = participantRepository.findByMatchIdInOrderBySlotNoAsc(matchIds)
                .stream()
                .collect(Collectors.groupingBy(p -> p.getMatch().getId()));

        for (ArenaMatch m : priorMatches) {
            List<ArenaMatchParticipant> ps = byMatch.getOrDefault(m.getId(), List.of());
            for (int i = 0; i < ps.size(); i++) {
                UUID u = ps.get(i).getArenaTeam().getId();
                for (int j = i + 1; j < ps.size(); j++) {
                    UUID v = ps.get(j).getArenaTeam().getId();
                    matrix.computeIfAbsent(u, k -> new HashMap<>()).merge(v, 1, Integer::sum);
                    matrix.computeIfAbsent(v, k -> new HashMap<>()).merge(u, 1, Integer::sum);
                }
            }
        }
        return matrix;
    }

    private long computeGroupRepeatPenalty(List<ArenaTeam> group, Map<UUID, Map<UUID, Integer>> metBefore) {
        long penalty = 0;
        for (int i = 0; i < group.size(); i++) {
            UUID a = group.get(i).getId();
            for (int j = i + 1; j < group.size(); j++) {
                int count = getMetCount(metBefore, a, group.get(j).getId());
                penalty += (long) count * count;
            }
        }
        return penalty;
    }

    private int getMetCount(Map<UUID, Map<UUID, Integer>> matrix, UUID a, UUID b) {
        return matrix.getOrDefault(a, Collections.emptyMap()).getOrDefault(b, 0);
    }

    private Map<String, Map<String, Integer>> serializeMetBefore(Map<UUID, Map<UUID, Integer>> metBefore) {
        Map<String, Map<String, Integer>> out = new LinkedHashMap<>();
        metBefore.forEach((k, v) -> {
            Map<String, Integer> inner = new LinkedHashMap<>();
            v.forEach((ok, count) -> inner.put(ok.toString(), count));
            out.put(k.toString(), inner);
        });
        return out;
    }

    private void notifyTeamsOfRound(Arena arena, int roundNo, List<ArenaTeam> activeTeams) {
        for (ArenaTeam t : activeTeams) {
            try {
                if (t.getCaptain() != null) {
                    notificationService.createNotification(
                            t.getCaptain(),
                            "Arena Round " + roundNo + " Live: " + arena.getName(),
                            "Matchups for Round " + roundNo
                                    + " are out! Check My Match for your lobby and room details.");
                }
            } catch (Exception ignored) {
            }
        }
    }

    public ArenaRoundDto toRoundDto(ArenaRound round, List<ArenaMatch> matches) {
        return ArenaRoundDto.builder()
                .id(round.getId())
                .arenaId(round.getArena().getId())
                .roundNo(round.getRoundNo())
                .status(round.getStatus())
                .shuffleSeed(round.getShuffleSeed())
                .finalLobby(round.getFinalLobby())
                .matches(matches.stream().map(m -> auditService.mapMatchDto(m, true)).collect(Collectors.toList()))
                .proposedAdvancementJson(round.getProposedAdvancementJson())
                .createdAt(round.getCreatedAt())
                .updatedAt(round.getUpdatedAt())
                .build();
    }
}
