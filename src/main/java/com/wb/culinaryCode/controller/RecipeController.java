package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.model.recipe.rest.RecipeCreateRequest;
import com.wb.culinaryCode.model.recipe.rest.RecipeDTO;
import com.wb.culinaryCode.model.recipe.rest.RecipeDetailDTO;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.RecipeImportDraft;
import com.wb.culinaryCode.model.recipe.rest.RecipeImportDTOs.RecipeImportRequest;
import com.wb.culinaryCode.model.recipe.rest.RecipeUpdateRequest;
import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.RecipeImportService;
import com.wb.culinaryCode.service.RecipeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.CacheControl;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * Reads are open to anonymous visitors and writes are not — see {@code SecurityConfig}. That
 * means {@code user} is null on the read paths when nobody is signed in, and the service
 * narrows what a null viewer may see to published recipes. The owner of a recipe is always
 * taken from the session, never from the request body.
 */
@RestController
@RequestMapping("/api/v1/recipe")
@RequiredArgsConstructor
public class RecipeController {

    private final RecipeService recipeService;
    private final RecipeImportService recipeImportService;

    /** An imported recipe's stored image; 404 when there's none or the viewer can't see the recipe. */
    @GetMapping("/{recipeId}/image")
    public ResponseEntity<byte[]> getImage(@PathVariable UUID recipeId, @AuthenticationPrincipal AuthUser user) {
        return recipeService.getImage(recipeId, viewerId(user))
                .map(image -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(image.getContentType()))
                        // A day in the browser; private, since the recipe may be.
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePrivate())
                        .body(image.getData()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{recipeId}")
    public ResponseEntity<RecipeDetailDTO> getRecipeById(@PathVariable UUID recipeId,
                                                         @AuthenticationPrincipal AuthUser user) {
        return recipeService.getRecipeById(recipeId, viewerId(user))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Defaults to everything the user can see; {@code mine=true} narrows it to their own.
     * {@code q} matches anywhere in the title, ignoring case.
     */
    @GetMapping
    public ResponseEntity<Page<RecipeDTO>> listRecipes(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cuisine,
            @RequestParam(required = false) String tag,
            @RequestParam(defaultValue = "false") boolean mine,
            Pageable pageable,
            @AuthenticationPrincipal AuthUser user) {
        if (mine && user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to see your own recipes");
        }
        return ResponseEntity.ok(recipeService.listRecipes(viewerId(user), q, cuisine, tag, mine, pageable));
    }

    @PostMapping("/create")
    public ResponseEntity<RecipeDetailDTO> createRecipe(@Valid @RequestBody RecipeCreateRequest request,
                                                        @AuthenticationPrincipal AuthUser user) {
        var created = recipeService.createRecipe(request, user.id());
        return ResponseEntity.created(URI.create("/api/v1/recipe/" + created.getId())).body(created);
    }

    /** Reads a recipe page into a draft for the form. Saves nothing; the form saves via /create. */
    @PostMapping("/import")
    public ResponseEntity<RecipeImportDraft> importRecipe(@Valid @RequestBody RecipeImportRequest request,
                                                          @AuthenticationPrincipal AuthUser user) {
        return ResponseEntity.ok(recipeImportService.importRecipe(request.url(), user.id()));
    }

    @PutMapping("/{recipeId}")
    public ResponseEntity<RecipeDetailDTO> updateRecipe(@PathVariable UUID recipeId,
                                                        @Valid @RequestBody RecipeUpdateRequest request,
                                                        @AuthenticationPrincipal AuthUser user) {
        return ResponseEntity.ok(recipeService.updateRecipe(recipeId, request, user.id()));
    }

    @DeleteMapping("/{recipeId}")
    public ResponseEntity<Void> deleteRecipe(@PathVariable UUID recipeId,
                                             @AuthenticationPrincipal AuthUser user) {
        recipeService.deleteRecipe(recipeId, user.id());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/recipes")
    public ResponseEntity<List<RecipeDTO>> getRecipesByIds(@RequestParam List<UUID> recipeIds,
                                                           @AuthenticationPrincipal AuthUser user) {
        return ResponseEntity.ok(recipeService.getRecipesByIds(recipeIds, viewerId(user)));
    }

    /** Null for an anonymous visitor, which the service reads as "published recipes only". */
    private static UUID viewerId(AuthUser user) {
        return user == null ? null : user.id();
    }
}
