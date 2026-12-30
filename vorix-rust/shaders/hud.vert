layout(location=0) in vec2 pos;
layout(location=1) in vec2 uv0;
layout(location=2) in vec4 color;
#ifdef VULKAN
layout(location=0)
#endif
out vec2 uv;
#ifdef VULKAN
layout(location=1)
#endif
out vec4 tint;
void main(){
    uv=uv0;
    tint=color;
    gl_Position=clipPosition(vec4((pos/screen.xy*2.-1.)*vec2(1.,-1.),0.,1.));
}
