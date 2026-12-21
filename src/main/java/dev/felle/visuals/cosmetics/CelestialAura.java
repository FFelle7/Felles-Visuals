package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.felle.visuals.SkySettings;
import dev.felle.visuals.cosmetics.SkyCollection.Design;
import net.minecraft.client.renderer.SubmitNodeCollector;

import static dev.felle.visuals.cosmetics.FxWriter.*;
import static java.lang.Math.*;

/** Depth tested, one pass. Each brush uses at most 60 small quads, with no full-body aura shell. */
final class CelestialAura {
    private static final int WISP=18, LANTERN=19;
    private static final float[] FRONT={0,0,1};
    private static final float TAU=(float)(2*PI);
    // Geometry is immediately copied to the vertex buffer. Reuse two points per render thread.
    private static final ThreadLocal<float[][]> POINTS=ThreadLocal.withInitial(()->new float[2][3]);

    static void submit(PoseStack pose,SubmitNodeCollector collector,SkySettings s) {
        Design d=SkyCollection.design(CosmeticStyle.of(s.collectionAura));
        float t=seconds(), size=.35f+.65f*s.auraSize, power=s.auraIntensity;
        collector.submitCustomGeometry(pose,CosmeticPipelines.FX,(p,out)->{
            FxWriter fx=new FxWriter(p,out);
            float[][] v=POINTS.get();
            switch (d.aura()) {
                case Lanterns, Snowfall -> drift(fx,d,v,t,size,power);
                case Comets, Wildfire -> chase(fx,d,v,t,size,power);
                case Constellation, Tempest -> lattice(fx,d,v,t,size,power);
                case Moons, Orrery -> halo(fx,d,v,t,size,power);
            }
        });
    }

    private static void place(float[] p,float angle,float radius,float y) {
        p[0]=radius*(float)cos(angle);p[1]=y;p[2]=radius*(float)sin(angle);
    }

    private static void drift(FxWriter fx,Design d,float[][] v,float t,float size,float power) {
        boolean ice=d.aura()==SkyCollection.Aura.Snowfall;
        for(int i=0;i<24;i++) {
            float u=(hash(i,8,2)+t*(.13f+.09f*hash(i,7,1)))%1f;
            float a=i*2.39996f+t*.5f+.31f*(float)sin(i+5*u);
            float r=(.56f+.39f*hash(i,3,7))*size;
            float alpha=power*(float)sin(PI*u);
            place(v[0],a,r,ice ? -.88f+2.35f*u : 1.49f-2.37f*u);
            float w=.043f+.048f*hash(i,4,0);
            fx.sprite(v[0],w,ice ? 1.7f : 1.2f,ice ? SHARD : (i%3==0 ? STAR : LANTERN),i,
                i%4==0 ? d.trim() : d.light(),alpha);
            fx.sprite(v[0],w*1.6f,1,GLOW,i,d.light(),alpha*.50f);
        }
    }

    private static void chase(FxWriter fx,Design d,float[][] v,float t,float size,float power) {
        boolean flame=d.aura()==SkyCollection.Aura.Wildfire;
        for(int i=0;i<3;i++) {
            int color=i==0 ? d.trim() : i==1 ? d.light() : d.shade();
            for(int j=0;j<=15;j++) {
                float u=j/15f, a=i*TAU/3+t*(flame?1.44f:2.08f)-1.96f*u;
                float elevation=flame ? 1.47f-1.42f*u : .57f+.74f*(float)sin(a+i*1.9f);
                place(v[j&1],a,size*(flame ? .49f+.32f*u : .73f),elevation);
                if (j>0) {
                    float w=.072f*(1.08f-u);
                    fx.strip(v[1-(j&1)],v[j&1],w*1.35f,w*1.15f,FRONT,LINE,i,color,power*(1.04f-u)*.42f);
                    fx.strip(v[1-(j&1)],v[j&1],w*.42f,w*.34f,FRONT,LINE,i,d.trim(),power*(1.06f-u)*.96f);
                }
                if (j==0 || flame && j%4==0) {
                    fx.sprite(v[j&1],.115f,flame ? 1.52f : 1.25f,flame?WISP:STAR,j,d.trim(),power*(1-u));
                    fx.sprite(v[j&1],.16f,1f,GLOW,j,d.light(),power*(1-u)*.38f);
                }
            }
        }
    }

    private static void lattice(FxWriter fx,Design d,float[][] v,float t,float size,float power) {
        boolean storm=d.aura()==SkyCollection.Aura.Tempest;
        for(int i=0;i<3;i++) {
            float spin=t*(i==1?-.61f:.61f)+i*2.09f;
            int frames=(int)(t*8);
            for(int j=0;j<=7;j++) {
                float u=j/7f;
                float offset=hash(i,j,storm?frames:0)-.5f;
                float a=spin+u*(storm?.52f:2.35f)+offset*.54f;
                float y=storm ? 1.48f-1.79f*u : 1.36f-i*.89f+offset*.47f;
                place(v[j&1],a,(.72f+offset*.16f)*size,y);
                int rgb=j%3==0?d.trim():d.light();
                if (j>0) fx.strip(v[1-(j&1)],v[j&1],storm?.068f:.036f,storm?.047f:.031f,
                    FRONT,LINE,j,rgb,power*(storm?.99f:.82f));
                if(!storm || j%2==0) fx.sprite(v[j&1],j%3==0?.071f:.036f,1.3f,STAR,j,rgb,power);
            }
        }
    }

    private static void halo(FxWriter fx,Design d,float[][] v,float t,float size,float power) {
        boolean lunar=d.aura()==SkyCollection.Aura.Moons;
        for(int i=0;i<2;i++) {
            float phase=(i==0?t:-t)*.79f;
            for(int j=0;j<=22;j++) {
                float a=phase+j*TAU/22;
                float y=lunar ? (i==0?1.33f:-.74f)+.065f*(float)cos(2*a+t)
                        : .47f+.84f*(float)sin(a+(i==0?0:PI));
                place(v[j&1],a,size*(lunar&&i==1?.418f:.704f),y);
                int color=i==1 ? d.light() : d.trim();
                if(j%11>1) {
                    fx.strip(v[1-(j&1)],v[j&1],.072f,.068f,FRONT,LINE,j,color,power*.40f);
                    fx.strip(v[1-(j&1)],v[j&1],.024f,.022f,FRONT,LINE,j,0xFFFFFF,power*.92f);
                }
                if(j%11==1) {
                    fx.sprite(v[j&1],.148f,1.25f,lunar?CRESCENT:SHARD,j,color,power);
                    fx.sprite(v[j&1],.195f,1,GLOW,j,d.light(),power*.58f);
                }
            }
        }
    }
}
