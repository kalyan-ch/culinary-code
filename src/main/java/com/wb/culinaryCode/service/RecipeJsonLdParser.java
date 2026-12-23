package com.wb.culinaryCode.service;

import org.springframework.web.util.HtmlUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the schema.org {@code Recipe} that recipe sites publish as JSON-LD for Google's rich
 * results. Pure: HTML in, raw fields out. Matching against the catalogue, curated tags and
 * cuisines is {@code RecipeImportService}'s job.
 */
public final class RecipeJsonLdParser {

    /** {@code tagCandidates} are the raw recipeCategory and keywords values, unfiltered. */
    public record ScrapedRecipe(String title, String description, Integer servings, Integer prepTimeMinutes,
                                Integer cookTimeMinutes, String cuisine, String imageUrl, String sourceName,
                                List<String> ingredientLines, List<String> steps, List<String> tagCandidates) {
    }

    // ponytail: regex over HTML rather than a parser. Breaks on a "</script>" inside the JSON or
    // unusual attribute quoting; switch to jsoup if real pages trip it.
    private static final Pattern LD_JSON = Pattern.compile(
            "<script[^>]*type\\s*=\\s*[\"']?application/ld\\+json[\"']?[^>]*>(.*?)</script>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SITE_NAME = Pattern.compile(
            "<meta[^>]*property\\s*=\\s*[\"']og:site_name[\"'][^>]*content\\s*=\\s*[\"']([^\"']*)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FIRST_INT = Pattern.compile("\\d+");

    // Hand-written JSON-LD is often sloppy: raw newlines inside strings, trailing commas.
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS, JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();

    private RecipeJsonLdParser() {
    }

    /** Empty when no JSON-LD block on the page holds a Recipe. */
    public static Optional<ScrapedRecipe> parse(String html) {
        var blocks = LD_JSON.matcher(html);
        while (blocks.find()) {
            var recipe = findRecipe(read(blocks.group(1)));
            if (recipe != null) {
                return Optional.of(toScraped(recipe, html));
            }
        }
        return Optional.empty();
    }

    /**
     * The page's recipe only when it describes exactly one, with ingredients: a single recipe page.
     * A round-up ("40 high-protein dinners") marks up several, or none, and is rejected.
     */
    public static Optional<ScrapedRecipe> parseSingle(String html) {
        var recipes = new ArrayList<JsonNode>();
        var blocks = LD_JSON.matcher(html);
        while (blocks.find()) {
            collectRecipes(read(blocks.group(1)), recipes);
        }
        if (recipes.size() != 1) {
            return Optional.empty();
        }
        var scraped = toScraped(recipes.getFirst(), html);
        return scraped.ingredientLines().isEmpty() ? Optional.empty() : Optional.of(scraped);
    }

    private static final Pattern ANCHOR = Pattern.compile("<a\\s[^>]*?href\\s*=\\s*[\"']([^\"'#\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_A_RECIPE = Pattern.compile(
            "/(tag|tags|category|categories|author|page|search|collections?)/|/feed/?$|\\.(jpe?g|png|webp|gif|pdf)$",
            Pattern.CASE_INSENSITIVE);

    /**
     * Recipe links inside a round-up page, at most {@code limit}, in page order: its structured
     * list (an ItemList's urls) when it has one, else links whose path mentions a recipe. Each is
     * absolute http(s), not the page itself, and not a tag, category or author page.
     */
    public static List<String> recipeLinks(String html, String pageUrl, int limit) {
        var hrefs = new LinkedHashSet<String>();
        var blocks = LD_JSON.matcher(html);
        while (blocks.find()) {
            collectListUrls(read(blocks.group(1)), hrefs);
        }
        var structured = !hrefs.isEmpty();
        if (!structured) {
            var anchors = ANCHOR.matcher(html);
            while (anchors.find()) {
                hrefs.add(anchors.group(1));
            }
        }
        var base = URI.create(pageUrl);
        var links = new LinkedHashSet<String>();
        for (var href : hrefs) {
            URI uri;
            try {
                uri = base.resolve(href.replace("&amp;", "&").trim());
            } catch (IllegalArgumentException e) {
                continue;
            }
            var url = uri.toString();
            var path = uri.getPath();
            if (!url.matches("(?i)https?://\\S+") || url.equals(pageUrl) || path == null || path.length() < 2
                    || NOT_A_RECIPE.matcher(url).find()) {
                continue;
            }
            // Plain anchors only count when their path says recipe; a structured list is trusted as is.
            if (!structured && !path.toLowerCase(Locale.ROOT).contains("recipe")) {
                continue;
            }
            links.add(url);
            if (links.size() == limit) {
                break;
            }
        }
        return List.copyOf(links);
    }

    /** The url of each element of any ItemList (itemListElement[].url or .item.url / .item["@id"]). */
    private static void collectListUrls(JsonNode node, Set<String> found) {
        if (node == null) {
            return;
        }
        if (texts(node.path("@type")).contains("ItemList")) {
            for (var element : node.path("itemListElement")) {
                var url = element.path("url").asString("");
                if (url.isBlank()) url = element.path("item").path("url").asString("");
                if (url.isBlank()) url = element.path("item").path("@id").asString("");
                if (url.isBlank() && element.path("item").isString()) url = element.path("item").asString("");
                if (!url.isBlank()) found.add(url);
            }
            return;
        }
        for (var child : node.values()) {
            collectListUrls(child, found);
        }
    }

    private static void collectRecipes(JsonNode node, List<JsonNode> found) {
        if (node == null) {
            return;
        }
        if (texts(node.path("@type")).contains("Recipe")) {
            found.add(node);
            return;
        }
        for (var child : node.values()) {
            collectRecipes(child, found);
        }
    }

    private static JsonNode read(String json) {
        try {
            return JSON.readTree(json);
        } catch (JacksonException e) {
            return null; // one broken block shouldn't hide a good one further down the page
        }
    }

    /** Depth-first, so a Recipe is found whether it is the block itself, in an array, a @graph or mainEntity. */
    private static JsonNode findRecipe(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (texts(node.path("@type")).contains("Recipe")) {
            return node;
        }
        for (var child : node.values()) {
            var found = findRecipe(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static ScrapedRecipe toScraped(JsonNode recipe, String html) {
        Integer prep = minutes(recipe.path("prepTime"));
        Integer cook = minutes(recipe.path("cookTime"));
        if (prep == null && cook == null) {
            cook = minutes(recipe.path("totalTime"));
        }

        var steps = new ArrayList<String>();
        collectSteps(recipe.path("recipeInstructions"), steps);

        var tags = new ArrayList<String>();
        for (var value : texts(recipe.path("recipeCategory"))) {
            splitInto(value, tags);
        }
        for (var value : texts(recipe.path("keywords"))) {
            splitInto(value, tags);
        }

        var sourceName = text(recipe.path("publisher").path("name"));
        if (sourceName == null) {
            sourceName = group(SITE_NAME.matcher(html));
        }

        return new ScrapedRecipe(
                text(recipe.path("name")),
                text(recipe.path("description")),
                servings(recipe.path("recipeYield")),
                prep,
                cook,
                text(recipe.path("recipeCuisine")),
                imageUrl(recipe.path("image")),
                sourceName,
                texts(recipe.path("recipeIngredient")).stream().map(RecipeJsonLdParser::clean)
                        .filter(line -> line != null).toList(),
                steps,
                tags);
    }

    /** Instructions come as one string, a list of strings, HowToSteps, or HowToSections of those. */
    private static void collectSteps(JsonNode node, List<String> out) {
        if (node.isArray()) {
            node.values().forEach(child -> collectSteps(child, out));
        } else if (node.has("itemListElement")) {
            collectSteps(node.get("itemListElement"), out);
        } else if (node.isObject()) {
            addIfPresent(out, clean(node.path("text").asString(node.path("name").asString(null))));
        } else if (node.isString()) {
            for (var line : node.asString().split("\\R")) {
                addIfPresent(out, clean(line));
            }
        }
    }

    private static Integer minutes(JsonNode node) {
        var value = text(node);
        if (value == null) {
            return null;
        }
        try {
            return (int) Duration.parse(value).toMinutes();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** "4", 4, "4 servings" or ["4", "4 servings"]: the first integer, if it is a usable one. */
    private static Integer servings(JsonNode node) {
        var value = text(node);
        var digits = value == null ? null : group(FIRST_INT.matcher(value), 0);
        if (digits == null || digits.length() > 4) {
            return null;
        }
        int servings = Integer.parseInt(digits);
        return servings > 0 ? servings : null;
    }

    /** A URL string, an ImageObject, or a list of either. */
    private static String imageUrl(JsonNode node) {
        if (node.isArray()) {
            return node.isEmpty() ? null : imageUrl(node.get(0));
        }
        return node.isObject() ? text(node.path("url")) : text(node);
    }

    /** Scalars as strings, arrays flattened; objects and missing values contribute nothing. */
    private static List<String> texts(JsonNode node) {
        if (node.isArray()) {
            return node.values().stream().flatMap(child -> texts(child).stream()).toList();
        }
        return node.isValueNode() && !node.isNull() ? List.of(node.asString()) : List.of();
    }

    private static String text(JsonNode node) {
        return texts(node).stream().map(RecipeJsonLdParser::clean).filter(s -> s != null).findFirst().orElse(null);
    }

    /** Decodes entities (twice: WordPress sites often double-encode, "&amp;#39;"), drops tags and extra spaces. */
    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        var text = HtmlUtils.htmlUnescape(HtmlUtils.htmlUnescape(value))
                .replaceAll("<[^>]*>", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return text.isEmpty() ? null : text;
    }

    private static void splitInto(String commaSeparated, List<String> out) {
        for (var part : commaSeparated.split(",")) {
            addIfPresent(out, clean(part));
        }
    }

    private static void addIfPresent(List<String> out, String value) {
        if (value != null) {
            out.add(value);
        }
    }

    private static String group(Matcher matcher) {
        var value = group(matcher, 1);
        return value == null ? null : clean(value);
    }

    private static String group(Matcher matcher, int group) {
        return matcher.find() ? matcher.group(group) : null;
    }
}
