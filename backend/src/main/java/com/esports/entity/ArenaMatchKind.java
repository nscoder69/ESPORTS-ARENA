package com.esports.entity;

public enum ArenaMatchKind {
    REGULAR,
    FILLER,
    CHALLENGE,
    TIE_BREAKER,
    QUALIFIER_1,
    ELIMINATOR,
    WAITING_PLAYOFF,
    SEMI_FINAL,
    GRAND_FINAL;

    public boolean isLeagueMatch() {
        return this == REGULAR || this == FILLER || this == CHALLENGE;
    }

    public boolean isPlayoffBracketMatch() {
        return this == QUALIFIER_1 || this == ELIMINATOR || this == WAITING_PLAYOFF
                || this == SEMI_FINAL || this == GRAND_FINAL;
    }
}
