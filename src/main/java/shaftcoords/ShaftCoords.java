package shaftcoords;

import at.hannibal2.skyhanni.api.event.HandleEvent;
import at.hannibal2.skyhanni.api.event.SkyHanniEvents;
import at.hannibal2.skyhanni.config.storage.OrderedWaypointsRoutes;
import at.hannibal2.skyhanni.data.IslandType;
import at.hannibal2.skyhanni.data.ProfileStorageData;
import at.hannibal2.skyhanni.data.model.waypoints.SkyHanniWaypoint;
import at.hannibal2.skyhanni.data.model.waypoints.WaypointFormats;
import at.hannibal2.skyhanni.data.model.waypoints.Waypoints;
import at.hannibal2.skyhanni.events.IslandChangeEvent;
import at.hannibal2.skyhanni.events.PlaySoundEvent;
import at.hannibal2.skyhanni.events.SecondPassedEvent;
import at.hannibal2.skyhanni.events.chat.SkyHanniChatEvent;
import at.hannibal2.skyhanni.events.entity.generic.EntityClickEvent;
import at.hannibal2.skyhanni.events.mining.GlaciteMineshaftDetectEvent;
import at.hannibal2.skyhanni.features.mining.glacitemineshaft.MineshaftDetection;
import at.hannibal2.skyhanni.skyhannimodule.SkyHanniModule;
import com.mojang.brigadier.arguments.StringArgumentType;
import kotlin.Pair;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * SAMMUI SHAFTIN SUPPLEMENTARIES, a SkyHanni addon: the moment SkyHanni's Mineshaft Detection knows which Glacite Mineshaft you're in,
 * that mineshaft's route (see Routes, bundled from src/main/resources/routes) goes into SkyHanni's Ordered Waypoints: saved
 * in SkyHanni's routes as ROUTE (replaced each time) and loaded with /sho load, so SkyHanni does the rest (nearest
 * waypoint first, its chat message, /sho skip and the others). /sss load <shaft> does the same by hand, for a type as
 * SkyHanni names it (AMBE_1, RUBY_C, ...; or "peri 1"). Chat says ">> Loaded crystal route", ">> No route for Topaz 1
 * mineshaft", or, DETECT_MS into a mineshaft with no type from SkyHanni, ">> Failed to detect shaft". Also Corpse ESP
 * (CorpseEsp), the mineshaft portal tracer (ShaftHighlight), the bugged pity alarm (BuggedPity), the mining Profit
 * Tracker (ProfitTracker, with Compactor keeping it honest) and the Shaft Journal (Journal). /sss alone opens the
 * settings (ConfigScreen), /sss journal (/sj, /sssj) the journal: with "Auto start route" off, or a route turned off there, entering doesn't load it (/sss
 * load still does).
 */
