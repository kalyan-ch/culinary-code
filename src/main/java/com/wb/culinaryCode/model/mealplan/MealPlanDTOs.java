package com.wb.culinaryCode.model.mealplan;

import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.EntryNutrition;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Request and response payloads for {@code MealPlanController}, shaped by the API contract in
 * MEAL_PLAN_PLAN.md. Field names are the JSON names the frontend relies on.
 */
public final class MealPlanDTOs {

    private MealPlanDTOs() {
    }

    /** Range order and the 31-day cap are checked in the service; they span two fields. */
    public record MealPlanRequest(@NotBlank String name, @NotNull LocalDate startDate, @NotNull LocalDate endDate) {
    }

    public record MealPlanSummary(UUID id, String name, LocalDate startDate, LocalDate endDate, int entryCount) {
    }

    public record MealPlanDetail(UUID id, String name, LocalDate startDate, LocalDate endDate,
                                 List<MealPlanEntryDTO> entries) {
    }

    /**
     * {@code recipeId}, {@code recipeTitle} and {@code nutrition} are null when the recipe is no
     * longer visible; nutrition would leak details of a private recipe.
     */
    public record MealPlanEntryDTO(UUID id, LocalDate plannedDate, MealType mealType, int servings, String notes,
                                   UUID recipeId, String recipeTitle, boolean available, EntryNutrition nutrition) {
    }

    /** A null {@code servings} means "use the recipe's servings". */
    public record MealPlanEntryCreateRequest(@NotNull UUID recipeId, @NotNull LocalDate plannedDate,
                                             @NotNull MealType mealType, @Positive Integer servings, String notes) {
    }

    public record MealPlanEntryUpdateRequest(@NotNull LocalDate plannedDate, @NotNull MealType mealType,
                                             @NotNull @Positive Integer servings, String notes) {
    }

    /**
     * Every field is optional. A missing {@code mealTypes} means dinner only (set before
     * validation runs, so {@code @NotEmpty} only rejects an explicit empty array). {@code from}
     * and {@code to} default to the plan's dates and are range-checked in the service.
     * {@code dailyKcalTarget} aims each day at that many kcal per person, ±10%.
     */
    public record MealPlanFillRequest(@NotEmpty List<@NotNull MealType> mealTypes, LocalDate from, LocalDate to,
                                      Boolean includePublished, String tag, String cuisine,
                                      @Positive Integer maxTotalMinutes, @Positive Integer dailyKcalTarget) {

        public static final MealPlanFillRequest DEFAULTS =
                new MealPlanFillRequest(null, null, null, null, null, null, null, null);

        public MealPlanFillRequest {
            if (mealTypes == null) {
                mealTypes = List.of(MealType.dinner);
            }
        }
    }

    public record MealPlanSlot(LocalDate plannedDate, MealType mealType) {
    }

    /** A day whose closest pick still missed the calorie target; {@code kcal} is its total per person. */
    public record OffTargetDay(LocalDate plannedDate, int kcal) {
    }

    /**
     * {@code unfilled} lists the empty slots no recipe was left for, in date then meal-type order.
     * {@code excludedIncomplete} counts recipes left out for lacking nutrition data; it and
     * {@code offTarget} are 0 and empty without a calorie target.
     */
    public record MealPlanFillResult(int added, List<MealPlanSlot> unfilled, int excludedIncomplete,
                                     List<OffTargetDay> offTarget) {
    }
}
