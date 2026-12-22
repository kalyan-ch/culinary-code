package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanDraft;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanGenerateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSaveRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.SavedPlan;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.MealPlanGeneratorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** The guided flow's endpoints, beside {@code MealPlanController}'s. Every route needs a session. */
@RestController
@RequestMapping("/api/v1/meal-plans")
@RequiredArgsConstructor
public class MealPlanGeneratorController {

    private final MealPlanGeneratorService generatorService;

    /** Stores nothing: the draft comes back to swap a meal or to save. */
    @PostMapping("/generate")
    public MealPlanDraft generate(@Valid @RequestBody MealPlanGenerateRequest request,
                                  @AuthenticationPrincipal AuthUser user) {
        return generatorService.generate(request, user.id());
    }

    @PostMapping("/from-draft")
    public ResponseEntity<SavedPlan> save(@Valid @RequestBody MealPlanSaveRequest request,
                                          @AuthenticationPrincipal AuthUser user) {
        var saved = generatorService.save(request, user.id());
        return ResponseEntity.created(URI.create("/api/v1/meal-plans/" + saved.plan().id())).body(saved);
    }

    /** Saves an edited draft over an existing plan, from "Edit" on the plan page. */
    @PutMapping("/{planId}/from-draft")
    public SavedPlan replace(@PathVariable UUID planId, @Valid @RequestBody MealPlanSaveRequest request,
                             @AuthenticationPrincipal AuthUser user) {
        return generatorService.replace(planId, request, user.id());
    }
}
