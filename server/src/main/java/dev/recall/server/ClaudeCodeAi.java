package dev.recall.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Claude Code installed on this PC, run headless: claude -p --output-format json. Uses the person's own plan. */
final class ClaudeCodeAi implements Ai {
    private final Path exe;
    private final String model;

    ClaudeCodeAi(Path exe, String model) {
        this.exe = exe;
        this.model = model;
    }

    @Override
    public String name() {
        return "Claude Code";
    }

    @Override
    public String complete(String system, String user, Duration timeout) throws Exception {
        return run(system, user, model, timeout);
    }

    /** Grading uses the fastest model: it only has to say right or wrong. */
    @Override
    public String grade(String system, String user, Duration timeout) throws Exception {
        return run(system, user, "haiku", timeout);
    }

    /** Claude Code takes a few seconds to start, so grading gets longer than other AIs. */
    @Override
    public Duration gradeTimeout() {
        return Duration.ofSeconds(20);
    }

    private String run(String system, String user, String useModel, Duration timeout) throws Exception {
        // No MCP servers, skills or saved session: just one answer, as fast as it can start.
        List<String> cmd = new ArrayList<>(List.of(exe.toString(), "-p", "--output-format", "json",
                "--strict-mcp-config", "--no-session-persistence", "--disable-slash-commands"));
        if (useModel != null && !useModel.isBlank()) {
            cmd.add("--model");
            cmd.add(useModel);
        }
        Process p = new ProcessBuilder(cmd).redirectErrorStream(false).start();
        // Everything goes in on stdin: Windows command lines mangle quotes inside arguments.
        try (OutputStream in = p.getOutputStream()) {
            in.write((system + "\n\n" + user).getBytes(StandardCharsets.UTF_8));
        }
        if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            p.destroyForcibly();
            throw new IllegalStateException("Claude Code took too long.");
        }
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.exitValue() != 0) throw new IllegalStateException("Claude Code stopped with an error. Is it signed in?");
        JsonObject o = JsonParser.parseString(out).getAsJsonObject();
        if (o.has("is_error") && o.get("is_error").getAsBoolean()) throw new IllegalStateException("Claude Code returned an error.");
        return o.has("result") ? o.get("result").getAsString() : "";
    }

    /** True if `claude auth status` says it's signed in. */
    static boolean signedIn(Path exe) {
        try {
            Process p = new ProcessBuilder(exe.toString(), "auth", "status").redirectErrorStream(true).start();
            p.getOutputStream().close();
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int brace = out.indexOf('{');
            if (brace < 0) return false;
            JsonObject o = JsonParser.parseString(out.substring(brace)).getAsJsonObject();
            return o.has("loggedIn") && o.get("loggedIn").getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    /** Opens a console window running `claude auth login`; the sign-in itself happens in the browser. */
    static void startSignIn(Path exe) throws java.io.IOException {
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        if (windows) {
            new ProcessBuilder("cmd", "/c", "start", "\"Sign in to Claude\"", "\"" + exe + "\"", "auth", "login").start();
        } else {
            new ProcessBuilder(exe.toString(), "auth", "login").inheritIO().start();
        }
    }

    /**
     * Finds claude: on the PATH, where the Claude Code installer puts it, or the copy that comes
     * with the Claude desktop app (newest first).
     */
    static Path find() {
        List<Path> places = new ArrayList<>();
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(java.io.File.pathSeparator)) {
                for (String name : List.of("claude", "claude.exe", "claude.cmd")) places.add(Path.of(dir, name));
            }
        }
        String home = System.getProperty("user.home");
        places.add(Path.of(home, ".local", "bin", "claude.exe"));
        places.add(Path.of(home, ".local", "bin", "claude"));
        places.add(Path.of(home, ".claude", "local", "claude"));
        String appData = System.getenv("APPDATA");
        if (appData != null) places.add(Path.of(appData, "npm", "claude.cmd"));
        for (Path p : places) {
            if (java.nio.file.Files.isRegularFile(p) && java.nio.file.Files.isExecutable(p)) return p;
        }
        return desktopAppCopy();
    }

    /** %LOCALAPPDATA%\Claude-Data\<profile>\claude-code\<version>\<build>\claude.exe, the newest one. */
    private static Path desktopAppCopy() {
        String local = System.getenv("LOCALAPPDATA");
        if (local == null) return null;
        Path root = Path.of(local, "Claude-Data");
        if (!java.nio.file.Files.isDirectory(root)) return null;
        try (var s = java.nio.file.Files.find(root, 5, (p, a) -> a.isRegularFile()
                && p.getFileName().toString().equalsIgnoreCase("claude.exe")
                && p.toString().contains("claude-code"))) {
            return s.max(java.util.Comparator.comparingLong(p -> p.toFile().lastModified())).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }
}