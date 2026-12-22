#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 screenPosition;
layout(location = 0) out vec4 fragColor;
layout(std140) uniform SkyData {
    mat4 InverseViewProjection;
    vec4 Clock;       // integrated animation seconds, sun angle, rainfall, atmosphere
    vec4 Settings;    // exposure, enabled cloud coverage, detail tier, cloud steps
    vec4 Screen;      // internal render resolution, vanilla star brightness, linear supersampling scale
    vec4 BiomeSky;    // vanilla sky colour, aurora palette index
    vec4 Celestial;   // moon angle, moon phase, star rotation, moon visible (1) or hidden (0)
    vec4 FogColor;    // fog colour rgb, style colour saturation
    vec4 Weather;     // rain, thunder, lightning bolt seed, style hue shift (turns)
    vec4 Lightning;   // bolt direction (cloud-base point) xyz, flash intensity
    vec4 Atmos;       // sky through rain mist (0..1), wind travel xz, wind strength
    vec4 Ambient;     // sky hidden in biome/cave fog (0..1), storm cloud depth, World Colours horizon haze, reserved
    vec4 Stars;       // density, brightness, colour variation, twinkle strength
    vec4 Meteors;     // shooting stars per minute, length (radians), speed (radians/s), colour preset
    vec4 Deck;        // local snowfall, wind heading xz, blizzard strength
    // The worn colour preset of a recolourable sky (SkyPalette), as on-screen RGB. The w's are its shape numbers,
    // and PaletteHorizon.w its flags: 1 repaint, 2 eclipse ring, 4 inferno eye, 8 flare, 16 muted world.
    vec4 PaletteCore;
    vec4 PaletteGlow;
    vec4 PaletteAccent;
    vec4 PaletteDeep;
    vec4 PaletteHorizon;
    vec4 PaletteCloud; // a second gas colour
#ifdef SHARED_PROJECTION
    vec4 ProjectionInfo;
#endif
};

bool reflectedProjection() {
#ifdef SHARED_PROJECTION
    return ProjectionInfo.x > 0.5;
#elif defined(PLANAR_REFLECTION)
    return true;
#else
    return false;
#endif
}
#ifdef SKY_ART
uniform sampler2D SkyArtwork;
#endif
uniform sampler2D SkyNoise; // baked cloud noise: billows, detail, strands, drift (tools/sky_noise.py)
#ifdef CLOUD_CACHE_READ
uniform sampler2D CloudCache; // premultiplied linear cloud light and aurora across the upper hemisphere
#endif

// Everything below is lit in linear HDR and graded once with a filmic (ACES) curve at the end.
const float PI = 3.14159265359;
const float MOON_RADIUS = 0.022; // Twice the original 0.011 angular radius.
const float SUN_RADIUS = 0.0105;
const mat3 OCTAVE_ROTATION = mat3(0.00,0.80,0.60, -0.80,0.36,-0.48, -0.60,-0.48,0.64);
// Deep-sky directions live in the rotating star frame, so they rise and set with the stars.
const vec3 GALACTIC_CENTER = normalize(vec3(0.22,-0.36,0.91));
const vec3 GALACTIC_POLE = normalize(cross(GALACTIC_CENTER,normalize(vec3(0.16,-1.0,0.0))));
const vec3 GALAXY_CENTER = normalize(vec3(0.36,-0.60,0.71));

float square(float value) { return value*value; }
// Effective cloud coverage: the user's coverage, raised to a full storm deck by rain.
float gCoverage;
// 0..1 storm strength (eased rain), shared by the cloud and sky passes.
float gStorm;
// How much darker than the world's fog the sky is drawn under the horizon; the recolourable skies deepen downward.
float gFogShade=1.0;
// Per-direction star density scale: quieter styles thin the field and gather it into clusters.
float gStarScale=1.0;
// The 0x sky (Screen.w 0) is drawn at half size, so every star covers four times the area once stretched back up.
// It keeps a tenth of the stars instead: about as many lit pixels as the native sky, and far cheaper.
float starCount() { return Screen.w < 0.5 ? 0.1 : 1.0; }
// Aurora palette chosen by a picture sky (-1: the one picked in the settings).
int gAuroraPalette=-1;
// Cloud colours (display) of the painted sky being drawn, which tint its volumetric clouds.
vec3 gSceneLit=vec3(1.0), gSceneShade=vec3(0.0), gSceneRim=vec3(1.0);
// Screen-space ray derivatives for single-pass linear-light RGSS supersampling of high-frequency sky features.
vec3 gRdDx=vec3(0.0), gRdDy=vec3(0.0);

const vec2 RGSS4[4] = vec2[4](
    vec2(-0.125, -0.375), vec2(0.375, -0.125),
    vec2(-0.375,  0.125), vec2(0.125,  0.375)
);
const vec2 RGSS8[8] = vec2[8](
    vec2(-0.4375, -0.1875), vec2(-0.1875,  0.3125),
    vec2( 0.0625, -0.4375), vec2( 0.3125,  0.1875),
    vec2(-0.3125,  0.0625), vec2(-0.0625, -0.0625),
    vec2( 0.1875,  0.4375), vec2( 0.4375, -0.3125)
);

vec3 unpaint(vec3 display);

bool paletteFlag(int bit) { return (int(PaletteHorizon.w+0.5)&bit)!=0; }
// Without it, Eclipse and Singularity are drawn exactly as they shipped.
bool paletteOn() { return paletteFlag(1); }
// A palette colour as emitted linear light.
vec3 palLight(vec3 display) { return pow(display,vec3(2.2)); }

int skyStyle() {
#ifdef SKY_STYLE
    return SKY_STYLE;
#else
    return int(Clock.w+0.5);
#endif
}


float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

vec3 hash33(vec3 p) {
    return vec3(hash13(p),hash13(p+vec3(17.13,31.71,9.2)),hash13(p+vec3(61.7,2.8,43.1)));
}

float noise3(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f*f*f*(f*(f*6.0-15.0)+10.0);
    return mix(mix(mix(hash13(i),hash13(i+vec3(1,0,0)),f.x),
                   mix(hash13(i+vec3(0,1,0)),hash13(i+vec3(1,1,0)),f.x),f.y),
               mix(mix(hash13(i+vec3(0,0,1)),hash13(i+vec3(1,0,1)),f.x),
                   mix(hash13(i+vec3(0,1,1)),hash13(i+vec3(1,1,1)),f.x),f.y),f.z);
}

int detailOctaves() { return 4 + int(Settings.z) + (Settings.z > 2.5 ? 1 : 0); }

float fbm(vec3 p, int count, float footprint) {
    float value = 0.0, amplitude = 0.51, frequency = 1.0;
    for (int i=0; i<9; ++i) {
        if (i >= count) break;
        // Filter frequencies smaller than a screen pixel instead of creating glitter/aliasing.
        float ff = footprint*frequency;
        if (ff >= 0.65) {
            // Remaining octaves all have bandwidth == 0 and contribute amplitude * 0.5 each (geometric ratio 0.49).
            value += 0.5 * amplitude * (1.0 - pow(0.49, float(count - i))) / 0.51;
            break;
        }
        float bandwidth = 1.0-smoothstep(0.22,0.65,ff);
        value += amplitude*mix(0.5,noise3(p),bandwidth);
        p = OCTAVE_ROTATION*p*2.04 + vec3(13.1,7.7,19.3);
        frequency *= 2.04;
        amplitude *= 0.49;
    }
    return value;
}

float henyeyGreenstein(float mu, float g) {
    float g2 = g*g;
    return (1.0-g2)/(4.0*PI*pow(max(1.0+g2-2.0*g*mu,1e-4),1.5));
}

vec3 starFrame(vec3 rd) {
    float c = cos(Celestial.z), s = sin(Celestial.z);
    return vec3(rd.x*c-rd.y*s, rd.x*s+rd.y*c, rd.z);
}

// ---------------------------------------------------------------- atmosphere

vec3 styleTint(vec3 c);

vec3 atmosphere(vec3 rd, vec3 sun, float day, float moonUp) {
    float y = max(rd.y+0.015,0.0);
    float horizon = exp(-y*5.0);
    float mu = dot(rd,sun);
    vec2 flatRay = normalize(rd.xz+vec2(1e-5,0.0)), flatSun = normalize(sun.xz+vec2(1e-5,0.0));
    float towardSun = clamp(dot(flatRay,flatSun)*0.5+0.5,0.0,1.0);

    // Day: deep zenith, pale luminous horizon, forward-scattering haze around the sun.
    vec3 biome = max(BiomeSky.rgb,vec3(0.0));
    vec3 dayZenith = vec3(0.022,0.088,0.35);
    vec3 dayHorizon = mix(vec3(0.42,0.57,0.78),biome*biome*0.75,0.18);
    bool sakura = skyStyle()==6;
    if (sakura) {
        // Spring colours are atmospheric gradients, so disabling clouds leaves a clean pastel sky.
        // A soft spring blue overhead easing into a pink horizon; the lilac only where the two meet.
        dayZenith = vec3(0.062,0.118,0.265);
        dayHorizon = vec3(0.64,0.38,0.40);
    }
    float lowSun = 1.0-smoothstep(0.0,0.42,sun.y);
    vec3 dayColor = mix(dayZenith,dayHorizon,pow(horizon,1.3));
    bool natural = skyStyle()==0;
    if (natural) {
        // Layers of air rather than one gradient: deep overhead, a clear turquoise band, pale haze, warmth at the very edge.
        dayColor = mix(vec3(0.014,0.058,0.285),vec3(0.050,0.190,0.500),exp(-y*2.1));
        dayColor = mix(dayColor,mix(vec3(0.30,0.56,0.75),biome*biome,0.10),exp(-y*6.5));
        dayColor = mix(dayColor,vec3(0.96,0.87,0.76),exp(-y*24.0)*0.85);
    }
    // Haze scatters sunlight forward: white around a high sun, amber around a low one.
    vec3 hazeLight = mix(vec3(1.0,0.86,0.68),vec3(1.0,0.30,0.06),lowSun);
    dayColor += hazeLight*henyeyGreenstein(mu,0.78)*0.12*(0.35+0.65*horizon);
    // A broad veil of forward-scattered light: the sky is visibly brighter in the sun's half.
    dayColor += hazeLight*pow(max(mu,0.0),5.0)*0.07;
    dayColor *= 0.75+0.25*(1.0+mu*mu)*0.5;
    // Low sun: its light has crossed a long path of air, so blue is scattered out of it. The horizon warms
    // toward the sun, the zenith deepens, and the whole sky leans gold through the golden hour.
    float warmReach = 0.30+0.70*pow(towardSun,1.5);
    // (In linear light: the filmic curve lifts these to the peach, orange and gold they read as.)
    vec3 dusk = mix(vec3(0.030,0.062,0.22),vec3(0.20,0.10,0.21),exp(-y*3.0)*(0.5+0.5*warmReach));
    dusk = mix(dusk,vec3(0.74,0.21,0.040),exp(-y*7.5)*warmReach);
    dusk = mix(dusk,vec3(1.0,0.42,0.065),exp(-y*20.0)*warmReach*warmReach);
    if (sakura) dusk = mix(dusk,vec3(0.50,0.16,0.24),0.45);
    if (natural) {
        // Lilac overhead, mauve and rose through the middle, peach and gold along the horizon toward the sun.
        dusk = mix(vec3(0.042,0.050,0.235),vec3(0.300,0.140,0.420),exp(-y*2.6)*(0.55+0.45*warmReach));
        dusk = mix(dusk,vec3(0.860,0.290,0.300),exp(-y*6.0)*(0.35+0.65*warmReach));
        dusk = mix(dusk,vec3(1.0,0.520,0.190),exp(-y*20.0)*warmReach*warmReach);
    }
    dusk += hazeLight*(henyeyGreenstein(mu,0.78)*0.10+pow(max(mu,0.0),5.0)*0.10);
    dayColor = mix(dayColor,dusk,lowSun*0.92);

    // Night: near-black navy zenith, faint airglow hugging the horizon, a hint of moonlit blue.
    vec3 night = mix(vec3(0.0011,0.0019,0.0052),vec3(0.0034,0.0050,0.0088),pow(horizon,2.0));
    night += vec3(0.0018,0.0034,0.0022)*exp(-square((y-0.05)*11.0));
    night += vec3(0.0030,0.0050,0.0105)*moonUp*(0.3+0.7*horizon);
    if (natural) {
        // A moonlit blue night rather than black.
        night = mix(vec3(0.0042,0.0088,0.0340),vec3(0.0120,0.0270,0.0820),pow(horizon,1.6));
        night += vec3(0.0080,0.0180,0.0460)*moonUp*(0.4+0.6*horizon);
    }
    if (sakura) {
        night = mix(vec3(0.0024,0.0014,0.0066),vec3(0.010,0.0046,0.0090),pow(horizon,2.0));
        night += vec3(0.008,0.005,0.013)*moonUp*(0.3+0.7*horizon);
    }

    int themeStyle=skyStyle();
    if (themeStyle==7) {
        // The eclipse's only light on the world: a faint silver-blue band all round the horizon.
        night=mix(vec3(0.0016,0.0020,0.0042),vec3(0.016,0.021,0.032),pow(horizon,2.4));
        night+=vec3(0.010,0.014,0.022)*exp(-square((y-0.02)*16.0));
    }
    if (themeStyle==9) {
        // Lightning: a violet-navy storm night, brightest in a violet band along the horizon and the same violet
        // below it, so the sky reads all the way round. Recoloured with the veins by the hue setting.
        night=mix(vec3(0.0022,0.0016,0.0085),vec3(0.020,0.011,0.044),pow(horizon,1.7));
        night+=vec3(0.012,0.006,0.026)*exp(-square((y-0.03)*9.0));
        night=styleTint(night);
    }
    if (themeStyle==2) {
        // Deep navy overhead, midnight blue toward the horizon.
        night=mix(vec3(0.0009,0.0014,0.0046),vec3(0.0030,0.0044,0.0098),pow(horizon,2.0));
        night+=vec3(0.0010,0.0014,0.0030)*exp(-square((y-0.05)*11.0));
    }
    if (themeStyle==10) {
        // Cold, clear air: deep ice-blue overhead, a pale rose-lilac haze at the horizon, green airglow at night.
        dayZenith=vec3(0.040,0.100,0.250);
        dayHorizon=vec3(0.82,0.54,0.54);
        dayColor=mix(dayZenith,dayHorizon,pow(horizon,1.15));
        dayColor+=vec3(1.0,0.62,0.50)*henyeyGreenstein(mu,0.80)*0.16*(0.35+0.65*horizon);
        night+=vec3(0.0006,0.0030,0.0024)*exp(-square((y-0.14)*5.0));
    }
    if (themeStyle==8) {
        // Golden hour: honey gold at the horizon, soft peach and amber above it, a muted blue overhead.
        // Toward the sun the warm layers climb higher; opposite it the sky stays cooler.
        float warmReach=0.55+0.45*towardSun;
        vec3 blue=vec3(0.050,0.085,0.21), peach=vec3(0.58,0.20,0.075), honey=vec3(1.05,0.42,0.05);
        dayColor=mix(blue,peach,clamp(exp(-y*(2.2-0.8*towardSun))*warmReach,0.0,1.0));
        dayColor=mix(dayColor,honey,clamp(exp(-y*6.0)*(0.45+0.55*towardSun),0.0,1.0));
        dayColor+=vec3(1.0,0.46,0.11)*(pow(max(mu,0.0),24.0)*0.55+henyeyGreenstein(mu,0.82)*0.05);
        // A thin warm haze sitting on the horizon gives distant land its depth.
        dayColor=mix(dayColor,vec3(0.90,0.40,0.10),exp(-y*22.0)*0.35);
    }
    vec3 color = mix(night,dayColor,day);

    // Twilight: amber horizon toward the sun, rose and violet above it, the pink Belt of Venus
    // over the blue-grey earth shadow opposite, and a deep blue hour after sunset.
    float twilight = exp(-square(sun.y*4.2));
    float low = exp(-y*11.0), mid = exp(-y*3.2);
    vec3 glow = vec3(1.0,0.36,0.08)*low*pow(towardSun,2.2)*0.62;
    glow += vec3(1.0,0.58,0.16)*exp(-y*20.0)*pow(towardSun,7.0)*0.45;
    glow += vec3(0.95,0.42,0.30)*mid*pow(towardSun,1.4)*0.10*(1.0-low);
    glow += vec3(0.42,0.24,0.42)*exp(-y*1.6)*0.05;
    float awayFromSun = 1.0-towardSun;
    // The Belt of Venus rises as the sun sinks, with the slate-blue earth shadow climbing underneath it.
    float shadowTop = 0.03+0.55*clamp(-sun.y,0.0,0.2);
    float antiSolar = pow(awayFromSun,1.5)*smoothstep(-0.20,-0.02,sun.y)*(1.0-smoothstep(0.02,0.16,sun.y));
    glow += vec3(0.78,0.36,0.46)*exp(-square((y-shadowTop-0.07)*9.0))*antiSolar*0.16;
    float twilightGain = themeStyle==8 ? 0.35 : themeStyle==7 || themeStyle==11 ? 0.0 : 1.0;
    color *= 1.0-0.45*(1.0-smoothstep(shadowTop-0.03,shadowTop+0.05,y))*antiSolar*twilight*twilightGain;
    color += glow*twilight*smoothstep(-0.22,-0.04,sun.y)*twilightGain;
    color += vec3(0.010,0.022,0.075)*exp(-square((sun.y+0.1)*7.0))*(1.0-day)*(0.5+0.5*(1.0-horizon));
    return max(color,vec3(0.0));
}

// ---------------------------------------------------------------- stars

vec3 starColor(float t) {
    vec3 blue=vec3(0.62,0.74,1.0), white=vec3(1.0,0.97,0.93), gold=vec3(1.0,0.83,0.58), ember=vec3(1.0,0.62,0.40);
    return t<0.35 ? mix(blue,white,t/0.35) : t<0.8 ? mix(white,gold,(t-0.35)/0.45) : mix(gold,ember,(t-0.8)/0.2);
}

// Stars are far smaller than a pixel. Each one is drawn as an energy-normalised Gaussian about 0.5 px
// wide, and the 2x2 nearest cells are evaluated, so a star keeps the same total light wherever it falls
// between pixels. Without this, the slowly rotating sky and camera motion make every star blink.
vec3 starLayer(vec2 uv, vec2 footprint, float face, float scale, float density, float flux, float time, float salt) {
    vec2 grid=uv*scale;
    vec2 pixel=max(footprint*scale,vec2(1e-4));
    vec2 inverseSpread=1.0/(pixel*pixel*0.26);
    vec2 origin=floor(grid-0.5);
    vec3 light=vec3(0.0);
    for (int j=0; j<2; ++j) {
        for (int i=0; i<2; ++i) {
            vec2 cell=origin+vec2(float(i),float(j));
            // hash33(p).x is hash13(p): decide from that alone, and only hash the other two for the few cells that pass.
            vec3 hp=vec3(cell,face*57.3+salt);
            float sx=hash13(hp);
            if (sx>density*Stars.x*gStarScale*starCount()) continue;
            vec3 seed=vec3(sx,hash13(hp+vec3(17.13,31.71,9.2)),hash13(hp+vec3(61.7,2.8,43.1)));
            vec2 delta=grid-(cell+0.2+seed.yz*0.6);
            float energy=exp(-0.5*dot(delta*delta,inverseSpread));
            float magnitude=pow(hash13(vec3(cell,salt+3.7)),16.0);
            // Twinkle: a slow shimmer by default; stronger settings add faster scintillation.
            float shimmer=sin(time*(0.35+seed.z*0.4)+seed.y*90.0)*0.6+sin(time*(2.1+seed.y*1.7)+seed.z*40.0)*0.4;
            float twinkle=1.0+0.2*Stars.w*shimmer;
            // Faint stars read as near-white; only bright ones show clear colour.
            vec3 white=vec3(0.88,0.91,1.0);
            vec3 tint=white+(starColor(seed.z)-white)*(0.25+0.75*smoothstep(0.02,0.4,magnitude))*Stars.z;
            light+=tint*energy*(0.004+magnitude*1.6)*twinkle;
        }
    }
    // 1/(2*pi*0.26): the peak of a unit-energy Gaussian sampled on the pixel grid.
    return light*0.6121*flux;
}

vec3 starChart(vec2 uv, vec2 footprint, float face, float time, float band) {
    vec3 field=starLayer(uv,footprint,face,110.0,0.075,1.9,time,0.0);
    field+=starLayer(uv,footprint,face,170.0,0.07+band*0.35,0.4,time,109.0);
    if (Settings.z>1.5) field+=starLayer(uv,footprint,face,250.0,0.06+band*0.5,0.22,time,281.0);
    // Rare bright stars with a soft halo and faint diffraction spikes (shapes many pixels wide: stable).
    // Neighbouring cells also contribute, so halos do not end at a cell's edge.
    vec2 grid=uv*34.0, origin=floor(grid-0.5);
    float rare=0.9965-0.002*(Stars.x*min(gStarScale*1.4,1.0)-1.0);
    rare=1.0-(1.0-rare)*starCount();
    for (int j=0; j<2; ++j) {
        for (int i=0; i<2; ++i) {
            vec2 cell=origin+vec2(float(i),float(j));
            vec3 hp=vec3(cell,face*31.0+517.0);
            float sx=hash13(hp);
            if (sx<=rare) continue;
            vec3 seed=vec3(sx,hash13(hp+vec3(17.13,31.71,9.2)),hash13(hp+vec3(61.7,2.8,43.1)));
            vec2 d=grid-(cell+0.3+seed.yz*0.4);
            vec2 px=d/max(footprint*34.0,vec2(0.0001));
            float core=exp(-0.5*dot(px,px)/0.26)*0.6121;
            float halo=exp(-length(px)*0.55)*0.035;
            float spikes=(exp(-abs(px.x)*3.0-abs(px.y)*0.45)+exp(-abs(px.y)*3.0-abs(px.x)*0.45))*0.035;
            vec3 bigTint=vec3(1.0)+(starColor(seed.z)-vec3(1.0))*min(Stars.z,1.6);
            field+=max(bigTint,vec3(0.0))*(core*2.4+halo+spikes)*smoothstep(rare,0.9995,seed.x);
        }
    }
    return field;
}

// Measure the three charts once, before shifting the ray by subpixel derivatives.
// Only reflections render to a physically scaled target. In the native sky fwidth
// already spans a display pixel at every sampling level.
mat3x2 starFootprint(vec3 s) {
    vec3 a=max(abs(s),vec3(0.35));
    mat3x2 widths=mat3x2(fwidth(s.yz/a.x),fwidth(s.xz/a.y),fwidth(s.xy/a.z));
    if(reflectedProjection()) widths*=max(Screen.w,1.0);
    return widths;
}

vec3 stars(vec3 s, vec3 rd, float time, float band, mat3x2 widths) {
    int style=skyStyle();
    bool fullSphere=style>=18 || style==4 || style==9 || ((style==7 || style==11) && paletteOn());
    if ((!fullSphere && rd.y <= -0.02) || Stars.y <= 0.0) return vec3(0.0);
    // Overlapping, smoothly weighted projections cover the sphere. Selecting just the
    // largest axis used to switch to an unrelated star field along every cube edge;
    // fwidth across that UV jump also drew a bright/dark strip. Each chart and its
    // derivatives are now continuous, and it fades to zero before its axis can flip.
    vec3 a=abs(s);
    vec3 weights=smoothstep(vec3(0.35),vec3(0.9),a);
    // At half resolution keep a soft seam but avoid sampling three charts across broad regions.
    if (Screen.w < 0.5) {
        float dominant = max(a.x, max(a.y,a.z));
        weights *= smoothstep(vec3(dominant-0.12),vec3(dominant),a);
    }
    weights*=weights;
    weights/=weights.x+weights.y+weights.z;
    vec2 uvX=s.yz/max(a.x,0.35), uvY=s.xz/max(a.y,0.35), uvZ=s.xy/max(a.z,0.35);
    vec2 dx=widths[0], dy=widths[1], dz=widths[2];
    // Quiet night styles: fewer stars, gathered into loose clusters with genuinely dark sky between.
    float quiet=style==2 ? 0.42 : style==7 ? 0.55 : style==10 ? 0.85 : style==3 ? 0.7 : 1.0;
    if (quiet<0.99) {
        float clump=noise3(s*2.6+vec3(4.1,7.3,1.9))*0.65+noise3(s*6.1+vec3(9.2,2.7,5.5))*0.35;
        gStarScale=quiet*mix(0.25,1.75,smoothstep(0.32,0.72,clump))+band*0.9;
    }
    vec3 field=vec3(0.0);
    if (weights.x>0.0) field+=starChart(uvX,dx,s.x>0.0?0.0:1.0,time,band)*weights.x;
    if (weights.y>0.0) field+=starChart(uvY,dy,s.y>0.0?2.0:3.0,time,band)*weights.y;
    if (weights.z>0.0) field+=starChart(uvZ,dz,s.z>0.0?4.0:5.0,time,band)*weights.z;
    // Atmospheric extinction near the horizon (full-sphere cosmic skies keep crisp stars everywhere).
    float ext=fullSphere ? 1.0 : mix(0.25,1.0,smoothstep(-0.02,0.3,rd.y));
    return field*ext*Stars.y;
}

// ---------------------------------------------------------------- shooting stars

vec3 meteorColor(float preset) {
    int p=int(preset+0.5);
    if (p==1) return vec3(0.55,0.78,1.0);
    if (p==2) return vec3(1.0,0.78,0.42);
    if (p==3) return vec3(0.45,1.0,0.62);
    if (p==4) return vec3(1.0,0.55,0.82);
    if (p==5) return vec3(0.72,0.55,1.0);
    return vec3(0.92,0.95,1.0);
}

// A few independent "lanes"; each fires at random times at the chosen rate. A meteor runs along a
// great circle: a white-hot head with a tail that cools to the chosen colour and fades behind it.
vec3 meteors(vec3 rd, float time, float footprint) {
    // Cosmic keeps shooting stars a rare event rather than part of the scenery.
    float perMinute=Meteors.x*(skyStyle()==2 ? 0.4 : 1.0);
    float lengthRad=Meteors.y, speed=Meteors.z;
    if (perMinute<=0.001 || rd.y<-0.05) return vec3(0.0);
    vec3 light=vec3(0.0);
    float life=lengthRad/speed+0.6;
    for (int lane=0; lane<3; ++lane) {
        // Each lane fires about perMinute/3 times a minute, at jittered moments.
        float period=180.0/perMinute;
        float t=time+float(lane)*period*0.37;
        float slot=floor(t/period);
        vec3 r=hash33(vec3(slot,float(lane)*17.0,4.2));
        float start=slot*period+r.x*max(0.0,period-life);
        float age=t-start;
        if (age<0.0 || age>life) continue;
        // Start high in the sky, heading somewhere downward along the sky.
        float azimuth=r.y*6.2831853, elevation=0.45+r.z*0.65;
        vec3 origin=vec3(cos(azimuth)*cos(elevation),sin(elevation),sin(azimuth)*cos(elevation));
        vec3 r2=hash33(vec3(slot,float(lane),9.1));
        vec3 tangent=normalize(cross(origin,normalize(vec3(r2.x-0.5,0.0,r2.y-0.5))+vec3(0.0,0.001,0.0)));
        if (tangent.y>0.0) tangent=-tangent;
        vec3 normal=normalize(cross(origin,tangent));
        float along=atan(dot(rd,tangent),dot(rd,origin));
        float across=dot(rd,normal);
        float head=speed*min(age,lengthRad/speed+0.4);
        float behind=head-along;
        if (behind<-0.01 || behind>lengthRad*min(1.0,age*speed/lengthRad+0.15)) continue;
        float width=max(0.0009,footprint*0.9);
        float core=exp(-square(across/width));
        float tail=1.0-smoothstep(0.0,lengthRad,behind);
        float fade=smoothstep(0.0,0.15,age)*(1.0-smoothstep(life-0.5,life,age));
        vec3 tint=mix(meteorColor(Meteors.w),vec3(1.0),exp(-behind/max(lengthRad*0.08,0.004)));
        light+=tint*core*tail*tail*fade*2.2;
        light+=meteorColor(Meteors.w)*exp(-square(across/(width*6.0)))*tail*fade*0.08;
    }
    return light;
}

// ---------------------------------------------------------------- the star band of some painted skies

