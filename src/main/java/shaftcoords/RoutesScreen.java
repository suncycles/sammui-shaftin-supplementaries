package shaftcoords;

import at.hannibal2.skyhanni.features.mining.glacitemineshaft.MineshaftDetection;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.CommonLayouts;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * /sss, Auto Load Route's Config: a row per Glacite Mineshaft type (SkyHanni's MineshaftType), on to load its route when
 * you enter it, and which route that is — the bundled ones and any .txt of your own in ShaftCoords.ROUTES, which the
 * folder button opens. "No route" leaves a type alone. Saved when you close it; /sss load <type> ignores the on/off.
 */
final class RoutesScreen extends Screen {
    private static final int TOGGLE = 50, FILE = 150, ROW = 20;
    private final Config cfg = Config.INSTANCE;
    private final Screen parent;
    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private LinearLayout rows;

    RoutesScreen(Screen parent) {
        super(Component.literal("Auto Load Route"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        layout.addTitleHeader(title, font);
        rows = LinearLayout.vertical().spacing(4);
        rows.addChild(new StringWidget(Component.literal("On loads that mineshaft's route when you enter it"), font));
        rows.addChild(Button.builder(Component.literal("Open routes folder..."), b -> ShaftCoords.openRoutes())
                .width(FILE + TOGGLE).build())
                .setTooltip(Tooltip.create(Component.literal("Put your own .txt routes here (SkyHanni's Ordered Waypoints format); "
                        + "one named like a bundled route is used instead of it")));
        List<String> choices = new ArrayList<>();
        choices.add("");  // "No route"
        choices.addAll(ShaftCoords.routeFiles());
        for (MineshaftDetection.MineshaftType type : MineshaftDetection.MineshaftType.values()) {
            String name = type.name();
            LinearLayout pair = LinearLayout.horizontal().spacing(4);
            pair.addChild(CycleButton.onOffBuilder(!cfg.typesOff.contains(name)).displayOnlyValue()
                    .create(0, 0, TOGGLE, ROW, Component.literal(name), (b, on) -> {
                        if (on) cfg.typesOff.remove(name);
                        else cfg.typesOff.add(name);
                    }));
            pair.addChild(CycleButton.<String>builder(f -> Component.literal(f.isEmpty() ? "No route" : "Load " + f), choice(name))
                    .withValues(choices).displayOnlyValue()
                    .create(0, 0, FILE, ROW, Component.literal(name), (b, f) -> {
                        if (f.equals(def(name))) cfg.routeFor.remove(name);  // back to the bundled table
                        else cfg.routeFor.put(name, f);
                    }));
            rows.addChild(CommonLayouts.labeledElement(font, pair, Component.literal(name.replace('_', ' '))));
        }
        ScrollableLayout scroll = new ScrollableLayout(minecraft, rows, layout.getContentHeight());
        scroll.setMinWidth(340);
        layout.addToContents(scroll);
        layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(150).build());
        layout.visitWidgets(this::addRenderableWidget);
        repositionElements();
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
    }

    /** The route file this type loads now: yours if you picked one, else the bundled table's, else "" (no route). */
    private String choice(String type) {
        String file = cfg.routeFor.getOrDefault(type, def(type));
        return ShaftCoords.routeFiles().contains(file) ? file : "";  // a file you deleted: back to no route
    }

    private static String def(String type) {
        String file = Routes.file(type);
        return file == null ? "" : file;
    }

    @Override
    public void onClose() {
        cfg.save();
        minecraft.gui.setScreen(parent);
    }
}
