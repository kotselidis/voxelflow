package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.voice.Voice;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.entity.LivingEntity;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;

/** A line that has just been synthesised, coming from a villager's mouth. */
final class VoiceSound extends AbstractTickableSoundInstance {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("voxelflow", "voice");
    private static final int REACH = 28;

    private final LivingEntity speaker;
    private final short[] samples;

    VoiceSound(LivingEntity speaker, short[] samples) {
        super(SoundEvent.createVariableRangeEvent(ID), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
        this.speaker = speaker;
        this.samples = samples;
        tick();
    }

    /** There is no file to look up. */
    @Override
    public boolean resolveAndSelectSound(SoundManager manager) {
        soundEvent = new WeighedSoundEvents((Component) null);
        sound = new Sound(ID, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, REACH);
        return true;
    }

    @Override
    public CompletableFuture<AudioStream> getAudioStream(SoundBufferLibrary buffers, Identifier id, boolean isLooping) {
        return CompletableFuture.completedFuture(new AudioStream() {
            private int next;

            @Override
            public AudioFormat getFormat() {
                return new AudioFormat(Voice.RATE, 16, 1, true, false);
            }

            @Override
            public ByteBuffer read(int bytes) {
                int count = Math.min(bytes / 2, samples.length - next);
                ByteBuffer out = BufferUtils.createByteBuffer(count * 2);
                out.asShortBuffer().put(samples, next, count);
                next += count;
                return out;
            }

            @Override
            public void close() {
            }
        });
    }

    @Override
    public void tick() {
        if (speaker.isRemoved()) {
            stop();
            return;
        }
        x = speaker.getX();
        y = speaker.getEyeY();
        z = speaker.getZ();
    }
}
