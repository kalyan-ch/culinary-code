package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.controller.advice.GlobalExceptionHandler;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.model.profile.ProfileDTOs.DailyTargets;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.ActivityRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.DailySummary;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.Eaten;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.EatenRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogEntryDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogRequest;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.DailySummaryService;
import com.wb.culinaryCode.service.FoodLogService;
import com.wb.culinaryCode.service.HealthDataService;
import com.wb.culinaryCode.service.ProgressService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Food log and health-data routes, wired standalone like {@link MealPlanControllerTest}. */
class TrackingControllersTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAN_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID ENTRY_ID = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 15);

    private FoodLogService foodLog;
    private HealthDataService health;
    private DailySummaryService summaries;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        foodLog = mock(FoodLogService.class);
        health = mock(HealthDataService.class);
        summaries = mock(DailySummaryService.class);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(USER_ID, "alice@example.com", "Alice", "hash"), null, List.of()));
        var validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new FoodLogController(foodLog),
                        new HealthDataController(health, summaries, mock(ProgressService.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private static FoodLogEntryDTO logged() {
        return new FoodLogEntryDTO(UUID.randomUUID(), DAY, MealType.snack, null, null, BigDecimal.ONE, "Apple",
                new BigDecimal("95"), null, null, null, null, true);
    }

    @Test
    @DisplayName("POST /food-log: 201 with the entry; a missing date or meal is a 400")
    void logFood() throws Exception {
        var request = new FoodLogRequest(DAY, MealType.snack, null, null, "Apple", 95);
        when(foodLog.log(request, USER_ID)).thenReturn(logged());

        mockMvc.perform(post("/api/v1/food-log").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eatenOn\":\"2026-12-15\",\"mealType\":\"snack\",\"name\":\"Apple\",\"kcal\":95}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Apple"))
                .andExpect(jsonPath("$.kcal").value(95));

        mockMvc.perform(post("/api/v1/food-log").contentType(MediaType.APPLICATION_JSON).content("{\"kcal\":-1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /meal-plans/{plan}/entries/{entry}/eaten: no body means the defaults")
    void markEatenNoBody() throws Exception {
        when(foodLog.markEaten(PLAN_ID, ENTRY_ID, EatenRequest.DEFAULTS, USER_ID)).thenReturn(logged());

        mockMvc.perform(post("/api/v1/meal-plans/" + PLAN_ID + "/entries/" + ENTRY_ID + "/eaten"))
                .andExpect(status().isOk());
        verify(foodLog).markEaten(PLAN_ID, ENTRY_ID, EatenRequest.DEFAULTS, USER_ID);
    }

    @Test
    @DisplayName("PUT /activity/{date}: the day comes from the path; negative steps are a 400")
    void putActivity() throws Exception {
        mockMvc.perform(put("/api/v1/activity/2026-12-15").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"steps\":9000,\"activeKcal\":420,\"source\":\"samsung\"}"))
                .andExpect(status().isOk());
        verify(health).putActivity(DAY, new ActivityRequest(9000, 420, null, "samsung"), USER_ID);

        mockMvc.perform(put("/api/v1/activity/2026-12-15").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"steps\":-1,\"activeKcal\":0,\"source\":\"samsung\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /weight: a batch; an out-of-range weight anywhere in it is a 400 and nothing is saved")
    void weightBatchValidation() throws Exception {
        mockMvc.perform(post("/api/v1/weight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weights\":[{\"measuredOn\":\"2026-12-15\",\"weightKg\":80.2,\"source\":\"samsung\"},"
                                + "{\"measuredOn\":\"2026-12-14\",\"weightKg\":3,\"source\":\"samsung\"}]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(health);

        mockMvc.perform(post("/api/v1/weight").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weights\":[{\"measuredOn\":\"2026-12-15\",\"weightKg\":80.2,\"source\":\"samsung\"}]}"))
                .andExpect(status().isOk());
        verify(health).saveWeights(anyList(), any());
    }

    @Test
    @DisplayName("GET /workouts: zone defaults to UTC, and an unknown zone is a 400")
    void workoutsZone() throws Exception {
        mockMvc.perform(get("/api/v1/workouts").param("from", "2026-12-01").param("to", "2026-12-15"))
                .andExpect(status().isOk());
        verify(health).workouts(LocalDate.of(2026, 12, 1), DAY, ZoneId.of("UTC"), USER_ID);

        mockMvc.perform(get("/api/v1/workouts").param("from", "2026-12-01").param("to", "2026-12-15")
                        .param("zone", "Mars/Olympus"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /daily-summary: the budget in contract shape")
    void dailySummary() throws Exception {
        when(summaries.summary(DAY, USER_ID)).thenReturn(new DailySummary(DAY, new DailyTargets(1636, 128, 150, 23, 55),
                new Eaten(695, new BigDecimal("30.0"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, true),
                8000, 401, new BigDecimal("0.50"), 201, 1142, false, "plan", "Week of Dec 14"));

        mockMvc.perform(get("/api/v1/daily-summary").param("date", "2026-12-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value("2026-12-15"))
                .andExpect(jsonPath("$.targets.kcal").value(1636))
                .andExpect(jsonPath("$.eaten.kcal").value(695))
                .andExpect(jsonPath("$.earnedBackKcal").value(201))
                .andExpect(jsonPath("$.remainingKcal").value(1142))
                .andExpect(jsonPath("$.lowTarget").value(false))
                .andExpect(jsonPath("$.targetSource").value("plan"))
                .andExpect(jsonPath("$.planName").value("Week of Dec 14"));
    }
}
