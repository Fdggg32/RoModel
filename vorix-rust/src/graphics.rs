//! Shared EGL setup and GLES 2 compatibility. All GL calls stay on the owning activity thread.
pub(crate) mod modern;
use crate::{
    editor::{Action, Editor},
    mesh::{Bounds, Mesh, Shape, SHAPES},
    scene::{Node, COLORS, MAX},
    ui::{rgba, Atlas, Rect, Ui, UiVertex},
};
use glam::{Mat4, Vec2, Vec3};
use std::{
    ffi::{c_char, c_void, CString},
    mem::{self, size_of, size_of_val},
    ptr,
    sync::{Arc, Mutex, Weak},
};
type Handle = *mut c_void;
const NULL: Handle = ptr::null_mut();

#[link(name = "EGL")]
extern "C" {
    fn eglGetDisplay(display: Handle) -> Handle;
    fn eglInitialize(d: Handle, major: *mut i32, minor: *mut i32) -> u32;
    fn eglChooseConfig(
        d: Handle,
        attrs: *const i32,
        config: *mut Handle,
        len: i32,
        count: *mut i32,
    ) -> u32;
    fn eglCreateContext(d: Handle, config: Handle, share: Handle, attrs: *const i32) -> Handle;
    fn eglMakeCurrent(d: Handle, draw: Handle, read: Handle, ctx: Handle) -> u32;
    fn eglDestroyContext(d: Handle, ctx: Handle) -> u32;
    fn eglDestroySurface(d: Handle, s: Handle) -> u32;
    fn eglSwapBuffers(d: Handle, s: Handle) -> u32;
    #[cfg(target_os = "android")]
    fn eglSwapInterval(d: Handle, interval: i32) -> u32;
    fn eglQuerySurface(d: Handle, s: Handle, key: i32, val: *mut i32) -> u32;
    fn eglTerminate(d: Handle) -> u32;
    fn eglGetError() -> i32;
    #[cfg(target_os = "android")]
    fn eglGetConfigAttrib(d: Handle, config: Handle, attr: i32, v: *mut i32) -> u32;
    #[cfg(target_os = "android")]
    fn eglCreateWindowSurface(d: Handle, cfg: Handle, w: Handle, attrs: *const i32) -> Handle;
    #[cfg(not(target_os = "android"))]
    fn eglCreatePbufferSurface(d: Handle, cfg: Handle, attrs: *const i32) -> Handle;
}
#[cfg(target_os = "android")]
#[link(name = "android")]
extern "C" {
    fn ANativeWindow_setBuffersGeometry(
        window: Handle,
        width: i32,
        height: i32,
        format: i32,
    ) -> i32;
}

