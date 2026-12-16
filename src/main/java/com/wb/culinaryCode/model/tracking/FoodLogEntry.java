package com.wb.culinaryCode.model.tracking;

import com.wb.culinaryCode.model.mealplan.MealType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Something eaten, with its nutrition copied in when logged so later recipe edits don't rewrite history. */
@Entity
@Table(name = "food_log_entries")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FoodLogEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "eaten_on")
    private LocalDate eatenOn;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "meal_type")
    private MealType mealType;

    /** Ids, not associations: the entry outlives the recipe or plan entry (SET NULL). */
    @Column(name = "recipe_id")
    private UUID recipeId;

    @Column(name = "plan_entry_id")
    private UUID planEntryId;

    private BigDecimal servings;

    private String name;

    private BigDecimal kcal;

    @Column(name = "protein_g")
    private BigDecimal proteinG;

    @Column(name = "carbs_g")
    private BigDecimal carbsG;

    @Column(name = "fat_g")
    private BigDecimal fatG;

    @Column(name = "fibre_g")
    private BigDecimal fibreG;

    /** False when the recipe's nutrition was partial; shown with a "partial" marker. */
    private boolean complete;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}
