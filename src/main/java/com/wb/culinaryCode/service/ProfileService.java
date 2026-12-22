package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.NutritionProfileRepository;
import com.wb.culinaryCode.model.profile.NutritionProfile;
import com.wb.culinaryCode.model.profile.NutritionProfile.Goal;
import com.wb.culinaryCode.model.profile.ProfileDTOs.DailyTargets;
import com.wb.culinaryCode.model.profile.ProfileDTOs;
import com.wb.culinaryCode.model.profile.ProfileDTOs.ProfileDTO;
import com.wb.culinaryCode.model.profile.ProfileDTOs.ProfileRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProfileService {

    private final NutritionProfileRepository profileRepository;

    public Optional<ProfileDTO> getProfile(UUID userId) {
        return profileRepository.findById(userId).map(ProfileService::toDto);
    }

    /** Creates or replaces the caller's profile. */
    @Transactional
    public ProfileDTO saveProfile(ProfileRequest request, UUID userId) {
        var profile = profileRepository.findById(userId)
                .orElseGet(() -> NutritionProfile.builder().userId(userId).build());
        profile.setSex(request.sex());
        profile.setAge(request.age());
        profile.setHeightCm(request.heightCm());
        profile.setWeightKg(request.weightKg());
        profile.setActivity(request.activity());
        profile.setDiets(diets(request.diets()));
        if (request.earnBackFactor() != null) {
            profile.setEarnBackFactor(request.earnBackFactor());
        }
        return toDto(profileRepository.save(profile));
    }

    @Transactional
    public void deleteProfile(UUID userId) {
        profileRepository.deleteById(userId);
    }

    /** Lowercased, deduplicated, and only diets from {@link ProfileDTOs#DIETS}. */
    static List<String> diets(List<String> requested) {
        if (requested == null) {
            return List.of();
        }
        var diets = requested.stream().map(diet -> diet.trim().toLowerCase(Locale.ROOT)).distinct().toList();
        var unknown = diets.stream().filter(diet -> !ProfileDTOs.DIETS.contains(diet)).toList();
        if (!unknown.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown diet: " + String.join(", ", unknown));
        }
        return diets;
    }

    private static ProfileDTO toDto(NutritionProfile p) {
        var targets = new EnumMap<Goal, DailyTargets>(Goal.class);
        for (var goal : Goal.values()) {
            targets.put(goal, TargetCalculator.forProfile(p, goal));
        }
        return new ProfileDTO(p.getSex(), p.getAge(), p.getHeightCm(), p.getWeightKg(), p.getActivity(),
                p.getDiets(), p.getEarnBackFactor(), targets);
    }
}
