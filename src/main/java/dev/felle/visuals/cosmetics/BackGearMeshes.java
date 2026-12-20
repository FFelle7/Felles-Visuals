package dev.felle.visuals.cosmetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import static java.lang.Math.*;

/**
 * Back-slot shields, in torso space. Profiles run from the centre out to the rolled edge.
 * Every plate, bevel and rivet has its own surface normal. Only material grain uses the atlas.
 */
final class BackGearMeshes {
    private static final int TURNED = 10, OAK = 11, PLATE = 12, INLAY = 13;
    private static final int BLACK = 0x101215, CARBON = 0x23282d, IRON = 0x555e65,
        STEEL = 0x9ca6ad, SILVER = 0xd4dce0, BRIGHT = 0xf3f6f7;
    private static final int BRASS = 0x986633, BRONZE = 0x704622, GOLD = 0xd5a45f,
        PALE = 0xf0cd88, OXIDE = 0x443425, CRIMSON = 0xbb211d;
    private static final Vertex[][] CACHE = new Vertex[5][];
    private record Vertex(float x,float y,float z,float u,float v,int part,int color,float nx,float ny,float nz) {}
    private record Point(double x,double y,double z) {
        Point ring(double radius,double depth) { return new Point(x*radius,y*radius,depth); }
        Point shift(double dx,double dy,double depth) { return new Point(x+dx,y+dy,depth); }
    }

    private final ArrayList<Vertex> vertices = new ArrayList<>();
    private final double w, h, cy;
    private final Point[] rim;
    private double radius, depth;
    private int surface = PLATE;

    static void emit(int tile, PoseStack.Pose pose, VertexConsumer out, int light) {
        Vertex[] mesh = CACHE[tile];
        if (mesh == null) CACHE[tile] = mesh = new BackGearMeshes(tile).vertices.toArray(Vertex[]::new);
        for (Vertex v : mesh) {
            out.addVertex(pose,v.x,v.y,v.z).setColor(v.color).setUv(v.u,v.v)
                .setUv1(tile,v.part).setLight(light).setNormal(pose,v.nx,v.ny,v.nz);
        }
    }

    private BackGearMeshes(int tile) {
        cy = tile == 4 ? .409 : .397;
        w = switch (tile) { case 0 -> .366; case 1 -> .357; case 2 -> .362; case 3 -> .316; default -> .323; };
        h = tile <= 1 ? w : tile == 4 ? .397 : .373;
        rim = switch (tile) {
            case 0 -> circle(56);
            case 1 -> circle(40);
            case 2 -> outline(0,-100, 26,-96, 59,-89, 84,-79, 100,-64, 98,-33, 91,-7,
                    81,18, 68,40, 50,61, 29,80, 0,100);
            case 3 -> outline(0,-100, 18,-96, 23,-89, 45,-87, 76,-89, 97,-82, 100,-56,
                    98,-23, 91,10, 76,40, 51,68, 26,88, 0,100);
            default -> outline(0,-94, 37,-95, 78,-98, 100,-100, 99,-50, 95,-6, 86,27,
                    71,52, 48,73, 24,88, 0,100);
        };
        switch (tile) {
            case 0 -> blackout();
            case 1 -> northguard();
            case 2 -> warhawk();
            case 3 -> vanguard();
            default -> redKeep();
        }
    }

    private static Point[] circle(int count) {
        Point[] r = new Point[count];
        for (int i=0;i<count;i++) r[i]=polar(i*2*PI/count,1,0);
        return r;
    }

    private static Point polar(double a,double r,double z) {
        return new Point(r*sin(a),-r*cos(a),z);
    }

    private static Point[] outline(int... xy) {
        Point[] r = new Point[xy.length-2];
        for (int i=0;i<xy.length/2;i++) {
            Point p = new Point(xy[2*i]*.01,xy[2*i+1]*.01,0);
            r[i]=p;
            if (i>0 && i<r.length/2) r[r.length-i]=new Point(-p.x,p.y,0);
        }
        return r;
    }

    private static int tone(int rgb,double amount) {
        return (int)min(255,((rgb>>16)&255)*amount)<<16 |
               (int)min(255,((rgb>>8)&255)*amount)<<8 | (int)min(255,(rgb&255)*amount);
    }

