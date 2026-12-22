package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.GroceryListRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.model.grocery.GroceryItemSource;
import com.wb.culinaryCode.model.grocery.GroceryList;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCheckRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryItemDTO;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListDetail;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListSummary;
import com.wb.culinaryCode.model.grocery.GroceryListItem;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.recipe.Ingredient;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Lists are stored, so ticks survive; generated items are a snapshot of the meal plan that
 * {@link #rebuild} refreshes. Merging rules are in GROCERY_LIST_PLAN.md.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GroceryListService {

    private static final BigDecimal THOUSAND = new BigDecimal("1000");
    private static final String OTHER = "other";

    private final GroceryListRepository groceryListRepository;
    private final MealPlanRepository mealPlanRepository;

    /** One planned recipe line, scaled to the planned servings. */
    private record Line(RecipeIngredient source, MealPlanEntry entry, BigDecimal quantity, String unit) {
    }

    // ponytail: counts lazily load each list's items (N+1); fine for a handful of lists.
    public List<GroceryListSummary> listLists(UUID ownerId) {
        return groceryListRepository.findByUserIdOrderByCreatedAtDesc(ownerId).stream()
                .map(list -> new GroceryListSummary(list.getId(), list.getName(), planId(list),
                        list.getItems().size(), (int) list.getItems().stream().filter(GroceryListItem::isChecked).count(),
                        list.getFromDate(), list.getToDate()))
                .toList();
    }

    public GroceryListDetail getList(UUID listId, UUID ownerId) {
        return toDetail(requireOwned(listId, ownerId), ownerId);
    }

    @Transactional
    public GroceryListDetail createList(GroceryListCreateRequest request, UUID ownerId) {
        var list = GroceryList.builder().userId(ownerId).name(request.name().trim()).build();
        if (request.mealPlanId() != null) {
            var plan = mealPlanRepository.findByIdAndUserId(request.mealPlanId(), ownerId)
                    .orElseThrow(() -> notFound("Meal plan not found"));
            if ((request.fromDate() == null) != (request.toDate() == null)
                    || request.fromDate() != null && (request.toDate().isBefore(request.fromDate())
                    || request.fromDate().isBefore(plan.getStartDate()) || request.toDate().isAfter(plan.getEndDate()))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The list's dates must fall within the plan's");
            }
            list.setMealPlan(plan);
            list.setFromDate(request.fromDate());
            list.setToDate(request.toDate());
            generate(plan, ownerId, list.getFromDate(), list.getToDate()).forEach(item -> attach(list, item));
        }
        return toDetail(groceryListRepository.save(list), ownerId);
    }

    @Transactional
    public GroceryListDetail renameList(UUID listId, String name, UUID ownerId) {
        var list = requireOwned(listId, ownerId);
        list.setName(name.trim());
        return toDetail(list, ownerId);
    }

    @Transactional
    public void deleteList(UUID listId, UUID ownerId) {
        groceryListRepository.delete(requireOwned(listId, ownerId));
    }

    /**
     * Replaces the generated items with a fresh build from the plan. Manual items stay, and an
     * item that was ticked stays ticked if the same ingredient in the same unit is still needed.
     */
    @Transactional
    public GroceryListDetail rebuild(UUID listId, UUID ownerId) {
        var list = requireOwned(listId, ownerId);
        if (list.getMealPlan() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This list isn't tied to a meal plan, so there's nothing to rebuild from.");
        }
        var ticked = list.getItems().stream()
                .filter(item -> !item.isAddedManually() && item.isChecked())
                .map(GroceryListService::key)
                .collect(Collectors.toSet());
        list.getItems().removeIf(item -> !item.isAddedManually());
        for (var item : generate(list.getMealPlan(), ownerId, list.getFromDate(), list.getToDate())) {
            item.setChecked(ticked.contains(key(item)));
            attach(list, item);
        }
        // flush (not save) so the new items get their ids on these instances.
        groceryListRepository.flush();
        return toDetail(list, ownerId);
    }

    @Transactional
    public GroceryItemDTO addItem(UUID listId, GroceryItemCreateRequest request, UUID ownerId) {
        var list = requireOwned(listId, ownerId);
        var unit = request.unit() == null || request.unit().isBlank() ? null : request.unit().trim();
        var item = GroceryListItem.builder()
                .customItemName(request.name().trim())
                .quantity(request.quantity() == null ? null : round(request.quantity()))
                .unit(unit)
                .addedManually(true)
                .build();
        attach(list, item);
        groceryListRepository.flush();
        return toItemDto(item, ownerId);
    }

    @Transactional
    public GroceryItemDTO checkItem(UUID listId, UUID itemId, GroceryItemCheckRequest request, UUID ownerId) {
        var item = requireItem(requireOwned(listId, ownerId), itemId);
        item.setChecked(request.checked());
        return toItemDto(item, ownerId);
    }

    @Transactional
    public void removeItem(UUID listId, UUID itemId, UUID ownerId) {
        var list = requireOwned(listId, ownerId);
        list.getItems().remove(requireItem(list, itemId));
    }

    /**
     * One item per ingredient and unit family, in the order ingredients first appear in the plan.
     * Recipes the owner can no longer see are skipped: listing their ingredients would leak them.
     */
    static List<GroceryListItem> generate(MealPlan plan, UUID ownerId) {
        return generate(plan, ownerId, null, null);
    }

    /** Only the entries from {@code from} to {@code to}, inclusive; both null for the whole plan. */
    static List<GroceryListItem> generate(MealPlan plan, UUID ownerId, LocalDate from, LocalDate to) {
        var ingredients = new LinkedHashMap<UUID, Ingredient>();
        var groups = new LinkedHashMap<UUID, Map<String, List<Line>>>();
        for (var entry : plan.getEntries()) {
            if (from != null && (entry.getPlannedDate().isBefore(from) || entry.getPlannedDate().isAfter(to))) {
                continue;
            }
            var recipe = entry.getRecipe();
            if (!RecipeService.isVisibleTo(recipe, ownerId) || recipe.getRecipeIngredients() == null) {
                continue;
            }
            var scale = scale(entry, recipe);
            for (var line : recipe.getRecipeIngredients()) {
                var ingredient = line.getIngredient();
                var quantity = line.getQuantity() == null ? null : line.getQuantity().multiply(scale);
                var unit = Units.normalize(line.getUnit());
                ingredients.putIfAbsent(ingredient.getId(), ingredient);
                groups.computeIfAbsent(ingredient.getId(), id -> new LinkedHashMap<>())
                        .computeIfAbsent(family(unit), f -> new ArrayList<>())
                        .add(new Line(line, entry, quantity, unit));
            }
        }
        var items = new ArrayList<GroceryListItem>();
        groups.forEach((id, families) -> {
            var ingredient = ingredients.get(id);
            foldVolumeIntoMass(families, ingredient);
            families.values().forEach(lines -> items.add(toItem(ingredient, lines)));
        });
        return items;
    }

    /** "1 cup flour" and "200 g flour" make one line when the ingredient's density is known. */
    private static void foldVolumeIntoMass(Map<String, List<Line>> families, Ingredient ingredient) {
        var density = ingredient.getGramsPerMl();
        if (density == null || !families.containsKey("mass") || !families.containsKey("volume")) {
            return;
        }
        for (var line : families.remove("volume")) {
            var grams = line.quantity() == null ? null
                    : line.quantity().multiply(Units.VOLUME.get(line.unit())).multiply(density);
            families.get("mass").add(new Line(line.source(), line.entry(), grams, "g"));
        }
    }

    private static GroceryListItem toItem(Ingredient ingredient, List<Line> lines) {
        var item = GroceryListItem.builder().ingredient(ingredient).category(ingredient.getCategory()).build();
        var quantified = lines.stream().filter(line -> line.quantity() != null).toList();
        var units = quantified.stream().map(Line::unit).collect(Collectors.toSet());
        if (units.size() == 1) {
            item.setUnit(units.iterator().next());
            item.setQuantity(round(quantified.stream().map(Line::quantity).reduce(BigDecimal.ZERO, BigDecimal::add)));
        } else if (units.size() > 1) {
            setInBaseUnit(item, quantified);
        }
        lines.forEach(line -> item.getSources().add(new GroceryItemSource(line.source(), line.entry(),
                line.quantity() == null ? null : round(line.quantity()))));
        return item;
    }

    /** Mixed units of one family: summed in g or ml, shown as kg or l from 1000. */
    private static void setInBaseUnit(GroceryListItem item, List<Line> lines) {
        var mass = Units.MASS.containsKey(lines.getFirst().unit());
        var factors = mass ? Units.MASS : Units.VOLUME;
        var total = lines.stream().map(line -> line.quantity().multiply(factors.get(line.unit())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        var large = total.compareTo(THOUSAND) >= 0;
        item.setQuantity(round(large ? total.divide(THOUSAND, MathContext.DECIMAL64) : total));
        item.setUnit(mass ? (large ? "kg" : "g") : (large ? "l" : "ml"));
    }

    /** The items a list made from {@code plan} would have, for a plan that isn't saved yet. */
    static List<GroceryItemDTO> preview(MealPlan plan, UUID ownerId, LocalDate from, LocalDate to) {
        return generate(plan, ownerId, from, to).stream()
                .sorted(Comparator.comparing(GroceryListItem::name, String.CASE_INSENSITIVE_ORDER))
                .map(item -> toItemDto(item, ownerId))
                .toList();
    }

    /** Mass and volume units merge within their family; anything else only with the same unit. */
    private static String family(String unit) {
        return Units.MASS.containsKey(unit) ? "mass" : Units.VOLUME.containsKey(unit) ? "volume" : unit;
    }

    /** Planned servings over the recipe's; ×1 when the recipe doesn't say how many it serves. */
    private static BigDecimal scale(MealPlanEntry entry, Recipe recipe) {
        var servings = recipe.getServings();
        if (servings == null || servings <= 0 || entry.getServingsPlanned() == null) {
            return BigDecimal.ONE;
        }
        return BigDecimal.valueOf(entry.getServingsPlanned()).divide(BigDecimal.valueOf(servings), MathContext.DECIMAL64);
    }

    private static BigDecimal round(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String key(GroceryListItem item) {
        var ingredient = item.getIngredient();
        return (ingredient != null ? ingredient.getId().toString() : item.getCustomItemName()) + "|" + item.getUnit();
    }

    private static void attach(GroceryList list, GroceryListItem item) {
        item.setGroceryList(list);
        list.getItems().add(item);
    }

    /** Never 403: lists are private, so admitting one exists would leak it. */
    private GroceryList requireOwned(UUID listId, UUID ownerId) {
        return groceryListRepository.findByIdAndUserId(listId, ownerId)
                .orElseThrow(() -> notFound("Grocery list not found"));
    }

    private static GroceryListItem requireItem(GroceryList list, UUID itemId) {
        return list.getItems().stream()
                .filter(item -> itemId.equals(item.getId()))
                .findFirst()
                .orElseThrow(() -> notFound("Item not found"));
    }

    private static UUID planId(GroceryList list) {
        return list.getMealPlan() == null ? null : list.getMealPlan().getId();
    }

    private static GroceryListDetail toDetail(GroceryList list, UUID viewerId) {
        var plan = list.getMealPlan();
        return new GroceryListDetail(list.getId(), list.getName(), planId(list), plan == null ? null : plan.getName(),
                list.getItems().stream()
                        .sorted(Comparator.comparing(GroceryListItem::name, String.CASE_INSENSITIVE_ORDER))
                        .map(item -> toItemDto(item, viewerId))
                        .toList(),
                list.getFromDate(), list.getToDate());
    }

    // ponytail: recipe titles lazy-load each source's entry and recipe (N+1); fine for one list.
    private static GroceryItemDTO toItemDto(GroceryListItem item, UUID viewerId) {
        var recipes = item.getSources().stream()
                .map(GroceryItemSource::getMealPlanEntry)
                .filter(Objects::nonNull)
                .map(MealPlanEntry::getRecipe)
                .filter(recipe -> RecipeService.isVisibleTo(recipe, viewerId))
                .map(Recipe::getTitle)
                .distinct()
                .toList();
        return new GroceryItemDTO(item.getId(), item.name(), item.getQuantity(), item.getUnit(),
                Objects.requireNonNullElse(item.getCategory(), OTHER), item.isChecked(), item.isAddedManually(), recipes);
    }

    private static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
