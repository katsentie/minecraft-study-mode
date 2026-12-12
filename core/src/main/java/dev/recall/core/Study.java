package dev.recall.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The study engine: cards, FSRS state, logs and the pick-next logic. The server owns one of
 * these and saves {@link Data} as JSON. Not thread safe; callers lock.
 */
public final class Study {
    /** Everything that is saved between runs. */
    public static final class Data {
        public List<Card> cards = new ArrayList<>();
        public List<Card> pending = new ArrayList<>();
        public Map<String, CardState> states = new HashMap<>();
        public Map<String, Long> addedAt = new HashMap<>();
        public Set<String> quizzed = new HashSet<>();
        /** Files from the decks folder already imported, with their last-modified time. */
        public Map<String, Long> importedFiles = new HashMap<>();
        /** What each deck file put in, so an edited file replaces its own cards and nothing else. */
        public Map<String, DeckFile> deckFiles = new HashMap<>();
        /** The sample deck was put in once; it never comes back after you delete it. */
        public boolean samplesAdded;
        public List<ReviewEntry> log = new ArrayList<>();
        public List<DeathEvent> deaths = new ArrayList<>();
        public AnswerStats stats = new AnswerStats();
        public Protocol.Settings settings = new Protocol.Settings();
    }

    /** One file in the decks folder: the subject and id prefix it got, and the cards it holds. */
    public static final class DeckFile {
        public String subject;
        public String prefix;
        public List<String> ids = new ArrayList<>();
    }

    /** Per game session: last subject shown and confident mistakes waiting to come back. */
    private static final class Session {
        String lastSubject;
        int shown;
        final Map<String, Integer> relearn = new LinkedHashMap<>();
    }

    /** A confident mistake comes back after this many other cards in the same session. */
    public static final int RELEARN_GAP = 3;

    public final Data data;
    private final Fsrs fsrs = new Fsrs();
    private final Selector selector = new Selector(fsrs);
    private final Map<String, Session> sessions = new HashMap<>();

    public Study(Data data) {
        this.data = data;
    }

    public Study() {
        this(new Data());
    }

    public Fsrs fsrs() {
        return fsrs;
    }

    // ---- cards ----

    public Card card(String id) {
        for (Card c : data.cards) if (c.id().equals(id)) return c;
        return null;
    }

