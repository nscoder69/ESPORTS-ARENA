package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "arena_standings", uniqueConstraints = {
        @UniqueConstraint(name = "uk_arena_standing_team", columnNames = {"arena_id", "arena_team_id"})
})
public class ArenaStanding {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @org.hibernate.annotations.JdbcTypeCode(java.sql.Types.VARCHAR)
    @Column(columnDefinition = "VARCHAR(36)", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_id", nullable = false)
    private Arena arena;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_team_id", nullable = false)
    private ArenaTeam arenaTeam;

    @Column(name = "total_points", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPoints = BigDecimal.ZERO;

    @Column(nullable = false)
    private Integer booyahs = 0;

    @Column(nullable = false)
    private Integer kills = 0;

    @Column(name = "round_diff", nullable = false)
    private Integer roundDiff = 0;

    @Column(name = "matches_played", nullable = false)
    private Integer matchesPlayed = 0;

    @Column(name = "best_last_placement")
    private Integer bestLastPlacement;

    @Column(name = "team_rank")
    private Integer teamRank;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
