package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.dao.spec.RecipeSpecifications;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanDetail;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryDTO;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryUpdateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillResult;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSlot;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSummary;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.NutrientMiss;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.OffTargetDay;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.Nutrients;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

/**
 * Entries are added, changed and removed one at a time and never recreated, so an entry keeps
 * its id for life — grocery-list rows reference it and cascade away if it is deleted.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MealPlanService {

    /** 26 weeks: long enough for a weight-loss phase. */
    static final int MAX_PLAN_DAYS = 182;
    /** Random combinations tried per day when aiming at a calorie target; the closest is kept. */
    private static final int TARGET_DRAWS = 200;

    /** Meal and non-meal course tags; a recipe with none of these counts as a dinner. */
    private static final Set<String> COURSE_TAGS = Set.of("breakfast", "brunch", "lunch", "dinner", "snack",
            "dessert", "drink", "sauce", "side", "appetizer", "bread");

    private final MealPlanRepository mealPlanRepository;
    private final RecipeRepository recipeRepository;
    private final RandomGenerator random;

    // ponytail: entryCount lazily loads each plan's entries (N+1); fine for a handful of plans.
    // Swap to a COUNT projection query if the list grows.
    public List<MealPlanSummary> listPlans(UUID ownerId) {
        return mealPlanRepository.findByUserIdOrderByStartDateDescCreatedAtDesc(ownerId).stream()
                .map(plan -> new MealPlanSummary(plan.getId(), plan.getName(), plan.getStartDate(),
                        plan.getEndDate(), plan.getEntries().size()))
                .toList();
    }

    public MealPlanDetail getPlan(UUID planId, UUID ownerId) {
        return toDetail(requireOwned(planId, ownerId), ownerId);
    }

    @Transactional
    public MealPlanDetail createPlan(MealPlanRequest request, UUID ownerId) {
        checkRange(request.startDate(), request.endDate());
        var plan = MealPlan.builder()
                .userId(ownerId)
                .name(request.name())
                .startDate(request.startDate())
                .endDate(request.endDate())
                .build();
        return toDetail(mealPlanRepository.save(plan), ownerId);
    }

    @Transactional
    public MealPlanDetail updatePlan(UUID planId, MealPlanRequest request, UUID ownerId) {
        checkRange(request.startDate(), request.endDate());
        var plan = requireOwned(planId, ownerId);
        // Shrinking never deletes entries silently; the user moves or removes them first.
        if (plan.getEntries().stream().anyMatch(e -> outside(e.getPlannedDate(), request.startDate(), request.endDate()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Some entries fall outside the new dates. Move or remove them first.");
        }
        plan.setName(request.name());
        plan.setStartDate(request.startDate());
        plan.setEndDate(request.endDate());
        return toDetail(plan, ownerId);
    }

    @Transactional
    public void deletePlan(UUID planId, UUID ownerId) {
        mealPlanRepository.delete(requireOwned(planId, ownerId));
    }

    @Transactional
    public MealPlanEntryDTO addEntry(UUID planId, MealPlanEntryCreateRequest request, UUID ownerId) {
        var plan = requireOwned(planId, ownerId);
        checkInPlan(plan, request.plannedDate());
        var recipe = recipeRepository.findById(request.recipeId())
                .filter(candidate -> RecipeService.isVisibleTo(candidate, ownerId))
                .orElseThrow(() -> notFound("Recipe not found"));

        var entry = addTo(plan, recipe, request.plannedDate(), request.mealType(),
                defaultServings(request.servings(), recipe), request.notes());
        // flush (not save) so cascade-persist assigns the id to this instance; save would merge
        // and hand the id to a copy.
        mealPlanRepository.flush();
        return toEntryDto(entry, ownerId);
    }

    /**
     * Fills only slots with no entries, never reusing a recipe already in the plan. Slots are
     * walked in date then meal-type order, so when the pool runs dry the gaps fall at the end.
     * With nutrition targets, each day keeps the draw closest to all of them together (the sum of
     * each target's relative gap), out of {@link #TARGET_DRAWS} random draws.
     */
    @Transactional
    public MealPlanFillResult fillPlan(UUID planId, MealPlanFillRequest request, UUID ownerId) {
        var plan = requireOwned(planId, ownerId);
        var from = request.from() != null ? request.from() : plan.getStartDate();
        var to = request.to() != null ? request.to() : plan.getEndDate();
        if (outside(from, plan.getStartDate(), plan.getEndDate()) || outside(to, plan.getStartDate(), plan.getEndDate())) {
            throw badRequest("'from' and 'to' must fall within the plan's dates");
        }
        if (to.isBefore(from)) {
            throw badRequest("'to' must be on or after 'from'");
        }

        var candidates = recipeRepository.findAll(Specification.allOf(
                Boolean.TRUE.equals(request.includePublished())
                        ? RecipeSpecifications.visibleTo(ownerId) : RecipeSpecifications.ownedBy(ownerId),
                RecipeSpecifications.hasTag(request.tag()),
                RecipeSpecifications.hasCuisine(request.cuisine()),
                RecipeSpecifications.maxTotalTime(request.maxTotalMinutes())));
        var result = fillInto(plan, from, to, EnumSet.copyOf(request.mealTypes()), candidates, targets(request),
                ownerId, false);
        mealPlanRepository.flush();
        return result;
    }

    /**
     * The fill algorithm, shared with generated plans ({@code generated}): those use 1 serving per
     * meal and may repeat a recipe across 7-day blocks but not within one, falling back to only
     * avoiding repeats within the day when a block's pool runs dry. Saved plans never repeat.
     */
    MealPlanFillResult fillInto(MealPlan plan, LocalDate from, LocalDate to, Set<MealType> mealTypes,
                                List<Recipe> candidates, List<Target> targets, UUID ownerId, boolean generated) {
        // One serving's nutrients; only complete recipes can be aimed at a target.
        var nutrients = new HashMap<UUID, Nutrients>();
        if (!targets.isEmpty()) {
            for (var recipe : candidates) {
                var nutrition = NutritionCalculator.forEntry(recipe);
                if (nutrition.complete()) {
                    nutrients.put(recipe.getId(), nutrition.perServing());
                }
            }
        }
        var eligible = targets.isEmpty() ? candidates
                : candidates.stream().filter(recipe -> nutrients.containsKey(recipe.getId())).toList();
        Map<MealType, List<Recipe>> pools = mealTypes.stream().collect(Collectors.toMap(mealType -> mealType,
                mealType -> eligible.stream().filter(recipe -> fits(recipe, mealType)).toList()));

        var taken = new HashSet<MealPlanSlot>();
        var used = new HashSet<UUID>();
        for (var entry : plan.getEntries()) {
            taken.add(new MealPlanSlot(entry.getPlannedDate(), entry.getMealType()));
            used.add(entry.getRecipe().getId());
        }

        var added = 0;
        var unfilled = new ArrayList<MealPlanSlot>();
        var offTarget = new ArrayList<OffTargetDay>();
        for (var date = from; !date.isAfter(to); date = date.plusDays(1)) {
            var day = date;
            var slots = mealTypes.stream().filter(mealType -> !taken.contains(new MealPlanSlot(day, mealType))).toList();
            if (slots.isEmpty()) {
                continue;
            }
            var avoid = generated ? usedNearby(plan, day, slots, pools) : used;
            var picks = draw(slots, pools, avoid);
            if (!targets.isEmpty()) {
                var existing = existingNutrients(plan, day, ownerId);
                var best = gap(targets, existing.plus(sum(picks, nutrients)));
                for (int i = 1; i < TARGET_DRAWS; i++) {
                    var next = draw(slots, pools, avoid);
                    var nextGap = gap(targets, existing.plus(sum(next, nutrients)));
                    if (nextGap < best) {
                        picks = next;
                        best = nextGap;
                    }
                }
                var dayTotal = existing.plus(sum(picks, nutrients));
                var missed = targets.stream().filter(target -> target.missed(dayTotal)).map(target -> target.miss(dayTotal))
                        .toList();
                if (!missed.isEmpty()) {
                    offTarget.add(new OffTargetDay(day, missed));
                }
            }
            for (int i = 0; i < slots.size(); i++) {
                var recipe = picks.get(i);
                if (recipe == null) {
                    unfilled.add(new MealPlanSlot(day, slots.get(i)));
                    continue;
                }
                used.add(recipe.getId());
                addTo(plan, recipe, day, slots.get(i), generated ? 1 : defaultServings(null, recipe), null);
                added++;
            }
        }
        return new MealPlanFillResult(added, unfilled, candidates.size() - eligible.size(), offTarget);
    }

    /** Recipes already in this day's 7-day block, or only in this day when the block leaves a slot nothing. */
    private static Set<UUID> usedNearby(MealPlan plan, LocalDate day, List<MealType> slots,
                                        Map<MealType, List<Recipe>> pools) {
        var block = ChronoUnit.DAYS.between(plan.getStartDate(), day) / 7;
        var inBlock = plan.getEntries().stream()
                .filter(entry -> ChronoUnit.DAYS.between(plan.getStartDate(), entry.getPlannedDate()) / 7 == block)
                .map(entry -> entry.getRecipe().getId())
                .collect(Collectors.toSet());
        var enough = slots.stream().allMatch(slot -> pools.get(slot).stream().anyMatch(r -> !inBlock.contains(r.getId())));
        return enough ? inBlock : plan.getEntries().stream()
                .filter(entry -> entry.getPlannedDate().equals(day))
                .map(entry -> entry.getRecipe().getId())
                .collect(Collectors.toSet());
    }

    /** One random recipe per slot, never one already used or drawn for an earlier slot; null when none is left. */
    private List<Recipe> draw(List<MealType> slots, Map<MealType, List<Recipe>> pools, Set<UUID> used) {
        var drawn = new HashSet<>(used);
        var picks = new ArrayList<Recipe>();
        for (var mealType : slots) {
            var left = pools.get(mealType).stream().filter(recipe -> !drawn.contains(recipe.getId())).toList();
            var recipe = left.isEmpty() ? null : left.get(random.nextInt(left.size()));
            if (recipe != null) {
                drawn.add(recipe.getId());
            }
            picks.add(recipe);
        }
        return picks;
    }

    /** A daily goal on one nutrient, per person. A minimum (fibre) is met by anything at or above it. */
    record Target(String nutrient, Function<Nutrients, BigDecimal> amount, int goal, boolean minimum) {

        /** Relative, so a gram of fibre and a kcal weigh the same against their own goals. */
        double gap(Nutrients day) {
            var diff = amount.apply(day).doubleValue() - goal;
            return (minimum ? Math.max(0, -diff) : Math.abs(diff)) / goal;
        }

        boolean missed(Nutrients day) {
            return gap(day) > 0.1;
        }

        NutrientMiss miss(Nutrients day) {
            return new NutrientMiss(nutrient, amount.apply(day).setScale(0, RoundingMode.HALF_UP).intValue(), goal);
        }
    }

    private static List<Target> targets(MealPlanFillRequest request) {
        return targets(request.dailyKcalTarget(), request.dailyProteinG(), request.dailyCarbsG(),
                request.dailyFibreG(), request.dailyFatG());
    }

    /** The goals given, in a fixed order; nulls are left out. */
    static List<Target> targets(Integer kcal, Integer proteinG, Integer carbsG, Integer fibreG, Integer fatG) {
        var targets = new ArrayList<Target>();
        addTarget(targets, "kcal", Nutrients::kcal, kcal, false);
        addTarget(targets, "proteinG", Nutrients::proteinG, proteinG, false);
        addTarget(targets, "carbsG", Nutrients::carbsG, carbsG, false);
        addTarget(targets, "fibreG", Nutrients::fibreG, fibreG, true);
        addTarget(targets, "fatG", Nutrients::fatG, fatG, false);
        return targets;
    }

    private static void addTarget(List<Target> targets, String nutrient, Function<Nutrients, BigDecimal> amount,
                                  Integer goal, boolean minimum) {
        if (goal != null) {
            targets.add(new Target(nutrient, amount, goal, minimum));
        }
    }

    private static double gap(List<Target> targets, Nutrients day) {
        return targets.stream().mapToDouble(target -> target.gap(day)).sum();
    }

    private static Nutrients sum(List<Recipe> picks, Map<UUID, Nutrients> nutrients) {
        return picks.stream().filter(Objects::nonNull).map(recipe -> nutrients.get(recipe.getId()))
                .reduce(Nutrients.ZERO, Nutrients::plus);
    }

    /** One serving per entry; a recipe the viewer can no longer see counts as zero rather than leak. */
    static Nutrients existingNutrients(MealPlan plan, LocalDate day, UUID viewerId) {
        return plan.getEntries().stream()
                .filter(entry -> entry.getPlannedDate().equals(day) && RecipeService.isVisibleTo(entry.getRecipe(), viewerId))
                .map(entry -> NutritionCalculator.forEntry(entry.getRecipe()).perServing())
                .filter(Objects::nonNull)
                .reduce(Nutrients.ZERO, Nutrients::plus);
    }

    @Transactional
    public MealPlanEntryDTO updateEntry(UUID planId, UUID entryId, MealPlanEntryUpdateRequest request, UUID ownerId) {
        var plan = requireOwned(planId, ownerId);
        var entry = requireEntry(plan, entryId);
        checkInPlan(plan, request.plannedDate());
        entry.setPlannedDate(request.plannedDate());
        entry.setMealType(request.mealType());
        entry.setServingsPlanned(request.servings());
        entry.setNotes(request.notes());
        return toEntryDto(entry, ownerId);
    }

    @Transactional
    public void removeEntry(UUID planId, UUID entryId, UUID ownerId) {
        var plan = requireOwned(planId, ownerId);
        plan.getEntries().remove(requireEntry(plan, entryId));
    }

    private static MealPlanEntry addTo(MealPlan plan, Recipe recipe, LocalDate date, MealType mealType,
                                       int servings, String notes) {
        var entry = MealPlanEntry.builder()
                .mealPlan(plan)
                .recipe(recipe)
                .plannedDate(date)
                .mealType(mealType)
                .servingsPlanned(servings)
                .notes(notes)
                .build();
        plan.getEntries().add(entry);
        return entry;
    }

    /**
     * Recipes have no meal type, so tags stand in: brunch counts as breakfast and lunch, and
     * dinner also takes recipes with no course tag, since most recipes are never tagged.
     */
    private static boolean fits(Recipe recipe, MealType mealType) {
        var tags = recipe.getTags() == null ? Set.<String>of()
                : recipe.getTags().stream().map(tag -> tag.getName().toLowerCase()).collect(Collectors.toSet());
        return switch (mealType) {
            case breakfast -> tags.contains("breakfast") || tags.contains("brunch");
            case lunch -> tags.contains("lunch") || tags.contains("brunch");
            case snack -> tags.contains("snack");
            case dinner -> tags.contains("dinner") || tags.stream().noneMatch(COURSE_TAGS::contains);
        };
    }

    /** Never 403: plans are private, so admitting one exists would leak it. */
    private MealPlan requireOwned(UUID planId, UUID ownerId) {
        return mealPlanRepository.findByIdAndUserId(planId, ownerId)
                .orElseThrow(() -> notFound("Meal plan not found"));
    }

    /** Looked up through the plan, so an entry from another plan — even your own — is a 404. */
    private MealPlanEntry requireEntry(MealPlan plan, UUID entryId) {
        return plan.getEntries().stream()
                .filter(entry -> entry.getId().equals(entryId))
                .findFirst()
                .orElseThrow(() -> notFound("Entry not found"));
    }

    private static void checkRange(LocalDate start, LocalDate end) {
        if (end.isBefore(start)) {
            throw badRequest("End date must be on or after the start date");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_PLAN_DAYS) {
            throw badRequest("A meal plan can span at most " + MAX_PLAN_DAYS + " days");
        }
    }

    private static void checkInPlan(MealPlan plan, LocalDate date) {
        if (outside(date, plan.getStartDate(), plan.getEndDate())) {
            throw badRequest("Planned date must fall within the plan's dates");
        }
    }

    private static boolean outside(LocalDate date, LocalDate start, LocalDate end) {
        return date.isBefore(start) || date.isAfter(end);
    }

    private static int defaultServings(Integer requested, Recipe recipe) {
        if (requested != null) {
            return requested;
        }
        return recipe.getServings() != null ? recipe.getServings() : 1;
    }

    /** Enum order is breakfast→snack; the stable sort keeps the collection's creation-time order within a slot. */
    private static MealPlanDetail toDetail(MealPlan plan, UUID viewerId) {
        return new MealPlanDetail(plan.getId(), plan.getName(), plan.getStartDate(), plan.getEndDate(),
                plan.getEntries().stream()
                        .sorted(Comparator.comparing(MealPlanEntry::getPlannedDate)
                                .thenComparing(MealPlanEntry::getMealType))
                        .map(entry -> toEntryDto(entry, viewerId))
                        .toList(),
                plan.getSettings());
    }

    /**
     * A recipe its owner has since unpublished stays planned but is not revealed.
     * ponytail: nutrition lazy-loads each entry's recipe ingredients (N+1); fine for one plan of
     * ~30 entries. Fetch-join them in the plan query if plans grow.
     */
    static MealPlanEntryDTO toEntryDto(MealPlanEntry entry, UUID viewerId) {
        var recipe = entry.getRecipe();
        var available = RecipeService.isVisibleTo(recipe, viewerId);
        return new MealPlanEntryDTO(entry.getId(), entry.getPlannedDate(), entry.getMealType(),
                entry.getServingsPlanned(), entry.getNotes(),
                available ? recipe.getId() : null, available ? recipe.getTitle() : null, available,
                available ? NutritionCalculator.forEntry(recipe) : null);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
