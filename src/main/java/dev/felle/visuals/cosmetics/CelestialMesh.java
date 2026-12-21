package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import net.minecraft.client.renderer.SubmitNodeCollector;
import static dev.felle.visuals.cosmetics.BandanaRenderer.*;

/** Draped head wrap. All 22 fabrics share the same folded mesh. Only the two ribbons move. */
final class CelestialMesh {
    private record Vertex(float x, float y, float z, float u, float v, float shade) {}
    private static final Vertex[] BAND = weave();


    private static Vertex[] weave() {
        ArrayList<Vertex> vertices = new ArrayList<>();
        float[] radii = {INNER, .289f, .294f, .290f, .297f, .291f, INNER};
        float[] folds = {0, 0, .28f, .38f, .44f, 1, 1};
        float[] value = {.3f, .86f, 1, .41f, 1, .78f, .26f};
        float[][][] rows = new float[radii.length][][];
        for (int j=0; j<rows.length; j++) rows[j] = outline(radii[j]);
        int n = rows[1].length;
        float offset = -(OUTER - CHAMFER);
        float[] u = new float[n+1];
        u[0] = offset;
        for (int i=0; i<n; i++) {
            float[] a = rows[1][i], b = rows[1][(i+1)%n];
            u[i+1] = u[i] + (float)Math.hypot(b[0]-a[0], b[1]-a[1]);
        }
        // Four repeats put the woven star exactly at the middle of each face.
        for (int j=0; j<rows.length-1; j++) for (int i=0; i<n; i++) {
            for (int k=0; k<4; k++) {
                int row = k>=2 ? j+1 : j, col = k==1 || k==2 ? i+1 : i;
                float[] p = rows[row][col%n];
                float f = folds[row];
                float y = TOP + bend(p[0]) + (BOTTOM-TOP)*f;
                if (f>0 && f<1) y += .044f*p[0];
                vertices.add(new Vertex(p[0], y, p[1], 4*u[col]/(u[n]-offset), f, value[row]));
            }
        }
        return vertices.toArray(Vertex[]::new);
    }

    static void bandana(PoseStack pose, SubmitNodeCollector collector, int light, CosmeticStyle style, boolean aura) {
        float t = FxWriter.seconds();
        var design = SkyCollection.design(style);
        collector.submitCustomGeometry(pose, CosmeticPipelines.CELESTIAL, (p,out) -> {
            int color = design.light();
            int motif = design.cut().ordinal();
            for (Vertex v : BAND) {
                out.addVertex(p,v.x,v.y,v.z).setColor((Math.round(v.shade*255)<<24)|color).setUv(v.u,v.v)
                    .setUv1(style.id, 20+motif).setLight(light).setNormal(p,0,0,-1);
            }
            SurfaceWriter w = new SurfaceWriter(p,out,light).material(style,SurfaceWriter.TAIL,color);
            hangingTail(w,0,t,-.014f,-.087f,.237f,.068f,false);
            hangingTail(w,1,t,.014f,.094f,.310f,.071f,false);
            knot(w.material(style,SurfaceWriter.BAND,design.trim()));
        });
        if (aura) collector.submitCustomGeometry(pose, CosmeticPipelines.FX, (p,out) -> {
            FxWriter fx = new FxWriter(p, out);
            float pulse = .60f + .38f * (float) Math.sin(t * 3);
            fx.sprite(SPARK, .036f, 1.35f, FxWriter.STAR, 4, design.trim(), pulse);
            fx.sprite(SPARK, .062f, 1f, FxWriter.GLOW, 5, design.light(), pulse * 0.42f);
        });
    }
    private static final float[] SPARK = {0,-.405f,-.303f};
}
