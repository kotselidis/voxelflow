#version 330
#extension GL_ARB_separate_shader_objects : require

#include <voxelflow:view.glsl>
#include <voxelflow:noise.glsl>

uniform sampler2D SolidDepthSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const int STEPS = 40;

// How much of the way to the sun is open sky.
void main() {
    if (Sun.z <= 0.0) {
        fragColor = vec4(0.0);
        return;
    }
    vec2 way = Sun.xy - texCoord;
    float far = length(way);
    // The sun may be a long way outside the picture.
    vec2 by = way * min(1.0, 0.9 / max(far, 0.0001)) / float(STEPS);
    vec2 at = texCoord + by * hash(vec3(gl_FragCoord.xy, 7.0));
    float open = 0.0;
    float weight = 1.0;
    float all = 0.0;
    for (int i = 0; i < STEPS; i++) {
        if (at.x >= 0.0 && at.y >= 0.0 && at.x <= 1.0 && at.y <= 1.0) {
            open += texture(SolidDepthSampler, at).r <= 0.0 ? weight : 0.0;
        }
        all += weight;
        weight *= 0.965;
        at += by;
    }
    float near = exp(-far * 1.9);
    fragColor = vec4(vec3(open / all * near * Sun.z), 1.0);
}
