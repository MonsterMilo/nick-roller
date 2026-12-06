package nickroller;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import prism.api.Plugin;
import prism.api.PluginContext;
import prism.api.Subscription;
import prism.api.alert.AlertKind;
import prism.api.alert.Route;
import prism.api.chat.Button;
import prism.api.chat.Style;
import prism.api.command.Command;
import prism.api.command.CommandCall;
import prism.api.command.CommandException;
import prism.api.event.ChatReceiveEvent;
import prism.api.event.DisconnectEvent;
import prism.api.event.LocationEvent;
import prism.api.event.PacketReceiveEvent;
import prism.api.game.Item;
import prism.api.game.LocalPlayer;
import prism.api.hypixel.Location;
import prism.api.settings.Section;
import prism.api.settings.Setting;

/**
 * Nick Roller: asks Hypixel for random nicks one after another (/nick help setrandom), reads each
 * name from the book Hypixel opens, and claims the first one that passes your filters
 * (/nick actuallyset). It only runs after you start it, and stops on a claim, a server change, a
 * disconnect, its roll limit, or three failed rolls in a row. Everything here runs on the client
 * thread except the packet handler, which only hands over to it.
 */
public final class NickRollerPlugin implements Plugin {
    /** Hypixel's lines while it makes a name: hidden while rolling. */
    private static final Pattern WORKING = Pattern.compile("^(Generating a unique random name|Processing request)\\. Please wait", Pattern.CASE_INSENSITIVE);
    private static final Pattern NICKED = Pattern.compile("^You are (?:now|already) nicked as ([A-Za-z0-9_]{1,16})!");
    /** Hypixel turning a roll down. */
    private static final Pattern REFUSED = Pattern.compile("^(Command Failed: This command is on cooldown|You are sending commands too fast|"
            + "You can't use this command|You must be in a lobby|You do not have permission|Unknown command)", Pattern.CASE_INSENSITIVE);
    /** A roll whose book doesn't come in this long failed. */
    private static final long BOOK_WAIT = Long.getLong("nickroller.bookWait", 5000L);
    private static final int FAILS_TO_STOP = 3;
    /** A claim Hypixel doesn't confirm in this long didn't work. */
    private static final long CLAIM_WAIT = Long.getLong("nickroller.claimWait", 15000L);

    private PluginContext ctx;
    private Filters filters;
    private History history;
    private AlertKind found;

    private Setting<Boolean> askFirst, hideBook, legacy, legacyNow, vowels, four, five;
    private Setting<Integer> gap, stopAfter;
    private Setting<String> contains, startsWith, endsWith, never;

    // the run (client thread only)
    private boolean rolling, waiting;
    private int rolls, fails;
    private long startedAt, sentAt, nextAt;
    private String last, lastProblem;
    /** A match waiting for Claim or Skip (Ask first), or one being claimed. */
    private Book.Offer asking, claiming;
    private String askingWhy;
    private Subscription actionBar;
    /** Set by the packet handler (network thread): a nick book is on its way to the client thread. */
    private volatile boolean expectBook;

