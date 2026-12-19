package com.esports.arena;

import com.esports.dto.arena.*;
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
    private ArenaPlayoffService playoffService;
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
        playoffService = new ArenaPlayoffService(
                arenaMatchRepository, arenaTeamRepository, arenaRoundRepository, standingRepository, auditService);
        shuffleService = new ArenaShuffleService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, standingRepository,
                notificationService, realtimeEventPublisher, auditService, playoffService);
        eliminationService = new ArenaEliminationService(
                arenaRepository, arenaTeamRepository, arenaTeamMemberRepository,
                arenaRoundRepository, arenaMatchRepository, participantRepository,
                resultRepository, standingRepository, userRepository,
                walletRepository, transactionRepository,
                notificationService, realtimeEventPublisher, auditService,
                scoringService, shuffleService, playoffService, objectMapper);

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

    @Test
    void playoffTieBreakerAnalysisDetectsCutoffTiesVsNonCriticalBucketTies() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.POINT_BASED);

        ArenaTeam t1 = team(arena, "TeamX");
        ArenaTeam t2 = team(arena, "Hunters");
        ArenaTeam t3 = team(arena, "TmKarnataka");
        ArenaTeam t4 = team(arena, "Bross");
        ArenaTeam t5 = team(arena, "RoyalSquad");

        List<ArenaStanding> sorted = List.of(
                csStanding(arena, t1, "6.00", 3, 9, 1),
                csStanding(arena, t2, "6.00", 3, 6, 2),
                csStanding(arena, t3, "4.50", 2, 4, 3),
                csStanding(arena, t4, "4.50", 2, 2, 4),
                csStanding(arena, t5, "4.00", 2, 3, 5)
        );

        ArenaEliminationRules statsFirst = new ArenaEliminationRules();
        statsFirst.setPlayoffsEnabled(true);
        statsFirst.setTieBreakerMode("STATS_FIRST");

        // Screenshot scenario: #1/#2 tied on pts and #3/#4 tied on pts, while #4 (4.5) > #5 (4.0)
        // Both #1/#2 play Q1 together and #3/#4 play Elim together, so NO cutoff tie-breaker match needed!
        var noCutoffTie = playoffService.analyzeCutoffTies(List.of(t1, t2, t3, t4, t5), sorted, List.of(), statsFirst, false);
        assertFalse(noCutoffTie.isHasCutoffPointsTie());
        assertFalse(noCutoffTie.isHasUnresolvedCutoffTie());
        assertEquals(4, noCutoffTie.getSafeQualifiers().size());
        assertEquals(List.of(t5), noCutoffTie.getDefiniteEliminated());

        // Now make #4 & #5 share 4.5 pts & 2 booyahs with equal RD=2 and no H2H -> unresolved cutoff tie!
        List<ArenaStanding> deadlocked45 = List.of(
                csStanding(arena, t1, "6.00", 3, 9, 1),
                csStanding(arena, t2, "6.00", 3, 6, 2),
                csStanding(arena, t3, "5.00", 2, 5, 3),
                csStanding(arena, t4, "4.50", 2, 2, 4),
                csStanding(arena, t5, "4.50", 2, 2, 5)
        );
        var tieAt45 = playoffService.analyzeCutoffTies(List.of(t1, t2, t3, t4, t5), deadlocked45, List.of(), statsFirst, false);
        assertTrue(tieAt45.isHasCutoffPointsTie());
        assertTrue(tieAt45.isHasUnresolvedCutoffTie());
        assertEquals(4, tieAt45.getCutoffBoundary());
        assertEquals(1, tieAt45.getSlotsRemaining());
        assertEquals(List.of(t4, t5), tieAt45.getTiedCandidates());

        // With differing RD (+4 vs +1) at #4/#5: STATS_FIRST resolves cleanly, while MATCH_ON_POINTS_TIE triggers match
        List<ArenaStanding> diffRd45 = List.of(
                csStanding(arena, t1, "6.00", 3, 9, 1),
                csStanding(arena, t2, "6.00", 3, 6, 2),
                csStanding(arena, t3, "5.00", 2, 5, 3),
                csStanding(arena, t4, "4.50", 2, 4, 4),
                csStanding(arena, t5, "4.50", 2, 1, 5)
        );
        var resolvedByRd = playoffService.analyzeCutoffTies(List.of(t1, t2, t3, t4, t5), diffRd45, List.of(), statsFirst, false);
        assertTrue(resolvedByRd.isHasCutoffPointsTie());
        assertFalse(resolvedByRd.isHasUnresolvedCutoffTie());

        ArenaEliminationRules forceMatchRule = new ArenaEliminationRules();
        forceMatchRule.setPlayoffsEnabled(true);
        forceMatchRule.setTieBreakerMode("MATCH_ON_POINTS_TIE");
        var forcedMatch = playoffService.analyzeCutoffTies(List.of(t1, t2, t3, t4, t5), diffRd45, List.of(), forceMatchRule, false);
        assertTrue(forcedMatch.isHasUnresolvedCutoffTie());
        assertEquals(List.of(t4, t5), forcedMatch.getTiedCandidates());
    }

    @Test
    void fullTop4PagePlayoffPipelineExecutesAllFiveMatchesAndDistributesExactPodiumPrizes() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setName("CS Playoff League");
        arena.setMatchMode(ArenaMatchMode.CLASH_SQUAD);
        arena.setAdvancementType(ArenaAdvancementType.POINT_BASED);
        arena.setMatchesPerTeam(3);
        arena.setStatus(ArenaStatus.ROUND_COMPLETED);
        arena.setPrizePool(new BigDecimal("1000.00"));
        arena.setFirstPrize(new BigDecimal("600.00"));
        arena.setSecondPrize(new BigDecimal("250.00"));
        arena.setThirdPrize(new BigDecimal("150.00"));
        arena.setRulesJson("{\"playoffsEnabled\":true,\"tieBreakerMode\":\"STATS_FIRST\"}");

        ArenaTeam s1 = team(arena, "Seed1");
        ArenaTeam s2 = team(arena, "Seed2");
        ArenaTeam s3 = team(arena, "Seed3");
        ArenaTeam s4 = team(arena, "Seed4");
        ArenaTeam r5 = team(arena, "Out5");
        List<ArenaTeam> allTeams = new ArrayList<>(List.of(s1, s2, s3, s4, r5));

        Map<UUID, Wallet> wallets = new HashMap<>();
        for (ArenaTeam t : allTeams) {
            Wallet w = new Wallet();
            w.setUser(t.getCaptain());
            w.setBalance(BigDecimal.ZERO);
            wallets.put(t.getCaptain().getId(), w);
        }

        List<ArenaStanding> standings = new ArrayList<>(List.of(
                csStanding(arena, s1, "6.00", 3, 10, 1),
                csStanding(arena, s2, "5.50", 2, 7, 2),
                csStanding(arena, s3, "4.50", 2, 3, 3),
                csStanding(arena, s4, "4.30", 2, 1, 4),
                csStanding(arena, r5, "3.00", 1, -4, 5)
        ));
        standings.forEach(st -> st.setMatchesPlayed(3));

        List<ArenaRound> rounds = new ArrayList<>();
        ArenaRound leagueR3 = new ArenaRound();
        leagueR3.setId(UUID.randomUUID());
        leagueR3.setArena(arena);
        leagueR3.setRoundNo(3);
        leagueR3.setStatus(ArenaRoundStatus.COMPLETED);
        rounds.add(leagueR3);

        List<ArenaMatch> matches = new ArrayList<>();
        List<ArenaMatchParticipant> participants = new ArrayList<>();
        List<ArenaMatchResult> savedResults = new ArrayList<>();

        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(allTeams);
        when(arenaTeamRepository.findByArenaIdAndStatusInAndIsDeletedFalseOrderByCreatedAtAsc(eq(arena.getId()), any()))
                .thenAnswer(inv -> {
                    Collection<ArenaTeamStatus> statuses = inv.getArgument(1);
                    return allTeams.stream().filter(t -> statuses.contains(t.getStatus())).toList();
                });
        when(arenaTeamRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(arenaRoundRepository.findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(arena.getId())).thenReturn(rounds);
        when(arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId()))
                .thenAnswer(inv -> rounds.isEmpty() ? Optional.empty() : Optional.of(rounds.get(rounds.size() - 1)));
        when(arenaRoundRepository.findByIdAndIsDeletedFalse(any())).thenAnswer(inv -> {
            UUID rid = inv.getArgument(0);
            return rounds.stream().filter(r -> r.getId().equals(rid)).findFirst();
        });
        doAnswer(inv -> {
            ArenaRound r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            if (!rounds.contains(r)) rounds.add(r);
            return r;
        }).when(arenaRoundRepository).save(any());

        when(arenaMatchRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(matches);
        when(arenaMatchRepository.findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(any())).thenAnswer(inv -> {
            UUID rid = inv.getArgument(0);
            return matches.stream().filter(m -> m.getRound().getId().equals(rid)).toList();
        });
        when(arenaMatchRepository.findByIdAndIsDeletedFalse(any())).thenAnswer(inv -> {
            UUID mid = inv.getArgument(0);
            return matches.stream().filter(m -> m.getId().equals(mid)).findFirst();
        });
        doAnswer(inv -> {
            ArenaMatch m = inv.getArgument(0);
            if (m.getId() == null) m.setId(UUID.randomUUID());
            if (!matches.contains(m)) matches.add(m);
            return m;
        }).when(arenaMatchRepository).save(any());

        doAnswer(inv -> {
            ArenaMatchParticipant p = inv.getArgument(0);
            if (p.getId() == null) p.setId(UUID.randomUUID());
            participants.add(p);
            return p;
        }).when(participantRepository).save(any());
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(any())).thenAnswer(inv -> {
            UUID mid = inv.getArgument(0);
            return participants.stream().filter(p -> p.getMatch().getId().equals(mid)).toList();
        });

        doAnswer(inv -> {
            ArenaMatchResult r = inv.getArgument(0);
            if (r.getId() == null) r.setId(UUID.randomUUID());
            savedResults.removeIf(old -> old.getMatch().getId().equals(r.getMatch().getId())
                    && old.getArenaTeam().getId().equals(r.getArenaTeam().getId()));
            savedResults.add(r);
            return r;
        }).when(resultRepository).save(any());
        when(resultRepository.findByMatchIdAndIsDeletedFalse(any())).thenAnswer(inv -> {
            UUID mid = inv.getArgument(0);
            return savedResults.stream().filter(r -> r.getMatch().getId().equals(mid)).toList();
        });
        when(resultRepository.findByMatchIdInAndIsDeletedFalse(any())).thenAnswer(inv -> {
            Collection<UUID> mids = inv.getArgument(0);
            return savedResults.stream().filter(r -> mids.contains(r.getMatch().getId())).toList();
        });

        when(standingRepository.findOrderedByArenaId(arena.getId())).thenReturn(standings);
        when(standingRepository.findByArenaIdAndArenaTeamId(eq(arena.getId()), any())).thenAnswer(inv -> {
            UUID tid = inv.getArgument(1);
            return standings.stream().filter(st -> st.getArenaTeam().getId().equals(tid)).findFirst();
        });
        when(standingRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(walletRepository.findByUserId(any())).thenAnswer(inv -> Optional.ofNullable(wallets.get(inv.getArgument(0))));
        when(walletRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(transactionRepository.existsByPaymentReference(any())).thenReturn(false);

        // Step 0: Configure playoffs on already-completed League Round 3 -> proposes Top 4 seeds & eliminates r5
        eliminationService.configurePlayoffs(arena.getId(), true, "STATS_FIRST", adminUser.getEmail());
        var r3Prop = eliminationService.completeRound(leagueR3.getId(), adminUser.getEmail());
        assertEquals("TOP4_QUALIFICATION", r3Prop.getStageType());
        assertEquals(4, r3Prop.getAdvancingTeams().size());
        assertEquals(List.of("Out5"), r3Prop.getEliminatedTeams().stream().map(c -> c.getTeamName()).toList());

        eliminationService.confirmAdvancement(leagueR3.getId(), null, adminUser.getEmail());
        assertEquals(ArenaTeamStatus.FINALIST, s1.getStatus());
        assertEquals(1, s1.getSeed());
        assertEquals(ArenaTeamStatus.ELIMINATED, r5.getStatus());

        // Stage 1: Qualifier 1 (s1 vs s2 -> s1 wins, s2->WT1) & Eliminator (s3 vs s4 -> s3 wins, s4->WT2)
        ArenaRoundDto stage1 = shuffleService.generateNextRound(arena.getId(), 11L, adminUser.getEmail());
        assertEquals(2, stage1.getMatches().size());
        var q1Match = stage1.getMatches().get(0);
        var elimMatch = stage1.getMatches().get(1);
        assertEquals(ArenaMatchKind.QUALIFIER_1, q1Match.getMatchKind());
        assertEquals(ArenaMatchKind.ELIMINATOR, elimMatch.getMatchKind());

        scoringService.submitMatchResults(q1Match.getId(), twoTeamScore(s1.getId(), 8, s2.getId(), 5), adminUser.getEmail());
        scoringService.submitMatchResults(elimMatch.getId(), twoTeamScore(s3.getId(), 8, s4.getId(), 6), adminUser.getEmail());
        // Playoff matches must NOT count toward League standings
        assertTrue(savedResults.stream().noneMatch(r -> Boolean.TRUE.equals(r.getCountsForStandings())));

        ArenaRound round4 = rounds.get(rounds.size() - 1);
        var p1 = eliminationService.completeRound(round4.getId(), adminUser.getEmail());
        assertEquals("PLAYOFF_STAGE_1", p1.getStageType());
        eliminationService.confirmAdvancement(round4.getId(), null, adminUser.getEmail());

        // Stage 2: WT1 (s2) vs WT2 (s4) -> s4 wins 8-4, s2 holds 4th Place!
        ArenaRoundDto stage2 = shuffleService.generateNextRound(arena.getId(), 22L, adminUser.getEmail());
        assertEquals(1, stage2.getMatches().size());
        assertEquals(ArenaMatchKind.WAITING_PLAYOFF, stage2.getMatches().get(0).getMatchKind());
        scoringService.submitMatchResults(stage2.getMatches().get(0).getId(), twoTeamScore(s4.getId(), 8, s2.getId(), 4), adminUser.getEmail());

        ArenaRound round5 = rounds.get(rounds.size() - 1);
        var p2 = eliminationService.completeRound(round5.getId(), adminUser.getEmail());
        assertEquals("PLAYOFF_STAGE_2", p2.getStageType());
        assertEquals(List.of("Seed2"), p2.getEliminatedTeams().stream().map(c -> c.getTeamName()).toList());
        eliminationService.confirmAdvancement(round5.getId(), null, adminUser.getEmail());
        assertEquals(ArenaTeamStatus.ELIMINATED, s2.getStatus());

        // Stage 3: Semi-Final: Winner(3v4 = s3) vs Winner(WT = s4) -> s4 wins 8-7, s3 holds 3rd Place!
        ArenaRoundDto stage3 = shuffleService.generateNextRound(arena.getId(), 33L, adminUser.getEmail());
        assertEquals(1, stage3.getMatches().size());
        assertEquals(ArenaMatchKind.SEMI_FINAL, stage3.getMatches().get(0).getMatchKind());
        scoringService.submitMatchResults(stage3.getMatches().get(0).getId(), twoTeamScore(s4.getId(), 8, s3.getId(), 7), adminUser.getEmail());

        ArenaRound round6 = rounds.get(rounds.size() - 1);
        var p3 = eliminationService.completeRound(round6.getId(), adminUser.getEmail());
        assertEquals("PLAYOFF_STAGE_3", p3.getStageType());
        assertTrue(Boolean.TRUE.equals(p3.getFinalLobbyNext()));
        assertEquals(List.of("Seed3"), p3.getEliminatedTeams().stream().map(c -> c.getTeamName()).toList());
        eliminationService.confirmAdvancement(round6.getId(), null, adminUser.getEmail());
        assertEquals(s3.getId(), arena.getThirdPlaceTeamId());

        // Stage 4: Grand Final: Winner(1v2 = s1) vs Winner(Semi = s4) -> s4 upsets s1 8-6!
        ArenaRoundDto stage4 = shuffleService.generateNextRound(arena.getId(), 44L, adminUser.getEmail());
        assertTrue(Boolean.TRUE.equals(stage4.getFinalLobby()));
        assertEquals(1, stage4.getMatches().size());
        assertEquals(ArenaMatchKind.GRAND_FINAL, stage4.getMatches().get(0).getMatchKind());
        scoringService.submitMatchResults(stage4.getMatches().get(0).getId(), twoTeamScore(s4.getId(), 8, s1.getId(), 6), adminUser.getEmail());

        ArenaRound round7 = rounds.get(rounds.size() - 1);
        var p4 = eliminationService.completeRound(round7.getId(), adminUser.getEmail());
        assertEquals("PLAYOFF_FINAL", p4.getStageType());
        assertTrue(Boolean.TRUE.equals(p4.getArenaCompletable()));
        assertEquals(s4.getId(), p4.getProposedChampionTeamId());

        var completed = eliminationService.confirmAdvancement(round7.getId(), null, adminUser.getEmail());
        assertEquals(ArenaStatus.ARENA_COMPLETED, completed.getStatus());
        assertTrue(Boolean.TRUE.equals(completed.getPrizesDistributed()));
        assertEquals("Seed4", completed.getWinnerTeamName());
        assertEquals("Seed1", completed.getSecondPlaceTeamName());
        assertEquals("Seed3", completed.getThirdPlaceTeamName());
        assertEquals(new BigDecimal("600.00"), wallets.get(s4.getCaptain().getId()).getBalance());
        assertEquals(new BigDecimal("250.00"), wallets.get(s1.getCaptain().getId()).getBalance());
        assertEquals(new BigDecimal("150.00"), wallets.get(s3.getCaptain().getId()).getBalance());
        assertEquals(BigDecimal.ZERO, wallets.get(s2.getCaptain().getId()).getBalance());
        assertEquals("Seed2", completed.getPlayoffBracket().getFourthPlaceTeamName());
    }

    private ArenaStanding csStanding(Arena arena, ArenaTeam t, String pts, int booyahs, int rd, int rank) {
        ArenaStanding s = new ArenaStanding();
        s.setArena(arena);
        s.setArenaTeam(t);
        s.setTotalPoints(new BigDecimal(pts));
        s.setBooyahs(booyahs);
        s.setKills(0);
        s.setRoundDiff(rd);
        s.setMatchesPlayed(3);
        s.setTeamRank(rank);
        return s;
    }

    private ArenaScoreSubmitRequest twoTeamScore(UUID aId, int rA, UUID bId, int rB) {
        ArenaScoreSubmitRequest req = new ArenaScoreSubmitRequest();
        req.setResults(List.of(csEntry(aId, rA, false), csEntry(bId, rB, false)));
        return req;
    }
}
