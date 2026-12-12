package dev.recall.core;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * Keeps typed answers out of chat. While a typed card is up, nothing may be sent as chat or a
 * command. After it closes, any outgoing message that contains a recent typed answer is blocked
 * too. The mod's network mixin asks {@link #allows(String)} before every chat message or command.
 */
public final class ChatGuard {
    public static final long MEMORY_MS = 60_000;

    private boolean typedCardOpen;
    private final ArrayDeque<String[]> recent = new ArrayDeque<>();

    public synchronized void typedCardOpened() {
        typedCardOpen = true;
    }

    /** Call when the typed card closes, with whatever was typed. */
    public synchronized void typedCardClosed(String typed, long now) {
        typedCardOpen = false;
        String t = norm(typed);
        if (t.length() >= 2) recent.addLast(new String[]{t, Long.toString(now)});
        while (recent.size() > 8) recent.removeFirst();
    }

    public synchronized boolean typedCardOpen() {
        return typedCardOpen;
    }

    public synchronized boolean allows(String outgoing, long now) {
        if (typedCardOpen) return false;
        String o = norm(outgoing);
        recent.removeIf(e -> now - Long.parseLong(e[1]) > MEMORY_MS);
        for (String[] e : recent) if (o.contains(e[0])) return false;
        return true;
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }
}
