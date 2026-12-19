package com.esports.arena;

import com.esports.dto.arena.ArenaCreateRequest;
import com.esports.dto.arena.ArenaDto;
import com.esports.dto.arena.ArenaPlayerMatchViewDto;
import com.esports.entity.*;
import com.esports.repository.*;
import com.esports.service.*;
import com.esports.serviceImpl.ArenaServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ArenaLifecycleAndSecurityTest {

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
    @Mock private TeamRepository teamRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private NotificationService notificationService;
    @Mock private RealtimeEventPublisher realtimeEventPublisher;
    @Mock private FileUploadService fileUploadService;

    private ArenaServiceImpl arenaService;
    private ArenaEliminationService eliminationService;
    private User player;
    private User admin;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        ArenaAuditService auditService = new ArenaAuditService(
                auditLogRepository, arenaTeamMemberRepository,
                participantRepository, resultRepository, userRepository, objectMapper);

        ArenaScoringService scoringService = new ArenaScoringService(
                arenaRepository, arenaTeamRepository, arenaRoundRepository,
                arenaMatchRepository, participantRepository, resultRepository,
                standingRepository, userRepository, notificationService, realtimeEventPublisher, auditService);

        ArenaPlayoffService playoffService = new ArenaPlayoffService(
                arenaMatchRepository, arenaTeamRepository, arenaRoundRepository, standingRepository, auditService);

        arenaService = new ArenaServiceImpl(
                arenaRepository, arenaTeamRepository, arenaTeamMemberRepository,
                arenaRoundRepository, standingRepository, userRepository,
                teamRepository, teamMemberRepository, walletRepository, transactionRepository,
                notificationService, realtimeEventPublisher, fileUploadService, auditService, playoffService);

        ArenaShuffleService shuffleService = new ArenaShuffleService(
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

        Role playerRole = new Role();
        playerRole.setName("ROLE_PLAYER");
        player = new User();
        player.setId(UUID.randomUUID());
        player.setEmail("player@gmail.com");
        player.setRole(playerRole);
        player.setGameName("ProFrag");
        player.setFreeFireUid("987654321");
        player.setGameLevel(20);
        player.setGameProfileStatus("VERIFIED");

        Role adminRole = new Role();
        adminRole.setName("ROLE_SUPER_ADMIN");
        admin = new User();
        admin.setId(UUID.randomUUID());
        admin.setEmail("admin@gmail.com");
        admin.setRole(adminRole);

        when(userRepository.findByEmail("player@gmail.com")).thenReturn(Optional.of(player));
        when(userRepository.findByEmail("admin@gmail.com")).thenReturn(Optional.of(admin));
    }

    @Test
    void draftArenaIsHiddenFromPublicAndVisibleToAdmin() {
        Arena draft = new Arena();
        draft.setId(UUID.randomUUID());
        draft.setName("Hidden Draft");
        draft.setTeamType(ArenaTeamType.SOLO);
        draft.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        draft.setStatus(ArenaStatus.DRAFT);

        when(arenaRepository.findByIdAndIsDeletedFalse(draft.getId())).thenReturn(Optional.of(draft));

        assertThrows(ResponseStatusException.class, () -> arenaService.getArenaById(draft.getId(), "player@gmail.com"));
        ArenaDto adminDto = arenaService.getArenaById(draft.getId(), "admin@gmail.com");
        assertEquals(ArenaStatus.DRAFT, adminDto.getStatus());
    }

    @Test
    void closeRegistrationBelowMinTeamsAutoCancelsAndRefundsWallet() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setName("Small Arena");
        arena.setTeamType(ArenaTeamType.SOLO);
        arena.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        arena.setStatus(ArenaStatus.REGISTRATION_OPEN);
        arena.setMinTeams(4);
        arena.setEntryFee(new BigDecimal("100.00"));

        ArenaTeam regTeam = new ArenaTeam();
        regTeam.setId(UUID.randomUUID());
        regTeam.setArena(arena);
        regTeam.setCaptain(player);
        regTeam.setTeamName("ProFrag (Solo)");
        regTeam.setEntryFeePaid(new BigDecimal("100.00"));
        regTeam.setPaymentStatus("PAID");

        Wallet wallet = new Wallet();
        wallet.setUser(player);
        wallet.setBalance(new BigDecimal("50.00"));

        when(arenaRepository.findByIdForUpdate(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId())).thenReturn(List.of(regTeam));
        when(arenaRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(arenaTeamRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(walletRepository.findByUserId(player.getId())).thenReturn(Optional.of(wallet));
        when(walletRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(transactionRepository.existsByPaymentReference(any())).thenReturn(false);

        ArenaDto closed = arenaService.closeRegistration(arena.getId(), "admin@gmail.com");
        assertEquals(ArenaStatus.CANCELLED, closed.getStatus());
        assertEquals(new BigDecimal("150.00"), wallet.getBalance());
        assertEquals("REFUNDED", regTeam.getPaymentStatus());
    }

    @Test
    void roomCredentialsHiddenOnceTeamIsEliminated() {
        Arena arena = new Arena();
        arena.setId(UUID.randomUUID());
        arena.setStatus(ArenaStatus.ROUND_IN_PROGRESS);
        arena.setTeamType(ArenaTeamType.SOLO);
        arena.setAdvancementType(ArenaAdvancementType.ELIMINATION);

        ArenaTeam elimTeam = new ArenaTeam();
        elimTeam.setId(UUID.randomUUID());
        elimTeam.setArena(arena);
        elimTeam.setCaptain(player);
        elimTeam.setTeamName("ProFrag (Solo)");
        elimTeam.setStatus(ArenaTeamStatus.ELIMINATED);
        elimTeam.setEliminatedInRound(1);

        ArenaTeamMember member = new ArenaTeamMember();
        member.setArena(arena);
        member.setArenaTeam(elimTeam);
        member.setUser(player);

        ArenaRound round = new ArenaRound();
        round.setId(UUID.randomUUID());
        round.setArena(arena);
        round.setRoundNo(1);
        round.setStatus(ArenaRoundStatus.IN_PROGRESS);

        ArenaMatch match = new ArenaMatch();
        match.setId(UUID.randomUUID());
        match.setArena(arena);
        match.setRound(round);
        match.setLobbyNo(1);
        match.setRoomId("SECRET-ROOM");
        match.setRoomPassword("9999");

        ArenaMatchParticipant p = new ArenaMatchParticipant();
        p.setMatch(match);
        p.setArenaTeam(elimTeam);
        p.setSlotNo(1);

        when(arenaRepository.findByIdAndIsDeletedFalse(arena.getId())).thenReturn(Optional.of(arena));
        when(arenaTeamMemberRepository.findByArenaIdAndUserId(arena.getId(), player.getId())).thenReturn(Optional.of(member));
        when(participantRepository.findByArenaTeamId(elimTeam.getId())).thenReturn(List.of(p));
        when(standingRepository.findByArenaIdAndArenaTeamId(arena.getId(), elimTeam.getId())).thenReturn(Optional.empty());
        when(arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId())).thenReturn(Optional.of(round));
        when(participantRepository.findByMatchIdOrderBySlotNoAsc(match.getId())).thenReturn(List.of(p));
        when(resultRepository.findByMatchIdAndIsDeletedFalse(match.getId())).thenReturn(List.of());

        ArenaPlayerMatchViewDto view = eliminationService.getPlayerMatchView(arena.getId(), "player@gmail.com");
        assertTrue(view.getEliminated());
        assertEquals(1, view.getEliminatedInRound());
        assertNull(view.getMyMatches().get(0).getRoomId(), "Eliminated players must NOT see room credentials");
        assertNull(view.getMyMatches().get(0).getRoomPassword());
    }

    @Test
    void createUpdateAndUploadPosterPreserveAndBroadcastPosterUrl() throws Exception {
        String dataUrl = "data:image/jpeg;base64,/9j/4AAQSkZJRg==";
        ArenaCreateRequest createReq = new ArenaCreateRequest();
        createReq.setName("Poster Arena");
        createReq.setPosterUrl(dataUrl);
        createReq.setTeamType(ArenaTeamType.SQUAD);
        createReq.setMatchMode(ArenaMatchMode.FULL_MAP);
        createReq.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        createReq.setFirstPrize(new BigDecimal("500"));
        createReq.setPrizePool(new BigDecimal("500"));
        createReq.setStartAt(java.time.LocalDateTime.now().plusDays(1));
        createReq.setPublishNow(true);

        when(arenaRepository.save(any(Arena.class))).thenAnswer(inv -> {
            Arena a = inv.getArgument(0);
            if (a.getId() == null) a.setId(UUID.randomUUID());
            return a;
        });

        ArenaDto created = arenaService.createArena(createReq, null, "admin@gmail.com");
        assertEquals(dataUrl, created.getPosterUrl());
        assertEquals(createReq.getStartAt(), created.getStartAt());

        Arena persisted = new Arena();
        persisted.setId(created.getId());
        persisted.setName("Poster Arena");
        persisted.setPosterUrl(dataUrl);
        persisted.setTeamType(ArenaTeamType.SQUAD);
        persisted.setMatchMode(ArenaMatchMode.FULL_MAP);
        persisted.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        persisted.setStatus(ArenaStatus.REGISTRATION_OPEN);
        persisted.setFirstPrize(new BigDecimal("500"));
        persisted.setPrizePool(new BigDecimal("500"));
        when(arenaRepository.findByIdForUpdate(created.getId())).thenReturn(Optional.of(persisted));

        ArenaCreateRequest editWithoutPosterChange = new ArenaCreateRequest();
        editWithoutPosterChange.setName("Poster Arena Renamed");
        ArenaDto updated = arenaService.updateArena(created.getId(), editWithoutPosterChange, null, "admin@gmail.com");
        assertEquals(dataUrl, updated.getPosterUrl());

        MockMultipartFile file = new MockMultipartFile("poster", "banner.jpg", "image/jpeg", new byte[]{1, 2, 3});
        String multipartUrl = "data:image/jpeg;base64,AQID";
        when(fileUploadService.saveArenaPoster(file)).thenReturn(multipartUrl);

        ArenaDto uploaded = arenaService.uploadPoster(created.getId(), file, "admin@gmail.com");
        assertEquals(multipartUrl, uploaded.getPosterUrl());
        verify(realtimeEventPublisher, atLeastOnce()).publishAdminUpdate(eq("ARENA_UPDATED"), any(ArenaDto.class));
    }

    @Test
    void createRequiresPrizeAndCompletedArenaHidesFromHomeAfter12Hours() {
        ArenaCreateRequest noPrizeReq = new ArenaCreateRequest();
        noPrizeReq.setName("Zero Prize Arena");
        noPrizeReq.setTeamType(ArenaTeamType.SOLO);
        noPrizeReq.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        noPrizeReq.setPrizePool(BigDecimal.ZERO);
        assertThrows(ResponseStatusException.class,
                () -> arenaService.createArena(noPrizeReq, null, "admin@gmail.com"));

        Arena recentCompleted = new Arena();
        recentCompleted.setId(UUID.randomUUID());
        recentCompleted.setName("Recent Arena");
        recentCompleted.setTeamType(ArenaTeamType.SQUAD);
        recentCompleted.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        recentCompleted.setStatus(ArenaStatus.ARENA_COMPLETED);
        recentCompleted.setCompletedAt(java.time.LocalDateTime.now().minusHours(5));
        when(arenaRepository.findByIdAndIsDeletedFalse(recentCompleted.getId())).thenReturn(Optional.of(recentCompleted));
        assertFalse(Boolean.TRUE.equals(arenaService.getArenaById(recentCompleted.getId(), "player@gmail.com").getHiddenFromHome()));

        Arena expiredCompleted = new Arena();
        expiredCompleted.setId(UUID.randomUUID());
        expiredCompleted.setName("Old Arena");
        expiredCompleted.setTeamType(ArenaTeamType.SQUAD);
        expiredCompleted.setAdvancementType(ArenaAdvancementType.ELIMINATION);
        expiredCompleted.setStatus(ArenaStatus.ARENA_COMPLETED);
        expiredCompleted.setCompletedAt(java.time.LocalDateTime.now().minusHours(13));
        when(arenaRepository.findByIdAndIsDeletedFalse(expiredCompleted.getId())).thenReturn(Optional.of(expiredCompleted));
        assertTrue(Boolean.TRUE.equals(arenaService.getArenaById(expiredCompleted.getId(), "player@gmail.com").getHiddenFromHome()));
    }
}