vec3 milkyWay(vec3 s, float footprint, out float band) {
    int octaves=detailOctaves();
    vec3 axis=cross(GALACTIC_POLE,GALACTIC_CENTER);
    float latitude=dot(s,GALACTIC_POLE);
    // Nothing of the band reaches this far from the galactic plane: most of the sky skips the noise entirely.
    float reach=1.0-smoothstep(0.50,0.62,abs(latitude));
    band=0.0;
    if (reach<=0.0) return vec3(0.0);
    float longitude=atan(dot(s,axis),dot(s,GALACTIC_CENTER));
    float core=exp(-longitude*longitude*1.8);
    // One broad band: away from the core it stays wide and soft instead of thinning into a bright streak.
    float width=0.085+0.085*core;
    float wander=(fbm(s*2.3+vec3(3,1,7),3,footprint*2.3)-0.5)*0.07;
    float b=latitude+wander;
    float profile=exp(-b*b/(2.0*width*width));
    float halo=exp(-b*b/(2.0*square(width*2.4)));
    // Unresolved star clouds: soft, granular starlight rather than coloured smoke.
    float clouds=fbm(s*9.0+vec3(5,9,2),octaves,footprint*9.0);
    float grain=fbm(s*38.0+vec3(1,4,8),max(3,octaves-1),footprint*38.0);
    float starClouds=pow(smoothstep(0.30,0.80,clouds*0.62+grain*0.38),1.4);
    // The Great Rift and scattered dark nebulae, eroded at the edges.
    // Integer harmonics meet at atan's -PI/+PI wrap; a fractional frequency left
    // an additional dust-lane seam on the far side of the Milky Way.
    float riftCenter=0.014*sin(longitude*2.0+0.6)+0.004*sin(longitude*3.0-0.8);
    float rift=exp(-square((latitude-riftCenter)/(width*0.42)));
    float dustLarge=fbm(s*5.5+vec3(11,3,5),octaves,footprint*5.5);
    float dustFine=fbm(s*18.0+vec3(7,13,2),max(3,octaves-1),footprint*18.0);
    // Depth: a faint far glow is dimmed only by the largest dust; the star clouds in front of it by every lane,
    // and the darkest filaments lie nearest, so you look into the galaxy rather than at a flat texture.
    float farDust=rift*smoothstep(0.38,0.62,dustLarge)*(0.6+0.5*core);
    float lanes=farDust+profile*smoothstep(0.52,0.74,dustLarge*0.55+dustFine*0.45)*0.75;
    float filaments=profile*smoothstep(0.62,0.80,dustFine)*0.6;
    float farTransmission=exp(-farDust*1.6);
    float transmission=exp(-(lanes+filaments)*3.4);
    band=profile*transmission;
    // Old, warm starlight in the core (pale gold), young blue-white arms, and a blue-violet glow behind them.
    vec3 tint=mix(vec3(0.56,0.68,1.0),vec3(1.0,0.86,0.68),clamp(core*core*1.1,0.0,1.0));
    vec3 glowTint=mix(vec3(0.16,0.28,0.85),vec3(0.50,0.32,0.86),smoothstep(0.35,0.70,dustLarge));
    glowTint=mix(glowTint,vec3(0.90,0.60,0.44),core*0.45);
    vec3 color=glowTint*halo*(0.35+0.9*core)*0.017*farTransmission;
    color+=tint*profile*(0.10+1.6*starClouds)*(0.5+1.6*core)*0.080*transmission;
    // Starlight reddens where it crosses thin dust, so the lanes have warm brown edges instead of grey ones.
    color*=mix(vec3(1.0),vec3(1.0,0.76,0.58),clamp((lanes+filaments)*0.6,0.0,0.5));
    // Faint emission knots along the arms: teal and violet, never pink.
    float emission=smoothstep(0.70,0.90,fbm(s*13.0+vec3(21,4,9),4,footprint*13.0))*profile;
    color+=mix(vec3(0.20,0.70,0.78),vec3(0.50,0.36,0.95),smoothstep(0.4,0.6,dustLarge))*emission*0.022*transmission;
    return color*reach;
}

// ---------------------------------------------------------------- Aurora

// Palette selected in the settings: lower edge, curtain body, crown.
void auroraPalette(out vec3 edge, out vec3 body, out vec3 crown) {
    int palette=gAuroraPalette>=0 ? gAuroraPalette : int(BiomeSky.w+0.5);
    if (palette==5) { edge=vec3(0.35,0.72,1.0); body=vec3(0.04,0.30,1.0); crown=vec3(0.10,0.10,0.85); }
    else if (palette==1) { edge=vec3(0.86,0.78,1.0); body=vec3(0.46,0.22,1.0); crown=vec3(0.22,0.08,0.55); }
    else if (palette==2) { edge=vec3(0.72,1.0,1.0); body=vec3(0.05,0.82,0.95); crown=vec3(0.12,0.28,0.95); }
    else if (palette==3) { edge=vec3(1.0,0.78,0.92); body=vec3(1.0,0.24,0.60); crown=vec3(0.45,0.10,0.62); }
    else if (palette==4) { edge=vec3(0.96,0.98,1.0); body=vec3(0.55,0.74,1.0); crown=vec3(0.32,0.36,0.92); }
    else { edge=vec3(0.62,1.0,0.82); body=vec3(0.10,1.0,0.46); crown=vec3(0.52,0.10,0.46); }
}

float noise2(vec2 p) {
    vec2 i=floor(p), f=fract(p);
    f=f*f*(3.0-2.0*f);
    return mix(mix(hash13(vec3(i,0.0)),hash13(vec3(i+vec2(1.0,0.0),0.0)),f.x),
               mix(hash13(vec3(i+vec2(0.0,1.0),0.0)),hash13(vec3(i+vec2(1.0,1.0),0.0)),f.x),f.y);
}

// The aurora seen from above: thin bright ribbons along the crests of a slowly folding field. x is along a ribbon.
float auroraLine(vec2 q, vec2 scale, vec2 shift, float fold, float width, float sampleWidth) {
    // Differentiate the same cubic interpolation as noise2. Four lattice values give both
    // the ribbon and its normal, including at cell boundaries where the derivative is zero.
    vec2 p=q*scale+shift, cell=floor(p), f=fract(p), u=f*f*(3.0-2.0*f);
    float a=hash13(vec3(cell,0)), b=hash13(vec3(cell+vec2(1,0),0));
    float c=hash13(vec3(cell+vec2(0,1),0)), d=hash13(vec3(cell+1.0,0));
    float n=mix(mix(a,b,u.x),mix(c,d,u.x),u.y);
    vec2 slope=6.0*f*(1.0-f)*scale*vec2(mix(b-a,d-c,u.y),mix(c-a,d-b,u.x));
    // Distance from the line where the field crosses its middle: the ribbon keeps one width wherever the field goes flat.
    float distanceToRibbon=abs(n-0.5+fold)/max(length(slope),0.05);
    // Integrate a ribbon across the altitude interval as well as the pixel footprint. Thin ribbons would
    // otherwise appear as separate horizontal shell slices, or require hundreds of samples to converge.
    float filtered=sqrt(width*width+sampleWidth*sampleWidth);
    return (exp(-square(distanceToRibbon/filtered))+0.05*exp(-distanceToRibbon/(filtered*3.0)))*width/filtered;
}

float auroraRibbons(vec2 q, float time, float sampleWidth) {
    float folds=(noise2(vec2(q.x*0.55+time*0.03,q.y*1.9-time*0.012))-0.5)*0.07;
    return auroraLine(q,vec2(0.15,0.70),vec2(time*0.007,-time*0.005),folds,0.062,sampleWidth)
         + auroraLine(q,vec2(0.22,1.15),vec2(31.0-time*0.006,17.0),folds*0.6,0.040,sampleWidth)*0.6;
}

// Volumetric aurora: the view ray climbs through shells of altitude, and at each one reads the ribbons in plan view.
// Because a ribbon stands vertically, its columns line up with the view and converge overhead into a corona.
vec3 aurora(vec3 rd, float time, float footprint) {
    if (rd.y<0.004) return vec3(0.0);
    vec3 edgeColor, bodyColor, crownColor;
    auroraPalette(edgeColor,bodyColor,crownColor);
    int samples=Settings.z>2.5 ? 40 : Settings.z>0.5 ? 32 : Settings.z<-0.5 ? 14 : 24;
    float bend=rd.y+0.14;
    vec3 light=vec3(0.0);
    for (int i=0; i<samples; ++i) {
        // The sky pass has no temporal accumulation. Random per-pixel shell offsets leave static grain;
        // deterministic midpoint samples keep curtains coherent when the camera moves.
        float f=(float(i)+0.5)/float(samples);
        // Samples crowd the bright lower hem.
        float hf=f*f*(0.45+0.55*f);
        float along=mix(1.0,3.6,hf)/bend;
        vec2 p=rd.xz*along;
        // The arc stands to the north (-z) and reaches overhead; it thins out toward the south.
        float north=1.0-smoothstep(-1.6,3.2,p.y);
        if (north<=0.001) continue;
        vec2 warp=vec2(noise2(p*0.32+vec2(time*0.011,4.0)),noise2(p*0.32+vec2(9.0,time*0.009)))-0.5;
        vec2 q=p+warp*3.4;
        float shellWidth=length(rd.xz)*2.6*(0.9*f+1.65*f*f)/bend/float(samples);
        float ribbon=auroraRibbons(q,time,max(footprint*along, shellWidth*1.4));
        if (ribbon<0.002) continue;
        // Each stretch of the ribbon reaches its own height: a sharp hem below, a long fade above.
        float reach=0.12+0.62*pow(noise2(vec2(q.x*0.9+time*0.016,q.y*0.8+3.0)),1.6);
        float hem=smoothstep(0.0,0.012,hf);
        float profile=hem*(exp(-hf/(reach*0.13))*1.5+exp(-hf/(reach*0.46))*0.62)*(1.0-smoothstep(0.82,1.0,hf));
        // Fine rays standing along the ribbon, averaged out where one would be thinner than a pixel.
        float rayScale=9.0;
        float rayCoord=q.x+(noise2(q*0.35)-0.5)*0.6;
        float rays=noise2(vec2(rayCoord*rayScale+time*0.09,time*0.025))*0.65
                  +noise2(vec2(rayCoord*23.0-time*0.13,3.0))*0.35;
        rays=mix(0.62,0.12+1.75*rays*rays,1.0-smoothstep(0.15,0.7,max(footprint*along,shellWidth)*rayScale));
        // Slow surges travel along the band; ripples run ahead of them.
        float surge=0.28+1.05*pow(noise2(vec2(q.x*0.13-time*0.035,time*0.017)),2.0)
            *(0.78+0.22*sin(q.x*3.1-time*0.42+q.y));
        vec3 hue=mix(edgeColor,bodyColor,smoothstep(0.0,0.10,hf));
        hue=mix(hue,mix(bodyColor,crownColor,0.45),smoothstep(0.16,0.42,hf));
        // Now and then the tall rays burn into a richer crown at the very top.
        float rare=smoothstep(0.55,0.82,noise2(vec2(q.x*0.19+40.0,time*0.006)));
        hue=mix(hue,crownColor*(1.0+0.6*rare),smoothstep(0.42,0.85,hf)*(0.55+0.45*rare));
        light+=hue*ribbon*profile*rays*surge*north;
    }
    light*=8.5/float(samples);
    // Where many columns line up (overhead, along a fold) the light rolls off instead of burning out to white.
    light/=1.0+max(light.r,max(light.g,light.b))*0.75;
    // A soft glow low on the northern horizon, under the arc.
    float toNorth=smoothstep(0.1,0.95,-rd.z/max(length(rd.xz),1e-3));
    light+=bodyColor*exp(-rd.y*9.0)*toNorth*0.022*(0.75+0.25*sin(time*0.11+rd.x*2.0));
    return light*smoothstep(0.004,0.05,rd.y);
}

// Chosen colour for Nebula, Caustics and Lightning. Weather.w is how far the hue was moved from the style's own
// (turns), FogColor.w the saturation. The hue moves in HSV, so each pixel keeps its brightness, and the further the
// pick is from the style's own colour the closer every pixel is drawn to the picked hue: these skies mix blues and
// lavenders, which a plain rotation spreads from magenta to orange. Near red the pale parts are also deepened,
// because a pale red reads as pink.
vec3 styleTint(vec3 c) {
    float turns=Weather.w, sat=FogColor.w;
    if (abs(turns)<0.0005 && abs(sat-1.0)<0.001) return c;
    float moved=smoothstep(0.0,0.07,abs(turns));
    float value=max(c.r,max(c.g,c.b)), chroma=value-min(c.r,min(c.g,c.b));
    if (moved>0.0 && chroma>0.000001) {
        float base=(skyStyle()==4 ? 265.0 : skyStyle()==5 ? 188.0 : 215.0)/360.0;
        float hue=value==c.r ? (c.g-c.b)/chroma : value==c.g ? 2.0+(c.b-c.r)/chroma : 4.0+(c.r-c.g)/chroma;
        float spread=fract(hue/6.0-base+0.5)-0.5;
        float target=fract(base+turns+spread*mix(1.0,0.15,moved));
        float red=1.0-smoothstep(0.05,0.12,min(target,1.0-target));
        // The saturation this pixel has on screen after gamma, so other colours keep the style's own softness.
        float linear=1.0-chroma/value;
        float s=mix(1.0-pow(linear,1.0/2.2),1.0-linear*linear*linear,moved*red);
        // The pick is a screen colour; this shader works in linear light.
        vec3 pure=clamp(abs(fract(target+vec3(0.0,2.0/3.0,1.0/3.0))*6.0-3.0)-1.0,0.0,1.0);
        c=value*pow(mix(vec3(1.0),pure,s),vec3(2.2));
    }
    float luma=dot(c,vec3(0.299,0.587,0.114));
    return max(vec3(luma)+(c-vec3(luma))*sat,0.0);
}

// ---------------------------------------------------------------- Caustics

float causticLines(vec2 q, float t) {
    float warp=noise3(vec3(q*0.48,t*0.55));
    float warp2=noise3(vec3(q*1.15+vec2(4.7,1.9),t*0.8));
    float n=noise3(vec3(q+vec2(warp,warp2)*1.35,t));
    return 1.0-abs(n*2.0-1.0);
}

vec3 caustics(vec3 rd, float footprint, float time) {
    // Projected onto a curved refracting water ceiling overhead with crisp chromatic dispersion.
    float lift=max(rd.y,0.0)+0.22;
    vec2 q=rd.xz/lift*2.15;
    float t=time*0.095;
    float pixel=footprint/lift*2.15;
    float sharp=mix(18.0,3.8,clamp(pixel*7.0,0.0,1.0));
    float sharpFine=mix(26.0,4.5,clamp(pixel*10.0,0.0,1.0));
    vec2 disp=vec2(0.018,-0.012)*mix(1.0,0.2,clamp(pixel*6.0,0.0,1.0));
    float nearR=pow(causticLines(q+disp,t),sharp);
    float nearG=pow(causticLines(q,t),sharp);
    float nearB=pow(causticLines(q-disp,t),sharp);
    float far=pow(causticLines(q*1.85+vec2(3.1,7.7),t*1.25),sharpFine);
    float micro=pow(causticLines(q*3.4+vec2(9.2,-4.1),t*1.65),sharpFine*0.85)*(1.0 - smoothstep(0.03, 0.18, pixel));
    float y=max(rd.y+0.02,0.0);
    // Abyssal pelagic blue-teal at the horizon rising into luminous tropical cerulean overhead.
    vec3 sky=mix(vec3(0.002,0.024,0.056),vec3(0.008,0.095,0.145),smoothstep(0.0,0.85,y));
    float overhead=exp(-(1.0-max(rd.y,0.0))*2.8);
    sky+=vec3(0.03,0.34,0.40)*overhead*0.62+vec3(0.12,0.52,0.58)*pow(max(rd.y,0.0),5.0)*0.22;
    // Layered volumetric sun shafts descending from the bright zenith.
    vec2 around=normalize(rd.xz+vec2(1e-5,0.0));
    float s1=noise3(vec3(around*4.2,t*0.32));
    float s2=noise3(vec3(around*10.5+5.0,t*0.48));
    float shafts=pow(smoothstep(0.38,0.88,s1*0.62+s2*0.38),1.6);
    float shaftMask=smoothstep(0.03,0.45,rd.y)*(1.0-smoothstep(0.76,0.98,rd.y));
    sky+=mix(vec3(0.06,0.44,0.50),vec3(0.30,0.86,0.88),overhead)*shafts*shaftMask*0.26;
    // Focusing wave swell + sharp chromatic caustic web + secondary depth plane.
    float pool=0.45+0.95*noise3(vec3(q*0.34,t*0.45));
    vec3 chroma=vec3(nearR*0.20,nearG*0.85,nearB*1.00)*0.30;
    vec3 lines=chroma+vec3(0.16,0.72,0.92)*far*0.16+vec3(0.55,0.98,0.96)*micro*0.09;
    lines+=vec3(0.78,1.0,0.98)*nearG*far*0.72;
    // Tiny suspended bioluminescent water motes.
    float mGrid=24.0;
    vec2 mc=floor(q*mGrid), mf=fract(q*mGrid);
    float mh=hash13(vec3(mc,7.3));
    if (mh<0.06 && pixel<0.08) {
        vec2 mp=0.2+0.6*hash33(vec3(mc,13.1)).xy;
        float md=length(mf-mp);
        float twinkle=0.5+0.5*sin(time*1.8+mh*200.0);
        lines+=vec3(0.45,0.96,1.0)*exp(-md*md*120.0)*twinkle*0.28;
    }
    return sky+lines*pool*(0.55+0.90*overhead)*smoothstep(-0.04,0.16,rd.y);
}

// ---------------------------------------------------------------- Lightning

// Lateral offset (radians) of a lightning channel at depth t (0 = cloud base, 1 = horizon).
float boltPath(float t, float seed, float height) {
    float offset=0.0, amplitude=height*0.30, frequency=2.6;
    for (int i=0; i<5; ++i) {
        offset+=(noise3(vec3(t*frequency,seed,float(i)*7.1))-0.5)*amplitude;
        amplitude*=0.5;
        frequency*=2.3;
    }
    return offset*smoothstep(0.0,0.06,t);
}

// A forked stroke of red/violet lightning standing at a heading, flickering now and then into a full flash.
float distantBolt(vec3 rd, float heading, float top, float seed, float footprint, float time) {
    float azimuth=mod(atan(rd.x,-rd.z)-heading+PI,2.0*PI)-PI;
    float u=azimuth*length(rd.xz);
    if (abs(u)>0.16 || rd.y>top || rd.y<0.02) return 0.0;
    float t=clamp((top-rd.y)/top,0.0,1.0);
    float width=max(footprint,0.0008)*(1.2-0.5*t);
    float d=abs(u-boltPath(t,seed,top));
    float fork=t>0.30 ? abs(u-boltPath(0.30,seed,top)-(t-0.30)*top*0.35-boltPath(t*1.7,seed+9.0,top)*0.5) : 1.0;
    float line=exp(-square(d/width))+exp(-d/(width*9.0))*0.16
        +(exp(-square(fork/(width*0.7)))+exp(-fork/(width*6.0))*0.10)*(1.0-smoothstep(0.55,0.75,t))*0.7;
    float beat=floor(time*1.6+seed*13.0);
    float flash=step(0.72,hash13(vec3(beat,seed,3.0)))*exp(-fract(time*1.6+seed*13.0)*4.0);
    return line*smoothstep(0.02,0.07,rd.y)*(1.0-smoothstep(top*0.75,top,rd.y))*(0.03+0.9*flash);
}

// Smooth, organic branching electric arc along a radial storm axis (no uniform honeycomb spiderweb).
float stormArc(vec2 p, float seed, float width, float time) {
    float warp=noise3(vec3(p.x*1.6+seed,p.y*1.2,time*0.16))-0.5;
    float jig1=noise3(vec3(p.x*5.2+seed*3.1,p.y*2.8,time*0.55))-0.5;
    float jig2=noise3(vec3(p.x*14.0+seed*7.3,p.y*7.0,time*1.1))-0.5;
    float axis=p.y+warp*0.62+jig1*0.19+jig2*0.06;
    float d=abs(axis);
    float core=exp(-square(d/width));
    float halo=exp(-d/(width*8.5))*0.28+exp(-d/(width*28.0))*0.09;
    // Secondary branch splitting off cleanly along the arc.
    float bStart=smoothstep(-0.05,0.22,p.x+0.15*seed);
    float branchAxis=(p.y-0.02+warp*0.62)-(p.x+0.15*seed)*0.42+jig1*0.25+jig2*0.09;
    float bd=abs(branchAxis);
    float branch=(exp(-square(bd/(width*0.65)))*0.75+exp(-bd/(width*7.0))*0.14)*bStart*(1.0-smoothstep(0.55,1.25,p.x));
    return core+halo+branch;
}

vec3 lightning(vec3 rd, float footprint, float time) {
    float y=max(rd.y,0.0);
    float above=smoothstep(-0.18,0.12,rd.y);
    float horizon=exp(-y*4.8);
    // Deep stormy indigo-obsidian zenith fading smoothly to moody charged violet mist at and below the horizon.
    vec3 sky=mix(vec3(0.018,0.010,0.056),vec3(0.0025,0.002,0.012),smoothstep(0.0,0.85,y));
    sky+=vec3(0.068,0.026,0.145)*horizon*0.85;
    vec3 belowMist=mix(vec3(0.022,0.012,0.058),vec3(0.005,0.003,0.016),smoothstep(0.0,0.65,max(-rd.y,0.0)));

    // Towering volumetric thunderhead layers mapped on a smooth upper storm dome (no horizon mirror seam).
    float lift=y+0.30;
    vec2 p=rd.xz/lift*1.12;
    float pixel=footprint/lift;
    float t=time*0.025;
    float w0=textureLod(SkyNoise,p*0.09+vec2(t*0.35,-t*0.18),0.0).r;
    float w1=textureLod(SkyNoise,p*0.21+vec2(w0*0.28,-t*0.25),0.0).r;
    float w2=textureLod(SkyNoise,p*0.48+vec2(w1*0.20,t*0.12),0.0).g;
    float w3=textureLod(SkyNoise,p*1.15-vec2(w2*0.14,0.0),0.0).a;
    float clouds=clamp(w0*0.44+w1*0.30+w2*0.18+w3*0.08,0.0,1.0);
    float deck=smoothstep(0.32,0.78,clouds);
    float ridge=clamp((w1-textureLod(SkyNoise,p*0.21+vec2(w0*0.28+0.025,-t*0.25+0.015),0.0).r)*6.5+0.35,0.0,1.0);

    // Charged sheet-lightning pockets inside the thunderheads.
    float pocket=smoothstep(0.50,0.84,noise3(vec3(p*0.42,time*0.22)));
    float epoch=floor(time*0.36);
    float strike=step(0.55,hash13(vec3(epoch,4.0,1.0)))*exp(-fract(time*0.36)*8.5);
    float flash=0.22+0.78*pocket+strike*1.1;
    vec3 cloudShadow=vec3(0.008,0.006,0.028);
    vec3 cloudLit=mix(vec3(0.11,0.06,0.32),vec3(0.38,0.24,0.88),ridge*0.7+strike*0.3);
    vec3 stormColor=mix(cloudShadow,cloudLit,deck*0.48+pow(ridge,2.4)*flash*0.58);
    float domeFade=smoothstep(-0.04,0.16,rd.y);
    sky=mix(sky,stormColor,deck*0.80*domeFade);
    sky+=vec3(0.28,0.14,0.68)*pocket*exp(-square((clouds-0.55)*5.0))*0.24*(0.55+strike)*domeFade;

    // Dramatic sweeping, organic electric arcs crossing high ridges and plunging toward the horizon.
    float wBase=max(0.0044,pixel*1.45);
    vec3 arcs=vec3(0.0);
    for (int i=0; i<5; ++i) {
        float fi=float(i);
        float a=fi*1.2566+0.35;
        vec2 rp=mat2(cos(a),-sin(a),sin(a),cos(a))*p*vec2(0.85,1.05)+vec2(fi*1.7-2.2,sin(fi*2.3)*0.45);
        float reachMask=exp(-square(rp.x*0.56))*smoothstep(-0.02,0.12,rd.y);
        float seg=stormArc(rp,fi*4.3+1.7,wBase*(1.20-0.11*fi),time*(0.9+0.15*fi));
        float cellPulse=0.38+0.62*smoothstep(0.20,0.85,sin(time*(1.4+fi*0.6)+fi*3.7)*0.5+0.5);
        float flicker=cellPulse*(0.72+0.28*noise3(vec3(fi*5.0,time*9.0,2.0)))+strike*0.95;
        // Hot icy cyan-white arc core glowing inside rich electric-violet plasma.
        float coreMask=smoothstep(0.32,0.95,seg);
        arcs+=mix(vec3(0.42,0.18,1.0),vec3(0.90,0.96,1.0),coreMask)*seg*reachMask*flicker*(0.78+0.25*mod(fi,2.0));
    }
    // Delicate distant filament web tucked inside charged cloud breaks so the sky stays alive everywhere.
    vec2 wq=p*1.15+vec2(w1-0.5,w2-0.5)*1.45;
    float crack=abs(noise3(vec3(wq*1.6,time*0.09))-0.5);
    float veinFade=smoothstep(0.05,0.22,rd.y)*(1.0 - smoothstep(0.03, 0.18, pixel));
    float fineVein=exp(-crack/max(0.009,pixel*1.6))*pocket*0.36*veinFade;
    arcs+=vec3(0.50,0.34,1.0)*fineVein+vec3(0.88,0.94,1.0)*exp(-crack/max(0.003,pixel))*pocket*0.40*veinFade;

    // Subtle crisp vertical cloud-to-ground distant bolts along the horizon.
    float bolts=distantBolt(rd,-0.95,0.34,0.21,footprint,time)+distantBolt(rd,0.78,0.30,0.63,footprint,time)
        +distantBolt(rd,2.35,0.32,0.44,footprint,time)+distantBolt(rd,-2.15,0.28,0.87,footprint,time);
    arcs+=mix(vec3(0.60,0.38,1.0),vec3(0.94,0.97,1.0),0.72)*bolts*1.75*smoothstep(-0.04,0.02,rd.y);

    return mix(belowMist,sky+arcs,above);
}

// ---------------------------------------------------------------- palette skies: shared shapes

// The one swirl every vortex is built from: turn p about the origin by angle a.
vec2 swirl(vec2 p, float a) {
    float c=cos(a), s=sin(a);
    return vec2(c*p.x-s*p.y, s*p.x+c*p.y);
}

// A thin tilted ring round a disc of radius 1 at uv=0: ringlet coverage, the far half hidden behind the disc.
// squash is how far the ring plane is tipped toward the viewer; rr returns the radius within that plane.
float skyRing(vec2 uv, float squash, float aa, out float rr) {
    vec2 q=vec2(uv.x,uv.y/squash);
    rr=length(q);
    float w=aa/squash;
    float band=smoothstep(1.38-w,1.38+w,rr)*(1.0-smoothstep(2.30-w,2.30+w,rr));
    if (band<=0.0) return 0.0;
    float lines=(0.5+0.5*sin(rr*34.0)*sin(rr*13.0+1.3))*(0.55+0.45*sin(rr*71.0+2.0));
    float ringlets=mix(0.42,lines*1.25,1.0-smoothstep(0.012,0.05,w));
    float gap=1.0-0.8*exp(-square((rr-1.86)/max(0.035,w)));
    float front=uv.y<0.0 ? 1.0 : smoothstep(1.0-aa,1.0+aa,length(uv));
    return band*ringlets*gap*front;
}

// ---------------------------------------------------------------- baked clouds (tools/sky_noise.py)

// The sky as a flat chart round the zenith (stereographic). It is conformal, so gas keeps its shape everywhere and is
// never drawn out into streaks; clouds toward the horizon simply come out smaller, as distance would have it.
vec2 skyChart(vec3 rd) { return rd.xz*2.0/(1.0+max(rd.y,-0.5)); }

// The colours a field of lit gas is painted in, as linear light.
struct Gas { vec3 deep; vec3 body; vec3 other; vec3 glow; vec3 core; };

Gas paletteGas() {
    return Gas(unpaint(PaletteDeep.rgb),palLight(PaletteAccent.rgb),palLight(PaletteCloud.rgb),
               palLight(PaletteGlow.rgb),palLight(PaletteCore.rgb));
}

// A smooth push for bending gas. Only the drift channel may bend anything: the others have ridges, and each ridge
// would fold the gas into a hard crease.
vec2 drift(vec2 p) {
    return vec2(textureLod(SkyNoise,p,0.0).a,textureLod(SkyNoise,p+vec2(0.37,0.71),0.0).a)-0.5;
}

// Broad billows and their smaller lobes, about a half on average.
float stormMass(vec2 q) {
    return textureLod(SkyNoise,q*0.23,0.0).r*0.60+textureLod(SkyNoise,q*0.67+0.37,0.0).r*0.40;
}

// One layer of storm cloud. cover: how much it hides; lit: how much of the feature's light reaches this side;
// rim: the edge facing that light; thick: how deep inside the mass; tone: a slow patchwork for colour changes;
// grain: the small lobes that make the gas smoky rather than smooth.
struct Storm { float cover; float lit; float rim; float thick; float tone; float grain; float bump; };

Storm stormCloud(vec2 p, vec2 light, float scale, float seed, float fill) {
    vec2 q=p*scale+vec2(seed*0.37,seed*0.71);
    // Domain warp, a broad curl then a small one: round billows become smoke.
    vec2 curl=drift(q*0.17);
    q+=curl*0.34;
    q+=drift(q*0.71+0.23)*0.085;
    float mass=stormMass(q);
    float edge=1.0-fill;
    if (mass<edge-0.37) return Storm(0.0,0.0,0.0,0.0,0.0,0.0,0.0);
    // Ragged wisps eat into the edges and trail off them; the heart of a mass stays whole.
    float crumbs=textureLod(SkyNoise,q*1.37+0.61,0.0).g;
    float fibre=textureLod(SkyNoise,q*0.83+0.11,0.0).b;
    float lobes=textureLod(SkyNoise,q*1.93+0.29,0.0).r;
    float ragged=mass+(crumbs-0.5)*0.25+(lobes-0.5)*0.19+(fibre-0.42)*0.09;
    float cover=smoothstep(edge-0.09,edge+0.19,ragged);
    if (cover<=0.0) return Storm(0.0,0.0,0.0,0.0,0.0,0.0,0.0);
    // Walk a little way toward the light: what stands between soaks it up (Beer-Lambert).
    vec2 toward=normalize(light-p+vec2(1e-5));
    float near=stormMass(q+toward*0.050), far=stormMass(q+toward*0.150);
    float lit=exp(-max(near-edge+0.09,0.0)*6.0-max(far-edge+0.04,0.0)*3.5);
    float smoothed=mass+(lobes-0.5)*0.11+(crumbs-0.5)*0.07;
    float band=smoothstep(edge-0.07,edge+0.02,smoothed)*(1.0-smoothstep(edge+0.04,edge+0.17,smoothed));
    float facing=clamp((mass-near)*10.0+0.30,0.0,1.0);
    float grain=clamp(0.5+(crumbs-0.5)*0.75+(lobes-0.5)*0.75,0.0,1.0);
    float bump=clamp((lobes-textureLod(SkyNoise,(q+toward*0.024)*1.93+0.29,0.0).r)*3.2,-1.0,1.0);
    return Storm(cover,lit,facing*band,smoothstep(edge+0.02,edge+0.28,mass),curl.x+0.5,grain,bump);
}

