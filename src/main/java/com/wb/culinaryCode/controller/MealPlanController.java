package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanDetail;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryCreateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryDTO;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanEntryUpdateRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanFillResult;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanRequest;
import com.wb.culinaryCode.model.mealplan.MealPlanDTOs.MealPlanSummary;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.MealPlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Every route needs a session ({@code SecurityConfig}), so {@code user} is never null here. */
@RestController
@RequestMapping("/api/v1/meal-plans")
@RequiredArgsConstructor
public class MealPlanController {

    private final MealPlanService mealPlanService;

    @GetMapping
    public List<MealPlanSummary> listPlans(@AuthenticationPrincipal AuthUser user) {
        return mealPlanService.listPlans(user.id());
    }

    @PostMapping
    public ResponseEntity<MealPlanDetail> createPlan(@Valid @RequestBody MealPlanRequest request,
                                                     @AuthenticationPrincipal AuthUser user) {
        var created = mealPlanService.createPlan(request, user.id());
        return ResponseEntity.created(URI.create("/api/v1/meal-plans/" + created.id())).body(created);
    }

    @GetMapping("/{planId}")
    public MealPlanDetail getPlan(@PathVariable UUID planId, @AuthenticationPrincipal AuthUser user) {
        return mealPlanService.getPlan(planId, user.id());
    }

    @PutMapping("/{planId}")
    public MealPlanDetail updatePlan(@PathVariable UUID planId, @Valid @RequestBody MealPlanRequest request,
                                     @AuthenticationPrincipal AuthUser user) {
        return mealPlanService.updatePlan(planId, request, user.id());
    }

    @DeleteMapping("/{planId}")
    public ResponseEntity<Void> deletePlan(@PathVariable UUID planId, @AuthenticationPrincipal AuthUser user) {
        mealPlanService.deletePlan(planId, user.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{planId}/entries")
    public ResponseEntity<MealPlanEntryDTO> addEntry(@PathVariable UUID planId,
                                                     @Valid @RequestBody MealPlanEntryCreateRequest request,
                                                     @AuthenticationPrincipal AuthUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mealPlanService.addEntry(planId, request, user.id()));
    }

    /** The body is optional; no body means the defaults (fill every dinner in the plan). */
    @PostMapping("/{planId}/fill")
    public MealPlanFillResult fillPlan(@PathVariable UUID planId,
                                       @Valid @RequestBody(required = false) MealPlanFillRequest request,
                                       @AuthenticationPrincipal AuthUser user) {
        return mealPlanService.fillPlan(planId, Objects.requireNonNullElse(request, MealPlanFillRequest.DEFAULTS),
                user.id());
    }

    @PutMapping("/{planId}/entries/{entryId}")
    public MealPlanEntryDTO updateEntry(@PathVariable UUID planId, @PathVariable UUID entryId,
                                        @Valid @RequestBody MealPlanEntryUpdateRequest request,
                                        @AuthenticationPrincipal AuthUser user) {
        return mealPlanService.updateEntry(planId, entryId, request, user.id());
    }

    @DeleteMapping("/{planId}/entries/{entryId}")
    public ResponseEntity<Void> removeEntry(@PathVariable UUID planId, @PathVariable UUID entryId,
                                            @AuthenticationPrincipal AuthUser user) {
        mealPlanService.removeEntry(planId, entryId, user.id());
        return ResponseEntity.noContent().build();
    }
}
