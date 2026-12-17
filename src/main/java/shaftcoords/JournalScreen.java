package shaftcoords;

import at.hannibal2.skyhanni.features.mining.glacitemineshaft.MineshaftDetection;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * The Shaft Journal (/sss journal, Journal): this launch's session, every session as a table, and the all-time numbers
 * with your personal bests — what your own mineshafts held and how long you waited for them. Read-only, three tabs.
 */
final class JournalScreen extends Screen {
    private static final List<String> TABS = List.of("Session", "Sessions", "Shafts", "Stats");
    private static final List<String> SORTS = List.of("Recent", "Type", "Coins", "Broken", "Time");
    private static final int PAD = 6, ROW = 10, TOP = 48, CHART_H = 110, WHITE = 0xFFFFFFFF, BORDER = 0xFF303030, GREY = 0xAAAAAA;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ROOT);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final Map<String, String> KIND_NAME = new HashMap<>();   // AMBE to "Amber"
    private static final Map<String, Integer> KIND_COLOR = new HashMap<>(); // AMBE to SkyHanni's colour for it, RGB

    static {
        try {
            for (MineshaftDetection.MineshaftType t : MineshaftDetection.MineshaftType.values()) {
                String name = t.name(), key = name.substring(0, Math.min(4, name.length()));
                String shown = t.getDisplayName();
                KIND_NAME.putIfAbsent(key, shown == null ? key : shown.replaceFirst(" [12CL]$", ""));
                KIND_COLOR.putIfAbsent(key, t.getColor().toColor().getRGB() & 0xFFFFFF);
            }
        } catch (RuntimeException | LinkageError e) {
            ShaftCoords.LOG.warn("Can't read SkyHanni's mineshaft types for the journal", e);
        }
    }

    private final Screen parent;
    private int tab = TABS.size() - 1;
    private int sort;  // of SORTS, how Recent Shafts is ordered
    private List<JournalStats.Shaft> order = List.of();  // the shafts in that order, put in it once a rebuild, not once a frame
    private GuiGraphicsExtractor g;  // only while drawing, so the row helpers stay short
    private int px, pw, py, pb;      // the panel being filled: its text's left, its inner width, the next row's top, its bottom
    private int rh = ROW;            // a row's height, a pixel less on a short screen so the rows still fit the panel

    JournalScreen(Screen parent) {
        super(Component.literal("Shaft Journal"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        for (int i = 0; i < TABS.size(); i++) {
            int t = i;
            addRenderableWidget(Button.builder(Component.literal((tab == i ? "§e" : "") + TABS.get(i)), b -> {
                tab = t;
                rebuild();
            }).bounds(8 + i * 72, 22, 70, 20).build());
        }
        if (tab == 2) {
            order = sorted(Journal.INSTANCE.shafts());
            addRenderableWidget(Button.builder(Component.literal("Sort: " + SORTS.get(sort)), b -> {
                sort = (sort + 1) % SORTS.size();
                rebuild();
            }).bounds(8 + TABS.size() * 72, 22, 100, 20).build());
        }
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 - 50, height - 26, 100, 20).build());
    }

    private void rebuild() {
        clearWidgets();
        init();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        this.g = g;
        g.text(font, "§f§lShaft §bJournal", 8, 8, WHITE);
        List<JournalStats> runs = Journal.INSTANCE.runs();
        int h = Math.max(24, height - TOP - 46);
        rh = h >= 300 ? ROW : ROW - 1;
        switch (tab) {
            case 0 -> session(Journal.INSTANCE.session(), h);
            case 1 -> sessions(runs, h);
            case 2 -> shafts(order, h);
            default -> stats(runs, h);
        }
    }

    private void stats(List<JournalStats> runs, int h) {
        JournalStats all = JournalStats.sum(runs);
        int w = (width - 32) / 3;
        allTime(runs, all, 8, w, h);
        spawns(runs, all, 8 + w + 8, w, h);
        kinds(all, 8 + (w + 8) * 2, w, h);
        g.centeredText(font, "§8Counted from your own " + ProfitStats.count(all.shafts) + " shafts", width / 2, height - 40, WHITE);
    }

    private void allTime(List<JournalStats> runs, JournalStats all, int x, int w, int h) {
        panel(x, TOP, w, h);
        heading("All time");
        row("Shafts", ProfitStats.count(all.shafts));
        row("Sessions", ProfitStats.count(runs.size()));
        row("Time shafting", ProfitStats.time(all.activeMs));
        row("In shafts", ProfitStats.time(all.shaftMs));
        row("Powder", "§b" + ProfitStats.count(all.powder));
        row("Coins", "§6" + ProfitStats.coins(Journal.coins(all)));
        row("Gemstones broken", ProfitStats.count(all.gemstones));
        row("Broken / shaft", JournalStats.one(all.perShaft(all.gemstones)));
        py += PAD;
        heading("Corpses looted");
        for (Corpse c : Corpse.values()) corpseRow(c, all);
        py += PAD;
        heading("Personal bests");
        List<JournalStats> bests = JournalStats.forBests(runs);
        boolean any = !bests.isEmpty();
        long fast = 0;
        for (JournalStats r : runs) for (long s : r.spawns) if (fast == 0 || s < fast) fast = s;
        double fastAvg = 0;
        for (JournalStats r : bests) {
            double a = r.avgSpawn();
            if (a > 0 && (fastAvg == 0 || a < fastAvg)) fastAvg = a;
        }
        row("Fastest spawn", fast == 0 ? "§8—" : "§a" + ProfitStats.time(fast));
        row("Fastest session", fastAvg == 0 ? "§8—" : ProfitStats.time(Math.round(fastAvg)) + " §7avg");
        row("Shafts / h", or(any, JournalStats.one(best(bests, r -> r.perHour(r.shafts)))));
        row("Shafts / session", or(any, ProfitStats.count((long) best(bests, r -> r.shafts))));
        row("Broken / shaft", or(any, JournalStats.one(best(bests, r -> r.perShaft(r.gemstones)))));
        row("Lapis / shaft", or(any, JournalStats.one(best(bests, r -> r.perShaft(r.looted(Corpse.LAPIS))))));
        row("Powder / shaft", or(any, ProfitStats.count(Math.round(best(bests, r -> r.perShaft(r.powder))))));
        row("Gems / shaft", or(any, "≈" + JournalStats.one(best(bests, r -> r.perShaft(r.fineGems()))) + " §7Fine"));
        row("Coins / shaft", or(any, "§6" + ProfitStats.coins(best(bests, r -> r.perShaft(Journal.coins(r))))));
        row("Coins / h", or(any, "§6" + ProfitStats.coins(best(bests, r -> r.perHour(Journal.coins(r))))));
    }

    private void spawns(List<JournalStats> runs, JournalStats all, int x, int w, int h) {
        panel(x, TOP, w, h);
        double avg = all.avgSpawn();
        heading("Spawn time");
        row("All-time avg", avg == 0 ? "§8—" : ProfitStats.time(Math.round(avg)));
        List<JournalStats> timed = runs.stream().filter(r -> !r.spawns.isEmpty()).toList();
        List<JournalStats> last5 = timed.subList(Math.max(0, timed.size() - 5), timed.size());
        double recent = JournalStats.sum(last5).avgSpawn();
        long off = Math.round((recent - avg) / 1000.0);
        row("Last 5 sessions", recent == 0 ? "§8—" : ProfitStats.time(Math.round(recent))
                + (off == 0 ? "" : off > 0 ? " §c(" + off + "s slower)" : " §a(" + -off + "s faster)"));
        py += PAD;
        heading("Avg spawn per session");
        chart(timed.subList(Math.max(0, timed.size() - 12), timed.size()), avg);
        py += PAD;
        heading("Corpse % per shaft");
        for (Corpse c : Corpse.values()) {
            String name = "§" + c.format + capital(c.name());
            shareRow(name, c.color, all.shareWith(c), pct(all.shareWith(c)));
        }
    }

    /** The last sessions' average spawns as bars, with the all-time average across them. */
    private void chart(List<JournalStats> shown, double avg) {
        int high = Math.max(40, Math.min(CHART_H, pb - py - 70));  // the corpse rows under it come first on a short screen
        int left = px + 16, w = pw - 16, bottom = py + high;
        if (shown.isEmpty() || w <= 0) {
            g.text(font, "§8Nothing timed yet", px, py + 4, WHITE);
            py += 24;
            return;
        }
        double max = 0;
        for (JournalStats r : shown) max = Math.max(max, r.avgSpawn());
        long top = Math.max(60_000, (long) Math.ceil(Math.max(max, avg) / 60_000) * 60_000);
        for (long v = 60_000; v <= top; v += 60_000) {
            int y = bottom - (int) (high * v / top);
            g.fill(left, y, left + w, y + 1, BORDER);
            g.text(font, "§8" + v / 60_000 + "m", px, y - 4, WHITE);
        }
        int barW = Math.max(1, w / shown.size());
        for (int i = 0; i < shown.size(); i++) {
            int bh = (int) (high * shown.get(i).avgSpawn() / top), bx = left + i * barW;
            if (bh > 0) g.fill(bx, bottom - bh, bx + Math.max(1, barW - 2), bottom, 0xFF55DD55);
        }
        if (avg > 0) {
            int y = bottom - (int) (high * Math.min(avg, top) / top);
            g.fill(left, y, left + w, y + 1, 0xFFFFFF55);
        }
        py = bottom + 2;
        String last = dayLabel(shown.getLast().startedAt);
        g.text(font, "§8" + dayLabel(shown.getFirst().startedAt), px, py, WHITE);
        g.text(font, "§8" + last, px + pw - font.width(last), py, WHITE);
        py += 11;
        g.text(font, "§eYellow line §7all-time avg", px, py, WHITE);
        py += 11;
    }

    private void kinds(JournalStats all, int x, int w, int h) {
        panel(x, TOP, w, h);
        heading("Shaft types seen");
        List<Map.Entry<String, Integer>> sorted = desc(all.types);
        if (sorted.isEmpty()) {
            g.text(font, "§8No mineshafts yet", px, py, WHITE);
            return;
        }
        int most = sorted.getFirst().getValue();
        for (Map.Entry<String, Integer> e : sorted) {
            String key = e.getKey();
            int rgb = KIND_COLOR.getOrDefault(key, GREY);
            shareRow("§f" + KIND_NAME.getOrDefault(key, key), rgb, most == 0 ? 0 : e.getValue() / (double) most,
                    pct(all.shafts == 0 ? 0 : e.getValue() / (double) all.shafts));
        }
    }

    private void session(JournalStats live, int h) {
        if (live == null) {
            g.centeredText(font, "§7No mineshafts this session yet", width / 2, height / 2, WHITE);
            return;
        }
        panel(width / 2 - 120, TOP, 240, h);
        heading("This session");
        row("Started", live.startedAt == 0 ? "§8—" : CLOCK.format(Instant.ofEpochMilli(live.startedAt).atZone(ZoneId.systemDefault())));
        row("Shafts", ProfitStats.count(live.shafts));
        row("Time shafting", ProfitStats.time(live.activeMs));
        row("In shafts", ProfitStats.time(live.shaftMs));
        row("Powder", "§b" + ProfitStats.count(live.powder));
        row("Coins", "§6" + ProfitStats.coins(Journal.coins(live)));
        row("Gemstones broken", ProfitStats.count(live.gemstones));
        row("Gems", JournalStats.one(live.fineGems()) + " Fine");
        row("Shafts / h", JournalStats.one(live.perHour(live.shafts)));
        double avg = live.avgSpawn();
        long fast = 0;
        for (long s : live.spawns) if (fast == 0 || s < fast) fast = s;
        row("Avg spawn", avg == 0 ? "§8—" : ProfitStats.time(Math.round(avg)));
        row("Fastest spawn", fast == 0 ? "§8—" : "§a" + ProfitStats.time(fast));
        py += PAD;
        heading("Corpses looted");
        for (Corpse c : Corpse.values()) corpseRow(c, live);
        py += PAD;
        heading("Shafts run");
        for (Map.Entry<String, Integer> e : desc(live.types))
            row(KIND_NAME.getOrDefault(e.getKey(), e.getKey()), ProfitStats.count(e.getValue()));
    }

    /** Recent Shafts: a block per mineshaft you ran, newest first unless you sort them another way. */
    private void shafts(List<JournalStats.Shaft> sorted, int h) {
        panel(8, TOP, width - 16, h);
        if (sorted.isEmpty()) {
            g.text(font, "§8No mineshafts yet", px, py, WHITE);
            return;
        }
        int block = rh * 5 + 6, cols = Math.max(1, pw / 210), colW = pw / cols, rows = Math.max(1, (pb - py - 10) / block);
        int shown = Math.min(sorted.size(), cols * rows);
        for (int i = 0; i < shown; i++) shaft(sorted.get(i), px + i / rows * colW, py + i % rows * block);
        if (sorted.size() > shown) g.text(font, "§8+" + (sorted.size() - shown) + " more", px, pb - 8, WHITE);
    }

    private void shaft(JournalStats.Shaft s, int x, int y) {
        String held = Corpse.title(null, Corpse.counts(s.held)), opened = Corpse.title(null, Corpse.counts(s.looted));
        g.text(font, "§f" + typeName(s.type) + (held.isEmpty() ? "" : " §8| " + held), x, y, WHITE);
        g.text(font, "§7" + ProfitStats.time(s.ms) + " elapsed", x, y + rh, WHITE);
        g.text(font, "§f" + ProfitStats.count(s.gemstones) + " §7Gemstones Broken", x, y + rh * 2, WHITE);
        g.text(font, "§6" + ProfitStats.coins(Journal.coins(s)) + " §7Coins made", x, y + rh * 3, WHITE);
        g.text(font, (opened.isEmpty() ? "§8None" : opened) + " §7Opened", x, y + rh * 4, WHITE);
    }

    private List<JournalStats.Shaft> sorted(List<JournalStats.Shaft> shafts) {
        Map<JournalStats.Shaft, Double> worth = new HashMap<>();  // priced once each, not once a comparison
        if (SORTS.get(sort).equals("Coins")) for (JournalStats.Shaft s : shafts) worth.put(s, Journal.coins(s));
        Comparator<JournalStats.Shaft> by = switch (SORTS.get(sort)) {
            case "Type" -> Comparator.comparing((JournalStats.Shaft s) -> typeName(s.type));
            case "Coins" -> Comparator.comparingDouble((JournalStats.Shaft s) -> -worth.get(s));
            case "Broken" -> Comparator.comparingLong((JournalStats.Shaft s) -> -s.gemstones);
            case "Time" -> Comparator.comparingLong((JournalStats.Shaft s) -> -s.ms);
            default -> Comparator.comparingLong((JournalStats.Shaft s) -> -s.at);
        };
        return shafts.stream().sorted(by.thenComparingLong(s -> -s.at)).toList();
    }

    /** A mineshaft type as you'd read it: AMBE_1 is "Amber 1"; one SkyHanni never named is "Unknown". */
    private static String typeName(String type) {
        if (type == null || type.isEmpty()) return "Unknown";
        String kind = KIND_NAME.getOrDefault(type.substring(0, Math.min(4, type.length())), type);
        return type.length() > 5 ? kind + " " + type.substring(5) : kind;
    }

    private void sessions(List<JournalStats> runs, int h) {
        panel(8, TOP, width - 16, h);
        tableRow(new String[]{"Date", "Shafts", "Time", "Powder", "Avg spawn"}, true);
        int fits = Math.max(1, (h - PAD * 2 - 12) / rh);
        List<JournalStats> newest = runs.reversed();
        int shown = Math.min(newest.size(), newest.size() > fits ? fits - 1 : fits);
        for (int i = 0; i < shown; i++) {
            JournalStats r = newest.get(i);
            double avg = r.avgSpawn();
            tableRow(new String[]{dayLabel(r.startedAt), ProfitStats.count(r.shafts), ProfitStats.time(r.activeMs),
                    ProfitStats.count(r.powder), avg == 0 ? "§8—" : ProfitStats.time(Math.round(avg))}, false);
        }
        if (newest.isEmpty()) g.text(font, "§8No sessions yet", px, py, WHITE);
        else if (newest.size() > shown) g.text(font, "§8+" + (newest.size() - shown) + " older", px, py, WHITE);
    }

    /** A bordered box, and the cursor the row helpers fill it from. */
    private void panel(int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xD0101010);
        g.fill(x, y, x + w, y + 1, BORDER);
        g.fill(x, y + h - 1, x + w, y + h, BORDER);
        g.fill(x, y, x + 1, y + h, BORDER);
        g.fill(x + w - 1, y, x + w, y + h, BORDER);
        px = x + PAD;
        pw = Math.max(1, w - PAD * 2);
        py = y + PAD;
        pb = y + h - PAD;
    }

    private void heading(String s) {
        g.text(font, "§f§l" + s, px, py, WHITE);
        py += 11;
    }

    private void row(String label, String value) {
        row(label, value, WHITE);
    }

    private void row(String label, String value, int argb) {
        g.text(font, "§7" + label, px, py, WHITE);
        g.text(font, value, px + pw - font.width(value), py, argb);
        py += rh;
    }

    /** A corpse's row: how many you looted, in its own colour, and what they gave at the Profit Tracker's prices. */
    private void corpseRow(Corpse c, JournalStats s) {
        String worth = "§6" + ProfitStats.coins(Journal.coins(s, c)), num = ProfitStats.count(s.looted(c));
        g.text(font, "§7" + capital(c.name()), px, py, WHITE);
        g.text(font, worth, px + pw - font.width(worth), py, WHITE);
        g.text(font, num, px + pw - font.width(worth) - 4 - font.width(num), py, 0xFF000000 | c.color);
        py += rh;
    }

    /** A name, a bar of `frac`, and `right` at the end of the row. */
    private void shareRow(String name, int rgb, double frac, String right) {
        g.text(font, name, px, py, 0xFF000000 | rgb);
        int rw = font.width(right), barX = px + 58;
        bar(barX, py + 1, px + pw - rw - 4 - barX, 6, frac, rgb);
        g.text(font, right, px + pw - rw, py, WHITE);
        py += rh;
    }

    private void bar(int x, int y, int w, int h, double frac, int rgb) {
        if (w <= 0) return;
        g.fill(x, y, x + w, y + h, BORDER);
        int fill = (int) Math.round(Math.max(0, Math.min(1, frac)) * w);
        if (fill > 0) g.fill(x, y, x + fill, y + h, 0xFF000000 | rgb);
    }

    /** One table line: the first cell on the left, the rest right-aligned in even columns. */
    private void tableRow(String[] cells, boolean head) {
        int cw = pw / cells.length;
        g.text(font, (head ? "§7" : "§f") + cells[0], px, py, WHITE);
        for (int i = 1; i < cells.length; i++) {
            String s = (head ? "§7" : "§f") + cells[i];
            g.text(font, s, px + (i + 1) * cw - font.width(s), py, WHITE);
        }
        py += head ? 12 : rh;
    }

    private static double best(List<JournalStats> runs, ToDoubleFunction<JournalStats> of) {
        double m = 0;
        for (JournalStats r : runs) m = Math.max(m, of.applyAsDouble(r));
        return m;
    }

    private static String or(boolean any, String value) {
        return any ? value : "§8—";
    }

    private static String pct(double frac) {
        return Math.round(frac * 100) + "%";
    }

    private static String capital(String name) {
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    /** "Today" for a session started today, else "Mar 4"; "?" for one with no time. */
    private static String dayLabel(long at) {
        if (at == 0) return "?";
        LocalDate day = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate();
        return day.equals(LocalDate.now()) ? "Today" : DAY.format(day);
    }

    private static List<Map.Entry<String, Integer>> desc(Map<String, Integer> counts) {
        return counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).toList();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }
}
