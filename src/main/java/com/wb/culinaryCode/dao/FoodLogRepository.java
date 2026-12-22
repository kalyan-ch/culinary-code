package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FoodLogRepository extends JpaRepository<FoodLogEntry, UUID> {

    List<FoodLogEntry> findByUserIdAndEatenOnOrderByCreatedAtAsc(UUID userId, LocalDate eatenOn);

    List<FoodLogEntry> findByUserIdAndEatenOnBetween(UUID userId, LocalDate from, LocalDate to);

    Optional<FoodLogEntry> findFirstByUserIdAndPlanEntryId(UUID userId, UUID planEntryId);

    /** Empty when the entry is missing or someone else's. */
    Optional<FoodLogEntry> findByIdAndUserId(UUID id, UUID userId);
}
