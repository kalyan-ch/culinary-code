package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.IngredientRepository;
import com.wb.culinaryCode.dao.RecipeRepository;
import com.wb.culinaryCode.dao.TagRepository;
import com.wb.culinaryCode.model.recipe.Recipe;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.DraftIngredient;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.DraftStep;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.RecipeImportDraft;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT;

/**
 * Turns a recipe URL into a draft for the user to review. Saves nothing: parsing is a best
 * guess, so the draft goes through the normal form and create endpoint.
 */
@Service
@RequiredArgsConstructor
public class RecipeImportService {

    /** Common recipeCategory values that mean a curated tag under another name. */
    private static final Map<String, String> TAG_SYNONYMS = Map.of(
            "main", "dinner", "main course", "dinner", "main dish", "dinner", "entree", "dinner",
            "entrée", "dinner", "starter", "appetizer", "appetiser", "appetizer", "side dish", "side",
            "beverage", "drink");

    private final UrlFetcher urlFetcher;
    private final IngredientRepository ingredientRepository;
    private final TagRepository tagRepository;
    private final RecipeRepository recipeRepository;

    public RecipeImportDraft importRecipe(String url, UUID userId) {
        var scraped = RecipeJsonLdParser.parse(urlFetcher.fetchHtml(url))
                .orElseThrow(() -> new ResponseStatusException(UNPROCESSABLE_CONTENT, "No recipe found on that page"));
        // fetchHtml has validated the URL, so it parses.
        var uri = URI.create(url.trim());
        var sourceUrl = normalise(uri);

        var lineParser = new IngredientLineParser(ingredientRepository.findCommonNames());
        var ingredients = scraped.ingredientLines().stream()
                .map(line -> {
                    var parsed = lineParser.parse(line);
                    return new DraftIngredient(parsed.name(), parsed.quantity(), parsed.unit(), parsed.notes(), line);
                })
                .toList();
        var steps = scraped.steps().stream().map(DraftStep::new).toList();

        return new RecipeImportDraft(
                Objects.requireNonNullElse(scraped.title(), ""),
                scraped.description(),
                scraped.servings(),
                scraped.prepTimeMinutes(),
                scraped.cookTimeMinutes(),
                scraped.cuisine(),
                scraped.imageUrl(),
                ingredients,
                steps,
                curatedTags(scraped.tagCandidates()),
                sourceUrl,
                scraped.sourceName() != null ? scraped.sourceName()
                        : uri.getHost().toLowerCase(Locale.ROOT).replaceFirst("^www\\.", ""),
                recipeRepository.findFirstByUserIdAndSourceUrl(userId, sourceUrl).map(Recipe::getId).orElse(null),
                warnings(ingredients, steps));
    }

    /**
     * Only curated tags survive. Site keywords are mostly SEO noise ("best lentil soup"), and the
     * curated meal tags are what let auto-fill place the recipe at breakfast, lunch or dinner.
     */
    private List<String> curatedTags(List<String> candidates) {
        var curated = tagRepository.findCommonNames().stream()
                .collect(Collectors.toMap(name -> name.toLowerCase(Locale.ROOT), Function.identity(), (a, b) -> a));
        return candidates.stream()
                .flatMap(candidate -> Arrays.stream(candidate.split("/")))  // "Appetizer / starter"
                .map(candidate -> candidate.toLowerCase(Locale.ROOT).trim())
                .map(candidate -> TAG_SYNONYMS.getOrDefault(candidate, candidate).replaceAll("\\s+", "-"))
                .map(candidate -> curated.getOrDefault(candidate,
                        curated.get(candidate.replaceFirst("s$", ""))))  // "Desserts" -> dessert
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private static List<String> warnings(List<DraftIngredient> ingredients, List<DraftStep> steps) {
        var warnings = new ArrayList<String>();
        long noAmount = ingredients.stream().filter(ingredient -> ingredient.quantity() == null).count();
        if (noAmount == 1) {
            warnings.add("1 ingredient line had no amount");
        } else if (noAmount > 1) {
            warnings.add(noAmount + " ingredient lines had no amount");
        }
        if (ingredients.isEmpty()) {
            warnings.add("No ingredients were found on the page");
        }
        if (steps.isEmpty()) {
            warnings.add("No steps were found on the page");
        }
        return warnings;
    }

    /**
     * The form duplicates are matched on: lowercase scheme and host, no fragment, no utm_*
     * tracking parameters. Built as a string because URI's multi-part constructors re-encode '%'.
     */
    static String normalise(URI uri) {
        var url = new StringBuilder(uri.getScheme().toLowerCase(Locale.ROOT))
                .append("://")
                .append(uri.getHost().toLowerCase(Locale.ROOT));
        if (uri.getPort() != -1) {
            url.append(':').append(uri.getPort());
        }
        url.append(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath());
        if (uri.getRawQuery() != null) {
            var query = Arrays.stream(uri.getRawQuery().split("&"))
                    .filter(param -> !param.isEmpty() && !param.toLowerCase(Locale.ROOT).startsWith("utm_"))
                    .collect(Collectors.joining("&"));
            if (!query.isEmpty()) {
                url.append('?').append(query);
            }
        }
        return url.toString();
    }
}
