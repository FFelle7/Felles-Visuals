package dev.felle.visuals.cosmetics.hat;

/** An immutable 3x4 affine transform (rotation, scale, translation) for placing imported model parts. */
final class Affine {
    static final Affine IDENTITY = new Affine(new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0});
    /** Row-major: m[0..3] is the first row, the last column is the translation. */
    private final double[] m;

    private Affine(double[] m) { this.m = m; }

    static Affine translation(double x, double y, double z) {
        return new Affine(new double[] {1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z});
    }

    static Affine scale(double x, double y, double z) {
        return new Affine(new double[] {x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0});
    }

    /** Blockbench's Euler angles in degrees: X is applied first, then Y, then Z (three.js order "ZYX"). */
    static Affine eulerZYX(double degX, double degY, double degZ) {
        return rotationZ(Math.toRadians(degZ)).times(rotationY(Math.toRadians(degY))).times(rotationX(Math.toRadians(degX)));
    }

    static Affine rotationX(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Affine(new double[] {1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0});
    }

    static Affine rotationY(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Affine(new double[] {c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0});
    }

    static Affine rotationZ(double a) {
        double c = Math.cos(a), s = Math.sin(a);
        return new Affine(new double[] {c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0});
    }

    /** A unit quaternion (x, y, z, w) as a rotation. */
    static Affine quaternion(double x, double y, double z, double w) {
        double len = Math.sqrt(x * x + y * y + z * z + w * w);
        if (len < 1e-12) return IDENTITY;
        x /= len; y /= len; z /= len; w /= len;
        return new Affine(new double[] {
            1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0,
            2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0,
            2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0});
    }

    /** A glTF matrix: 16 numbers in column-major order (the last row is ignored). */
    static Affine columnMajor(double[] c) {
        return new Affine(new double[] {c[0], c[4], c[8], c[12], c[1], c[5], c[9], c[13], c[2], c[6], c[10], c[14]});
    }

    /** This transform applied after {@code other}. */
    Affine times(Affine other) {
        double[] a = m, b = other.m, r = new double[12];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 4; col++) {
                double v = a[row * 4] * b[col] + a[row * 4 + 1] * b[4 + col] + a[row * 4 + 2] * b[8 + col];
                r[row * 4 + col] = col == 3 ? v + a[row * 4 + 3] : v;
            }
        }
        return new Affine(r);
    }

    float[] point(double x, double y, double z) {
        return new float[] {
            (float) (m[0] * x + m[1] * y + m[2] * z + m[3]),
            (float) (m[4] * x + m[5] * y + m[6] * z + m[7]),
            (float) (m[8] * x + m[9] * y + m[10] * z + m[11])};
    }

    /** A surface normal: the inverse transpose of the linear part keeps it perpendicular under uneven scale. */
    float[] normal(double x, double y, double z) {
        double a = m[0], b = m[1], c = m[2], d = m[4], e = m[5], f = m[6], g = m[8], h = m[9], i = m[10];
        // Cofactor matrix = inverse transpose times the determinant; the determinant's size cancels on normalising.
        double nx = (e * i - f * h) * x + (f * g - d * i) * y + (d * h - e * g) * z;
        double ny = (c * h - b * i) * x + (a * i - c * g) * y + (b * g - a * h) * z;
        double nz = (b * f - c * e) * x + (c * d - a * f) * y + (a * e - b * d) * z;
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        double len = Math.sqrt(nx * nx + ny * ny + nz * nz) * Math.signum(det == 0 ? 1 : det);
        if (Math.abs(len) < 1e-12) return new float[] {Float.NaN, Float.NaN, Float.NaN};
        return new float[] {(float) (nx / len), (float) (ny / len), (float) (nz / len)};
    }
}
