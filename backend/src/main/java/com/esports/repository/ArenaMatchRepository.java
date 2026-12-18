package com.esports.repository;

import com.esports.entity.ArenaMatch;
import com.esports.entity.ArenaMatchStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaMatchRepository extends JpaRepository<ArenaMatch, UUID> {

    Optional<ArenaMatch> findByIdAndIsDeletedFalse(UUID id);

    List<ArenaMatch> findByRoundIdAndIsDeletedFalseOrderByLobbyNoAscCreatedAtAsc(UUID roundId);

    List<ArenaMatch> findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(UUID arenaId);

    long countByRoundIdAndIsDeletedFalseAndStatusNot(UUID roundId, ArenaMatchStatus status);
}
