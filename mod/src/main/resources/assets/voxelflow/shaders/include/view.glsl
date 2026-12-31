#ifndef VOXELFLOW_VIEW_GLSL
#define VOXELFLOW_VIEW_GLSL

layout(std140) uniform View {
    // From a place on the screen and its depth to blocks from the camera.
    mat4 Unproject;
    // The sun's place on the screen, how bright its rays are, and how much of a day it is.
    vec4 Sun;
    // The way to the sun, and the time in seconds.
    vec4 SunWay;
    // The camera's place, and how much it rains.
    vec4 Camera;
    // How high the low land around the camera is.
    vec4 Mood;
    // From blocks from the camera to the screen.
    mat4 Project;
    // The foot of the whirlwind in blocks from the camera, and how strong it is.
    vec4 Foot;
    // The colour of the sky, and how bright the lightning is.
    vec4 Sky;
    // The crater of a volcano that erupts, in blocks from the camera, and how big it is; 0 for none.
    vec4 Crater;
};

#endif
