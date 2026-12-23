package com.wb.culinaryCode.model.recipe;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** A recipe's image, stored so it's served from our API instead of hotlinked. Keyed by the recipe. */
@Entity
@Table(name = "recipe_images")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecipeImage {

    @Id
    @Column(name = "recipe_id")
    private UUID recipeId;

    @Column(name = "content_type")
    private String contentType;

    // Postgres bytea; the length only sizes H2's column in tests.
    @Column(length = 4 * 1024 * 1024)
    private byte[] data;

    @Column(name = "source_url")
    private String sourceUrl;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
