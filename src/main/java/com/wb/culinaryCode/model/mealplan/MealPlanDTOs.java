package com.wb.culinaryCode.model.mealplan;

import jakarta.validation.constraints.NotBlank;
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

    /** {@code recipeId} and {@code recipeTitle} are null when the recipe is no longer visible. */
    public record MealPlanEntryDTO(UUID id, LocalDate plannedDate, MealType mealType, int servings, String notes,
                                   UUID recipeId, String recipeTitle, boolean available) {
    }

    /** A null {@code servings} means "use the recipe's servings". */
    public record MealPlanEntryCreateRequest(@NotNull UUID recipeId, @NotNull LocalDate plannedDate,
                                             @NotNull MealType mealType, @Positive Integer servings, String notes) {
    }

    public record MealPlanEntryUpdateRequest(@NotNull LocalDate plannedDate, @NotNull MealType mealType,
                                             @NotNull @Positive Integer servings, String notes) {
    }
}
