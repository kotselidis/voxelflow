#version 330
#extension GL_ARB_separate_shader_objects : require

#include <voxelflow:depth.glsl>

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const int AROUND = 10;
const float REACH = 1.7;

// How much light gets here from all around, how much from the sun, how much rain falls here, and whether it can stay there.
void main() {
    vec2 middle = centre(texCoord);
    float depth = texture(SolidDepthSampler, middle).r;
    vec3 at = place(middle, depth);
    float far = length(at);
    if (depth <= 0.0 || far < 1.0 || far > 170.0) {
        fragColor = vec4(1.0, 1.0, 1.0, 0.0);
        return;
    }
    vec4 face = facing(middle, at);
    vec3 n = face.xyz;
    float jitter = dither(gl_FragCoord.xy);
    vec3 from = at + n * (0.03 + far * 0.002);

    vec3 side = normalize(abs(n.y) > 0.9 ? cross(n, vec3(1.0, 0.0, 0.0)) : cross(n, vec3(0.0, 1.0, 0.0)));
    vec3 other = cross(n, side);
    float hidden = 0.0;
    for (int i = 0; i < AROUND; i++) {
        float share = (float(i) + jitter) / float(AROUND);
        float angle = 2.399963 * float(i) + jitter * 6.2831853;
        float flat_ = sqrt(share);
        vec3 p = from + (side * cos(angle) * flat_ + other * sin(angle) * flat_ + n * sqrt(1.0 - share)) * REACH * (0.25 + 0.75 * fract(share * 7.0));
        vec4 on = Project * vec4(p, 1.0);
        float found = texture(SolidDepthSampler, on.xy / on.w * 0.5 + 0.5).r;
        float behind = found <= 0.0 ? 0.0 : on.w - ahead(found);
        hidden += behind > 0.02 + far * 0.002 ? smoothstep(REACH * 2.0, REACH * 0.6, behind) : 0.0;
    }
    float open = 1.0 - hidden / float(AROUND) * smoothstep(150.0, 60.0, far);

    float sun = 1.0;
    if (Sun.w > 0.01 && Camera.w < 0.99) {
        // Plants face every way at once.
        float towards = face.w > 0.5 ? smoothstep(0.0, 0.12, dot(n, SunWay.xyz)) : 1.0;
        sun = towards * (1.0 - (towards > 0.0 ? trace(from, SunWay.xyz, 0.12, 1.24, 24, 0.7, jitter).x : 0.0));
        sun = mix(sun, 1.0, smoothstep(110.0, 165.0, far));
    }
    float rain = 1.0;
    if (Camera.w > 0.01 && n.y > 0.5) {
        rain = 1.0 - trace(from, vec3(0.0, 1.0, 0.0), 0.5, 1.55, 9, 0.7, jitter).x;
    }
    fragColor = vec4(open, sun, rain, step(0.9, n.y));
}
