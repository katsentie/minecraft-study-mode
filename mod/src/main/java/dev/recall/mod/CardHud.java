package dev.recall.mod;

import dev.recall.core.HudMath;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * Draws the card with the game's own sprites: the real hotbar, XP bar, hearts and hunger, moved up
 * to the middle of the screen and scaled up. The question sits where title text goes.
 *
 * <p>Everything inside the block is drawn in hotbar-sprite pixels, scaled so one sprite pixel is a
 * whole number of screen pixels ({@link HudMath#pixelSize}), which keeps the sprites and text crisp
 * at any GUI scale.
 */
public final class CardHud {
    private static final Identifier HOTBAR = Identifier.withDefaultNamespace("hud/hotbar");
    private static final Identifier SELECTION = Identifier.withDefaultNamespace("hud/hotbar_selection");
    private static final Identifier XP_BACK = Identifier.withDefaultNamespace("hud/experience_bar_background");
    private static final Identifier XP_FILL = Identifier.withDefaultNamespace("hud/experience_bar_progress");
    private static final Identifier HEART_EMPTY = Identifier.withDefaultNamespace("hud/heart/container");
    private static final Identifier HEART_EMPTY_BLINK = Identifier.withDefaultNamespace("hud/heart/container_blinking");
    private static final Identifier HEART_FULL = Identifier.withDefaultNamespace("hud/heart/full");
    private static final Identifier HEART_FULL_BLINK = Identifier.withDefaultNamespace("hud/heart/full_blinking");
    private static final Identifier HEART_HALF = Identifier.withDefaultNamespace("hud/heart/half");
    private static final Identifier HEART_HALF_BLINK = Identifier.withDefaultNamespace("hud/heart/half_blinking");
    private static final Identifier FOOD_EMPTY = Identifier.withDefaultNamespace("hud/food_empty");
    private static final Identifier FOOD_FULL = Identifier.withDefaultNamespace("hud/food_full");
    private static final Identifier FOOD_HALF = Identifier.withDefaultNamespace("hud/food_half");

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFF8A8A8A;
    private static final int HINT = 0xFFC8C8C8;
    /** Answer colors, as in chat: green for right, red for a wrong pick. */
    private static final int RIGHT_TEXT = 0xFF55FF55;
    private static final int RIGHT_FILL = 0x7038B838;
    private static final int WRONG_FILL = 0x70C83030;
    private static final int LEVEL_GREEN = 0xFF80FF20;
    /** EditBox's default text color, as in the chat box. */
    private static final int CHAT_TEXT = 0xFFE0E0E0;
    private static final int CHAT_TEXT_WRONG = 0xFF808080;
    /** DeathScreen's background gradient, top and bottom. */
    private static final int DEATH_TOP = 0x60500000;
    private static final int DEATH_BOTTOM = 0xA0803030;

    /** The vanilla hotbar sprite: 182x22, slots on a 20 px pitch, 3 px frame at each end. */
    private static final int BAR_W = 182;
    private static final int BAR_H = 22;
    private static final int SEL_W = 24;
    private static final int SEL_H = 23;

    /** Vanilla HUD parts hidden while a card is up, so only the card's copy shows. */
    private static final List<Identifier> HIDDEN = List.of(
            VanillaHudElements.HOTBAR, VanillaHudElements.SPECTATOR_MENU, VanillaHudElements.SPECTATOR_TOOLTIP,
            VanillaHudElements.HEALTH_BAR, VanillaHudElements.FOOD_BAR, VanillaHudElements.ARMOR_BAR,
            VanillaHudElements.AIR_BAR, VanillaHudElements.MOUNT_HEALTH, VanillaHudElements.INFO_BAR,
            VanillaHudElements.INFO_BAR_FOREGROUND, VanillaHudElements.EXPERIENCE_LEVEL, VanillaHudElements.CROSSHAIR,
            VanillaHudElements.TITLE_AND_SUBTITLE, VanillaHudElements.HELD_ITEM_TOOLTIP);

    private CardHud() {
    }

    static void register() {
        for (Identifier id : HIDDEN) {
            HudElementRegistry.replaceElement(id, original -> (HudElement) (g, delta) -> {
                if (!CardSession.active()) original.extractRenderState(g, delta);
            });
        }
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(RecallClient.ID, "card"), CardHud::extract);
    }

    /** Where each answer sits: its first slot and how many slots it takes, inside a bar {@code width} wide at {@code x}. */
    private record Layout(int[] starts, int[] spans, int x, int width) {
        int count() {
            return spans.length;
        }
    }

    static void extract(GuiGraphicsExtractor g, DeltaTracker delta) {
        CardSession s = CardSession.current();
        if (s == null) return;
        s.tick();
        s = CardSession.current();
        if (s == null) return;

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int w = g.guiWidth();
        int h = g.guiHeight();
        var window = mc.getWindow();
        int gui = Math.max(1, window.getGuiScale());
        int px = HudMath.pixelSize(RecallClient.link().settings().hudScale, gui, window.getWidth(), window.getHeight());
        float big = px / (float) gui;
        float t = s.slide();

        // The death screen's red tint, faded in with the slide.
        g.fillGradient(0, 0, w, h, fade(DEATH_TOP, t), fade(DEATH_BOTTOM, t));

        // Slide from the normal hotbar spot (scale 1, bottom) to the middle (bigger scale),
        // landing on whole screen pixels.
        float scale = 1 + (big - 1) * t;
        float ox = lerp(w / 2f - 91, snap(w / 2f - 91 * big, gui), t);
        float oy = lerp(h - 22, snap(h / 2f + 10 + 17 * big, gui), t);

        g.pose().pushMatrix();
        g.pose().translate(ox, oy);
        g.pose().scale(scale, scale);
        drawBars(g, font, s);
        if (s.typed) {
            drawTypeBar(g, font, s);
        } else {
            Layout layout = layout(font, s);
            drawHotbar(g, s, layout);
            drawSlotText(g, font, s, layout, px, gui);
        }
        g.pose().popMatrix();

        if (t > 0.99f) {
            int questionTop = drawQuestion(g, font, s, w, h);
            drawImage(g, font, s, w, questionTop);
            drawBelow(g, font, s, w, h, Math.round(oy + BAR_H * scale) + 4);
        }
    }

    /** A picture attached to the card (a graph, a diagram, long math), in the space above the question. */
    private static void drawImage(GuiGraphicsExtractor g, Font font, CardSession s, int w, int questionTop) {
        if (!s.card.hasImage()) return;
        int top = 6;
        int bottom = questionTop - 6;
        if (bottom - top < 24) return;
        var img = CardImages.get(s.card.image());
        if (img.isEmpty()) {
            String missing = "(picture not found: " + s.card.image() + ")";
            g.text(font, missing, (w - font.width(missing)) / 2, bottom - 9, GRAY, true);
            return;
        }
        int[] size = img.get().fit((int) (w * 0.7), bottom - top);
        int x = (w - size[0]) / 2;
        int y = bottom - size[1];
        g.fill(x - 2, y - 2, x + size[0] + 2, y + size[1] + 2, 0xC0000000);
        CardImages.draw(g, img.get(), x, y, size[0], size[1]);
    }

    /**
     * Under the hotbar after a miss: how to go on, and the card's note if it has one. At small GUI
     * scales this text is drawn bigger (3 screen pixels per font pixel), so it's easy to read.
     */
    private static void drawBelow(GuiGraphicsExtractor g, Font font, CardSession s, int w, int h, int y) {
        if (!s.waitingForAck()) {
            if (Voice.listening(s)) {
                String hint = s.typed ? "Listening… say the answer" : "Listening… say the answer or its slot number";
                g.centeredText(font, hint, w / 2, y, HINT);
            }
            return;
        }
        int gui = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        float k = gui >= 3 ? 1f : 3f / gui;
        int vw = Math.round(w / k);
        int vh = Math.round(h / k);
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        int vy = Math.round(y / k);
        String hint = s.canAck() ? "Press any key to continue" : "";
        if (!hint.isEmpty()) g.centeredText(font, hint, vw / 2, vy, HINT);
        vy += 14;
        String note = s.card.note();
        if (note != null) {
            int wrap = Math.min(320, (int) (vw * 0.8));
            for (FormattedCharSequence line : font.split(Component.literal(note), wrap)) {
                if (vy > vh - 10) break;
                int lw = font.width(line);
                g.fill(vw / 2 - lw / 2 - 2, vy - 2, vw / 2 + lw / 2 + 2, vy + 9, mcBackdrop() == 0 ? 0x80000000 : mcBackdrop());
                g.text(font, line, vw / 2 - lw / 2, vy, WHITE, true);
                vy += 11;
            }
        }
        g.pose().popMatrix();
    }

    // ---- the hotbar block (sprite pixels, hotbar top-left at 0,0) ----

    private static void drawBars(GuiGraphicsExtractor g, Font font, CardSession s) {
        // XP bar is the timer.
        g.blitSprite(RenderPipelines.GUI_TEXTURED, XP_BACK, 0, -7, 182, 5);
        int fill = (int) (s.timeLeft() * 183);
        if (fill > 0) g.blitSprite(RenderPipelines.GUI_TEXTURED, XP_FILL, 182, 5, 0, 0, 0, -7, Math.min(182, fill), 5);

        // XP level: seconds left on the timer.
        String level = String.valueOf(s.secondsLeft());
        int lx = (182 - font.width(level)) / 2;
        int ly = -13;
        g.text(font, level, lx + 1, ly, 0xFF000000, false);
        g.text(font, level, lx - 1, ly, 0xFF000000, false);
        g.text(font, level, lx, ly + 1, 0xFF000000, false);
        g.text(font, level, lx, ly - 1, 0xFF000000, false);
        g.text(font, level, lx, ly, LEVEL_GREEN, false);

        // Hearts: how well this card is known. Empty = new, full = mastered.
        int hh = s.halfHearts();
        boolean blink = s.heartsBlinking() && (CardSession.now() / 150) % 2 == 0;
        boolean wobble = hh <= 4;
        long frame = CardSession.now() / 50;
        for (int i = 0; i < 10; i++) {
            int x = i * 8;
            int y = -17;
            if (wobble) y += (int) ((frame * 31 + i * 17) % 3) - 1;
            g.blitSprite(RenderPipelines.GUI_TEXTURED, blink ? HEART_EMPTY_BLINK : HEART_EMPTY, x, y, 9, 9);
            int left = hh - i * 2;
            if (left >= 2) g.blitSprite(RenderPipelines.GUI_TEXTURED, blink ? HEART_FULL_BLINK : HEART_FULL, x, y, 9, 9);
            else if (left == 1) g.blitSprite(RenderPipelines.GUI_TEXTURED, blink ? HEART_HALF_BLINK : HEART_HALF, x, y, 9, 9);
        }

        // Hunger: progress on everything you're studying. Fills as the whole set gets known.
        int food = s.halfFood();
        for (int i = 0; i < 10; i++) {
            int x = 182 - i * 8 - 9;
            g.blitSprite(RenderPipelines.GUI_TEXTURED, FOOD_EMPTY, x, -17, 9, 9);
            int left = food - i * 2;
            if (left >= 2) g.blitSprite(RenderPipelines.GUI_TEXTURED, FOOD_FULL, x, -17, 9, 9);
            else if (left == 1) g.blitSprite(RenderPipelines.GUI_TEXTURED, FOOD_HALF, x, -17, 9, 9);
        }
    }

    /** Shares the 9 slots out between the answers, giving long ones more room. */
    private static Layout layout(Font font, CardSession s) {
        int n = Math.min(9, s.slots.size());
        int[] widths = new int[n];
        for (int i = 0; i < n; i++) widths[i] = font.width(s.slots.get(i));
        int[] spans = HudMath.slotSpans(widths, 9);
        int[] starts = new int[n];
        int total = 0;
        for (int i = 0; i < n; i++) {
            starts[i] = total;
            total += spans[i];
        }
        if (total == 0) total = 9;
        int width = HudMath.SLOT_PITCH * total + 2;
        return new Layout(starts, spans, (BAR_W - width) / 2, width);
    }

    /**
     * The hotbar, built from the vanilla sprite with the dividers inside each answer left out, so
     * an answer can take two or more slots and still look like one hotbar slot.
     */
    private static void drawHotbar(GuiGraphicsExtractor g, CardSession s, Layout l) {
        if (l.count() == 0) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, 0, 0, BAR_W, BAR_H);
            return;
        }
        int x0 = l.x();
        int right = x0 + l.width() - 3;
        // Top and bottom frame run unbroken; the right end uses the sprite's own end piece.
        bar(g, 0, 0, x0, 0, l.width() - 3, 3);
        bar(g, BAR_W - 3, 0, right, 0, 3, 3);
        bar(g, 0, 19, x0, 19, l.width() - 3, 3);
        bar(g, BAR_W - 3, 19, right, 19, 3, 3);
        // Middle rows: each answer is a left edge, slot insides (dividers filled in), a right edge.
        for (int i = 0; i < l.count(); i++) {
            int j = l.starts()[i];
            int k = l.spans()[i];
            bar(g, 20 * j, 3, x0 + 20 * j, 3, 3, 16);
            for (int m = 0; m < k; m++) {
                int u = 20 * (j + m) + 3;
                bar(g, u, 3, x0 + u, 3, 16, 16);
                if (m < k - 1) bar(g, u, 3, x0 + u + 16, 3, 4, 16);
            }
            if (i == l.count() - 1) bar(g, BAR_W - 3, 3, right, 3, 3, 16);
            else bar(g, 20 * (j + k) - 1, 3, x0 + 20 * (j + k) - 1, 3, 3, 16);
        }

        // Once answered: the right answer lights up green, a wrong pick red.
        if (s.answered() && !s.wasSkipped()) {
            tintCell(g, l, s.rightSlot(), RIGHT_FILL);
            if (s.pickedSlot() != s.rightSlot()) tintCell(g, l, s.pickedSlot(), WRONG_FILL);
        }

        // Selection frame: the scrolled-to slot while asking, the right answer once answered.
        int slot = s.answered() ? (s.wasSkipped() ? -1 : s.rightSlot()) : s.hoverSlot();
        if (slot >= 0 && slot < l.count()) {
            int k = l.spans()[slot];
            int x = x0 - 1 + 20 * l.starts()[slot];
            int middle = 20 * (k - 1);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, SELECTION, SEL_W, SEL_H, 0, 0, x, -1, 12, SEL_H);
            for (int c = 0; c < middle; c++) {
                g.blitSprite(RenderPipelines.GUI_TEXTURED, SELECTION, SEL_W, SEL_H, 11, 0, x + 12 + c, -1, 1, SEL_H);
            }
            g.blitSprite(RenderPipelines.GUI_TEXTURED, SELECTION, SEL_W, SEL_H, 12, 0, x + 12 + middle, -1, 12, SEL_H);
        }
    }

    private static void tintCell(GuiGraphicsExtractor g, Layout l, int slot, int color) {
        if (slot < 0 || slot >= l.count()) return;
        int x = l.x() + 20 * l.starts()[slot] + 3;
        g.fill(x, 3, x + HudMath.slotRoom(l.spans()[slot]), 19, color);
    }

    private static void bar(GuiGraphicsExtractor g, int u, int v, int x, int y, int width, int height) {
        if (width > 0 && height > 0) g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, BAR_W, BAR_H, u, v, x, y, width, height);
    }

    /**
     * Answer text. Every answer on a card is the same size: the hotbar's own pixel size when they
     * all fit (wrapping onto a second line between words if needed), else one size down, never
     * below normal GUI text. Only a few steps of size, so the hotbar doesn't look patchy. Once
     * answered, the right answer stays bright and the others go gray.
     */
    private static void drawSlotText(GuiGraphicsExtractor g, Font font, CardSession s, Layout l, int px, int gui) {
        int q = gui;
        for (int size = px; size >= gui; size -= Math.max(1, gui)) {
            boolean all = true;
            for (int i = 0; i < l.count() && all; i++) {
                all = lines(font, s.slots.get(i), HudMath.slotRoom(l.spans()[i]) * px, 16 * px, size) != null;
            }
            if (all) {
                q = size;
                break;
            }
        }
        boolean graded = s.answered() && !s.wasSkipped();
        for (int i = 0; i < l.count(); i++) {
            int color = !graded ? WHITE : i == s.rightSlot() ? WHITE : GRAY;
            int room = HudMath.slotRoom(l.spans()[i]);
            float cx = l.x() + 20 * l.starts()[i] + 3 + room / 2f;
            drawAt(g, font, s.slots.get(i), cx, 11f, room, px, q, color);
        }
    }

    /** The answer's lines at this size: one line, or two split between words. Null if it doesn't fit. */
    private static List<FormattedCharSequence> lines(Font font, String text, int roomPx, int heightPx, int size) {
        if (font.width(text) * size <= roomPx && 8 * size <= heightPx) return List.of(Component.literal(text).getVisualOrderText());
        if (text.trim().contains(" ") && 17 * size <= heightPx) {
            List<FormattedCharSequence> two = font.split(Component.literal(text), roomPx / size);
            boolean wordsWhole = true;
            for (FormattedCharSequence line : two) wordsWhole &= font.width(line) * size <= roomPx;
            if (two.size() <= 2 && wordsWhole) return two;
        }
        return null;
    }

    private static void drawAt(GuiGraphicsExtractor g, Font font, String text, float cx, float cy, int room, int px, int q, int color) {
        int roomPx = room * px;
        List<FormattedCharSequence> lines = lines(font, text, roomPx, 16 * px, q);
        if (lines == null) {
            // Too long even at this size: cut it.
            String cut = text;
            while (cut.length() > 1 && font.width(cut + "…") * q > roomPx) cut = cut.substring(0, cut.length() - 1);
            lines = List.of(Component.literal(cut + "…").getVisualOrderText());
        }
        float rel = q / (float) px;
        int blockPx = (lines.size() * 9 - 1) * q;
        int topPx = Math.round(cy * px - blockPx / 2f);
        for (int li = 0; li < lines.size(); li++) {
            FormattedCharSequence line = lines.get(li);
            int leftPx = Math.round(cx * px - font.width(line) * q / 2f);
            g.pose().pushMatrix();
            g.pose().translate(leftPx / (float) px, (topPx + li * 9 * q) / (float) px);
            g.pose().scale(rel, rel);
            g.text(font, line, 0, 0, color, true);
            g.pose().popMatrix();
        }
    }
    /**
     * Typed card: the vanilla chat input (12 px tall, translucent black, text 2 px in, blinking
     * "_" cursor) in the hotbar's place, the hotbar's width.
     */
    private static void drawTypeBar(GuiGraphicsExtractor g, Font font, CardSession s) {
        Minecraft mc = Minecraft.getInstance();
        int bx = 0;
        int by = (BAR_H - 12) / 2;
        int bw = BAR_W;
        g.fill(bx, by, bx + bw, by + 12, mc.options.getBackgroundColor(Integer.MIN_VALUE));
        String text = s.text();
        boolean asking = s.phase() == CardSession.Phase.ASKING;
        boolean cursor = asking && (CardSession.now() / 300) % 2 == 0;
        int color = s.answered() && !s.wasRight() ? CHAT_TEXT_WRONG : CHAT_TEXT;
        int room = bw - 4;
        // Keep the end of the text in view, like chat does when it runs off the side.
        String shown = text;
        while (!shown.isEmpty() && font.width(shown + "_") > room) shown = shown.substring(1);
        int tx = bx + 2;
        int ty = by + 2;
        g.text(font, shown, tx, ty, color, true);
        if (cursor) g.text(font, "_", tx + font.width(shown), ty, color, true);
        if (s.phase() == CardSession.Phase.GRADING) {
            String checking = "checking…";
            g.text(font, checking, bx + bw - 2 - font.width(checking), ty, 0xFFAAAAAA, true);
        }
    }

    /**
     * The question in title text. A typed card you missed shows the right answer in its place, in
     * green; a choice card keeps the question, since the right slot is lit up below it.
     * Returns the top of the text, so a picture can sit above it.
     */
    private static int drawQuestion(GuiGraphicsExtractor g, Font font, CardSession s, int w, int h) {
        boolean showAnswer = s.typed && s.answered() && !s.wasRight() && !s.wasSkipped();
        Component text = Component.literal(showAnswer ? s.card.shownAnswer() : s.card.prompt());
        int color = showAnswer ? RIGHT_TEXT : WHITE;
        int tw = font.width(text);
        int top;
        g.pose().pushMatrix();
        g.pose().translate(w / 2f, h / 2f);
        switch (HudMath.titleSize(tw, w)) {
            case TITLE -> {
                g.pose().pushMatrix();
                g.pose().scale(4f, 4f);
                g.textWithBackdrop(font, text, -tw / 2, -10, tw, color);
                g.pose().popMatrix();
                top = h / 2 - 48;
            }
            case SUBTITLE -> {
                int n = lines(g, font, text, 2f, (int) (w * HudMath.QUESTION_WIDTH / 2), -10, color);
                top = h / 2 - 20 * n - 4;
            }
            default -> {
                int n = lines(g, font, text, 1f, (int) (w * HudMath.QUESTION_WIDTH), -20, color);
                top = h / 2 - 10 - 10 * n - 2;
            }
        }
        g.pose().popMatrix();
        return top;
    }

    private static int lines(GuiGraphicsExtractor g, Font font, Component text, float scale, int wrap, int bottom, int color) {
        List<FormattedCharSequence> lines = balanced(font, text, wrap);
        g.pose().pushMatrix();
        g.pose().scale(scale, scale);
        int y = bottom - lines.size() * 10 + 10;
        for (FormattedCharSequence line : lines) {
            int lw = font.width(line);
            if (mcBackdrop() != 0) g.fill(-lw / 2 - 2, y - 2, lw / 2 + 2, y + 9, mcBackdrop());
            g.text(font, line, -lw / 2, y, color, true);
            y += 10;
        }
        g.pose().popMatrix();
        return lines.size();
    }

    /**
     * Wraps at the narrowest width that still needs no more lines than {@code wrap} does, so the
     * lines come out about even instead of one long line and a short leftover.
     */
    private static List<FormattedCharSequence> balanced(Font font, Component text, int wrap) {
        List<FormattedCharSequence> lines = font.split(text, wrap);
        int n = lines.size();
        if (n < 2) return lines;
        int lo = Math.max(1, font.width(text) / n);
        int hi = wrap;
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            if (font.split(text, mid).size() <= n) hi = mid;
            else lo = mid + 1;
        }
        return font.split(text, lo);
    }

    private static int mcBackdrop() {
        return Minecraft.getInstance().options.getBackgroundColor(0.0f);
    }

    /** Scales a color's alpha by {@code t}. */
    private static int fade(int argb, float t) {
        int a = Math.round((argb >>> 24) * Math.max(0f, Math.min(1f, t)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    /** Rounds a GUI coordinate to the nearest whole screen pixel. */
    private static float snap(float v, int gui) {
        return Math.round(v * gui) / (float) gui;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