    private void vertex(Point p,int rgb,float nx,float ny,float nz) {
        // The camera looks along -Z at the back. Mirror X once so the stencil reads left to right.
        vertices.add(new Vertex((float)(-p.x*w),(float)(cy+p.y*h),(float)p.z,
            (float)(p.x*.495+.5),(float)(p.y*.495+.5),surface,0xff000000|rgb,nx,ny,nz));
    }

    private void face(Point a,Point b,Point c,Point d,int rgb) {
        double ux=(b.x-a.x)*w, uy=(b.y-a.y)*h, uz=b.z-a.z;
        double vx=(c.x-a.x)*w, vy=(c.y-a.y)*h, vz=c.z-a.z;
        double x=uy*vz-uz*vy, y=uz*vx-ux*vz, z=ux*vy-uy*vx;
        double len=sqrt(x*x+y*y+z*z);
        if (len<1e-10) return;
        double scale=(z<0 ? -1 : 1)/len;
        float nx=(float)(x*scale), ny=(float)(y*scale), nz=(float)(z*scale);
        double key=.82+.17*nz-.36*nx-.43*ny;
        int color=surface==INLAY ? rgb : tone(rgb,max(.36,key));
        vertex(a,color,-nx,ny,nz); vertex(b,color,-nx,ny,nz);
        vertex(c,color,-nx,ny,nz); vertex(d,color,-nx,ny,nz);
    }

    private void tri(Point a,Point b,Point c,int rgb) { face(a,b,c,c,rgb); }

    private void start(double z) { radius=0; depth=z; }

    private void ring(double r,double z,int rgb) {
        for (int i=0;i<rim.length;i++) {
            Point a=rim[i], b=rim[(i+1)%rim.length];
            face(a.ring(radius,depth),a.ring(r,z),b.ring(r,z),b.ring(radius,depth),rgb);
        }
        radius=r;
        depth=z;
    }

    private void close(int rimMetal) {
        ring(1,.018,rimMetal);
        ring(.968,.006,CARBON);
        ring(.52,.006,0x382a23);
        for (int i=0;i<rim.length;i++)
            tri(new Point(0,0,.006),rim[i].ring(.52,.006),rim[(i+1)%rim.length].ring(.52,.006),0x241e1b);
    }

    private void bolt(Point p,double r,int rgb) {
        // Six flat flanks, with a forged head picked out in the light.
        Point cap=p.shift(0,0,p.z+.011);
        for (int i=0;i<6;i++) {
            Point a=polar(i*PI/3,r,p.z), b=polar((i+1)*PI/3,r,p.z);
            tri(p.shift(a.x,a.y,p.z),p.shift(b.x,b.y,p.z),cap,rgb);
        }
    }

    private void rimBolts(int step,double r,double z,double size,int rgb) {
        for (int i=0;i<rim.length;i+=step) bolt(rim[i].ring(r,z),size,rgb);
    }

    // A folded blade with a ridge down the middle. Widths are perpendicular to its length.
    private void blade(double x,double y,double u,double v,double a,double b,double z,double peak,int rgb) {
        double len=hypot(u-x,v-y), dx=(y-v)/len, dy=(u-x)/len;
        Point l=new Point(x+a*dx,y+a*dy,z), r=new Point(x-a*dx,y-a*dy,z);
        Point endL=new Point(u+b*dx,v+b*dy,z), endR=new Point(u-b*dx,v-b*dy,z);
        Point s=new Point(x,y,peak), t=new Point(u,v,b==0 ? z : peak);
        if (b==0) {
            // A pointed tip has one vertex. A collapsed quad would have a zero-area normal.
            tri(s,t,l,rgb);
            tri(s,t,r,tone(rgb,.86));
        } else {
            face(s,t,endL,l,rgb);
            face(s,t,endR,r,tone(rgb,.86));
        }
        tri(l,r,s,tone(rgb,.6));
        if (b>0) tri(endR,endL,t,tone(rgb,.68));
    }

