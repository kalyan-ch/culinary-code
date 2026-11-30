package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.profile.NutritionProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Keyed by user id: one profile per user. */
public interface NutritionProfileRepository extends JpaRepository<NutritionProfile, UUID> {
}
