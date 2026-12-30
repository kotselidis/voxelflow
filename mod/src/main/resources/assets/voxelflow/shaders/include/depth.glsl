#ifndef VOXELFLOW_DEPTH_GLSL
#define VOXELFLOW_DEPTH_GLSL

#include <voxelflow:view.glsl>

uniform sampler2D SolidDepthSampler;

// How far in front of the camera something of this depth is.
float ahead(float depth) {
    return 1.0 / max(0.000001, Unproject[2][3] * depth + Unproject[3][3]);
}

// Blocks from the camera.
vec3 place(vec2 screen, float depth) {
    vec4 seen = Unproject * vec4(screen * 2.0 - 1.0, max(depth, 0.000001), 1.0);
    return seen.xyz / seen.w;
}

// The middle of the pixel there, for the depth is only right in the middle.
vec2 centre(vec2 screen) {
    vec2 size = vec2(textureSize(SolidDepthSampler, 0));
    return (floor(screen * size) + 0.5) / size;
}

vec3 placeAt(vec2 screen) {
    return place(screen, texture(SolidDepthSampler, screen).r);
}

// Which way the surface there faces, and in w whether it is the side of a block rather than a plant.
vec4 facing(vec2 screen, vec3 at) {
    vec2 by = 1.0 / vec2(textureSize(SolidDepthSampler, 0));
    vec3 right = placeAt(screen + vec2(by.x, 0.0)) - at;
    vec3 left = at - placeAt(screen - vec2(by.x, 0.0));
    vec3 up = placeAt(screen + vec2(0.0, by.y)) - at;
    vec3 down = at - placeAt(screen - vec2(0.0, by.y));
    // Whichever does not reach over an edge.
    vec3 x = dot(right, right) < dot(left, left) ? right : left;
    vec3 y = dot(up, up) < dot(down, down) ? up : down;
    vec3 n = normalize(cross(x, y) + 0.0000001);
    n = dot(n, at) > 0.0 ? -n : n;
    vec3 size = abs(n);
    float most = max(size.x, max(size.y, size.z));
    if (most > 0.93) {
        return vec4(sign(n) * step(most, size), 1.0);
    }
    return vec4(n, 0.0);
}

// Whether something on the screen is in the way from here. In x how much is, in yz where on the screen, and in w how far.
vec4 trace(vec3 from, vec3 way, float first, float grow, int steps, float thin, float jitter) {
    float t = first * (0.6 + 0.8 * jitter);
    for (int i = 0; i < steps; i++) {
        vec4 on = Project * vec4(from + way * t, 1.0);
        if (on.w <= 0.05) {
            break;
        }
        vec2 screen = on.xy / on.w * 0.5 + 0.5;
        if (screen.x < 0.0 || screen.y < 0.0 || screen.x > 1.0 || screen.y > 1.0) {
            break;
        }
        float depth = texture(SolidDepthSampler, screen).r;
        float behind = depth <= 0.0 ? -1.0 : on.w - ahead(depth);
        if (behind > 0.03 + on.w * 0.0025 && behind < thin + t * 0.35) {
            vec2 edge = smoothstep(vec2(0.0), vec2(0.06), min(screen, 1.0 - screen));
            return vec4(edge.x * edge.y, screen, t);
        }
        t *= grow;
    }
    return vec4(0.0);
}

// Spreads evenly over every 3 by 3 pixels, so that averaging them hides it.
float dither(vec2 pixel) {
    return fract(52.9829189 * fract(dot(floor(pixel), vec2(0.06711056, 0.00583715))));
}

#endif