    @Override
    public void onEnable(PluginContext ctx) {
        this.ctx = ctx;
        Set<String> names;
        try (InputStream in = NickRollerPlugin.class.getResourceAsStream("/legacy-nicks.txt")) {
            names = Filters.readLegacy(in);
        } catch (IOException e) {
            ctx.log().warn("Couldn't read the legacy nicks list: " + e.getMessage());
            names = Collections.emptySet();
        }
        filters = new Filters(names);
        history = new History(ctx.dataFolder().resolve("history.jsonl"), ctx.log());

        Section r = ctx.settings().section("rolling", "Rolling");
        askFirst = r.toggle("askFirst", "Ask first", true).describe("Asks before claiming a name, with Claim and Skip buttons");
        gap = r.slider("gap", "Seconds between rolls", 2, 1, 10).describe("How long to wait between two random names");
        stopAfter = r.slider("stopAfter", "Stop after", 500, 50, 2000).describe("Stops after this many rolls without a claim");
        hideBook = r.toggle("hideBook", "Hide the book", true).describe("Hides Hypixel's nick book and its wait lines while rolling");

        Section f = ctx.settings().section("filters", "Filters");
        legacy = f.toggle("legacy", "Legacy nicks", true).describe("Names on the legacy nicks list (" + names.size() + " names)");
        legacyNow = f.toggle("legacyNow", "Claim legacy right away", true).describe("Legacy nicks are claimed without asking first").needs(legacy);
        vowels = f.toggle("vowels", "Tripled vowel", true).describe("A capital first letter and one vowel 3+ times in a row, like Jooob");
        four = f.toggle("four", "4-letter names", false).describe("Any name with 4 letters");
        five = f.toggle("five", "5-letter names", false).describe("Any name with 5 letters");
        contains = f.text("contains", "Contains", "").describe("Names containing any of these words, comma separated");
        startsWith = f.text("startsWith", "Starts with", "").describe("Names starting with any of these words, comma separated");
        endsWith = f.text("endsWith", "Ends with", "").describe("Names ending with any of these words, comma separated");
        never = f.text("never", "Never contains", "").describe("Names with any of these words are skipped, even if a filter matched");

        found = ctx.alerts().kind("found", "Name found", 0xFFFF55FF, Route.CARD, Route.SOUND);

        ctx.commands().register(Command.builder("nickroll")
                .description("Rolls random nicks until one passes your filters")
                .usage("[status | test <name> | history | claim | skip]")
                .executes(this::command)
                .build());
        ctx.events().on(PacketReceiveEvent.class, this::packet);
        ctx.events().on(ChatReceiveEvent.class, this::chat);
        ctx.events().on(LocationEvent.class, e -> ctx.scheduler().runOnClientThread(() -> moved(e.location())));
        ctx.events().on(DisconnectEvent.class, e -> ctx.scheduler().runOnClientThread(() -> cancel("you disconnected")));
        ctx.scheduler().every(250, this::tick);
    }

    @Override
    public void onDisable() {
        rolling = false;
        expectBook = false;
    }

    // ------------------------------------------------------------------ commands

    private void command(CommandCall call) throws CommandException {
        List<String> args = call.args();
        String sub = args.isEmpty() ? "" : args.get(0).toLowerCase(Locale.ROOT);
        switch (sub) {
            case "":
                if (rolling || asking != null) stop("stopped", true);
                else start();
                break;
            case "stop":
                stop("stopped", true);
                break;
            case "status":
                status();
                break;
            case "test":
                if (args.size() < 2) throw new CommandException("Usage: /nickroll test <name>");
                Filters.Verdict v = filters.check(args.get(1), config());
                ctx.game().say(Style.VALUE + args.get(1) + Style.TEXT + (v.accepted ? " would be claimed" : " wouldn't be claimed")
                        + Style.DASH + (v.accepted ? Style.GOOD : Style.BAD) + v.reason);
                break;
            case "history":
                showHistory();
                break;
            case "claim":
                claim();
                break;
            case "skip":
                skip();
                break;
            default:
                throw new CommandException("Usage: /nickroll [status | test <name> | history | claim | skip]");
        }
    }

    private void start() throws CommandException {
        Location loc = ctx.hypixel().location();
        if (loc == null) throw new CommandException("Nick Roller works on Hypixel only");
        if (loc.lobby() == null) throw new CommandException("Go to a lobby first: Hypixel only lets you nick in lobbies");
        Filters.Config c = config();
        if (!Filters.anyOn(c)) throw new CommandException("Every filter is off: turn one on first");
        rolling = true;
        waiting = false;
        rolls = 0;
        fails = 0;
        last = null;
        lastProblem = null;
        startedAt = System.currentTimeMillis();
        nextAt = startedAt;
        if (ctx.game().visuals() != null && actionBar == null) actionBar = ctx.game().visuals().actionBar(this::actionBarLine);
        ctx.game().say("Rolling nicks. " + Style.VALUE + "/nickroll" + Style.TEXT + " to stop.");
    }

    /** Stops for good: the run's over (claimed, stopped, a limit). */
    private void stop(String why, boolean say) {
        boolean was = rolling || asking != null;
        rolling = false;
        waiting = false;
        expectBook = false;
        asking = null;
        if (actionBar != null) {
            actionBar.cancel();
            actionBar = null;
        }
        if (was && say) ctx.game().say("Nick Roller " + why + " after " + Style.NUMBER + rolls + Style.TEXT + " rolls (" + took() + ").");
    }

