package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.NutritionProfile.Sex;
import com.wb.culinaryCode.model.profile.ProfileDTOs.DailyTargets;

/**
 * Daily calories and macros from body stats: Mifflin–St Jeor, an activity factor and the goal.
 * Estimates for planning meals, not medical advice. See PLAN_WIZARD_PLAN.md.
 */
public final class TargetCalculator {

    private TargetCalculator() {
    }

    public static DailyTargets forProfile(NutritionProfile p) {
        var kg = p.getWeightKg().doubleValue();
        var bmr = 10 * kg + 6.25 * p.getHeightCm().doubleValue() - 5 * p.getAge() + (p.getSex() == Sex.male ? 5 : -161);
        var activity = switch (p.getActivity()) {
            case sedentary -> 1.2;
            case light -> 1.375;
            case moderate -> 1.55;
            case active -> 1.725;
            case very_active -> 1.9;
        };
        var maintenance = bmr * activity;
        var floor = p.getSex() == Sex.male ? 1500 : 1200;
        var kcal = (int) Math.round(switch (p.getGoal()) {
            case lose -> Math.max(maintenance - 500, Math.min(floor, maintenance));
            case maintain -> maintenance;
            case gain -> maintenance + 300;
        });
        var protein = (int) Math.round(kg * (p.getGoal() == NutritionProfile.Goal.maintain ? 1.2 : 1.6));
        var fat = (int) Math.round(kcal * 0.3 / 9);
        var carbs = Math.max(0, (int) Math.round((kcal - protein * 4 - fat * 9) / 4.0));
        var fibre = (int) Math.round(kcal * 14 / 1000.0);
        return new DailyTargets(kcal, protein, carbs, fibre, fat);
    }
}
