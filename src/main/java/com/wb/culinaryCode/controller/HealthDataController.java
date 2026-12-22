package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.tracking.TrackingDTOs.ActivityDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.ActivityRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.DailySummary;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.Progress;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WeightBatch;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WeightDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WorkoutBatch;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.WorkoutDTO;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.DailySummaryService;
import com.wb.culinaryCode.service.HealthDataService;
import com.wb.culinaryCode.service.ProgressService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Health data uploaded by the phone, and the daily calorie summary built from it.
 * Every route needs a session ({@code SecurityConfig}). Dates are the phone's local days.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class HealthDataController {

    private final HealthDataService healthDataService;
    private final DailySummaryService dailySummaryService;
    private final ProgressService progressService;

    @PostMapping("/weight")
    public List<WeightDTO> saveWeights(@Valid @RequestBody WeightBatch batch, @AuthenticationPrincipal AuthUser user) {
        return healthDataService.saveWeights(batch.weights(), user.id());
    }

    @GetMapping("/weight")
    public List<WeightDTO> weights(@RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                                   @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate to,
                                   @AuthenticationPrincipal AuthUser user) {
        return healthDataService.weights(from, to, user.id());
    }

    @PutMapping("/activity/{date}")
    public ActivityDTO putActivity(@PathVariable @DateTimeFormat(iso = ISO.DATE) LocalDate date,
                                   @Valid @RequestBody ActivityRequest request,
                                   @AuthenticationPrincipal AuthUser user) {
        return healthDataService.putActivity(date, request, user.id());
    }

    @GetMapping("/activity")
    public List<ActivityDTO> activity(@RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                                      @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate to,
                                      @AuthenticationPrincipal AuthUser user) {
        return healthDataService.activity(from, to, user.id());
    }

    @PostMapping("/workouts")
    public List<WorkoutDTO> saveWorkouts(@Valid @RequestBody WorkoutBatch batch,
                                         @AuthenticationPrincipal AuthUser user) {
        return healthDataService.saveWorkouts(batch.workouts(), user.id());
    }

    /** {@code zone} decides where each day starts, e.g. America/New_York; UTC when left out. */
    @GetMapping("/workouts")
    public List<WorkoutDTO> workouts(@RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                                     @RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate to,
                                     @RequestParam(defaultValue = "UTC") ZoneId zone,
                                     @AuthenticationPrincipal AuthUser user) {
        return healthDataService.workouts(from, to, zone, user.id());
    }

    /** Time to the plan's goal weight, at the planned and the recently logged deficit. */
    @GetMapping("/progress")
    public Progress progress(@RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate date,
                             @AuthenticationPrincipal AuthUser user) {
        return progressService.progress(date, user.id());
    }

    @GetMapping("/daily-summary")
    public DailySummary dailySummary(@RequestParam @DateTimeFormat(iso = ISO.DATE) LocalDate date,
                                     @AuthenticationPrincipal AuthUser user) {
        return dailySummaryService.summary(date, user.id());
    }
}
