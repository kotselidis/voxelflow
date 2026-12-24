package io.github.kotselidis.voxelflow.voice;

import io.github.kotselidis.voxelflow.GpuRuntime;
import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.WorkerGrid;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

import java.util.Random;

/** Speaks lines of text on the GPU, in a stylised voice. Needs TornadoVM. Not safe for use by several threads at once. */
public final class SpeechSynthesiser implements Voice {
    /** Longer lines are cut short. */
    public static final int MAX_SECONDS = 8;
    private static final int LOCAL = 64;
    private static final int MAX_STEPS = MAX_SECONDS * Score.STEPS_PER_SECOND;

    private final FloatArray steps = new FloatArray(MAX_STEPS * Score.FIELDS);
    private final IntArray length = new IntArray(1);
    private final FloatArray tones = new FloatArray(2 * VoiceKernels.TONES);
    private final FloatArray samples = new FloatArray(MAX_SECONDS * RATE);
    private final TornadoExecutionPlan plan;

    public SpeechSynthesiser() {
        GpuRuntime.start();
        Random random = new Random(7);
        for (int k = 0; k < VoiceKernels.TONES; k++) {
            // One in each stretch of the range, so that no part of it is missing.
            tones.set(2 * k, 400 + (k + random.nextFloat()) * 8600 / VoiceKernels.TONES);
            tones.set(2 * k + 1, random.nextFloat());
        }
        WorkerGrid grid = new WorkerGrid1D(Math.ceilDiv(samples.getSize(), LOCAL) * LOCAL);
        grid.setLocalWork(LOCAL, 1, 1);
        plan = new TornadoExecutionPlan(new TaskGraph("voice")
                .transferToDevice(DataTransferMode.FIRST_EXECUTION, tones)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, steps, length)
                .task("speak", VoiceKernels::speak, new KernelContext(), steps, length, tones, samples)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, samples)
                .snapshot());
        plan.withGridScheduler(new GridScheduler("voice.speak", grid));
    }

    @Override
    public short[] speak(String text, Speaker speaker) {
        if (Pronunciation.of(text).isBlank()) {
            return new short[0];
        }
        Score score = Score.of(text, speaker, MAX_STEPS);
        for (int i = 0; i < score.steps.length; i++) {
            steps.set(i, score.steps[i]);
        }
        length.set(0, score.count);
        plan.execute();
        float[] sum = new float[Math.max(0, score.count - 1) * VoiceKernels.SAMPLES_PER_STEP];
        for (int i = 0; i < sum.length; i++) {
            sum[i] = samples.get(i);
        }
        return Loudness.level(sum);
    }
}
