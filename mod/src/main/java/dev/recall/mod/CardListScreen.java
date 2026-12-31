package dev.recall.mod;

import dev.recall.core.Card;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Every card, in a list like Mod Menu's: question on top, subject and answer under it in gray.
 * Search, then click a card and Edit (or double-click it), add a new one, or delete one.
 */
public final class CardListScreen extends Screen {
    private static final int ROW_H = 25;
    private static final int TOP = 48;

    private final Screen parent;
    private List<Card> all;
    private final List<Card> shown = new ArrayList<>();
    private String search = "";
    private Card selected;
    private String openId;
    private double scroll;
    private boolean confirmDelete;
    private String status = "";

    private long seenRevision = RecallClient.link().revision();

    private Button edit;
    private Button delete;

    public CardListScreen(Screen parent) {
        super(Component.literal("Study Cards"));
        this.parent = parent;
    }

    /** Opens straight into the editor for this card once the list has loaded. */
    public CardListScreen editing(String id) {
        openId = id;
        return this;
    }

    @Override
    protected void init() {
        if (all == null) reloadCards();
        int listW = listWidth();
        int x = (width - listW) / 2;
        EditBox box = addRenderableWidget(new EditBox(font, x, 22, listW, 18, Component.literal("Search")));
        box.setHint(Component.literal("Search questions, answers, subjects…"));
        box.setValue(search);
        box.setResponder(v -> {
            search = v;
            filter();
        });
        setInitialFocus(box);

        int by = height - 27;
        int bw = Math.min(100, (listW - 12) / 4);
        int bx = width / 2 - (bw * 4 + 12) / 2;
        addRenderableWidget(Button.builder(Component.literal("New card"), b -> open(null)).bounds(bx, by, bw, 20).build());
        edit = addRenderableWidget(Button.builder(Component.literal("Edit"), b -> open(selected)).bounds(bx + bw + 4, by, bw, 20).build());
        delete = addRenderableWidget(Button.builder(Component.literal(confirmDelete ? "Really delete?" : "Delete"), b -> delete())
                .bounds(bx + 2 * (bw + 4), by, bw, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(bx + 3 * (bw + 4), by, bw, 20).build());
        updateButtons();
    }

    private int listWidth() {
        return Math.min(width - 20, 320);
    }

    private int listBottom() {
        return height - 34;
    }

    void reloadCards() {
        RecallClient.link().cards(cards -> {
            all = cards;
            if (selected != null) {
                String id = selected.id();
                selected = cards.stream().filter(c -> c.id().equals(id)).findFirst().orElse(null);
            }
            filter();
            if (openId != null) {
                String id = openId;
                openId = null;
                cards.stream().filter(c -> c.id().equals(id)).findFirst().ifPresent(this::open);
            }
            if (cards.isEmpty() && !RecallClient.link().isUp()) status = "The study server isn't running.";
        });
    }

    private void filter() {
        shown.clear();
        if (all == null) return;
        String q = search.strip().toLowerCase(Locale.ROOT);
        for (Card c : all) {
            String hay = (c.prompt() + " " + c.shownAnswer() + " " + c.subject() + " " + c.topic()).toLowerCase(Locale.ROOT);
            if (q.isEmpty() || hay.contains(q)) shown.add(c);
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        updateButtons();
    }

    private double maxScroll() {
        return Math.max(0, shown.size() * ROW_H - (listBottom() - TOP));
    }

    private void updateButtons() {
        if (edit != null) edit.active = selected != null;
        if (delete != null) delete.active = selected != null;
    }

    private void open(Card c) {
        minecraft.gui.setScreen(new CardEditScreen(this, c));
    }

    private void delete() {
        if (selected == null) return;
        if (!confirmDelete) {
            confirmDelete = true;
            rebuildWidgets();
            return;
        }
        String id = selected.id();
        confirmDelete = false;
        selected = null;
        RecallClient.link().deleteCard(id, () -> {
            status = "Deleted.";
            reloadCards();
        });
        rebuildWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        int mouseX = g.mouseX();
        int mouseY = g.mouseY();
        super.extractRenderState(g);
        g.centeredText(font, title, width / 2, 8, 0xFFFFFFFF);
        int listW = listWidth();
        int x = (width - listW) / 2;
        int bottom = listBottom();
        g.fill(x, TOP - 2, x + listW, bottom + 2, 0x80000000);
        g.enableScissor(x, TOP - 2, x + listW, bottom + 2);
        int y = TOP - (int) scroll;
        for (Card c : shown) {
            if (y + ROW_H >= TOP && y <= bottom) {
                boolean hover = mouseX >= x && mouseX < x + listW && mouseY >= Math.max(y, TOP) && mouseY < Math.min(y + ROW_H, bottom);
                if (c == selected) {
                    g.fill(x + 1, y, x + listW - 1, y + ROW_H - 1, 0xFF808080);
                    g.fill(x + 2, y + 1, x + listW - 2, y + ROW_H - 2, 0xFF000000);
                } else if (hover) {
                    g.fill(x + 1, y, x + listW - 1, y + ROW_H - 1, 0x30FFFFFF);
                }
                int tx = x + 6;
                int room = listW - 12;
                String tag = c.hasImage() ? " [picture]" : "";
                g.text(font, fit(c.prompt(), room - font.width(tag)) + tag, tx, y + 3, 0xFFFFFFFF, true);
                String sub = c.subject() + (c.topic().equals(c.subject()) ? "" : " · " + c.topic())
                        + "  →  " + c.shownAnswer() + (c.isTyped() ? "  (typed)" : "");
                g.text(font, fit(sub, room), tx, y + 13, 0xFF9A9A9A, true);
            }
            y += ROW_H;
        }
        g.disableScissor();
        if (all == null) g.centeredText(font, "Loading…", width / 2, TOP + 10, 0xFFA0A0A0);
        else if (shown.isEmpty()) g.centeredText(font, all.isEmpty() ? "No cards yet. Add one with New card." : "Nothing matches.", width / 2, TOP + 10, 0xFFA0A0A0);
        String count = all == null ? "" : shown.size() + (shown.size() == 1 ? " card" : " cards");
        if (!status.isEmpty()) count = status + "   " + count;
        g.text(font, count, x, height - 40 + 4, 0xFF808080, false);
    }

    private String fit(String text, int width) {
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        int listW = listWidth();
        int x = (width - listW) / 2;
        if (event.x() < x || event.x() >= x + listW || event.y() < TOP || event.y() >= listBottom()) return false;
        int i = (int) ((event.y() - TOP + scroll) / ROW_H);
        if (i < 0 || i >= shown.size()) return false;
        Card c = shown.get(i);
        if (doubleClick && c == selected) {
            open(c);
            return true;
        }
        selected = c;
        if (confirmDelete) {
            confirmDelete = false;
            rebuildWidgets();
        }
        updateButtons();
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        // Live: a deck file was saved, or a card changed elsewhere.
        long r = RecallClient.link().revision();
        if (r != seenRevision) {
            seenRevision = r;
            reloadCards();
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - scrollY * ROW_H));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (parent instanceof RecallBook b) b.reload();
        minecraft.gui.setScreen(parent);
    }
}
