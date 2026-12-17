package dev.felle.visuals.menu;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/** Reads the PAM headers FFmpeg writes before every RGBA frame ({@code -c:v pam -f image2pipe}). */
public final class PamFrames {
    private PamFrames() {}

    /** Width and height of the next frame; refuses sizes beyond {@code limit} or 40 megapixels. */
    public static int[] readHeader(InputStream input, int limit) throws IOException {
        if (!line(input).equals("P7")) throw new IOException("Invalid video frame header");
        int width = 0, height = 0;
        for (int i = 0; i < 10; i++) {
            String field = line(input);
            if (field.equals("ENDHDR")) {
                if (width < 1 || height < 1 || width > limit || height > limit || (long) width * height > 40_000_000L)
                    throw new IOException("Video frame exceeds the supported size");
                return new int[] {width, height};
            }
            if (field.startsWith("WIDTH ")) width = Integer.parseInt(field.substring(6).trim());
            if (field.startsWith("HEIGHT ")) height = Integer.parseInt(field.substring(7).trim());
        }
        throw new IOException("Invalid video frame header");
    }

    private static String line(InputStream input) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            int value = input.read();
            if (value == -1) throw new EOFException("Could not decode animation");
            if (value == '\n') return text.toString();
            text.append((char) value);
        }
        throw new IOException("Invalid video frame header");
    }
}
