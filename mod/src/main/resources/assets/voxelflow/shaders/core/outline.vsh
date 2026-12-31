#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out vec2 place;
layout(location = 2) out float kind;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // As near as can be, so that trees and houses do not hide it. Near is 1 here, and far 0.
    gl_Position.z = gl_Position.w * 0.999;
    vertexColor = Color;
    place = UV0;
    kind = float(UV2.x);
}