#[link(name = "GLESv2")]
extern "C" {
    fn glCreateShader(kind: u32) -> u32;
    fn glShaderSource(id: u32, count: i32, src: *const *const c_char, len: *const i32);
    fn glCompileShader(id: u32);
    fn glGetShaderiv(id: u32, p: u32, v: *mut i32);
    fn glGetShaderInfoLog(id: u32, len: i32, written: *mut i32, text: *mut c_char);
    fn glDeleteShader(id: u32);
    fn glCreateProgram() -> u32;
    fn glAttachShader(id: u32, shader: u32);
    fn glLinkProgram(id: u32);
    fn glGetProgramiv(id: u32, p: u32, v: *mut i32);
    fn glBindAttribLocation(id: u32, index: u32, name: *const c_char);
    fn glUseProgram(id: u32);
    fn glGetUniformLocation(id: u32, name: *const c_char) -> i32;
    fn glUniform1f(loc: i32, x: f32);
    fn glUniform2f(loc: i32, x: f32, y: f32);
    fn glUniform3f(loc: i32, x: f32, y: f32, z: f32);
    fn glUniform4fv(loc: i32, count: i32, p: *const f32);
    fn glUniformMatrix4fv(loc: i32, count: i32, transpose: u8, p: *const f32);
    fn glEnableVertexAttribArray(index: u32);
    fn glDisableVertexAttribArray(index: u32);
    fn glVertexAttrib1f(index: u32, value: f32);
    fn glVertexAttribPointer(
        index: u32,
        size: i32,
        kind: u32,
        normalized: u8,
        stride: i32,
        data: *const c_void,
    );
    fn glEnable(key: u32);
    fn glDisable(key: u32);
    fn glCullFace(side: u32);
    fn glBlendFunc(src: u32, dst: u32);
    fn glViewport(x: i32, y: i32, w: i32, h: i32);
    fn glClear(bits: u32);
    fn glClearColor(r: f32, g: f32, b: f32, a: f32);
    fn glGenTextures(n: i32, t: *mut u32);
    fn glBindTexture(target: u32, id: u32);
    fn glTexParameteri(target: u32, p: u32, v: i32);
    fn glTexImage2D(
        target: u32,
        level: i32,
        internal: i32,
        w: i32,
        h: i32,
        border: i32,
        fmt: u32,
        ty: u32,
        data: *const c_void,
    );
    fn glDrawArrays(mode: u32, start: i32, count: i32);
    fn glDrawElements(mode: u32, count: i32, kind: u32, ptr: *const c_void);
    #[cfg(not(target_os = "android"))]
    fn glReadPixels(x: i32, y: i32, w: i32, h: i32, fmt: u32, kind: u32, data: *mut c_void);
    fn glGenBuffers(n: i32, ids: *mut u32);
    fn glBindBuffer(target: u32, id: u32);
    fn glBufferData(target: u32, size: isize, data: *const c_void, usage: u32);
    fn glGetError() -> u32;
}

const MESH_V: &str = r#"
attribute vec3 a;
attribute vec3 b;
attribute float c;
uniform mat4 model, vp, normalMat;
varying mediump vec3 N, P;
varying mediump float protection;
void main(){
    vec4 w=model*vec4(a,1.);
    protection=c;
    P=w.xyz; N=(normalMat*vec4(b,0.)).xyz;
    gl_Position=vp*w;
}"#;
const MESH_F: &str = r#"
precision mediump float;
varying mediump vec3 N, P;
varying mediump float protection;
uniform vec3 eye;
uniform vec4 color;
uniform float gloss;
void main(){
    if(gloss<0.){gl_FragColor=color;return;}
    vec3 n=normalize(N);
    vec3 v=normalize(eye-P);
    if(dot(n,v)<0.) n=-n;
    vec3 l=normalize(vec3(-0.36,0.88,0.48));
    float d=max(0.,dot(n,l));
    float f=1.-clamp(dot(v,n),0.,1.);
    float edge=f*f*f;
    float h=pow(max(0.,dot(normalize(l+v),n)),mix(22.,76.,gloss));
    float rim=max(0.,dot(n,normalize(vec3(0.4,0.6,-1.))));
    vec3 diffuse=color.rgb*(vec3(0.43,0.48,0.60)+d*0.54+0.08*n.y);
    vec3 light=diffuse + vec3(0.38,0.58,0.88)*(0.19*rim+edge*0.4)+h*(0.13+gloss*0.67);
    light=mix(light,light*color.rgb+color.rgb*h*.4,color.a*.64);
    gl_FragColor=vec4(mix(light,vec3(.48,.20,.92)*(.65+.35*d),.9*protection),1.);
}"#;
const HUD_V: &str = r#"
attribute vec2 a,b;
attribute vec4 c;
uniform vec2 size;
varying mediump vec2 uv;
varying lowp vec4 tint;
void main(){
    uv=b;tint=c;
    gl_Position=vec4((a/size*2.-1.)*vec2(1.,-1.),0.,1.);
}"#;
const HUD_F: &str = r#"
precision mediump float;
varying mediump vec2 uv;
varying lowp vec4 tint;
uniform sampler2D atlas;
void main(){gl_FragColor=vec4(tint.rgb,tint.a*texture2D(atlas,uv).a);}"#;
const FLAT_V: &str = r#"
attribute vec3 a;
varying mediump vec2 q;
void main(){q=a.xy; gl_Position=vec4(a,1.);}"#;
const FLAT_F: &str = r#"
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying mediump vec2 q;
uniform float mode, pixel;
uniform vec3 sx,sy,sz,origin;
void main(){
    float g=clamp(q.y*.5+.5,0.,1.);
    vec3 bg=mix(vec3(.006,.075,.132),vec3(.003,.084,.144),g);
    bg+=vec3(.008,.139,.215)*(1.-min(dot(q,q)*.72,1.));
    gl_FragColor=vec4(bg,1.);
    if(mode<0.5) return;
    vec3 ray=sz+q.x*sx+q.y*sy;
    if(abs(ray.y)<0.001) return;
    float distanceOnRay=-origin.y/ray.y;
    if(distanceOnRay<0.04 || distanceOnRay>160.0) return;
    vec2 p=origin.xz+distanceOnRay*ray.xz;
    float d2=dot(p,p);
    if(d2>=324.) return;
    float fade=1.0-smoothstep(6.,18.,sqrt(d2));
    vec2 dx=sx.xz-ray.xz*(sx.y/ray.y);
    vec2 dy=sy.xz-ray.xz*(sy.y/ray.y);
    vec2 wide=max(vec2(.001),pixel*distanceOnRay*sqrt(dx*dx+dy*dy));
    vec2 gap=abs(fract(p*2.+.5)-.5)*.5;
    vec2 majorGap=abs(fract(p*.5+.5)-.5)*2.;
    vec2 lines=1.-smoothstep(vec2(0.),wide,gap);
    vec2 majors=1.-smoothstep(vec2(0.),wide,majorGap);
    vec2 axes=1.-smoothstep(vec2(0.),wide*1.45,abs(p));
    float alpha=(.135*max(lines.x,lines.y)+.11*max(majors.x,majors.y))*(1.-smoothstep(.07,.24,max(wide.x,wide.y)));
    vec3 tone=mix(vec3(.06,.68,.87),vec3(.27,.72,1.),axes.x);
    tone=mix(tone,vec3(.07,.53,.73),axes.y);
    gl_FragColor=vec4(mix(bg,tone,fade*max(alpha,.73*max(axes.x,axes.y))),1.);
}"#;

