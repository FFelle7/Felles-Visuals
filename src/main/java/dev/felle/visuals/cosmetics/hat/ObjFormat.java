package dev.felle.visuals.cosmetics.hat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Wavefront OBJ with its MTL materials. A texture comes from the material's {@code map_Kd}; a model without one
 * uses a PNG of the same name next to it, or the only picture in its folder. OBJ models face -z (Blender's default).
 */
final class ObjFormat {
    private record Material(int id, int color) {}

    private ObjFormat() {}

    static HatMesh read(Path file) throws IOException {
        MeshBuilder mesh = new MeshBuilder();
        List<float[]> positions = new ArrayList<>(), uvs = new ArrayList<>(), normals = new ArrayList<>();
        List<Integer> vertexColors = new ArrayList<>();
        Map<String, Material> materials = new HashMap<>();
        Material fallback = null, current = null;
        boolean anyTexture = false;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (String raw : lines) {
            String line = raw.strip();
            if (!line.startsWith("mtllib ")) continue;
            // One name with spaces, or several names separated by spaces.
            String rest = line.substring(7).strip();
            Path whole = HatFormats.sibling(file, rest);
            List<Path> libraries = whole != null ? List.of(whole)
                : Stream.of(rest.split("\\s+")).map(name -> HatFormats.sibling(file, name)).filter(java.util.Objects::nonNull).toList();
            for (Path mtl : libraries) materials.putAll(readMaterials(mtl, mesh));
        }
        for (Material m : materials.values()) anyTexture |= m.id != mesh.solid();
        if (!anyTexture) {
            HatFormats.Image picture = companionPicture(file);
            if (picture != null) fallback = new Material(mesh.texture(picture), 0xFFFFFFFF);
        }
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            String[] t = line.split("\\s+");
            switch (t[0]) {
                case "v" -> {
                    positions.add(new float[] {parse(t, 1), parse(t, 2), parse(t, 3)});
                    vertexColors.add(t.length >= 7 ? HatFormats.argb(parse(t, 4), parse(t, 5), parse(t, 6), 1f) : 0xFFFFFFFF);
                }
                case "vt" -> uvs.add(new float[] {parse(t, 1), t.length > 2 ? parse(t, 2) : 0f});
                case "vn" -> normals.add(new float[] {parse(t, 1), parse(t, 2), parse(t, 3)});
                case "usemtl" -> current = t.length > 1 ? materials.get(line.substring(6).strip()) : null;
                case "f" -> face(mesh, t, positions, uvs, normals, vertexColors, current != null ? current : fallback);
                default -> { }
            }
        }
        return mesh.build(MeshBuilder.Front.NEG_Z, 0f);
    }

    /** A polygon, fanned into triangles. Indices are 1-based; negative ones count back from the latest vertex. */
    private static void face(MeshBuilder mesh, String[] t, List<float[]> positions, List<float[]> uvs, List<float[]> normals,
                             List<Integer> vertexColors, Material material) throws IOException {
        int corners = t.length - 1;
        if (corners < 3) return;
        int[][] refs = new int[corners][];
        for (int i = 0; i < corners; i++) {
            String[] parts = t[i + 1].split("/", -1);
            refs[i] = new int[] {
                index(parts, 0, positions.size()),
                index(parts, 1, uvs.size()),
                index(parts, 2, normals.size())};
            if (refs[i][0] < 0) return;
        }
        int id = material == null ? mesh.solid() : material.id;
        int tint = material == null ? 0xFFFFFFFF : material.color;
        for (int i = 1; i + 1 < corners; i++) {
            for (int k : new int[] {0, i, i + 1}) {
                int[] r = refs[k];
                float[] uv = r[1] >= 0 ? uvs.get(r[1]) : new float[2];
                // OBJ counts v up from the bottom of the picture; textures here are read from the top.
                mesh.vertex(id, positions.get(r[0]), uv[0], 1f - uv[1], r[2] >= 0 ? normals.get(r[2]) : null,
                    multiply(tint, vertexColors.get(r[0])));
            }
        }
    }

    private static int index(String[] parts, int slot, int size) {
        if (parts.length <= slot || parts[slot].isEmpty()) return -1;
        try {
            int i = Integer.parseInt(parts[slot]);
            int resolved = i < 0 ? size + i : i - 1;
            return resolved >= 0 && resolved < size ? resolved : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static Map<String, Material> readMaterials(Path mtl, MeshBuilder mesh) throws IOException {
        Map<String, Material> out = new HashMap<>();
        String name = null;
        float[] kd = {1, 1, 1};
        float alpha = 1;
        String map = null;
        for (String raw : Files.readAllLines(mtl, StandardCharsets.UTF_8)) {
            String line = raw.strip();
            String[] t = line.split("\\s+");
            String key = t[0].toLowerCase(Locale.ROOT);
            if (key.equals("newmtl")) {
                if (name != null) out.put(name, material(mtl, mesh, kd, alpha, map));
                name = line.substring(6).strip();
                kd = new float[] {1, 1, 1};
                alpha = 1;
                map = null;
            } else if (key.equals("kd") && t.length >= 4) {
                kd = new float[] {parse(t, 1), parse(t, 2), parse(t, 3)};
            } else if (key.equals("d") && t.length >= 2) {
                alpha = parse(t, 1);
            } else if (key.equals("tr") && t.length >= 2) {
                alpha = 1f - parse(t, 1);
            } else if (key.equals("map_kd") && t.length >= 2) {
                map = mapPath(t);
            }
        }
        if (name != null) out.put(name, material(mtl, mesh, kd, alpha, map));
        return out;
    }

    private static Material material(Path mtl, MeshBuilder mesh, float[] kd, float alpha, String map) {
        HatFormats.Image image = map == null ? null : HatFormats.image(mtl, map);
        if (alpha < 0.99f) mesh.blend();
        // A textured material keeps its picture's own colours; Kd tints only plain ones (Blender writes Kd 0.8 by default).
        int color = image != null ? HatFormats.argb(1, 1, 1, alpha) : HatFormats.argb(kd[0], kd[1], kd[2], alpha);
        return new Material(image == null ? mesh.solid() : mesh.texture(image), color);
    }

    /** The files an OBJ needs beside it: its MTL libraries, their pictures and a same-named picture. */
    static List<Path> dependencies(Path obj) throws IOException {
        List<Path> out = new ArrayList<>();
        for (String raw : Files.readAllLines(obj, StandardCharsets.UTF_8)) {
            String line = raw.strip();
            if (!line.startsWith("mtllib ")) continue;
            String rest = line.substring(7).strip();
            Path whole = HatFormats.sibling(obj, rest);
            List<Path> libraries = whole != null ? List.of(whole)
                : Stream.of(rest.split("\\s+")).map(name -> HatFormats.sibling(obj, name)).filter(java.util.Objects::nonNull).toList();
            for (Path mtl : libraries) {
                out.add(mtl);
                for (String mtlLine : Files.readAllLines(mtl, StandardCharsets.UTF_8)) {
                    String[] t = mtlLine.strip().split("\\s+");
                    if (!t[0].toLowerCase(Locale.ROOT).startsWith("map_") || t.length < 2) continue;
                    Path picture = HatFormats.sibling(mtl, mapPath(t));
                    if (picture != null) out.add(picture);
                }
            }
        }
        String base = obj.getFileName().toString().replaceFirst("(?i)\\.obj$", "");
        for (String ext : new String[] {".png", ".jpg", ".jpeg"}) {
            Path picture = HatFormats.sibling(obj, base + ext);
            if (picture != null) out.add(picture);
        }
        return out;
    }

    /** The file name of a {@code map_Kd} line, skipping options such as {@code -s 1 1 1} or {@code -bm 0.5}. */
    private static String mapPath(String[] t) {
        int i = 1;
        while (i < t.length && t[i].startsWith("-")) {
            String option = t[i].toLowerCase(Locale.ROOT);
            int values = switch (option) {
                case "-o", "-s", "-t" -> 3;
                case "-mm" -> 2;
                case "-blendu", "-blendv", "-bm", "-boost", "-cc", "-clamp", "-imfchan", "-texres", "-type" -> 1;
                default -> 0;
            };
            i++;
            // Optional trailing values: consume only those that look numeric.
            for (int k = 0; k < values && i < t.length && (t[i].matches("-?[0-9.]+") || values == 1); k++) i++;
        }
        if (i >= t.length) return null;
        return String.join(" ", java.util.Arrays.copyOfRange(t, i, t.length));
    }

    /** A picture to use when the materials name none: "hat.png" beside "hat.obj", or the folder's only picture. */
    private static HatFormats.Image companionPicture(Path obj) throws IOException {
        String base = obj.getFileName().toString().replaceFirst("(?i)\\.obj$", "");
        for (String ext : new String[] {".png", ".jpg", ".jpeg"}) {
            HatFormats.Image image = HatFormats.image(obj, base + ext);
            if (image != null) return image;
        }
        Path folder = obj.toAbsolutePath().getParent();
        if (folder == null) return null;
        List<Path> pictures;
        try (Stream<Path> files = Files.list(folder)) {
            pictures = files.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g)$")).toList();
        }
        return pictures.size() == 1 ? HatFormats.image(obj, pictures.getFirst().getFileName().toString()) : null;
    }

    private static int multiply(int a, int b) {
        int r = ((a >>> 16 & 255) * (b >>> 16 & 255)) / 255, g = ((a >>> 8 & 255) * (b >>> 8 & 255)) / 255;
        int bl = ((a & 255) * (b & 255)) / 255, al = ((a >>> 24) * (b >>> 24)) / 255;
        return al << 24 | r << 16 | g << 8 | bl;
    }

    private static float parse(String[] t, int i) {
        try {
            return i < t.length ? Float.parseFloat(t[i]) : 0f;
        } catch (NumberFormatException e) {
            return 0f;
        }
    }
}
