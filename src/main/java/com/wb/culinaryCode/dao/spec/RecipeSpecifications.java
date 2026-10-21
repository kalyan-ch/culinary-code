package com.wb.culinaryCode.dao.spec;

import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.Tag;
import jakarta.persistence.criteria.Join;
import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

public class RecipeSpecifications {

    private RecipeSpecifications() {
    }

    /**
     * Everything the viewer may see: every published recipe, plus their own if they are signed
     * in. A null viewer is an anonymous visitor, who sees published recipes only.
     */
    public static Specification<Recipe> visibleTo(UUID userId) {
        return (root, query, cb) -> userId == null
                ? cb.isTrue(root.get("published"))
                : cb.or(cb.equal(root.get("userId"), userId), cb.isTrue(root.get("published")));
    }

    public static Specification<Recipe> ownedBy(UUID userId) {
        return (root, query, cb) -> cb.equal(root.get("userId"), userId);
    }

    /**
     * Case-insensitive substring match on the title. LIKE wildcards in the input are escaped so
     * "50%" means a literal percent sign, not "starts with 50".
     *
     * ponytail: lower(title) LIKE skips idx_recipes_title_trgm and scans; fine at hundreds of
     * rows. Switch to a native ILIKE (or pg_trgm similarity for typo tolerance) when it isn't.
     */
    public static Specification<Recipe> titleContains(String q) {
        return (root, query, cb) -> {
            if (q == null || q.isBlank()) {
                return null;
            }
            var escaped = q.trim().toLowerCase()
                    .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            return cb.like(cb.lower(root.get("title")), "%" + escaped + "%", '\\');
        };
    }

    public static Specification<Recipe> hasCuisine(String cuisine) {
        return (root, query, cb) -> cuisine == null ? null : cb.equal(root.get("cuisine"), cuisine);
    }

    public static Specification<Recipe> maxTotalTime(Integer minutes) {
        return (root, query, cb) -> minutes == null ? null : cb.le(root.get("totalTimeMinutes"), minutes);
    }

    public static Specification<Recipe> hasTag(String tagName) {
        return (root, query, cb) -> {
            if (tagName == null) {
                return null;
            }
            query.distinct(true);
            Join<Recipe, Tag> tagsJoin = root.join("tags");
            return cb.equal(cb.lower(tagsJoin.get("name")), tagName.toLowerCase());
        };
    }
}
