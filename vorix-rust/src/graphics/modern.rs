//! OpenGL ES 3 path. All resources are owned and released by the EGL context.
use super::*;
use crate::studio::{Driver, Frame, Instance, CAPACITY, UI_OFFSET};

#[cfg_attr(target_os = "android", link(name = "GLESv3"))]
extern "C" {
    fn glGetIntegerv(key: u32, v: *mut i32);
    fn glBindBufferBase(t: u32, index: u32, buffer: u32);
    fn glBufferSubData(t: u32, off: isize, len: isize, p: *const c_void);
    fn glUniform1i(loc: i32, x: i32);
    fn glGenFramebuffers(n: i32, f: *mut u32);
    fn glBindFramebuffer(t: u32, id: u32);
    fn glFramebufferTexture2D(t: u32, attach: u32, tgt: u32, tex: u32, level: i32);
    fn glCheckFramebufferStatus(t: u32) -> u32;
    fn glDrawBuffers(n: i32, bufs: *const u32);
    fn glReadBuffer(buf: u32);
    fn glActiveTexture(unit: u32);
}
const FBO: u32 = 0x8d40;
const UBO: u32 = 0x8a11;
const TEX: u32 = 0x0de1;
const FLOAT: u32 = 0x1406;
const SHORT: u32 = 0x1403;
const BYTE: u32 = 0x1401;

macro_rules! shader{
 ($defines:literal,$($path:literal),+)=>{concat!("#version 300 es\n",$defines,include_str!("../../shaders/common.glsl"),$(include_str!(concat!("../../shaders/",$path))),+)};
}

