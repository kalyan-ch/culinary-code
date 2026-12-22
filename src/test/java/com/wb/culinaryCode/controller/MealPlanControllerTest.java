package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.controller.advice.GlobalExceptionHandler;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanDetail;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryDTO;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryUpdateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillResult;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSlot;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.NutrientMiss;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.OffTargetDay;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSummary;
import com.wb.culinaryCode.model.mealplan.MealType;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.MealPlanService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Wired standalone for the same reason as {@link RecipeControllerTest}. Anonymous 401s live in SecurityRulesTest. */
class MealPlanControllerTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAN_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID ENTRY_ID = UUID.fromString("50000000-0000-0000-0000-000000000001");
    private static final UUID RECIPE_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final LocalDate MON = LocalDate.of(2026, 10, 12);
    private static final String PLAN_JSON = "{\"name\":\"Week\",\"startDate\":\"2026-10-12\",\"endDate\":\"2026-10-18\"}";
    private static final String ENTRY_JSON =
            "{\"recipeId\":\"" + RECIPE_ID + "\",\"plannedDate\":\"2026-10-12\",\"mealType\":\"dinner\"}";

    private MealPlanService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(MealPlanService.class);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(USER_ID, "alice@example.com", "Alice", "hash"), null, List.of()));
        var validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new MealPlanController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    private static MealPlanEntryDTO entry() {
        return new MealPlanEntryDTO(ENTRY_ID, MON, MealType.dinner, 4, null, RECIPE_ID, "Jollof Rice", true, null);
    }

    private static MealPlanDetail detail() {
        return new MealPlanDetail(PLAN_ID, "Week", MON, MON.plusDays(6), List.of(entry()), null);
    }

    @Test
    @DisplayName("GET / returns the summaries as a bare array")
    void listReturnsArray() throws Exception {
        when(service.listPlans(USER_ID))
                .thenReturn(List.of(new MealPlanSummary(PLAN_ID, "Week", MON, MON.plusDays(6), 3)));

        mockMvc.perform(get("/api/v1/meal-plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(PLAN_ID.toString()))
                .andExpect(jsonPath("$[0].startDate").value("2026-10-12"))
                .andExpect(jsonPath("$[0].endDate").value("2026-10-18"))
                .andExpect(jsonPath("$[0].entryCount").value(3));
    }

    @Test
    @DisplayName("POST / returns 201 with a Location header and the detail in contract shape")
    void createReturns201() throws Exception {
        when(service.createPlan(new MealPlanRequest("Week", MON, MON.plusDays(6)), USER_ID)).thenReturn(detail());

        mockMvc.perform(post("/api/v1/meal-plans").contentType(MediaType.APPLICATION_JSON).content(PLAN_JSON))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/meal-plans/" + PLAN_ID))
                .andExpect(jsonPath("$.name").value("Week"))
                .andExpect(jsonPath("$.entries[0].id").value(ENTRY_ID.toString()))
                .andExpect(jsonPath("$.entries[0].plannedDate").value("2026-10-12"))
                .andExpect(jsonPath("$.entries[0].mealType").value("dinner"))
                .andExpect(jsonPath("$.entries[0].servings").value(4))
                .andExpect(jsonPath("$.entries[0].recipeId").value(RECIPE_ID.toString()))
                .andExpect(jsonPath("$.entries[0].recipeTitle").value("Jollof Rice"))
                .andExpect(jsonPath("$.entries[0].available").value(true));
    }

    @Test
    @DisplayName("POST / rejects a blank name and missing dates with field errors")
    void createValidation400() throws Exception {
        mockMvc.perform(post("/api/v1/meal-plans").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.startDate").exists())
                .andExpect(jsonPath("$.errors.endDate").exists());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("GET /{id} surfaces the service's 404 as {message}")
    void getReturns404() throws Exception {
        when(service.getPlan(PLAN_ID, USER_ID))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Meal plan not found"));

        mockMvc.perform(get("/api/v1/meal-plans/{id}", PLAN_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Meal plan not found"));
    }

    @Test
    @DisplayName("PUT /{id} returns 200, or 409 with a message when the range would orphan entries")
    void updateReturns200Or409() throws Exception {
        when(service.updatePlan(eq(PLAN_ID), any(MealPlanRequest.class), eq(USER_ID)))
                .thenReturn(detail())
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Move or remove them first."));

        mockMvc.perform(put("/api/v1/meal-plans/{id}", PLAN_ID).contentType(MediaType.APPLICATION_JSON).content(PLAN_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(PLAN_ID.toString()));
        mockMvc.perform(put("/api/v1/meal-plans/{id}", PLAN_ID).contentType(MediaType.APPLICATION_JSON).content(PLAN_JSON))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Move or remove them first."));
    }

    @Test
    @DisplayName("DELETE /{id} returns 204 with an empty body")
    void deleteReturns204() throws Exception {
        mockMvc.perform(delete("/api/v1/meal-plans/{id}", PLAN_ID))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        verify(service).deletePlan(PLAN_ID, USER_ID);
    }

    @Test
    @DisplayName("POST /{id}/entries returns 201 and passes a missing servings through as null")
    void addEntryReturns201() throws Exception {
        when(service.addEntry(PLAN_ID, new MealPlanEntryCreateRequest(RECIPE_ID, MON, MealType.dinner, null, null), USER_ID))
                .thenReturn(entry());

        mockMvc.perform(post("/api/v1/meal-plans/{id}/entries", PLAN_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(ENTRY_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(ENTRY_ID.toString()))
                .andExpect(jsonPath("$.notes").isEmpty());
    }

    @Test
    @DisplayName("POST /{id}/entries rejects missing fields and non-positive servings")
    void addEntryValidation400() throws Exception {
        mockMvc.perform(post("/api/v1/meal-plans/{id}/entries", PLAN_ID)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"servings\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.recipeId").exists())
                .andExpect(jsonPath("$.errors.plannedDate").exists())
                .andExpect(jsonPath("$.errors.mealType").exists())
                .andExpect(jsonPath("$.errors.servings").exists());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("an unknown or upper-case mealType is a 400, not a 500")
    void badMealTypeIs400() throws Exception {
        mockMvc.perform(post("/api/v1/meal-plans/{id}/entries", PLAN_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(ENTRY_JSON.replace("dinner", "DINNER")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("PUT /{id}/entries/{entryId} returns 200; servings is required")
    void updateEntry() throws Exception {
        when(service.updateEntry(eq(PLAN_ID), eq(ENTRY_ID), any(MealPlanEntryUpdateRequest.class), eq(USER_ID)))
                .thenReturn(entry());

        mockMvc.perform(put("/api/v1/meal-plans/{id}/entries/{entryId}", PLAN_ID, ENTRY_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plannedDate\":\"2026-10-12\",\"mealType\":\"dinner\",\"servings\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ENTRY_ID.toString()));
        mockMvc.perform(put("/api/v1/meal-plans/{id}/entries/{entryId}", PLAN_ID, ENTRY_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plannedDate\":\"2026-10-12\",\"mealType\":\"dinner\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.servings").exists());
    }

    @Test
    @DisplayName("DELETE /{id}/entries/{entryId} returns 204, or 404 for an entry of another plan")
    void removeEntry() throws Exception {
        var foreign = UUID.randomUUID();
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Entry not found"))
                .when(service).removeEntry(PLAN_ID, foreign, USER_ID);

        mockMvc.perform(delete("/api/v1/meal-plans/{id}/entries/{entryId}", PLAN_ID, ENTRY_ID))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/meal-plans/{id}/entries/{entryId}", PLAN_ID, foreign))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Entry not found"));
        verify(service, never()).deletePlan(any(), any());
    }

    @Test
    @DisplayName("POST /{id}/fill with no body or {} fills dinners over the whole plan and returns 200")
    void fillDefaults() throws Exception {
        var result = new MealPlanFillResult(5, List.of(new MealPlanSlot(MON, MealType.dinner)), 0, List.of());
        when(service.fillPlan(PLAN_ID, MealPlanFillRequest.DEFAULTS, USER_ID)).thenReturn(result);

        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", PLAN_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(5))
                .andExpect(jsonPath("$.unfilled[0].plannedDate").value("2026-10-12"))
                .andExpect(jsonPath("$.unfilled[0].mealType").value("dinner"));
        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", PLAN_ID).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(5));
    }

    @Test
    @DisplayName("POST /{id}/fill passes every field through")
    void fillPassesFields() throws Exception {
        var request = new MealPlanFillRequest(List.of(MealType.breakfast, MealType.snack), MON, MON.plusDays(2),
                true, "quick", "Italian", 30, 2000, 120, 200, 30, 70);
        when(service.fillPlan(PLAN_ID, request, USER_ID)).thenReturn(new MealPlanFillResult(0, List.of(), 3,
                List.of(new OffTargetDay(MON, List.of(new NutrientMiss("proteinG", 90, 120))))));

        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", PLAN_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mealTypes\":[\"breakfast\",\"snack\"],\"from\":\"2026-10-12\",\"to\":\"2026-10-14\","
                                + "\"includePublished\":true,\"tag\":\"quick\",\"cuisine\":\"Italian\",\"maxTotalMinutes\":30,"
                                + "\"dailyKcalTarget\":2000,\"dailyProteinG\":120,\"dailyCarbsG\":200,"
                                + "\"dailyFibreG\":30,\"dailyFatG\":70}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0))
                .andExpect(jsonPath("$.unfilled").isEmpty())
                .andExpect(jsonPath("$.excludedIncomplete").value(3))
                .andExpect(jsonPath("$.offTarget[0].plannedDate").value("2026-10-12"))
                .andExpect(jsonPath("$.offTarget[0].missed[0].nutrient").value("proteinG"))
                .andExpect(jsonPath("$.offTarget[0].missed[0].actual").value(90))
                .andExpect(jsonPath("$.offTarget[0].missed[0].target").value(120));
    }

    @Test
    @DisplayName("POST /{id}/fill: empty mealTypes, non-positive maxTotalMinutes or a bad mealType is a 400")
    void fillValidation400() throws Exception {
        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", PLAN_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mealTypes\":[],\"maxTotalMinutes\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.mealTypes").exists())
                .andExpect(jsonPath("$.errors.maxTotalMinutes").exists());
        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", PLAN_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mealTypes\":[\"DINNER\"]}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /{id}/fill surfaces the service's 404 and 400 as {message}")
    void fillErrors() throws Exception {
        var foreign = UUID.randomUUID();
        when(service.fillPlan(foreign, MealPlanFillRequest.DEFAULTS, USER_ID))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Meal plan not found"));
        when(service.fillPlan(eq(PLAN_ID), any(MealPlanFillRequest.class), eq(USER_ID)))
                .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "'to' must be on or after 'from'"));

        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", foreign))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Meal plan not found"));
        mockMvc.perform(post("/api/v1/meal-plans/{id}/fill", PLAN_ID).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":\"2026-10-14\",\"to\":\"2026-10-12\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("'to' must be on or after 'from'"));
    }
}
