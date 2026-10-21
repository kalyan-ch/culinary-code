package com.wb.culinaryCode.model.recipe.rest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Response shapes from NUTRITION_PLAN.md's API contract. */
public final class NutritionDTOs {

    private NutritionDTOs() {
    }

    public record Nutrients(BigDecimal kcal, BigDecimal proteinG, BigDecimal carbsG, BigDecimal fatG,
                            BigDecimal satFatG, BigDecimal fibreG, BigDecimal sugarsG, BigDecimal sodiumMg) {

        public static final Nutrients ZERO = new Nutrients(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        public Nutrients plus(Nutrients other) {
            return new Nutrients(kcal.add(other.kcal), proteinG.add(other.proteinG), carbsG.add(other.carbsG),
                    fatG.add(other.fatG), satFatG.add(other.satFatG), fibreG.add(other.fibreG),
                    sugarsG.add(other.sugarsG), sodiumMg.add(other.sodiumMg));
        }

        public Nutrients times(BigDecimal factor) {
            return new Nutrients(kcal.multiply(factor), proteinG.multiply(factor), carbsG.multiply(factor),
                    fatG.multiply(factor), satFatG.multiply(factor), fibreG.multiply(factor),
                    sugarsG.multiply(factor), sodiumMg.multiply(factor));
        }

        public Nutrients divide(int by) {
            var d = BigDecimal.valueOf(by);
            return new Nutrients(div(kcal, d), div(proteinG, d), div(carbsG, d), div(fatG, d), div(satFatG, d),
                    div(fibreG, d), div(sugarsG, d), div(sodiumMg, d));
        }

        /** Display rounding, done once at the end: kcal and mg whole, grams to 1 decimal. */
        public Nutrients rounded() {
            return new Nutrients(kcal.setScale(0, RoundingMode.HALF_UP), g(proteinG), g(carbsG), g(fatG),
                    g(satFatG), g(fibreG), g(sugarsG), sodiumMg.setScale(0, RoundingMode.HALF_UP));
        }

        private static BigDecimal div(BigDecimal value, BigDecimal by) {
            return value.divide(by, 6, RoundingMode.HALF_UP);
        }

        private static BigDecimal g(BigDecimal value) {
            return value.setScale(1, RoundingMode.HALF_UP);
        }
    }

    /** {@code reason}: no_quantity, unknown_unit, no_nutrition_data or no_conversion. */
    public record Unresolved(String ingredient, String reason) {
    }

    /**
     * {@code perServing} is null when the recipe has no servings. {@code notCounted} lists
     * to-taste spices and condiments, counted as zero.
     */
    public record RecipeNutrition(Nutrients total, Nutrients perServing, boolean complete,
                                  List<Unresolved> unresolved, List<String> notCounted) {
    }

    /** One serving of a planned recipe. {@code complete} is false when {@code perServing} is null. */
    public record EntryNutrition(Nutrients perServing, boolean complete) {
    }
}