// The inks a storm is painted in, as linear light: shade inside, body where light gets in, ash on the far side, two
// rim colours that trade places across the sky, and the hottest part of a rim.
struct Ink { vec3 shade; vec3 body; vec3 ash; vec3 rim; vec3 rim2; vec3 hot; };

vec3 stormShade(Storm c, Ink ink, float near) {
    vec3 color=mix(ink.shade,ink.body,c.lit*(1.0-0.40*c.thick));
    // Edges turned away from the light fade softly into ash.
    color=mix(color,ink.ash,(1.0-c.lit)*(1.0-c.thick)*0.80);
    color*=0.76+0.48*c.grain;
    vec3 rim=mix(ink.rim,ink.rim2,smoothstep(0.40,0.66,c.tone));
    color*=1.0-0.38*max(-c.bump,0.0);
    color+=mix(ink.body,rim,0.60)*max(c.bump,0.0)*(0.25+0.75*c.lit)*(0.22+0.55*near);
    color+=rim*c.rim*(0.22+0.40*c.lit+1.15*near*(0.3+0.7*c.lit));
    color+=ink.hot*c.rim*c.rim*near*0.70;
    return color;
}

// How much of the last banks is a lit edge, for the plasma veins that run along them.
float gStormEdge=0.0;

// Dual-hemisphere seamless storm clouds: covers the entire 360x180 sphere with zero equator crease, zero pole
// pinch, and infinite-resolution backlit billows even when looking straight down.
vec4 stormBanksHalf(vec2 chart, vec2 light, float shape, Ink ink, float time, float seedOff, out float edgeOut) {
    edgeOut=0.0;
    float away=length(chart-light);
    float near=exp(-square(away*1.22));
    vec2 p=light+swirl(chart-light,0.85*square(max(1.0-away/1.05,0.0)))+vec2(time*0.0011,time*0.0003);
    vec3 color=vec3(0.0);
    float hidden=0.0;
    if (Screen.w>=0.5) {
        Storm back=stormCloud(p,light,0.80,3.0+seedOff,0.04+0.72*shape);
        if (back.cover>0.0) {
            Ink dim=Ink(ink.shade,mix(ink.shade,ink.body,0.58),mix(ink.shade,ink.ash,0.6),ink.rim*0.42,ink.rim2*0.42,ink.hot*0.24);
            hidden=back.cover*0.90;
            color=stormShade(back,dim,near)*hidden;
        }
    }
    Storm mass=stormCloud(p,light,0.50,11.0+seedOff,0.03+0.70*shape);
    if (mass.cover>0.0) {
        float alpha=mass.cover*(0.84+0.16*mass.thick);
        color=color*(1.0-alpha)+stormShade(mass,ink,near)*alpha;
        hidden=alpha+hidden*(1.0-alpha);
        edgeOut=mass.rim*mass.cover;
    }
    float dust=smoothstep(0.60,0.88,textureLod(SkyNoise,p*0.43+0.81+seedOff*0.17,0.0).b)*shape*(1.0-near);
    color=mix(color,ink.shade*hidden,dust*0.52);
    return vec4(color,hidden);
}

vec4 stormBanks(vec3 rd, vec2 light, float shape, Ink ink, float time) {
    gStormEdge=0.0;
    // Blend cleanly across the equator between an upper stereographic chart and an independent rotated lower chart
    // so looking down reveals lush, crisp cosmic clouds instead of a stretched equator or flat fog.
    float lowerW=1.0-smoothstep(-0.22,0.18,rd.y);
    vec4 upper=vec4(0.0);
    float edgeU=0.0;
    if (lowerW<0.999) {
        vec2 chartU=rd.xz*2.0/(1.0+max(rd.y,-0.25));
        upper=stormBanksHalf(chartU,light,shape,ink,time,0.0,edgeU);
    }
    if (lowerW<=0.001) {
        gStormEdge=edgeU;
        return upper;
    }
    vec2 chartL=swirl(rd.xz,1.42)*2.0/(1.0+max(-rd.y,-0.25));
    float lowShape=max(shape,0.58+0.26*sin(rd.x*2.4+rd.z*2.1));
    float edgeL=0.0;
    vec4 lower=stormBanksHalf(chartL,vec2(0.18,-0.24),lowShape,ink,time,29.0,edgeL);
    gStormEdge=mix(edgeU,edgeL,lowerW);
    return mix(upper,lower,lowerW);
}

// Crisp stars in three sizes across the entire 360-degree sphere; the rare big ones have four fine diffraction spikes.
vec3 gemStars(vec3 rd, float footprint, float time) {
    if (Stars.y<=0.0) return vec3(0.0);
    vec3 s=starFrame(rd);
    float px=max(footprint,0.0007);
    vec3 light=vec3(0.0);
    for (int i=0; i<3; ++i) {
        float cells=i==0 ? 120.0 : i==1 ? 52.0 : 11.0;
        float chance=(i==0 ? 0.095 : i==1 ? 0.072 : 0.210)*Stars.x*(Screen.w<0.5 ? 0.35 : 1.0);
        vec3 cell=floor(s*cells);
        vec3 h=hash33(cell+float(i)*19.0);
        if (h.x>chance) continue;
        vec3 at=normalize(cell+0.3+0.4*vec3(h.y,h.z,fract(h.x*53.0)));
        if (i==2) {
            vec3 inCell=abs(at*cells-cell-0.5);
            if (max(inCell.x,max(inCell.y,inCell.z))>0.28) continue;
        }
        vec3 d=s-at;
        float dist=length(d);
        float core=exp(-square(dist/(px*(i==0 ? 0.70 : i==1 ? 0.92 : 1.22))));
        float twinkle=1.0+0.22*Stars.w*sin(time*(0.6+h.y)+h.z*40.0);
        float bright=(i==0 ? 0.22+0.42*h.y : i==1 ? 0.65+1.05*h.y*h.y : 2.6)*twinkle;
        vec3 cool=mix(vec3(0.50,0.82,1.0),vec3(0.76,0.66,1.0),step(0.5,h.z));
        vec3 tint=mix(vec3(0.88,0.93,1.0),cool,smoothstep(0.35,0.90,fract(h.y*31.0)));
        float shine=core;
        if (i==2) {
            vec3 right=normalize(cross(at,vec3(0.0,0.0,1.0))+vec3(1e-4)), up=cross(right,at);
            vec2 uv=vec2(dot(d,right),dot(d,up))/px;
            shine+=(exp(-abs(uv.x)*1.8-abs(uv.y)*0.26)+exp(-abs(uv.y)*1.8-abs(uv.x)*0.26))*0.42+exp(-dist/(px*4.0))*0.11;
        }
        light+=tint*shine*bright;
    }
    return light*Stars.y;
}

// The river's own stars: mostly pinpoints well under a pixel wide, some a little brighter, a few that stand out.
vec3 riverStars(vec3 rd, float amount, float footprint) {
    if (amount<0.02 || Stars.y<=0.0) return vec3(0.0);
    vec3 s=starFrame(rd);
    float px=max(footprint,0.0005);
    vec3 light=vec3(0.0);
    for (int i=0; i<3; ++i) {
        float cells=i==0 ? 300.0 : i==1 ? 170.0 : 78.0;
        float chance=(i==0 ? 0.190 : i==1 ? 0.045 : 0.016)*amount*Stars.x*(Screen.w<0.5 ? 0.35 : 1.0);
        vec3 cell=floor(s*cells);
        float pick=hash13(cell+float(i)*37.0+11.0);
        if (pick>chance) continue;
        vec3 h=hash33(cell+float(i)*37.0+5.0);
        vec3 at=normalize(cell+0.3+0.4*h);
        float point=exp(-square(length(s-at)/(px*(i==2 ? 0.74 : 0.58))));
        float bright=i==0 ? 0.030+0.150*h.x*h.x : i==1 ? 0.12+0.40*h.y*h.y : 0.75+0.90*h.z;
        light+=mix(vec3(0.94,0.96,1.0),mix(vec3(0.66,0.82,1.0),vec3(0.86,0.76,1.0),h.z),0.65*h.x)*point*bright;
    }
    return light*Stars.y;
}

// A dusty river of starlight along a full great circle (normal n): wraps cleanly across both hemispheres.
vec3 starRiver(vec3 rd, vec3 n, float width, vec3 tint, vec3 tint2, float footprint) {
    float off=dot(rd,n);
    if (abs(off)>width*4.0) return vec3(0.0);
    vec2 p=rd.xz*2.0/(1.0+abs(rd.y)+0.12);
    vec4 broad=textureLod(SkyNoise,p*0.21+0.57,0.0);
    float b=off+(broad.a-0.5)*width*1.2;
    float profile=exp(-square(b/width)), halo=exp(-square(b/(width*1.45)));
    float knots=textureLod(SkyNoise,p*0.82+0.13,0.0).r*0.45+textureLod(SkyNoise,p*0.47+0.29,0.0).a*0.55;
    float lane=smoothstep(0.40,0.88,textureLod(SkyNoise,p*0.55+0.31,0.0).b)*exp(-square((b-width*0.12)/(width*0.60)));
    vec3 light=mix(tint,tint2,smoothstep(0.30,0.75,broad.r))*(halo*0.36+profile*(0.24+1.15*smoothstep(0.28,0.80,knots)));
    light*=1.0-lane*0.62;
    light+=riverStars(rd,profile*(1.0-lane*0.68),footprint);
    return light;
}

// Comets drifting across the full cosmic sky: a hot head and a long tapered tail.
vec3 cometFlight(vec3 rd, float footprint, float time, int count, vec3 headColor, vec3 tailColor, float tailLength) {
    const vec3 FROM[5]=vec3[5](vec3(0.46,0.40,-0.79),vec3(-0.52,0.37,-0.77),vec3(0.14,0.55,-0.82),vec3(0.78,-0.24,0.58),vec3(-0.72,-0.32,-0.61));
    const vec3 COURSE[5]=vec3[5](vec3(-0.78,-0.55,-0.20),vec3(-0.72,-0.46,0.20),vec3(-0.80,-0.50,-0.10),vec3(-0.30,-0.45,0.84),vec3(0.35,-0.48,-0.80));
    vec3 light=vec3(0.0);
    for (int i=0; i<5; ++i) {
        if (i>=count) break;
        float phase=fract(time*(0.011+0.002*float(i))+0.42+0.23*float(i));
        vec3 start=normalize(FROM[i]);
        vec3 course=normalize(COURSE[i]-start*dot(COURSE[i],start));
        vec3 at=normalize(start+course*(phase-0.5)*0.45);
        vec3 d=rd-at;
        float reach=length(d);
        if (reach>tailLength+0.05) continue;
        float back=-dot(d,course);
        float across=length(d+course*back);
        float fade=smoothstep(0.0,0.18,phase)*(1.0-smoothstep(0.82,1.0,phase));
        float run=clamp(back/tailLength,0.0,1.0);
        float width=max(footprint*0.8,0.0008)+run*0.0035;
        float streak=back>0.0 ? (exp(-square(across/width))+exp(-across/(width*5.0))*0.22)*square(1.0-run) : 0.0;
        float head=exp(-square(reach/max(0.0028,footprint*1.6)))*2.6+exp(-reach*120.0)*0.5;
        light+=(mix(headColor,tailColor,smoothstep(0.0,0.35,run))*streak*0.95+headColor*head)*fade;
    }
    return light;
}

// Gentle translucent horizon veil for full-sphere cosmic skies: ties distant terrain fog at the equator without
// ever erasing the crisp lower cosmic hemisphere.
vec3 hazeOver(vec3 color, vec3 rd, vec3 haze, float height, float time) {
    float turns=atan(rd.x,-rd.z)/6.2831853;
    float drifting=textureLod(SkyNoise,vec2(turns*4.0+time*0.001,rd.y*1.8),0.0).a;
    float band=exp(-square((rd.y+0.01)/(max(height,0.04)*(1.4+1.2*drifting))));
    gFogShade=1.0;
    vec3 tone=haze*(0.92+0.16*textureLod(SkyNoise,vec2(turns*3.0-time*0.0006,rd.y*1.1+0.4),0.0).a);
    return mix(color,tone,band*0.32);
}

// Soft shafts fanning down from a light. block: how much cloud stands here.
float godRays(vec3 rd, vec3 source, float time, float block) {
    float facing=dot(rd,source);
    if (facing<0.2) return 0.0;
    vec3 right=normalize(cross(source,vec3(0.0,1.0,0.0))), up=cross(right,source);
    vec2 d=vec2(dot(rd,right),dot(rd,up));
    float r=length(d);
    float angle=atan(d.x,-d.y+1e-6); // 0 is straight down
    float fan=exp(-square(angle/1.15));
    float beams=textureLod(SkyNoise,vec2(angle*0.34+time*0.002,0.37),0.0).a*0.70
        +textureLod(SkyNoise,vec2(angle*0.80-time*0.003,0.71),0.0).a*0.30;
    float edgeFade=smoothstep(0.20,0.62,facing);
    return smoothstep(0.36,0.82,beams)*fan*smoothstep(0.03,0.16,r)*exp(-r*2.8)*edgeFade*(1.0-block*0.60);
}

// Where gas gathers round a feature: two banks sweeping down to it from the upper corners, a shelf along the horizon
// and masses out to the sides, with open dark sky above the middle.
float bankShape(vec3 rd, vec3 focus) {
    vec3 right=normalize(cross(focus,vec3(0.0,1.0,0.0)));
    float side=dot(rd,right), lift=rd.y;
    // The arms of the V wander, so they never read as a clean arc.
    float wander=(textureLod(SkyNoise,skyChart(rd)*0.33+0.41,0.0).a-0.5)*0.20;
    float banks=exp(-square((lift-0.02-0.50*sqrt(side*side+0.015)+wander)*4.3));
    float shelf=exp(-square((lift-0.06)*8.0))*0.74;
    float flanks=smoothstep(0.30,0.85,abs(side))*exp(-square((lift-0.22+wander)*3.0))*0.82;
    return clamp(max(banks,max(shelf,flanks)),0.0,1.0);
}

// ---------------------------------------------------------------- Galaxy: a distant ringed planet

// A far spiral galaxy seen at a slant: a warm bulge, two blue arms knotted with star clouds.
vec3 spiralGalaxy(vec3 s, float footprint) {
    const vec3 CENTRE=normalize(vec3(-0.25,-0.50,0.83));
    const float SIZE=0.13;
    float facing=dot(s,CENTRE);
    if (facing<0.96) return vec3(0.0);
    vec3 right=normalize(cross(CENTRE,vec3(0.0,0.0,1.0))), up=cross(right,CENTRE);
    vec2 uv=mat2(0.80,0.60,-0.60,0.80)*vec2(dot(s,right),dot(s,up))/(facing*SIZE);
    uv.y/=0.42;
    float r=length(uv);
    if (r>1.25) return vec3(0.0);
    float pixel=footprint/SIZE/0.42;
    float angle=atan(uv.y,uv.x);
    float arms=0.5+0.5*cos(2.0*(angle-2.4*log(r+0.06)));
    float grain=fbm(vec3(uv*7.0,3.0),4,pixel*7.0);
    float disc=exp(-r*3.2)*(1.0-smoothstep(0.85,1.25,r));
    arms=mix(0.45,pow(arms,1.6)*(0.55+0.9*grain),smoothstep(0.08,0.30,r)*(1.0-smoothstep(0.03,0.12,pixel)));
    vec3 color=mix(vec3(0.34,0.46,1.0),vec3(0.78,0.52,0.90),smoothstep(0.62,0.80,grain))*arms*disc*0.20;
    color+=vec3(1.0,0.78,0.52)*(exp(-r*r*55.0)*0.30+exp(-r*9.0)*0.07);
    return color;
}

// rgb: light; a: how much of the sky behind (stars) remains visible.
vec4 ringedPlanet(vec3 rd, vec3 s, float footprint, float time) {
    float y=max(rd.y+0.02,0.0);
    // Deep velvet indigo-black with a subtle cosmic twilight horizon glow.
    vec3 sky=mix(vec3(0.015,0.012,0.040),vec3(0.0025,0.0028,0.012),smoothstep(0.0,0.85,y));
    sky+=vec3(0.072,0.052,0.165)*exp(-y*9.5)*0.58;
    // Luminous tilted Milky Way river crossing behind the ringed planet.
    sky+=starRiver(rd,normalize(cross(GALAXY_CENTER,vec3(-0.62,0.72,-0.25))),0.14,
        vec3(0.026,0.036,0.120),vec3(0.058,0.030,0.115),footprint);
    // Wispy multi-layered emission nebula in royal blue, lavender and rose-violet.
    vec3 q=s*1.55+vec3(0.0,0.0,time*0.002);
    float warp=fbm(q*0.9+vec3(5.0,2.0,8.0),4,footprint*1.4);
    float dust=fbm(q*2.3+warp*1.5,5,footprint*3.5);
    float fine=fbm(q*4.4-warp*1.1,3,footprint*7.0);
    float wisps=smoothstep(0.42,0.82,dust*0.72+fine*0.28)*smoothstep(0.30,0.70,warp);
    vec3 nebColor=mix(vec3(0.06,0.16,0.52),vec3(0.34,0.13,0.56),smoothstep(0.38,0.68,warp));
    nebColor=mix(nebColor,vec3(0.62,0.28,0.68),smoothstep(0.68,0.92,fine)*0.55);
    sky+=nebColor*wisps*0.20;
    sky+=spiralGalaxy(s,footprint)*1.35;
    float facing=dot(s,GALAXY_CENTER);
    if (facing<0.95) return vec4(sky,1.0);
    vec3 right=normalize(cross(GALAXY_CENTER,vec3(0.0,0.0,1.0))), up=cross(right,GALAXY_CENTER);
    const float TILT=-0.38, R=0.10;
    // In planet radii, z toward the viewer.
    vec2 uv=mat2(cos(TILT),sin(TILT),-sin(TILT),cos(TILT))*vec2(dot(s,right),dot(s,up))/(facing*R);
    float aa=max(footprint/(facing*R),1e-3);
    float r2=dot(uv,uv), r=sqrt(r2);
    if (r>2.6) return vec4(sky,1.0);
    // Light from a far star to the upper left, a little behind the viewer: a gibbous planet.
    const vec3 L=vec3(-0.6537,0.4007,0.6420);
    // The ring plane is tipped toward the viewer, so its near side crosses in front of the disc.
    const vec3 RN=vec3(0.0,0.9600,0.2800);
    const float INNER=1.45, OUTER=2.35;
    float disc=1.0-smoothstep(1.0-aa,1.0+aa,r);
    float z=sqrt(max(1.0-r2,0.0));
    vec3 n=vec3(uv,z);

    // Ring: where the view line meets the ring plane, and whether that is in front of the surface.
    float t=-(uv.x*RN.x+uv.y*RN.y)/RN.z;
    vec3 P=vec3(uv,t);
    float rr=length(P), ringAa=aa/RN.z;
    float ring=smoothstep(INNER-ringAa,INNER+ringAa,rr)*(1.0-smoothstep(OUTER-ringAa,OUTER+ringAa,rr));
    // Ringlets and a dark division, averaged where they would be finer than a pixel.
    float ringlets=mix(0.62,0.55+0.45*sin(rr*38.0)*sin(rr*13.0+1.3),1.0-smoothstep(0.02,0.08,ringAa));
    float division=1.0-0.85*exp(-square((rr-1.92)/max(0.035,ringAa)));
    float ringAlpha=ring*ringlets*division*mix(0.85,0.5,smoothstep(INNER,OUTER,rr));
    // The planet's shadow falls across the ring behind it.
    float along=dot(P,L);
    float inShadow=along<0.0 ? 1.0-smoothstep(0.92,1.04,length(P-along*L)) : 0.0;
    vec3 ringColor=mix(vec3(0.62,0.50,0.60),vec3(0.42,0.48,0.74),smoothstep(INNER,OUTER,rr))*(0.35+0.65*abs(dot(RN,L)))*(1.0-inShadow*0.9)*0.34;
    float ringVisible=ringAlpha*(t>z ? 1.0 : 1.0-disc);

    // Surface: soft, turbulent latitude bands in slate, lavender and silver, with a soft terminator.
    float lat=dot(n,RN);
    float bands=0.5+0.5*sin(lat*15.0+(noise3(n*3.2+vec3(0.0,time*0.003,0.0))-0.5)*2.4);
    vec3 surface=mix(vec3(0.12,0.16,0.36),vec3(0.42,0.30,0.56),bands);
    surface=mix(surface,vec3(0.74,0.60,0.62),smoothstep(0.75,1.0,bands)*0.45);
    // Storm ovals drifting along the bands.
    surface=mix(surface,vec3(0.80,0.72,0.86),smoothstep(0.70,0.86,noise3(n*vec3(5.0,11.0,5.0)+vec3(time*0.004,3.0,0.0)))*0.35);
    float lit=dot(n,L);
    // The ring's shadow on the surface.
    float toRing=-dot(n,RN)/dot(L,RN);
    float hit=length(n+L*toRing);
    float ringShade=toRing>0.0 ? 1.0-0.6*smoothstep(INNER,INNER+0.1,hit)*(1.0-smoothstep(OUTER-0.1,OUTER,hit)) : 1.0;
    vec3 planet=surface*smoothstep(-0.08,0.35,lit)*ringShade*0.46+vec3(0.008,0.008,0.018)*z;
    // A thin atmospheric edge, brightest on the lit limb, and a soft rim just outside it.
    float limbLit=0.15+0.85*smoothstep(-0.2,0.5,lit);
    planet+=vec3(0.38,0.46,0.85)*pow(1.0-z,3.0)*limbLit*0.3;
    float rimLit=0.25+0.75*smoothstep(-0.2,0.6,dot(vec3(uv/max(r,1e-4),0.0),L));
    vec3 rim=vec3(0.30,0.38,0.75)*exp(-max(r-1.0,0.0)/0.035)*(1.0-disc)*rimLit*0.05;

    vec3 color=(sky+rim)*(1.0-disc)+planet*disc;
    color=color*(1.0-ringVisible)+ringColor*ringVisible;
    return vec4(color,(1.0-disc)*(1.0-ringAlpha));
}

// ---------------------------------------------------------------- Singularity: a black hole

// Fixed in the northern sky like the eclipse, so it hangs over the same horizon all night.
const vec3 HOLE_CENTER = normalize(vec3(0.0,0.50,-1.0));
const float HOLE_RADIUS = 0.105; // Angular radius of the shadow.

// Its colours in linear light: the ember disc it shipped with.
vec3 gHoleCool=vec3(0.72,0.11,0.02), gHoleWarm=vec3(1.0,0.40,0.09), gHoleHot=vec3(1.0,0.80,0.56);
vec3 gHoleDustA=vec3(0.10,0.06,0.30), gHoleDustB=vec3(0.36,0.13,0.06), gHoleGlow=vec3(1.0,0.45,0.16);
vec3 gHoleJet=vec3(0.36,0.52,1.0), gHoleRing=vec3(1.0,0.82,0.60), gHoleEdge=vec3(1.0,0.50,0.20);
vec3 gHoleSkyLow=vec3(0.012,0.008,0.024), gHoleSkyHigh=vec3(0.002,0.002,0.008);

// Where the light arriving along rd really came from: passing the hole it is bent toward it (thin lens),
// so the star field is stretched round the shadow and the sky straight behind it smears into a ring.
vec3 holeLens(vec3 rd) {
    float c=dot(rd,HOLE_CENTER);
    vec3 toward=HOLE_CENTER-rd*c;
    float theta=acos(clamp(c,-1.0,1.0));
    float bend=min(square(HOLE_RADIUS*1.5)/max(theta,1e-3),1.5)*(1.0-smoothstep(0.9,1.5,theta));
    return normalize(rd*cos(bend)+toward/max(length(toward),1e-4)*sin(bend));
}

// The accretion disc's light at radius rho (in shadow radii) and position angle dir (unit vector; -x is the
// side turning toward the viewer). pixel is the size of a screen pixel in the same units.
vec3 holeDisc(float rho, vec2 dir, float time, float pixel, float detail, out float opacity) {
    const float INNER=1.5, OUTER=5.6;
    float span=smoothstep(INNER,INNER+max(0.10,pixel*1.5),rho)*(1.0-smoothstep(OUTER*0.45,OUTER,rho));
    opacity=0.0;
    if (span<=0.001) return vec3(0.0);
    // Two rigidly turning layers of streaks (a true differential rotation would wind up without end).
    float turnA=time*0.045, turnB=time*0.027;
    vec2 a=mat2(cos(turnA),sin(turnA),-sin(turnA),cos(turnA))*dir, b=mat2(cos(turnB),sin(turnB),-sin(turnB),cos(turnB))*dir;
    // Broad bright and dim stretches, and fine grooves along the orbits that average out where a groove
    // would be thinner than a pixel.
    float broad=noise3(vec3(a*1.3,rho*0.9));
    float coarse=6.5*detail, tight=15.0*detail;
    float grooves=mix(0.5,noise3(vec3(a*2.2,rho*coarse)),1.0-smoothstep(0.3,0.8,pixel*coarse))*0.6
        +mix(0.5,noise3(vec3(b*3.6+4.0,rho*tight+2.0)),1.0-smoothstep(0.3,0.8,pixel*tight))*0.4;
    grooves=smoothstep(0.22,0.78,grooves);
    float gas=clamp((0.30+0.70*broad)*(0.20+1.6*grooves*grooves),0.0,1.0);
    float lanes=1.0;
    float heat=pow(INNER/rho,1.8);
    // Doppler beaming: gas rushing toward the viewer is far brighter than gas rushing away.
    float beam=pow(1.0-0.60*dir.x*sqrt(INNER/rho),3.0);
    float intensity=heat*(0.14+1.5*gas)*lanes*beam;
    vec3 tint=mix(gHoleCool,gHoleWarm,smoothstep(0.04,0.40,heat));
    tint=mix(tint,gHoleHot,smoothstep(0.40,1.0,heat)*clamp(beam*0.55,0.0,1.0));
    opacity=span*(0.55+0.45*gas);
    return tint*intensity*span*2.4;
}

// rgb: light; a: how much of the star field behind remains visible.
vec4 singularity(vec3 rd, vec3 s, float footprint, float time) {
    float y=max(rd.y+0.02,0.0);
    vec3 sky=mix(gHoleSkyLow,gHoleSkyHigh,smoothstep(0.0,0.8,y));
    float facing=dot(rd,HOLE_CENTER);
    // Gas and dust far around the hole, lit ember and violet by the disc. It lives in the lensed star
    // frame, so it is dragged round the shadow together with the stars.
    float near=smoothstep(-0.2,0.9,facing);
    float warp=fbm(s*1.1+vec3(5.0,2.0,8.0),3,footprint*1.1);
    float dust=fbm(s*2.6+warp*1.6,4,footprint*2.6);
    sky+=mix(gHoleDustA,gHoleDustB,smoothstep(0.40,0.66,warp))*smoothstep(0.50,0.80,dust)*(0.012+0.05*near*near);
    if (facing<0.5) return vec4(sky,1.0);
    vec3 right=normalize(cross(HOLE_CENTER,vec3(0.0,1.0,0.0))), up=cross(right,HOLE_CENTER);
    const float ROLL=0.20, TILT=0.13;
    vec2 uv=mat2(cos(ROLL),sin(ROLL),-sin(ROLL),cos(ROLL))*vec2(dot(rd,right),dot(rd,up))/(facing*HOLE_RADIUS);
    float pixel=footprint/(facing*HOLE_RADIUS);
    float r=length(uv);
    if (r>10.0) return vec4(sky,1.0);
    vec3 color=sky;
    // The hot gas lights the dust around it.
    color+=gHoleGlow*exp(-length(uv*vec2(0.45,1.0))*0.75)*0.050*(1.0-0.35*uv.x/max(r,1.0));
    // Faint relativistic jets along the spin axis, with knots streaming outward.
    float h=abs(uv.y), w=0.05+0.045*h;
    float knots=0.45+0.55*noise3(vec3(uv.x*2.0,h*1.3-time*0.35,sign(uv.y)*3.0));
    color+=gHoleJet*exp(-square(uv.x/w))*smoothstep(0.9,1.8,h)*exp(-h*0.55)*knots*0.14;
    // The event horizon's shadow: nothing comes out of it.
    float shadow=smoothstep(1.0-pixel,1.0+pixel,r);
    float visible=shadow;
    color*=shadow;
    // Light from the far half of the disc is bent over the top of the hole, and light from its underside
    // round the bottom: close to the shadow the disc appears tipped up toward the viewer.
    float lens=exp(-max(r-1.0,0.0)/0.5);
    bool above=uv.y>0.0;
    float squash=above ? TILT+(0.95-TILT)*lens : TILT+(0.60-TILT)*lens;
    vec2 p=vec2(uv.x,uv.y/squash);
    float rho=length(p), cover;
    float share=above ? 1.0 : 0.5*smoothstep(0.12,0.45,lens);
    vec3 image=holeDisc(rho,p/max(rho,1e-4),time,pixel/squash,mix(0.4,1.0,smoothstep(TILT,0.5,squash)),cover)*share*shadow;
    cover*=share*0.8;
    color=color*(1.0-cover)+image;
    visible*=1.0-cover;
    // Photon ring: light that circled the hole before escaping, brightest on the approaching side.
    float side=1.0-0.5*uv.x/max(r,1e-3);
    color+=gHoleRing*exp(-square((r-1.035)/max(0.018,pixel*0.8)))*side*side*1.6;
    color+=gHoleEdge*exp(-max(r-1.0,0.0)*5.0)*shadow*side*0.10;
    // The near half of the disc crosses in front of the shadow.
    if (!above) {
        vec2 q=vec2(uv.x,uv.y/TILT);
        float nearRho=length(q), nearCover;
        vec3 front=holeDisc(nearRho,q/max(nearRho,1e-4),time,pixel/TILT,0.4,nearCover);
        color=color*(1.0-nearCover)+front;
        visible*=1.0-nearCover;
    }
    return vec4(color,visible);
}

