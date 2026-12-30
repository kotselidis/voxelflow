#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

// What is bright or strongly coloured enough to glow.
void main() {
    vec3 color = texture(InSampler, texCoord).rgb;
    float most = max(color.r, max(color.g, color.b));
    float least = min(color.r, min(color.g, color.b));
    float glow = smoothstep(0.78, 1.0, most) * (0.10 + 0.90 * smoothstep(0.35, 0.80, most - least));
    fragColor = vec4(color * glow, 1.0);
}
