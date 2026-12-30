#version 330
#extension GL_ARB_separate_shader_objects : require

#include <voxelflow:view.glsl>
#include <voxelflow:noise.glsl>

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D NearSampler;
uniform sampler2D WideSampler;
uniform sampler2D RaysSampler;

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

void main() {
    vec3 color = texture(InSampler, texCoord).rgb;
    float depth = texture(DepthSampler, texCoord).r;
    bool sky = depth <= 0.0;
    float day = Sun.w;
    float rain = Camera.w;

    vec4 seen = Unproject * vec4(texCoord * 2.0 - 1.0, max(depth, 0.000001), 1.0);
    vec3 at = seen.xyz / seen.w;
    float far = length(at);
    vec3 way = at / far;
    float toSun = max(0.0, dot(way, SunWay.xyz));

    if (!sky && far > 1.5) {
        // Shadows fall away from the sun, so they come from clouds to the side.
        vec3 world = at + Camera.xyz;
        vec2 above = world.xz + SunWay.xz / max(0.25, SunWay.y) * CLOUDS_ABOVE;
        float shadow = smoothstep(0.50, 0.66, clouds(above)) * day * (1.0 - rain);
        color *= mix(vec3(1.0), vec3(0.62, 0.68, 0.80), shadow);
        color *= mix(vec3(1.0), vec3(1.08, 1.03, 0.94), (1.0 - shadow) * day * (1.0 - rain));

        float drift = 0.65 + 0.7 * noise(vec3(world.xz * 0.035 + SunWay.w * 0.05, world.y * 0.06));
        float amount = 1.0 - exp(-mist(way, min(far, 260.0)) * drift * (0.013 - 0.004 * rain));
        vec3 air = mix(vec3(0.035, 0.05, 0.10), vec3(0.66, 0.75, 0.86), day);
        air = mix(air, vec3(0.44, 0.49, 0.56) * (0.25 + 0.75 * day), rain);
        air = mix(air, WARM, pow(toSun, 6.0) * 0.75 * day * (1.0 - rain));
        color = mix(color, air, min(amount, 0.72));
    }

    color += texture(NearSampler, texCoord).rgb * 0.55 + texture(WideSampler, texCoord).rgb * 0.75;
    color += WARM * texture(RaysSampler, texCoord).r * 0.55 * (1.0 - color * 0.6);

    // More contrast and colour, cool in the shadows and warm in the light; storms take the colour away.
    color = max(color, 0.0);
    // The game is very dark in a thunderstorm by day; the picture needs to stay readable.
    color = mix(color, pow(color, vec3(0.74)) * 1.12, rain * day);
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
