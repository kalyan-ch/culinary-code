package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.ActivityDayRepository;
import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.dao.WeightLogRepository;
import com.wb.culinaryCode.dao.WorkoutRepository;
import com.wb.culinaryCode.model.tracking.ActivityDay;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.ActivityDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.ActivityRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WeightDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WeightRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WorkoutDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WorkoutRequest;
import com.wb.culinaryCode.model.tracking.WeightLog;
import com.wb.culinaryCode.model.tracking.Workout;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the phone reads from Samsung Health or Health Connect. Every write is an upsert on a
 * natural key (day, or the health store's record id), so the app can safely re-upload.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HealthDataService {

    static final int MAX_RANGE_DAYS = 366;

    private final WeightLogRepository weightRepository;
    private final ActivityDayRepository activityRepository;
    private final WorkoutRepository workoutRepository;
    private final NutritionProfileRepository profileRepository;
    private final Clock clock;

    /** Upserts by day (the last one for a day wins), then sets the profile's weight to the newest weigh-in. */
    @Transactional
    public List<WeightDTO> saveWeights(List<WeightRequest> requests, UUID userId) {
        var byDay = requests.stream().collect(Collectors.toMap(WeightRequest::measuredOn, Function.identity(),
                (first, last) -> last, LinkedHashMap::new));
        var existing = weightRepository.findByUserIdAndMeasuredOnIn(userId, List.copyOf(byDay.keySet())).stream()
                .collect(Collectors.toMap(WeightLog::getMeasuredOn, Function.identity()));
        var saved = weightRepository.saveAll(byDay.values().stream().map(request -> {
            var log = existing.getOrDefault(request.measuredOn(),
                    WeightLog.builder().userId(userId).measuredOn(request.measuredOn()).build());
            log.setWeightKg(request.weightKg());
            log.setSource(request.source());
            return log;
        }).toList());
        weightRepository.flush();
        weightRepository.findFirstByUserIdOrderByMeasuredOnDesc(userId).ifPresent(latest ->
                profileRepository.findById(userId).ifPresent(profile -> profile.setWeightKg(latest.getWeightKg())));
        return saved.stream().map(HealthDataService::toDto).toList();
    }

    public List<WeightDTO> weights(LocalDate from, LocalDate to, UUID userId) {
        checkRange(from, to);
        return weightRepository.findByUserIdAndMeasuredOnBetweenOrderByMeasuredOnAsc(userId, from, to).stream()
                .map(HealthDataService::toDto).toList();
    }

    @Transactional
    public ActivityDTO putActivity(LocalDate day, ActivityRequest request, UUID userId) {
        var activity = activityRepository.findByUserIdAndDay(userId, day)
                .orElseGet(() -> ActivityDay.builder().userId(userId).day(day).build());
        activity.setSteps(request.steps());
        activity.setActiveKcal(request.activeKcal());
        activity.setTotalKcal(request.totalKcal());
        activity.setSource(request.source());
        activity.setSyncedAt(clock.instant());
        return toDto(activityRepository.save(activity));
    }

    public List<ActivityDTO> activity(LocalDate from, LocalDate to, UUID userId) {
        checkRange(from, to);
        return activityRepository.findByUserIdAndDayBetweenOrderByDayAsc(userId, from, to).stream()
                .map(HealthDataService::toDto).toList();
    }

    /** Upserts by the health store's record id (the last one for an id wins). */
    @Transactional
    public List<WorkoutDTO> saveWorkouts(List<WorkoutRequest> requests, UUID userId) {
        if (requests.stream().anyMatch(w -> w.endedAt().isBefore(w.startedAt()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A workout can't end before it starts");
        }
        var byId = requests.stream().collect(Collectors.toMap(WorkoutRequest::externalId, Function.identity(),
                (first, last) -> last, LinkedHashMap::new));
        var existing = workoutRepository.findByUserIdAndExternalIdIn(userId, byId.keySet()).stream()
                .collect(Collectors.toMap(Workout::getExternalId, Function.identity()));
        var saved = workoutRepository.saveAll(byId.values().stream().map(request -> {
            var workout = existing.getOrDefault(request.externalId(),
                    Workout.builder().userId(userId).externalId(request.externalId()).build());
            workout.setStartedAt(request.startedAt());
            workout.setEndedAt(request.endedAt());
            workout.setType(request.type());
            workout.setDurationMin(request.durationMin());
            workout.setKcal(request.kcal());
            workout.setDistanceM(request.distanceM());
            workout.setAvgHeartRate(request.avgHeartRate());
            workout.setSource(request.source());
            return workout;
        }).toList());
        return saved.stream().map(HealthDataService::toDto).toList();
    }

    /** Workouts starting on any day from {@code from} to {@code to}, with days counted in {@code zone}. */
    public List<WorkoutDTO> workouts(LocalDate from, LocalDate to, ZoneId zone, UUID userId) {
        checkRange(from, to);
        return workoutRepository.findByUserIdAndStartedAtGreaterThanEqualAndStartedAtLessThanOrderByStartedAtAsc(
                        userId, from.atStartOfDay(zone).toInstant(), to.plusDays(1).atStartOfDay(zone).toInstant())
                .stream().map(HealthDataService::toDto).toList();
    }

    private static void checkRange(LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'to' must be on or after 'from'");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A range can span at most " + MAX_RANGE_DAYS + " days");
        }
    }

    private static WeightDTO toDto(WeightLog w) {
        return new WeightDTO(w.getMeasuredOn(), w.getWeightKg(), w.getSource());
    }

    private static ActivityDTO toDto(ActivityDay a) {
        return new ActivityDTO(a.getDay(), a.getSteps(), a.getActiveKcal(), a.getTotalKcal(), a.getSource(),
                a.getSyncedAt());
    }

    private static WorkoutDTO toDto(Workout w) {
        return new WorkoutDTO(w.getId(), w.getExternalId(), w.getStartedAt(), w.getEndedAt(), w.getType(),
                w.getDurationMin(), w.getKcal(), w.getDistanceM(), w.getAvgHeartRate(), w.getSource());
    }
}
