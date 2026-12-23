package com.wb.culinaryCode.service;

import com.wb.culinaryCode.dao.RecipeImageRepository;
import com.wb.culinaryCode.model.recipe.RecipeImage;
import com.wb.culinaryCode.service.UrlFetcher.FetchedImage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Imported recipes' images, downloaded once and kept in Postgres, so pages show them from our
 * API instead of loading them from the original site.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecipeImageService {

    /** Wider JPEG or PNG images are scaled down to this, keeping the aspect ratio. */
    static final int MAX_WIDTH = 1600;

    private final UrlFetcher fetcher;
    private final RecipeImageRepository images;

    public static String localUrl(UUID recipeId) {
        return "/api/v1/recipe/" + recipeId + "/image";
    }

    static boolean isRemote(String url) {
        return url != null && url.matches("(?i)https?://\\S+");
    }

    /** Our URL for the stored copy, or null when the image couldn't be fetched (the recipe then has none). */
    public String store(UUID recipeId, String remoteUrl) {
        try {
            var image = shrink(fetcher.fetchImage(remoteUrl));
            images.save(RecipeImage.builder().recipeId(recipeId).contentType(image.contentType())
                    .data(image.bytes()).sourceUrl(remoteUrl).build());
            return localUrl(recipeId);
        } catch (ResponseStatusException e) {
            log.info("Couldn't store the image for recipe {} from {}: {}", recipeId, remoteUrl, e.getReason());
            return null;
        }
    }

    public Optional<RecipeImage> find(UUID recipeId) {
        return images.findById(recipeId);
    }

    /** Scales a JPEG or PNG wider than {@link #MAX_WIDTH} down to it; anything else is kept as it came. */
    static FetchedImage shrink(FetchedImage image) {
        var format = switch (image.contentType()) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            default -> null;
        };
        if (format == null) {
            return image;
        }
        try {
            var source = ImageIO.read(new ByteArrayInputStream(image.bytes()));
            if (source == null || source.getWidth() <= MAX_WIDTH) {
                return image;
            }
            int height = Math.max(1, Math.round(source.getHeight() * (float) MAX_WIDTH / source.getWidth()));
            var type = format.equals("png") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
            var scaled = new BufferedImage(MAX_WIDTH, height, type);
            var g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, MAX_WIDTH, height, null);
            g.dispose();
            var out = new ByteArrayOutputStream();
            ImageIO.write(scaled, format, out);
            return new FetchedImage(out.toByteArray(), image.contentType());
        } catch (IOException e) {
            return image;
        }
    }
}
