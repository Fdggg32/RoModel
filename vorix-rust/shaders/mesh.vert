layout(location=0) in vec3 position;
#ifndef DEPTH
layout(location=1) in vec4 normal;
#ifdef VULKAN
layout(location=0)
#endif
out vec3 worldPos;
#ifdef VULKAN
layout(location=1)
#endif
out vec3 worldNormal;
#ifdef VULKAN
layout(location=2)
#endif
out vec4 material;
#ifdef VULKAN
layout(location=3)
#endif
out float protection;
#endif
void main(){
    vec4 p=model*vec4(position,1.);
#ifdef DEPTH
    gl_Position=clipPosition(sunVP*p);
#else
    worldPos=p.xyz;
    mat3 m=mat3(model);
    vec3 scaleSquared=vec3(dot(m[0],m[0]),dot(m[1],m[1]),dot(m[2],m[2]));
    worldNormal=m*(normal.xyz/scaleSquared);
    protection=normal.w;
    material=paint;
    gl_Position=clipPosition(vp*p);
#endif
}
