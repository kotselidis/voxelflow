package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.Steering;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Knows where a whirlwind is, whether it wanders or somebody steers it. All methods run on the render thread. */
final class WhirlwindPlace {
    private static final double CATCHING_UP = 0.35;

    private final Whirlwind whirlwind;
    // Of a steered one.
    private double x;
    private double z;
    private double lastX;
    private double lastZ;
    private long tick;
    private double toldX;
    private double toldZ;

    WhirlwindPlace(Whirlwind whirlwind) {
        this.whirlwind = whirlwind;
        x = lastX = toldX = whirlwind.x();
        z = lastZ = toldZ = whirlwind.z() + Steering.START;
    }

    /** Somebody else's has got here. */
    void tell(double x, double z) {
        toldX = x;
        toldZ = z;
    }

    /** One tick further, for somebody else's. */
    void follow(long now) {
        move(now, Mth.lerp(CATCHING_UP, x, toldX), Mth.lerp(CATCHING_UP, z, toldZ));
    }

    void move(long now, double toX, double toZ) {
        tick = now;
        lastX = x;
        lastZ = z;
        x = toX;
        z = toZ;
    }

    /** Where it touches the ground; y is not set. */
    Vec3 at(double time) {
        if (!whirlwind.isSteered()) {
            return whirlwind.place(time);
        }
        double part = Math.clamp(time - tick, 0, 1);
        return new Vec3(Mth.lerp(part, lastX, x), 0, Mth.lerp(part, lastZ, z));
    }

    /** How far it gets in a second. */
    Vec3 speed(double time) {
        if (!whirlwind.isSteered()) {
            return whirlwind.place(time + 20).subtract(whirlwind.place(time));
        }
        return new Vec3(x - lastX, 0, z - lastZ).scale(Steering.TICKS_PER_SECOND);
    }
}
