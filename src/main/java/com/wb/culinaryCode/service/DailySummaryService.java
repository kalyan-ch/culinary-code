package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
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
import java.util.function.Function;

/**
 * The day's calorie budget, computed here so every client shows the same numbers:
 * remaining = target + earnBackFactor × active kcal − eaten kcal. The target comes from the
 * profile, which should say activity = sedentary so workouts aren't counted twice.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DailySummaryService {

    private final NutritionProfileRepository profileRepository;
    private final FoodLogRepository foodLogRepository;
    private final ActivityDayRepository activityRepository;

    /** 409 until the user has a nutrition profile, since there's no target without one. */
    public DailySummary summary(LocalDate date, UUID userId) {
        var profile = profileRepository.findById(userId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Set up your nutrition profile first"));
        var targets = TargetCalculator.forProfile(profile);
        var eaten = eaten(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(userId, date));
        var activity = activityRepository.findByUserIdAndDay(userId, date);
        var steps = activity.map(a -> a.getSteps()).orElse(0);
        var activeKcal = activity.map(a -> a.getActiveKcal()).orElse(0);
        var factor = profile.getEarnBackFactor();
        var earnedBack = factor.multiply(BigDecimal.valueOf(activeKcal)).setScale(0, RoundingMode.HALF_UP).intValue();
        return new DailySummary(date, targets, eaten, steps, activeKcal, factor, earnedBack,
                targets.kcal() + earnedBack - eaten.kcal(), TargetCalculator.lowTarget(profile));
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
