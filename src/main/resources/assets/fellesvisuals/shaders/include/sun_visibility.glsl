// Six texels wide and fading to nothing at its rim. No texel carries more than about a tenth of the result, so shadow
// edges have no visible steps and do not pop as the sun slides them across the grid.
float shadowWeight(float distance) {
    float inside = max(0.0, 1.0 - distance * distance / 9.0);
    return inside * inside;
}

float sunlightOcclusion(vec3 position, float distanceToEye, vec3 sunlight) {
    float radius = max(ShadowSettings.y, 0.001);
    vec2 dimensions = vec2(textureSize(ShadowMap, 0));
    // Blocks along the sun's axes; depth covers four radii, x and y one each way.
    vec3 blocks = position * vec3(radius, radius, 4.0 * radius);
    vec3 dx = dFdx(blocks);
    vec3 dy = dFdy(blocks);
    float fade = 1.0 - smoothstep(0.8, 1.0, distanceToEye / radius);
    if (ShadowSettings.x <= 0.0
            || max(sunlight.r, max(sunlight.g, sunlight.b)) <= 0.0005
            || fade <= 0.0
            || any(greaterThan(abs(position.xy), vec2(0.99)))
            || position.z <= 0.0 || position.z >= 1.0)
        return 0.0;

    vec3 normal = cross(dx, dy);
    float area = length(normal);
    // Undo the orthographic scale. Each column is a world axis in light space.
    // Axis-aligned faces retain their exact plane even at grazing incidence.
    vec3 units = vec3(radius, radius, 4.0 * radius);
    mat3 axes = mat3(ShadowProjection);
    axes[0] *= units;
    axes[1] *= units;
    axes[2] *= units;
    float confidence = 0.0;
    if (area > 1e-12 && area < 1e6) {
        normal /= area;
        vec3 alignment = abs(normal * axes);
        float best = max(alignment.x, max(alignment.y, alignment.z));
        if (best > 0.9995) {
            normal = alignment.x == best ? axes[0] : (alignment.y == best ? axes[1] : axes[2]);
            confidence = 1.0;
        } else {
            // Crossed foliage and sloped models have no cube face. Bound unstable gradients.
            float extent = max(dot(dx, dx), dot(dy, dy));
            confidence = smoothstep(0.05, 0.3, area / max(extent, 1e-12));
        }
    } else normal = vec3(0.0, 0.0, 1.0);
    if (normal.z < 0.0) normal = -normal;

    // North and south walls always run along the sunlight, so their own edge lands on the sample point. Step off the
    // surface by the filter's half width, the more the light grazes it.
    float texel = 2.0 * radius / dimensions.x;
    float grazing = sqrt(max(0.0, 1.0 - normal.z * normal.z));
    blocks += normal * texel * (1.25 + 1.5 * grazing) * grazing * confidence;

    vec2 pixel = (blocks.xy / radius * 0.5 + 0.5) * dimensions - 0.5;
    // The receiving surface's own depth change per texel, so its slope does not shadow itself.
    vec2 slope = abs(normal.z) < 0.02 ? vec2(0.0) : clamp(-normal.xy / normal.z, -3.0, 3.0) * texel * confidence;
    ivec2 base = ivec2(floor(pixel));
    vec2 f = pixel - vec2(base);
    ivec2 limit = ivec2(dimensions) - 1;
    float bias = max(0.012, texel * (1.05 + 0.25 * grazing * confidence));
    float inv4Radius = 0.25 / radius;
    float baseReceiver = (blocks.z + bias) * inv4Radius;
    vec2 slopeScaled = slope * inv4Radius;
    float wx[6];
    float ox[6];
    for (int i = 0; i < 6; ++i) {
        float offX = float(i - 2) - f.x;
        ox[i] = offX;
        wx[i] = shadowWeight(offX);
    }
    // A sub-texel transition in normalized reverse depth preserves the clear value.
    float transition = 0.45 * texel * inv4Radius;
    float blocked = 0.0;
    float total = 0.0;
    for (int y = -2; y <= 3; ++y) {
        float offY = float(y) - f.y;
        float row = shadowWeight(offY);
        float rowReceiver = baseReceiver + slopeScaled.y * offY;
        int cy = clamp(base.y + y, 0, limit.y);
        for (int i = 0; i < 6; ++i) {
            float weight = row * wx[i];
            // Do not let steep slopes move a tap behind the reverse-Z clear plane.
            float receiver = max(transition, rowReceiver + slopeScaled.x * ox[i]);
            float caster = texelFetch(ShadowMap, ivec2(clamp(base.x + i - 2, 0, limit.x), cy), 0).r;
            blocked += weight * smoothstep(receiver - transition, receiver + transition, caster);
            total += weight;
        }
    }
    return ShadowSettings.x * fade * blocked / total;
}

float sunlightOcclusion(vec3 position, float distanceToEye) {
    return sunlightOcclusion(position, distanceToEye, vec3(1.0));
}