pub(crate) struct Gl {
    ctx: Context,
    h: i32,
    buffer: u32,
    uniforms: u32,
    depth: u32,
    resolution: i32,
    ground: u32,
    mesh: u32,
    hud: u32,
    shadow: u32,
    mesh_model: i32,
    paint: i32,
    shadow_model: i32,
}
unsafe fn texture(unit: u32, filter: i32) -> u32 {
    let mut name = 0;
    glGenTextures(1, &mut name);
    glActiveTexture(0x84c0 + unit);
    glBindTexture(TEX, name);
    for p in [0x2800, 0x2801] {
        glTexParameteri(TEX, p, filter)
    }
    for p in [0x2802, 0x2803] {
        glTexParameteri(TEX, p, 0x812f)
    }
    name
}
fn checked() -> Result<(), String> {
    let err = unsafe { glGetError() };
    if err == 0 {
        Ok(())
    } else {
        Err(format!("GLES3 error {err:#x}"))
    }
}
impl Gl {
    pub(crate) unsafe fn new(
        window: Handle,
        w: i32,
        h: i32,
        res: u32,
        a: &Atlas,
    ) -> Result<Self, String> {
        let ctx = Context::create(window, w, h, cfg!(target_os = "android") && res >= 1024, 3)?;
        let mut version = 0;
        glGetIntegerv(0x821b, &mut version);
        if version < 3 {
            return Err("GLES 3 unavailable".into());
        }
        let ground = program(
            shader!("", "ground.vert"),
            shader!("", "light.glsl", "ground.frag"),
        )?;
        let mesh = program(
            shader!("#define OBJECT\n", "mesh.vert"),
            shader!("", "light.glsl", "mesh.frag"),
        )?;
        let shadow = program(
            shader!("#define OBJECT\n#define DEPTH\n", "mesh.vert"),
            shader!("", "depth.frag"),
        )?;
        let hud = program(shader!("", "hud.vert"), shader!("", "hud.frag"))?;
        for p in [ground, mesh] {
            glUseProgram(p);
            glUniform1i(loc(p, "depthMap"), 1);
        }
        glUseProgram(hud);
        glUniform1i(loc(hud, "atlas"), 0);
        let mut ids = [0; 2];
        glGenBuffers(2, ids.as_mut_ptr());
        let [buffer, uniforms] = ids;
        glBindBuffer(ARRAY, buffer);
        glBufferData(ARRAY, CAPACITY as isize, ptr::null(), DYNAMIC);
        glBindBuffer(ELEMENTS, buffer);
        glBindBuffer(UBO, uniforms);
        glBufferData(UBO, 256, ptr::null(), DYNAMIC);
        glBindBufferBase(UBO, 0, uniforms);
        texture(0, 0x2601);
        glTexImage2D(
            TEX,
            0,
            0x8229,
            a.w as i32,
            a.h as i32,
            0,
            0x1903,
            BYTE,
            a.pixels.as_ptr().cast(),
        );
        let tex = texture(1, 0x2600);
        let resolution = res as i32;
        glTexImage2D(
            TEX,
            0,
            0x81a5,
            resolution,
            resolution,
            0,
            0x1902,
            SHORT,
            ptr::null(),
        );
        let mut depth = 0;
        glGenFramebuffers(1, &mut depth);
        glBindFramebuffer(FBO, depth);
        glFramebufferTexture2D(FBO, 0x8d00, TEX, tex, 0);
        glDrawBuffers(1, &0);
        glReadBuffer(0);
        if glCheckFramebufferStatus(FBO) != 0x8cd5 {
            return Err("shadow target unavailable".into());
        }
        glBindFramebuffer(FBO, 0);
        glBlendFunc(0x0302, 0x0303);
        checked()?;
        Ok(Self {
            ctx,
            h,
            buffer,
            uniforms,
            depth,
            resolution,
            ground,
            mesh,
            hud,
            shadow,
            mesh_model: loc(mesh, "model"),
            paint: loc(mesh, "paint"),
            shadow_model: loc(shadow, "model"),
        })
    }
    unsafe fn draw(&self, instance: &Instance, model: i32, count: i32, index: usize) {
        glUniformMatrix4fv(model, 1, 0, instance.model.as_ptr());
        glUniform4fv(self.paint, 1, instance.paint.as_ptr());
        glDrawElements(4, count, SHORT, index as *const c_void);
    }
    unsafe fn scene(&self, f: &Frame, depth: bool) {
        glEnable(0x0b71);
        glEnableVertexAttribArray(0);
        if depth {
            glUseProgram(self.shadow)
        } else {
            glUseProgram(self.mesh);
            glEnableVertexAttribArray(1);
        }
        for obj in &f.draws {
            if !depth && !obj.visible {
                continue;
            }
            let offset = obj.vertex_offset;
            let index = obj.index_offset;
            glVertexAttribPointer(0, 3, FLOAT, 0, 24, offset as *const c_void);
            if depth {
                glUniformMatrix4fv(self.shadow_model, 1, 0, obj.data.model.as_ptr());
                glDrawElements(4, obj.count as i32, SHORT, index as *const c_void);
                continue;
            }
            glVertexAttribPointer(1, 3, FLOAT, 0, 24, (offset + 12) as *const c_void);
            if let Some(outline) = obj.outline {
                glEnable(0x0b44);
                glCullFace(0x0404);
                self.draw(&outline, self.mesh_model, obj.count as i32, index);
            }
            if obj.solid {
                glEnable(0x0b44);
                glCullFace(0x0405)
            } else {
                glDisable(0x0b44)
            }
            self.draw(&obj.data, self.mesh_model, obj.count as i32, index);
        }
        glDisable(0x0b44);
        glDisable(0x0b71);
        glDisableVertexAttribArray(0);
        glDisableVertexAttribArray(1);
    }
}
impl Driver for Gl {
    fn begin(&mut self) -> Result<(i32, i32), String> {
        unsafe {
            let mut w = 0;
            eglQuerySurface(self.ctx.display, self.ctx.surface, 0x3057, &mut w);
            eglQuerySurface(self.ctx.display, self.ctx.surface, 0x3056, &mut self.h);
            glBindBuffer(ARRAY, self.buffer);
            Ok((w, self.h))
        }
    }
    fn resize(&mut self, bytes: usize) -> Result<(), String> {
        unsafe {
            glBindBuffer(ARRAY, self.buffer);
            glBufferData(ARRAY, bytes as isize, ptr::null(), DYNAMIC)
        }
        checked()
    }
    fn write(&mut self, offset: usize, data: &[u8]) {
        unsafe {
            glBufferSubData(
                ARRAY,
                offset as isize,
                data.len() as isize,
                data.as_ptr().cast(),
            );
        }
    }
    fn render(&mut self, f: &Frame) -> Result<(), String> {
        unsafe {
            glBindBuffer(UBO, self.uniforms);
            glBufferSubData(UBO, 0, 256, std::ptr::from_ref(&f.view).cast());
            glDisable(0x0be2);
            if f.refresh {
                glBindFramebuffer(FBO, self.depth);
                glViewport(0, 0, self.resolution, self.resolution);
                glClear(0x0100);
                if f.shadows {
                    self.scene(f, true)
                }
                glBindFramebuffer(FBO, 0);
            }
            let [x, y, w, h] = f.area;
            glViewport(x, self.h - y - h, w, h);
            glClearColor(0.05, 0.08, 0.12, 1.);
            glClear(0x4100);
            glUseProgram(self.ground);
            glDrawArrays(4, 0, 3);
            self.scene(f, false);
            glEnable(0x0be2);
            glUseProgram(self.hud);
            for (i, (n, off, kind, norm)) in [(2, 0, FLOAT, 0), (2, 8, SHORT, 1), (4, 12, BYTE, 1)]
                .into_iter()
                .enumerate()
            {
                glEnableVertexAttribArray(i as u32);
                glVertexAttribPointer(
                    i as u32,
                    n,
                    kind,
                    norm,
                    16,
                    (UI_OFFSET + off) as *const c_void,
                );
            }
            glDrawArrays(4, 0, f.count as i32);
            for i in 0..3 {
                glDisableVertexAttribArray(i)
            }
            checked()?;
            #[cfg(target_os = "android")]
            if eglSwapBuffers(self.ctx.display, self.ctx.surface) == 0 {
                return Err("GLES presentation failed".into());
            }
            Ok(())
        }
    }
    #[cfg(not(target_os = "android"))]
    fn pixels(&mut self) -> Result<Vec<u8>, String> {
        unsafe {
            let (w, h) = self.begin()?;
            let mut data = vec![0u8; (w * h * 4) as usize];
            glReadPixels(0, 0, w, h, 0x1908, BYTE, data.as_mut_ptr().cast());
            checked()?;
            for y in 0..h / 2 {
                let stride = w as usize * 4;
                let (top, bottom) = data.split_at_mut((h - 1 - y) as usize * stride);
                top[y as usize * stride..(y as usize + 1) * stride]
                    .swap_with_slice(&mut bottom[..stride]);
            }
            Ok(data)
        }
    }
}
