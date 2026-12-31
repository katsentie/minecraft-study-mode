package dev.recall.mod;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** A card's picture, as big as the screen allows. Click or Esc to go back. */
public final class PictureScreen extends Screen {
    private final Screen parent;
    private final String image;

    public PictureScreen(Screen parent, String image) {
        super(Component.literal(image));
        this.parent = parent;
        this.image = image;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractRenderState(g, mouseX, mouseY, a);
        var img = CardImages.get(image);
        if (img.isEmpty()) {
            g.centeredText(font, "Picture not found: " + image, width / 2, height / 2, 0xFFFFFFFF);
            return;
        }
        int[] size = img.get().fit(width - 20, height - 30);
        int x = (width - size[0]) / 2;
        int y = (height - 14 - size[1]) / 2;
        g.fill(x - 2, y - 2, x + size[0] + 2, y + size[1] + 2, 0xFF000000);
        CardImages.draw(g, img.get(), x, y, size[0], size[1]);
        g.centeredText(font, "Click or Esc to go back", width / 2, height - 12, 0xFFA0A0A0);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        onClose();
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
