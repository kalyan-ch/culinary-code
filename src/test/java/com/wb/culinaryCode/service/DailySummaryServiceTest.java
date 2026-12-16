package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.FoodLogRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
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

    private DailySummaryService service;

    @BeforeEach
    void setUp() {
        service = new DailySummaryService(profileRepository, foodLogRepository, activityRepository);
    }

    /** BMR 1780 × 1.2 = 2136, − 500 = 1636 kcal target. */
    private void profile(String earnBack) {
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.of(NutritionProfile.builder().userId(USER_ID)
                .sex(Sex.male).age(30).heightCm(new BigDecimal("180")).weightKg(new BigDecimal("80"))
                .activity(Activity.sedentary).goal(Goal.lose).earnBackFactor(new BigDecimal(earnBack)).build()));
    }

    private static FoodLogEntry food(int kcal, String protein, boolean complete) {
        return FoodLogEntry.builder().kcal(BigDecimal.valueOf(kcal))
                .proteinG(protein == null ? null : new BigDecimal(protein)).complete(complete).build();
    }

    @Test
    @DisplayName("remaining = target + factor × active kcal − eaten")
    void remaining() {
        profile("0.5");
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
    }

    @Test
    @DisplayName("no activity uploaded yet: zero steps and nothing earned back; a partial entry marks eaten incomplete")
    void noActivity() {
        profile("1");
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
    @DisplayName("no profile: 409, since there's no target to count against")
    void noProfile409() {
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.summary(DAY, USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }
}
