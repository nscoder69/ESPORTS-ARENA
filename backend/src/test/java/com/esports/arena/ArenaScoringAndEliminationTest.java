package com.esports.arena;

import com.esports.dto.arena.AdvancementConfirmRequest;
import com.esports.dto.arena.ArenaMatchDto;
import com.esports.dto.arena.ArenaScoreSubmitRequest;
import com.esports.dto.arena.ArenaStandingDto;
import com.esports.entity.*;
import com.esports.repository.*;
import com.esports.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ArenaScoringAndEliminationTest {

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
    @Mock private WalletRepository walletRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private NotificationService notificationService;
    @Mock private RealtimeEventPublisher realtimeEventPublisher;

    private ArenaAuditService auditService;
    private ArenaScoringService scoringService;
    private ArenaShuffleService shuffleService;
    private ArenaEliminationService eliminationService;
    private User adminUser;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        auditService = new ArenaAuditService(
                auditLogRepository, arenaTeamMemberRepository,
                participantRepository, resultRepository, userRepository, objectMapper);
        scoringService = new ArenaScoringService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, resultRepository,
                standingRepository, userRepository, notificationService, realtimeEventPublisher, auditService);
        shuffleService = new ArenaShuffleService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, standingRepository,
                notificationService, realtimeEventPublisher, auditService);
        eliminationService = new ArenaEliminationService(
                arenaRepository, arenaTeamRepository, arenaTeamMemberRepository,
                arenaRoundRepository, arenaMatchRepository, participantRepository,
                resultRepository, standingRepository, userRepository,
                walletRepository, transactionRepository,
                notificationService, realtimeEventPublisher, auditService,
                scoringService, shuffleService, objectMapper);

        Role adminRole = new Role();
        adminRole.setName("ROLE_SUPER_ADMIN");
        adminUser = new User();
        adminUser.setId(UUID.randomUUID());
        adminUser.setEmail("superadmin@test.com");
        adminUser.setRole(adminRole);
        when(userRepository.findByEmail("superadmin@test.com")).thenReturn(Optional.of(adminUser));
    }

    @Test
    void clashSquadScoringDeterminesWinnerByRoundsWonAndRejectsTie() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.POINT_BASED);

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setArena(arena);
        round.setRoundNo(1);
        round.setStatus(ArenaRoundStatus.IN_PROGRESS);

        ArenaTeam teamA = team(arena, "Alpha");
        ArenaTeam teamB = team(arena, "Bravo");

        ArenaMatch match = new ArenaMatch();
        match.setId(UUID.randomUUID());
        match.setArena(arena);
        match.setRound(round);
        match.setMatchKind(ArenaMatchKind.REGULAR);
        match.setTeamA(teamA);
        match.setTeamB(teamB);

        List<ArenaMatchParticipant> participants = List.of(
                participant(match, teamA, 1),
                participant(match, teamB, 2)
        );
        when(arenaMatchRepository.findByIdAndIsDeletedFalse(match.getId())).thenReturn(Optional.of(match));
        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(match.getId())).thenReturn(participants);
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(teamA, teamB));
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(match));

        List<ArenaMatchResult> savedResults = new ArrayList<>();
        when(resultRepository.save(any())).thenAnswer(inv -> {
            ArenaMatchResult r = inv.getArgument(0);
            savedResults.add(r);
            return r;
        });
        when(resultRepository.findByMatchIdAndIsDeletedFalse(match.getId())).thenReturn(List.of());
        when(resultRepository.findByMatchIdInAndIsDeletedFalse(any())).thenAnswer(inv -> savedResults);
        when(arenaMatchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Equal rounds (e.g. 4-4) throws 400 since CS matches cannot end tied
        ArenaScoreSubmitRequest badReq = new ArenaScoreSubmitRequest();
        badReq.setResults(List.of(csEntry(teamA.getId(), 4, false), csEntry(teamB.getId(), 4, false)));
        assertThrows(ResponseStatusException.class,
                () -> scoringService.submitMatchResults(match.getId(), badReq, adminUser.getEmail()));

        // Over target 8 rounds (>8) throws 400 in Clash Squad Point-Based
        ArenaScoreSubmitRequest overCapReq = new ArenaScoreSubmitRequest();
        overCapReq.setResults(List.of(csEntry(teamA.getId(), 9, false), csEntry(teamB.getId(), 5, false)));
        assertThrows(ResponseStatusException.class,
                () -> scoringService.submitMatchResults(match.getId(), overCapReq, adminUser.getEmail()));

        // Admin-configured win points + fixed Point-Based loss table (0..3 -> 0, 4 -> 0.2, 5 -> 0.3, 6 -> 0.4, 7 -> 0.5)
        arena.setScoringConfigJson("{\"csTargetRounds\":8,\"csWinPoints\":3.00,\"csCloseLossPoints\":1.00,\"csCloseLossMinRounds\":2,\"csLossPoints\":0.10}");
        int[] loserRounds = {0, 1, 2, 3, 4, 5, 6, 7};
        String[] expectedLossPts = {"0.00", "0.00", "0.00", "0.00", "0.20", "0.30", "0.40", "0.50"};
        for (int i = 0; i < loserRounds.length; i++) {
            savedResults.clear();
            ArenaScoreSubmitRequest req = new ArenaScoreSubmitRequest();
            req.setResults(List.of(csEntry(teamA.getId(), 8, false), csEntry(teamB.getId(), loserRounds[i], false)));
            ArenaMatchDto dto = scoringService.submitMatchResults(match.getId(), req, adminUser.getEmail());
            assertEquals(teamA.getId(), dto.getWinnerId());

            ArenaMatchResult resA = savedResults.stream().filter(r -> r.getArenaTeam().getId().equals(teamA.getId())).findFirst().orElseThrow();
            ArenaMatchResult resB = savedResults.stream().filter(r -> r.getArenaTeam().getId().equals(teamB.getId())).findFirst().orElseThrow();
            assertEquals(new BigDecimal("3.00"), resA.getPoints());
            assertEquals(new BigDecimal(expectedLossPts[i]), resB.getPoints());
        }
    }

    @Test
    void clashSquadEliminationPreservesConfigurableLossPoints() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        arena.setScoringConfigJson("{\"csWinPoints\":2.00,\"csCloseLossPoints\":0.50,\"csCloseLossMinRounds\":3,\"csLossPoints\":0.00}");

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setArena(arena);
        round.setRoundNo(1);
        round.setStatus(ArenaRoundStatus.IN_PROGRESS);

        ArenaTeam teamA = team(arena, "ElimA");
        ArenaTeam teamB = team(arena, "ElimB");

        ArenaMatch match = new ArenaMatch();
        match.setId(UUID.randomUUID());
        match.setArena(arena);
        match.setRound(round);
        match.setMatchKind(ArenaMatchKind.REGULAR);
        match.setTeamA(teamA);
        match.setTeamB(teamB);

        when(arenaMatchRepository.findByIdAndIsDeletedFalse(match.getId())).thenReturn(Optional.of(match));
        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(match.getId())).thenReturn(
                List.of(participant(match, teamA, 1), participant(match, teamB, 2)));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(teamA, teamB));
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(match));

        List<ArenaMatchResult> savedResults = new ArrayList<>();
        when(resultRepository.save(any())).thenAnswer(inv -> {
            ArenaMatchResult r = inv.getArgument(0);
            savedResults.add(r);
            return r;
        });
        when(resultRepository.findByMatchIdAndIsDeletedFalse(match.getId())).thenReturn(List.of());
        when(resultRepository.findByMatchIdInAndIsDeletedFalse(any())).thenAnswer(inv -> savedResults);
        when(arenaMatchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ArenaScoreSubmitRequest req = new ArenaScoreSubmitRequest();
        req.setResults(List.of(csEntry(teamA.getId(), 8, false), csEntry(teamB.getId(), 3, false)));
        scoringService.submitMatchResults(match.getId(), req, adminUser.getEmail());

        ArenaMatchResult resB = savedResults.stream().filter(r -> r.getArenaTeam().getId().equals(teamB.getId())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("0.50"), resB.getPoints());
    }

    @Test
    void fillerMatchCountsOnlyForUnpairedTeamInStandings() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.POINT_BASED);

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setArena(arena);
        round.setRoundNo(1);
        round.setStatus(ArenaRoundStatus.IN_PROGRESS);

        ArenaTeam unpaired = team(arena, "Unpaired");
        ArenaTeam fillerPartner = team(arena, "FillerPartner");

        ArenaMatch fillerMatch = new ArenaMatch();
        fillerMatch.setId(UUID.randomUUID());
        fillerMatch.setArena(arena);
        fillerMatch.setRound(round);
        fillerMatch.setMatchKind(ArenaMatchKind.FILLER);
        fillerMatch.setTeamA(unpaired);
        fillerMatch.setTeamB(fillerPartner);
        fillerMatch.setCountsForTeam(unpaired);

        when(arenaMatchRepository.findByIdAndIsDeletedFalse(fillerMatch.getId())).thenReturn(Optional.of(fillerMatch));
        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(fillerMatch.getId())).thenReturn(
                List.of(participant(fillerMatch, unpaired, 1), participant(fillerMatch, fillerPartner, 2)));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()))
                .thenReturn(List.of(unpaired, fillerPartner));
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()))
                .thenReturn(List.of(fillerMatch));

        List<ArenaMatchResult> savedResults = new ArrayList<>();
        when(resultRepository.save(any())).thenAnswer(inv -> {
            ArenaMatchResult r = inv.getArgument(0);
            savedResults.add(r);
            return r;
        });
        when(resultRepository.findByMatchIdAndIsDeletedFalse(fillerMatch.getId())).thenReturn(List.of());
        when(resultRepository.findByMatchIdInAndIsDeletedFalse(any())).thenAnswer(inv -> savedResults);
        when(arenaMatchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Filler partner wins 8-2 exhibition -> partner still must NOT gain standings points!
        ArenaScoreSubmitRequest req = new ArenaScoreSubmitRequest();
        req.setResults(List.of(csEntry(unpaired.getId(), 2, false), csEntry(fillerPartner.getId(), 8, false)));
        scoringService.submitMatchResults(fillerMatch.getId(), req, adminUser.getEmail());

        ArenaMatchResult unpairedRes = savedResults.stream().filter(r -> r.getArenaTeam().getId().equals(unpaired.getId())).findFirst().orElseThrow();
        ArenaMatchResult partnerRes = savedResults.stream().filter(r -> r.getArenaTeam().getId().equals(fillerPartner.getId())).findFirst().orElseThrow();
        assertTrue(unpairedRes.getCountsForStandings());
        assertFalse(partnerRes.getCountsForStandings());

        List<ArenaStandingDto> standings = scoringService.recomputeStandings(arena.getId());
        ArenaStandingDto partnerStanding = standings.stream().filter(s -> s.getArenaTeamId().equals(fillerPartner.getId())).findFirst().orElseThrow();
        assertEquals(0, partnerStanding.getMatchesPlayed());
        assertEquals(new BigDecimal("0.00"), partnerStanding.getTotalPoints());
    }

    @Test
    void dualCountingFillerCountsForBothTeamsAndTracksMatchesPlayed() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.POINT_BASED);

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setArena(arena);
        round.setRoundNo(1);
        round.setStatus(ArenaRoundStatus.IN_PROGRESS);

        ArenaTeam bross = team(arena, "Bross");
        ArenaTeam teamAlpha = team(arena, "Team Alpha");
        ArenaTeam teamBravo = team(arena, "Team Bravo");

        ArenaMatch regularMatch = new ArenaMatch();
        regularMatch.setId(UUID.randomUUID());
        regularMatch.setArena(arena);
        regularMatch.setRound(round);
        regularMatch.setMatchKind(ArenaMatchKind.REGULAR);
        regularMatch.setTeamA(teamAlpha);
        regularMatch.setTeamB(teamBravo);

        ArenaMatch dualFiller = new ArenaMatch();
        dualFiller.setId(UUID.randomUUID());
        dualFiller.setArena(arena);
        dualFiller.setRound(round);
        dualFiller.setMatchKind(ArenaMatchKind.FILLER);
        dualFiller.setTeamA(bross);
        dualFiller.setTeamB(teamAlpha);
        dualFiller.setCountsForTeam(null); // Both teams have quota left -> counts for BOTH

        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaMatchRepository.findByIdAndIsDeletedFalse(regularMatch.getId())).thenReturn(Optional.of(regularMatch));
        when(arenaMatchRepository.findByIdAndIsDeletedFalse(dualFiller.getId())).thenReturn(Optional.of(dualFiller));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(regularMatch.getId()))
                .thenReturn(List.of(participant(regularMatch, teamAlpha, 1), participant(regularMatch, teamBravo, 2)));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(dualFiller.getId()))
                .thenReturn(List.of(participant(dualFiller, bross, 1), participant(dualFiller, teamAlpha, 2)));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()))
                .thenReturn(List.of(bross, teamAlpha, teamBravo));
        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId()))
                .thenReturn(List.of(regularMatch, dualFiller));

        List<ArenaMatchResult> savedResults = new ArrayList<>();
        when(resultRepository.save(any())).thenAnswer(inv -> {
            ArenaMatchResult r = inv.getArgument(0);
            savedResults.add(r);
            return r;
        });
        when(resultRepository.findByMatchIdAndIsDeletedFalse(any())).thenReturn(List.of());
        when(resultRepository.findByMatchIdInAndIsDeletedFalse(any())).thenAnswer(inv -> savedResults);
        when(arenaMatchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Regular match: Team Bravo beats Team Alpha 8-4 (Alpha gets 0.20 pts, played=1)
        ArenaScoreSubmitRequest regReq = new ArenaScoreSubmitRequest();
        regReq.setResults(List.of(csEntry(teamAlpha.getId(), 4, false), csEntry(teamBravo.getId(), 8, false)));
        scoringService.submitMatchResults(regularMatch.getId(), regReq, adminUser.getEmail());

        // Dual-counting filler: Bross beats Team Alpha 8-7 (Bross=2.00, Alpha=0.50 -> Alpha total=0.70, played=2!)
        ArenaScoreSubmitRequest fillerReq = new ArenaScoreSubmitRequest();
        fillerReq.setResults(List.of(csEntry(bross.getId(), 8, false), csEntry(teamAlpha.getId(), 7, false)));
        scoringService.submitMatchResults(dualFiller.getId(), fillerReq, adminUser.getEmail());

        List<ArenaStandingDto> standings = scoringService.recomputeStandings(arena.getId());
        ArenaStandingDto alphaStanding = standings.stream()
                .filter(s -> s.getArenaTeamId().equals(teamAlpha.getId())).findFirst().orElseThrow();
        assertEquals(2, alphaStanding.getMatchesPlayed());
        assertEquals(new BigDecimal("0.70"), alphaStanding.getTotalPoints());
    }

    @Test
    void overrideWithoutReasonThrowsAndRollbackRevertsCounters() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);

        ArenaTeam t1 = team(arena, "Winner");
        ArenaTeam t2 = team(arena, "Loser");
        t2.setStatus(ArenaTeamStatus.ELIMINATED);
        t2.setEliminatedInRound(1);
        t1.setChallengeCount(1);
        t1.setHasBeenChallenged(true);
        t2.setUnpairedCount(1);

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setArena(arena);
        round.setRoundNo(1);
        round.setStatus(ArenaRoundStatus.COMPLETED);
        round.setProposedAdvancementJson("{\"arenaId\":\"" + arena.getId() + "\",\"roundId\":\"" + round.getId() + "\",\"roundNo\":1,\"arenaCompletable\":true,\"finalLobbyNext\":false,\"advancingTeams\":[{\"arenaTeamId\":\"" + t1.getId() + "\",\"teamName\":\"Winner\"}],\"eliminatedTeams\":[{\"arenaTeamId\":\"" + t2.getId() + "\",\"teamName\":\"Loser\"}]}");

        when(arenaRoundRepository.findByIdAndIsDeletedFalse(round.getId())).thenReturn(Optional.of(round));
        when(arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId())).thenReturn(Optional.of(round));
        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(t1, t2));
        when(arenaTeamRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(standingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        // Attempt manual override swap WITHOUT overrideReason
        AdvancementConfirmRequest badOverride = new AdvancementConfirmRequest();
        badOverride.setAdvancingTeamIds(List.of(t2.getId()));
        badOverride.setEliminatedTeamIds(List.of(t1.getId()));
        assertThrows(ResponseStatusException.class,
                () -> eliminationService.confirmAdvancement(round.getId(), badOverride, adminUser.getEmail()));

        // Now rollback round 1 -> restores t2 to ACTIVE and reverses challenge/unpaired counts
        ArenaMatch challenge = new ArenaMatch();
        challenge.setId(UUID.randomUUID());
        challenge.setArena(arena);
        challenge.setRound(round);
        challenge.setMatchKind(ArenaMatchKind.CHALLENGE);
        challenge.setTeamA(t2);
        challenge.setTeamB(t1);
        when(arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(round.getId()))
                .thenReturn(List.of(challenge));
        when(arenaRoundRepository.countByArenaIdAndIsDeletedFalse(arena.getId())).thenReturn(0L);

        var restored = eliminationService.rollbackRound(round.getId(), "Fixture reset", adminUser.getEmail());
        assertEquals(ArenaStatus.MODE_SELECTED, restored.getStatus());
        assertEquals(ArenaTeamStatus.ACTIVE, t2.getStatus());
        assertNull(t2.getEliminatedInRound());
        assertEquals(0, t2.getUnpairedCount());
        assertEquals(0, t1.getChallengeCount());
        assertFalse(t1.getHasBeenChallenged());
    }

    private ArenaTeam team(Arena arena, String name) {
        ArenaTeam t = new ArenaTeam();
        t.setId(UUID.randomUUID());
        t.setArena(arena);
        t.setTeamName(name);
        t.setStatus(ArenaTeamStatus.ACTIVE);
        t.setCreatedAt(LocalDateTime.now());
        User cap = new User();
        cap.setId(UUID.randomUUID());
        cap.setEmail(name.toLowerCase() + "@test.com");
        t.setCaptain(cap);
        return t;
    }

    private ArenaMatchParticipant participant(ArenaMatch m, ArenaTeam t, int slot) {
        ArenaMatchParticipant p = new ArenaMatchParticipant();
        p.setId(UUID.randomUUID());
        p.setMatch(m);
        p.setArenaTeam(t);
        p.setSlotNo(slot);
        return p;
    }

    private ArenaScoreSubmitRequest.TeamScoreEntry csEntry(UUID teamId, int rounds, boolean decider) {
        ArenaScoreSubmitRequest.TeamScoreEntry e = new ArenaScoreSubmitRequest.TeamScoreEntry();
        e.setArenaTeamId(teamId);
        e.setRoundsWon(rounds);
        e.setKills(10);
        e.setDeciderWinner(decider);
        return e;
    }

    @Test
    void confirmArenaCompletionDistributesTop3PrizesAndRecordsPodium() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setName("Inferno Finals");
        arena.setMatchMode(ArenaMatchMode.FULL_MAP);
        arena.setAdvancementType(ArenaAdvancementType.POINT_BASED);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);
        arena.setPrizePool(new BigDecimal("1000.00"));
        arena.setFirstPrize(new BigDecimal("600.00"));
        arena.setSecondPrize(new BigDecimal("250.00"));
        arena.setThirdPrize(new BigDecimal("150.00"));

        ArenaTeam t1 = team(arena, "BooyahKings");
        ArenaTeam t2 = team(arena, "SilverSquad");
        ArenaTeam t3 = team(arena, "BronzeClaw");

        Wallet w1 = new Wallet(); w1.setUser(t1.getCaptain()); w1.setBalance(new BigDecimal("100.00"));
        Wallet w2 = new Wallet(); w2.setUser(t2.getCaptain()); w2.setBalance(BigDecimal.ZERO);
        Wallet w3 = new Wallet(); w3.setUser(t3.getCaptain()); w3.setBalance(new BigDecimal("50.00"));

        ArenaStanding s1 = new ArenaStanding(); s1.setArena(arena); s1.setArenaTeam(t1); s1.setTotalPoints(new BigDecimal("45.00")); s1.setBooyahs(2); s1.setKills(18);
        ArenaStanding s2 = new ArenaStanding(); s2.setArena(arena); s2.setArenaTeam(t2); s2.setTotalPoints(new BigDecimal("32.00")); s2.setBooyahs(1); s2.setKills(12);
        ArenaStanding s3 = new ArenaStanding(); s3.setArena(arena); s3.setArenaTeam(t3); s3.setTotalPoints(new BigDecimal("24.00")); s3.setBooyahs(0); s3.setKills(9);

        ArenaRound finalRound = new ArenaRound();
        finalRound.setId(UUID.randomUUID());
        finalRound.setArena(arena);
        finalRound.setRoundNo(1);
        finalRound.setStatus(ArenaRoundStatus.COMPLETED);
        finalRound.setProposedAdvancementJson("{\"arenaId\":\"" + arena.getId() + "\",\"roundId\":\"" + finalRound.getId() + "\",\"roundNo\":1,\"arenaCompletable\":true,\"finalLobbyNext\":false,\"proposedChampionTeamId\":\"" + t1.getId() + "\",\"advancingTeams\":[{\"arenaTeamId\":\"" + t1.getId() + "\",\"teamName\":\"BooyahKings\"},{\"arenaTeamId\":\"" + t2.getId() + "\",\"teamName\":\"SilverSquad\"},{\"arenaTeamId\":\"" + t3.getId() + "\",\"teamName\":\"BronzeClaw\"}],\"eliminatedTeams\":[]}");

        when(arenaRoundRepository.findByIdAndIsDeletedFalse(finalRound.getId())).thenReturn(Optional.of(finalRound));
        when(arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId())).thenReturn(Optional.of(finalRound));
        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(t1, t2, t3));
        when(arenaTeamRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(finalRound.getId())).thenReturn(List.of());
        when(standingRepository.findOrderedByArenaId(arena.getId())).thenReturn(List.of(s1, s2, s3));
        when(walletRepository.findByUserId(t1.getCaptain().getId())).thenReturn(Optional.of(w1));
        when(walletRepository.findByUserId(t2.getCaptain().getId())).thenReturn(Optional.of(w2));
        when(walletRepository.findByUserId(t3.getCaptain().getId())).thenReturn(Optional.of(w3));
        when(walletRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(transactionRepository.existsByPaymentReference(any())).thenReturn(false);

        AdvancementConfirmRequest req = new AdvancementConfirmRequest();
        req.setCompleteArena(true);

        var completedDto = eliminationService.confirmAdvancement(finalRound.getId(), req, adminUser.getEmail());

        assertEquals(ArenaStatus.ARENA_COMPLETED, completedDto.getStatus());
        assertTrue(Boolean.TRUE.equals(completedDto.getPrizesDistributed()));
        assertEquals("BooyahKings", completedDto.getWinnerTeamName());
        assertEquals("SilverSquad", completedDto.getSecondPlaceTeamName());
        assertEquals("BronzeClaw", completedDto.getThirdPlaceTeamName());
        assertNotNull(completedDto.getCompletedAt());
        assertEquals(new BigDecimal("700.00"), w1.getBalance());
        assertEquals(new BigDecimal("250.00"), w2.getBalance());
        assertEquals(new BigDecimal("200.00"), w3.getBalance());
        verify(transactionRepository, times(3)).save(any(Transaction.class));

        // Rollback must be blocked once final prizes are distributed
        assertThrows(ResponseStatusException.class,
                () -> eliminationService.rollbackRound(finalRound.getId(), "Mistake", adminUser.getEmail()));
    }

    @Test
    void scheduleMatchWithoutRoomIdPublishesScheduleAndKeepsRoomCredentialsBlank() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setName("Scheduled Arena");

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setRoundNo(1);

        ArenaMatch match = new ArenaMatch();
        match.setId(UUID.randomUUID());
        match.setArena(arena);
        match.setRound(round);
        match.setLobbyNo(1);

        when(arenaMatchRepository.findByIdAndIsDeletedFalse(match.getId())).thenReturn(Optional.of(match));
        when(arenaMatchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(match.getId())).thenReturn(List.of());
        when(resultRepository.findByMatchIdAndIsDeletedFalse(match.getId())).thenReturn(List.of());

        LocalDateTime scheduleTime = LocalDateTime.now().plusHours(2);
        ArenaMatchDto scheduledOnly = scoringService.updateMatchRoom(match.getId(), "", "", scheduleTime, adminUser.getEmail());

        assertTrue(Boolean.TRUE.equals(scheduledOnly.getIsSchedulePublished()));
        assertEquals(scheduleTime, scheduledOnly.getScheduledAt());
        assertNull(scheduledOnly.getRoomId());
        assertNull(scheduledOnly.getRoomPassword());

        ArenaMatchDto withRoom = scoringService.updateMatchRoom(match.getId(), "ROOM88", "PASS99", null, adminUser.getEmail());
        assertEquals("ROOM88", withRoom.getRoomId());
        assertEquals("PASS99", withRoom.getRoomPassword());
        assertTrue(Boolean.TRUE.equals(withRoom.getIsSchedulePublished()));
    }
}
