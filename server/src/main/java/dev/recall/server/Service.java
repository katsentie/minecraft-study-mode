package dev.recall.server;

import dev.recall.core.Card;
import dev.recall.core.CsvExport;
import dev.recall.core.DeathEvent;
import dev.recall.core.DeckIO;
import dev.recall.core.Holdout;
import dev.recall.core.Importer;
import dev.recall.core.Protocol;
import dev.recall.core.AutoGrader;
import dev.recall.core.Study;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** Everything the server does, without the HTTP part. Methods lock on this object. */
final class Service {
    static final Duration GRADE_TIMEOUT = Duration.ofSeconds(4);
    static final Duration ASK_TIMEOUT = Duration.ofSeconds(120);
    static final List<String> SAMPLES = List.of("sample-deck.json");

    final Path dataDir;
    final Path decksDir;
    final Path exportDir;
    final Study study;
    private volatile Ai ai;
    /** Goes up whenever cards or pictures change, so the game can refresh what it shows. */
    private volatile long revision;
    private long imagesStamp;
    private final boolean detectAi;
    private final Clock clock;

    interface Clock {
        long now();
    }

    Service(Path dataDir, boolean detectAi, Clock clock) throws IOException {
        this.dataDir = dataDir;
        this.decksDir = dataDir.resolve("decks");
        this.exportDir = dataDir.resolve("export");
        this.detectAi = detectAi;
        this.clock = clock;
        Files.createDirectories(decksDir);
        Files.createDirectories(dataDir.resolve("images"));
        Path state = dataDir.resolve("state.json");
        Study.Data data = Files.isRegularFile(state)
                ? DeckIO.GSON.fromJson(Files.readString(state), Study.Data.class)
                : new Study.Data();
        this.study = new Study(data);
        if (!data.samplesAdded && data.cards.isEmpty() && isEmpty(decksDir)) copySamples();
        data.samplesAdded = true;
        backfillRecords();
        scanDecks();
        save();
        redetectAi();
    }