    // The disk has deep black bands separated by machined silver rings. The central star is folded sheet.
    private void blackout() {
        surface=TURNED;
        start(.087);
        ring(.355,.082,0x191c20);
        ring(.443,.079,0x16181d);
        ring(.454,.075,BLACK);
        ring(.466,.081,STEEL);
        ring(.479,.081,BRIGHT);
        ring(.608,.073,0x41464a);
        ring(.620,.067,BLACK);
        ring(.635,.073,SILVER);
        ring(.767,.060,0xb9c0c5);
        ring(.779,.054,IRON);
        ring(.794,.056,BLACK);
        ring(.952,.040,0x1c1e23);
        ring(.963,.045,STEEL);
        ring(.983,.044,SILVER);
        ring(1,.032,IRON);
        close(CARBON);
        surface=PLATE;
        Point apex=new Point(0,0,.123);
        for (int i=0;i<10;i++) {
            Point a=polar(i*PI/5,i%2==0?.433:.172,.091);
            Point b=polar((i+1)*PI/5,i%2==0?.172:.433,.091);
            tri(a,b,apex,i%2==0?BRIGHT:STEEL);
            face(a,b,b.shift(0,0,.077),a.shift(0,0,.077),IRON);
        }
    }

    private void northguard() {
        surface=OAK;
        start(.066);
        ring(.54,.063,0xffffff);
        ring(.829,.055,0xffffff);
        surface=PLATE;
        ring(.843,.058,BLACK);
        ring(.855,.070,IRON);
        ring(.864,.070,SILVER);
        ring(.884,.064,CARBON);
        ring(.965,.061,0x5c5b57);
        ring(.99,.058,STEEL);
        ring(1,.048,IRON);
        close(0x383531);
        rimBolts(2,.923,.063,.029,SILVER);
        // Four iron repair straps extend over the ends of the planks.
        for(int i=0;i<4;i++) {
            double a=PI*.25+i*PI*.5;
            Point p=polar(a,.811,.071), q=polar(a,.99,.071);
            blade(p.x,p.y,q.x,q.y,.047,.061,.071,.077,0x848582);
            bolt(p.shift(0,0,.077),.024,SILVER);
        }
    }

    private void warhawk() {
        start(.060);
        ring(.72,.060,0x3f382b);
        ring(.837,.060,0x463d2f);
        ring(.853,.063,OXIDE);
        ring(.873,.073,PALE);
        ring(.899,.068,BRONZE);
        ring(.962,.068,BRASS);
        ring(.98,.073,GOLD);
        ring(1,.054,BRONZE);
        close(OXIDE);
        rimBolts(2,.933,.070,.019,PALE);
        // Stacked, hammered bronze chevrons. Each feather has a different angle and tip.
        for(int side : new int[]{-1,1}) {
            for(int i=0;i<3;i++) {
                double y=.245+.21*i, reach=.575-i*.148;
                blade(0,y,reach*side,y-reach*.85,.071,.068,.061,.078,i==0?GOLD:BRASS);
            }
            blade(.045*side,-.281,.807*side,-.608,.09,.078,.062,.1,PALE);
            for (int i=0;i<4;i++) {
                double x=.18+.141*i, y=-.245-.063*i;
                blade(x*side,y,(x+.125)*side,y+.335-.043*i,.081,0,.063,.086,GOLD);
            }
            blade(.06*side,-.295,.228*side,-.02,.095,0,.070,.095,BRASS);
            blade(.04*side,-.12,.13*side,.174,.059,0,.063,.083,PALE);
        }
        blade(0,-.415,0,.198,.148,0,.072,.113,GOLD);
        // Side-facing beak over a solid breastplate.
        Point p=new Point(.066,-.45,.108);
        Point[] head={new Point(-.134,-.327,.089),new Point(-.070,-.592,.087),
            new Point(.107,-.566,.089),new Point(.215,-.504,.086),new Point(.231,-.404,.086),
            new Point(.096,-.453,.087),new Point(.086,-.293,.090)};
        for(int i=0;i<head.length;i++) tri(head[i],head[(i+1)%head.length],p,i%2==0 ? PALE:GOLD);
        tri(new Point(-.025,-.536,.109),new Point(.111,-.501,.109),new Point(.055,-.472,.109),OXIDE);
    }

