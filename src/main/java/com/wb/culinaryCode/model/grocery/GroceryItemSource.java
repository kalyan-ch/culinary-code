package com.wb.culinaryCode.model.grocery;

import com.wb.culinaryCode.model.mealplan.MealPlanEntry;
import com.wb.culinaryCode.model.recipe.RecipeIngredient;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * One recipe line, for one planned meal, that went into an item. Both rows cascade away in the
 * database when the recipe is edited or the entry removed; a rebuild puts them back.
 */
@Embeddable
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class GroceryItemSource {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipe_ingredient_id")
    private RecipeIngredient recipeIngredient;

    // Mirrors the migration's ON DELETE CASCADE, so the H2 test schema behaves like Postgres.
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "meal_plan_entry_id")
    private MealPlanEntry mealPlanEntry;

    /** The line's quantity scaled to the planned servings; null when the line has none. */
    @Column(name = "contributed_quantity")
    private BigDecimal contributedQuantity;
}
