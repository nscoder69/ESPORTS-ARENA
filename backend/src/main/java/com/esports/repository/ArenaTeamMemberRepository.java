package com.esports.repository;

import com.esports.entity.ArenaTeamMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaTeamMemberRepository extends JpaRepository<ArenaTeamMember, UUID> {

    Optional<ArenaTeamMember> findByArenaIdAndUserId(UUID arenaId, UUID userId);

    List<ArenaTeamMember> findByArenaTeamId(UUID arenaTeamId);

    List<ArenaTeamMember> findByArenaId(UUID arenaId);

    long countByArenaTeamId(UUID arenaTeamId);

    boolean existsByArenaIdAndUserId(UUID arenaId, UUID userId);

    void deleteByArenaTeamId(UUID arenaTeamId);
}
