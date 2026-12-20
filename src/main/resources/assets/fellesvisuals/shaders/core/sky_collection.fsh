#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec4 lightMapColor;
layout(location = 4) in vec2 texCoord0;
layout(location = 5) in vec3 vertexNormal;
layout(location = 6) in vec3 vertexPosition;
layout(location = 7) flat in ivec2 material;
layout(location = 8) flat in vec3 lightDir0;
layout(location = 9) flat in vec3 lightDir1;
layout(location = 10) flat in vec3 orthoView;

layout(location = 0) out vec4 fragColor;

#define TAU 6.2831853

// A single filtered lookup per feather or cape pixel. Numbering follows SkyCollection.
const vec2 focus[18]=vec2[18](
    vec2(0.7300, 0.7556),
    vec2(0.5200, 0.4556),
    vec2(0.7300, 0.7556),
    vec2(0.5675, 0.5400),
    vec2(0.5225, 0.8081),
    vec2(0.6750, 0.3900),
    vec2(0.5000, 0.6000),
    vec2(0.7300, 0.7538),
    vec2(0.7300, 0.7556),
    vec2(0.7750, 0.5250),
    vec2(0.7300, 0.5475),
    vec2(0.4975, 0.4069),
    vec2(0.7175, 0.4537),
    vec2(0.7300, 0.7556),
    vec2(0.7300, 0.7556),
    vec2(0.7300, 0.7556),
    vec2(0.5000, 0.7219),
    vec2(0.7125, 0.6150)
);

vec3 scene(int look, vec2 uv) {
    int tile=look<18 ? look : (look<20 ? 3 : look-15);
    vec2 inset=vec2(.0020,.0025);
    vec2 packedUV=(vec2(tile%6,tile/6)+clamp(uv,inset,1.0-inset))/vec2(6,3);
    vec3 rgb=texture(Sampler0,packedUV).rgb;
    if(look==18) return mix(rgb,rgb.bgr,smoothstep(.0,.19,rgb.r-rgb.b));
    if(look==19) return vec3(max(rgb.r,rgb.b*.94),rgb.g*.57+rgb.g*rgb.g*rgb.g*.43,rgb.b*.61);
    if(look>19) return vec3(rgb.r*.94,rgb.g*.48+.4*rgb.g*rgb.g*rgb.g,rgb.b*.70+rgb.r*.31);
    return rgb;
}
float line(float dist,float width,float aa) { return 1.0-smoothstep(width-aa,width+aa,abs(dist)); }

