package com.wb.culinaryCode.model.mealplan;

import com.wb.culinaryCode.model.profile.CommaListConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embeddable;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

/**
 * What a plan was generated with in the guided flow, stored on the plan so "Edit" can reopen the
 * wizard prefilled. Null on the plan when it was made without the wizard.
 */
@Embeddable
public record PlanSettings(
        @Column(name = "plan_meal_types") @Convert(converter = MealTypeListConverter.class)
        List<@NotNull MealType> mealTypes,
        @Column(name = "plan_diets") @Convert(converter = CommaListConverter.class)
        List<String> diets,
        @Column(name = "daily_kcal_target") @Positive Integer dailyKcalTarget,
        @Column(name = "daily_protein_g") @Positive Integer dailyProteinG,
        @Column(name = "daily_carbs_g") @Positive Integer dailyCarbsG,
        @Column(name = "daily_fibre_g") @Positive Integer dailyFibreG,
        @Column(name = "daily_fat_g") @Positive Integer dailyFatG,
        @Column(name = "include_published") Boolean includePublished,
        @Column(name = "max_total_minutes") @Positive Integer maxTotalMinutes) {
}
