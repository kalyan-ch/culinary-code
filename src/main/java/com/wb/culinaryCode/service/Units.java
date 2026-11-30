package com.wb.culinaryCode.service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The units recipes use, shared by nutrition (to grams) and grocery lists (to merge lines). */
final class Units {

    /** Grams per unit. */
    static final Map<String, BigDecimal> MASS = Map.of(
            "g", BigDecimal.ONE, "kg", new BigDecimal("1000"), "oz", new BigDecimal("28.35"),
            "lb", new BigDecimal("453.6"));
    /** Millilitres per unit, US measures. */
    static final Map<String, BigDecimal> VOLUME = Map.of(
            "ml", BigDecimal.ONE, "l", new BigDecimal("1000"), "tsp", new BigDecimal("4.93"),
            "tbsp", new BigDecimal("14.79"), "cup", new BigDecimal("236.6"), "fl oz", new BigDecimal("29.57"));
    static final Set<String> COUNT = Set.of("each", "clove", "sheet", "stalk");

    private Units() {
    }

    /** Lowercased and trimmed; blank means a count ("3 eggs"), so it reads as "each". */
    static String normalize(String raw) {
        return raw == null || raw.isBlank() ? "each" : raw.trim().toLowerCase(Locale.ROOT);
    }

    /** A known unit, normalized, or null. */
    static String known(String raw) {
        var unit = normalize(raw);
        return MASS.containsKey(unit) || VOLUME.containsKey(unit) || COUNT.contains(unit) ? unit : null;
    }
}
