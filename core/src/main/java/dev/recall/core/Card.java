package dev.recall.core;

import java.util.ArrayList;
import java.util.List;

/**
 * One study card. Either a choice card (2 to 4 short choices, {@code answer} is the index of the
 * right one) or a typed card ({@code typed} lists the accepted answers).
 *
 * <p>{@code image} is optional: a PNG file name in the {@code images} folder (or a full path),
 * shown above the question, for graphs, diagrams and long math. {@code note} is optional: a longer
 * explanation, shown with the right answer and on the card's page in the book.
 */
public record Card(
        String id,
        String subject,
        String topic,
        String prompt,
        List<String> choices,
        int answer,
        List<String> typed,
        boolean approved,
        String image,
        String note) {

    public Card(String id, String subject, String topic, String prompt, List<String> choices, int answer,
                List<String> typed, boolean approved) {
        this(id, subject, topic, prompt, choices, answer, typed, approved, null, null);
    }

    public static final int NOTE_MAX = 1000;

    public static final int PROMPT_MAX = 60;
    /** Imported sets often have long definitions, so imported prompts may run this long. */
    public static final int IMPORTED_PROMPT_MAX = 120;
    /** Merged hotbar slots give longer answers room; the HUD shrinks or wraps text that still doesn't fit. */
    public static final int CHOICE_MAX = 12;
    public static final int TYPED_MAX = 256;

    public Card {
        choices = choices == null ? List.of() : List.copyOf(choices);
        typed = typed == null ? List.of() : List.copyOf(typed);
        topic = topic == null || topic.isBlank() ? subject : topic;
        image = image == null || image.isBlank() ? null : image.strip();
        note = note == null || note.isBlank() ? null : note.strip();
    }

    public static Card choice(String id, String subject, String topic, String prompt, List<String> choices, int answer) {
        return new Card(id, subject, topic, prompt, choices, answer, null, true);
    }

    public static Card typed(String id, String subject, String topic, String prompt, List<String> accepted) {
        return new Card(id, subject, topic, prompt, null, 0, accepted, true);
    }

    public boolean isTyped() {
        return choices.isEmpty();
    }

    public String rightChoice() {
        return isTyped() ? null : choices.get(answer);
    }

    /** The answer to show after a wrong try: the right choice, or the first accepted typed answer. */
    public String shownAnswer() {
        return isTyped() ? (typed.isEmpty() ? "" : typed.get(0)) : rightChoice();
    }

    public Card withApproved(boolean value) {
        return new Card(id, subject, topic, prompt, choices, answer, typed, value, image, note);
    }

    public Card withId(String newId) {
        return new Card(newId, subject, topic, prompt, choices, answer, typed, approved, image, note);
    }

    public boolean hasImage() {
        return image != null;
    }

    /** Problems that stop this card from being used. Empty when the card is fine. */
    public List<String> problems(int promptMax) {
        List<String> out = new ArrayList<>();
        if (id == null || id.isBlank()) out.add("missing id");
        if (subject == null || subject.isBlank()) out.add("missing subject");
        if (prompt == null || prompt.isBlank()) out.add("missing prompt");
        else if (prompt.length() > promptMax) out.add("prompt over " + promptMax + " characters");
        if (isTyped()) {
            if (typed.isEmpty()) out.add("no choices and no typed answers");
            for (String t : typed) {
                if (t == null || t.isBlank()) out.add("empty typed answer");
                else if (t.length() > TYPED_MAX) out.add("typed answer over " + TYPED_MAX + " characters");
            }
        } else {
            if (choices.size() < 2 || choices.size() > 4) out.add("needs 2 to 4 choices");
            for (String c : choices) {
                if (c == null || c.isBlank()) out.add("empty choice");
                else if (c.length() > CHOICE_MAX) out.add("choice over " + CHOICE_MAX + " characters");
            }
            if (answer < 0 || answer >= choices.size()) out.add("answer index out of range");
        }
        if (note != null && note.length() > NOTE_MAX) out.add("note over " + NOTE_MAX + " characters");
        return out;
    }

    public List<String> problems() {
        return problems(PROMPT_MAX);
    }
}
