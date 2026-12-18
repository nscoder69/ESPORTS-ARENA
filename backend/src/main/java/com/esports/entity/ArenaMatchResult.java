package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "arena_match_results", uniqueConstraints = {
        @UniqueConstraint(name = "uk_match_team_result", columnNames = {"match_id", "arena_team_id"})
})
public class ArenaMatchResult extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_id", nullable = false)
    private ArenaMatch match;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_team_id", nullable = false)
    private ArenaTeam arenaTeam;

    private Integer placement;

    @Column(nullable = false)
    private Integer kills = 0;

    @Column(name = "rounds_won", nullable = false)
    private Integer roundsWon = 0;

    @Column(name = "decider_winner", nullable = false)
    private Boolean deciderWinner = false;

    @Column(name = "is_booyah", nullable = false)
    private Boolean isBooyah = false;

    @Column(name = "is_forfeit", nullable = false)
    private Boolean isForfeit = false;

    @Column(name = "bonus_points", nullable = false, precision = 10, scale = 2)
    private BigDecimal bonusPoints = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal points = BigDecimal.ZERO;

    @Column(name = "counts_for_standings", nullable = false)
    private Boolean countsForStandings = true;

    @Column(name = "screenshot_url", columnDefinition = "LONGTEXT")
    private String screenshotUrl;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "verified_by_id")
    private User verifiedBy;

    @Column(name = "verified_at")
    private LocalDateTime verifiedAt;

    @Column(name = "edit_reason", columnDefinition = "TEXT")
    private String editReason;
}
