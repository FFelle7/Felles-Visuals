// Leaves and grass carry a biome tint, so green vertices identify them without a texture read or extra vertex data.
float nsFoliage(vec3 tint) {
    return clamp((tint.g - max(tint.r, tint.b)) * 6.0, 0.0, 1.0) * ShadowTint.w; // above 1 in stronger looks
}

// Sunlight reaching the eye through a leaf. The shadow pass takes it away again together with the rest of the sunlight.
vec3 nsTranslucency(vec3 sunlight, vec3 position, float foliage) {
    float towards = max(dot(position, SunDir.xyz) / max(length(position), 0.001), 0.0);
    return sunlight * KeyColor.rgb * (towards * towards * foliage * 0.30 * SunDir.w);
}
