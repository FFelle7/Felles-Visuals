package dev.felle.visuals.cosmetics.hat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Blockbench projects (.bbmodel): cubes and free meshes, nested group rotations, and the textures the project
 * embeds. Units are pixels (16 to a block) with y up; Blockbench models face north (-z).
 */
final class BlockbenchFormat {
    private static final String[] FACES = {"north", "east", "south", "west", "up", "down"};

    private record Texture(int material, float uvWidth, float uvHeight) {}

    private BlockbenchFormat() {}

    static HatMesh read(Path file) throws IOException {
        JsonObject root;
        try {
            root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Not a Blockbench project");
        }
        MeshBuilder mesh = new MeshBuilder();
        JsonObject resolution = object(root, "resolution");
        float resW = number(resolution, "width", 16), resH = number(resolution, "height", 16);
        List<Texture> textures = new ArrayList<>();
        for (JsonElement element : array(root, "textures")) {
            JsonObject texture = element.getAsJsonObject();
            HatFormats.Image image = HatFormats.image(file, string(texture, "source"));
            if (image == null) image = HatFormats.image(file, string(texture, "relative_path"));
            if (image == null) image = HatFormats.image(file, string(texture, "path"));
            int material = image == null ? mesh.solid() : mesh.texture(image);
            textures.add(new Texture(material, number(texture, "uv_width", resW), number(texture, "uv_height", resH)));
        }
        Map<String, Affine> placement = new HashMap<>();
        Set<String> hidden = new HashSet<>();
        Map<String, JsonObject> groups = new HashMap<>();
        for (JsonElement group : array(root, "groups")) {
            if (group.isJsonObject() && group.getAsJsonObject().has("uuid")) groups.put(string(group.getAsJsonObject(), "uuid"), group.getAsJsonObject());
        }
        for (JsonElement node : array(root, "outliner")) walk(node, Affine.IDENTITY, true, groups, placement, hidden);

        for (JsonElement element : array(root, "elements")) {
            JsonObject e = element.getAsJsonObject();
            String uuid = string(e, "uuid");
            if (hidden.contains(uuid) || e.has("visibility") && !e.get("visibility").getAsBoolean()) continue;
            if (e.has("export") && !e.get("export").getAsBoolean()) continue;
            Affine parent = placement.getOrDefault(uuid, Affine.IDENTITY);
            if ("mesh".equals(string(e, "type"))) freeMesh(mesh, e, parent, textures);
            else if (!e.has("type") || "cube".equals(string(e, "type"))) cube(mesh, e, parent, textures);
        }
        return mesh.build(MeshBuilder.Front.NEG_Z, 1f / 16f);
    }

    /** Groups rotate everything inside them around their own origin; positions in the file are absolute. */
    private static void walk(JsonElement node, Affine parent, boolean visible, Map<String, JsonObject> groups,
                             Map<String, Affine> placement, Set<String> hidden) {
        if (node.isJsonPrimitive()) {
            placement.put(node.getAsString(), parent);
            if (!visible) hidden.add(node.getAsString());
            return;
        }
        if (!node.isJsonObject()) return;
        JsonObject group = node.getAsJsonObject();
        JsonObject data = groups.getOrDefault(string(group, "uuid"), group);
        float[] origin = vector(data, "origin", 0);
        float[] rotation = vector(data, "rotation", 0);
        Affine local = Affine.translation(origin[0], origin[1], origin[2])
            .times(Affine.eulerZYX(rotation[0], rotation[1], rotation[2]))
            .times(Affine.translation(-origin[0], -origin[1], -origin[2]));
        boolean shown = visible && !(data.has("visibility") && !data.get("visibility").getAsBoolean());
        for (JsonElement child : array(group, "children")) walk(child, parent.times(local), shown, groups, placement, hidden);
    }

