package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.controller.advice.GlobalExceptionHandler;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListCreateRequest;
import com.wb.culinaryCode.model.grocery.GroceryListDTOs.GroceryListDetail;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.GroceryListService;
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

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Wired standalone like {@link MealPlanControllerTest}. Anonymous 401s live in SecurityRulesTest. */
class GroceryListControllerTest {

    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PLAN_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID LIST_ID = UUID.fromString("60000000-0000-0000-0000-000000000001");

    private GroceryListService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(GroceryListService.class);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthUser(USER_ID, "alice@example.com", "Alice", "hash"), null, List.of()));
        var validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new GroceryListController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST / returns 201 with a Location header for a list made from a plan")
    void createReturns201() throws Exception {
        when(service.createList(new GroceryListCreateRequest("Groceries", PLAN_ID), USER_ID))
                .thenReturn(new GroceryListDetail(LIST_ID, "Groceries", PLAN_ID, "Week", List.of(), null, null));

        mockMvc.perform(post("/api/v1/grocery-lists").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Groceries\",\"mealPlanId\":\"" + PLAN_ID + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/grocery-lists/" + LIST_ID))
                .andExpect(jsonPath("$.mealPlanName").value("Week"));
    }

    @Test
    @DisplayName("POST / without a meal plan makes a casual list")
    void createCasualList() throws Exception {
        when(service.createList(new GroceryListCreateRequest("Odds and ends", null), USER_ID))
                .thenReturn(new GroceryListDetail(LIST_ID, "Odds and ends", null, null, List.of(), null, null));

        mockMvc.perform(post("/api/v1/grocery-lists").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Odds and ends\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mealPlanId").doesNotExist());
    }
}
