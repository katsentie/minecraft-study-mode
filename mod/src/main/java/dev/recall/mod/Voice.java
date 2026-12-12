package dev.recall.mod;

import dev.recall.core.Protocol;
import dev.recall.core.Spoken;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Voice answers: while a card is asking, Windows speech recognition listens for the answers it
 * could be (the choices and their slot numbers, or for typed cards the answers in that subject).
 * Keys keep working. Runs voice.ps1 in a PowerShell process that stays up while voice is on.
 */
public final class Voice {
    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    /** Each listen lasts at most this long, then starts again while the card is still up. */
    private static final double LISTEN_SECONDS = 5;
    /** Below this the recognizer isn't sure enough to answer for you. */
    private static final float MIN_CONFIDENCE = 0.55f;
    private static final int MAX_PHRASES = 300;

    private static Process process;
    private static BufferedWriter out;
    private static volatile boolean ready;
    private static boolean failed;
    /** The card a listen is running for, or null. */
    private static CardSession listeningFor;
    private static Map<String, String> phrases = Map.of();

    private Voice() {
    }

    /** True while the mic is listening for this card's answer (for the "Listening" hint). */
    static boolean listening(CardSession s) {
        return s != null && s == listeningFor;
    }

    static void tick(Minecraft mc) {
        Protocol.Settings set = RecallClient.link().settings();
        if (!WINDOWS || !set.enabled || !set.voice()) {
            stop();
            failed = false;
            return;
        }
        if (failed) return;
        if (process == null) start(mc);
        if (!ready || listeningFor != null) return;
        CardSession s = CardSession.current();
        if (s == null || s.phase() != CardSession.Phase.ASKING) return;
        phrases = phrasesFor(s);
        if (phrases.isEmpty()) return;
        double seconds = Math.max(1, Math.min(LISTEN_SECONDS, s.secondsLeft()));
        StringBuilder line = new StringBuilder("LISTEN\t").append(String.format(Locale.ROOT, "%.1f", seconds));
        for (String p : phrases.keySet()) line.append('\t').append(p);
        try {
            out.write(line.toString());
            out.newLine();
            out.flush();
            listeningFor = s;
        } catch (Exception e) {
            fail(mc, "the speech recognizer stopped.");
        }
    }

    /** What can be said, mapped to the answer it means (a slot number as text, or a typed answer). */
    private static Map<String, String> phrasesFor(CardSession s) {
        Map<String, String> map = new LinkedHashMap<>();
        if (!s.typed) {
            for (int i = 0; i < s.slots.size(); i++) {
                for (String f : Spoken.forms(s.slots.get(i))) map.putIfAbsent(f, String.valueOf(i));
            }
            // Or the slot number: "one" is the first slot.
            for (int i = 0; i < s.slots.size() && i < 9; i++) {
                map.putIfAbsent(Spoken.slotWord(i + 1), String.valueOf(i));
                map.putIfAbsent("slot " + Spoken.slotWord(i + 1), String.valueOf(i));
            }
            return map;
        }
        // Typed: the right answers, and every other answer in the subject so a wrong one can be heard too.
        for (String t : s.card.typed()) for (String f : Spoken.forms(t)) map.putIfAbsent(f, t);
        Protocol.Book book = RecallClient.link().lastBook();
        if (book != null) {
            for (Protocol.Subject subject : book.subjects) {
                if (!subject.name.equals(s.card.subject())) continue;
                for (Protocol.Topic topic : subject.topics) {
                    for (Protocol.Item item : topic.items) {
                        if (item.answer == null || map.size() >= MAX_PHRASES) continue;
                        for (String f : Spoken.forms(item.answer)) map.putIfAbsent(f, item.answer);
                    }
                }
            }
        }
        return map;
    }

    private static void start(Minecraft mc) {
        try {
            Path script = RecallClient.link().dataDir().resolve("voice.ps1");
            Files.createDirectories(script.getParent());
            try (InputStream in = Voice.class.getResourceAsStream("/assets/recall/voice.ps1")) {
                if (in == null) throw new IllegalStateException("voice.ps1 is missing from the mod.");
                Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
            }
            process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-File", script.toString()).redirectErrorStream(true).start();
            out = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            Process p = process;
            Thread reader = new Thread(() -> read(mc, p), "Study Mode voice");
            reader.setDaemon(true);
            reader.start();
        } catch (Exception e) {
            fail(mc, "couldn't start the speech recognizer.");
        }
    }

    private static void read(Minecraft mc, Process p) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                String l = line.strip();
                if (l.equals("READY")) {
                    ready = true;
                } else if (l.startsWith("ERROR")) {
                    String why = l.substring(5).strip();
                    mc.execute(() -> fail(mc, why.isEmpty() ? "no microphone found." : why));
                } else if (l.startsWith("HEARD ") || l.equals("NONE")) {
                    mc.execute(() -> heard(l));
                }
            }
        } catch (Exception ignored) {
            // The process ended; tick() starts it again if voice is still on.
        }
        mc.execute(() -> {
            if (process == p) {
                process = null;
                ready = false;
                listeningFor = null;
            }
        });
    }

    private static void heard(String line) {
        CardSession s = listeningFor;
        listeningFor = null;
        if (!line.startsWith("HEARD ") || s == null || s != CardSession.current() || s.phase() != CardSession.Phase.ASKING) return;
        String rest = line.substring(6);
        int space = rest.indexOf(' ');
        if (space < 0) return;
        float confidence;
        try {
            confidence = Float.parseFloat(rest.substring(0, space));
        } catch (NumberFormatException e) {
            return;
        }
        String meaning = phrases.get(rest.substring(space + 1).strip());
        if (meaning == null || confidence < MIN_CONFIDENCE) return;
        if (s.typed) s.sayTyped(meaning);
        else s.pickSlot(Integer.parseInt(meaning));
    }

    private static void fail(Minecraft mc, String why) {
        failed = true;
        stop();
        if (mc.gui != null && mc.gui.hud != null) {
            mc.gui.hud.setOverlayMessage(Component.literal("Voice answers are off: " + why + " Keys still work."), false);
        }
    }

    static void stop() {
        listeningFor = null;
        ready = false;
        if (process != null) {
            process.destroy();
            process = null;
        }
    }
}
