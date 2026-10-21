package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.IngredientRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.dao.TagRepository;
import com.wb.culinaryCode.model.recipe.Recipe;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecipeImportServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String URL = "https://WWW.Example.com/soup?utm_source=x&id=7#comments";

    private static final String PAGE = """
            <script type="application/ld+json">{"@type":"Recipe","name":"Soup",
              "recipeIngredient":["2 Tomatoes","salt to taste","pepper"],
              "recipeInstructions":["Simmer."],
              "recipeCategory":"Main Course, Soups / Stews","keywords":"best soup ever, Vegetarian, weeknight dinners"}</script>
            """;

    @Mock
    private UrlFetcher urlFetcher;
    @Mock
    private IngredientRepository ingredientRepository;
    @Mock
    private TagRepository tagRepository;
    @Mock
    private RecipeRepository recipeRepository;
    @InjectMocks
    private RecipeImportService importService;

    private void stubCatalogue() {
        when(ingredientRepository.findCommonNames()).thenReturn(List.of("tomato", "salt"));
        when(tagRepository.findCommonNames()).thenReturn(List.of("dinner", "soup", "stew", "vegetarian", "weeknight"));
    }

    @Test
    @DisplayName("builds the draft: catalogue names, raw lines kept, curated tags only, host as source name")
    void buildsDraft() {
        when(urlFetcher.fetchHtml(URL)).thenReturn(PAGE);
        stubCatalogue();
        when(recipeRepository.findFirstByUserIdAndSourceUrl(any(), any())).thenReturn(Optional.empty());

        var draft = importService.importRecipe(URL, USER_ID);

        assertThat(draft.title()).isEqualTo("Soup");
        assertThat(draft.ingredients().getFirst().name()).isEqualTo("tomato");
        assertThat(draft.ingredients().getFirst().quantity()).isEqualByComparingTo(new BigDecimal("2"));
        assertThat(draft.ingredients().getFirst().rawText()).isEqualTo("2 Tomatoes");
        // "Main Course" maps to dinner; "best soup ever" and "weeknight dinners" aren't tags.
        assertThat(draft.tags()).containsExactly("dinner", "soup", "stew", "vegetarian");
        assertThat(draft.sourceUrl()).isEqualTo("https://www.example.com/soup?id=7");
        assertThat(draft.sourceName()).isEqualTo("example.com");
        assertThat(draft.existingRecipeId()).isNull();
        assertThat(draft.warnings()).containsExactly("2 ingredient lines had no amount");
    }

    @Test
    @DisplayName("an earlier import of the same normalised URL is reported, not blocked")
    void reportsDuplicate() {
        var existing = Recipe.builder().id(UUID.randomUUID()).build();
        when(urlFetcher.fetchHtml(URL)).thenReturn(PAGE);
        stubCatalogue();
        when(recipeRepository.findFirstByUserIdAndSourceUrl(USER_ID, "https://www.example.com/soup?id=7"))
                .thenReturn(Optional.of(existing));

        assertThat(importService.importRecipe(URL, USER_ID).existingRecipeId()).isEqualTo(existing.getId());
    }

    @Test
    @DisplayName("a page without a Recipe is a 422")
    void noRecipe() {
        when(urlFetcher.fetchHtml(URL)).thenReturn("<html><p>news</p></html>");

        assertThatThrownBy(() -> importService.importRecipe(URL, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(422));
    }

    @Test
    @DisplayName("normalise drops only tracking params and the fragment, and keeps encoding")
    void normalise() {
        assertThat(RecipeImportService.normalise(URI.create("HTTPS://Site.com")))
                .isEqualTo("https://site.com/");
        assertThat(RecipeImportService.normalise(URI.create("https://site.com/a%20b?UTM_medium=m&q=1&utm_x=2#top")))
                .isEqualTo("https://site.com/a%20b?q=1");
    }
}
