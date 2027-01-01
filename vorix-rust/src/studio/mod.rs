//! Shared GPU scene preparation for GLES 3 and Vulkan. Geometry is refreshed
//! per changed mesh. Camera motion never invalidates the light's depth map.
mod vulkan;

use crate::{
    display::Api,
    editor::{Action, Editor},
    graphics::modern::Gl,
    mesh::{Mesh, Shape, SHAPES},
    scene::{Node, COLORS, MAX},
    ui::{rgba, Atlas, Rect, Ui, UiVertex},
};
use glam::{vec2, vec3, Mat4, Vec2, Vec3};
use std::{
    ffi::c_void,
    mem::{self, size_of, size_of_val},
    sync::{Arc, Weak},
};

// Keep the HUD at a fixed offset. Pack only active meshes behind it, sharing
// geometry between duplicates. Initial storage also stages the Vulkan atlas.
const SLOTS: usize = MAX + SHAPES.len();
pub(crate) const UI_OFFSET: usize = 0;
const HUD_BYTES: usize = 1536 * 1024;
pub(crate) const CAPACITY: usize = 5 * 512 * 1024;

#[derive(Clone, Copy, Default)]
#[repr(C)]
pub(crate) struct View {
    pub vp: [f32; 16],
    pub light: [f32; 16],
    pub eye: [f32; 4],
    right: [f32; 4],
    up: [f32; 4],
    forward: [f32; 4],
    sun: [f32; 4],
    color: [f32; 4],
    flags: [f32; 4],
    screen: [f32; 4],
}
#[derive(Clone, Copy, Default)]
#[repr(C)]
pub(crate) struct Instance {
    pub model: [f32; 16],
    pub paint: [f32; 4],
}

// These repr(C) layouts contain no uninitialised padding. Only these types and
// their primitive arrays may be copied to GPU buffers as bytes.
const _: () =
    assert!(size_of::<View>() == 256 && size_of::<Instance>() == 80 && size_of::<UiVertex>() == 16);
pub(crate) unsafe fn bytes<T>(a: &[T]) -> &[u8] {
    std::slice::from_raw_parts(a.as_ptr().cast(), size_of_val(a))
}
pub(crate) struct Draw {
    pub vertex_offset: usize,
    pub index_offset: usize,
    pub count: u32,
    pub visible: bool,
    pub solid: bool,
    pub data: Instance,
    pub outline: Option<Instance>,
}
pub(crate) struct Frame {
    pub area: [i32; 4],
    pub view: View,
    pub draws: Vec<Draw>,
    pub count: u32,
    pub refresh: bool,
    pub shadows: bool,
}
pub(crate) trait Driver {
    fn begin(&mut self) -> Result<(i32, i32), String>;
    fn resize(&mut self, bytes: usize) -> Result<(), String>;
    fn write(&mut self, offset: usize, data: &[u8]);
    fn render(&mut self, frame: &Frame) -> Result<(), String>;
    #[cfg(not(target_os = "android"))]
    fn pixels(&mut self) -> Result<Vec<u8>, String>;
}

#[derive(Default)]
struct Slot {
    offset: usize,
    shape: Option<Shape>,
    source: Option<Weak<Mesh>>,
    mask: Option<Weak<Vec<u8>>>,
    indices: Weak<Vec<u16>>,
}
pub struct Studio {
    driver: Box<dyn Driver>,
    atlas: Atlas,
    frame: Frame,
    slots: [Slot; SLOTS],
    capacity: usize,
    staging: Vec<[f32; 7]>,
    mask_bytes: Vec<u8>,
    vertices: Vec<UiVertex>,
    signature: [Option<(usize, [f32; 16])>; MAX],
    pub origin: Vec2,
    pub scale: f32,
    pub size: Vec2,
    pub hits: Vec<(Rect, Action)>,
    pub api: Api,
    pub resolution: u32,
    pub shadow_passes: u64,
}

