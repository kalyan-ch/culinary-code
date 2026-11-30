package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.recipe.rest.NutritionDTOs.Nutrients;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MealPlanTargetTest {

    private static Nutrients day(int kcal, int fibreG) {
        var z = BigDecimal.ZERO;
        return new Nutrients(BigDecimal.valueOf(kcal), z, z, z, z, BigDecimal.valueOf(fibreG), z, z);
    }

    private static MealPlanService.Target target(String nutrient) {
        return MealPlanService.targets(2000, null, null, 30, null).stream()
                .filter(t -> t.nutrient().equals(nutrient)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("fibre is a minimum: any amount at or above it is on target, below it misses")
    void fibreIsAMinimum() {
        var fibre = target("fibreG");
        assertThat(fibre.gap(day(2000, 60))).isZero();
        assertThat(fibre.missed(day(2000, 60))).isFalse();
        assertThat(fibre.missed(day(2000, 25))).isTrue();
    }

    @Test
    @DisplayName("calories still count overshooting as a miss")
    void caloriesMissBothWays() {
        var kcal = target("kcal");
        assertThat(kcal.missed(day(2400, 30))).isTrue();
        assertThat(kcal.missed(day(1600, 30))).isTrue();
        assertThat(kcal.missed(day(2100, 30))).isFalse();
    }
}
