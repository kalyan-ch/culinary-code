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
import jakarta.validation.constraints.Size;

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

    /** {@code settings} is what the guided flow was asked for; null for plans made without it. */
    public record MealPlanDetail(UUID id, String name, LocalDate startDate, LocalDate endDate,
                                 List<MealPlanEntryDTO> entries, PlanSettings settings) {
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

    /** One meal of a draft: 1 serving and no notes unless given (an edited plan keeps its own). */
    public record DraftEntry(@NotNull LocalDate plannedDate, @NotNull MealType mealType, @NotNull UUID recipeId,
                             @Positive Integer servings, @Size(max = 1000) String notes) {

        public DraftEntry(LocalDate plannedDate, MealType mealType, UUID recipeId) {
            this(plannedDate, mealType, recipeId, null, null);
        }
    }

    /**
     * {@code keep} entries stay as they are and count towards their day's totals; {@code avoid}
     * recipes are never picked (a swap keeps everything else and avoids the swapped recipe).
     * {@code fillEmpty} false leaves open slots empty: a draft of just the kept meals, as when
     * an existing plan is reopened for editing. Null means true.
     */
    public record MealPlanGenerateRequest(@NotNull LocalDate startDate, @NotNull @Min(1) @Max(182) Integer days,
                                          @NotEmpty List<@NotNull MealType> mealTypes, List<String> diets,
                                          @Positive Integer dailyKcalTarget, @Positive Integer dailyProteinG,
                                          @Positive Integer dailyCarbsG, @Positive Integer dailyFibreG,
                                          @Positive Integer dailyFatG, Boolean includePublished,
                                          @Positive Integer maxTotalMinutes, List<@Valid @NotNull DraftEntry> keep,
                                          List<UUID> avoid, Boolean fillEmpty) {

        public MealPlanGenerateRequest(LocalDate startDate, Integer days, List<MealType> mealTypes, List<String> diets,
                                       Integer dailyKcalTarget, Integer dailyProteinG, Integer dailyCarbsG,
                                       Integer dailyFibreG, Integer dailyFatG, Boolean includePublished,
                                       Integer maxTotalMinutes, List<DraftEntry> keep, List<UUID> avoid) {
            this(startDate, days, mealTypes, diets, dailyKcalTarget, dailyProteinG, dailyCarbsG, dailyFibreG,
                    dailyFatG, includePublished, maxTotalMinutes, keep, avoid, null);
        }
    }

    /** One day's totals per person, and each target it misses by more than 10%. */
    public record DraftDay(LocalDate date, Nutrients totals, List<NutrientMiss> missed) {
    }

    /** Nothing here is stored: entry ids are null. {@code groceries} previews the list saving would create. */
    public record MealPlanDraft(LocalDate startDate, LocalDate endDate, List<MealPlanEntryDTO> entries,
                                List<DraftDay> days, List<GroceryItemDTO> groceries, int excludedIncomplete,
                                List<MealPlanSlot> unfilled) {
    }

    /** {@code entries} may be empty or leave slots open: a plan can be saved and filled in later. */
    public record MealPlanSaveRequest(@NotBlank String name, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                                      @NotNull List<@Valid @NotNull DraftEntry> entries,
                                      @Valid PlanSettings settings) {

        public MealPlanSaveRequest(String name, LocalDate startDate, LocalDate endDate, List<DraftEntry> entries) {
            this(name, startDate, endDate, entries, null);
        }
    }

    public record SavedPlan(MealPlanDetail plan, UUID groceryListId) {
    }
}
