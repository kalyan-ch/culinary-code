package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.model.mealplan.PlanSettings;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.NutritionProfile.Activity;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import com.wb.culinaryCode.model.profile.NutritionProfile.Sex;
import com.wb.culinaryCode.model.tracking.ActivityDay;
import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DailySummaryServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);

    @Mock
    private NutritionProfileRepository profileRepository;

    @Mock
    private FoodLogRepository foodLogRepository;

    @Mock
    private ActivityDayRepository activityRepository;

    @Mock
    private MealPlanRepository mealPlanRepository;

    private DailySummaryService service;

    @BeforeEach
    void setUp() {
        service = new DailySummaryService(profileRepository, foodLogRepository, activityRepository,
                new ActivePlans(mealPlanRepository));
    }

    /** BMR 1780 × 1.2 = 2136 (maintain); − 500 = 1636 kcal (lose). */
    private void profile(String earnBack) {
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.of(NutritionProfile.builder().userId(USER_ID)
                .sex(Sex.male).age(30).heightCm(new BigDecimal("180")).weightKg(new BigDecimal("80"))
                .activity(Activity.sedentary).earnBackFactor(new BigDecimal(earnBack)).build()));
    }

    private void plans(MealPlan... plans) {
        when(mealPlanRepository.findByUserIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDescCreatedAtDesc(
                USER_ID, DAY, DAY)).thenReturn(List.of(plans));
    }

    private static MealPlan plan(String name, Integer kcal, Integer protein) {
        return MealPlan.builder().name(name).settings(kcal == null ? null
                : new PlanSettings(List.of(MealType.dinner), List.of(), kcal, protein, null, null, null, false, null,
                null, null)).build();
    }

    /** The most recent plan, outside today, whose goal carries over to days no plan covers. */
    private void latestGoal(Goal goal) {
        when(mealPlanRepository.findByUserIdOrderByStartDateDescCreatedAtDesc(USER_ID)).thenReturn(List.of(
                MealPlan.builder().name("Last month").settings(new PlanSettings(List.of(MealType.dinner), List.of(),
                        null, null, null, null, null, false, null, goal, null)).build()));
    }

    private static FoodLogEntry food(int kcal, String protein, boolean complete) {
        return FoodLogEntry.builder().kcal(BigDecimal.valueOf(kcal))
                .proteinG(protein == null ? null : new BigDecimal(protein)).complete(complete).build();
    }

    @Test
    @DisplayName("remaining = target + factor × active kcal − eaten")
    void remaining() {
        profile("0.5");
        latestGoal(Goal.lose);
        when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(USER_ID, DAY))
                .thenReturn(List.of(food(600, "30.0", true), food(95, null, true)));
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.of(
                ActivityDay.builder().steps(8000).activeKcal(401).build()));

        var summary = service.summary(DAY, USER_ID);

        assertThat(summary.targets().kcal()).isEqualTo(1636);
        assertThat(summary.eaten().kcal()).isEqualTo(695);
        assertThat(summary.eaten().proteinG()).isEqualByComparingTo("30.0");
        assertThat(summary.eaten().complete()).isTrue();
        assertThat(summary.earnedBackKcal()).isEqualTo(201);
        assertThat(summary.remainingKcal()).isEqualTo(1636 + 201 - 695);
        assertThat(summary.steps()).isEqualTo(8000);
        assertThat(summary.lowTarget()).isFalse();
        assertThat(summary.targetSource()).isEqualTo("profile");
    }

    @Test
    @DisplayName("no activity uploaded yet: zero steps and nothing earned back; a partial entry marks eaten incomplete")
    void noActivity() {
        profile("1");
        latestGoal(Goal.lose);
        when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(USER_ID, DAY))
                .thenReturn(List.of(food(300, null, false)));
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.empty());

        var summary = service.summary(DAY, USER_ID);

        assertThat(summary.activeKcal()).isZero();
        assertThat(summary.earnedBackKcal()).isZero();
        assertThat(summary.remainingKcal()).isEqualTo(1636 - 300);
        assertThat(summary.eaten().complete()).isFalse();
    }

    @Test
    @DisplayName("no plan has a goal: the profile's formula for maintain")
    void noPlanGoalMeansMaintain() {
        profile("0.5");
        when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(USER_ID, DAY)).thenReturn(List.of());
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.empty());

        var summary = service.summary(DAY, USER_ID);

        assertThat(summary.targets().kcal()).isEqualTo(2136);
        assertThat(summary.targetSource()).isEqualTo("profile");
    }

    @Test
    @DisplayName("a plan covering the day with a calorie target sets the target; unset macros scale from the formula")
    void planTargetWins() {
        profile("0.5");
        plans(plan("No targets", null, null), plan("Cut", 1800, 150));
        when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(USER_ID, DAY)).thenReturn(List.of());
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.empty());

        var summary = service.summary(DAY, USER_ID);

        assertThat(summary.targets().kcal()).isEqualTo(1800);
        assertThat(summary.targets().proteinG()).isEqualTo(150);
        // The formula's fat (no plan goal, so maintain: 2136 kcal), scaled to 1800.
        var formula = TargetCalculator.forProfile(profileRepository.findById(USER_ID).orElseThrow(), Goal.maintain);
        assertThat(summary.targets().fatG()).isEqualTo(Math.round(formula.fatG() * 1800f / 2136));
        assertThat(summary.remainingKcal()).isEqualTo(1800);
        assertThat(summary.targetSource()).isEqualTo("plan");
        assertThat(summary.planName()).isEqualTo("Cut");
        assertThat(summary.lowTarget()).isFalse();
    }

    @Test
    @DisplayName("a plan target under the safe floor is flagged")
    void planTargetBelowFloor() {
        profile("0.5");
        plans(plan("Crash", 1300, null));
        when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(USER_ID, DAY)).thenReturn(List.of());
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.empty());

        assertThat(service.summary(DAY, USER_ID).lowTarget()).isTrue(); // male floor is 1500
    }

    @Test
    @DisplayName("no profile but a plan target: works, with unset macros at 0 and the default earn-back")
    void planWithoutProfile() {
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.empty());
        plans(plan("Cut", 1800, null));
        when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(USER_ID, DAY)).thenReturn(List.of());
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.of(
                ActivityDay.builder().steps(5000).activeKcal(200).build()));

        var summary = service.summary(DAY, USER_ID);

        assertThat(summary.targets().kcal()).isEqualTo(1800);
        assertThat(summary.targets().proteinG()).isZero();
        assertThat(summary.earnedBackKcal()).isEqualTo(100);
        assertThat(summary.targetSource()).isEqualTo("plan");
    }

    @Test
    @DisplayName("no profile and no plan target: 409, since there's no target to count against")
    void noProfile409() {
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.empty());
        plans();

        assertThatThrownBy(() -> service.summary(DAY, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    @DisplayName("eaten: fiber is totaled like protein, with entries of unknown fiber counted as 0")
    void fiberTotals() {
        var withFiber = FoodLogEntry.builder().kcal(BigDecimal.valueOf(400)).fibreG(new BigDecimal("6.5")).complete(true).build();
        var unknown = FoodLogEntry.builder().kcal(BigDecimal.valueOf(95)).complete(true).build();
        var more = FoodLogEntry.builder().kcal(BigDecimal.valueOf(300)).fibreG(new BigDecimal("4.0")).complete(true).build();

        var eaten = DailySummaryService.eaten(List.of(withFiber, unknown, more));

        assertThat(eaten.fibreG()).isEqualByComparingTo("10.5");
        assertThat(eaten.kcal()).isEqualTo(795);
    }
}
