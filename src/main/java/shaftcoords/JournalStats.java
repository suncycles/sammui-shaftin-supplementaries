package shaftcoords;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * One play session in the Shaft Journal (Journal) and the sums it's shown with (JournalScreen): the mineshafts you ran,
 * what they held and gave, and how long you waited for each to spawn. What a haul is worth is Journal's, which needs
 * the Profit Tracker's prices; no Minecraft in here, so JournalCheck can test the rest of the numbers.
 */
final class JournalStats {
    static final long BEST_MIN_MS = 600_000;  // a session shorter than this is left out of the per-hour bests: 2 shafts in 4 minutes isn't a record

    long startedAt;                                    // epoch ms of the session's first mineshaft
    long activeMs;                                     // time in a mineshaft or the Glacite Tunnels since then
    long shaftMs;                                      // of that, the time inside a mineshaft
    int shafts;
    long powder;
    long gemstones;                                    // gemstone blocks you broke in a mineshaft
    double coins;                                      // coins picked up in a mineshaft
    Map<String, Long> items = new TreeMap<>();         // what the mineshafts gave, by internal name (the Profit Tracker's items)
    Map<String, Integer> types = new TreeMap<>();      // mineshaft kind (AMBE, RUBY) to how many of it you ran
    Map<String, Integer> looted = new TreeMap<>();     // Corpse to how many of it you looted
    Map<String, Map<String, Long>> corpseLoot = new TreeMap<>();  // Corpse to what its loot gave, by internal name
    Map<String, Integer> shaftsWith = new TreeMap<>(); // Corpse to how many mineshafts held at least one
    List<Long> spawns = new ArrayList<>();             // ms from reaching the Glacite Tunnels to each portal spawning

    /** One mineshaft you ran, kept for the journal's Recent Shafts (the last Journal.RECENT of them). */
    static final class Shaft {
        long at;                                        // when you entered it
        String type = "";                               // SkyHanni's name for it, AMBE_1, once it detects it
        long ms;                                        // the time you spent in it
        long gemstones;                                 // gemstone blocks and panes you broke in it
        double coins;                                   // coins picked up in it
        Map<String, Long> items = new TreeMap<>();      // what it gave, priced as the Profit Tracker prices it
        Map<String, Integer> held = new TreeMap<>();    // Corpse to how many it had
        Map<String, Integer> looted = new TreeMap<>();  // Corpse to how many you opened
    }

    static void bump(Map<String, Integer> counts, String key, int n) {
        counts.merge(key, n, Integer::sum);
    }

    /** Every session added up, a new one; startedAt is the first session's. */
    static JournalStats sum(List<JournalStats> runs) {
        JournalStats s = new JournalStats();
        for (JournalStats r : runs) {
            if (s.startedAt == 0 || r.startedAt != 0 && r.startedAt < s.startedAt) s.startedAt = r.startedAt;
            s.activeMs += r.activeMs;
            s.shaftMs += r.shaftMs;
            s.shafts += r.shafts;
            s.powder += r.powder;
            s.gemstones += r.gemstones;
            s.coins += r.coins;
            r.items.forEach((k, v) -> s.items.merge(k, v, Long::sum));
            r.types.forEach((k, v) -> bump(s.types, k, v));
            r.looted.forEach((k, v) -> bump(s.looted, k, v));
            r.corpseLoot.forEach((c, loot) -> loot.forEach((k, v) -> s.loot(c).merge(k, v, Long::sum)));
            r.shaftsWith.forEach((k, v) -> bump(s.shaftsWith, k, v));
            s.spawns.addAll(r.spawns);
        }
        return s;
    }

    /** What the corpses of this kind gave, to add to. */
    Map<String, Long> loot(String corpse) {
        return corpseLoot.computeIfAbsent(corpse, k -> new TreeMap<>());
    }

    /** The average wait for a mineshaft to spawn, ms, or 0 if none was timed. */
    double avgSpawn() {
        return spawns.isEmpty() ? 0 : spawns.stream().mapToLong(Long::longValue).sum() / (double) spawns.size();
    }

    /** `value` an hour over the time spent, or 0 under a minute of it. */
    double perHour(double value) {
        return activeMs < 60_000 ? 0 : value * 3_600_000 / activeMs;
    }

    /** `value` a mineshaft, or 0 with none. */
    double perShaft(double value) {
        return shafts == 0 ? 0 : value / shafts;
    }

    int looted(Corpse c) {
        return looted.getOrDefault(c.name(), 0);
    }

    /** How many of the mineshafts held a corpse of this kind, as a share of them all (0 to 1). */
    double shareWith(Corpse c) {
        return perShaft(shaftsWith.getOrDefault(c.name(), 0));
    }

    /** The gemstones the mineshafts gave, in Fine (80 Fine make a Flawless). */
    double fineGems() {
        double fine = 0;
        for (Map.Entry<String, Long> e : items.entrySet()) fine += fine(e.getKey()) * e.getValue();
        return fine;
    }

    /** How many Fine gemstones one `item` is: a Rough 1/6,400, a Flawed 1/80, a Flawless 80; 0 if it isn't one. */
    static double fine(String item) {
        long per = ProfitStats.perFlawless(item);
        if (per != 0) return 80.0 / per;
        return item.startsWith("FLAWLESS_") && item.endsWith("_GEM") ? 80 : 0;
    }

    /** The sessions a personal best may come from: those over BEST_MIN_MS, or all of them if none is that long. */
    static List<JournalStats> forBests(List<JournalStats> runs) {
        List<JournalStats> long_ = runs.stream().filter(r -> r.activeMs >= BEST_MIN_MS).toList();
        return long_.isEmpty() ? runs : long_;
    }

    /** 391.0, 26.5, 4.0: a best or average, to one decimal. */
    static String one(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
