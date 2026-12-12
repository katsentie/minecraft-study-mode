package dev.recall.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.recall.core.Protocol;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Recall's local server. Listens only on 127.0.0.1. Every call except /health needs the token
 * from the server-token file in the data folder, so web pages open in a browser can't use it.
 *
 * <pre>java -jar recall-server.jar --data &lt;folder&gt; [--port 47615] [--parent-pid &lt;pid&gt;]</pre>
 */
public final class RecallServer {
    public static final int DEFAULT_PORT = 47615;
    public static final String TOKEN_FILE = "server-token";
    public static final String TOKEN_HEADER = "X-Recall-Token";
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final Service service;
    private final String token;
    private HttpServer http;

    RecallServer(Service service, String token) {
        this.service = service;
        this.token = token;
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> a = new HashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) a.put(args[i], args[i + 1]);
        Path data = Path.of(a.getOrDefault("--data", "recall-data")).toAbsolutePath();
        int port = Integer.parseInt(a.getOrDefault("--port", Integer.toString(DEFAULT_PORT)));
        Files.createDirectories(data);
        String token = newToken();
        Service service = new Service(data, true, System::currentTimeMillis);
        RecallServer server = new RecallServer(service, token);
        server.start(port);
        Files.writeString(data.resolve(TOKEN_FILE), token);
        System.out.println("Recall server on 127.0.0.1:" + server.port() + ", data in " + data
                + ", AI: " + (service.aiInfo().found == null ? "none" : service.aiInfo().found));
        // Live editing: deck files and pictures are picked up a moment after they're saved.
        var watcher = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "recall-watch");
            t.setDaemon(true);
            return t;
        });
        watcher.scheduleWithFixedDelay(() -> {
            try {
                service.watch();
            } catch (Exception e) {
                System.out.println("Watching the decks folder failed: " + e);
            }
        }, 2, 2, java.util.concurrent.TimeUnit.SECONDS);
        if (a.containsKey("--parent-pid")) {
            ProcessHandle.of(Long.parseLong(a.get("--parent-pid"))).ifPresentOrElse(
                    p -> p.onExit().thenRun(() -> System.exit(0)), () -> System.exit(0));
        }
    }

    static String newToken() {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    void start(int port) throws IOException {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        http.setExecutor(Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "recall-http");
            t.setDaemon(false);
            return t;
        }));
        http.createContext("/", this::handle);
        http.start();
    }

    int port() {
        return http.getAddress().getPort();
    }

    void stop() {
        http.stop(0);
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (path.equals("/health")) {
                send(ex, 200, Map.of("ok", true));
                return;
            }
            if (!token.equals(ex.getRequestHeaders().getFirst(TOKEN_HEADER))) {
                send(ex, 403, Map.of("error", "missing token"));
                return;
            }
            Map<String, String> q = query(ex.getRequestURI().getRawQuery());
            String session = q.getOrDefault("session", "");
            // With no seconds given, use the usual pause for this server (the mod passes server=host).
            double seconds = q.containsKey("seconds") ? Double.parseDouble(q.get("seconds"))
                    : service.available(q.getOrDefault("server", ""));
            switch (method + " " + path) {
                case "GET /next" -> {
                    var next = service.next(seconds, session);
                    if (next.isPresent()) send(ex, 200, next.get());
                    else send(ex, 204, null);
                }
                case "GET /queue" -> send(ex, 200, service.queue(seconds, session,
                        Math.min(20, Integer.parseInt(q.getOrDefault("count", "5")))));
                case "POST /result" -> send(ex, 200, service.result(body(ex, Protocol.Result.class)));
                case "POST /death" -> {
                    service.death(body(ex, Protocol.Death.class));
                    send(ex, 200, Map.of("ok", true));
                }
                case "GET /book" -> send(ex, 200, service.book());
                case "GET /revision" -> send(ex, 200, Map.of("revision", service.revision()));
                case "GET /cards" -> send(ex, 200, service.cards());
                case "POST /card" -> send(ex, 200, service.saveCard(body(ex, dev.recall.core.Card.class)));
                case "POST /card/delete" -> send(ex, 200, Map.of("ok", service.deleteCard(body(ex, Protocol.CardDelete.class).id)));
                case "GET /pending" -> send(ex, 200, service.pending());
                case "POST /pending" -> send(ex, 200, Map.of("ok", service.pendingAction(body(ex, Protocol.PendingAction.class))));
                case "POST /grade" -> send(ex, 200, service.grade(body(ex, Protocol.GradeRequest.class)));
                case "POST /import" -> send(ex, 200, service.importCards(body(ex, Protocol.ImportRequest.class)));
                case "POST /scan" -> send(ex, 200, service.scanDecks());
                case "GET /ai" -> {
                    if (q.containsKey("refresh")) service.redetectAi();
                    send(ex, 200, service.aiInfo());
                }
                case "POST /ai/signin" -> send(ex, 200, java.util.Map.of("started", service.signIn()));
                case "POST /ask" -> send(ex, 200, service.ask(body(ex, Protocol.AskRequest.class).text));
                case "GET /settings" -> send(ex, 200, service.settings());
                case "POST /settings" -> {
                    service.updateSettings(body(ex, Protocol.Settings.class));
                    send(ex, 200, service.settings());
                }
                case "POST /export" -> send(ex, 200, service.export());
                case "GET /quiz" -> send(ex, 200, service.quiz());
                default -> send(ex, 404, Map.of("error", "no such endpoint"));
            }
        } catch (RuntimeException e) {
            send(ex, 400, Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    private static <T> T body(HttpExchange ex, Class<T> type) throws IOException {
        String s = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        T t = GSON.fromJson(s, type);
        if (t == null) throw new IllegalArgumentException("empty body");
        return t;
    }

    private static void send(HttpExchange ex, int code, Object body) throws IOException {
        if (body == null) {
            ex.sendResponseHeaders(code, -1);
            return;
        }
        byte[] b = GSON.toJson(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }

    static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        for (String part : raw.split("&")) {
            int i = part.indexOf('=');
            String k = URLDecoder.decode(i < 0 ? part : part.substring(0, i), StandardCharsets.UTF_8);
            String v = i < 0 ? "" : URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8);
            m.put(k, v);
        }
        return m;
    }
}
