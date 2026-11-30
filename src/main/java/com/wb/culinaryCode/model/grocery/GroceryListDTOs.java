package com.wb.culinaryCode.model.grocery;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Payloads for {@code GroceryListController}; see GROCERY_LIST_PLAN.md for the contract. */
public final class GroceryListDTOs {

    private GroceryListDTOs() {
    }

    /** With {@code mealPlanId} the list is generated from that plan; without it, it's a casual list. */
    public record GroceryListCreateRequest(@NotBlank String name, UUID mealPlanId) {
    }

    public record GroceryListRenameRequest(@NotBlank String name) {
    }

    public record GroceryItemCreateRequest(@NotBlank String name, @Positive BigDecimal quantity, String unit) {
    }

    public record GroceryItemCheckRequest(@NotNull Boolean checked) {
    }

    public record GroceryListSummary(UUID id, String name, UUID mealPlanId, int itemCount, int checkedCount) {
    }

    public record GroceryListDetail(UUID id, String name, UUID mealPlanId, String mealPlanName,
                                    List<GroceryItemDTO> items) {
    }

    /** {@code recipes} names the planned recipes the item is for; empty for manual items. */
    public record GroceryItemDTO(UUID id, String name, BigDecimal quantity, String unit, String category,
                                 boolean checked, boolean manual, List<String> recipes) {
    }
}
