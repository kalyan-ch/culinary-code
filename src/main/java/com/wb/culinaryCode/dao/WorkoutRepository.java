package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.tracking.Workout;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WorkoutRepository extends JpaRepository<Workout, UUID> {

    List<Workout> findByUserIdAndExternalIdIn(UUID userId, Collection<String> externalIds);

    /** Sessions starting in [from, to). */
    List<Workout> findByUserIdAndStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtAsc(
            UUID userId, Instant from, Instant to);
}
