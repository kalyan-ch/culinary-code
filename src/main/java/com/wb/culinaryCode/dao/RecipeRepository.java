package com.wb.culinaryCode.dao;

import com.wb.culinaryCode.model.recipe.Recipe;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RecipeRepository extends JpaRepository<Recipe, UUID>, JpaSpecificationExecutor<Recipe> {

    /**
     * Fetches every tag in the same query (auto-fill sorts candidates into meal-type pools by
     * tag). The fetch is its own join, so a {@code hasTag} filter doesn't trim the loaded tags.
     */
    @Override
    @EntityGraph(attributePaths = "tags")
    List<Recipe> findAll(Specification<Recipe> spec);

    /** The import's duplicate check; {@code sourceUrl} is stored normalised. */
    Optional<Recipe> findFirstByUserIdAndSourceUrl(UUID userId, String sourceUrl);
}
