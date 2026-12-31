#version 330
#extension GL_ARB_separate_shader_objects : require

#include <voxelflow:depth.glsl>
#include <voxelflow:noise.glsl>

uniform sampler2D InSampler;
uniform sampler2D NearSampler;
uniform sampler2D WideSampler;
uniform sampler2D RaysSampler;
uniform sampler2D ShadeSampler;
uniform sampler2D WetSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const vec3 WARM = vec3(1.0, 0.80, 0.52);
const float CLOUDS_ABOVE = 90.0;

float clouds(vec2 p) {
    vec3 q = vec3(p * 0.013 + SunWay.w * vec2(0.022, 0.009), SunWay.w * 0.006);
    return noise(q) * 0.65 + noise(q * 2.3 + 7.0) * 0.35;
}

// Mist that thins out with height, along the whole way from the camera.
float mist(vec3 way, float far) {
    const float THIN = 11.0;
    float above = Camera.y - Mood.x - 3.0;
    float rise = way.y * far;
    float here = exp(-max(above, -8.0) / THIN);
    float there = exp(-max(above + rise, -8.0) / THIN);
    float mean = abs(rise) < 0.5 ? here : abs(here - there) * THIN / abs(rise);
    return mean * max(0.0, far - 14.0);
}

// How much of what is seen this way is the ash of a volcano; it hangs in front of the land, which is what the depth is of.
float ash(vec3 way, float far) {
    float there = length(Crater.xz);
    float level_ = length(way.xz);
    if (Crater.w <= 0.0 || level_ < 0.01 || far < there) {
        return 0.0;
    }
    vec3 p = (way * there / level_ - Crater.xyz) / Crater.w;
    // The same shape as in the shader that draws it.
    float wide = 5.0 + p.y * 0.13 + 19.0 * smoothstep(62.0, 92.0, p.y);
    return smoothstep(wide + 3.0, wide - 2.0, length(p.xz)) * smoothstep(0.0, 5.0, p.y) * smoothstep(118.0, 108.0, p.y);
}

// The mean over 3 by 3 pixels of the shade, but only of those that lie on the same surface.
vec4 shade(float here) {
    vec2 size = vec2(textureSize(ShadeSampler, 0));
    vec2 first = floor(texCoord * size) - 0.5;
    vec4 sum = vec4(0.0);
    float all = 0.0;
    for (int y = 0; y < 3; y++) {
        for (int x = 0; x < 3; x++) {
            vec2 screen = (first + vec2(x, y)) / size;
            float apart = abs(ahead(texture(SolidDepthSampler, screen).r) - here);
            float weight = 0.0001 + max(0.0, 1.0 - apart / (0.25 + here * 0.03));
            sum += texture(ShadeSampler, screen) * weight;
            all += weight;
        }
    }
    return sum / all;
}

