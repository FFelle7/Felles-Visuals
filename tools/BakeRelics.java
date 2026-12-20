import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

/**
 * Source art for the five shield inlays. Run java tools/BakeRelics.java <path to relics.png>.
 * Draw in a 500-unit square. The actual outline, raised frame and stones are on the mesh.
 */
public final class BakeRelics {
    static final int SIZE=512;
    static final Color INK=c(0x100c21), MILK=c(0xfffce0);
    static Graphics2D g;
    static Paint metal, light, shade, fire;
    static Color c(int rgb) { return new Color(rgb); }
    static Paint gradient(float x,float y,float a,float b,int... colors) {
        float[] stops=new float[colors.length];
        Color[] paint=new Color[colors.length];
        for(int i=0;i<colors.length;i++){ stops[i]=i/(float)(colors.length-1); paint[i]=c(colors[i]); }
        return new LinearGradientPaint(x,y,a,b,stops,paint);
    }
    static Path2D path(String data) {
        Path2D p=new Path2D.Double();
        var tokens=new java.util.StringTokenizer(data);
        while(tokens.hasMoreTokens()){
            char op=tokens.nextToken().charAt(0);
            if(op=='Z'){ p.closePath(); continue; }
            double a=Double.parseDouble(tokens.nextToken()), b=Double.parseDouble(tokens.nextToken());
            switch(op) {
                case 'M' -> p.moveTo(a,b);
                case 'L' -> p.lineTo(a,b);
                case 'Q' -> p.quadTo(a,b,Double.parseDouble(tokens.nextToken()),Double.parseDouble(tokens.nextToken()));
                case 'C' -> p.curveTo(a,b,Double.parseDouble(tokens.nextToken()),Double.parseDouble(tokens.nextToken()),
                                      Double.parseDouble(tokens.nextToken()),Double.parseDouble(tokens.nextToken()));
                default -> throw new IllegalArgumentException(data);
            }
        }
        return p;
    }
    static void fill(Shape p,Paint color) { g.setPaint(color); g.fill(p); }
    static void draw(Shape p,Paint color,float w) {
        g.setPaint(color); g.setStroke(new BasicStroke(w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND)); g.draw(p);
    }
    static void fill(String p,Paint color){ fill(path(p),color); }
    static void line(String p,Paint color,float w){ draw(path(p),color,w); }
    static void plate(String data,Paint color) {
        Shape p=path(data);
        draw(p,INK,9); fill(p,color); draw(p,light,1.8f);
    }
    static void pair(Runnable art) {
        art.run(); var pose=g.getTransform();
        g.translate(500,0); g.scale(-1,1); art.run(); g.setTransform(pose);
    }
    static Ellipse2D disk(double x,double y,double r){return new Ellipse2D.Double(x-r,y-r,2*r,2*r);}
    static void halo(int x,int y,int r,int count) {
        draw(disk(x,y,r),shade,8); draw(disk(x,y,r+6),metal,2);
        draw(disk(x,y,r-3),metal,3); draw(disk(x,y,r-15),light,1);
        var pose=g.getTransform(); g.translate(x,y);
        for(int i=0;i<count;i++){
            g.rotate(PI*2/count);
            draw(new Line2D.Double(0,-r+6,0,-r+(i%4==0?25:11)),light,i%4==0?3:1.6f);
            if(i%8==0) fill(disk(0,-r,4),MILK);
        }
        g.setTransform(pose);
    }
    static void crystal(int x,int y,int w,int h,Paint color) {
        var pose=g.getTransform(); g.translate(x,y);
        g.scale(w/20.,h/30.);
        plate("M 0 -35 L 25 0 L 0 35 L -25 0 Z",metal);
        if (color==fire) color=c(0x30dbfd);
        fill("M 0 -28 L 19 0 L 0 28 L -19 0 Z",color);
        fill("M 0 -28 L 0 0 L -19 0 Z",new Color(255,255,255,170));
        fill("M 0 28 L 0 0 L 19 0 Z",new Color(32,0,20,110));
        fill("M 0 -11 L 7 0 L 0 11 L -7 0 Z",MILK); g.setTransform(pose);
    }
    static void star(int x,int y,double r) {
        var pose=g.getTransform(); g.translate(x,y); g.scale(r,r);
        fill("M 0 -1 Q .06 -.08 .7 0 Q .06 .08 0 1 Q -.06 .08 -.7 0 Q -.06 -.08 0 -1 Z",MILK);
        g.setTransform(pose);
    }
    static void field(int n,int core,int deep,int flare,int low,int high,int edge) {
        metal=gradient(130,38,311,434,edge,high,0xffffed,high,low,high,0xfffee1,edge,low);
        light=c(edge); shade=c(low);
        fire=gradient(250,142,250,378,0xffffed,flare,core,flare);
        fill(new Rectangle(0,0,500,500),new RadialGradientPaint(234,177,319,
            new float[]{0,.44f,.83f,1},new Color[]{c(core),c(core).darker(),c(deep),INK}));
        var pose=g.getTransform(); g.translate(250,222);
        for(int i=0;i<64;i++){
            g.rotate(PI/32);
            fill("M 0 -64 L -10 -333 L 10 -333 Z",new Color(255,235,216,13));
        }
        g.setTransform(pose);
        var rand=new java.util.Random(n);
        for(int i=0;i<350;i++) fill(disk(rand.nextInt(500),rand.nextInt(500),rand.nextDouble()*2),new Color(255,245,219,92));
    }