    /** Something outside forced it off: a server change or a disconnect. */
    private void cancel(String why) {
        if (claiming != null) return;   // the claim's own "You are now nicked" line ends it
        if (asking != null) {
            Book.Offer was = asking;
            stop("stopped", false);
            ctx.game().say("Didn't claim " + Style.VALUE + was.name + Style.TEXT + ": " + why + ".");
        } else if (rolling) {
            stop("stopped (" + why + ")", true);
        }
    }

    private void moved(Location loc) {
        if (rolling || asking != null) cancel("you changed server");
    }

    private void claim() throws CommandException {
        if (asking == null) throw new CommandException("No name is waiting to be claimed");
        Book.Offer o = asking;
        asking = null;
        sendClaim(o, askingWhy);
    }

    private void skip() throws CommandException {
        if (asking == null) throw new CommandException("No name is waiting");
        ctx.game().say("Skipped " + Style.VALUE + asking.name + Style.TEXT + ", rolling on.");
        asking = null;
        rolling = true;
        nextAt = System.currentTimeMillis();
    }

    private void sendClaim(Book.Offer o, String why) {
        claiming = o;
        rolling = false;
        claimWhy = why;
        claimSentAt = System.currentTimeMillis();
        ctx.game().sendChat(o.claim);
    }

    private String claimWhy;
    private long claimSentAt;

    private void status() {
        Filters.Config c = config();
        StringBuilder on = new StringBuilder();
        if (c.legacy) on.append(", legacy nicks");
        if (c.vowels) on.append(", tripled vowel");
        if (c.four) on.append(", 4 letters");
        if (c.five) on.append(", 5 letters");
        if (!c.contains.isEmpty()) on.append(", contains ").append(String.join("/", c.contains));
        if (!c.startsWith.isEmpty()) on.append(", starts with ").append(String.join("/", c.startsWith));
        if (!c.endsWith.isEmpty()) on.append(", ends with ").append(String.join("/", c.endsWith));
        String state = asking != null ? "waiting for Claim or Skip on " + Style.VALUE + asking.name + Style.TEXT
                : rolling ? "rolling" : "not rolling";
        ctx.game().say("Nick Roller" + Style.SEP + state + ", " + Style.NUMBER + rolls + Style.TEXT + " rolls"
                + (startedAt > 0 && (rolling || asking != null) ? " in " + took() : "")
                + (last != null ? ", last " + Style.VALUE + last : ""));
        ctx.game().say("Filters on: " + Style.VALUE + (on.length() == 0 ? "none" : on.substring(2))
                + (c.never.isEmpty() ? "" : Style.TEXT + ", never " + Style.VALUE + String.join("/", c.never)));
        if (lastProblem != null) ctx.game().say("Last problem: " + Style.BAD + lastProblem);
    }

    private void showHistory() {
        List<History.Entry> list = history.newest(10);
        if (list.isEmpty()) {
            ctx.game().say("No names claimed yet.");
            return;
        }
        ctx.game().say("Claimed names, newest first:");
        for (int i = 0; i < list.size(); i++) {
            History.Entry e = list.get(i);
            ctx.game().chat(Style.row(Style.VALUE + e.name + Style.DASH + e.rolls + " rolls, "
                    + duration(e.ms) + ", " + e.filter + Style.source(History.date(e.at)), i == list.size() - 1));
        }
    }

    // ------------------------------------------------------------------ rolling

    private void tick() {
        long now = System.currentTimeMillis();
        if (claiming != null && now - claimSentAt >= CLAIM_WAIT) {
            Book.Offer o = claiming;
            claiming = null;
            stop("stopped", false);
            ctx.game().say(Style.BAD + "Hypixel didn't confirm " + Style.VALUE + o.name + Style.BAD + ", so it may not be yours."
                    + Style.TEXT + " " + Style.VALUE + "/nickroll" + Style.TEXT + " to roll again.");
            return;
        }
        if (!rolling || ctx.game().player() == null) return;
        if (waiting) {
            if (now - sentAt < BOOK_WAIT) return;
            waiting = false;
            expectBook = false;
            failed("no book came back");
            return;
        }
        if (now < nextAt) return;
        if (rolls >= stopAfter.get()) {
            stop("stopped at its limit", true);
            return;
        }
        waiting = true;
        expectBook = true;
        sentAt = now;
        nextAt = now + gap.get() * 1000L;
        ctx.game().sendChat("/nick help setrandom");
    }

    private void failed(String problem) {
        lastProblem = problem;
        if (++fails >= FAILS_TO_STOP) {
            stop("stopped (" + problem + ", " + FAILS_TO_STOP + " times in a row)", true);
        }
    }

