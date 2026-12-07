package nickroller;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import prism.api.json.Json;

/**
 * Reads Hypixel's nick book: the name it offers and the command its "use this name" button runs.
 * Each page is a JSON text component. The button's click runs {@code /nick actuallyset <name> ...},
 * which names the offer exactly; without one, in a book that says it made a random name, the name is the
 * first piece of text (a text component, or a line of it) that is a whole name on its own, as NickBot reads it.
 */
final class Book {
    /** What a book offers: the name, and the command that claims it. */
    static final class Offer {
        final String name, claim;

        Offer(String name, String claim) {
            this.name = name;
            this.claim = claim;
        }

        @Override public String toString() { return name + " (" + claim + ")"; }
    }

    private Book() {}

    /** The offer in these pages, or null when the book has none (not a nick book). */
    static Offer read(List<String> pages) {
        if (pages == null || pages.isEmpty()) return null;
        List<String> texts = new ArrayList<>(), clicks = new ArrayList<>();
        for (String page : pages) {
            if (page == null) continue;
            String t = page.trim();
            Object json = null;
            if (t.startsWith("{") || t.startsWith("[") || t.startsWith("\"")) {
                try {
                    json = Json.parse(t);
                } catch (RuntimeException e) {
                    json = null;   // not JSON after all: plain text
                }
            }
            if (json == null) texts.add(t);
            else walk(json, texts, clicks);
        }
        for (String c : clicks) {
            String[] w = c.trim().split("\\s+");
            if (w.length >= 3 && w[0].equalsIgnoreCase("/nick") && w[1].toLowerCase(Locale.ROOT).equals("actuallyset")
                    && Filters.NAME.matcher(w[2]).matches()) {
                return new Offer(w[2], c.trim());
            }
        }
        // no button: only a book that says it made a random name (not the rank or skin pages)
        if (!plain(String.join(" ", texts)).toLowerCase(Locale.ROOT).contains("random")) return null;
        for (String text : texts) {
            // a whole piece only: "We've generated a random username for you" holds no name
            for (String line : plain(text).split("\n")) {
                String part = line.trim();
                if (Filters.NAME.matcher(part).matches() && !COMMON.contains(part.toLowerCase(Locale.ROOT))) {
                    return new Offer(part, "/nick actuallyset " + part);
                }
            }
        }
        return null;
    }

    private static final java.util.regex.Pattern NICKED_AS = java.util.regex.Pattern.compile("nicked as (?:§.)*([A-Za-z0-9_]{1,16})\\b");

    /** The name in Hypixel's "You are now nicked as NAME" book, or null. */
    static String nickedAs(List<String> pages) {
        if (pages == null) return null;
        List<String> texts = new ArrayList<>(), clicks = new ArrayList<>();
        for (String page : pages) {
            if (page == null) continue;
            String t = page.trim();
            try {
                if (t.startsWith("{") || t.startsWith("[") || t.startsWith("\"")) walk(Json.parse(t), texts, clicks);
                else texts.add(t);
            } catch (RuntimeException e) {
                texts.add(t);
            }
        }
        java.util.regex.Matcher m = NICKED_AS.matcher(plain(String.join("", texts)).replaceAll("\\s+", " "));
        return m.find() ? m.group(1) : null;
    }

    /** All the book's text, plain and on one line (for the log and stop lines when it offers no name). */
    static String text(List<String> pages) {
        if (pages == null) return "";
        List<String> texts = new ArrayList<>(), clicks = new ArrayList<>();
        for (String page : pages) {
            if (page == null) continue;
            String t = page.trim();
            try {
                if (t.startsWith("{") || t.startsWith("[") || t.startsWith("\"")) walk(Json.parse(t), texts, clicks);
                else texts.add(t);
            } catch (RuntimeException e) {
                texts.add(t);
            }
        }
        return plain(String.join("", texts)).replaceAll("\\s+", " ").trim();
    }

    /** Words of the book's own text, never offered as names when there's no button to go by. */
    private static final List<String> COMMON = java.util.Arrays.asList("the", "you", "your", "use", "name", "names",
            "click", "here", "try", "again", "random", "nick", "nickname", "generated", "for", "and", "this", "that",
            "with", "want", "would", "like", "help", "back", "custom", "enter", "reuse", "new", "can", "will", "username", "skin",
            "rank", "yes", "no", "done", "cancel", "next", "previous", "page", "book", "nicked", "reset");

    private static void walk(Object node, List<String> texts, List<String> clicks) {
        if (node instanceof String) {
            texts.add((String) node);
        } else if (node instanceof List) {
            for (Object o : (List<?>) node) walk(o, texts, clicks);
        } else if (node instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) node;
            Object text = m.get("text");
            if (text instanceof String) texts.add((String) text);
            String action = Json.str(m, "clickEvent.action"), value = Json.str(m, "clickEvent.value");
            if ("run_command".equals(action) && value != null) clicks.add(value);
            Object extra = m.get("extra");
            if (extra instanceof List) walk(extra, texts, clicks);
        }
    }

    static String plain(String s) { return s == null ? "" : s.replaceAll("§.", ""); }
}
