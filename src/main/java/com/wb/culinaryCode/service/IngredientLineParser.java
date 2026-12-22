package com.wb.culinaryCode.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Splits a free-text ingredient line from an imported recipe into the form's fields:
 * "1 1/2 cups all-purpose flour, sifted" becomes 1.5, cup, "all-purpose flour", "sifted". It is
 * a best guess the user reviews before saving; anything it can't place stays in the name or
 * notes, and the caller keeps the original line as {@code raw_text}.
 */
public class IngredientLineParser {

    public record ParsedLine(String name, BigDecimal quantity, String unit, String notes) {
    }

    private static final Map<String, String> UNICODE_FRACTIONS = Map.of(
            "½", "1/2", "¼", "1/4", "¾", "3/4", "⅓", "1/3", "⅔", "2/3", "⅛", "1/8");

    // Mixed number before plain fraction before decimal, so "1 1/2" isn't read as 1. A range's
    // upper bound ("2-3", "2 to 3") is consumed and dropped.
    private static final Pattern QUANTITY = Pattern.compile(
            "^(\\d+ \\d+/[1-9]\\d*|\\d+/[1-9]\\d*|\\d+(?:\\.\\d+)?)(?:\\s*(?:-|–|to)\\s*[\\d./]+)?\\s*");

    private static final Pattern FL_OZ = Pattern.compile("^(?:fl\\.? ?oz|fluid ounces?)\\.?(?=\\s|$)\\s*",
            Pattern.CASE_INSENSITIVE);

    /** Targets are the form's {@code UNIT_OPTIONS}. "T" and "t" are matched case-sensitively in {@link #unit}. */
    private static final Map<String, String> UNIT_ALIASES = aliases(
            "cup", "cup cups c",
            "tbsp", "tbsp tbsps tbs tbl tablespoon tablespoons",
            "tsp", "tsp tsps teaspoon teaspoons",
            "g", "g gr gram grams",
            "kg", "kg kgs kilogram kilograms",
            "ml", "ml milliliter milliliters millilitre millilitres",
            "l", "l liter liters litre litres",
            "oz", "oz ounce ounces",
            "lb", "lb lbs pound pounds",
            "clove", "clove cloves",
            "sheet", "sheet sheets",
            "stalk", "stalk stalks");

    private static final Set<String> METRIC = Set.of("g", "kg", "ml", "l");

