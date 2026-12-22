package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryUpdateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillResult;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSlot;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.NutrientMiss;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.OffTargetDay;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import com.wb.culinaryCode.model.recipe.Tag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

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
        service = new MealPlanService(mealPlanRepository, recipeRepository, new Random(42));
        plan = MealPlan.builder().id(PLAN_ID).userId(USER_ID).name("Week").startDate(MON).endDate(SUN)
                .entries(new ArrayList<>()).build();
    }

    private void ownsPlan() {
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, USER_ID)).thenReturn(Optional.of(plan));
    }

    @SuppressWarnings("unchecked")
    private void candidates(Recipe... recipes) {
        when(recipeRepository.findAll(any(Specification.class))).thenReturn(List.of(recipes));
    }

    private static Recipe tagged(String title, String... tags) {
        return Recipe.builder().id(UUID.randomUUID()).userId(USER_ID).title(title).servings(2)
                .tags(Set.of(tags).stream().map(name -> Tag.builder().name(name).build()).collect(Collectors.toSet()))
                .build();
    }

    private static MealPlanFillRequest fill(List<MealType> mealTypes, LocalDate from, LocalDate to) {
        return new MealPlanFillRequest(mealTypes, from, to, null, null, null, null, null, null, null, null, null);
    }

    /** One serving of {@code kcal} calories: food at 100 kcal/100 g, so grams equal kcal. */
    private static Recipe withKcal(Recipe recipe, int kcal) {
        var food = Ingredient.builder().name("food").defaultUnit("g").kcal(new BigDecimal("100")).build();
        recipe.setServings(1);
        recipe.setRecipeIngredients(List.of(RecipeIngredient.builder().ingredient(food)
                .quantity(BigDecimal.valueOf(kcal)).unit("g").build()));
        return recipe;
    }

    private static MealPlanFillRequest target(List<MealType> mealTypes, LocalDate from, LocalDate to, int kcal) {
        return new MealPlanFillRequest(mealTypes, from, to, null, null, null, null, kcal, null, null, null, null);
    }

    /** One serving with {@code protein} g protein and {@code fibre} g fibre: food that is all protein, or all fibre. */
    private static Recipe withMacros(Recipe recipe, int protein, int fibre) {
        var lean = Ingredient.builder().name("lean").defaultUnit("g").kcal(new BigDecimal("400"))
                .proteinG(new BigDecimal("100")).build();
        var bran = Ingredient.builder().name("bran").defaultUnit("g").kcal(new BigDecimal("200"))
                .fibreG(new BigDecimal("100")).build();
        recipe.setServings(1);
        recipe.setRecipeIngredients(List.of(
                RecipeIngredient.builder().ingredient(lean).quantity(BigDecimal.valueOf(protein)).unit("g").build(),
                RecipeIngredient.builder().ingredient(bran).quantity(BigDecimal.valueOf(fibre)).unit("g").build()));
        return recipe;
    }

    private static MealPlanFillRequest macros(List<MealType> mealTypes, LocalDate from, LocalDate to,
                                              Integer protein, Integer fibre) {
        return new MealPlanFillRequest(mealTypes, from, to, null, null, null, null, null, protein, null, fibre, null);
    }

    /** Recipe title per filled slot, in slot order. */
    private List<String> filledTitles() {
        return plan.getEntries().stream()
                .sorted(Comparator.comparing(MealPlanEntry::getPlannedDate).thenComparing(MealPlanEntry::getMealType))
                .map(entry -> entry.getRecipe().getTitle()).toList();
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
        assertStatus(() -> service.fillPlan(PLAN_ID, MealPlanFillRequest.DEFAULTS, OTHER_USER_ID), HttpStatus.NOT_FOUND);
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
    @DisplayName("a plan may span 26 weeks (182 days) but not 183")
    void twentySixWeekCap() {
        when(mealPlanRepository.save(any(MealPlan.class))).thenAnswer(inv -> inv.getArgument(0));

        service.createPlan(new MealPlanRequest("Half a year", MON, MON.plusDays(181)), USER_ID);
        assertStatus(() -> service.createPlan(new MealPlanRequest("Too long", MON, MON.plusDays(182)), USER_ID),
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
        assertThat(entry.nutrition()).isNull();
        assertThat(entry.id()).isEqualTo(ENTRY_ID);
    }

    @Test
    @DisplayName("an available entry carries one serving's nutrition")
    void availableEntryHasNutrition() {
        ownsPlan();
        var recipe = recipe(USER_ID, false, 2);
        var flour = Ingredient.builder().name("flour").defaultUnit("g").kcal(new BigDecimal("364")).build();
        recipe.setRecipeIngredients(List.of(RecipeIngredient.builder().ingredient(flour)
                .quantity(new BigDecimal("100")).unit("g").build()));
        addStoredEntry(MON, recipe);

        var nutrition = service.getPlan(PLAN_ID, USER_ID).entries().getFirst().nutrition();

        assertThat(nutrition.complete()).isTrue();
        assertThat(nutrition.perServing().kcal()).isEqualByComparingTo("182");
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

    @Test
    @DisplayName("fill: only empty slots get an entry; existing entries are left alone")
    void fillOnlyEmptySlots() {
        ownsPlan();
        var stored = addStoredEntry(MON, recipe(USER_ID, false, 2));
        candidates(tagged("A"), tagged("B"), tagged("C"), tagged("D"), tagged("E"), tagged("F"), tagged("G"));

        var result = service.fillPlan(PLAN_ID, MealPlanFillRequest.DEFAULTS, USER_ID);

        assertThat(result.added()).isEqualTo(6);
        assertThat(result.unfilled()).isEmpty();
        assertThat(plan.getEntries()).hasSize(7).first().isSameAs(stored);
        assertThat(plan.getEntries()).filteredOn(entry -> entry.getPlannedDate().equals(MON)).containsExactly(stored);
        assertThat(plan.getEntries()).allSatisfy(entry -> assertThat(entry.getMealType()).isEqualTo(MealType.dinner));
        assertThat(plan.getEntries().getLast().getServingsPlanned()).isEqualTo(2);
        assertThat(plan.getEntries().getLast().getNotes()).isNull();
        verify(mealPlanRepository).flush();
    }

    @Test
    @DisplayName("fill: meal-type pools come from tags; untagged recipes are dinners, course-only ones are never used")
    void fillPoolsFollowTags() {
        ownsPlan();
        candidates(tagged("Brunch Hash", "brunch"), tagged("Porridge", "Breakfast", "quick"),
                tagged("Wrap", "lunch"), tagged("Nuts", "snack"), tagged("Stew", "dinner", "side"),
                tagged("Curry", "vegan"), tagged("Pie", "dessert"), tagged("Gravy", "sauce"));
        var allTypes = List.of(MealType.values());

        service.fillPlan(PLAN_ID, fill(allTypes, MON, MON.plusDays(1)), USER_ID);

        var byType = plan.getEntries().stream().collect(Collectors.groupingBy(MealPlanEntry::getMealType,
                Collectors.mapping(entry -> entry.getRecipe().getTitle(), Collectors.toSet())));
        assertThat(byType.get(MealType.breakfast)).isSubsetOf("Brunch Hash", "Porridge");
        assertThat(byType.get(MealType.lunch)).isSubsetOf("Brunch Hash", "Wrap");
        assertThat(byType.get(MealType.snack)).containsExactly("Nuts");
        assertThat(byType.get(MealType.dinner)).containsExactlyInAnyOrder("Stew", "Curry");
        assertThat(filledTitles()).doesNotContain("Pie", "Gravy");
    }

    @Test
    @DisplayName("fill: no recipe is used twice, including ones already in the plan; gaps are reported in slot order")
    void fillNoRepeatsAndOrderedGaps() {
        ownsPlan();
        var existing = recipe(USER_ID, false, 2);
        addStoredEntry(MON, existing);
        candidates(existing, tagged("A"), tagged("Toast", "breakfast"));

        // Listed dinner-first on purpose: slots still go breakfast before dinner.
        var result = service.fillPlan(PLAN_ID, fill(List.of(MealType.dinner, MealType.breakfast), MON, MON.plusDays(2)),
                USER_ID);

        assertThat(filledTitles()).containsExactly("Toast", "Jollof Rice", "A");
        assertThat(result.added()).isEqualTo(2);
        assertThat(result.unfilled()).containsExactly(
                new MealPlanSlot(MON.plusDays(1), MealType.breakfast),
                new MealPlanSlot(MON.plusDays(2), MealType.breakfast),
                new MealPlanSlot(MON.plusDays(2), MealType.dinner));
    }

    @Test
    @DisplayName("fill: from/to limit which dates are filled")
    void fillRespectsRange() {
        ownsPlan();
        candidates(tagged("A"), tagged("B"), tagged("C"));

        var result = service.fillPlan(PLAN_ID, fill(List.of(MealType.dinner), MON.plusDays(2), MON.plusDays(3)), USER_ID);

        assertThat(result.added()).isEqualTo(2);
        assertThat(plan.getEntries()).extracting(MealPlanEntry::getPlannedDate)
                .containsExactly(MON.plusDays(2), MON.plusDays(3));
    }

    @Test
    @DisplayName("fill: nothing to pick from adds nothing and lists every slot")
    void fillEmptyPool() {
        ownsPlan();
        candidates();

        var result = service.fillPlan(PLAN_ID, fill(List.of(MealType.lunch), SUN, SUN), USER_ID);

        assertThat(result).isEqualTo(new MealPlanFillResult(0, List.of(new MealPlanSlot(SUN, MealType.lunch)), 0, List.of()));
        assertThat(plan.getEntries()).isEmpty();
    }

    @Test
    @DisplayName("fill: from/to outside the plan, or to before from, is a 400 and adds nothing")
    void fillRangeOutsidePlanIs400() {
        ownsPlan();

        assertStatus(() -> service.fillPlan(PLAN_ID, fill(List.of(MealType.dinner), MON.minusDays(1), null), USER_ID),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.fillPlan(PLAN_ID, fill(List.of(MealType.dinner), null, SUN.plusDays(1)), USER_ID),
                HttpStatus.BAD_REQUEST);
        assertStatus(() -> service.fillPlan(PLAN_ID, fill(List.of(MealType.dinner), SUN, MON), USER_ID),
                HttpStatus.BAD_REQUEST);
        assertThat(plan.getEntries()).isEmpty();
    }

    @Test
    @DisplayName("fill: a seeded random generator gives a known, repeatable result")
    void fillSeededIsDeterministic() {
        ownsPlan();
        candidates(tagged("A"), tagged("B"), tagged("C"), tagged("D"), tagged("E"), tagged("F"), tagged("G"));

        service.fillPlan(PLAN_ID, fill(List.of(MealType.dinner), MON, MON.plusDays(4)), USER_ID);

        assertThat(filledTitles()).containsExactly("B", "E", "F", "A", "C");
    }

    @Test
    @DisplayName("fill: with a calorie target and a pool that allows it, every day lands within ±10%")
    void fillLandsNearTarget() {
        ownsPlan();
        candidates(withKcal(tagged("L200", "lunch"), 200), withKcal(tagged("L350", "lunch"), 350),
                withKcal(tagged("L500", "lunch"), 500), withKcal(tagged("L650", "lunch"), 650),
                withKcal(tagged("D300"), 300), withKcal(tagged("D450"), 450), withKcal(tagged("D600"), 600),
                withKcal(tagged("D750"), 750), withKcal(tagged("D900"), 900));

        var result = service.fillPlan(PLAN_ID, target(List.of(MealType.lunch, MealType.dinner), MON, MON.plusDays(2), 1000),
                USER_ID);

        assertThat(result.added()).isEqualTo(6);
        assertThat(result.offTarget()).isEmpty();
        assertThat(result.excludedIncomplete()).isZero();
        var perDay = plan.getEntries().stream().collect(Collectors.groupingBy(MealPlanEntry::getPlannedDate,
                Collectors.summingInt(entry -> NutritionCalculator.forEntry(entry.getRecipe()).perServing().kcal().intValue())));
        assertThat(perDay.values()).hasSize(3).allSatisfy(kcal -> assertThat(kcal).isBetween(900, 1100));
    }

    @Test
    @DisplayName("fill: with a target, incomplete or serving-less recipes are left out and counted")
    void fillTargetExcludesIncomplete() {
        ownsPlan();
        var noServings = withKcal(tagged("No servings"), 500);
        noServings.setServings(null);
        candidates(withKcal(tagged("Complete"), 500), tagged("No ingredients"), noServings);

        var result = service.fillPlan(PLAN_ID, target(List.of(MealType.dinner), MON, MON.plusDays(1), 500), USER_ID);

        assertThat(result.excludedIncomplete()).isEqualTo(2);
        assertThat(filledTitles()).containsExactly("Complete");
        assertThat(result.unfilled()).containsExactly(new MealPlanSlot(MON.plusDays(1), MealType.dinner));
    }

    @Test
    @DisplayName("fill: an impossible target is reported per day, counting the day's existing entries")
    void fillImpossibleTargetIsOffTarget() {
        ownsPlan();
        addStoredEntry(MON, withKcal(recipe(USER_ID, false, 1), 300));
        candidates(withKcal(tagged("Wrap", "lunch"), 500));

        var result = service.fillPlan(PLAN_ID, target(List.of(MealType.lunch), MON, MON, 5000), USER_ID);

        assertThat(result.added()).isEqualTo(1);
        assertThat(result.offTarget()).containsExactly(new OffTargetDay(MON, List.of(new NutrientMiss("kcal", 800, 5000))));
    }

    @Test
    @DisplayName("fill: aims at protein and fibre targets together")
    void fillAimsAtSeveralTargets() {
        ownsPlan();
        candidates(withMacros(tagged("Steak", "lunch", "dinner"), 60, 0), withMacros(tagged("Chicken", "lunch", "dinner"), 40, 2),
                withMacros(tagged("Lentils", "lunch", "dinner"), 25, 15), withMacros(tagged("Beans", "lunch", "dinner"), 20, 12),
                withMacros(tagged("Salad", "lunch", "dinner"), 5, 8), withMacros(tagged("Rice", "lunch", "dinner"), 5, 1));

        var result = service.fillPlan(PLAN_ID, macros(List.of(MealType.lunch, MealType.dinner), MON, MON, 45, 27), USER_ID);

        // Lentils + Beans is the only pair within 10% of both: 45 g protein, 27 g fibre.
        assertThat(result.offTarget()).isEmpty();
        assertThat(result.excludedIncomplete()).isZero();
        assertThat(plan.getEntries()).extracting(entry -> entry.getRecipe().getTitle())
                .containsExactlyInAnyOrder("Lentils", "Beans");
    }

    @Test
    @DisplayName("fill: a day reports only the targets it missed, with the amount it reached")
    void fillReportsEachMissedTarget() {
        ownsPlan();
        candidates(withMacros(tagged("Steak"), 60, 0));

        var result = service.fillPlan(PLAN_ID, macros(List.of(MealType.dinner), MON, MON, 60, 30), USER_ID);

        assertThat(result.offTarget()).containsExactly(new OffTargetDay(MON, List.of(new NutrientMiss("fibreG", 0, 30))));
    }
}
