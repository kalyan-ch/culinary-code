package com.wb.culinaryCode.model.tracking;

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

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A day's steps and calories burned, as the phone last reported them. One row per user per day. */
@Entity
@Table(name = "activity_days")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ActivityDay {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    private LocalDate day;

    private Integer steps;

    @Column(name = "active_kcal")
    private Integer activeKcal;

    @Column(name = "total_kcal")
    private Integer totalKcal;

    private String source;

    @Column(name = "synced_at")
    private Instant syncedAt;
}
