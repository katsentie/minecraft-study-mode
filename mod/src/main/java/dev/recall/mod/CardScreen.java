package dev.recall.mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/**
 * An empty, non-pausing screen that only takes the keys for the card. Being a screen is what holds
 * movement still while the card is up. The card itself is drawn by {@link CardHud}.
 *
 * <p>When the last card closes while you're still dead, this screen respawns you and stays up (with
 * the death tint) until the respawn lands, so the vanilla death screen doesn't flash back.
 */
public final class CardScreen extends Screen {
    /** Longest wait for a respawn, or for the next card of a chain, before giving up. */
    private static final long HOLD_MS = 5000;

    private boolean textInput;
    private boolean respawnSent;
    /** While no card is up: keep the screen until this time (ms, {@link CardSession#now()}). */
    private long holdUntil = -1;

    public CardScreen() {
        super(Component.empty());
    }

    @Override
    protected void init() {
        textInput = false;
        syncTextInput();
        hideCursor();
    }

    /** Turns text input on for typed cards. */
    private void syncTextInput() {
        CardSession s = CardSession.current();
        boolean want = s != null && s.typed && s.phase() != CardSession.Phase.CLOSING;
        if (want && !textInput) minecraft.textInputManager().startTextInput();
        else if (!want && textInput) minecraft.textInputManager().stopTextInput();
        textInput = want;
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput();
        var w = minecraft.getWindow();
        InputConstants.grabOrReleaseMouse(w, InputConstants.CURSOR_NORMAL, w.getScreenWidth() / 2.0, w.getScreenHeight() / 2.0);
    }

    private void hideCursor() {
        var w = minecraft.getWindow();
        InputConstants.grabOrReleaseMouse(w, InputConstants.CURSOR_DISABLED, w.getScreenWidth() / 2.0, w.getScreenHeight() / 2.0);
    }

    /** Keep the screen up with no card, e.g. while the next card of a chain is fetched. */
    void hold() {
        holdUntil = CardSession.now() + HOLD_MS;
    }

    /** The last card is done: respawn if dead, then close once alive. */
    void finish() {
        if (holdUntil < 0 || holdUntil < CardSession.now()) holdUntil = CardSession.now() + HOLD_MS;
        respawnIfDead();
        if (!isDead()) minecraft.gui.setScreen(null);
    }

    private boolean isDead() {
        LocalPlayer p = minecraft.player;
        return p != null && p.isDeadOrDying();
    }

    private void respawnIfDead() {
        if (respawnSent || !isDead() || minecraft.level == null || minecraft.level.getLevelData().isHardcore()) return;
        minecraft.player.respawn();
        respawnSent = true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        // No blur: the world stays visible behind the card. Between cards, or while respawning,
        // keep the death tint the card draws so nothing flashes.
        if (CardSession.current() == null && isDead()) graphics.fillGradient(0, 0, width, height, 0x60500000, 0xA0803030);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        extractBackground(graphics, mouseX, mouseY, a);
        CardSession s = CardSession.current();
        if (s != null) s.tick();
    }

    @Override
    public void tick() {
        CardSession s = CardSession.current();
        if (s != null) {
            s.tick();
            holdUntil = -1;
            respawnSent = false;
            syncTextInput();
            return;
        }
        syncTextInput();
        long now = CardSession.now();
        if (holdUntil >= 0 && now < holdUntil) {
            // Waiting for the next card of a chain, or for the respawn to land.
            if (!DeathTrigger.chainWaiting()) {
                respawnIfDead();
                if (!isDead()) minecraft.gui.setScreen(null);
            }
            return;
        }
        // Nothing to wait for (or waited too long). If still dead, vanilla's death screen comes back.
        minecraft.gui.setScreen(null);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        CardSession s = CardSession.current();
        if (s == null) return true;
        var options = Minecraft.getInstance().options;
        if (event.isEscape()) {
            s.escape();
            return true;
        }
        if (s.waitingForAck()) {
            // You've seen the right answer: any key (after a moment) moves on.
            if (!options.keyShift.matches(event)) s.acknowledge();
            return true;
        }
        if (options.keyShift.matches(event)) {
            s.sneak(true);
            return true;
        }
        if (s.typed) {
            if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
                s.submitTyped();
            } else if (event.key() == InputConstants.KEY_BACKSPACE) {
                s.backspace(event.hasControlDownWithQuirk());
            }
            return true;
        }
        for (int i = 0; i < 9; i++) {
            if (options.keyHotbarSlots[i].matches(event)) {
                s.pickSlot(i);
                return true;
            }
        }
        int key = event.key();
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_SPACE) {
            s.pickHovered();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        CardSession s = CardSession.current();
        // Like the normal hotbar: wheel down moves right, wheel up moves left.
        if (s != null && scrollY != 0) s.scroll(scrollY < 0 ? 1 : -1);
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        CardSession s = CardSession.current();
        if (s != null && Minecraft.getInstance().options.keyShift.matches(event)) s.sneak(false);
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        CardSession s = CardSession.current();
        if (s != null && s.typed && event.isAllowedChatCharacter()) s.type(event.codepointAsString());
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        CardSession s = CardSession.current();
        if (s == null) return true;
        if (s.waitingForAck()) {
            s.acknowledge();
            return true;
        }
        var options = Minecraft.getInstance().options;
        for (int i = 0; i < 9; i++) {
            if (options.keyHotbarSlots[i].matchesMouse(event)) {
                s.pickSlot(i);
                return true;
            }
        }
        // Any other click answers with the slot picked by scrolling.
        s.pickHovered();
        return true;
    }
}
