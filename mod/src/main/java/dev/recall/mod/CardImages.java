package dev.recall.mod;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pictures attached to cards: PNG files in {@code config/recall/images}, or a full path. Loaded
 * once into a texture and kept until {@link #clear()}. Call from the render thread.
 */
public final class CardImages {
    private static final Logger LOG = LoggerFactory.getLogger("recall");

    public record Image(Identifier id, int width, int height) {
        /** Width and height to draw at, fitting inside the box and keeping the shape. Never bigger than 4x. */
        public int[] fit(int maxWidth, int maxHeight) {
            float s = Math.min(4f, Math.min(maxWidth / (float) width, maxHeight / (float) height));
            return new int[] {Math.max(1, Math.round(width * s)), Math.max(1, Math.round(height * s))};
        }
    }

    private static final Map<String, Optional<Image>> CACHE = new HashMap<>();
    private static int next;

    private CardImages() {
    }

    public static Optional<Image> get(String name) {
        if (name == null || name.isBlank()) return Optional.empty();
        return CACHE.computeIfAbsent(name, CardImages::load);
    }

    /** Where a card's image file is, whether or not it exists. */
    public static Path file(String name) {
        Path p = Path.of(name);
        return p.isAbsolute() ? p : RecallClient.link().imagesDir().resolve(name).normalize();
    }

    private static Optional<Image> load(String name) {
        try {
            Path p = file(name);
            if (!Files.isRegularFile(p)) {
                LOG.warn("Card image not found: {}", p);
                return Optional.empty();
            }
            NativeImage img;
            try (InputStream in = Files.newInputStream(p)) {
                img = NativeImage.read(in);
            }
            Identifier id = Identifier.fromNamespaceAndPath(RecallClient.ID, "card_image/" + (next++));
            int w = img.getWidth();
            int h = img.getHeight();
            // from2dImage copies the picture to the graphics card, so the image itself can go
            try (img) {
                Minecraft.getInstance().getTextureManager().registerProvider(id,
                        new ExternalTextureProvider(TextureResources.from2dImage(() -> "Study card image " + name, img)));
            }
            return Optional.of(new Image(id, w, h));
        } catch (Exception e) {
            LOG.warn("Card image {} couldn't be read (PNG only): {}", name, e.toString());
            return Optional.empty();
        }
    }

    public static void draw(GuiGraphicsExtractor g, Image img, int x, int y, int width, int height) {
        g.blit(GuiPipeline.TEXTURED, img.id(), x, y, 0f, 0f, width, height,
                img.width(), img.height(), img.width(), img.height());
    }

    /** Forget loaded images, so edited files are read again. */
    public static void clear() {
        var tm = Minecraft.getInstance().getTextureManager();
        for (Optional<Image> i : CACHE.values()) i.ifPresent(img -> tm.release(img.id()));
        CACHE.clear();
    }
}