const SHADOW_V: &str = r#"
attribute vec2 a;
attribute vec3 b;
uniform mat4 vp;
varying mediump vec3 blob;
void main(){
    gl_Position=vp*vec4(a.x,0.,a.y,1.);
    blob=b;
}"#;
const SHADOW_F: &str = r#"
precision mediump float;
varying mediump vec3 blob;
void main(){
    float r=dot(blob.xy,blob.xy);
    gl_FragColor=vec4(.014,.024,.055,blob.z*max(0.,exp(-r*3.6)-.028));
}"#;

unsafe fn program(vertex: &str, fragment: &str) -> Result<u32, String> {
    let id = glCreateProgram();
    for (kind, src) in [(0x8b31, vertex), (0x8b30, fragment)] {
        let shader = glCreateShader(kind);
        let s = CString::new(src).unwrap();
        glShaderSource(shader, 1, &s.as_ptr(), ptr::null());
        glCompileShader(shader);
        let mut ok = 0;
        glGetShaderiv(shader, 0x8b81, &mut ok);
        if ok == 0 {
            let mut buf = [0u8; 1024];
            glGetShaderInfoLog(shader, 1024, ptr::null_mut(), buf.as_mut_ptr().cast());
            return Err(String::from_utf8_lossy(&buf).into_owned());
        }
        glAttachShader(id, shader);
        glDeleteShader(shader);
    }
    for (i, name) in ["a", "b", "c"].iter().enumerate() {
        glBindAttribLocation(id, i as u32, CString::new(*name).unwrap().as_ptr());
    }
    glLinkProgram(id);
    let mut linked = 0;
    glGetProgramiv(id, 0x8b82, &mut linked);
    if linked == 0 {
        return Err("shader link failed".into());
    }
    Ok(id)
}
unsafe fn loc(id: u32, key: &str) -> i32 {
    glGetUniformLocation(id, CString::new(key).unwrap().as_ptr())
}
unsafe fn matrix(location: i32, m: Mat4) {
    glUniformMatrix4fv(location, 1, 0, m.to_cols_array().as_ptr())
}

