import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import javax.imageio.ImageIO;
import static java.lang.Math.*;

/**
 * Run java tools/BakeRelics.java path/to/relics.png to rebuild the shield materials.
 * Left to right: lathe cut, painted oak, rolled plate. Relief and fittings live in BackGearMeshes.
 */
public final class BakeRelics {
    private static final int SIZE = 384;
    private static final Random RAND = new Random(55342);

    private static int grey(double n) {
        return 0x010101 * max(0, min(255, (int) n));
    }

    private static void polygon(Graphics2D g, int color, int... xy) {
        Path2D p = new Path2D.Float();
        p.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i+1]);
        p.closePath();
        g.setColor(new Color(color));
        g.fill(p);
    }

    // Stencil in a 500-unit field. Keep the ears, muzzle and torn hackles readable at player scale.
    private static BufferedImage wolf() {
        var mask = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        var g = mask.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(SIZE/500., SIZE/500.);
        polygon(g, 0xffffff,
            64,191, 74,162, 134,163, 159,150, 178,124, 211,121, 260,69, 252,119,
            314,63, 307,127, 347,124, 333,139, 384,144, 355,155, 415,182, 378,181,
            449,233, 388,215, 446,282, 388,257, 425,329, 357,288, 381,363, 323,331,
            335,395, 287,355, 269,435, 222,387, 207,404, 199,366, 149,370, 168,341,
            104,330, 160,301, 204,243, 163,251, 129,276, 96,239, 117,251, 152,216,
            189,202, 132,203, 107,223, 101,205, 87,215);
        polygon(g,0,66,164,103,166,86,188,64,186);
        polygon(g,0,145,167,210,138,178,171,149,175,168,163);
        polygon(g,0,245,143,296,88,279,130,259,146,265,131);
        polygon(g,0,259,177,310,149,294,173,350,169,322,181,383,211,313,196,327,211,266,197,288,182);
        polygon(g,0,211,180,185,203,224,198,195,230,254,207,238,200,248,184,217,194);
        polygon(g,0,209,272,264,224,245,258,283,248,239,281,246,305,226,294,164,326);
        polygon(g,0,275,216,360,235,326,237,366,280,315,256,334,292,280,260,307,250);
        polygon(g,0,200,355,254,305,252,282,301,318,269,309,288,357,260,338,254,389,235,344);
        polygon(g,0,106,210,141,189,193,192,134,199);
        g.dispose();
        return mask;
    }

    private static double grain(int i, int j) {
        int n = i*106123 + j*2368139;
        n = (n ^ (n >>> 15)) * 0x1b873593;
        return ((n ^ (n >>> 14)) & 65535) / 32768. - 1;
    }

    private static double noise(double x, double y) {
        int i = (int) floor(x), j = (int) floor(y);
        double fx=x-i, fy=y-j;
        return (grain(i,j)*(1-fx)+grain(i+1,j)*fx)*(1-fy)
             + (grain(i,j+1)*(1-fx)+grain(i+1,j+1)*fx)*fy;
    }

    private static void metal(BufferedImage tile, boolean radial) {
        for (int y=0;y<SIZE;y++) for (int x=0;x<SIZE;x++) {
            double u=x-SIZE*.5, v=y-SIZE*.5, r=hypot(u,v);
            double lathe=radial ? sin(r*3.4)+noise(r*1.6,0) : noise(x*.04,y*1.35);
            double variation=13*noise(x*.026,y*.026)+12*noise(x*.12,y*.12);
            double finish=184+variation+lathe*11+RAND.nextGaussian()*9;
            tile.setRGB(x,y,grey(finish));
        }
    }

    private static void timber(BufferedImage tile) {
        var mask=wolf();
        for (int y=0;y<SIZE;y++) for (int x=0;x<SIZE;x++) {
            double seam=(x+22)%43;
            double flow=x+noise(x*.033,y*.017)*2.1+noise(x*.016,y*.033);
            double v=43+16*noise(x*.03,y*.04)+grain((x+22)/43,5)*11
                +16*noise(flow*.55,y*.016)+10*noise(flow*.3,y*.1)+RAND.nextGaussian()*5;
            double paint=(mask.getRGB(x,y)&255)/255.;
            double flake=noise(x*.075,y*.075)*.44+noise(x*.31,y*.32)*.36+RAND.nextDouble()*.35;
            if (flake<.72) v+=paint*(151+noise(flow*.42,y*.023)*21);
            if (seam<1) v*=.17;
            else if (seam<2) v*=.68;
            else if (seam>41) v+=28;
            double shadow=min(1., max(.35, (SIZE*.455-hypot(x-SIZE*.5,y-SIZE*.5))/13));
            v*=shadow;
            tile.setRGB(x,y,new Color(grey(v*1.035)&255,grey(v*.995)&255,grey(v*.91)&255).getRGB());
        }
    }

    private static void scuffs(BufferedImage tile, int count) {
        var g = tile.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int i=0;i<count;i++) {
            double a=RAND.nextDouble()*PI;
            int x=RAND.nextInt(SIZE), y=RAND.nextInt(SIZE);
            double len=RAND.nextDouble();
            len=3+len*len*len*len*78;
            int dx=(int)(cos(a)*len), dy=(int)(sin(a)*len);
            int n=RAND.nextInt(3)+1;
            for (int j=0;j<n;j++) {
                x+=RAND.nextInt(6); y+=RAND.nextInt(5);
                g.setStroke(new BasicStroke(.45f+RAND.nextFloat()*1.25f));
                g.setColor(new Color(28,24,17,45+RAND.nextInt(135)));
                g.drawLine(x,y,x+dx,y+dy);
                g.setColor(new Color(252,248,234,35+RAND.nextInt(85)));
                g.drawLine(x,y+1,x+dx,y+dy+1);
                dx=(int)(dx*.68); dy=(int)(dy*.68);
            }
        }
        g.dispose();
    }

    public static void main(String[] args) throws Exception {
        BufferedImage atlas=new BufferedImage(3*SIZE,SIZE,BufferedImage.TYPE_INT_RGB);
        for (int i=0;i<3;i++) {
            var tile=atlas.getSubimage(i*SIZE,0,SIZE,SIZE);
            if(i==1) timber(tile); else metal(tile,i==0);
            scuffs(tile, i==0 ? 105 : i==1 ? 65 : 230);
        }
        ImageIO.write(atlas,"png",new File(args[0]));
    }
}
