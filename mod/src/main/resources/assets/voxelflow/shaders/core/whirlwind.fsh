#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>
#include <voxelflow:noise.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 plane;
layout(location = 2) in vec3 fromCamera;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const float HEIGHT = 82.0;
const float RADIUS = 29.0;
// With improved transparency it is drawn three times, and only the last time in colour.
#ifdef OIT_ALPHA_ONLY
const int STEPS = 14;
#else
const int STEPS = 40;
#endif

// The middle of the funnel bends as it goes up.
vec2 middle(float h, float time) {
    return vec2(sin(h * 0.055 + time * 0.8), cos(h * 0.047 + time * 0.63)) * h * 0.075;
}

float funnel(float h) {
    float high = clamp(h / HEIGHT, 0.0, 1.0);
    return 2.6 + 16.0 * high * sqrt(high);
}

void main() {
    // The rectangle faces the camera, which is enough to find the way to its middle.
    float s = plane.x;
    float square = dot(fromCamera.xz, fromCamera.xz);
    float away = sqrt(max(0.0001, square - s * s));
    vec2 f = vec2(away * fromCamera.x + s * fromCamera.z, away * fromCamera.z - s * fromCamera.x) / square;
    vec3 origin = vec3(-away * f.x, plane.y - fromCamera.y, -away * f.y);
    vec3 way = normalize(fromCamera);

    // Where the way goes through an upright cylinder.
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
    if (to <= from) {
        discard;
    }

    float time = GameTime * 1200.0;
    // The funnel is much narrower than that at most heights, so look only around the part that the way goes past.
    float low = origin.y + way.y * (way.y > 0.0 ? from : to);
    float top = origin.y + way.y * (way.y > 0.0 ? to : from);
    vec2 one = middle(low, time);
    vec2 two = middle(top, time);
    float reach = max(funnel(top) + 4.0, low < 14.0 ? 22.0 : 0.0) + length(two - one) * 0.5 + 1.5;
    vec2 off = origin.xz - (one + two) * 0.5;
    b = dot(off, way.xz);
    disc = b * b - a * (dot(off, off) - reach * reach);
    if (disc <= 0.0) {
        discard;
    }
    from = max(from, (-b - sqrt(disc)) / a);
    to = min(to, (-b + sqrt(disc)) / a);
    if (to <= from) {
        discard;
    }

    float strength = vertexColor.a;
    float size = (to - from) / float(STEPS);
    float t = from + size * hash(vec3(gl_FragCoord.xy, 1.0));
    float seen = 1.0;
    float flash = vertexColor.r;
    float grown = HEIGHT * (1.0 - strength) * 0.9;
    vec3 light = vec3(0.0);
    for (int i = 0; i < STEPS && seen > 0.02; i++, t += size) {
        vec3 p = origin + way * t;
        vec2 d = p.xz - middle(p.y, time);
        float r = length(d);
        float high = clamp(p.y / HEIGHT, 0.0, 1.0);
        float wall = funnel(p.y);
        if (p.y < grown || r >= wall + 4.0 && (r >= 22.0 || p.y >= 14.0)) {
            continue;
        }
        float turn = atan(d.y, d.x) + time * (5.0 - 3.0 * high) - r * 0.12;
        vec3 q = vec3(vec2(cos(turn), sin(turn)) * (1.8 + r * 0.16), p.y * 0.16 - time * 1.4);
        // Big billows with smaller ones on them.
        float n = noise(q) * 0.56 + noise(q * vec3(2.7, 2.7, 2.3) + vec3(5.0, 0.0, 0.0)) * 0.29
                + noise(q * vec3(6.5, 6.5, 3.4) + vec3(0.0, 9.0, 0.0)) * 0.15;
        // They make the outside ragged.
        float edge = r + (n - 0.5) * 6.0;
        float body = smoothstep(wall + 2.0, wall - 1.5, edge) * (0.5 + 0.5 * smoothstep(wall - 7.0, wall, r)) * smoothstep(0.28, 0.56, n);
        // Whatever it picks up from the ground.
        float skirt = smoothstep(21.0, 5.0, r) * smoothstep(11.0, 0.0, p.y + (n - 0.5) * 14.0) * smoothstep(0.36, 0.62, n);
        float dust = (body * 0.9 + skirt * 0.34) * smoothstep(HEIGHT, HEIGHT - 12.0, p.y);
        float hidden = 1.0 - exp(-dust * size);

        // Light from high in the west has to come through the dust that lies in its way.
        float toLight = dot(d, vec2(0.8, -0.6));
        float through = max(toLight + sqrt(max(wall * wall - (r * r - toLight * toLight), 0.0)), 0.0);
        float lit = exp(-through * 0.17) * (0.30 + 1.7 * (n - 0.2));
        vec3 color = mix(vec3(0.45, 0.49, 0.55), vec3(0.44, 0.37, 0.30), smoothstep(26.0, 2.0, p.y)) * (0.24 + 1.05 * lit);
        // A little light climbs through its heart, and lightning in the cloud shines down into it.
        float climb = pow(0.5 + 0.5 * sin(time * 4.0 - p.y * 0.28), 3.0);
        color += vec3(0.06, 0.60, 0.85) * smoothstep(wall, 0.0, r) * n * (0.05 + 0.45 * climb);
        color += vec3(0.75, 0.85, 1.0) * flash * (0.15 + 0.95 * high * high) * (0.5 + n);
        light += seen * hidden * color;
        seen *= 1.0 - hidden;
    }
    float alpha = (1.0 - seen) * smoothstep(0.0, 0.15, strength);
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
