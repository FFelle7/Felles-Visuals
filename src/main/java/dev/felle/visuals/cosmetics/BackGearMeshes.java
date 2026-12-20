package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;

/** One indexed design per tile. The relief, bevel, enamel channel and inset stones share a draw. */
final class BackGearMeshes {
    private static final Vertex[][] CACHE = new Vertex[5][];
    private record Vertex(float x, float y, float z, float u, float v, int paint, int rgb) {}
    private record Point(float x, float y) {
        Point scale(float r) { return new Point(x*r, y*r); }
    }

    private final ArrayList<Vertex> vertices = new ArrayList<>();
    private final float width, height;
    private final int tile, gold, bright, dark, stone;
    private static final int EBONY = 0x120f20;

    static void emit(int tile, PoseStack.Pose pose, VertexConsumer out, int light) {
        Vertex[] mesh = CACHE[tile];
        if (mesh == null) CACHE[tile] = mesh = new BackGearMeshes(tile).vertices.toArray(Vertex[]::new);
        for (Vertex v : mesh) {
            out.addVertex(pose, v.x, v.y, v.z).setColor(0xff000000 | v.rgb).setUv(v.u, v.v)
                .setUv1(tile, v.paint).setLight(light).setNormal(pose, 0, 0, 1);
        }
    }

    private BackGearMeshes(int tile) {
        this.tile = tile;
        boolean silver = tile == 2 || tile == 3;
        gold = silver ? (tile == 2 ? 0xbfa1ed : 0x8db5df) : (tile == 1 ? 0xe9a551 : 0xfeb833);
        bright = silver ? 0xf4ffff : 0xfff3bf;
        dark = silver ? (tile == 2 ? 0x57387c : 0x344c70) : 0x843812;
        stone = switch (tile) {
            case 0 -> 0xff301e;
            case 1 -> 0x18ffdf;
            case 2 -> 0xee65ff;
            case 3 -> 0x41caff;
            default -> 0x48ff94;
        };
        width = tile == 1 ? .389f : tile == 4 ? .35f : .363f;
        height = tile == 1 ? width : .412f;
        // Clockwise from the top, in hundredths of the half-width and half-height.
        Point[] rim = switch (tile) {
            case 0 -> outline(0,-100, 36,-85, 76,-83, 100,-96, 95,-29, 86,16, 64,51, 34,78, 0,100);
            case 1 -> round();
            case 2 -> outline(0,-100, 26,-86, 54,-68, 78,-72, 100,-82, 92,-38, 100,-26,
                86,4, 80,36, 58,47, 42,69, 19,80, 0,100);
            case 3 -> outline(0,-96, 40,-74, 73,-99, 73,-69, 97,-79, 87,-29, 100,4, 84,1,
                93,28, 72,26, 62,48, 34,70, 0,100);
            default -> outline(0,-100, 32,-87, 60,-71, 84,-50, 96,-29, 100,0, 95,32, 80,57,
                53,74, 23,84, 0,100);
        };
        Point center = new Point(0,0);
        for (int i=0; i<rim.length; i++) {
            Point a = rim[i], b = rim[(i+1)%rim.length];
            // Two slopes form the convex face. UVs stay continuous over the facets.
            fan(center, a.scale(.46f), b.scale(.46f), .095f, .086f, 10, 0xffffff);
            join(a, b, .46f, .086f, .846f, .055f, 10, 0xffffff, 0xffffff);
            boolean up = a.y + b.y < 0;
            join(a, b, .846f, .055f, .862f, .066f, 11, EBONY, dark);
            join(a, b, .862f, .066f, .882f, .069f, 11, bright, gold);
            join(a, b, .882f, .069f, .924f, .062f, 11, EBONY, dark);
            join(a, b, .924f, .062f, .957f, .077f, 11, up ? dark : gold, up ? gold : bright);
            join(a, b, .957f, .077f, .973f, .077f, 11, bright, bright);
            join(a, b, .973f, .077f, 1, .049f, 11, up ? bright : gold, up ? gold : dark);
            join(a, b, 1, .049f, 1, .019f, 11, dark, EBONY);
            join(a, b, 1, .019f, .94f, .007f, 11, gold, dark);
            fan(center, b.scale(.94f), a.scale(.94f), .007f, .007f, 11, EBONY);
            if (i == 0 || i == rim.length/2 || tile == 1 && i%10 == 0) {
                jewel(a.scale(.895f), .075f, .098f);
            } else if (tile == 1 ? i%2 == 0 : Math.abs(a.x) > .3f && (tile != 3 || a.y < -.9f || a.y > .35f)) {
                jewel(a.scale(.9f), .032f, .042f);
            }
        }
    }

    private static Point[] round() {
        Point[] rim = new Point[40];
        for (int i=0; i<rim.length; i++) {
            double a = 2*Math.PI*i/rim.length;
            rim[i] = new Point((float)Math.sin(a), (float)-Math.cos(a));
        }
        return rim;
    }

    private static Point[] outline(int... xy) {
        Point[] rim = new Point[xy.length-2];
        for (int i=0; i<xy.length/2; i++) {
            Point p = new Point(xy[2*i]*.01f, xy[2*i+1]*.01f);
            rim[i] = p;
            if (i>0 && i<rim.length/2) rim[rim.length-i] = new Point(-p.x,p.y);
        }
        return rim;
    }

    private void jewel(Point p, float w, float h) {
        Point[] corners = {new Point(p.x,p.y-h), new Point(p.x+w,p.y),
                           new Point(p.x,p.y+h), new Point(p.x-w,p.y)};
        for (int i=0; i<4; i++) {
            Point a = corners[i], b = corners[(i+1)%4];
            Point u = new Point(.37f*p.x+.63f*a.x,.37f*p.y+.63f*a.y);
            Point v = new Point(.37f*p.x+.63f*b.x,.37f*p.y+.63f*b.y);
            int frame = i==3 ? bright : i==1 ? dark : gold;
            vertex(a,.076f,11,frame); vertex(b,.076f,11,frame);
            vertex(v,.086f,11,frame); vertex(u,.086f,11,frame);
            int facet = i==3 ? bright : i==1 ? (stone & 0xfefefe)>>1 : stone;
            fan(p,u,v,.101f,.086f,12,facet);
        }
    }

    private void vertex(Point p, float z, int paint, int color) {
        vertices.add(new Vertex(-p.x*width,.440f+p.y*height,z, .5f+p.x/1.692f,.5f+p.y/1.692f,paint,color));
    }
    private void fan(Point o,Point a,Point b,float peak,float base,int paint,int color) {
        vertex(o,peak,paint,color); vertex(a,base,paint,color);
        vertex(b,base,paint,color); vertex(o,peak,paint,color);
    }
    private void join(Point a,Point b,float r,float z,float s,float depth,int paint,int inner,int outer) {
        vertex(a.scale(r),z,paint,inner); vertex(a.scale(s),depth,paint,outer);
        vertex(b.scale(s),depth,paint,outer); vertex(b.scale(r),z,paint,inner);
    }
}
