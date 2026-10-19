package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryUpdateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Recipe;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MealPlanServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PLAN_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID ENTRY_ID = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID RECIPE_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final LocalDate MON = LocalDate.of(2026, 10, 12);
    private static final LocalDate SUN = MON.plusDays(6);

    @Mock
    private MealPlanRepository mealPlanRepository;

    @Mock
    private RecipeRepository recipeRepository;

    private MealPlanService service;
    private MealPlan plan;

    @BeforeEach
    void setUp() {
        service = new MealPlanService(mealPlanRepository, recipeRepository);
        plan = MealPlan.builder().id(PLAN_ID).userId(USER_ID).name("Week").startDate(MON).endDate(SUN)
                .entries(new ArrayList<>()).build();
    }

    private void ownsPlan() {
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, USER_ID)).thenReturn(Optional.of(plan));
    }

    private static Recipe recipe(UUID ownerId, boolean published, Integer servings) {
        return Recipe.builder().id(RECIPE_ID).userId(ownerId).title("Jollof Rice")
                .published(published).servings(servings).build();
    }

    private MealPlanEntry addStoredEntry(LocalDate date, Recipe recipe) {
        var entry = MealPlanEntry.builder().id(ENTRY_ID).mealPlan(plan).recipe(recipe)
                .plannedDate(date).mealType(MealType.dinner).servingsPlanned(2).build();
        plan.getEntries().add(entry);
        return entry;
    }

    private static MealPlanEntryCreateRequest addRequest(LocalDate date, Integer servings) {
        return new MealPlanEntryCreateRequest(RECIPE_ID, date, MealType.lunch, servings, null);
    }

    private static void assertStatus(Runnable call, HttpStatus status) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(status));
    }

    @Test
    @DisplayName("someone else's plan (or a missing one) is a 404 on every route, never a 403")
    void notOwnedIs404() {
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, OTHER_USER_ID)).thenReturn(Optional.empty());
        var planRequest = new MealPlanRequest("x", MON, SUN);

        assertStatus(() -> service.getPlan(PLAN_ID, OTHER_USER_ID), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.updatePlan(PLAN_ID, planRequest, OTHER_USER_ID), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.deletePlan(PLAN_ID, OTHER_USER_ID), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.addEntry(PLAN_ID, addRequest(MON, null), OTHER_USER_ID), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.removeEntry(PLAN_ID, ENTRY_ID, OTHER_USER_ID), HttpStatus.NOT_FOUND);
        verify(mealPlanRepository, never()).delete(any());
    }

    @Test
    @DisplayName("an entry id from another plan is a 404")
    void entryFromAnotherPlanIs404() {
        ownsPlan();
        var request = new MealPlanEntryUpdateRequest(MON, MealType.dinner, 2, null);

        assertStatus(() -> service.updateEntry(PLAN_ID, UUID.randomUUID(), request, USER_ID), HttpStatus.NOT_FOUND);
        assertStatus(() -> service.removeEntry(PLAN_ID, UUID.randomUUID(), USER_ID), HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("adding a recipe the caller can't see is a 404")
    void invisibleRecipeIs404() {
        ownsPlan();
        when(recipeRepository.findById(RECIPE_ID)).thenReturn(Optional.of(recipe(OTHER_USER_ID, false, 4)));

        assertStatus(() -> service.addEntry(PLAN_ID, addRequest(MON, null), USER_ID), HttpStatus.NOT_FOUND);
        assertThat(plan.getEntries()).isEmpty();
    }

    @Test
    @DisplayName("a planned date outside the plan's range is a 400, on add and on update")
    void dateOutsideRangeIs400() {
        ownsPlan();
        addStoredEntry(MON, recipe(USER_ID, false, 2));

        assertStatus(() -> service.addEntry(PLAN_ID, addRequest(SUN.plusDays(1), null), USER_ID),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.updateEntry(PLAN_ID, ENTRY_ID,
                new MealPlanEntryUpdateRequest(MON.minusDays(1), MealType.dinner, 2, null), USER_ID),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("shrinking a plan so an entry would fall outside it is a 409 and changes nothing")
    void shrinkWithEntriesIs409() {
        ownsPlan();
        addStoredEntry(SUN, recipe(USER_ID, false, 2));

        assertStatus(() -> service.updatePlan(PLAN_ID, new MealPlanRequest("Shorter", MON, SUN.minusDays(1)), USER_ID),
                HttpStatus.CONFLICT);
        assertThat(plan.getEndDate()).isEqualTo(SUN);
        assertThat(plan.getEntries()).hasSize(1);
    }

    @Test
    @DisplayName("shrinking is fine when every entry still fits")
    void shrinkAroundEntriesIsAllowed() {
        ownsPlan();
        addStoredEntry(MON, recipe(USER_ID, false, 2));

        var detail = service.updatePlan(PLAN_ID, new MealPlanRequest("Shorter", MON, MON.plusDays(2)), USER_ID);

        assertThat(detail.endDate()).isEqualTo(MON.plusDays(2));
        assertThat(detail.name()).isEqualTo("Shorter");
    }

    @Test
    @DisplayName("a plan may span 31 days but not 32")
    void thirtyOneDayCap() {
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> inv.getArgument(0));

        service.createPlan(new MealPlanRequest("Month", MON, MON.plusDays(30)), USER_ID);
        assertStatus(() -> service.createPlan(new MealPlanRequest("Too long", MON, MON.plusDays(31)), USER_ID),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("an end date before the start date is a 400; a one-day plan is fine")
    void endBeforeStartIs400() {
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> inv.getArgument(0));

        service.createPlan(new MealPlanRequest("One day", MON, MON), USER_ID);
        assertStatus(() -> service.createPlan(new MealPlanRequest("Backwards", MON, MON.minusDays(1)), USER_ID),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("servings default to the recipe's servings, or 1 when the recipe has none")
    void servingsDefault() {
        ownsPlan();
        when(recipeRepository.findById(RECIPE_ID))
                .thenReturn(Optional.of(recipe(USER_ID, false, 4)))
                .thenReturn(Optional.of(recipe(USER_ID, false, null)))
                .thenReturn(Optional.of(recipe(USER_ID, false, 4)));

        assertThat(service.addEntry(PLAN_ID, addRequest(MON, null), USER_ID).servings()).isEqualTo(4);
        assertThat(service.addEntry(PLAN_ID, addRequest(MON, null), USER_ID).servings()).isEqualTo(1);
        assertThat(service.addEntry(PLAN_ID, addRequest(MON, 6), USER_ID).servings()).isEqualTo(6);
        assertThat(plan.getEntries()).hasSize(3);
    }

    @Test
    @DisplayName("a published recipe from someone else can be planned")
    void publishedRecipeCanBeAdded() {
        ownsPlan();
        when(recipeRepository.findById(RECIPE_ID)).thenReturn(Optional.of(recipe(OTHER_USER_ID, true, 2)));

        var entry = service.addEntry(PLAN_ID, addRequest(MON, null), USER_ID);

        assertThat(entry.available()).isTrue();
        assertThat(entry.recipeId()).isEqualTo(RECIPE_ID);
        assertThat(entry.recipeTitle()).isEqualTo("Jollof Rice");
        assertThat(entry.mealType()).isEqualTo(MealType.lunch);
    }

    @Test
    @DisplayName("an entry whose recipe was unpublished hides the recipe's id and title")
    void unavailableEntryHidesRecipe() {
        ownsPlan();
        addStoredEntry(MON, recipe(OTHER_USER_ID, false, 2));

        var entry = service.getPlan(PLAN_ID, USER_ID).entries().getFirst();

        assertThat(entry.available()).isFalse();
        assertThat(entry.recipeId()).isNull();
        assertThat(entry.recipeTitle()).isNull();
        assertThat(entry.id()).isEqualTo(ENTRY_ID);
    }

    @Test
    @DisplayName("updating an entry keeps its id and changes the editable fields")
    void updateEntryKeepsId() {
        ownsPlan();
        var stored = addStoredEntry(MON, recipe(USER_ID, false, 2));

        var updated = service.updateEntry(PLAN_ID, ENTRY_ID,
                new MealPlanEntryUpdateRequest(SUN, MealType.breakfast, 3, "double batch"), USER_ID);

        assertThat(updated.id()).isEqualTo(ENTRY_ID);
        assertThat(stored.getPlannedDate()).isEqualTo(SUN);
        assertThat(updated.mealType()).isEqualTo(MealType.breakfast);
        assertThat(updated.servings()).isEqualTo(3);
        assertThat(updated.notes()).isEqualTo("double batch");
    }

    @Test
    @DisplayName("removing an entry drops it from its plan")
    void removeEntry() {
        ownsPlan();
        addStoredEntry(MON, recipe(USER_ID, false, 2));

        service.removeEntry(PLAN_ID, ENTRY_ID, USER_ID);

        assertThat(plan.getEntries()).isEmpty();
    }

    @Test
    @DisplayName("the list reports each plan's entry count")
    void listCountsEntries() {
        addStoredEntry(MON, recipe(USER_ID, false, 2));
        when(mealPlanRepository.findByUserIdOrderByStartDateDescCreatedAtDesc(USER_ID)).thenReturn(List.of(plan));

        assertThat(service.listPlans(USER_ID)).singleElement()
                .satisfies(summary -> assertThat(summary.entryCount()).isEqualTo(1));
    }
}
