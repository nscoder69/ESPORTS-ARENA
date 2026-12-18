package com.esports.repository;

import com.esports.entity.ArenaAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface ArenaAuditLogRepository extends JpaRepository<ArenaAuditLog, UUID> {

    List<ArenaAuditLog> findByArenaIdOrderByCreatedAtDesc(UUID arenaId);
}