    private static boolean isEmpty(Path dir) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.findAny().isEmpty();
        }
    }

    private void copySamples() throws IOException {
        for (String name : SAMPLES) {
            try (InputStream in = Service.class.getResourceAsStream("/samples/" + name)) {
                if (in != null) Files.copy(in, decksDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    synchronized void save() throws IOException {
        Path tmp = dataDir.resolve("state.json.tmp");
        Files.writeString(tmp, DeckIO.GSON.toJson(study.data));
        Files.move(tmp, dataDir.resolve("state.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // ---- AI ----

    void redetectAi() {
        if (detectAi) ai = AiDetector.detect(dataDir, study.data.settings.model);
    }

    void setAi(Ai ai) {
        this.ai = ai;
    }

    Protocol.AiInfo aiInfo() {
        Protocol.AiInfo i = new Protocol.AiInfo();
        Ai a = ai;
        i.found = a == null ? null : a.name();
        i.model = study.data.settings.model;
        i.aiGrading = a != null && "ai".equals(study.data.settings.grading);
        if (a == null && AiDetector.signInNeeded != null) i.signIn = "Claude Code";
        return i;
    }

    /** Opens a window that signs Claude Code in (the person finishes it in their browser). */
    boolean signIn() {
        Path exe = AiDetector.signInNeeded;
        if (exe == null) return false;
        try {
            ClaudeCodeAi.startSignIn(exe);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    // ---- cards ----

    /** Seconds a card may take on this server: the usual respawn pause, capped by the max hold setting. */
    synchronized double available(String server) {
        return Math.min(study.data.stats.pause(server), study.data.settings.maxHoldSeconds);
    }

    synchronized Optional<Protocol.NextCard> next(double seconds, String session) {
        return study.next(seconds, clock.now(), session);
    }

    synchronized List<Protocol.NextCard> queue(double seconds, String session, int count) {
        return study.queue(seconds, clock.now(), session, count);
    }

    synchronized Protocol.Result result(Protocol.Result r) throws IOException {
        if (r.time == 0) r.time = clock.now();
        Protocol.Result out = study.result(r, clock.now());
        save();
        return out;
    }

    synchronized void death(Protocol.Death d) throws IOException {
        study.death(new DeathEvent(d.session, d.time == 0 ? clock.now() : d.time, d.server, d.pauseSeconds, d.cardShown));
        save();
    }

    Protocol.GradeResponse grade(Protocol.GradeRequest g) {
        Card card;
        boolean useAi;
        synchronized (this) {
            card = study.card(g.cardId);
            useAi = "ai".equals(study.data.settings.grading);
        }
        Protocol.GradeResponse res = new Protocol.GradeResponse();
        if (card == null || !card.isTyped()) {
            res.right = false;
            res.by = "auto";
            return res;
        }
        res.accepted = card.shownAnswer();
        // A match is right straight away; the AI only looks at answers Auto would mark wrong.
        if (AutoGrader.isRight(g.answer, card.typed())) {
            res.right = true;
            res.by = "auto";
            return res;
        }
        Ai a = ai;
        if (useAi && a != null) {
            try {
                Boolean right = Prompts.parseGrade(a.grade(Prompts.GRADE_SYSTEM, Prompts.gradeUser(card, g.answer), a.gradeTimeout()));
                if (right != null) {
                    res.right = right;
                    res.by = "ai";
                    return res;
                }
            } catch (Exception ignored) {
                // Too slow or failed: Auto decides.
            }
        }
        res.right = AutoGrader.isRight(g.answer, card.typed());
        res.by = "auto";
        return res;
    }

    // ---- editing ----

    synchronized List<Card> cards() {
        return List.copyOf(study.data.cards);
    }

    /** Saves a card from the editor. Returns the problems, or an empty list when it was saved. */
    long revision() {
        return revision;
    }

    private void changed() {
        revision++;
    }

    /** Called every couple of seconds: picks up edited deck files and pictures. */
    synchronized void watch() throws IOException {
        scanDecks();
        long stamp = 0;
        Path images = dataDir.resolve("images");
        if (Files.isDirectory(images)) {
            try (Stream<Path> s = Files.list(images)) {
                for (Path p : (Iterable<Path>) s::iterator) stamp = stamp * 31 + Files.getLastModifiedTime(p).toMillis() + p.getFileName().hashCode();
            }
        }
        if (stamp != imagesStamp) {
            imagesStamp = stamp;
            changed();
        }
    }

    synchronized List<String> saveCard(Card c) throws IOException {
        if (c.id() == null || c.id().isBlank()) {
            c = new Card("edit-" + clock.now(), c.subject(), c.topic(), c.prompt(), c.choices(), c.answer(),
                    c.typed(), true, c.image(), c.note());
        }
        List<String> problems = c.problems(Card.IMPORTED_PROMPT_MAX);
        if (!problems.isEmpty()) return problems;
        study.saveCard(c.withApproved(true), clock.now());
        save();
        changed();
        return List.of();
    }

    synchronized boolean deleteCard(String id) throws IOException {
        boolean ok = study.deleteCard(id);
        if (ok) {
            for (Study.DeckFile f : study.data.deckFiles.values()) f.ids.remove(id);
            save();
            changed();
        }
        return ok;
    }

    // ---- import ----

    Protocol.ImportResponse importCards(Protocol.ImportRequest req) {
        Protocol.ImportResponse res = new Protocol.ImportResponse();
        try {
            List<Card> cards;
            String subjectGuess;
            if (req.link != null && !req.link.isBlank()) {
                LinkFetcher.Download d = LinkFetcher.fetch(req.link);
                subjectGuess = baseName(d.fileName());
                cards = cardsFromBytes(d.body(), d.fileName(), subject(req, subjectGuess), res);
            } else if (req.path != null && !req.path.isBlank()) {
                Path p = decksDir.resolve(req.path).normalize();
                if (!p.startsWith(decksDir) || !Files.isRegularFile(p)) {
                    res.error = "Put the file in the decks folder first.";
                    return res;
                }
                subjectGuess = baseName(p.getFileName().toString());
                cards = cardsFromBytes(Files.readAllBytes(p), p.getFileName().toString(), subject(req, subjectGuess), res);
            } else if (req.text != null && !req.text.isBlank()) {
                cards = cardsFromText(req.text, subject(req, null), res);
            } else {
                res.error = "Paste a set or a link first.";
                return res;
            }
            res.found = cards.size();
            if (cards.isEmpty() && res.error == null) res.error = "No cards found. Put one card per line, like \"term, definition\".";
            if (req.add && !cards.isEmpty()) {
                synchronized (this) {
                    res.added = study.addCards(cards, clock.now());
                    save();
                    changed();
                }
            }
        } catch (LinkFetcher.Refused r) {
            res.error = r.getMessage();
        } catch (Exception e) {
            res.error = e.getMessage() == null ? "That couldn't be read." : e.getMessage();
        }
        return res;
    }

    private List<Card> cardsFromBytes(byte[] body, String fileName, String subject, Protocol.ImportResponse res) throws Exception {
        String lower = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        boolean zip = body.length > 4 && body[0] == 'P' && body[1] == 'K';
        if (lower.endsWith(".apkg") || zip) {
            res.format = "ANKI";
            return pairsToCards(ApkgReader.read(body), subject, res);
        }
        return cardsFromText(new String(body, StandardCharsets.UTF_8), subject, res);
    }

    private List<Card> cardsFromText(String text, String subject, Protocol.ImportResponse res) {
        String t = text.strip();
        if (t.startsWith("[") || t.startsWith("{")) {
            res.format = "JSON";
            DeckIO.Loaded l = DeckIO.read(t, Card.PROMPT_MAX);
            res.notes.addAll(l.problems());
            res.subject = l.cards().isEmpty() ? subject : l.cards().get(0).subject();
            return l.cards();
        }
        Importer.Parsed parsed = Importer.parse(text);
        res.format = parsed.format().name();
        if (parsed.skippedLines() > 0) res.notes.add(parsed.skippedLines() + " lines didn't look like cards.");
        return pairsToCards(parsed.pairs(), subject, res);
    }

    private List<Card> pairsToCards(List<Importer.Pair> pairs, String subject, Protocol.ImportResponse res) {
        String name = uniqueSubject(subject);
        res.subject = name;
        Importer.Result r = Importer.toCards(pairs, name, uniquePrefix(Importer.slug(name)));
        res.notes.addAll(r.notes());
        return r.cards();
    }

    private String subject(Protocol.ImportRequest req, String guess) {
        if (req.subject != null && !req.subject.isBlank()) return req.subject.strip();
        return guess != null && !guess.isBlank() ? guess : "Set";
    }

    private synchronized String uniqueSubject(String subject) {
        if (!study.hasSubject(subject)) return subject;
        for (int i = 2; ; i++) if (!study.hasSubject(subject + " " + i)) return subject + " " + i;
    }

    private synchronized String uniquePrefix(String prefix) {
        String p = prefix;
        for (int i = 2; hasPrefix(p); i++) p = prefix + i;
        return p;
    }

    private boolean hasPrefix(String prefix) {
        for (Card c : study.data.cards) if (c.id().startsWith(prefix + "-")) return true;
        return false;
    }

    static String baseName(String fileName) {
        if (fileName == null || fileName.isBlank()) return null;
        String n = fileName.replaceAll("\\.[A-Za-z0-9]+$", "").replace('_', ' ').replace('-', ' ').strip();
        return n.isEmpty() ? null : Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /**
     * Imports files in the decks folder that are new or changed since last time. A changed file
     * replaces the cards it put in before: cards with the same question keep their progress, new
     * ones are added, and ones taken out of the file are removed.
     */
    synchronized List<String> scanDecks() throws IOException {
        List<String> notes = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> s = Files.list(decksDir)) {
            files = s.filter(Files::isRegularFile).sorted().toList();
        }
        boolean any = false;
        for (Path f : files) {
            String name = f.getFileName().toString();
            String lower = name.toLowerCase(Locale.ROOT);
            if (!(lower.endsWith(".json") || lower.endsWith(".csv") || lower.endsWith(".txt") || lower.endsWith(".tsv") || lower.endsWith(".apkg"))) continue;
            long mtime = Files.getLastModifiedTime(f).toMillis();
            Long seen = study.data.importedFiles.get(name);
            if (seen != null && seen == mtime) continue;
            String note;
            try {
                note = importFile(f);
            } catch (Exception e) {
                // Often a file caught half-saved; it's read again once it changes.
                note = e.getMessage() == null ? "couldn't be read" : e.getMessage();
            }
            study.data.importedFiles.put(name, mtime);
            notes.add(name + ": " + note);
            any = true;
        }
        // A deck file that was deleted takes its cards with it.
        for (String name : new ArrayList<>(study.data.deckFiles.keySet())) {
            if (Files.exists(decksDir.resolve(name))) continue;
            Study.DeckFile rec = study.data.deckFiles.remove(name);
            int removed = 0;
            for (String id : rec.ids) if (study.deleteCard(id)) removed++;
            study.data.importedFiles.remove(name);
            notes.add(name + ": deleted, " + removed + " cards removed");
            any = true;
        }
        if (any) {
            save();
            changed();
        }
        return notes;
    }

    /**
     * Files imported before deck files were tracked get a record of their cards now, while the
     * file is still there, so deleting or editing the file later works on them too.
     */
    private void backfillRecords() {
        for (String name : study.data.importedFiles.keySet()) {
            if (study.data.deckFiles.containsKey(name)) continue;
            Path f = decksDir.resolve(name);
            try {
                String text;
                if (Files.isRegularFile(f)) {
                    text = Files.readString(f).strip();
                } else if (SAMPLES.contains(name)) {
                    // The sample deck was already deleted: its cards are known from the copy in the jar.
                    try (InputStream in = Service.class.getResourceAsStream("/samples/" + name)) {
                        if (in == null) continue;
                        text = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
                    }
                } else {
                    continue;
                }
                if (text.startsWith("\uFEFF")) text = text.substring(1);
                boolean json = text.startsWith("[") || text.startsWith("{");
                Study.DeckFile rec = legacyRecord(name, false);
                if (json) {
                    rec = new Study.DeckFile();
                    for (Card c : DeckIO.read(text, Card.PROMPT_MAX).cards()) if (study.card(c.id()) != null) rec.ids.add(c.id());
                }
                study.data.deckFiles.put(name, rec);
            } catch (Exception ignored) {
                // A file that can't be read keeps working the old way.
            }
        }
    }

    private String importFile(Path f) throws Exception {
        String name = f.getFileName().toString();
        byte[] body = Files.readAllBytes(f);
        String lower = name.toLowerCase(Locale.ROOT);
        boolean zip = body.length > 4 && body[0] == 'P' && body[1] == 'K';
        String text = zip ? "" : new String(body, StandardCharsets.UTF_8).strip();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        boolean json = !zip && (text.startsWith("[") || text.startsWith("{"));

        Study.DeckFile rec = study.data.deckFiles.get(name);
        if (rec == null && study.data.importedFiles.containsKey(name)) rec = legacyRecord(name, json);
        boolean first = rec == null;
        if (first) rec = new Study.DeckFile();

        List<Card> cards;
        List<String> notes = new ArrayList<>();
        if (json) {
            DeckIO.Loaded l = DeckIO.read(text, Card.PROMPT_MAX);
            notes.addAll(l.problems());
            cards = l.cards();
        } else {
            List<Importer.Pair> pairs = lower.endsWith(".apkg") || zip ? ApkgReader.read(body) : Importer.parse(text).pairs();
            if (first) {
                String guess = baseName(name);
                rec.subject = uniqueSubject(guess == null ? "Set" : guess);
                rec.prefix = uniquePrefix(Importer.slug(rec.subject));
            }
            Importer.Result r = Importer.toCards(pairs, rec.subject, rec.prefix);
            notes.addAll(r.notes());
            cards = keepIds(r.cards(), rec.ids);
        }

        List<String> newIds = new ArrayList<>();
        for (Card c : cards) newIds.add(c.id());
        int removed = 0;
        for (String old : rec.ids) {
            if (!newIds.contains(old) && study.deleteCard(old)) removed++;
        }
        int added = study.addCards(cards, clock.now());
        rec.ids = newIds;
        study.data.deckFiles.put(name, rec);
        String out = first ? added + " cards" : cards.size() + " cards (" + added + " new, " + removed + " removed)";
        if (!notes.isEmpty()) out += "; " + notes.get(0);
        return out;
    }

    /**
     * Gives re-imported text cards the id of the old card with the same question, so progress
     * stays with the question even when lines move. New questions get ids no other card has.
     */
    private List<Card> keepIds(List<Card> cards, List<String> oldIds) {
        java.util.Map<String, String> byPrompt = new java.util.HashMap<>();
        for (String id : oldIds) {
            Card c = study.card(id);
            if (c != null) byPrompt.putIfAbsent(promptKey(c.prompt()), id);
        }
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (Card c : study.data.cards) taken.add(c.id());
        java.util.Set<String> used = new java.util.HashSet<>();
        List<Card> out = new ArrayList<>();
        for (Card c : cards) {
            String id = byPrompt.remove(promptKey(c.prompt()));
            if (id == null) {
                id = c.id();
                for (int i = 2; taken.contains(id) || used.contains(id); i++) id = c.id() + "-" + i;
            }
            used.add(id);
            out.add(c.withId(id));
        }
        return out;
    }

    private static String promptKey(String prompt) {
        return prompt == null ? "" : prompt.strip().toLowerCase(Locale.ROOT);
    }

    /** Files imported before deck files were tracked: find the cards they made. */
    private Study.DeckFile legacyRecord(String name, boolean json) {
        Study.DeckFile rec = new Study.DeckFile();
        if (json) return rec; // ids come from the file itself; nothing to remove
        String guess = baseName(name);
        rec.subject = guess == null ? "Set" : guess;
        rec.prefix = Importer.slug(rec.subject);
        for (Card c : study.data.cards) {
            if (c.subject().equals(rec.subject) && c.id().startsWith(rec.prefix + "-")) rec.ids.add(c.id());
        }
        return rec;
    }

    // ---- AI drafting ----

    Protocol.AskResponse ask(String text) {
        Protocol.AskResponse res = new Protocol.AskResponse();
        Ai a = ai;
        if (a == null) {
            res.error = "No AI found.";
            return res;
        }
        try {
            String reply = a.complete(Prompts.ASK_SYSTEM, text, ASK_TIMEOUT);
            Prompts.AskReply parsed = Prompts.parseAsk(reply, "draft-" + clock.now());
            synchronized (this) {
                study.addPending(parsed.drafts());
                save();
            }
            res.reply = parsed.text();
            res.drafted = parsed.drafts().size();
        } catch (Exception e) {
            res.error = e.getMessage() == null ? "The AI didn't answer." : e.getMessage();
        }
        return res;
    }

    synchronized List<Card> pending() {
        return List.copyOf(study.data.pending);
    }

    synchronized boolean pendingAction(Protocol.PendingAction a) throws IOException {
        boolean ok = "approve".equals(a.action) ? study.approve(a.id, clock.now()) : study.drop(a.id);
        save();
        changed();
        return ok;
    }

    // ---- book, settings, export, quiz ----

    synchronized Protocol.Book book() {
        Protocol.Book b = study.book(clock.now());
        Ai a = ai;
        b.ai = a == null ? null : a.name();
        return b;
    }

    synchronized Protocol.Settings settings() {
        return study.data.settings;
    }

    void updateSettings(Protocol.Settings s) throws IOException {
        boolean modelChanged;
        synchronized (this) {
            modelChanged = !s.model.equals(study.data.settings.model);
            study.data.settings = s;
            save();
        }
        if (modelChanged) redetectAi();
    }

    synchronized List<String> export() throws IOException {
        Files.createDirectories(exportDir);
        Path reviews = exportDir.resolve("reviews.csv");
        Path deaths = exportDir.resolve("deaths-per-session.csv");
        Files.writeString(reviews, CsvExport.reviews(study.data.log));
        Files.writeString(deaths, CsvExport.deathsPerSession(study.data.deaths, study.data.log));
        return List.of(reviews.toString(), deaths.toString());
    }

    synchronized List<Card> quiz() {
        Holdout.Quiz q = study.quiz(clock.now(), 5);
        if (q.isEmpty()) return List.of();
        List<Card> all = new ArrayList<>(q.heldOut());
        all.addAll(q.reviewed());
        java.util.Collections.shuffle(all, new java.util.Random(clock.now()));
        return all;
    }
}
