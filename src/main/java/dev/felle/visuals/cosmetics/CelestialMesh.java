package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.felle.visuals.cosmetics.SkyCollection.Cut;
import dev.felle.visuals.cosmetics.SkyCollection.Design;
import java.util.ArrayList;
import net.minecraft.client.renderer.SubmitNodeCollector;
import static java.lang.Math.*;

/** Small, immutable diadem meshes, built on first wear. */
final class CelestialMesh {
    private static final CelestialMesh[] CACHE = new CelestialMesh[22];
    private static final int PLUME=7, METAL=6, SILK=2, STONE=4;
    private static final float TAU = (float)(PI*2);
    private final Design d;
    private final int id;
    private final Vertex[] crown;
    private record Vertex(float x,float y,float z,float u,float v,int part,int color) {}

    private static CelestialMesh mesh(CosmeticStyle style) {
        int i=style.id-31;
        if (CACHE[i]==null) CACHE[i]=new CelestialMesh(style);
        return CACHE[i];
    }

    private CelestialMesh(CosmeticStyle style) {
        id=style.id;
        d=SkyCollection.design(style);
        Builder b=new Builder();
        diadem(b);
        crown=b.finish();
    }

    static void crown(PoseStack pose, SubmitNodeCollector collector, int light, CosmeticStyle style, boolean aura) {
        CelestialMesh m=mesh(style);
        collector.submitCustomGeometry(pose,CosmeticPipelines.CELESTIAL,
            (p,out)->m.draw(p,out,light,m.crown));
        if (aura) {
            float t=FxWriter.seconds();
            collector.submitCustomGeometry(pose,CosmeticPipelines.FX,(p,out)-> {
                FxWriter fx=new FxWriter(p,out);
                fx.sprite(FRONT,.068f,1.4f,FxWriter.STAR,4,m.d.trim(),.75f+.25f*(float)sin(t*3));
                fx.sprite(BACK,.081f,1.3f,FxWriter.GLOW,3,m.d.light(),.73f);
            });
        }
    }

    private static final float[] FRONT={0,-.415f,-.351f}, BACK={0,-.412f,.352f};
    private void draw(PoseStack.Pose pose,VertexConsumer out,int light,Vertex[] vertices) {
        for (Vertex v:vertices) {
            out.addVertex(pose,v.x,v.y,v.z).setColor(v.color).setUv(v.u,v.v)
               .setUv1(id,v.part).setLight(light).setNormal(pose,0,0,1);
        }
    }

    private void diadem(Builder b) {
        for (int i=0;i<24;i++) {
            float a=TAU*i/24, e=TAU*(i+1)/24;
            float x=.291f*clamp((float)cos(a)*1.25f,-1f,1f),z=.291f*clamp((float)sin(a)*1.25f,-1f,1f);
            float x2=.291f*clamp((float)cos(e)*1.25f,-1f,1f),z2=.291f*clamp((float)sin(e)*1.25f,-1f,1f);
            b.panel(x,-.455f,z,x2,-.455f,z2,x2,-.355f,z2,x,-.355f,z,SILK,d.light());
        }
        int prongs=d.cut()==Cut.Spires ? 3 : 2;
        if (d.cut()==Cut.Halo || d.cut()==Cut.Arch) {
            float r=d.cut()==Cut.Halo ? .334f : .284f;
            for(int i=0;i<32;i++) {
                if (d.cut()==Cut.Arch && i%8<2) continue;
                float a=TAU*i/32, e=TAU*(i+1)/32;
                float x=r*(float)cos(a), z=r*(float)sin(a), nx=r*(float)cos(e), nz=r*(float)sin(e);
                float y=-.648f+z*.18f, ny=-.648f+nz*.18f;
                b.panel(x,y,z,nx,ny,nz,nx,ny+.013f,nz,x,y+.013f,z,METAL,d.trim());
            }
        }
        for (int side=-1;side<=1;side+=2) {
            float z=.302f*side;
            for (int i=-prongs;i<=prongs;i++) {
                float x=.21f*i/prongs, h=.068f+.064f*abs(i)/(float)prongs;
                if (d.cut()==Cut.Lotus) h=.148f-.045f*abs(i);
                if (i==0) h=d.cut()==Cut.Halo ? .075f : .151f;
                b.panel(x-.048f,-.398f,z,x,-.47f,z*1.022f,x*1.25f,-.445f-h,z,x+.048f,-.398f,z,METAL,d.trim());
            }
            jewel(b,0,-.418f,z*1.05f,.06f,.092f);
            // Temple fins arc behind the ears, clear of the face.
            for (int i=0;i<3;i++) {
                float x=.303f*side, z0=-.15f+.09f*i;
                float high=d.cut()==Cut.Spires ? .23f : .12f;
                b.panel(x,-.385f,z0,x,-.454f,z0,x+side*(.097f-.022f*i),-.46f-high+.04f*i,z0+.31f,
                    x,-.391f,z0+.11f,PLUME,i==1?d.trim():d.light());
            }
        }
    }

    private void jewel(Builder b,float x,float y,float z,float w,float h) {
        float depth=z<0 ? -.045f : .046f;
        for (int side=-1;side<=1;side+=2) {
            b.panel(x,y-h,z,x+side*w,y,z,x,y+h,z,x,y,z+depth,STONE,side<0 ? d.light() : d.trim());
        }
    }
    private static final class Builder {
        final ArrayList<Vertex> vs=new ArrayList<>();
        Vertex v(float x,float y,float z,float u,float t,int part,int rgb) {
            return new Vertex(x,y,z,u,t,part,0xff000000|rgb);
        }
        void quad(Vertex a,Vertex b,Vertex c,Vertex d) { vs.add(a);vs.add(b);vs.add(c);vs.add(d); }
        void panel(float ax,float ay,float az,float bx,float by,float bz,float cx,float cy,float cz,
                   float dx,float dy,float dz,int part,int rgb) {
            quad(v(ax,ay,az,0,0,part,rgb),v(bx,by,bz,1,0,part,rgb),
                 v(cx,cy,cz,1,1,part,rgb),v(dx,dy,dz,0,1,part,rgb));
        }
        Vertex[] finish() { Vertex[] out=vs.toArray(Vertex[]::new);vs.clear();return out; }
    }
}
