package dev.felle.visuals.menu;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class MenuVolumeTests {
    public static void main(String[] args) {
        short[] samples = {20000, -20000, Short.MAX_VALUE, Short.MIN_VALUE};

        assert Arrays.equals(scaled(samples, 1f), samples) : "full volume changed the audio";
        assert Arrays.equals(scaled(samples, 0f), new short[4]) : "zero volume is not silent";
        // The slider is squared so that it sounds even: half way is a quarter of the amplitude.
        assert Arrays.equals(scaled(samples, 0.5f), new short[] {5000, -5000, 8191, -8192})
                : Arrays.toString(scaled(samples, 0.5f));

        // Only the bytes that were read are touched.
        byte[] pcm = pcm(samples);
        MenuMedia.applyVolume(pcm, 4, 0f);
        assert Arrays.equals(shorts(pcm), new short[] {0, 0, Short.MAX_VALUE, Short.MIN_VALUE});

        System.out.println("Menu volume tests passed");
    }

    private static short[] scaled(short[] samples, float volume) {
        byte[] pcm = pcm(samples);
        MenuMedia.applyVolume(pcm, pcm.length, volume);
        return shorts(pcm);
    }

    private static byte[] pcm(short[] samples) {
        byte[] bytes = new byte[samples.length * 2];
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples);
        return bytes;
    }

    private static short[] shorts(byte[] pcm) {
        short[] samples = new short[pcm.length / 2];
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
        return samples;
    }
}
