package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.dao.WeightLogRepository;
import com.wb.culinaryCode.dao.WorkoutRepository;
import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.tracking.ActivityDay;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.ActivityRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WeightRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WorkoutRequest;
import com.wb.culinaryCode.model.tracking.WeightLog;
import com.wb.culinaryCode.model.tracking.Workout;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthDataServiceTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);
    private static final Instant NOW = Instant.parse("2026-12-15T20:00:00Z");

    @Mock
    private WeightLogRepository weightRepository;

    @Mock
    private ActivityDayRepository activityRepository;

    @Mock
    private WorkoutRepository workoutRepository;

    @Mock
    private NutritionProfileRepository profileRepository;

    private HealthDataService service;

    @BeforeEach
    void setUp() {
        service = new HealthDataService(weightRepository, activityRepository, workoutRepository, profileRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static WeightRequest weight(LocalDate day, String kg) {
        return new WeightRequest(day, new BigDecimal(kg), "samsung");
    }

    @Test
    @DisplayName("weights: upsert by day, the last one for a day wins, and the profile takes the newest weight")
    void saveWeights() {
        var stored = WeightLog.builder().id(UUID.randomUUID()).userId(USER_ID).measuredOn(DAY.minusDays(1))
                .weightKg(new BigDecimal("81.0")).source("samsung").build();
        when(weightRepository.findByUserIdAndMeasuredOnIn(USER_ID, List.of(DAY.minusDays(1), DAY)))
                .thenReturn(List.of(stored));
        when(weightRepository.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));
        var latest = WeightLog.builder().measuredOn(DAY).weightKg(new BigDecimal("79.6")).build();
        when(weightRepository.findFirstByUserIdOrderByMeasuredOnDesc(USER_ID)).thenReturn(Optional.of(latest));
        var profile = NutritionProfile.builder().userId(USER_ID).weightKg(new BigDecimal("82.0")).build();
        when(profileRepository.findById(USER_ID)).thenReturn(Optional.of(profile));

        var saved = service.saveWeights(List.of(weight(DAY.minusDays(1), "80.4"), weight(DAY, "80.0"),
                weight(DAY, "79.6")), USER_ID);

        assertThat(saved).extracting(w -> w.weightKg().toPlainString()).containsExactly("80.4", "79.6");
        assertThat(stored.getWeightKg()).isEqualByComparingTo("80.4");
        assertThat(profile.getWeightKg()).isEqualByComparingTo("79.6");
    }

    @Test
    @DisplayName("activity: a second upload for the day replaces the first and stamps the sync time")
    void putActivityReplaces() {
        var existing = ActivityDay.builder().id(UUID.randomUUID()).userId(USER_ID).day(DAY).steps(3000)
                .activeKcal(100).source("samsung").build();
        when(activityRepository.findByUserIdAndDay(USER_ID, DAY)).thenReturn(Optional.of(existing));
        when(activityRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        var saved = service.putActivity(DAY, new ActivityRequest(9000, 420, null, "samsung"), USER_ID);

        assertThat(saved.steps()).isEqualTo(9000);
        assertThat(saved.activeKcal()).isEqualTo(420);
        assertThat(saved.syncedAt()).isEqualTo(NOW);
        assertThat(existing.getSteps()).isEqualTo(9000);
    }

    @Test
    @DisplayName("workouts: upsert by record id, so a re-upload updates instead of duplicating")
    void saveWorkoutsUpserts() {
        var start = Instant.parse("2026-12-15T07:00:00Z");
        var existing = Workout.builder().id(UUID.randomUUID()).userId(USER_ID).externalId("run-1").build();
        when(workoutRepository.findByUserIdAndExternalIdIn(any(), any())).thenReturn(List.of(existing));
        when(workoutRepository.saveAll(anyList())).thenAnswer(call -> call.getArgument(0));

        var saved = service.saveWorkouts(List.of(
                new WorkoutRequest("run-1", start, start.plusSeconds(1800), "running", 30, 310, 5000, 150, "samsung"),
                new WorkoutRequest("walk-1", start, start.plusSeconds(600), "walking", 10, 40, null, null, "samsung")),
                USER_ID);

        assertThat(saved).hasSize(2);
        assertThat(saved.getFirst().id()).isEqualTo(existing.getId());
        assertThat(existing.getKcal()).isEqualTo(310);
        assertThat(saved.get(1).externalId()).isEqualTo("walk-1");
    }

    @Test
    @DisplayName("workouts: one that ends before it starts is a 400 and nothing is saved")
    void workoutEndsBeforeStart400() {
        var start = Instant.parse("2026-12-15T07:00:00Z");
        assertThatThrownBy(() -> service.saveWorkouts(List.of(
                new WorkoutRequest("x", start, start.minusSeconds(1), "running", 0, null, null, null, "samsung")),
                USER_ID))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(workoutRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("workouts by day: the range runs from local midnight to the next midnight after 'to'")
    void workoutsUseZone() {
        var zone = ZoneId.of("America/New_York");
        service.workouts(DAY, DAY, zone, USER_ID);
        verify(workoutRepository).findByUserIdAndStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtAsc(
                USER_ID, Instant.parse("2026-12-15T05:00:00Z"), Instant.parse("2026-12-16T05:00:00Z"));
    }

    @Test
    @DisplayName("ranges: 'to' before 'from', or longer than a year, is a 400")
    void badRanges() {
        assertThatThrownBy(() -> service.activity(DAY, DAY.minusDays(1), USER_ID))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.weights(DAY.minusDays(HealthDataService.MAX_RANGE_DAYS), DAY, USER_ID))
                .isInstanceOf(ResponseStatusException.class);
    }
}