// ---------------------------------------------------------------- clouds

float cloudShape(vec3 p, float wind, bool detailed) {
    p.xz+=vec2(wind,wind*0.34)+Atmos.yz*0.035;
    int style=skyStyle();
    bool sakura = style==6, solstice = style==8;
    // Gently sheared spring clouds, soft rather than streaked; thin, drawn-out wisps for the golden hour.
    if (sakura) p.xz=mat2(0.94,-0.34,0.34,0.94)*p.xz*vec2(0.72,1.05);
    else if (solstice) p.xz=mat2(0.98,-0.20,0.20,0.98)*p.xz*vec2(0.62,1.10);
    // Storm decks: a broad, slowly varying warp breaks the regular, radially streaked look into irregular masses.
    if (gStorm>0.05) {
        float turn=noise3(vec3(p.xz*0.17,1.9))*6.2831853;
        p.xz+=vec2(cos(turn),sin(turn))*1.3*gStorm;
    }
    float height=(p.y-1.4)/0.95;
    if (height<0.0 || height>1.0) return 0.0;
    float coverage=gCoverage;
    float threshold=0.76-coverage*0.56;
    // Flat bases and domed tops: the cloud thins with height unless its mass is strong.
    float dome=height*height*0.38;
    // Density is zero at or below the threshold, and erosion can lift the field by at most 0.095. Each noise
    // octave is in 0..1, so the octaves not yet sampled add at most 0.30 + 0.14: most of the sky is rejected
    // after one noise lookup instead of three, with exactly the same result.
    float reach=detailed ? threshold-0.095 : threshold;
    float n0=noise3(p*0.55)*0.56;
    if (n0+0.44-dome<=reach) return 0.0;
    float n1=noise3(p*1.23+vec3(3.1,0.0,1.7))*0.30;
    if (n0+n1+0.14-dome<=reach) return 0.0;
    float field=n0+n1+noise3(p*2.71+vec3(7.0,2.0,5.0))*0.14-dome;
    float base=field+dome;
    if (field<=reach) return 0.0;
    if (detailed) {
        // Billowing detail moves the cloud boundary itself (cauliflower outlines, wispy rims).
        float erosion=noise3(p*4.7+base*1.5);
        if (Settings.z>0.5) erosion=erosion*0.66+noise3(p*11.3+erosion)*0.34;
        if (Settings.z>2.5) erosion=erosion*0.85+noise3(p*25.0)*0.15;
        field+=(erosion-0.5)*0.24-0.025;
    }
    float density=smoothstep(threshold,threshold+0.09,field);
    density*=smoothstep(0.0,0.08,height)*(1.0-smoothstep(0.82,1.0,height));
    return density*smoothstep(0.0,0.06,coverage)*(sakura ? 0.72 : solstice ? 0.62 : 1.0);
}

vec4 clouds(vec3 rd, vec3 sun, vec3 moon, float time, float day, float moonUp, vec3 zenith) {
    // Keep a structured cloud ceiling in storms; zero depth preserves the smooth-mist option.
    if (rd.y<=0.015 || gCoverage<=0.001 || (gStorm>0.97 && Ambient.y<0.001)) return vec4(0.0);
    // The eclipse and lightning skies stay clear: the corona and the veins are the only events in them.
    if (skyStyle()==7 || skyStyle()==9) return vec4(0.0);
    int steps=int(Settings.w);
    float start=1.4/rd.y, finish=min(2.35/rd.y,24.0);
    if (finish<=start) return vec4(0.0);
    // Steps follow the path length through the layer: steep rays need far fewer samples.
    // The Poor tier lets steep rays go down to 8 samples; the jittered start hides the coarser steps.
    steps=max(Settings.z<-0.5 ? 8 : 14,int(float(steps)*clamp((finish-start)/7.0,0.22,1.0)));
    int themeCloudStyle = skyStyle();
    bool softThemeClouds = themeCloudStyle==6 || themeCloudStyle==8;
    // Stable, sufficiently dense integration prevents the stippling visible in light clouds.
    if (softThemeClouds) steps=max(steps,Settings.z<-0.5 ? 24 : 48);
    float dt=(finish-start)/float(steps), transmission=1.0;
    // A continuous phase on the sky keeps the illuminated edges coherent across frames and reflections.
    float jitter=softThemeClouds ? 0.5 : 0.30+0.40*noise3(rd*19.0);
    vec3 color=vec3(0.0);
    float rain=clamp(Weather.x,0.0,1.0);
    float wind=time*mix(0.015,0.05,rain);
    // Key light: the sun until shortly after sunset, then the moon.
    bool sunLit=sun.y>-0.09;
    vec3 lightDirection=sunLit ? sun : moon;
    float sunHeight=smoothstep(-0.09,0.35,sun.y);
    // Ember red at the horizon, gold through the golden hour, white by mid-morning.
    vec3 sunColor=mix(mix(vec3(1.0,0.24,0.06),vec3(1.0,0.44,0.14),smoothstep(-0.06,0.10,sun.y)),vec3(1.0,0.95,0.88),smoothstep(0.12,0.50,sun.y))
        *mix(0.40,2.7,sunHeight*sunHeight);
    vec3 lightColor=sunLit ? sunColor : vec3(0.55,0.66,0.90)*0.06*moonUp;
    // Heavy overcast is optically thick: dimmer, greyer and flatter.
    float heavy=smoothstep(0.72,1.0,gCoverage);
    lightColor*=(1.0-heavy*0.55)*mix(1.0,0.32,rain);
    float mu=dot(rd,lightDirection);
    float phase=mix(henyeyGreenstein(mu,0.62),henyeyGreenstein(mu,-0.25),0.35)*4.0*PI;
    // Silver lining: thin cloud edges in front of the light scatter it straight on toward the eye.
    phase+=min(henyeyGreenstein(mu,0.90)*4.0*PI,40.0)*0.05;
    vec3 ambientTop=mix(zenith*mix(1.6,2.2,day),vec3(0.07,0.075,0.085)*day,heavy*0.6)+vec3(0.0003,0.0005,0.0009);
    vec3 ambientBottom=mix(vec3(0.0008,0.001,0.0016),vec3(0.10,0.11,0.12),day);
    if (skyStyle()==6) {
        // Warm, softly illuminated cloud mass, without clipped white highlights.
        lightColor *= mix(vec3(0.40,0.33,0.46),vec3(0.50,0.40,0.40),day);
        ambientTop *= vec3(0.86,0.78,0.90);
        ambientBottom = mix(vec3(0.0014,0.0010,0.0020),vec3(0.090,0.068,0.084),day);
    }
    if (skyStyle()==7) {
        lightColor *= vec3(0.31,0.29,0.30);
        ambientTop *= 0.55; ambientBottom *= 0.55;
    } else if (skyStyle()==8) {
        // Low golden sun: bright honey rims toward the sun, darker cool-mauve undersides.
        lightColor = vec3(1.50,0.60,0.17);
        ambientTop = vec3(0.105,0.075,0.125);
        ambientBottom = vec3(0.030,0.020,0.036);
    }
    if (skyStyle()>=12) {
        // Painted skies: the volume takes the colours of the painted clouds behind it.
        lightColor*=mix(vec3(1.0),gSceneRim,0.6);
        ambientTop=mix(ambientTop,unpaint(gSceneLit)*0.45,0.6);
        ambientBottom=mix(ambientBottom,unpaint(gSceneShade)*0.40,0.7);
    }
    // Storm decks: slate-grey and flat, darkest at the base.
    ambientTop=mix(ambientTop,vec3(0.055,0.06,0.07)*day+vec3(0.0012,0.0015,0.0021),rain*0.75);
    ambientBottom=mix(ambientBottom,vec3(0.020,0.022,0.027)*day+vec3(0.0006,0.0008,0.0011),rain*0.8);

    for (int i=0; i<128; ++i) {
        if (i>=steps || transmission<0.035) break;
        vec3 p=rd*(start+(float(i)+jitter)*dt);
        float density=cloudShape(p,wind,true);
        if (density>0.001) {
            float shade=cloudShape(p+lightDirection*0.09,wind,true)*0.6+cloudShape(p+lightDirection*0.32,wind,false);
            if (Settings.z>2.5) shade+=cloudShape(p+lightDirection*0.7,wind,false)*0.6;
            // Direct light with soft multiple-scattering lobe; grey, self-shadowed bases.
            float beer=exp(-shade*4.2)+exp(-shade*1.1)*0.22;
            float powder=1.0-exp(-density*5.0);
            float height=clamp((p.y-1.4)/0.95,0.0,1.0);
            vec3 ambient=mix(ambientBottom,ambientTop,height*0.75+0.25)*mix(0.55,1.0,height);
            vec3 lighting=lightColor*beer*phase*mix(0.45,1.0,powder)+ambient;

            float extinction=density*3.6;
            float alpha=1.0-exp(-extinction*dt);
            color+=transmission*alpha*lighting;
            transmission*=1.0-alpha;
        }
    }
    // Fair-weather clouds thin out toward the horizon; a storm deck reaches all the way down.
    float fade=smoothstep(mix(0.03,0.005,gStorm),mix(0.2,0.10,gStorm),rd.y)
        *mix(1.0,clamp(Ambient.y,0.0,1.0),gStorm);
    return vec4(color*fade,(1.0-transmission)*fade);
}

#ifdef CLOUD_CACHE_READ
// A hemi-octahedral map puts the zenith in the centre and the entire horizon on the
// perimeter. The main camera and every reflected ray share the same continuous field.
vec4 skyLayer(vec3 rd) {
    if (rd.y<=0.0) return vec4(0.0);
    vec2 p=rd.xz/(abs(rd.x)+rd.y+abs(rd.z));
    return textureLod(CloudCache,vec2(p.x+p.y,p.y-p.x)*0.5+0.5,0.0);
}
#endif

// ---------------------------------------------------------------- storms

float dayFactor();

// Forked cloud-to-ground lightning, drawn in sky space with a pixel-aware core and soft glow.
vec3 lightningBolt(vec3 rd, float footprint) {
    float flash=Lightning.w;
    if (flash<=0.001) return vec3(0.0);
    vec3 direction=normalize(Lightning.xyz+vec3(0.0,1e-4,0.0));
    float top=asin(clamp(direction.y,-1.0,1.0)), elevation=asin(clamp(rd.y,-1.0,1.0));
    float azimuth=atan(rd.z,rd.x)-atan(direction.z,direction.x);
    azimuth=mod(azimuth+PI,2.0*PI)-PI;
    float u=azimuth*cos(elevation);
    vec3 glowAround=vec3(0.55,0.62,0.85)*flash*exp(-length(vec2(u,elevation-top*0.6))*4.5)*mix(0.22,0.04,dayFactor());
    // The bolt and its bloom fade out smoothly at the edges of their box, so the glow never ends in a straight cut.
    float window=(1.0 - smoothstep(top-0.02, top+0.10, elevation))*(1.0-smoothstep(top*0.9+0.04,top*0.9+0.22,abs(u)));
    if (window<=0.001 || elevation<-0.03) return glowAround;
    float t=clamp((top-elevation)/max(top,0.02),0.0,1.0);
    float seed=Weather.z;
    // A bold core that tapers toward the ground, with a wide soft bloom around it.
    float width=max(footprint*1.5,0.0012)*(1.0+0.6*(1.0-t));
    float channel=boltPath(t,seed,top);
    float d=abs(u-channel);
    float light=exp(-square(d/width))*3.6+exp(-d/(top*0.07+width*2.5))*0.55;
    // Forks leave the main channel and split again, as real lightning does.
    for (int branch=0; branch<5; ++branch) {
        float fb=float(branch);
        float start=0.10+0.15*fb+0.08*hash13(vec3(seed,fb,1.0));
        if (t<=start) continue;
        float along=t-start, length=0.30+0.20*hash13(vec3(seed,fb,2.0));
        float side=hash13(vec3(seed,fb,3.0))>0.5 ? 1.0 : -1.0;
        float x=boltPath(start,seed,top)+side*along*top*0.55+(boltPath(t*1.7+0.3,seed+13.0*(fb+1.0),top)-boltPath(start*1.7+0.3,seed+13.0*(fb+1.0),top))*0.7;
        float bd=abs(u-x), fade=1.0-smoothstep(length*0.45,length,along);
        float strength=branch<2 ? 1.0 : 0.65;
        light+=(exp(-square(bd/(width*0.75)))*1.6+exp(-bd/(top*0.035+width*2.0))*0.16)*fade*strength;
        // A smaller fork off the fork.
        float along2=max(along-length*0.35,0.0), x2=x+side*along2*top*0.45*(hash13(vec3(seed,fb,4.0))-0.2);
        float fade2=(1.0-smoothstep(length*0.25,length*0.6,along2))*smoothstep(0.0,0.02,along2);
        light+=exp(-square(abs(u-x2)/(width*0.6)))*0.9*fade2*fade*strength;
    }
    // The channel begins where the cloud does; it does not run on up into it as a straight line.
    float fromCloud=(1.0 - smoothstep(top-0.008, top+0.012, elevation));
    return vec3(0.82,0.88,1.0)*light*flash*7.0*smoothstep(-0.03,0.0,elevation)*window*fromCloud+glowAround;
}

float dayFactor() {
    vec3 sun=normalize(vec3(-sin(Clock.y),cos(Clock.y),0.0));
    return smoothstep(-0.12,0.22,sun.y);
}

// ---------------------------------------------------------------- high air

// Thin ice cloud far above the weather: long wind-drawn strands, lit gold and rose when the sun is low.
vec4 cirrus(vec3 rd, vec3 sun, vec3 moon, float time, float footprint, float day, float moonUp) {
    if (rd.y<=0.02) return vec4(0.0);
    vec2 uv=mat2(0.86,-0.51,0.51,0.86)*(rd.xz/(rd.y+0.16));
    uv+=vec2(time*0.0024,time*0.0007);
    float grain=footprint/(rd.y+0.16);
    float warp=fbm(vec3(uv*0.9,3.1),3,grain);
    float strands=fbm(vec3(uv.x*0.7+warp*1.3,uv.y*4.6+warp*2.2,8.4),4,grain*4.6);
    float patches=smoothstep(0.42,0.72,fbm(vec3(uv*0.34+7.0,1.7),3,grain));
    float mask=smoothstep(0.50,0.80,strands)*patches*smoothstep(0.02,0.16,rd.y);
    if (mask<=0.001) return vec4(0.0);
    float low=1.0-smoothstep(0.0,0.45,sun.y);
    vec3 high=mix(vec3(1.12,1.14,1.18),mix(vec3(1.25,0.66,0.46),vec3(1.20,0.48,0.56),smoothstep(0.0,0.5,rd.y)),low);
    vec3 color=mix(vec3(0.05,0.055,0.095)*(0.5+moonUp),high,smoothstep(-0.12,0.10,sun.y));
    float alpha=mask*0.52;
    return vec4(color*alpha,alpha);
}

// The bow stands opposite the sun at 42 degrees, red outermost, with a fainter reversed bow outside it.
vec3 rainbow(vec3 rd, vec3 sun) {
    float angle=acos(clamp(dot(rd,-sun),-1.0,1.0));
    float x=(angle-0.689)/0.0698;
    float y=(angle-0.873)/0.0750;
    vec3 inBand=(vec3(x)-vec3(0.80,0.50,0.20))/0.30, inOuter=(vec3(1.0-y)-vec3(0.80,0.50,0.20))/0.30;
    vec3 band=max(vec3(1.0)-inBand*inBand,vec3(0.0));
    vec3 outer=max(vec3(1.0)-inOuter*inOuter,vec3(0.0));
    return band*smoothstep(0.0,0.14,x)*(1.0-smoothstep(0.86,1.0,x))+outer*smoothstep(0.0,0.14,y)*(1.0-smoothstep(0.86,1.0,y))*0.28;
}

// ---------------------------------------------------------------- sun and moon

vec3 sunLight(vec3 rd, vec3 sun, float aa) {
    float distanceToSun=length(rd-sun);
    vec3 tint=mix(vec3(1.0,0.34,0.08),vec3(1.0,0.95,0.86),smoothstep(0.0,0.42,sun.y));
    if (skyStyle()==6) tint=mix(vec3(1.0,0.53,0.38),vec3(1.0,0.88,0.80),smoothstep(-0.02,0.3,sun.y));
    float disc=1.0-smoothstep(SUN_RADIUS-aa,SUN_RADIUS+aa,distanceToSun);
    float limb=sqrt(max(0.0,1.0-square(distanceToSun/SUN_RADIUS)));
    if (skyStyle()==8) {
        // A low golden sun that stays golden: bright enough to rule the sky, kept below the curve's white point,
        // with a restrained halo instead of a bloom.
        float radius=SUN_RADIUS*1.35;
        float goldDisc=1.0-smoothstep(radius-aa,radius+aa,distanceToSun);
        float goldLimb=sqrt(max(0.0,1.0-square(distanceToSun/radius)));
        vec3 gold=vec3(1.0,0.50,0.12);
        vec3 sunGlow=gold*goldDisc*(0.55+0.45*goldLimb)*2.6;
        sunGlow+=gold*(exp(-distanceToSun*distanceToSun*900.0)*0.45+exp(-distanceToSun*14.0)*0.07);
        return sunGlow*smoothstep(-0.03,0.0,rd.y+0.01);
    }
    // Close to the horizon the disc looks larger and refraction squashes it slightly.
    float low=1.0-smoothstep(0.0,0.30,sun.y);
    vec3 offset=rd-sun;
    offset.y*=1.0+0.18*low;
    float radius=SUN_RADIUS*(1.0+0.30*low), d=length(offset);
    disc=1.0-smoothstep(radius-aa,radius+aa,d);
    limb=sqrt(max(0.0,1.0-square(d/radius)));
    // Limb darkening: the edge of the disc is cooler and redder than its centre.
    vec3 color=mix(tint*vec3(1.0,0.72,0.50),tint,limb)*disc*(0.30+0.70*pow(limb,0.7))*60.0;
    // One unbroken falloff from the disc outward, the way bright light blooms, with no edge or ring anywhere in it.
    float bloom=radius*radius/(d*d+radius*radius*0.35);
    color+=tint*(bloom*(1.4+0.8*low)+exp(-d*7.0)*0.09+exp(-d*2.6)*0.030*(1.0+2.5*low));
    return color*smoothstep(-0.03,0.0,rd.y+0.01);
}

// One crater per grid cell: a darker floor inside a bright raised rim.
float moonCraters(vec2 uv, float scale, float salt) {
    vec2 grid=uv*scale, cell=floor(grid);
    vec3 seed=hash33(vec3(cell,salt));
    float radius=0.07+0.20*seed.x*seed.x, d=length(grid-(cell+0.3+seed.yz*0.4));
    return exp(-square((d-radius)/0.035))*0.5-(1.0-smoothstep(radius*0.6,radius,d))*0.35;
}

vec3 moonDisc(vec3 rd, vec3 moon, float aa, float footprint, float night, float phaseIndex, float radius) {
    float distanceToMoon=length(rd-moon);
    float phase=phaseIndex*PI*0.25;
    // The glow follows the phase: a full moon floods the sky around it, a thin crescent barely does.
    float full=0.5+0.5*cos(phase);
    vec3 halo=vec3(0.32,0.42,0.66)*(exp(-distanceToMoon*distanceToMoon*420.0)*0.07+exp(-distanceToMoon*10.0)*0.014
        +exp(-distanceToMoon*3.0)*0.0035)*night*(0.2+0.8*full);
    if (skyStyle()==0) {
        // Natural nights: the moon blooms the way the sun does.
        halo*=2.2;
        halo+=vec3(0.55,0.68,1.0)*radius*radius/(distanceToMoon*distanceToMoon+radius*radius*0.6)*0.55*night*(0.2+0.8*full);
    }
    vec3 warmth=skyStyle()==6 ? vec3(1.08,0.90,1.04) : vec3(1.0);
    if (distanceToMoon>radius+aa) return halo*warmth;
    float disc=1.0-smoothstep(radius-aa,radius+aa,distanceToMoon);
    vec3 right=normalize(cross(moon,vec3(0,0,1))), up=cross(right,moon);
    vec2 uv=vec2(dot(rd,right),dot(rd,up))/radius;
    float surfaceZ=sqrt(max(0.0,1.0-dot(uv,uv)));
    float pixel=footprint/radius;
    // Dusty regolith scatters light back toward its source, so the lit face is evenly bright right up to
    // the limb, and the terminator is a soft edge.
    float facing=uv.x*sin(phase)+surfaceZ*cos(phase);
    float lighting=smoothstep(-0.03,0.10,facing)*(0.62+0.38*sqrt(clamp(facing,0.0,1.0)));
    // Dark basalt seas among bright highlands, craters, and one young crater with bright rays.
    float seas=smoothstep(0.44,0.58,fbm(vec3(uv*2.3+vec2(1.7,0.4),3.7),5,pixel*2.3));
    float rough=fbm(vec3(uv*8.0,1.3),4,pixel*8.0)-0.5;
    float albedo=mix(0.84+0.30*rough,0.30+0.14*rough,seas);
    float fine=1.0-smoothstep(0.04,0.14,pixel);
    albedo+=(moonCraters(uv,5.0,2.0)*0.13+moonCraters(uv+3.7,11.0,8.0)*0.07)*fine*mix(1.0,0.5,seas);
    vec2 fromCrater=uv-vec2(0.16,-0.60);
    float span=length(fromCrater);
    float rays=pow(noise3(vec3(fromCrater/max(span,1e-3)*5.0,2.0)),3.0)*exp(-span*2.4)*smoothstep(0.03,0.10,span);
    albedo+=(rays*0.9+exp(-square(span/0.035))*0.25)*fine;
    // A rising or setting moon is amber; high up it is a cool silver.
    vec3 tone=mix(vec3(1.0,0.70,0.42),vec3(0.84,0.88,0.96),smoothstep(0.02,0.35,moon.y));
    // Earthshine: the unlit part is faintly visible, never a black hole in the sky.
    vec3 color=tone*disc*max(albedo,0.0)*(lighting*(0.82+surfaceZ*0.22)*1.15+vec3(0.55,0.70,1.0)*0.012)*night;
    if (skyStyle()==0) color*=1.7;
    return (color+halo)*warmth;
}

vec3 moonLight(vec3 rd, vec3 moon, float aa, float footprint, float night) {
    return moonDisc(rd,moon,aa,footprint,night,Celestial.y,MOON_RADIUS);
}

// ---------------------------------------------------------------- composition

vec3 filmic(vec3 x) {
    return clamp(x*(2.51*x+0.03)/(x*(2.43*x+0.59)+0.14),0.0,1.0);
}

// The shared tail of every sky: one filmic grade, horizon and storm fog, cave fog and dither.
vec4 finishSky(vec3 color, vec3 rd, float day, float footprint, float time) {
    vec3 bolt=gStorm>0.001 ? lightningBolt(rd,footprint) : vec3(0.0);

    color=filmic(color*Settings.x*1.15);
    color=pow(color,vec3(1.0/2.2));
    // Keep light haze at the true horizon and put the full fog blend deep below it (disabled for full-sphere cosmic skies).
    int fStyle=skyStyle();
    bool fullSphere=fStyle>=18 || fStyle==4 || ((fStyle==7 || fStyle==11) && paletteOn());
    float lowerFog=fullSphere ? 0.0 : (1.0-smoothstep(-0.7,-0.42,rd.y));
    float horizonHaze=exp(-square((rd.y+0.06)*6.0))*mix(fullSphere ? 0.015 : 0.03,0.14,day);
    // World Colours fog: a broad band so distant land and sky fade into the same colour.
    horizonHaze+=Ambient.z*exp(-square(max(rd.y,0.0)*3.2));
#ifdef SKY_ART
    if (PaletteCloud.w > .5) {
        lowerFog=0.0;
        horizonHaze*=smoothstep(-.30,.0,rd.y);
    }
#endif
    color=mix(color,FogColor.rgb*gFogShade,clamp(lowerFog+horizonHaze,0.0,1.0));
    // Distance mist merges with terrain at the horizon while preserving depth in the storm ceiling.
    if (gStorm>0.001) {
        float overhead=smoothstep(-0.05,0.75,rd.y);
#ifdef SKY_ART
        if (PaletteCloud.w>.5) overhead=smoothstep(.0,.75,abs(rd.y));
#endif
        vec3 mist=FogColor.rgb*mix(1.0,0.80,overhead);
        mist*=1.0+(noise3(vec3(rd.xz/(abs(rd.y)+0.35)*0.8,time*0.01))-0.5)*0.06;
        // "Sky through mist": the horizon stays matched to the world fog, the sky opens up overhead.
        float ceilingVisibility=clamp(Atmos.x,0.0,1.0)*0.8;
        ceilingVisibility=max(ceilingVisibility,clamp(Ambient.y,0.0,1.0)*0.88);
        color=mix(color,mist,gStorm*(1.0-ceilingVisibility*overhead));
        vec3 direction=normalize(Lightning.xyz+vec3(0.0,1e-4,0.0));
        float glow=exp(-length(rd-direction)*2.6);
        color+=vec3(0.50,0.58,0.82)*Lightning.w*(0.035+0.25*glow);
        color+=(vec3(1.0)-exp(-bolt*0.6))*0.55;
    }
    // Underground and in thick biome fog, the sky is the fog: no bright sky through cave openings.
    color=mix(color,FogColor.rgb,clamp(Ambient.x,0.0,1.0));
    float dither=(hash13(vec3(gl_FragCoord.xy,0.0))-hash13(vec3(gl_FragCoord.yx,5.0)))/255.0;
    return vec4(clamp(color+dither,0.0,1.0),1.0);
}

// ---------------------------------------------------------------- picture skies (ordinals 12 and up)

// Six painted skies. Each has its signature palette at its own hour and matching ones for the rest of the day; the
// sun, moon and stars are the real ones, and volumetric clouds drift in front of the painted cloud layer.
// Colours are authored as the display colours of the picture and turned into linear light once (unpaint), so the
// shared filmic tail lands back on them; lights (sun, moon, stars, Milky Way, aurora) are added in linear light.

struct Scene {
    vec3 zenith, upper, lower, horizon;   // display colours from overhead down to the horizon
    float upperAt, lowerAt;               // heights (rd.y) of the two middle stops
    vec3 warmHorizon, warmLower;          // the same stops toward the sun, where its light warms the sky
    float warmReach;                      // how far round the horizon the warmth spreads (higher: narrower)
    vec3 below;                           // display colour of the haze below the horizon
    vec3 glow; float glowSize;            // display glow round the sun, sitting on the horizon
    vec3 sun; vec3 sunTint; float sunSize; // sun direction, linear disc colour, size (0: no disc)
    vec3 moon;                           // current lunar direction
    float stars, milky, starLow;          // star and star band strength, height they fade in from
    float frameYaw;                       // heading (degrees) where the brightest part of the band sits
    vec3 milkyTint;                       // colour of the band in this scene
    // Painted clouds: 0 wind-drawn strands, 1 billows, 2 a soft deck.
    int kind;
    float cover, soft, scale, streak, angle, drift, top;
    vec3 shade, lit, rim; float rimStrength;
    float puff;                           // how bumpy cloud outlines are
    float haze;                           // how far low clouds dissolve into the horizon
    vec3 light;                           // where the clouds are lit from
};

// Display colour (0..1) to the linear light that the filmic curve and gamma turn back into it at brightness 1.
vec3 unpaint(vec3 display) {
    vec3 f=pow(clamp(display,vec3(0.0),vec3(0.985)),vec3(2.2));
    vec3 b=0.03-0.59*f, a=2.51-2.43*f;
    return (-b+sqrt(b*b+4.0*a*f*0.14))/(2.0*a)/1.15;
}

// Screen blend in display space: light laid over paint without clipping.
vec3 screen(vec3 base, vec3 light) { return 1.0-(1.0-base)*(1.0-clamp(light,0.0,1.0)); }

// A direction from a heading (degrees, the preview camera yaw: 0 south, 90 west, 180 north, 270 east) and an elevation.
vec3 heading(float yaw, float elevation) {
    float a=radians(yaw), e=radians(elevation);
    return vec3(-sin(a)*cos(e),sin(e),cos(a)*cos(e));
}

