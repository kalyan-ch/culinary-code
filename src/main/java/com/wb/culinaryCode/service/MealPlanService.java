package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanDetail;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryDTO;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryUpdateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSummary;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.recipe.Recipe;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Entries are added, changed and removed one at a time and never recreated, so an entry keeps
 * its id for life — grocery-list rows reference it and cascade away if it is deleted.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MealPlanService {

    static final int MAX_PLAN_DAYS = 31;

    private final MealPlanRepository mealPlanRepository;
    private final RecipeRepository recipeRepository;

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

        var entry = MealPlanEntry.builder()
                .mealPlan(plan)
                .recipe(recipe)
                .plannedDate(request.plannedDate())
                .mealType(request.mealType())
                .servingsPlanned(defaultServings(request.servings(), recipe))
                .notes(request.notes())
                .build();
        plan.getEntries().add(entry);
        // flush (not save) so cascade-persist assigns the id to this instance; save would merge
        // and hand the id to a copy.
        mealPlanRepository.flush();
        return toEntryDto(entry, ownerId);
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
                        .toList());
    }

    /** A recipe its owner has since unpublished stays planned but is not revealed. */
    private static MealPlanEntryDTO toEntryDto(MealPlanEntry entry, UUID viewerId) {
        var recipe = entry.getRecipe();
        var available = RecipeService.isVisibleTo(recipe, viewerId);
        return new MealPlanEntryDTO(entry.getId(), entry.getPlannedDate(), entry.getMealType(),
                entry.getServingsPlanned(), entry.getNotes(),
                available ? recipe.getId() : null, available ? recipe.getTitle() : null, available);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
