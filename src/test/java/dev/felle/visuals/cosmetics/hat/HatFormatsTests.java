package dev.felle.visuals.cosmetics.hat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import javax.imageio.ImageIO;

/** Reads small hand-made Blockbench, OBJ, glTF and GLB files; runnable without Minecraft. */
public final class HatFormatsTests {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("hat-formats");
        blockbenchCube(dir);
        blockbenchGroupRotation(dir);
        blockbenchFreeMesh(dir);
        objWithMaterial(dir);
        objWithCompanionPicture(dir);
        gltfAndGlbAgree(dir);
        refusals(dir);
        atlasPadding();
        System.out.println("Hat formats: " + checks + " checks passed");
    }

    // ------------------------------------------------------------------ Blockbench

    private static void blockbenchCube(Path dir) throws IOException {
        String json = """
            {"meta":{"format_version":"4.10"},"resolution":{"width":16,"height":16},
             "elements":[{"type":"cube","uuid":"a","from":[0,0,0],"to":[8,4,8],"origin":[0,0,0],"rotation":[0,0,0],
               "faces":{"north":{"uv":[0,0,8,4],"texture":0},"south":{"uv":[0,0,8,4],"texture":0},
                        "east":{"uv":[0,0,8,4],"texture":0},"west":{"uv":[0,0,8,4],"texture":0},
                        "up":{"uv":[0,0,8,8],"texture":0},"down":{"uv":[0,0,8,8],"texture":null}}}],
             "outliner":["a"],
             "textures":[{"name":"t","source":"%s"}]}
            """.formatted(dataUri(png(16, 16, 0xFF3366CC)));
        HatMesh mesh = HatFormats.read(write(dir.resolve("cube.bbmodel"), json));
        check(mesh.triangleCount() == 10, "Five textured faces make ten triangles; a texture-less face is skipped");
        // Made at Minecraft scale (8 pixels wide = half a block), so it keeps its size.
        check(near(width(mesh), 0.5f), "Blockbench pixels become sixteenths of a block");
        check(near(mesh.height(), 0.25f), "Height is 4 pixels");
        check(near(maxY(mesh), 0f) && near(minY(mesh), -0.25f), "Base sits at the origin and the hat rises toward -y");
        int front = 0;
        for (int v = 0; v < mesh.vertexCount(); v++) if (near(mesh.nz(v), -1f)) { front++; check(near(mesh.z(v), -0.25f), "North face is the front (-z)"); }
        check(front == 6, "One front face");
        check(mesh.atlasPixel(1, 1) == 0xFF3366CC, "Embedded texture lands in the atlas");
        check(!mesh.translucent(), "Opaque texture draws as cut-out");
    }

    private static void blockbenchGroupRotation(Path dir) throws IOException {
        String json = """
            {"resolution":{"width":16,"height":16},
             "elements":[{"uuid":"c","from":[-2,0,-2],"to":[2,4,2],"origin":[0,0,0],
               "faces":{"north":{"uv":[0,0,4,4],"texture":0}}}],
             "outliner":[{"uuid":"g","origin":[0,0,0],"rotation":[0,90,0],"children":["c"]}],
             "textures":[{"source":"%s"}]}
            """.formatted(dataUri(png(4, 4, 0xFFFFFFFF)));
        HatMesh mesh = HatFormats.read(write(dir.resolve("group.bbmodel"), json));
        // +90 deg about y turns north (-z) to west (-x); hat space mirrors x with its half turn, so +x.
        for (int v = 0; v < mesh.vertexCount(); v++) check(near(mesh.nx(v), 1f), "Group rotation turns the face");
    }

    private static void blockbenchFreeMesh(Path dir) throws IOException {
        // A quad whose corners are stored out of order, as Blockbench does.
        String json = """
            {"resolution":{"width":16,"height":16},
             "elements":[{"type":"mesh","uuid":"m","origin":[0,0,0],"rotation":[0,0,0],
               "vertices":{"a":[0,0,0],"b":[8,0,8],"c":[8,0,0],"d":[0,0,8]},
               "faces":{"f":{"vertices":["a","b","c","d"],"uv":{"a":[0,0],"b":[16,16],"c":[16,0],"d":[0,16]},"texture":0}}}],
             "textures":[{"source":"%s"}]}
            """.formatted(dataUri(png(4, 4, 0xFFFFFFFF)));
        HatMesh mesh = HatFormats.read(write(dir.resolve("free.bbmodel"), json));
        check(mesh.triangleCount() == 2, "Quad fans into two triangles");
        float area = 0;
        for (int t = 0; t < mesh.vertexCount(); t += 3) area += triangleArea(mesh, t);
        check(near(area, width(mesh) * width(mesh)), "Sorted corners cover the quad exactly once");
    }

    // ------------------------------------------------------------------ OBJ

    private static void objWithMaterial(Path dir) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("obj"));
        Files.write(folder.resolve("straw.png"), png(8, 8, 0xFFDDBB55));
        write(folder.resolve("hat.mtl"), "newmtl straw\nKd 0.8 0.8 0.8\nmap_Kd -s 1 1 1 straw.png\n");
        Path obj = write(folder.resolve("hat.obj"), """
            mtllib hat.mtl
            v -1 0 -1
            v 1 0 -1
            v 1 0 1
            v -1 0 1
            v 0 2 0
            vt 0 0
            vt 1 0
            vt 1 1
            vt 0 1
            usemtl straw
            f 1/1 2/2 3/3 4/4
            f -5/1 -4/2 -1/3
            """);
        HatMesh mesh = HatFormats.read(obj);
        check(mesh.triangleCount() == 3, "Quad and triangle, negative indices included");
        check(near(width(mesh), MeshBuilder.FIT_WIDTH), "OBJ is fitted to a hat's width");
        check(near(mesh.height(), MeshBuilder.FIT_WIDTH), "Proportions are kept (2 wide, 2 tall)");
        check(mesh.atlasWidth() >= 10 && mesh.atlasPixel(1, 1) == 0xFFDDBB55, "map_Kd with options finds the texture");
        check(mesh.color(0) == 0xFFFFFFFF, "A textured material keeps the texture's colours");
        // vt (0,0) is the picture's bottom-left: it must sample the last texture row.
        float v0 = mesh.v(0) * mesh.atlasHeight();
        check(v0 > 8.5f && v0 < 9.5f, "OBJ v runs up from the bottom");
    }

    private static void objWithCompanionPicture(Path dir) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("obj2"));
        Files.write(folder.resolve("crown.png"), png(4, 4, 0xFFFF0000));
        Path obj = write(folder.resolve("crown.obj"), "v 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0 0\nf 1/1 2/1 3/1\n");
        HatMesh mesh = HatFormats.read(obj);
        check(mesh.atlasPixel(1, 1) == 0xFFFF0000, "A same-named PNG textures a model without materials");
    }

    // ------------------------------------------------------------------ glTF and GLB

    private static void gltfAndGlbAgree(Path dir) throws IOException {
        ByteBuffer bin = ByteBuffer.allocate(36 + 24 + 8).order(ByteOrder.LITTLE_ENDIAN);
        float[] positions = {0, 0, 0, 1, 0, 0, 0, 1, 1};
        for (float f : positions) bin.putFloat(f);
        float[] uvs = {0, 0, 1, 0, 0, 1};
        for (float f : uvs) bin.putFloat(f);
        bin.putShort((short) 0).putShort((short) 1).putShort((short) 2).putShort((short) 0);
        byte[] binary = bin.array();
        String picture = dataUri(png(4, 4, 0xFF00FF00));
        String body = """
            "asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],
            "nodes":[{"children":[1],"translation":[5,0,0]},{"mesh":0,"rotation":[0,0.7071068,0,0.7071068]}],
            "meshes":[{"primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1},"indices":2,"material":0}]}],
            "materials":[{"pbrMetallicRoughness":{"baseColorFactor":[1,0.5,0.5,1],"baseColorTexture":{"index":0}}}],
            "textures":[{"source":0}],"images":[{"uri":"%s"}],
            "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},
                         {"bufferView":1,"componentType":5126,"count":3,"type":"VEC2"},
                         {"bufferView":2,"componentType":5123,"count":3,"type":"SCALAR"}],
            "bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":36},{"buffer":0,"byteOffset":36,"byteLength":24},
                           {"buffer":0,"byteOffset":60,"byteLength":6}]
            """.formatted(picture);
        String gltf = "{" + body + ",\"buffers\":[{\"byteLength\":68,\"uri\":\"data:application/octet-stream;base64,"
            + Base64.getEncoder().encodeToString(binary) + "\"}]}";
        HatMesh a = HatFormats.read(write(dir.resolve("hat.gltf"), gltf));
        byte[] json = ("{" + body + ",\"buffers\":[{\"byteLength\":68}]}").getBytes(StandardCharsets.UTF_8);
        HatMesh b = HatFormats.read(Files.write(dir.resolve("hat.glb"), glb(json, binary)));
        check(a.triangleCount() == 1 && b.triangleCount() == 1, "One triangle each");
        for (int v = 0; v < 3; v++) {
            check(near(a.x(v), b.x(v)) && near(a.y(v), b.y(v)) && near(a.z(v), b.z(v)), "GLB and glTF read the same positions");
        }
        check(a.color(0) == 0xFFFF8080, "baseColorFactor tints the vertices");
        check(a.atlasPixel(1, 1) == 0xFF00FF00, "Texture comes from the image data URI");
        // The node turns the triangle a quarter about y: its +x edge now runs along -z, which hat space turns to +z.
        check(near(a.x(1), a.x(0)) && a.z(1) - a.z(0) > 0.3f, "Node rotation is applied");
    }

    // ------------------------------------------------------------------ safety

    private static void refusals(Path dir) throws IOException {
        Path inner = Files.createDirectories(dir.resolve("inner"));
        Files.write(dir.resolve("secret.png"), png(2, 2, 0xFF000000));
        Path model = write(inner.resolve("m.obj"), "");
        check(HatFormats.sibling(model, "../secret.png") == null, "References cannot leave the model's folder");
        check(HatFormats.sibling(model, dir.resolve("secret.png").toAbsolutePath().toString()) == null,
            "Absolute paths fall back to a file of that name beside the model, which is missing here");
        check(failsWith(write(dir.resolve("draco.gltf"), "{\"asset\":{\"version\":\"2.0\"},\"extensionsRequired\":[\"KHR_draco_mesh_compression\"]}"), "Compressed"),
            "Draco files are refused with a reason");
        check(failsWith(write(dir.resolve("empty.obj"), "# nothing\n"), "no visible faces"), "Empty models are refused");
        check(failsWith(write(dir.resolve("junk.bbmodel"), "not json"), "Blockbench"), "Broken projects are refused");
        check(!HatFormats.supported("hat.fbx") && HatFormats.supported("HAT.GLB"), "Only the four formats are accepted");
    }

    private static void atlasPadding() throws IOException {
        MeshBuilder builder = new MeshBuilder();
        int[] pixels = new int[4];
        java.util.Arrays.fill(pixels, 0xFF112233);
        int texture = builder.texture(new HatFormats.Image(pixels, 2, 2));
        float[] n = {0, 1, 0};
        builder.vertex(texture, new float[] {0, 0, 0}, 0, 0, n, -1);
        builder.vertex(texture, new float[] {1, 0, 0}, 1, 0, n, -1);
        builder.vertex(texture, new float[] {0, 0, 1}, 0, 1, n, -1);
        for (float[] p : new float[][] {{0, 1, 0}, {1, 1, 0}, {0, 1, 1}}) builder.vertex(builder.solid(), p, 0, 0, n, 0xFF00FF00);
        HatMesh mesh = builder.build(MeshBuilder.Front.NEG_Z, 0);
        check(mesh.atlasPixel(0, 0) == 0xFF112233 && mesh.atlasPixel(3, 3) == 0xFF112233, "Texture edges are repeated around it");
        int wx = (int) (mesh.u(3) * mesh.atlasWidth()), wy = (int) (mesh.v(3) * mesh.atlasHeight());
        check(mesh.atlasPixel(wx, wy) == 0xFFFFFFFF, "Untextured surfaces sample the white block");
    }

    // ------------------------------------------------------------------ helpers

    private static boolean failsWith(Path file, String reason) {
        try {
            HatFormats.read(file);
            return false;
        } catch (IOException e) {
            return e.getMessage() != null && e.getMessage().contains(reason);
        }
    }

    private static byte[] glb(byte[] json, byte[] bin) {
        int jsonLength = (json.length + 3) & ~3, binLength = (bin.length + 3) & ~3;
        ByteBuffer out = ByteBuffer.allocate(12 + 8 + jsonLength + 8 + binLength).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46546C67).putInt(2).putInt(out.capacity());
        out.putInt(jsonLength).putInt(0x4E4F534A).put(json);
        for (int i = json.length; i < jsonLength; i++) out.put((byte) ' ');
        out.putInt(binLength).putInt(0x004E4942).put(bin);
        return out.array();
    }

    private static byte[] png(int w, int h, int argb) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) image.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static String dataUri(byte[] png) { return "data:image/png;base64," + Base64.getEncoder().encodeToString(png); }

    private static Path write(Path file, String text) throws IOException { return Files.writeString(file, text, StandardCharsets.UTF_8); }

    private static float width(HatMesh mesh) {
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (int v = 0; v < mesh.vertexCount(); v++) { min = Math.min(min, mesh.x(v)); max = Math.max(max, mesh.x(v)); }
        return max - min;
    }

    private static float minY(HatMesh mesh) {
        float min = Float.MAX_VALUE;
        for (int v = 0; v < mesh.vertexCount(); v++) min = Math.min(min, mesh.y(v));
        return min;
    }

    private static float maxY(HatMesh mesh) {
        float max = -Float.MAX_VALUE;
        for (int v = 0; v < mesh.vertexCount(); v++) max = Math.max(max, mesh.y(v));
        return max;
    }

    private static float triangleArea(HatMesh m, int t) {
        float ax = m.x(t + 1) - m.x(t), ay = m.y(t + 1) - m.y(t), az = m.z(t + 1) - m.z(t);
        float bx = m.x(t + 2) - m.x(t), by = m.y(t + 2) - m.y(t), bz = m.z(t + 2) - m.z(t);
        float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
        return (float) Math.sqrt(cx * cx + cy * cy + cz * cz) / 2f;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
