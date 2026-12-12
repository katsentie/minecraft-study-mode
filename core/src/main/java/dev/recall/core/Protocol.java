package dev.recall.core;

import java.util.ArrayList;
import java.util.List;

/** Shapes passed between the mod and the local server as JSON. */
public final class Protocol {
    private Protocol() {
    }

    /** A card to show, with what the HUD needs: its hearts, today's hunger and the mastered count. */
    public static final class NextCard {
        public Card card;
        public int halfHearts;
        public int halfFood;
        public int level;
        public double answerSeconds;
        /** How long the card may stay up: the XP bar drains over this many seconds. */
        public double limitSeconds;
        public String kind;
        /** Difficulty step this card is asked at, and the last step it has (see Ramp). */
        public int step;
        public int lastStep;
    }

    public static final class Result {
        public String cardId;
        public long time;
        public double pauseSeconds;
        public double answerSeconds;
        public String picked;
        public boolean right;
        public boolean skipped;
        public String session;
        public String kind;
        /** Hearts and overall progress after this answer, filled in by the server. */
        public int halfHearts;
        public int halfFood = -1;
        /** The step the card was asked at; -1 if not known (then it counts as the hardest). */
        public int step = -1;

        public ReviewEntry toEntry() {
            return new ReviewEntry(cardId, time, pauseSeconds, answerSeconds, picked, right, skipped, session, kind);
        }
    }

    public static final class Death {
        public String session;
        public long time;
        public String server;
        public double pauseSeconds;
        public boolean cardShown;
    }

    public static final class GradeRequest {
        public String cardId;
        public String answer;
    }

    public static final class GradeResponse {
        public boolean right;
        public String by;
        public String accepted;
    }

    public static final class ImportRequest {
        public String text;
        public String link;
        public String path;
        public String subject;
        /** false: only count the cards ("Add 5"); true: add them. */
        public boolean add;
    }

    public static final class ImportResponse {
        public int found;
        public int added;
        public String subject;
        public String format;
        public List<String> notes = new ArrayList<>();
        public String error;
    }

    public static final class AiInfo {
        public String found;
        public String model;
        public boolean aiGrading;
        /** An AI that is installed but needs signing in first, like "Claude Code"; else null. */
        public String signIn;
    }

    public static final class AskRequest {
        public String text;
    }

    public static final class AskResponse {
        public String reply;
        public int drafted;
        public String error;
    }

    public static final class PendingAction {
        public String id;
        /** "approve" or "drop". */
        public String action;
    }

    public static final class Item {
        public String id;
        public String prompt;
        public String answer;
        public int halfHearts;
        public boolean ticked;
        /** Shown on the card's own page in the book. */
        public String note;
        public String image;
        /** When the card is next due (epoch ms), or 0 if it was never answered. */
        public long due;
        public int reviews;
        public int right;
        public int step;
        public int lastStep;
    }

    public static final class Topic {
        public String name;
        public List<Item> items = new ArrayList<>();
    }

    public static final class Subject {
        public String name;
        public List<Topic> topics = new ArrayList<>();
    }

    public static final class Book {
        public List<Subject> subjects = new ArrayList<>();
        public int pending;
        public String ai;
        public int level;
        public int halfFood;
        /** Progress numbers for the book's first page. */
        public int total;
        public int learning;
        public int fresh;
        public int due;
        public int reviewedToday;
        public int rightToday;
        public int streakDays;
    }

    public static final class CardDelete {
        public String id;
    }

    public static final class Settings {
        public int hudScale = 2;
        public boolean sounds = true;
        public int maxHoldSeconds = 20;
        /** "auto" or "ai". */
        public String grading = "auto";
        public boolean enabled = true;
        public String model = "claude-opus-5-5";
        /** Stay on the card after dying until one is answered right (Esc still leaves). */
        public boolean answerToRespawn = false;
        /**
         * Close a death card when the next round starts (you get teleported far, or leave
         * spectator), for minigames. Off: the card stays until you answer or press Esc.
         */
        public boolean closeOnTeleport = false;
        /** Subjects you've paused: their cards aren't asked until you turn them back on. */
        public java.util.List<String> pausedSubjects = new java.util.ArrayList<>();

        public boolean paused(String subject) {
            return pausedSubjects != null && pausedSubjects.contains(subject);
        }
        /**
         * When questions appear. "pvp": only when you die. "survival": also before a villager
         * trade or a workstation (crafting table, furnace, anvil...) opens, at most every few minutes.
         */
        public String mode = "pvp";
        /** Cards slide in and out; off: they just appear. */
        public boolean animation = true;
        /** "keys" or "voice" (say the answer; keys still work). */
        public String answerBy = "keys";

        public boolean survival() {
            return "survival".equals(mode);
        }

        public boolean voice() {
            return "voice".equals(answerBy);
        }
        /** Book size in screen pixels per book pixel; 0 picks the biggest that fits. */
        public int bookScale = 0;
    }
}
