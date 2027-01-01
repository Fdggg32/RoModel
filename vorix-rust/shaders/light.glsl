SET(1) uniform highp sampler2D depthMap;

// Map world coordinates into the light's view. Outside the fitted region the
// floor is unoccluded. The price of filtering depends on the selected preset.
float visibility(vec3 p,float cosine) {
    if (flags.x < 0.5) return 1.;
    vec3 uv=(sunVP*vec4(p,1.)).xyz*.5+.5;
#ifdef VULKAN
    uv.y=1.-uv.y;
#endif
    float stepSize=sun.w;
    if(min(uv.x,uv.y)<stepSize*2. || max(uv.x,uv.y)>1.-stepSize*2. || uv.z<0. || uv.z>1.) return 1.;
    float z=uv.z-max(.00024,stepSize*(.7+2.6*(1.-cosine)));
    if(flags.y<.5) return step(z,texture(depthMap,uv.xy).r);
    float lit=0.;
    if (flags.y<1.5) {
        for(int i=0;i<4;i++){
            vec2 shift=vec2(float(i%2),float(i/2))-.5;
            lit+=step(z,texture(depthMap,uv.xy+shift*stepSize).r);
        }
        return lit*.25;
    }
    for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++)
        lit+=step(z,texture(depthMap,uv.xy+vec2(float(i),float(j))*stepSize*1.25).r);
    return lit/9.;
}
vec3 sky(vec3 r) {
    float up=smoothstep(-.55,.65,r.y);
    vec3 base=mix(vec3(.067,.097,.147),vec3(.35,.47,.63),up);
    return mix(base,base*keyColor.rgb,.52)+keyColor.rgb*pow(max(dot(r,sun.xyz),0.),14.)*.15;
}
// Reflections of the studio lighting rig. Each strip has a soft edge and follows the view.
vec3 studioEnvironment(vec3 r) {
    vec3 result=sky(r)*.65;
    vec3 panel=normalize(vec3(.78,.32,-.64));
    float strip=dot(r,panel);
    result+=vec3(.68,.84,1.)*smoothstep(.88,.96,strip)*(1.-smoothstep(.05,.13,abs(r.y-.3)))*1.6;
    result+=keyColor.rgb*smoothstep(.86,.95,dot(r,sun.xyz))*(1.-smoothstep(.18,.28,abs(r.x-sun.x)))*2.;
    result+=vec3(.21,.32,.49)*smoothstep(.58,.82,r.y);
    return result;
}
