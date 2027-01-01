#ifdef VULKAN
layout(location=0)
#endif
out vec2 q;
void main(){
#ifdef VULKAN
    int i=gl_VertexIndex;
#else
    int i=gl_VertexID;
#endif
    q=vec2(float((i<<1)&2),float(i&2))*2.-1.;
    gl_Position=clipPosition(vec4(q,0.,1.));
}
