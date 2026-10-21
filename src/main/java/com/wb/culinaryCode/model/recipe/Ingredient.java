package com.wb.culinaryCode.model.recipe;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ingredients")
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class Ingredient {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private String name;

    private String category;

    @Column(name = "default_unit")
    private String defaultUnit;

    /** {@code null} marks a curated ingredient shared by everyone; otherwise its creator. */
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    // Nutrition per 100 g, seeded from USDA for curated rows only; all null for invented ones.
    // Read-only as far as the API goes. See NUTRITION_PLAN.md.
    @Column(name = "fdc_id")
    private Integer fdcId;
    private BigDecimal kcal;
    @Column(name = "protein_g")
    private BigDecimal proteinG;
    @Column(name = "carbs_g")
    private BigDecimal carbsG;
    @Column(name = "fat_g")
    private BigDecimal fatG;
    @Column(name = "sat_fat_g")
    private BigDecimal satFatG;
    @Column(name = "fibre_g")
    private BigDecimal fibreG;
    @Column(name = "sugars_g")
    private BigDecimal sugarsG;
    @Column(name = "sodium_mg")
    private BigDecimal sodiumMg;
    /** Turns a volume unit into grams. */
    @Column(name = "grams_per_ml")
    private BigDecimal gramsPerMl;
    /** Weight of one {@code default_unit} when that's a count unit (each, clove, stalk, sheet). */
    @Column(name = "grams_per_piece")
    private BigDecimal gramsPerPiece;
}
