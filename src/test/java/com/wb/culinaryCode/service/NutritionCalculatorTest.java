package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.Unresolved;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NutritionCalculatorTest {

    private static Ingredient ingredient(String name, String category, String defaultUnit, String kcal,
                                         String gramsPerMl, String gramsPerPiece) {
        return Ingredient.builder().name(name).category(category).defaultUnit(defaultUnit)
                .kcal(number(kcal)).gramsPerMl(number(gramsPerMl)).gramsPerPiece(number(gramsPerPiece)).build();
    }

    private static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static RecipeIngredient line(Ingredient ingredient, String quantity, String unit) {
        return RecipeIngredient.builder().ingredient(ingredient).quantity(number(quantity)).unit(unit).build();
    }

    private static Recipe recipe(Integer servings, RecipeIngredient... lines) {
        return Recipe.builder().servings(servings).recipeIngredients(new ArrayList<>(List.of(lines))).build();
    }

    @ParameterizedTest(name = "{0} {1} -> {6} g")
    @DisplayName("every unit kind converts to grams (100 kcal/100 g, so kcal equals grams)")
    @CsvSource(delimiter = '|', nullValues = "~", textBlock = """
            2   | kg    | g     | ~   | ~  | 2000
            8   | oz    | g     | ~   | ~  | 227
            1   | lb    | g     | ~   | ~  | 454
            2   | tbsp  | ml    | 0.5 | ~  | 15
            1   | l     | ml    | 1   | ~  | 1000
            1   | cup   | g     | 1   | ~  | 237
            1   | fl oz | ml    | 1   | ~  | 30
            3   | clove | clove | ~   | 3  | 9
            2   | ~     | each  | ~   | 50 | 100
            2   | EACH  | each  | ~   | 50 | 100
            """)
    void convertsUnits(String quantity, String unit, String defaultUnit, String gramsPerMl, String gramsPerPiece,
                       int expectedKcal) {
        var food = ingredient("food", "pantry", defaultUnit, "100", gramsPerMl, gramsPerPiece);

        var nutrition = NutritionCalculator.forRecipe(recipe(null, line(food, quantity, unit)));

        assertThat(nutrition.total().kcal()).isEqualByComparingTo(BigDecimal.valueOf(expectedKcal));
        assertThat(nutrition.complete()).isTrue();
    }

    @Test
    @DisplayName("each unresolved reason; a count unit that isn't the ingredient's own is not guessed")
    void unresolvedReasons() {
        var carrot = ingredient("carrot", "produce", "each", "41", "0.5", "61");
        var garlic = ingredient("garlic", "produce", "clove", "149", null, "3");
        var flour = ingredient("flour", "pantry", "g", "364", null, null);
        var invented = ingredient("gran's spice mix", null, null, null, null, null);

        var nutrition = NutritionCalculator.forRecipe(recipe(2,
                line(carrot, null, null),
                line(invented, null, null),
                line(carrot, "1", "pinch"),
                line(invented, "2", "tsp"),
                line(flour, "1", "cup"),
                line(garlic, "1", "each"),
                line(flour, "2", null),
                line(carrot, "1", null)));

        assertThat(nutrition.unresolved()).containsExactly(
                new Unresolved("carrot", "no_quantity"),
                new Unresolved("gran's spice mix", "no_quantity"),
                new Unresolved("carrot", "unknown_unit"),
                new Unresolved("gran's spice mix", "no_nutrition_data"),
                new Unresolved("flour", "no_conversion"),
                new Unresolved("garlic", "no_conversion"),
                new Unresolved("flour", "no_conversion"));
        assertThat(nutrition.complete()).isFalse();
        // The resolved carrot still counts: partial totals are shown, labelled incomplete.
        assertThat(nutrition.total().kcal()).isEqualByComparingTo("25");
    }

    @Test
    @DisplayName("a to-taste spice or condiment counts as zero but is listed; no ingredients means no estimate")
    void toTasteAndEmpty() {
        var salt = ingredient("salt", "spice", "tsp", "0", "1.2", null);
        var nutrition = NutritionCalculator.forRecipe(recipe(2, line(salt, null, null)));

        assertThat(nutrition.complete()).isTrue();
        assertThat(nutrition.notCounted()).containsExactly("salt");
        assertThat(NutritionCalculator.forRecipe(recipe(2))).isNull();
    }

    @Test
    @DisplayName("hand-worked recipe: 1 cup flour, 2 eggs, 250 ml milk, salt to taste, serves 4")
    void handWorked() {
        var flour = ingredient("flour", "pantry", "g", "364", "0.53", null);
        flour.setProteinG(new BigDecimal("10"));
        flour.setFatG(new BigDecimal("1"));
        var eggs = ingredient("eggs", "dairy", "each", "143", null, "50");
        eggs.setProteinG(new BigDecimal("12.6"));
        eggs.setFatG(new BigDecimal("9.5"));
        var milk = ingredient("milk", "dairy", "ml", "61", "1.03", null);
        milk.setProteinG(new BigDecimal("3.2"));
        milk.setFatG(new BigDecimal("3.3"));
        var salt = ingredient("salt", "spice", "tsp", "0", "1.2", null);
        salt.setSodiumMg(new BigDecimal("38758"));

        var nutrition = NutritionCalculator.forRecipe(recipe(4,
                line(flour, "1", "cup"), line(eggs, "2", null), line(milk, "250", "ml"), line(salt, null, null)));

        // flour 236.6 ml × 0.53 = 125.398 g; eggs 100 g; milk 257.5 g.
        // kcal 456.449 + 143 + 157.075 = 756.524; protein 12.540 + 12.6 + 8.24 = 33.380;
        // fat 1.254 + 9.5 + 8.498 = 19.251.
        assertThat(nutrition.total().kcal()).isEqualByComparingTo("757");
        assertThat(nutrition.total().proteinG()).isEqualByComparingTo("33.4");
        assertThat(nutrition.total().fatG()).isEqualByComparingTo("19.3");
        assertThat(nutrition.perServing().kcal()).isEqualByComparingTo("189");
        assertThat(nutrition.perServing().proteinG()).isEqualByComparingTo("8.3");
        assertThat(nutrition.perServing().fatG()).isEqualByComparingTo("4.8");
        assertThat(nutrition.perServing().sodiumMg()).isEqualByComparingTo("0");
        assertThat(nutrition.complete()).isTrue();
    }

    @Test
    @DisplayName("no servings gives totals only; a plan entry is then incomplete")
    void noServings() {
        var flour = ingredient("flour", "pantry", "g", "364", null, null);
        var recipe = recipe(null, line(flour, "100", "g"));

        assertThat(NutritionCalculator.forRecipe(recipe).perServing()).isNull();
        assertThat(NutritionCalculator.forEntry(recipe).complete()).isFalse();
        assertThat(NutritionCalculator.forEntry(recipe(1, line(flour, "100", "g"))).complete()).isTrue();
    }
}
