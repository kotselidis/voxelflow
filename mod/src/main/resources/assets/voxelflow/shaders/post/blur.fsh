#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D InSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform BlurConfig {
    vec2 Step;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    vec2 by = Step / InSize;
    vec3 sum = texture(InSampler, texCoord).rgb * 0.227027;
    sum += (texture(InSampler, texCoord + by * 1.3846).rgb + texture(InSampler, texCoord - by * 1.3846).rgb) * 0.316216;
    sum += (texture(InSampler, texCoord + by * 3.2308).rgb + texture(InSampler, texCoord - by * 3.2308).rgb) * 0.070270;
    fragColor = vec4(sum, 1.0);
}
