#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:fog.glsl>
#include <minecraft:oit.glsl>
#include <voxelflow:noise.glsl>

layout(location = 0) in vec4 vertexColor;
// Blocks from the middle of the whirlwind.
layout(location = 1) in vec2 plane;
layout(location = 2) in vec3 fromCamera;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const float WIDE = 118.0;
const float THICK = 20.0;
// With improved transparency it is drawn three times, and only the last time in colour.
#ifdef OIT_ALPHA_ONLY
const int STEPS = 5;
#else
const int STEPS = 11;
#endif

// The cloud that a whirlwind hangs from, seen through its underside.
void main() {
    vec3 way = normalize(fromCamera);
    if (way.y < 0.015 || dot(plane, plane) > WIDE * WIDE) {
        discard;
    }
    float time = GameTime * 1200.0;
    float strength = vertexColor.a;
    float flash = vertexColor.r;
    float size = min(THICK / way.y, 90.0) / float(STEPS);
    vec3 p = vec3(plane.x, 0.0, plane.y) + way * size * hash(vec3(gl_FragCoord.xy, 5.0));
    float seen = 1.0;
    vec3 light = vec3(0.0);
    // Lightning moves about in it.
    float slot = floor(time / 3.4);
    vec2 bolt = (vec2(hash(vec3(slot, 1.0, 1.0)), hash(vec3(slot, 2.0, 1.0))) - 0.5) * 90.0;
    for (int i = 0; i < STEPS && seen > 0.02; i++, p += way * size) {
        float r = length(p.xz);
        // Arms wind towards the middle while everything turns.
        float turn = atan(p.z, p.x) + time * 0.22 - log(r + 9.0) * 2.4;
        vec3 q = vec3(vec2(cos(turn), sin(turn)) * (0.8 + r * 0.052), p.y * 0.07 + time * 0.03);
        float n = noise(q) * 0.55 + noise(q * 2.4 + 4.0) * 0.29 + noise(q * 5.6 + 9.0) * 0.16;
        // It hangs lowest around the funnel.
        float low = smoothstep(14.0, 70.0, r) * 9.0 + (n - 0.5) * 16.0;
        float cover = smoothstep(low - 1.0, low + 5.0, p.y) * smoothstep(WIDE, WIDE * 0.45, r + (0.5 - n) * 50.0);
        float hidden = 1.0 - exp(-cover * smoothstep(0.25, 0.55, n) * size * 0.32);
        vec3 color = mix(vec3(0.07, 0.08, 0.11), vec3(0.50, 0.55, 0.60), smoothstep(0.34, 0.66, n) * (0.55 + 0.45 * smoothstep(0.0, THICK, p.y)));
        color += vec3(0.75, 0.85, 1.0) * flash * (0.12 + 1.3 * exp(-length(p.xz - bolt) / 26.0)) * (0.35 + n);
        light += seen * hidden * color;
        seen *= 1.0 - hidden;
    }
    float alpha = (1.0 - seen) * smoothstep(0.0, 0.6, strength) * 0.97;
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
