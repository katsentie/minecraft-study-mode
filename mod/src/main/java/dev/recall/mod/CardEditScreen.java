package dev.recall.mod;

import net.minecraft.util.Util;
import dev.recall.core.Card;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Edit one card, or make a new one. Choice cards have 2 to 4 short answers (one is right); typed
 * cards take any of a list of answers. A card can also have a picture (a PNG in the pictures
 * folder) shown above the question, and a note shown with the answer.
 */
public final class CardEditScreen extends Screen {
    private static final int LABEL_W = 70;
    private static final int ROW = 24;

    private final CardListScreen parent;
    private final Card original;

    // The form, kept across rebuilds.
    private String subject;
    private String topic;
    private String prompt;
    private boolean typed;
    private final String[] choices = new String[4];
    private int right;
    private String typedAnswers;
    private String image;
    private String note;
    private List<String> problems = List.of();
    private boolean saving;

    public CardEditScreen(CardListScreen parent, Card card) {
        super(Component.literal(card == null ? "New Card" : "Edit Card"));
        this.parent = parent;
        this.original = card;
        if (card == null) {
            subject = "";
            topic = "";
            prompt = "";
            typed = false;
            for (int i = 0; i < 4; i++) choices[i] = "";
            typedAnswers = "";
            image = "";
            note = "";
        } else {
            subject = card.subject();
            topic = card.topic().equals(card.subject()) ? "" : card.topic();
            prompt = card.prompt();
            typed = card.isTyped();
            for (int i = 0; i < 4; i++) choices[i] = i < card.choices().size() ? card.choices().get(i) : "";
            right = Math.max(0, card.answer());
            typedAnswers = String.join("; ", card.typed());
            image = card.image() == null ? "" : card.image();
            note = card.note() == null ? "" : card.note();
        }
    }

