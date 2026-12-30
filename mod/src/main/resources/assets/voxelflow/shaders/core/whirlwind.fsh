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
const int STEPS = 72;
const float BLOCK = 1.5;

// The middle of the funnel bends as it goes up.
vec2 middle(float h, float time) {
    return vec2(sin(h * 0.055 + time * 0.8), cos(h * 0.047 + time * 0.63)) * h * 0.075;
}

float funnel(float h) {
    return 2.6 + 16.0 * pow(h / HEIGHT, 1.5);
}

// How much dust there is, and in y how close to the glowing heart.
vec2 dust(vec3 p, float time, float strength) {
    // Dust comes in blocks here.
    vec3 q = (floor(p / BLOCK) + 0.5) * BLOCK;
    float grown = HEIGHT * (1.0 - strength);
    if (q.y < grown * 0.9) {
        return vec2(0.0);
    }
    vec2 d = q.xz - middle(q.y, time);
    float r = length(d);
    float wall = funnel(q.y);
    float turn = atan(d.y, d.x) + time * (5.0 - 3.0 * q.y / HEIGHT) - r * 0.12;
    vec3 around = vec3(cos(turn), sin(turn), 0.0) * (1.8 + r * 0.16);
    float n = noise(around + vec3(0.0, 0.0, q.y * 0.16 - time * 1.4));
    float body = smoothstep(wall + 1.5, wall - 1.0, r) * (0.35 + 0.65 * smoothstep(wall - 5.0, wall, r));
    body *= smoothstep(0.30, 0.68, n + 0.12);
    // Whatever it picks up from the ground.
    float skirt = smoothstep(13.0, 3.0, r) * smoothstep(9.0, 0.0, q.y) * step(0.56, n);
    float loose = step(0.985, hash(floor(vec3(turn * 5.0, q.y * 0.5 - time * 2.0, r * 0.4))))
            * smoothstep(wall + 9.0, wall + 2.0, r) * smoothstep(70.0, 40.0, q.y);
    float top = smoothstep(HEIGHT, HEIGHT - 16.0, q.y);
    return vec2((body * 0.8 + skirt * 0.6 + loose * 2.0) * top, smoothstep(wall, 0.0, r) * n);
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
    float strength = vertexColor.a;
    float size = (to - from) / float(STEPS);
    float t = from + size * hash(vec3(gl_FragCoord.xy, 1.0));
    float seen = 1.0;
    float flash = step(0.93, hash(vec3(floor(time * 9.0), 4.0, 2.0)));
    vec3 light = vec3(0.0);
    for (int i = 0; i < STEPS && seen > 0.03; i++) {
        vec3 p = origin + way * t;
        vec2 found = dust(p, time, strength);
        if (found.x > 0.0) {
            float hidden = 1.0 - exp(-found.x * size * 0.9);
            float shade = 0.62 + 0.38 * hash(floor(p / BLOCK));
            // Lit from the west, so that the funnel looks round.
            float side = 0.72 + 0.28 * dot(normalize(p.xz - middle(p.y, time) + 0.001), vec2(-0.8, 0.6));
            vec3 color = mix(vec3(0.52, 0.45, 0.38), vec3(0.74, 0.77, 0.84), p.y / HEIGHT) * shade * side;
            // Light climbs through its heart, and now and then lightning fills it.
            float climb = pow(0.5 + 0.5 * sin(time * 4.0 - p.y * 0.28), 3.0);
            color += vec3(0.10, 0.75, 1.0) * found.y * (0.25 + 1.3 * climb);
            color += vec3(0.7, 0.8, 1.0) * flash * (0.3 + found.y);
            light += seen * hidden * color;
            seen *= 1.0 - hidden;
        }
        t += size;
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
