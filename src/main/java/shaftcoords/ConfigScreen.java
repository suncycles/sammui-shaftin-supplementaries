package shaftcoords;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.CommonLayouts;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * /sss: SAMMUI SHAFTIN SUPPLEMENTARIES' settings (Config), saved when you close it. A setting a row, its name on the left
 * and its control on the right, scrolling between the title and Done, as the game's own option screens: the toggles, the
 * ESP's life and its colours (hex, a swatch beside each), and the Profit Tracker's (ProfitScreen) and Auto Load Route's
 * (RoutesScreen) own screens.
 */
final class ConfigScreen extends Screen {
    private static final int CONTROL = 100, BOX = 60, ROW = 20, SWATCH = 18;
    private final Config cfg = Config.INSTANCE;
    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final Map<Corpse, EditBox> swatches = new EnumMap<>(Corpse.class);  // the colour boxes, for the swatch beside each
    private LinearLayout rows;

    ConfigScreen() {
        super(Component.literal("SAMMUI SHAFTIN SUPPLEMENTARIES"));
    }

    @Override
    protected void init() {
        swatches.clear();
        layout.addTitleHeader(title, font);
        rows = LinearLayout.vertical().spacing(4);
        LinearLayout auto = LinearLayout.horizontal().spacing(4);
        auto.addChild(onOff("Auto Load Route", "Load the mineshaft's route when SkyHanni detects it", cfg.autoStart, v -> cfg.autoStart = v));
        auto.addChild(Button.builder(Component.literal("Config..."), b -> minecraft.gui.setScreen(new RoutesScreen(this))).width(60).build())
                .setTooltip(Tooltip.create(Component.literal("Which route each mineshaft loads, and your own routes' folder")));
        rows.addChild(CommonLayouts.labeledElement(font, auto, Component.literal("Auto Load Route")));
        toggle("Start at waypoint 1", "Send /shordered skipto 1 a second after entering a mineshaft, so the route starts at its first waypoint "
                + "instead of the one nearest you", cfg.skipFirst, v -> cfg.skipFirst = v);
        toggle("Corpse ESP", "A box round each corpse found, through walls", cfg.corpseEsp, v -> cfg.corpseEsp = v);
        toggle("Corpse title", "The mineshaft and its corpses on screen when they're found: PERI 1 2L 1U", cfg.corpseTitle, v -> cfg.corpseTitle = v);
        toggle("Corpse line", "A line from your crosshair to the nearest corpse found, in its colour", cfg.corpseLine, v -> cfg.corpseLine = v);
        toggle("Line skips Tungsten and Umber", "The corpse line ignores those two; their boxes stay", cfg.lineOnlyRich, v -> cfg.lineOnlyRich = v);
        toggle("Mute corpses", "Mute the Organ Donor's corpse sound in every mineshaft", cfg.muteCorpses, v -> cfg.muteCorpses = v);
        toggle("Bugged Pity Alert", "BUGGED PITY and a jingle when mining a block in the Glacite Tunnels doesn't move the tab's pity in 5 s. "
                + "Somewhat prone to false positives: the tab widget only refreshes every few seconds, so a slow update looks like a bugged one",
                cfg.buggedPity, v -> cfg.buggedPity = v);
        toggle("Shaft tracer", "A box and tracer to your mineshaft portal for 30 s when it spawns", cfg.shaftHighlight, v -> cfg.shaftHighlight = v);
        box("ESP life (s)", "Seconds each corpse's box shows once it's found; 0: till you leave", String.valueOf(cfg.espLife), s -> {
            if (s.matches("\\d{1,5}")) cfg.espLife = Integer.parseInt(s);
        });
        for (Corpse c : Corpse.values()) {
            String name = c.name().charAt(0) + c.name().substring(1).toLowerCase(Locale.ROOT);
            swatches.put(c, box(name + " colour", null, String.format("%06X", cfg.color(c)), s -> {
                if (Corpse.rgb(s, -1) >= 0) cfg.colors.put(c, s.replace("#", "").toUpperCase(Locale.ROOT));
            }));
        }
        rows.addChild(Button.builder(Component.literal("Mining Profit Tracker..."), b -> minecraft.gui.setScreen(new ProfitScreen(this)))
                .width(CONTROL + 80).build());
        rows.addChild(Button.builder(Component.literal("Shaft Journal..."), b -> minecraft.gui.setScreen(new JournalScreen(this)))
                .width(CONTROL + 80).build());
        ScrollableLayout scroll = new ScrollableLayout(minecraft, rows, layout.getContentHeight());
        scroll.setMinWidth(340);  // the rows are narrower than the screen: don't let the scrollbar sit under the labels
        layout.addToContents(scroll);
        layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(150).build());
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
    }

    /** A row: the label on the left, On/Off on the right. */
    private void toggle(String label, String tip, boolean value, Consumer<Boolean> set) {
        rows.addChild(CommonLayouts.labeledElement(font, onOff(label, tip, value, set), Component.literal(label)));
    }

    /** An On/Off button, for a row of its own or beside another control. */
    private CycleButton<Boolean> onOff(String label, String tip, boolean value, Consumer<Boolean> set) {
        CycleButton<Boolean> button = CycleButton.onOffBuilder(value).displayOnlyValue()
                .create(0, 0, CONTROL, ROW, Component.literal(label), (b, v) -> set.accept(v));
        if (tip != null) button.setTooltip(Tooltip.create(Component.literal(tip)));
        return button;
    }

    /** A row: `label` on the left, a text box on the right. */
    private EditBox box(String label, String tip, String value, Consumer<String> changed) {
        EditBox box = new EditBox(font, 0, 0, BOX, 18, Component.literal(label));
        box.setMaxLength(7);
        box.setValue(value);
        box.setResponder(changed);
        if (tip != null) box.setTooltip(Tooltip.create(Component.literal(tip)));
        rows.addChild(CommonLayouts.labeledElement(font, box, Component.literal(label)));
        return box;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        for (Map.Entry<Corpse, EditBox> e : swatches.entrySet()) {
            EditBox box = e.getValue();
            int top = box.getY(), x = box.getX() + box.getWidth() + 4;
            if (top < layout.getHeaderHeight() || top + SWATCH > height - layout.getFooterHeight()) continue;  // scrolled out of the list
            g.fill(x, top, x + SWATCH, top + SWATCH, 0xFF000000 | cfg.color(e.getKey()));
        }
    }

    @Override
    public void removed() {
        cfg.save();
    }
}
