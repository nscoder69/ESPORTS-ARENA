package com.esports.arena;

import com.esports.dto.arena.ArenaRoundDto;
import com.esports.dto.arena.ArenaRoundPreviewDto;
import com.esports.entity.*;
import com.esports.repository.*;
import com.esports.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ArenaCalculatorAndShuffleTest {

    @Mock private ArenaRepository arenaRepository;
    @Mock private ArenaTeamRepository arenaTeamRepository;
    @Mock private ArenaTeamMemberRepository arenaTeamMemberRepository;
    @Mock private ArenaRoundRepository arenaRoundRepository;
    @Mock private ArenaMatchRepository arenaMatchRepository;
    @Mock private ArenaMatchParticipantRepository participantRepository;
    @Mock private ArenaMatchResultRepository resultRepository;
    @Mock private ArenaStandingRepository standingRepository;
    @Mock private ArenaAuditLogRepository auditLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private RealtimeEventPublisher realtimeEventPublisher;

    private ArenaAuditService auditService;
    private ArenaPlayoffService playoffService;
    private ArenaCalculatorService calculatorService;
    private ArenaShuffleService shuffleService;
    private User adminUser;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        auditService = new ArenaAuditService(
                auditLogRepository, arenaTeamMemberRepository,
                participantRepository, resultRepository, userRepository, objectMapper);
        ArenaScoringService scoringService = new ArenaScoringService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, resultRepository,
                standingRepository, userRepository, notificationService, realtimeEventPublisher, auditService);
        playoffService = new ArenaPlayoffService(
                arenaMatchRepository, arenaTeamRepository, arenaRoundRepository, standingRepository, auditService);
        calculatorService = new ArenaCalculatorService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository, auditService);
        shuffleService = new ArenaShuffleService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, standingRepository,
                notificationService, realtimeEventPublisher, auditService, playoffService);
        // Keep reference active for potential future test checks
        assertNotNull(scoringService);

        Role adminRole = new Role();
        adminRole.setName("ROLE_SUPER_ADMIN");
        adminUser = new User();
        adminUser.setId(UUID.randomUUID());
        adminUser.setEmail("superadmin@test.com");
        adminUser.setRole(adminRole);

        when(userRepository.findByEmail("superadmin@test.com")).thenReturn(Optional.of(adminUser));
        when(arenaRoundRepository.save(any())).thenAnswer(inv -> {
            ArenaRound r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            return r;
        });
        when(arenaMatchRepository.save(any())).thenAnswer(inv -> {
            ArenaMatch m = inv.getArgument(0);
            if (m.getId() == null) m.setId(UUID.randomUUID());
            return m;
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 13, 25, 37, 50, 100})
    void balancedLobbySplitterNeverCreatesSingleTeamLobbyAndBalancesWithinOne(int teamCount) {
        List<Integer> sizes = ArenaCalculatorService.computeBalancedLobbySizes(teamCount, 13);
        int sum = sizes.stream().mapToInt(Integer::intValue).sum();
        assertEquals(teamCount, sum);
        assertTrue(sizes.stream().allMatch(s -> s >= 2), "Every lobby must have >= 2 teams");
        int min = Collections.min(sizes);
        int max = Collections.max(sizes);
        assertTrue(max - min <= 1, "Difference between largest and smallest lobby must be <= 1 for N=" + teamCount);
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 13, 25, 37, 50, 100})
    void fullMapShuffleAssignsEveryActiveTeamOncePerRound(int teamCount) {
        Arena arena = buildArena(ArenaMatchMode.FULL_MAP, ArenaAdvancementType.ELIMINATION, 13);
        List<ArenaTeam> teams = buildTeams(arena, teamCount);

        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arena.getId())).thenReturn(List.of());
        when(arenaTeamRepository.findByArenaIdAndStatusInAndIsDeletedFalseOrderByCreatedAtAsc(eq(arena.getId()), any()))
                .thenReturn(teams);
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of());

        List<ArenaMatchParticipant> savedParticipants = new ArrayList<>();
        when(participantRepository.save(any())).thenAnswer(inv -> {
            ArenaMatchParticipant p = inv.getArgument(0);
            if (p.getId() == null) p.setId(UUID.randomUUID());
            savedParticipants.add(p);
            return p;
        });
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(any())).thenAnswer(inv -> {
            UUID mid = inv.getArgument(0);
            return savedParticipants.stream().filter(p -> p.getMatch().getId().equals(mid)).toList();
        });

        ArenaRoundDto round = shuffleService.generateNextRound(arena.getId(), 12345L, adminUser.getEmail());

        assertEquals(teamCount, savedParticipants.size(), "Every team must appear once across all lobbies");
        Set<UUID> uniqueTeams = new HashSet<>();
        savedParticipants.forEach(p -> uniqueTeams.add(p.getArenaTeam().getId()));
        assertEquals(teamCount, uniqueTeams.size(), "No team may appear twice in a Full Map round");
        assertTrue(round.getMatches().stream().allMatch(m -> m.getParticipants().size() >= 2));
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 13, 25, 37})
    void clashSquadOddTeamCreatesChallengeAndEnforcesRestGap(int teamCount) {
        Arena arena = buildArena(ArenaMatchMode.CLASH_SQUAD, ArenaAdvancementType.ELIMINATION, 2);
        arena.setRestGapMinutes(15);
        List<ArenaTeam> teams = buildTeams(arena, teamCount);

        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arena.getId())).thenReturn(List.of());
        when(arenaTeamRepository.findByArenaIdAndStatusInAndIsDeletedFalseOrderByCreatedAtAsc(eq(arena.getId()), any()))
                .thenReturn(teams);
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of());

        List<ArenaMatchParticipant> savedParticipants = new ArrayList<>();
        when(participantRepository.save(any())).thenAnswer(inv -> {
            ArenaMatchParticipant p = inv.getArgument(0);
            savedParticipants.add(p);
            return p;
        });
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(any())).thenAnswer(inv -> {
            UUID mid = inv.getArgument(0);
            return savedParticipants.stream().filter(p -> p.getMatch().getId().equals(mid)).toList();
        });

        ArenaRoundDto round = shuffleService.generateNextRound(arena.getId(), 999L, adminUser.getEmail());

        int regularCount = (int) round.getMatches().stream().filter(m -> m.getMatchKind() == ArenaMatchKind.REGULAR).count();
        long challengeCount = round.getMatches().stream().filter(m -> m.getMatchKind() == ArenaMatchKind.CHALLENGE).count();
        assertEquals((teamCount - 1) / 2, regularCount);
        assertEquals(1, challengeCount);

        var regularTime = round.getMatches().get(0).getScheduledAt();
        var challengeMatch = round.getMatches().stream()
                .filter(m -> m.getMatchKind() == ArenaMatchKind.CHALLENGE)
                .findFirst().orElseThrow();
        assertNotNull(challengeMatch.getCountsForTeamId());
        assertEquals(15L, Duration.between(regularTime, challengeMatch.getScheduledAt()).toMinutes());

        // Challenged partner counter incremented and marked hasBeenChallenged
        long challengedTeamsCount = teams.stream().filter(t -> Boolean.TRUE.equals(t.getHasBeenChallenged())).count();
        assertEquals(1L, challengedTeamsCount);
    }

    @Test
    void calculatorPreviewFlagsOddFillerForPointBasedClashSquad() {
        Arena arena = buildArena(ArenaMatchMode.CLASH_SQUAD, ArenaAdvancementType.POINT_BASED, 2);
        List<ArenaTeam> teams = buildTeams(arena, 13);

        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(teams);
        when(arenaRoundRepository.countByArenaIdAndIsDeletedFalse(arena.getId())).thenReturn(0L);

        ArenaRoundPreviewDto preview = calculatorService.previewSchedule(
                arena.getId(), ArenaMatchMode.CLASH_SQUAD, ArenaAdvancementType.POINT_BASED, 3, 2, null, adminUser.getEmail());

        assertTrue(preview.getWillHaveUnpairedTeam());
        assertTrue(preview.getWillCreateFillerMatch());
        assertFalse(preview.getWillCreateChallengeMatch());
        assertEquals(6, preview.getRegularMatchesPerRound());
        assertEquals(7, preview.getLobbiesPerRound());
        assertEquals(3, preview.getSuggestedRounds());
    }

    private List<ArenaRound> setupPointBasedMultiRoundHarness(
            Arena arena,
            List<ArenaTeam> teams,
            Map<UUID, Integer> playedCounts) {
        List<ArenaRound> savedRounds = new ArrayList<>();
        List<ArenaMatch> savedMatches = new ArrayList<>();
        List<ArenaMatchParticipant> savedParticipants = new ArrayList<>();

        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arena.getId())).thenReturn(savedRounds);
        when(arenaTeamRepository.findByArenaIdAndStatusInAndIsDeletedFalseOrderByCreatedAtAsc(eq(arena.getId()), any()))
                .thenReturn(teams);
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(savedMatches);
        doAnswer(inv -> {
            ArenaRound r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            savedRounds.add(r);
            return r;
        }).when(arenaRoundRepository).save(any());
        doAnswer(inv -> {
            ArenaMatch m = inv.getArgument(0);
            if (m.getId() == null) m.setId(UUID.randomUUID());
            savedMatches.add(m);
            return m;
        }).when(arenaMatchRepository).save(any());
        doAnswer(inv -> {
            ArenaMatchParticipant p = inv.getArgument(0);
            if (p.getId() == null) p.setId(UUID.randomUUID());
            savedParticipants.add(p);
            return p;
        }).when(participantRepository).save(any());
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(any())).thenAnswer(inv -> {
            UUID mid = inv.getArgument(0);
            return savedParticipants.stream().filter(p -> p.getMatch().getId().equals(mid)).toList();
        });
        when(standingRepository.findOrderedByArenaId(arena.getId())).thenAnswer(inv -> teams.stream().map(t -> {
            ArenaStanding s = new ArenaStanding();
            s.setArena(arena);
            s.setArenaTeam(t);
            s.setMatchesPlayed(playedCounts.getOrDefault(t.getId(), 0));
            return s;
        }).toList());
        return savedRounds;
    }

    private void recordCountingMatches(ArenaRoundDto roundDto, Map<UUID, Integer> playedCounts) {
        for (var m : roundDto.getMatches()) {
            for (var p : m.getParticipants()) {
                if (m.getCountsForTeamId() == null || m.getCountsForTeamId().equals(p.getArenaTeamId())) {
                    playedCounts.merge(p.getArenaTeamId(), 1, Integer::sum);
                }
            }
        }
    }

    @Test
    void pointBasedCsFillerCountsForBothAndTracksPerTeamQuotaAcrossRounds() {
        Arena arena = buildArena(ArenaMatchMode.CLASH_SQUAD, ArenaAdvancementType.POINT_BASED, 2);
        arena.setMatchesPerTeam(3);
        List<ArenaTeam> teams = buildTeams(arena, 7);

        Map<UUID, Integer> playedCounts = new HashMap<>();
        teams.forEach(t -> playedCounts.put(t.getId(), 0));
        List<ArenaRound> savedRounds = setupPointBasedMultiRoundHarness(arena, teams, playedCounts);

        // Round 1: 7 teams -> 3 REGULAR + 1 FILLER (countsForTeam == null -> BOTH count -> partner reaches 2/3!)
        ArenaRoundDto r1 = shuffleService.generateNextRound(arena.getId(), 101L, adminUser.getEmail());
        assertEquals(4, r1.getMatches().size());
        var r1Filler = r1.getMatches().stream().filter(m -> m.getMatchKind() == ArenaMatchKind.FILLER).findFirst().orElseThrow();
        assertNull(r1Filler.getCountsForTeamId(), "R1 filler partner has >= 2 left, so filler must count for BOTH teams");

        recordCountingMatches(r1, playedCounts);
        assertEquals(1L, playedCounts.values().stream().filter(c -> c == 2).count());
        assertEquals(6L, playedCounts.values().stream().filter(c -> c == 1).count());
        savedRounds.get(0).setStatus(ArenaRoundStatus.COMPLETED);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);

        // Round 2: 7 needing -> 3 REGULAR + 1 FILLER (countsForTeam == null -> R1 partner reaches 3/3, R2 partner reaches 3/3)
        ArenaRoundDto r2 = shuffleService.generateNextRound(arena.getId(), 202L, adminUser.getEmail());
        assertEquals(4, r2.getMatches().size());
        var r2Filler = r2.getMatches().stream().filter(m -> m.getMatchKind() == ArenaMatchKind.FILLER).findFirst().orElseThrow();
        assertNull(r2Filler.getCountsForTeamId(), "R2 still has partners with >= 2 quota remaining");
        recordCountingMatches(r2, playedCounts);
        assertEquals(2L, playedCounts.values().stream().filter(c -> c == 3).count());
        assertEquals(5L, playedCounts.values().stream().filter(c -> c == 2).count());
        savedRounds.get(1).setStatus(ArenaRoundStatus.COMPLETED);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);

        // Round 3: 2 teams already at 3/3 sit out Regulars; 5 remaining teams play 2 REGULAR + 1 single-sided volunteer FILLER
        ArenaRoundDto r3 = shuffleService.generateNextRound(arena.getId(), 303L, adminUser.getEmail());
        assertEquals(3, r3.getMatches().size());
        var r3Filler = r3.getMatches().stream().filter(m -> m.getMatchKind() == ArenaMatchKind.FILLER).findFirst().orElseThrow();
        assertNotNull(r3Filler.getCountsForTeamId(), "Final 21st slot uses single-sided volunteer so nobody exceeds 3 matches");
        recordCountingMatches(r3, playedCounts);
        assertTrue(playedCounts.values().stream().allMatch(c -> c == 3), "Every team finishes with exact quota = 3 matches");

        // Round 4 rejected once all teams completed quota
        savedRounds.get(2).setStatus(ArenaRoundStatus.COMPLETED);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);
        assertThrows(ResponseStatusException.class,
                () -> shuffleService.generateNextRound(arena.getId(), 404L, adminUser.getEmail()));
    }

    @Test
    void pointBasedCsOddTeamsWithEvenMatchesPerTeamSkipsFinishedTeamInRound2() {
        Arena arena = buildArena(ArenaMatchMode.CLASH_SQUAD, ArenaAdvancementType.POINT_BASED, 2);
        arena.setMatchesPerTeam(2);
        List<ArenaTeam> teams = buildTeams(arena, 7);

        Map<UUID, Integer> playedCounts = new HashMap<>();
        teams.forEach(t -> playedCounts.put(t.getId(), 0));
        List<ArenaRound> savedRounds = setupPointBasedMultiRoundHarness(arena, teams, playedCounts);

        ArenaRoundDto r1 = shuffleService.generateNextRound(arena.getId(), 555L, adminUser.getEmail());
        assertEquals(4, r1.getMatches().size());
        assertTrue(r1.getMatches().stream().allMatch(m -> m.getCountsForTeamId() == null));
        recordCountingMatches(r1, playedCounts);
        assertEquals(1L, playedCounts.values().stream().filter(c -> c == 2).count());

        savedRounds.get(0).setStatus(ArenaRoundStatus.COMPLETED);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);

        // Round 2: Only 6 teams still need 1 match -> 3 REGULAR matches, ZERO fillers needed!
        ArenaRoundDto r2 = shuffleService.generateNextRound(arena.getId(), 666L, adminUser.getEmail());
        assertEquals(3, r2.getMatches().size());
        assertTrue(r2.getMatches().stream().allMatch(m -> m.getMatchKind() == ArenaMatchKind.REGULAR));
    }

    @Test
    void generateNextRoundRejectsDuplicateGenerationWhileInProgress() {
        Arena arena = buildArena(ArenaMatchMode.FULL_MAP, ArenaAdvancementType.ELIMINATION, 13);
        arena.setStatus(ArenaStatus.ROUND_IN_PROGRESS);
        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));

        assertThrows(ResponseStatusException.class,
                () -> shuffleService.generateNextRound(arena.getId(), null, adminUser.getEmail()));
    }

    private Arena buildArena(ArenaMatchMode mode, ArenaAdvancementType adv, int lobbySize) {
        Arena a = new Arena();
        a.setId(UUID.randomUUID());
        a.setName("Test Arena");
        a.setTeamType(ArenaTeamType.SQUAD);
        a.setStatus(ArenaStatus.MODE_SELECTED);
        a.setMatchMode(mode);
        a.setAdvancementType(adv);
        a.setLobbySize(lobbySize);
        a.setFinalistCount(lobbySize);
        a.setRestGapMinutes(10);
        a.setShuffleStrategy(ArenaShuffleStrategy.RANDOM);
        return a;
    }

    private List<ArenaTeam> buildTeams(Arena arena, int count) {
        List<ArenaTeam> list = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            ArenaTeam t = new ArenaTeam();
            t.setId(UUID.randomUUID());
            t.setArena(arena);
            t.setTeamName("Team " + i);
            t.setStatus(ArenaTeamStatus.ACTIVE);
            t.setCreatedAt(LocalDateTime.now().minusMinutes(count - i));
            User cap = new User();
            cap.setId(UUID.randomUUID());
            cap.setEmail("cap" + i + "@test.com");
            t.setCaptain(cap);
            list.add(t);
        }
        return list;
    }
}
