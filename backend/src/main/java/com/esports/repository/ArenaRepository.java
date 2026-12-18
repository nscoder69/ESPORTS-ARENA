package com.esports.repository;

import com.esports.entity.Arena;
import com.esports.entity.ArenaStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ArenaRepository extends JpaRepository<Arena, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Arena a WHERE a.id = :id AND a.isDeleted = false")
    Optional<Arena> findByIdForUpdate(@Param("id") UUID id);

    Optional<Arena> findByIdAndIsDeletedFalse(UUID id);

    List<Arena> findByIsDeletedFalseOrderByCreatedAtDesc();

    List<Arena> findByStatusNotInAndIsDeletedFalseOrderByCreatedAtDesc(Collection<ArenaStatus> excludedStatuses);
}
