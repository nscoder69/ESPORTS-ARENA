package com.esports.repository;

import com.esports.entity.ArenaMatchResult;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaMatchResultRepository extends JpaRepository<ArenaMatchResult, UUID> {

    List<ArenaMatchResult> findByMatchIdAndIsDeletedFalse(UUID matchId);

    Optional<ArenaMatchResult> findByMatchIdAndArenaTeamIdAndIsDeletedFalse(UUID matchId, UUID arenaTeamId);

    List<ArenaMatchResult> findByMatchIdInAndIsDeletedFalse(Collection<UUID> matchIds);

    List<ArenaMatchResult> findByArenaTeamIdInAndIsDeletedFalse(Collection<UUID> arenaTeamIds);

    void deleteByMatchIdIn(Collection<UUID> matchIds);
}
