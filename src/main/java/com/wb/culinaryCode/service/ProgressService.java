package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.dao.WeightLogRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.tracking.ActivityDay;
import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import com.wb.culinaryCode.model.tracking.TrackingDTOs;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.Estimate;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.Progress;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * How long until the plan's goal weight, two ways: at the planned deficit (maintenance − the day's
 * target) and at the deficit actually logged over the last {@link #RECENT_DAYS} days, where a
 * day's burn is resting × 1.2 plus that day's active calories, as the budget counts it.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProgressService {

    static final int RECENT_DAYS = 14;
    /** Energy in a kilogram of body weight, the usual rule of thumb. */
    static final int KCAL_PER_KG = 7700;

    private final NutritionProfileRepository profileRepository;
    private final WeightLogRepository weightRepository;
    private final FoodLogRepository foodLogRepository;
    private final ActivityDayRepository activityRepository;
    private final ActivePlans activePlans;
    private final DailySummaryService dailySummaryService;

    /** 409 without a profile: maintenance needs the person's stats. */
    public Progress progress(LocalDate date, UUID userId) {
        var profile = profileRepository.findById(userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Set up your profile to see progress"));
        var plan = activePlans.coveringOrLatest(userId, date, p -> p.getSettings().goalWeightKg() != null);
        var goalWeight = plan.map(p -> p.getSettings().goalWeightKg()).orElse(null);
        var latest = weightRepository.findFirstByUserIdOrderByMeasuredOnDesc(userId);
        var current = latest.map(w -> w.getWeightKg()).orElse(profile.getWeightKg());

        var maintenance = (int) Math.round(TargetCalculator.maintenance(profile));
        var target = dailySummaryService.summary(date, userId).targets().kcal();
        var planned = estimate(maintenance - target, current, goalWeight, date, 0);

        // Days with something logged; a day with no food log says nothing about the deficit.
        var from = date.minusDays(RECENT_DAYS);
        var to = date.minusDays(1);
        var eaten = foodLogRepository.findByUserIdAndEatenOnBetween(userId, from, to).stream()
                .collect(Collectors.groupingBy(FoodLogEntry::getEatenOn,
                        Collectors.reducing(BigDecimal.ZERO, FoodLogEntry::getKcal, BigDecimal::add)));
        var active = activityRepository.findByUserIdAndDayBetweenOrderByDayAsc(userId, from, to).stream()
                .collect(Collectors.toMap(ActivityDay::getDay, ActivityDay::getActiveKcal));
        var resting = TargetCalculator.bmr(profile) * 1.2;
        var recent = eaten.size() < TrackingDTOs.MIN_RECENT_DAYS ? null : estimate(
                (int) Math.round(eaten.entrySet().stream()
                        .mapToDouble(e -> resting + active.getOrDefault(e.getKey(), 0) - e.getValue().doubleValue())
                        .average().orElse(0)),
                current, goalWeight, date, eaten.size());

        return new Progress(current, latest.map(w -> w.getMeasuredOn()).orElse(null), goalWeight,
                activePlans.goal(userId, date), plan.map(MealPlan::getName).orElse(null), maintenance, target,
                planned, recent);
    }

    /** Days to the goal at this daily deficit; null when there's no goal or the rate moves away from it. */
    static Estimate estimate(int dailyDeficit, BigDecimal current, BigDecimal goal, LocalDate from, int basedOnDays) {
        if (goal == null) {
            return new Estimate(dailyDeficit, null, null, basedOnDays);
        }
        // Positive: weight to lose. A deficit loses weight, so the signs must match.
        var toLose = current.subtract(goal).doubleValue();
        if (Math.abs(toLose) < 0.05) {
            return new Estimate(dailyDeficit, 0, from, basedOnDays);
        }
        if (dailyDeficit == 0 || Math.signum(toLose) != Math.signum(dailyDeficit)) {
            return new Estimate(dailyDeficit, null, null, basedOnDays);
        }
        var days = (int) Math.ceil(toLose * KCAL_PER_KG / dailyDeficit);
        return new Estimate(dailyDeficit, days, from.plusDays(days), basedOnDays);
    }
}