    /** Network thread: the nick book opening. Hidden if asked, read on the client thread. */
    private void packet(PacketReceiveEvent e) {
        if (!expectBook || !"S3FPacketCustomPayload".equals(e.name())) return;
        if (!"MC|BOpen".equals(channel(e.packet()))) return;
        expectBook = false;
        if (hideBook.get()) e.cancel();
        // the book reached your hand just before this packet; the game handles that first
        ctx.scheduler().runOnClientThread(this::bookOpened);
    }

    private void bookOpened() {
        if (!rolling || !waiting) return;
        waiting = false;
        LocalPlayer me = ctx.game().player();
        Item held = me == null ? null : me.heldItem();
        Book.Offer offer = held == null || !"minecraft:written_book".equals(held.id()) ? null : Book.read(held.pages());
        if (offer == null) {
            failed("couldn't read a name from the book");
            return;
        }
        fails = 0;
        rolls++;
        last = offer.name;
        Filters.Verdict v = filters.check(offer.name, config());
        if (!v.accepted) return;
        if (askFirst.get() && !(v.legacy && legacyNow.get())) {
            rolling = false;
            asking = offer;
            askingWhy = v.reason;
            found.send(offer.name, "(" + v.reason + ")");
            ctx.game().say("Found " + Style.VALUE + offer.name + Style.TEXT + " (" + v.reason + ")",
                    "§7Roll " + rolls + ", " + took() + "\n§7Claim takes it, Skip rolls on.",
                    Button.of("§a[Claim]", "§7Click to claim §f" + offer.name, "/nickroll claim"),
                    Button.of("§c[Skip]", "§7Click to keep rolling", "/nickroll skip"));
            return;
        }
        ctx.game().say("Found " + Style.VALUE + offer.name + Style.TEXT + " (" + v.reason + "), claiming it.");
        sendClaim(offer, v.reason);
    }

    private void chat(ChatReceiveEvent e) {
        if (e.type() == ChatReceiveEvent.Type.ACTION_BAR) return;
        String line = e.message().trim();
        if ((rolling || claiming != null) && hideBook.get() && WORKING.matcher(line).find()) {
            e.cancel();
            return;
        }
        Matcher m = NICKED.matcher(line);
        if (m.find() && claiming != null && System.currentTimeMillis() - claimSentAt < CLAIM_WAIT) {
            Book.Offer o = claiming;
            claiming = null;
            long ms = System.currentTimeMillis() - startedAt;
            history.add(m.group(1), rolls, ms, claimWhy == null ? "" : claimWhy);
            stop("done", false);
            ctx.game().say("Nicked as " + Style.GOOD + m.group(1) + Style.TEXT + " after " + Style.NUMBER + rolls
                    + Style.TEXT + " rolls (" + duration(ms) + ").");
            if (!o.name.equalsIgnoreCase(m.group(1))) ctx.log().info("claimed " + o.name + " but Hypixel says " + m.group(1));
            return;
        }
        if (rolling && waiting && REFUSED.matcher(line).find()) {
            waiting = false;
            expectBook = false;
            failed(line);
        }
    }

    // ------------------------------------------------------------------ bits

    private Filters.Config config() {
        Filters.Config c = new Filters.Config();
        c.legacy = legacy.get();
        c.legacyNow = legacyNow.get();
        c.vowels = vowels.get();
        c.four = four.get();
        c.five = five.get();
        c.contains = Filters.words(contains.get());
        c.startsWith = Filters.words(startsWith.get());
        c.endsWith = Filters.words(endsWith.get());
        c.never = Filters.words(never.get());
        return c;
    }

    private String actionBarLine() {
        if (asking != null) return "§7Nick Roller: §f" + asking.name + " §7found, Claim or Skip in chat";
        if (!rolling) return null;
        return "§7Nick Roller: §e" + rolls + " §7rolls" + (last != null ? " §8· §7last §f" + last : "");
    }

    private String took() { return duration(System.currentTimeMillis() - startedAt); }

    static String duration(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m " + (s % 60) + "s";
        return (s / 3600) + "h " + (s % 3600 / 60) + "m";
    }

    /** The custom payload packet's channel: its one String field, the same on every client. */
    private static String channel(Object packet) {
        try {
            for (Class<?> c = packet.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() != String.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    return (String) f.get(packet);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
        return null;
    }
}
