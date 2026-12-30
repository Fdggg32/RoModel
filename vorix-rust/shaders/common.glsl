#ifndef VULKAN
precision highp float;
precision highp int;
#define SET(n)
#else
#define SET(n) layout(set=0,binding=n)
#endif
SET(0) layout(std140) uniform View {
    mat4 vp;
    mat4 sunVP;
    vec4 eye;
    vec4 rightRay;
    vec4 upRay;
    vec4 forwardRay;
    vec4 sun;
    vec4 keyColor;
    vec4 flags;
    vec4 screen;
};
#ifdef OBJECT
#ifdef VULKAN
layout(push_constant) uniform Instance {
    mat4 model;
    vec4 paint;
};
#else
uniform mat4 model;
uniform vec4 paint;
#endif
#endif
vec4 clipPosition(vec4 p) {
#ifdef VULKAN
    return vec4(p.x,-p.y,0.5*(p.z+p.w),p.w);
#else
    return p;
#endif
}
