package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.profile.ProfileDTOs.ProfileDTO;
import com.wb.culinaryCode.model.profile.ProfileDTOs.ProfileRequest;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.ProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's nutrition profile. Every route needs a session ({@code SecurityConfig}). */
@RestController
@RequestMapping("/api/v1/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;

    /** 204 when the caller hasn't saved one yet. */
    @GetMapping
    public ResponseEntity<ProfileDTO> getProfile(@AuthenticationPrincipal AuthUser user) {
        return profileService.getProfile(user.id()).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping
    public ProfileDTO saveProfile(@Valid @RequestBody ProfileRequest request, @AuthenticationPrincipal AuthUser user) {
        return profileService.saveProfile(request, user.id());
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteProfile(@AuthenticationPrincipal AuthUser user) {
        profileService.deleteProfile(user.id());
        return ResponseEntity.noContent().build();
    }
}
