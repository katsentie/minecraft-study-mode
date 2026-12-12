package dev.recall.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.recall.core.Card;
import dev.recall.core.Protocol;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Talks to the local Recall server on 127.0.0.1. Starts it if it isn't running, keeps a few cards
 * ready so a death never waits on the network, and keeps results in an outbox if the server is down.
 * Every call runs off the game thread; callbacks come back on it.
 */
public final class ServerLink {
    private static final Logger LOG = LoggerFactory.getLogger("recall");
    public static final int PORT = 47615;
    private static final String TOKEN_HEADER = "X-Recall-Token";
    private static final Gson GSON = new GsonBuilder().create();

    private final Path dataDir;
    private final HttpClient http = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final Executor worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "recall-link");
        t.setDaemon(true);
        return t;
    });

    private volatile String token = "";
    private volatile boolean up;
    private volatile long lastLaunch;
    private final Deque<Protocol.NextCard> ready = new ArrayDeque<>();
    private final Deque<Object[]> outbox = new ArrayDeque<>();
    private volatile Protocol.Settings settings = new Protocol.Settings();
    private volatile Protocol.Book lastBook;
    /** The server's change counter; screens compare it to know when to reload. -1 until known. */
    private volatile long revision = -1;
    private volatile boolean polling;

    public ServerLink(Path dataDir) {
        this.dataDir = dataDir;
    }

    public boolean isUp() {
        return up;
    }

    public Protocol.Settings settings() {
        return settings;
    }

    public Path dataDir() {
        return dataDir;
    }

    /** The last book from the server, for the hearts and level on the card. May be null. */
    public Protocol.Book lastBook() {
        return lastBook;
    }

    // ---- starting the server ----

    public void start() {
        CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(dataDir);
                readToken();
                if (!healthy()) launch();
                for (int i = 0; i < 40 && !healthy(); i++) Thread.sleep(250);
                readToken();
                up = healthy() && callOk("GET", "/settings", null);
                if (up) {
                    LOG.info("Recall server ready on port {}", PORT);
                    refreshSettings();
                    refill(currentServer());
                    refreshBook(b -> {});
                } else {
                    LOG.warn("Recall server didn't start. See {}", dataDir.resolve("server.log"));
                }
            } catch (Exception e) {
                LOG.warn("Recall server couldn't start", e);
            }
        }, worker);
    }

    private void launch() throws IOException {
        Path jar = dataDir.resolve("recall-server.jar");
        try (InputStream in = ServerLink.class.getResourceAsStream("/recall/recall-server.jar")) {
            if (in == null) throw new IOException("recall-server.jar is missing from the mod");
            Files.copy(in, jar, StandardCopyOption.REPLACE_EXISTING);
        }
        // The same Java that runs Minecraft, so the player needs nothing else installed.
        String java = ProcessHandle.current().info().command().orElse("java");
        List<String> cmd = List.of(java, "-jar", jar.toString(),
                "--data", dataDir.toString(),
                "--port", String.valueOf(PORT),
                "--parent-pid", String.valueOf(ProcessHandle.current().pid()));
        new ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(dataDir.resolve("server.log").toFile()))
                .start();
    }

    private void readToken() {
        try {
            Path p = dataDir.resolve("server-token");
            if (Files.exists(p)) token = Files.readString(p).trim();
        } catch (IOException ignored) {
        }
    }

    private boolean healthy() {
        try {
            HttpResponse<Void> r = http.send(request("GET", "/health", null).build(), HttpResponse.BodyHandlers.discarding());
            return r.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- cards ----

    /** The server this card is for, so pauses are learned per server. Blank in single player. */
    public static String currentServer() {
        var data = Minecraft.getInstance().getCurrentServer();
        return data == null ? "" : data.ip;
    }

    /** A card ready right now, without waiting. Empty when none fits or the server isn't up. */
    public synchronized Optional<Protocol.NextCard> take() {
        Protocol.NextCard n = ready.pollFirst();
        return Optional.ofNullable(n);
    }

    /** Ask the server for the next few cards for this server, replacing the ready list. */
    public void refill(String server) {
        if (!up && token.isEmpty()) return;
        // When you must answer to respawn, the card holds you anyway: any card that fits the
        // longest card setting will do, not only ones that fit this server's usual pause.
        String path = "/queue?count=5&server=" + enc(server) + "&session=" + enc(RecallClient.session())
                + (settings.answerToRespawn || settings.survival() ? "&seconds=" + settings.maxHoldSeconds : "");
        CompletableFuture.runAsync(() -> {
            try {
                Type t = new TypeToken<List<Protocol.NextCard>>() {}.getType();
                List<Protocol.NextCard> q = GSON.fromJson(call("GET", path, null), t);
                synchronized (this) {
                    ready.clear();
                    if (q != null) ready.addAll(q);
                }
            } catch (Exception e) {
                markDown(e);
            }
        }, worker);
    }

    /**
    * One card straight from the server, for when a death comes before the ready list was
    * refilled. Uses the longest card setting so something fits. {@code done} gets null if none.
    */
    public void fetchOne(String server, Consumer<Protocol.NextCard> done) {
        if (!up && token.isEmpty()) {
            done.accept(null);
            return;
        }
        String path = "/queue?count=1&server=" + enc(server) + "&session=" + enc(RecallClient.session())
                + "&seconds=" + settings.maxHoldSeconds;
        CompletableFuture.supplyAsync(() -> {
            try {
                Type t = new TypeToken<List<Protocol.NextCard>>() {}.getType();
                List<Protocol.NextCard> q = GSON.fromJson(call("GET", path, null), t);
                return q == null || q.isEmpty() ? null : q.get(0);
            } catch (Exception e) {
                markDown(e);
                return null;
            }
        }, worker).thenAccept(n -> onGame(() -> done.accept(n)));
    }

    public void sendResult(Protocol.Result r, Consumer<Protocol.Result> done) {
        post("/result", r, Protocol.Result.class, done);
    }

    public void sendDeath(Protocol.Death d) {
        post("/death", d, Object.class, x -> {});
    }

    /** Grade a typed answer. Null response means the server couldn't be asked; grade locally. */
    public CompletableFuture<Protocol.GradeResponse> grade(String cardId, String answer) {
        Protocol.GradeRequest g = new Protocol.GradeRequest();
        g.cardId = cardId;
        g.answer = answer;
        return CompletableFuture.supplyAsync(() -> {
            try {
                return GSON.fromJson(call("POST", "/grade", GSON.toJson(g)), Protocol.GradeResponse.class);
            } catch (Exception e) {
                return null;
            }
        }, worker);
    }

    // ---- live changes ----

    public long revision() {
        return revision;
    }

    /**
     * Asks whether cards or pictures changed (an edited deck file, the card editor, an import).
     * If so: fresh ready cards, a fresh book, and pictures read again. Cheap; called every 2 s.
     */
    public void pollRevision() {
        if (!up || polling) return;
        polling = true;
        CompletableFuture.runAsync(() -> {
            try {
                var o = GSON.fromJson(call("GET", "/revision", null), com.google.gson.JsonObject.class);
                long r = o.get("revision").getAsLong();
                if (r != revision) {
                    boolean first = revision < 0;
                    revision = r;
                    if (!first) onGame(() -> {
                        CardImages.clear();
                        refill(currentServer());
                        refreshBook(b -> {});
                    });
                }
            } catch (Exception ignored) {
                // The next poll tries again; real calls handle a server that went away.
            } finally {
                polling = false;
            }
        }, worker);
    }

    // ---- editing ----

    public void cards(Consumer<List<Card>> done) {
        Type t = new TypeToken<List<Card>>() {}.getType();
        CompletableFuture.supplyAsync(() -> {
            try {
                List<Card> l = GSON.fromJson(call("GET", "/cards", null), t);
                return l == null ? new ArrayList<Card>() : new ArrayList<>(l);
            } catch (Exception e) {
                return new ArrayList<Card>();
            }
        }, worker).thenAccept(l -> onGame(() -> done.accept(l)));
    }

    /** Saves a card; {@code done} gets the problems, empty when it was saved, null if the server is down. */
    public void saveCard(Card c, Consumer<List<String>> done) {
        Type t = new TypeToken<List<String>>() {}.getType();
        String json = GSON.toJson(c);
        CompletableFuture.supplyAsync(() -> {
            try {
                return GSON.<List<String>>fromJson(call("POST", "/card", json), t);
            } catch (Exception e) {
                return null;
            }
        }, worker).thenAccept(l -> onGame(() -> done.accept(l)));
    }

    public void deleteCard(String id, Runnable done) {
        Protocol.CardDelete d = new Protocol.CardDelete();
        d.id = id;
        post("/card/delete", d, Object.class, x -> done.run());
    }

    /** The folder holding cards, decks, images and exports. */
    public Path imagesDir() {
        return dataDir.resolve("images");
    }

    // ---- book ----

    public void refreshBook(Consumer<Protocol.Book> done) {
        get("/book", Protocol.Book.class, b -> {
            lastBook = b;
            done.accept(b);
        });
    }

    public void pending(Consumer<List<Card>> done) {
        Type t = new TypeToken<List<Card>>() {}.getType();
        CompletableFuture.supplyAsync(() -> {
            try {
                List<Card> list = GSON.fromJson(call("GET", "/pending", null), t);
                return list == null ? new ArrayList<Card>() : list;
            } catch (Exception e) {
                return new ArrayList<Card>();
            }
        }, worker).thenAccept(l -> onGame(() -> done.accept(l)));
    }

    public void pendingAction(String id, String action, Runnable done) {
        Protocol.PendingAction a = new Protocol.PendingAction();
        a.id = id;
        a.action = action;
        post("/pending", a, Object.class, x -> done.run());
    }

    public void importCards(Protocol.ImportRequest req, Consumer<Protocol.ImportResponse> done) {
        post("/import", req, Protocol.ImportResponse.class, done);
    }

    public void scan(Runnable done) {
        post("/scan", new Object(), Object.class, x -> done.run());
    }

    public void ai(boolean refresh, Consumer<Protocol.AiInfo> done) {
        get(refresh ? "/ai?refresh=1" : "/ai", Protocol.AiInfo.class, done);
    }

    /** Asks the server to open the Claude sign-in window. */
    public void signIn(Consumer<Boolean> done) {
        post("/ai/signin", java.util.Map.of(), com.google.gson.JsonObject.class,
                o -> done.accept(o != null && o.has("started") && o.get("started").getAsBoolean()));
    }

    public void ask(String text, Consumer<Protocol.AskResponse> done) {
        Protocol.AskRequest a = new Protocol.AskRequest();
        a.text = text;
        post("/ask", a, Protocol.AskResponse.class, done);
    }

    public void refreshSettings() {
        get("/settings", Protocol.Settings.class, s -> settings = s);
    }

    public void saveSettings(Protocol.Settings s) {
        settings = s;
        post("/settings", s, Protocol.Settings.class, saved -> settings = saved);
    }

    /** A copy of the settings to change and save. */
    public static Protocol.Settings copy(Protocol.Settings s) {
        return GSON.fromJson(GSON.toJson(s), Protocol.Settings.class);
    }

    public void export(Consumer<List<String>> done) {
        Type t = new TypeToken<List<String>>() {}.getType();
        CompletableFuture.supplyAsync(() -> {
            try {
                return GSON.<List<String>>fromJson(call("POST", "/export", "{}"), t);
            } catch (Exception e) {
                return List.<String>of();
            }
        }, worker).thenAccept(l -> onGame(() -> done.accept(l)));
    }

    public void quiz(Consumer<List<Card>> done) {
        Type t = new TypeToken<List<Card>>() {}.getType();
        CompletableFuture.supplyAsync(() -> {
            try {
                List<Card> l = GSON.fromJson(call("GET", "/quiz", null), t);
                return l == null ? new ArrayList<Card>() : l;
            } catch (Exception e) {
                return new ArrayList<Card>();
            }
        }, worker).thenAccept(l -> onGame(() -> done.accept(l)));
    }

    // ---- plumbing ----

    private <T> void get(String path, Class<T> type, Consumer<T> done) {
        CompletableFuture.supplyAsync(() -> {
            try {
                return GSON.fromJson(call("GET", path, null), type);
            } catch (Exception e) {
                markDown(e);
                return null;
            }
        }, worker).thenAccept(v -> {
            if (v != null) onGame(() -> done.accept(v));
        });
    }

    /** POSTs that change data go through the outbox, so a result is never lost if the server is down. */
    private <T> void post(String path, Object body, Class<T> type, Consumer<T> done) {
        String json = GSON.toJson(body);
        CompletableFuture.supplyAsync(() -> {
            flushOutbox();
            try {
                return GSON.fromJson(call("POST", path, json), type);
            } catch (Exception e) {
                markDown(e);
                if (path.equals("/result") || path.equals("/death")) {
                    synchronized (outbox) {
                        outbox.add(new Object[] {path, json});
                    }
                }
                return null;
            }
        }, worker).thenAccept(v -> {
            if (v != null) onGame(() -> done.accept(v));
        });
    }

    private void flushOutbox() {
        while (true) {
            Object[] next;
            synchronized (outbox) {
                next = outbox.peekFirst();
            }
            if (next == null) return;
            try {
                call("POST", (String) next[0], (String) next[1]);
                synchronized (outbox) {
                    outbox.pollFirst();
                }
            } catch (Exception e) {
                return;
            }
        }
    }

    private void markDown(Exception e) {
        if (up) LOG.warn("Recall server stopped answering: {}", e.toString());
        up = false;
        // Try to bring it back, at most every 30 seconds.
        if (!healthy()) {
            long now = System.currentTimeMillis();
            if (now - lastLaunch < 30_000) return;
            lastLaunch = now;
            try {
                launch();
            } catch (IOException ignored) {
            }
        } else {
            readToken();
            up = true;
        }
    }

    private boolean callOk(String method, String path, String body) {
        try {
            call(method, path, body);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String call(String method, String path, String body) throws IOException, InterruptedException {
        HttpRequest req = request(method, path, body).timeout(Duration.ofSeconds(path.startsWith("/ask") ? 130 : 10)).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() == 204) return "null";
        if (r.statusCode() != 200) throw new IOException(path + " answered " + r.statusCode());
        up = true;
        return r.body();
    }

    private HttpRequest.Builder request(String method, String path, String body) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + PORT + path))
                .header(TOKEN_HEADER, token)
                .header("Content-Type", "application/json");
        return method.equals("POST")
                ? b.POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body, StandardCharsets.UTF_8))
                : b.GET();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static void onGame(Runnable r) {
        Minecraft.getInstance().execute(r);
    }

}
