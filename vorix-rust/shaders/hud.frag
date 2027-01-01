SET(2) uniform highp sampler2D atlas;
#ifdef VULKAN
layout(location=0)
#endif
in vec2 uv;
#ifdef VULKAN
layout(location=1)
#endif
in vec4 tint;
layout(location=0) out vec4 outputColor;
void main(){outputColor=vec4(tint.rgb,tint.a*texture(atlas,uv).r);}
