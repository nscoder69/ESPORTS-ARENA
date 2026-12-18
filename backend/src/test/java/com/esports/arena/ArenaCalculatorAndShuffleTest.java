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
    private ArenaCalculatorService calculatorService;
    private ArenaShuffleService shuffleService;
    private User adminUser;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        auditService = new ArenaAuditService(
                auditLogRepository, arenaTeamMemberRepository,
                participantRepository, resultRepository, userRepository, objectMapper);
        calculatorService = new ArenaCalculatorService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository, auditService);
        shuffleService = new ArenaShuffleService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, standingRepository,
                notificationService, realtimeEventPublisher, auditService);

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
