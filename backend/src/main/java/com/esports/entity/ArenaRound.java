package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "arena_rounds", uniqueConstraints = {
        @UniqueConstraint(name = "uk_arena_round_no", columnNames = {"arena_id", "round_no"})
})
public class ArenaRound extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_id", nullable = false)
    private Arena arena;

    @Column(name = "round_no", nullable = false)
    private Integer roundNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ArenaRoundStatus status = ArenaRoundStatus.IN_PROGRESS;

    @Column(name = "rules_snapshot_json", columnDefinition = "LONGTEXT")
    private String rulesSnapshotJson;

    @Column(name = "scoring_snapshot_json", columnDefinition = "LONGTEXT")
    private String scoringSnapshotJson;

    @Column(name = "shuffle_seed", nullable = false)
    private Long shuffleSeed;

    @Column(name = "met_before_snapshot", columnDefinition = "LONGTEXT")
    private String metBeforeSnapshot;

    @Column(name = "proposed_advancement_json", columnDefinition = "LONGTEXT")
    private String proposedAdvancementJson;

    @Column(name = "final_lobby", nullable = false)
    private Boolean finalLobby = false;
}
