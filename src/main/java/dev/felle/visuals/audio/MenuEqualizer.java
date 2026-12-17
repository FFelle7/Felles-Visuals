package dev.felle.visuals.audio;

import static java.lang.Math.*;

/** Stereo signed 16-bit little-endian menu audio. Keep filter histories across decoder blocks and loops. */
public final class MenuEqualizer {
    private final Filter[] filters = new Filter[SoundEqMath.BAND_COUNT];
    private int revision = -1;
    private double preamp, envelope;
    private boolean enabled, limiter;

    public void process(byte[] pcm, int bytes) {
        int current = SoundEqEngine.revision();
        if (revision != current) {
            configure(SoundEqEngine.CONFIG.copy());
            revision = current;
        }
        apply(pcm, bytes);
    }

    void configure(SoundEqConfig config) {
        enabled = config.enabled && !SoundEqMath.isFlat(config);
        limiter = config.limiter;
        preamp = SoundEqMath.dbToLinear(min(0f, config.preamp));
        envelope = 0;
        float[] gains = SoundEqMath.effectiveGains(config);
        for (int i = 0; i < filters.length; i++) {
            filters[i] = abs(gains[i]) < SoundEqMath.FLAT_EPSILON_DB ? null
                    : new Filter(SoundEqMath.BANDS[i], gains[i]);
        }
    }

    void apply(byte[] pcm, int bytes) {
        if (!enabled) return;
        for (int i = 0; i + 3 < bytes; i += 4) {
            double left = (short)((pcm[i] & 255) | pcm[i+1] << 8) * preamp;
            double right = (short)((pcm[i+2] & 255) | pcm[i+3] << 8) * preamp;
            for (Filter f : filters) if (f != null) {
                left = f.sample(left, 0);
                right = f.sample(right, 1);
            }
            if (limiter) {
                // Linked peak limiter with immediate attack and a roughly 100 ms release.
                envelope = max(max(abs(left), abs(right)), envelope * 0.9997733);
                double gain = 32000 / max(32000, envelope);
                left *= gain;
                right *= gain;
            }
            put(pcm, i, left);
            put(pcm, i+2, right);
        }
    }

    private static void put(byte[] pcm, int i, double value) {
        int s = (int) round(clamp(value, -32768, 32767));
        pcm[i] = (byte)s;
        pcm[i+1] = (byte)(s >> 8);
    }

    // Audio EQ Cookbook biquads, unit shelf slope and one-octave peaking bands.
    private static final class Filter {
        final double b0, b1, b2, a1, a2;
        final double[] z1 = new double[2], z2 = new double[2];

        Filter(SoundEqMath.Band band, float db) {
            double w = 2*PI*band.defaultFreq()/44100, c = cos(w), s = sin(w), a = pow(10, db/40);
            if (band.kind() == SoundEqMath.Kind.PEAK) {
                double alpha = s*sinh(log(2)*0.5*SoundEqMath.DEFAULT_WIDTH*w/s);
                double d = 1+alpha/a;
                b0 = (1+alpha*a)/d;
                b1 = a1 = -2*c/d;
                b2 = (1-alpha*a)/d;
                a2 = (1-alpha/a)/d;
            } else {
                double sign = band.kind() == SoundEqMath.Kind.LOW_SHELF ? 1 : -1;
                double sum = a+1, diff = a-1, slope = sqrt(2*a)*s;
                double d = sum+sign*diff*c+slope;
                b0 = a*(sum-sign*diff*c+slope)/d;
                b1 = 2*a*(sign*diff-sum*c)/d;
                b2 = a*(sum-sign*diff*c-slope)/d;
                a1 = -2*(sign*diff+sum*c)/d;
                a2 = (sum+sign*diff*c-slope)/d;
            }
        }

        double sample(double x, int channel) {
            double y = b0*x + z1[channel];
            z1[channel] = b1*x - a1*y + z2[channel];
            z2[channel] = b2*x - a2*y;
            return y;
        }
    }
}
