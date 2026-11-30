package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryDTO;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeSourceType;
import com.wb.culinaryCode.model.recipe.Tag;
import com.wb.culinaryCode.service.MealPlanService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Runs against H2 rather than mocks: the mappings must load, and the API must list meal types
 * breakfast→snack even though H2 sorts the enum column alphabetically (dinner before lunch).
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class MealPlanRepositoryTest {

    private static final LocalDate MON = LocalDate.of(2026, 10, 12);

    @Autowired
    private MealPlanRepository plans;

    @Autowired
    private RecipeRepository recipes;

    @Autowired
    private MealPlanService service;

    @Autowired
    private TagRepository tags;

    @Autowired
    private EntityManager em;

    private Recipe recipe(UUID owner, String title, Integer prep, Integer cook, Tag... recipeTags) {
        return recipes.save(Recipe.builder().userId(owner).title(title).prepTimeMinutes(prep).cookTimeMinutes(cook)
                .sourceType(RecipeSourceType.manual).tags(Set.of(recipeTags)).build());
    }

    @Test
    @DisplayName("entries come back ordered by date, then breakfast < lunch < dinner < snack")
    void entriesInGridOrder() {
        var owner = UUID.randomUUID();
        var recipe = recipes.save(Recipe.builder().userId(owner).title("Toast")
                .sourceType(RecipeSourceType.manual).build());
        var plan = MealPlan.builder().userId(owner).name("Week").startDate(MON).endDate(MON.plusDays(6)).build();
        // Scrambled so neither insertion order nor alphabetical order would pass.
        for (var slot : new Object[][]{{1, MealType.breakfast}, {0, MealType.snack}, {0, MealType.lunch},
                {0, MealType.dinner}, {0, MealType.breakfast}}) {
            plan.getEntries().add(MealPlanEntry.builder().mealPlan(plan).recipe(recipe)
                    .plannedDate(MON.plusDays((int) slot[0])).mealType((MealType) slot[1]).servingsPlanned(1).build());
        }
        var id = plans.saveAndFlush(plan).getId();
        em.clear();

        assertThat(service.getPlan(id, owner).entries())
                .extracting(MealPlanEntryDTO::plannedDate, MealPlanEntryDTO::mealType)
                .containsExactly(
                        tuple(MON, MealType.breakfast),
                        tuple(MON, MealType.lunch),
                        tuple(MON, MealType.dinner),
                        tuple(MON, MealType.snack),
                        tuple(MON.plusDays(1), MealType.breakfast));
    }

    @Test
    @DisplayName("an added entry is persisted and returned with its generated id")
    void addEntryAssignsId() {
        var owner = UUID.randomUUID();
        var recipe = recipes.save(Recipe.builder().userId(owner).title("Toast").servings(3)
                .sourceType(RecipeSourceType.manual).build());
        var planId = plans.save(MealPlan.builder().userId(owner).name("Week").startDate(MON).endDate(MON).build()).getId();

        var entry = service.addEntry(planId,
                new MealPlanEntryCreateRequest(recipe.getId(), MON, MealType.lunch, null, null), owner);
        em.clear();

        assertThat(entry.id()).isNotNull();
        assertThat(service.getPlan(planId, owner).entries()).singleElement()
                .satisfies(stored -> {
                    assertThat(stored.id()).isEqualTo(entry.id());
                    assertThat(stored.servings()).isEqualTo(3);
                });
    }

    @Test
    @DisplayName("lookup by id and owner is empty for someone else's plan; the list is newest first")
    void ownerScopedQueries() {
        var owner = UUID.randomUUID();
        var older = plans.save(MealPlan.builder().userId(owner).name("Old").startDate(MON).endDate(MON).build());
        plans.save(MealPlan.builder().userId(owner).name("New").startDate(MON.plusDays(7)).endDate(MON.plusDays(7)).build());

        assertThat(plans.findByIdAndUserId(older.getId(), UUID.randomUUID())).isEmpty();
        assertThat(plans.findByIdAndUserId(older.getId(), owner)).isPresent();
        assertThat(plans.findByUserIdOrderByStartDateDescCreatedAtDesc(owner))
                .extracting(MealPlan::getName).containsExactly("New", "Old");
    }

    @Test
    @DisplayName("fill: maxTotalTime and hasTag run as one query and the meal-type pools still see every tag")
    void fillFiltersAgainstRealQuery() {
        var owner = UUID.randomUUID();
        var quick = tags.save(Tag.builder().name("quick").build());
        var breakfast = tags.save(Tag.builder().name("breakfast").build());
        recipe(owner, "Eggs", 5, 5, quick, breakfast);
        recipe(owner, "Oats", null, 10, quick, breakfast);
        recipe(owner, "Slow Porridge", 10, 50, quick, breakfast);
        recipe(owner, "Toast", 2, 3, breakfast);
        recipe(UUID.randomUUID(), "Someone else's", 1, 1, quick, breakfast);
        recipes.flush();
        // total_time_minutes is a STORED generated column in Postgres. H2's schema comes from the
        // entity, where it is read-only, so it would stay NULL; compute it the same way here.
        em.createNativeQuery("UPDATE recipes SET total_time_minutes = COALESCE(prep_time_minutes, 0) + "
                + "COALESCE(cook_time_minutes, 0)").executeUpdate();
        em.clear();
        var planId = plans.save(MealPlan.builder().userId(owner).name("Week").startDate(MON)
                .endDate(MON.plusDays(2)).build()).getId();

        var result = service.fillPlan(planId, new MealPlanFillRequest(List.of(MealType.breakfast), null, null,
                null, "QUICK", null, 10, null, null, null, null, null), owner);
        em.clear();

        assertThat(result.added()).isEqualTo(2);
        assertThat(result.unfilled()).extracting(slot -> slot.plannedDate()).containsExactly(MON.plusDays(2));
        assertThat(service.getPlan(planId, owner).entries())
                .extracting(MealPlanEntryDTO::recipeTitle).containsExactlyInAnyOrder("Eggs", "Oats")
                .allSatisfy(title -> assertThat(title).isNotNull());
    }

    @Test
    @DisplayName("fill: own recipes only by default; includePublished adds published ones; cuisine narrows")
    void fillOwnershipAndCuisine() {
        var owner = UUID.randomUUID();
        var other = UUID.randomUUID();
        recipes.save(Recipe.builder().userId(owner).title("Mine").cuisine("Italian").sourceType(RecipeSourceType.manual).build());
        recipes.save(Recipe.builder().userId(other).title("Shared").cuisine("Italian").published(true)
                .sourceType(RecipeSourceType.manual).build());
        recipes.save(Recipe.builder().userId(other).title("Private").cuisine("Italian").sourceType(RecipeSourceType.manual).build());
        recipes.save(Recipe.builder().userId(owner).title("Thai").cuisine("Thai").sourceType(RecipeSourceType.manual).build());
        var planId = plans.save(MealPlan.builder().userId(owner).name("Week").startDate(MON)
                .endDate(MON.plusDays(3)).build()).getId();
        recipes.flush();
        em.clear();

        service.fillPlan(planId, new MealPlanFillRequest(null, MON, MON.plusDays(1), null, null, "Italian", null, null, null, null, null, null), owner);
        service.fillPlan(planId, new MealPlanFillRequest(null, MON.plusDays(2), MON.plusDays(3), true, null, "Italian", null, null, null, null, null, null), owner);
        em.clear();

        assertThat(service.getPlan(planId, owner).entries())
                .extracting(MealPlanEntryDTO::plannedDate, MealPlanEntryDTO::recipeTitle)
                .containsExactly(tuple(MON, "Mine"), tuple(MON.plusDays(2), "Shared"));
    }
}
