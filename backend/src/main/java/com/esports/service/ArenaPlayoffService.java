package com.esports.service;

import com.esports.dto.arena.ArenaEliminationRules;
import com.esports.dto.arena.ArenaMatchDto;
import com.esports.dto.arena.ArenaPlayoffBracketDto;
import com.esports.entity.*;
import com.esports.repository.*;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Shared Clash Squad Tie-Breaker analysis and 5-match Top-4 Page Playoff state engine
 * (1v2 -> Final/WT1, 3v4 -> Semi/WT2, WT1 vs WT2 -> Semi/4th, Semi -> Final/3rd, Final -> 1st/2nd).
 */
@Service
@RequiredArgsConstructor
public class ArenaPlayoffService {

    private final ArenaMatchRepository arenaMatchRepository;
    private final ArenaTeamRepository arenaTeamRepository;
    private final ArenaRoundRepository arenaRoundRepository;
    private final ArenaStandingRepository standingRepository;
    private final ArenaAuditService auditService;

    @Data
    @Builder
    public static class CutoffTieAnalysis {
        private boolean hasCutoffPointsTie;
        private boolean hasUnresolvedCutoffTie;
        private int cutoffBoundary; // 4 (#4/#5 cutoff), 2 (#2/#3 seed cutoff), or 0 (none)
        private int slotsRemaining;
        private List<ArenaTeam> safeQualifiers;
        private List<ArenaTeam> tiedCandidates;
        private List<ArenaTeam> definiteEliminated;
        private String summary;
    }

    public boolean isPlayoffsActive(Arena arena, ArenaEliminationRules rules, List<ArenaMatch> allMatches) {
        if (arena == null) return false;
        boolean explicitFlag = rules != null && Boolean.TRUE.equals(rules.getPlayoffsEnabled());
        boolean hasPlayoffMatches = allMatches != null && allMatches.stream()
                .anyMatch(m -> m.getMatchKind() == ArenaMatchKind.TIE_BREAKER || (m.getMatchKind() != null && m.getMatchKind().isPlayoffBracketMatch()));
        return (explicitFlag || hasPlayoffMatches)
                && arena.getMatchMode() == ArenaMatchMode.CLASH_SQUAD
                && arena.getAdvancementType() == ArenaAdvancementType.POINT_BASED;
    }

    public boolean hasTop4Locked(List<ArenaTeam> teams, List<ArenaMatch> allMatches) {
        long finalists = teams.stream().filter(t -> t.getStatus() == ArenaTeamStatus.FINALIST).count();
        boolean startedPlayoffMatches = allMatches.stream()
                .anyMatch(m -> m.getMatchKind() != null && m.getMatchKind().isPlayoffBracketMatch());
        return finalists == 4 || startedPlayoffMatches;
    }

    public boolean isLeagueQuotaCompleted(
            Arena arena,
            List<ArenaTeam> activeTeams,
            Map<UUID, ArenaStanding> standingMap,
            List<ArenaRound> rounds,
            ArenaRound currentCompletingRound) {
        Integer quota = arena.getMatchesPerTeam();
        boolean allReachedQuota = quota != null && quota >= 1
                && !activeTeams.isEmpty() && !standingMap.isEmpty()
                && activeTeams.stream().allMatch(t -> {
                    ArenaStanding s = standingMap.get(t.getId());
                    return s != null && s.getMatchesPlayed() >= quota;
                });
        if (allReachedQuota) return true;
        Integer targetRounds = arena.getTotalRounds() != null ? arena.getTotalRounds() : quota;
        int leagueRoundCount = (int) rounds.stream()
                .filter(r -> r.getStatus() == ArenaRoundStatus.COMPLETED
                        || (currentCompletingRound != null && r.getId() != null && r.getId().equals(currentCompletingRound.getId())))
                .count();
        int currentNo = currentCompletingRound != null && currentCompletingRound.getRoundNo() != null
                ? currentCompletingRound.getRoundNo()
                : 0;
        return targetRounds != null && Math.max(leagueRoundCount, currentNo) >= targetRounds;
    }