@SkyHanniModule
public final class ShaftCoords implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("sammui-shaftin-supplementaries");
    static final String ROUTE = "shaftcoords";
    /** Your own routes: any .txt here is offered beside the bundled ones, and one of this name is used instead of the bundled one. */
    static final Path ROUTES = FabricLoader.getInstance().getConfigDir().resolve("sammui-shaftin-supplementaries-routes");
    static final long DETECT_MS = 10_000;  // in a mineshaft this long with no type from SkyHanni: "Failed to detect shaft"
    static final long SKIP_MS = 1000;      // after entering a mineshaft, before the route is sent back to its first waypoint
    private long enteredAt;                // when you entered the mineshaft, until its type is detected (0: not waiting)
    private long skipAt;                   // when to send /shordered skipto 1 (0: nothing to send)
    private Screen pending;                // next tick: the chat that ran /sss has to close first

    @Override
    public void onInitializeClient() {
        SkyHanniEvents.INSTANCE.register(this);
        SkyHanniEvents.INSTANCE.register(BuggedPity.INSTANCE);
        SkyHanniEvents.INSTANCE.register(ProfitTracker.INSTANCE);
        SkyHanniEvents.INSTANCE.register(Journal.INSTANCE);
        SkyHanniEvents.INSTANCE.register(Compactor.INSTANCE);
        CorpseEsp.init();
        ShaftHighlight.init();
        BuggedPity.INSTANCE.init();
        ProfitTracker.INSTANCE.init();
        Journal.INSTANCE.init();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
            dispatcher.register(ClientCommands.literal("sss").executes(c -> open(new ConfigScreen()))
                    .then(ClientCommands.literal("journal").executes(c -> open(new JournalScreen(null))))
                    .then(ClientCommands.literal("j").executes(c -> open(new JournalScreen(null))))
                    .then(ClientCommands.literal("load").then(ClientCommands.argument("shaft", StringArgumentType.greedyString()).executes(c -> {
                        String type = StringArgumentType.getString(c, "shaft").trim().replace(' ', '_').toUpperCase(Locale.ROOT);  // "peri 1" too
                        load(type, type, false);
                        return 1;
                    }))));
            dispatcher.register(ClientCommands.literal("sssj").executes(c -> open(new JournalScreen(null))));
            dispatcher.register(ClientCommands.literal("sj").executes(c -> open(new JournalScreen(null))));
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    /** A command's screen, opened next tick: the chat that ran it has to close first. */
    private int open(Screen screen) {
        pending = screen;
        return 1;
    }

    private void tick(Minecraft mc) {
        if (pending != null) {
            Screen screen = pending;
            pending = null;
            mc.gui.setScreen(screen);
        }
        if (skipAt == 0 || System.currentTimeMillis() < skipAt) return;
        skipAt = 0;
        if (Config.INSTANCE.skipFirst && mc.player != null) mc.player.connection.sendCommand("shordered skipto 1");
    }

    @HandleEvent
    public void onIslandChange(IslandChangeEvent event) {
        boolean shaft = event.getNewIsland() == IslandType.MINESHAFT;
        long now = System.currentTimeMillis();
        enteredAt = shaft && Config.INSTANCE.autoStart ? now : 0;
        skipAt = shaft ? now + SKIP_MS : 0;
    }

    @HandleEvent
    public void onMineshaft(GlaciteMineshaftDetectEvent event) {
        enteredAt = 0;
        MineshaftDetection.MineshaftType type = event.getType();
        Minecraft.getInstance().execute(() -> {
            CorpseEsp.shaft(type.name(), type.getColor().getChatColor());
            Journal.INSTANCE.type(type.name());
            if (Config.INSTANCE.autoStart) load(type.name(), type.getDisplayName(), true);
        });
    }

    @HandleEvent(onlyOnIsland = IslandType.DWARVEN_MINES)  // the Glacite Tunnels are in it
    public void onChat(SkyHanniChatEvent.Allow event) {
        if (!event.getCleanMessage().equals("MINESHAFT! A Mineshaft portal spawned nearby!")) return;
        Minecraft.getInstance().execute(() -> {
            Journal.INSTANCE.spawned();
            ShaftHighlight.spawned();
        });
    }

    @HandleEvent(onlyOnIsland = IslandType.MINESHAFT)
    public void onEntityClick(EntityClickEvent event) {
        CorpseEsp.clicked(event.getEntity());
    }

    /** Mute Corpses, as YOTS Ball's: the Organ Donor's corpse sound, muted in every mineshaft (SkyHanni's waits till all are found). */
    @HandleEvent(onlyOnIsland = IslandType.MINESHAFT)
    public void onSound(PlaySoundEvent event) {
        if (Config.INSTANCE.muteCorpses && event.getSoundName().equals("block.note_block.harp")) event.cancel();
    }

    @HandleEvent
    public void onSecond(SecondPassedEvent event) {
        if (enteredAt == 0 || System.currentTimeMillis() - enteredAt < DETECT_MS) return;
        enteredAt = 0;
        Minecraft.getInstance().execute(() -> say("§c>> Failed to detect shaft"));
    }

    /**
     * Loads the route for mineshaft `type` (SkyHanni's name: AMBE_1, ...), `name` as you'd say it, and says how it went;
     * `auto` (on entering) unless its route is turned off.
     */
    private static void load(String type, String name, boolean auto) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String file = Config.INSTANCE.routeFor.getOrDefault(type, Routes.file(type));
        if (file == null || file.isEmpty()) {
            say("§e>> No route for " + name + "§e mineshaft");
            return;
        }
        String route = Routes.name(file);
        if (auto && Config.INSTANCE.typesOff.contains(type)) {
            say("§e>> The " + route + " route is turned off (/sss)");
            return;
        }
        Pair<Waypoints<SkyHanniWaypoint>, String> parsed = WaypointFormats.INSTANCE.load(read(file));
        OrderedWaypointsRoutes saved = ProfileStorageData.INSTANCE.getOrderedWaypointsRoutes();  // set once you join Hypixel
        if (parsed == null || saved == null) {
            say("§c>> Failed to load " + route + " route ("
                    + (parsed == null ? "SkyHanni can't read " + file : "SkyHanni's routes aren't loaded: join Hypixel first") + ")");
            return;
        }
        saved.getRoutes().put(ROUTE, parsed.getFirst());
        LOG.info("{} mineshaft: loading {}", type, file);
        mc.player.connection.sendCommand("sho load " + ROUTE);
        say("§a>> Loaded " + route + " route");
    }

    private static void say(String message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(message));
    }

    /** A route's text: yours from ROUTES if it's there, else the bundled one, else "". */
    private static String read(String file) {
        Path own = ROUTES.resolve(Path.of(file).getFileName());  // a name only: not a path out of the folder
        try {
            if (Files.isRegularFile(own)) return Files.readString(own);
            try (InputStream in = ShaftCoords.class.getResourceAsStream("/routes/" + file)) {
                return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Can't read route {}", file, e);
            return "";
        }
    }

    /** Every route to choose from: the bundled ones and yours, by file name. */
    static List<String> routeFiles() {
        TreeSet<String> files = new TreeSet<>(Routes.files());
        try (var own = Files.list(ROUTES)) {
            own.map(p -> p.getFileName().toString()).filter(f -> f.endsWith(".txt")).forEach(files::add);
        } catch (IOException e) {
            LOG.debug("No routes folder at {} yet", ROUTES);
        }
        return List.copyOf(files);
    }

    /** Opens the routes folder in your file manager, making it first if it isn't there. */
    static void openRoutes() {
        try {
            Files.createDirectories(ROUTES);
            // 26.3 moved this onto Blaze3D, 26.2 has it on Util's OS, and neither call compiles against the other
            try {
                Class.forName("com.mojang.blaze3d.Blaze3D").getMethod("openPath", Path.class).invoke(null, ROUTES);
            } catch (ClassNotFoundException | NoSuchMethodException old) {
                Object os = net.minecraft.util.Util.getPlatform();
                os.getClass().getMethod("openPath", Path.class).invoke(os, ROUTES);
            }
        } catch (IOException | ReflectiveOperationException e) {
            LOG.warn("Can't open {}", ROUTES, e);
        }
    }
}
