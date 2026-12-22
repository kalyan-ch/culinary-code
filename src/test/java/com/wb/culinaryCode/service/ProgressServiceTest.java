package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.MealPlanRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.dao.WeightLogRepository;
import com.wb.culinaryCode.model.mealplan.MealPlan;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.mealplan.PlanSettings;
import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.NutritionProfile.Activity;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import com.wb.culinaryCode.model.profile.NutritionProfile.Sex;
import com.wb.culinaryCode.model.tracking.ActivityDay;
import com.wb.culinaryCode.model.tracking.FoodLogEntry;
import com.wb.culinaryCode.model.tracking.WeightLog;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProgressServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 22);

    @Mock private NutritionProfileRepository profileRepository;
    @Mock private WeightLogRepository weightRepository;
    @Mock private FoodLogRepository foodLogRepository;
    @Mock private ActivityDayRepository activityRepository;
    @Mock private MealPlanRepository mealPlanRepository;

    private ProgressService service;

    @BeforeEach
    void setUp() {
        var activePlans = new ActivePlans(mealPlanRepository);
        var summaries = new DailySummaryService(profileRepository, foodLogRepository, activityRepository, activePlans);
        service = new ProgressService(profileRepository, weightRepository, foodLogRepository, activityRepository,
                activePlans, summaries);
    }

    @Test
    @DisplayName("estimate: days at the deficit, rounded up; none when moving away from the goal")
    void estimate() {
        // 5 kg × 7700 / 500 = 77 days.
        var losing = ProgressService.estimate(500, new BigDecimal("90"), new BigDecimal("85"), DAY, 0);
        assertThat(losing.days()).isEqualTo(77);
        assertThat(losing.reachBy()).isEqualTo(DAY.plusDays(77));
        // A surplus while trying to lose: never.
        assertThat(ProgressService.estimate(-200, new BigDecimal("90"), new BigDecimal("85"), DAY, 0).days()).isNull();
        // Gaining 2 kg at a 300 kcal surplus: 2 × 7700 / 300 = 51.3 → 52 days.
        assertThat(ProgressService.estimate(-300, new BigDecimal("60"), new BigDecimal("62"), DAY, 0).days()).isEqualTo(52);
        assertThat(ProgressService.estimate(500, new BigDecimal("85"), new BigDecimal("85"), DAY, 0).days()).isZero();
        assertThat(ProgressService.estimate(500, new BigDecimal("90"), null, DAY, 0).days()).isNull();
    }

    @Test
    @DisplayName("progress: planned from target vs maintenance, recent from the logged days, to the plan's goal weight")
    void progress() {
        // Male 35, 179 cm, 100 kg, moderate: BMR 1948.75; maintenance × 1.55 = 3021; resting × 1.2 = 2338.5.
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.of(NutritionProfile.builder().userId(USER_ID)
                .sex(Sex.male).age(35).heightCm(new BigDecimal("179")).weightKg(new BigDecimal("100"))
                .activity(Activity.moderate).build()));
        var plan = MealPlan.builder().name("Weight loss plan").settings(new PlanSettings(List.of(MealType.dinner),
                List.of(), 2000, null, null, null, null, false, null, Goal.lose, new BigDecimal("90"))).build();
        when(mealPlanRepository.findByUserIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDescCreatedAtDesc(
                USER_ID, DAY, DAY)).thenReturn(List.of(plan));
        when(weightRepository.findFirstByUserIdOrderByMeasuredOnDesc(USER_ID)).thenReturn(Optional.of(
                WeightLog.builder().measuredOn(DAY.minusDays(1)).weightKg(new BigDecimal("98.0")).build()));
        // Three logged days at 1800 kcal; one of them with 300 active kcal.
        when(foodLogRepository.findByUserIdAndEatenOnBetween(USER_ID, DAY.minusDays(14), DAY.minusDays(1))).thenReturn(
                List.of(food(DAY.minusDays(3), 1800), food(DAY.minusDays(2), 1000), food(DAY.minusDays(2), 800),
                        food(DAY.minusDays(1), 1800)));
        when(activityRepository.findByUserIdAndDayBetweenOrderByDayAsc(USER_ID, DAY.minusDays(14), DAY.minusDays(1)))
                .thenReturn(List.of(ActivityDay.builder().day(DAY.minusDays(1)).activeKcal(300).steps(0).build()));
        lenient().when(foodLogRepository.findByUserIdAndEatenOnOrderByCreatedAtAsc(any(), any())).thenReturn(List.of());
        lenient().when(activityRepository.findByUserIdAndDay(any(), any())).thenReturn(Optional.empty());

        var progress = service.progress(DAY, USER_ID);

        assertThat(progress.currentWeightKg()).isEqualByComparingTo("98.0");
        assertThat(progress.goalWeightKg()).isEqualByComparingTo("90");
        assertThat(progress.planName()).isEqualTo("Weight loss plan");
        assertThat(progress.maintenanceKcal()).isEqualTo(3021);
        assertThat(progress.targetKcal()).isEqualTo(2000);
        // Planned: 1021 a day; 8 kg × 7700 / 1021 = 60.3 → 61 days.
        assertThat(progress.planned().dailyDeficitKcal()).isEqualTo(1021);
        assertThat(progress.planned().days()).isEqualTo(61);
        // Recent: (538.5 + 538.5 + 838.5) / 3 = 638.5 → 639 a day; 8 × 7700 / 639 = 96.4 → 97 days.
        assertThat(progress.recent().dailyDeficitKcal()).isEqualTo(639);
        assertThat(progress.recent().days()).isEqualTo(97);
        assertThat(progress.recent().basedOnDays()).isEqualTo(3);
    }

    @Test
    @DisplayName("progress without a profile is a 409; with too few logged days there's no recent estimate")
    void edges() {
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.progress(DAY, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    private static FoodLogEntry food(LocalDate day, int kcal) {
        return FoodLogEntry.builder().eatenOn(day).kcal(BigDecimal.valueOf(kcal)).complete(true).build();
    }
}
