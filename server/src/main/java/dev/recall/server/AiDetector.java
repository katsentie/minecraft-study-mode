package dev.recall.server;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Finds an AI, in this order: (1) the Claude API: an `ant auth login` sign-in, or an API key from ANTHROPIC_API_KEY or the secrets
 * file in the Recall config folder; (2) Claude Code on the PATH; (3) Ollama on 127.0.0.1:11434.
 * Returns null when none is found, and AI features stay hidden.
 */
final class AiDetector {
    static final String SECRETS_FILE = "recall-secrets.properties";

    private AiDetector() {
    }

    /** Claude Code found but not signed in, after the last detect(); else null. */
    static volatile Path signInNeeded;

    static Ai detect(Path dataDir, String model) {
        String key = System.getenv("ANTHROPIC_API_KEY");
        if (key == null || key.isBlank()) key = keyFromFile(dataDir.resolve(SECRETS_FILE));
        if (key != null && !key.isBlank()) return new AnthropicAi(key.strip(), model);
        if (signedIn()) {
            try {
                return AnthropicAi.fromSignIn(model);
            } catch (RuntimeException e) {
                // A broken sign-in falls through to the next kind of AI.
            }
        }

        Path claude = ClaudeCodeAi.find();
        signInNeeded = null;
        if (claude != null) {
            if (ClaudeCodeAi.signedIn(claude)) return new ClaudeCodeAi(claude, isClaudeModel(model) ? model : null);
            // Installed but not signed in: the settings offer a sign-in button.
            signInNeeded = claude;
        }

        try {
            String ollama = OllamaAi.detect(isClaudeModel(model) ? "llama3.2" : model);
            if (ollama != null) return new OllamaAi(ollama);
        } catch (Throwable t) {
            // Looking for an AI must never stop the server.
        }
        return null;
    }

    /**
     * True if `ant auth login` has been run (its config folder has something in it) or an auth token
     * is set. Checked without a network call, so detection stays quick.
     */
    static boolean signedIn() {
        String token = System.getenv("ANTHROPIC_AUTH_TOKEN");
        if (token != null && !token.isBlank()) return true;
        Path dir;
        String env = System.getenv("ANTHROPIC_CONFIG_DIR");
        String appData = System.getenv("APPDATA");
        if (env != null && !env.isBlank()) dir = Path.of(env);
        else if (appData != null && !appData.isBlank()) dir = Path.of(appData, "Anthropic");
        else dir = Path.of(System.getProperty("user.home"), ".config", "anthropic");
        try (var files = Files.list(dir)) {
            return files.findAny().isPresent();
        } catch (Exception e) {
            return false;
        }
    }

    static boolean isClaudeModel(String model) {
        return model != null && model.startsWith("claude");
    }

    static String keyFromFile(Path file) {
        if (!Files.isRegularFile(file)) return null;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            p.load(r);
        } catch (IOException e) {
            return null;
        }
        return p.getProperty("anthropic_api_key");
    }
}
