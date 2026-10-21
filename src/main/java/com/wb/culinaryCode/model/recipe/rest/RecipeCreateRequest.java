package com.wb.culinaryCode.model.recipe.rest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Builder
@AllArgsConstructor
@NoArgsConstructor
@Data
public class RecipeCreateRequest {
    @NotBlank
    private String title;

    private String description;

    @PositiveOrZero
    private Integer cookTimeMinutes;

    @PositiveOrZero
    private Integer prepTimeMinutes;

    @Positive
    private Integer servings;

    private List<@Valid IngredientsDTO> ingredients;

    private List<@Valid RecipeStepDTO> steps;

    private List<String> tags;

    private String cuisine;
    private String imageUrl;
    private boolean published;

    /**
     * Set when the recipe came from an import; the recipe is then stamped {@code imported}. The
     * detail page renders it as a link, so only http(s) gets through ({@code javascript:} would be XSS).
     */
    @Pattern(regexp = "(?i)https?://\\S+", message = "must be an http or https address")
    @Size(max = 2048)
    private String sourceUrl;

    @Size(max = 200)
    private String sourceName;
}