    /** Adds or replaces cards by id. Returns how many were new. */
    public int addCards(List<Card> cards, long now) {
        int added = 0;
        for (Card c : cards) {
            boolean replaced = false;
            for (int i = 0; i < data.cards.size(); i++) {
                if (data.cards.get(i).id().equals(c.id())) {
                    data.cards.set(i, c);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                data.cards.add(c);
                data.addedAt.putIfAbsent(c.id(), now);
                added++;
            }
        }
        return added;
    }

    /**
     * Saves an edited (or new) card. A card whose question or answers changed keeps its progress;
     * delete and re-add it to start over.
     */
    public void saveCard(Card c, long now) {
        addCards(List.of(c), now);
    }

    /** Removes a card and everything learned about it. Its review log stays for the export. */
    public boolean deleteCard(String id) {
        boolean removed = data.cards.removeIf(c -> c.id().equals(id));
        if (removed) {
            data.states.remove(id);
            data.addedAt.remove(id);
        }
        return removed;
    }

    public boolean hasSubject(String subject) {
        for (Card c : data.cards) if (c.subject().equalsIgnoreCase(subject)) return true;
        return false;
    }

    // ---- drafts ----

    public void addPending(List<Card> drafts) {
        for (Card c : drafts) data.pending.add(c.withApproved(false));
    }

    public boolean approve(String id, long now) {
        for (int i = 0; i < data.pending.size(); i++) {
            Card c = data.pending.get(i);
            if (c.id().equals(id)) {
                data.pending.remove(i);
                addCards(List.of(c.withApproved(true)), now);
                return true;
            }
        }
        return false;
    }

    public boolean drop(String id) {
        return data.pending.removeIf(c -> c.id().equals(id));
    }

    // ---- picking ----

    private Session session(String id) {
        return sessions.computeIfAbsent(id == null ? "" : id, k -> new Session());
    }

    /** The best card that fits in {@code seconds}, or nothing. Held-back cards never show in game. */
    public Optional<Protocol.NextCard> next(double seconds, long now, String sessionId) {
        List<Protocol.NextCard> q = queue(seconds, now, sessionId, 1);
        return q.isEmpty() ? Optional.empty() : Optional.of(q.get(0));
    }

    /**
     * The next few cards in order, for the mod's offline cache. Each pick assumes the ones before
     * it were shown, so subjects stay mixed down the queue.
     */
    public List<Protocol.NextCard> queue(double seconds, long now, String sessionId, int count) {
        Session s = session(sessionId);
        Set<String> ready = new HashSet<>();
        s.relearn.forEach((id, at) -> {
            if (s.shown - at >= RELEARN_GAP) ready.add(id);
        });
        Set<String> excluded = new HashSet<>();
        for (Card c : data.cards) {
            // Held-back cards never show in game; paused subjects wait until they're turned back on.
            if (Holdout.heldOut(c.id()) || data.settings.paused(c.subject())) excluded.add(c.id());
        }
        List<Protocol.NextCard> out = new ArrayList<>();
        String last = s.lastSubject;
        while (out.size() < count) {
            Optional<Card> pick = selector.pick(data.cards, data.states, data.stats, seconds, now, last, ready, excluded);
            if (pick.isEmpty()) break;
            Card c = pick.get();
            Protocol.NextCard n = describe(c, now);
            n.limitSeconds = seconds;
            out.add(n);
            excluded.add(c.id());
            last = c.subject();
        }
        return out;
    }

    public Protocol.NextCard describe(Card c, long now) {
        Protocol.NextCard n = new Protocol.NextCard();
        // Asked at its current step: easy choices while it's new, typed once you know it.
        int step = Ramp.step(c, data.states.get(c.id()));
        Card shown = Ramp.present(c, step, data.cards, new java.util.Random(now ^ c.id().hashCode()));
        n.card = shown;
        n.step = shown == c ? Ramp.lastStep(c) : step;
        n.lastStep = Ramp.lastStep(c);
        n.halfHearts = Hearts.halfHearts(data.states.get(c.id()));
        n.halfFood = halfFood(now);
        n.level = level();
        n.answerSeconds = data.stats.answerSeconds(shown);
        return n;
    }

    /** Records one answer. Skips leave the card due and change nothing else. */
    public Protocol.Result result(Protocol.Result r, long now) {
        ReviewEntry e = r.toEntry();
        data.log.add(e);
        Card card = card(r.cardId);
        if (card == null) return r;
        if ("quiz".equals(r.kind)) {
            // Quiz answers are only logged, so they don't change the experiment.
            data.quizzed.add(card.id());
            r.halfHearts = Hearts.halfHearts(data.states.get(card.id()));
            return r;
        }
        Session s = session(r.session);
        s.shown++;
        s.lastSubject = card.subject();
        if (r.skipped) {
            r.halfHearts = Hearts.halfHearts(data.states.get(card.id()));
            return r;
        }
        CardState before = data.states.get(card.id());
        int shownStep = r.step >= 0 ? Math.min(r.step, Ramp.lastStep(card)) : Ramp.lastStep(card);
        // A typed card asked as choices is timed and rated like a choice card.
        Card asShown = Ramp.timedAs(card, shownStep);
        boolean confidentMistake = !r.right && data.stats.confidentMistake(asShown, r.answerSeconds);
        Rating rating = Ramp.cap(card, shownStep, data.stats.ratingFor(asShown, r.right, r.answerSeconds));
        data.stats.recordAnswer(asShown, r.answerSeconds);
        CardState after = fsrs.review(before, rating, now);
        after.step = Ramp.after(card, shownStep, r.right);
        if (confidentMistake) {
            // Back later this session, and again by the next day at the latest.
            s.relearn.put(card.id(), s.shown);
            after.due = Math.min(after.due, now + Fsrs.DAY_MS);
        } else {
            s.relearn.remove(card.id());
        }
        int hh = Hearts.halfHearts(after);
        after.ticked = Hearts.ticked(before != null && before.ticked, hh);
        data.states.put(card.id(), after);
        r.halfHearts = hh;
        r.halfFood = halfFood(now);
        return r;
    }

    public void death(DeathEvent d) {
        data.deaths.add(d);
        if (d.pauseSeconds() > 0) data.stats.recordPause(d.server(), d.pauseSeconds());
    }

    // ---- HUD numbers ----

    /** Mastered count: cards at full hearts. Shown as the XP level. */
    public int level() {
        int n = 0;
        for (Card c : data.cards) if (Hearts.halfHearts(data.states.get(c.id())) >= Hearts.FULL) n++;
        return n;
    }

    public int dueCount(long now) {
        int n = 0;
        for (Card c : data.cards) {
            CardState st = data.states.get(c.id());
            if (c.approved() && st != null && st.due <= now && !Holdout.heldOut(c.id())) n++;
        }
        return n;
    }

    public int reviewedToday(long now) {
        long dayStart = now - Math.floorMod(now, Fsrs.DAY_MS);
        Set<String> ids = new HashSet<>();
        for (ReviewEntry e : data.log) if (e.time() >= dayStart && !e.skipped()) ids.add(e.cardId());
        return ids.size();
    }

    /** Progress on every card you're studying (approved, not paused). */
    public int halfFood(long now) {
        double total = 0;
        int n = 0;
        for (Card c : data.cards) {
            if (!c.approved() || Holdout.heldOut(c.id()) || data.settings.paused(c.subject())) continue;
            total += Hunger.cardProgress(c, data.states.get(c.id()));
            n++;
        }
        return Hunger.halfFood(total, n);
    }

    // ---- book ----

    public Protocol.Book book(long now) {
        Protocol.Book b = new Protocol.Book();
        Map<String, Protocol.Subject> subjects = new LinkedHashMap<>();
        Map<String, Protocol.Topic> topics = new LinkedHashMap<>();
        for (Card c : data.cards) {
            if (!c.approved()) continue;
            Protocol.Subject s = subjects.computeIfAbsent(c.subject(), k -> {
                Protocol.Subject n = new Protocol.Subject();
                n.name = k;
                return n;
            });
            Protocol.Topic t = topics.computeIfAbsent(c.subject() + "\u0000" + c.topic(), k -> {
                Protocol.Topic n = new Protocol.Topic();
                n.name = c.topic();
                s.topics.add(n);
                return n;
            });
            CardState st = data.states.get(c.id());
            Protocol.Item item = new Protocol.Item();
            item.id = c.id();
            item.prompt = c.prompt();
            item.answer = c.shownAnswer();
            item.halfHearts = Hearts.halfHearts(st);
            item.ticked = st != null && st.ticked;
            item.note = c.note();
            item.image = c.image();
            item.due = st == null ? 0 : st.due;
            item.step = Ramp.step(c, st);
            item.lastStep = Ramp.lastStep(c);
            for (ReviewEntry e : data.log) {
                if (!e.cardId().equals(c.id()) || e.skipped()) continue;
                item.reviews++;
                if (e.right()) item.right++;
            }
            t.items.add(item);

            b.total++;
            if (item.halfHearts >= Hearts.FULL) continue;
            if (st == null) b.fresh++;
            else b.learning++;
        }
        b.subjects.addAll(subjects.values());
        b.pending = data.pending.size();
        b.level = level();
        b.halfFood = halfFood(now);
        b.due = dueCount(now);
        b.reviewedToday = reviewedToday(now);
        long dayStart = now - Math.floorMod(now, Fsrs.DAY_MS);
        for (ReviewEntry e : data.log) if (e.time() >= dayStart && !e.skipped() && e.right()) b.rightToday++;
        b.streakDays = streakDays(now);
        return b;
    }

    /** Days in a row, ending today or yesterday, with at least one answered card. */
    public int streakDays(long now) {
        Set<Long> days = new HashSet<>();
        for (ReviewEntry e : data.log) if (!e.skipped()) days.add(Math.floorDiv(e.time(), Fsrs.DAY_MS));
        long day = Math.floorDiv(now, Fsrs.DAY_MS);
        if (!days.contains(day)) day--;
        int n = 0;
        while (days.contains(day)) {
            n++;
            day--;
        }
        return n;
    }

    public Holdout.Quiz quiz(long now, int perGroup) {
        return Holdout.quiz(data.cards, data.addedAt, data.quizzed, now, perGroup, now / Fsrs.DAY_MS);
    }
}
