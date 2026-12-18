package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "arena_matches")
public class ArenaMatch extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_id", nullable = false)
    private Arena arena;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "round_id", nullable = false)
    private ArenaRound round;

    @Column(name = "lobby_no", nullable = false)
    private Integer lobbyNo = 1;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_kind", nullable = false, length = 30)
    private ArenaMatchKind matchKind = ArenaMatchKind.REGULAR;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_a_id")
    private ArenaTeam teamA;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_b_id")
    private ArenaTeam teamB;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "counts_for_team_id")
    private ArenaTeam countsForTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "winner_id")
    private ArenaTeam winner;

    @Column(name = "room_id", length = 100)
    private String roomId;

    @Column(name = "room_password", length = 100)
    private String roomPassword;

    @Column(name = "scheduled_at")
    private LocalDateTime scheduledAt;

    @Column(name = "is_schedule_published", nullable = false)
    private Boolean isSchedulePublished = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ArenaMatchStatus status = ArenaMatchStatus.SCHEDULED;

    @Column(name = "dispute_reason", columnDefinition = "TEXT")
    private String disputeReason;

    @Column(name = "forfeit_team_id", columnDefinition = "VARCHAR(36)")
    @org.hibernate.annotations.JdbcTypeCode(java.sql.Types.VARCHAR)
    private java.util.UUID forfeitTeamId;
}