    private void vanguard() {
        // Keep the original Vanguard outline and its ribbed, riveted shoulder plates.
        start(.064);
        ring(.78,.064,0x27323d);
        ring(.827,.067,BLACK);
        ring(.846,.076,SILVER);
        ring(.867,.073,IRON);
        ring(.973,.073,CARBON);
        ring(1,.052,IRON);
        close(BLACK);
        for (int i=0;i<rim.length;i++) {
            Point a=rim[i], b=rim[(i+1)%rim.length];
            Point l=a.shift(.06*(b.x-a.x),.06*(b.y-a.y),0);
            Point r=b.shift(.06*(a.x-b.x),.06*(a.y-b.y),0);
            face(l.ring(.878,.074),r.ring(.878,.074),r.ring(.916,.082),l.ring(.916,.082),IRON);
            face(l.ring(.916,.082),r.ring(.916,.082),r.ring(.969,.074),l.ring(.969,.074),STEEL);
            bolt(new Point(.46*(a.x+b.x),.46*(a.y+b.y),.082),.02,SILVER);
        }
        for (int side : new int[]{-1,1}) {
            surface=INLAY;
            blade(.235*side,-.574,.629*side,-.541,.019,.016,.065,.067,0x88dded);
            blade(.66*side,.025,.27*side,.507,.022,0,.065,.067,0x8be4f3);
            surface=PLATE;
            for (int i=0;i<3;i++) {
                blade(.076*side,-.323+.111*i,(.78-.105*i)*side,-.437+.201*i,.068,0,.068,.092,i==1?STEEL:SILVER);
            }
        }
        blade(0,-.294,0,.807,.145,0,.069,.101,SILVER);
        blade(0,-.78,0,-.286,.054,.077,.068,.089,STEEL);
        blade(-.365,-.249,.365,-.249,.036,.036,.097,.107,IRON);
        bolt(new Point(0,-.749,.089),.078,SILVER);
        for (int i=0;i<8;i++) {
            Point a=polar(i*PI/4,i%2==0?.242:.105,.105);
            Point b=polar((i+1)*PI/4,i%2==0?.105:.242,.105);
            tri(a.shift(0,-.253,.105),b.shift(0,-.253,.105),new Point(0,-.253,.128),i%2==0?BRIGHT:STEEL);
        }
    }

    private void redKeep() {
        start(.060);
        ring(.812,.060,0x262525);
        ring(.84,.062,BLACK);
        ring(.858,.069,0x867c6d);
        ring(.877,.072,0x383736);
        ring(.962,.072,0x5a5550);
        ring(.976,.074,0xa79a83);
        ring(1,.055,0x625e56);
        close(BLACK);
        rimBolts(1,.915,.073,.023,0xb0a38b);
        // The four flared arms meet on a pitched ridge. Extend the foot along the shield's spine.
        for (int i=0;i<4;i++) {
            double a=i*PI/2, len=i==2?1.006:i==0?.522:.756;
            double end=i==2?.108:.227;
            Point mid=new Point(0,-.225,.101);
            Point s=polar(a-PI/4,.127,.062).shift(0,-.225,.062);
            Point t=polar(a+PI/4,.127,.062).shift(0,-.225,.062);
            Point tip=polar(a,len,.086).shift(0,-.225,.086);
            Point l=tip.shift(-end*cos(a),-end*sin(a),.062);
            Point r=tip.shift(end*cos(a),end*sin(a),.062);
            face(s,l,tip,mid,CRIMSON);
            face(mid,tip,r,t,0x891616);
            tri(l,r,tip,0x5f1516);
            face(l,s,s.shift(0,0,.060),l.shift(0,0,.060),0x601416);
            face(r,t,t.shift(0,0,.060),r.shift(0,0,.060),0x601416);
            // Rolled edges and worn iron studs securing the cross to the black underplate.
            for (int side : new int[]{-1,1}) {
                Point corner = side==-1 ? l : r, base = side==-1 ? s : t;
                Point lip = corner.shift(side*.018*cos(a),side*.018*sin(a),.061);
                Point foot = base.shift(side*.009*cos(a),side*.009*sin(a),.061);
                face(corner,lip,foot,base,0x806758);
                Point stud = polar(a,len-.058,.079);
                bolt(stud.shift(side*end*.54*cos(a),-.225+side*end*.54*sin(a),.078),.019,STEEL);
            }
        }
    }
}
