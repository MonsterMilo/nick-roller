package nickroller;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import prism.api.Logger;
import prism.api.json.Json;

/**
 * The names you claimed, one JSON object per line in the plugin's data folder:
 * {@code {"name":"Jooob","rolls":41,"ms":83000,"filter":"tripled vowel","at":1765000000000}}.
 */
final class History {
    /** One claimed name. */
    static final class Entry {
        final String name, filter;
        final int rolls;
        final long ms, at;

        Entry(String name, int rolls, long ms, String filter, long at) {
            this.name = name;
            this.rolls = rolls;
            this.ms = ms;
            this.filter = filter;
            this.at = at;
        }
    }

    private final Path file;
    private final Logger log;

    History(Path file, Logger log) {
        this.file = file;
        this.log = log;
    }

    synchronized void add(String name, int rolls, long ms, String filter) {
        // one line per name (Json.write spreads objects over several lines): strings escaped by it
        String line = "{\"name\":" + Json.write(name).trim() + ",\"rolls\":" + rolls + ",\"ms\":" + ms
                + ",\"filter\":" + Json.write(filter == null ? "" : filter).trim() + ",\"at\":" + System.currentTimeMillis() + "}";
        try {
            Files.createDirectories(file.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                w.write(line);
                w.newLine();
            }
        } catch (IOException e) {
            log.warn("Couldn't save the claimed name: " + e.getMessage());
        }
    }

    /** Up to {@code n} entries, newest first. Lines that can't be read are skipped. */
    synchronized List<Entry> newest(int n) {
        List<Entry> out = new ArrayList<>();
        if (!Files.exists(file)) return out;
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Couldn't read the claimed names: " + e.getMessage());
            return out;
        }
        Collections.reverse(lines);
        for (String l : lines) {
            if (out.size() >= n) break;
            if (l.trim().isEmpty()) continue;
            try {
                Object o = Json.parse(l);
                String name = Json.str(o, "name");
                if (name == null) continue;
                String filter = Json.str(o, "filter");
                out.add(new Entry(name, Json.num(o, "rolls", 0).intValue(), Json.num(o, "ms", 0).longValue(),
                        filter == null ? "" : filter, Json.num(o, "at", 0).longValue()));
            } catch (RuntimeException e) {
                // a broken line (the game closed while writing): skip it
            }
        }
        return out;
    }

    /** "Dec 6, 2026". */
    static String date(long at) { return new SimpleDateFormat("MMM d, yyyy").format(new Date(at)); }
}