    /** "250g", "about 200 ml", "1.5 kg/3lb": the first metric amount in an aside. */
    private static final Pattern METRIC_ASIDE = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(kg|kilograms?|g|grams?|gr|ml|millilit(?:er|re)s?|l|lit(?:er|re)s?)(?![a-z])",
            Pattern.CASE_INSENSITIVE);

    private record Conversion(BigDecimal factor, String unit) {
    }

    /** Imperial units with an exact metric equivalent. */
    private static final Map<String, Conversion> EXACT = Map.of(
            "oz", new Conversion(new BigDecimal("28.3495"), "g"),
            "lb", new Conversion(new BigDecimal("453.592"), "g"),
            "fl oz", new Conversion(new BigDecimal("29.5735"), "ml"));

    /** Curated names keyed by {@link #key}, so plural and case differences still match. */
    private final Map<String, String> curatedByKey = new HashMap<>();

    public IngredientLineParser(Collection<String> curatedNames) {
        curatedNames.forEach(name -> curatedByKey.putIfAbsent(key(name), name));
    }

    public ParsedLine parse(String line) {
        var text = normaliseFractions(line);
        var quantity = QUANTITY.matcher(text);
        if (!quantity.find()) {
            return new ParsedLine(text, null, null, null);
        }

        var rest = text.substring(quantity.end());
        String unit = null;
        var flOz = FL_OZ.matcher(rest);
        if (flOz.find()) {
            unit = "fl oz";
            rest = rest.substring(flOz.end());
        } else {
            var token = rest.split(" ", 2);
            unit = unit(token[0]);
            if (unit != null) {
                rest = token.length > 1 ? token[1] : "";
            }
        }
        // The amount as written ("2 cups", "8 fl. oz."), kept as a note if it's replaced by grams.
        var written = text.substring(0, text.length() - rest.length()).trim();
        rest = rest.replaceFirst("^of ", "");

        // "(250g)" can sit anywhere, so asides come out first; then the name ends at the first comma.
        var notes = new ArrayList<String>();
        rest = extractAsides(rest, notes);
        var amount = metricAmount(toNumber(quantity.group(1)), unit, written, notes);
        var nameAndNotes = rest.split(",", 2);
        if (nameAndNotes.length > 1) {
            notes.add(nameAndNotes[1].trim());
        }
        notes.removeIf(String::isEmpty);

        var name = nameAndNotes[0].trim();
        if (name.isEmpty()) {
            name = text;
        }
        return new ParsedLine(matchCatalogue(name), amount.quantity(), amount.unit(),
                notes.isEmpty() ? null : String.join(", ", notes));
    }

    private record Amount(BigDecimal quantity, String unit) {
    }

    /**
     * Metric where the recipe gives it: a metric aside ("2 cups (250g) flour") wins over a
     * non-metric amount, which moves into the notes; ounces, pounds and fluid ounces convert
     * exactly. Cups and spoons stay, since their grams depend on the ingredient.
     */
    private static Amount metricAmount(BigDecimal quantity, String unit, String written, List<String> notes) {
        if (unit != null && METRIC.contains(unit)) {
            return new Amount(quantity, unit);
        }
        for (int i = 0; i < notes.size(); i++) {
            var aside = METRIC_ASIDE.matcher(notes.get(i));
            if (aside.find()) {
                notes.remove(i);
                notes.add(0, written);
                return new Amount(new BigDecimal(aside.group(1)), metricUnit(aside.group(2)));
            }
        }
        var exact = unit == null ? null : EXACT.get(unit);
        if (exact != null) {
            notes.add(0, written);
            return new Amount(quantity.multiply(exact.factor()).setScale(0, RoundingMode.HALF_UP), exact.unit());
        }
        return new Amount(quantity, unit);
    }

    private static String metricUnit(String token) {
        var t = token.toLowerCase();
        return t.startsWith("kg") || t.startsWith("kilo") ? "kg"
                : t.startsWith("m") ? "ml"
                : t.startsWith("l") ? "l"
                : "g";
    }

    /**
     * Exact or singular/plural match first; otherwise the longest curated name found as whole
     * words ("large eggs" finds "egg"). With no match the parsed name stands, and saving creates
     * it as the user's own ingredient.
     */
    String matchCatalogue(String name) {
        var key = key(name);
        var direct = curatedByKey.get(key);
        if (direct != null) {
            return direct;
        }
        var padded = " " + key + " ";
        return curatedByKey.entrySet().stream()
                .filter(entry -> padded.contains(" " + entry.getKey() + " "))
                .max(Comparator.comparingInt(entry -> entry.getKey().length()))
                .map(Map.Entry::getValue)
                .orElse(name);
    }

    /**
     * Moves each top-level parenthesised aside into {@code notes} and returns the text without
     * them. Counts depth because sites nest them ("((hung curd))") and leave them unclosed.
     */
    private static String extractAsides(String text, List<String> notes) {
        var kept = new StringBuilder();
        var aside = new StringBuilder();
        int depth = 0;
        for (char c : text.toCharArray()) {
            if (c == '(') {
                depth++;
            } else if (c == ')' && depth > 0) {
                if (--depth == 0) {
                    notes.add(aside.toString().trim());
                    aside.setLength(0);
                    kept.append(' ');
                }
            } else if (depth > 0) {
                aside.append(c);
            } else {
                kept.append(c);
            }
        }
        if (depth > 0) {
            notes.add(aside.toString().trim());
        }
        return kept.toString().replaceAll("\\s+", " ").replaceAll(" ,", ",").trim();
    }

    private static String normaliseFractions(String line) {
        var text = line.replace('⁄', '/');
        for (var fraction : UNICODE_FRACTIONS.entrySet()) {
            text = text.replace(fraction.getKey(), " " + fraction.getValue() + " ");
        }
        return text.trim().replaceAll("\\s+", " ");
    }

    private static String unit(String token) {
        var bare = token.replaceFirst("\\.$", "");
        if (bare.equals("T")) {
            return "tbsp";
        }
        if (bare.equals("t")) {
            return "tsp";
        }
        return UNIT_ALIASES.get(bare.toLowerCase());
    }

    private static BigDecimal toNumber(String quantity) {
        var total = BigDecimal.ZERO;
        for (var part : quantity.split(" ")) {
            var fraction = part.split("/");
            total = total.add(fraction.length == 2
                    ? new BigDecimal(fraction[0]).divide(new BigDecimal(fraction[1]), 2, RoundingMode.HALF_UP)
                    : new BigDecimal(part));
        }
        return total;
    }

    /** Lowercase words, punctuation dropped, each word singular: "Large Eggs" → "large egg". */
    private static String key(String name) {
        return Arrays.stream(name.toLowerCase().split("[^\\p{L}\\p{N}]+"))
                .filter(word -> !word.isEmpty())
                .map(IngredientLineParser::singular)
                .collect(Collectors.joining(" "));
    }

    // ponytail: suffix rules, not a stemmer. Applied to both sides, so odd stems still match
    // each other; irregulars ("leaves"/"leaf") don't. Swap in a word list if users hit misses.
    private static String singular(String word) {
        if (word.endsWith("ies") && word.length() > 4) {
            return word.substring(0, word.length() - 3) + "y";
        }
        if (word.matches(".*(oes|ches|shes|xes|sses)")) {
            return word.substring(0, word.length() - 2);
        }
        if (word.endsWith("s") && !word.endsWith("ss") && word.length() > 3) {
            return word.substring(0, word.length() - 1);
        }
        return word;
    }

    private static Map<String, String> aliases(String... unitThenAliases) {
        var result = new HashMap<String, String>();
        for (int i = 0; i < unitThenAliases.length; i += 2) {
            for (var alias : unitThenAliases[i + 1].split(" ")) {
                result.put(alias, unitThenAliases[i]);
            }
        }
        return Map.copyOf(result);
    }
}
