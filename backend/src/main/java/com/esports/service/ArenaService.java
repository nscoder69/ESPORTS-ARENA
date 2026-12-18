package com.esports.service;

import com.esports.dto.arena.ArenaCreateRequest;
import com.esports.dto.arena.ArenaDto;
import com.esports.dto.arena.ArenaRegistrationRequest;
import com.esports.dto.arena.ArenaTeamDto;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

public interface ArenaService {
    ArenaDto createArena(ArenaCreateRequest request, MultipartFile posterFile, String adminEmail);
    ArenaDto updateArena(UUID arenaId, ArenaCreateRequest request, MultipartFile posterFile, String adminEmail);
    ArenaDto uploadPoster(UUID arenaId, MultipartFile posterFile, String adminEmail);
    ArenaDto openRegistration(UUID arenaId, String adminEmail);
    ArenaDto closeRegistration(UUID arenaId, String adminEmail);
    ArenaDto cancelArena(UUID arenaId, String reason, String adminEmail);
    void deleteArena(UUID arenaId, String adminEmail);

    List<ArenaDto> listPublicArenas(String userEmail);
    List<ArenaDto> listAdminArenas(String adminEmail);
    ArenaDto getArenaById(UUID arenaId, String userEmail);

    ArenaTeamDto registerSolo(UUID arenaId, String userEmail);
    ArenaTeamDto registerTeam(UUID arenaId, ArenaRegistrationRequest request, String captainEmail);
    ArenaTeamDto joinViaInvite(UUID arenaId, String inviteCode, String userEmail);
    void withdraw(UUID arenaId, String userEmail);
    List<ArenaTeamDto> getRegistrationsForAdmin(UUID arenaId, String adminEmail);
    List<ArenaTeamDto> getPublicTeams(UUID arenaId);
}
