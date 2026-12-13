package dev.felle.visuals.hdr;

/** Input bounds for display tuning; real effect is checked in the HDR client smoke fixture. */
public final class HdrSettingsTests {
    public static void main(String[] args) {
        var c = new HdrSettings.Config();
        if (c.enabled) throw new AssertionError("HDR tuning should start disabled");
        if (c.exposure != .85f || c.highlights != .55f || c.bloomReduction != .5f)
            throw new AssertionError("Unexpected defaults");
        c.exposure = Float.NaN; c.highlights = Float.POSITIVE_INFINITY; c.bloomReduction = Float.NEGATIVE_INFINITY;
        c.normalize();
        if (c.exposure != .85f || c.highlights != .55f || c.bloomReduction != .5f)
            throw new AssertionError("Invalid numeric values must use defaults");
        c.exposure = -5f; c.highlights = 9f; c.bloomReduction = -3f; c.normalize();
        if (c.exposure != .4f || c.highlights != 1f || c.bloomReduction != 0f)
            throw new AssertionError("Out-of-range values must be bounded");
        c.exposure = 3f; c.highlights = -1f; c.bloomReduction = 5f; c.normalize();
        if (c.exposure != 1.4f || c.highlights != 0f || c.bloomReduction != 1f)
            throw new AssertionError("Opposite bounds must be enforced");
        System.out.println("HDR settings defaults and bounds passed");
    }
}
