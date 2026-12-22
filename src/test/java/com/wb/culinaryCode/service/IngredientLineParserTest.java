package com.wb.culinaryCode.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IngredientLineParserTest {

    private final IngredientLineParser parser = new IngredientLineParser(
            List.of("eggs", "tomato", "cherry tomato", "garlic", "salt", "milk", "olive oil", "coconut milk"));

    @ParameterizedTest(name = "{0}")
    @DisplayName("reads quantity, unit, name and notes")
    @CsvSource(delimiter = '|', nullValues = "~", textBlock = """
            1 1/2 cups all-purpose flour, sifted | 1.50 | cup   | all-purpose flour | sifted
            ½ tsp salt                           | 0.50 | tsp   | salt              | ~
            1½ cups milk                         | 1.50 | cup   | milk              | ~
            1/3 cup olive oil                    | 0.33 | cup   | olive oil         | ~
            0.5 kg potatoes                      | 0.5  | kg    | potatoes          | ~
            2-3 tbsp olive oil                   | 2    | tbsp  | olive oil         | ~
            2 to 3 T olive oil                   | 2    | tbsp  | olive oil         | ~
            1 t salt                             | 1    | tsp   | salt              | ~
            1 c. milk                            | 1    | cup   | milk              | ~
            100g plain flour                     | 100  | g     | plain flour       | ~
            1 lb chicken thighs                  | 454  | g     | chicken thighs    | 1 lb
            2 pounds chicken thighs              | 907  | g     | chicken thighs    | 2 pounds
            8 fl. oz. water                      | 237  | ml    | water             | 8 fl. oz.
            4 ounces feta                        | 113  | g     | feta              | 4 ounces
            2 cloves garlic, minced              | 2    | clove | garlic            | minced
            1 can chickpeas                      | 1    | ~     | can chickpeas     | ~
            2 cups (250g) plain flour            | 250  | g     | plain flour       | 2 cups
            1 cup basmati rice (200 grams)       | 200  | g     | basmati rice      | 1 cup
            1 cup milk (about 240 ml), warm      | 240  | ml    | milk              | 1 cup, warm
            7 oz (200 g) feta, crumbled          | 200  | g     | feta              | 7 oz, crumbled
            200g (1 cup) rice                    | 200  | g     | rice              | 1 cup
            1 cup flour (sifted)                 | 1    | cup   | flour             | sifted
            1 cup of milk                        | 1    | cup   | milk              | ~
            3 large Eggs, beaten (room temp)     | 3    | ~     | eggs              | room temp, beaten
            2 Tomatoes                           | 2    | ~     | tomato            | ~
            1 cup cherry tomatoes, halved        | 1    | cup   | cherry tomato     | halved
            1 can coconut milk                   | 1    | ~     | coconut milk      | ~
            ½ cup Greek yogurt ((hung curd))     | 0.50 | cup   | Greek yogurt      | hung curd
            ¼ tsp turmeric ((haldi, optional))   | 0.25 | tsp   | turmeric          | haldi, optional
            1 tsp cumin (ground                  | 1    | tsp   | cumin             | ground
            """)
    void parsesLine(String line, String quantity, String unit, String name, String notes) {
        var parsed = parser.parse(line);

        assertThat(parsed.quantity()).isEqualByComparingTo(new BigDecimal(quantity));
        assertThat(parsed.unit()).isEqualTo(unit);
        assertThat(parsed.name()).isEqualTo(name);
        assertThat(parsed.notes()).isEqualTo(notes);
    }

    @Test
    @DisplayName("a line with no amount keeps the whole line as the name for the user to fix")
    void noQuantity() {
        var parsed = parser.parse("Salt and pepper, to taste");

        assertThat(parsed).isEqualTo(new IngredientLineParser.ParsedLine("Salt and pepper, to taste", null, null, null));
    }

    @Test
    @DisplayName("catalogue match: exact ignoring case, then singular, then longest whole-word name")
    void catalogueRules() {
        assertThat(parser.matchCatalogue("GARLIC")).isEqualTo("garlic");
        assertThat(parser.matchCatalogue("egg")).isEqualTo("eggs");
        assertThat(parser.matchCatalogue("ripe cherry tomatoes")).isEqualTo("cherry tomato");
        assertThat(parser.matchCatalogue("saltine crackers")).isEqualTo("saltine crackers");
    }
}
