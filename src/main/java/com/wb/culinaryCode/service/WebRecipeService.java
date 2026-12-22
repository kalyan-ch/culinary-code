package com.wb.culinaryCode.service;

import com.wb.culinaryCode.model.recipe.rest.IngredientsDTO;
import com.wb.culinaryCode.model.recipe.rest.RecipeCreateRequest;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.RecipeImportDraft;
import com.wb.culinaryCode.model.recipe.rest.RecipeStepDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Recipes from the web for filling a plan: a Brave web search for recipe pages, then the chosen
 * pages run through the URL importer and saved as the user's private recipes. Nothing is
 * imported without the user picking it first.
 */
@Service
public class WebRecipeService {

    static final int MAX_RESULTS = 10;
    private static final String SEARCH = "https://api.search.brave.com/res/v1/web/search";

    private final String apiKey;
    private final RecipeImportService importer;
    private final RecipeService recipes;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = JsonMapper.builder().build();

    public WebRecipeService(@Value("${app.recipe-search.brave-api-key:}") String apiKey,
                            RecipeImportService importer, RecipeService recipes) {
        this.apiKey = apiKey;
        this.importer = importer;
        this.recipes = recipes;
    }

    public record WebRecipe(String title, String url, String site, String description) {
    }

    /** {@code recipeId} is null and {@code error} says why when that page couldn't be imported. */
    public record Imported(String url, UUID recipeId, String title, boolean existing, String error) {
    }

    /** 503 until a Brave Search API key is configured. */
    public List<WebRecipe> search(String query) {
        if (apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Web recipe search isn't set up yet (it needs a BRAVE_SEARCH_API_KEY on the server)");
        }
        var q = URLEncoder.encode(query.trim() + " recipe", StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(URI.create(SEARCH + "?q=" + q + "&count=" + MAX_RESULTS + "&safesearch=strict"))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .header("X-Subscription-Token", apiKey)
                .GET().build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Recipe search failed (" + response.statusCode() + ")");
            }
            return parse(response.body());
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Recipe search couldn't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Recipe search was interrupted");
        }
    }

    /** Brave's web results as recipes to pick from; only http(s) links, markup stripped. */
    List<WebRecipe> parse(String body) {
        var results = json.readTree(body).path("web").path("results");
        var found = new ArrayList<WebRecipe>();
        for (JsonNode result : results) {
            var url = result.path("url").asString("");
            if (!url.matches("(?i)https?://\\S+")) {
                continue;
            }
            found.add(new WebRecipe(plain(result.path("title").asString("")), url,
                    result.path("meta_url").path("hostname").asString(URI.create(url).getHost()),
                    plain(result.path("description").asString(""))));
        }
        return found;
    }

    /**
     * Imports each picked page and saves it as the user's private recipe. A page imported before
     * is reused, and one that fails is reported without stopping the rest.
     */
    public List<Imported> importAll(List<String> urls, UUID userId) {
        return urls.stream().distinct().map(url -> {
            try {
                var draft = importer.importRecipe(url, userId);
                if (draft.existingRecipeId() != null) {
                    return new Imported(url, draft.existingRecipeId(), draft.title(), true, null);
                }
                var saved = recipes.createRecipe(toRequest(draft), userId);
                return new Imported(url, saved.getId(), saved.getTitle(), false, null);
            } catch (ResponseStatusException e) {
                return new Imported(url, null, null, false, e.getReason());
            }
        }).toList();
    }

    /** What the import form would save, untouched: private, curated tags only, no cuisine guess. */
    static RecipeCreateRequest toRequest(RecipeImportDraft d) {
        return RecipeCreateRequest.builder()
                .title(d.title()).description(d.description()).servings(d.servings())
                .prepTimeMinutes(d.prepTimeMinutes()).cookTimeMinutes(d.cookTimeMinutes()).imageUrl(d.imageUrl())
                .ingredients(d.ingredients().stream().map(i -> IngredientsDTO.builder().name(i.name())
                        .quantity(i.quantity()).unit(i.unit()).notes(i.notes()).rawText(i.rawText()).build()).toList())
                .steps(IntStream.range(0, d.steps().size()).mapToObj(i -> RecipeStepDTO.builder().stepNumber(i + 1)
                        .instruction(d.steps().get(i).instruction()).build()).toList())
                .tags(d.tags()).published(false).sourceUrl(d.sourceUrl()).sourceName(d.sourceName())
                .build();
    }

    private static String plain(String html) {
        return html.replaceAll("<[^>]+>", "").replace("&amp;", "&").replace("&#x27;", "'").replace("&quot;", "\"").trim();
    }
}
