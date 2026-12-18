package com.esports.dto.arena;

import lombok.Data;

import java.util.UUID;

@Data
public class ArenaRegistrationRequest {
    /** Existing permanent team ID (for DUO / SQUAD). Optional if teamName is supplied. */
    private UUID teamId;
    /** Optional custom team name when registering an ad-hoc Duo/Squad to share invite code. */
    private String teamName;
    /** Invite code when joining an existing ArenaTeam. */
    private String inviteCode;
}
