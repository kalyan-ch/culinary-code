package com.wb.culinaryCode.model.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** The user's answers to "about you", kept to prefill the next plan. One per user. */
@Entity
@Getter
@Setter
@Table(name = "nutrition_profiles")
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class NutritionProfile {

    public enum Sex { male, female }

    public enum Activity { sedentary, light, moderate, active, very_active }

    public enum Goal { lose, maintain, gain }

    public static final BigDecimal DEFAULT_EARN_BACK = new BigDecimal("0.50");

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    private Sex sex;

    private Integer age;

    @Column(name = "height_cm")
    private BigDecimal heightCm;

    @Column(name = "weight_kg")
    private BigDecimal weightKg;

    @Enumerated(EnumType.STRING)
    private Activity activity;

    @Enumerated(EnumType.STRING)
    private Goal goal;

    @Convert(converter = CommaListConverter.class)
    private List<String> diets;

    /** Share of the day's active calories added back to the budget, 0 to 1. */
    @Column(name = "earn_back_factor")
    @Builder.Default
    private BigDecimal earnBackFactor = DEFAULT_EARN_BACK;
}
