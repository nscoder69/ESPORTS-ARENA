package com.esports.repository;

import com.esports.entity.ArenaMatchParticipant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface ArenaMatchParticipantRepository extends JpaRepository<ArenaMatchParticipant, UUID> {

    List<ArenaMatchParticipant> findByMatchIdOrderBySlotNoAsc(UUID matchId);

    List<ArenaMatchParticipant> findByMatchIdInOrderBySlotNoAsc(Collection<UUID> matchIds);

    List<ArenaMatchParticipant> findByArenaTeamId(UUID arenaTeamId);

    boolean existsByMatchIdAndArenaTeamId(UUID matchId, UUID arenaTeamId);

    void deleteByMatchIdIn(Collection<UUID> matchIds);
}
