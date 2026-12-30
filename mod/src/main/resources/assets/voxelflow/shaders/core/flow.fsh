#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 cell;
layout(location = 2) in vec2 reach;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

const vec3 GOLD = vec3(1.0, 0.72, 0.25);
const vec3 CYAN = vec3(0.10, 0.85, 1.0);
const vec3 RED = vec3(1.0, 0.16, 0.08);
const vec3 VIOLET = vec3(0.55, 0.25, 1.0);

void main() {
    float ahead = reach.y - reach.x;
    if (ahead < 0.0) {
        discard;
    }
    float time = GameTime * 1200.0;

    // Sixteen pixels to a block, like everything else in this world.
    vec2 p = (floor(cell * 16.0) + 0.5) / 16.0;
    float along = fract(p.y + abs(p.x) * 0.9 - time * 1.1);
    float arrow = smoothstep(0.55, 0.95, along) * (1.0 - smoothstep(0.30, 0.46, abs(p.x))) * vertexColor.g;

    // Waves that run towards the goal, sharp in front with a long tail.
    float wave = pow(1.0 - fract(reach.x / 11.0 + time * 0.55), 4.0);
    float front = exp(-ahead * 0.55);

    vec3 color = mix(GOLD, CYAN, smoothstep(2.0, 22.0, reach.x));
    color = mix(color, VIOLET, smoothstep(26.0, 80.0, reach.x));
    color = mix(color, RED, smoothstep(0.0, 0.6, vertexColor.r));
    color = mix(color, vec3(1.0), clamp(front + wave * 0.25, 0.0, 1.0));

    float strength = 0.10 + 0.34 * wave + arrow * (0.30 + 0.55 * wave) + 0.9 * front;
    vec4 result = vec4(color, clamp(strength, 0.0, 1.0) * vertexColor.a);

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, result.a);
    #else
    #ifdef OIT_ACCUMULATE
    result = sampleColorForAccumulation(result);
    #endif
    fragColor = result;
    #endif
}
