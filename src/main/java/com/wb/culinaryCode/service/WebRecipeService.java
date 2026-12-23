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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * Recipes from the web for filling a plan: a Brave web search for recipe pages, then the chosen
 * pages run through the URL importer and saved as the user's private recipes. Nothing is
 * imported without the user picking it first.
 */
@Service
public class WebRecipeService {

    static final int MAX_RESULTS = 10;
    /** Asked of the search engine; more than shown, since round-ups and unreadable pages are dropped. */
    static final int CANDIDATES = 20;
    /** Recipe links followed from one round-up page, and from all of them together. */
    static final int PER_ROUNDUP = 5;
    static final int MAX_LINKED = 30;
    private static final String SEARCH = "https://api.search.brave.com/res/v1/web/search";

    private final String apiKey;
    private final RecipeImportService importer;
    private final RecipeService recipes;
    private final UrlFetcher fetcher;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json = JsonMapper.builder().build();

    public WebRecipeService(@Value("${app.recipe-search.brave-api-key:}") String apiKey,
                            RecipeImportService importer, RecipeService recipes, UrlFetcher fetcher) {
        this.apiKey = apiKey;
        this.importer = importer;
        this.recipes = recipes;
        this.fetcher = fetcher;
    }

    /** A page checked to hold a single importable recipe; title and description are the recipe's own. */
    public record WebRecipe(String title, String url, String site, String description, Integer totalMinutes,
                            int ingredientCount) {
    }

    /** A search engine hit, before its page is checked. */
    record Hit(String title, String url, String site, String description) {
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
        var request = HttpRequest.newBuilder(URI.create(SEARCH + "?q=" + q + "&count=" + CANDIDATES + "&safesearch=strict"))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .header("X-Subscription-Token", apiKey)
                .GET().build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Recipe search failed (" + response.statusCode() + ")");
            }
            return recipesOnly(parse(response.body()), url -> fetcher.fetchHtml(url));
        } catch (java.io.IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Recipe search couldn't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Recipe search was interrupted");
        }
    }

    /**
     * Recipes from the hits, in the engine's order, up to {@link #MAX_RESULTS}. A hit whose page
     * holds a single recipe is one (see RecipeJsonLdParser.parseSingle). A round-up's own recipe
     * links (up to {@link #PER_ROUNDUP} each, {@link #MAX_LINKED} in all) are fetched next, and
     * those that hold a single recipe stand in its place. Pages are fetched in parallel; one that
     * fails is dropped.
     */
    static List<WebRecipe> recipesOnly(List<Hit> hits, Function<String, String> fetchHtml) {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var pages = fetchAll(pool, hits.stream().map(Hit::url).toList(), fetchHtml);

            // A recipe page, or the recipe links inside a round-up.
            var direct = new HashMap<String, WebRecipe>();
            var linked = new LinkedHashMap<Hit, List<String>>();
            var seen = new HashSet<String>(hits.stream().map(Hit::url).toList());
            int budget = MAX_LINKED;
            for (var hit : hits) {
                var html = pages.get(hit.url());
                if (html == null) {
                    continue;
                }
                var recipe = RecipeJsonLdParser.parseSingle(html);
                if (recipe.isPresent()) {
                    direct.put(hit.url(), toWebRecipe(recipe.get(), hit.url(), hit.site(), hit.title(), hit.description()));
                } else if (budget > 0) {
                    var links = RecipeJsonLdParser.recipeLinks(html, hit.url(), PER_ROUNDUP).stream()
                            .filter(seen::add).limit(budget).toList();
                    budget -= links.size();
                    linked.put(hit, links);
                }
            }

            var linkedPages = fetchAll(pool, linked.values().stream().flatMap(List::stream).toList(), fetchHtml);
            var found = new ArrayList<WebRecipe>();
            for (var hit : hits) {
                if (direct.containsKey(hit.url())) {
                    found.add(direct.get(hit.url()));
                }
                for (var url : linked.getOrDefault(hit, List.of())) {
                    var html = linkedPages.get(url);
                    if (html != null) {
                        RecipeJsonLdParser.parseSingle(html)
                                .ifPresent(r -> found.add(toWebRecipe(r, url, URI.create(url).getHost(), "", "")));
                    }
                }
            }
            return found.stream().limit(MAX_RESULTS).toList();
        }
    }

    /** Each URL's HTML, fetched in parallel; failures are left out. */
    private static Map<String, String> fetchAll(ExecutorService pool, List<String> urls,
                                                Function<String, String> fetchHtml) {
        var futures = new LinkedHashMap<String, Future<String>>();
        urls.forEach(url -> futures.put(url, pool.submit(() -> fetchHtml.apply(url))));
        var pages = new HashMap<String, String>();
        futures.forEach((url, future) -> {
            try {
                pages.put(url, future.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                // unreadable page: dropped, like one that isn't a recipe
            }
        });
        return pages;
    }

    private static WebRecipe toWebRecipe(RecipeJsonLdParser.ScrapedRecipe r, String url, String site, String fallbackTitle,
                                         String fallbackDescription) {
        return new WebRecipe(r.title() == null || r.title().isBlank() ? fallbackTitle : r.title(), url, site,
                r.description() == null || r.description().isBlank() ? fallbackDescription : r.description(),
                total(r.prepTimeMinutes(), r.cookTimeMinutes()), r.ingredientLines().size());
    }

    private static Integer total(Integer prep, Integer cook) {
        return prep == null && cook == null ? null : (prep == null ? 0 : prep) + (cook == null ? 0 : cook);
    }

    /** Brave's web results; only http(s) links, markup stripped. */
    List<Hit> parse(String body) {
        var results = json.readTree(body).path("web").path("results");
        var found = new ArrayList<Hit>();
        for (JsonNode result : results) {
            var url = result.path("url").asString("");
            if (!url.matches("(?i)https?://\\S+")) {
                continue;
            }
            found.add(new Hit(plain(result.path("title").asString("")), url,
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
