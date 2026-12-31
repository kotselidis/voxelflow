package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.mod.Mood;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.phys.Vec3;

/** What one villager's body and face are doing. Everything changes smoothly, however fast the frames come. */
final class Soul {
    private static final double ATTENTION = 9;
    private static final double AWE = 110;
    private static final float EYES_REACH = 40;

    private final float phase;
    private final float[] moods = new float[Mood.values().length];
    private float time = Float.NaN;
    private float running;
    private float speaking;
    private float gazeLeft;
    private float gazeUp;
    private float glance;

    Soul(Villager villager) {
        phase = Math.floorMod(villager.getUUID().hashCode(), 1000) / 1000f;
    }

    void update(Villager villager, LivelyState out, float partial) {
        float now = out.ageInTicks;
        float past = Float.isNaN(time) || now < time ? 100 : now - time;
        time = now;

        Mood mood = Mood.of(villager);
        for (Mood m : Mood.values()) {
            moods[m.ordinal()] = follow(moods[m.ordinal()], m == mood ? 1 : 0, 0.22f, past);
        }
        boolean asleep = out.hasPose(Pose.SLEEPING);
        running = follow(running, smooth(0.55f, 0.95f, out.walkAnimationSpeed), 0.25f, past);
        speaking = follow(speaking, Lips.isSpeaking(villager) ? 1 : 0, 0.2f, past);

        // Fright comes first, then manners, then boredom.
        float fear = moods[Mood.AFRAID.ordinal()];
        Vec3 eyes = villager.getEyePosition(partial);
        Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        Vec3 storm = WhirlwindRenderer.strength(partial) > 0.2f ? WhirlwindRenderer.foot(partial) : EruptionRenderer.crater(partial);
        Vec3 target = storm != null && storm.distanceTo(eyes) < AWE ? storm.add(0, 18, 0) : null;
        boolean isStorm = target != null;
        if (target == null) {
            target = Lips.closest(villager, ATTENTION);
        }
        if (target == null) {
            // Not all the time, for that would be staring.
            if (camera.distanceTo(eyes) < ATTENTION && (Lips.isSpeaking(villager) || random(Mth.floor(now / 50), 5) < 0.65f)) {
                target = camera;
            }
        }
        float left = 0;
        float up = 0;
        float turn = 0;
        if (target != null) {
            Vec3 way = target.subtract(eyes);
            float yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()));
            float aside = Mth.wrapDegrees(yaw - out.bodyRot - out.yRot);
            // Looks over its shoulder now and then while it runs.
            boolean looksBack = isStorm && fear > 0.4f && random(Mth.floor(now / 17), 6) < 0.4f;
            if (looksBack || isStorm && running < 0.3f) {
                turn = Math.clamp(aside, -65f, 65f) * Mth.DEG_TO_RAD;
                aside -= turn * Mth.RAD_TO_DEG;
            }
            left = Math.clamp(-aside / EYES_REACH, -1f, 1f);
            up = Math.clamp((out.xRot - pitch) / EYES_REACH, -1f, 1f);
            if (Math.abs(aside) > 110) {
                left = 0;
            }
        } else {
            int step = Mth.floor(now / 32 + phase * 7);
            if (random(step, 1) < 0.5f) {
                left = random(step, 2) * 1.6f - 0.8f;
                up = random(step, 3) * 0.8f - 0.4f;
            }
        }
        // Eyes jump, heads do not.
        gazeLeft = follow(gazeLeft, left, 0.7f, past);
        gazeUp = follow(gazeUp, up, 0.7f, past);
        glance = follow(glance, turn, 0.22f, past);

        Vec3 toCamera = camera.subtract(eyes);
        float front = out.bodyRot + out.yRot + glance * Mth.RAD_TO_DEG;
        // Looking up or down, or lying in bed, it could be seen from anywhere.
        out.faceSeen = asleep || Math.abs(toCamera.y) > toCamera.horizontalDistance() || Math.abs(out.xRot) > 45
                || Math.abs(Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(-toCamera.x, toCamera.z)) - front)) < 115;

        System.arraycopy(moods, 0, out.moods, 0, moods.length);
        out.phase = phase;
        out.running = running;
        out.speaking = speaking;
        out.mouthOpen = Lips.open(villager);
        out.mouthWide = Lips.wide(villager);
        out.shut = asleep ? 1 : blink(now);
        out.gazeLeft = gazeLeft;
        out.gazeUp = gazeUp;
        out.glance = asleep ? 0 : glance;
        out.holds = !out.heldItem.isEmpty();
        out.patch = villager.getVillagerData().profession().is(VillagerProfession.WEAPONSMITH);
    }

    private float blink(float now) {
        float every = 62 + 50 * phase;
        float since = (now + phase * 900) % every;
        return Math.max(0, 1 - Math.abs(since - 2) / 2);
    }

    /** Gets closer to {@code goal} by {@code share} in every tick. */
    private static float follow(float value, float goal, float share, float ticks) {
        return goal + (value - goal) * (float) Math.pow(1 - share, ticks);
    }

    private float random(int step, int what) {
        float x = Mth.sin(step * 12.9898f + phase * 78.233f + what * 37.719f) * 43758.547f;
        return x - Mth.floor(x);
    }

    private static float smooth(float from, float to, float value) {
        float t = Math.clamp((value - from) / (to - from), 0f, 1f);
        return t * t * (3 - 2 * t);
    }
}
