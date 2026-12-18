package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "arenas")
public class Arena extends BaseEntity {

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "poster_url", columnDefinition = "LONGTEXT")
    private String posterUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "team_type", nullable = false, length = 20)
    private ArenaTeamType teamType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private ArenaStatus status = ArenaStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "match_mode", length = 30)
    private ArenaMatchMode matchMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "advancement_type", nullable = false, length = 30)
    private ArenaAdvancementType advancementType;

    @Column(name = "entry_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal entryFee = BigDecimal.ZERO;

    @Column(name = "prize_pool", nullable = false, precision = 10, scale = 2)
    private BigDecimal prizePool = BigDecimal.ZERO;

    @Column(name = "first_prize", nullable = false, precision = 10, scale = 2)
    private BigDecimal firstPrize = BigDecimal.ZERO;

    @Column(name = "second_prize", nullable = false, precision = 10, scale = 2)
    private BigDecimal secondPrize = BigDecimal.ZERO;

    @Column(name = "third_prize", nullable = false, precision = 10, scale = 2)
    private BigDecimal thirdPrize = BigDecimal.ZERO;

    @Column(name = "winner_team_id", columnDefinition = "VARCHAR(36)")
    private java.util.UUID winnerTeamId;

    @Column(name = "second_place_team_id", columnDefinition = "VARCHAR(36)")
    private java.util.UUID secondPlaceTeamId;

    @Column(name = "third_place_team_id", columnDefinition = "VARCHAR(36)")
    private java.util.UUID thirdPlaceTeamId;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "prizes_distributed", nullable = false)
    private Boolean prizesDistributed = false;

    @Column(name = "min_level", nullable = false)
    private Integer minLevel = 1;

    @Column(name = "min_teams", nullable = false)
    private Integer minTeams = 2;

    @Column(name = "max_teams")
    private Integer maxTeams;

    @Column(name = "matches_per_team")
    private Integer matchesPerTeam;

    @Column(name = "lobby_size", nullable = false)
    private Integer lobbySize = 13;

    @Column(name = "finalist_count", nullable = false)
    private Integer finalistCount = 13;

    @Column(name = "total_rounds")
    private Integer totalRounds;

    @Column(name = "rest_gap_minutes", nullable = false)
    private Integer restGapMinutes = 10;

    @Enumerated(EnumType.STRING)
    @Column(name = "shuffle_strategy", nullable = false, length = 30)
    private ArenaShuffleStrategy shuffleStrategy = ArenaShuffleStrategy.RANDOM;

    @Column(name = "scoring_config_json", columnDefinition = "LONGTEXT")
    private String scoringConfigJson;

    @Column(name = "rules_json", columnDefinition = "LONGTEXT")
    private String rulesJson;

    @Column(name = "reg_open_at")
    private LocalDateTime regOpenAt;

    @Column(name = "reg_close_at")
    private LocalDateTime regCloseAt;

    @Column(name = "start_at")
    private LocalDateTime startAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id")
    private User createdBy;

    public int getMaxRosterSize() {
        if (teamType == ArenaTeamType.SOLO) return 1;
        if (teamType == ArenaTeamType.DUO) return 2;
        return 4;
    }

    public static int defaultLobbySizeFor(ArenaTeamType teamType) {
        if (teamType == ArenaTeamType.SOLO) return 50;
        if (teamType == ArenaTeamType.DUO) return 26;
        return 13;
    }
}
