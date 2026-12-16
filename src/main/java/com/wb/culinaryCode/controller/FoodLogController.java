package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.tracking.TrackingDTOs.EatenRequest;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogEntryDTO;
import com.wb.culinaryCode.model.tracking.TrackingDTOs.FoodLogRequest;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.FoodLogService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The caller's food log. Every route needs a session ({@code SecurityConfig}). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FoodLogController {

    private final FoodLogService foodLogService;

    @GetMapping("/food-log")
    public List<FoodLogEntryDTO> list(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                      @AuthenticationPrincipal AuthUser user) {
        return foodLogService.list(date, user.id());
    }

    @PostMapping("/food-log")
    public ResponseEntity<FoodLogEntryDTO> log(@Valid @RequestBody FoodLogRequest request,
                                               @AuthenticationPrincipal AuthUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(foodLogService.log(request, user.id()));
    }

    @DeleteMapping("/food-log/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, @AuthenticationPrincipal AuthUser user) {
        foodLogService.delete(id, user.id());
        return ResponseEntity.noContent().build();
    }

    /** The body is optional; no body logs the entry's planned date and servings. */
    @PostMapping("/meal-plans/{planId}/entries/{entryId}/eaten")
    public FoodLogEntryDTO markEaten(@PathVariable UUID planId, @PathVariable UUID entryId,
                                     @Valid @RequestBody(required = false) EatenRequest request,
                                     @AuthenticationPrincipal AuthUser user) {
        return foodLogService.markEaten(planId, entryId, Objects.requireNonNullElse(request, EatenRequest.DEFAULTS),
                user.id());
    }
}
