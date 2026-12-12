package dev.recall.server;

import dev.recall.core.Importer;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Reads the first two fields of each note in an Anki .apkg deck. */
final class ApkgReader {
    static final String NEW_FORMAT = "This Anki deck uses Anki's newest format. In Anki, export it again with \"Support older Anki versions\" ticked.";

    private ApkgReader() {
    }

    static List<Importer.Pair> read(byte[] apkg) throws Exception {
        byte[] db = null;
        boolean onlyNewFormat = false;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(apkg))) {
            ZipEntry e;
            byte[] legacy = null;
            while ((e = zip.getNextEntry()) != null) {
                String n = e.getName();
                if (n.equals("collection.anki21")) db = zip.readAllBytes();
                else if (n.equals("collection.anki2")) legacy = zip.readAllBytes();
                else if (n.equals("collection.anki21b")) onlyNewFormat = true;
            }
            if (db == null) db = legacy;
        }
        if (db == null) throw new IllegalArgumentException(onlyNewFormat ? NEW_FORMAT : "That isn't an Anki deck.");
        Path tmp = Files.createTempFile("recall-apkg", ".db");
        try {
            Files.write(tmp, db);
            List<Importer.Pair> pairs = new ArrayList<>();
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + tmp);
                 Statement s = c.createStatement();
                 ResultSet rs = s.executeQuery("select flds from notes")) {
                while (rs.next()) {
                    String[] f = rs.getString(1).split("\u001f", -1);
                    if (f.length < 2) continue;
                    String a = clean(f[0]);
                    String b = clean(f[1]);
                    if (!a.isEmpty() && !b.isEmpty()) pairs.add(new Importer.Pair(a, b));
                }
            }
            // Old-format exports from new Anki only hold a "please update" note.
            if (onlyNewFormat && pairs.size() <= 1) throw new IllegalArgumentException(NEW_FORMAT);
            return pairs;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Strips HTML tags, sound tags and common entities from an Anki field. */
    static String clean(String html) {
        String s = html.replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]*>", "")
                .replaceAll("\\[sound:[^]]*]", "")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'");
        return s.replaceAll("\\s+", " ").strip();
    }
}