    @Override
    protected void init() {
        int formW = Math.min(width - 20, 330);
        int x = (width - formW) / 2;
        int fx = x + LABEL_W;
        int fw = formW - LABEL_W;
        int y = 30;

        EditBox subjectBox = box(fx, y, fw / 2 - 2, subject, 60, "Subject", v -> subject = v);
        box(fx + fw / 2 + 2, y, fw - fw / 2 - 2, topic, 60, "Topic (optional)", v -> topic = v);
        y += ROW;
        box(fx, y, fw, prompt, Card.IMPORTED_PROMPT_MAX, "The question", v -> prompt = v);
        y += ROW;
        addRenderableWidget(CycleButton.<Boolean>builder(t -> Component.literal(t ? "Typed answer" : "Multiple choice"), typed)
                .withValues(List.of(false, true))
                .create(fx, y, fw, 20, Component.literal("Kind"), (b, v) -> {
                    typed = v;
                    rebuildWidgets();
                }));
        y += ROW;
        if (typed) {
            EditBox t = box(fx, y, fw, typedAnswers, Card.TYPED_MAX, "Answers that count, split with ;", v -> typedAnswers = v);
            t.setTooltip(Tooltip.create(Component.literal("Any of these is right. Small typos are forgiven.")));
            y += ROW;
        } else {
            int cw = (fw - 4) / 2;
            for (int i = 0; i < 4; i++) {
                int idx = i;
                int cx = fx + (i % 2) * (cw + 4);
                int cy = y + (i / 2) * ROW;
                EditBox c = box(cx, cy, cw, choices[i], Card.CHOICE_MAX, "Choice " + (i + 1) + (i >= 2 ? " (optional)" : ""), v -> choices[idx] = v);
                c.setTooltip(Tooltip.create(Component.literal("Up to " + Card.CHOICE_MAX + " letters, so it fits the hotbar.")));
            }
            y += 2 * ROW;
            addRenderableWidget(CycleButton.<Integer>builder(i -> Component.literal("Choice " + (i + 1)), right)
                    .withValues(List.of(0, 1, 2, 3))
                    .create(fx, y, fw, 20, Component.literal("Right answer"), (b, v) -> right = v));
            y += ROW;
        }
        int pw = fw - 64;
        EditBox pic = box(fx, y, pw, image, 200, "Picture file (optional), e.g. graph.png", v -> image = v);
        pic.setTooltip(Tooltip.create(Component.literal("A PNG in the pictures folder. Shown above the question: graphs, diagrams, long math.")));
        addRenderableWidget(Button.builder(Component.literal("Folder"), b -> {
            try {
                Files.createDirectories(RecallClient.link().imagesDir());
                Util.getPlatform().openPath(RecallClient.link().imagesDir());
            } catch (Exception ignored) {
            }
        }).bounds(fx + pw + 4, y, 60, 20).build());
        y += ROW;
        EditBox n = box(fx, y, fw, note, Card.NOTE_MAX, "Note (optional): why it's right", v -> note = v);
        n.setTooltip(Tooltip.create(Component.literal("Shown under the right answer after a miss, and on the card's page in the book.")));

        int by = height - 27;
        Button save = addRenderableWidget(Button.builder(Component.literal(saving ? "Saving…" : "Save"), b -> save())
                .bounds(width / 2 - 154, by, 150, 20).build());
        save.active = !saving;
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).bounds(width / 2 + 4, by, 150, 20).build());
        if (original == null || subject.isEmpty()) setInitialFocus(subjectBox);
    }

    private EditBox box(int x, int y, int w, String value, int max, String hint, java.util.function.Consumer<String> onChange) {
        EditBox b = new EditBox(font, x, y, w, 20, Component.literal(hint));
        b.setMaxLength(max);
        b.setValue(value);
        b.setHint(Component.literal(hint));
        b.setResponder(onChange);
        b.moveCursorToStart(false);
        return addRenderableWidget(b);
    }

    private void save() {
        List<String> answers = new ArrayList<>();
        int answer = 0;
        List<String> typedList = new ArrayList<>();
        if (typed) {
            for (String s : typedAnswers.split(";")) if (!s.isBlank()) typedList.add(s.strip());
        } else {
            // Empty boxes are skipped; the right answer moves with its box.
            for (int i = 0; i < 4; i++) {
                if (choices[i].isBlank()) continue;
                if (i == right) answer = answers.size();
                answers.add(choices[i].strip());
            }
            if (choices[right].isBlank()) answer = -1;
        }
        String id = original == null ? null : original.id();
        String sub = subject.strip();
        Card c = new Card(id, sub, topic.isBlank() ? sub : topic.strip(), prompt.strip(),
                typed ? null : answers, typed ? 0 : answer, typed ? typedList : null, true,
                image.isBlank() ? null : image.strip(), note.isBlank() ? null : note.strip());
        if (!typed && answer < 0) {
            problems = List.of("The right answer's box is empty.");
            return;
        }
        if (id == null) {
            // Checked here too, so a new card's id doesn't matter for the check.
            List<String> p = new Card("new", c.subject(), c.topic(), c.prompt(), c.choices(), c.answer(), c.typed(), true, c.image(), c.note())
                    .problems(Card.IMPORTED_PROMPT_MAX);
            if (!p.isEmpty()) {
                problems = p;
                return;
            }
        }
        saving = true;
        rebuildWidgets();
        RecallClient.link().saveCard(c, result -> {
            saving = false;
            if (result == null) {
                problems = List.of("The study server didn't answer. Try again.");
                rebuildWidgets();
            } else if (!result.isEmpty()) {
                problems = result;
                rebuildWidgets();
            } else {
                CardImages.clear();
                RecallClient.link().refill(ServerLink.currentServer());
                onClose();
            }
        });
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractRenderState(g, mouseX, mouseY, a);
        g.centeredText(font, title, width / 2, 10, 0xFFFFFFFF);
        int formW = Math.min(width - 20, 330);
        int x = (width - formW) / 2;
        int y = 30 + 6;
        label(g, "Subject", x, y);
        label(g, "Question", x, y += ROW);
        label(g, "Kind", x, y += ROW);
        if (typed) {
            label(g, "Answers", x, y += ROW);
        } else {
            label(g, "Choices", x, y += ROW);
            label(g, "Right one", x, y += 2 * ROW);
        }
        label(g, "Picture", x, y += ROW);
        label(g, "Note", x, y += ROW);
        y += ROW;

        // Problems, or a preview of the picture if there's room.
        if (!problems.isEmpty()) {
            for (String p : problems) {
                g.centeredText(font, p, width / 2, y, 0xFFFF5555);
                y += 10;
            }
        } else if (!image.isBlank()) {
            var img = CardImages.get(image.strip());
            int room = height - 34 - y;
            if (img.isPresent() && room >= 20) {
                int[] size = img.get().fit(formW, room);
                CardImages.draw(g, img.get(), (width - size[0]) / 2, y, size[0], size[1]);
            } else if (img.isEmpty()) {
                g.centeredText(font, "No picture named " + image.strip() + " in the pictures folder.", width / 2, y, 0xFFA0A0A0);
            }
        }
    }

    private void label(GuiGraphicsExtractor g, String text, int x, int y) {
        g.text(font, text, x, y, 0xFFA0A0A0, true);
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
        parent.reloadCards();
        minecraft.gui.setScreen(parent);
    }
}
