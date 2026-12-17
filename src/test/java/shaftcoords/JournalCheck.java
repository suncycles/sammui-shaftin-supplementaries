package shaftcoords;

import java.util.List;
import java.util.Map;

/** Self-check for JournalStats, the Shaft Journal's numbers, run by build.ps1; exits non-zero on failure. */
public final class JournalCheck {
    public static void main(String[] args) {
        int fails = 0;
        JournalStats a = new JournalStats();
        a.startedAt = 1000;
        a.activeMs = 1_800_000;
        a.shaftMs = 1_200_000;
        a.shafts = 10;
        a.powder = 100_000;
        a.gemstones = 1200;
        a.coins = 5000;
        a.items.put("FINE_RUBY_GEM", 300L);
        a.items.put("GLACITE", 64L);
        a.types.put("AMBE", 7);
        a.looted.put("LAPIS", 12);
        a.shaftsWith.put("LAPIS", 9);
        a.loot("LAPIS").put("ENCHANTED_ICE", 40L);
        a.spawns.addAll(List.of(60_000L, 120_000L));

        JournalStats b = new JournalStats();
        b.startedAt = 2000;
        b.activeMs = 300_000;
        b.shaftMs = 120_000;
        b.shafts = 2;
        b.powder = 10_000;
        b.gemstones = 180;
        b.coins = 500;
        b.items.put("FINE_RUBY_GEM", 20L);
        b.types.put("RUBY", 2);
        b.looted.put("LAPIS", 3);
        b.shaftsWith.put("LAPIS", 2);
        b.loot("LAPIS").put("ENCHANTED_ICE", 5L);
        b.loot("UMBER").put("ENCHANTED_UMBER", 2L);
        b.spawns.add(90_000L);

        JournalStats all = JournalStats.sum(List.of(a, b));
        fails += check(all.startedAt == 1000 && all.activeMs == 2_100_000 && all.shafts == 12 && all.powder == 110_000
                && all.coins == 5500 && all.gemstones == 1380 && all.shaftMs == 1_320_000, "sessions add up");
        fails += check(all.items.equals(Map.of("FINE_RUBY_GEM", 320L, "GLACITE", 64L))
                && all.types.equals(Map.of("AMBE", 7, "RUBY", 2)) && all.spawns.size() == 3, "their tables add up");
        fails += check(all.looted(Corpse.LAPIS) == 15 && all.shaftsWith.get("LAPIS") == 11
                && all.looted(Corpse.UMBER) == 0, "corpses looted and seen");
        fails += check(all.corpseLoot.get("LAPIS").equals(Map.of("ENCHANTED_ICE", 45L))
                && all.corpseLoot.get("UMBER").equals(Map.of("ENCHANTED_UMBER", 2L)), "corpse loot adds up by kind");
        fails += check(a.shafts == 10 && a.items.get("FINE_RUBY_GEM") == 300 && a.loot("LAPIS").get("ENCHANTED_ICE") == 40,
                "neither session changed");

        fails += check(all.avgSpawn() == 90_000 && new JournalStats().avgSpawn() == 0, "average spawn");
        fails += check(a.perHour(a.shafts) == 20 && a.perShaft(a.powder) == 10_000 && a.perShaft(a.gemstones) == 120,
                "per hour and per shaft");
        fails += check(a.perShaftMinute(a.gemstones) == 60, "gemstone breaks a minute in a shaft");
        fails += check(new JournalStats().perHour(5) == 0 && new JournalStats().perShaft(5) == 0
                && new JournalStats().perShaftMinute(5) == 0, "nothing run: no rates");
        fails += check(Math.abs(all.shareWith(Corpse.LAPIS) - 11 / 12.0) < 1e-9 && all.shareWith(Corpse.VANGUARD) == 0, "corpses a shaft");

        fails += check(JournalStats.fine("FINE_JADE_GEM") == 1 && JournalStats.fine("FLAWED_JADE_GEM") == 1 / 80.0
                && JournalStats.fine("ROUGH_JADE_GEM") == 1 / 6400.0 && JournalStats.fine("FLAWLESS_JADE_GEM") == 80
                && JournalStats.fine("GLACITE") == 0, "a gemstone in Fine");
        fails += check(a.fineGems() == 300 && new JournalStats().fineGems() == 0, "the gemstones a session gave");

        fails += check(JournalStats.forBests(List.of(a, b)).equals(List.of(a)), "a short session sets no record");
        fails += check(JournalStats.forBests(List.of(b)).equals(List.of(b)), "with only short ones, they do");
        fails += check(JournalStats.forBests(List.of()).isEmpty(), "no sessions");
        fails += check(JournalStats.one(391.04).equals("391.0") && JournalStats.one(0).equals("0.0"), "one decimal");

        System.out.println(fails == 0 ? "ok    journal: sessions, hauls, averages, bests" : fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static int check(boolean ok, String what) {
        if (!ok) System.out.println("FAIL  " + what);
        return ok ? 0 : 1;
    }
}
