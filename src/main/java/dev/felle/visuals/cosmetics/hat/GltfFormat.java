package dev.felle.visuals.cosmetics.hat;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * glTF 2.0, as .gltf (JSON with .bin files or data URIs) or .glb (one binary file): the default scene's node
 * tree, triangle primitives, base colour textures and factors and vertex colours. glTF models face +z.
 */
final class GltfFormat {
    private static final int GLB_MAGIC = 0x46546C67, CHUNK_JSON = 0x4E4F534A, CHUNK_BIN = 0x004E4942;
    private static final int MAX_ELEMENTS = 16_000_000;

    private record Material(int id, float[] factor, int texCoord) {}

    private final Path file;
    private final JsonObject gltf;
    private final List<ByteBuffer> buffers = new ArrayList<>();
    private final MeshBuilder mesh = new MeshBuilder();
    private final Map<Integer, Material> materials = new HashMap<>();
    private final Map<Integer, Integer> imageMaterials = new HashMap<>();

    private GltfFormat(Path file, JsonObject gltf, ByteBuffer glbBinary) throws IOException {
        this.file = file;
        this.gltf = gltf;
        JsonArray list = array(gltf, "buffers");
        for (int i = 0; i < list.size(); i++) {
            JsonObject buffer = list.get(i).getAsJsonObject();
            String uri = string(buffer, "uri");
            if (uri == null && i == 0 && glbBinary != null) { buffers.add(glbBinary); continue; }
            byte[] bytes = HatFormats.dataUri(uri);
            if (bytes == null) {
                Path external = HatFormats.sibling(file, uri);
                if (external == null) throw new IOException("Missing buffer file " + uri);
                if (Files.size(external) > HatFormats.MAX_FILE_BYTES) throw new IOException("Buffer file is larger than 64 MB");
                bytes = Files.readAllBytes(external);
            }
            buffers.add(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN));
        }
    }

    static HatMesh read(Path file) throws IOException {
        Container container = open(Files.readAllBytes(file));
        for (JsonElement required : array(container.json, "extensionsRequired")) {
            String name = required.getAsString();
            if (name.equals("KHR_draco_mesh_compression") || name.startsWith("EXT_meshopt"))
                throw new IOException("Compressed glTF isn't supported: export again without Draco or meshopt compression");
        }
        GltfFormat reader = new GltfFormat(file, container.json, container.binary);
        reader.scene();
        return reader.mesh.build(MeshBuilder.Front.POS_Z, 0f);
    }

    /** The files a .gltf or .glb names (buffers and images), as written in it; data URIs are left out. */
    static List<String> references(Path file) throws IOException {
        JsonObject json = open(Files.readAllBytes(file)).json;
        List<String> out = new ArrayList<>();
        for (String list : new String[] {"buffers", "images"}) {
            for (JsonElement element : array(json, list)) {
                String uri = string(element.getAsJsonObject(), "uri");
                if (uri != null && !uri.startsWith("data:")) out.add(uri);
            }
        }
        return out;
    }

    private record Container(JsonObject json, ByteBuffer binary) {}

    /** Splits a .glb into its JSON and binary chunks; a .gltf is all JSON. */
    private static Container open(byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        JsonObject json;
        ByteBuffer binary = null;
        try {
            if (bytes.length >= 12 && data.getInt(0) == GLB_MAGIC) {
                if (data.getInt(4) != 2) throw new IOException("Only glTF 2.0 is supported");
                int at = 12;
                String text = null;
                while (at + 8 <= bytes.length) {
                    int length = data.getInt(at), type = data.getInt(at + 4);
                    if (length < 0 || at + 8L + length > bytes.length) throw new IOException("Broken GLB file");
                    if (type == CHUNK_JSON && text == null) text = new String(bytes, at + 8, length, StandardCharsets.UTF_8);
                    else if (type == CHUNK_BIN && binary == null) binary = ByteBuffer.wrap(bytes, at + 8, length).slice().order(ByteOrder.LITTLE_ENDIAN);
                    at += 8 + ((length + 3) & ~3);
                }
                if (text == null) throw new IOException("Broken GLB file");
                json = JsonParser.parseString(text).getAsJsonObject();
            } else {
                json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } catch (IllegalStateException | com.google.gson.JsonParseException e) {
            throw new IOException("Not a glTF file");
        }
        return new Container(json, binary);
    }

    /** The default scene's node trees; files without scenes draw every node that is nobody's child. */
    private void scene() throws IOException {
        JsonArray nodes = array(gltf, "nodes"), scenes = array(gltf, "scenes");
        List<Integer> roots = new ArrayList<>();
        if (scenes.size() > 0) {
            int scene = gltf.has("scene") ? gltf.get("scene").getAsInt() : 0;
            if (scene < 0 || scene >= scenes.size()) scene = 0;
            for (JsonElement root : array(scenes.get(scene).getAsJsonObject(), "nodes")) roots.add(root.getAsInt());
        } else {
            Set<Integer> children = new HashSet<>();
            for (JsonElement node : nodes) for (JsonElement child : array(node.getAsJsonObject(), "children")) children.add(child.getAsInt());
            for (int i = 0; i < nodes.size(); i++) if (!children.contains(i)) roots.add(i);
        }
        Set<Integer> visited = new HashSet<>();
        for (int root : roots) node(root, Affine.IDENTITY, visited);
        // A file with meshes but no nodes still has something to show.
        if (nodes.size() == 0) for (int i = 0; i < array(gltf, "meshes").size(); i++) mesh(i, Affine.IDENTITY);
    }

    private void node(int index, Affine parent, Set<Integer> visited) throws IOException {
        JsonArray nodes = array(gltf, "nodes");
        if (index < 0 || index >= nodes.size() || !visited.add(index)) return;
        JsonObject node = nodes.get(index).getAsJsonObject();
        Affine world = parent.times(local(node));
        if (node.has("mesh")) mesh(node.get("mesh").getAsInt(), world);
        for (JsonElement child : array(node, "children")) node(child.getAsInt(), world, visited);
    }

    private static Affine local(JsonObject node) {
        JsonArray matrix = array(node, "matrix");
        if (matrix.size() == 16) {
            double[] c = new double[16];
            for (int i = 0; i < 16; i++) c[i] = matrix.get(i).getAsDouble();
            return Affine.columnMajor(c);
        }
        double[] t = doubles(array(node, "translation"), new double[] {0, 0, 0});
        double[] r = doubles(array(node, "rotation"), new double[] {0, 0, 0, 1});
        double[] s = doubles(array(node, "scale"), new double[] {1, 1, 1});
        return Affine.translation(t[0], t[1], t[2]).times(Affine.quaternion(r[0], r[1], r[2], r[3])).times(Affine.scale(s[0], s[1], s[2]));
    }

    private void mesh(int index, Affine transform) throws IOException {
        JsonArray meshes = array(gltf, "meshes");
        if (index < 0 || index >= meshes.size()) return;
        for (JsonElement element : array(meshes.get(index).getAsJsonObject(), "primitives")) {
            JsonObject primitive = element.getAsJsonObject();
            int mode = primitive.has("mode") ? primitive.get("mode").getAsInt() : 4;
            if (mode < 4 || mode > 6) continue; // points and lines have no surface
            JsonObject attributes = object(primitive, "attributes");
            if (!attributes.has("POSITION")) continue;
            Material material = material(primitive.has("material") ? primitive.get("material").getAsInt() : -1);
            float[] positions = floats(attributes.get("POSITION").getAsInt(), 3);
            int count = positions.length / 3;
            float[] normals = attributes.has("NORMAL") ? floats(attributes.get("NORMAL").getAsInt(), 3) : null;
            String uvName = "TEXCOORD_" + material.texCoord;
            float[] uvs = attributes.has(uvName) ? floats(attributes.get(uvName).getAsInt(), 2) : null;
            float[] colors = attributes.has("COLOR_0") ? floats(attributes.get("COLOR_0").getAsInt(), 4) : null;
            int[] indices = primitive.has("indices") ? indices(primitive.get("indices").getAsInt()) : sequence(count);
            for (int[] tri : triangles(indices, mode)) {
                for (int v : tri) {
                    if (v < 0 || v >= count) throw new IOException("Broken index in mesh " + index);
                    float[] p = transform.point(positions[v * 3], positions[v * 3 + 1], positions[v * 3 + 2]);
                    float[] n = normals == null || normals.length < (v + 1) * 3 ? null : transform.normal(normals[v * 3], normals[v * 3 + 1], normals[v * 3 + 2]);
                    float u = uvs == null || uvs.length < (v + 1) * 2 ? 0f : uvs[v * 2], w = uvs == null || uvs.length < (v + 1) * 2 ? 0f : uvs[v * 2 + 1];
                    float[] f = material.factor;
                    float cr = f[0], cg = f[1], cb = f[2], ca = f[3];
                    if (colors != null && colors.length >= (v + 1) * 4) { cr *= colors[v * 4]; cg *= colors[v * 4 + 1]; cb *= colors[v * 4 + 2]; ca *= colors[v * 4 + 3]; }
                    mesh.vertex(material.id, p, u, w, n, HatFormats.argb(cr, cg, cb, ca));
                }
            }
        }
    }

    private static List<int[]> triangles(int[] indices, int mode) {
        List<int[]> out = new ArrayList<>();
        if (mode == 4) for (int i = 0; i + 2 < indices.length; i += 3) out.add(new int[] {indices[i], indices[i + 1], indices[i + 2]});
        else if (mode == 5) for (int i = 0; i + 2 < indices.length; i++) out.add(i % 2 == 0 ? new int[] {indices[i], indices[i + 1], indices[i + 2]} : new int[] {indices[i + 1], indices[i], indices[i + 2]});
        else for (int i = 1; i + 1 < indices.length; i++) out.add(new int[] {indices[0], indices[i], indices[i + 1]});
        return out;
    }

    private static int[] sequence(int count) {
        int[] out = new int[count];
        for (int i = 0; i < count; i++) out[i] = i;
        return out;
    }

    // ------------------------------------------------------------------ materials and images

    private Material material(int index) {
        return materials.computeIfAbsent(index, i -> {
            JsonArray list = array(gltf, "materials");
            if (i < 0 || i >= list.size()) return new Material(mesh.solid(), new float[] {1, 1, 1, 1}, 0);
            JsonObject material = list.get(i).getAsJsonObject();
            if ("BLEND".equals(string(material, "alphaMode"))) mesh.blend();
            JsonObject pbr = object(material, "pbrMetallicRoughness");
            float[] factor = floats4(array(pbr, "baseColorFactor"));
            JsonObject texture = object(pbr, "baseColorTexture");
            JsonObject glossy = object(object(material, "extensions"), "KHR_materials_pbrSpecularGlossiness");
            if (texture.size() == 0 && glossy.size() > 0) {
                texture = object(glossy, "diffuseTexture");
                factor = floats4(array(glossy, "diffuseFactor"));
            }
            int texCoord = texture.has("texCoord") ? texture.get("texCoord").getAsInt() : 0;
            int id = texture.has("index") ? textureMaterial(texture.get("index").getAsInt()) : mesh.solid();
            return new Material(id, factor, texCoord);
        });
    }

    private int textureMaterial(int textureIndex) {
        JsonArray textures = array(gltf, "textures");
        if (textureIndex < 0 || textureIndex >= textures.size()) return mesh.solid();
        JsonObject texture = textures.get(textureIndex).getAsJsonObject();
        if (!texture.has("source")) return mesh.solid(); // WebP or Basis only: not readable here
        int source = texture.get("source").getAsInt();
        return imageMaterials.computeIfAbsent(source, s -> {
            HatFormats.Image image = image(s);
            return image == null ? mesh.solid() : mesh.texture(image);
        });
    }

    private HatFormats.Image image(int index) {
        JsonArray images = array(gltf, "images");
        if (index < 0 || index >= images.size()) return null;
        JsonObject image = images.get(index).getAsJsonObject();
        if (image.has("uri")) return HatFormats.image(file, string(image, "uri"));
        if (!image.has("bufferView")) return null;
        try {
            ByteBuffer view = view(image.get("bufferView").getAsInt());
            byte[] bytes = new byte[view.remaining()];
            view.get(bytes);
            return HatFormats.decode(bytes);
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ accessors

    private ByteBuffer view(int index) throws IOException {
        JsonArray views = array(gltf, "bufferViews");
        if (index < 0 || index >= views.size()) throw new IOException("Broken buffer view");
        JsonObject view = views.get(index).getAsJsonObject();
        int buffer = view.get("buffer").getAsInt();
        if (buffer < 0 || buffer >= buffers.size()) throw new IOException("Broken buffer view");
        ByteBuffer data = buffers.get(buffer);
        long offset = longValue(view, "byteOffset"), length = longValue(view, "byteLength");
        if (offset < 0 || length < 0 || offset + length > data.limit()) throw new IOException("Buffer view runs past its buffer");
        return data.duplicate().position((int) offset).limit((int) (offset + length)).slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    /** An accessor as floats, {@code width} per element (missing components read as 0, a missing alpha as 1). */
    private float[] floats(int index, int width) throws IOException {
        JsonObject accessor = accessor(index);
        int count = accessor.get("count").getAsInt(), components = components(string(accessor, "type"));
        int type = accessor.get("componentType").getAsInt();
        boolean normalized = accessor.has("normalized") && accessor.get("normalized").getAsBoolean();
        if ((long) count * width > MAX_ELEMENTS) throw new IOException("Model is too detailed");
        float[] out = new float[count * width];
        if (width == 4) for (int i = 0; i < count; i++) out[i * 4 + 3] = 1f;
        if (!accessor.has("bufferView")) return out;
        ByteBuffer view = view(accessor.get("bufferView").getAsInt());
        int size = componentSize(type), stride = stride(accessor, components * size);
        long start = longValue(accessor, "byteOffset");
        if (count > 0 && start + (long) stride * (count - 1) + (long) components * size > view.limit()) throw new IOException("Accessor runs past its buffer");
        for (int i = 0; i < count; i++) {
            for (int c = 0; c < Math.min(components, width); c++) {
                int at = (int) (start + (long) stride * i + (long) c * size);
                out[i * width + c] = component(view, at, type, normalized);
            }
        }
        return out;
    }

    private int[] indices(int index) throws IOException {
        JsonObject accessor = accessor(index);
        int count = accessor.get("count").getAsInt(), type = accessor.get("componentType").getAsInt();
        if (count > MAX_ELEMENTS) throw new IOException("Model is too detailed");
        int[] out = new int[count];
        if (!accessor.has("bufferView")) return out;
        ByteBuffer view = view(accessor.get("bufferView").getAsInt());
        int size = componentSize(type), stride = stride(accessor, size);
        long start = longValue(accessor, "byteOffset");
        if (count > 0 && start + (long) stride * (count - 1) + size > view.limit()) throw new IOException("Accessor runs past its buffer");
        for (int i = 0; i < count; i++) {
            int at = (int) (start + (long) stride * i);
            out[i] = switch (type) {
                case 5121 -> view.get(at) & 0xFF;
                case 5123 -> view.getShort(at) & 0xFFFF;
                default -> view.getInt(at);
            };
        }
        return out;
    }

    private JsonObject accessor(int index) throws IOException {
        JsonArray accessors = array(gltf, "accessors");
        if (index < 0 || index >= accessors.size()) throw new IOException("Broken accessor");
        return accessors.get(index).getAsJsonObject();
    }

    private int stride(JsonObject accessor, int tight) {
        JsonArray views = array(gltf, "bufferViews");
        int view = accessor.get("bufferView").getAsInt();
        JsonObject bufferView = views.get(view).getAsJsonObject();
        int stride = bufferView.has("byteStride") ? bufferView.get("byteStride").getAsInt() : 0;
        return stride >= tight ? stride : tight;
    }

    private static float component(ByteBuffer view, int at, int type, boolean normalized) {
        return switch (type) {
            case 5120 -> normalized ? Math.max(view.get(at) / 127f, -1f) : view.get(at);
            case 5121 -> normalized ? (view.get(at) & 0xFF) / 255f : view.get(at) & 0xFF;
            case 5122 -> normalized ? Math.max(view.getShort(at) / 32767f, -1f) : view.getShort(at);
            case 5123 -> normalized ? (view.getShort(at) & 0xFFFF) / 65535f : view.getShort(at) & 0xFFFF;
            case 5125 -> view.getInt(at) & 0xFFFFFFFFL;
            default -> view.getFloat(at);
        };
    }

    private static int componentSize(int type) {
        return switch (type) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            default -> 4;
        };
    }

    private static int components(String type) {
        return switch (type == null ? "" : type) {
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4", "MAT2" -> 4;
            case "MAT3" -> 9;
            case "MAT4" -> 16;
            default -> 1;
        };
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

    private static long longValue(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsLong() : 0L;
    }

    private static double[] doubles(JsonArray a, double[] fallback) {
        if (a.size() != fallback.length) return fallback;
        double[] out = new double[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsDouble();
        return out;
    }

    private static float[] floats4(JsonArray a) {
        float[] out = {1, 1, 1, 1};
        for (int i = 0; i < 4 && i < a.size(); i++) out[i] = a.get(i).getAsFloat();
        return out;
    }
}