Scene pictureScene(int style) {
    Scene c;
    // Defaults: no sun disc, no moon, no stars, clouds over the whole dome.
    c.upperAt=0.45; c.lowerAt=0.12; c.warmReach=2.0; c.glowSize=0.0; c.glow=vec3(0.0);
    c.sunSize=0.0; c.sunTint=vec3(1.0); c.moon=vec3(0.0,-1.0,0.0);
    c.stars=0.0; c.milky=0.0; c.starLow=0.25; c.frameYaw=0.0; c.milkyTint=vec3(1.0);
    c.kind=1; c.cover=0.4; c.soft=0.08; c.scale=1.0; c.streak=1.0; c.angle=0.0; c.drift=0.004; c.top=2.0; c.rimStrength=0.6;
    c.puff=0.30; c.haze=0.45;
    if (style==12) {
        // Azure: luminous cobalt-to-cyan summer day with crisp sweeping cirrus.
        c.zenith=vec3(0.025,0.180,0.520); c.upper=vec3(0.040,0.360,0.780); c.lower=vec3(0.220,0.640,0.960); c.horizon=vec3(0.80,0.95,1.0);
        c.upperAt=0.52; c.lowerAt=0.18; c.warmHorizon=c.horizon; c.warmLower=c.lower; c.below=vec3(0.14,0.54,0.88);
        c.sun=heading(0.0,62.0); c.sunTint=vec3(1.0,0.97,0.90); c.sunSize=1.3;
        c.kind=0; c.top=0.88; c.cover=0.42; c.soft=0.12; c.scale=1.15; c.streak=1.9; c.angle=0.42; c.drift=0.004;
        c.shade=vec3(0.68,0.82,0.97); c.lit=vec3(0.98,0.99,1.0); c.rim=vec3(1.0); c.rimStrength=0.45; c.light=c.sun;
    } else if (style==13) {
        // Afterglow: deep twilight indigo through rose-magenta to warm gold-amber horizon.
        c.zenith=vec3(0.095,0.105,0.330); c.upper=vec3(0.320,0.230,0.530); c.lower=vec3(0.760,0.420,0.580); c.horizon=vec3(0.960,0.590,0.520);
        c.upperAt=0.44; c.lowerAt=0.18; c.warmHorizon=vec3(1.0,0.820,0.460); c.warmLower=vec3(0.995,0.590,0.440); c.warmReach=1.7;
        c.below=vec3(0.64,0.39,0.56); c.glow=vec3(1.0,0.87,0.48); c.glowSize=1.1;
        c.sun=heading(90.0,3.6); c.sunTint=vec3(1.0,0.91,0.64); c.sunSize=2.4;
        c.stars=0.85; c.milky=2.2; c.starLow=0.32; c.frameYaw=104.0; c.milkyTint=vec3(0.82,0.64,1.0);
        c.kind=1; c.cover=0.42; c.soft=0.13; c.scale=1.15; c.streak=1.45; c.angle=0.85; c.drift=0.0025; c.top=0.48;
        c.shade=vec3(0.34,0.22,0.40); c.lit=vec3(0.92,0.54,0.66); c.rim=vec3(1.0,0.78,0.50); c.rimStrength=1.1; c.light=c.sun;
        c.puff=0.28;
    } else if (style==14) {
        // Overcast: sculpted layered slate cloud deck with crisp silver-blue rifts.
        c.zenith=vec3(0.13,0.17,0.24); c.upper=vec3(0.20,0.25,0.33); c.lower=vec3(0.28,0.34,0.43); c.horizon=vec3(0.42,0.48,0.57);
        c.upperAt=0.52; c.lowerAt=0.12; c.warmHorizon=c.horizon; c.warmLower=c.lower; c.below=vec3(0.26,0.31,0.40);
        c.sun=heading(20.0,50.0);
        c.kind=2; c.cover=0.82; c.soft=0.16; c.scale=1.15; c.streak=1.35; c.angle=0.2; c.drift=0.003;
        c.shade=vec3(0.095,0.125,0.185); c.lit=vec3(0.46,0.52,0.61); c.rim=vec3(0.70,0.76,0.84); c.rimStrength=0.55; c.light=c.sun;
    } else if (style==15) {
        // Daybreak: deep sea-teal zenith easing through mint-jade to luminous gold dawn.
        c.zenith=vec3(0.015,0.175,0.310); c.upper=vec3(0.085,0.420,0.520); c.lower=vec3(0.320,0.740,0.640); c.horizon=vec3(0.62,0.92,0.66);
        c.upperAt=0.45; c.lowerAt=0.17; c.warmHorizon=vec3(1.0,0.920,0.600); c.warmLower=vec3(0.48,0.88,0.62); c.warmReach=1.55;
        c.below=vec3(0.48,0.70,0.66); c.glow=vec3(1.0,0.93,0.58); c.glowSize=1.05;
        c.sun=heading(270.0,3.4); c.sunTint=vec3(1.0,0.95,0.76); c.sunSize=2.3;
        c.stars=0.7; c.milky=1.6; c.starLow=0.35; c.frameYaw=262.0; c.milkyTint=vec3(0.64,0.84,1.0);
        c.kind=0; c.cover=0.46; c.scale=1.25; c.streak=2.2; c.drift=0.0025;
        c.shade=vec3(0.08,0.43,0.50); c.lit=vec3(0.66,0.94,0.68); c.rim=vec3(1.0,0.96,0.82); c.rimStrength=0.85; c.light=c.sun;
    } else if (style==16) {
        // Twilight: velvet indigo zenith melting through periwinkle-violet to crisp rose dusk.
        c.zenith=vec3(0.004,0.025,0.160); c.upper=vec3(0.040,0.095,0.400); c.lower=vec3(0.300,0.230,0.660); c.horizon=vec3(0.800,0.470,0.720);
        c.upperAt=0.48; c.lowerAt=0.14; c.warmHorizon=vec3(0.950,0.560,0.720); c.warmLower=vec3(0.440,0.290,0.720); c.warmReach=1.25;
        c.below=vec3(0.42,0.30,0.62);
        c.sun=heading(90.0,-7.0);
        c.stars=0.95; c.starLow=0.30; c.frameYaw=60.0;
        c.kind=0; c.cover=0.34; c.soft=0.16; c.scale=2.2; c.streak=2.4; c.angle=0.7; c.drift=0.003; c.top=0.68;
        c.shade=vec3(0.180,0.150,0.460); c.lit=vec3(0.460,0.310,0.680); c.rim=vec3(1.0,0.620,0.700); c.rimStrength=1.0; c.light=c.sun;
    } else if (style==17) {
        // Polar Night: deep blue, blue-cyan aurora in the north, a crescent moon, the Milky Way,
        // moonlit cumulus low down and a bright line along the horizon.
        c.zenith=vec3(0.000,0.040,0.150); c.upper=vec3(0.010,0.100,0.300); c.lower=vec3(0.060,0.250,0.580); c.horizon=vec3(0.250,0.560,0.900);
        c.upperAt=0.40; c.lowerAt=0.10; c.warmHorizon=c.horizon; c.warmLower=c.lower; c.below=vec3(0.10,0.24,0.52);
        c.sun=heading(180.0,-30.0);
        c.stars=0.7; c.milky=0.7; c.starLow=0.12; c.frameYaw=168.0; c.milkyTint=vec3(0.70,0.80,1.0);
        c.kind=1; c.cover=0.36; c.soft=0.05; c.scale=1.0; c.streak=1.3; c.angle=0.4; c.drift=0.003; c.top=0.34;
        c.shade=vec3(0.070,0.150,0.360); c.lit=vec3(0.300,0.420,0.700); c.rim=vec3(0.760,0.840,0.980); c.rimStrength=0.9; c.light=c.moon;
    }
    return c;
}

// The painted backdrop: the gradient, warmer toward the sun, and the glow the sun lays along the horizon.
vec3 sceneBackdrop(Scene c, vec3 rd) {
    float y=max(rd.y,0.0);
    vec2 flatRay=normalize(rd.xz+vec2(1e-5,0.0)), flatSun=normalize(c.sun.xz+vec2(1e-5,0.0));
    float toward=pow(clamp(dot(flatRay,flatSun)*0.5+0.5,0.0,1.0),c.warmReach);
    vec3 horizon=mix(c.horizon,c.warmHorizon,toward), lower=mix(c.lower,c.warmLower,toward*0.8);
    vec3 col=mix(horizon,lower,smoothstep(0.0,c.lowerAt,y));
    col=mix(col,c.upper,smoothstep(c.lowerAt*0.6,c.upperAt,y));
    col=mix(col,c.zenith,smoothstep(c.upperAt*0.7,1.0,y));
    if (c.glowSize>0.0) {
        float mu=max(dot(rd,c.sun),0.0);
        float band=exp(-y*16.0/c.glowSize)*pow(toward,1.6)*0.9+pow(mu,90.0/c.glowSize)*0.8+pow(mu,9.0/c.glowSize)*exp(-y*5.0)*0.35;
        col=screen(col,c.glow*band);
    }
    if (rd.y<0.0) col=mix(col,c.below,smoothstep(0.0,0.30,-rd.y));
    return col;
}

// One painted cloud field on a high dome. q is the layer coordinate; returns the coverage and, in thick, a wider
// measure of how deep inside a cloud the point lies.
float paintField(vec2 q, vec3 rd, Scene c, float cover, float grain, float footprint, out float thick) {
    float threshold=0.68-cover*0.32;
    float warp=fbm(vec3(q*0.26,5.3),3,grain*0.26);
    float n=fbm(vec3(q+(warp-0.5)*(c.kind==2 ? 0.85 : 1.05),2.2),c.kind==2 ? 6 : 6,grain);
    if (c.kind==1) {
        float puffs=fbm(rd*22.0+vec3(q.x*0.12,4.0,q.y*0.12),4,footprint*22.0);
        n+=(puffs-0.5)*c.puff;
    }
    if (c.kind==2) {
        // Crisp layered stratocumulus deck with bright silver breaks between dark bellies.
        float rolls=fbm(vec3(q*2.35+vec2(warp*0.7,-warp*0.4),8.0+1.4*n),5,grain*2.35);
        float fine=fbm(vec3(q*5.8,2.7+rolls),4,grain*5.8);
        n=n*0.62+rolls*0.26+fine*0.12;
        thick=smoothstep(0.32,0.72,n);
        return smoothstep(0.22,0.44,n)*0.94+0.04;
    }
    thick=smoothstep(threshold,threshold+0.20,n);
    return smoothstep(threshold,threshold+c.soft,n);
}

// The painted cloud layer: rgb display colour, a coverage. Rims facing the light catch it; the bodies stay shaded.
vec4 paintedClouds(Scene c, vec3 rd, float footprint, float time, float cover, out float edgeLight) {
    edgeLight=0.0;
    if (rd.y<=0.0 || cover<=0.0) return vec4(0.0);
    float window=smoothstep(0.0,0.05,rd.y)*(1.0-smoothstep(c.top*0.6,c.top,rd.y));
    if (window<=0.0) return vec4(0.0);
    if (c.kind==0) {
        // Sweeping wind-sheared cirrus wisps projected onto a gentle high dome (no wriggling noodles).
        float lift=rd.y+0.28;
        vec2 p=mat2(cos(c.angle),sin(c.angle),-sin(c.angle),cos(c.angle))*(rd.xz/lift)*c.scale+vec2(time*c.drift,0.0);
        float grain=footprint*c.scale/lift;
        float shear=fbm(vec3(p*vec2(0.45,0.65),3.7),3,grain*0.55)-0.5;
        vec2 q=vec2(p.x*0.72,p.y*c.streak*0.92)+vec2(shear*0.75,shear*0.28);
        float banks=fbm(vec3(q*0.62+vec2(2.3,5.1),1.4),4,grain*0.62);
        float wisps=fbm(vec3(q*vec2(1.45,3.2)+vec2(banks*0.85,0.0),4.2),5,grain*2.2);
        float silk=fbm(vec3(q*vec2(3.1,6.4)+vec2(wisps*0.45,0.0),7.9),4,grain*4.8);
        float density=smoothstep(0.36,0.72,banks)*smoothstep(0.36,0.78,wisps*0.72+silk*0.28);
        float nearSun=pow(max(dot(rd,c.light),0.0),3.0);
        vec3 ice=mix(c.shade,c.lit,smoothstep(0.25,0.80,wisps*0.65+silk*0.35));
        ice=mix(ice,c.rim,clamp(c.rimStrength*(0.28*silk+0.55*nearSun),0.0,1.0));
        return vec4(ice,density*window*0.58);
    }
    // Intersection with a curved layer. The horizon stays finite and distant wisps keep their shape.
    float curvature=0.18;
    float lift=(rd.y+sqrt(rd.y*rd.y+curvature))/(1.0+sqrt(1.0+curvature));
    mat2 turn=mat2(cos(c.angle),sin(c.angle),-sin(c.angle),cos(c.angle));
    vec2 stretch=vec2(1.0,c.streak)*c.scale;
    vec2 q=turn*(rd.xz/lift)*stretch+vec2(time*c.drift,0.0);
    // Project the pixel footprint onto the cloud plane, including foreshortening at the horizon.
    float grain=footprint*c.scale*c.streak/(lift*sqrt(rd.y*rd.y+curvature));
    float thick;
    float alpha=paintField(q,rd,c,cover,grain,footprint,thick);
    alpha*=window;
    if (alpha<=0.002) return vec4(0.0);
    // Toward the light on the layer: where the cloud thins that way, its edge faces the light.
    float lightLift=(c.light.y+sqrt(c.light.y*c.light.y+curvature))/(1.0+sqrt(1.0+curvature));
    vec2 lightOnLayer=turn*(c.light.xz/lightLift)*stretch+vec2(time*c.drift,0.0);
    vec2 toLight=normalize(lightOnLayer-q+vec2(1e-5,0.0));
    float thickAhead;
    float ahead=paintField(q+toLight*0.10,rd,c,cover,grain,footprint,thickAhead);
    float rim=clamp((alpha/max(window,1e-3)-ahead)*1.3+(thick-thickAhead)*1.1,0.0,1.0);
    float near=pow(max(dot(rd,c.light),0.0),4.0);
    edgeLight=rim;
    vec3 col=mix(c.lit,c.shade,thick);
    col=mix(col,c.rim,clamp(rim*c.rimStrength*(0.45+0.55*near)+near*0.25*(1.0-thick),0.0,1.0));
    // Distance: low clouds dissolve into the horizon haze.
    col=mix(col,sceneBackdrop(c,rd),(1.0-smoothstep(0.0,0.18,rd.y))*c.haze);
    return vec4(col,alpha);
}

vec3 sceneSun(vec3 rd, Scene c, float aa) {
    if (c.sunSize<=0.0) return vec3(0.0);
    float d=length(rd-c.sun), r=SUN_RADIUS*c.sunSize;
    float disc=1.0-smoothstep(r-aa,r+aa,d);
    vec3 light=c.sunTint*disc*7.0+c.sunTint*(r*r/(d*d+r*r*0.4))*0.8+c.sunTint*exp(-d*12.0)*0.10;
    // A setting sun sits on the horizon: the far ground hides its lower half.
    return light*smoothstep(-0.004,0.003,rd.y);
}

// How much of the day, dusk/dawn and night palettes applies at this sun height (SkyStyle.fogColor uses the same).
vec3 sceneHours(float sunY) {
    float day=smoothstep(0.06,0.36,sunY), night=1.0-smoothstep(-0.26,-0.04,sunY);
    return vec3(day,1.0-day-night,night);
}

struct Hour { vec3 zenith, upper, lower, horizon, warm; };

// The hours a painted sky was not authored at, in its own colours. part: 0 day, 1 dusk and dawn, 2 night.
Hour otherHour(int style, int part) {
    if (part==0) {
        if (style==13) return Hour(vec3(0.45,0.23,0.57),vec3(0.77,0.39,0.69),vec3(0.96,0.57,0.73),vec3(1.0,0.73,0.82),vec3(1.0,0.81,0.74));
        if (style==15) return Hour(vec3(0.02,0.28,0.46),vec3(0.10,0.50,0.64),vec3(0.36,0.76,0.80),vec3(0.74,0.92,0.88),vec3(0.96,0.96,0.82));
        if (style==16) return Hour(vec3(0.08,0.16,0.52),vec3(0.24,0.34,0.78),vec3(0.52,0.58,0.92),vec3(0.80,0.78,0.97),vec3(0.96,0.84,0.94));
        return Hour(vec3(0.04,0.18,0.42),vec3(0.14,0.38,0.68),vec3(0.42,0.66,0.88),vec3(0.74,0.88,0.97),vec3(0.94,0.94,0.96));
    }
    if (part==1) {
        if (style==12) return Hour(vec3(0.05,0.13,0.38),vec3(0.18,0.30,0.62),vec3(0.62,0.52,0.70),vec3(0.95,0.66,0.52),vec3(1.0,0.78,0.42));
        if (style==14) return Hour(vec3(0.24,0.29,0.43),vec3(0.36,0.39,0.53),vec3(0.52,0.49,0.59),vec3(0.70,0.60,0.62),vec3(0.90,0.68,0.56));
        return Hour(vec3(0.03,0.08,0.28),vec3(0.10,0.18,0.46),vec3(0.36,0.36,0.68),vec3(0.70,0.58,0.80),vec3(0.96,0.70,0.66));
    }
    if (style==12) return Hour(vec3(0.005,0.030,0.110),vec3(0.010,0.060,0.180),vec3(0.030,0.110,0.270),vec3(0.080,0.190,0.370),vec3(0.080,0.190,0.370));
    if (style==13) return Hour(vec3(0.025,0.020,0.095),vec3(0.15,0.06,0.23),vec3(0.35,0.12,0.32),vec3(0.49,0.19,0.38),vec3(0.55,0.22,0.38));
    if (style==14) return Hour(vec3(0.045,0.060,0.095),vec3(0.065,0.085,0.130),vec3(0.085,0.110,0.165),vec3(0.120,0.150,0.215),vec3(0.120,0.150,0.215));
    if (style==15) return Hour(vec3(0.004,0.045,0.085),vec3(0.010,0.080,0.130),vec3(0.025,0.140,0.180),vec3(0.070,0.240,0.270),vec3(0.080,0.250,0.270));
    return Hour(vec3(0.005,0.015,0.090),vec3(0.020,0.035,0.170),vec3(0.080,0.075,0.270),vec3(0.180,0.140,0.370),vec3(0.200,0.140,0.370));
}

void addHour(inout Scene c, Hour h, int part, float w) {
    c.zenith+=h.zenith*w; c.upper+=h.upper*w; c.lower+=h.lower*w; c.horizon+=h.horizon*w;
    c.warmHorizon+=h.warm*w; c.warmLower+=mix(h.lower,h.warm,0.5)*w; c.below+=mix(h.horizon,h.lower,0.5)*0.9*w;
    vec3 lit=part==0 ? mix(vec3(0.98),h.horizon,0.15) : part==1 ? mix(h.horizon,h.warm,0.4) : h.horizon*1.5;
    vec3 shade=part==0 ? mix(h.lower,vec3(0.72),0.45) : part==1 ? mix(h.upper,h.lower,0.6) : h.lower;
    c.lit+=lit*w; c.shade+=shade*w; c.rim+=(part==2 ? h.horizon*2.0+0.10 : h.warm)*w;
}

// How far (radians) the sky has turned since the hour each scene was painted at. Its moon, stars and band turn along.
float sceneTurn(int style) {
    float own=style==13 ? 1.508 : style==15 ? 4.772 : style==16 ? 1.693 : style==17 ? PI : 0.3;
    return Clock.y-own;
}

vec3 turnSky(vec3 d, float turn) {
    float c=cos(turn), s=sin(turn);
    return vec3(d.x*c-d.y*s,d.x*s+d.y*c,d.z);
}

// Stars and band in the frame the scene was painted in.
vec3 sceneStars(vec3 rd, int style, float yaw) {
    vec3 d=turnSky(rd,-sceneTurn(style));
    float a=radians(yaw), ca=cos(a), sa=sin(a);
    return vec3(ca*d.x+sa*d.z,d.y,-sa*d.x+ca*d.z);
}

// The scene as it looks now: its signature palette at its own hour, blended into the others as the sun moves.
Scene sceneNow(int style, vec3 sun, vec3 moon) {
    Scene c=pictureScene(style);
    vec3 hours=sceneHours(sun.y);
    int own=style==12 || style==14 ? 0 : style==17 ? 2 : 1;
    float keep=own==0 ? hours.x : own==1 ? hours.y : hours.z;
    // Nights keep some of the scene's own colours, so its painted texture still glows through the dark.
    float ember=own==1 ? 0.38*hours.z : own==0 ? 0.14*hours.z : 0.0;
    float paint=keep+ember;
    c.zenith*=paint; c.upper*=paint; c.lower*=paint; c.horizon*=paint; c.warmHorizon*=paint; c.warmLower*=paint; c.below*=paint;
    c.lit*=paint; c.shade*=paint; c.rim*=paint;
    if (own!=0 && hours.x>0.0) addHour(c,otherHour(style,0),0,hours.x);
    if (own!=1 && hours.y>0.0) addHour(c,otherHour(style,1),1,hours.y);
    if (own!=2 && hours.z>0.0) addHour(c,otherHour(style,2),2,hours.z-ember);
    bool overcast=style==14;
    c.sun=sun;
    c.sunSize=overcast ? 0.0 : mix(1.2,own==1 ? max(c.sunSize,1.6) : 2.4,hours.y);
    c.sunTint=mix(vec3(1.0,0.80,0.50),vec3(1.0,0.97,0.90),hours.x);
    // Scenes painted with a glow round their sun keep exactly that one; Twilight was painted after sunset, so a faint one.
    if (c.glowSize<=0.0) { c.glow=c.warmHorizon; c.glowSize=overcast ? 0.0 : style==16 ? 0.35 : 1.0; }
    c.glowSize*=hours.y;
    c.moon=moon;
    // At its own hour a scene shows the stars it was painted with; every night has at least a good scattering.
    float nights=own==2 ? 0.0 : hours.z;
    c.stars=overcast ? 0.15*hours.z : max(c.stars*keep,0.9*nights);
    c.milky*=own==0 ? 0.0 : keep+nights;
    c.starLow*=1.0-0.5*nights;
    c.light=sun.y>-0.09 || own==1 && hours.y>0.3 ? sun : c.moon;
    return c;
}

// Painted billows and decks, the aurora behind them, and volumetric clouds in front. Fine ice strands are drawn per pixel.
vec4 pictureLayer(int style, Scene c, vec3 rd, vec3 sun, vec3 moon, float footprint, float time, float day, float moonUp) {
    vec4 cloud=vec4(0.0);
    if (c.kind!=0) {
        float edgeLight;
        cloud=paintedClouds(c,rd,footprint,time,c.cover,edgeLight);
        cloud.rgb=cloud.a>0.0 ? unpaint(cloud.rgb)*cloud.a : vec3(0.0);
    }
    float night=sceneHours(sun.y).z;
    if (style==17 && night>0.001 && gStorm<0.97) {
        gAuroraPalette=5;
        cloud.rgb+=aurora(rd,time,footprint)*0.90*night*(1.0-gStorm)*(1.0-cloud.a);
    }
    gSceneLit=c.lit; gSceneShade=c.shade; gSceneRim=c.rim;
    // Fair-weather volume stays scattered, so the painted sky behind it is what you see; a storm still closes over.
    float full=gCoverage;
    gCoverage*=mix(style==14 ? 0.22 : 0.62,1.0,gStorm);
    vec4 volume=clouds(rd,sun,moon,time,day,moonUp,unpaint(c.upper));
    gCoverage=full;
    return vec4(volume.rgb+cloud.rgb*(1.0-volume.a),volume.a+cloud.a*(1.0-volume.a));
}

// Clean sweeping high-altitude cirrus plumes for Azure and Daybreak (no wriggling stripes).
vec4 windSheets(Scene c, int style, vec3 rd, float footprint, float time) {
    if (rd.y<=0.0) return vec4(0.0);
    float altitude=smoothstep(0.01,0.10,rd.y);
    if (altitude<=0.0) return vec4(0.0);
    float lift=rd.y+0.26;
    vec2 p=(rd.xz/lift)*(style==15 ? 1.05 : 0.90)+vec2(time*c.drift*0.8,0.0);
    float grain=footprint/lift;
    float curl=fbm(vec3(p*0.52+vec2(1.4,3.1),time*0.002),3,grain*0.52)-0.5;
    vec2 q=vec2(p.x*0.78,p.y*(style==15 ? 2.35 : 1.55))+vec2(curl*0.55,curl*0.18);
    float patch_=fbm(vec3(q*0.75+vec2(4.1,2.2),1.8),4,grain*0.75);
    float streak=fbm(vec3(q*vec2(1.35,3.2)+vec2(patch_*0.7,0.0),5.3),5,grain*2.0);
    float wisp=fbm(vec3(q*vec2(3.0,6.2)+vec2(streak*0.4,0.0),9.1),4,grain*4.2);
    float density=smoothstep(0.40,0.74,patch_)*smoothstep(0.38,0.82,streak*0.68+wisp*0.32);
    float nearLight=pow(max(dot(rd,c.light),0.0),4.0);
    vec3 tint=mix(c.shade,c.lit,smoothstep(0.28,0.78,streak*0.6+wisp*0.4));
    tint=mix(tint,c.rim,clamp(0.35*wisp+0.50*nearLight,0.0,1.0));
    return vec4(tint,density*altitude*(style==15 ? 0.50 : 0.56));
}

vec3 starsAA(vec3 rd, vec3 s, float time, float band) {
    mat3x2 widths = starFootprint(s);
    if (Screen.w < 1.5) return stars(s, rd, time, band, widths);
    // Offset in the same frame used by the centre ray, including Singularity's lens.
    // This also avoids running the lens or scene rotation again for every tap.
    vec3 sx = dFdx(s), sy = dFdy(s);
    vec3 acc = vec3(0.0);
    // A draw-uniform trip count keeps the driver from generating twelve copies
    // of the star field. The same ordered offsets and weights are evaluated.
    bool high = Screen.w >= 2.5;
    int count = high ? 8 : 4;
    for (int k = 0; k < count; ++k) {
        vec2 offset = high ? RGSS8[k] : RGSS4[k & 3];
        vec3 r = normalize(rd + gRdDx * offset.x + gRdDy * offset.y);
        vec3 sk = normalize(s + sx * offset.x + sy * offset.y);
        acc += stars(sk, r, time, band, widths);
    }
    return acc * (high ? 0.125 : 0.25);
}

vec3 paintedSky(int style, vec3 rd, vec3 sun, vec3 moon, float footprint, float aa, float time, float day, float night, float moonUp) {
    Scene c=sceneNow(style,sun,moon);
    vec3 color=unpaint(sceneBackdrop(c,rd));
    // Painted skies show a scattering of stars, not a dense field.
    gStarScale=0.40;
    float clear=1.0-gStorm;
    float starMask=smoothstep(c.starLow,c.starLow+0.30,rd.y)*clear;
    if (starMask>0.0 && c.stars+c.milky>0.001) {
        vec3 s=sceneStars(rd,style,c.frameYaw);
        float band=0.0;
        if (c.milky>0.001) color+=milkyWay(s,footprint,band)*c.milkyTint*c.milky*starMask;
        color+=starsAA(rd,s,time,band)*c.stars*starMask;
    }
    if (night>0.001 && clear>0.5 && style!=14) color+=meteors(rd,time,footprint)*night*clear;
    // Dawn and twilight styles can show the moon as soon as daylight fades.
    bool twilightMoon=style>=15;
    float moonShown=twilightMoon ? 1.0-sceneHours(sun.y).x : night;
    if (Celestial.w>0.5 && moonShown>0.001 && c.moon.y>-0.1 && style!=14) {
        float subScale = max(Screen.w, 1.0);
        if (subScale > 1.5 && dot(rd, c.moon) > 0.985) {
            float subAa = max(footprint / subScale, 0.00008);
            float rMoon = MOON_RADIUS*(twilightMoon ? 2.7 : 1.6);
            vec3 mAcc = vec3(0.0);
            for (int k = 0; k < 4; ++k) {
                vec3 r = normalize(rd + gRdDx * RGSS4[k].x + gRdDy * RGSS4[k].y);
                mAcc += moonDisc(r,c.moon,subAa,footprint/subScale,moonShown,Celestial.y,rMoon)*smoothstep(-0.02,0.01,r.y);
            }
            color += mAcc * 0.25 * clear;
        } else {
            color+=moonDisc(rd,c.moon,aa,footprint,moonShown,Celestial.y,MOON_RADIUS*(twilightMoon ? 2.7 : 1.6))*smoothstep(-0.02,0.01,rd.y)*clear;
        }
    }
    if (Screen.w > 1.5 && dot(rd, c.sun) > 0.985) {
        float subAa = max(footprint / max(Screen.w, 1.0), 0.00008);
        vec3 sAcc = vec3(0.0);
        for (int k = 0; k < 4; ++k) {
            vec3 r = normalize(rd + gRdDx * RGSS4[k].x + gRdDy * RGSS4[k].y);
            sAcc += sceneSun(r,c,subAa);
        }
        color += sAcc * 0.25 * smoothstep(-0.06,0.0,sun.y)*(1.0-0.85*gStorm);
    } else {
        color+=sceneSun(rd,c,aa)*smoothstep(-0.06,0.0,sun.y)*(1.0-0.85*gStorm);
    }
    if (style==12 || style==13 || style==15) {
        vec4 ice=windSheets(c,style,rd,footprint,time);
        color=mix(color,unpaint(ice.rgb),ice.a);
    } else if (c.kind==0) {
        float edgeLight;
        vec4 ice=paintedClouds(c,rd,footprint,time,c.cover,edgeLight);
        color=mix(color,unpaint(ice.rgb),ice.a);
    }
#ifdef CLOUD_CACHE_READ
    vec4 layer=skyLayer(rd);
#else
    vec4 layer=pictureLayer(style,c,rd,sun,moon,footprint,time,day,moonUp);
#endif
    return color*(1.0-layer.a)+layer.rgb;
}

// ---------------------------------------------------------------- weather deck

