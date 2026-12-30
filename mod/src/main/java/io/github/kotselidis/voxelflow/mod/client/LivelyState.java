package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.mod.Mood;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;

/** Everything that decides how a villager looks in one frame. Shares go from 0 to 1. */
final class LivelyState extends VillagerRenderState {
    /** Whether it is close enough for arms and knees that move. The rest only counts then. */
    boolean lively;
    /** Whether it is even closer, so that its expression can be seen. */
    boolean expressive;
    /** Whether the front of its head can be in view. */
    boolean faceSeen;
    /** How much of each feeling there is. */
    final float[] moods = new float[Mood.values().length];
    /** Different for every villager, so that they do not move in step. */
    float phase;
    float running;
    float speaking;
    float mouthOpen;
    float mouthWide;
    /** How far the eyes are shut. */
    float shut;
    /** Where the eyes look: 1 is as far as they go to the villager's left, and up. */
    float gazeLeft;
    float gazeUp;
    /** How far the head turns away from where it would point, in radians. */
    float glance;
    boolean holds;
    /** Whether the left eye is behind a patch. */
    boolean patch;

    float mood(Mood mood) {
        return moods[mood.ordinal()];
    }
}
