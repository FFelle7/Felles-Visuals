package dev.felle.visuals.cosmetics;

/**
 * Which cape PNGs we accept. The cape model's UVs are in 64x32 units, so any image with a 2:1 ratio and a
 * width that is a multiple of 64 maps directly (HD capes). Classic 22x17 capes (and their multiples) are
 * padded into a 64x32 canvas. A vertical strip of 2:1 frames is an animated cape.
 */
public record CapeFormat(Kind kind, int frameWidth, int frameHeight, int frames, String problem) {
    public enum Kind { STANDARD, CLASSIC, ANIMATED, INVALID }

    public static final int MAX_WIDTH = 1024, MAX_FRAMES = 64;

    public static CapeFormat classify(int width, int height) {
        if (width <= 0 || height <= 0) return invalid("The image is empty");
        if (width > MAX_WIDTH) return invalid("Too large: capes can be at most " + MAX_WIDTH + " pixels wide");
        if (width * 17 == height * 22 && width % 22 == 0) return new CapeFormat(Kind.CLASSIC, width, height, 1, "");
        if (width % 64 != 0) return invalid("Use 64x32 (or 128x64, 256x128, ...); this one is " + width + "x" + height);
        int frameHeight = width / 2;
        if (height == frameHeight) return new CapeFormat(Kind.STANDARD, width, height, 1, "");
        if (height % frameHeight == 0) {
            int frames = height / frameHeight;
            if (frames > MAX_FRAMES) return invalid("Too many animation frames (max " + MAX_FRAMES + ")");
            return new CapeFormat(Kind.ANIMATED, width, frameHeight, frames, "");
        }
        return invalid("Capes are 2:1 (64x32); animated capes stack 2:1 frames vertically. This one is " + width + "x" + height);
    }

    /** Width of the 64x32-layout canvas the cape is drawn into. */
    public int canvasWidth() { return kind == Kind.CLASSIC ? 64 * (frameWidth / 22) : frameWidth; }

    public boolean valid() { return kind != Kind.INVALID; }

    private static CapeFormat invalid(String why) { return new CapeFormat(Kind.INVALID, 0, 0, 0, why); }
}
