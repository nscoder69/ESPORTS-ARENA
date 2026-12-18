package com.esports.repository;

import com.esports.entity.ArenaRound;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaRoundRepository extends JpaRepository<ArenaRound, UUID> {

    List<ArenaRound> findByArenaIdAndIsDeletedFalseOrderByRoundNoAsc(UUID arenaId);

    Optional<ArenaRound> findTopByArenaIdAndIsDeletedFalseOrderByRoundNoDesc(UUID arenaId);

    Optional<ArenaRound> findByArenaIdAndRoundNoAndIsDeletedFalse(UUID arenaId, Integer roundNo);

    Optional<ArenaRound> findByIdAndIsDeletedFalse(UUID id);

    long countByArenaIdAndIsDeletedFalse(UUID arenaId);
}
