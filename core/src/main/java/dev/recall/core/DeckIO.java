package dev.recall.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** Reads and writes card JSON: either an array of cards or {"cards": [...]}. */
public final class DeckIO {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private DeckIO() {
    }

    public record Loaded(List<Card> cards, List<String> problems) {
    }

    public static Loaded read(String json, int promptMax) {
        JsonElement root = JsonParser.parseString(json);
        JsonArray arr;
        if (root.isJsonArray()) arr = root.getAsJsonArray();
        else if (root.isJsonObject() && root.getAsJsonObject().has("cards")) arr = root.getAsJsonObject().getAsJsonArray("cards");
        else if (root.isJsonObject()) {
            arr = new JsonArray();
            arr.add(root);
        } else throw new IllegalArgumentException("not a card list");
        List<Card> cards = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            if (!o.has("approved")) o.addProperty("approved", true);
            Card c = GSON.fromJson(o, Card.class);
            c = new Card(c.id(), c.subject(), c.topic(), c.prompt(), c.choices(), c.answer(), c.typed(), c.approved(), c.image(), c.note());
            List<String> p = c.problems(promptMax);
            if (p.isEmpty()) cards.add(c);
            else problems.add((c.id() == null ? "card" : c.id()) + ": " + String.join(", ", p));
        }
        return new Loaded(cards, problems);
    }

    public static String write(List<Card> cards) {
        JsonObject root = new JsonObject();
        JsonArray arr = new JsonArray();
        for (Card c : cards) {
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id());
            o.addProperty("subject", c.subject());
            o.addProperty("topic", c.topic());
            o.addProperty("prompt", c.prompt());
            if (c.isTyped()) {
                o.add("typed", GSON.toJsonTree(c.typed()));
            } else {
                o.add("choices", GSON.toJsonTree(c.choices()));
                o.addProperty("answer", c.answer());
            }
            o.addProperty("approved", c.approved());
            if (c.image() != null) o.addProperty("image", c.image());
            if (c.note() != null) o.addProperty("note", c.note());
            arr.add(o);
        }
        root.add("cards", arr);
        return GSON.toJson(root);
    }
}