    public CutoffTieAnalysis analyzeCutoffTies(
            List<ArenaTeam> activeTeams,
            List<ArenaStanding> sortedActiveStandings,
            Collection<ArenaMatch> verifiedMatches,
            ArenaEliminationRules rules,
            boolean forceOnPointsTie) {

        String mode = rules != null && "MATCH_ON_POINTS_TIE".equalsIgnoreCase(rules.getTieBreakerMode())
                ? "MATCH_ON_POINTS_TIE"
                : "STATS_FIRST";
        boolean matchOnPoints = forceOnPointsTie || "MATCH_ON_POINTS_TIE".equals(mode);

        if (sortedActiveStandings.size() < 3) {
            return CutoffTieAnalysis.builder()
                    .hasCutoffPointsTie(false)
                    .hasUnresolvedCutoffTie(false)
                    .cutoffBoundary(0)
                    .slotsRemaining(sortedActiveStandings.size())
                    .safeQualifiers(activeTeams)
                    .tiedCandidates(List.of())
                    .definiteEliminated(List.of())
                    .summary("Top qualifiers determined.")
                    .build();
        }

        // Check #4 vs #5 points tie (informational)
        boolean pointsTie45 = sortedActiveStandings.size() > 4
                && isSamePrimaryBucketWithUnresolvedTb(sortedActiveStandings, 3, 4, verifiedMatches);
        // Check #2 vs #3 points tie (informational)
        boolean pointsTie23 = isSamePrimaryBucketWithUnresolvedTb(sortedActiveStandings, 1, 2, verifiedMatches);
        boolean hasPointsTie = pointsTie45 || pointsTie23;

        // Priority 1: Elimination Cutoff #4 vs #5
        if (sortedActiveStandings.size() > 4) {
            int[] bucket = findCutoffBucket(sortedActiveStandings, 3, 4, verifiedMatches, matchOnPoints);
            if (bucket != null) {
                int start = bucket[0];
                int end = bucket[1];
                List<ArenaTeam> safe = subTeams(sortedActiveStandings, 0, start);
                List<ArenaTeam> tied = subTeams(sortedActiveStandings, start, end + 1);
                List<ArenaTeam> elim = subTeams(sortedActiveStandings, end + 1, sortedActiveStandings.size());
                int slots = 4 - start;
                return CutoffTieAnalysis.builder()
                        .hasCutoffPointsTie(true)
                        .hasUnresolvedCutoffTie(true)
                        .cutoffBoundary(4)
                        .slotsRemaining(slots)
                        .safeQualifiers(safe)
                        .tiedCandidates(tied)
                        .definiteEliminated(elim)
                        .summary("Top-4 elimination cutoff tie: " + tied.size() + " teams competing for " + slots + " Playoff spot(s).")
                        .build();
            }
        }

        // Priority 2: Top-2 Privilege Cutoff #2 vs #3 (everyone ranked >= 5 is safely eliminated)
        int[] bucket23 = findCutoffBucket(sortedActiveStandings, 1, 2, verifiedMatches, matchOnPoints);
        if (bucket23 != null) {
            int start = bucket23[0];
            int end = Math.min(bucket23[1], Math.min(3, sortedActiveStandings.size() - 1));
            List<ArenaTeam> safe = subTeams(sortedActiveStandings, 0, start);
            List<ArenaTeam> tied = subTeams(sortedActiveStandings, start, end + 1);
            List<ArenaTeam> elim = sortedActiveStandings.size() > 4
                    ? subTeams(sortedActiveStandings, 4, sortedActiveStandings.size())
                    : List.of();
            int slots = 2 - start;
            return CutoffTieAnalysis.builder()
                    .hasCutoffPointsTie(true)
                    .hasUnresolvedCutoffTie(true)
                    .cutoffBoundary(2)
                    .slotsRemaining(slots)
                    .safeQualifiers(safe)
                    .tiedCandidates(tied)
                    .definiteEliminated(elim)
                    .summary("Top-2 Qualifier 1 cutoff tie: " + tied.size() + " teams tied for #2 seed advantage.")
                    .build();
        }

        // Clean Top 4!
        int topLimit = Math.min(4, sortedActiveStandings.size());
        List<ArenaTeam> top4 = subTeams(sortedActiveStandings, 0, topLimit);
        List<ArenaTeam> elim = sortedActiveStandings.size() > 4
                ? subTeams(sortedActiveStandings, 4, sortedActiveStandings.size())
                : List.of();

        String note = hasPointsTie
                ? "Points & Booyahs tie at cutoff cleanly resolved by Round Diff / Head-to-Head (you can still launch a Tie-Breaker match if preferred)."
                : "Top 4 seeded teams cleanly qualified for Playoffs.";

        return CutoffTieAnalysis.builder()
                .hasCutoffPointsTie(hasPointsTie)
                .hasUnresolvedCutoffTie(false)
                .cutoffBoundary(0)
                .slotsRemaining(0)
                .safeQualifiers(top4)
                .tiedCandidates(List.of())
                .definiteEliminated(elim)
                .summary(note)
                .build();
    }

