package com.wb.culinaryCode.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards the reviewed seed CSV against bad hand edits; mirrors atwaterOk in scripts/nutrition/build.mjs. */
class NutritionSeedTest {

    private static final Path REVIEW = Path.of("scripts/nutrition/review.csv");

    @Test
    @DisplayName("every seeded row passes the Atwater check or carries an explicit override")
    void atwater() throws IOException {
        var lines = Files.readAllLines(REVIEW);
        var header = parse(lines.getFirst());
        var failures = lines.stream().skip(1).map(NutritionSeedTest::parse)
                .filter(row -> !row.get(header.indexOf("fdc_id")).isEmpty())
                .filter(row -> row.get(header.indexOf("atwater_override")).isEmpty())
                .filter(row -> {
                    double[] v = IntStream.range(0, 5).mapToDouble(i -> number(row.get(header.indexOf(
                            List.of("kcal", "protein_g", "carbs_g", "fat_g", "fibre_g").get(i))))).toArray();
                    double estimate = 4 * v[1] + 4 * (v[2] - v[4]) + 2 * v[4] + 9 * v[3];
                    return Math.abs(estimate - v[0]) > Math.max(0.15 * v[0], 10);
                })
                .map(row -> row.getFirst())
                .toList();

        assertThat(lines).hasSizeGreaterThan(280);
        assertThat(failures).isEmpty();
    }

    private static double number(String value) {
        return value.isEmpty() ? 0 : Double.parseDouble(value);
    }

    /** Quoted fields with "" escapes, as build.mjs writes them. */
    private static List<String> parse(String line) {
        var fields = new ArrayList<String>();
        var field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted && c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                field.append('"');
                i++;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (c == ',' && !quoted) {
                fields.add(field.toString());
                field.setLength(0);
            } else {
                field.append(c);
            }
        }
        fields.add(field.toString());
        return fields;
    }
}