// A cloud ceiling advected by the integrated wind. Snow scatters light across broad banks of cloud.
vec4 weatherDeck(vec3 rd, float day, float footprint, float time) {
    float rain=clamp(Weather.x,0.0,1.0);
    float amount=smoothstep(0.0,0.85,rain)*Ambient.y;
    if (amount<0.01 || rd.y<-0.04) return vec4(0.0);
    float snow=Deck.x, blizzard=Deck.w;
    // Projected onto a plane overhead, so the cloud foreshortens toward the horizon like a real ceiling.
    vec2 p=rd.xz/(rd.y+0.16)*1.7-Atmos.yz*0.03;
    vec2 wind=normalize(vec2(Deck.y,Deck.z)+vec2(1e-5));
    // Stretch along the wind without rotating the entire sky when it changes direction.
    // Interpolating two coordinate frames directly could collapse the sky to a point.
    vec2 q=p*(1.0-0.18*snow)-wind*dot(p,wind)*(0.12+0.29*blizzard);
    float t=time*0.020, fp=footprint*3.0;
    float warp=noise3(vec3(q*0.8+vec2(3.1,7.9),t))-0.5, warp2=noise3(vec3(q*1.9+vec2(11.0,2.0),t*1.3))-0.5;
    vec3 pos=vec3(q+vec2(warp,warp2)*1.1,t);
    float body=fbm(pos,4,fp);
    float fine=fbm(pos*3.1+vec3(5.0,1.0,9.0),3,fp*3.0);
    // Ragged low scud travels faster than the cloud mass overhead.
    vec2 low=q*2.7-Atmos.yz*0.059+vec2(warp2,warp)*0.82;
    float scud=smoothstep(0.39,0.77,noise3(vec3(low,t*1.6+29.0))*0.66+fine*0.34);
    float shape=body*0.78+fine*0.30-0.12+scud*0.095;
    // A storm closes the sky over: nearly total cover, with its depth and darkness, not gaps, varying across it.
    float cover=mix(0.50,0.12,amount);
    float dense=smoothstep(cover-0.12,cover+0.20,shape);
    // Lit from above: the edges that face the brighter sky glow, and the body stays dark.
    float lee=fbm(pos+vec3(0.16,0.10,0.0),3,fp);
    float rim=clamp((body-lee)*3.2+0.35,0.0,1.0);
    float horizon=exp(-max(rd.y,0.0)*5.0);
    float skyFade=smoothstep(-0.04,0.10,rd.y);
    float alpha=mix(dense,0.94+0.06*dense,snow)*amount*skyFade;
    float light=mix(0.30,1.0,day);
    float thunder=clamp(Weather.y,0.0,1.0);
    vec3 dark=mix(vec3(0.043,0.063,0.097),vec3(0.009,0.013,0.028),thunder)*light;
    vec3 lit=mix(vec3(0.23,0.29,0.38),vec3(0.091,0.116,0.18),thunder)*light;
    vec3 color=mix(dark,lit,clamp(rim*0.56+0.62*(1.0-body)-0.25*scud,0.0,1.0));
    color+=vec3(0.15,0.19,0.24)*light*pow(rim,3.0)*(1.0-scud)*(1.0-0.65*thunder);
    color=mix(color,lit*1.15,horizon*0.45);
    if (snow>0.001) {
        vec3 underside=mix(vec3(0.24,0.28,0.33),vec3(0.115,0.16,0.235),blizzard);
        vec3 skylight=mix(vec3(0.68,0.71,0.73),vec3(0.32,0.40,0.53),blizzard);
        float bank=smoothstep(0.27,0.69,body*0.82+fine*0.18);
        float scatter=clamp(0.90-0.74*bank+0.12*rim-0.17*scud,0.0,1.0);
        color=mix(color,mix(underside,skylight,scatter)*mix(0.031,1.0,day),snow);
    }
    // Lightning lights the underside of the cloud around the strike, and a little everywhere.
    if (Lightning.w>0.001) {
        vec3 strike=normalize(Lightning.xyz+vec3(0.0,1e-4,0.0));
        float near=exp(-length(rd-strike)*2.4);
        color+=vec3(0.55,0.62,0.95)*Lightning.w*(0.10+1.1*near)*(0.30+0.70*dense)*(0.5+0.5*rim);
    }
    return vec4(color*alpha,alpha);
}

// ---------------------------------------------------------------- palette skies

const vec3 INFERNO_EYE = normalize(vec3(0.14,0.32,-1.0));
const vec3 PLANET_CENTER = normalize(vec3(0.34,0.18,-1.0));
const vec3 VORTEX_CENTER = normalize(vec3(0.03,0.31,-1.0));
const vec3 ECLIPSE_CENTER = normalize(vec3(0.0,0.30,-1.0)); // where the silver eclipse hangs
const vec3 SINGULARITY_CENTER = normalize(vec3(0.02,0.37,-1.0));

// Full-sphere cosmic backdrop: deep cosmic space overhead and below with a soft horizon tint around the equator.
vec3 paletteBackdrop(vec3 rd) {
    vec3 haze=unpaint(PaletteHorizon.rgb), deep=unpaint(PaletteDeep.rgb);
    float eq=exp(-square(rd.y*3.2));
    return mix(deep,mix(deep,haze,0.58),eq);
}

// The world's own star field and shooting stars with the jewels on top across the full sphere.
vec3 paletteStars(vec3 rd, float footprint, float time, float veil) {
    vec3 light=vec3(0.0);
    gStarScale=Screen.w<0.5 ? 2.2 : 0.68;
    if (gStorm<0.97 && veil>0.001) light+=(starsAA(rd,starFrame(rd),time,0.35)*1.45+gemStars(rd,footprint,time))*veil;
    if (gStorm<0.5 && veil>0.4) light+=meteors(rd,time,max(length(gRdDx),length(gRdDy)))*veil;
    return light*(1.0-gStorm);
}

// Spherical stereographic coordinates about a centre: smooth and distortion-free over a huge hemisphere around centre.
vec2 aboutCentre(vec3 rd, vec3 centre) {
    vec3 right=normalize(cross(centre,vec3(0.0,1.0,0.0))), up=cross(right,centre);
    float facing=dot(rd,centre);
    return facing>0.3 ? vec2(dot(rd,right),dot(rd,up))/facing : vec2(30.0);
}
vec2 sphereAbout(vec3 rd, vec3 centre) {
    vec3 right=normalize(cross(centre,vec3(0.0,1.0,0.0))), up=cross(right,centre);
    float facing=dot(rd,centre);
    // Conformal stereographic map centred on `centre`: continuous all the way past 90 degrees with zero cutoff seam.
    float denom=max(1.0+facing,0.12);
    return vec2(dot(rd,right),dot(rd,up))*2.0/denom;
}

// ---------------------------------------------------------------- Inferno

// Billowed gas wound into arms round an eye; both vortex skies are built from it. uv is in eye radii.
// gas: how dense the arm is; lit: how squarely it faces the eye; streak: fast soft fibres running along the arms.
struct Arms { float gas; float lit; float streak; float wave; };

// Noise coordinates turned to run along the spiral and across it, in log-polar space. Turning keeps every billow round
// while it grows outward; simply winding the noise up would shear it into thin marbled lines. w is (angle, log radius)
// and n, m are whole tiles per turn, so the sky has no seam.
vec2 spiralUv(vec2 w, float twist, float n, float m) {
    return vec2(n*(w.x-w.y/twist),m*(w.x+w.y*twist))/6.2831853;
}

float armMass(vec2 w, float twist) {
    return textureLod(SkyNoise,spiralUv(w,twist,3.0,1.0),0.0).r*0.46
        +textureLod(SkyNoise,spiralUv(w,twist,7.0,3.0)+0.37,0.0).r*0.32
        +textureLod(SkyNoise,spiralUv(w,twist,16.0,7.0)+0.71,0.0).r*0.22;
}

Arms vortexArms(vec2 uv, float twist, float count, float time) {
    float r=length(uv);
    vec2 d=uv+(drift(uv*0.13+vec2(time*0.003,0.0))*1.10+drift(uv*0.37-vec2(0.0,time*0.006))*0.36)*smoothstep(0.05,1.1,r);
    float lane=log(length(d)+0.14), angle=atan(d.y,d.x+1e-6);
    // The smoke turns slowly; the fibres in it run ahead.
    vec2 slow=vec2(angle-time*0.035,lane), fast=vec2(angle-time*0.120,lane);
    float mass=armMass(slow,twist);
    float wave=0.5+0.5*cos(floor(count+0.5)*(angle+twist*lane)+(mass-0.5)*3.0);
    float lit=smoothstep(0.0,1.0,0.44+(mass-armMass(slow-vec2(0.0,0.13),twist))*2.5);
    float fibre=textureLod(SkyNoise,spiralUv(fast,twist,3.0,5.0)+0.13,0.0).a*0.55
        +textureLod(SkyNoise,spiralUv(fast,twist,5.0,4.0)+0.57,0.0).r*0.45;
    return Arms(smoothstep(0.42,0.98,mass*0.95+wave*0.38),lit,smoothstep(0.48,0.86,fibre),wave);
}

// Seamless full-sphere firestorm vortex: sweeping incandescent arms curl smoothly out of the molten heart
// and merge organically into towering volcanic storm banks across the whole sky, with zero cutoff boundary.
vec3 fireVortex(vec3 under, vec2 uv, vec3 core, vec3 glow, vec3 accent, vec3 smoke, float twist, float arms, float time) {
    float r=length(uv);
    if (r>11.5) return under;
    Arms a=vortexArms(uv,twist,arms,time);
    float ragged=r*0.24+(0.5-a.gas)*0.48;
    float fall=exp(-square(max(ragged,0.0)))*(1.0-smoothstep(7.2,11.5,r));
    float inner=exp(-r*r*0.16);
    float outerReach=exp(-r*0.36);
    // Dark ash between burning spiral arms; every cloud billow glows intensely on the side facing the eye.
    vec3 arm=mix(smoke*0.28,mix(smoke*0.75,accent*1.15,clamp(inner*1.35+outerReach*0.35,0.0,1.0)),a.lit);
    arm+=glow*a.lit*a.lit*a.gas*(0.18+1.10*inner+0.25*outerReach);
    vec3 color=mix(under,smoke*0.14+accent*0.14*inner,(1.0-a.gas)*fall*smoothstep(0.18,1.10,r)*0.68);
    color=mix(color,arm,a.gas*fall*0.92);
    color+=mix(glow,core,0.42)*a.streak*(0.30+0.70*a.wave)*exp(-r*r*0.20)*smoothstep(0.03,0.45,r)*0.92;
    float pulse=0.93+0.07*sin(time*0.7);
    color+=(mix(core,vec3(1.0,0.96,0.86),0.36)*exp(-r*r*56.0)*1.18+core*exp(-r*r*7.5)*0.32+glow*exp(-r*1.8)*0.26)*pulse;
    return color;
}

// Soft, round incandescent embers drifting upward across the full sphere (zero hard square edges).
vec3 embers(vec3 rd, float time, vec3 warm, vec3 hot) {
    if (abs(rd.y)>0.94) return vec3(0.0);
    vec3 light=vec3(0.0);
    float turns=atan(rd.x,-rd.z)/6.2831853, elevation=asin(clamp(rd.y,-1.0,1.0));
    for (int i=0; i<3; ++i) {
        if (Screen.w<0.5 && i==2) break;
        float columns=i==0 ? 48.0 : i==1 ? 84.0 : 144.0;
        vec2 uv=vec2(turns*columns,elevation*columns/6.2831853-time*(i==0 ? 0.45 : i==1 ? 0.34 : 0.24));
        uv.x+=sin(uv.y*1.45+float(i)*2.1)*0.22;
        vec2 cell=floor(uv);
        vec3 h=hash33(vec3(mod(cell.x,columns),cell.y,float(i)*13.0+1.0));
        if (h.x>(i==0 ? 0.048 : i==1 ? 0.062 : 0.068)) continue;
        vec2 f=uv-cell-(0.32+0.36*h.yz);
        f.x*=max(cos(elevation),0.3);
        float d=length(f);
        // Smooth circular cell window guarantees zero rectangular cell-edge boxes at any angle or FOV.
        float win=1.0-smoothstep(0.14,0.34,d);
        if (win<=0.001) continue;
        float radius=(i==0 ? 0.022 : i==1 ? 0.024 : 0.026)*(0.72+0.55*h.y);
        float core=exp(-square(d/radius));
        float tailD=length(vec2(f.x*2.1,(f.y+radius*1.4)*0.48));
        float tail=exp(-square(tailD/(radius*1.5)))*smoothstep(radius*0.4,-radius*2.2,f.y)*0.30;
        float halo=exp(-square(d/(radius*3.2)))*0.26;
        float flicker=0.65+0.35*sin(time*(2.2+3.0*h.z)+h.y*40.0);
        vec3 tint=mix(warm,hot,h.z*h.z);
        light+=(mix(tint,vec3(1.0,0.96,0.86),0.45)*core+tint*(tail+halo))*win*flicker*(i==0 ? 1.55 : i==1 ? 1.05 : 0.58);
    }
    return light*(1.0-smoothstep(0.84,0.94,abs(rd.y)));
}

// A seamless full-sphere firestorm: billowing magma-lit thunderheads wrapping 360 degrees around the viewer,
// sweeping seamlessly out of a massive churning fire eye, with molten cloud fissures, lightning and soft embers.
vec3 infernoSky(vec3 rd, float footprint, float aa, float time, vec3 moon, float moonVisible) {
    vec3 core=palLight(PaletteCore.rgb), glow=palLight(PaletteGlow.rgb), accent=palLight(PaletteAccent.rgb);
    vec3 smoke=palLight(PaletteCloud.rgb), deep=unpaint(PaletteDeep.rgb), haze=unpaint(PaletteHorizon.rgb);
    float contrast=PaletteDeep.w;
    bool eyed=paletteFlag(4);
    vec3 source=eyed ? INFERNO_EYE : normalize(vec3(0.0,0.14,-1.0));
    vec3 color=mix(deep,mix(haze*0.72,smoke*0.45,0.45),exp(-square(rd.y*2.4)));
    float round2=dot(rd-source,rd-source);
    color+=mix(accent,glow,0.38)*exp(-round2*4.5)*0.38;
    vec3 ashGray=mix(smoke,vec3(dot(smoke,vec3(0.34))),0.45);
    Ink ink=Ink(mix(deep,smoke,0.22),mix(smoke,accent,0.34)*0.68,ashGray*0.72,glow*1.02*contrast,
        mix(glow,accent,0.45)*1.00*contrast,mix(glow,core,0.65)*1.05);
    vec2 light=skyChart(source);
    float shape=0.72+0.28*exp(-square((rd.y-0.18)*2.4));
    vec4 banks=stormBanks(rd,light,shape,ink,time);
    color+=paletteStars(rd,footprint,time,(1.0-banks.a)*0.45);
    color=color*(1.0-banks.a)+banks.rgb;
    if (eyed) {
        vec2 uv=swirl(sphereAbout(rd,INFERNO_EYE),0.30);
        uv.y/=0.78;
        color=fireVortex(color,uv/(PaletteCore.w*1.45),core,glow,accent*0.95,smoke*1.2,PaletteGlow.w,PaletteAccent.w,time);
    }
    // Molten ember veins glowing through deep cloud breaks across the entire sphere.
    if (gStormEdge>0.01) {
        vec2 vp=rd.xz*2.0/(1.0+abs(rd.y)+0.15);
        float fissure=exp(-abs(textureLod(SkyNoise,vp*0.85+vec2(time*0.002,0.19),0.0).b-0.54)/0.014);
        color+=mix(glow,core,0.55)*fissure*gStormEdge*0.48;
    }
    // Torn foreground smoke billows give dramatic parallax depth around the firestorm.
    if (Screen.w>=0.5) {
        vec2 chart=rd.xz*2.0/(1.0+abs(rd.y)+0.18);
        Storm front=stormCloud(chart+vec2(time*0.0035,0.0),light,1.25,23.0,0.32);
        float cover=front.cover*0.54*smoothstep(0.06,0.28,length(rd-source));
        if (cover>0.0) {
            float near=exp(-square(length(chart-light)*1.1));
            color=mix(color,stormShade(front,ink,near)*0.88,cover);
        }
    }
    color+=mix(glow,core,0.30)*godRays(rd,source,time,banks.a*0.40)*0.62;
    float bolts=distantBolt(rd,-0.55,0.36,0.31,footprint,time)+distantBolt(rd,0.62,0.33,0.77,footprint,time)
        +distantBolt(rd,-2.4,0.34,0.12,footprint,time)+distantBolt(rd,2.1,0.31,0.59,footprint,time);
    color+=mix(accent,core,0.65)*bolts*1.25;
    color=hazeOver(color,rd,haze,0.085,time);
    if (moonVisible>0.5) color+=moonLight(rd,moon,aa,footprint,1.0)*(1.0-banks.a);
    color+=embers(rd,time,glow,core)*(1.0-gStorm);
    return color;
}

// ---------------------------------------------------------------- Ringed World

// Broad dusty rings with soft ringlets and a translucent bloom. uv is in planet radii. rgb: light; a: cover.
vec4 dustRings(vec2 uv, float squash, float pixel, Gas gas, float time) {
    vec2 q=vec2(uv.x,uv.y/squash);
    float rr=length(q);
    if (rr<0.95 || rr>3.3) return vec4(0.0);
    float w=pixel/squash;
    float band=smoothstep(1.22-w,1.40+w,rr)*(1.0-smoothstep(2.28,2.80+w,rr));
    float around=atan(q.y,q.x+1e-6)/6.2831853;
    float grooves=textureLod(SkyNoise,vec2(rr*0.62,0.37),0.0).g*0.62+textureLod(SkyNoise,vec2(rr*1.90,0.11),0.0).g*0.38;
    float dusty=textureLod(SkyNoise,vec2(around*4.0+time*0.004,rr*0.55),0.0).a;
    float alpha=band*clamp(0.14+1.35*smoothstep(0.32,0.74,grooves),0.0,1.0)*(0.55+0.65*dusty);
    alpha*=1.0-0.72*exp(-square((rr-1.92)/max(0.055,w)));
    float bloom=exp(-square((rr-1.85)/0.55))*0.20*smoothstep(1.10,1.42,rr);
    vec3 color=mix(mix(gas.core,gas.glow,0.40),mix(gas.glow,gas.body,0.65),smoothstep(1.35,2.5,rr));
    float front=uv.y<0.0 ? 1.0 : smoothstep(1.0-pixel,1.0+pixel,length(uv));
    return vec4(color*(alpha*0.66+bloom*0.30),alpha*0.52)*front;
}

// The face of the ringed world: banded storms, and on an icy one a mottled crust laced with pale fracture veins.
vec3 planetFace(vec2 st, Gas gas, bool icy, float time) {
    vec2 warp=drift(st*0.35+0.20);
    float eyes=0.0;
    if (!icy) {
        // Two storm eyes drag the bands round themselves.
        for (int i=0; i<2; ++i) {
            vec2 at=i==0 ? vec2(-0.26,0.28) : vec2(0.42,-0.10);
            vec2 d=(st-at)/(i==0 ? 0.32 : 0.21);
            st=at+swirl(st-at,exp(-dot(d,d)*0.85)*3.1);
            eyes+=exp(-dot(d,d)*6.0);
        }
    }
    vec2 p=st+warp*0.30;
    float bands=textureLod(SkyNoise,vec2(p.x*0.16+time*0.0006,p.y*0.90)+vec2(0.21,0.43),0.0).r;
    float mottle=textureLod(SkyNoise,p*1.15+0.13,0.0).r;
    float grain=textureLod(SkyNoise,p*2.30+0.47,0.0).g;
    float tone=bands*0.46+mottle*0.30+0.18*(0.5+0.5*sin(p.y*(icy ? 24.0 : 19.0)+bands*8.0))+(grain-0.5)*0.38;
    vec3 surface=mix(gas.body*0.24,gas.glow*0.52,smoothstep(0.28,0.66,tone));
    surface=mix(surface,gas.core*0.78,clamp(smoothstep(0.64,0.90,tone)*0.85+eyes*0.45*(0.4+mottle),0.0,1.0));
    if (icy) {
        // Fractures: the contour lines of two noise fields.
        float wide=1.0-smoothstep(0.0,0.040,abs(textureLod(SkyNoise,p*0.82+0.31,0.0).r-0.52));
        float fine=1.0-smoothstep(0.0,0.032,abs(textureLod(SkyNoise,p*1.75+0.77,0.0).r-0.48));
        surface=mix(surface,gas.core*0.95,max(wide*0.62,fine*0.38)*smoothstep(0.30,0.70,mottle+grain*0.3));
        surface=mix(surface,gas.body*0.20,smoothstep(0.62,0.92,textureLod(SkyNoise,p*0.60+0.05,0.0).b)*0.55);
    }
    return surface;
}

// A low bank of soft cumulus along the horizon, in front of everything far off. It is wrapped round the compass, so
// nothing stretches toward the zenith. rgb: linear light; a: cover.
vec4 horizonCumulus(vec3 rd, vec3 shadow, vec3 body, vec3 edge, float height, float time) {
    float y=rd.y;
    if (y<-0.09 || y>height*2.3) return vec4(0.0);
    float turns=atan(rd.x,-rd.z)/6.2831853;
    vec2 q=vec2(turns*4.0+time*0.0016,y*1.35)+drift(vec2(turns*3.0+time*0.0004,y*1.1))*vec2(0.12,0.07);
    float mass=textureLod(SkyNoise,q+0.17,0.0).r*0.64+textureLod(SkyNoise,vec2(q.x*3.0,q.y*3.0)+0.51,0.0).r*0.36;
    float fine=textureLod(SkyNoise,vec2(q.x*5.0,q.y*6.0)+0.23,0.0).g;
    float shelf=1.0-smoothstep(height*0.25,height*1.9,y);
    float cover=smoothstep(0.66-0.40*shelf,0.86-0.40*shelf,mass+(fine-0.5)*0.24)*smoothstep(-0.09,0.025,y)
        *(1.0-smoothstep(height*1.6,height*2.3,y));
    if (cover<=0.0) return vec4(0.0);
    float above=textureLod(SkyNoise,q+vec2(0.0,0.030)+0.17,0.0).r*0.64
        +textureLod(SkyNoise,vec2(q.x*3.0,q.y*3.0+0.09)+0.51,0.0).r*0.36;
    float top=clamp((mass-above)*7.0+(fine-0.5)*0.6,0.0,1.0);
    vec3 color=mix(body,shadow,smoothstep(0.45,0.80,mass))+edge*top*0.62;
    return vec4(color,cover);
}

// Curving aurora ribbons standing high up: an undulating hem, soft rays rising from it, aqua at the foot turning
// blue and violet above.
vec3 auroraVeils(vec3 rd, float time) {
    if (rd.y<0.08) return vec3(0.0);
    float turns=atan(rd.x,-rd.z)/6.2831853, elevation=asin(clamp(rd.y,-1.0,1.0));
    float a=turns*6.2831853;
    vec3 light=vec3(0.0);
    for (int i=0; i<3; ++i) {
        float k=float(i);
        float wave=a*(4.0+k)+time*0.055+k*2.4;
        float hem=0.31+0.17*k+0.066*sin(wave)+0.034*sin(a*(9.0+2.0*k)-time*0.09+k)
            +(textureLod(SkyNoise,vec2(turns*3.0+k*0.31+time*0.002,0.21+k*0.27),0.0).a-0.5)*0.15;
        float d=elevation-hem;
        if (d<-0.05 || d>0.45) continue;
        float lean=turns+0.006*sin(d*17.0+wave);
        float rays=textureLod(SkyNoise,vec2(lean*9.0+k*0.43,time*0.006+k*0.5),0.0).g*0.42
            +textureLod(SkyNoise,vec2(lean*4.0+k*0.21,0.11+time*0.004),0.0).a*0.58;
        float patches=smoothstep(0.34,0.66,textureLod(SkyNoise,vec2(turns*2.0+k*0.6-time*0.0015,0.63),0.0).r);
        float body=smoothstep(-0.040,0.016,d)*exp(-max(d,0.0)/(0.045+0.150*rays*rays));
        float foot=exp(-square(d/0.034));
        vec3 hue=mix(vec3(0.04,0.95,0.66),vec3(0.06,0.34,0.95),smoothstep(0.012,0.085,d));
        hue=mix(hue,vec3(0.34,0.09,0.82),smoothstep(0.065,0.19,d));
        // The ribbon is brightest where a fold turns edge-on.
        light+=hue*(body*(0.22+0.95*rays*rays)+foot*0.30)*(0.14+0.86*patches)*(0.65+0.60*abs(cos(wave)))*(1.0-0.16*k);
    }
    return light*smoothstep(0.08,0.20,rd.y);
}

// A vast world low in the north with soft dusty rings, sunk into the haze and the clouds that cross in front of it.
// The icy palette stands under aurora ribbons and a river of stars; the others among banks of lit gas.
vec3 ringedWorldSky(vec3 rd, float footprint, float time) {
    Gas gas=paletteGas();
    vec3 haze=unpaint(PaletteHorizon.rgb), deep=unpaint(PaletteDeep.rgb);
    float squash=PaletteGlow.w, roll=PaletteAccent.w;
    bool icy=PaletteDeep.w>0.5;
    float radius=PaletteCore.w;
    vec2 uv=aboutCentre(rd,PLANET_CENTER)/radius;
    float pixel=max(footprint/radius,1e-3);
    float r=length(uv);
    float disc=1.0-smoothstep(1.0-pixel,1.0+pixel,r);
    float outside=max(r-1.0,0.0);
    vec3 color=paletteBackdrop(rd);
    float veil=1.0-disc;
    if (icy) {
        // Midnight navy overhead & below, laced with icy cosmic clouds and aurora curtains across the sphere.
        color=mix(deep,mix(deep,haze,0.48),exp(-square(rd.y*3.2)));
        Ink iceInk=Ink(deep*0.95,mix(deep,gas.body,0.24),gas.other*0.30,gas.glow*0.42,vec3(0.08,0.68,0.72)*0.40,gas.core*0.48);
        vec4 iceBanks=stormBanks(rd,skyChart(PLANET_CENTER),0.56*bankShape(rd,PLANET_CENTER),iceInk,time);
        color+=starRiver(rd,normalize(cross(vec3(0.62,0.30,-0.72),vec3(0.16,0.78,-0.60))),0.16,
            vec3(0.020,0.070,0.150),vec3(0.035,0.130,0.190),footprint)*veil;
        color+=paletteStars(rd,footprint,time,(1.0-iceBanks.a*0.75)*veil);
        color=color*(1.0-iceBanks.a*0.72)+iceBanks.rgb*0.72;
        color+=cometFlight(rd,footprint,time,4,vec3(0.90,0.98,1.0),vec3(0.20,0.75,1.0),0.20)*veil;
        color+=auroraVeils(rd,time)*PaletteDeep.w*(1.0-disc)*0.95;
    } else {
        Ink ink=Ink(mix(deep,gas.other,0.14),gas.other*0.38+gas.body*0.07,gas.other*0.28,gas.glow*0.72,gas.body*0.80,gas.core*0.66);
        vec4 banks=stormBanks(rd,skyChart(PLANET_CENTER),bankShape(rd,PLANET_CENTER),ink,time);
        color+=starRiver(rd,normalize(cross(PLANET_CENTER,vec3(-0.62,0.72,-0.32))),0.14,gas.body*0.09,gas.glow*0.07,footprint)*veil;
        color+=paletteStars(rd,footprint,time,(1.0-banks.a*0.85)*veil);
        color=color*(1.0-banks.a)+banks.rgb;
        color+=cometFlight(rd,footprint,time,4,mix(gas.core,vec3(1.0),0.35),gas.glow,0.17)*veil*(1.0-banks.a*0.5);
    }
    // Atmosphere: a crisp bright edge fading softly out into the sky.
    color+=mix(gas.glow,gas.core,0.35)*(exp(-outside/0.020)*0.88+exp(-outside/0.10)*0.26+exp(-outside/0.55)*0.07)*(1.0-disc);
    if (disc>0.0) {
        float z=sqrt(max(1.0-r*r,0.0));
        vec2 tipped=swirl(uv,-roll);
        vec2 st=vec2(tipped.x/(z+0.65),(tipped.y+squash*0.5*(tipped.x*tipped.x-0.5))/(z*0.30+0.80));
        vec3 surface=planetFace(st,gas,icy,time);
        if (paletteFlag(16)) surface=mix(vec3(dot(surface,vec3(0.28,0.58,0.14))),surface,0.68)*0.94;
        vec3 normal=vec3(uv,z);
        const vec3 LIGHT=vec3(-0.6108,0.4887,0.6229);
        surface*=(icy ? 0.22 : 0.14)+(icy ? 0.68 : 0.86)*smoothstep(-0.25,0.65,dot(normal,LIGHT));
        float limb=0.40+0.60*smoothstep(-0.45,0.50,dot(vec3(uv/max(r,1e-4),0.0),LIGHT));
        surface+=gas.glow*pow(1.0-z,2.4)*(icy ? 0.45 : 0.72)*limb+mix(gas.core,vec3(1.0),0.30)*pow(1.0-z,6.5)*(icy ? 0.95 : 1.7)*limb;
        color=mix(color,surface,disc);
    }
    if (r<4.0) {
        vec2 ringUv=swirl(uv,-roll);
        vec4 ring=dustRings(ringUv,squash,pixel,gas,time);
        // Planet shadow cast across the far half of the rings for true 3D depth.
        vec2 shadowDir=normalize(vec2(-0.6108,0.4887));
        vec2 rotatedLight=swirl(shadowDir,-roll);
        float along=dot(ringUv,rotatedLight);
        float perp=length(ringUv-rotatedLight*along);
        float behindPlanet=along<0.0 && ringUv.y>0.0 ? 1.0-smoothstep(0.92,1.06,perp) : 0.0;
        ring.rgb*=1.0-behindPlanet*0.86;
        color=color*(1.0-ring.a)+ring.rgb;
        // Ice light caught where the rings pass the limb.
        color+=gas.glow*exp(-outside/0.05)*exp(-square(ringUv.y/(squash*0.9)))*0.24*(1.0-disc);
    }
    // Far off: the haze takes the foot of the planet, then soft clouds drift across in front of it.
    float facing=dot(rd,PLANET_CENTER);
    color=hazeOver(color,rd,haze,icy ? 0.135 : 0.085,time);
    if (paletteFlag(16) && r<2.6) {
        // A long soft wisp drifting across the lower limb, for scale.
        vec2 q=vec2(atan(rd.x,-rd.z)/6.2831853*7.0+time*0.0022,rd.y*2.4);
        q+=drift(q*0.5)*0.12;
        float strands=textureLod(SkyNoise,q+0.27,0.0).r*0.55+textureLod(SkyNoise,q*2.0+0.61,0.0).r*0.30
            +textureLod(SkyNoise,q*4.0+0.17,0.0).g*0.15;
        float lane=exp(-square((uv.y+0.40+0.12*sin(uv.x*1.3+0.6))/0.24))*exp(-square((uv.x+0.15)/1.50));
        float cover=smoothstep(0.50-0.46*lane,0.96-0.46*lane,strands)*smoothstep(0.05,0.45,lane);
        color=mix(color,mix(haze*1.4,mix(gas.core,gas.body,0.45)*0.50,smoothstep(0.35,0.75,strands)),cover*0.80);
    }
    if (icy) {
        vec4 cloud=horizonCumulus(rd,mix(haze*0.22,gas.other*0.22,0.45),haze*0.52,gas.core*0.50,0.125,time);
        color=mix(color,cloud.rgb,cloud.a*0.92);
    } else {
        vec4 cloud=horizonCumulus(rd,mix(deep,gas.other,0.28),mix(deep,haze,0.52),gas.glow*0.48,0.068,time);
        color=mix(color,cloud.rgb,cloud.a*0.46*smoothstep(0.35,0.9,facing));
    }
    return hazeOver(color,rd,haze,icy ? 0.070 : 0.042,time);
}

