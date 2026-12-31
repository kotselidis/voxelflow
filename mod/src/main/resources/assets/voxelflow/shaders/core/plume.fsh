#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>
#include <voxelflow:noise.glsl>

// Lightning in red, the size of the volcano in green, whether it is violent in blue, and how strong it is.
layout(location = 0) in vec4 vertexColor;
// From the middle of the crater, in the same units as below.
layout(location = 1) in vec2 plane;
layout(location = 2) in vec3 fromCamera;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const float HEIGHT = 120.0;
const float RADIUS = 52.0;
// With improved transparency it is drawn three times, and only the last time in colour.
#ifdef OIT_ALPHA_ONLY
const int STEPS = 14;
#else
const int STEPS = 44;
#endif

// How wide the ash is at a height: a column that opens into an umbrella.
float wide(float h, float violent) {
    float column = 5.0 + h * 0.13;
    float umbrella = smoothstep(62.0, 92.0, h) * (1.0 - smoothstep(90.0, 112.0, h) * 0.8);
    return column + violent * umbrella * 19.0;
}

void main() {
    // Smaller volcanoes have the same plume, only smaller.
    float unit = vertexColor.g * 17.0 / 9.0;
    vec3 eye = fromCamera / unit;
    float s = plane.x;
    float square = dot(eye.xz, eye.xz);
    float away = sqrt(max(0.0001, square - s * s));
    vec2 f = vec2(away * eye.x + s * eye.z, away * eye.z - s * eye.x) / square;
    vec3 origin = vec3(-away * f.x, plane.y - eye.y, -away * f.y);
    vec3 way = normalize(eye);

    float a = max(dot(way.xz, way.xz), 0.00001);
    float b = dot(origin.xz, way.xz);
    float disc = b * b - a * (dot(origin.xz, origin.xz) - RADIUS * RADIUS);
    if (disc <= 0.0) {
        discard;
    }
    float from = max(0.0, (-b - sqrt(disc)) / a);
    float to = (-b + sqrt(disc)) / a;
    float up = abs(way.y) < 0.00001 ? 0.00001 : way.y;
    float y0 = -origin.y / up;
    float y1 = (HEIGHT - origin.y) / up;
    from = max(from, min(y0, y1));
    to = min(to, max(y0, y1));
    // Look only as far from the middle as the ash can be at these heights.
    float violent = vertexColor.b;
    float low = origin.y + way.y * from;
    float high = origin.y + way.y * to;
    if (max(low, high) < 60.0 || violent < 0.5) {
        float reach = wide(min(max(low, high), 90.0), violent) + 8.0;
        disc = b * b - a * (dot(origin.xz, origin.xz) - reach * reach);
        if (disc <= 0.0) {
            discard;
        }
        from = max(from, (-b - sqrt(disc)) / a);
        to = min(to, (-b + sqrt(disc)) / a);
    }
    if (to <= from) {
        discard;
    }

    float time = GameTime * 1200.0;
    float strength = vertexColor.a;
    float flash = vertexColor.r;
    float top = HEIGHT * (0.12 + 0.70 * strength);
    float size = (to - from) / float(STEPS);
    float t = from + size * hash(vec3(gl_FragCoord.xy, 3.0));
    float seen = 1.0;
    vec3 light = vec3(0.0);
    // The sky says how much light there is.
    float day = clamp(0.16 + 1.1 * dot(FogColor.rgb, vec3(0.3, 0.5, 0.2)), 0.16, 1.0);
    float slot = floor(time / 2.6);
    vec3 bolt = vec3(hash(vec3(slot, 1.0, 7.0)) - 0.5, hash(vec3(slot, 2.0, 7.0)), hash(vec3(slot, 3.0, 7.0)) - 0.5) * vec3(26.0, 70.0, 26.0) + vec3(0.0, 24.0, 0.0);
    for (int i = 0; i < STEPS && seen > 0.02; i++, t += size) {
        vec3 p = origin + way * t;
        // The wind bends it.
        vec2 d = p.xz - vec2(0.0008, 0.0004) * p.y * p.y;
        float r = length(d);
        float edge = wide(p.y, violent);
        if (r > edge + 7.0 || p.y > top + 6.0) {
            continue;
        }
        // It boils up fast at the bottom and rolls outwards at the top.
        vec3 q = vec3(d.x, p.y - time * 9.0 + r * 0.55, d.y) * 0.115;
        float n = noise(q) * 0.54 + noise(q * 2.3 + 5.0) * 0.29 + noise(q * 5.1 + 9.0) * 0.17;
        float bulge = (n - 0.5) * 15.0;
        float body = smoothstep(edge + 1.5, edge - 3.5, r - bulge) * smoothstep(0.24, 0.5, n) * smoothstep(top + 5.0, top - 9.0, p.y - bulge * 0.6);
        body *= smoothstep(0.0, 4.0, p.y + 2.0) * smoothstep(HEIGHT, HEIGHT - 14.0, p.y);
        float hidden = 1.0 - exp(-body * size * mix(0.16, 0.85, violent));

        float toLight = dot(d, vec2(0.8, -0.6)) + (p.y - 60.0) * 0.12;
        float lit = clamp(0.42 + toLight / (edge + 10.0) * 0.5, 0.0, 1.0) * (0.45 + 1.15 * (n - 0.15));
        vec3 color = mix(vec3(0.58, 0.58, 0.60), vec3(0.34, 0.31, 0.30), violent) * (0.22 + 0.95 * lit) * day;
        // Lava shines into it from below, brightest in the gaps.
        float glow = exp(-p.y / 15.0) * (0.35 + 1.5 * smoothstep(0.62, 0.3, n));
        color += violent * vec3(1.35, 0.42, 0.08) * glow;
        color += violent * vec3(0.80, 0.78, 1.0) * flash * (0.10 + 2.2 * exp(-length(p - bolt) / 9.0)) * (0.4 + n);
        light += seen * hidden * color;
        seen *= 1.0 - hidden;
    }
    float alpha = (1.0 - seen) * smoothstep(0.0, 0.12, strength);
    if (alpha < 0.01) {
        discard;
    }
    float fog = total_fog_value(length(fromCamera), length(fromCamera.xz), FogEnvironmentalStart, FogEnvironmentalEnd,
            FogRenderDistanceStart, FogRenderDistanceEnd);
    vec4 result = vec4(mix(light / (1.0 - seen), FogColor.rgb, fog * 0.6), alpha);

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, result.a);
    #else
    #ifdef OIT_ACCUMULATE
    result = sampleColorForAccumulation(result);
    #endif
    fragColor = result;
    #endif
}
