package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.RecipeImageRepository;
import com.wb.culinaryCode.model.recipe.RecipeImage;
import com.wb.culinaryCode.service.UrlFetcher.FetchedImage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecipeImageServiceTest {

    private final UrlFetcher fetcher = mock(UrlFetcher.class);
    private final RecipeImageRepository images = mock(RecipeImageRepository.class);
    private final RecipeImageService service = new RecipeImageService(fetcher, images);

    private static byte[] png(int width, int height) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    @Test
    @DisplayName("shrink: a wide PNG is scaled to 1600 wide, keeping its shape; small ones and WebP are kept")
    void shrink() throws Exception {
        var shrunk = RecipeImageService.shrink(new FetchedImage(png(3200, 1000), "image/png"));
        var read = ImageIO.read(new ByteArrayInputStream(shrunk.bytes()));
        assertThat(read.getWidth()).isEqualTo(1600);
        assertThat(read.getHeight()).isEqualTo(500);

        var small = new FetchedImage(png(800, 600), "image/png");
        assertThat(RecipeImageService.shrink(small)).isSameAs(small);
        var webp = new FetchedImage(new byte[]{1, 2, 3}, "image/webp");
        assertThat(RecipeImageService.shrink(webp)).isSameAs(webp);
    }

    @Test
    @DisplayName("store: saves the image under the recipe and returns our URL")
    void store() throws Exception {
        var id = UUID.randomUUID();
        when(fetcher.fetchImage("https://site.example/dal.png")).thenReturn(new FetchedImage(png(400, 300), "image/png"));

        assertThat(service.store(id, "https://site.example/dal.png")).isEqualTo("/api/v1/recipe/" + id + "/image");
        var saved = ArgumentCaptor.forClass(RecipeImage.class);
        verify(images).save(saved.capture());
        assertThat(saved.getValue().getRecipeId()).isEqualTo(id);
        assertThat(saved.getValue().getContentType()).isEqualTo("image/png");
        assertThat(saved.getValue().getSourceUrl()).isEqualTo("https://site.example/dal.png");
    }

    @Test
    @DisplayName("store: an image that can't be fetched leaves the recipe without one, never the remote URL")
    void storeFailure() {
        when(fetcher.fetchImage(any())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Couldn't read that page"));

        assertThat(service.store(UUID.randomUUID(), "https://site.example/gone.jpg")).isNull();
        verify(images, never()).save(any());
    }
}
