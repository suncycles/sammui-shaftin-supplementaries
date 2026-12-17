package shaftcoords;

import at.hannibal2.skyhanni.api.event.HandleEvent;
import at.hannibal2.skyhanni.data.SackApi;
import at.hannibal2.skyhanni.events.SackChangeEvent;
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule;

import java.util.HashMap;
import java.util.Map;

/**
 * The Personal Compactor, which turns what you pick up into its compacted form inside your sacks: 80 Flawed gemstones
 * become a Fine one, 160 Ice an Enchanted Ice. Both halves arrive as gains, so counting every gain counts that haul
 * twice. Hypixel sends the whole swap as one sack change, so an item the sack lost whose compacted form came in with it
 * was eaten by the compactor: those are taken back off the Profit Tracker's and the Shaft Journal's tallies, leaving
 * what you ended up with. SkySoft's Profit Tracker reconciles the same way. The recipes are SkyHanni's, out of the NEU
 * repo, so nothing here is hardcoded; before that repo loads nothing pairs and the tallies are the old, doubled ones.
 */
@SkyHanniModule  // SkyHanni's event bus takes handlers only from these (and public)
public final class Compactor {
    static final Compactor INSTANCE = new Compactor();

    @HandleEvent
    public void onSackChange(SackChangeEvent event) {
        Map<String, Long> gained = new HashMap<>(), lost = new HashMap<>();
        for (SackApi.SackChange change : event.getSackChanges()) {
            String item = Sh.internalName(change);
            int delta = change.getDelta();
            if (item != null && delta != 0) (delta > 0 ? gained : lost).merge(item, (long) Math.abs(delta), Long::sum);
        }
        if (gained.isEmpty() || lost.isEmpty()) return;
        Map<String, Long> eaten = new HashMap<>();
        lost.forEach((item, amount) -> {
            Sh.Compaction into = Sh.compaction(item);
            // a result the tracker doesn't count (excluded by hand, say) never doubled anything: leave its inputs alone
            if (into == null || !ProfitTracker.tracked(into.result())) return;
            long used = ProfitStats.eaten(amount, gained.getOrDefault(into.result(), 0L), into.amount());
            if (used > 0) eaten.put(item, used);
        });
        if (eaten.isEmpty()) return;
        ProfitTracker.INSTANCE.consumed(eaten);
        Journal.INSTANCE.consumed(eaten);
    }
}
