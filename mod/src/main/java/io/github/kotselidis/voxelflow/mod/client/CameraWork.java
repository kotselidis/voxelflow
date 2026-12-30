package io.github.kotselidis.voxelflow.mod.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.phys.Vec3;

/**
 * Takes the camera away from the player, who stands still meanwhile, as the game only lets those walk who see with their
 * own eyes. All methods run on the render thread.
 */
public final class CameraWork {
    /** Where the camera is and where it looks, in the game's degrees. */
    record View(Vec3 from, float yaw, float pitch) {
        static View towards(Vec3 from, Vec3 at) {
            Vec3 d = at.subtract(from);
            return new View(from, (float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
        }
    }

    /** Says what to see {@code partial} of a tick after the last one, or null to leave the camera with the player. */
    interface Operator {
        View view(float partial);
    }

    private static Operator show = partial -> null;
    private static Operator flight = partial -> null;
    private static Marker camera;

    private CameraWork() {
    }

    static void setShow(Operator operator) {
        show = operator;
    }

    /** Goes before the show. */
    static void setFlight(Operator operator) {
        flight = operator;
    }

    /** Whether the player sees something else than usual. */
    public static boolean isTaken() {
        return camera != null;
    }

    /** Called before the camera is set up for a frame. */
    public static void frame(float partial) {
        Minecraft mc = Minecraft.getInstance();
        View view = null;
        if (mc.level != null && mc.player != null) {
            view = flight.view(partial);
            if (view == null) {
                view = show.view(partial);
            }
        }
        if (view == null) {
            if (camera != null) {
                if (mc.player != null && mc.getCameraEntity() == camera) {
                    mc.setCameraEntity(mc.player);
                }
                camera = null;
            }
            return;
        }
        if (camera == null || camera.level() != mc.level) {
            camera = new Marker(EntityTypes.MARKER, mc.level);
        }
        camera.setPos(view.from);
        camera.setYRot(view.yaw);
        camera.setXRot(view.pitch);
        // The game would only smooth what is smooth already.
        camera.setOldPosAndRot();
        if (mc.getCameraEntity() != camera) {
            mc.setCameraEntity(camera);
        }
    }
}
