#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:oit.glsl>

layout(location = 0) in vec4 vertexColor;
// On a slope: which side of the mountain, and how many blocks up. Otherwise from -1 to 1.
layout(location = 1) in vec2 place;
layout(location = 2) in float kind;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// A line wherever the value is whole, about as wide in every distance.
float line(float value, float pixels) {
    float off = abs(fract(value - 0.5) - 0.5);
    float wide = fwidth(value);
    // Lines that are too close to tell apart become an even light.
    return mix(1.0 - smoothstep(0.0, wide * pixels, off), 0.3, smoothstep(0.25, 0.7, wide));
}

void main() {
    float time = GameTime * 1200.0;
    vec3 color = vertexColor.rgb;
    float strength;
    if (kind < 0.5) {
        float level = line(place.y / 3.0, 1.8);
        float rib = line(place.x / 6.0, 1.3);
        // Light that runs up to the rim again and again.
        float wave = pow(fract(place.y / 40.0 - time * 0.5), 6.0);
        strength = 0.07 + 0.75 * level + 0.3 * rib + 0.35 * wave;
        color = mix(color, vec3(1.0), 0.35 * level * wave);
    } else {
        float off = kind < 1.5 ? abs(place.x) : length(place);
        float core = 1.0 - smoothstep(0.15, 0.45, off);
        strength = core * 0.9 + 0.45 * pow(max(0.0, 1.0 - off), 2.0);
        color = mix(color, vec3(1.0), core * 0.5);
    }
    vec4 result = vec4(color, clamp(strength, 0.0, 1.0) * vertexColor.a);
    if (result.a < 0.004) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, result.a);
    #else
    #ifdef OIT_ACCUMULATE
    result = sampleColorForAccumulation(result);
    #endif
    fragColor = result;
    #endif
}