// Linked program locations never change within one EGL context.
struct Uniforms {
    shadow_vp: i32,
    mode: i32,
    pixel: i32,
    axes: [i32; 4],
    model: i32,
    vp: i32,
    normal: i32,
    eye: i32,
    color: i32,
    gloss: i32,
    size: i32,
}
impl Uniforms {
    unsafe fn new(flat: u32, mesh: u32, hud: u32, shadow: u32) -> Self {
        Self {
            shadow_vp: loc(shadow, "vp"),
            mode: loc(flat, "mode"),
            pixel: loc(flat, "pixel"),
            axes: ["sx", "sy", "sz", "origin"].map(|key| loc(flat, key)),
            model: loc(mesh, "model"),
            vp: loc(mesh, "vp"),
            normal: loc(mesh, "normalMat"),
            eye: loc(mesh, "eye"),
            color: loc(mesh, "color"),
            gloss: loc(mesh, "gloss"),
            size: loc(hud, "size"),
        }
    }
}

const ARRAY: u32 = 0x8892;
const ELEMENTS: u32 = 0x8893;
const STATIC: u32 = 0x88e4;
const DYNAMIC: u32 = 0x88e8;

// All slots belong to one non-shared context. Reuse the same GL names across
// edits and project changes. EGL destroys them with the context.
#[derive(Default)]
struct Geometry {
    buffers: [u32; 3],
    shape: Option<Shape>,
    source: Weak<Mesh>,
    indices: Weak<Vec<u16>>,
    failed: bool,
}
impl Geometry {
    unsafe fn bind(&mut self, n: &Node) -> *const c_void {
        let mesh = n.mesh();
        let same_shape = self.shape == Some(n.shape);
        // A weak reference cannot keep an old undo mesh alive. Arc::make_mut
        // dissociates it on edits, including edits to an otherwise unique arc.
        let changed = n
            .sculpt
            .as_ref()
            .is_some_and(|arc| self.source.as_ptr() != Arc::as_ptr(arc));
        if !self.failed && (!same_shape || changed) {
            if self.shape.is_none() {
                glGenBuffers(3, self.buffers.as_mut_ptr());
            }
            let usage = if n.sculpt.is_some() { DYNAMIC } else { STATIC };
            for (index, data) in [&mesh.points, &mesh.normals].into_iter().enumerate() {
                glBindBuffer(ARRAY, self.buffers[index]);
                glBufferData(
                    ARRAY,
                    size_of_val(data.as_slice()) as isize,
                    data.as_ptr().cast(),
                    usage,
                );
            }
            // A cut/undo can change the indices without changing the primitive.
            if !same_shape || self.indices.as_ptr() != Arc::as_ptr(&mesh.indices) {
                self.indices = Arc::downgrade(&mesh.indices);
                glBindBuffer(ELEMENTS, self.buffers[2]);
                glBufferData(
                    ELEMENTS,
                    size_of_val(mesh.indices.as_slice()) as isize,
                    mesh.indices.as_ptr().cast(),
                    STATIC,
                );
            }
            self.failed = glGetError() != 0 || self.buffers.contains(&0);
            self.source = n.sculpt.as_ref().map(Arc::downgrade).unwrap_or_default();
            self.shape = Some(n.shape);
        }
        // Retain the GLES 2 client array path on buffer allocation failure.
        for (index, data) in [&mesh.points, &mesh.normals].into_iter().enumerate() {
            glBindBuffer(ARRAY, if self.failed { 0 } else { self.buffers[index] });
            let offset = if self.failed {
                data.as_ptr().cast()
            } else {
                ptr::null()
            };
            glVertexAttribPointer(index as u32, 3, 0x1406, 0, size_of::<Vec3>() as i32, offset);
        }
        glBindBuffer(ELEMENTS, if self.failed { 0 } else { self.buffers[2] });
        if self.failed {
            mesh.indices.as_ptr().cast()
        } else {
            ptr::null()
        }
    }
}
const QUAD: [f32; 12] = [-1., -1., 0., 1., -1., 0., -1., 1., 0., 1., 1., 0.];