impl Studio {
    #[cfg(not(target_os = "android"))]
    pub fn offscreen(api: Api, w: i32, h: i32, resolution: u32) -> Result<Self, String> {
        unsafe { Self::new(std::ptr::null_mut(), w, h, api, resolution) }
    }
    // A native window is borrowed exclusively until the driver is dropped.
    pub(crate) unsafe fn new(
        window: *mut c_void,
        w: i32,
        h: i32,
        api: Api,
        resolution: u32,
    ) -> Result<Self, String> {
        if w < 1 || h < 1 || ![1, 512, 1024, 2048].contains(&resolution) {
            return Err("invalid viewport".into());
        }
        let mut atlas = Atlas::read();
        let driver: Box<dyn Driver> = match api {
            Api::Gl3 => Box::new(Gl::new(window, w, h, resolution, &atlas)?),
            Api::Vulkan => Box::new(vulkan::Device::new(window, w, h, resolution, &atlas)?),
            _ => return Err("expected modern driver".into()),
        };
        atlas.pixels = Vec::new();
        Ok(Self {
            driver,
            atlas,
            frame: Frame {
                area: [0; 4],
                view: View::default(),
                draws: Vec::with_capacity(MAX),
                count: 0,
                refresh: true,
                shadows: false,
            },
            slots: std::array::from_fn(|_| Slot::default()),
            capacity: CAPACITY,
            staging: Vec::with_capacity(1024),
            mask_bytes: Vec::new(),
            vertices: Vec::with_capacity(8000),
            signature: [None; MAX],
            origin: Vec2::ZERO,
            scale: 1.,
            size: Vec2::ONE,
            hits: Vec::new(),
            api,
            resolution,
            shadow_passes: 0,
        })
    }
    fn upload(
        &mut self,
        slot: usize,
        offset: usize,
        node: &Node,
        mask: Option<&Arc<Vec<u8>>>,
    ) -> Result<bool, String> {
        let prev = &mut self.slots[slot];
        let topology = prev.offset != offset
            || prev.shape != Some(node.shape)
            || prev.indices.as_ptr() != Arc::as_ptr(&node.mesh().indices);
        let geometry = topology
            || prev.source.as_ref().map(Weak::as_ptr) != node.sculpt.as_ref().map(Arc::as_ptr);
        if !geometry && prev.mask.as_ref().map(Weak::as_ptr) == mask.map(Arc::as_ptr) {
            return Ok(false);
        }
        let geo = node.mesh();
        if geo.points.len() > crate::model::DRAW_POINTS
            || geo.indices.len() > crate::model::MAX_INDICES
            || geo.normals.len() != geo.points.len()
        {
            return Err("unsupported mesh".into());
        }
        prev.offset = offset;
        self.staging.clear();
        self.mask_bytes.clear();
        if let Some(weights) = mask {
            geo.render_mask(weights, &mut self.mask_bytes);
        }
        self.staging.extend(
            geo.points
                .iter()
                .zip(&geo.normals)
                .enumerate()
                .map(|(i, (p, n))| {
                    let protection = self.mask_bytes.get(i).copied().unwrap_or(0);
                    [p.x, p.y, p.z, n.x, n.y, n.z, f32::from(protection) / 255.]
                }),
        );
        self.driver.write(offset, unsafe { bytes(&self.staging) });
        if topology {
            prev.indices = Arc::downgrade(&geo.indices);
            self.driver
                .write(offset + geo.points.len() * size_of::<[f32; 7]>(), unsafe {
                    bytes(&geo.indices[..])
                });
        }
        prev.shape = Some(node.shape);
        prev.source = node.sculpt.as_ref().map(Arc::downgrade);
        prev.mask = mask.map(Arc::downgrade);
        Ok(geometry)
    }
    pub fn frame(&mut self, e: &Editor, content: Option<[i32; 4]>) -> Result<(), String> {
        let (w, h) = self.driver.begin()?;
        if w <= 0 || h <= 0 {
            return Err("surface unavailable".into());
        }
        let [l, t, r, b] = content
            .filter(|[l, t, r, b]| {
                *l >= 0 && *t >= 0 && r - l > w / 2 && b - t > h / 2 && *r <= w && *b <= h
            })
            .unwrap_or([0, 0, w, h]);
        self.origin = vec2(l as f32, t as f32);
        let pixels = vec2((r - l) as f32, (b - t) as f32);
        self.scale = (pixels.y / 366.).min(pixels.x / 720.);
        self.size = pixels / self.scale;
        self.frame.area = [l, t, r - l, b - t];
        let cam = e.scene.camera;
        let vp = cam.vp(self.size);
        let time = e.time();
        let (sun, key) = match e.display.lighting {
            1 => (vec3(0.82, 0.64, 0.38), [1.32, 0.79, 0.46, 1.56]),
            2 => (vec3(-0.65, 0.72, -0.48), [0.51, 0.83, 1.32, 1.64]),
            _ => (vec3(-0.48, 0.92, 0.52), [1.04, 0.99, 0.95, 1.41]),
        };
        let sun = sun.normalize();
        let shadows = !e.on_home() && e.settings.cast_shadows() && self.resolution > 1;
        let mut changed = self.shadow_passes == 0 || shadows != self.frame.shadows;
        self.frame.shadows = shadows;
        self.frame.draws.clear();
        // A changed layout invalidates only the slots whose offsets moved.
        let mut layout = [(0usize, 0usize); MAX];
        let mut offsets = [0; SLOTS];
        let mut used = HUD_BYTES;
        for (i, node) in e
            .scene
            .nodes
            .iter()
            .take(MAX)
            .enumerate()
            .filter(|(_, n)| !e.on_home() && n.visible)
        {
            // Only the selected instance can draw its mask. A duplicate
            // sharing the mesh must not inherit the selection's overlay.
            let slot = if e.mask_overlay(i).is_some() {
                SHAPES.len() + i
            } else if let Some(source) = &node.sculpt {
                let shared = e.scene.nodes[..i].iter().enumerate().position(|(j, n)| {
                    n.visible
                        && e.mask_overlay(j).is_none()
                        && n.sculpt.as_ref().is_some_and(|m| Arc::ptr_eq(source, m))
                });
                SHAPES.len() + shared.unwrap_or(i)
            } else {
                node.shape as usize
            };
            if offsets[slot] == 0 {
                let m = node.mesh();
                offsets[slot] = used;
                used += (m.points.len() * size_of::<[f32; 7]>() + m.indices.len() * 2)
                    .next_multiple_of(16);
            }
            layout[i] = (slot, offsets[slot]);
        }
        if used > self.capacity
            || (self.capacity > CAPACITY && used <= CAPACITY && used < self.capacity / 2)
        {
            let bytes = used.next_multiple_of(512 * 1024).max(CAPACITY);
            self.driver.resize(bytes)?;
            self.capacity = bytes;
            self.slots = std::array::from_fn(|_| Slot::default());
            changed = true;
        }
        let mut now = [None; MAX];
        let mut resident = [false; SLOTS];
        let mut low = Vec3::splat(f32::INFINITY);
        let mut high = -low;
        for (i, node) in e
            .scene
            .nodes
            .iter()
            .enumerate()
            .take(MAX)
            .filter(|(_, n)| !e.on_home() && n.visible)
        {
            let model = node.sampled(time).matrix();
            let (slot, offset) = layout[i];
            let mesh = node.mesh();
            let clip = vp * model;
            let selected = e.outline(i).is_some() && time.is_none();
            let outline = selected.then(|| model * Mat4::from_scale(Vec3::splat(1.026)));
            let visible =
                mesh.bounds.visible(clip) || outline.is_some_and(|o| mesh.bounds.visible(vp * o));
            if !shadows && !visible {
                continue;
            }
            changed |= self.upload(slot, offset, node, e.mask_overlay(i))?;
            resident[slot] = true;
            let transform = model.to_cols_array();
            now[i] = Some((slot, transform));
            let (center, half) = mesh.bounds.footprint(model);
            low = low.min(center - half);
            high = high.max(center + half);
            let data = Instance {
                model: transform,
                paint: rgba(COLORS[node.color], if node.gloss { 1. } else { 0. }),
            };
            self.frame.draws.push(Draw {
                vertex_offset: offset,
                index_offset: offset + mesh.points.len() * size_of::<[f32; 7]>(),
                count: mesh.indices.len() as u32,
                visible,
                solid: node.sculpt.is_none()
                    && node.shape != Shape::Plane
                    && mesh.bounds.beyond_near(clip),
                data,
                outline: outline.map(|m| Instance {
                    model: m.to_cols_array(),
                    paint: rgba(e.outline(i).unwrap_or(0x64e2ff), -1.),
                }),
            });
        }
        // An absent slot can share its former byte range with a different
        // mesh. Undo may restore it to the same offset with the same Arc.
        for (slot, active) in self.slots.iter_mut().zip(resident) {
            if !active {
                slot.offset = 0;
            }
        }
        let light = if self.frame.draws.is_empty() {
            Mat4::IDENTITY
        } else {
            let center = (high + low) * 0.5;
            let radius = ((high - low).length() * 0.54).max(0.2);
            Mat4::orthographic_rh_gl(-radius, radius, -radius, radius, 0.01, radius * 4. + 0.1)
                * Mat4::look_at_rh(center + sun * (radius * 2. + 0.05), center, Vec3::Y)
        };
        self.frame.refresh = self.shadow_passes == 0
            || shadows
                && (changed
                    || self.signature != now
                    || light.to_cols_array() != self.frame.view.light);
        self.signature = now;
        let (x, y, z) = cam.basis();
        let slope = 0.39_f32.tan();
        self.frame.view = View {
            vp: vp.to_cols_array(),
            light: light.to_cols_array(),
            eye: cam.eye().extend(1.).to_array(),
            right: (x * slope * self.size.x / self.size.y)
                .extend(0.)
                .to_array(),
            up: (y * slope).extend(0.).to_array(),
            forward: (-z).extend(0.).to_array(),
            sun: sun.extend(1. / self.resolution as f32).to_array(),
            color: key,
            flags: [
                shadows as u8 as f32,
                e.display.quality as f32,
                (e.display.reflections && !e.settings.saver) as u8 as f32,
                e.grid as u8 as f32,
            ],
            screen: [self.size.x, self.size.y, pixels.x, pixels.y],
        };
        let ui = Ui::reuse(
            e,
            self.size,
            &self.atlas,
            mem::take(&mut self.vertices),
            mem::take(&mut self.hits),
        );
        let hud = unsafe { bytes(&ui.vertices) };
        if hud.len() > HUD_BYTES {
            return Err("HUD exceeds buffer".into());
        }
        self.driver.write(UI_OFFSET, hud);
        self.frame.count = ui.vertices.len() as u32;
        self.hits = ui.hits;
        self.vertices = ui.vertices;
        self.driver.render(&self.frame)?;
        if self.frame.refresh {
            self.shadow_passes += 1;
        }
        Ok(())
    }
    #[cfg(not(target_os = "android"))]
    pub fn screenshot(&mut self) -> Result<Vec<u8>, String> {
        self.driver.pixels()
    }
}
