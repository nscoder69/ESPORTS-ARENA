package com.esports.controller;

import com.esports.dto.arena.*;
import com.esports.service.ArenaAuditService;
import com.esports.service.ArenaService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/arenas")
@RequiredArgsConstructor
public class ArenaController {

    private final ArenaService arenaService;
    private final ArenaAuditService auditService;

    @PostMapping
    public ResponseEntity<ArenaDto> createArena(
            @RequestBody ArenaCreateRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.createArena(request, null, authentication.getName()));
    }

    @PostMapping(value = "/{id}/poster", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ArenaDto> uploadPoster(
            @PathVariable UUID id,
            @RequestParam("poster") MultipartFile poster,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.uploadPoster(id, poster, authentication.getName()));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ArenaDto> updateArena(
            @PathVariable UUID id,
            @RequestBody ArenaCreateRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.updateArena(id, request, null, authentication.getName()));
    }

    @GetMapping
    public ResponseEntity<List<ArenaDto>> listPublicArenas(Authentication authentication) {
        String email = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(arenaService.listPublicArenas(email));
    }

    @GetMapping("/admin/all")
    public ResponseEntity<List<ArenaDto>> listAdminArenas(Authentication authentication) {
        return ResponseEntity.ok(arenaService.listAdminArenas(authentication.getName()));
    }

    @GetMapping("/public/{id}")
    public ResponseEntity<ArenaDto> getArenaPublic(
            @PathVariable UUID id,
            Authentication authentication) {
        String email = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(arenaService.getArenaById(id, email));
    }

    @GetMapping("/public/{id}/teams")
    public ResponseEntity<List<ArenaTeamDto>> getPublicTeams(@PathVariable UUID id) {
        return ResponseEntity.ok(arenaService.getPublicTeams(id));
    }

    @PostMapping("/{id}/open-registration")
    public ResponseEntity<ArenaDto> openRegistration(
            @PathVariable UUID id,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.openRegistration(id, authentication.getName()));
    }

    @PostMapping("/{id}/close-registration")
    public ResponseEntity<ArenaDto> closeRegistration(
            @PathVariable UUID id,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.closeRegistration(id, authentication.getName()));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ArenaDto> cancelArena(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        String reason = body != null ? body.get("reason") : null;
        return ResponseEntity.ok(arenaService.cancelArena(id, reason, authentication.getName()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteArena(
            @PathVariable UUID id,
            Authentication authentication) {
        arenaService.deleteArena(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/register-solo")
    public ResponseEntity<ArenaTeamDto> registerSolo(
            @PathVariable UUID id,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.registerSolo(id, authentication.getName()));
    }

    @PostMapping("/{id}/register")
    public ResponseEntity<ArenaTeamDto> registerTeam(
            @PathVariable UUID id,
            @RequestBody ArenaRegistrationRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.registerTeam(id, request, authentication.getName()));
    }

    @PostMapping("/{id}/join-via-invite")
    public ResponseEntity<ArenaTeamDto> joinViaInvite(
            @PathVariable UUID id,
            @RequestBody(required = false) Map<String, String> body,
            @RequestParam(value = "inviteCode", required = false) String paramInviteCode,
            Authentication authentication) {
        String code = paramInviteCode != null ? paramInviteCode : (body != null ? body.get("inviteCode") : null);
        return ResponseEntity.ok(arenaService.joinViaInvite(id, code, authentication.getName()));
    }

    @PostMapping("/{id}/withdraw")
    public ResponseEntity<Map<String, String>> withdraw(
            @PathVariable UUID id,
            Authentication authentication) {
        arenaService.withdraw(id, authentication.getName());
        return ResponseEntity.ok(Map.of("message", "Withdrawn successfully"));
    }

    @GetMapping("/{id}/registrations")
    public ResponseEntity<List<ArenaTeamDto>> getRegistrationsForAdmin(
            @PathVariable UUID id,
            Authentication authentication) {
        return ResponseEntity.ok(arenaService.getRegistrationsForAdmin(id, authentication.getName()));
    }

    @GetMapping("/{id}/audit")
    public ResponseEntity<List<ArenaAuditLogDto>> getAuditLogs(
            @PathVariable UUID id,
            Authentication authentication) {
        return ResponseEntity.ok(auditService.getAuditLogs(id, authentication.getName()));
    }
}
