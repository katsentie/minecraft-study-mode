package dev.recall.mod;

import net.minecraft.util.Util;
import com.mojang.blaze3d.platform.InputConstants;
import dev.recall.core.Card;
import dev.recall.core.Protocol;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.PageButton;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * The Study Mode book: the written-book look, drawn at its own size so it's big and readable at any
 * GUI scale. A progress page with contents, one checklist per subject (click a line for the card's
 * own page: answer, note, picture, how well you know it), importing, approving AI drafts, asking the
 * AI, and settings.
 *
 * <p>Everything is laid out in book pixels (the vanilla 192x192 book) and scaled up by a whole
 * number of screen pixels, so the art and text stay crisp. Mouse events are scaled back.
 */
public final class RecallBook extends Screen {
    private static final Identifier BOOK = Identifier.withDefaultNamespace("textures/gui/book.png");
    private static final Identifier HEART_EMPTY = Identifier.withDefaultNamespace("hud/heart/container");
    private static final Identifier HEART_FULL = Identifier.withDefaultNamespace("hud/heart/full");
    private static final Identifier HEART_HALF = Identifier.withDefaultNamespace("hud/heart/half");
    private static final int BLACK = 0xFF000000;
    private static final int FAINT = 0xFF6B5B45;
    /** Vanilla book text area: 36 px in from the left of the art, 114 wide, starting 30 down. */
    private static final int TEXT_X = 36;
    private static final int TEXT_Y = 30;
    private static final int TEXT_W = 114;
    private static final int LINE_H = 9;
    private static final int LINES = 14;
    /** The book art plus the button row under it. */
    private static final int NEED_H = 218;
    private static final String BOX = "☐ ";
    private static final String TICK = "☑ ";

    private enum Kind { CONTENTS, SUBJECT, IMPORT, APPROVE, ASK, SETTINGS, MORE }

    /** One line of a page. {@code right} is drawn right-aligned, with dot leaders if {@code dots}. */
    private record Line(String prefix, String text, Style style, String right, boolean dots, int indent,
                        Runnable click, Runnable shiftClick) {
        static Line of(String s) {
            return new Line("", s, Style.EMPTY, null, false, 0, null, null);
        }

        static Line styled(String s, ChatFormatting f) {
            return new Line("", s, Style.EMPTY.applyFormat(f), null, false, 0, null, null);
        }

        static Line link(String s, Runnable click) {
            return new Line("", s, Style.EMPTY, null, false, 0, click, null);
        }

        static Line row(String left, String right, Runnable click) {
            return new Line("", left, Style.EMPTY, right, true, 0, click, null);
        }
    }

    private record Page(Kind kind, List<Line> lines) {
    }

    /** A clickable area drawn this frame, in book pixels. */
    private record Hit(int x0, int y0, int x1, int y1, Runnable click, Runnable shiftClick) {
        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    private final Screen parent;
    private Protocol.Book book;
    private Protocol.AiInfo ai;
    private List<Card> pending = List.of();
    private final List<Page> pages = new ArrayList<>();
    private final Map<String, Integer> subjectPage = new HashMap<>();
    private int page;
    /** The card whose own page is open, or null. */
    private Protocol.Item detail;
    private String detailWhere = "";
    private final List<Hit> hits = new ArrayList<>();

    /** Book pixels to GUI pixels. */
    private float k = 1;
    private int vw;
    private int vh;
    private int left;
    private int top;

    // Kept across page changes.
    private String importText = "";
    private String importStatus = "";
    private int importFound = -1;
    private String askText = "";
    private String askStatus = "";
    private String status = "";

    public RecallBook(Screen parent) {
        super(Component.translatable("recall.book.title"));
        this.parent = parent;
    }

    // ---- size ----

    /** The biggest whole number of screen pixels per book pixel that fits the window. */
    private void computeScale() {
        var win = minecraft.getWindow();
        int gui = Math.max(1, win.getGuiScale());
        int p = gui;
        if (RecallClient.link().settings().bookScale != 1) {
            p = Math.min((int) (win.getHeight() * 0.98 / NEED_H), (int) (win.getWidth() * 0.95 / 192));
            p = Math.max(gui, p);
        }
        k = p / (float) gui;
        vw = (int) (width / k);
        vh = (int) (height / k);
        left = (vw - 192) / 2;
        top = Math.max(2, (vh - NEED_H) / 2);
    }

