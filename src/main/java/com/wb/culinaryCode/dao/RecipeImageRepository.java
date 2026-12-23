package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.recipe.RecipeImage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RecipeImageRepository extends JpaRepository<RecipeImage, UUID> {
}