// ---------------------------------------------------------------- Cosmic Vortex

// Seamless full-sphere cosmic vortex: sweeping spiral arms curl gracefully out of the core and merge smoothly
// into towering backlit cosmic nebula clouds across the entire 360-degree sphere.
vec3 nebulaVortex(vec3 under, vec2 uv, Gas gas, float twist, float arms, float time, bool rift, float heartGain) {
    float r=length(uv);
    if (r>11.5) return under;
    Arms a=vortexArms(uv,twist*0.85,arms,time);
    float ragged=r*0.21+(0.5-a.gas)*0.52;
    float fall=exp(-square(max(ragged,0.0)))*(1.0-smoothstep(7.2,11.5,r));
    float inner=exp(-r*r*0.14);
    float outerReach=exp(-r*0.30);
    vec3 arm=mix(gas.other*0.22,mix(gas.other*0.55,gas.body*1.15,0.48+0.52*inner),a.lit);
    arm+=gas.glow*a.lit*a.lit*a.gas*(0.14+0.92*inner+0.24*outerReach);
    vec3 color=mix(under,arm,a.gas*fall*0.82);
    color*=1.0-(1.0-a.gas)*fall*smoothstep(0.3,1.2,r)*0.38;
    color+=mix(gas.glow,gas.core,0.32)*a.streak*(0.28+0.72*a.wave)*exp(-r*r*0.16)*smoothstep(0.03,0.50,r)*0.72;
    float heart=exp(-r*r*24.0)*0.82*heartGain+exp(-r*r*2.4)*0.16;
    if (rift) {
        // A dark tear with burning edges instead of a bright core.
        float tear=r*0.56+(0.5-a.gas)*0.34;
        color*=1.0-(1.0-smoothstep(0.16,0.46,tear))*0.93;
        heart=exp(-square((tear-0.50)/0.19))*(0.26+0.56*a.lit);
    }
    color+=(rift ? mix(gas.glow,gas.core,0.45) : mix(gas.core,vec3(1.0),0.20))*heart+gas.glow*exp(-r*1.35)*0.15;
    return color;
}

// A sweeping full-sphere cosmic vortex nestled inside backlit nebula clouds, plasma filaments, comets and crisp stars.
vec3 vortexSky(vec3 rd, float footprint, float time) {
    Gas gas=paletteGas();
    vec3 haze=unpaint(PaletteHorizon.rgb);
    float squash=PaletteCore.w, twist=PaletteGlow.w, arms=PaletteAccent.w, roll=PaletteDeep.w;
    bool rift=squash<0.45, flare=paletteFlag(8);
    float size=rift ? 0.195 : 0.148;
    vec2 eye=skyChart(VORTEX_CENTER);
    vec3 color=paletteBackdrop(rd);
    float away=length(rd-VORTEX_CENTER);
    color+=gas.body*exp(-away*away*3.2)*0.18+(flare ? gas.body*0.022 : gas.glow*0.030)*exp(-square((rd.y-0.10)*4.2));
    color+=starRiver(rd,normalize(cross(VORTEX_CENTER,vec3(-0.72,0.62,-0.30))),0.15,gas.body*0.12,gas.other*0.16,footprint);
    vec2 d=swirl(sphereAbout(rd,VORTEX_CENTER),-roll);
    d.y/=max(squash,0.34);
    Ink ink=Ink(mix(gas.deep,gas.other,0.06),gas.other*0.28,mix(gas.other,gas.deep,0.60)*0.72,
        mix(gas.glow,vec3(dot(gas.glow,vec3(0.33)))*vec3(0.55,1.45,1.15),0.32)*0.74,gas.body*0.72,gas.core*0.62);
    vec4 banks=stormBanks(rd,eye,bankShape(rd,VORTEX_CENTER),ink,time);
    color+=paletteStars(rd,footprint,time,1.0-banks.a*0.80);
    color+=mix(gas.glow,gas.core,0.35)*godRays(rd,VORTEX_CENTER,time,banks.a*0.4)*0.58;
    color=color*(1.0-banks.a)+banks.rgb;
    if (gStormEdge>0.01) {
        vec2 chart=rd.xz*2.0/(1.0+abs(rd.y)+0.16);
        float strand=textureLod(SkyNoise,chart*0.92+vec2(time*0.002,0.0),0.0).b;
        float vein=exp(-abs(strand-0.56)/0.011);
        float flicker=0.60+0.40*sin(time*2.3+chart.x*23.0+chart.y*17.0);
        color+=mix(gas.glow,gas.core,0.60)*vein*gStormEdge*flicker*0.44;
    }
    color=nebulaVortex(color,d/size,gas,twist,arms,time,rift,flare ? 0.58 : 1.05);
    color+=cometFlight(rd,footprint,time,5,mix(gas.core,vec3(1.0),0.32),gas.glow,0.17)*(1.0-banks.a*0.45);
    if (flare) {
        vec2 a=swirl(aboutCentre(rd,VORTEX_CENTER),0.14)/0.40;
        float fall=a.y<0.0 ? 15.0 : 10.0;
        a=abs(a);
        float spikes=exp(-a.y*(46.0+30.0*a.x))*exp(-a.x*7.0)+exp(-a.x*(46.0+30.0*a.y))*exp(-a.y*fall);
        color+=mix(gas.core,gas.glow,0.20)*(spikes*0.92+exp(-dot(a,a)*420.0)*0.85+exp(-length(a)*7.0)*0.22);
    }
    return hazeOver(color,rd,haze,0.080,time);
}

// ---------------------------------------------------------------- Eclipse, repainted

// Full-sphere cosmic eclipse: crisp velvet-black sphere with razor photon ring, full unbroken translucent multi-band
// planetary rings (passing cleanly in front of the lower limb and behind the upper limb), feathered corona streamers,
// diamond-ring flare, and lush 360-degree backlit nebula banks + star river + comets across the entire sphere.
vec3 colorEclipse(vec3 rd, float footprint, float aa, float time) {
    Gas gas=paletteGas();
    vec3 haze=unpaint(PaletteHorizon.rgb);
    float radius=PaletteCore.w, reach=PaletteGlow.w;
    float away=length(rd-ECLIPSE_CENTER);
    vec3 color=paletteBackdrop(rd);
    color=mix(color,color*vec3(0.55,0.75,1.45),smoothstep(0.45,1.35,away)*0.48);
    color+=gas.body*exp(-away*away*4.2)*0.18;
    color+=starRiver(rd,normalize(cross(ECLIPSE_CENTER,vec3(-0.66,0.70,-0.28))),0.14,
        mix(gas.other,vec3(0.02,0.03,0.09),0.45)*0.50,gas.body*0.20,footprint);
    vec2 uv=aboutCentre(rd,ECLIPSE_CENTER)/radius;
    float r=length(uv), pixel=max(footprint/radius,1e-3);
    float around=atan(uv.y,uv.x+1e-6)/6.2831853;
    vec3 ashTone=mix(gas.other,vec3(dot(gas.other,vec3(0.34))),0.32);
    vec3 rimTone=mix(gas.body*1.28,gas.glow,0.52);
    Ink ink=Ink(mix(gas.deep,ashTone,0.16),ashTone*0.30+gas.body*0.05,ashTone*0.38,rimTone*0.42,
        mix(gas.glow,gas.body,0.52)*0.48,mix(gas.glow,gas.core,0.58)*0.56);
    float shape=max(bankShape(rd,ECLIPSE_CENTER)*(1.0-0.42*smoothstep(0.32,0.75,rd.y)),0.36);
    vec4 banks=stormBanks(rd,skyChart(ECLIPSE_CENTER),shape,ink,time);
    color+=paletteStars(rd,footprint,time,(1.0-banks.a*0.82)*smoothstep(0.95,1.25,r));
    color+=cometFlight(rd,footprint,time,5,mix(gas.core,vec3(1.0),0.35),gas.glow,0.18)*(1.0-banks.a*0.45)*smoothstep(1.05,1.35,r);
    float shafts=textureLod(SkyNoise,vec2(around*3.0+time*0.002,0.23),0.0).a*0.65
        +textureLod(SkyNoise,vec2(around*7.0-time*0.003,0.71),0.0).a*0.35;
    color+=mix(gas.glow,gas.core,0.18)*smoothstep(0.32,0.80,shafts)*exp(-max(r-1.0,0.0)/(1.9*reach))*0.14*step(1.0,r);
    color=color*(1.0-banks.a)+banks.rgb;
    if (r<7.0) {
        float outside=max(r-1.0,0.0);
        bool hasRing=paletteFlag(2);
        vec2 tipped=swirl(uv,-PaletteDeep.w);
        vec4 ringVal=hasRing ? dustRings(tipped,max(PaletteAccent.w,0.24),pixel,gas,time) : vec4(0.0);
        // Draw the far upper half of the luminous ring behind the eclipse disc first.
        if (hasRing && tipped.y>0.0) {
            float behindMask=smoothstep(1.0-pixel,1.0+pixel,r);
            color=color*(1.0-ringVal.a*behindMask)+ringVal.rgb*1.35*behindMask;
        }
        color+=gas.glow*(exp(-outside/0.14)*0.62+exp(-outside/0.82)*0.13)*step(1.0,r);
        // Complete unbroken circular velvet-black disc (never cut off at the bottom!).
        float disc=1.0-smoothstep(1.0-pixel,1.0+pixel,r);
        vec3 sphere=vec3(0.0014,0.0012,0.0028)+gas.body*square(smoothstep(0.58,1.0,r))*0.11;
        color=mix(color,sphere,disc);
        // Lensing corona strands curling gracefully all the way around the sphere.
        float angle=atan(uv.y,uv.x+1e-6);
        for (int i=0; i<3; ++i) {
            float k=float(i);
            float wisp=textureLod(SkyNoise,vec2(around*3.0+k*0.37+time*0.003,0.21+0.31*k),0.0).a;
            float swell=square(0.5+0.5*cos(angle-0.45-0.35*k));
            float ring=1.045+0.055*k+(0.050+0.060*k)*swell+(wisp-0.5)*0.030*(1.0+k);
            float soft=0.015+0.013*k+(0.018+0.018*k)*swell;
            color+=mix(mix(gas.core,gas.glow,0.68),gas.body,k*0.38)*exp(-square((r-ring)/max(soft,pixel)))
                *(0.35+0.65*smoothstep(0.25,0.75,wisp))*(0.32+0.68*swell)*(0.84-0.18*k)*smoothstep(1.0-pixel,1.03,r);
        }
        // Razor dual-tone photon rim + diamond-ring limb glint.
        float sideHue=0.5+0.5*cos(angle-0.85);
        vec3 rimHue=mix(gas.body,mix(gas.glow,gas.core,0.55),sideHue);
        color+=mix(rimHue,vec3(1.0),0.38)*exp(-square((r-1.010)/max(0.011,pixel*0.8)))*2.45;
        float diamond=exp(-square((r-1.015)/0.045))*pow(max(cos(angle-0.72),0.0),18.0);
        color+=mix(gas.core,vec3(1.0),0.55)*diamond*1.45;
        // Draw the front lower half of the luminous ring cleanly across the front of the dark eclipse disc!
        if (hasRing && tipped.y<=0.0) {
            float frontBoost=1.0+0.35*(1.0-smoothstep(0.85,1.25,r));
            color=color*(1.0-ringVal.a*0.86)+ringVal.rgb*1.45*frontBoost;
            // Crisp glowing ring-to-rim scatter strictly outside the limb where the ring exits the disc.
            color+=mix(gas.core,gas.glow,0.5)*exp(-outside/0.055)*smoothstep(0.985,1.045,r)*exp(-square(tipped.y/(max(PaletteAccent.w,0.24)*0.75)))*0.30;
        }
    }
    return hazeOver(color,rd,haze,0.075,time);
}

// ---------------------------------------------------------------- Singularity, repainted

// One composition for every palette: PaletteDeep is the void, PaletteCloud the shadow inside the nebula, PaletteGlow
// and PaletteAccent the two rim colours, PaletteCore the white-hot highlight and PaletteHorizon the mist.
vec3 singularitySky(vec3 rd, float footprint, float time) {
    vec3 voidColor=unpaint(PaletteDeep.rgb), cloudShadow=unpaint(PaletteCloud.rgb), mist=unpaint(PaletteHorizon.rgb);
    vec3 primary=palLight(PaletteGlow.rgb), secondary=palLight(PaletteAccent.rgb), highlight=palLight(PaletteCore.rgb);
    const float RADIUS=0.205, ROLL=-0.34, SQUASH=0.27;
    vec3 centre=SINGULARITY_CENTER;
    vec2 raw=aboutCentre(rd,centre)/RADIUS;
    vec2 uv=swirl(raw,-ROLL);
    float r=length(uv), pixel=max(footprint/RADIUS,1e-3);
    float away=length(rd-centre);
    vec3 color=mix(voidColor,mix(voidColor,mist,0.52),exp(-square(rd.y*3.0)));
    color+=primary*exp(-away*away*5.0)*0.055;
    color+=starRiver(rd,normalize(cross(centre,vec3(-0.70,0.68,-0.20))),0.15,primary*0.085,secondary*0.085,footprint);
    // Stars are bent toward the hole as they pass it.
    vec3 bent=normalize(rd+(centre-rd*dot(rd,centre))*min(0.010/max(away*away,0.012),0.55));
    float clear=smoothstep(1.02,1.30,r);
    color+=paletteStars(bent,footprint,time,clear);
    color+=cometFlight(rd,footprint,time,5,mix(highlight,vec3(1.0),0.30),primary,0.24)*clear;
    // Nebula cradles the upper left, the lower left and the right.
    vec3 upperLeft=rd-normalize(vec3(-0.80,0.55,-0.62)), lowerLeft=rd-normalize(vec3(-0.72,0.10,-0.68)),
        right=rd-normalize(vec3(0.85,0.30,-0.52));
    float shape=clamp(exp(-dot(upperLeft,upperLeft)*4.0)+exp(-dot(lowerLeft,lowerLeft)*3.0)+exp(-dot(right,right)*3.0)
        +0.80*exp(-square((rd.y-0.05)*8.0))+0.18,0.0,1.0);
    Ink ink=Ink(cloudShadow*0.80,mix(cloudShadow,primary*0.11,0.45)+secondary*0.006,cloudShadow*1.15,primary*0.46,
        secondary*0.30,highlight*0.28);
    vec4 banks=stormBanks(rd,skyChart(centre),shape,ink,time);
    color=color*(1.0-banks.a)+banks.rgb;
    if (r<6.5) {
        float outside=max(r-1.0,0.0);
        float angle=atan(uv.y,uv.x+1e-6), turns=angle/6.2831853;
        color+=primary*(exp(-outside/0.55)*0.13)*step(1.0,r);
        // The rings: a wide tilted ellipse of dust. The far half passes behind the sphere.
        vec2 q=vec2(uv.x,uv.y/SQUASH);
        float rr=length(q), w=pixel/SQUASH;
        float swing=atan(q.y,q.x+1e-6)/6.2831853;
        float lines=textureLod(SkyNoise,vec2(rr*0.62,0.53),0.0).g;
        float clumps=textureLod(SkyNoise,vec2(swing*2.0-time*0.012,rr*0.90),0.0).r;
        float strands=textureLod(SkyNoise,vec2(swing*3.0-time*0.020,rr*1.30+0.30),0.0).b;
        float band=smoothstep(1.28-w,1.60+w,rr)*(1.0-smoothstep(2.55,3.40+w,rr));
        float density=band*(0.34+0.66*smoothstep(0.28,0.78,lines))*(0.30+1.05*smoothstep(0.30,0.80,clumps))
            +band*square(smoothstep(0.50,0.95,strands))*0.30;
        vec3 ringColor=mix(highlight,primary,smoothstep(1.35,2.05,rr));
        ringColor=mix(ringColor,secondary,smoothstep(2.05,2.95,rr));
        float beam=1.0-0.42*q.x/max(rr,1e-3);
        vec3 ringLight=ringColor*(density*beam*0.80+exp(-square((rr-2.05)/0.85))*0.085*smoothstep(1.0,1.5,rr));
        float ringAlpha=clamp(density*0.80,0.0,0.92);
        float behind=uv.y>0.0 ? smoothstep(1.0-pixel,1.0+pixel,r) : 1.0;
        if (uv.y>0.0) color=color*(1.0-ringAlpha*behind)+ringLight*behind;
        // Velvet black, fading softly in depth toward its edge.
        float disc=1.0-smoothstep(1.0-pixel*1.2,1.0+pixel*1.2,r);
        vec3 sphere=vec3(0.0012,0.0010,0.0022)+primary*square(square(smoothstep(0.45,1.0,r)))*0.070;
        color=mix(color,sphere,disc);
        // Light bent over the top and under the bottom, from the far side of the rings.
        float grain=textureLod(SkyNoise,vec2(turns*5.0-time*0.015,r*1.10),0.0).b;
        float over=exp(-square((r-1.24)/(0.10+0.09*grain)))*smoothstep(-0.15,0.65,uv.y/max(r,1e-3));
        float under=exp(-square((r-1.13)/0.055))*smoothstep(0.10,0.75,-uv.y/max(r,1e-3));
        color+=(mix(primary,highlight,exp(-square((r-1.16)/0.09)))*over*(0.45+1.0*grain)+secondary*under*0.55)
            *smoothstep(1.0-pixel,1.03,r);
        // The photon ring, shading from one rim colour to the other with crisp relativistic beaming.
        float side=0.5+0.5*cos(angle-2.35);
        vec3 ringHue=mix(secondary,primary,smoothstep(0.15,0.68,side));
        ringHue=mix(ringHue,highlight,pow(side,3.0)*0.95);
        color+=ringHue*(exp(-square((r-1.022)/max(0.022,pixel*0.85)))*(0.65+1.45*side)+exp(-outside/0.075)*0.55*step(1.0,r));
        // One eruption along the upper arc.
        float off=atan(sin(angle-1.95),cos(angle-1.95));
        float arc=exp(-square(off/0.55));
        float tongues=textureLod(SkyNoise,vec2(turns*9.0+time*0.004,r*0.60-time*0.030),0.0).b;
        float flare=arc*exp(-outside/(0.07+0.36*square(tongues)))*smoothstep(0.96,1.05,r);
        color+=mix(primary,highlight,exp(-outside/0.10))*flare*1.55;
        color+=highlight*exp(-square(off/0.16))*exp(-square((r-1.04)/0.07))*1.4;
        if (uv.y<=0.0) color=color*(1.0-ringAlpha)+ringLight;
        // Mist and torn cloud drift across the far tips of the rings, so they stand in the air and not in front of it.
        float tips=smoothstep(1.70,2.75,abs(uv.x))*(1.0-smoothstep(3.6,5.6,abs(uv.x)))*exp(-square(uv.y/1.5));
        if (tips>0.01 && Screen.w>=0.5) {
            vec2 chart=skyChart(rd), light=skyChart(centre);
            Storm veil=stormCloud(chart+vec2(time*0.0020,0.0),light,0.60,31.0,0.60);
            vec3 wisp=mix(mix(voidColor,mist,0.75),stormShade(veil,ink,0.35)*1.15,veil.cover);
            color=mix(color,wisp,tips*(0.24+0.30*smoothstep(0.0,1.0,veil.cover)));
        }
    }
    return hazeOver(color,rd,mist,0.078,time);
}

// ---------------------------------------------------------------- Nebula

// The Nebula sky: jewel-toned banks of ionized gas and crisp Bok dust lanes round a knot of young stars.
vec4 nebulaSky(vec3 rd, float footprint, float time) {
    Ink ink=Ink(vec3(0.0028,0.0018,0.0110),vec3(0.042,0.015,0.120),vec3(0.012,0.018,0.068),vec3(0.280,0.160,0.720),
        vec3(0.025,0.320,0.520),vec3(0.92,0.68,0.98));
    vec3 heart=normalize(vec3(0.14,0.36,-1.0));
    float off=dot(rd,vec3(0.4194,0.7990,0.4314));
    float shape=max(clamp(exp(-square((off-0.18)*1.5))+0.50*exp(-square((rd.y-0.08)*3.8)),0.0,1.0),bankShape(rd,heart));
    vec3 haze=vec3(0.018,0.009,0.056);
    vec3 color=mix(vec3(0.0022,0.0014,0.0120),haze,exp(-square(rd.y*2.8))*0.65);
    color+=starRiver(rd,normalize(cross(heart,vec3(-0.66,0.70,-0.28))),0.16,vec3(0.040,0.024,0.145),vec3(0.025,0.095,0.190),footprint);
    vec4 banks=stormBanks(rd,skyChart(heart),shape,ink,time);
    color+=gemStars(rd,footprint,time)*(1.0-banks.a*0.72);
    color=color*(1.0-banks.a)+banks.rgb*(1.18+0.78*smoothstep(0.45,1.45,length(rd-heart)));
    // Crisp dark dust silhouettes cutting through the luminous gas for cinematic depth.
    vec2 nc=rd.xz*2.0/(1.0+abs(rd.y)+0.16);
    float pillarNoise=textureLod(SkyNoise,nc*1.35+vec2(0.17,0.42),0.0).r
        *0.6+textureLod(SkyNoise,nc*3.1-vec2(0.31,0.19),0.0).g*0.4;
    float pillar=smoothstep(0.62,0.84,pillarNoise)*smoothstep(0.05,0.45,banks.a)*(1.0-smoothstep(0.40,0.85,length(rd-heart)));
    color=mix(color,vec3(0.004,0.002,0.014),pillar*0.62);
    color+=vec3(0.55,0.34,1.0)*exp(-square((pillarNoise-0.62)*22.0))*banks.a*0.24;
    float away=length(rd-heart);
    float ragged=away+(textureLod(SkyNoise,nc*1.7,0.0).b-0.4)*0.085;
    color+=vec3(0.68,0.22,0.92)*exp(-ragged*ragged*250.0)*0.68+vec3(0.35,0.30,0.95)*exp(-away*5.0)*0.22
        +vec3(1.0,0.86,0.98)*(exp(-away*away*12000.0)*1.9+exp(-away*55.0)*0.32);
    color+=cometFlight(rd,footprint,time,3,vec3(0.96,0.94,1.0),vec3(0.48,0.40,1.0),0.20)*(1.0-banks.a*0.5);
    color=hazeOver(color,rd,haze,0.078,time);
    return vec4(color,1.0-banks.a*0.76);
}

#ifdef SKY_ART
// The north view uses the original 68-degree lens. The remaining sphere is covered with
// overlapping charts cut from quiet cloud banks, avoiding a second sun and a pole seam.
// A manual angular footprint keeps mip selection continuous across chart boundaries.
vec3 artSample(vec2 uv, float pixelWidth) {
    return textureLod(SkyArtwork,uv*vec2(1.0,1530.0/816.0),max(0.0,log2(max(pixelWidth,1.0))-0.72)).rgb;
}

// A belt of oblique projections looks across the original nebula banks.
// Angular coordinates stay continuous across y=0, with no plane intersection,
// reflected planets or horizon strip. Clamp the source to clean areas on
// either side of the focal disc. The cap is one chart across the south pole.
vec3 cloudPanel(vec3 rd, vec2 axis, vec2 wind, float footprint, float tier) {
    float along=dot(rd.xz,axis);
    float side=dot(rd.xz,vec2(-axis.y,axis.x));
    vec2 tilt=mix(vec2(.990216,.139543),vec2(.696707,.717356),tier);
    float facing=along*tilt.x-rd.y*tilt.y;
    vec2 q=vec2(side,rd.y*tilt.x+along*tilt.y)*2.0/(1.0+facing);
    float reverse=axis.x-axis.y;
    float hand=reverse*(1.0-2.0*tier);
    // Art on the right is narrower. Turn its wisps onto a diagonal.
    float right=step(0.0,hand);
    float angle=axis.x*.48+axis.y*.15+tier*.46;
    q=swirl(q,angle);
    vec2 origin=mix(vec2(.194,.226),vec2(.862,.193),right);
    vec2 scale=mix(vec2(.218,.408),vec2(.158,.33),right);
    q+=wind*.039;
    q.x+=.048*sin(5.1*q.y+reverse+q.x*2.7);
    // Compress only the outer overlap, where the adjacent panel takes over.
    vec2 local=q*scale;
    vec2 reach=mix(vec2(.180,.205),vec2(.127,.174),right);
    vec2 k=local/reach;
    local*=inversesqrt(sqrt(1.0+k*k*k*k));
    vec2 uv=origin+local*vec2(hand,-1.0);
    return artSample(uv,footprint*mix(615.0,445.0,right));
}
vec3 skyBelt(vec3 rd, vec2 wind, float footprint, float tier) {
    vec2 d=abs(rd.xz);
    float join=smoothstep(-.145,.145,d.x-d.y);
    vec3 col=vec3(0);
    if (join<1.0) col=cloudPanel(rd,vec2(0,sign(rd.z)),wind,footprint,tier);
    if (join>0.0) col=mix(col,cloudPanel(rd,vec2(sign(rd.x),0),wind,footprint,tier),join);
    return col;
}
vec3 deepCanvas(vec3 rd, vec2 wind, float footprint) {
    float deep=-rd.y;
    float tier=smoothstep(.34,.58,deep+.063*wind.x);
    float pole=smoothstep(.825,.944,deep);
    vec3 col=vec3(0);
    if (tier<1.) col=skyBelt(rd,wind,footprint,0.0);
    if (tier>0. && pole<1.) col=mix(col,skyBelt(rd,wind,footprint,1.0),tier);
    if (pole>0.) {
        vec2 p=swirl(rd.xz,1.75)+wind*.029;
        vec2 uv=vec2(.202,.225)+p*vec2(.312,.35);
        col=mix(col,artSample(uv,footprint*815.0),pole);
    }
    return col*(.98-.095*smoothstep(.12,1.0,deep));
}

vec3 outerDome(vec3 rd, vec2 wind, float footprint) {
    // At the horizon use exactly the same directional belt on both sides.
    // The upper belt has its own orientation. Near zenith a single bounded
    // tangent patch takes over before a lateral projection can run off-canvas.
    float cap=smoothstep(.83,.946,rd.y);
    float band=smoothstep(.16,.51,rd.y+wind.x*.052);
    vec3 col=vec3(0);
    if (band<1.) col=skyBelt(rd,wind,footprint,0.0);
    if (band>0. && cap<1.) {
        vec2 p=swirl(rd.xz,1.96);
        col=mix(col,skyBelt(vec3(p.x,-rd.y,p.y),wind,footprint,1.),band);
    }
    if (cap>0.) {
        vec2 uv=vec2(.188,.192)+swirl(rd.xz,-.8)*vec2(.293,.292)+wind*.024;
        col=mix(col,artSample(uv,footprint*762.0),cap);
    }
    return col;
}

vec3 artTint(vec3 rgb, int mode, int style) {
    if (style==4) {
        // The source is turquoise. Rotate by the slider's *absolute* hue while keeping
        // the little blue and green variations on either side of the main cloud colour.
        float hue=265.0+Weather.w*360.0;
        float violet=max(0.0,1.0-abs(hue-265.0)/65.0);
        float v=max(rgb.r,max(rgb.g,rgb.b));
        float c=v-min(rgb.r,min(rgb.g,rgb.b));
        if (c>0.00001) {
            float h=v==rgb.r ? (rgb.g-rgb.b)/c : v==rgb.g ? 2.0+(rgb.b-rgb.r)/c : 4.0+(rgb.r-rgb.g)/c;
            vec3 phase=mod(h+(hue-186.0)/60.0+vec3(0,4,2),6.0);
            float shade=1.0-smoothstep(.47,1.0,v);
            rgb=(v-c*(1.0-.32*violet*shade)*clamp(2.0-abs(phase-3.0),0.0,1.0))*(1.0-.19*violet*shade);
        }
        return clamp(mix(vec3(dot(rgb,vec3(.299,.587,.114))),rgb,FogColor.w),0.0,1.0);
    }
    if (mode==6) return mix(rgb*vec3(1.0,1.08,1.16),mix(rgb.bgr,rgb.gbr,.42),smoothstep(.0,.19,rgb.r-rgb.b));
    if (mode==7) return vec3(max(rgb.r,rgb.b*.94),rgb.g*.57+pow(rgb.g,4.0)*.43,rgb.b*.54+pow(rgb.b,3.0)*.46);
    if (mode==8) return vec3(rgb.r*.94,rgb.g*.48+.4*pow(rgb.g,3.0),rgb.b*.70+rgb.r*.31);
    return rgb;
}

