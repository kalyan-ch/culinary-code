package com.wb.culinaryCode.dao.spec;

import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeSourceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs titleContains against a real (H2) query rather than mocks, because what matters here is
 * the SQL it produces: case folding, substring matching and LIKE-wildcard escaping.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RecipeTitleSearchTest {

    @Autowired
    private RecipeRepository recipes;

    @BeforeEach
    void seed() {
        for (var title : List.of("Butter Chicken", "Chicken Tikka", "Caprese Salad", "50% Rye Bread", "Rye_Toast")) {
            recipes.save(Recipe.builder()
                    .userId(UUID.randomUUID())
                    .title(title)
                    .sourceType(RecipeSourceType.manual)
                    .published(true)
                    .build());
        }
    }

    private List<String> search(String q) {
        return recipes.findAll(RecipeSpecifications.titleContains(q)).stream()
                .map(Recipe::getTitle).sorted().toList();
    }

    @Test
    @DisplayName("matches a substring anywhere in the title, ignoring case")
    void substringIgnoringCase() {
        assertThat(search("CHICK")).containsExactly("Butter Chicken", "Chicken Tikka");
    }

    @Test
    @DisplayName("trims surrounding whitespace")
    void trims() {
        assertThat(search("  salad ")).containsExactly("Caprese Salad");
    }

    @Test
    @DisplayName("treats % and _ as literal characters, not wildcards")
    void escapesWildcards() {
        assertThat(search("%")).containsExactly("50% Rye Bread");
        assertThat(search("_")).containsExactly("Rye_Toast");
    }

    @Test
    @DisplayName("blank or null q applies no filter")
    void blankIsNoFilter() {
        assertThat(search(null)).hasSize(5);
        assertThat(search("   ")).hasSize(5);
    }
}
