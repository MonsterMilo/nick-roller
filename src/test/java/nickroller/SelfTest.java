package nickroller;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import prism.api.Logger;

/** Checks the filters, the book reader and the history without a game. Run by {@code gradle check}. */
public final class SelfTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        filters();
        legacyList();
        book();
        history();
        if (!NickRollerPlugin.duration(59_000).equals("59s") || !NickRollerPlugin.duration(83_000).equals("1m 23s")
                || !NickRollerPlugin.duration(3_720_000).equals("1h 2m")) fail("duration");
        checks++;
        System.out.println("nick roller self test ok (" + checks + " checks)");
    }

    private static void filters() {
        Filters f = new Filters(Collections.singleton("bruuuh"));
        Filters.Config c = new Filters.Config();
        c.legacy = false;
        yes(f, c, "Jooob", "tripled vowel");
        yes(f, c, "Bruuuh", "tripled vowel");
        yes(f, c, "Yyyyikes", "tripled vowel");   // y counts
        no(f, c, "Steve", "no filter matched");
        no(f, c, "jooob", "no filter matched");    // needs a capital first letter
        no(f, c, "JOOOB", "no filter matched");    // then lower case
        no(f, c, "Jo0ob", "no filter matched");
        no(f, c, "ab", "not a valid name");
        no(f, c, "Way_too_long_name_x", "not a valid name");
        no(f, c, "Bad-name", "not a valid name");
        no(f, c, null, "not a valid name");

        c.legacy = true;
        Filters.Verdict v = f.check("BRUUUH", c);
        if (!v.accepted || !v.legacy || !v.reason.equals("legacy nick")) fail("legacy: " + v);
        checks++;

        c.never = Filters.words("ooo");
        no(f, c, "Jooob", "has \"ooo\" (Never contains)");   // Never wins over every filter
        c.never = Collections.emptyList();

        c.vowels = false;
        c.legacy = false;
        no(f, c, "Jooob", "every filter is off");
        if (Filters.anyOn(c)) fail("anyOn with every filter off");
        c.four = true;
        yes(f, c, "Abcd", "4 letters");
        no(f, c, "Abcde", "no filter matched");
        c.five = true;
        yes(f, c, "Abcde", "5 letters");
        c.four = false;
        c.five = false;
        c.contains = Filters.words("dragon");
        yes(f, c, "xXDragonXx", "contains \"dragon\"");
        c.contains = Collections.emptyList();
        c.startsWith = Filters.words("mr");
        yes(f, c, "MrSnow", "starts with \"mr\"");
        no(f, c, "SnowMr", "no filter matched");
        c.startsWith = Collections.emptyList();
        c.endsWith = Filters.words("yt");
        yes(f, c, "SnowYT", "ends with \"yt\"");

        List<String> w = Filters.words(" Ab, cd ,EF,,ab ");
        if (!w.equals(Arrays.asList("ab", "cd", "ef"))) fail("words: " + w);
        if (!Filters.words(null).isEmpty() || !Filters.words("  ").isEmpty()) fail("words of nothing");
        checks += 2;
    }

    private static void legacyList() throws Exception {
        Set<String> names;
        try (InputStream in = SelfTest.class.getResourceAsStream("/legacy-nicks.txt")) {
            if (in == null) fail("legacy-nicks.txt isn't in the jar");
            names = Filters.readLegacy(in);
        }
        if (names.size() != 144) fail("legacy list has " + names.size() + " names, NickBot's has 144");
        for (String n : names) {
            if (!Filters.NAME.matcher(n).matches()) fail("legacy name isn't a valid name: " + n);
            if (!n.equals(n.toLowerCase(java.util.Locale.ROOT))) fail("legacy names are kept lower case: " + n);
        }
        if (!names.contains("amaaazing") || !names.contains("bruuuh")) fail("legacy list misses its first words");
        Set<String> notes = Filters.readLegacy(new java.io.ByteArrayInputStream("# note\n\n  Abc \nABC\n".getBytes(StandardCharsets.UTF_8)));
        if (!notes.equals(Collections.singleton("abc"))) fail("readLegacy: " + notes);
        checks += 3;
    }

    private static void book() {
        // Hypixel's nick book: the name, then USE NAME (claims it) and TRY AGAIN
        String page = "{\"text\":\"\",\"extra\":[\"We've generated a random username for you:\\n\\n\",{\"text\":\"Jooob\",\"bold\":true},"
                + "\"\\n\\n\\n\",{\"text\":\"       USE NAME\",\"color\":\"dark_green\",\"bold\":true,\"underlined\":true,"
                + "\"clickEvent\":{\"action\":\"run_command\",\"value\":\"/nick actuallyset Jooob respawn\"},"
                + "\"hoverEvent\":{\"action\":\"show_text\",\"value\":\"Click here to use this name.\"}},\"\\n\","
                + "{\"text\":\"       TRY AGAIN\",\"clickEvent\":{\"action\":\"run_command\",\"value\":\"/nick help setrandom\"}}]}";
        Book.Offer o = Book.read(Collections.singletonList(page));
        if (o == null || !o.name.equals("Jooob") || !o.claim.equals("/nick actuallyset Jooob respawn")) fail("nick book: " + o);
        // a book before it: the name comes from the click, whatever the text says
        o = Book.read(Arrays.asList("{\"text\":\"Pick a rank\"}", "[\"\",{\"text\":\"Steve\"},{\"text\":\"USE\",\"clickEvent\":"
                + "{\"action\":\"run_command\",\"value\":\"/nick actuallyset Bruuuh\"}}]"));
        if (o == null || !o.name.equals("Bruuuh") || !o.claim.equals("/nick actuallyset Bruuuh")) fail("click names it: " + o);
        // no button: a piece of text that is a whole name, not a word of a sentence
        o = Book.read(Collections.singletonList("{\"text\":\"We've generated a random username for you:\\n\\n§0§lAngeeeel\\n\\nClick here\"}"));
        if (o == null || !o.name.equals("Angeeeel") || !o.claim.equals("/nick actuallyset Angeeeel")) fail("text fallback: " + o);
        o = Book.read(Collections.singletonList("Your random name:\n Blaaaade \nUSE NAME"));   // a plain text page
        if (o == null || !o.name.equals("Blaaaade")) fail("plain page: " + o);
        // not a nick book
        if (Book.read(Collections.singletonList("{\"text\":\"Welcome to the server, have fun!\"}")) != null) fail("a book without a name");
        if (Book.read(Collections.singletonList("{\"text\":\"Click here\",\"clickEvent\":{\"action\":\"run_command\",\"value\":\"/nick actuallyset\"}}")) != null)
            fail("an actuallyset button without a name");
        if (Book.read(Collections.<String>emptyList()) != null || Book.read(null) != null) fail("no pages");
        if (Book.read(Collections.singletonList("{broken json")) != null) fail("broken JSON");
                // the rank page (no button, no "random"): no name, never "DEFAULT"
        if (Book.read(Collections.singletonList("{\"text\":\"Choose a rank:\\n\\nDEFAULT\\nVIP\\nMVP\"}")) != null) fail("rank page read as a name");
        // the closing book confirms the claim
        String done = "{\"text\":\"\",\"extra\":[\"You have finished setting up your nickname!\\n\\nYou are now nicked as \",{\"text\":\"Jooob\",\"bold\":true},\".\"]}";
        if (!"Jooob".equals(Book.nickedAs(Collections.singletonList(done)))) fail("closing book: " + Book.nickedAs(Collections.singletonList(done)));
        if (Book.nickedAs(Collections.singletonList(page)) != null || Book.nickedAs(null) != null) fail("not a closing book");
        if (!NickRollerPlugin.shortReason("You are sending commands too fast! Please slow down.").equals("Hypixel asked to slow down")) fail("short reason");
        checks += 11;
    }

    private static void history() throws Exception {
        Path dir = Files.createTempDirectory("nickroller");
        Path file = dir.resolve("data").resolve("history.jsonl");
        StringBuilder warned = new StringBuilder();
        Logger log = new Logger() {
            @Override public void info(String message) {}
            @Override public void warn(String message) { warned.append(message); }
            @Override public void error(String message, Throwable t) { warned.append(message); }
        };
        History h = new History(file, log);
        if (!h.newest(5).isEmpty()) fail("history before anything was claimed");
        h.add("Jooob", 41, 83_000, "tripled vowel");
        Files.write(file, "{\"name\":\"Brok\n".getBytes(StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.APPEND);   // cut off
        h.add("Bruuuh", 7, 15_000, "contains \"uuu\"");
        List<History.Entry> list = h.newest(5);
        if (list.size() != 2) fail("history entries: " + list.size());
        History.Entry e = list.get(0);
        if (!e.name.equals("Bruuuh") || e.rolls != 7 || e.ms != 15_000 || !e.filter.equals("contains \"uuu\"") || e.at <= 0)
            fail("newest entry: " + e.name + " " + e.rolls + " " + e.ms + " " + e.filter);
        if (!list.get(1).name.equals("Jooob") || h.newest(1).size() != 1) fail("history order or limit");
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith("{\"name\":\"Bruuuh\"") && !line.endsWith("}")) fail("an entry spread over lines: " + line);
        }
        if (warned.length() > 0) fail("history warned: " + warned);
        if (!History.date(0L).matches("[A-Z][a-z]{2} \\d{1,2}, \\d{4}")) fail("date: " + History.date(0L));
        checks += 4;
    }

    private static void yes(Filters f, Filters.Config c, String name, String reason) {
        Filters.Verdict v = f.check(name, c);
        if (!v.accepted || !v.reason.equals(reason)) fail(name + " should be accepted (" + reason + "): " + v);
        checks++;
    }

    private static void no(Filters f, Filters.Config c, String name, String reason) {
        Filters.Verdict v = f.check(name, c);
        if (v.accepted || !v.reason.equals(reason)) fail(name + " should be turned down (" + reason + "): " + v);
        checks++;
    }

    private static void fail(String what) {
        System.err.println("FAIL: " + what);
        System.exit(1);
    }
}
