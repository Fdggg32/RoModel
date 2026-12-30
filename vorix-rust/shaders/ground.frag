#ifdef VULKAN
layout(location=0)
#endif
in vec2 q;
layout(location=0) out vec4 outputColor;
void main(){
    vec3 ray=forwardRay.xyz+q.x*rightRay.xyz+q.y*upRay.xyz;
    vec3 bg=sky(normalize(ray))*.88+vec3(.048,.06,.085);
    float gradient=smoothstep(-1.,1.,q.y);
    bg=mix(bg,mix(vec3(.09,.13,.205),vec3(.38,.47,.60),gradient)*mix(vec3(1.),keyColor.rgb,.48),.68);
    outputColor=vec4(bg,1.);
    float t=-eye.y/(abs(ray.y)>.0001?ray.y:.0001);
    vec3 p=eye.xyz+ray*t;
    vec2 wide=clamp(fwidth(p.xz)*.9,vec2(.0002),vec2(2.));
    if(t<.04 || t>195. || abs(ray.y)<.0001)return;
    vec3 color=bg;
    if(flags.w>.5) {
        vec2 minor=1.-smoothstep(vec2(0.),wide,abs(fract(p.xz*2.+.5)-.5)*.5);
        vec2 major=1.-smoothstep(vec2(0.),wide,abs(fract(p.xz*.5+.5)-.5)*2.);
        vec2 axes=1.-smoothstep(vec2(0.),wide*1.48,abs(p.xz));
        float lines=(.125*max(minor.x,minor.y)+.11*max(major.x,major.y))*(1.-smoothstep(.065,.24,max(wide.x,wide.y)));
        vec3 tint=mix(vec3(.70,.81,.94),vec3(.24,.67,1.),axes.x);
        tint=mix(tint,vec3(1.,.34,.31),axes.y);
        color=mix(bg,tint,max(lines,.74*max(axes.x,axes.y))*(1.-smoothstep(6.,22.,length(p.xz))));
    }
    if(eye.y>0.)color*=mix(vec3(.42,.49,.61),vec3(1.),visibility(p,sun.y));
    outputColor=vec4(color,1.);
}
