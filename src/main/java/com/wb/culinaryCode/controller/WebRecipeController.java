package com.wb.culinaryCode.controller;

import com.wb.culinaryCode.security.AuthUser;
import com.wb.culinaryCode.service.WebRecipeService;
import com.wb.culinaryCode.service.WebRecipeService.Imported;
import com.wb.culinaryCode.service.WebRecipeService.WebRecipe;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Finding recipes on the web to fill a plan. Every route needs a session: imports save recipes. */
@RestController
@RequestMapping("/api/v1/recipe/web")
@RequiredArgsConstructor
public class WebRecipeController {

    private final WebRecipeService webRecipes;

    public record ImportRequest(@NotEmpty @Size(max = 10) List<@NotBlank @Size(max = 2048) String> urls) {
    }

    @GetMapping("/search")
    public List<WebRecipe> search(@RequestParam @Size(min = 2, max = 200) String q,
                                  @AuthenticationPrincipal AuthUser user) {
        return webRecipes.search(q);
    }

    /** Only after the user has picked these from a search. */
    @PostMapping("/import")
    public List<Imported> importAll(@Valid @RequestBody ImportRequest request, @AuthenticationPrincipal AuthUser user) {
        return webRecipes.importAll(request.urls(), user.id());
    }
}
