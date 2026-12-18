package com.esports.repository;

import com.esports.entity.ArenaStanding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaStandingRepository extends JpaRepository<ArenaStanding, UUID> {

    @Query("SELECT s FROM ArenaStanding s WHERE s.arena.id = :arenaId ORDER BY s.totalPoints DESC, s.booyahs DESC, s.kills DESC, COALESCE(s.bestLastPlacement, 9999) ASC, s.roundDiff DESC")
    List<ArenaStanding> findOrderedByArenaId(@Param("arenaId") UUID arenaId);

    Optional<ArenaStanding> findByArenaIdAndArenaTeamId(UUID arenaId, UUID arenaTeamId);

    void deleteByArenaId(UUID arenaId);
}
