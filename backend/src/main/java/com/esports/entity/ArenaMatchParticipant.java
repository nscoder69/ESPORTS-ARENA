package com.esports.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "arena_match_participants", uniqueConstraints = {
        @UniqueConstraint(name = "uk_match_participant", columnNames = {"match_id", "arena_team_id"})
})
public class ArenaMatchParticipant {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @org.hibernate.annotations.JdbcTypeCode(java.sql.Types.VARCHAR)
    @Column(columnDefinition = "VARCHAR(36)", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_id", nullable = false)
    private ArenaMatch match;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arena_team_id", nullable = false)
    private ArenaTeam arenaTeam;

    @Column(name = "slot_no", nullable = false)
    private Integer slotNo;
}