    private static void cube(MeshBuilder mesh, JsonObject e, Affine parent, List<Texture> textures) throws IOException {
        float inflate = number(e, "inflate", 0);
        float[] from = vector(e, "from", 0), to = vector(e, "to", 0), origin = vector(e, "origin", 0), rotation = vector(e, "rotation", 0);
        float x1 = Math.min(from[0], to[0]) - inflate, y1 = Math.min(from[1], to[1]) - inflate, z1 = Math.min(from[2], to[2]) - inflate;
        float x2 = Math.max(from[0], to[0]) + inflate, y2 = Math.max(from[1], to[1]) + inflate, z2 = Math.max(from[2], to[2]) + inflate;
        Affine m = parent.times(Affine.translation(origin[0], origin[1], origin[2]))
            .times(Affine.eulerZYX(rotation[0], rotation[1], rotation[2]))
            .times(Affine.translation(-origin[0], -origin[1], -origin[2]));
        JsonObject faces = object(e, "faces");
        float[] size = {Math.abs(to[0] - from[0]), Math.abs(to[1] - from[1]), Math.abs(to[2] - from[2])};
        float[] uvOffset = e.has("uv_offset") ? new float[] {array(e, "uv_offset").get(0).getAsFloat(), array(e, "uv_offset").get(1).getAsFloat()} : null;
        for (String name : FACES) {
            JsonObject face = object(faces, name);
            if (face.size() == 0 && uvOffset == null) continue;
            if (face.has("texture") && face.get("texture").isJsonNull()) continue;
            int textureIndex = face.has("texture") ? face.get("texture").getAsInt() : 0;
            Texture texture = textureIndex >= 0 && textureIndex < textures.size() ? textures.get(textureIndex) : null;
            float[] uv = face.has("uv") ? floats(array(face, "uv"), 4) : uvOffset != null ? boxUv(name, uvOffset, size) : null;
            if (uv == null) continue;
            float[][] corners = corners(name, x1, y1, z1, x2, y2, z2);
            int material = texture == null ? mesh.solid() : texture.material;
            float uw = texture == null ? 16 : texture.uvWidth, vh = texture == null ? 16 : texture.uvHeight;
            float[][] uvCorners = {{uv[0], uv[1]}, {uv[2], uv[1]}, {uv[2], uv[3]}, {uv[0], uv[3]}};
            int turns = Math.floorMod(Math.round(number(face, "rotation", 0) / 90f), 4);
            float[][] points = new float[4][];
            float[][] uvs = new float[4][];
            for (int i = 0; i < 4; i++) {
                points[i] = m.point(corners[i][0], corners[i][1], corners[i][2]);
                float[] c = uvCorners[Math.floorMod(i - turns, 4)];
                uvs[i] = new float[] {c[0] / uw, c[1] / vh};
            }
            float[] normal = m.normal(FACE_NORMALS[indexOf(name)][0], FACE_NORMALS[indexOf(name)][1], FACE_NORMALS[indexOf(name)][2]);
            for (int[] tri : new int[][] {{0, 1, 2}, {0, 2, 3}}) {
                for (int k : tri) mesh.vertex(material, points[k], uvs[k][0], uvs[k][1], normal, 0xFFFFFFFF);
            }
        }
    }

