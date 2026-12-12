package dev.recall.server;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

/**
 * Downloads a pasted link once, for plain files only (CSV, TXT, .apkg). Web pages and sites that
 * refuse the download get a message to copy the set's text instead. It never works around a
 * site's blocks.
 */
final class LinkFetcher {
    static final int MAX_BYTES = 20 * 1024 * 1024;
    static final String COPY_TEXT = "That link can't be read here. Open it, copy the set's text, and paste it instead.";

    record Download(byte[] body, String fileName, String contentType) {
    }

    static final class Refused extends Exception {
        Refused(String message) {
            super(message);
        }
    }

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();

    private LinkFetcher() {
    }

    static Download fetch(String link) throws Refused {
        URI uri;
        try {
            uri = URI.create(link.strip());
        } catch (IllegalArgumentException e) {
            throw new Refused("That doesn't look like a link.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !scheme.equals("http")) throw new Refused("Only http and https links work.");
        try {
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                    .header("User-Agent", "Minecraft Study Mode flashcard importer").GET().build();
            HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() != 200) {
                res.body().close();
                throw new Refused(COPY_TEXT);
            }
            String type = res.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
            String path = res.uri().getPath() == null ? "" : res.uri().getPath();
            String name = path.substring(path.lastIndexOf('/') + 1);
            if (type.contains("text/html") || type.contains("xhtml")) {
                res.body().close();
                throw new Refused(COPY_TEXT);
            }
            byte[] body = readLimited(res.body());
            return new Download(body, name, type);
        } catch (Refused r) {
            throw r;
        } catch (Exception e) {
            throw new Refused(COPY_TEXT);
        }
    }

    private static byte[] readLimited(InputStream in) throws Exception {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new Refused("That file is too big (over 20 MB).");
            }
            return out.toByteArray();
        }
    }
}
