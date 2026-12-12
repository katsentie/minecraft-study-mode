package dev.recall.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A typed answer must never reach the network as chat. FakeNetwork stands in for the client's
 * packet layer; the mod's mixin calls the guard the same way before sendChat and sendCommand.
 */
class ChatGuardTest {
    static final class FakeNetwork {
        final List<String> sent = new ArrayList<>();
        final ChatGuard guard;

        FakeNetwork(ChatGuard guard) {
            this.guard = guard;
        }

        void sendChat(String message, long now) {
            if (!guard.allows(message, now)) return;
            sent.add(message);
        }
    }

    @Test
    void typedAnswerNeverReachesNetwork() {
        ChatGuard guard = new ChatGuard();
        FakeNetwork net = new FakeNetwork(guard);
        String answer = "net force equals mass times acceleration";

        guard.typedCardOpened();
        // Anything sent while the card is up (a stray Enter, another mod, a chat key) is dropped.
        net.sendChat(answer, 1000);
        net.sendChat("hi", 1000);
        guard.typedCardClosed(answer, 2000);
        // A copy of the answer right after the card closes is dropped too.
        net.sendChat(answer, 3000);
        net.sendChat("lol " + answer.toUpperCase(), 4000);

        for (String s : net.sent) assertFalse(s.toLowerCase().contains(answer), "typed answer reached the network: " + s);
        assertTrue(net.sent.isEmpty());
    }

    @Test
    void normalChatStillWorks() {
        ChatGuard guard = new ChatGuard();
        FakeNetwork net = new FakeNetwork(guard);
        guard.typedCardOpened();
        guard.typedCardClosed("osmosis", 0);
        net.sendChat("gg", 10);
        net.sendChat("osmosis", ChatGuard.MEMORY_MS + 10);
        assertEquals(List.of("gg", "osmosis"), net.sent);
    }
}
