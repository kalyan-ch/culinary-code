package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.EntryNutrition;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.Nutrients;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.RecipeNutrition;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.Unresolved;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Estimates a recipe's nutrition from its ingredients' per-100 g USDA data. Computed on read,
 * never stored, so nothing goes stale when ingredient data changes. Lines it can't turn into
 * grams are reported, not guessed: a partial total is labelled incomplete. See NUTRITION_PLAN.md.
 */
public final class NutritionCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    /** Grams per unit. */
    private static final Map<String, BigDecimal> MASS = Map.of(
            "g", BigDecimal.ONE, "kg", new BigDecimal("1000"), "oz", new BigDecimal("28.35"),
            "lb", new BigDecimal("453.6"));
    /** Millilitres per unit, US measures. */
    private static final Map<String, BigDecimal> VOLUME = Map.of(
            "ml", BigDecimal.ONE, "l", new BigDecimal("1000"), "tsp", new BigDecimal("4.93"),
            "tbsp", new BigDecimal("14.79"), "cup", new BigDecimal("236.6"), "fl oz", new BigDecimal("29.57"));
    private static final Set<String> COUNT = Set.of("each", "clove", "sheet", "stalk");
    /** "Salt, to taste" counts as zero for these, or almost no recipe would ever be complete. */
    private static final Set<String> TO_TASTE_CATEGORIES = Set.of("spice", "condiment");

    private NutritionCalculator() {
    }

    /** Null when the recipe has no ingredients, since there's nothing to estimate. */
    public static RecipeNutrition forRecipe(Recipe recipe) {
        var lines = recipe.getRecipeIngredients();
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        var total = Nutrients.ZERO;
        var unresolved = new ArrayList<Unresolved>();
        var notCounted = new ArrayList<String>();
        for (var line : lines) {
            var ingredient = line.getIngredient();
            var quantity = line.getQuantity();
            // Invented ingredients have no category, and Set.of rejects contains(null).
            if (quantity == null && ingredient.getCategory() != null
                    && TO_TASTE_CATEGORIES.contains(ingredient.getCategory())) {
                notCounted.add(ingredient.getName());
                continue;
            }
            var unit = unit(line.getUnit());
            var grams = quantity == null || unit == null ? null : grams(quantity, unit, ingredient);
            var reason = quantity == null ? "no_quantity"
                    : ingredient.getKcal() == null ? "no_nutrition_data"
                    : unit == null ? "unknown_unit"
                    : grams == null ? "no_conversion"
                    : null;
            if (reason != null) {
                unresolved.add(new Unresolved(ingredient.getName(), reason));
            } else {
                total = total.plus(per100g(ingredient).times(grams.divide(HUNDRED)));
            }
        }
        var servings = recipe.getServings();
        var perServing = servings != null && servings > 0 ? total.divide(servings).rounded() : null;
        return new RecipeNutrition(total.rounded(), perServing, unresolved.isEmpty(), unresolved, notCounted);
    }

    /** One serving's worth, for meal-plan daily totals. Incomplete when there's no per-serving figure. */
    public static EntryNutrition forEntry(Recipe recipe) {
        var nutrition = forRecipe(recipe);
        if (nutrition == null) {
            return new EntryNutrition(null, false);
        }
        return new EntryNutrition(nutrition.perServing(), nutrition.complete() && nutrition.perServing() != null);
    }

    /**
     * A known unit, lowercased, or null. Blank means a count ("3 eggs"), which only converts
     * when the ingredient is itself counted in "each".
     */
    private static String unit(String raw) {
        if (raw == null || raw.isBlank()) {
            return "each";
        }
        var unit = raw.trim().toLowerCase(Locale.ROOT);
        return MASS.containsKey(unit) || VOLUME.containsKey(unit) || COUNT.contains(unit) ? unit : null;
    }

    /**
     * Null when the ingredient lacks the density or piece weight needed. A count unit converts
     * only when it is the ingredient's own default unit: "1 each garlic" could be a bulb or a clove.
     */
    private static BigDecimal grams(BigDecimal quantity, String unit, Ingredient ingredient) {
        if (MASS.containsKey(unit)) {
            return quantity.multiply(MASS.get(unit));
        }
        if (VOLUME.containsKey(unit)) {
            return ingredient.getGramsPerMl() == null ? null
                    : quantity.multiply(VOLUME.get(unit)).multiply(ingredient.getGramsPerMl());
        }
        return unit.equals(ingredient.getDefaultUnit()) && ingredient.getGramsPerPiece() != null
                ? quantity.multiply(ingredient.getGramsPerPiece()) : null;
    }

    /** USDA leaves some values blank (e.g. sugars for most spices); those count as zero. */
    private static Nutrients per100g(Ingredient i) {
        return new Nutrients(zero(i.getKcal()), zero(i.getProteinG()), zero(i.getCarbsG()), zero(i.getFatG()),
                zero(i.getSatFatG()), zero(i.getFibreG()), zero(i.getSugarsG()), zero(i.getSodiumMg()));
    }

    private static BigDecimal zero(BigDecimal value) {
        return Objects.requireNonNullElse(value, BigDecimal.ZERO);
    }
}
