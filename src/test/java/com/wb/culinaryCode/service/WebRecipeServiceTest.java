package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.recipe.rest.RecipeDetailDTO;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.DraftIngredient;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.DraftStep;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.RecipeImportDraft;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebRecipeServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final RecipeImportService importer = mock(RecipeImportService.class);
    private final RecipeService recipes = mock(RecipeService.class);

    private static RecipeImportDraft draft(String title, UUID existing) {
        return new RecipeImportDraft(title, "Good", 4, 10, 20, "Indian", "https://img/x.jpg",
                List.of(new DraftIngredient("rice", new BigDecimal("200"), "g", "1 cup", "1 cup (200 g) rice")),
                List.of(new DraftStep("Rinse."), new DraftStep("Cook.")), List.of("dinner"),
                "https://example.com/dal", "example.com", existing, List.of());
    }

    @Test
    @DisplayName("parse: hits with titles and descriptions without markup, http(s) links only, the site's hostname")
    void parse() {
        var service = new WebRecipeService("key", importer, recipes, mock(UrlFetcher.class));
        var found = service.parse("""
                {"web":{"results":[
                  {"title":"Easy <strong>Dal</strong> Recipe","url":"https://example.com/dal",
                   "description":"Lentils &amp; spice","meta_url":{"hostname":"example.com"}},
                  {"title":"Not a page","url":"ftp://example.com/x","description":""}
                ]}}""");

        assertThat(found).containsExactly(
                new WebRecipeService.Hit("Easy Dal Recipe", "https://example.com/dal", "example.com", "Lentils & spice"));
    }

    @Test
    @DisplayName("search without an API key is a 503 that says what's missing")
    void searchWithoutKey() {
        var service = new WebRecipeService("", importer, recipes, mock(UrlFetcher.class));
        assertThatThrownBy(() -> service.search("dal"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(e.getReason()).contains("BRAVE_SEARCH_API_KEY");
                });
    }

    @Test
    @DisplayName("toRequest: what the import form would save, kept private and without a cuisine guess")
    void toRequest() {
        var request = WebRecipeService.toRequest(draft("Dal", null));

        assertThat(request.isPublished()).isFalse();
        assertThat(request.getCuisine()).isNull();
        assertThat(request.getIngredients()).singleElement().satisfies(i -> {
            assertThat(i.getQuantity()).isEqualByComparingTo("200");
            assertThat(i.getUnit()).isEqualTo("g");
        });
        assertThat(request.getSteps()).extracting(s -> s.getStepNumber()).containsExactly(1, 2);
        assertThat(request.getSourceUrl()).isEqualTo("https://example.com/dal");
    }

    @Test
    @DisplayName("importAll: saves new pages, reuses ones imported before, and reports failures without stopping")
    void importAll() {
        var service = new WebRecipeService("key", importer, recipes, mock(UrlFetcher.class));
        var existing = UUID.randomUUID();
        var created = UUID.randomUUID();
        when(importer.importRecipe("https://a.com/new", USER_ID)).thenReturn(draft("New dal", null));
        when(importer.importRecipe("https://a.com/old", USER_ID)).thenReturn(draft("Old dal", existing));
        when(importer.importRecipe("https://a.com/bad", USER_ID))
                .thenThrow(new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "No recipe found on that page"));
        var saved = new RecipeDetailDTO();
        saved.setId(created);
        saved.setTitle("New dal");
        when(recipes.createRecipe(any(), eq(USER_ID))).thenReturn(saved);

        var result = service.importAll(List.of("https://a.com/bad", "https://a.com/old", "https://a.com/new"), USER_ID);

        assertThat(result).containsExactly(
                new WebRecipeService.Imported("https://a.com/bad", null, null, false, "No recipe found on that page"),
                new WebRecipeService.Imported("https://a.com/old", existing, "Old dal", true, null),
                new WebRecipeService.Imported("https://a.com/new", created, "New dal", false, null));
        verify(recipes, never()).createRecipe(eq(WebRecipeService.toRequest(draft("Old dal", existing))), any());
    }

    private static String page(String jsonLd) {
        return "<html><head><script type=\"application/ld+json\">" + jsonLd + "</script></head></html>";
    }

    private static final String DAL = """
            {"@type":"Recipe","name":"Red lentil dal","description":"Weeknight dal","prepTime":"PT10M","cookTime":"PT25M",
             "recipeIngredient":["1 cup red lentils","1 tsp cumin"],"recipeInstructions":["Cook."]}""";
    private static final String ROUNDUP = """
            {"@type":"ItemList","itemListElement":[
              {"@type":"Recipe","name":"A","recipeIngredient":["x"]},{"@type":"Recipe","name":"B","recipeIngredient":["y"]}]}""";

    @Test
    @DisplayName("recipesOnly: keeps single-recipe pages in order with the recipe's own name; drops round-ups and failures")
    void recipesOnly() {
        var pages = java.util.Map.of(
                "https://a.com/roundup", page(ROUNDUP),
                "https://b.com/dal", page(DAL),
                "https://c.com/article", "<html><body>No structured data</body></html>");
        var hits = List.of(
                new WebRecipeService.Hit("40 dinners", "https://a.com/roundup", "a.com", ""),
                new WebRecipeService.Hit("Dal | B", "https://b.com/dal", "b.com", "snippet"),
                new WebRecipeService.Hit("Article", "https://c.com/article", "c.com", ""),
                new WebRecipeService.Hit("Down", "https://d.com/down", "d.com", ""));

        var found = WebRecipeService.recipesOnly(hits, url -> {
            if (!pages.containsKey(url)) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "down");
            return pages.get(url);
        });

        assertThat(found).containsExactly(
                new WebRecipeService.WebRecipe("Red lentil dal", "https://b.com/dal", "b.com", "Weeknight dal", 35, 2));
    }

    @Test
    @DisplayName("recipesOnly: at most 10 recipes")
    void recipesOnlyCaps() {
        var hits = java.util.stream.IntStream.range(0, 15)
                .mapToObj(i -> new WebRecipeService.Hit("Dal " + i, "https://x.com/" + i, "x.com", "")).toList();
        assertThat(WebRecipeService.recipesOnly(hits, url -> page(DAL))).hasSize(10);
    }

    private static String recipePage(String name) {
        return page("{\"@type\":\"Recipe\",\"name\":\"" + name + "\",\"recipeIngredient\":[\"a\",\"b\",\"c\"]}");
    }

    @Test
    @DisplayName("recipesOnly: a round-up's listed recipes are followed and take its place, in order; duplicates appear once")
    void followsRoundupLinks() {
        var roundup = page("""
                {"@type":"ItemList","itemListElement":[
                  {"@type":"ListItem","position":1,"url":"https://r.com/sesame-salmon"},
                  {"@type":"ListItem","position":2,"url":"https://r.com/not-a-recipe"},
                  {"@type":"ListItem","position":3,"url":"https://b.com/dal"}]}""");
        var pages = java.util.Map.of(
                "https://r.com/40-dinners", roundup,
                "https://r.com/sesame-salmon", recipePage("Sesame salmon"),
                "https://r.com/not-a-recipe", "<html>just words</html>",
                "https://b.com/dal", page(DAL));
        var hits = List.of(
                new WebRecipeService.Hit("40 dinners", "https://r.com/40-dinners", "r.com", ""),
                new WebRecipeService.Hit("Dal", "https://b.com/dal", "b.com", ""));

        var found = WebRecipeService.recipesOnly(hits, url -> {
            if (!pages.containsKey(url)) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "down");
            return pages.get(url);
        });

        // The round-up ranked first, so its salmon comes first; dal is a hit of its own, so it isn't repeated.
        assertThat(found).extracting(WebRecipeService.WebRecipe::title).containsExactly("Sesame salmon", "Red lentil dal");
        assertThat(found.getFirst().site()).isEqualTo("r.com");
    }

    @Test
    @DisplayName("recipesOnly: without a structured list, links whose path says recipe are followed (at most 5 per page)")
    void followsRecipeAnchors() {
        var anchors = new StringBuilder("<html><body>");
        for (int i = 1; i <= 8; i++) anchors.append("<a href=\"/recipes/dish-").append(i).append("\">Dish</a>");
        anchors.append("<a href=\"/tag/recipes/\">Tag</a><a href=\"/about\">About</a></body></html>");
        var hits = List.of(new WebRecipeService.Hit("Best dishes", "https://s.com/best", "s.com", ""));

        var found = WebRecipeService.recipesOnly(hits, url -> url.equals("https://s.com/best") ? anchors.toString()
                : recipePage("Dish " + url.substring(url.lastIndexOf('-') + 1)));

        assertThat(found).extracting(WebRecipeService.WebRecipe::title)
                .containsExactly("Dish 1", "Dish 2", "Dish 3", "Dish 4", "Dish 5");
    }
}