    private static final float[][] FACE_NORMALS = {{0, 0, -1}, {1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};

    private static int indexOf(String face) {
        for (int i = 0; i < FACES.length; i++) if (FACES[i].equals(face)) return i;
        return 0;
    }

    /** The face's corners as seen from outside: top-left, top-right, bottom-right, bottom-left (Minecraft's layout). */
    static float[][] corners(String face, float x1, float y1, float z1, float x2, float y2, float z2) {
        return switch (face) {
            case "north" -> new float[][] {{x2, y2, z1}, {x1, y2, z1}, {x1, y1, z1}, {x2, y1, z1}};
            case "south" -> new float[][] {{x1, y2, z2}, {x2, y2, z2}, {x2, y1, z2}, {x1, y1, z2}};
            case "east" -> new float[][] {{x2, y2, z2}, {x2, y2, z1}, {x2, y1, z1}, {x2, y1, z2}};
            case "west" -> new float[][] {{x1, y2, z1}, {x1, y2, z2}, {x1, y1, z2}, {x1, y1, z1}};
            case "up" -> new float[][] {{x1, y2, z1}, {x2, y2, z1}, {x2, y2, z2}, {x1, y2, z2}};
            default -> new float[][] {{x1, y1, z2}, {x2, y1, z2}, {x2, y1, z1}, {x1, y1, z1}};
        };
    }

    /** Minecraft's box UV unwrap for a cube of {@code size} pixels at {@code offset}, as [u1, v1, u2, v2]. */
    static float[] boxUv(String face, float[] offset, float[] size) {
        float u = offset[0], v = offset[1];
        float w = (float) Math.floor(size[0]), h = (float) Math.floor(size[1]), d = (float) Math.floor(size[2]);
        return switch (face) {
            case "east" -> new float[] {u, v + d, u + d, v + d + h};
            case "north" -> new float[] {u + d, v + d, u + d + w, v + d + h};
            case "west" -> new float[] {u + d + w, v + d, u + 2 * d + w, v + d + h};
            case "south" -> new float[] {u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h};
            case "up" -> new float[] {u + d, v, u + d + w, v + d};
            default -> new float[] {u + d + w, v + d, u + d + 2 * w, v};
        };
    }

    /** Free meshes: vertices relative to the element's origin, polygon faces with per-corner uvs. */
    private static void freeMesh(MeshBuilder mesh, JsonObject e, Affine parent, List<Texture> textures) throws IOException {
        float[] origin = vector(e, "origin", 0), rotation = vector(e, "rotation", 0);
        Affine m = parent.times(Affine.translation(origin[0], origin[1], origin[2])).times(Affine.eulerZYX(rotation[0], rotation[1], rotation[2]));
        JsonObject vertices = object(e, "vertices");
        for (var entry : object(e, "faces").entrySet()) {
            JsonObject face = entry.getValue().getAsJsonObject();
            if (face.has("texture") && face.get("texture").isJsonNull()) continue;
            int textureIndex = face.has("texture") ? face.get("texture").getAsInt() : 0;
            Texture texture = textureIndex >= 0 && textureIndex < textures.size() ? textures.get(textureIndex) : null;
            int material = texture == null ? mesh.solid() : texture.material;
            float uw = texture == null ? 16 : texture.uvWidth, vh = texture == null ? 16 : texture.uvHeight;
            JsonObject uv = object(face, "uv");
            List<String> keys = new ArrayList<>();
            for (JsonElement key : array(face, "vertices")) if (vertices.has(key.getAsString())) keys.add(key.getAsString());
            if (keys.size() < 3) continue;
            List<float[]> points = new ArrayList<>();
            for (String key : keys) points.add(floats(vertices.getAsJsonArray(key), 3));
            List<Integer> order = keys.size() > 3 ? aroundCentre(points) : List.of(0, 1, 2);
            for (int i = 1; i + 1 < order.size(); i++) {
                for (int k : new int[] {order.get(0), order.get(i), order.get(i + 1)}) {
                    float[] p = points.get(k);
                    float[] t = uv.has(keys.get(k)) ? floats(uv.getAsJsonArray(keys.get(k)), 2) : new float[2];
                    mesh.vertex(material, m.point(p[0], p[1], p[2]), t[0] / uw, t[1] / vh, null, 0xFFFFFFFF);
                }
            }
        }
    }

    /** Blockbench stores a quad's corners unordered: sort them by angle around their centre, in the face's plane. */
    private static List<Integer> aroundCentre(List<float[]> points) {
        float[] centre = new float[3];
        for (float[] p : points) for (int i = 0; i < 3; i++) centre[i] += p[i] / points.size();
        // Newell's method gives a stable normal for any polygon.
        float[] n = new float[3];
        for (int i = 0; i < points.size(); i++) {
            float[] a = points.get(i), b = points.get((i + 1) % points.size());
            n[0] += (a[1] - b[1]) * (a[2] + b[2]);
            n[1] += (a[2] - b[2]) * (a[0] + b[0]);
            n[2] += (a[0] - b[0]) * (a[1] + b[1]);
        }
        float[] axisA = sub(points.get(0), centre);
        float[] axisB = cross(n, axisA);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) order.add(i);
        order.sort(Comparator.comparingDouble(i -> {
            float[] d = sub(points.get(i), centre);
            return Math.atan2(dot(d, axisB), dot(d, axisA));
        }));
        return order;
    }

    private static float[] sub(float[] a, float[] b) { return new float[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static float dot(float[] a, float[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    private static float[] cross(float[] a, float[] b) {
        return new float[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    // ------------------------------------------------------------------ lenient JSON access

    private static JsonObject object(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject();
    }

    private static JsonArray array(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static String string(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static float number(JsonObject o, String key, float fallback) {
        try {
            return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsFloat() : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static float[] vector(JsonObject o, String key, float fallback) {
        JsonArray a = array(o, key);
        return a.size() >= 3 ? floats(a, 3) : new float[] {fallback, fallback, fallback};
    }

    private static float[] floats(JsonArray a, int count) {
        float[] out = new float[count];
        for (int i = 0; i < count && i < a.size(); i++) out[i] = a.get(i).isJsonPrimitive() ? a.get(i).getAsFloat() : 0f;
        return out;
    }
}
