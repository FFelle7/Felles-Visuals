package dev.felle.visuals.music.render;

import dev.felle.visuals.music.config.LyricsLayout;

/** Projection-independent layout, in units of half the viewport height. */
final class WorldWordPlan {
    record Spot(float x, float y, float scale, float depth, float roll) {}
    private static final float[] X = {-.44f, .34f, -.26f, .53f, -.55f, .22f};
    private static final float[] Y = {.60f,.52f,.255f,.18f,-.108f,-.16f};
    private static final float[] D = {1.13f,.91f,1.04f,1.19f,.86f,1f};
    private static final float[] R = {-.112f,.084f,.064f,-.047f,-.078f,.095f};
    private static final int[] ORDER = {0,1,2,3,4,5, 1,2,0,3,5,4, 2,1,3,0,4,5};
    static Spot[] arrange(LyricsLayout layout, int seed, float[] widths, float halfWidth,
                          float size, float vertical, boolean still) {
        Spot[] result = new Spot[widths.length];
        float dy = Math.clamp(vertical-.16f, -.4f, .14f);
        if (layout == LyricsLayout.SCATTER) {
            for(int i=0;i<widths.length;i++){
                int cell = ORDER[6*Math.floorMod(seed,3)+i%6];
                float side = (seed & 1)==0 ? 1f : -1f;
                float scale = Math.min((cell==2||cell==1?.0184f:.0156f)*size,
                        Math.min(.0225f,halfWidth*.58f/(widths[i]+1.6f)));
                result[i] = new Spot(side*X[cell]*halfWidth,Y[cell]+dy,scale,D[cell],
                        still?0:side*R[cell]);
            }
        } else {
            int count=widths.length;
            // Short hooks belong on a single curve. Longer lines wrap around the viewer.
            boolean oneArc = layout==LyricsLayout.ARC && count<=4 && halfWidth>1.10f;
            int split=count<3 || oneArc ? count : 1;
            float total=0;
            for(float w:widths)total+=w+3.4f;
            float prefix=0, best=Float.MAX_VALUE;
            if(count>=3 && !oneArc) for(int i=1;i<count;i++){
                prefix+=widths[i-1]+3.4f;
                float cost=Math.abs(prefix-.51f*total);
                if(cost<best){best=cost;split=i;}
            }
            boolean script=layout==LyricsLayout.SCRIPT;
            float shift=(seed&1)==0?-1:1;
            for(int row=0;row<2;row++){
                int from=row==0?0:split, end=row==0?split:count;
                if(from>=end)break;
                float width=-3.4f;
                for(int i=from;i<end;i++) width+=widths[i]+3.4f;
                float unit=Math.min(Math.min(.024f,(script?.0205f:.015f)*size*(row==1&&script?.89f:1)),
                        halfWidth*(script?1.19f:1.39f)/Math.max(1,width));
                float x=-width*.5f;
                for(int i=from;i<end;i++){
                    float cx=(x+.5f*widths[i])*unit;
                    float u=cx/halfWidth;
                    float bend=script?.12f*u:(oneArc?.56f:.35f)*u*u;
                    float offset=(row==0?1:-1)*shift*(script?.154f:.064f);
                    float y=(oneArc?.305f:row==0?.49f:.098f)+bend+dy;
                    float roll=script?.087f:(oneArc?.51f:.38f)*u;
                    result[i]=new Spot(cx+offset*halfWidth,y,unit,1-.16f*u*u+(row==1?.035f:0),still?0:roll);
                    x+=widths[i]+3.4f;
                }
            }
        }
        return result;
    }
}
