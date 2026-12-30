package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.Steering;
import io.github.kotselidis.voxelflow.mod.Flying;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import io.github.kotselidis.voxelflow.mod.client.CameraWork.View;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Steers a whirlwind with the keys for walking, as seen from behind it. This game moves it at once and then tells the
 * server, so that it never feels slow. All methods run on the render thread.
 */
final class Flight {
    private static final double DISTANCE = 44;
    /** How high above its foot the camera looks. */
    private static final double MIDDLE = 11;
    private static final float START_PITCH = 28;
    private static final double CLEARANCE = 2.5;

    private final Whirlwind whirlwind;
    private final WhirlwindPlace place;
    private final Steering steering = new Steering();
    private final float yaw;
    private final float pitch;
    /** The lowest the camera may go, now and a tick ago. */
    private double floor = Double.NaN;
    private double lastFloor;

    Flight(Minecraft mc, Whirlwind whirlwind, WhirlwindPlace place) {
        this.whirlwind = whirlwind;
        this.place = place;
        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();
        // Towards the middle.
        mc.player.setYRot(180);
        mc.player.setXRot(START_PITCH);
        CameraWork.setFlight(this::view);
    }

    void tick(Minecraft mc) {
        Options keys = mc.options;
        boolean busy = mc.gui.screen() != null;
        steering.step(busy ? 0 : push(keys.keyUp.isDown(), keys.keyDown.isDown()), busy ? 0 : push(keys.keyLeft.isDown(), keys.keyRight.isDown()),
                mc.player.getYRot());
        double x = whirlwind.x() + steering.x();
        double z = whirlwind.z() + steering.z();
        place.move(mc.level.getGameTime(), x, z);
        if (ClientPlayNetworking.canSend(Flying.Place.TYPE)) {
            ClientPlayNetworking.send(new Flying.Place(x, z));
        }
        View view = view(1);
        if (view != null) {
            double land = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(view.from().x), Mth.floor(view.from().z)) + CLEARANCE;
            lastFloor = Double.isNaN(floor) ? land : floor;
            floor = Mth.lerp(0.25, lastFloor, land);
        }
    }

    private static int push(boolean there, boolean back) {
        return (there ? 1 : 0) - (back ? 1 : 0);
    }

    private View view(float partial) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 foot = WhirlwindRenderer.foot(partial);
        if (foot == null) {
            return null;
        }
        Vec3 middle = foot.add(0, MIDDLE, 0);
        Vec3 eye = middle.subtract(Vec3.directionFromRotation(mc.player.getXRot(), mc.player.getYRot()).scale(DISTANCE));
        double lowest = Double.isNaN(floor) ? eye.y : Mth.lerp(partial, lastFloor, floor);
        return View.towards(eye.y < lowest ? new Vec3(eye.x, lowest, eye.z) : eye, middle);
    }

    /** Gives the player their own eyes back, looking where they did before. */
    void end(Minecraft mc) {
        CameraWork.setFlight(partial -> null);
        if (mc.player != null) {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        }
    }
}
