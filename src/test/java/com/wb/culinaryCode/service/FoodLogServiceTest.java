package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.EatenRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogRequest;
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
class FoodLogServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID PLAN_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID ENTRY_ID = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);

    @Mock
    private FoodLogRepository foodLogRepository;

    @Mock
    private RecipeRepository recipeRepository;

    @Mock
    private MealPlanRepository mealPlanRepository;

    private FoodLogService service;

    @BeforeEach
    void setUp() {
        service = new FoodLogService(foodLogRepository, recipeRepository, mealPlanRepository);
    }

    private void saveReturnsInput() {
        when(foodLogRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    /** 400 g of a 150 kcal, 10 g protein per 100 g food, in two servings: 300 kcal and 20 g protein each. */
    private static Recipe recipe(UUID owner) {
        var food = Ingredient.builder().name("food").defaultUnit("g").kcal(new BigDecimal("150"))
                .proteinG(new BigDecimal("10")).build();
        var recipe = Recipe.builder().id(UUID.randomUUID()).userId(owner).title("Dal").servings(2).build();
        recipe.setRecipeIngredients(List.of(RecipeIngredient.builder().ingredient(food)
                .quantity(new BigDecimal("400")).unit("g").build()));
        return recipe;
    }

    @Test
    @DisplayName("log a recipe: per-serving nutrition × servings is copied into the entry")
    void logRecipeSnapshotsNutrition() {
        var recipe = recipe(USER_ID);
        when(recipeRepository.findById(recipe.getId())).thenReturn(Optional.of(recipe));
        saveReturnsInput();

        var logged = service.log(new FoodLogRequest(DAY, MealType.lunch, recipe.getId(), new BigDecimal("1.5"),
                null, null), USER_ID);

        assertThat(logged.name()).isEqualTo("Dal");
        assertThat(logged.kcal()).isEqualByComparingTo("450");
        assertThat(logged.proteinG()).isEqualByComparingTo("30.0");
        assertThat(logged.complete()).isTrue();
    }

    @Test
    @DisplayName("log a recipe with a line it can't count: logged, but marked incomplete")
    void logPartialRecipe() {
        var recipe = recipe(USER_ID);
        var unknown = Ingredient.builder().name("mystery").defaultUnit("g").build();
        recipe.setRecipeIngredients(List.of(recipe.getRecipeIngredients().getFirst(),
                RecipeIngredient.builder().ingredient(unknown).quantity(BigDecimal.ONE).unit("g").build()));
        when(recipeRepository.findById(recipe.getId())).thenReturn(Optional.of(recipe));
        saveReturnsInput();

        var logged = service.log(new FoodLogRequest(DAY, MealType.lunch, recipe.getId(), null, null, null), USER_ID);

        assertThat(logged.kcal()).isEqualByComparingTo("300");
        assertThat(logged.complete()).isFalse();
    }

    @Test
    @DisplayName("someone else's private recipe is a 404, so its existence doesn't leak")
    void logOthersPrivateRecipe404() {
        var recipe = recipe(OTHER_USER_ID);
        when(recipeRepository.findById(recipe.getId())).thenReturn(Optional.of(recipe));

        assertThatThrownBy(() -> service.log(new FoodLogRequest(DAY, MealType.lunch, recipe.getId(), null, null,
                null), USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("quick item: name and kcal, no macros; missing either is a 400")
    void quickItem() {
        saveReturnsInput();
        var logged = service.log(new FoodLogRequest(DAY, MealType.snack, null, null, " Apple ", 95), USER_ID);
        assertThat(logged.name()).isEqualTo("Apple");
        assertThat(logged.kcal()).isEqualByComparingTo("95");
        assertThat(logged.proteinG()).isNull();

        assertThatThrownBy(() -> service.log(new FoodLogRequest(DAY, MealType.snack, null, null, "Apple", null),
                USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @DisplayName("mark eaten: defaults to the planned date, meal and servings; marking again returns the same entry")
    void markEaten() {
        var recipe = recipe(USER_ID);
        var entry = MealPlanEntry.builder().id(ENTRY_ID).recipe(recipe).plannedDate(DAY).mealType(MealType.dinner)
                .servingsPlanned(2).build();
        var plan = MealPlan.builder().id(PLAN_ID).userId(USER_ID).entries(new ArrayList<>(List.of(entry))).build();
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, USER_ID)).thenReturn(Optional.of(plan));
        when(foodLogRepository.findFirstByUserIdAndPlanEntryId(USER_ID, ENTRY_ID)).thenReturn(Optional.empty());
        saveReturnsInput();

        var logged = service.markEaten(PLAN_ID, ENTRY_ID, EatenRequest.DEFAULTS, USER_ID);

        assertThat(logged.eatenOn()).isEqualTo(DAY);
        assertThat(logged.mealType()).isEqualTo(MealType.dinner);
        assertThat(logged.kcal()).isEqualByComparingTo("600");
        assertThat(logged.planEntryId()).isEqualTo(ENTRY_ID);

        var existing = FoodLogEntry.builder().id(UUID.randomUUID()).planEntryId(ENTRY_ID).name("Dal")
                .kcal(new BigDecimal("600")).build();
        when(foodLogRepository.findFirstByUserIdAndPlanEntryId(USER_ID, ENTRY_ID)).thenReturn(Optional.of(existing));
        assertThat(service.markEaten(PLAN_ID, ENTRY_ID, EatenRequest.DEFAULTS, USER_ID).id())
                .isEqualTo(existing.getId());
    }

    @Test
    @DisplayName("mark eaten on someone else's plan, or a missing entry, is a 404")
    void markEatenNotFound() {
        when(mealPlanRepository.findByIdAndUserId(PLAN_ID, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.markEaten(PLAN_ID, ENTRY_ID, EatenRequest.DEFAULTS, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(foodLogRepository, never()).save(any());
    }

    @Test
    @DisplayName("delete: someone else's entry is a 404")
    void deleteOthers404() {
        var id = UUID.randomUUID();
        when(foodLogRepository.findByIdAndUserId(id, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(id, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(foodLogRepository, never()).delete(any());
    }
}
