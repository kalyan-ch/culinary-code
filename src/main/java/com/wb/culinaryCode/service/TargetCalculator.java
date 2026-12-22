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

    /** The goal is the plan's: the same person can be cutting in one plan and maintaining in the next. */
    public static DailyTargets forProfile(NutritionProfile p, NutritionProfile.Goal goal) {
        var kg = p.getWeightKg().doubleValue();
        var maintenance = maintenance(p);
        var floor = floor(p);
        var kcal = (int) Math.round(switch (goal) {
            case lose -> Math.max(maintenance - 500, Math.min(floor, maintenance));
            case maintain -> maintenance;
            case gain -> maintenance + 300;
        });
        var protein = (int) Math.round(kg * (goal == NutritionProfile.Goal.maintain ? 1.2 : 1.6));
        var fat = (int) Math.round(kcal * 0.3 / 9);
        var carbs = Math.max(0, (int) Math.round((kcal - protein * 4 - fat * 9) / 4.0));
        var fibre = (int) Math.round(kcal * 14 / 1000.0);
        return new DailyTargets(kcal, protein, carbs, fibre, fat);
    }

    /**
     * True when losing at 500 kcal a day would go below the floor, so the target was held at
     * the floor instead. Common general guidance, not a medical rule: worth checking with a doctor.
     */
    public static boolean lowTarget(NutritionProfile p, NutritionProfile.Goal goal) {
        return goal == NutritionProfile.Goal.lose && maintenance(p) - 500 < floor(p);
    }

    /** Daily burn at the profile's activity level: Mifflin–St Jeor × activity factor. */
    public static double maintenance(NutritionProfile p) {
        var bmr = bmr(p);
        var activity = switch (p.getActivity()) {
            case sedentary -> 1.2;
            case light -> 1.375;
            case moderate -> 1.55;
            case active -> 1.725;
            case very_active -> 1.9;
        };
        return bmr * activity;
    }

    /** Resting burn, Mifflin–St Jeor. */
    public static double bmr(NutritionProfile p) {
        return 10 * p.getWeightKg().doubleValue() + 6.25 * p.getHeightCm().doubleValue() - 5 * p.getAge()
                + (p.getSex() == Sex.male ? 5 : -161);
    }

    /** The lowest daily kcal treated as safe for this profile: 1,500 men, 1,200 women. */
    public static int floor(NutritionProfile p) {
        return p.getSex() == Sex.male ? 1500 : 1200;
    }
}
