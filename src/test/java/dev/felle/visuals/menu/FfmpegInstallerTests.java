package dev.felle.visuals.menu;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class FfmpegInstallerTests {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("ffmpeg-install-test");
        Path good = zip(root.resolve("good.zip"), "ffmpeg-1.0-essentials_build/bin/ffmpeg.exe");
        Path noBinary = zip(root.resolve("empty.zip"), "ffmpeg-1.0-essentials_build/README.txt");

        // Nothing installed and nothing on PATH: download, verify and unpack the executable.
        Path dir = root.resolve("install");
        String command = FfmpegInstaller.resolve(dir, "", true, good.toUri(), sha256(good));
        assert command.equals(dir.resolve("ffmpeg.exe").toString()) : command;
        assert Files.readString(Path.of(command)).equals("binary") : "wrong file unpacked";
        assert count(dir) == 1 : "temporary files left behind";

        // Already downloaded: the source is not touched again.
        assert FfmpegInstaller.resolve(dir, "", true, root.resolve("gone.zip").toUri(), "0").equals(command);

        // A tampered download is rejected and leaves nothing behind.
        Path tampered = root.resolve("tampered");
        expectFailure(() -> FfmpegInstaller.resolve(tampered, "", true, good.toUri(), "0".repeat(64)));
        assert count(tampered) == 0 : "rejected download left files";

        // An archive without ffmpeg.exe is an error, not an empty install.
        Path missing = root.resolve("missing");
        expectFailure(() -> FfmpegInstaller.resolve(missing, "", true, noBinary.toUri(), sha256(noBinary)));
        assert count(missing) == 0 : "failed install left files";

        // An FFmpeg already on PATH is used as is.
        Path bin = Files.createDirectories(root.resolve("bin"));
        Files.writeString(bin.resolve("ffmpeg.exe"), "system");
        String pathEnv = root.resolve("nowhere") + File.pathSeparator + bin;
        Path unused = root.resolve("unused");
        assert FfmpegInstaller.resolve(unused, pathEnv, true, good.toUri(), sha256(good)).equals("ffmpeg");
        assert !Files.exists(unused) : "downloaded although FFmpeg was on PATH";

        // Only Windows has a pinned build; elsewhere PATH stays the requirement.
        Path other = root.resolve("other");
        assert FfmpegInstaller.resolve(other, "", false, good.toUri(), sha256(good)).equals("ffmpeg");
        assert !Files.exists(other);

        assert FfmpegInstaller.progress() == -1 : "progress not cleared";
        System.out.println("FFmpeg installer tests passed");
    }

    private interface Action { void run() throws Exception; }

    private static void expectFailure(Action action) throws Exception {
        try {
            action.run();
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError("expected an IOException");
    }

    private static long count(Path dir) throws IOException {
        if (!Files.exists(dir)) return 0;
        try (var files = Files.list(dir)) { return files.count(); }
    }

    private static Path zip(Path target, String entry) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(entry));
            out.write("binary".getBytes());
        }
        return Files.write(target, bytes.toByteArray());
    }

    private static String sha256(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
