package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.tracking.ActivityDay;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ActivityDayRepository extends JpaRepository<ActivityDay, UUID> {

    Optional<ActivityDay> findByUserIdAndDay(UUID userId, LocalDate day);

    List<ActivityDay> findByUserIdAndDayBetweenOrderByDayAsc(UUID userId, LocalDate from, LocalDate to);
}
