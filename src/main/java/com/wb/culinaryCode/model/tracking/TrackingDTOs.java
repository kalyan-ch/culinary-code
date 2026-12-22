package com.wb.culinaryCode.model.tracking;

import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.ProfileDTOs.DailyTargets;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Payloads for the food log, the phone's health uploads and the daily summary. */
public final class TrackingDTOs {

    /** Most rows one upload may carry: 90 days of backfill with room to spare. */
    public static final int MAX_BATCH = 500;

    private TrackingDTOs() {
    }

    /** A recipe ({@code recipeId}, nutrition computed) or a quick item by hand ({@code name} + {@code kcal}). */
    public record FoodLogRequest(@NotNull LocalDate eatenOn, @NotNull MealType mealType, UUID recipeId,
                                 @DecimalMin("0.25") @DecimalMax("20") BigDecimal servings,
                                 @Size(max = 200) String name, @Min(0) @Max(10000) Integer kcal) {
    }

    /** Optional body for "mark eaten": defaults are the entry's planned date and servings. */
    public record EatenRequest(LocalDate eatenOn, @DecimalMin("0.25") @DecimalMax("20") BigDecimal servings) {
        public static final EatenRequest DEFAULTS = new EatenRequest(null, null);
    }

    public record FoodLogEntryDTO(UUID id, LocalDate eatenOn, MealType mealType, UUID recipeId, UUID planEntryId,
                                  BigDecimal servings, String name, BigDecimal kcal, BigDecimal proteinG,
                                  BigDecimal carbsG, BigDecimal fatG, BigDecimal fibreG, boolean complete) {
    }

    public record WeightRequest(@NotNull LocalDate measuredOn,
                                @NotNull @DecimalMin("30") @DecimalMax("300") BigDecimal weightKg,
                                @NotBlank @Size(max = 40) String source) {
    }

    public record WeightBatch(@NotNull @Size(max = MAX_BATCH) List<@Valid @NotNull WeightRequest> weights) {
    }

    public record WeightDTO(LocalDate measuredOn, BigDecimal weightKg, String source) {
    }

    public record ActivityRequest(@NotNull @Min(0) Integer steps, @NotNull @Min(0) Integer activeKcal,
                                  @Min(0) Integer totalKcal, @NotBlank @Size(max = 40) String source) {
    }

    public record ActivityDTO(LocalDate day, int steps, int activeKcal, Integer totalKcal, String source,
                              Instant syncedAt) {
    }

    public record WorkoutRequest(@NotBlank @Size(max = 200) String externalId, @NotNull Instant startedAt,
                                 @NotNull Instant endedAt, @NotBlank @Size(max = 60) String type,
                                 @NotNull @Min(0) Integer durationMin, @Min(0) Integer kcal,
                                 @Min(0) Integer distanceM, @Positive Integer avgHeartRate,
                                 @NotBlank @Size(max = 40) String source) {
    }

    public record WorkoutBatch(@NotNull @Size(max = MAX_BATCH) List<@Valid @NotNull WorkoutRequest> workouts) {
    }

    public record WorkoutDTO(UUID id, String externalId, Instant startedAt, Instant endedAt, String type,
                             int durationMin, Integer kcal, Integer distanceM, Integer avgHeartRate, String source) {
    }

    /** Totals of the day's food log. {@code complete} is false if any entry's nutrition was partial. */
    public record Eaten(int kcal, BigDecimal proteinG, BigDecimal carbsG, BigDecimal fatG, BigDecimal fibreG,
                        boolean complete) {
    }

    /**
     * remaining = targets.kcal + earnedBack − eaten.kcal, where earnedBack = earnBackFactor × activeKcal.
     * {@code lowTarget} is true when the target is held at, or set below, the safe floor.
     * {@code targetSource} is "plan" when a meal plan covering the day sets the calories (then
     * {@code planName} names it), else "profile" for the formula's targets.
     */
    public record DailySummary(LocalDate date, DailyTargets targets, Eaten eaten, int steps, int activeKcal,
                               BigDecimal earnBackFactor, int earnedBackKcal, int remainingKcal,
                               boolean lowTarget, String targetSource, String planName) {
    }

    /**
     * One way of reaching the goal weight: a daily deficit (negative for a surplus), the days it
     * takes at that rate, and the date. {@code days} and {@code reachBy} are null when the rate
     * moves away from the goal or there's no goal weight. {@code basedOnDays}: logged days used.
     */
    public record Estimate(int dailyDeficitKcal, Integer days, LocalDate reachBy, int basedOnDays) {
    }

    /**
     * Where the user is against their plan's goal weight. {@code planned}: at the day's target
     * against maintenance. {@code recent}: at the average actually logged lately; null with fewer
     * than {@link #MIN_RECENT_DAYS} logged days.
     */
    public record Progress(BigDecimal currentWeightKg, LocalDate weighedOn, BigDecimal goalWeightKg,
                           NutritionProfile.Goal goal, String planName, int maintenanceKcal, int targetKcal,
                           Estimate planned, Estimate recent) {
    }

    public static final int MIN_RECENT_DAYS = 3;
}
