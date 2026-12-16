package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.NutritionProfile.Activity;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import com.wb.culinaryCode.model.profile.NutritionProfile.Sex;
import com.wb.culinaryCode.model.profile.ProfileDTOs.DailyTargets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class TargetCalculatorTest {

    private static NutritionProfile profile(Sex sex, int age, int cm, int kg, Activity activity, Goal goal) {
        return NutritionProfile.builder().sex(sex).age(age).heightCm(BigDecimal.valueOf(cm))
                .weightKg(BigDecimal.valueOf(kg)).activity(activity).goal(goal).build();
    }

    @Test
    @DisplayName("maintain: Mifflin–St Jeor × activity, protein 1.2 g/kg, fat 30%, carbs the rest, fibre 14 g/1000 kcal")
    void maintain() {
        // BMR 10·80 + 6.25·180 − 5·30 + 5 = 1780; × 1.55 = 2759.
        assertThat(TargetCalculator.forProfile(profile(Sex.male, 30, 180, 80, Activity.moderate, Goal.maintain)))
                .isEqualTo(new DailyTargets(2759, 96, 387, 39, 92));
    }

    @Test
    @DisplayName("lose: 500 under maintenance, protein 1.6 g/kg")
    void lose() {
        // BMR 10·70 + 6.25·165 − 5·40 − 161 = 1370.25; × 1.375 = 1884.1; − 500 = 1384.
        var targets = TargetCalculator.forProfile(profile(Sex.female, 40, 165, 70, Activity.light, Goal.lose));
        assertThat(targets.kcal()).isEqualTo(1384);
        assertThat(targets.proteinG()).isEqualTo(112);
    }

    @Test
    @DisplayName("lose never goes under the floor, nor above maintenance when maintenance is already below it")
    void loseFloor() {
        // BMR 450 + 937.5 − 300 − 161 = 926.5; × 1.2 = 1111.8, already under the 1200 floor.
        assertThat(TargetCalculator.forProfile(profile(Sex.female, 60, 150, 45, Activity.sedentary, Goal.lose)).kcal())
                .isEqualTo(1112);
        // Maintenance 2759 − 500 = 2259, well above the 1500 floor.
        assertThat(TargetCalculator.forProfile(profile(Sex.male, 30, 180, 80, Activity.moderate, Goal.lose)).kcal())
                .isEqualTo(2259);
    }

    @Test
    @DisplayName("gain: 300 over maintenance")
    void gain() {
        assertThat(TargetCalculator.forProfile(profile(Sex.male, 30, 180, 80, Activity.moderate, Goal.gain)).kcal())
                .isEqualTo(3059);
    }

    @Test
    @DisplayName("lowTarget: only when losing 500 a day would cross the floor")
    void lowTarget() {
        // Maintenance 1111.8 − 500 is under 1200.
        assertThat(TargetCalculator.lowTarget(profile(Sex.female, 60, 150, 45, Activity.sedentary, Goal.lose))).isTrue();
        assertThat(TargetCalculator.lowTarget(profile(Sex.male, 30, 180, 80, Activity.moderate, Goal.lose))).isFalse();
        assertThat(TargetCalculator.lowTarget(profile(Sex.female, 60, 150, 45, Activity.sedentary, Goal.maintain)))
                .isFalse();
    }
}
