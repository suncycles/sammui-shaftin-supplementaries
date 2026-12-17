package shaftcoords;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;

/**
 * Mineshaft highlight, after Blade Extras': once chat says "MINESHAFT! A Mineshaft portal spawned nearby!" (ShaftCoords),
 * your portal's armor stand ("<you>'s Mineshaft Portal") gets a red box, seen through walls, and a tracer from your
 * crosshair to it, for LIFE ticks or till it goes.
 */
final class ShaftHighlight {
    static final int LIFE = 600, COLOR = 0xFFFF2222;  // 30 s; Blade Extras' red
    private static ArmorStand portal;
    private static int left;  // ticks of LIFE left

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ShaftHighlight::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(context -> render());
    }

    /** Your mineshaft portal spawned: on the client thread. */
    static void spawned() {
        left = LIFE;
        portal = null;
    }

    private static void tick(Minecraft mc) {
        if (left > 0) left--;
        if (portal != null && (portal.isRemoved() || portal.level() != mc.level)) portal = null;
        if (left == 0 || portal != null || mc.level == null || mc.player == null) return;
        String mine = mc.player.getName().getString() + "'s Mineshaft Portal";  // not someone else's
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof ArmorStand stand && stand.getName().getString().contains(mine)) {
                portal = stand;
                return;
            }
        }
    }

    private static void render() {
        if (portal == null || left == 0 || !Config.INSTANCE.shaftHighlight) return;
        Gizmos.cuboid(portal.getBoundingBox(), GizmoStyle.stroke(COLOR, 2f)).setAlwaysOnTop();
        tracer(portal.position().add(0, 1.625, 0), COLOR);
    }

    /** A line from your crosshair to the point to, through walls (CorpseEsp draws one too). */
    static void tracer(Vec3 to, int argb) {
        Camera cam = Minecraft.getInstance().gameRenderer.mainCamera();
        Vector3fc ahead = cam.forwardVector();  // a block ahead of the eye, so the line comes out of the crosshair
        Gizmos.line(cam.position().add(ahead.x(), ahead.y(), ahead.z()), to, argb, 2f).setAlwaysOnTop();
    }
}
