package dev.recall.server;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.MessageCreateParams;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Claude through the official Anthropic Java SDK. Uses the key from ANTHROPIC_API_KEY or from
 * the secrets file in the Recall config folder. The model is a setting. Server-side refusal
 * fallbacks are on, so a declined request is retried on a fallback model.
 */
final class AnthropicAi implements Ai {
    private final AnthropicClient client;
    private final String model;

    AnthropicAi(String apiKey, String model) {
        this(AnthropicOkHttpClient.builder().apiKey(apiKey).build(), model);
    }

    /** Uses the SDK's own sign-in lookup: an `ant auth login` profile or ANTHROPIC_AUTH_TOKEN. */
    static AnthropicAi fromSignIn(String model) {
        return new AnthropicAi(AnthropicOkHttpClient.fromEnv(), model);
    }

    AnthropicAi(AnthropicClient client, String model) {
        this.client = client;
        this.model = model;
    }

    @Override
    public String name() {
        return "Claude API (" + model + ")";
    }

    @Override
    public String complete(String system, String user, Duration timeout) throws Exception {
        MessageCreateParams params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(8000L)
                .system(system)
                .addUserMessage(user)
                .fallbacksDefault()
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .build();
        BetaMessage msg = CompletableFuture.supplyAsync(() -> client.beta().messages().create(params))
                .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        if (msg.stopReason().map(r -> r.toString().equals("refusal")).orElse(false)) {
            throw new IllegalStateException("Claude declined this request.");
        }
        StringBuilder sb = new StringBuilder();
        msg.content().forEach(b -> b.text().ifPresent(t -> sb.append(t.text())));
        return sb.toString();
    }
}
