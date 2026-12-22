package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.GroceryListRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.dao.spec.RecipeSpecifications;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.DraftDay;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.DraftEntry;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanDraft;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanGenerateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSaveRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.SavedPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.recipe.Recipe;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The guided flow's plan building: a draft generated from recipes to hit daily targets, previewed
 * without storing anything, then saved together with its grocery list. See PLAN_WIZARD_PLAN.md.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MealPlanGeneratorService {

    /** A recipe tagged with the key also suits each of these diets. */
    private static final Map<String, Set<String>> IMPLIED_BY = Map.of(
            "vegetarian", Set.of("vegan"),
            "pescatarian", Set.of("vegetarian", "vegan"),
            "dairy-free", Set.of("vegan"),
            "egg-free", Set.of("vegan"));
    /** Aisles a diet rules out, so an untagged recipe can still qualify by its ingredients. */
    private static final Map<String, Set<String>> EXCLUDED_AISLES = Map.of(
            "vegetarian", Set.of("meat", "seafood"),
            "pescatarian", Set.of("meat"));

    private final MealPlanService mealPlanService;
    private final GroceryListService groceryListService;
    private final MealPlanRepository mealPlanRepository;
    private final RecipeRepository recipeRepository;
    private final GroceryListRepository groceryListRepository;

    /** Builds a draft on an unsaved plan; the read-only transaction guarantees nothing is written. */
    public MealPlanDraft generate(MealPlanGenerateRequest request, UUID ownerId) {
        var start = request.startDate();
        var end = start.plusDays(request.days() - 1);
        var plan = MealPlan.builder().userId(ownerId).startDate(start).endDate(end).build();
        addEntries(plan, Objects.requireNonNullElse(request.keep(), List.of()), ownerId);

        var diets = ProfileService.diets(request.diets());
        var avoid = Set.copyOf(Objects.requireNonNullElse(request.avoid(), List.of()));
        // fillEmpty false: no candidates, so open slots stay empty and come back as unfilled.
        var candidates = Boolean.FALSE.equals(request.fillEmpty()) ? List.<Recipe>of() : recipeRepository.findAll(Specification.allOf(
                        Boolean.TRUE.equals(request.includePublished())
                                ? RecipeSpecifications.visibleTo(ownerId) : RecipeSpecifications.ownedBy(ownerId),
                        RecipeSpecifications.maxTotalTime(request.maxTotalMinutes())))
                .stream()
                .filter(recipe -> !avoid.contains(recipe.getId()) && suits(recipe, diets))
                .toList();
        var targets = MealPlanService.targets(request.dailyKcalTarget(), request.dailyProteinG(),
                request.dailyCarbsG(), request.dailyFibreG(), request.dailyFatG());
        var result = mealPlanService.fillInto(plan, start, end, EnumSet.copyOf(request.mealTypes()), candidates,
                targets, ownerId, true);

        var days = start.datesUntil(end.plusDays(1)).map(day -> {
            var totals = MealPlanService.existingNutrients(plan, day, ownerId);
            return new DraftDay(day, totals.rounded(),
                    targets.stream().filter(target -> target.missed(totals)).map(target -> target.miss(totals)).toList());
        }).toList();
        var entries = plan.getEntries().stream()
                .sorted(Comparator.comparing(MealPlanEntry::getPlannedDate).thenComparing(MealPlanEntry::getMealType))
                .map(entry -> MealPlanService.toEntryDto(entry, ownerId))
                .toList();
        var week = firstWeek(start, end);
        return new MealPlanDraft(start, end, entries, days,
                GroceryListService.preview(plan, ownerId, week == null ? null : start, week),
                result.excludedIncomplete(), result.unfilled());
    }

    /** Creates the plan and its grocery list together: both or neither. */
    @Transactional
    public SavedPlan save(MealPlanSaveRequest request, UUID ownerId) {
        var name = request.name().trim();
        var created = mealPlanService.createPlan(new MealPlanRequest(name, request.startDate(), request.endDate()), ownerId);
        var plan = mealPlanRepository.findByIdAndUserId(created.id(), ownerId).orElseThrow();
        plan.setSettings(request.settings());
        addEntries(plan, request.entries(), ownerId);
        mealPlanRepository.flush();
        var list = groceryListService.createList(listFor(name, plan.getId(), request.startDate(), request.endDate()),
                ownerId);
        return new SavedPlan(mealPlanService.getPlan(plan.getId(), ownerId), list.id());
    }

    /** A plan's list, or its first week's when it runs longer; the rest are made week by week. */
    private static GroceryListCreateRequest listFor(String name, UUID planId, LocalDate start, LocalDate end) {
        var week = firstWeek(start, end);
        return week == null ? new GroceryListCreateRequest("Groceries for " + name, planId)
                : new GroceryListCreateRequest("Groceries for " + name + ", week 1", planId, start, week);
    }

    /** The last day of the first week, or null when the plan is a week or less. */
    static LocalDate firstWeek(LocalDate start, LocalDate end) {
        var week = start.plusDays(6);
        return week.isBefore(end) ? week : null;
    }

    /**
     * Saves an edited draft over an existing plan: name, dates, settings and meals are replaced,
     * and its grocery list is rebuilt (keeping items added by hand), or made if it has none.
     */
    @Transactional
    public SavedPlan replace(UUID planId, MealPlanSaveRequest request, UUID ownerId) {
        var plan = mealPlanRepository.findByIdAndUserId(planId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Meal plan not found"));
        // Cleared first, so the new dates can't conflict with meals that are about to go anyway.
        plan.getEntries().clear();
        mealPlanRepository.flush();
        var name = request.name().trim();
        mealPlanService.updatePlan(planId, new MealPlanRequest(name, request.startDate(), request.endDate()), ownerId);
        plan.setSettings(request.settings());
        addEntries(plan, request.entries(), ownerId);
        mealPlanRepository.flush();
        var list = groceryListRepository.findFirstByMealPlanIdAndUserIdOrderByCreatedAtAsc(planId, ownerId)
                .map(existing -> groceryListService.rebuild(existing.getId(), ownerId))
                .orElseGet(() -> groceryListService.createList(
                        listFor(name, planId, request.startDate(), request.endDate()), ownerId));
        return new SavedPlan(mealPlanService.getPlan(planId, ownerId), list.id());
    }

    /** One serving each unless the entry says otherwise. A recipe the caller can't see is a 404, as everywhere else. */
    private void addEntries(MealPlan plan, List<DraftEntry> entries, UUID ownerId) {
        var recipes = recipeRepository.findAllById(entries.stream().map(DraftEntry::recipeId).distinct().toList())
                .stream()
                .filter(recipe -> RecipeService.isVisibleTo(recipe, ownerId))
                .collect(Collectors.toMap(Recipe::getId, Function.identity()));
        for (var entry : entries) {
            if (entry.plannedDate().isBefore(plan.getStartDate()) || entry.plannedDate().isAfter(plan.getEndDate())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Planned date must fall within the plan's dates");
            }
            var recipe = recipes.get(entry.recipeId());
            if (recipe == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipe not found");
            }
            plan.getEntries().add(MealPlanEntry.builder().mealPlan(plan).recipe(recipe).plannedDate(entry.plannedDate())
                    .mealType(entry.mealType()).servingsPlanned(Objects.requireNonNullElse(entry.servings(), 1))
                    .notes(entry.notes()).build());
        }
    }

    /**
     * Every diet must be met: by its tag, by a tag that implies it (vegan → vegetarian), or for
     * vegetarian and pescatarian by having no ingredient from an aisle the diet rules out.
     */
    static boolean suits(Recipe recipe, List<String> diets) {
        var tags = recipe.getTags() == null ? Set.<String>of()
                : recipe.getTags().stream().map(tag -> tag.getName().toLowerCase()).collect(Collectors.toSet());
        return diets.stream().allMatch(diet -> tags.contains(diet)
                || IMPLIED_BY.getOrDefault(diet, Set.of()).stream().anyMatch(tags::contains)
                || (EXCLUDED_AISLES.containsKey(diet) && noneFrom(recipe, EXCLUDED_AISLES.get(diet))));
    }

    private static boolean noneFrom(Recipe recipe, Set<String> aisles) {
        return recipe.getRecipeIngredients() == null || recipe.getRecipeIngredients().stream()
                .map(line -> line.getIngredient().getCategory())
                .noneMatch(category -> category != null && aisles.contains(category));
    }
}
