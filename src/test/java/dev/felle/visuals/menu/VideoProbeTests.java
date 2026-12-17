package dev.felle.visuals.menu;

import java.util.Arrays;

public final class VideoProbeTests {
    public static void main(String[] args) throws Exception {
        String fourK = """
                Input #0, mov,mp4,m4a,3gp,3g2,mj2, from 't4k60.mp4':
                  Duration: 00:00:06.00, start: 0.000000, bitrate: 108720 kb/s
                  Stream #0:0[0x1](und): Video: h264 (Constrained Baseline) (avc1 / 0x31637661), yuv420p(progressive), 3840x2160 [SAR 1:1 DAR 16:9], 108717 kb/s, 60 fps, 60 tbr, 15360 tbn (default)
                At least one output file must be specified
                """;
        VideoProbe probe = VideoProbe.parse(fourK);
        assert probe.width() == 3840 && probe.height() == 2160 : probe;
        assert probe.fps() == 60 && Math.abs(probe.seconds() - 6) < 1e-9 : probe;

        // NTSC rates, hours, and a phone video stored sideways.
        VideoProbe phone = VideoProbe.parse("""
                  Duration: 01:02:03.50, start: 0.000000, bitrate: 9000 kb/s
                  Stream #0:0: Video: hevc (Main), yuv420p(tv), 1920x1080, 9000 kb/s, 29.97 fps, 29.97 tbr, 90k tbn
                      Side data:
                        displaymatrix: rotation of -90.00 degrees
                """);
        assert phone.width() == 1080 && phone.height() == 1920 : phone;
        assert Math.abs(phone.fps() - 29.97) < 1e-9 && Math.abs(phone.seconds() - 3723.5) < 1e-9 : phone;

        // Without an fps field the tbr guess is used, unless it is WebM's meaningless 1k; then 30.
        assert VideoProbe.parse("Stream #0:0: Video: vp9, yuv420p, 1280x720, 25 tbr, 1k tbn").fps() == 25;
        assert VideoProbe.parse("Stream #0:0: Video: vp9, yuv420p, 1280x720, 1k tbr, 1k tbn").fps() == VideoProbe.FALLBACK_FPS;
        assert VideoProbe.parse("Stream #0:0: Video: vp9, yuv420p, 1280x720").fps() == VideoProbe.FALLBACK_FPS;

        boolean refused = false;
        try { VideoProbe.parse("Stream #0:0: Audio: mp3, 44100 Hz, stereo"); } catch (java.io.IOException expected) { refused = true; }
        assert refused : "audio-only file accepted as video";

        // Decoded just large enough to cover the window, never above the source or the GPU limit, always even.
        assert Arrays.equals(VideoProbe.coverSize(3840, 2160, 1920, 1080, 16384), new int[] {1920, 1080});
        assert Arrays.equals(VideoProbe.coverSize(3840, 2160, 3840, 2160, 16384), new int[] {3840, 2160});
        assert Arrays.equals(VideoProbe.coverSize(1280, 720, 3840, 2160, 16384), new int[] {1280, 720}) : "upscaled";
        assert Arrays.equals(VideoProbe.coverSize(3840, 1600, 1920, 1080, 16384), new int[] {2592, 1080});
        assert Arrays.equals(VideoProbe.coverSize(8000, 4000, 8000, 4000, 4096), new int[] {4096, 2048});
        int[] odd = VideoProbe.coverSize(1001, 999, 1001, 999, 16384);
        assert odd[0] % 2 == 0 && odd[1] % 2 == 0 : Arrays.toString(odd);

        // 4K and 8K stills are read at full detail when the GPU allows it, a fraction of the pixels when not.
        assert MenuMedia.subsampling(3840, 2160, 16384) == 1;
        assert MenuMedia.subsampling(7680, 4320, 16384) == 1;
        assert MenuMedia.subsampling(7680, 4320, 4096) == 2;
        assert MenuMedia.subsampling(12000, 12000, 16384) == 2 : "40 megapixel cap";

        System.out.println("Video probe tests passed");
    }
}