// All renderers in the process request EGL_DEFAULT_DISPLAY. Terminating
// the display for one context would invalidate other live surfaces.
static DISPLAY_USERS: Mutex<usize> = Mutex::new(0);
struct Context {
    display: Handle,
    surface: Handle,
    context: Handle,
}
impl Drop for Context {
    fn drop(&mut self) {
        unsafe {
            if self.display.is_null() {
                return;
            }
            eglMakeCurrent(self.display, NULL, NULL, NULL);
            if !self.context.is_null() {
                eglDestroyContext(self.display, self.context);
            }
            if !self.surface.is_null() {
                eglDestroySurface(self.display, self.surface);
            }
            let mut count = DISPLAY_USERS.lock().unwrap();
            *count -= 1;
            if *count == 0 {
                eglTerminate(self.display);
            }
        }
    }
}
impl Context {
    unsafe fn create(
        _window: Handle,
        _width: i32,
        _height: i32,
        msaa: bool,
        version: i32,
    ) -> Result<Self, String> {
        let mut count = DISPLAY_USERS.lock().unwrap();
        let d = eglGetDisplay(NULL);
        if d.is_null() || (*count == 0 && eglInitialize(d, ptr::null_mut(), ptr::null_mut()) == 0) {
            return Err("EGL unavailable".into());
        }
        *count += 1;
        drop(count);
        let mut ctx = Self {
            display: d,
            surface: NULL,
            context: NULL,
        };
        let ty = if cfg!(target_os = "android") { 4 } else { 1 };
        let mut config = NULL;
        for samples in [if msaa { 4 } else { 0 }, 0] {
            let attrs = [
                0x3033,
                ty,
                0x3040,
                if version == 3 { 0x40 } else { 4 },
                0x3024,
                8,
                0x3023,
                8,
                0x3022,
                8,
                0x3025,
                if version == 3 { 24 } else { 16 },
                0x3031,
                samples,
                0x3038,
            ];
            let mut n = 0;
            if eglChooseConfig(d, attrs.as_ptr(), &mut config, 1, &mut n) != 0 && n > 0 {
                break;
            }
            config = NULL;
        }
        if config.is_null() {
            return Err("no compatible EGL config".into());
        }
        #[cfg(target_os = "android")]
        {
            let mut visual = 0;
            if eglGetConfigAttrib(d, config, 0x302e, &mut visual) != 0 {
                ANativeWindow_setBuffersGeometry(_window, 0, 0, visual);
            }
            ctx.surface = eglCreateWindowSurface(d, config, _window, ptr::null());
        }
        #[cfg(not(target_os = "android"))]
        {
            ctx.surface = eglCreatePbufferSurface(
                d,
                config,
                [0x3057, _width, 0x3056, _height, 0x3038].as_ptr(),
            );
        }
        ctx.context = eglCreateContext(d, config, NULL, [0x3098, version, 0x3038].as_ptr());
        if ctx.surface.is_null()
            || ctx.context.is_null()
            || eglMakeCurrent(d, ctx.surface, ctx.surface, ctx.context) == 0
        {
            return Err(format!("EGL surface failed: {:#x}", eglGetError()));
        }
        #[cfg(target_os = "android")]
        eglSwapInterval(d, 1);
        Ok(ctx)
    }
}
pub struct Renderer {
    egl: Context,
    atlas: Atlas,
    flat: u32,
    shadow: u32,
    shadows: Vec<[f32; 5]>,
    mesh: u32,
    hud: u32,
    uniforms: Uniforms,
    primitives: [Geometry; SHAPES.len()],
    edits: [Geometry; MAX],
    vertices: Vec<UiVertex>,
    pub scale: f32,
    pub origin: Vec2,
    pub size: Vec2,
    pub hits: Vec<(Rect, Action)>,
}
impl Renderer {
    #[cfg(not(target_os = "android"))]
    pub fn offscreen(w: i32, h: i32) -> Result<Self, String> {
        unsafe { Self::new(NULL, w, h, false) }
    }
    // The caller owns a live ANativeWindow until after this Renderer is dropped.
    pub(crate) unsafe fn new(window: Handle, w: i32, h: i32, msaa: bool) -> Result<Self, String> {
        let egl = Context::create(window, w, h, msaa, 2)?;
        let flat = program(FLAT_V, FLAT_F)?;
        let shadow = program(SHADOW_V, SHADOW_F)?;
        let mesh = program(MESH_V, MESH_F)?;
        let hud = program(HUD_V, HUD_F)?;
        let mut atlas = Atlas::read();
        let mut tex = 0;
        glGenTextures(1, &mut tex);
        glBindTexture(0x0de1, tex);
        for param in [0x2800, 0x2801] {
            glTexParameteri(0x0de1, param, 0x2601)
        }
        for param in [0x2802, 0x2803] {
            glTexParameteri(0x0de1, param, 0x812f)
        }
        glTexImage2D(
            0x0de1,
            0,
            0x1906,
            atlas.w as i32,
            atlas.h as i32,
            0,
            0x1906,
            0x1401,
            atlas.pixels.as_ptr().cast(),
        );
        if tex == 0 || glGetError() != 0 {
            return Err("label texture upload failed".into());
        }
        // Only the label metadata is needed after glTexImage2D copies the pixels.
        atlas.pixels = Vec::new();
        glBlendFunc(0x0302, 0x0303);
        Ok(Self {
            egl,
            atlas,
            flat,
            shadow,
            shadows: Vec::with_capacity(MAX * 6),
            mesh,
            hud,
            uniforms: Uniforms::new(flat, mesh, hud, shadow),
            primitives: std::array::from_fn(|_| Geometry::default()),
            edits: std::array::from_fn(|_| Geometry::default()),
            vertices: Vec::with_capacity(8000),
            scale: 1.,
            size: Vec2::ONE,
            origin: Vec2::ZERO,
            hits: vec![],
        })
    }
    pub fn frame(&mut self, e: &Editor, content: Option<[i32; 4]>) -> bool {
        unsafe {
            let (mut w, mut h) = (0, 0);
            eglQuerySurface(self.egl.display, self.egl.surface, 0x3057, &mut w);
            eglQuerySurface(self.egl.display, self.egl.surface, 0x3056, &mut h);
            if w < 1 || h < 1 {
                return false;
            }
            let [l, t, r, b] = content
                .filter(|[l, t, r, b]| {
                    *l >= 0 && *t >= 0 && r - l > w / 2 && b - t > h / 2 && *r <= w && *b <= h
                })
                .unwrap_or([0, 0, w, h]);
            self.origin = Vec2::new(l as f32, t as f32);
            let px = Vec2::new((r - l) as f32, (b - t) as f32);
            self.scale = (px.y / 366.).min(px.x / 720.);
            self.size = px / self.scale;
            glViewport(l, h - b, r - l, b - t);
            glClearColor(0.05, 0.08, 0.12, 1.);
            glClear(0x4100);
            glEnableVertexAttribArray(0);
            glDisable(0x0b71);
            if !e.on_home() {
                let vp = e.scene.camera.vp(self.size);
                let time = e.time();
                self.floor(e, vp, time);
                glDisable(0x0be2);
                self.objects(e, vp, time);
            }
            glEnable(0x0be2);
            // The HUD and floor use client arrays, not mesh buffer offsets.
            glBindBuffer(ARRAY, 0);
            glBindBuffer(ELEMENTS, 0);
            let ui = Ui::reuse(
                e,
                self.size,
                &self.atlas,
                mem::take(&mut self.vertices),
                mem::take(&mut self.hits),
            );
            glDisable(0x0b71);
            glUseProgram(self.hud);
            glUniform2f(self.uniforms.size, self.size.x, self.size.y);
            let base = ui.vertices.as_ptr().cast::<u8>();
            for (i, (n, start, kind, normalized)) in
                [(2, 0, 0x1406, 0), (2, 8, 0x1403, 1), (4, 12, 0x1401, 1)]
                    .into_iter()
                    .enumerate()
            {
                glEnableVertexAttribArray(i as u32);
                glVertexAttribPointer(
                    i as u32,
                    n,
                    kind,
                    normalized,
                    size_of::<UiVertex>() as i32,
                    base.add(start).cast(),
                );
            }
            glDrawArrays(4, 0, ui.vertices.len() as i32);
            self.hits = ui.hits;
            self.vertices = ui.vertices;
            for i in 0..=2 {
                glDisableVertexAttribArray(i);
            }
            !cfg!(target_os = "android") || eglSwapBuffers(self.egl.display, self.egl.surface) != 0
        }
    }
    unsafe fn floor(&mut self, e: &Editor, vp: Mat4, time: Option<f32>) {
        let u = &self.uniforms;
        glDisable(0x0be2);
        glUseProgram(self.flat);
        glVertexAttribPointer(0, 3, 0x1406, 0, 0, QUAD.as_ptr().cast());
        // Keep the background and optional analytic grid in one opaque pass.
        glUniform1f(u.mode, if e.grid { 1. } else { 0. });
        if e.grid {
            let cam = e.scene.camera;
            let (x, y, z) = cam.basis();
            let slope = 0.39_f32.tan();
            let vectors = [
                x * slope * self.size.x / self.size.y,
                y * slope,
                -z,
                cam.eye(),
            ];
            for (location, v) in u.axes.into_iter().zip(vectors) {
                glUniform3f(location, v.x, v.y, v.z);
            }
            glUniform1f(u.pixel, 2.1 / (self.size.y * self.scale));
        }
        glDrawArrays(5, 0, 4);
        if !e.settings.cast_shadows() {
            return;
        }
        // One client array and one blended draw for all visible ground shadows.
        self.shadows.clear();
        for node in e.scene.nodes.iter().filter(|n| n.visible) {
            let pose = node.sampled(time);
            let yaw = Mat4::from_rotation_y(pose.rot.y);
            let (center, half) = node
                .mesh()
                .bounds
                .footprint(yaw.transpose() * pose.matrix());
            if half.y < 0.001 || center.y + half.y < 0. {
                continue;
            }
            let altitude = (center.y - half.y).max(0.);
            let strength = 0.62 / (1. + altitude);
            let p = yaw.transform_point3(center);
            let axis_x = yaw.x_axis * (2.4 * half.x.max(0.02));
            let axis_z = yaw.z_axis * (2.4 * half.z.max(0.02));
            let ground = Mat4::from_cols(
                axis_x,
                axis_z,
                Vec3::Y.extend(0.),
                Vec3::new(p.x, 0., p.z).extend(1.),
            );
            if !Bounds::QUAD.visible(vp * ground) {
                continue;
            }
            for (sx, sz) in [
                (-1., -1.),
                (1., -1.),
                (-1., 1.),
                (-1., 1.),
                (1., -1.),
                (1., 1.),
            ] {
                let pos = ground.w_axis + axis_x * sx + axis_z * sz;
                self.shadows.push([pos.x, pos.z, sx, sz, strength]);
            }
        }
        if self.shadows.is_empty() {
            return;
        }
        glEnable(0x0be2);
        glUseProgram(self.shadow);
        matrix(u.shadow_vp, vp);
        let base = self.shadows.as_ptr().cast::<f32>();
        let stride = size_of::<[f32; 5]>() as i32;
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(0, 2, 0x1406, 0, stride, base.cast());
        glVertexAttribPointer(1, 3, 0x1406, 0, stride, base.add(2).cast());
        glDrawArrays(4, 0, self.shadows.len() as i32);
        glDisableVertexAttribArray(1);
    }
    unsafe fn objects(&mut self, e: &Editor, vp: Mat4, time: Option<f32>) {
        let u = &self.uniforms;
        glUseProgram(self.mesh);
        glEnable(0x0b71);
        glEnableVertexAttribArray(1);
        let eye = e.scene.camera.eye();
        glUniform3f(u.eye, eye.x, eye.y, eye.z);
        matrix(u.vp, vp);
        let mut bound = None;
        let mut mask_bytes = Vec::new();
        glDisableVertexAttribArray(2);
        glVertexAttrib1f(2, 0.);
        let mut culling = false;
        for (i, n) in e.scene.nodes.iter().enumerate().filter(|(_, n)| n.visible) {
            let model = n.sampled(time).matrix();
            let selected = e.outline(i).is_some() && time.is_none();
            let outline = if selected {
                model * Mat4::from_scale(Vec3::splat(1.026))
            } else {
                model
            };
            let geo = n.mesh();
            let clip = vp * model;
            // A sculpted mesh can be asymmetric. Don't reject a visible outline.
            if !(geo.bounds.visible(clip) || selected && geo.bounds.visible(vp * outline)) {
                continue;
            }
            let indices = if n.sculpt.is_some() {
                bound = None;
                self.edits[i].bind(n)
            } else {
                match bound {
                    Some((shape, indices)) if shape == n.shape => indices,
                    _ => {
                        let indices = self.primitives[n.shape as usize].bind(n);
                        bound = Some((n.shape, indices));
                        indices
                    }
                }
            };
            let overlay = e.mask_overlay(i);
            if let Some(weights) = overlay {
                geo.render_mask(weights, &mut mask_bytes);
                glBindBuffer(ARRAY, 0);
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 1, 0x1401, 1, 1, mask_bytes.as_ptr().cast());
            }
            let count = geo.indices.len() as i32;
            matrix(u.normal, model.inverse().transpose());
            if selected {
                glEnable(0x0b44);
                glCullFace(0x0404);
                matrix(u.model, outline);
                glUniform1f(u.gloss, -1.);
                glUniform4fv(
                    u.color,
                    1,
                    rgba(e.outline(i).unwrap_or(0x64e2ff), 1.).as_ptr(),
                );
                glDrawElements(4, count, 0x1403, indices);
                glCullFace(0x0405);
                culling = true;
            }
            // All generated primitives except the plane are closed with outward
            // winding. Keep two-sided shading for sculpts and close-ups.
            let solid =
                n.sculpt.is_none() && n.shape != Shape::Plane && geo.bounds.beyond_near(clip);
            if solid != culling {
                if solid {
                    glEnable(0x0b44);
                } else {
                    glDisable(0x0b44);
                }
                culling = solid;
            }
            matrix(u.model, model);
            let [metal, rough] = n.material();
            glUniform4fv(
                u.color,
                1,
                rgba(COLORS[n.color], f32::from(metal) * 0.01).as_ptr(),
            );
            glUniform1f(u.gloss, 1. - f32::from(rough) * 0.01);
            glDrawElements(4, count, 0x1403, indices);
            if overlay.is_some() {
                glDisableVertexAttribArray(2);
                glVertexAttrib1f(2, 0.);
            }
        }
        glDisable(0x0b44);
    }
    #[cfg(not(target_os = "android"))]
    pub fn screenshot(&self, w: i32, h: i32) -> Vec<u8> {
        unsafe {
            let mut data = vec![0u8; (w * h * 4) as usize];
            glReadPixels(0, 0, w, h, 0x1908, 0x1401, data.as_mut_ptr().cast());
            assert_eq!(glGetError(), 0, "GL error");
            data
        }
    }
}
