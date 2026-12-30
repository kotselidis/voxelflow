package io.github.kotselidis.voxelflow.mod;

import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Whirls caught villagers up and around, and lets them float down again unharmed. */
final class Updraft {
    /** How close to the middle villagers are caught, in blocks. */
    static final double REACH = 9;
    private static final int LIFT_TICKS = 50;
    private static final int FLOAT_TICKS = 20 * 12;
    private static final double HIGHEST = 15;

    private static final class Lifted {
        private final double from;
        private double angle;
        private int age;

        Lifted(double from, double angle) {
            this.from = from;
            this.angle = angle;
        }
    }

    private final Map<Villager, Lifted> lifted = new HashMap<>();
    /** Those who float down, with the game time when that ends at the latest. Until they land they cannot be caught again. */
    private final Map<Villager, Long> floating = new HashMap<>();
    private int caught;

    /** How many catches there were, of the same villager as well. */
    int caught() {
        return caught;
    }

    boolean holds(Villager villager) {
        return lifted.containsKey(villager) || floating.containsKey(villager);
    }

    void lift(Villager villager, double x, double z) {
        lifted.put(villager, new Lifted(villager.getY(), Math.atan2(villager.getZ() - z, villager.getX() - x)));
        caught++;
    }

    /** Carries everybody along with the whirlwind at (x, z). */
    void tick(long now, double x, double z) {
        floating.entrySet().removeIf(e -> e.getValue() <= now || e.getKey().onGround() || e.getKey().isRemoved());
        for (Iterator<Map.Entry<Villager, Lifted>> i = lifted.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Villager, Lifted> e = i.next();
            Villager villager = e.getKey();
            Lifted state = e.getValue();
            if (villager.isRemoved() || !villager.isAlive()) {
                i.remove();
            } else if (++state.age > LIFT_TICKS) {
                i.remove();
                drop(villager, now);
                villager.setDeltaMovement(-Math.sin(state.angle) * 0.8, 0.2, Math.cos(state.angle) * 0.8);
            } else {
                state.angle += 0.3;
                double radius = 2.5 + state.age * 0.05;
                Vec3 to = new Vec3(x + radius * Math.cos(state.angle), state.from + Math.min(HIGHEST, state.age * 0.4),
                        z + radius * Math.sin(state.angle));
                Vec3 way = to.subtract(villager.position()).scale(0.4);
                villager.setDeltaMovement(way.length() > 1.2 ? way.normalize().scale(1.2) : way);
                villager.setYBodyRot(Mth.wrapDegrees(state.age * 24f));
                villager.resetFallDistance();
            }
        }
    }

    /** Lets everybody go. */
    void stop(long now) {
        lifted.keySet().forEach(villager -> drop(villager, now));
        lifted.clear();
    }

    private void drop(Villager villager, long now) {
        villager.resetFallDistance();
        villager.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, FLOAT_TICKS));
        floating.put(villager, now + FLOAT_TICKS);
    }
}