    static void dawn() {
        field(0,0xd02836,0x360921,0xff7121,0x9c4308,0xffb335,0xffef99);
        halo(250,192,110,56);
        fill(disk(250,192,78),gradient(250,114,250,254,0xfff7a4,0xffaf21,0xed230d));
        pair(()->{
            plate("M 246 304 Q 173 321 112 248 Q 123 310 201 334 L 167 341 L 230 365 Z",metal);
            plate("M 250 235 C 159 203 93 141 56 52 Q 46 154 141 218 L 69 174 Q 99 230 187 258 L 104 239 Q 150 280 211 289 L 169 292 L 234 317 Z",metal);
            fill("M 223 249 Q 100 180 72 112 Q 86 178 199 242 L 110 203 Q 139 234 228 266 L 161 258 L 228 288 Z",c(0x931126));
            plate("M 224 256 C 192 179 143 185 108 88 C 164 160 209 154 247 232 Z",fire);
            fill("M 186 179 L 122 70 L 206 168 L 220 202 Z",metal);
            line("M 110 287 Q 141 348 213 380",light,3);
            star(147,93,13); star(102,143,18);
        });
        plate("M 245 294 Q 260 334 231 371 L 239 347 Q 209 372 250 451 Q 246 410 276 366 Q 295 327 260 288 Z",metal);
        fill("M 251 320 Q 274 354 242 405 Q 241 377 251 359 Z",c(0xd0200a));
        plate("M 252 321 L 209 254 Q 243 224 232 190 L 211 149 L 245 166 L 228 125 L 275 161 Q 298 163 305 190 L 276 183 Q 249 195 286 254 Z",gradient(200,165,260,314,0xffffed,0xffc448,0xf45315,0x8c0926));
        fill("M 248 163 L 284 175 L 263 176 Z",INK);
        crystal(250,266,16,30,c(0xf8190e)); star(277,162,20);
        crystal(250,69,11,22,c(0xf4320e));
    }
    static void leviathan() {
        field(1,0x037f85,0x041531,0x13ffe3,0x965224,0xe29d4e,0xffecb2);
        halo(250,250,225,96); halo(250,250,148,48);
        var teal=gradient(92,151,310,386,0xf5ffdf,0x32ffe1,0x076875,0x063753,0x36ffda);
        for(int y=315;y<423;y+=22)for(int x=116;x<397;x+=38)
            draw(new Arc2D.Double(x+y%4*10,y,38,34,0,180,Arc2D.OPEN),new Color(109,255,233,90),2);
        // Serpent coils back into the spray.
        plate("M 301 113 C 489 191 419 407 255 420 Q 173 428 109 349 Q 184 410 267 368 C 359 323 345 224 263 214 Z",teal);
        line("M 322 168 C 456 313 273 452 160 387",metal,9);
        line("M 337 204 C 422 332 250 428 193 390",INK,4);
        for(int i=0;i<7;i++){
            var pose=g.getTransform(); g.rotate(.25*i,250,270);
            fill("M 371 252 L 404 271 L 371 264 L 338 284 Z",metal);
            g.setTransform(pose);
        }
        plate("M 118 201 L 152 169 L 158 142 L 214 121 Q 259 54 342 66 L 282 102 L 381 96 L 312 144 L 394 173 L 325 185 L 368 241 L 289 219 Q 245 197 187 251 L 158 264 L 184 218 L 125 233 Z",metal);
        plate("M 156 185 L 191 166 L 143 98 Q 211 145 280 129 L 241 156 L 340 142 L 275 184 L 319 204 L 233 201 L 178 231 L 199 206 L 138 218 L 123 197 Z",teal);
        fill("M 163 152 L 252 166 L 176 195 L 190 174 Z",INK);
        fill("M 187 165 L 230 170 L 193 182 Z",MILK);
        fill("M 134 196 L 152 191 L 146 205 Z",INK);
        line("M 150 212 C 76 209 57 161 122 133 C 49 213 162 169 167 211",light,4);
        line("M 152 232 Q 129 295 86 264 Q 114 312 174 255",metal,6);
        plate("M 98 321 C 148 381 174 270 262 309 Q 223 313 216 346 Q 240 328 301 352 C 217 340 198 441 98 321 Z",teal);
        fill("M 126 345 Q 170 376 215 322 Q 174 405 126 345 Z",INK);
        crystal(246,268,22,32,c(0x06dcbe)); star(232,246,21); star(327,123,15);
    }
    static void lunar() {
        field(2,0x8138c6,0x170e3f,0xf98eff,0x67529e,0xd7ccff,0xfffff1);
        halo(250,215,164,72);
        Area moon=new Area(disk(250,95,60)); moon.subtract(new Area(disk(275,67,61)));
        draw(moon,INK,8); fill(moon,metal);
        pair(()->{
            line("M 96 181 Q 122 416 250 330 M 137 238 Q 144 415 250 391",metal,3);
            crystal(178,378,6,13,c(0xef67fa));
            line("M 245 216 Q 215 137 151 122",light,4);
            star(158,125,18); star(134,305,11);
            plate("M 249 253 C 196 362 157 281 106 354 Q 160 311 143 249 L 187 227 Z",metal);
            fill("M 229 255 L 166 294 L 154 248 Z",c(0x491772));
            plate("M 245 239 C 197 172 117 172 56 106 L 78 196 L 64 185 Q 97 283 242 259 Z",metal);
            fill("M 225 238 Q 174 194 82 149 L 102 201 L 86 194 Q 146 254 225 250 Z",gradient(110,145,194,249,0xffcdf3,0xaf5ce8,0x270c54));
            line("M 92 169 L 194 232 L 109 210",light,2);
            plate("M 230 248 Q 198 173 116 165 L 164 174 L 123 138 Q 226 152 230 248 Z",fire);
            crystal(154,214,21,24,c(0xcd2ade)); crystal(188,278,10,14,c(0xdc3ade));
            star(103,139,17); star(203,321,15);
        });
        plate("M 250 178 L 274 228 L 259 276 L 250 335 L 240 276 L 226 228 Z",metal);
        crystal(250,233,20,35,c(0xe427ec)); star(250,229,21);
        line("M 250 289 L 250 431",light,3); crystal(250,384,13,34,c(0xcf29ed));
        star(274,90,27);
    }
    static void fang() {
        field(3,0x215ac2,0x080e21,0x2cc9ff,0x436186,0xa7cdec,0xf6ffff);
        halo(250,205,158,56);
        pair(()->{
            plate("M 247 347 L 71 138 L 97 241 L 123 235 L 166 327 L 168 301 L 250 434 Z",metal);
            fill("M 208 323 L 130 226 L 250 414 Z",c(0x081d44));
            plate("M 251 131 L 190 156 L 92 64 L 125 202 L 86 251 L 139 238 L 120 275 L 181 291 L 250 380 Z",metal);
            fill("M 118 114 L 196 178 L 162 180 L 143 215 Z",INK);
            fill("M 134 148 L 168 182 L 146 174 Z",fire);
            fill("M 251 149 L 185 191 L 209 194 L 174 222 L 129 208 L 173 252 L 145 254 L 202 286 L 250 357 Z",c(0x0b1633));
            fill("M 196 241 L 238 260 L 180 258 L 149 224 Z",c(0x087dea));
            fill("M 157 220 L 217 240 L 230 258 L 197 252 Z",c(0x5effff));
            fill("M 182 234 L 212 242 L 219 251 Z",MILK);
            fill("M 96 264 L 138 252 L 198 309 Z",metal);
            fill("M 165 260 L 219 278 L 199 308 Z",metal);
            star(184,242,14);
        });
        plate("M 250 139 L 291 191 L 267 232 L 263 266 L 284 305 L 250 332 L 216 305 L 237 266 L 233 232 L 209 191 Z",metal);
        fill("M 250 209 L 250 310 L 272 298 Z",shade);
        fill("M 215 300 L 236 294 L 264 294 L 285 300 L 250 332 Z",INK);
        fill("M 233 301 L 264 301 L 251 308 Z",c(0x5495d6));
        crystal(250,190,17,43,c(0x2cabff)); crystal(250,390,13,22,c(0x12b3ff));
        star(250,85,32);
    }
    static void leaf(double x,double y,double angle,double s,Paint tint) {
        var pose=g.getTransform(); g.translate(x,y); g.rotate(angle); g.scale(s,s);
        tint=tint==fire ? gradient(0,-50,0,0,0xecffc1,0x45ff97,0x008864) : gradient(0,-44,0,0,0xffffc1,0xffbb33);
        plate("M 0 0 Q -27 -22 0 -53 Q 27 -22 0 0 Z",tint);
        fill("M 0 -3 L 0 -49 Q 19 -25 0 -3 Z",new Color(8,27,42,99));
        g.setTransform(pose);
    }
    static void root() {
        field(4,0x098961,0x03192a,0x97ff55,0xad5914,0xffc546,0xfff7b7);
        halo(250,233,184,80); halo(250,214,129,56);
        fill(disk(250,210,91),new Color(3,34,51,190));
        pair(()->{
            plate("M 250 237 C 163 180 175 249 84 186 Q 120 236 151 226 L 113 254 Q 189 210 222 268 C 247 319 137 300 123 355 Q 167 324 202 332 L 151 373 Q 224 339 250 372 Z",metal);
            line("M 244 244 Q 184 179 199 127 M 209 211 Q 161 176 159 157 M 231 285 Q 166 235 135 298",metal,10);
            line("M 175 228 L 112 205 M 249 265 Q 243 319 170 345",shade,4);
            line("M 248 310 C 223 372 197 325 181 397 Q 197 359 238 371",metal,6);
            leaf(139,201,-1.06,1.15,fire); leaf(157,171,-.69,1.04,metal);
            leaf(192,168,-.52,1.16,fire); leaf(198,133,.18,.87,metal);
            leaf(209,192,.35,.86,metal); leaf(140,268,-1.84,.85,fire);
            leaf(153,277,-2.36,.74,metal); leaf(189,268,-2.89,.71,fire);
            leaf(218,337,-2.98,.6,fire); star(143,123,18); star(165,312,12);
        });
        plate("M 250 97 Q 230 183 261 219 C 335 273 189 299 246 375 C 229 278 326 296 279 209 Q 255 188 250 97 Z",metal);
        leaf(250,140,0,1.39,fire);
        crystal(250,259,17,28,c(0x19cd64)); crystal(250,394,19,39,c(0x1af07e));
        star(250,245,24); star(232,88,16);
    }
    public static void main(String[] args) throws Exception {
        BufferedImage atlas=new BufferedImage(5*SIZE,SIZE,BufferedImage.TYPE_INT_RGB);
        Runnable[] painters={BakeRelics::dawn,BakeRelics::leviathan,BakeRelics::lunar,BakeRelics::fang,BakeRelics::root};
        for(int i=0;i<painters.length;i++){
            g=atlas.getSubimage(i*SIZE,0,SIZE,SIZE).createGraphics();
            g.scale(SIZE/500.,SIZE/500.);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            painters[i].run(); g.dispose();
        }
        ImageIO.write(atlas,"png",new File(args[0]));
    }
}
