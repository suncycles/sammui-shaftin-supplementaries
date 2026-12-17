package shaftcoords;

import at.hannibal2.skyhanni.api.event.HandleEvent;
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule;
import at.hannibal2.skyhanni.data.MiningApi;
import at.hannibal2.skyhanni.data.model.TabWidget;
import at.hannibal2.skyhanni.events.IslandChangeEvent;
import at.hannibal2.skyhanni.events.WidgetUpdateEvent;
import at.hannibal2.skyhanni.features.mining.MineshaftPityDisplay;
import at.hannibal2.skyhanni.features.mining.OreBlock;
import at.hannibal2.skyhanni.events.ServerBlockChangeEvent;
import at.hannibal2.skyhanni.utils.LocationUtils;
import at.hannibal2.skyhanni.utils.LorenzVec;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Bugged pity alarm: mine a block that counts towards Glacite Mineshaft pity in the Glacite Tunnels and, if the tab's
 * Pity widget hasn't moved PityWatch.WAIT_MS later, "BUGGED PITY" goes up as a title with a jingle (once, till it moves).
 * Needs the Pity widget in your tab list; without it, it stays quiet.
 *
 * Somewhat prone to false positives, since all it really knows is that the widget didn't move in time: the widget refreshes
 * every few seconds of its own accord, so a slow refresh reads the same as a bugged count, and a pity block broken by
 * someone mining within 7 blocks of you while you hold attack counts as yours (see onBlockChange).
 */
@SkyHanniModule  // SkyHanni's event bus takes handlers only from these (and public)
public final class BuggedPity {
    static final BuggedPity INSTANCE = new BuggedPity();
    private static final float[] JINGLE = {0.5f, 0.63f, 0.75f, 1f, 0.75f, 1f};  // note block pling pitches, JINGLE_GAP ticks apart
    private static final int JINGLE_GAP = 3;
    private final PityWatch watch = new PityWatch();
    private int jingleAt = -1, tick;

    void init() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    /**
     * A pity block gone from the world. Hypixel breaks blocks server-side, so neither Fabric's client break event nor
     * SkyHanni's OreMinedEvent (which needs an XP orb sound within 100ms to anchor the break) ever fires here; this is
     * every block change the server sends, so it has to be filtered down to a break, of a pity ore, that is yours.
     */
    @HandleEvent
    public void onBlockChange(ServerBlockChangeEvent event) {
        OreBlock ore = OreBlock.Companion.getByStateOrNull(event.getOldState());
        boolean pity = ore != null && MineshaftPityDisplay.PityBlock.Companion.getPityBlock(ore) != null;
        Block now = event.getNewState().getBlock();
        boolean broken = now == Blocks.AIR || now == Blocks.BEDROCK;  // not an ore growing back
        if (!pity || !broken) return;  // every other block the server sends, and it sends a great many
        LorenzVec at = event.getLocation();
        long when = System.currentTimeMillis();
        Minecraft.getInstance().execute(() -> {  // this comes on the packet thread; the watch and the player are the client thread's
            boolean mine = LocationUtils.INSTANCE.distanceToPlayer(at) <= 7
                    && Minecraft.getInstance().options.keyAttack.isDown();  // not the next player over
            if (Config.INSTANCE.buggedPity && mine && MiningApi.INSTANCE.inGlacialTunnels()) watch.mined(when);
        });
    }

    @HandleEvent
    public void onWidget(WidgetUpdateEvent event) {
        if (!event.isWidget(TabWidget.PITY)) return;
        for (String line : event.getCleanLines()) {
            Integer pity = PityWatch.parse(line);
            if (pity != null) watch.pity(pity);
        }
    }

    @HandleEvent
    public void onIslandChange(IslandChangeEvent event) {
        watch.reset();
    }

    private void tick(Minecraft mc) {
        tick++;
        if (watch.due(System.currentTimeMillis()) && Config.INSTANCE.buggedPity && mc.player != null) {
            mc.gui.hud.setTimes(5, 50, 15);
            mc.gui.hud.setSubtitle(Component.empty());
            mc.gui.hud.setTitle(Component.literal("§c§lBUGGED PITY"));
            jingleAt = tick;
        }
        int note = jingleAt < 0 ? -1 : tick - jingleAt;
        if (note >= 0 && note % JINGLE_GAP == 0) {
            if (note / JINGLE_GAP >= JINGLE.length) jingleAt = -1;
            else mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), JINGLE[note / JINGLE_GAP], 1f));
        }
    }
}
