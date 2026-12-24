// FClient Shaders: the one parameter block, identical on OpenGL and Vulkan. Written by NativeShaderFrame.java in this order.
// Only mat4 and vec4 members, so std140 leaves no padding for the two compilers to disagree about.
layout(std140) uniform NativeShaderData {
    mat4 InverseViewProjection; // clip space to camera-relative blocks
    vec4 Frame;      // width, height, seconds (wraps every 64), 1 when clip depth is 0..1
    vec4 SunDir;     // towards the sun or moon, strength of that light
    vec4 KeyColor;   // direct light tint, equal luma to white; w deepest contact shade
    vec4 FillColor;  // skylight tint found in shade, equal luma to white; w how far dark and bright part in colour
    vec4 ShadowTint; // share of each channel a shadow removes; w foliage translucency
    vec4 Horizon;    // linear horizon colour, view distance in blocks
    vec4 Zenith;     // linear colour overhead, sky exposure at the camera
    vec4 Haze;       // amount, first block, last block, warmth towards the sun
    vec4 Occlusion;  // strength, radius in blocks, pixels per block one block away, taps
    vec4 HandLight;  // linear gain, reach in blocks
    vec4 Tone;       // exposure, knee, white, 1 when the highlight curve is on
    vec4 Glow;       // bloom, threshold, sun rays, wide bloom
    vec4 SunScreen;  // sun position on screen, 0 behind the camera to 1 in front of it, aspect
    vec4 Water;      // tint, reflection, glint, ripple
    vec4 WaterStill; // atlas rectangle u0 v0 u1 v1
    vec4 WaterFlow;
    vec4 CameraWrap; // camera position modulo 256, number of cool lights
    vec4 CoolLights[4]; // camera-relative position, reach
    vec4 CoolColors[4]; // tint of equal luma, weight
    mat4 ViewProjection; // camera-relative blocks to clip space
    vec4 Lagoon;     // light lost per block of water, shore foam, scene reflections, 1 when the scene behind is known
    vec4 Grade;      // indigo night, filmic curve, saturation, glow of the sky around a low sun
    vec4 Dive;       // 1 while the eye is under water, blocks until the tint is full, unused, unused
    vec4 Sway;       // reach of leaves in blocks, reach of plants, unused, unused
    vec4 SwayKinds;  // ends of the rectangles below: leaves, single plants, lower halves, upper halves
    vec4 SwayRects[32]; // atlas rectangles u0 v0 u1 v1
};
