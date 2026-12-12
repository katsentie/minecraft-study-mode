package dev.recall.server;

import com.sun.net.httpserver.HttpServer;
import dev.recall.core.Card;
import dev.recall.core.Protocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ServiceTest {
    @TempDir
    Path dir;
    long now = 1_800_000_000_000L;

    Service service() throws Exception {
        return new Service(dir, false, () -> now);
    }

    @Test
    void firstRunLoadsSampleDeckAndPicksCards() throws Exception {
        Service s = service();
        assertTrue(s.study.data.cards.size() >= 10, "sample deck should load");
        assertTrue(s.next(30, "s1").isPresent());
        // Restart: state is saved and the sample isn't imported twice.
        int count = s.study.data.cards.size();
        Service again = service();
        assertEquals(count, again.study.data.cards.size());
    }

    @Test
    void deletingADeckFileRemovesItsCardsAndSamplesStayGone() throws Exception {
        Service s = service();
        int samples = s.study.data.cards.size();
        assertTrue(samples > 0);
        Path decks = dir.resolve("decks");
        Files.writeString(decks.resolve("mine.json"), "[{\"id\":\"m1\",\"subject\":\"Mine\",\"prompt\":\"Q1\",\"typed\":[\"a\"]}]");
        s.watch();
        assertEquals(samples + 1, s.study.data.cards.size());

        Files.delete(decks.resolve("sample-deck.json"));
        s.watch();
        assertEquals(1, s.study.data.cards.size());
        assertNotNull(s.study.card("m1"));

        // Older data: the sample deck was imported before files were tracked, then deleted
        // while the game was closed. Its cards still go.
        s.study.addCards(java.util.List.of(Card.choice("sample-es-01", "Spanish", "Words", "Spanish for \"cat\"?", java.util.List.of("gato", "perro"), 0)), now);
        s.study.data.deckFiles.clear();
        s.study.data.importedFiles.put("sample-deck.json", 1L);
        s.save();
        Service old = service();
        assertNull(old.study.card("sample-es-01"));
        assertNotNull(old.study.card("m1"));

        // Even with no cards and an empty folder, a restart doesn't bring the samples back.
        Files.delete(decks.resolve("mine.json"));
        old.watch();
        assertTrue(old.study.data.cards.isEmpty());
        assertTrue(service().study.data.cards.isEmpty());
    }

    @Test
    void editedDeckFilesReloadInPlace() throws Exception {        Path decks = dir.resolve("decks");
        Files.createDirectories(decks);
        Path csv = decks.resolve("elements.tsv");
        Files.writeString(csv, "What is H?\tHydrogen\nWhat is He?\tHelium\nWhat is Li?\tLithium\n");
        Service s = service();
        String heId = s.study.data.cards.stream().filter(c -> c.prompt().equals("What is He?")).findFirst().orElseThrow().id();
        Protocol.Result r = new Protocol.Result();
        r.cardId = heId;
        r.right = true;
        r.answerSeconds = 2;
        r.session = "s";
        r.kind = "death";
        s.result(r);
        long rev = s.revision();

        // A line goes in at the top, Lithium comes out, Helium's answer changes.
        Files.writeString(csv, "What is C?\tCarbon\nWhat is H?\tHydrogen\nWhat is He?\tHelium gas\n");
        Files.setLastModifiedTime(csv, java.nio.file.attribute.FileTime.fromMillis(now + 5000));
        s.watch();
        assertTrue(s.revision() > rev);
        var subjectCards = s.study.data.cards.stream().filter(c -> c.subject().equals("Elements")).toList();
        assertEquals(3, subjectCards.size());
        assertFalse(s.study.hasSubject("Elements 2"));
        Card he = s.study.card(heId);
        assertNotNull(he, "same question keeps its id");
        assertEquals("Helium gas", he.shownAnswer());
        assertNotNull(s.study.data.states.get(heId), "and its progress");
        assertTrue(s.study.data.cards.stream().noneMatch(c -> c.prompt().equals("What is Li?")));

        // JSON decks: edit by id, removed cards go away.
        Path json = decks.resolve("mine.json");
        Files.writeString(json, "[{\"id\":\"m1\",\"subject\":\"Mine\",\"prompt\":\"Q1\",\"typed\":[\"a\"]},{\"id\":\"m2\",\"subject\":\"Mine\",\"prompt\":\"Q2\",\"typed\":[\"b\"]}]");
        s.watch();
        assertNotNull(s.study.card("m2"));
        Files.writeString(json, "[{\"id\":\"m1\",\"subject\":\"Mine\",\"prompt\":\"Q1 edited\",\"typed\":[\"a\"],\"note\":\"n\"}]");
        Files.setLastModifiedTime(json, java.nio.file.attribute.FileTime.fromMillis(now + 9000));
        s.watch();
        assertEquals("Q1 edited", s.study.card("m1").prompt());
        assertEquals("n", s.study.card("m1").note());
        assertNull(s.study.card("m2"));
    }

    @Test
    void pastedSetCountsThenAdds() throws Exception {        Service s = service();
        Protocol.ImportRequest req = new Protocol.ImportRequest();
        req.text = "Hydrogen\tH\nHelium\tHe\nLithium\tLi\nCarbon\tC\nThe force that pulls things down\tgravity";
        req.subject = "Elements";
        Protocol.ImportResponse count = s.importCards(req);
        assertEquals(5, count.found);
        assertEquals(0, count.added);
        req.add = true;
        Protocol.ImportResponse added = s.importCards(req);
        assertEquals(5, added.added);
        assertEquals("Elements", added.subject);
        // A second set with the same name becomes its own subject.
        assertEquals("Elements 2", s.importCards(req).subject);
    }

    @Test
    void filesOnlyFromDecksFolder() throws Exception {
        Service s = service();
        Files.writeString(dir.resolve("secret.txt"), "a,b\nc,d");
        Protocol.ImportRequest req = new Protocol.ImportRequest();
        req.path = "../secret.txt";
        assertNotNull(s.importCards(req).error);
        Files.writeString(s.decksDir.resolve("french.csv"), "chat,cat\nchien,dog\npain,bread\n");
        var notes = s.scanDecks();
        assertTrue(notes.stream().anyMatch(n -> n.startsWith("french.csv: 3")), notes.toString());
        assertTrue(s.study.hasSubject("French"));
    }

    @Test
    void autoGradingAndAiFallback() throws Exception {
        Service s = service();
        Protocol.GradeRequest g = new Protocol.GradeRequest();
        g.cardId = "sample-sci-06";
        g.answer = "mitocondria";
        assertTrue(s.grade(g).right);
        assertEquals("auto", s.grade(g).by);

        s.study.data.settings.grading = "ai";
        // A match stays right: the AI isn't even asked.
        s.setAi(new FakeAi("{\"right\": false}"));
        assertTrue(s.grade(g).right);
        assertEquals("auto", s.grade(g).by);

        // An answer that doesn't match goes to the AI, which can accept a paraphrase.
        g.answer = "the powerhouse organelle";
        s.setAi(new FakeAi("{\"right\": true}"));
        Protocol.GradeResponse byAi = s.grade(g);
        assertTrue(byAi.right);
        assertEquals("ai", byAi.by);

        s.setAi(new Ai() {
            public String name() {
                return "slow";
            }

            public String complete(String system, String user, Duration timeout) {
                throw new IllegalStateException("timed out");
            }
        });
        Protocol.GradeResponse fallback = s.grade(g);
        assertFalse(fallback.right);
        assertEquals("auto", fallback.by);
    }

    @Test
    void askDraftsCardsThatWaitForApproval() throws Exception {
        Service s = service();
        assertNotNull(s.ask("hi").error);
        s.setAi(new FakeAi("""
                Cells make energy in the mitochondria.
                ```json
                [{"subject":"Biology","topic":"Cells","prompt":"Where is ATP made?","typed":["mitochondria"]},
                 {"subject":"Biology","topic":"Cells","prompt":"Too long choices","choices":["the mitochondrion","the nucleus"],"answer":0}]
                ```
                """));
        Protocol.AskResponse r = s.ask("notes about cells");
        assertEquals("Cells make energy in the mitochondria.", r.reply);
        assertEquals(1, r.drafted);
        Card draft = s.pending().get(0);
        assertFalse(draft.approved());
        Protocol.PendingAction a = new Protocol.PendingAction();
        a.id = draft.id();
        a.action = "approve";
        assertTrue(s.pendingAction(a));
        assertTrue(s.study.card(draft.id()).approved());
    }

    @Test
    void anki() throws Exception {
        Path db = dir.resolve("collection.anki2");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + db); Statement st = c.createStatement()) {
            st.execute("create table notes (id integer, flds text)");
            st.execute("insert into notes values (1, 'perro\u001fdog'), (2, 'gato\u001f<b>cat</b>'), (3, 'casa\u001fhouse')");
        }
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(zip)) {
            z.putNextEntry(new ZipEntry("collection.anki2"));
            z.write(Files.readAllBytes(db));
            z.closeEntry();
        }
        var pairs = ApkgReader.read(zip.toByteArray());
        assertEquals(3, pairs.size());
        assertEquals("cat", pairs.get(1).definition());
    }

    @Test
    void linksPlainFilesWorkWebPagesAskForText() throws Exception {
        HttpServer site = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        site.createContext("/set.csv", ex -> {
            byte[] b = "uno,one\ndos,two\ntres,three\n".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/csv");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        site.createContext("/page", ex -> {
            byte[] b = "<html>flashcards</html>".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "text/html");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        site.createContext("/blocked", ex -> {
            ex.sendResponseHeaders(403, -1);
            ex.close();
        });
        site.start();
        try {
            Service s = service();
            String base = "http://127.0.0.1:" + site.getAddress().getPort();
            Protocol.ImportRequest req = new Protocol.ImportRequest();
            req.link = base + "/set.csv";
            Protocol.ImportResponse ok = s.importCards(req);
            assertEquals(3, ok.found, String.valueOf(ok.error));
            assertEquals("Set", ok.subject);
            req.link = base + "/page";
            assertEquals(LinkFetcher.COPY_TEXT, s.importCards(req).error);
            req.link = base + "/blocked";
            assertEquals(LinkFetcher.COPY_TEXT, s.importCards(req).error);
            req.link = "file:///etc/passwd";
            assertNotNull(s.importCards(req).error);
        } finally {
            site.stop(0);
        }
    }

    @Test
    void httpNeedsTokenAndServesNext() throws Exception {
        RecallServer server = new RecallServer(service(), "tok");
        server.start(0);
        try {
            HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
            String base = "http://127.0.0.1:" + server.port();
            assertEquals(200, http.send(HttpRequest.newBuilder(URI.create(base + "/health")).build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(403, http.send(HttpRequest.newBuilder(URI.create(base + "/next?seconds=30")).build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            HttpResponse<String> next = http.send(HttpRequest.newBuilder(URI.create(base + "/next?seconds=30&session=a"))
                    .header(RecallServer.TOKEN_HEADER, "tok").build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, next.statusCode());
            Protocol.NextCard card = RecallServer.GSON.fromJson(next.body(), Protocol.NextCard.class);
            assertNotNull(card.card.id());
            HttpResponse<String> none = http.send(HttpRequest.newBuilder(URI.create(base + "/next?seconds=0.1"))
                    .header(RecallServer.TOKEN_HEADER, "tok").build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(204, none.statusCode());
        } finally {
            server.stop();
        }
    }

    record FakeAi(String reply) implements Ai {
        public String name() {
            return "fake";
        }

        public String complete(String system, String user, Duration timeout) {
            return reply;
        }
    }
}
