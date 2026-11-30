package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.GroceryListRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.model.grocery.GroceryList;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCheckRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemDTO;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListDetail;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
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
class GroceryListServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PLAN_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID LIST_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");
    private static final LocalDate MON = LocalDate.of(2026, 10, 12);

    private static final Ingredient ONION = ingredient("onion", "produce", null);
    private static final Ingredient RICE = ingredient("rice", "pantry", null);
    private static final Ingredient FLOUR = ingredient("flour", "pantry", new BigDecimal("0.5"));
    private static final Ingredient SALT = ingredient("salt", "spice", null);

    @Mock
    private GroceryListRepository groceryListRepository;

    @Mock
    private MealPlanRepository mealPlanRepository;

    private GroceryListService service;
    private MealPlan plan;

    @BeforeEach
    void setUp() {
        service = new GroceryListService(groceryListRepository, mealPlanRepository);
        plan = MealPlan.builder().id(PLAN_ID).userId(USER_ID).name("Week").startDate(MON).endDate(MON.plusDays(6))
                .entries(new ArrayList<>()).build();
    }

    private static Ingredient ingredient(String name, String category, BigDecimal gramsPerMl) {
        return Ingredient.builder().id(UUID.randomUUID()).name(name).category(category).gramsPerMl(gramsPerMl).build();
    }

    private static RecipeIngredient line(Ingredient ingredient, String quantity, String unit) {
        return RecipeIngredient.builder().id(UUID.randomUUID()).ingredient(ingredient)
                .quantity(quantity == null ? null : new BigDecimal(quantity)).unit(unit).build();
    }

    private static Recipe recipe(String title, Integer servings, RecipeIngredient... lines) {
        return Recipe.builder().id(UUID.randomUUID()).userId(USER_ID).title(title).servings(servings)
                .recipeIngredients(new ArrayList<>(Arrays.asList(lines))).build();
    }

    private Recipe plan(Recipe recipe, int servingsPlanned) {
        plan.getEntries().add(MealPlanEntry.builder().id(UUID.randomUUID()).mealPlan(plan).recipe(recipe)
                .plannedDate(MON).mealType(MealType.dinner).servingsPlanned(servingsPlanned).build());
        return recipe;
    }

    private GroceryListDetail createFromPlan() {
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, USER_ID)).thenReturn(Optional.of(plan));
        when(groceryListRepository.save(any(GroceryList.class))).thenAnswer(call -> call.getArgument(0));
        return service.createList(new GroceryListCreateRequest(" Groceries ", PLAN_ID), USER_ID);
    }

    private static GroceryItemDTO item(GroceryListDetail detail, String name) {
        return detail.items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("scales each recipe to its planned servings and merges an ingredient across recipes")
    void scalesAndMerges() {
        plan(recipe("Curry", 2, line(ONION, "1", "each")), 4);
        plan(recipe("Soup", 4, line(ONION, "2", null)), 2);

        var detail = createFromPlan();

        assertThat(detail.name()).isEqualTo("Groceries");
        var onion = item(detail, "onion");
        assertThat(onion.quantity()).isEqualByComparingTo("3");
        assertThat(onion.unit()).isEqualTo("each");
        assertThat(onion.category()).isEqualTo("produce");
        assertThat(onion.recipes()).containsExactly("Curry", "Soup");
        assertThat(onion.manual()).isFalse();
    }

    @Test
    @DisplayName("mixed mass units add up in grams, shown as kg from 1000")
    void mixedMassUnits() {
        plan(recipe("Pilaf", 1, line(RICE, "800", "g"), line(RICE, "0.5", "kg")), 1);

        var rice = item(createFromPlan(), "rice");

        assertThat(rice.quantity()).isEqualByComparingTo("1.3");
        assertThat(rice.unit()).isEqualTo("kg");
    }

    @Test
    @DisplayName("a volume line folds into mass when the ingredient's density is known")
    void volumeFoldsIntoMass() {
        plan(recipe("Bread", 1, line(FLOUR, "100", "g"), line(FLOUR, "200", "ml")), 1);

        var detail = createFromPlan();

        assertThat(detail.items()).hasSize(1);
        assertThat(item(detail, "flour").quantity()).isEqualByComparingTo("200");
        assertThat(item(detail, "flour").unit()).isEqualTo("g");
    }

    @Test
    @DisplayName("without a density, mass and volume stay separate lines")
    void noDensityKeepsSeparateLines() {
        plan(recipe("Pilaf", 1, line(RICE, "100", "g"), line(RICE, "1", "cup")), 1);

        assertThat(createFromPlan().items()).extracting(GroceryItemDTO::unit).containsExactlyInAnyOrder("g", "cup");
    }

    @Test
    @DisplayName("lines without a quantity add nothing; an ingredient with none at all has no quantity")
    void missingQuantities() {
        plan(recipe("Curry", 1, line(SALT, null, null), line(ONION, "2", null), line(ONION, null, null)), 1);

        var detail = createFromPlan();

        assertThat(item(detail, "salt").quantity()).isNull();
        assertThat(item(detail, "salt").unit()).isNull();
        assertThat(item(detail, "onion").quantity()).isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("a recipe with no servings count is used as written")
    void noServingsMeansAsWritten() {
        plan(recipe("Curry", null, line(ONION, "2", null)), 6);

        assertThat(item(createFromPlan(), "onion").quantity()).isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("skips recipes the owner can no longer see")
    void skipsUnavailableRecipes() {
        var hidden = recipe("Secret", 1, line(RICE, "100", "g"));
        hidden.setUserId(OTHER_USER_ID);
        plan(hidden, 1);
        plan(recipe("Curry", 1, line(ONION, "1", null)), 1);

        assertThat(createFromPlan().items()).extracting(GroceryItemDTO::name).containsExactly("onion");
    }

    @Test
    @DisplayName("someone else's meal plan is a 404 and nothing is saved")
    void otherUsersPlanIs404() {
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createList(new GroceryListCreateRequest("x", PLAN_ID), USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(groceryListRepository, never()).save(any());
    }

    @Test
    @DisplayName("rebuild picks up plan changes, keeps manual items and carries ticks over")
    void rebuildKeepsManualItemsAndTicks() {
        var curry = plan(recipe("Curry", 1, line(ONION, "1", null), line(RICE, "100", "g")), 1);
        var list = GroceryList.builder().id(LIST_ID).userId(USER_ID).mealPlan(plan).name("Week").build();
        GroceryListService.generate(plan, USER_ID).forEach(i -> {
            i.setGroceryList(list);
            i.setChecked(i.getIngredient() == ONION);
            list.getItems().add(i);
        });
        when(groceryListRepository.findByIdAndUserId(LIST_ID, USER_ID)).thenReturn(Optional.of(list));
        service.addItem(LIST_ID, new GroceryItemCreateRequest("paper towels", null, " "), USER_ID);

        curry.getRecipeIngredients().add(line(FLOUR, "50", "g"));
        var detail = service.rebuild(LIST_ID, USER_ID);

        assertThat(detail.items()).extracting(GroceryItemDTO::name)
                .containsExactly("flour", "onion", "paper towels", "rice");
        assertThat(item(detail, "onion").checked()).isTrue();
        assertThat(item(detail, "rice").checked()).isFalse();
        assertThat(item(detail, "paper towels").manual()).isTrue();
        assertThat(item(detail, "paper towels").unit()).isNull();
        assertThat(item(detail, "paper towels").category()).isEqualTo("other");
    }

    @Test
    @DisplayName("rebuild is a 409 once the list's meal plan is deleted")
    void rebuildWithoutPlanIs409() {
        var list = GroceryList.builder().id(LIST_ID).userId(USER_ID).name("From a deleted plan").build();
        when(groceryListRepository.findByIdAndUserId(LIST_ID, USER_ID)).thenReturn(Optional.of(list));

        assertThatThrownBy(() -> service.rebuild(LIST_ID, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("ticking an item from another list is a 404")
    void checkUnknownItemIs404() {
        var list = GroceryList.builder().id(LIST_ID).userId(USER_ID).name("Week").build();
        when(groceryListRepository.findByIdAndUserId(LIST_ID, USER_ID)).thenReturn(Optional.of(list));

        assertThatThrownBy(() -> service.checkItem(LIST_ID, UUID.randomUUID(), new GroceryItemCheckRequest(true), USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
