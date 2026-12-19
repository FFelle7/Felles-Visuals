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
    // and PaletteHorizon.w its flags: 1 repaint, 2 eclipse ring, 4 inferno eye, 8 flare.
    vec4 PaletteCore;
    vec4 PaletteGlow;
    vec4 PaletteAccent;
    vec4 PaletteDeep;
    vec4 PaletteHorizon;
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
    if ((themeStyle==7 || themeStyle==11) && paletteOn()) {
        // Repainted: solid haze in the preset's horizon colour, fading into its deep zenith.
        night=mix(unpaint(PaletteHorizon.rgb),unpaint(PaletteDeep.rgb),smoothstep(0.0,0.55,y));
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
    if (rd.y <= -0.02 || Stars.y <= 0.0) return vec3(0.0);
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
    int style=skyStyle();
    float quiet=style==2 ? 0.42 : style==7 ? 0.55 : style==10 ? 0.85 : style==3 ? 0.7 : 1.0;
    if (quiet<0.99) {
        float clump=noise3(s*2.6+vec3(4.1,7.3,1.9))*0.65+noise3(s*6.1+vec3(9.2,2.7,5.5))*0.35;
        gStarScale=quiet*mix(0.25,1.75,smoothstep(0.32,0.72,clump))+band*0.9;
    }
    vec3 field=vec3(0.0);
    if (weights.x>0.0) field+=starChart(uvX,dx,s.x>0.0?0.0:1.0,time,band)*weights.x;
    if (weights.y>0.0) field+=starChart(uvY,dy,s.y>0.0?2.0:3.0,time,band)*weights.y;
    if (weights.z>0.0) field+=starChart(uvZ,dz,s.z>0.0?4.0:5.0,time,band)*weights.z;
    // Atmospheric extinction near the horizon.
    return field*mix(0.25,1.0,smoothstep(-0.02,0.3,rd.y))*Stars.y;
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

// ---------------------------------------------------------------- Nebula

vec3 nebula(vec3 rd, vec3 s, float footprint, float time) {
    float y=max(rd.y+0.02,0.0);
    vec3 sky=mix(vec3(0.020,0.012,0.075),vec3(0.008,0.005,0.032),smoothstep(0.0,0.9,y));
    vec3 p=s*1.3+vec3(time*0.002,0.0,-time*0.0015);
    float warp=noise3(p*0.8+vec3(4.0,1.0,7.0));
    float n=fbm(p*1.1+warp*0.9,4,footprint*1.4);
    float body=smoothstep(0.40,0.80,n), core=smoothstep(0.58,0.86,n);
    float tint=noise3(p*0.45+vec3(9.0,3.0,2.0));
    vec3 deep=mix(vec3(0.06,0.06,0.30),vec3(0.24,0.08,0.45),tint);
    vec3 glow=mix(deep,vec3(0.55,0.38,0.95),core);
    // Dust in front of the emission has a different scale from the large cloud behind it.
    float dust=fbm(p*7.0+vec3(warp*2.2,1.8,5.3),4,footprint*9.1);
    float lanes=smoothstep(0.43,0.68,dust)*body;
    vec3 emission=glow*body*0.50+vec3(0.75,0.54,0.86)*core*core*0.20;
    return sky+emission*(1.0-0.72*lanes)+vec3(0.06,0.13,0.26)*body*(1.0-lanes)*tint;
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
    float warp=noise3(vec3(q*0.55,t*0.7));
    float n=noise3(vec3(q+warp*1.6,t));
    return 1.0-abs(n*2.0-1.0);
}

vec3 caustics(vec3 rd, float footprint, float time) {
    // Projected onto a ceiling above the world, like light dancing on the underside of water.
    float lift=max(rd.y,0.0)+0.18;
    vec2 q=rd.xz/lift*2.2;
    float t=time*0.10;
    float pixel=footprint/lift*2.2;
    float sharp=mix(14.0,3.0,clamp(pixel*8.0,0.0,1.0)); // lines soften where they would alias
    float near=pow(causticLines(q,t),sharp), far=pow(causticLines(q*1.6+vec2(3.1,7.7),t*1.3),sharp*1.2);
    float y=max(rd.y+0.02,0.0);
    // Deep water at the horizon, brightening to aqua straight up, where the sun stands above the surface.
    vec3 sky=mix(vec3(0.004,0.036,0.058),vec3(0.012,0.115,0.135),smoothstep(0.0,1.0,y));
    float overhead=exp(-(1.0-max(rd.y,0.0))*3.2);
    sky+=vec3(0.06,0.30,0.30)*overhead*0.55;
    // Shafts of sunlight fanning down from the surface, drifting slowly.
    vec2 around=normalize(rd.xz+vec2(1e-5,0.0));
    float shafts=noise3(vec3(around*4.0,t*0.35))*0.6+noise3(vec3(around*9.0+5.0,t*0.5))*0.4;
    sky+=vec3(0.10,0.42,0.40)*smoothstep(0.45,0.80,shafts)*smoothstep(0.05,0.55,rd.y)*(1.0-smoothstep(0.80,0.98,rd.y))*0.16;
    // Two sheets of ripples at different depths; the light pools where the water focuses it.
    float pool=0.45+0.9*noise3(vec3(q*0.30,t*0.5));
    vec3 lines=vec3(0.28,0.90,0.86)*near*0.19+vec3(0.36,0.66,1.0)*far*0.10;
    lines+=vec3(0.75,1.0,0.95)*near*far*0.5;
    return sky+lines*pool*(0.6+0.8*overhead)*smoothstep(-0.03,0.15,rd.y);
}

// ---------------------------------------------------------------- Lightning

// Distance to the nearest edge between moving Voronoi cells: straight segments meeting at sharp angles,
// which read as a crackling electric web once warped.
float cellEdge(vec2 x, float time) {
    vec2 n=floor(x), f=fract(x), mg=vec2(0.0), mr=vec2(0.0);
    float md=8.0;
    for (int j=-1; j<=1; ++j) for (int i=-1; i<=1; ++i) {
        vec2 g=vec2(float(i),float(j));
        vec2 o=0.5+0.42*sin(time+6.2831*hash33(vec3(n+g,7.0)).xy);
        vec2 r=g+o-f;
        float d=dot(r,r);
        if (d<md) { md=d; mr=r; mg=g; }
    }
    md=8.0;
    for (int j=-2; j<=2; ++j) for (int i=-2; i<=2; ++i) {
        vec2 g=mg+vec2(float(i),float(j));
        vec2 o=0.5+0.42*sin(time+6.2831*hash33(vec3(n+g,7.0)).xy);
        vec2 r=g+o-f;
        if (dot(mr-r,mr-r)>0.00001) md=min(md,dot(0.5*(mr+r),normalize(r-mr)));
    }
    return md;
}

vec3 lightning(vec3 rd, float footprint, float time) {
    // The web covers the whole sphere: below the horizon it mirrors the sky above, and a twist that grows with
    // height keeps the two halves from reading as a reflection.
    float lift=abs(rd.y)+0.22, twist=rd.y*1.7;
    vec2 q=mat2(cos(twist),sin(twist),-sin(twist),cos(twist))*rd.xz/lift*0.95;
    float pixel=footprint/lift*0.95;
    float t=time*0.035;
    q+=(vec2(noise3(vec3(q*0.35,t)),noise3(vec3(q*0.35+5.2,t+3.7)))-0.5)*1.6;
    // Fine warp: the zig-zag along each segment.
    vec2 jag=(vec2(noise3(vec3(q*6.0,time*0.9)),noise3(vec3(q*6.0+9.1,time*0.9)))-0.5)*0.09;
    float big=cellEdge(q+jag,time*0.25);
    float small=cellEdge((q+jag*0.6)*2.7+vec2(3.1,1.7),time*0.4);
    float w=max(0.008,pixel*1.2), w2=max(0.006,pixel*2.6);
    // A few thick channels carry the current; the fine web only flickers faintly beside them.
    float core=exp(-big/w)+exp(-small/w2)*0.10;
    float halo=exp(-big*11.0);
    // Only some of the sky is charged at a time; it crackles, and now and then a strike lights the whole web.
    float charge=0.03+0.97*smoothstep(0.42,0.74,noise3(vec3(q*0.22,time*0.18)));
    float flicker=0.55+0.45*noise3(vec3(q*1.2,time*6.0));
    float epoch=floor(time*0.3);
    float strike=step(0.6,hash13(vec3(epoch,4.0,1.0)))*exp(-fract(time*0.3)*10.0);
    float energy=charge*flicker+strike*(0.35+charge);
    float y=abs(rd.y);
    // Open storm air, no cloud: deep navy overhead, violet toward the horizon, briefly lit by a strike.
    vec3 sky=mix(vec3(0.014,0.009,0.042),vec3(0.003,0.003,0.014),smoothstep(0.0,0.9,y));
    sky+=vec3(0.16,0.09,0.34)*strike*0.05;
    // Blue-white channels inside a smooth violet glow.
    vec3 glow=vec3(0.36,0.20,1.0)*halo*0.16+vec3(0.50,0.22,1.0)*exp(-big*24.0)*0.22+vec3(0.84,0.92,1.0)*core*0.9;
    return sky+glow*energy;
}

// ---------------------------------------------------------------- palette skies: shared shapes

// The one swirl every vortex is built from: turn p about the origin by angle a.
vec2 swirl(vec2 p, float a) {
    float c=cos(a), s=sin(a);
    return vec2(c*p.x-s*p.y, s*p.x+c*p.y);
}

// q: swirled coordinates to sample gas in (continuous, no seam); r: distance from the eye in vortex radii;
// arm: 0..1 across the spiral arms.
struct Vortex { vec2 q; float r; float arm; };

// A spiral in its own plane. Twist winds the arms in toward the eye; spin turns the whole thing.
Vortex vortexPlane(vec2 p, float twist, float arms, float spin) {
    float r=length(p);
    vec2 q=swirl(p,twist*log(r+0.08)+spin);
    float angle=atan(q.y,q.x+1e-6);
    float wave=0.5+0.5*cos(floor(arms+0.5)*angle+(noise3(vec3(q*2.6,4.0))-0.5)*3.0);
    return Vortex(q,r,wave);
}

// The same swirl hung on the sky round center: size is its angular radius, squash and roll tip it into a rift.
Vortex skyVortex(vec3 rd, vec3 center, float size, float squash, float roll, float twist, float arms, float spin) {
    float facing=dot(rd,center);
    if (facing<0.25) return Vortex(vec2(8.0),8.0,0.0);
    vec3 right=normalize(cross(center,vec3(0.0,1.0,0.0))), up=cross(right,center);
    vec2 p=swirl(vec2(dot(rd,right),dot(rd,up))/(facing*size),-roll);
    p.y/=max(squash,0.15);
    return vortexPlane(p,twist,arms,spin);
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

// Banks of lit gas sweeping up from either side of the feature at focus: bodies in the accent colour, bright rims in
// the glow colour. rgb: linear light; a: how much of the sky behind it hides.
vec4 paletteNebula(vec3 rd, vec3 focus, vec3 rimColor, float footprint, float time) {
    float lift=rd.y;
    if (lift<-0.08) return vec4(0.0);
    vec3 right=normalize(cross(focus,vec3(0.0,1.0,0.0)));
    float side=dot(rd,right);
    // A wide V opening upward, plus a low shelf along the horizon.
    float arc=lift-0.10-0.44*sqrt(side*side+0.03);
    float band=(exp(-square(arc*3.2))+0.35*exp(-square((lift-0.07)*9.0)))*smoothstep(-0.08,0.06,lift);
    if (band<0.02) return vec4(0.0);
    // Stretched along the V, so the gas reads as streaming toward the middle.
    vec3 p=vec3(side*1.8,arc*4.4,dot(rd,focus)*1.8)+vec3(time*0.003+focus.x*11.0,focus.y*7.0,0.0);
    float warp=fbm(p*0.9+vec3(4.0,1.0,7.0),3,footprint*3.8);
    int octaves=Screen.w<0.5 ? 3 : 5;
    float gas=fbm(p*1.35+vec3(warp*2.4,warp*1.6,0.0),octaves,footprint*5.9);
    float fine=fbm(p*4.1+vec3(warp*5.0,gas*4.0,2.0),Screen.w<0.5 ? 2 : 4,footprint*18.0);
    float body=smoothstep(0.45,0.74,gas+(fine-0.5)*0.30)*band;
    float rim=smoothstep(0.50,0.58,gas+(fine-0.5)*0.22)*(1.0-smoothstep(0.58,0.68,gas+(fine-0.5)*0.22))*band;
    float strands=0.35+1.3*smoothstep(0.35,0.72,fine);
    vec3 light=(palLight(PaletteAccent.rgb)*body*(0.14+0.72*warp*warp)+rimColor*rim*0.36)*strands;
    return vec4(light,clamp(body*1.25,0.0,0.85));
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
    // Deep navy and near-black, so the violet highlights stand out.
    vec3 sky=mix(vec3(0.010,0.009,0.028),vec3(0.003,0.003,0.011),smoothstep(0.0,0.8,y));
    sky+=vec3(0.055,0.045,0.110)*exp(-y*12.0)*0.5;
    // Wispy, irregular dust in muted lavender and blue, with dark gaps between.
    vec3 q=s*1.6+vec3(0.0,0.0,time*0.002);
    float warp=fbm(q*0.9+vec3(5.0,2.0,8.0),3,footprint*1.4);
    float dust=fbm(q*2.2+warp*1.4,4,footprint*3.5);
    float wisps=smoothstep(0.50,0.80,dust)*smoothstep(0.35,0.65,warp);
    sky+=mix(vec3(0.07,0.12,0.42),vec3(0.26,0.12,0.44),smoothstep(0.4,0.7,warp))*wisps*0.11;
    sky+=spiralGalaxy(s,footprint);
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

// Its colours in linear light. These are the shipped ember disc; holePalette repaints them.
vec3 gHoleCool=vec3(0.72,0.11,0.02), gHoleWarm=vec3(1.0,0.40,0.09), gHoleHot=vec3(1.0,0.80,0.56);
vec3 gHoleDustA=vec3(0.10,0.06,0.30), gHoleDustB=vec3(0.36,0.13,0.06), gHoleGlow=vec3(1.0,0.45,0.16);
vec3 gHoleJet=vec3(0.36,0.52,1.0), gHoleRing=vec3(1.0,0.82,0.60), gHoleEdge=vec3(1.0,0.50,0.20);
vec3 gHoleSkyLow=vec3(0.012,0.008,0.024), gHoleSkyHigh=vec3(0.002,0.002,0.008);

void holePalette() {
    if (!paletteOn()) return;
    vec3 core=palLight(PaletteCore.rgb), glow=palLight(PaletteGlow.rgb), accent=palLight(PaletteAccent.rgb);
    float gain=PaletteCore.w;
    gHoleCool=mix(glow,accent,0.55)*0.8*gain; gHoleWarm=glow*gain; gHoleHot=core*gain;
    gHoleDustA=accent*0.8; gHoleDustB=glow*0.30; gHoleGlow=glow; gHoleJet=mix(core,accent,0.5);
    gHoleRing=core*1.1; gHoleEdge=glow*0.7;
    gHoleSkyLow=vec3(0.0); gHoleSkyHigh=vec3(0.0); // the atmosphere already paints this sky
}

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
    float window=smoothstep(top+0.10,top-0.02,elevation)*(1.0-smoothstep(top*0.9+0.04,top*0.9+0.22,abs(u)));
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
    float fromCloud=smoothstep(top+0.012,top-0.008,elevation);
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
    // Keep light haze at the true horizon and put the full fog blend deep below it.
    float lowerFog=1.0-smoothstep(-0.7,-0.42,rd.y);
    float horizonHaze=exp(-square((rd.y+0.06)*6.0))*mix(0.03,0.14,day);
    // World Colours fog: a broad band so distant land and sky fade into the same colour.
    horizonHaze+=Ambient.z*exp(-square(max(rd.y,0.0)*3.2));
    color=mix(color,FogColor.rgb,clamp(lowerFog+horizonHaze,0.0,1.0));
    // Distance mist merges with terrain at the horizon while preserving depth in the storm ceiling.
    if (gStorm>0.001) {
        float overhead=smoothstep(-0.05,0.75,rd.y);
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
        // Azure: deep saturated blue overhead, a pale cyan horizon, wind-swept white cirrus.
        c.zenith=vec3(0.020,0.150,0.430); c.upper=vec3(0.010,0.300,0.700); c.lower=vec3(0.120,0.560,0.940); c.horizon=vec3(0.76,0.94,1.0);
        c.upperAt=0.55; c.lowerAt=0.16; c.warmHorizon=c.horizon; c.warmLower=c.lower; c.below=vec3(0.10,0.51,0.86);
        c.sun=heading(0.0,62.0); c.sunTint=vec3(1.0,0.97,0.90); c.sunSize=1.2;
        c.kind=1; c.top=0.22; c.cover=0.55; c.soft=0.10; c.scale=1.65; c.streak=1.35; c.angle=0.6; c.drift=0.006;
        c.shade=vec3(0.66,0.80,0.97); c.lit=vec3(0.97,0.985,1.0); c.rim=vec3(1.0); c.rimStrength=0.3; c.light=c.sun;
    } else if (style==13) {
        // Afterglow: violet overhead through pink to orange at the horizon, the sun just setting in the west,
        // the Milky Way and first stars above, scattered clouds rimmed orange.
        c.zenith=vec3(0.110,0.120,0.340); c.upper=vec3(0.300,0.250,0.540); c.lower=vec3(0.700,0.400,0.600); c.horizon=vec3(0.900,0.520,0.560);
        c.upperAt=0.42; c.lowerAt=0.17; c.warmHorizon=vec3(1.0,0.780,0.420); c.warmLower=vec3(0.985,0.560,0.440); c.warmReach=1.6;
        c.below=vec3(0.66,0.40,0.58); c.glow=vec3(1.0,0.86,0.45); c.glowSize=1.0;
        c.sun=heading(90.0,3.6); c.sunTint=vec3(1.0,0.90,0.62); c.sunSize=2.6;
        c.stars=0.7; c.milky=2.4; c.starLow=0.30; c.frameYaw=104.0; c.milkyTint=vec3(0.78,0.62,1.0);
        c.kind=1; c.cover=0.50; c.soft=0.11; c.scale=1.5; c.streak=2.2; c.angle=1.2; c.drift=0.003; c.top=0.42;
        c.shade=vec3(0.36,0.24,0.42); c.lit=vec3(0.89,0.50,0.68); c.rim=vec3(1.0,0.72,0.49); c.rimStrength=1.0; c.light=c.sun;
        c.puff=0.52;
    } else if (style==14) {
        // Overcast: a soft grey-blue deck with paler breaks over a pale horizon.
        c.zenith=vec3(0.14,0.18,0.24); c.upper=vec3(0.19,0.23,0.30); c.lower=vec3(0.25,0.30,0.38); c.horizon=vec3(0.34,0.39,0.47);
        c.upperAt=0.50; c.lowerAt=0.10; c.warmHorizon=c.horizon; c.warmLower=c.lower; c.below=vec3(0.23,0.28,0.36);
        c.sun=heading(20.0,50.0);
        c.kind=2; c.cover=0.95; c.soft=0.20; c.scale=1.6; c.streak=1.7; c.angle=0.2; c.drift=0.004;
        c.shade=vec3(0.105,0.135,0.19); c.lit=vec3(0.39,0.44,0.52); c.rim=vec3(0.52,0.57,0.63); c.rimStrength=0.35; c.light=c.sun;
    } else if (style==15) {
        // Daybreak: deep teal overhead turning green, gold at the horizon round a rising sun in the east,
        // peach clouds, a crescent moon up to the right and the last of the Milky Way.
        c.zenith=vec3(0.010,0.170,0.290); c.upper=vec3(0.080,0.400,0.500); c.lower=vec3(0.300,0.700,0.620); c.horizon=vec3(0.47,0.86,0.58);
        c.upperAt=0.45; c.lowerAt=0.16; c.warmHorizon=vec3(1.0,0.900,0.560); c.warmLower=vec3(0.37,0.83,0.55); c.warmReach=1.4;
        c.below=vec3(0.50,0.72,0.66); c.glow=vec3(1.0,0.92,0.55); c.glowSize=1.0;
        c.sun=heading(270.0,3.4); c.sunTint=vec3(1.0,0.95,0.75); c.sunSize=2.4;
        c.stars=0.6; c.milky=1.8; c.starLow=0.35; c.frameYaw=262.0; c.milkyTint=vec3(0.60,0.80,1.0);
        c.kind=0; c.cover=0.58; c.scale=1.8; c.streak=3.0; c.drift=0.003;
        c.shade=vec3(0.08,0.47,0.51); c.lit=vec3(0.64,0.92,0.58); c.rim=vec3(1.0,0.95,0.80); c.rimStrength=0.7; c.light=c.sun;
    } else if (style==16) {
        // Twilight: indigo overhead fading to violet and pink at the horizon, the sun just gone in the west,
        // a crescent moon up to the right, pink-lit wisps and a few stars.
        c.zenith=vec3(0.000,0.035,0.190); c.upper=vec3(0.030,0.100,0.420); c.lower=vec3(0.260,0.250,0.680); c.horizon=vec3(0.700,0.450,0.720);
        c.upperAt=0.50; c.lowerAt=0.14; c.warmHorizon=vec3(0.860,0.520,0.700); c.warmLower=vec3(0.400,0.300,0.700); c.warmReach=1.2;
        c.below=vec3(0.42,0.30,0.62);
        c.sun=heading(90.0,-7.0);
        c.stars=0.5; c.starLow=0.45; c.frameYaw=60.0;
        c.kind=0; c.cover=0.48; c.soft=0.14; c.scale=3.6; c.streak=1.8; c.angle=1.4; c.drift=0.004; c.top=0.75;
        c.shade=vec3(0.200,0.180,0.480); c.lit=vec3(0.420,0.300,0.640); c.rim=vec3(0.98,0.560,0.640); c.rimStrength=0.9; c.light=c.sun;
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
    float warp=fbm(vec3(q*0.32,5.3),3,grain*0.32);
    float n=fbm(vec3(q+(warp-0.5)*(c.kind==2 ? 1.2 : 2.4),2.2),c.kind==2 ? 5 : 6,grain);
    if (c.kind==1) {
        float puffs=fbm(rd*26.0+vec3(q.x*0.15,4.0,q.y*0.15),4,footprint*26.0);
        n+=(puffs-0.5)*c.puff;
    }
    if (c.kind==2) {
        // The deck: cloud almost everywhere, its thickness only changes the tone.
        float rolls=fbm(vec3(q*3.1,8.0+3.0*n),5,grain*3.1);
        n+=0.30*(0.5-abs(rolls-0.5)*3.0);
        thick=clamp(0.48+(n-0.50)*1.10+(rolls-0.5)*0.28,0.06,0.96);
        return 0.94 + 0.06*thick;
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
        // Advect thin ice along a curved wind field on the sky dome. Three-dimensional sampling
        // keeps the filaments continuous overhead and gives each heading its own wind direction.
        vec3 p=rd*(4.0*c.scale)+vec3(time*c.drift,0.0,0.0);
        p.xz=mat2(cos(c.angle),sin(c.angle),-sin(c.angle),cos(c.angle))*p.xz;
        float grain=footprint*4.0*c.scale;
        float banks=fbm(p*0.21+vec3(3.7,1.2,6.1),4,grain*0.21);
        float curl=fbm(p*0.58+vec3(7.0,2.1,0.4),4,grain*0.58);
        vec3 wind=p*vec3(0.58,1.45,1.9)+vec3(0.0,curl*2.8,curl*3.4);
        float feathers=fbm(wind,5,grain*1.9);
        float fibres=fbm(wind*2.7+vec3(3.1,5.4,1.7),3,grain*5.1);
        float density=smoothstep(0.38,0.68,banks)*smoothstep(0.33,0.73,feathers*0.78+fibres*0.22);
        vec3 ice=mix(c.shade,c.lit,0.4+0.5*feathers);
        ice=mix(ice,c.rim,0.25*max(dot(rd,c.light),0.0));
        return vec4(ice,density*window*0.64);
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

// Curved sheets of ice. Compressing the vertical coordinate into narrow bands keeps
// Daybreak's ribbons level. Azure's larger displacement curls its plumes up the dome.
vec4 windSheets(Scene c, int style, vec3 rd, float footprint, float time) {
    if (rd.y<=0.0) return vec4(0.0);
    float altitude=smoothstep(0.0,0.045,rd.y);
    if (altitude<=0.0) return vec4(0.0);
    vec3 p=rd*3.2+vec3(time*c.drift,0.0,1.8);
    float bend=fbm(p,4,footprint*3.2);
    float sweep=style==15 ? 0.22 : 0.95;
    vec3 sheet=vec3(p.x,rd.y*3.6+bend*sweep,p.z);
    sheet.y*=style==15 ? 8.0 : 5.0;
    float grain=footprint*(style==15 ? 32.0 : 24.0);
    float folds=fbm(sheet,5,grain);
    sheet.y+=folds*0.38;
    float fibres=fbm(sheet*vec3(2.2,4.0,2.2),4,grain*4.0);
    float banks=fbm(p*1.35+vec3(3.1,1.4,8.0),4,footprint*4.32);
    float depth=smoothstep(0.40,0.69,folds*0.48+fibres*0.24+banks*0.28);
    depth*=smoothstep(0.30,0.57,banks);
    vec3 tint=mix(c.shade,c.lit,smoothstep(0.35,0.70,fibres));
    tint=mix(tint,c.rim,depth*0.35);
    return vec4(tint,depth*altitude*(style==15 ? 0.57 : 0.88));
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

// ---------------------------------------------------------------- palette skies: Inferno, Ringed World, Cosmic Vortex

const vec3 INFERNO_EYE = normalize(vec3(0.08,0.50,-1.0));
const vec3 PLANET_CENTER = normalize(vec3(0.34,0.27,-1.0));
const vec3 VORTEX_CENTER = normalize(vec3(0.04,0.50,-1.0));

// Solid haze in the palette's horizon colour (the colour world fog takes) fading into its deep zenith.
vec3 paletteBackdrop(vec3 rd) {
    vec3 haze=unpaint(PaletteHorizon.rgb), deep=unpaint(PaletteDeep.rgb);
    if (rd.y<0.0) return haze*mix(1.0,0.45,smoothstep(0.0,0.6,-rd.y));
    return mix(haze,deep,smoothstep(0.0,0.50,rd.y));
}

// The real stars and shooting stars, where nothing (veil) stands in front of them.
vec3 paletteStars(vec3 rd, float time, float veil) {
    vec3 light=vec3(0.0);
    gStarScale=1.15;
    float mask=smoothstep(0.03,0.30,rd.y)*veil;
    vec3 s=starFrame(rd);
    if (gStorm<0.97 && mask>0.001) light+=starsAA(rd,s,time,0.0)*mask;
    if (gStorm<0.5 && veil>0.5) light+=meteors(rd,time,max(length(gRdDx),length(gRdDy)));
    return light*(1.0-gStorm);
}

// x: storm cloud density, y: the density a step toward the light.
vec2 stormGas(vec2 p, vec2 toLight, int octaves, float grain, float time) {
    float warp=fbm(vec3(p*0.55,1.7),3,grain*0.55);
    vec3 at=vec3(p+warp*1.35,time*0.010);
    // Billows: a sharper second field moves the cloud boundary itself, so edges are lumpy rather than liquid.
    float billow=1.0-abs(fbm(at*3.3+vec3(9.0),4,grain*3.3)*2.0-1.0);
    float crumb=fbm(at*9.0,3,grain*9.0);
    float detail=(billow-0.72)*0.17+(crumb-0.5)*0.12;
    return vec2(fbm(at,octaves,grain)+detail,fbm(at+vec3(toLight,0.0),octaves,grain)+detail*0.35);
}

// A firestorm: heavy near-black cloud whose edges burn, hot sky through the gaps, magma cracks and drifting embers.
// With the eye on, the deck round it winds into a vortex.
vec3 infernoSky(vec3 rd, float footprint, float aa, float time, vec3 moon, float moonVisible) {
    vec3 core=palLight(PaletteCore.rgb), glow=palLight(PaletteGlow.rgb), accent=palLight(PaletteAccent.rgb);
    float eyeSize=PaletteCore.w, contrast=PaletteDeep.w;
    vec3 color=paletteBackdrop(rd);
    // The deck is a ceiling over the world, so it foreshortens toward the horizon.
    float lift=max(rd.y,0.0)+0.22;
    vec2 plane=rd.xz/lift;
    float grain=footprint/lift;
    int octaves=Screen.w<0.5 ? 4 : 6;
    vec2 flatGas=plane*2.1+vec2(time*0.012,0.0);
    Vortex eye=Vortex(vec2(8.0),8.0,0.0);
    float near=0.0;
    if (paletteFlag(4)) {
        eye=skyVortex(rd,INFERNO_EYE,eyeSize,0.80,0.0,PaletteGlow.w,PaletteAccent.w,-time*0.05);
        near=exp(-eye.r*eye.r*0.50);
    }
    // Near the eye the clouds are read from the swirled field instead, so they wind into it.
    float wind=smoothstep(0.10,0.60,near);
    vec2 gas=vec2(0.0);
    if (wind<0.999) gas+=stormGas(flatGas,normalize(plane+vec2(1e-4))*0.12,octaves,grain*2.1,time)*(1.0-wind);
    if (wind>0.001) gas+=stormGas(eye.q*2.4,-eye.q/max(length(eye.q),1e-3)*0.16,octaves,footprint/eyeSize*2.4,time)*wind;
    float density=gas.x+near*(eye.arm-0.5)*0.09;
    float horizon=smoothstep(-0.02,0.12,rd.y);
    float cover=smoothstep(0.425,0.485,density)*horizon;
    float rim=clamp((gas.x-gas.y)*9.0*contrast,0.0,1.0);
    // Hot sky in the gaps, hottest toward the horizon.
    color+=accent*(1.0-smoothstep(0.30,0.45,density))*(0.30-0.22*smoothstep(0.15,0.60,rd.y))*horizon
        +glow*exp(-max(rd.y,0.0)*7.0)*0.10;
    // Cloud bodies: brown-red where thin, close to black in the thick of the storm.
    vec3 body=mix(unpaint(PaletteHorizon.rgb)*0.30,unpaint(PaletteDeep.rgb)*0.30,smoothstep(0.44,0.58,density));
    color=mix(color,body,cover*0.96);
    float edge=cover*(1.0-smoothstep(0.47,0.59,density));
    float line=smoothstep(0.420,0.452,density)*(1.0-smoothstep(0.452,0.505,density))*horizon;
    color+=((glow*rim*1.35+core*rim*rim*rim*0.75)*edge+glow*line*(0.20+0.80*rim))*(0.80+0.45*near);
    float ridge=1.0-abs(fbm(vec3(mix(flatGas,eye.q*2.4,step(0.5,wind))*1.7,time*0.03),octaves-2,grain*3.6)*2.0-1.0);
    float cracks=pow(ridge,30.0)*smoothstep(0.55,0.70,density)*horizon;
    color+=mix(glow,core,0.30)*cracks*1.1;
    if (paletteFlag(4)) {
        float filaments=0.35+0.65*smoothstep(0.40,0.62,gas.x);
        float arm=eye.arm*eye.arm*filaments;
        color+=core*exp(-eye.r*eye.r*13.0)*2.3
            +mix(glow,core,0.28)*arm*exp(-eye.r*eye.r*1.15)*1.15*(1.0-cover*0.35)
            +glow*exp(-eye.r*1.9)*0.22;
    }
    if (moonVisible>0.5) color+=moonLight(rd,moon,aa,footprint,1.0)*(1.0-cover);
    color+=paletteStars(rd,time,(1.0-cover)*smoothstep(0.30,0.65,rd.y)*0.6*(1.0-near));
    // Embers: little cubes of light rising round you.
    if (Screen.w>=0.5) {
        vec3 grid=rd*80.0+vec3(sin(time*0.4)*0.6,-time*1.5,0.0);
        vec3 cell=floor(grid);
        float h=hash13(cell);
        if (h>0.996) {
            vec3 f=fract(grid)-0.5;
            float spark=1.0-smoothstep(0.14,0.30,max(abs(f.x),max(abs(f.y),abs(f.z))));
            color+=mix(glow,core,0.5)*spark*(0.55+0.45*sin(time*3.0+h*4000.0))*1.8*smoothstep(-0.10,0.15,rd.y)*(1.0-gStorm);
        }
    }
    return color;
}

// Light curtains for the frost preset: cheap standing rays along three wandering hems.
vec3 paletteCurtains(vec3 rd, float time) {
    if (rd.y<0.05) return vec3(0.0);
    vec2 dir=normalize(rd.xz+vec2(1e-5,0.0));
    vec3 light=vec3(0.0);
    for (int i=0; i<3; ++i) {
        float k=float(i);
        float hem=0.24+0.17*k+0.07*sin(dir.x*5.0+dir.y*3.0*(k+1.0)+time*0.05+k*2.1)
            +(noise3(vec3(dir*3.0,k+time*0.02))-0.5)*0.14;
        float d=rd.y-hem;
        float profile=smoothstep(-0.025,0.012,d)*exp(-max(d,0.0)/(0.08+0.05*k));
        if (profile<0.01) continue;
        float rays=noise3(vec3(dir*38.0,time*0.12+k*7.0));
        float patches=smoothstep(0.30,0.70,noise3(vec3(dir*2.2+k*5.0,time*0.015)));
        light+=mix(palLight(PaletteAccent.rgb),palLight(PaletteGlow.rgb),k*0.45)*profile*(0.12+0.88*rays*rays)*patches;
    }
    return light*0.75*smoothstep(0.05,0.18,rd.y);
}

// A vast ringed world low in the north: banded, two storm eyes swirled into it, a burning rim and thin rings of light,
// set in banks of the same gas.
vec3 ringedWorldSky(vec3 rd, float footprint, float time) {
    vec3 core=palLight(PaletteCore.rgb), glow=palLight(PaletteGlow.rgb), accent=palLight(PaletteAccent.rgb);
    float radius=PaletteCore.w, squash=PaletteGlow.w, roll=PaletteAccent.w;
    vec3 color=paletteBackdrop(rd);
    vec4 banks=paletteNebula(rd,PLANET_CENTER,glow,footprint,time);
    color=color*(1.0-banks.a*0.35)+banks.rgb;
    float facing=dot(rd,PLANET_CENTER);
    vec3 right=normalize(cross(PLANET_CENTER,vec3(0.0,1.0,0.0))), up=cross(right,PLANET_CENTER);
    vec2 uv=facing>0.3 ? vec2(dot(rd,right),dot(rd,up))/(facing*radius) : vec2(20.0);
    float pixel=max(footprint/radius,1e-3);
    float r=length(uv);
    float disc=1.0-smoothstep(1.0-pixel,1.0+pixel,r);
    color+=paletteStars(rd,time,(1.0-banks.a)*(1.0-disc));
    float outside=max(r-1.0,0.0);
    color+=glow*(exp(-outside/0.07)*0.40+exp(-outside/0.55)*0.07)*(1.0-disc);
    if (disc>0.0) {
        float z=sqrt(max(1.0-r*r,0.0));
        // Latitude bands follow the ring's tilt and curve with the sphere.
        vec2 tipped=swirl(uv,-roll);
        vec2 st=vec2(tipped.x/(z+0.65),(tipped.y+squash*0.5*(tipped.x*tipped.x-0.5))/(z*0.30+0.80));
        // Two storm eyes drag the bands round themselves (the same swirl the vortex skies use).
        float eyes=0.0;
        for (int i=0; i<2; ++i) {
            vec2 at=i==0 ? vec2(-0.26,0.26) : vec2(0.40,-0.08);
            vec2 d=(st-at)/(i==0 ? 0.34 : 0.24);
            float pull=exp(-dot(d,d)*0.85);
            st=at+swirl(st-at,pull*4.6);
            eyes+=exp(-dot(d,d)*7.0);
        }
        int octaves=Screen.w<0.5 ? 3 : 5;
        float bands=fbm(vec3(st.x*1.25,st.y*5.4,time*0.004),octaves,pixel*5.4);
        float fine=fbm(vec3(st.x*5.0,st.y*13.0,3.0),3,pixel*13.0);
        float tone=bands*0.78+fine*0.22;
        vec3 surface=mix(accent*0.34,glow*0.62,smoothstep(0.36,0.60,tone));
        surface=mix(surface,core*0.78,clamp(smoothstep(0.60,0.74,tone)*0.85+eyes*0.55,0.0,1.0));
        vec3 normal=vec3(uv,z);
        const vec3 LIGHT=vec3(-0.6108,0.4887,0.6229);
        float lit=dot(normal,LIGHT);
        surface*=0.16+0.84*smoothstep(-0.20,0.60,lit);
        // A thick burning atmosphere at the limb, brightest toward the light.
        float limb=smoothstep(-0.35,0.45,dot(vec3(uv/max(r,1e-4),0.0),LIGHT));
        surface+=glow*pow(1.0-z,2.6)*0.75*(0.4+0.6*limb)+core*pow(1.0-z,7.0)*1.1*limb;
        color=mix(color,surface,disc);
    }
    if (facing>0.3) {
        float rr;
        float ring=skyRing(swirl(uv,-roll),squash,pixel,rr);
        if (ring>0.0) {
            vec3 ringColor=mix(core*0.9,mix(glow,accent,0.45),smoothstep(1.45,2.2,rr));
            color=color*(1.0-ring*0.28)+ringColor*ring*0.58;
        }
    }
    // The lower sky swallows the foot of the planet and its rings.
    color=mix(color,paletteBackdrop(rd),exp(-max(rd.y,0.0)*13.0)*0.75*smoothstep(0.4,0.9,facing));
    if (PaletteDeep.w>0.001) color+=paletteCurtains(rd,time)*PaletteDeep.w*(1.0-disc*0.85);
    return color;
}

// A rift of light at the heart of a deep nebula. The palette's shape numbers turn the one shader into a round spiral,
// loose arcs round a flare, or a torn rift.
vec3 vortexSky(vec3 rd, float footprint, float time) {
    vec3 core=palLight(PaletteCore.rgb), glow=palLight(PaletteGlow.rgb), accent=palLight(PaletteAccent.rgb);
    float squash=PaletteCore.w;
    bool rift=squash<0.45;
    vec3 color=paletteBackdrop(rd);
    vec4 banks=paletteNebula(rd,VORTEX_CENTER,glow,footprint,time);
    color=color*(1.0-banks.a*0.35)+banks.rgb;
    float SIZE=rift ? 0.52 : 0.40;
    Vortex v=skyVortex(rd,VORTEX_CENTER,SIZE,squash,PaletteDeep.w,PaletteGlow.w,PaletteAccent.w,-time*0.045);
    float tear=0.0;
    if (v.r<5.0) {
        float mask=exp(-v.r*v.r*0.80);
        int octaves=Screen.w<0.5 ? 3 : 5;
        float gas=fbm(vec3(v.q*3.2,time*0.012),octaves,footprint/SIZE*3.2);
        float filaments=smoothstep(0.40,0.70,gas);
        float arm=v.arm*v.arm*(0.25+0.75*filaments);
        float eye=exp(-v.r*v.r*22.0)*(paletteFlag(8) ? 1.2 : 2.6)+arm*exp(-v.r*v.r*4.5)*1.3;
        if (rift) {
            float ragged=v.r+(gas-0.5)*0.75;
            tear=1.0-smoothstep(0.10,0.34,ragged);
            eye=exp(-square((ragged-0.40)/0.13))*(0.55+1.9*filaments);
        }
        color+=accent*mask*(0.04+0.50*filaments*filaments)+glow*arm*mask*1.10;
        color*=1.0-tear*0.88;
        color+=(rift ? mix(glow,core,0.30) : core)*eye*mask;
    }
    float facing=dot(rd,VORTEX_CENTER);
    if (facing>0.3) {
        vec3 right=normalize(cross(VORTEX_CENTER,vec3(0.0,1.0,0.0))), up=cross(right,VORTEX_CENTER);
        vec2 uv=vec2(dot(rd,right),dot(rd,up))/(facing*SIZE);
        float d=length(uv);
        // Shafts of light fanning out of the middle.
        float shafts=smoothstep(0.55,0.85,noise3(vec3(uv/max(d,1e-3)*5.0,time*0.03)));
        color+=glow*shafts*exp(-d*2.0)*smoothstep(0.08,0.35,d)*0.16;
        if (paletteFlag(8)) {
            vec2 a=abs(uv);
            float flare=exp(-a.y*70.0)*exp(-a.x*1.7)+exp(-a.x*70.0)*exp(-a.y*2.6);
            color+=core*(flare*0.60+exp(-d*d*170.0)*1.7+exp(-d*7.0)*0.20);
        }
    }
    color+=paletteStars(rd,time,(1.0-banks.a)*(1.0-tear));
    return color;
}

vec3 paletteSky(int style, vec3 rd, float footprint, float aa, float time, vec3 moon, float moonVisible) {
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
        if (rd.y < -0.7) { fragColor=vec4(FogColor.rgb,1.0); return; }
    } else {
        rd=normalize(nearWorld.xyz/nearWorld.w);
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
    if (themeStyle>=18) {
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
    // Lightning's veins and violet air wrap all the way round instead.
    float skyMask=themeStyle==9 ? 1.0 : smoothstep(-0.55,-0.32,rd.y);
    if (night>0.0001) {
        vec3 s=starFrame(rd);
        int style=skyStyle();
        float band=0.0, starVeil=1.0;
        vec3 deep=vec3(0.0);
        if (style==11) {
            holePalette();
            s=starFrame(holeLens(rd));
            vec4 hole=singularity(rd,s,footprint,time);
            deep+=hole.rgb;
            starVeil=hole.a;
            if (paletteOn() && PaletteGlow.w>0.0) {
                // Gas banks behind the hole, hidden where its shadow and disc are.
                vec4 banks=paletteNebula(rd,HOLE_CENTER,palLight(mix(PaletteAccent.rgb,PaletteCore.rgb,0.25)),footprint,time);
                deep+=banks.rgb*PaletteGlow.w*hole.a;
                starVeil*=1.0-banks.a*0.7;
            }
        }
        else if (style==7 && paletteOn()) {
            vec4 banks=paletteNebula(rd,sun,palLight(PaletteGlow.rgb),footprint,time);
            deep+=banks.rgb;
            starVeil=1.0-banks.a;
        }
        else if (style==3) { vec4 planet=ringedPlanet(rd,s,footprint,time); deep+=planet.rgb; starVeil=planet.a; }
        else if (style==4) { deep+=styleTint(nebula(rd,s,footprint,time)); starVeil=0.6; }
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
        // Total eclipse: a dark disk ringed by a thin, defined silver-white inner corona, with fine uneven
        // streamers reaching out. Dramatic, without flooding the sky with white. Anchored in world space.
        float d=length(rd-sun);
        bool repaint=paletteOn();
        float radius=repaint ? PaletteCore.w : 0.10;
        float disk=1.0-smoothstep(radius-aa*1.5,radius+aa*1.5,d);
        vec3 tangent=normalize(cross(sun,vec3(0.0,1.0,0.0)));
        vec3 bitangent=normalize(cross(tangent,sun));
        // Seamless all the way round (no atan wrap): long fine rays and a few broader plumes, changing slowly.
        vec2 around=normalize(vec2(dot(rd,tangent),dot(rd,bitangent))+vec2(1e-6,0.0));
        float beyond=max(d-radius,0.0);
        float fine=noise3(vec3(around*11.0,time*0.02));
        float broad=noise3(vec3(around*3.2+7.0,time*0.008));
        float reach=0.010+0.050*pow(broad,2.2)+0.025*pow(fine,3.0);
        if (repaint) reach*=PaletteGlow.w;
        float streamers=exp(-beyond/reach)*(0.30+0.70*fine*fine);
        float inner=exp(-beyond/0.0045);
        float rim=exp(-square((d-radius)/max(0.0016,aa*1.2)));
        if (!repaint) {
            color=mix(color,vec3(0.0012,0.0014,0.0024),disk);
            color+=vec3(0.90,0.94,1.0)*((streamers*0.5+inner*0.9)*(1.0-disk)+rim*2.2);
        } else {
            vec3 core=palLight(PaletteCore.rgb), glow=palLight(PaletteGlow.rgb);
            // The sky round it burns in the corona's colour, and prominences leap off the limb unevenly.
            color+=glow*exp(-beyond/(radius*0.9))*0.30*(1.0-disk);
            float flare=noise3(vec3(around*7.0,time*0.05))*noise3(vec3(around*19.0+3.0,time*0.09));
            float tongues=smoothstep(0.28,0.58,flare)*exp(-beyond/(radius*0.20));
            // A dim mottled world rather than a black hole in the sky.
            vec2 face=vec2(dot(rd,tangent),dot(rd,bitangent))/radius;
            vec3 body=palLight(PaletteAccent.rgb)*(0.04+0.22*smoothstep(0.35,0.75,fbm(vec3(face*3.0,2.0),4,footprint*3.0/radius)))
                *smoothstep(0.15,1.0,length(face));
            color=mix(color,body+palLight(PaletteDeep.rgb)*0.5,disk);
            color+=(glow*(streamers*0.9+tongues*1.8)+core*inner*0.9)*(1.0-disk)+core*rim*2.2;
        }
        if (paletteFlag(2) && dot(rd,sun)>0.3) {
            vec2 uv=swirl(vec2(dot(rd,tangent),dot(rd,bitangent))/radius,-PaletteDeep.w);
            float rr;
            float ring=skyRing(uv,PaletteAccent.w,aa/radius,rr);
            vec3 ringColor=repaint ? mix(palLight(PaletteCore.rgb),palLight(PaletteGlow.rgb),smoothstep(1.4,2.2,rr))
                : vec3(0.40,0.45,0.56);
            color=color*(1.0-ring*0.35)+ringColor*ring*0.70;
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
