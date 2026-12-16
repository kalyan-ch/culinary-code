package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.EatenRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogEntryDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** What the user ate. Recipe nutrition is copied in when logged, so later recipe edits don't change past days. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FoodLogService {

    private final FoodLogRepository foodLogRepository;
    private final RecipeRepository recipeRepository;
    private final MealPlanRepository mealPlanRepository;

    public List<FoodLogEntryDTO> list(LocalDate date, UUID userId) {
        return foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(userId, date).stream()
                .map(FoodLogService::toDto).toList();
    }

    /** A recipe and servings, or a quick item with a name and kcal. */
    @Transactional
    public FoodLogEntryDTO log(FoodLogRequest request, UUID userId) {
        if (request.recipeId() != null) {
            var recipe = recipeRepository.findById(request.recipeId())
                    .filter(candidate -> RecipeService.isVisibleTo(candidate, userId))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Recipe not found"));
            var servings = Objects.requireNonNullElse(request.servings(), BigDecimal.ONE);
            return save(fromRecipe(recipe, servings, userId, request.eatenOn(), request.mealType()));
        }
        if (request.name() == null || request.name().isBlank() || request.kcal() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give a recipeId, or a name and kcal");
        }
        return save(FoodLogEntry.builder().userId(userId).eatenOn(request.eatenOn()).mealType(request.mealType())
                .servings(Objects.requireNonNullElse(request.servings(), BigDecimal.ONE))
                .name(request.name().trim()).kcal(BigDecimal.valueOf(request.kcal())).complete(true).build());
    }

    /** Logs a meal-plan entry as eaten. Marking the same entry again returns the existing log entry. */
    @Transactional
    public FoodLogEntryDTO markEaten(UUID planId, UUID entryId, EatenRequest request, UUID userId) {
        var entry = mealPlanRepository.findByIdAndUserId(planId, userId).stream()
                .flatMap(plan -> plan.getEntries().stream())
                .filter(candidate -> candidate.getId().equals(entryId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Entry not found"));
        var existing = foodLogRepository.findFirstByUserIdAndPlanEntryId(userId, entryId);
        if (existing.isPresent()) {
            return toDto(existing.get());
        }
        var servings = Objects.requireNonNullElse(request.servings(), BigDecimal.valueOf(entry.getServingsPlanned()));
        var eatenOn = Objects.requireNonNullElse(request.eatenOn(), entry.getPlannedDate());
        var logged = fromRecipe(entry.getRecipe(), servings, userId, eatenOn, entry.getMealType());
        logged.setPlanEntryId(entryId);
        return save(logged);
    }

    @Transactional
    public void delete(UUID id, UUID userId) {
        foodLogRepository.delete(foodLogRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Food log entry not found")));
    }

    /** A recipe with no per-serving figure logs as 0 kcal, marked incomplete, rather than being refused. */
    static FoodLogEntry fromRecipe(Recipe recipe, BigDecimal servings, UUID userId, LocalDate eatenOn,
                                   MealType mealType) {
        var nutrition = NutritionCalculator.forEntry(recipe);
        var per = nutrition.perServing();
        return FoodLogEntry.builder().userId(userId).eatenOn(eatenOn).mealType(mealType)
                .recipeId(recipe.getId()).servings(servings).name(recipe.getTitle())
                .kcal(per == null ? BigDecimal.ZERO : scale(per.kcal(), servings, 0))
                .proteinG(per == null ? null : scale(per.proteinG(), servings, 1))
                .carbsG(per == null ? null : scale(per.carbsG(), servings, 1))
                .fatG(per == null ? null : scale(per.fatG(), servings, 1))
                .fibreG(per == null ? null : scale(per.fibreG(), servings, 1))
                .complete(nutrition.complete())
                .build();
    }

    private FoodLogEntryDTO save(FoodLogEntry entry) {
        return toDto(foodLogRepository.save(entry));
    }

    private static BigDecimal scale(BigDecimal value, BigDecimal servings, int digits) {
        return value.multiply(servings).setScale(digits, RoundingMode.HALF_UP);
    }

    static FoodLogEntryDTO toDto(FoodLogEntry e) {
        return new FoodLogEntryDTO(e.getId(), e.getEatenOn(), e.getMealType(), e.getRecipeId(), e.getPlanEntryId(),
                e.getServings(), e.getName(), e.getKcal(), e.getProteinG(), e.getCarbsG(), e.getFatG(),
                e.getFibreG(), e.isComplete());
    }
}