vec3 tapestry(int look,vec2 uv,vec3 jewel,float time) {
    vec2 pixel=uv*vec2(64,32);
    vec2 p=vec2(pixel.x<11.5 ? (pixel.x-1.)*.1 : (22.-pixel.x)*.1,(pixel.y-1.)*.0625);
    int tile=look<18 ? look : (look<20 ? 3 : look-15);
    vec2 f=focus[tile];
    float scale=tile==17 ? .34 : tile==4 ? .88 : .69;
    vec2 xy=(p-vec2(.5,.46))*vec2(1.,1.60);
    vec2 q=f+xy*scale*vec2(1.0,1.33333);
    // Fold quiet clouds into the hem. Suppress the reflected planet beneath the clasp.
    float fall=smoothstep(.87,1.04,q.y);
    q.y=1.-abs(1.-abs(q.y));
    q.x+=fall*(.28-q.x)*.85;
    vec3 sky=scene(look,q);
float aa=clamp(.65*max(fwidth(p.x),fwidth(p.y)*1.6),.002,.048);
    float x=abs(xy.x), y=p.y*1.6, side=.5-x;
    float rim=min(side,min(y,1.6-y));
    float sweep=.5+.5*cos(10.*x+7.*y-time*1.9);
    float glint=sweep*sweep; glint*=glint;
    vec3 silk=vec3(.014,.011,.043)+jewel*.062;
    vec3 gilt=mix(jewel,vec3(1.,.92,.74),.60);
    vec3 metal=mix(gilt*.86,mix(gilt,vec3(1.),.66),.30+.7*glint);
    // Gather the corners into a pointed frame, supporting the sky at the centre.
    float falloff=smoothstep(.22,.72,length(xy));
    float rise=look%3==0 ? .58*x : look%3==1 ? .86*x*x+.16*x : .33*x+.14*abs(x-.24);
    float hem=(1.475-y)-rise;
    float neck=y-.115+.22*x;
    float outer=min(min(side-.061,neck),hem);
    float inner=min(outer-.038,min(side+.55*hem-.19,side+.7*neck-.143));
    float lining=1.-smoothstep(-.04,.04,inner);
    vec3 color=mix(sky*1.22,silk,falloff*.54);
    color=mix(color,silk+sky*.115,lining);
    // Raised welt, fine inner thread, alternating links and small inset stones.
    float wire=line(rim-.024,.014,aa)+line(outer,.010,aa)+.82*line(inner,.005,aa);
    float link=abs(fract((y-.056)*4.)-.5)*.25;
    float setting=abs(side-.063)+link*.52;
    float chain=line(setting-.036,.009,aa)*smoothstep(.13,.25,y)*(1.-smoothstep(1.13,1.22,y));
    float corners=abs(x-.356)+.67*abs(hem-.016);
    float inlay=line(corners-.062,.009,aa)+line(corners-.039,.004,aa);
    // The hem carries three hanging points, the central one set in a long cut stone.
    float mount=x+.53*abs(y-1.397);
    float claw=line(mount-.085,.011,aa)+line(mount-.064,.004,aa);
    float lace=abs(fract(x*6.6)-.5);
    float point=line(abs(hem+.046)+lace*.105-.054,.006,aa)*smoothstep(.09,.15,x);
    float tip=abs(x-.165)+.62*abs(hem-.066);
    float pendants=line(tip-.036,.006,aa)+line(x,.005,aa)*smoothstep(1.11,1.26,y);
    float arc=length(xy)-.391;
    float orbit=line(arc,.005,aa)*smoothstep(.178,.32,abs(xy.y));
    float crest=line(x+.57*abs(y-.122)-.057,.008,aa);
    float edge=max(max(wire,chain),max(crest,max(inlay,max(claw,point))));
    float filigree=max(edge,max(.76*pendants,.77*orbit));
    color=mix(color,metal,clamp(filigree,0.,1.));
    float fillet=line(rim-.016,.004,aa);
    color+=fillet*.17*vec3(1.,.98,.93);
    float gems=max(1.-smoothstep(.036-aa,.036+aa,mount),1.-smoothstep(.024-aa,.024+aa,corners));
    gems=max(gems,1.-smoothstep(.016-aa,.016+aa,tip));
    color=mix(color,jewel*(.77+.95*glint)+.52*(1.-smoothstep(0.,.021,mount)),gems);
    return rim<0. ? silk*1.35 : color;
}

vec3 silkBand(int look,int motif,vec2 uv,vec3 tint,float t) {
    float x=abs(fract(uv.x+.5)-.5), y=abs(uv.y-.5);
    float aa=clamp(fwidth(uv.y)*.64,.009,.12);
    vec3 fabric=scene(look,vec2(.31+x,.49+.23*uv.y));
    vec3 ink=vec3(.022,.014,.044)+tint*.072;
    float light=.5+.5*cos(x*21.-t*2.7+uv.y*3.);
    vec3 thread=mix(tint,vec3(1.,.92,.79),.63)*(.78+.36*light);
    float fold=vertexColor.a;
    vec3 base=ink+fabric*.77+tint*(.08+.21*light);
    float piping=line(y-.42,.033,aa)+.55*line(y-.32,.012,aa);
    vec2 d=vec2(x*4.25,y);
    float lozenge=d.x+.74*d.y;
    float repeatX=abs(fract(x*6.)-.5);
    float stitch=line(repeatX*.52+y-.26,.026,aa);
    float medallion=motif==0 ? length(d)-.229 : motif==1 ? lozenge-.223 :
        motif==2 ? max(d.x*.88,d.y)-.186 : length(d*vec2(.75,1.))-.20;
    float ray=line(y+d.x*.52-.31,.021,aa);
    float star=1.-smoothstep(.112-aa,.112+aa,min(d.x,d.y)*2.1+max(d.x,d.y)*.42);
    base=mix(base,ink,1.-smoothstep(.21,.32,medallion+.20));
    base=mix(base,thread,clamp(piping+ray+line(medallion,.026,aa)+.5*stitch*smoothstep(.06,.12,x),0.,1.));
    return mix(base,tint*1.17+.28,star)*(.30+.70*fold);
}

