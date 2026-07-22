package me.kmathers.reel.client;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

import javax.sound.sampled.AudioFormat;

import net.minecraft.client.sounds.AudioStream;

final class ReelAudioStream implements AudioStream {
    private final AudioFormat format;
    private final Object lock = new Object();
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private int queuedBytes = 0;
    private final AtomicLong bytesConsumed = new AtomicLong();
    private volatile float gain = 1.0f;
    private volatile boolean paused = false;

    ReelAudioStream(AudioFormat format) {
        this.format = format;
    }

    void setGain(float gain) {
        this.gain = Math.max(0.0f, Math.min(1.0f, gain));
    }

    void setPaused(boolean paused) {
        this.paused = paused;
    }

    @Override
    public AudioFormat getFormat() {
        return format;
    }

    void offer(byte[] chunk) {
        synchronized (lock) {
            queue.addLast(chunk);
            queuedBytes += chunk.length;
        }
    }

    int queuedBytes() {
        synchronized (lock) {
            return queuedBytes;
        }
    }

    long bytesConsumed() {
        return bytesConsumed.get();
    }

    @Override
    public ByteBuffer read(int size) {
        synchronized (lock) {
            if (queue.isEmpty()) {
                return null;
            }
            byte[] result = new byte[Math.min(size, queuedBytes)];
            int filled = 0;
            while (filled < result.length) {
                byte[] head = queue.peekFirst();
                int need = result.length - filled;
                if (head.length <= need) {
                    queue.pollFirst();
                    System.arraycopy(head, 0, result, filled, head.length);
                    filled += head.length;
                    queuedBytes -= head.length;
                } else {
                    System.arraycopy(head, 0, result, filled, need);
                    queue.pollFirst();
                    byte[] remainder = new byte[head.length - need];
                    System.arraycopy(head, need, remainder, 0, remainder.length);
                    queue.addFirst(remainder);
                    queuedBytes -= need;
                    filled += need;
                }
            }
            bytesConsumed.addAndGet(filled);
            applyGain(result, paused ? 0.0f : gain);
            return ByteBuffer.wrap(result);
        }
    }

    private static void applyGain(byte[] pcm, float gain) {
        if (gain >= 0.999f) {
            return;
        }
        if (gain <= 0.001f) {
            Arrays.fill(pcm, (byte) 0);
            return;
        }
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            short sample = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            int scaled = Math.round(sample * gain);
            scaled = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, scaled));
            pcm[i] = (byte) (scaled & 0xFF);
            pcm[i + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            queue.clear();
            queuedBytes = 0;
        }
    }
}
