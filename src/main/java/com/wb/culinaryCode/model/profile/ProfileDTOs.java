package com.wb.culinaryCode.model.profile;

import com.wb.culinaryCode.model.profile.NutritionProfile.Activity;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import com.wb.culinaryCode.model.profile.NutritionProfile.Sex;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/** Payloads for {@code ProfileController}; see PLAN_WIZARD_PLAN.md. */
public final class ProfileDTOs {

    /** Diets a plan can be limited to; each is also a curated recipe tag. */
    public static final List<String> DIETS = List.of("vegetarian", "vegan", "pescatarian", "gluten-free",
            "dairy-free", "nut-free", "egg-free", "halal");

    private ProfileDTOs() {
    }

    /**
     * Ranges match the table's CHECKs. A missing {@code diets} means none; a missing
     * {@code earnBackFactor} keeps the current one (0.5 for a new profile).
     */
    public record ProfileRequest(@NotNull Sex sex, @NotNull @Min(16) @Max(100) Integer age,
                                 @NotNull @DecimalMin("100") @DecimalMax("250") BigDecimal heightCm,
                                 @NotNull @DecimalMin("30") @DecimalMax("300") BigDecimal weightKg,
                                 @NotNull Activity activity, @NotNull Goal goal, List<String> diets,
                                 @DecimalMin("0") @DecimalMax("1") BigDecimal earnBackFactor) {
    }

    /** Per day, per person: kcal and grams. */
    public record DailyTargets(int kcal, int proteinG, int carbsG, int fibreG, int fatG) {
    }

    public record ProfileDTO(Sex sex, int age, BigDecimal heightCm, BigDecimal weightKg, Activity activity, Goal goal,
                             List<String> diets, BigDecimal earnBackFactor, DailyTargets targets) {
    }
}
