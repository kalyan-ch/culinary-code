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
    @DisplayName("parse: titles and descriptions without markup, http(s) links only, the site's hostname")
    void parse() {
        var service = new WebRecipeService("key", importer, recipes);
        var found = service.parse("""
                {"web":{"results":[
                  {"title":"Easy <strong>Dal</strong> Recipe","url":"https://example.com/dal",
                   "description":"Lentils &amp; spice","meta_url":{"hostname":"example.com"}},
                  {"title":"Not a page","url":"ftp://example.com/x","description":""}
                ]}}""");

        assertThat(found).containsExactly(
                new WebRecipeService.WebRecipe("Easy Dal Recipe", "https://example.com/dal", "example.com", "Lentils & spice"));
    }

    @Test
    @DisplayName("search without an API key is a 503 that says what's missing")
    void searchWithoutKey() {
        var service = new WebRecipeService("", importer, recipes);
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
        var service = new WebRecipeService("key", importer, recipes);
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
}
