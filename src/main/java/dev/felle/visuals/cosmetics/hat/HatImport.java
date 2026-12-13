package dev.felle.visuals.cosmetics.hat;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Copies picked hat models into the hats folder, each into a folder of its own together with the files it
 * needs (MTL, textures, .bin buffers), so the hat keeps working when the originals move. Pure Java.
 */
public final class HatImport {
    private HatImport() {}

    /**
     * @param picked models and, optionally, pictures picked with them: an OBJ without a texture of its own takes
     *               the first picked picture
     * @return the copied models, ready for {@link HatFormats#read}
     */
    public static List<Path> importModels(Path hatsDir, List<Path> picked) throws IOException {
        List<Path> models = picked.stream().filter(p -> HatFormats.supported(p.getFileName().toString())).toList();
        if (models.isEmpty()) throw new IOException("Choose a .bbmodel, .obj, .gltf or .glb file");
        Path picture = picked.stream().filter(p -> isPicture(p.getFileName().toString())).findFirst().orElse(null);
        List<Path> out = new ArrayList<>();
        for (Path model : models) {
            if (Files.size(model) > HatFormats.MAX_FILE_BYTES) throw new IOException(model.getFileName() + " is larger than 64 MB");
            Path source = model.toAbsolutePath().normalize();
            Path sourceFolder = source.getParent();
            Path folder = uniqueFolder(hatsDir, baseName(source.getFileName().toString()));
            Files.createDirectories(folder);
            Path target = folder.resolve(safeName(source.getFileName().toString()));
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            Set<Path> needed = new LinkedHashSet<>(dependencies(source));
            for (Path file : needed) {
                Path relative = sourceFolder.relativize(file.toAbsolutePath().normalize());
                Path copy = folder.resolve(relative).normalize();
                if (!copy.startsWith(folder) || Files.size(file) > HatFormats.MAX_FILE_BYTES) continue;
                if (copy.getParent() != null) Files.createDirectories(copy.getParent());
                Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
            }
            boolean objWithoutPicture = target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".obj")
                && needed.stream().noneMatch(p -> isPicture(p.getFileName().toString()));
            if (objWithoutPicture && picture != null) {
                String ext = picture.getFileName().toString().substring(picture.getFileName().toString().lastIndexOf('.'));
                Files.copy(picture, folder.resolve(baseName(target.getFileName().toString()) + ext.toLowerCase(Locale.ROOT)), StandardCopyOption.REPLACE_EXISTING);
            }
            out.add(target);
        }
        return out;
    }

    /** The files a model refers to that exist beside it. */
    static List<Path> dependencies(Path model) throws IOException {
        String name = model.getFileName().toString().toLowerCase(Locale.ROOT);
        List<Path> out = new ArrayList<>();
        if (name.endsWith(".obj")) return ObjFormat.dependencies(model);
        if (name.endsWith(".gltf") || name.endsWith(".glb")) {
            for (String reference : GltfFormat.references(model)) {
                Path file = HatFormats.sibling(model, reference);
                if (file != null) out.add(file);
            }
        } else if (name.endsWith(".bbmodel")) {
            try {
                JsonObject root = JsonParser.parseString(Files.readString(model, StandardCharsets.UTF_8)).getAsJsonObject();
                if (root.has("textures")) for (JsonElement texture : root.getAsJsonArray("textures")) {
                    JsonObject t = texture.getAsJsonObject();
                    if (t.has("source") && t.get("source").getAsString().startsWith("data:")) continue;
                    for (String key : new String[] {"relative_path", "path"}) {
                        Path file = t.has(key) ? HatFormats.sibling(model, t.get(key).getAsString()) : null;
                        if (file != null) { out.add(file); break; }
                    }
                }
            } catch (RuntimeException e) {
                throw new IOException("Not a Blockbench project");
            }
        }
        return out;
    }

    /** Hat folders and files keep simple names: letters, digits, dot, dash, underscore and space. */
    static String safeName(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9._ -]", "_").strip();
        return cleaned.isEmpty() || cleaned.chars().allMatch(c -> c == '.') ? "hat" : cleaned;
    }

    static String baseName(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return safeName(dot > 0 ? fileName.substring(0, dot) : fileName);
    }

    private static Path uniqueFolder(Path hatsDir, String base) {
        Path folder = hatsDir.resolve(base);
        for (int i = 2; Files.exists(folder); i++) folder = hatsDir.resolve(base + "-" + i);
        return folder;
    }

    static boolean isPicture(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg");
    }
}