void main() {
    vec3 color = texture(InSampler, texCoord).rgb;
    float depth = texture(SolidDepthSampler, texCoord).r;
    bool sky = depth <= 0.0;
    float day = Sun.w;
    float rain = Camera.w;

    vec4 seen = Unproject * vec4(texCoord * 2.0 - 1.0, max(depth, 0.000001), 1.0);
    vec3 at = seen.xyz / seen.w;
    float far = length(at);
    vec3 way = at / far;
    float toSun = max(0.0, dot(way, SunWay.xyz));

    // Lava and fire shine by themselves, whatever shadow they lie in.
    vec3 own = color * 1.12;
    float hot = smoothstep(0.42, 0.62, color.r - color.b) * smoothstep(0.62, 0.78, color.r) * step(color.g * 1.25, color.r);

    if (!sky && far > 1.5) {
        // Shadows fall away from the sun, so they come from clouds to the side.
        vec3 world = at + Camera.xyz;
        vec4 light = shade(ahead(depth));
        // Little light reaches corners, and what does has touched the ground before.
        color *= mix(vec3(0.40, 0.38, 0.40), vec3(1.0), pow(light.x, 1.35));
        vec2 above = world.xz + SunWay.xz / max(0.25, SunWay.y) * CLOUDS_ABOVE;
        float shadow = rain < 0.99 ? smoothstep(0.50, 0.66, clouds(above)) * day * (1.0 - rain) : 0.0;
        float dark = (1.0 - light.y) * day * (1.0 - rain) * smoothstep(0.02, 0.12, SunWay.y);
        color *= mix(vec3(1.0), vec3(0.62, 0.68, 0.80), shadow * (1.0 - dark));
        color *= mix(vec3(1.0), vec3(0.56, 0.60, 0.70), dark);
        color *= mix(vec3(1.0), vec3(1.14, 1.06, 0.93), (1.0 - shadow) * (1.0 - dark) * day * (1.0 - rain));

        // A whirlwind and its cloud keep the light away from the land below.
        float beside = length(at.xz - Foot.xz);
        color *= 1.0 - 0.30 * Foot.w * smoothstep(75.0, 4.0, beside);

        if (rain > 0.01) {
            float wet = rain * light.z * light.w * smoothstep(135.0, 70.0, far);
            float puddle = smoothstep(0.52, 0.62, noise(vec3(world.xz * 0.24, 3.0)) * 0.7 + noise(vec3(world.xz * 0.9, 8.0)) * 0.3);
            float slant = pow(1.0 - max(0.0, -way.y), 3.0);
            // Water darkens what it soaks, and even more what it covers.
            color *= 1.0 - rain * light.z * 0.2 - wet * mix(0.10, 0.42, puddle);
            color = mix(color, texture(WetSampler, texCoord).rgb, wet * mix(0.35, 1.0, puddle) * (0.30 + 0.70 * slant));
        }
        // Lightning comes from the cloud above the whirlwind.
        color *= 1.0 + 2.6 * Sky.w * exp(-beside / 80.0) * (0.35 + 0.65 * light.x);
        color += vec3(0.05, 0.06, 0.08) * Sky.w * exp(-beside / 80.0);
        color = mix(color, own, hot * 0.9);
        float cover = ash(way, far);
        color = mix(color, own / 1.12, cover);

        float drift = 0.65 + 0.7 * noise(vec3(world.xz * 0.035 + SunWay.w * 0.05, world.y * 0.06));
        float amount = 1.0 - exp(-mist(way, min(far, 260.0)) * drift * (0.013 - 0.004 * rain));
        vec3 air = mix(vec3(0.035, 0.05, 0.10), vec3(0.66, 0.75, 0.86), day);
        air = mix(air, vec3(0.44, 0.49, 0.56) * (0.25 + 0.75 * day), rain);
        air = mix(air, WARM, pow(toSun, 6.0) * 0.75 * day * (1.0 - rain));
        color = mix(color, air, min(amount, 0.72) * (1.0 - 0.55 * hot) * (1.0 - cover));
    }

    color += texture(NearSampler, texCoord).rgb * 0.55 + texture(WideSampler, texCoord).rgb * 0.75;
    color += WARM * texture(RaysSampler, texCoord).r * 0.55 * (1.0 - color * 0.6);

    // More contrast and colour, cool in the shadows and warm in the light; storms take the colour away.
    color = max(color, 0.0);
    // The game is very dark in a thunderstorm by day; the picture needs to stay readable.
    color = mix(color, pow(color, vec3(0.68)) * 1.16, rain * day);
    color = color / (1.0 + max(vec3(0.0), color - 0.75) * 0.55);
    color = mix(color, color * color * (3.0 - 2.0 * min(color, 1.0)), 0.32);
    float grey = dot(color, vec3(0.2126, 0.7152, 0.0722));
    color = mix(vec3(grey), color, mix(1.16, 0.82, rain));
    color *= mix(mix(vec3(0.93, 0.98, 1.09), vec3(1.05, 1.01, 0.94), smoothstep(0.1, 0.7, grey)), vec3(0.88, 0.97, 1.07), rain);

    vec2 edge = texCoord - 0.5;
    color *= 1.0 - smoothstep(0.30, 0.95, dot(edge, edge) * 2.0) * mix(0.42, 0.50, rain);
    color += (hash(vec3(gl_FragCoord.xy, 3.0)) - 0.5) / 255.0;
    fragColor = vec4(color, 1.0);
}
