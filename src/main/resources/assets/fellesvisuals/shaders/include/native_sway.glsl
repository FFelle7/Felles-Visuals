// Leaves and plants moving in the wind. The displacement depends only on where a vertex is, so neighbouring leaves and
// both halves of tall grass stay joined, and the shadow map can repeat it exactly. Counts are whole turns per 256 blocks
// and whole beats per 64 seconds, as for the water.
vec3 nsSway(vec3 position, vec2 uv) {
    int total = int(SwayKinds.w);
    if (total <= 0 || dot(position, position) > 6400.0) return vec3(0.0);
    float amount = 0.0;
    float lift = 0.0;
    for (int i = 0; i < 32; ++i) {
        if (i >= total) break;
        vec4 rect = SwayRects[i];
        if (uv.x < rect.x || uv.y < rect.y || uv.x > rect.z || uv.y > rect.w) continue;
        bool tip = uv.y < 0.5 * (rect.y + rect.w);
        float at = float(i);
        if (at < SwayKinds.x) { amount = Sway.x; lift = 0.4; }
        else if (at < SwayKinds.y) amount = tip ? Sway.y : 0.0;      // rooted in the ground
        else if (at < SwayKinds.z) amount = tip ? 0.5 * Sway.y : 0.0;
        else amount = tip ? Sway.y : 0.5 * Sway.y;
        break;
    }
    if (amount <= 0.0) return vec3(0.0);
    vec3 place = position + CameraWrap.xyz;
    const float turn = 0.02454369;
    const float beat = 0.09817477;
    float slow = sin(dot(place, vec3(23.0, 11.0, 17.0)) * turn + Frame.z * 17.0 * beat);
    float fast = sin(dot(place, vec3(-61.0, 37.0, 47.0)) * turn + Frame.z * 41.0 * beat);
    float gust = 0.65 + 0.35 * sin(dot(place.xz, vec2(5.0, -7.0)) * turn + Frame.z * 6.0 * beat);
    amount *= gust * (1.0 - nsRamp(length(position), 48.0, 78.0));
    return vec3(slow * 0.75 + fast * 0.25, fast * lift, slow * 0.35 - fast * 0.40) * amount;
}