    @Override
    protected void init() {
        computeScale();
        if (book == null) load();
        buildPages();
        page = Math.max(0, Math.min(page, pages.size() - 1));
        Page p = pages.get(page);
        int by = top + 194;

        if (detail == null && (p.kind == Kind.IMPORT || p.kind == Kind.ASK)) {
            boolean imp = p.kind == Kind.IMPORT;
            MultiLineEditBox box = MultiLineEditBox.builder()
                    .setX(left + TEXT_X).setY(top + TEXT_Y + 2 * LINE_H + 2)
                    .setPlaceholder(Component.literal(imp ? "Paste a set or a link" : "Ask for cards"))
                    .setTextColor(BLACK).setTextShadow(false).setCursorColor(BLACK)
                    .setShowBackground(false).setShowDecorations(false)
                    .build(font, TEXT_W, imp ? 7 * LINE_H : 4 * LINE_H, Component.literal(imp ? "Import" : "Ask"));
            box.setCharacterLimit(imp ? 20000 : 600);
            box.setValue(imp ? importText : askText);
            box.setValueListener(v -> {
                if (imp) {
                    importText = v;
                    importFound = -1;
                } else {
                    askText = v;
                }
            });
            addRenderableWidget(box);
            setInitialFocus(box);
            if (imp) {
                addRenderableWidget(Button.builder(Component.literal("Check"), b -> runImport(false))
                        .bounds(left, by, 62, 20).build());
                Button add = addRenderableWidget(Button.builder(
                                Component.literal(importFound > 0 ? "Add " + importFound : "Add"), b -> runImport(true))
                        .bounds(left + 65, by, 62, 20).build());
                add.active = importFound > 0;
                addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(left + 130, by, 62, 20).build());
            } else {
                Button send = addRenderableWidget(Button.builder(Component.literal("Send"), b -> runAsk())
                        .bounds(left, by, 95, 20).build());
                send.active = ai != null && ai.found != null;
                addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(left + 97, by, 95, 20).build());
            }
        } else {
            addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(left, by, 192, 20).build());
        }
        if (detail == null) {
            if (page < pages.size() - 1) addRenderableWidget(new PageButton(left + 116, top + 157, true, b -> turn(1), true));
            if (page > 0) addRenderableWidget(new PageButton(left + 43, top + 157, false, b -> turn(-1), true));
        }
    }

    private void load() {
        RecallClient.link().refreshBook(b -> {
            book = b;
            if (detail != null) detail = findItem(b, detail.id);
            rebuildWidgets();
        });
        RecallClient.link().ai(false, a -> {
            ai = a;
            rebuildWidgets();
        });
        RecallClient.link().pending(l -> {
            pending = l;
            rebuildWidgets();
        });
    }

    private void turn(int by) {
        detail = null;
        page = Math.max(0, Math.min(pages.size() - 1, page + by));
        rebuildWidgets();
    }

    private void goTo(int index) {
        detail = null;
        page = index;
        rebuildWidgets();
    }

    private void jump(Kind kind) {
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).kind == kind) {
                goTo(i);
                return;
            }
        }
    }

    /** Open on the settings page. */
    public RecallBook atSettings() {
        pendingJump = Kind.SETTINGS;
        return this;
    }

    private Kind pendingJump;

    // ---- pages ----

    private void buildPages() {
        pages.clear();
        subjectPage.clear();
        if (book == null) {
            List<Line> l = new ArrayList<>();
            l.add(Line.styled("Study Mode", ChatFormatting.BOLD));
            l.add(Line.of(""));
            l.add(Line.of(RecallClient.link().isUp() ? "Opening…" : "Starting up…"));
            l.add(Line.of(""));
            if (!RecallClient.link().isUp()) {
                l.add(Line.of("If this stays, see"));
                l.add(Line.of("recall/server.log in"));
                l.add(Line.of("the config folder."));
                l.add(Line.of(""));
                l.add(Line.link("Open folder ›", this::openFolder));
            }
            pages.add(new Page(Kind.CONTENTS, l));
            return;
        }

        // Contents first; it may run onto a second page if there are many subjects.
        List<Line> contents = new ArrayList<>();
        contents.add(Line.styled("Study Mode", ChatFormatting.BOLD));
        contents.add(Line.row("Mastered", book.level + " / " + book.total, null));
        contents.add(Line.row("Due now", String.valueOf(book.due), null));
        contents.add(Line.row("Today", book.reviewedToday + " (" + book.rightToday + " right)", null));
        contents.add(Line.row("Streak", book.streakDays + (book.streakDays == 1 ? " day" : " days"), null));
        contents.add(Line.of(""));
        contents.add(Line.styled("Contents", ChatFormatting.UNDERLINE));
        for (Protocol.Subject subject : book.subjects) {
            int done = 0;
            int total = 0;
            for (Protocol.Topic t : subject.topics) {
                for (Protocol.Item it : t.items) {
                    total++;
                    if (it.ticked) done++;
                }
            }
            String name = subject.name;
            String count = RecallClient.link().settings().paused(name) ? "paused" : done + "/" + total;
            contents.add(Line.row(name, count, () -> goTo(subjectPage.getOrDefault(name, 0))));
        }
        if (book.subjects.isEmpty()) contents.add(Line.of("No cards yet."));
        contents.add(Line.of(""));
        contents.add(Line.link("Import cards ›", () -> jump(Kind.IMPORT)));
        if (!pending.isEmpty()) contents.add(Line.link("Approve cards (" + pending.size() + ") ›", () -> jump(Kind.APPROVE)));
        if (ai != null && ai.found != null) contents.add(Line.link("Ask the AI ›", () -> jump(Kind.ASK)));
        contents.add(Line.link("Settings ›", () -> jump(Kind.SETTINGS)));
        paginate(Kind.CONTENTS, contents);

        for (Protocol.Subject subject : book.subjects) {
            subjectPage.put(subject.name, pages.size());
            List<List<Line>> blocks = new ArrayList<>();
            String sname = subject.name;
            boolean paused = RecallClient.link().settings().paused(sname);
            blocks.add(List.of(Line.styled(subject.name, ChatFormatting.BOLD),
                    Line.row("Ask these cards", paused ? "Off" : "On", () -> change(x -> StudyCommand.setPaused(x, sname, !paused)))));
            for (Protocol.Topic topic : subject.topics) {
                if (subject.topics.size() > 1 || !topic.name.equals(subject.name)) {
                    blocks.add(List.of(Line.styled(topic.name, ChatFormatting.UNDERLINE)));
                }
                for (Protocol.Item item : topic.items) {
                    String where = subject.name + (topic.name.equals(subject.name) ? "" : " · " + topic.name);
                    blocks.add(checkLines(item.prompt, item.ticked, () -> openDetail(item, where), null));
                }
            }
            paginateBlocks(Kind.SUBJECT, blocks);
        }

        pages.add(new Page(Kind.IMPORT, importLines()));
        if (!pending.isEmpty()) paginateBlocks(Kind.APPROVE, approveBlocks());
        if (ai != null && ai.found != null) pages.add(new Page(Kind.ASK, askLines()));
        pages.add(new Page(Kind.SETTINGS, settingsLines()));
        pages.add(new Page(Kind.MORE, moreLines()));

        if (pendingJump != null) {
            Kind j = pendingJump;
            pendingJump = null;
            for (int i = 0; i < pages.size(); i++) {
                if (pages.get(i).kind == j) {
                    page = i;
                    break;
                }
            }
        }
    }

    private void paginate(Kind kind, List<Line> lines) {
        for (int i = 0; i < lines.size(); i += LINES) {
            pages.add(new Page(kind, lines.subList(i, Math.min(lines.size(), i + LINES))));
        }
        if (lines.isEmpty()) pages.add(new Page(kind, List.of()));
    }

    /** Fills pages with blocks of lines, never splitting a block across two pages. */
    private void paginateBlocks(Kind kind, List<List<Line>> blocks) {
        List<Line> cur = new ArrayList<>();
        for (List<Line> b : blocks) {
            if (cur.size() + b.size() > LINES && !cur.isEmpty()) {
                pages.add(new Page(kind, cur));
                cur = new ArrayList<>();
            }
            cur.addAll(b);
        }
        if (!cur.isEmpty() || blocks.isEmpty()) pages.add(new Page(kind, cur));
    }

    /** A checklist entry: a box, then the text wrapped onto at most two lines under itself. */
    private List<Line> checkLines(String text, boolean ticked, Runnable click, Runnable shiftClick) {
        String box = ticked ? TICK : BOX;
        int indent = font.width(box);
        Style style = ticked ? Style.EMPTY.withStrikethrough(true) : Style.EMPTY;
        List<String> parts = wrap(text, TEXT_W - indent);
        List<Line> out = new ArrayList<>();
        for (int i = 0; i < parts.size() && i < 2; i++) {
            String part = parts.get(i);
            if (i == 1 && parts.size() > 2) part = fit(part + " " + parts.get(2), TEXT_W - indent);
            out.add(new Line(i == 0 ? box : "", part, style, null, false, i == 0 ? 0 : indent, click, shiftClick));
        }
        return out;
    }

    private List<Line> importLines() {
        List<Line> l = new ArrayList<>();
        l.add(Line.styled("Import", ChatFormatting.BOLD));
        l.add(Line.of("Start with # Name to name it"));
        for (int i = 0; i < 7; i++) l.add(Line.of("")); // under the text box
        for (String s : wrap(importStatus, TEXT_W)) {
            if (l.size() >= LINES) break;
            l.add(Line.of(s));
        }
        return l;
    }

    private List<Line> askLines() {
        List<Line> l = new ArrayList<>();
        l.add(Line.styled("Ask " + shortAi(ai.found), ChatFormatting.BOLD));
        l.add(Line.of("Say what to study"));
        for (int i = 0; i < 4; i++) l.add(Line.of(""));
        for (String s : wrap(askStatus, TEXT_W)) {
            if (l.size() >= LINES) break;
            l.add(Line.of(s));
        }
        return l;
    }

    private List<List<Line>> approveBlocks() {
        List<List<Line>> blocks = new ArrayList<>();
        blocks.add(List.of(Line.styled("Approve", ChatFormatting.BOLD), Line.of("Click keeps. Shift drops.")));
        for (Card c : pending) {
            blocks.add(checkLines(c.prompt() + " — " + c.shownAnswer(), false,
                    () -> RecallClient.link().pendingAction(c.id(), "approve", this::reloadPending),
                    () -> RecallClient.link().pendingAction(c.id(), "drop", this::reloadPending)));
        }
        return blocks;
    }

    private void reloadPending() {
        RecallClient.link().pending(list -> {
            pending = list;
            RecallClient.link().refreshBook(b -> {
                book = b;
                rebuildWidgets();
            });
        });
    }

    private List<Line> settingsLines() {
        Protocol.Settings s = RecallClient.link().settings();
        boolean aiFound = ai != null && ai.found != null;
        List<Line> l = new ArrayList<>();
        l.add(Line.styled("Settings", ChatFormatting.BOLD));
        l.add(Line.row("Study Mode", onOff(s.enabled), () -> change(x -> x.enabled = !x.enabled)));
        l.add(Line.row("Mode", s.survival() ? "Survival" : "PvP", () -> change(x -> x.mode = x.survival() ? "pvp" : "survival")));
        l.add(Line.row("Answer to respawn", onOff(s.answerToRespawn), () -> change(x -> x.answerToRespawn = !x.answerToRespawn)));
        l.add(Line.row("Close on teleport", onOff(s.closeOnTeleport), () -> change(x -> x.closeOnTeleport = !x.closeOnTeleport)));
        l.add(Line.row("Timer", s.maxHoldSeconds + "s",
                () -> change(x -> x.maxHoldSeconds = x.maxHoldSeconds >= 60 ? 5 : x.maxHoldSeconds + 5)));
        l.add(Line.row("Answer by", s.voice() ? "Voice" : "Keys", () -> change(x -> x.answerBy = x.voice() ? "keys" : "voice")));
        l.add(Line.row("Card animation", onOff(s.animation), () -> change(x -> x.animation = !x.animation)));
        l.add(Line.row("Grading", "ai".equals(s.grading) && aiFound ? "AI" : "Auto",
                aiFound ? () -> change(x -> x.grading = "ai".equals(x.grading) ? "auto" : "ai") : null));
        l.add(Line.row("AI", aiFound ? shortAi(ai.found) : "none", () -> RecallClient.link().ai(true, a -> {
            ai = a;
            status = a.found == null ? "Still no AI found." : "Found " + shortAi(a.found) + ".";
            rebuildWidgets();
        })));
        l.add(Line.link("Open folder ›", this::openFolder));
        l.add(Line.link("Edit cards ›", () -> minecraft.gui.setScreen(new CardListScreen(this))));
        l.add(Line.link("All settings ›", () -> minecraft.gui.setScreen(new StudySettings(this))));
        return l;
    }

    private List<Line> moreLines() {
        List<Line> l = new ArrayList<>();
        l.add(Line.styled("More", ChatFormatting.BOLD));
        l.add(Line.link("Reload decks folder", () -> RecallClient.link().scan(() -> {
            status = "Decks folder read.";
            book = null;
            rebuildWidgets();
        })));
        l.add(Line.link("Export CSV", () -> RecallClient.link().export(paths -> {
            status = paths.isEmpty() ? "Export failed." : "Saved in recall/export.";
            rebuildWidgets();
        })));
        l.add(Line.link("Start quiz", () -> RecallClient.link().quiz(cards -> {
            RecallClient.queueQuiz(cards);
            status = cards.isEmpty() ? "No quiz yet. Cards need two weeks." : cards.size() + " quiz cards. Close the book.";
            rebuildWidgets();
        })));
        l.add(Line.link("Open pictures folder ›", () -> open(RecallClient.link().imagesDir())));
        l.add(Line.of(""));
        for (String s : wrap("Pictures: put PNG files in the pictures folder, then name one on a card in Edit cards.", TEXT_W)) {
            l.add(new Line("", s, Style.EMPTY.withColor(FAINT & 0xFFFFFF), null, false, 0, null, null));
        }
        l.add(Line.of(""));
        for (String s : wrap("Commands: /studymode book, /studymode study, /studymode toggle, /studymode settings", TEXT_W)) {
            l.add(new Line("", s, Style.EMPTY.withColor(FAINT & 0xFFFFFF), null, false, 0, null, null));
        }
        return l.size() > LINES ? l.subList(0, LINES) : l;
    }

    private static String onOff(boolean b) {
        return b ? "On" : "Off";
    }

    private static String shortAi(String name) {
        if (name == null) return "";
        int i = name.indexOf(" (");
        return i > 0 ? name.substring(0, i) : name;
    }

    private void change(Consumer<Protocol.Settings> edit) {
        Protocol.Settings s = RecallClient.copy(RecallClient.link().settings());
        edit.accept(s);
        RecallClient.link().saveSettings(s);
        if (!s.enabled) CardSession.drop();
        // The ready cards were picked for the old settings.
        RecallClient.link().refill(ServerLink.currentServer());
        rebuildWidgets();
    }

    private void openFolder() {
        open(RecallClient.link().dataDir());
    }

    private void open(Path dir) {
        try {
            Files.createDirectories(dir);
            Util.getPlatform().openPath(dir);
            status = "Opened " + dir.getFileName() + ".";
        } catch (Exception e) {
            status = "Couldn't open the folder.";
        }
    }

    private void openDetail(Protocol.Item item, String where) {
        detail = item;
        detailWhere = where;
        rebuildWidgets();
    }

    // ---- actions ----

    private void runImport(boolean add) {
        Protocol.ImportRequest req = new Protocol.ImportRequest();
        String text = importText.strip();
        if (text.isEmpty()) return;
        if (text.startsWith("#")) {
            int nl = text.indexOf('\n');
            req.subject = (nl < 0 ? text.substring(1) : text.substring(1, nl)).strip();
            text = nl < 0 ? "" : text.substring(nl + 1).strip();
        }
        if (!text.contains("\n") && (text.startsWith("http://") || text.startsWith("https://"))) req.link = text;
        else req.text = text;
        req.add = add;
        importStatus = add ? "Adding…" : "Checking…";
        rebuildWidgets();
        RecallClient.link().importCards(req, res -> {
            if (res.error != null) {
                importStatus = res.error;
                importFound = -1;
            } else if (add) {
                importStatus = "Added " + res.added + " to " + res.subject + ".";
                importFound = -1;
                importText = "";
                book = null;
            } else {
                importFound = res.found;
                importStatus = res.found == 0 ? "No cards found." : "Found " + res.found + " cards.";
                if (!res.notes.isEmpty()) importStatus += " " + res.notes.get(0);
            }
            rebuildWidgets();
        });
    }

    private void runAsk() {
        String text = askText.strip();
        if (text.isEmpty()) return;
        askStatus = "Asking…";
        rebuildWidgets();
        RecallClient.link().ask(text, res -> {
            if (res.error != null) askStatus = res.error;
            else askStatus = res.reply + (res.drafted > 0 ? " (" + res.drafted + " to approve)" : "");
            askText = "";
            RecallClient.link().pending(l -> {
                pending = l;
                rebuildWidgets();
            });
        });
    }

    // ---- drawing ----

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractBackground(g, mouseX, mouseY, a);
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        g.blit(RenderPipelines.GUI_TEXTURED, BOOK, left, top, 0.0f, 0.0f, 192, 192, 256, 256);
        g.pose().popMatrix();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        int mx = (int) (mouseX / k);
        int my = (int) (mouseY / k);
        g.pose().pushMatrix();
        g.pose().scale(k, k);
        super.extractRenderState(g, mx, my, a);
        hits.clear();
        int x0 = left + TEXT_X;

        // Header: a way back on the left, the page number on the right.
        if (detail != null || page > 0) {
            String back = detail != null ? "‹ Back" : "‹ Contents";
            Runnable go = detail != null ? () -> {
                detail = null;
                rebuildWidgets();
            } : () -> goTo(0);
            drawLink(g, back, x0, top + 16, mx, my, go);
        }
        if (detail == null && pages.size() > 1) {
            String indicator = Component.translatable("book.pageIndicator", page + 1, pages.size()).getString();
            g.text(font, indicator, left + 148 - font.width(indicator), top + 16, BLACK, false);
        }

        if (detail != null) {
            drawDetail(g, mx, my);
        } else {
            List<Line> lines = pages.get(page).lines;
            for (int i = 0; i < lines.size() && i < LINES; i++) drawLine(g, lines.get(i), x0, top + TEXT_Y + i * LINE_H, mx, my);
        }

        if (!status.isEmpty()) {
            String s = fit(status, 140);
            g.text(font, s, left + 96 - font.width(s) / 2, top + 172, FAINT, false);
        }
        g.pose().popMatrix();
    }

    private void drawLine(GuiGraphicsExtractor g, Line line, int x0, int y, int mx, int my) {
        int x = x0 + line.indent;
        int rightW = line.right == null ? 0 : font.width(line.right);
        int room = TEXT_W - line.indent - font.width(line.prefix) - (rightW > 0 ? rightW + 4 : 0);
        boolean hover = line.click != null && mx >= x0 && mx < x0 + TEXT_W && my >= y && my < y + LINE_H;
        if (line.click != null) hits.add(new Hit(x0, y, x0 + TEXT_W, y + LINE_H, line.click, line.shiftClick));

        if (!line.prefix.isEmpty()) {
            g.text(font, line.prefix, x, y, BLACK, false);
            x += font.width(line.prefix);
        }
        String text = fit(line.text, room);
        Style style = hover && line.right == null ? line.style.withUnderlined(true) : line.style;
        g.text(font, Component.literal(text).withStyle(style), x, y, BLACK, false);
        if (line.right != null) {
            int rx = x0 + TEXT_W - rightW;
            Style rs = hover ? Style.EMPTY.withUnderlined(true) : Style.EMPTY;
            g.text(font, Component.literal(line.right).withStyle(rs), rx, y, BLACK, false);
            if (line.dots) {
                int start = x + font.width(Component.literal(text).withStyle(style)) + 3;
                int dot = font.width(".") + 1;
                for (int dx = rx - 3 - dot; dx >= start; dx -= dot) g.text(font, ".", dx, y, FAINT, false);
            }
        }
    }

    private void drawLink(GuiGraphicsExtractor g, String text, int x, int y, int mx, int my, Runnable click) {
        int w = font.width(text);
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + LINE_H;
        g.text(font, Component.literal(text).withStyle(hover ? Style.EMPTY.withUnderlined(true) : Style.EMPTY), x, y, BLACK, false);
        hits.add(new Hit(x, y, x + w, y + LINE_H, click, null));
    }

    /** A card's own page: where it's from, the question, the answer, the note, how well you know it, its picture. */
    private void drawDetail(GuiGraphicsExtractor g, int mx, int my) {
        Protocol.Item it = detail;
        int x0 = left + TEXT_X;
        int y = top + TEXT_Y;
        int bottom = top + TEXT_Y + (LINES - 1) * LINE_H; // last line is the edit link
        g.text(font, Component.literal(fit(detailWhere, TEXT_W)).withStyle(ChatFormatting.UNDERLINE), x0, y, BLACK, false);
        y += LINE_H + 3;
        y = paragraph(g, it.prompt, Style.EMPTY.withBold(true), x0, y, 5);
        y += 3;
        y = paragraph(g, "→ " + (it.answer == null ? "" : it.answer), Style.EMPTY, x0, y, 3);
        if (it.note != null) {
            y += 2;
            y = paragraph(g, it.note, Style.EMPTY.withItalic(true), x0, y, 4);
        }
        y += 4;

        // Hearts: how well you know it, as on the card.
        for (int i = 0; i < 10; i++) {
            int hx = x0 + i * 8;
            g.blitSprite(RenderPipelines.GUI_TEXTURED, HEART_EMPTY, hx, y, 9, 9);
            int leftHalf = it.halfHearts - i * 2;
            if (leftHalf >= 2) g.blitSprite(RenderPipelines.GUI_TEXTURED, HEART_FULL, hx, y, 9, 9);
            else if (leftHalf == 1) g.blitSprite(RenderPipelines.GUI_TEXTURED, HEART_HALF, hx, y, 9, 9);
        }
        y += 11;
        String seen = it.reviews == 0 ? "Not asked yet" : "Right " + it.right + " of " + it.reviews;
        g.text(font, fit(seen + " · " + dueText(it.due), TEXT_W), x0, y, FAINT, false);
        y += LINE_H + 2;

        if (it.image != null) {
            var img = CardImages.get(it.image);
            int room = bottom - y - 2;
            if (img.isPresent() && room >= 16) {
                int[] size = img.get().fit(TEXT_W, room);
                int ix = x0 + (TEXT_W - size[0]) / 2;
                CardImages.draw(g, img.get(), ix, y, size[0], size[1]);
                boolean hover = mx >= ix && mx < ix + size[0] && my >= y && my < y + size[1];
                if (hover) g.outline(ix - 1, y - 1, size[0] + 2, size[1] + 2, BLACK);
                hits.add(new Hit(ix, y, ix + size[0], y + size[1], () -> minecraft.gui.setScreen(new PictureScreen(this, it.image)), null));
            } else if (img.isEmpty()) {
                g.text(font, fit("Picture not found: " + it.image, TEXT_W), x0, y, FAINT, false);
            } else {
                drawLink(g, "Show picture ›", x0, y, mx, my, () -> minecraft.gui.setScreen(new PictureScreen(this, it.image)));
            }
        }

        String id = it.id;
        drawLink(g, "Edit this card ›", x0, bottom, mx, my,
                () -> minecraft.gui.setScreen(new CardListScreen(this).editing(id)));
    }

    /** Wrapped text, at most {@code maxLines} lines (the last cut with "…"). Returns the y under it. */
    private int paragraph(GuiGraphicsExtractor g, String text, Style style, int x, int y, int maxLines) {
        List<String> parts = wrap(text, TEXT_W);
        for (int i = 0; i < parts.size() && i < maxLines; i++) {
            String p = parts.get(i);
            if (i == maxLines - 1 && parts.size() > maxLines) p = fit(p + " " + parts.get(i + 1), TEXT_W);
            g.text(font, Component.literal(p).withStyle(style), x, y, BLACK, false);
            y += LINE_H;
        }
        return y;
    }

    private static String dueText(long due) {
        if (due <= 0) return "new";
        long ms = due - System.currentTimeMillis();
        if (ms <= 0) return "due now";
        long hours = ms / 3_600_000L;
        if (hours < 1) return "due in " + Math.max(1, ms / 60_000L) + "m";
        if (hours < 48) return "due in " + hours + "h";
        return "due in " + hours / 24 + " days";
    }

    // ---- text helpers (book pixels) ----

    private List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        for (FormattedCharSequence seq : font.split(Component.literal(text), width)) out.add(plain(seq));
        return out;
    }

    /** Cuts text to fit, ending with "…" when cut. */
    private String fit(String text, int width) {
        if (text == null) return "";
        if (font.width(text) <= width) return text;
        return font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
    }

    private static String plain(FormattedCharSequence seq) {
        StringBuilder sb = new StringBuilder();
        seq.accept((index, style, codepoint) -> {
            sb.appendCodePoint(codepoint);
            return true;
        });
        return sb.toString();
    }

    // ---- input (scaled back to book pixels) ----

    private MouseButtonEvent scaled(MouseButtonEvent e) {
        return new MouseButtonEvent(e.x() / k, e.y() / k, e.buttonInfo());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        MouseButtonEvent e = scaled(event);
        if (super.mouseClicked(e, doubleClick)) return true;
        for (Hit h : List.copyOf(hits)) {
            if (!h.contains(e.x(), e.y())) continue;
            Runnable r = e.hasShiftDown() && h.shiftClick != null ? h.shiftClick : h.click;
            r.run();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return super.mouseReleased(scaled(event));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return super.mouseDragged(scaled(event), dx / k, dy / k);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (super.mouseScrolled(x / k, y / k, scrollX, scrollY)) return true;
        if (detail != null || scrollY == 0) return false;
        // The wheel turns pages, like the page arrows.
        int to = Math.max(0, Math.min(pages.size() - 1, page + (scrollY < 0 ? 1 : -1)));
        if (to != page) goTo(to);
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        super.mouseMoved(x / k, y / k);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Esc always closes the book, even while typing in it.
        if (event.isEscape()) {
            onClose();
            return true;
        }
        boolean typing = getFocused() instanceof MultiLineEditBox;
        if (!typing) {
            int key = event.key();
            if (key == InputConstants.KEY_PAGEDOWN || key == InputConstants.KEY_RIGHT) {
                turn(1);
                return true;
            }
            if (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_LEFT) {
                if (detail != null) {
                    detail = null;
                    rebuildWidgets();
                } else {
                    turn(-1);
                }
                return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    /** Coming back from the editor: read the book again. */
    void reload() {
        book = null;
        CardImages.clear();
    }

    /** The same card in a fresh book, or null if it was deleted. */
    private static Protocol.Item findItem(Protocol.Book b, String id) {
        for (Protocol.Subject s : b.subjects)
            for (Protocol.Topic t : s.topics)
                for (Protocol.Item it : t.items)
                    if (it.id.equals(id)) return it;
        return null;
    }

    private long seenRevision = RecallClient.link().revision();

    @Override
    public void tick() {
        super.tick();
        // Cards changed somewhere else (a deck file, the editor): show the new ones.
        long r = RecallClient.link().revision();
        if (r != seenRevision) {
            seenRevision = r;
            RecallClient.link().refreshBook(b -> {
                book = b;
                if (detail != null) detail = findItem(b, detail.id);
                rebuildWidgets();
            });
        }
    }
}
