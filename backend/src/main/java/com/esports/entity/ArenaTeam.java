package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Getter
@Setter
@Entity
@Table(name = "arena_teams")
public class ArenaTeam extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_id", nullable = false)
    private Arena arena;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private Team sourceTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "captain_id", nullable = false)
    private User captain;

    @Column(name = "team_name", nullable = false, length = 150)
    private String teamName;

    @Column(name = "invite_code", unique = true, length = 16)
    private String inviteCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ArenaTeamStatus status = ArenaTeamStatus.REGISTERED;

    @Column(name = "payment_status", nullable = false, length = 30)
    private String paymentStatus = "FREE";

    @Column(name = "entry_fee_paid", nullable = false, precision = 10, scale = 2)
    private BigDecimal entryFeePaid = BigDecimal.ZERO;

    @Column(name = "eliminated_in_round")
    private Integer eliminatedInRound;

    private Integer seed;

    @Column(name = "unpaired_count", nullable = false)
    private Integer unpairedCount = 0;

    @Column(name = "filler_count", nullable = false)
    private Integer fillerCount = 0;

    @Column(name = "challenge_count", nullable = false)
    private Integer challengeCount = 0;

    @Column(name = "has_been_challenged", nullable = false)
    private Boolean hasBeenChallenged = false;
}
