#version 330
#extension GL_ARB_separate_shader_objects : require

#include <voxelflow:depth.glsl>
#include <voxelflow:noise.glsl>

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

// What wet ground mirrors.
void main() {
    vec2 middle = centre(texCoord);
    float depth = texture(SolidDepthSampler, middle).r;
    vec3 at = place(middle, depth);
    float far = length(at);
    if (Camera.w < 0.01 || depth <= 0.0 || far > 140.0 || far < 1.0) {
        fragColor = vec4(0.0);
        return;
    }
    vec4 face = facing(middle, at);
    if (face.y < 0.9) {
        fragColor = vec4(0.0);
        return;
    }
    // Drops keep the water moving.
    vec3 world = at + Camera.xyz;
    float calm = 0.025 * smoothstep(60.0, 5.0, far);
    vec2 wave = vec2(noise(vec3(world.xz * 2.5, SunWay.w * 5.0)), noise(vec3(world.zx * 2.5 + 31.0, SunWay.w * 5.0))) - 0.5;
    vec3 n = normalize(vec3(wave.x * calm, 1.0, wave.y * calm));
    vec3 way = reflect(at / far, n);
    vec3 sky = Sky.rgb * 0.8 + vec3(0.75, 0.85, 1.0) * Sky.w * 0.5;
    // Clouds and the whirlwind are too far away to be traced, but may be in the picture.
    vec4 on = Project * vec4(way, 0.0);
    if (on.w > 0.0) {
        vec2 screen = on.xy / on.w * 0.5 + 0.5;
        vec2 edge = smoothstep(vec2(0.0), vec2(0.15), min(screen, 1.0 - screen));
        if (texture(SolidDepthSampler, screen).r <= 0.0) {
            sky = mix(sky, texture(InSampler, screen).rgb, edge.x * edge.y);
        }
    }
    vec4 hit = trace(at + vec3(0.0, 0.03 + far * 0.002, 0.0), way, 0.25, 1.32, 20, 0.6, dither(gl_FragCoord.xy));
    fragColor = vec4(mix(sky, texture(InSampler, hit.yz).rgb, hit.x), 1.0);
}
