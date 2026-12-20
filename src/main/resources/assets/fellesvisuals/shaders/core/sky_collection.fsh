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
    float edge=min(min(p.x,1.-p.x),min(p.y,1.-p.y)*1.6);
    float aa=clamp(fwidth(p.x)+fwidth(p.y),.004,.045)*.55;
    float x=abs(xy.x);
    float hem=(p.y-.91)*1.6+.41*x;
    float r=length(xy);
    float orbit=line(r-.405,.004,aa)*smoothstep(.18,.36,abs(xy.y));
    float ray=line(xy.y+.48+.40*x,.006,aa);
    float bead=line(abs(x-.27)+abs(hem+.12)*.77-.055,.009,aa);
    float crest=look%3==0 ? ray : look%3==1 ? bead : line(r-.376,.004,aa)*smoothstep(.21,.34,abs(xy.y));
    float braid=crest+line(edge-.032,.009,aa)+.67*line(edge-.065,.004,aa)
               +line(hem,.009,aa)+.72*line(hem+.053,.004,aa);
    float fillet=line(x+abs(hem)*.47-.069,.011,aa);
    float drop=1.-smoothstep(.0,.049,x+abs(hem)*.48);
    float shaft=line(x,.006,aa)*smoothstep(.35,.52,xy.y);
    float glint=.5+.5*cos(24.*xy.y-3.*time+4.*x);
    vec3 metal=mix(jewel,vec3(1.,.945,.83),.54+glint*.35);
    vec3 silk=vec3(.023,.018,.062)+jewel*.092;
    vec3 color=mix(silk,sky*1.30,1.-smoothstep(.35,.82,r));
    color=mix(color,silk,.68*smoothstep(-.12,.005,hem));
    color=mix(color,metal,clamp(braid+orbit*.74+fillet+shaft,0.,1.));
    color+=jewel*drop*(1.4+.42*glint);
    return edge<0. ? silk*1.4 : color;
}

void main() {
    int look=material.x-31, part=material.y;
    float t=GameTime*1200.;
    vec2 uv=texCoord0;
    vec3 tint=vertexColor.rgb;
    vec3 color;
    float pulse=.5+.5*sin(uv.y*8.-t*2.7+float(look));
    if(part==5) {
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
        color+=tint*(.27*edge+.41*marks*(.35+.65*shine));
    } else if(part==1) {
        // Diamond-section ribs. The crest and a pair of narrow wires catch the light.
        float x=abs(uv.y);
        float w=clamp(fwidth(x),.045,.38);
        float wire=line(x-.66,.048,w);
        float ridge=line(x,.105,w);
        float spec=.5+.5*cos(9.*uv.x-4.*t);
        color=vec3(.032,.023,.052)+tint*(.15+.26*max(uv.y,0.)+.19*spec);
        color+=mix(tint,vec3(1.,.94,.83),.54)*(wire*.64+ridge*(.66+.48*spec));
    } else if(part==7) {
        color=tint*(.48+.38*uv.x+.28*pulse)+vec3(.18)*uv.y;
    } else if(part==6) {
        color=tint*(.57+.42*uv.x)+.16*pulse;
    } else if(part==2) {
        float edge=abs(uv.y-.5);
        color=tint*(.16+.86*smoothstep(.29,.43,edge))+.047;
    } else {
        float ridge=1.-abs(uv.x-uv.y);
        color=tint*(.32+.54*ridge+.19*pulse)+vec3(.28)*ridge*ridge;
        if(part==4) color+=tint*.32;
    }
    color*=.76+.24*lightMapColor.rgb;

    vec4 result = vec4(color, 1.0) * ColorModulator;
    fragColor = apply_fog(result, sphericalVertexDistance, cylindricalVertexDistance,
                          FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
