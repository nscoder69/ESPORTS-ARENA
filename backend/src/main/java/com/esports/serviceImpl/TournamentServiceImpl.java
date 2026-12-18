package com.esports.serviceImpl;

import com.esports.dto.TournamentDto;
import com.esports.entity.Tournament;
import com.esports.entity.User;
import com.esports.repository.TournamentRepository;
import com.esports.repository.UserRepository;
import com.esports.service.TournamentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.stream.Collectors;

import com.esports.dto.TournamentRegistrationDto;
import com.esports.dto.TeamMemberDto;
import com.esports.dto.TournamentResultUpdateDto;
import com.esports.entity.Team;
import com.esports.entity.TournamentRegistration;
import com.esports.repository.TeamRepository;
import com.esports.repository.TeamMemberRepository;
import com.esports.repository.TournamentRegistrationRepository;
import com.esports.repository.WalletRepository;
import com.esports.repository.TransactionRepository;
import com.esports.entity.Wallet;
import com.esports.entity.Transaction;
import com.esports.entity.TransactionType;
import com.esports.entity.TransactionStatus;
import com.esports.dto.RoomCredentialsDto;
import com.esports.dto.RoomUpdateDto;
import com.esports.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TournamentServiceImpl implements TournamentService {

    private final TournamentRepository tournamentRepository;
    private final UserRepository userRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final TournamentRegistrationRepository registrationRepository;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final NotificationService notificationService;
    private final com.esports.service.RealtimeEventPublisher realtimeEventPublisher;

    @Override
    @Transactional
    public TournamentDto createTournament(TournamentDto tournamentDto, String userEmail) {
        verifyAdmin(userEmail);
        User organizer = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new RuntimeException("User not found"));

        Tournament tournament = new Tournament();
        tournament.setName(tournamentDto.getName());
        tournament.setDescription(tournamentDto.getDescription());
        tournament.setEntryFee(tournamentDto.getEntryFee());
        tournament.setPrizePool(tournamentDto.getPrizePool());
        
        if (tournamentDto.getPerKillPrize() != null) tournament.setPerKillPrize(tournamentDto.getPerKillPrize());
        if (tournamentDto.getFirstPrize() != null) tournament.setFirstPrize(tournamentDto.getFirstPrize());
        if (tournamentDto.getSecondPrize() != null) tournament.setSecondPrize(tournamentDto.getSecondPrize());
        if (tournamentDto.getThirdPrize() != null) tournament.setThirdPrize(tournamentDto.getThirdPrize());

        tournament.setGameMap(tournamentDto.getGameMap());
        tournament.setGameMode(tournamentDto.getGameMode());
        tournament.setMinLevel(tournamentDto.getMinLevel() != null ? tournamentDto.getMinLevel() : 1);
        tournament.setMatchTiming(tournamentDto.getMatchTiming());
        tournament.setRegistrationClosingTime(tournamentDto.getRegistrationClosingTime());
        tournament.setOrganizer(organizer);

        Tournament saved = tournamentRepository.save(tournament);

        TournamentDto dto = mapToTournamentDto(saved);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_CREATED", dto);

        return dto;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TournamentDto> getAllTournaments() {
        return tournamentRepository.findAll().stream()
                .filter(t -> t.getIsDeleted() == null || !t.getIsDeleted())
                .map(this::mapToTournamentDto).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public TournamentRegistrationDto registerForTournament(UUID tournamentId, UUID teamId, String userEmail) {
        User captain = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (captain.getGameName() == null || captain.getGameName().trim().isEmpty() ||
            captain.getFreeFireUid() == null || captain.getFreeFireUid().trim().isEmpty() ||
            captain.getGameLevel() == null) {
            throw new RuntimeException("Please update your In-Game Name, Free Fire UID, and Level in your profile before registering.");
        }

        if ("PENDING".equalsIgnoreCase(captain.getGameProfileStatus())) {
            throw new RuntimeException("Your In-Game Credentials (Name, UID, Level) are currently pending Admin Verification. Please wait for Admin approval before registering.");
        }
        if ("REJECTED".equalsIgnoreCase(captain.getGameProfileStatus()) || "NONE".equalsIgnoreCase(captain.getGameProfileStatus())) {
            throw new RuntimeException("Please submit your In-Game Credentials for Admin verification in your profile before registering.");
        }

        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        if (Boolean.TRUE.equals(tournament.getIsDeleted()) ||
            "Cancelled".equalsIgnoreCase(tournament.getStatus()) ||
            "Finished".equalsIgnoreCase(tournament.getStatus())) {
            throw new RuntimeException("Tournament is no longer open for registration");
        }

        int minReqLevel = (tournament.getMinLevel() != null) ? tournament.getMinLevel() : 1;
        if (captain.getGameLevel() < minReqLevel) {
            throw new RuntimeException("Your In-Game Level (Level " + captain.getGameLevel() + ") does not meet the minimum required Level " + minReqLevel + " for this tournament.");
        }

        if (tournament.getRegistrationClosingTime() != null && java.time.LocalDateTime.now().isAfter(tournament.getRegistrationClosingTime())) {
            throw new RuntimeException("Registration for this tournament is closed");
        }

        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new RuntimeException("Team not found"));

        // Only captain can register the team
        if (!team.getCaptain().getId().equals(captain.getId())) {
            throw new RuntimeException("Only the team captain can register for tournaments");
        }

        // Validate all team members meet minimum level requirement
        List<com.esports.entity.TeamMember> members = teamMemberRepository.findByTeam_Id(team.getId());
        for (com.esports.entity.TeamMember member : members) {
            User mUser = member.getUser();
            if (mUser.getGameLevel() == null || mUser.getGameLevel() < minReqLevel) {
                throw new RuntimeException("Team member '" + (mUser.getGameName() != null ? mUser.getGameName() : mUser.getEmail()) + 
                    "' (Level " + (mUser.getGameLevel() != null ? mUser.getGameLevel() : 0) + 
                    ") does not meet the minimum required Level " + minReqLevel + " for this tournament.");
            }
        }

        // Check if team or captain is already registered for this tournament
        if (registrationRepository.existsByTournament_IdAndTeam_Id(tournamentId, teamId)) {
            TournamentRegistration existingReg = registrationRepository.findByTournament_IdAndTeam_Id(tournamentId, teamId).orElse(null);
            if (existingReg != null) {
                return mapToRegistrationDto(existingReg);
            }
        }

        List<TournamentRegistration> existingTournamentRegs = registrationRepository.findByTournament_Id(tournamentId);
        for (TournamentRegistration reg : existingTournamentRegs) {
            boolean isMember = teamMemberRepository.findByTeam_IdAndUser_Id(reg.getTeam().getId(), captain.getId()).isPresent();
            if (isMember) {
                return mapToRegistrationDto(reg);
            }
        }

        long memberCount = teamMemberRepository.findByTeam_Id(team.getId()).size();
        int assignedSlot = assignSlotAndValidateCapacity(tournament, memberCount);

        // Handle Payment
        if (tournament.getEntryFee() != null && tournament.getEntryFee().compareTo(java.math.BigDecimal.ZERO) > 0) {
            Wallet wallet = walletRepository.findByUserId(captain.getId())
                    .orElseThrow(() -> new RuntimeException("Wallet not found"));
            
            if (wallet.getBalance() == null) {
                wallet.setBalance(java.math.BigDecimal.ZERO);
            }

            if (wallet.getBalance().compareTo(tournament.getEntryFee()) < 0) {
                throw new RuntimeException("INSUFFICIENT_BALANCE: Your wallet balance is lower than the entry fee.");
            }

            wallet.setBalance(wallet.getBalance().subtract(tournament.getEntryFee()));
            Wallet savedWallet = walletRepository.save(wallet);

            Transaction transaction = new Transaction();
            transaction.setWallet(savedWallet);
            transaction.setAmount(tournament.getEntryFee());
            transaction.setTransactionType(TransactionType.TOURNAMENT_FEE); 
            transaction.setStatus(TransactionStatus.SUCCESS);
            transaction.setPaymentReference("TOUR_" + tournament.getId().toString().substring(0,8) + "_TEAM_" + team.getId().toString().substring(0,8));
            transaction.setDescription("Registration Fee for " + tournament.getName());
            transactionRepository.save(transaction);
        }

        TournamentRegistration registration = new TournamentRegistration();
        registration.setTournament(tournament);
        registration.setTeam(team);
        registration.setSlotNumber(assignedSlot);
        registration = registrationRepository.save(registration);

        TournamentRegistrationDto regDto = mapToRegistrationDto(registration);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_REGISTERED", regDto);
        realtimeEventPublisher.publishUserWalletUpdate(userEmail, null, "Registered for tournament " + tournament.getName());

        return regDto;
    }

    @Override
    @Transactional
    public TournamentRegistrationDto registerSoloForTournament(UUID tournamentId, String userEmail) {
        User player = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (player.getGameName() == null || player.getGameName().trim().isEmpty() ||
            player.getFreeFireUid() == null || player.getFreeFireUid().trim().isEmpty() ||
            player.getGameLevel() == null) {
            throw new RuntimeException("Please update your In-Game Name, Free Fire UID, and Level in your profile before registering.");
        }

        if ("PENDING".equalsIgnoreCase(player.getGameProfileStatus())) {
            throw new RuntimeException("Your In-Game Credentials (Name, UID, Level) are currently pending Admin Verification. Please wait for Admin approval before registering.");
        }
        if ("REJECTED".equalsIgnoreCase(player.getGameProfileStatus()) || "NONE".equalsIgnoreCase(player.getGameProfileStatus())) {
            throw new RuntimeException("Please submit your In-Game Credentials for Admin verification in your profile before registering.");
        }

        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        if (Boolean.TRUE.equals(tournament.getIsDeleted()) ||
            "Cancelled".equalsIgnoreCase(tournament.getStatus()) ||
            "Finished".equalsIgnoreCase(tournament.getStatus())) {
            throw new RuntimeException("Tournament is no longer open for registration");
        }

        int minReqLevel = (tournament.getMinLevel() != null) ? tournament.getMinLevel() : 1;
        if (player.getGameLevel() < minReqLevel) {
            throw new RuntimeException("Your In-Game Level (Level " + player.getGameLevel() + ") does not meet the minimum required Level " + minReqLevel + " for this tournament.");
        }

        if (tournament.getRegistrationClosingTime() != null && java.time.LocalDateTime.now().isAfter(tournament.getRegistrationClosingTime())) {
            throw new RuntimeException("Registration for this tournament is closed");
        }

        if (!"Full Map - Solo".equalsIgnoreCase(tournament.getGameMode())) {
            throw new RuntimeException("This tournament is not a Solo mode tournament");
        }

        // Return existing registration if player is already registered
        List<TournamentRegistration> existingSoloRegs = registrationRepository.findByTournament_Id(tournamentId);
        for (TournamentRegistration reg : existingSoloRegs) {
            boolean isMember = teamMemberRepository.findByTeam_IdAndUser_Id(reg.getTeam().getId(), player.getId()).isPresent();
            if (isMember) {
                return mapToRegistrationDto(reg);
            }
        }

        int assignedSlot = assignSlotAndValidateCapacity(tournament, 1);

        // Handle Payment
        if (tournament.getEntryFee() != null && tournament.getEntryFee().compareTo(java.math.BigDecimal.ZERO) > 0) {
            Wallet wallet = walletRepository.findByUserId(player.getId())
                    .orElseThrow(() -> new RuntimeException("Wallet not found"));
            
            if (wallet.getBalance() == null) {
                wallet.setBalance(java.math.BigDecimal.ZERO);
            }
            
            if (wallet.getBalance().compareTo(tournament.getEntryFee()) < 0) {
                throw new RuntimeException("INSUFFICIENT_BALANCE: Your wallet balance is lower than the entry fee.");
            }

            wallet.setBalance(wallet.getBalance().subtract(tournament.getEntryFee()));
            Wallet savedWallet = walletRepository.save(wallet);

            Transaction transaction = new Transaction();
            transaction.setWallet(savedWallet);
            transaction.setAmount(tournament.getEntryFee());
            transaction.setTransactionType(TransactionType.TOURNAMENT_FEE); 
            transaction.setStatus(TransactionStatus.SUCCESS);
            transaction.setPaymentReference("TOUR_" + tournament.getId().toString().substring(0,8) + "_SOLO_" + player.getId().toString().substring(0,8));
            transaction.setDescription("Solo Registration Fee for " + tournament.getName());
            transactionRepository.save(transaction);
        }

        // Auto-create Solo Team
        Team team = new Team();
        team.setName(player.getGameName() != null ? player.getGameName() + " (Solo)" : "Solo Player");
        team.setCaptain(player);
        String inviteCode = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        team.setInviteCode(inviteCode);
        Team savedTeam = teamRepository.save(team);

        // Add user as team member
        com.esports.entity.TeamMember member = new com.esports.entity.TeamMember();
        com.esports.entity.TeamMember.TeamMemberId memberId = new com.esports.entity.TeamMember.TeamMemberId();
        memberId.setTeamId(savedTeam.getId());
        memberId.setUserId(player.getId());
        member.setId(memberId);
        member.setTeam(savedTeam);
        member.setUser(player);
        member.setMemberRole("Captain");
        teamMemberRepository.save(member);

        // Register Team to Tournament
        TournamentRegistration registration = new TournamentRegistration();
        registration.setTournament(tournament);
        registration.setTeam(savedTeam);
        registration.setSlotNumber(assignedSlot);
        registration = registrationRepository.save(registration);

        TournamentRegistrationDto regDto = mapToRegistrationDto(registration);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_REGISTERED_SOLO", regDto);
        realtimeEventPublisher.publishUserWalletUpdate(userEmail, null, "Solo registered for tournament " + tournament.getName());

        return regDto;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TournamentRegistrationDto> getRegistrationsForTournament(UUID tournamentId, String userEmail) {
        verifyAdmin(userEmail);

        return registrationRepository.findByTournament_Id(tournamentId).stream()
                .map(this::mapToRegistrationDto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, String>> getRegisteredTeamsForParticipant(UUID tournamentId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new RuntimeException("User not found"));

        // Get all teams this user is part of
        List<Team> userTeams = teamMemberRepository.findByUser_Id(user.getId()).stream()
                .map(tm -> tm.getTeam())
                .collect(Collectors.toList());

        // Get all registrations for the tournament
        List<TournamentRegistration> registrations = registrationRepository.findByTournament_Id(tournamentId);

        // Check if any of the user's teams are registered
        boolean isParticipant = registrations.stream()
                .anyMatch(reg -> userTeams.stream().anyMatch(t -> t.getId().equals(reg.getTeam().getId())));

        if (!isParticipant && !"ROLE_ADMIN".equals(user.getRole().getName()) && !"ROLE_SUPER_ADMIN".equals(user.getRole().getName())) {
            throw new RuntimeException("You must be registered in this tournament to view the participants");
        }

        return registrations.stream().map(reg -> {
            Map<String, String> teamData = new HashMap<>();
            teamData.put("id", reg.getTeam().getId().toString());
            teamData.put("name", reg.getTeam().getName());
            if (reg.getTeam().getLogoUrl() != null) {
                teamData.put("logoUrl", reg.getTeam().getLogoUrl());
            }
            if (reg.getSlotNumber() != null) {
                teamData.put("slotNumber", reg.getSlotNumber().toString());
            }
            return teamData;
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public TournamentDto cancelTournament(UUID tournamentId, String adminEmail) {
        verifyAdmin(adminEmail);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));
        
        tournament.setStatus("Cancelled");
        tournament = tournamentRepository.save(tournament);

        refundAllRegisteredTeams(tournament);
        
        TournamentDto response = mapToTournamentDto(tournament);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_CANCELLED", response);

        return response;
    }

    @Override
    public TournamentDto rescheduleTournament(UUID tournamentId, java.time.LocalDateTime newTiming, String adminEmail) {
        verifyAdmin(adminEmail);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));
        
        tournament.setMatchTiming(newTiming);
        if ("Cancelled".equals(tournament.getStatus())) {
            tournament.setStatus("Upcoming"); // Bring it back from cancellation if rescheduled
        }
        tournament = tournamentRepository.save(tournament);
        
        TournamentDto response = mapToTournamentDto(tournament);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_RESCHEDULED", response);
        return response;
    }

    @Override
    @Transactional
    public void deleteTournament(UUID tournamentId, String adminEmail) {
        verifyAdmin(adminEmail);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Tournament not found"));
        
        if (!"Finished".equalsIgnoreCase(tournament.getStatus())) {
            refundAllRegisteredTeams(tournament);
        }
        
        tournament.setIsDeleted(true);
        tournamentRepository.save(tournament);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_DELETED", tournamentId);
    }

    @Override
    @Transactional
    public void removeTeamFromTournament(UUID tournamentId, UUID teamId, String adminEmail) {
        verifyAdmin(adminEmail);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        List<TournamentRegistration> registrations = registrationRepository.findByTournament_Id(tournamentId);
        
        TournamentRegistration regToRemove = registrations.stream()
                .filter(reg -> reg.getTeam().getId().equals(teamId))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("Registration not found"));
        
        // If tournament had an entry fee, refund the captain who paid
        if (tournament.getEntryFee() != null && tournament.getEntryFee().compareTo(java.math.BigDecimal.ZERO) > 0) {
            if (regToRemove.getTeam() != null && regToRemove.getTeam().getCaptain() != null) {
                User captain = regToRemove.getTeam().getCaptain();
                String paymentRef = "REFUND_" + tournament.getId().toString().substring(0, 8) + "_" + teamId.toString().substring(0, 8);
                if (!transactionRepository.existsByPaymentReference(paymentRef)) {
                    Wallet wallet = walletRepository.findByUserId(captain.getId()).orElse(null);
                    if (wallet != null) {
                        if (wallet.getBalance() == null) {
                            wallet.setBalance(java.math.BigDecimal.ZERO);
                        }
                        wallet.setBalance(wallet.getBalance().add(tournament.getEntryFee()));
                        Wallet savedWallet = walletRepository.save(wallet);

                        Transaction transaction = new Transaction();
                        transaction.setWallet(savedWallet);
                        transaction.setAmount(tournament.getEntryFee());
                        transaction.setTransactionType(TransactionType.DEPOSIT);
                        transaction.setStatus(TransactionStatus.SUCCESS);
                        transaction.setPaymentReference(paymentRef);
                        transaction.setDescription("Refund: Removed from Tournament - " + tournament.getName());
                        transactionRepository.save(transaction);

                        realtimeEventPublisher.publishUserWalletUpdate(
                            captain.getEmail(),
                            savedWallet.getBalance(),
                            "Refund of ₹" + tournament.getEntryFee() + " credited for removal from " + tournament.getName()
                        );

                        try {
                            notificationService.createNotification(
                                captain,
                                "Tournament Removal Refund: ₹" + tournament.getEntryFee(),
                                "Your team was removed from tournament '" + tournament.getName() + "'. Your entry fee of ₹" + tournament.getEntryFee() + " has been refunded to your wallet."
                            );
                        } catch (Exception ignored) {}
                    }
                }
            }
        }

        registrationRepository.delete(regToRemove);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_UNREGISTERED", tournamentId);
    }

    @Override
    @Transactional
    public com.esports.dto.TeamDto joinTournamentViaInvite(UUID tournamentId, String inviteCode, String userEmail) {
        if (inviteCode == null || inviteCode.trim().isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Invite code is required");
        }
        String cleanCode = inviteCode.trim().toUpperCase();

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "User not found"));

        if (user.getGameName() == null || user.getGameName().trim().isEmpty() ||
            user.getFreeFireUid() == null || user.getFreeFireUid().trim().isEmpty() ||
            user.getGameLevel() == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST,
                "Please update your In-Game Name, Free Fire UID, and Level in your profile before joining."
            );
        }

        Team team = teamRepository.findByInviteCode(cleanCode)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Invalid invite code: " + cleanCode));

        boolean alreadyMember = teamMemberRepository.findByTeam_IdAndUser_Id(team.getId(), user.getId()).isPresent();
        if (alreadyMember) {
            com.esports.dto.TeamDto responseDto = new com.esports.dto.TeamDto();
            responseDto.setId(team.getId());
            responseDto.setName(team.getName());
            responseDto.setLogoUrl(team.getLogoUrl());
            responseDto.setCaptainId(team.getCaptain().getId());
            responseDto.setInviteCode(team.getInviteCode());
            responseDto.setCaptainFreeFireUid(team.getCaptain().getFreeFireUid());
            return responseDto;
        }

        Tournament tournament = tournamentRepository.findById(tournamentId).orElse(null);
        if (tournament != null) {
            int minReqLevel = (tournament.getMinLevel() != null) ? tournament.getMinLevel() : 1;
            if (user.getGameLevel() < minReqLevel) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Your In-Game Level (Level " + user.getGameLevel() + ") does not meet the minimum required Level " + minReqLevel + " for this tournament."
                );
            }

            String mode = tournament.getGameMode();
            int maxMembers = 4;
            if (mode != null) {
                if (mode.equalsIgnoreCase("Full Map - Solo") || mode.equalsIgnoreCase("SOLO")) {
                    maxMembers = 1;
                } else if (mode.equalsIgnoreCase("Full Map - Duo") || mode.equalsIgnoreCase("DUO")) {
                    maxMembers = 2;
                } else if (mode.equalsIgnoreCase("Full Map - Squad") || mode.equalsIgnoreCase("SQUAD")) {
                    maxMembers = 4;
                } else if (mode.equalsIgnoreCase("Clash Squad") || mode.equalsIgnoreCase("CLASH_SQUAD")) {
                    maxMembers = 4;
                }
            }

            long memberCount = teamMemberRepository.findByTeam_Id(team.getId()).size();
            if (memberCount >= maxMembers) {
                throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, 
                    "Team is full (maximum " + maxMembers + " members for " + (mode != null ? mode : "this mode") + ")"
                );
            }
        }

        com.esports.entity.TeamMember.TeamMemberId memberId = new com.esports.entity.TeamMember.TeamMemberId();
        memberId.setTeamId(team.getId());
        memberId.setUserId(user.getId());

        com.esports.entity.TeamMember teamMember = new com.esports.entity.TeamMember();
        teamMember.setId(memberId);
        teamMember.setTeam(team);
        teamMember.setUser(user);
        teamMember.setMemberRole("Player");

        teamMemberRepository.save(teamMember);

        com.esports.dto.TeamDto responseDto = new com.esports.dto.TeamDto();
        responseDto.setId(team.getId());
        responseDto.setName(team.getName());
        responseDto.setLogoUrl(team.getLogoUrl());
        responseDto.setCaptainId(team.getCaptain().getId());
        responseDto.setInviteCode(team.getInviteCode());
        responseDto.setCaptainFreeFireUid(team.getCaptain().getFreeFireUid());

        return responseDto;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TournamentDto> getMyRegisteredTournaments(String userEmail) {
        User user = userRepository.findByEmail(userEmail).orElse(null);
        List<Tournament> registeredTournaments = tournamentRepository.findTournamentsByUserEmail(userEmail);
        return registeredTournaments.stream().map(t -> {
            TournamentDto dto = mapToTournamentDto(t);
            if (user != null) {
                List<TournamentRegistration> regs = registrationRepository.findByTournament_Id(t.getId());
                for (TournamentRegistration reg : regs) {
                    boolean isMember = teamMemberRepository.findByTeam_IdAndUser_Id(reg.getTeam().getId(), user.getId()).isPresent();
                    if (isMember) {
                        dto.setRegisteredTeamId(reg.getTeam().getId());
                        dto.setRegisteredTeamName(reg.getTeam().getName());
                        dto.setRegisteredTeamInviteCode(reg.getTeam().getInviteCode());
                        break;
                    }
                }
            }
            return dto;
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<TournamentDto> getUserRegisteredTournaments(UUID userId, String adminEmail) {
        User admin = userRepository.findByEmail(adminEmail)
                .orElseThrow(() -> new RuntimeException("User not found"));
        if (!"ROLE_ADMIN".equals(admin.getRole().getName()) && !"ROLE_SUPER_ADMIN".equals(admin.getRole().getName())) {
            throw new RuntimeException("Unauthorized access");
        }
        
        List<Tournament> registeredTournaments = tournamentRepository.findTournamentsByUserId(userId);
        return registeredTournaments.stream().map(t -> {
            TournamentDto dto = mapToTournamentDto(t);
            List<TournamentRegistration> regs = registrationRepository.findByTournament_Id(t.getId());
            for (TournamentRegistration reg : regs) {
                boolean isMember = teamMemberRepository.findByTeam_IdAndUser_Id(reg.getTeam().getId(), userId).isPresent();
                if (isMember) {
                    dto.setRegisteredTeamId(reg.getTeam().getId());
                    dto.setRegisteredTeamName(reg.getTeam().getName());
                    dto.setRegisteredTeamInviteCode(reg.getTeam().getInviteCode());
                    break;
                }
            }
            return dto;
        }).collect(Collectors.toList());
    }

    private TournamentDto mapToTournamentDto(Tournament t) {
        TournamentDto dto = new TournamentDto();
        dto.setId(t.getId());
        dto.setName(t.getName());
        dto.setDescription(t.getDescription());
        dto.setEntryFee(t.getEntryFee());
        dto.setPrizePool(t.getPrizePool());
        dto.setPerKillPrize(t.getPerKillPrize());
        dto.setFirstPrize(t.getFirstPrize());
        dto.setSecondPrize(t.getSecondPrize());
        dto.setThirdPrize(t.getThirdPrize());
        dto.setStatus(t.getStatus());
        dto.setGameMap(t.getGameMap());
        dto.setGameMode(t.getGameMode());
        dto.setMatchTiming(t.getMatchTiming());
        dto.setRegistrationClosingTime(t.getRegistrationClosingTime());
        dto.setRegisteredCount((int) registrationRepository.countByTournament_Id(t.getId()));
        dto.setMaxCapacity(getMaxCapacityForMode(t.getGameMode()));
        dto.setUpdatedAt(t.getUpdatedAt());
        dto.setRoomId(t.getRoomId());
        dto.setRoomPassword(t.getRoomPassword());
        dto.setMinLevel(t.getMinLevel() != null ? t.getMinLevel() : 1);
        return dto;
    }

    private int getMaxCapacityForMode(String mode) {
        if (mode == null) return 999;
        if (mode.equalsIgnoreCase("Clash Squad") || mode.equalsIgnoreCase("CLASH_SQUAD")) {
            return 2;
        } else if (mode.equalsIgnoreCase("Full Map - Solo") || mode.equalsIgnoreCase("SOLO")) {
            return 50;
        } else if (mode.equalsIgnoreCase("Full Map - Duo") || mode.equalsIgnoreCase("DUO")) {
            return 25;
        } else if (mode.equalsIgnoreCase("Full Map - Squad") || mode.equalsIgnoreCase("SQUAD")) {
            return 12;
        }
        return 999;
    }

    private void verifyAdmin(String email) {
        User admin = userRepository.findByEmail(email)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.UNAUTHORIZED, "User not found"));
        String role = admin.getRole() != null ? admin.getRole().getName() : null;
        if (!"ROLE_ADMIN".equals(role) && !"ROLE_SUPER_ADMIN".equals(role)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Admin privileges required");
        }
        if ("ROLE_ADMIN".equals(role)) {
            verifyPermission(admin, "MANAGE_TOURNAMENTS");
        }
    }

    private void verifyPermission(User admin, String requiredPermission) {
        if ("ROLE_SUPER_ADMIN".equals(admin.getRole().getName())) {
            return;
        }
        String permissions = admin.getPermissions();
        if (permissions == null || permissions.trim().isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Access Denied: You do not have " + requiredPermission + " permission");
        }
        java.util.List<String> permList = java.util.Arrays.asList(permissions.split(","));
        if (!permList.contains(requiredPermission)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Access Denied: You do not have " + requiredPermission + " permission");
        }
    }

    private void refundAllRegisteredTeams(Tournament tournament) {
        List<TournamentRegistration> registrations = registrationRepository.findByTournament_Id(tournament.getId());
        
        if (tournament.getEntryFee() != null && tournament.getEntryFee().compareTo(java.math.BigDecimal.ZERO) > 0) {
            for (TournamentRegistration reg : registrations) {
                if (reg.getTeam() == null || reg.getTeam().getCaptain() == null) {
                    continue;
                }
                User captain = reg.getTeam().getCaptain();
                String paymentRef = "REFUND_" + tournament.getId().toString().substring(0, 8) + "_" + reg.getTeam().getId().toString().substring(0, 8);
                
                // Idempotent: Never refund the same team twice
                if (transactionRepository.existsByPaymentReference(paymentRef)) {
                    continue;
                }

                Wallet wallet = walletRepository.findByUserId(captain.getId()).orElse(null);
                if (wallet != null) {
                    if (wallet.getBalance() == null) {
                        wallet.setBalance(java.math.BigDecimal.ZERO);
                    }
                    wallet.setBalance(wallet.getBalance().add(tournament.getEntryFee()));
                    Wallet savedWallet = walletRepository.save(wallet);

                    Transaction transaction = new Transaction();
                    transaction.setWallet(savedWallet);
                    transaction.setAmount(tournament.getEntryFee());
                    transaction.setTransactionType(TransactionType.DEPOSIT);
                    transaction.setStatus(TransactionStatus.SUCCESS);
                    transaction.setPaymentReference(paymentRef);
                    transaction.setDescription("Refund: Tournament " + ("Cancelled".equalsIgnoreCase(tournament.getStatus()) ? "Cancelled" : "Deleted") + " - " + tournament.getName());
                    transactionRepository.save(transaction);

                    // Publish live real-time wallet update to captain
                    realtimeEventPublisher.publishUserWalletUpdate(
                        captain.getEmail(),
                        savedWallet.getBalance(),
                        "Refund of ₹" + tournament.getEntryFee() + " credited for tournament " + tournament.getName()
                    );

                    // Send in-app notification to the captain
                    try {
                        notificationService.createNotification(
                            captain,
                            "Tournament Refund: ₹" + tournament.getEntryFee(),
                            "Tournament '" + tournament.getName() + "' was cancelled/removed by the organizer. Your entry fee of ₹" + tournament.getEntryFee() + " has been refunded to your wallet."
                        );
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        
        // Remove all registrations to enforce clean state
        registrationRepository.deleteAll(registrations);
    }

    private int assignSlotAndValidateCapacity(Tournament tournament, long teamMemberCount) {
        String mode = tournament.getGameMode();
        int maxTeams = getMaxCapacityForMode(mode);
        
        if (mode != null) {
            if ((mode.equalsIgnoreCase("Full Map - Solo") || mode.equalsIgnoreCase("SOLO")) && teamMemberCount > 1) {
                throw new RuntimeException("For Solo mode, team size cannot exceed 1 member.");
            } else if ((mode.equalsIgnoreCase("Full Map - Duo") || mode.equalsIgnoreCase("DUO")) && teamMemberCount > 2) {
                throw new RuntimeException("For Duo mode, team size cannot exceed 2 members.");
            } else if ((mode.equalsIgnoreCase("Full Map - Squad") || mode.equalsIgnoreCase("SQUAD")) && teamMemberCount > 4) {
                throw new RuntimeException("For Squad mode, team size cannot exceed 4 members.");
            }
        }

        List<TournamentRegistration> existingRegs = registrationRepository.findByTournament_Id(tournament.getId());
        if (existingRegs.size() >= maxTeams) {
            throw new RuntimeException("Registration failed: Tournament has reached its maximum capacity of " + maxTeams + " slots.");
        }

        java.util.Set<Integer> usedSlots = existingRegs.stream()
                .map(TournamentRegistration::getSlotNumber)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());

        for (int i = 1; i <= maxTeams; i++) {
            if (!usedSlots.contains(i)) {
                return i;
            }
        }
        
        throw new RuntimeException("Registration failed: No available slots found.");
    }

    @Override
    @Transactional
    public TournamentDto updateTournamentResults(UUID tournamentId, TournamentResultUpdateDto resultDto, String adminEmail) {
        verifyAdmin(adminEmail);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        List<TournamentRegistration> registrations = registrationRepository.findByTournament_Id(tournamentId);

        // Check if tournament is already finished, to avoid duplicate credit/wallet updates
        boolean alreadyFinished = "Finished".equalsIgnoreCase(tournament.getStatus());

        for (TournamentRegistration reg : registrations) {
            UUID teamId = reg.getTeam().getId();
            
            // Determine placement
            Integer placement = null;
            if (teamId.equals(resultDto.getFirstPlaceTeamId())) {
                placement = 1;
            } else if (teamId.equals(resultDto.getSecondPlaceTeamId())) {
                placement = 2;
            } else if (teamId.equals(resultDto.getThirdPlaceTeamId())) {
                placement = 3;
            }
            reg.setPlacement(placement);

            // Determine kills
            Integer rawKills = (resultDto.getTeamKills() != null) ? resultDto.getTeamKills().get(teamId) : null;
            int kills = (rawKills != null && rawKills > 0) ? rawKills : 0;
            reg.setKills(kills);

            registrationRepository.save(reg);

            // Distribute prizes to Captain if this is the first time the tournament results are being finalized
            if (!alreadyFinished) {
                java.math.BigDecimal prizeWon = java.math.BigDecimal.ZERO;
                
                // Placement prize
                if (placement != null) {
                    if (placement == 1 && tournament.getFirstPrize() != null) {
                        prizeWon = prizeWon.add(tournament.getFirstPrize());
                    } else if (placement == 2 && tournament.getSecondPrize() != null) {
                        prizeWon = prizeWon.add(tournament.getSecondPrize());
                    } else if (placement == 3 && tournament.getThirdPrize() != null) {
                        prizeWon = prizeWon.add(tournament.getThirdPrize());
                    }
                }
                
                // Kill prize
                if (kills > 0 && tournament.getPerKillPrize() != null) {
                    java.math.BigDecimal killReward = tournament.getPerKillPrize().multiply(new java.math.BigDecimal(kills));
                    prizeWon = prizeWon.add(killReward);
                }

                if (prizeWon.compareTo(java.math.BigDecimal.ZERO) > 0 && reg.getTeam() != null && reg.getTeam().getCaptain() != null) {
                    String prizeRef = "PRIZE_" + tournament.getId().toString().substring(0, 8) + "_" + reg.getTeam().getId().toString().substring(0, 8);
                    if (!transactionRepository.existsByPaymentReference(prizeRef)) {
                        User captain = reg.getTeam().getCaptain();
                        Wallet wallet = walletRepository.findByUserId(captain.getId())
                                .orElseThrow(() -> new RuntimeException("Wallet not found for user: " + captain.getEmail()));
                        
                        if (wallet.getBalance() == null) {
                            wallet.setBalance(java.math.BigDecimal.ZERO);
                        }
                        wallet.setBalance(wallet.getBalance().add(prizeWon));
                        Wallet savedWallet = walletRepository.save(wallet);

                        Transaction transaction = new Transaction();
                        transaction.setWallet(savedWallet);
                        transaction.setAmount(prizeWon);
                        transaction.setTransactionType(TransactionType.PRIZE);
                        transaction.setStatus(TransactionStatus.SUCCESS);
                        transaction.setPaymentReference(prizeRef);
                        transaction.setDescription("Tournament Prize Won: " + tournament.getName() + 
                                (placement != null ? " (Rank " + placement + ")" : "") + 
                                (kills > 0 ? " with " + kills + " kills" : ""));
                        transactionRepository.save(transaction);

                        realtimeEventPublisher.publishUserWalletUpdate(
                                captain.getEmail(),
                                savedWallet.getBalance(),
                                "Prize of ₹" + prizeWon + " credited for " + tournament.getName()
                        );
                    }
                }
            }
        }

        tournament.setStatus("Finished");
        tournament = tournamentRepository.save(tournament);

        TournamentDto resultDtoRes = mapToTournamentDto(tournament);
        realtimeEventPublisher.publishTournamentUpdate("TOURNAMENT_FINISHED", resultDtoRes);

        return resultDtoRes;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TournamentRegistrationDto> getTournamentResults(UUID tournamentId) {
        tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        return registrationRepository.findByTournament_Id(tournamentId).stream()
                .map(this::mapToRegistrationDto)
                .sorted((r1, r2) -> {
                    Integer p1 = r1.getPlacement();
                    Integer p2 = r2.getPlacement();
                    if (p1 != null && p2 != null) return p1.compareTo(p2);
                    if (p1 != null) return -1;
                    if (p2 != null) return 1;

                    Integer k1 = r1.getKills() != null ? r1.getKills() : 0;
                    Integer k2 = r2.getKills() != null ? r2.getKills() : 0;
                    return k2.compareTo(k1);
                })
                .collect(Collectors.toList());
    }

    private TournamentRegistrationDto mapToRegistrationDto(TournamentRegistration registration) {
        TournamentRegistrationDto dto = new TournamentRegistrationDto();
        dto.setId(registration.getId());
        dto.setTournamentId(registration.getTournament().getId());
        dto.setTeamId(registration.getTeam().getId());
        dto.setTeamName(registration.getTeam().getName());
        dto.setTeamLogoUrl(registration.getTeam().getLogoUrl());
        dto.setCaptainEmail(registration.getTeam().getCaptain().getEmail());
        dto.setCaptainGameName(registration.getTeam().getCaptain().getGameName());
        dto.setCaptainFreeFireUid(registration.getTeam().getCaptain().getFreeFireUid());
        dto.setRegisteredAt(registration.getRegisteredAt());
        dto.setSlotNumber(registration.getSlotNumber());
        dto.setPlacement(registration.getPlacement());
        dto.setKills(registration.getKills());
        dto.setStatus(registration.getStatus());

        if (registration.getTeam() != null) {
            List<TeamMemberDto> members = teamMemberRepository.findByTeam_Id(registration.getTeam().getId()).stream().map(member -> {
                TeamMemberDto memberDto = new TeamMemberDto();
                memberDto.setUserId(member.getUser().getId());
                memberDto.setGameName(member.getUser().getGameName());
                memberDto.setFreeFireUid(member.getUser().getFreeFireUid());
                memberDto.setAvatarUrl(member.getUser().getAvatarUrl());
                memberDto.setMemberRole(member.getMemberRole());
                memberDto.setJoinedAt(member.getJoinedAt());
                return memberDto;
            }).collect(Collectors.toList());
            dto.setMembers(members);
        }

        return dto;
    }

    @Override
    @Transactional
    public TournamentDto updateRoomCredentials(UUID tournamentId, RoomUpdateDto updateDto, String adminEmail) {
        verifyAdmin(adminEmail);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tournament not found"));

        tournament.setRoomId(updateDto.getRoomId());
        tournament.setRoomPassword(updateDto.getRoomPassword());
        Tournament saved = tournamentRepository.save(tournament);

        TournamentDto savedDto = mapToTournamentDto(saved);
        realtimeEventPublisher.publishRoomCredentialsUpdate(tournamentId, savedDto);

        // Notify all registered players
        List<TournamentRegistration> registrations = registrationRepository.findByTournament_Id(tournamentId);
        String title = "Room Details Updated: " + tournament.getName();
        String msg = "Room ID and Password for tournament '" + tournament.getName() + "' have been updated by Admin.\nRoom ID: " 
                + updateDto.getRoomId() + "\nPassword: " + updateDto.getRoomPassword();

        for (TournamentRegistration reg : registrations) {
            try {
                if (reg.getTeam() != null && reg.getTeam().getCaptain() != null) {
                    notificationService.createNotification(reg.getTeam().getCaptain(), title, msg);
                }
            } catch (Exception ignored) {}
        }

        return mapToTournamentDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public RoomCredentialsDto getRoomCredentials(UUID tournamentId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));

        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tournament not found"));

        String role = user.getRole() != null ? user.getRole().getName() : "";
        boolean isAdmin = "ROLE_ADMIN".equals(role) || "ROLE_SUPER_ADMIN".equals(role);

        if (!isAdmin) {
            List<Tournament> userTournaments = tournamentRepository.findTournamentsByUserEmail(userEmail);
            boolean isRegistered = userTournaments.stream().anyMatch(t -> t.getId().equals(tournamentId));

            if (!isRegistered) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only registered players can access Room ID and Password");
            }
        }

        boolean isUpdated = tournament.getRoomId() != null && !tournament.getRoomId().trim().isEmpty();
        if (!isUpdated) {
            return RoomCredentialsDto.builder()
                    .isUpdated(false)
                    .message("Room ID and Password have not been updated by the Admin yet. Please check back closer to match time.")
                    .build();
        }

        return RoomCredentialsDto.builder()
                .roomId(tournament.getRoomId())
                .roomPassword(tournament.getRoomPassword())
                .isUpdated(true)
                .message("Room details retrieved successfully.")
                .build();
    }
}
