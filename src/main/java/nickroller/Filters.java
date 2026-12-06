package nickroller;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether a rolled name is worth claiming. Pure logic (no game, no settings objects), so
 * the self test can run it on its own. A name passes when any filter that's on accepts it and none
 * of the Never words is in it.
 */
final class Filters {
    /** A capital first letter, then lower case with one vowel (y counts) three or more times in a row: Jooob, Bruuuh. */
    static final Pattern TRIPLED_VOWEL = Pattern.compile("^[A-Z][a-z]*([aeiouy])\\1{2,}[a-z]*$");
    /** What Hypixel nicks look like. */
    static final Pattern NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    /** Which filters are on, and the word lists (lower case). */
    static final class Config {
        boolean legacy = true, legacyNow = true, vowels = true, four, five;
        List<String> contains = Collections.emptyList(), startsWith = Collections.emptyList(),
                endsWith = Collections.emptyList(), never = Collections.emptyList();
    }

    /** A filter's answer: accepted or not, and why (shown in chat). */
    static final class Verdict {
        final boolean accepted, legacy;
        final String reason;

        private Verdict(boolean accepted, boolean legacy, String reason) {
            this.accepted = accepted;
            this.legacy = legacy;
            this.reason = reason;
        }

        static Verdict yes(String reason) { return new Verdict(true, false, reason); }

        static Verdict no(String reason) { return new Verdict(false, false, reason); }

        @Override public String toString() { return (accepted ? "yes: " : "no: ") + reason; }
    }

    private final Set<String> legacyNames;

    Filters(Set<String> legacyNames) { this.legacyNames = legacyNames; }

    int legacyCount() { return legacyNames.size(); }

    Verdict check(String name, Config c) {
        if (name == null || !NAME.matcher(name).matches()) return Verdict.no("not a valid name");
        String lower = name.toLowerCase(Locale.ROOT);
        for (String w : c.never) if (lower.contains(w)) return Verdict.no("has \"" + w + "\" (Never contains)");
        if (c.legacy && legacyNames.contains(lower)) return new Verdict(true, true, "legacy nick");
        if (c.vowels && TRIPLED_VOWEL.matcher(name).matches()) return Verdict.yes("tripled vowel");
        if (c.four && name.length() == 4) return Verdict.yes("4 letters");
        if (c.five && name.length() == 5) return Verdict.yes("5 letters");
        for (String w : c.contains) if (lower.contains(w)) return Verdict.yes("contains \"" + w + "\"");
        for (String w : c.startsWith) if (lower.startsWith(w)) return Verdict.yes("starts with \"" + w + "\"");
        for (String w : c.endsWith) if (lower.endsWith(w)) return Verdict.yes("ends with \"" + w + "\"");
        return Verdict.no(anyOn(c) ? "no filter matched" : "every filter is off");
    }

    static boolean anyOn(Config c) {
        return c.legacy || c.vowels || c.four || c.five || !c.contains.isEmpty() || !c.startsWith.isEmpty() || !c.endsWith.isEmpty();
    }

    /** "Ab, cd ,EF" -> [ab, cd, ef]: what the text boxes hold. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String w : text.split(",")) {
            String t = w.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        return out;
    }

    /** The legacy list file: one name per line, # starts a note. Lower case, no duplicates. */
    static Set<String> readLegacy(InputStream in) throws IOException {
        Set<String> out = new HashSet<>();
        if (in == null) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                out.add(t.toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }
}
