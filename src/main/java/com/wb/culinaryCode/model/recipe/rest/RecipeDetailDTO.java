package com.wb.culinaryCode.model.recipe.rest;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Builder
@Data
@AllArgsConstructor
@NoArgsConstructor
public class RecipeDetailDTO {
    private UUID id;
    private String title;
    private String description;
    private Integer cookTimeMinutes;
    private Integer prepTimeMinutes;
    private Integer servings;
    private String cuisine;
    private List<IngredientsDTO> ingredients;
    private List<RecipeStepDTO> steps;
    private List<String> tags;
    private boolean published;
    private boolean owned;
    /** Not displayed yet; returned so an edit can send it back instead of wiping it. */
    private String imageUrl;
    /** Both null for a recipe typed in by hand. */
    private String sourceUrl;
    private String sourceName;
    /** Estimated from the ingredients; null when there are none. */
    private NutritionDTOs.RecipeNutrition nutrition;
}
