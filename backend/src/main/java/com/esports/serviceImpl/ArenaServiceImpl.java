package com.esports.serviceImpl;

import com.esports.dto.arena.*;
import com.esports.entity.*;
import com.esports.repository.*;
import com.esports.service.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArenaServiceImpl implements ArenaService {

    private static final String INVITE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ArenaRepository arenaRepository;
    private final ArenaTeamRepository arenaTeamRepository;
    private final ArenaTeamMemberRepository arenaTeamMemberRepository;
    private final ArenaRoundRepository arenaRoundRepository;
    private final ArenaStandingRepository arenaStandingRepository;
    private final UserRepository userRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;
    private final NotificationService notificationService;
    private final RealtimeEventPublisher realtimeEventPublisher;
    private final FileUploadService fileUploadService;
    private final ArenaAuditService auditService;
    private final ArenaPlayoffService playoffService;

    @Override
    @Transactional
    public ArenaDto createArena(ArenaCreateRequest req, MultipartFile posterFile, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        validateCreateRequest(req);

        Arena arena = new Arena();
        applyFields(arena, req, posterFile);
        arena.setCreatedBy(admin);

        boolean publishNow = Boolean.TRUE.equals(req.getPublishNow());
        arena.setStatus(publishNow ? ArenaStatus.REGISTRATION_OPEN : ArenaStatus.DRAFT);

        Arena saved = arenaRepository.save(arena);
        auditService.log(saved, admin, "ARENA_CREATED", null, toSnapshot(saved),
                publishNow ? "Created & opened registration" : "Saved as draft");
        realtimeEventPublisher.publishAdminUpdate("ARENA_CREATED", toDto(saved, adminEmail));
        if (publishNow) {
            realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_CREATED", toDto(saved, null));
        }
        return toDto(saved, adminEmail);
    }

    @Override
    @Transactional
    public ArenaDto updateArena(UUID arenaId, ArenaCreateRequest req, MultipartFile posterFile, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (arena.getStatus() == ArenaStatus.ARENA_COMPLETED || arena.getStatus() == ArenaStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot edit a completed or cancelled Arena");
        }

        Map<String, Object> before = toSnapshot(arena);
        long regCount = arenaTeamRepository.countByArenaIdAndIsDeletedFalse(arenaId);
        long roundCount = arenaRoundRepository.countByArenaIdAndIsDeletedFalse(arenaId);

        // Enforce PDF Section 5 edit guards once registrations or rounds exist
        if (regCount > 0) {
            if (req.getTeamType() != null && req.getTeamType() != arena.getTeamType()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot change Team Type after teams have registered");
            }
            if (req.getEntryFee() != null && arena.getEntryFee() != null
                    && req.getEntryFee().compareTo(arena.getEntryFee()) != 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot change Entry Fee after teams have registered");
            }
        }
        if (roundCount > 0 && req.getAdvancementType() != null && req.getAdvancementType() != arena.getAdvancementType()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot change Advancement Type after rounds have started");
        }

        applyFields(arena, req, posterFile);
        Arena saved = arenaRepository.save(arena);
        auditService.log(saved, admin, "ARENA_UPDATED", before, toSnapshot(saved), "Updated Arena configuration");

        ArenaDto dto = toDto(saved, adminEmail);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        if (saved.getStatus() != ArenaStatus.DRAFT) {
            realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_UPDATED", toDto(saved, null));
        }
        return dto;
    }

    @Override
    @Transactional
    public ArenaDto uploadPoster(UUID arenaId, MultipartFile posterFile, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (posterFile == null || posterFile.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Poster image file is required");
        }
        try {
            arena.setPosterUrl(fileUploadService.saveArenaPoster(posterFile));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to save Arena poster");
        }
        Arena saved = arenaRepository.save(arena);
        auditService.log(saved, admin, "ARENA_POSTER_UPDATED", null, Map.of("posterUpdated", true), "Uploaded Arena poster");
        ArenaDto dto = toDto(saved, adminEmail);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        if (saved.getStatus() != ArenaStatus.DRAFT && saved.getStatus() != ArenaStatus.CANCELLED) {
            realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_UPDATED", toDto(saved, null));
        }
        return dto;
    }

    @Override
    @Transactional
    public ArenaDto openRegistration(UUID arenaId, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getStatus() != ArenaStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only DRAFT arenas can open registration");
        }
        arena.setStatus(ArenaStatus.REGISTRATION_OPEN);
        if (arena.getRegOpenAt() == null) {
            arena.setRegOpenAt(LocalDateTime.now());
        }
        Arena saved = arenaRepository.save(arena);
        auditService.log(saved, admin, "REGISTRATION_OPENED", Map.of("status", "DRAFT"), Map.of("status", "REGISTRATION_OPEN"), null);

        ArenaDto dto = toDto(saved, null);
        realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_REGISTRATION_OPENED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        return toDto(saved, adminEmail);
    }

    @Override
    @Transactional
    public ArenaDto closeRegistration(UUID arenaId, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getStatus() != ArenaStatus.REGISTRATION_OPEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Registration can only be closed while REGISTRATION_OPEN");
        }

        List<ArenaTeam> registeredTeams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);
        int minTeams = arena.getMinTeams() != null ? arena.getMinTeams() : 2;
        if (registeredTeams.size() < minTeams) {
            arena.setStatus(ArenaStatus.CANCELLED);
            Arena saved = arenaRepository.save(arena);
            refundAllTeams(saved, registeredTeams, "Arena auto-cancelled: registered teams (" + registeredTeams.size() + ") below minimum (" + minTeams + ")");
            auditService.log(saved, admin, "ARENA_AUTO_CANCELLED_LOW_TEAMS",
                    Map.of("registered", registeredTeams.size(), "minTeams", minTeams),
                    Map.of("status", "CANCELLED"), "Below minimum teams at registration close");
            ArenaDto dto = toDto(saved, null);
            realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_CANCELLED", dto);
            realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
            return toDto(saved, adminEmail);
        }

        arena.setStatus(ArenaStatus.REGISTRATION_CLOSED);
        if (arena.getRegCloseAt() == null) {
            arena.setRegCloseAt(LocalDateTime.now());
        }
        // Promote REGISTERED teams -> ACTIVE & ensure standing rows exist
        for (ArenaTeam team : registeredTeams) {
            if (team.getStatus() == ArenaTeamStatus.REGISTERED) {
                team.setStatus(ArenaTeamStatus.ACTIVE);
                arenaTeamRepository.save(team);
            }
            ensureStandingExists(arena, team);
        }

        Arena saved = arenaRepository.save(arena);
        auditService.log(saved, admin, "REGISTRATION_CLOSED",
                Map.of("status", "REGISTRATION_OPEN"),
                Map.of("status", "REGISTRATION_CLOSED", "teamCount", registeredTeams.size()), null);

        ArenaDto dto = toDto(saved, null);
        realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_REGISTRATION_CLOSED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        return toDto(saved, adminEmail);
    }

    @Override
    @Transactional
    public ArenaDto cancelArena(UUID arenaId, String reason, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getStatus() == ArenaStatus.ARENA_COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completed Arena cannot be cancelled");
        }
        if (arena.getStatus() == ArenaStatus.CANCELLED) {
            return toDto(arena, adminEmail);
        }

        ArenaStatus previous = arena.getStatus();
        arena.setStatus(ArenaStatus.CANCELLED);
        Arena saved = arenaRepository.save(arena);

        List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);
        refundAllTeams(saved, teams, reason != null && !reason.isBlank() ? reason : "Arena cancelled by Admin");

        auditService.log(saved, admin, "ARENA_CANCELLED",
                Map.of("status", previous.name()),
                Map.of("status", "CANCELLED"), reason);

        ArenaDto dto = toDto(saved, null);
        realtimeEventPublisher.publishArenaUpdate(saved.getId(), "ARENA_CANCELLED", dto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", dto);
        return toDto(saved, adminEmail);
    }

    @Override
    @Transactional
    public void deleteArena(UUID arenaId, String adminEmail) {
        User admin = auditService.verifyAdmin(adminEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (arena.getStatus() != ArenaStatus.ARENA_COMPLETED && arena.getStatus() != ArenaStatus.CANCELLED) {
            List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId);
            refundAllTeams(arena, teams, "Arena removed by Admin");
            arena.setStatus(ArenaStatus.CANCELLED);
        }
        arena.setIsDeleted(true);
        arenaRepository.save(arena);
        auditService.log(arena, admin, "ARENA_DELETED", null, Map.of("isDeleted", true), "Soft deleted by Admin");

        realtimeEventPublisher.publishArenaUpdate(arenaId, "ARENA_DELETED", Map.of("id", arenaId));
        realtimeEventPublisher.publishAdminUpdate("ARENA_DELETED", Map.of("id", arenaId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArenaDto> listPublicArenas(String userEmail) {
        List<ArenaStatus> hidden = List.of(ArenaStatus.DRAFT, ArenaStatus.CANCELLED);
        return arenaRepository.findByStatusNotInAndIsDeletedFalseOrderByCreatedAtDesc(hidden).stream()
                .map(a -> toDto(a, userEmail))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArenaDto> listAdminArenas(String adminEmail) {
        auditService.verifyAdmin(adminEmail);
        return arenaRepository.findByIsDeletedFalseOrderByCreatedAtDesc().stream()
                .map(a -> toDto(a, adminEmail))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public ArenaDto getArenaById(UUID arenaId, String userEmail) {
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        boolean isAdmin = auditService.isAdminOrNull(userEmail);
        if (!isAdmin && (arena.getStatus() == ArenaStatus.DRAFT || arena.getStatus() == ArenaStatus.CANCELLED)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not available");
        }
        return toDto(arena, userEmail);
    }

    @Override
    @Transactional
    public ArenaTeamDto registerSolo(UUID arenaId, String userEmail) {
        User user = requireVerifiedPlayer(userEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        validateOpenForRegistration(arena);
        if (arena.getTeamType() != ArenaTeamType.SOLO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Solo 1-tap registration is only for SOLO Arenas");
        }
        validatePlayerEligibility(user, arena);

        ArenaTeam arenaTeam = new ArenaTeam();
        arenaTeam.setArena(arena);
        arenaTeam.setCaptain(user);
        arenaTeam.setTeamName(user.getGameName() + " (Solo)");
        arenaTeam.setStatus(ArenaTeamStatus.REGISTERED);
        arenaTeam = arenaTeamRepository.saveAndFlush(arenaTeam);

        chargeEntryFee(user, arena, arenaTeam);

        ArenaTeamMember member = new ArenaTeamMember();
        member.setArena(arena);
        member.setArenaTeam(arenaTeam);
        member.setUser(user);
        member.setMemberRole("Captain");
        arenaTeamMemberRepository.save(member);

        ensureStandingExists(arena, arenaTeam);
        auditService.log(arena, user, "PLAYER_REGISTERED_SOLO", null, Map.of("teamId", arenaTeam.getId(), "teamName", arenaTeam.getTeamName()), null);
        broadcastRegistrationChange(arena);
        return auditService.mapTeamDto(arenaTeam, true);
    }

    @Override
    @Transactional
    public ArenaTeamDto registerTeam(UUID arenaId, ArenaRegistrationRequest req, String captainEmail) {
        User captain = requireVerifiedPlayer(captainEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        validateOpenForRegistration(arena);
        if (arena.getTeamType() == ArenaTeamType.SOLO) {
            return registerSolo(arenaId, captainEmail);
        }

        List<User> rosterUsers = new ArrayList<>();
        Team sourceTeam = null;
        String resolvedName;

        if (req != null && req.getTeamId() != null) {
            sourceTeam = teamRepository.findById(req.getTeamId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Team not found"));
            if (!sourceTeam.getCaptain().getId().equals(captain.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only team captain can register this team");
            }
            if (arenaTeamRepository.existsByArenaIdAndSourceTeamIdAndIsDeletedFalse(arenaId, sourceTeam.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This team is already registered in this Arena");
            }
            List<TeamMember> sourceMembers = teamMemberRepository.findByTeam_Id(sourceTeam.getId());
            if (sourceMembers.isEmpty()) {
                rosterUsers.add(captain);
            } else {
                for (TeamMember tm : sourceMembers) {
                    rosterUsers.add(tm.getUser());
                }
            }
            resolvedName = sourceTeam.getName();
        } else if (req != null && req.getTeamName() != null && !req.getTeamName().trim().isEmpty()) {
            resolvedName = req.getTeamName().trim();
            rosterUsers.add(captain);
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a Team or enter a Team Name");
        }

        int maxRoster = arena.getMaxRosterSize();
        if (rosterUsers.size() > maxRoster) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    arena.getTeamType() + " allows at most " + maxRoster + " players per team (selected team has " + rosterUsers.size() + ")");
        }

        for (User member : rosterUsers) {
            validatePlayerEligibility(member, arena);
        }

        ArenaTeam arenaTeam = new ArenaTeam();
        arenaTeam.setArena(arena);
        arenaTeam.setSourceTeam(sourceTeam);
        arenaTeam.setCaptain(captain);
        arenaTeam.setTeamName(resolvedName);
        arenaTeam.setInviteCode(generateUniqueInviteCode());
        arenaTeam.setStatus(ArenaTeamStatus.REGISTERED);
        arenaTeam = arenaTeamRepository.saveAndFlush(arenaTeam);

        chargeEntryFee(captain, arena, arenaTeam);

        for (User memberUser : rosterUsers) {
            ArenaTeamMember member = new ArenaTeamMember();
            member.setArena(arena);
            member.setArenaTeam(arenaTeam);
            member.setUser(memberUser);
            member.setMemberRole(memberUser.getId().equals(captain.getId()) ? "Captain" : "Player");
            arenaTeamMemberRepository.save(member);
        }

        ensureStandingExists(arena, arenaTeam);
        auditService.log(arena, captain, "TEAM_REGISTERED", null,
                Map.of("teamId", arenaTeam.getId(), "teamName", resolvedName, "rosterCount", rosterUsers.size()), null);
        broadcastRegistrationChange(arena);
        return auditService.mapTeamDto(arenaTeam, true);
    }

    @Override
    @Transactional
    public ArenaTeamDto joinViaInvite(UUID arenaId, String inviteCode, String userEmail) {
        if (inviteCode == null || inviteCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invite code is required");
        }
        User user = requireVerifiedPlayer(userEmail);
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));

        if (arena.getStatus() != ArenaStatus.REGISTRATION_OPEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arena registration is closed");
        }
        if (arena.getRegCloseAt() != null && LocalDateTime.now().isAfter(arena.getRegCloseAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Registration deadline has passed");
        }
        validatePlayerEligibility(user, arena);

        ArenaTeam targetTeam = arenaTeamRepository.findByInviteCodeAndIsDeletedFalse(inviteCode.trim().toUpperCase())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invalid Arena invite code"));
        if (!targetTeam.getArena().getId().equals(arenaId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invite code belongs to a different Arena");
        }

        long currentCount = arenaTeamMemberRepository.countByArenaTeamId(targetTeam.getId());
        if (currentCount >= arena.getMaxRosterSize()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Team roster is already full");
        }

        ArenaTeamMember member = new ArenaTeamMember();
        member.setArena(arena);
        member.setArenaTeam(targetTeam);
        member.setUser(user);
        member.setMemberRole("Player");
        arenaTeamMemberRepository.save(member);

        auditService.log(arena, user, "PLAYER_JOINED_VIA_INVITE", null, Map.of("teamId", targetTeam.getId()), null);
        broadcastRegistrationChange(arena);
        return auditService.mapTeamDto(targetTeam, true);
    }

    @Override
    @Transactional
    public void withdraw(UUID arenaId, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        Arena arena = arenaRepository.findByIdForUpdate(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getStatus() != ArenaStatus.REGISTRATION_OPEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot withdraw after registration is closed");
        }

        ArenaTeamMember membership = arenaTeamMemberRepository.findByArenaIdAndUserId(arenaId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You are not registered in this Arena"));

        ArenaTeam team = membership.getArenaTeam();
        if (team.getCaptain().getId().equals(user.getId())) {
            // Captain withdrawal: cancel full team registration and refund entry fee
            refundSingleTeam(arena, team, "Withdrew before registration closed");
            List<ArenaTeamMember> members = arenaTeamMemberRepository.findByArenaTeamId(team.getId());
            for (ArenaTeamMember m : members) {
                if (!m.getUser().getId().equals(user.getId())) {
                    safeNotify(m.getUser(), "Arena Registration Withdrawn",
                            "Team '" + team.getTeamName() + "' withdrew from Arena '" + arena.getName() + "'.");
                }
            }
            arenaStandingRepository.findByArenaIdAndArenaTeamId(arenaId, team.getId())
                    .ifPresent(arenaStandingRepository::delete);
            arenaTeamMemberRepository.deleteByArenaTeamId(team.getId());
            team.setIsDeleted(true);
            team.setInviteCode(null);
            arenaTeamRepository.save(team);
            auditService.log(arena, user, "TEAM_WITHDRAWN", Map.of("teamId", team.getId(), "teamName", team.getTeamName()), null, "Withdrew before registration close");
        } else {
            arenaTeamMemberRepository.delete(membership);
            auditService.log(arena, user, "MEMBER_LEFT_TEAM", Map.of("teamId", team.getId()), null, null);
        }
        broadcastRegistrationChange(arena);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArenaTeamDto> getRegistrationsForAdmin(UUID arenaId, String adminEmail) {
        auditService.verifyAdmin(adminEmail);
        return arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId).stream()
                .map(t -> auditService.mapTeamDto(t, true))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ArenaTeamDto> getPublicTeams(UUID arenaId) {
        Arena arena = arenaRepository.findByIdAndIsDeletedFalse(arenaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not found"));
        if (arena.getStatus() == ArenaStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Arena not available");
        }
        return arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arenaId).stream()
                .map(t -> auditService.mapTeamDto(t, false))
                .collect(Collectors.toList());
    }

    // ---- Internal Helpers ----

    private void validateCreateRequest(ArenaCreateRequest req) {
        if (req == null || req.getName() == null || req.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arena name is required");
        }
        if (req.getTeamType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Team Type (SOLO/DUO/SQUAD) is required");
        }
        if (req.getAdvancementType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Advancement Type (POINT_BASED/ELIMINATION) is required");
        }
        BigDecimal p1 = req.getFirstPrize() != null ? req.getFirstPrize() : BigDecimal.ZERO;
        BigDecimal p2 = req.getSecondPrize() != null ? req.getSecondPrize() : BigDecimal.ZERO;
        BigDecimal p3 = req.getThirdPrize() != null ? req.getThirdPrize() : BigDecimal.ZERO;
        BigDecimal pool = req.getPrizePool() != null ? req.getPrizePool() : BigDecimal.ZERO;
        if (p1.compareTo(BigDecimal.ZERO) < 0 || p2.compareTo(BigDecimal.ZERO) < 0
                || p3.compareTo(BigDecimal.ZERO) < 0 || pool.compareTo(BigDecimal.ZERO) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prize amounts cannot be negative");
        }
        BigDecimal sum = p1.add(p2).add(p3);
        if (sum.compareTo(BigDecimal.ZERO) <= 0 && pool.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arena prize amount (1st/2nd/3rd or Prize Pool) is required");
        }
        if (pool.compareTo(BigDecimal.ZERO) > 0 && sum.compareTo(pool) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "1st + 2nd + 3rd prize sum cannot exceed Prize Pool");
        }
    }

    private void applyFields(Arena arena, ArenaCreateRequest req, MultipartFile posterFile) {
        if (req.getName() != null && !req.getName().isBlank()) {
            arena.setName(req.getName().trim());
        }
        if (req.getDescription() != null) {
            arena.setDescription(req.getDescription().trim());
        }
        if (posterFile != null && !posterFile.isEmpty()) {
            try {
                arena.setPosterUrl(fileUploadService.saveArenaPoster(posterFile));
            } catch (IOException e) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to upload Arena poster");
            }
        } else if (req.getPosterUrl() != null) {
            arena.setPosterUrl(req.getPosterUrl().trim().isEmpty() ? null : req.getPosterUrl().trim());
        }

        if (req.getTeamType() != null) arena.setTeamType(req.getTeamType());
        if (req.getMatchMode() != null) arena.setMatchMode(req.getMatchMode());
        if (req.getAdvancementType() != null) arena.setAdvancementType(req.getAdvancementType());
        if (req.getEntryFee() != null) arena.setEntryFee(req.getEntryFee().max(BigDecimal.ZERO));
        if (req.getFirstPrize() != null) arena.setFirstPrize(req.getFirstPrize().max(BigDecimal.ZERO));
        if (req.getSecondPrize() != null) arena.setSecondPrize(req.getSecondPrize().max(BigDecimal.ZERO));
        if (req.getThirdPrize() != null) arena.setThirdPrize(req.getThirdPrize().max(BigDecimal.ZERO));
        BigDecimal rankSum = (arena.getFirstPrize() != null ? arena.getFirstPrize() : BigDecimal.ZERO)
                .add(arena.getSecondPrize() != null ? arena.getSecondPrize() : BigDecimal.ZERO)
                .add(arena.getThirdPrize() != null ? arena.getThirdPrize() : BigDecimal.ZERO);
        if (req.getPrizePool() != null) {
            arena.setPrizePool(req.getPrizePool().max(BigDecimal.ZERO).max(rankSum));
        } else if (rankSum.compareTo(BigDecimal.ZERO) > 0) {
            arena.setPrizePool(arena.getPrizePool() != null ? arena.getPrizePool().max(rankSum) : rankSum);
        }
        if (req.getMinLevel() != null) arena.setMinLevel(Math.max(1, req.getMinLevel()));
        if (req.getMinTeams() != null) arena.setMinTeams(Math.max(2, req.getMinTeams()));
        arena.setMaxTeams(req.getMaxTeams() != null && req.getMaxTeams() > 0 ? req.getMaxTeams() : null);
        if (req.getMatchesPerTeam() != null) arena.setMatchesPerTeam(Math.max(1, req.getMatchesPerTeam()));

        int resolvedLobbySize = req.getLobbySize() != null && req.getLobbySize() >= 2
                ? req.getLobbySize()
                : (arena.getId() == null ? Arena.defaultLobbySizeFor(arena.getTeamType()) : arena.getLobbySize());
        arena.setLobbySize(resolvedLobbySize);

        int resolvedFinalists = req.getFinalistCount() != null && req.getFinalistCount() >= 2
                ? req.getFinalistCount()
                : (arena.getId() == null ? resolvedLobbySize : arena.getFinalistCount());
        arena.setFinalistCount(resolvedFinalists);

        arena.setTotalRounds(req.getTotalRounds() != null && req.getTotalRounds() > 0 ? req.getTotalRounds() : null);
        if (req.getRestGapMinutes() != null) arena.setRestGapMinutes(Math.max(0, req.getRestGapMinutes()));
        if (req.getShuffleStrategy() != null) arena.setShuffleStrategy(req.getShuffleStrategy());

        ArenaScoringConfig scoring = req.getScoringConfig() != null
                ? req.getScoringConfig()
                : auditService.parseScoringConfig(arena.getScoringConfigJson());
        scoring.normalizeForFormat(arena.getMatchMode(), arena.getAdvancementType());
        arena.setScoringConfigJson(auditService.toJson(scoring));

        ArenaEliminationRules rules = req.getEliminationRules() != null
                ? req.getEliminationRules()
                : auditService.parseEliminationRules(arena.getRulesJson());
        arena.setRulesJson(auditService.toJson(rules));

        if (req.getRegOpenAt() != null) arena.setRegOpenAt(req.getRegOpenAt());
        if (req.getRegCloseAt() != null) arena.setRegCloseAt(req.getRegCloseAt());
        if (req.getStartAt() != null) arena.setStartAt(req.getStartAt());
    }

    private User requireVerifiedPlayer(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
        if (user.getGameName() == null || user.getGameName().isBlank()
                || user.getFreeFireUid() == null || user.getFreeFireUid().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Complete your Free Fire Game Name & UID in Profile first");
        }
        String status = user.getGameProfileStatus();
        if (!"VERIFIED".equalsIgnoreCase(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Your Game Profile must be VERIFIED by Admin before entering an Arena");
        }
        return user;
    }

    private void validateOpenForRegistration(Arena arena) {
        if (arena.getStatus() != ArenaStatus.REGISTRATION_OPEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arena registration is not open");
        }
        if (arena.getRegCloseAt() != null && LocalDateTime.now().isAfter(arena.getRegCloseAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arena registration window has closed");
        }
        if (arena.getMaxTeams() != null) {
            long count = arenaTeamRepository.countByArenaIdAndIsDeletedFalse(arena.getId());
            if (count >= arena.getMaxTeams()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Arena is full (maximum " + arena.getMaxTeams() + " teams reached)");
            }
        }
    }

    private void validatePlayerEligibility(User player, Arena arena) {
        if (player.getGameName() == null || player.getGameName().isBlank()
                || player.getFreeFireUid() == null || player.getFreeFireUid().isBlank()
                || !"VERIFIED".equalsIgnoreCase(player.getGameProfileStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Player '" + player.getEmail() + "' must have a VERIFIED Free Fire Game Profile");
        }
        int minLvl = arena.getMinLevel() != null ? arena.getMinLevel() : 1;
        int playerLvl = player.getGameLevel() != null ? player.getGameLevel() : 1;
        if (playerLvl < minLvl) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Player '" + player.getGameName() + "' is Level " + playerLvl + " (minimum Level " + minLvl + " required)");
        }
        if (arenaTeamMemberRepository.existsByArenaIdAndUserId(arena.getId(), player.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Player '" + player.getGameName() + "' is already registered in this Arena");
        }
    }

    private void chargeEntryFee(User payer, Arena arena, ArenaTeam arenaTeam) {
        BigDecimal fee = arena.getEntryFee() != null ? arena.getEntryFee() : BigDecimal.ZERO;
        if (fee.compareTo(BigDecimal.ZERO) <= 0) {
            arenaTeam.setPaymentStatus("FREE");
            arenaTeam.setEntryFeePaid(BigDecimal.ZERO);
            arenaTeamRepository.save(arenaTeam);
            return;
        }
        Wallet wallet = walletRepository.findByUserId(payer.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Wallet not initialized"));
        BigDecimal balance = wallet.getBalance() != null ? wallet.getBalance() : BigDecimal.ZERO;
        if (balance.compareTo(fee) < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Insufficient Wallet balance. Entry fee is ₹" + fee + ", available ₹" + balance);
        }

        wallet.setBalance(balance.subtract(fee));
        Wallet savedWallet = walletRepository.save(wallet);

        String ref = "ARENA_" + arena.getId().toString().substring(0, 8) + "_" + arenaTeam.getId().toString().substring(0, 8);
        Transaction tx = new Transaction();
        tx.setWallet(savedWallet);
        tx.setAmount(fee);
        tx.setTransactionType(TransactionType.TOURNAMENT_FEE);
        tx.setStatus(TransactionStatus.SUCCESS);
        tx.setPaymentReference(ref);
        tx.setDescription("Arena Entry Fee: " + arena.getName() + " (" + arenaTeam.getTeamName() + ")");
        transactionRepository.save(tx);

        arenaTeam.setPaymentStatus("PAID");
        arenaTeam.setEntryFeePaid(fee);
        arenaTeamRepository.save(arenaTeam);

        realtimeEventPublisher.publishUserWalletUpdate(
                payer.getEmail(), savedWallet.getBalance(), "Deducted ₹" + fee + " for Arena " + arena.getName());
        safeNotify(payer, "Arena Registration Confirmed",
                "Registered '" + arenaTeam.getTeamName() + "' for '" + arena.getName() + "' (Entry Fee: ₹" + fee + ").");
    }

    private void refundAllTeams(Arena arena, List<ArenaTeam> teams, String reason) {
        for (ArenaTeam team : teams) {
            refundSingleTeam(arena, team, reason);
        }
    }

    private void refundSingleTeam(Arena arena, ArenaTeam team, String reason) {
        BigDecimal paid = team.getEntryFeePaid() != null ? team.getEntryFeePaid() : BigDecimal.ZERO;
        if (paid.compareTo(BigDecimal.ZERO) <= 0 || team.getCaptain() == null) {
            return;
        }
        String refundRef = "ARENA_REFUND_" + arena.getId().toString().substring(0, 8) + "_" + team.getId().toString().substring(0, 8);
        if (transactionRepository.existsByPaymentReference(refundRef)) {
            return;
        }
        User captain = team.getCaptain();
        Wallet wallet = walletRepository.findByUserId(captain.getId()).orElse(null);
        if (wallet == null) return;

        BigDecimal balance = wallet.getBalance() != null ? wallet.getBalance() : BigDecimal.ZERO;
        wallet.setBalance(balance.add(paid));
        Wallet savedWallet = walletRepository.save(wallet);

        Transaction tx = new Transaction();
        tx.setWallet(savedWallet);
        tx.setAmount(paid);
        tx.setTransactionType(TransactionType.DEPOSIT);
        tx.setStatus(TransactionStatus.SUCCESS);
        tx.setPaymentReference(refundRef);
        tx.setDescription("Arena Refund: " + arena.getName() + " - " + reason);
        transactionRepository.save(tx);

        team.setPaymentStatus("REFUNDED");
        arenaTeamRepository.save(team);

        realtimeEventPublisher.publishUserWalletUpdate(
                captain.getEmail(), savedWallet.getBalance(), "Refund of ₹" + paid + " credited for Arena " + arena.getName());
        safeNotify(captain, "Arena Fee Refunded: ₹" + paid,
                "Your entry fee of ₹" + paid + " for Arena '" + arena.getName() + "' has been refunded (" + reason + ").");
    }

    private void ensureStandingExists(Arena arena, ArenaTeam team) {
        if (arenaStandingRepository.findByArenaIdAndArenaTeamId(arena.getId(), team.getId()).isPresent()) {
            return;
        }
        ArenaStanding standing = new ArenaStanding();
        standing.setArena(arena);
        standing.setArenaTeam(team);
        standing.setTotalPoints(BigDecimal.ZERO);
        standing.setBooyahs(0);
        standing.setKills(0);
        standing.setRoundDiff(0);
        standing.setMatchesPlayed(0);
        arenaStandingRepository.save(standing);
    }

    private String generateUniqueInviteCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder sb = new StringBuilder("AR");
            for (int i = 0; i < 6; i++) {
                sb.append(INVITE_CHARS.charAt(RANDOM.nextInt(INVITE_CHARS.length())));
            }
            String code = sb.toString();
            if (arenaTeamRepository.findByInviteCodeAndIsDeletedFalse(code).isEmpty()) {
                return code;
            }
        }
        return "AR" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    }

    private void safeNotify(User user, String title, String message) {
        try {
            notificationService.createNotification(user, title, message);
        } catch (Exception ignored) {}
    }

    private void broadcastRegistrationChange(Arena arena) {
        ArenaDto publicDto = toDto(arena, null);
        realtimeEventPublisher.publishArenaUpdate(arena.getId(), "ARENA_REGISTRATION_UPDATED", publicDto);
        realtimeEventPublisher.publishAdminUpdate("ARENA_UPDATED", publicDto);
    }

    private Map<String, Object> toSnapshot(Arena a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", a.getName());
        m.put("teamType", a.getTeamType());
        m.put("status", a.getStatus());
        m.put("matchMode", a.getMatchMode());
        m.put("advancementType", a.getAdvancementType());
        m.put("entryFee", a.getEntryFee());
        m.put("prizePool", a.getPrizePool());
        m.put("lobbySize", a.getLobbySize());
        m.put("matchesPerTeam", a.getMatchesPerTeam());
        return m;
    }

    public ArenaDto toDto(Arena arena, String userEmail) {
        List<ArenaTeam> teams = arenaTeamRepository.findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(arena.getId());
        long regCount = teams.size();
        long activeCount = teams.stream()
                .filter(t -> t.getStatus() != ArenaTeamStatus.ELIMINATED)
                .count();
        Integer currentRoundNo = arenaRoundRepository.findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(arena.getId())
                .map(ArenaRound::getRoundNo)
                .orElse(0);

        boolean userReg = false;
        UUID myTeamId = null;
        String myStatus = null;
        Integer myElimRound = null;
        LocalDateTime myMatchScheduledAt = null;
        Integer myMatchRoundNo = null;
        Integer myMatchLobbyNo = null;

        if (userEmail != null && !userEmail.isBlank()) {
            User user = userRepository.findByEmail(userEmail).orElse(null);
            if (user != null) {
                ArenaTeamMember membership = arenaTeamMemberRepository
                        .findByArenaIdAndUserId(arena.getId(), user.getId())
                        .orElse(null);
                if (membership != null && !Boolean.TRUE.equals(membership.getArenaTeam().getIsDeleted())) {
                    userReg = true;
                    myTeamId = membership.getArenaTeam().getId();
                    myStatus = membership.getArenaTeam().getStatus().name();
                    myElimRound = membership.getArenaTeam().getEliminatedInRound();
                    ArenaMatch scheduledMatch = auditService.findLatestScheduledMatchForTeam(myTeamId).orElse(null);
                    if (scheduledMatch != null) {
                        myMatchScheduledAt = scheduledMatch.getScheduledAt();
                        myMatchRoundNo = scheduledMatch.getRound().getRoundNo();
                        myMatchLobbyNo = scheduledMatch.getLobbyNo();
                    }
                }
            }
        }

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
                .currentRoundNo(currentRoundNo)
                .restGapMinutes(arena.getRestGapMinutes())
                .shuffleStrategy(arena.getShuffleStrategy())
                .scoringConfig(auditService.parseScoringConfig(arena.getScoringConfigJson()))
                .eliminationRules(auditService.parseEliminationRules(arena.getRulesJson()))
                .regOpenAt(arena.getRegOpenAt())
                .regCloseAt(arena.getRegCloseAt())
                .myMatchScheduledAt(myMatchScheduledAt)
                .myMatchRoundNo(myMatchRoundNo)
                .myMatchLobbyNo(myMatchLobbyNo)
                .registeredTeamCount(regCount)
                .activeTeamCount(activeCount)
                .createdAt(arena.getCreatedAt())
                .updatedAt(arena.getUpdatedAt())
                .isUserRegistered(userReg)
                .myArenaTeamId(myTeamId)
                .myTeamStatus(myStatus)
                .myEliminatedInRound(myElimRound);
        auditService.applyPrizeAndCompletionFields(arena, teams, builder);
        builder.playoffBracket(playoffService.buildBracketDto(arena, auditService.isAdminOrNull(userEmail)));
        return builder.build();
    }
}
