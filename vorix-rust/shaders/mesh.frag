#ifdef VULKAN
layout(location=0)
#endif
in vec3 worldPos;
#ifdef VULKAN
layout(location=1)
#endif
in vec3 worldNormal;
#ifdef VULKAN
layout(location=2)
#endif
in vec4 material;
#ifdef VULKAN
layout(location=3)
#endif
in float protection;
layout(location=0) out vec4 outputColor;

void main(){
    if(material.a<0.) {outputColor=vec4(material.rgb,1.);return;}
    vec3 v=normalize(eye.xyz-worldPos);
    vec3 n=normalize(worldNormal);
    if(dot(n,v)<0.)n=-n;
    float nv=max(dot(n,v),.001);
    float nl=max(dot(n,sun.xyz),0.);
    float lit=visibility(worldPos,nl);
    float code=floor(material.a+.5);
    float metal=floor(code/128.)*.01;
    float rough=clamp(mod(code,128.)*.01,.12,1.);
    float shiny=1.-rough;
    vec3 albedo=pow(material.rgb,vec3(2.2));
    vec3 fill=mix(vec3(.112,.142,.206),vec3(.41,.49,.64),n.y*.5+.5);
    vec3 direct=keyColor.rgb*nl*lit*keyColor.a;
    vec3 color=albedo*(fill+direct);
    vec3 h=normalize(v+sun.xyz);
    float nh=max(dot(n,h),0.);
    float vh=max(dot(v,h),0.);
    color*=1.-.40*metal;
    float alpha2=pow(rough,4.);
    float k=(rough+1.)*(rough+1.)*.125;
    float denom=nh*nh*(alpha2-1.)+1.;
    float distribution=alpha2/(3.141593*denom*denom);
    vec3 f0=mix(vec3(.04),albedo,metal);
    vec3 schlick=f0+(1.-f0)*pow(clamp(1.-vh,0.,1.),5.);
    float mask=4.*mix(nv,1.,k)*mix(nl,1.,k);
    color+=direct*schlick*(distribution/max(.001,mask));
    if(flags.z>.5 && shiny>.32){
        vec3 fresnel=f0+(1.-f0)*pow(clamp(1.-nv,0.,1.),5.);
        color+=studioEnvironment(reflect(-v,n))*fresnel*shiny*1.17;
    }
    // A restrained rim keeps dark materials readable at grazing angles.
    color+=vec3(.06,.13,.22)*pow(clamp(1.-nv,0.,1.),3.);
    vec3 mapped=color*(1.+.20*color)/(1.+.62*color);
    outputColor=vec4(pow(clamp(mapped,0.,1.),vec3(1./2.2)),1.);
    outputColor.rgb=mix(outputColor.rgb,vec3(.48,.20,.92)*(.65+.35*nl),.9*protection);
}
