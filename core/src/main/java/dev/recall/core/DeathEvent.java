package dev.recall.core;

/** One death: when, on which server, how long the respawn pause was, and whether a card showed. */
public record DeathEvent(String session, long time, String server, double pauseSeconds, boolean cardShown) {
}
