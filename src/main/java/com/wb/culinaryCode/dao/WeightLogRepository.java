package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.tracking.WeightLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WeightLogRepository extends JpaRepository<WeightLog, UUID> {

    List<WeightLog> findByUserIdAndMeasuredOnBetweenOrderByMeasuredOnAsc(UUID userId, LocalDate from, LocalDate to);

    List<WeightLog> findByUserIdAndMeasuredOnIn(UUID userId, List<LocalDate> days);

    Optional<WeightLog> findFirstByUserIdOrderByMeasuredOnDesc(UUID userId);
}
