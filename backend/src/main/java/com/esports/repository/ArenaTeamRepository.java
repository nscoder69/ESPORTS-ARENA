package com.esports.repository;

import com.esports.entity.ArenaTeam;
import com.esports.entity.ArenaTeamStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaTeamRepository extends JpaRepository<ArenaTeam, UUID> {

    List<ArenaTeam> findByArenaIdAndIsDeletedFalseOrderByCreatedAtAsc(UUID arenaId);

    List<ArenaTeam> findByArenaIdAndStatusAndIsDeletedFalseOrderByCreatedAtAsc(UUID arenaId, ArenaTeamStatus status);

    List<ArenaTeam> findByArenaIdAndStatusInAndIsDeletedFalseOrderByCreatedAtAsc(UUID arenaId, Collection<ArenaTeamStatus> statuses);

    Optional<ArenaTeam> findByIdAndArenaIdAndIsDeletedFalse(UUID id, UUID arenaId);

    Optional<ArenaTeam> findByInviteCodeAndIsDeletedFalse(String inviteCode);

    long countByArenaIdAndIsDeletedFalse(UUID arenaId);

    boolean existsByArenaIdAndSourceTeamIdAndIsDeletedFalse(UUID arenaId, UUID sourceTeamId);
}