vec3 relic(int tile,int part,vec2 uv,vec3 metal,float t) {
    float angle=uv.x+.58*uv.y;
    float flash=1.-smoothstep(.0,.145,abs(fract(t*.153)*3.2-.7-angle));
    if(part==10) {
        vec2 st=(vec2(float(tile),0.)+clamp(uv,.002,.998))/vec2(5.,1.);
        vec3 crest=texture(Sampler0,st).rgb;
        float high=smoothstep(.50,.96,max(crest.g,crest.r));
        return crest*(.89+.14*(1.-uv.y)) + high*(.073+.25*flash);
    }
    float polish=.5+.5*cos(uv.x*13.-uv.y*9.+t*.72);
    return metal*(.73+.27*polish+flash*.42)+(part==12 ? metal*.38 : vec3(.035)*polish);
}

void main() {
    int look=material.x-31, part=material.y;
    float t=GameTime*1200.;
    vec2 uv=texCoord0;
    vec3 tint=vertexColor.rgb;
    vec3 color;
    float pulse=.5+.5*sin(uv.y*8.-t*2.7+float(look));
    if(part>=20) {
        color=silkBand(look,part-20,uv,tint,t);
    } else if(part>=10) {
        color=relic(material.x,part,uv,tint,t);
    } else if(part==5) {
        color=tapestry(look,uv,tint,t);
    } else if(part==0) {
        // Original BAT rest coordinates, with the hub at (.13,.015). The artwork
        // bends with the panel as it flaps. No per-frame projection or extra mesh.
        int tile=look<18 ? look : (look<20 ? 3 : look-15);
        vec2 p=uv-vec2(.548,.123);
        vec2 q=focus[tile]+p*vec2(1.0,1.33333)*(tile==17 ? .96 : 1.65);
        float r=length(p);
        vec2 gas=vec2(.42,.34)+p*vec2(.84,1.05);
        float inside=1.-smoothstep(.20,.29,r);
        inside*=1.-smoothstep(.87,1.04,q.y);
        vec2 st=mix(gas,q,inside);
        vec3 pigment=scene(look,st);
        float edge=1.-vertexColor.a;
        float width=clamp(fwidth(r),.001,.014);
        float orbit=line(r-.18,.002,width);
        float arch=line(abs(p.y+p.x*.30)-.154,.002,width);
        float comet=line(p.y-.09+p.x*.43,.002,width);
        float marks=(look%3==0 ? orbit : look%3==1 ? arch : comet);
        float shine=.5+.5*cos(17.*uv.x-4.*t+uv.y*6.);
        vec3 dim=vec3(.035,.015,.066)+tint*.073;
        color=pigment*(1.17+.12*shine)+dim;
        color=mix(color,dim,.57*edge);
        color+=tint*(.26*edge+.46*marks*(.35+.65*shine));
        float w=clamp(fwidth(edge)*.65,.02,.28);
        float thread=line(edge-.62,.037,w)+.55*line(edge-.83,.023,w);
        color=mix(color,mix(tint,vec3(1.,.93,.78),.54),thread*(.53+.33*shine));
    } else if(part==1) {
        // Diamond-section ribs. The crest and a pair of narrow wires catch the light.
        float x=abs(uv.y);
        float w=clamp(fwidth(x),.045,.38);
        float wire=line(x-.66,.048,w);
        float ridge=line(x,.105,w);
        float spec=.5+.5*cos(9.*uv.x-4.*t);
        color=vec3(.032,.023,.052)+tint*(.15+.26*max(uv.y,0.)+.19*spec);
        color+=mix(tint,vec3(1.,.94,.83),.54)*(wire*.64+ridge*(.66+.48*spec));
    } else if(part==3) {
        float e=abs(uv.y-.5);
        float w=clamp(fwidth(uv.y)*.6,.02,.20);
        float crossStitch=abs(fract(uv.x*12.)-.5)+.57*e;
        vec3 braid=mix(tint,vec3(1.,.94,.76),.56);
        color=vec3(.026,.015,.04)+tint*(.13+.28*pulse);
        color=mix(color,braid,clamp(line(e-.388,.055,w)+.56*line(crossStitch-.27,.047,w),0.,1.));
    } else {
        float gem=abs(uv.x)*11.+abs(uv.y-.5)*.86;
        color=tint*(.19+.23*pulse)+tint*(1.-smoothstep(.18,.28,gem));
        color+=vec3(.57)*line(gem-.36,.048,.077);
    }
    color*=.76+.24*lightMapColor.rgb;

    vec4 result = vec4(color, 1.0) * ColorModulator;
    fragColor = apply_fog(result, sphericalVertexDistance, cylindricalVertexDistance,
                          FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
