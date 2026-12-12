package dev.recall.server;

import java.time.Duration;

/** An AI the server found. Calls are made only to draft cards, grade (when AI grading is on) or answer the ask page. */
public interface Ai {
    /** Shown in the book's settings page, like "Claude API" or "Ollama (llama3.2)". */
    String name();

    String complete(String system, String user, Duration timeout) throws Exception;

    /** Grading is a tiny job: an AI may answer it with a faster model. */
    default String grade(String system, String user, Duration timeout) throws Exception {
        return complete(system, user, timeout);
    }

    /** How long a grade may take before Auto decides instead. */
    default Duration gradeTimeout() {
        return Duration.ofSeconds(4);
    }
}
