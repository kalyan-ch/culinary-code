package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.mealplan.MealPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MealPlanRepository extends JpaRepository<MealPlan, UUID> {

    /** Empty when the plan is missing or someone else's — the caller can't tell which. */
    Optional<MealPlan> findByIdAndUserId(UUID id, UUID userId);

    List<MealPlan> findByUserIdOrderByStartDateDescCreatedAtDesc(UUID userId);
}