// Solar and Cyan feature painted rings. When disabled, reveal an unbroken disc with
// a sunlit limb. The other eclipse presets can opt into a thin procedural ring.
vec3 artEclipse(vec3 base, vec3 beyond, vec2 p, float pixel, bool bakedRing, float time) {
    float r=length(p);
    if (r>3.9) return base;
    vec2 plane=swirl(vec2(p.x,-p.y),-.32);
    if (bakedRing && !paletteFlag(2)) {
        float rr=length(plane*vec2(1.0,3.2));
        float cover=(1.0-smoothstep(2.45,3.65,rr))*(1.0-smoothstep(2.50,3.28,r));
        cover=max(cover,1.0-smoothstep(.94,1.04,r));
        float rim=exp(-abs(r-1.0)*4.4);
        vec3 shine=mix(PaletteGlow.rgb,PaletteCore.rgb,rim);
        vec3 corona=screen(beyond*.76,shine*(.68*rim+.17*exp(-abs(r-1.0))));
        vec3 shadow=mix(vec3(.026,.020,.056),PaletteGlow.rgb*.18,.55-.43*p.y);
        vec3 clean=mix(shadow+PaletteGlow.rgb*.09*pow(min(1.0,r),6.0),corona,smoothstep(1.0-pixel,1.0+pixel,r));
        clean=screen(clean,shine*exp(-square((r-1.0)/max(.028,pixel)))*1.25);
        base=mix(base,clean,cover);
    } else if (!bakedRing && paletteFlag(2)) {
        float rr;
        float ring=skyRing(plane,.26,pixel,rr);
        float edge=exp(-square((rr-1.51)/max(.036,pixel*2.0)))+.7*exp(-square((rr-2.09)/max(.025,pixel*2.0)));
        base=screen(base,mix(PaletteGlow.rgb,PaletteCore.rgb,.62)*ring*(.28+edge));
    }
    float ray=sin(dot(p,vec2(4.0,6.0))+time*.68);
    return screen(base,PaletteGlow.rgb*(.065+.04*ray)*exp(-abs(r-1.0)*7.0));
}

// Stereographic projection has no seams inside either hemisphere.
vec3 artGlints(vec3 rd, float footprint, float time) {
    if (Stars.x<=0.0 || Stars.y<=0.0 || Screen.w<.5) return vec3(0.0);
    vec2 pos=skyChart(vec3(rd.x,abs(rd.y),rd.z))*19.0;
    vec3 p=fract(floor(pos).xyx*vec3(.1031,.1030,.0973));
    p+=dot(p,p.yzx+33.33);
    vec3 rnd=fract((p.xxy+p.yzz)*p.zyx);
    vec2 q=abs(fract(pos)-(.18+.64*rnd.xy));
    float size=clamp(footprint*23.0,.016,.085);
    float ray=min(q.x,q.y)*4.0+max(q.x,q.y);
    float star=1.0-smoothstep(.0,size*3.1,ray);
    float pulse=.55+.45*sin(time*Stars.w*(1.1+rnd.x)+rnd.y*19.0);
    return vec3(.82,.92,1.0)*star*pulse*smoothstep(1.-clamp(.23*Stars.x,.01,.95),1.0,rnd.z)*min(Stars.y,2.0)*3.2;
}

// Delicate pinpoint starfield for lower/outer hemisphere domes so looking down matches the upper artwork crispness.
vec3 artDeepStars(vec3 rd, float footprint, float time) {
    if (Stars.y<=0.0) return vec3(0.0);
    vec3 s=starFrame(rd);
    float px=max(footprint,0.00065);
    vec3 light=vec3(0.0);
    for (int i=0; i<2; ++i) {
        float cells=i==0 ? 150.0 : 72.0;
        float chance=(i==0 ? 0.14 : 0.055)*Stars.x*(Screen.w<0.5 ? 0.45 : 1.0);
        vec3 cell=floor(s*cells);
        vec3 h=hash33(cell+float(i)*29.0+7.0);
        if (h.x>chance) continue;
        vec3 at=normalize(cell+0.28+0.44*vec3(h.y,h.z,fract(h.x*43.0)));
        float dist=length(s-at);
        float core=exp(-square(dist/(px*(i==0 ? 0.62 : 0.85))));
        float twinkle=1.0+0.18*Stars.w*sin(time*(0.7+h.y)+h.z*36.0);
        float bright=(i==0 ? 0.10+0.26*h.y : 0.28+0.48*h.y*h.y)*twinkle;
        vec3 tint=mix(vec3(0.86,0.92,1.0),vec3(0.62,0.82,1.0),smoothstep(0.4,0.95,h.z));
        light+=tint*core*bright;
    }
    return light*min(Stars.y,1.8);
}

// Thin electric arc that stays softly luminous between flashes (for dramatic side lightning on Inferno).
float fireArc(vec3 rd, float heading, float top, float seed, float footprint, float time) {
    float azimuth=mod(atan(rd.x,-rd.z)-heading+PI,2.0*PI)-PI;
    float u=azimuth*length(rd.xz);
    if (abs(u)>0.28 || rd.y>top || rd.y<-0.04) return 0.0;
    float t=clamp((top-rd.y)/(top+0.04),0.0,1.0);
    float width=max(footprint*0.92,0.00075)*(1.18-0.42*t);
    float d=abs(u-boltPath(t,seed,top*1.25));
    float fork=t>0.32 ? abs(u-boltPath(0.32,seed,top*1.25)-(t-0.32)*top*0.36-boltPath(t*1.65,seed+9.0,top)*0.55) : 1.0;
    float line=exp(-square(d/width))+exp(-d/(width*7.5))*0.18
        +(exp(-square(fork/(width*0.65)))+exp(-fork/(width*5.0))*0.11)*(1.0-smoothstep(0.58,0.82,t))*0.72;
    float beat=floor(time*1.3+seed*13.0);
    float flash=step(0.65,hash13(vec3(beat,seed,3.0)))*exp(-fract(time*1.3+seed*13.0)*3.8);
    float pulse=0.46+0.12*sin(time*(2.1+seed*3.0))+0.46*flash;
    return line*smoothstep(-0.04,0.06,rd.y)*(1.0-smoothstep(top*0.76,top,rd.y))*pulse;
}

vec3 artSky(int style, vec3 rd, float footprint, float aa, float time, vec3 moon, float moonVisible) {
    int mode=int(PaletteCloud.w+.5);
    bool fire=style==18;
    bool spin=mode==4 || (fire && paletteFlag(4));
    bool bloodEclipse=(style==7 && mode==1 && PaletteGlow.r>PaletteGlow.b*1.5);
    float zoom=(fire && spin) ? 0.72 : 1.0;
    // Preserve the actual ray for lighting and weather. Only the wind field
    // uses two stereographic charts, joined at their common equator.
    vec2 chart=skyChart(vec3(rd.x,abs(rd.y),rd.z));
    vec2 wind=drift(chart*.24+vec2(time*.0041,-time*.0016));
    vec2 plane=rd.xy/max(-rd.z,.28);
    vec2 uv=vec2(.5,.51)+plane*vec2(1.0/2.40,-1.0/1.35);
    // Keep a full-resolution, rectilinear centre. Overlap the outer charts at the frame edges.
    float blend=max(smoothstep(.376,.496,abs(uv.x-.5)),1.0-smoothstep(.002,.120,uv.y));
    blend=max(blend,smoothstep(-.64,-.42,rd.z));
    vec2 focus=vec2(PaletteCore.w,PaletteGlow.w);
    vec2 p=(uv-focus)*vec2(1.0,.5625)/(PaletteAccent.w/zoom);
    float r=length(p);
    float focusWeight=(1.0-smoothstep(1.15,1.85,r))*(1.0-blend);
    float height=mix(.145+.042*wind.x+.020*sin(6.0*rd.x+3.0*rd.z),.028,focusWeight);
    // Preserve painted crimson clouds on Bloodmoon eclipse with a soft wavy blend; feather Inferno widely into deep clouds.
    float belowWave=.028*sin(rd.x*6.5+rd.z*3.5)+.024*wind.x;
    if (bloodEclipse) height=mix(height,mix(.088,.048,focusWeight)+belowWave,1.0-blend);
    float below=fire
        ? 1.0-smoothstep(-.06,.18+belowWave*1.2,rd.y)
        : 1.0-smoothstep(bloodEclipse ? -.015 : -.035,height,rd.y);
    vec3 continuation=vec3(0.0);
    if (below>0.0) continuation=deepCanvas(rd,wind,footprint);
    vec3 around=vec3(0.0);
    if (below<1.0 && (blend>0.0 || (mode==2 && !paletteFlag(2)))) around=outerDome(rd,wind,footprint);
    vec3 rgb=around;
    if (below<1.0 && blend<1.0) {
        vec2 at=focus+(uv-focus)*zoom;
        float mask=smoothstep(.95,2.4,r);
        // Gas drifts gently. A planet's limb, stars near the disc and the accretion plane stay rigid.
        at+=wind*vec2(.012,.017)*(style==4 ? 1.0 : mask)*smoothstep(0.0,.14,rd.y)*zoom;
        if (spin) {
            // Advect bright knots along the arms. Two offset phases keep the motion
            // one-way without winding the texture tighter every minute.
            vec2 tp=(at-focus)*vec2(1.0,.5625)/PaletteAccent.w;
            float tr=length(tp);
            float flow=exp(-.72*tr*tr);
            float phase=fract(time*(fire ? .090 : .054));
            vec2 scale=PaletteAccent.w*vec2(1.0,1.777778);
            vec2 first=at+(swirl(tp,flow*(phase-.5)*.54)-tp)*scale;
            vec2 second=at+(swirl(tp,flow*(fract(phase+.5)-.5)*.54)-tp)*scale;
            float px=footprint*1133.33*zoom/max(-rd.z,.35);
            float w=.5-.5*cos(phase*2.0*PI);
            rgb=mix(artSample(second,px),artSample(first,px),w);
        } else {
            if (mode==3) at.y+=.009*sin(uv.x*38.0+time*.42)*(1.0-smoothstep(.10,.29,uv.y));
            rgb=artSample(at,footprint*1133.33*zoom/max(-rd.z,.35));
        }
        if (style==7) rgb=artEclipse(rgb,around,p,aa/(2.4*PaletteAccent.w),mode==2,time);
        if (style==19 && r<1.05) {
            float shine=.5+.5*sin(p.x*3.0-p.y*1.6+time*.46);
            rgb=screen(rgb,PaletteGlow.rgb*shine*.095*exp(-abs(r-1.0)*9.0));
        }
        if (spin || mode==5 || style==11 || style==20) {
            float flicker=.54+.28*sin(time*.86)+.18*sin(time*1.79+.2);
            rgb=screen(rgb,PaletteGlow.rgb*.095*exp(-r*r*.74)*flicker);
        }
        rgb=mix(rgb,around,blend);
    }
    // Complete the ringed planet's shadow where the reference dissolves
    // into the old horizon. The neighbouring gas remains visible behind it.
    if (focusWeight>0.0 && below>0.0 && (mode==2 || (style==19 && mode!=3))) {
        float limb=1.0-smoothstep(.969,1.018,r);
        float rim=exp(-abs(r-.987)*35.0);
        vec3 shadow=PaletteGlow.rgb*(.034+.079*r*r);
        if (style==19 && r<1.04) {
            // Recover striped cloud detail from the sunlit latitude, drifting
            // along the tilted orbit into shadow instead of a flat black cap.
            vec2 lat=vec2(p.x*.62-.15,-.20-.38*(p.y-.56)-.13*p.x);
            vec3 bands=artSample(focus+lat*PaletteAccent.w*vec2(1.,1.777778),footprint*955.);
            shadow=mix(bands*.56,bands*.19,smoothstep(.42,.98,p.y+.26*p.x))+PaletteGlow.rgb*.06;
        }
        continuation=mix(continuation,shadow,limb)+PaletteGlow.rgb*rim*.31;
    }
    rgb=artTint(mix(rgb,continuation,below),mode,style);
    float fireLum=dot(rgb,vec3(.299,.587,.114));
    if (fire) {
        // Deepen dark clouds and outer edges to moody obsidian-indigo while keeping golden fire peaks blazing.
        float shadowAmt=1.0-smoothstep(.16,.66,fireLum);
        rgb=pow(max(rgb,vec3(0.0)),vec3(1.0+.56*shadowAmt));
        vec3 coolDark=vec3(fireLum*.68,fireLum*.58,fireLum*.76);
        rgb=mix(coolDark,rgb,smoothstep(.04,.24,fireLum));
        float vig=mix(.56,1.0,exp(-r*r*.034));
        rgb*=mix(vig,1.0,smoothstep(.45,.82,fireLum));
    }
    float pulse=textureLod(SkyNoise,chart*.42+vec2(-time*.003,.13),0.0).a-.5;
    vec3 light=unpaint(rgb*(1.0+.065*pulse));
    float clear=smoothstep(.02,.17,rd.y);
    float visible=mix(smoothstep(1.05,1.6,r),1.0,max(blend,below));
    if (fire) {
        float bolt=fireArc(rd,-.58,.36,.31,footprint,time)+fireArc(rd,.56,.34,.77,footprint,time)
                   +fireArc(rd,-2.25,.31,.12,footprint,time)+fireArc(rd,2.30,.30,.58,footprint,time);
        vec3 arcTint=mix(palLight(PaletteGlow.rgb),palLight(PaletteCore.rgb),.58);
        light+=arcTint*bolt*.88;
        light+=artDeepStars(rd,footprint,time)*(1.0-smoothstep(.08,.30,fireLum))*.22;
        light+=embers(rd,time,palLight(PaletteGlow.rgb),palLight(PaletteCore.rgb))*.82;
    } else {
        // The illustration already supplies the fine star field in the north hero frame.
        // Add delicate pinpoint stars on outer/lower domes for razor-sharp full-sphere clarity.
        vec3 sparkle=artGlints(rd,footprint,time);
        sparkle=mix(vec3(dot(sparkle,vec3(.30,.59,.11))),sparkle,Stars.z);
        light+=max(sparkle,vec3(0.0))*visible*mix(.026,.052,blend);
        light+=artDeepStars(rd,footprint,time)*smoothstep(.15,.75,max(blend,below))*0.42;
        light+=meteors(rd,time,footprint)*visible;
        if (style==4 || style==19 || style==20)
            light+=cometFlight(rd,footprint,time,5,vec3(.84,.94,1.0),vec3(.32,.68,1.0),.14)*visible*.19;
    }
    if (moonVisible>.5) light+=moonLight(rd,moon,aa,footprint,1.0)*clear*.46;
    return light;
}
#endif

vec3 paletteSky(int style, vec3 rd, float footprint, float aa, float time, vec3 moon, float moonVisible) {
    if (style==7) return colorEclipse(rd,footprint,aa,time);
    if (style==11) return singularitySky(rd,footprint,time);
    if (style==18) return infernoSky(rd,footprint,aa,time,moon,moonVisible);
    if (style==19) return ringedWorldSky(rd,footprint,time);
    return vortexSky(rd,footprint,time);
}

void main() {
#ifdef CLOUD_CACHE_WRITE
    vec2 p=screenPosition;
    vec3 rd=normalize(vec3((p.x-p.y)*0.5,1.0-max(abs(p.x),abs(p.y)),(p.x+p.y)*0.5));
#elif defined(ENVIRONMENT_MAP)
    // Render the same sky in every direction; arena reflections sample this spherical environment.
    float azimuth=screenPosition.x*PI;
    float elevation=screenPosition.y*PI*0.5;
    vec3 rd=vec3(cos(elevation)*sin(azimuth),sin(elevation),cos(elevation)*cos(azimuth));
#else
    vec3 rd;
    vec4 nearWorld=InverseViewProjection*vec4(screenPosition,1.0,1.0);
    if(reflectedProjection()) {
        // Two homogeneous points recover an infinite ray even with view translation.
        vec4 farWorld=InverseViewProjection*vec4(screenPosition,0.0,1.0);
        rd=normalize(farWorld.xyz*nearWorld.w-nearWorld.xyz*farWorld.w);
        rd.y=-rd.y;
    } else {
        rd=normalize(nearWorld.xyz/nearWorld.w);
    }
#endif
#ifndef CLOUD_CACHE_WRITE
    // Full-sphere cosmic skies render true 3D rays all the way to the nadir (zero duplicate mirrored planets or equator crease).
    int preStyle=skyStyle();
    bool nativeFullSphere=preStyle>=18 || preStyle==4 || ((preStyle==7 || preStyle==11) && paletteOn());
    if (rd.y < 0.0 && !nativeFullSphere
#ifdef SKY_ART
        && PaletteCloud.w < .5
#endif
    ) {
        // Telescope the procedural dome smoothly through the equator. The
        // small rounded transition avoids a hard mirrored crease at zero.
        float y = -rd.y;
        rd.y = y * smoothstep(0.0,.085,y);
        rd.xz = swirl(rd.xz, y * (.64 + .86*y));
        rd = normalize(rd);
    }
#endif
    gRdDx=dFdx(rd);
    gRdDy=dFdy(rd);
    float footprint=max(length(gRdDx),length(gRdDy));
    float aa=max(footprint,0.00008), time=Clock.x;
    vec3 sun=normalize(vec3(-sin(Clock.y),cos(Clock.y),0.0));
    int themeStyle=skyStyle();
    if (themeStyle==7) sun=normalize(vec3(0.0,0.30,-1.0));
    if (themeStyle==8) sun=normalize(vec3(0.18,0.16,-1.0)); // low in the west-south-west, clear of most terrain
    if (themeStyle==10) {
        // Northern Sweden in winter: at noon the sun only just clears the horizon, in the south, and it sinks
        // shallowly, so the day is a long golden-pink skim and the night a long blue hour.
        float lifted=sun.y>0.0 ? sun.y*0.17 : sun.y*0.55;
        sun=normalize(vec3(sun.x*sqrt(max(1.0-lifted*lifted,0.0)),lifted,0.42));
    }
    // Skies that only exist at night look the same at every hour: their sun never rises.
    bool nightOnly=themeStyle==2 || themeStyle==3 || themeStyle==4 || themeStyle==5 || themeStyle==7 || themeStyle==9 || themeStyle==11
        || themeStyle>=18;
    if (nightOnly && themeStyle!=7) sun=vec3(0.0,-1.0,0.0);
    vec3 moon=normalize(vec3(-sin(Celestial.x),cos(Celestial.x),0.0));
    float day=smoothstep(-0.12,0.22,sun.y);
    float night=1.0-smoothstep(-0.16,0.04,sun.y);
    if (nightOnly) { day=0.0; night=1.0; }
    if (themeStyle==10) day*=0.70; // Weak winter light: a dimmer, rosier day than the sun's height alone gives.
    if (themeStyle==8) { day=1.0; night=0.0; }
    float rain=clamp(Weather.x,0.0,1.0);
    gStorm=smoothstep(0.0,0.85,rain);
    gCoverage=Settings.y>0.001 ? mix(Settings.y,max(Settings.y,0.88),gStorm*Ambient.y) : 0.0;
    float moonVisible=themeStyle==7 || themeStyle==11 || themeStyle>=19 ? 0.0 : step(0.5,Celestial.w);
    float moonUp=smoothstep(-0.05,0.25,moon.y)*night*moonVisible;
#ifdef CLOUD_CACHE_WRITE
    if (themeStyle>=12 && themeStyle<=17) {
        fragColor=pictureLayer(themeStyle,sceneNow(themeStyle,sun,moon),rd,sun,moon,footprint,time,day,moonUp);
        return;
    }
    fragColor=clouds(rd,sun,moon,time,day,moonUp,atmosphere(vec3(0.0,1.0,0.0),sun,day,moonUp));
    if ((themeStyle==1 || themeStyle==10) && night>0.0001 && gStorm<0.97)
        fragColor.rgb+=aurora(rd,time,footprint)*night*(1.0-rain)*(1.0-fragColor.a);
    return;
#endif
    #ifdef SKY_ART
    #ifdef SKY_ART_ONLY
    {
    #else
    if (PaletteCloud.w > 0.5) {
    #endif
        vec3 light=artSky(themeStyle,rd,footprint,aa,time,moon,moonVisible);
        vec4 ceiling=weatherDeck(rd,day,footprint,time);
        fragColor=finishSky(light*(1.0-ceiling.a)+ceiling.rgb,rd,day,footprint,time);
        return;
    }
    #endif
    // The recolourable skies, and an eclipse or black hole worn in colour, are whole scenes of their own.
    if (themeStyle>=18 || (themeStyle==7 || themeStyle==11) && paletteOn()) {
        vec3 themed=paletteSky(themeStyle,rd,footprint,aa,time,moon,moonVisible);
        vec4 ceiling=weatherDeck(rd,day,footprint,time);
        fragColor=finishSky(themed*(1.0-ceiling.a)+ceiling.rgb,rd,day,footprint,time);
        return;
    }
    if (themeStyle>=12) {
        // The painted skies have palettes of their own for every hour, then share the tail.
        vec3 painted=paintedSky(themeStyle,rd,sun,moon,footprint,aa,time,day,night,moonUp);
        vec4 deck=weatherDeck(rd,day,footprint,time);
        painted=painted*(1.0-deck.a)+deck.rgb;
        fragColor=finishSky(painted,rd,day,footprint,time);
        return;
    }
    vec3 color=atmosphere(rd,sun,day,moonUp);
#ifndef CLOUD_CACHE_READ
    vec3 zenith=atmosphere(vec3(0.0,1.0,0.0),sun,day,moonUp);
#endif

    // Deep sky continues below the terrain horizon instead of clipping at y=0.
    // Full-sphere Nebula and Lightning wrap cleanly all the way round to the nadir.
    float skyMask=(themeStyle==9 || themeStyle==4) ? 1.0 : smoothstep(-0.55,-0.32,rd.y);
    if (night>0.0001) {
        vec3 s=starFrame(rd);
        int style=skyStyle();
        float band=0.0, starVeil=1.0;
        vec3 deep=vec3(0.0);
        if (style==11) {
            s=starFrame(holeLens(rd));
            vec4 hole=singularity(rd,s,footprint,time);
            deep+=hole.rgb;
            starVeil=hole.a;
        }
        else if (style==3) { vec4 planet=ringedPlanet(rd,s,footprint,time); deep+=planet.rgb; starVeil=planet.a; }
        else if (style==4) {
            vec4 gas=nebulaSky(rd,footprint,time);
            deep+=styleTint(gas.rgb);
            starVeil=gas.a;
            gStarScale=Screen.w<0.5 ? 2.0 : 0.62;
        }
        else if (style==5) { deep+=styleTint(caustics(rd,footprint,time)); starVeil=0.35; }
        else if (style==9) { deep+=styleTint(lightning(rd,footprint,time)); starVeil=0.3; }
        // Moonlight and twilight wash out faint deep-sky light first.
        float darkness=night*(style==9 ? 1.0 : 1.0-moonUp*0.3)*(1.0-rain*0.9);
        if (gStorm<0.97) color+=starsAA(rd,s,time,band)*night*skyMask*(1.0-rain*0.9)*starVeil;
        if (gStorm<0.5) color+=meteors(rd,time,footprint)*night*skyMask*(1.0-rain)*(1.0-moonUp*0.4);
        color+=deep*darkness*skyMask;
#ifndef CLOUD_CACHE_READ
        if ((style==1 || style==10) && gStorm<0.97) color+=aurora(rd,time,footprint)*night*skyMask*(1.0-rain);
#endif
    }
    if (!nightOnly) color+=sunLight(rd,sun,aa)*(1.0-rain*0.85);
    if (moonVisible>0.5) color+=moonLight(rd,moon,aa,footprint,night);
    if (themeStyle==0) {
        // While rain passes, and for a while after it has gone (Ambient.w), the bow stands against the far sky.
        float bow=max(Ambient.w,smoothstep(0.02,0.18,rain)*(1.0-smoothstep(0.45,0.85,rain)))*day*smoothstep(0.0,0.12,sun.y);
        if (bow>0.001) color+=rainbow(rd,sun)*0.20*bow*smoothstep(0.0,0.06,rd.y);
        if (gCoverage>0.001) {
            vec4 ice=cirrus(rd,sun,moon,time,footprint,day,moonUp)*(1.0-rain);
            color=color*(1.0-ice.a)+ice.rgb;
        }
    }
#ifdef CLOUD_CACHE_READ
    vec4 cloud=skyLayer(rd);
#else
    vec4 cloud=clouds(rd,sun,moon,time,day,moonUp,zenith);
#endif
    // Cosmic: at night the clouds thin away so the Milky Way, not a grey deck, fills the sky.
    if (themeStyle==2) cloud*=1.0-night*0.85;
    color=color*(1.0-cloud.a)+cloud.rgb;
    // Crepuscular rays: with a low sun behind broken cloud, shafts of light and shadow fan out from it.
    float shaftStrength=(1.0-smoothstep(0.10,0.55,sun.y))*smoothstep(-0.10,0.0,sun.y)*smoothstep(0.05,0.40,gCoverage)*(1.0-gStorm)*day;
    if (shaftStrength>0.001) {
        float d=length(rd-sun);
        vec3 tangent=normalize(cross(sun,vec3(0.0,1.0,0.0))), bitangent=cross(tangent,sun);
        vec2 around=normalize(vec2(dot(rd,tangent),dot(rd,bitangent))+vec2(1e-6,0.0));
        float shafts=noise3(vec3(around*6.0,time*0.012))*0.6+noise3(vec3(around*17.0+3.0,time*0.017))*0.4;
        vec3 tint=mix(vec3(1.0,0.42,0.14),vec3(1.0,0.86,0.62),smoothstep(-0.02,0.30,sun.y));
        color+=tint*smoothstep(0.40,0.72,shafts)*exp(-d*2.6)*smoothstep(0.04,0.22,d)*0.16*shaftStrength
            *(1.0-0.7*cloud.a)*smoothstep(0.0,0.06,rd.y);
    }
    // Lightning lights the clouds around the strike from below, for a moment.
    if (Lightning.w>0.001) {
        vec3 strike=normalize(Lightning.xyz+vec3(0.0,1e-4,0.0));
        color+=vec3(0.60,0.66,0.88)*Lightning.w*cloud.a*(0.04+0.7*exp(-length(rd-strike)*3.2));
    }
    if (themeStyle==7) {
        // Total eclipse: velvet black disc ringed by razor silver-white inner corona, silky polar plumes,
        // and a faint sapphire-silver star river on the far hemisphere so no direction feels empty.
        color+=starRiver(rd,normalize(cross(sun,vec3(-0.66,0.70,-0.28))),0.14,
            vec3(0.008,0.014,0.036),vec3(0.014,0.022,0.048),footprint)*smoothstep(0.14,0.35,length(rd-sun));
        color+=vec3(0.018,0.026,0.052)*exp(-max(rd.y,0.0)*4.8)*0.65;
        float d=length(rd-sun);
        float radius=0.10;
        float disk=1.0-smoothstep(radius-aa*1.5,radius+aa*1.5,d);
        vec3 tangent=normalize(cross(sun,vec3(0.0,1.0,0.0)));
        vec3 bitangent=normalize(cross(tangent,sun));
        // Seamless all the way round (no atan wrap): long fine rays and broad silky equatorial plumes.
        vec2 around=normalize(vec2(dot(rd,tangent),dot(rd,bitangent))+vec2(1e-6,0.0));
        float beyond=max(d-radius,0.0);
        float fine=noise3(vec3(around*14.0,time*0.02));
        float broad=noise3(vec3(around*3.6+7.0,time*0.008));
        float eqPlume=0.5+0.5*pow(abs(around.x),1.6);
        float reach=0.012+0.058*pow(broad,2.0)*eqPlume+0.028*pow(fine,2.6);
        float streamers=exp(-beyond/reach)*(0.32+0.78*fine*fine);
        float inner=exp(-beyond/0.0055);
        float rim=exp(-square((d-radius)/max(0.0014,aa*1.1)));
        // Diamond ring sparkle on the upper-left limb.
        float diamond=exp(-square((d-radius)/0.006))*pow(max(dot(around,normalize(vec2(-0.72,0.69))),0.0),32.0)*1.3;
        color=mix(color,vec3(0.0010,0.0012,0.0024),disk);
        color+=vec3(0.88,0.93,1.0)*((streamers*0.58+inner*0.95)*(1.0-disk)+rim*2.4+diamond);
        if (paletteFlag(2) && dot(rd,sun)>0.3) {
            vec2 uv=swirl(vec2(dot(rd,tangent),dot(rd,bitangent))/radius,-PaletteDeep.w);
            float rr;
            float ring=skyRing(uv,PaletteAccent.w,aa/radius,rr);
            color=color*(1.0-ring*0.35)+vec3(0.45,0.52,0.68)*ring*0.78;
        }
    }

    if (!nightOnly || Deck.x>0.001) {
        // These skies already pile up volumetric storm cloud when clouds are on; the deck adds its churn and edge light on
        // top. With clouds off there is none, and a storm still needs its ceiling, so the deck is drawn in full.
        vec4 deck=weatherDeck(rd,day,footprint,time);
        float share=Settings.y>0.001 ? mix(0.6,1.0,Deck.x) : 1.0;
        color=color*(1.0-deck.a*share)+deck.rgb*share;
    }
    fragColor=finishSky(color,rd,day,footprint,time);
}
