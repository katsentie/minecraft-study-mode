package dev.recall.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** A local model server such as Ollama on 127.0.0.1:11434. Free, runs on this PC. */
final class OllamaAi implements Ai {
    static final String BASE = "http://127.0.0.1:11434";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(1)).build();
    private final String model;

    OllamaAi(String model) {
        this.model = model;
    }

    @Override
    public String name() {
        return "Ollama (" + model + ")";
    }

    @Override
    public String complete(String system, String user, Duration timeout) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("stream", false);
        JsonArray msgs = new JsonArray();
        msgs.add(msg("system", system));
        msgs.add(msg("user", user));
        body.add("messages", msgs);
        HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + "/api/chat")).timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) throw new IllegalStateException("Ollama answered " + res.statusCode());
        return JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
    }

    private static JsonObject msg(String role, String content) {
        JsonObject o = new JsonObject();
        o.addProperty("role", role);
        o.addProperty("content", content);
        return o;
    }

    /**
     * Returns the model to use if Ollama is running: the chosen model if it is installed there,
     * otherwise the first installed model. Null if Ollama isn't running or has no models.
     */
    static String detect(String preferred) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + "/api/tags")).timeout(Duration.ofSeconds(1)).GET().build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) return null;
            JsonArray models = JsonParser.parseString(res.body()).getAsJsonObject().getAsJsonArray("models");
            String first = null;
            for (JsonElement e : models) {
                String name = e.getAsJsonObject().get("name").getAsString();
                if (first == null) first = name;
                if (name.equals(preferred) || name.startsWith(preferred + ":")) return name;
            }
            return first;
        } catch (Exception e) {
            return null;
        }
    }
}
