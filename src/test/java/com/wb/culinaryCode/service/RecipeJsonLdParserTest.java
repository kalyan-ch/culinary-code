package com.wb.culinaryCode.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Fixtures under {@code src/test/resources/import/} are trimmed pages in the shapes real sites publish. */
class RecipeJsonLdParserTest {

    private static String fixture(String name) {
        try (var in = RecipeJsonLdParserTest.class.getResourceAsStream("/import/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    @DisplayName("WordPress-style @graph: sections flattened, entities decoded, site name from og:site_name")
    void graph() {
        var recipe = RecipeJsonLdParser.parse(fixture("graph-wordpress.html")).orElseThrow();

        assertThat(recipe.title()).isEqualTo("Mom's Red Lentil Soup");
        assertThat(recipe.description()).isEqualTo("Cosy & quick.");
        assertThat(recipe.servings()).isEqualTo(4);
        assertThat(recipe.prepTimeMinutes()).isEqualTo(10);
        assertThat(recipe.cookTimeMinutes()).isEqualTo(65);
        assertThat(recipe.cuisine()).isEqualTo("Indian");
        assertThat(recipe.imageUrl()).isEqualTo("https://example.org/img/soup-1x1.jpg");
        assertThat(recipe.sourceName()).isEqualTo("Smitten & Co");
        assertThat(recipe.ingredientLines()).containsExactly("1 cup red lentils", "2 cloves garlic, minced", "½ tsp salt");
        assertThat(recipe.steps()).containsExactly("Rinse the lentils.", "Simmer for 30 minutes.", "Ladle into bowls.");
        assertThat(recipe.tagCandidates()).containsExactly("Dinner", "Soup", "vegan", "easy", "lentils");
    }

    @Test
    @DisplayName("array block, @type as an array, ImageObject, publisher name, totalTime only")
    void arrayType() {
        var recipe = RecipeJsonLdParser.parse(fixture("array-type.html")).orElseThrow();

        assertThat(recipe.title()).isEqualTo("Banana Bread");
        assertThat(recipe.sourceName()).isEqualTo("Big Recipes");
        assertThat(recipe.imageUrl()).isEqualTo("https://example.com/bread.jpg");
        assertThat(recipe.prepTimeMinutes()).isNull();
        assertThat(recipe.cookTimeMinutes()).isEqualTo(75);
        assertThat(recipe.steps()).containsExactly("Mash bananas.", "Bake.");
    }

    @Test
    @DisplayName("single object after a broken block: numeric yield, bad duration ignored, string instructions split")
    void singleObject() {
        var recipe = RecipeJsonLdParser.parse(fixture("single-object.html")).orElseThrow();

        assertThat(recipe.title()).isEqualTo("Pancakes");
        assertThat(recipe.servings()).isEqualTo(8);
        assertThat(recipe.prepTimeMinutes()).isNull();
        assertThat(recipe.cookTimeMinutes()).isEqualTo(20);
        assertThat(recipe.sourceName()).isNull();
        assertThat(recipe.steps()).containsExactly("Whisk everything.", "Fry in batches.");
    }

    @Test
    @DisplayName("a page with JSON-LD but no Recipe finds nothing")
    void noRecipe() {
        assertThat(RecipeJsonLdParser.parse(fixture("no-recipe.html"))).isEmpty();
        assertThat(RecipeJsonLdParser.parse("<html></html>")).isEmpty();
    }

    @Test
    @DisplayName("parseSingle: one recipe with ingredients; round-ups, ingredient-less recipes and plain pages are rejected")
    void parseSingle() {
        var one = "<script type=\"application/ld+json\">{\"@type\":\"Recipe\",\"name\":\"Dal\",\"recipeIngredient\":[\"lentils\"]}</script>";
        var two = "<script type=\"application/ld+json\">{\"@graph\":[{\"@type\":\"Recipe\",\"name\":\"A\",\"recipeIngredient\":[\"x\"]},"
                + "{\"@type\":\"Recipe\",\"name\":\"B\",\"recipeIngredient\":[\"y\"]}]}</script>";
        var bare = "<script type=\"application/ld+json\">{\"@type\":\"Recipe\",\"name\":\"Teaser\"}</script>";

        assertThat(RecipeJsonLdParser.parseSingle(one)).hasValueSatisfying(r -> assertThat(r.title()).isEqualTo("Dal"));
        assertThat(RecipeJsonLdParser.parseSingle(two)).isEmpty();
        assertThat(RecipeJsonLdParser.parseSingle(bare)).isEmpty();
        assertThat(RecipeJsonLdParser.parseSingle("<html>no data</html>")).isEmpty();
    }

    @Test
    @DisplayName("recipeLinks: an ItemList's urls are trusted; else only links whose path says recipe, never tags or images")
    void recipeLinks() {
        var listed = "<script type=\"application/ld+json\">{\"@type\":\"ItemList\",\"itemListElement\":["
                + "{\"url\":\"https://a.com/lemon-orzo\"},{\"item\":{\"@id\":\"https://a.com/chicken-curry\"}}]}</script>";
        assertThat(RecipeJsonLdParser.recipeLinks(listed, "https://a.com/roundup", 5))
                .containsExactly("https://a.com/lemon-orzo", "https://a.com/chicken-curry");

        var anchors = "<a href=\"/recipes/orzo\">x</a><a href='https://b.com/recipe/dal'>y</a>"
                + "<a href=\"/category/recipes/\">c</a><a href=\"/recipes/photo.jpg\">i</a><a href=\"/about\">a</a>"
                + "<a href=\"https://a.com/roundup\">self</a>";
        assertThat(RecipeJsonLdParser.recipeLinks(anchors, "https://a.com/roundup", 5))
                .containsExactly("https://a.com/recipes/orzo", "https://b.com/recipe/dal");
    }
}
