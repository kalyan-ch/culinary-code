package com.wb.culinaryCode.model.recipe.rest;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Request and response payloads for {@code POST /recipe/import}, shaped by the API contract in
 * RECIPE_IMPORT_PLAN.md. The draft has the recipe form's fields, so the UI can open it for
 * review and save it through the normal create endpoint.
 */
public final class RecipeImportDTOs {

    private RecipeImportDTOs() {
    }

    public record RecipeImportRequest(@NotBlank @Size(max = 2048) String url) {
    }

    /**
     * {@code cuisine} is the site's raw value; the UI keeps it only if it is in its cuisine list.
     * {@code existingRecipeId} is set when the caller already imported this URL.
     */
    public record RecipeImportDraft(String title, String description, Integer servings, Integer prepTimeMinutes,
                                    Integer cookTimeMinutes, String cuisine, String imageUrl,
                                    List<DraftIngredient> ingredients, List<DraftStep> steps, List<String> tags,
                                    String sourceUrl, String sourceName, UUID existingRecipeId,
                                    List<String> warnings) {
    }

    public record DraftIngredient(String name, BigDecimal quantity, String unit, String notes, String rawText) {
    }

    public record DraftStep(String instruction) {
    }
}
