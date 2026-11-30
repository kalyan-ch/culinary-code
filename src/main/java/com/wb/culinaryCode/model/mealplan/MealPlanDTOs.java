package com.wb.culinaryCode.model.mealplan;

import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemDTO;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.EntryNutrition;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.Nutrients;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
     * The {@code daily*} targets are per person (kcal, or grams); each day aims at all the ones
     * given at once, and misses by more than 10% are reported.
     */
    public record MealPlanFillRequest(@NotEmpty List<@NotNull MealType> mealTypes, LocalDate from, LocalDate to,
                                      Boolean includePublished, String tag, String cuisine,
                                      @Positive Integer maxTotalMinutes, @Positive Integer dailyKcalTarget,
                                      @Positive Integer dailyProteinG, @Positive Integer dailyCarbsG,
                                      @Positive Integer dailyFibreG, @Positive Integer dailyFatG) {

        public static final MealPlanFillRequest DEFAULTS =
                new MealPlanFillRequest(null, null, null, null, null, null, null, null, null, null, null, null);

        public MealPlanFillRequest {
            if (mealTypes == null) {
                mealTypes = List.of(MealType.dinner);
            }
        }
    }

    public record MealPlanSlot(LocalDate plannedDate, MealType mealType) {
    }

    /** A day whose closest pick still missed a target by more than 10%, with each nutrient it missed. */
    public record OffTargetDay(LocalDate plannedDate, List<NutrientMiss> missed) {
    }

    /** {@code nutrient} is a {@code Nutrients} field name (kcal, proteinG, carbsG, fibreG, fatG); amounts per person. */
    public record NutrientMiss(String nutrient, int actual, int target) {
    }

    /**
     * {@code unfilled} lists the empty slots no recipe was left for, in date then meal-type order.
     * {@code excludedIncomplete} counts recipes left out for lacking nutrition data; it and
     * {@code offTarget} are 0 and empty without a nutrition target.
     */
    public record MealPlanFillResult(int added, List<MealPlanSlot> unfilled, int excludedIncomplete,
                                     List<OffTargetDay> offTarget) {
    }

    // --- Guided flow (PLAN_WIZARD_PLAN.md): generate a draft, then save it. ---

    /** One meal of a draft; always 1 serving. */
    public record DraftEntry(@NotNull LocalDate plannedDate, @NotNull MealType mealType, @NotNull UUID recipeId) {
    }

    /**
     * {@code keep} entries stay as they are and count towards their day's totals; {@code avoid}
     * recipes are never picked (a swap keeps everything else and avoids the swapped recipe).
     */
    public record MealPlanGenerateRequest(@NotNull LocalDate startDate, @NotNull @Min(1) @Max(31) Integer days,
                                          @NotEmpty List<@NotNull MealType> mealTypes, List<String> diets,
                                          @Positive Integer dailyKcalTarget, @Positive Integer dailyProteinG,
                                          @Positive Integer dailyCarbsG, @Positive Integer dailyFibreG,
                                          @Positive Integer dailyFatG, Boolean includePublished,
                                          @Positive Integer maxTotalMinutes, List<@Valid @NotNull DraftEntry> keep,
                                          List<UUID> avoid) {
    }

    /** One day's totals per person, and each target it misses by more than 10%. */
    public record DraftDay(LocalDate date, Nutrients totals, List<NutrientMiss> missed) {
    }

    /** Nothing here is stored: entry ids are null. {@code groceries} previews the list saving would create. */
    public record MealPlanDraft(LocalDate startDate, LocalDate endDate, List<MealPlanEntryDTO> entries,
                                List<DraftDay> days, List<GroceryItemDTO> groceries, int excludedIncomplete,
                                List<MealPlanSlot> unfilled) {
    }

    public record MealPlanSaveRequest(@NotBlank String name, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                                      @NotEmpty List<@Valid @NotNull DraftEntry> entries) {
    }

    public record SavedPlan(MealPlanDetail plan, UUID groceryListId) {
    }
}
