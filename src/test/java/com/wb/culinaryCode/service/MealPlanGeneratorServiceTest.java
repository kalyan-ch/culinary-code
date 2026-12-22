package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.GroceryListRepository;
import com.wb.culinaryCode.dao.IngredientRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.dao.TagRepository;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.DraftEntry;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryDTO;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanGenerateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSaveRequest;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSlot;
import com.wb.culinaryCode.model.mealplan.PlanSettings;
import com.wb.culinaryCode.model.profile.NutritionProfile.Activity;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import com.wb.culinaryCode.model.profile.NutritionProfile.Sex;
import com.wb.culinaryCode.model.profile.ProfileDTOs.ProfileRequest;
import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import com.wb.culinaryCode.model.recipe.RecipeSourceType;
import com.wb.culinaryCode.model.recipe.Tag;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Against H2: generating must store nothing, and saving must write the plan and its list together. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class MealPlanGeneratorServiceTest {

    private static final LocalDate MON = LocalDate.of(2026, 10, 12);

    @Autowired private MealPlanGeneratorService generator;
    @Autowired private ProfileService profiles;
    @Autowired private GroceryListService groceryLists;
    @Autowired private RecipeRepository recipes;
    @Autowired private IngredientRepository ingredients;
    @Autowired private TagRepository tags;
    @Autowired private MealPlanRepository plans;
    @Autowired private GroceryListRepository lists;
    @Autowired private EntityManager em;

    private final UUID owner = UUID.randomUUID();
    private Ingredient beans;
    private Ingredient beef;

    @BeforeEach
    void setUp() {
        beans = ingredients.save(Ingredient.builder().name("beans").category("pantry").defaultUnit("g")
                .kcal(new BigDecimal("100")).proteinG(new BigDecimal("10")).build());
        beef = ingredients.save(Ingredient.builder().name("beef").category("meat").defaultUnit("g")
                .kcal(new BigDecimal("100")).proteinG(new BigDecimal("25")).build());
    }

    /** One serving of {@code grams} of the ingredient: kcal equal grams. */
    private Recipe recipe(String title, Ingredient ingredient, int grams, Tag... recipeTags) {
        var recipe = Recipe.builder().userId(owner).title(title).servings(1).sourceType(RecipeSourceType.manual)
                .tags(Set.of(recipeTags)).recipeIngredients(new ArrayList<>()).build();
        recipe.getRecipeIngredients().add(RecipeIngredient.builder().recipe(recipe).ingredient(ingredient)
                .quantity(BigDecimal.valueOf(grams)).unit("g").build());
        return recipes.save(recipe);
    }

    private static MealPlanGenerateRequest request(int days, List<String> diets, List<DraftEntry> keep, List<UUID> avoid) {
        return new MealPlanGenerateRequest(MON, days, List.of(MealType.dinner), diets, 600, null, null, null, null,
                false, null, keep, avoid);
    }

    private static DraftEntry keep(MealPlanEntryDTO entry) {
        return new DraftEntry(entry.plannedDate(), entry.mealType(), entry.recipeId());
    }

    @Test
    @DisplayName("generate: two weeks of dinners use each recipe once a week, one serving each, and store nothing")
    void generateRepeatsWeekly() {
        for (int i = 0; i < 7; i++) {
            recipe("Bean bowl " + i, beans, 550 + 10 * i);
        }
        var plansBefore = plans.count();

        var draft = generator.generate(request(14, List.of(), null, null), owner);

        assertThat(draft.endDate()).isEqualTo(MON.plusDays(13));
        assertThat(draft.entries()).hasSize(14).allSatisfy(entry -> assertThat(entry.servings()).isEqualTo(1));
        for (var week : List.of(draft.entries().subList(0, 7), draft.entries().subList(7, 14))) {
            assertThat(week).extracting(MealPlanEntryDTO::recipeTitle).doesNotHaveDuplicates();
        }
        assertThat(draft.days()).hasSize(14).allSatisfy(day -> assertThat(day.missed()).isEmpty());
        assertThat(draft.groceries()).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("beans");
            assertThat(item.recipes()).hasSize(7);
        });
        assertThat(plans.count()).isEqualTo(plansBefore);
    }

    @Test
    @DisplayName("generate: a week with too few recipes repeats them rather than leaving dinners empty")
    void generateFallsBackToRepeats() {
        recipe("Bean bowl", beans, 600);
        recipe("Bean stew", beans, 600);

        var draft = generator.generate(request(7, List.of(), null, null), owner);

        assertThat(draft.entries()).hasSize(7);
        assertThat(draft.unfilled()).isEmpty();
    }

    @Test
    @DisplayName("generate: vegetarian keeps untagged meat-free and vegan-tagged recipes, drops meat")
    void generateVegetarian() {
        var vegan = tags.save(Tag.builder().name("vegan").build());
        recipe("Bean bowl", beans, 600);
        recipe("Vegan chilli", beans, 600, vegan);
        recipe("Steak", beef, 600);

        var draft = generator.generate(request(7, List.of("Vegetarian"), null, null), owner);

        assertThat(draft.entries()).extracting(MealPlanEntryDTO::recipeTitle)
                .containsOnly("Bean bowl", "Vegan chilli");
    }

    @Test
    @DisplayName("swap: kept meals stay, the avoided recipe is replaced")
    void swapOneMeal() {
        for (var title : List.of("A", "B", "C", "D", "E", "F", "G", "H")) {
            recipe(title, beans, 600);
        }
        var first = generator.generate(request(7, List.of(), null, null), owner);
        var swapped = first.entries().get(3);
        var kept = first.entries().stream().filter(entry -> entry != swapped).map(MealPlanGeneratorServiceTest::keep).toList();

        var second = generator.generate(request(7, List.of(), kept, List.of(swapped.recipeId())), owner);

        assertThat(second.entries()).hasSize(7);
        assertThat(second.entries().get(3).recipeId()).isNotEqualTo(swapped.recipeId());
        assertThat(second.entries()).extracting(MealPlanGeneratorServiceTest::keep).containsAll(kept);
    }

    @Test
    @DisplayName("save: writes the plan and its grocery list together")
    void saveWritesPlanAndList() {
        var bowl = recipe("Bean bowl", beans, 600);
        var entries = List.of(new DraftEntry(MON, MealType.dinner, bowl.getId()),
                new DraftEntry(MON.plusDays(1), MealType.dinner, bowl.getId()));

        var saved = generator.save(new MealPlanSaveRequest(" My week ", MON, MON.plusDays(6), entries), owner);
        em.flush();
        em.clear();

        assertThat(saved.plan().name()).isEqualTo("My week");
        assertThat(saved.plan().entries()).hasSize(2).allSatisfy(entry -> assertThat(entry.servings()).isEqualTo(1));
        var list = groceryLists.getList(saved.groceryListId(), owner);
        assertThat(list.name()).isEqualTo("Groceries for My week");
        assertThat(list.mealPlanId()).isEqualTo(saved.plan().id());
        assertThat(list.items()).singleElement().satisfies(item -> {
            assertThat(item.quantity()).isEqualByComparingTo("1200");
            assertThat(item.unit()).isEqualTo("g");
        });
    }

    @Test
    @DisplayName("generate with fillEmpty false: only the kept meals, every other slot left empty")
    void generateWithoutFilling() {
        var bowl = recipe("Bean bowl", beans, 600);
        recipe("Other bowl", beans, 620);
        var kept = new DraftEntry(MON, MealType.dinner, bowl.getId(), 2, "double batch");

        var draft = generator.generate(new MealPlanGenerateRequest(MON, 3, List.of(MealType.dinner), List.of(), 600,
                null, null, null, null, false, null, List.of(kept), List.of(), false), owner);

        assertThat(draft.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.servings()).isEqualTo(2);
            assertThat(entry.notes()).isEqualTo("double batch");
        });
        assertThat(draft.unfilled()).extracting(MealPlanSlot::plannedDate).containsExactly(MON.plusDays(1), MON.plusDays(2));
    }

    @Test
    @DisplayName("save: the wizard's settings are stored with the plan and come back with it")
    void saveKeepsSettings() {
        var settings = new PlanSettings(List.of(MealType.lunch, MealType.dinner), List.of("vegetarian"), 1800, 120,
                null, null, null, true, 30, Goal.lose, new BigDecimal("85.0"));

        var saved = generator.save(new MealPlanSaveRequest("Week", MON, MON.plusDays(6), List.of(), settings), owner);
        em.flush();
        em.clear();

        assertThat(plans.findById(saved.plan().id()).orElseThrow().getSettings()).isEqualTo(settings);
        assertThat(saved.plan().settings()).isEqualTo(settings);
    }

    @Test
    @DisplayName("replace: name, dates, settings and meals change; the grocery list is rebuilt, keeping hand-added items")
    void replaceRewritesPlan() {
        var bowl = recipe("Bean bowl", beans, 600);
        var stew = recipe("Beef stew", beef, 500);
        var saved = generator.save(new MealPlanSaveRequest("Week", MON, MON.plusDays(6),
                List.of(new DraftEntry(MON, MealType.dinner, bowl.getId()))), owner);
        groceryLists.addItem(saved.groceryListId(), new GroceryItemCreateRequest("bin bags", null, null), owner);
        em.flush();
        em.clear();
        var settings = new PlanSettings(List.of(MealType.dinner), List.of(), 2000, null, null, null, null, false, null,
                Goal.maintain, null);

        var replaced = generator.replace(saved.plan().id(), new MealPlanSaveRequest(" Short week ", MON.plusDays(1),
                MON.plusDays(3), List.of(new DraftEntry(MON.plusDays(2), MealType.dinner, stew.getId(), 3, "for guests")),
                settings), owner);
        em.flush();
        em.clear();

        var plan = replaced.plan();
        assertThat(plan.name()).isEqualTo("Short week");
        assertThat(plan.startDate()).isEqualTo(MON.plusDays(1));
        assertThat(plan.endDate()).isEqualTo(MON.plusDays(3));
        assertThat(plan.settings()).isEqualTo(settings);
        assertThat(plan.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.recipeTitle()).isEqualTo("Beef stew");
            assertThat(entry.servings()).isEqualTo(3);
            assertThat(entry.notes()).isEqualTo("for guests");
        });
        assertThat(replaced.groceryListId()).isEqualTo(saved.groceryListId());
        assertThat(groceryLists.getList(replaced.groceryListId(), owner).items())
                .extracting(item -> item.name()).containsExactlyInAnyOrder("beef", "bin bags");
    }

    @Test
    @DisplayName("replace: someone else's plan is a 404")
    void replaceOthersPlan() {
        var saved = generator.save(new MealPlanSaveRequest("Week", MON, MON.plusDays(6), List.of()), owner);

        assertThatThrownBy(() -> generator.replace(saved.plan().id(),
                new MealPlanSaveRequest("Mine now", MON, MON.plusDays(6), List.of()), UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("save: a plan longer than a week gets its first week's grocery list, with only that week's meals")
    void saveLongPlanMakesWeekOneList() {
        var bowl = recipe("Bean bowl", beans, 600);
        var stew = recipe("Beef stew", beef, 500);
        var saved = generator.save(new MealPlanSaveRequest("Cut", MON, MON.plusDays(83), List.of(
                new DraftEntry(MON, MealType.dinner, bowl.getId()),
                new DraftEntry(MON.plusDays(9), MealType.dinner, stew.getId()))), owner);
        em.flush();
        em.clear();

        var list = groceryLists.getList(saved.groceryListId(), owner);
        assertThat(list.name()).isEqualTo("Groceries for Cut, week 1");
        assertThat(list.fromDate()).isEqualTo(MON);
        assertThat(list.toDate()).isEqualTo(MON.plusDays(6));
        assertThat(list.items()).extracting(item -> item.name()).containsExactly("beans");
    }

    @Test
    @DisplayName("grocery list: a week of a plan; dates outside the plan are a 400")
    void weeklyListRange() {
        var saved = generator.save(new MealPlanSaveRequest("Cut", MON, MON.plusDays(27), List.of()), owner);

        var week2 = groceryLists.createList(new GroceryListCreateRequest("Week 2", saved.plan().id(), MON.plusDays(7),
                MON.plusDays(13)), owner);
        assertThat(week2.fromDate()).isEqualTo(MON.plusDays(7));
        assertThatThrownBy(() -> groceryLists.createList(new GroceryListCreateRequest("Too late", saved.plan().id(),
                MON.plusDays(25), MON.plusDays(31)), owner))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    @DisplayName("save: a plan with no meals yet is saved, with an empty grocery list")
    void saveEmptyPlan() {
        var saved = generator.save(new MealPlanSaveRequest("Week", MON, MON.plusDays(6), List.of()), owner);
        em.flush();
        em.clear();

        assertThat(saved.plan().entries()).isEmpty();
        assertThat(groceryLists.getList(saved.groceryListId(), owner).items()).isEmpty();
    }

    @Test
    @DisplayName("save request: no meals is valid, but the entries list itself is required")
    void saveRequestValidation() {
        try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(new MealPlanSaveRequest("Week", MON, MON.plusDays(6), List.of()))).isEmpty();
            assertThat(validator.validate(new MealPlanSaveRequest("Week", MON, MON.plusDays(6), null)))
                    .extracting(violation -> violation.getPropertyPath().toString()).containsExactly("entries");
        }
    }

    @Test
    @DisplayName("save: someone else's private recipe is a 404 and nothing is written")
    void saveRejectsHiddenRecipe() {
        var stranger = Recipe.builder().userId(UUID.randomUUID()).title("Secret").sourceType(RecipeSourceType.manual).build();
        var hidden = recipes.save(stranger);
        var plansBefore = plans.count();
        var listsBefore = lists.count();

        assertThatThrownBy(() -> generator.save(new MealPlanSaveRequest("Week", MON, MON.plusDays(6),
                List.of(new DraftEntry(MON, MealType.dinner, hidden.getId()))), owner))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(lists.count()).isEqualTo(listsBefore);
    }

    @Test
    @DisplayName("profile: saved with targets, diets normalised, deletable; an unknown diet is a 400")
    void profileRoundTrip() {
        var request = new ProfileRequest(Sex.male, 30, new BigDecimal("180"), new BigDecimal("80"), Activity.moderate,
                List.of(" Vegan", "vegan", "halal"), null);

        var saved = profiles.saveProfile(request, owner);
        em.flush();
        em.clear();

        assertThat(profiles.getProfile(owner)).hasValueSatisfying(profile -> {
            assertThat(profile.diets()).containsExactly("vegan", "halal");
            assertThat(profile.targetsByGoal().get(Goal.maintain).kcal()).isEqualTo(2759);
            assertThat(profile.targetsByGoal().get(Goal.lose).kcal()).isEqualTo(2259);
            assertThat(profile.earnBackFactor()).isEqualByComparingTo("0.5");
        });
        assertThat(saved.targetsByGoal()).isEqualTo(profiles.getProfile(owner).orElseThrow().targetsByGoal());
        profiles.deleteProfile(owner);
        assertThat(profiles.getProfile(owner)).isEmpty();
        assertThatThrownBy(() -> profiles.saveProfile(new ProfileRequest(Sex.male, 30, new BigDecimal("180"),
                new BigDecimal("80"), Activity.moderate, List.of("paleo"), null), owner))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
