package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.PlanSettings;
import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.ProfileDTOs.DailyTargets;
import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.DailySummary;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.Eaten;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The day's calorie budget, computed here so every client shows the same numbers:
 * remaining = target + earnBackFactor × active kcal − eaten kcal. The target is the calories of the
 * meal plan covering the day when it sets them, else the profile's formula (which should say
 * activity = sedentary so workouts aren't counted twice).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DailySummaryService {

    private final NutritionProfileRepository profileRepository;
    private final FoodLogRepository foodLogRepository;
    private final ActivityDayRepository activityRepository;
    private final MealPlanRepository mealPlanRepository;

    /**
     * The target is the meal plan's for that day when one sets calories, else the profile's.
     * 409 when there's neither, since there's nothing to count against.
     */
    public DailySummary summary(LocalDate date, UUID userId) {
        var profile = profileRepository.findById(userId);
        var plan = mealPlanRepository
                .findByUserIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDescCreatedAtDesc(
                        userId, date, date)
                .stream()
                .filter(p -> p.getSettings() != null && p.getSettings().dailyKcalTarget() != null)
                .findFirst();
        if (plan.isEmpty() && profile.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Set up your nutrition profile, or give today's meal plan a calorie target");
        }
        var formula = profile.map(TargetCalculator::forProfile);
        var targets = plan.map(p -> fromPlan(p.getSettings(), formula.orElse(null))).orElseGet(formula::orElseThrow);
        var lowTarget = plan.isPresent()
                ? targets.kcal() < profile.map(TargetCalculator::floor).orElse(1200)
                : TargetCalculator.lowTarget(profile.orElseThrow());

        var eaten = eaten(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(userId, date));
        var activity = activityRepository.findByUserIdAndDay(userId, date);
        var steps = activity.map(a -> a.getSteps()).orElse(0);
        var activeKcal = activity.map(a -> a.getActiveKcal()).orElse(0);
        var factor = profile.map(NutritionProfile::getEarnBackFactor).orElse(NutritionProfile.DEFAULT_EARN_BACK);
        var earnedBack = factor.multiply(BigDecimal.valueOf(activeKcal)).setScale(0, RoundingMode.HALF_UP).intValue();
        return new DailySummary(date, targets, eaten, steps, activeKcal, factor, earnedBack,
                targets.kcal() + earnedBack - eaten.kcal(), lowTarget, plan.isPresent() ? "plan" : "profile",
                plan.map(MealPlan::getName).orElse(null));
    }

    /**
     * The plan's calories, and its macros where set. A macro it leaves out comes from the
     * formula scaled to the plan's calories (keeping the formula's ratio), or 0 with no profile.
     */
    static DailyTargets fromPlan(PlanSettings s, DailyTargets formula) {
        int kcal = s.dailyKcalTarget();
        BiFunction<Integer, Integer, Integer> pick = (set, fromFormula) ->
                set != null ? set : formula == null || formula.kcal() == 0 ? 0
                        : (int) Math.round(fromFormula * (double) kcal / formula.kcal());
        return new DailyTargets(kcal,
                pick.apply(s.dailyProteinG(), formula == null ? 0 : formula.proteinG()),
                pick.apply(s.dailyCarbsG(), formula == null ? 0 : formula.carbsG()),
                pick.apply(s.dailyFibreG(), formula == null ? 0 : formula.fibreG()),
                pick.apply(s.dailyFatG(), formula == null ? 0 : formula.fatG()));
    }

    static Eaten eaten(List<FoodLogEntry> entries) {
        return new Eaten(sum(entries, FoodLogEntry::getKcal).setScale(0, RoundingMode.HALF_UP).intValue(),
                sum(entries, FoodLogEntry::getProteinG), sum(entries, FoodLogEntry::getCarbsG),
                sum(entries, FoodLogEntry::getFatG), sum(entries, FoodLogEntry::getFibreG),
                entries.stream().allMatch(FoodLogEntry::isComplete));
    }

    /** Quick items carry kcal only, so their missing macros count as zero. */
    private static BigDecimal sum(List<FoodLogEntry> entries, Function<FoodLogEntry, BigDecimal> field) {
        return entries.stream().map(field).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
