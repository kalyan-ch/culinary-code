package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Which plan's settings apply on a day: the plan covering it (latest start first), else the
 * most recent plan, for things a person carries between plans like their goal.
 */
@Component
@RequiredArgsConstructor
public class ActivePlans {

    private final MealPlanRepository plans;

    /** The latest-starting plan covering {@code day} whose settings pass {@code test}. */
    public Optional<MealPlan> covering(UUID userId, LocalDate day, Predicate<MealPlan> test) {
        return plans.findByUserIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDescCreatedAtDesc(
                        userId, day, day)
                .stream().filter(p -> p.getSettings() != null && test.test(p)).findFirst();
    }

    /** The covering plan passing {@code test}, else the most recent plan that does. */
    public Optional<MealPlan> coveringOrLatest(UUID userId, LocalDate day, Predicate<MealPlan> test) {
        return covering(userId, day, test).or(() -> plans.findByUserIdOrderByStartDateDescCreatedAtDesc(userId)
                .stream().filter(p -> p.getSettings() != null && test.test(p)).findFirst());
    }

    /** The goal for a day: its plan's, else the latest plan's, else maintain. */
    public Goal goal(UUID userId, LocalDate day) {
        return coveringOrLatest(userId, day, p -> p.getSettings().goal() != null)
                .map(p -> p.getSettings().goal()).orElse(Goal.maintain);
    }

    static boolean hasKcalTarget(MealPlan plan) {
        return Objects.nonNull(plan.getSettings().dailyKcalTarget());
    }
}
