package dev.felle.visuals.menu;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.fabricmc.loader.api.FabricLoader;

/** Supplies FFmpeg for animated backgrounds, video capes and the radio: the one on PATH, or a pinned Windows build downloaded once. */
public final class FfmpegInstaller {
    // gyan.dev's release, the same project winget installs. Update the URL and checksum together.
    private static final URI SOURCE = URI.create(
            "https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip");
    private static final String SHA256 = "b9bbbb3acece000cbeec994f856649354e52c773807841e78908374b24d658fd";
    private static volatile int progress = -1;

    private FfmpegInstaller() {}

    /** Download percentage, or -1 when nothing is downloading. */
    public static int progress() { return progress; }

    /** The command that starts FFmpeg. Blocks while downloading, so never call it on the render thread. */
    public static String command() throws IOException {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve("fellesvisuals").resolve("ffmpeg");
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows")
                && System.getProperty("os.arch").contains("64");
        String path = System.getenv("PATH");
        return resolve(dir, path == null ? "" : path, windows, SOURCE, SHA256);
    }

    static synchronized String resolve(Path dir, String pathEnv, boolean windows, URI source, String sha256)
            throws IOException {
        Path installed = dir.resolve("ffmpeg.exe");
        if (Files.isRegularFile(installed)) return installed.toString();
        if (!windows || onPath(pathEnv)) return "ffmpeg";
        try {
            install(source, sha256, installed);
        } catch (IOException error) {
            throw new IOException("Could not download FFmpeg: " + error.getMessage(), error);
        } finally {
            progress = -1;
        }
        return installed.toString();
    }

    private static boolean onPath(String pathEnv) {
        for (String entry : pathEnv.split(Pattern.quote(File.pathSeparator))) {
            String folder = entry.replace("\"", "").trim();
            if (!folder.isEmpty() && new File(folder, "ffmpeg.exe").isFile()) return true;
        }
        return false;
    }

    // Both steps write to temporary files, so an ffmpeg.exe that exists is always complete and verified.
    private static void install(URI source, String sha256, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        Path archive = Files.createTempFile(target.getParent(), "download", ".zip");
        Path unpacked = null;
        try {
            progress = 0;
            String actual = download(source, archive);
            if (!actual.equalsIgnoreCase(sha256)) throw new IOException("checksum does not match");
            unpacked = Files.createTempFile(target.getParent(), "unpack", ".tmp");
            unpack(archive, unpacked);
            Files.move(unpacked, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(archive);
            if (unpacked != null) Files.deleteIfExists(unpacked);
        }
    }

    private static String download(URI source, Path archive) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException(error);
        }
        URLConnection connection = source.toURL().openConnection();
        connection.setConnectTimeout(20_000);
        connection.setReadTimeout(30_000);
        long total = connection.getContentLengthLong();
        try (InputStream input = new DigestInputStream(connection.getInputStream(), digest);
             var output = Files.newOutputStream(archive)) {
            byte[] buffer = new byte[64 * 1024];
            long received = 0;
            for (int read; (read = input.read(buffer)) != -1; ) {
                output.write(buffer, 0, read);
                received += read;
                if (total > 0) progress = (int) Math.min(100, received * 100 / total);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void unpack(Path archive, Path target) throws IOException {
        try (var zip = new ZipInputStream(Files.newInputStream(archive))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (entry.getName().endsWith("/bin/ffmpeg.exe")) {
                    Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
        }
        throw new IOException("ffmpeg.exe is missing from the archive");
    }
}
