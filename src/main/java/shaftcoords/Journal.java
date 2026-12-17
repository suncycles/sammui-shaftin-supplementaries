package shaftcoords;

import at.hannibal2.skyhanni.api.HotmApi;
import at.hannibal2.skyhanni.api.event.HandleEvent;
import at.hannibal2.skyhanni.data.IslandType;
import at.hannibal2.skyhanni.data.ItemAddManager;
import at.hannibal2.skyhanni.events.IslandChangeEvent;
import at.hannibal2.skyhanni.events.ItemAddEvent;
import at.hannibal2.skyhanni.events.PurseChangeEvent;
import at.hannibal2.skyhanni.events.ServerBlockChangeEvent;
import at.hannibal2.skyhanni.events.mining.CorpseLootedEvent;
import at.hannibal2.skyhanni.events.mining.PowderEvent;
import at.hannibal2.skyhanni.features.mining.OreBlock;
import at.hannibal2.skyhanni.features.mining.OreCategory;
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import at.hannibal2.skyhanni.utils.LorenzVec;
import kotlin.Pair;
import net.minecraft.client.Minecraft;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The Shaft Journal's log (shown by JournalScreen, /sss journal): a session a game launch, from the first Glacite
 * Mineshaft you enter — the mineshafts you ran and their kinds, which corpses they held (counted by CorpseEsp from the
 * tab's Frozen Corpses widget) and which you looted, what they gave you, the gemstone blocks you broke, the time you
 * spent in a mineshaft and in the Glacite Tunnels waiting for one, and how long each mineshaft took to spawn. Kept in FILE, every session of them, so the all-time
 * numbers and the personal bests are yours alone. What a haul is worth is priced as the Profit Tracker prices it, by
 * its price source and gemstone setting, so the two never disagree.
 *
 * Powder is Glacite Powder, as SkyHanni reads it off the scoreboard and the tab's Powder widget: with both of those
 * turned off in game it never moves, and it arrives in lumps when they refresh rather than as you pick it up.
 */
@SkyHanniModule  // SkyHanni's event bus takes handlers only from these (and public)
public final class Journal {
    static final long SAVE_MS = 60_000, SPAWN_CAP_MS = 900_000;  // a wait longer than this was being away, not waiting for a portal
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("sammui-shaftin-supplementaries-journal.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final Journal INSTANCE = new Journal();  // after FILE and GSON, which it loads with

    /** What's kept in FILE: a session each, oldest first; the last is this launch's once you enter a mineshaft. */
    private static final class Saved {
        List<JournalStats> runs = new ArrayList<>();
        List<JournalStats.Shaft> shafts = new ArrayList<>();
    }

    private final Saved saved = load();
    private JournalStats run;      // this launch's session, once it's started
    private JournalStats.Shaft here;  // the mineshaft you're in, null outside one
    private long tunnelsAt;        // when you reached the Glacite Tunnels, waiting for a portal (0: not waiting)
    private long lastTick, savedAt;
    private boolean dirty;

    void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> tick());
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> save());
    }

    /** Every session, oldest first, this launch's last; what the Shaft Journal shows. */
    List<JournalStats> runs() {
        return List.copyOf(saved.runs);
    }

    /** This launch's session, or null before its first mineshaft. */
    JournalStats session() {
        return run;
    }

    /** Every mineshaft you've ever run, oldest first. */
    List<JournalStats.Shaft> shafts() {
        return List.copyOf(saved.shafts);
    }

    /** A mineshaft entered: this launch's session starts here if it hasn't. */
    private void shaft() {
        if (run == null) {
            run = new JournalStats();
            run.startedAt = System.currentTimeMillis();
            saved.runs.add(run);
        }
        run.shafts++;
        here = new JournalStats.Shaft();
        here.at = System.currentTimeMillis();
        // shortcut: every shaft is kept and the whole file rewritten each save, so a huge log slows the save down
        saved.shafts.add(here);
        dirty = true;
    }

    /** SkyHanni detected the mineshaft's type (AMBE_1, RUBY_C, ...): its kind is the four letters before the number. */
    void type(String type) {
        if (run == null) return;
        JournalStats.bump(run.types, type.substring(0, Math.min(4, type.length())), 1);
        if (here != null) here.type = type;
        dirty = true;
    }

    /** The corpses this mineshaft held, once CorpseEsp has counted them (once a mineshaft). */
    void corpses(Map<Corpse, Integer> found) {
        if (run == null) return;
        found.forEach((c, n) -> {
            if (n <= 0) return;
            JournalStats.bump(run.shaftsWith, c.name(), 1);
            if (here != null) here.held.put(c.name(), n);
        });
        dirty = true;
    }

    /** What a session's mineshafts were worth, at the Profit Tracker's prices: what they gave plus the coins you picked up. */
    static double coins(JournalStats s) {
        return s.coins + value(s.items);
    }

    /** What one mineshaft was worth, the same way. */
    static double coins(JournalStats.Shaft s) {
        return s.coins + value(s.items);
    }

    /** What the corpses of one kind gave, at the Profit Tracker's prices. */
    static double coins(JournalStats s, Corpse corpse) {
        return value(s.corpseLoot.getOrDefault(corpse.name(), Map.of()));
    }

    private static double value(Map<String, Long> items) {
        double total = 0;
        for (Map.Entry<String, Long> e : items.entrySet()) {
            Double price = ProfitTracker.price(e.getKey());
            if (price != null) total += price * e.getValue();
        }
        return total;
    }

    /** The compactor ate these (Compactor): off this session's haul, since they were counted as they came in. */
    void consumed(Map<String, Long> items) {
        if (run == null) return;
        items.forEach((item, n) -> {
            ProfitStats.remove(run.items, item, n);
            if (here != null) ProfitStats.remove(here.items, item, n);
        });
        dirty = true;
    }

    /** Glacite Powder picked up, in a mineshaft or out of one. */
    @HandleEvent
    public void onPowder(PowderEvent.Gain event) {
        long gained = event.getAmount();
        if (run == null || gained <= 0 || event.getPowder() != HotmApi.PowderType.GLACITE) return;
        run.powder += gained;
        dirty = true;
    }

    /** The mineshaft portal spawned: how long it took, from reaching the Glacite Tunnels. */
    void spawned() {
        long now = System.currentTimeMillis();
        if (run == null || tunnelsAt == 0 || now - tunnelsAt > SPAWN_CAP_MS) {
            tunnelsAt = 0;
            return;
        }
        run.spawns.add(now - tunnelsAt);
        tunnelsAt = 0;
        dirty = true;
    }

    @HandleEvent
    public void onIslandChange(IslandChangeEvent event) {
        IslandType to = event.getNewIsland();
        if (to == IslandType.MINESHAFT) shaft();
        else here = null;
        tunnelsAt = to == IslandType.DWARVEN_MINES ? System.currentTimeMillis() : 0;  // the Glacite Tunnels are in it
        if (dirty) save();
    }

    /** What a mineshaft gave you: the Profit Tracker's mining items, so the journal and the tracker value a haul the same way. */
    @HandleEvent
    public void onItemAdd(ItemAddEvent event) {
        ItemAddManager.Source source = event.getSource();
        if (run == null || !IslandType.MINESHAFT.isInIsland() || event.getAmount() <= 0
                || source != ItemAddManager.Source.ITEM_ADD && source != ItemAddManager.Source.SACKS) return;
        String item = Sh.internalName(event);
        if (item == null || !ProfitTracker.tracked(item)) return;
        run.items.merge(item, (long) event.getAmount(), Long::sum);
        if (here != null) here.items.merge(item, (long) event.getAmount(), Long::sum);
        dirty = true;
    }

    /**
     * A gemstone block you broke in a mineshaft. Hypixel breaks blocks server-side, so this is every block change the
     * server sends, filtered down to a break, of a gemstone, that is yours (Sh.minedByYou: the next player over mining
     * beside you counts as you).
     */
    @HandleEvent
    public void onBlockChange(ServerBlockChangeEvent event) {
        OreBlock ore = OreBlock.Companion.getByStateOrNull(event.getOldState());
        if (ore == null || ore.getCategory() != OreCategory.GEMSTONE || !Sh.broken(event.getNewState())) return;
        LorenzVec at = event.getLocation();
        Minecraft.getInstance().execute(() -> {  // this comes on the packet thread; the player is the client thread's
            if (run == null || !IslandType.MINESHAFT.isInIsland() || !Sh.minedByYou(at)) return;
            run.gemstones++;
            if (here != null) here.gemstones++;
            dirty = true;
        });
    }

    @HandleEvent
    public void onPurse(PurseChangeEvent event) {
        if (run == null || !IslandType.MINESHAFT.isInIsland() || event.getCoins() <= 0
                || Minecraft.getInstance().gui.screen() != null) return;  // a menu open: selling, say
        run.coins += event.getCoins();
        if (here != null) here.coins += event.getCoins();
        dirty = true;
    }

    /** A Frozen Corpse looted, and what it gave, so a kind of corpse can be priced. */
    @HandleEvent
    public void onCorpseLooted(CorpseLootedEvent event) {
        Corpse corpse = run == null ? null : corpse(event.getCorpseType().name());
        if (corpse == null) return;
        JournalStats.bump(run.looted, corpse.name(), 1);
        if (here != null) JournalStats.bump(here.looted, corpse.name(), 1);
        Map<String, Long> loot = run.loot(corpse.name());
        for (Pair<String, Integer> drop : event.getLoot()) {
            String item = drop.getFirst() == null ? null : Sh.item(drop.getFirst());
            Integer amount = drop.getSecond();
            if (item != null && amount != null && amount > 0) loot.merge(item, (long) amount, Long::sum);
        }
        dirty = true;
    }

    /** SkyHanni's corpse as ours, or null if it has one we don't know. */
    private static Corpse corpse(String type) {
        for (Corpse c : Corpse.values()) if (c.name().equals(type)) return c;
        return null;
    }

    private void tick() {
        long now = System.currentTimeMillis(), dt = Math.min(now - lastTick, 1000);  // a stall isn't time shafting
        lastTick = now;
        boolean shaft = run != null && IslandType.MINESHAFT.isInIsland();
        if (run != null && dt > 0 && (shaft || IslandType.DWARVEN_MINES.isInIsland())) {
            run.activeMs += dt;
            if (shaft) run.shaftMs += dt;
            if (shaft && here != null) here.ms += dt;
            dirty = true;
        }
        if (dirty && now - savedAt > SAVE_MS) save();
    }

    private Saved load() {
        try {
            if (Files.exists(FILE)) {
                Saved s = GSON.fromJson(Files.readString(FILE), Saved.class);
                if (s != null && s.runs != null) {
                    if (s.shafts == null) s.shafts = new ArrayList<>();
                    s.runs.removeIf(r -> r == null);
                    s.shafts.removeIf(h -> h == null);
                    for (JournalStats.Shaft h : s.shafts) {
                        if (h.type == null) h.type = "";
                        if (h.items == null) h.items = new TreeMap<>();
                        if (h.held == null) h.held = new TreeMap<>();
                        if (h.looted == null) h.looted = new TreeMap<>();
                    }
                    for (JournalStats r : s.runs) {
                        if (r.items == null) r.items = new TreeMap<>();
                        if (r.types == null) r.types = new TreeMap<>();
                        if (r.looted == null) r.looted = new TreeMap<>();
                        if (r.corpseLoot == null) r.corpseLoot = new TreeMap<>();
                        if (r.shaftsWith == null) r.shaftsWith = new TreeMap<>();
                        if (r.spawns == null) r.spawns = new ArrayList<>();
                    }
                    return s;
                }
            }
        } catch (IOException | RuntimeException e) {
            ShaftCoords.LOG.warn("Can't read {}, starting the journal afresh", FILE, e);
        }
        return new Saved();
    }

    void save() {
        savedAt = System.currentTimeMillis();
        dirty = false;
        try {
            Files.writeString(FILE, GSON.toJson(saved));
        } catch (IOException e) {
            ShaftCoords.LOG.warn("Can't save {}", FILE, e);
        }
    }
}