    public ArenaPlayoffBracketDto buildBracketDto(Arena arena, boolean includeCredentials) {
        if (arena == null) return null;
        ArenaEliminationRules rules = auditService.parseEliminationRules(arena.getRulesJson());
        List<ArenaMatch> allMatches = arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()).stream()
                .filter(m -> m.getRound() == null || !Boolean.TRUE.equals(m.getRound().getIsDeleted()))
                .toList();
        if (!isPlayoffsActive(arena, rules, allMatches)) {
            return null;
        }

        List<ArenaTeam> allTeams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId());
        List<ArenaRound> rounds = arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arena.getId());
        List<ArenaMatch> verifiedMatches = allMatches.stream()
                .filter(m -> m.getStatus() == ArenaMatchStatus.VERIFIED)
                .toList();

        List<ArenaStanding> standings = new ArrayList<>(standingRepository.findOrderedByArenaId(arena.getId()));
        ArenaScoringService.sortStandingsWithTieBreakers(standings, verifiedMatches);

        List<ArenaTeam> activeTeams = allTeams.stream()
                .filter(t -> t.getStatus() == ArenaTeamStatus.ACTIVE || t.getStatus() == ArenaTeamStatus.FINALIST)
                .toList();
        Map<UUID, ArenaStanding> standingMap = standings.stream()
                .collect(Collectors.toMap(s -> s.getArenaTeam().getId(), s -> s, (a, b) -> a));

        List<ArenaStanding> sortedActiveStandings = activeTeams.stream()
                .map(t -> standingMap.get(t.getId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(ArrayList::new));
        ArenaScoringService.sortStandingsWithTieBreakers(sortedActiveStandings, verifiedMatches);

        ArenaMatch q1 = latestMatchOfKind(allMatches, ArenaMatchKind.QUALIFIER_1);
        ArenaMatch elim = latestMatchOfKind(allMatches, ArenaMatchKind.ELIMINATOR);
        ArenaMatch wp = latestMatchOfKind(allMatches, ArenaMatchKind.WAITING_PLAYOFF);
        ArenaMatch sf = latestMatchOfKind(allMatches, ArenaMatchKind.SEMI_FINAL);
        ArenaMatch gf = latestMatchOfKind(allMatches, ArenaMatchKind.GRAND_FINAL);

        ArenaTeam wt1 = loserOf(q1);
        ArenaTeam wt2 = loserOf(elim);
        ArenaTeam fourthPlace = loserOf(wp);
        ArenaTeam thirdPlace = loserOf(sf);

        // Determine seeds (prefer explicit finalist seeds 1..4 once locked, else top 4 active standings)
        List<ArenaTeam> lockedSeeds = allTeams.stream()
                .filter(t -> t.getSeed() != null && t.getSeed() >= 1 && t.getSeed() <= 4
                        && (t.getStatus() == ArenaTeamStatus.FINALIST
                        || t.getStatus() == ArenaTeamStatus.CHAMPION
                        || t.getStatus() == ArenaTeamStatus.COMPLETED
                        || hasMatchKind(allMatches, ArenaMatchKind.QUALIFIER_1)))
                .sorted(Comparator.comparingInt(ArenaTeam::getSeed))
                .toList();
        List<ArenaTeam> seedSource = lockedSeeds.size() == 4
                ? lockedSeeds
                : sortedActiveStandings.stream().map(ArenaStanding::getArenaTeam).limit(4).toList();

        List<ArenaPlayoffBracketDto.SeedSlot> seedSlots = new ArrayList<>();
        for (int i = 0; i < seedSource.size(); i++) {
            seedSlots.add(ArenaPlayoffBracketDto.SeedSlot.builder()
                    .seed(i + 1)
                    .arenaTeamId(seedSource.get(i).getId())
                    .teamName(seedSource.get(i).getTeamName())
                    .build());
        }

        CutoffTieAnalysis tieAnalysis = analyzeCutoffTies(
                activeTeams, sortedActiveStandings, verifiedMatches, rules, false);

        String stage = resolveStageName(arena, allTeams, rounds, allMatches, q1, elim, wp, sf, gf, tieAnalysis);

        return ArenaPlayoffBracketDto.builder()
                .enabled(true)
                .tieBreakerMode(rules.getTieBreakerMode() != null ? rules.getTieBreakerMode() : "STATS_FIRST")
                .stage(stage)
                .hasCutoffPointsTie(tieAnalysis.isHasCutoffPointsTie())
                .hasUnresolvedCutoffTie(tieAnalysis.isHasUnresolvedCutoffTie())
                .cutoffTieSummary(tieAnalysis.getSummary())
                .seeds(seedSlots)
                .qualifier1(q1 != null ? auditService.mapMatchDto(q1, includeCredentials) : null)
                .eliminator(elim != null ? auditService.mapMatchDto(elim, includeCredentials) : null)
                .waitingMatch(wp != null ? auditService.mapMatchDto(wp, includeCredentials) : null)
                .semiFinal(sf != null ? auditService.mapMatchDto(sf, includeCredentials) : null)
                .grandFinal(gf != null ? auditService.mapMatchDto(gf, includeCredentials) : null)
                .wt1TeamId(wt1 != null ? wt1.getId() : null)
                .wt1TeamName(wt1 != null ? wt1.getTeamName() : null)
                .wt2TeamId(wt2 != null ? wt2.getId() : null)
                .wt2TeamName(wt2 != null ? wt2.getTeamName() : null)
                .thirdPlaceTeamId(thirdPlace != null ? thirdPlace.getId() : arena.getThirdPlaceTeamId())
                .thirdPlaceTeamName(thirdPlace != null ? thirdPlace.getTeamName() : findTeamName(allTeams, arena.getThirdPlaceTeamId()))
                .fourthPlaceTeamId(fourthPlace != null ? fourthPlace.getId() : null)
                .fourthPlaceTeamName(fourthPlace != null ? fourthPlace.getTeamName() : null)
                .build();
    }

    public static ArenaMatch latestMatchOfKind(List<ArenaMatch> matches, ArenaMatchKind kind) {
        ArenaMatch found = null;
        for (ArenaMatch m : matches) {
            if (m.getMatchKind() == kind) {
                found = m;
            }
        }
        return found;
    }

    public static ArenaTeam loserOf(ArenaMatch match) {
        if (match == null || match.getStatus() != ArenaMatchStatus.VERIFIED || match.getWinner() == null) {
            return null;
        }
        UUID wId = match.getWinner().getId();
        if (match.getTeamA() != null && !match.getTeamA().getId().equals(wId)) return match.getTeamA();
        if (match.getTeamB() != null && !match.getTeamB().getId().equals(wId)) return match.getTeamB();
        return null;
    }

    private boolean hasMatchKind(List<ArenaMatch> matches, ArenaMatchKind kind) {
        return matches.stream().anyMatch(m -> m.getMatchKind() == kind);
    }

    private String resolveStageName(
            Arena arena,
            List<ArenaTeam> allTeams,
            List<ArenaRound> rounds,
            List<ArenaMatch> allMatches,
            ArenaMatch q1,
            ArenaMatch elim,
            ArenaMatch wp,
            ArenaMatch sf,
            ArenaMatch gf,
            CutoffTieAnalysis tieAnalysis) {
        if (arena.getStatus() == ArenaStatus.ARENA_COMPLETED) return "COMPLETED";
        if (gf != null) return "STAGE_4_FINAL";
        if (sf != null) return "STAGE_3_SEMI";
        if (wp != null) return "STAGE_2_WAITING";
        if (q1 != null || elim != null) return "STAGE_1";
        if (hasTop4Locked(allTeams, allMatches)) return "TOP4_READY";
        if (allMatches.stream().anyMatch(m -> m.getMatchKind() == ArenaMatchKind.TIE_BREAKER)) return "TIE_BREAKER";
        if (!rounds.isEmpty() && tieAnalysis.isHasUnresolvedCutoffTie()) return "TIE_BREAKER";
        return "LEAGUE";
    }

    private String findTeamName(List<ArenaTeam> teams, UUID teamId) {
        if (teamId == null) return null;
        return teams.stream().filter(t -> t.getId().equals(teamId)).map(ArenaTeam::getTeamName).findFirst().orElse(null);
    }

    private boolean isSamePrimaryBucketWithUnresolvedTb(
            List<ArenaStanding> sorted,
            int idxA,
            int idxB,
            Collection<ArenaMatch> verifiedMatches) {
        if (idxB >= sorted.size()) return false;
        ArenaStanding a = sorted.get(idxA);
        ArenaStanding b = sorted.get(idxB);
        if (!ArenaScoringService.samePrimaryMetrics(a, b)) return false;
        Set<UUID> pair = Set.of(a.getArenaTeam().getId(), b.getArenaTeam().getId());
        Map<UUID, Integer> tb = ArenaScoringService.countMatchWinsWithinGroup(verifiedMatches, pair, true);
        return Objects.equals(tb.getOrDefault(a.getArenaTeam().getId(), 0), tb.getOrDefault(b.getArenaTeam().getId(), 0));
    }

    private int[] findCutoffBucket(
            List<ArenaStanding> sorted,
            int idxLeft,
            int idxRight,
            Collection<ArenaMatch> verifiedMatches,
            boolean matchOnPoints) {
        ArenaStanding left = sorted.get(idxLeft);
        ArenaStanding right = sorted.get(idxRight);
        if (!areTiedAtCutoff(left, right, sorted, verifiedMatches, matchOnPoints)) {
            return null;
        }
        int start = idxLeft;
        while (start > 0 && areTiedAtCutoff(sorted.get(start - 1), sorted.get(start), sorted, verifiedMatches, matchOnPoints)) {
            start--;
        }
        int end = idxRight;
        while (end + 1 < sorted.size() && areTiedAtCutoff(sorted.get(end), sorted.get(end + 1), sorted, verifiedMatches, matchOnPoints)) {
            end++;
        }
        return new int[]{start, end};
    }

    private boolean areTiedAtCutoff(
            ArenaStanding a,
            ArenaStanding b,
            List<ArenaStanding> allSorted,
            Collection<ArenaMatch> verifiedMatches,
            boolean matchOnPoints) {
        if (!ArenaScoringService.samePrimaryMetrics(a, b)) return false;

        // Collect full primary bucket containing a & b so tie-breaker/H2H checks mirror leaderboard sorting
        Set<UUID> primaryBucketIds = allSorted.stream()
                .filter(s -> ArenaScoringService.samePrimaryMetrics(s, a))
                .map(s -> s.getArenaTeam().getId())
                .collect(Collectors.toSet());
        Map<UUID, Integer> tbWins = ArenaScoringService.countMatchWinsWithinGroup(verifiedMatches, primaryBucketIds, true);
        int tbA = tbWins.getOrDefault(a.getArenaTeam().getId(), 0);
        int tbB = tbWins.getOrDefault(b.getArenaTeam().getId(), 0);
        if (tbA != tbB) return false;

        if (matchOnPoints) return true;

        int rdA = a.getRoundDiff() != null ? a.getRoundDiff() : 0;
        int rdB = b.getRoundDiff() != null ? b.getRoundDiff() : 0;
        if (rdA != rdB) return false;

        Set<UUID> subBucketIds = allSorted.stream()
                .filter(s -> ArenaScoringService.samePrimaryMetrics(s, a)
                        && tbWins.getOrDefault(s.getArenaTeam().getId(), 0) == tbA
                        && (s.getRoundDiff() != null ? s.getRoundDiff() : 0) == rdA)
                .map(s -> s.getArenaTeam().getId())
                .collect(Collectors.toSet());
        Map<UUID, Integer> h2hWins = ArenaScoringService.countMatchWinsWithinGroup(verifiedMatches, subBucketIds, false);
        int hA = h2hWins.getOrDefault(a.getArenaTeam().getId(), 0);
        int hB = h2hWins.getOrDefault(b.getArenaTeam().getId(), 0);
        return hA == hB;
    }

    private List<ArenaTeam> subTeams(List<ArenaStanding> sorted, int startInclusive, int endExclusive) {
        if (startInclusive >= endExclusive || startInclusive >= sorted.size()) return List.of();
        int safeEnd = Math.min(endExclusive, sorted.size());
        List<ArenaTeam> result = new ArrayList<>(safeEnd - startInclusive);
        for (int i = startInclusive; i < safeEnd; i++) {
            result.add(sorted.get(i).getArenaTeam());
        }
        return result;
    }
}
