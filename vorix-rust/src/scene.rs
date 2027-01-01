use crate::mesh::{Mesh, Shape};
use glam::{vec3, EulerRot, Mat4, Quat, Vec2, Vec3};
use serde::{Deserialize, Serialize};
use std::{io, path::Path, sync::Arc};
pub const MAX: usize = 40;
pub const COLORS: [u32; 14] = [
    0x62aaff, 0x38decb, 0x85dd94, 0xf5d36b, 0xff9160, 0xfb697b, 0xce83ff, 0x987efa, 0xe4ebf4,
    0x8ca3ba, 0x455470, 0x212a3c, 0x1558cc, 0xd78050,
];

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq)]
pub struct Pose {
    pub pos: Vec3,
    pub rot: Vec3,
    pub scale: Vec3,
}
impl Pose {
    pub fn matrix(self) -> Mat4 {
        Mat4::from_scale_rotation_translation(
            self.scale,
            Quat::from_euler(EulerRot::YXZ, self.rot.y, self.rot.x, self.rot.z),
            self.pos,
        )
    }
    fn valid(&self) -> bool {
        self.pos.is_finite()
            && self.pos.abs().max_element() <= 100.0
            && self.rot.is_finite()
            && self.rot.abs().max_element() <= 10000.0
            && self.scale.is_finite()
            && self.scale.min_element() >= 0.05
            && self.scale.max_element() <= 25.
    }
}

#[derive(Clone, Serialize, Deserialize)]
pub struct Node {
    pub shape: Shape,
    pub pose: Pose,
    pub color: usize,
    pub gloss: bool,
    /// Optional metal and roughness percentages. Old files keep both legacy presets.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub surface: Option<[u8; 2]>,
    pub visible: bool,
    pub keys: [Option<Pose>; 2],
    pub sculpt: Option<Arc<Mesh>>,
    // One protection value per editable point, independent of the material.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub mask: Option<Arc<Vec<u8>>>,
}

impl Node {
    pub fn title(&self) -> &'static str {
        if self.shape == Shape::Plane && self.sculpt.as_ref().is_some_and(|s| s.model.is_some()) {
            "الشبكة"
        } else {
            self.shape.title()
        }
    }
    pub fn new(shape: Shape, pos: Vec3, size: f32, color: usize) -> Self {
        Self {
            shape,
            color,
            pose: Pose {
                pos,
                rot: Vec3::ZERO,
                scale: Vec3::splat(size),
            },
            gloss: false,
            surface: None,
            visible: true,
            keys: [None, None],
            sculpt: None,
            mask: None,
        }
    }
    pub fn material(&self) -> [u8; 2] {
        self.surface
            .unwrap_or(if self.gloss { [35, 23] } else { [0, 72] })
    }
    // A nonnegative exact integer fits in one highp float. Keep the existing
    // push-constant layout and reserve -1 for the selection silhouette.
    pub fn material_key(&self) -> f32 {
        let [m, r] = self.material();
        128. * f32::from(m) + f32::from(r)
    }
    pub fn mesh(&self) -> &Mesh {
        self.sculpt
            .as_deref()
            .unwrap_or_else(|| self.shape.geometry())
    }
    pub fn sampled(&self, time: Option<f32>) -> Pose {
        if let (Some(t), [Some(a), Some(b)]) = (time, self.keys) {
            let t = t.clamp(0., 1.);
            let f = t * t * (3. - 2. * t);
            Pose {
                pos: a.pos.lerp(b.pos, f),
                rot: a.rot.lerp(b.rot, f),
                scale: a.scale.lerp(b.scale, f),
            }
        } else {
            self.pose
        }
    }
    fn world_bounds(&self) -> (Vec3, Vec3) {
        let model = self.pose.matrix();
        self.mesh()
            .points
            .iter()
            .map(|p| model.transform_point3(*p))
            .fold(
                (Vec3::splat(f32::INFINITY), Vec3::splat(f32::NEG_INFINITY)),
                |(lo, hi), v| (lo.min(v), hi.max(v)),
            )
    }
    pub fn rest(&mut self) {
        let low = self.world_bounds().0.y;
        self.pose.pos.y = (self.pose.pos.y - low).clamp(-100., 100.);
    }
}

#[derive(Clone, Copy, Serialize, Deserialize)]
pub struct Camera {
    pub yaw: f32,
    pub pitch: f32,
    pub dist: f32,
    pub target: Vec3,
}
impl Default for Camera {
    fn default() -> Self {
        Self {
            yaw: 0.55,
            pitch: 0.43,
            dist: 6.85,
            target: vec3(0., 0.75, 0.),
        }
    }
}
impl Camera {
    pub fn basis(self) -> (Vec3, Vec3, Vec3) {
        let rot = Quat::from_rotation_y(self.yaw) * Quat::from_rotation_x(-self.pitch);
        (rot * Vec3::X, rot * Vec3::Y, rot * Vec3::Z)
    }
    pub fn eye(self) -> Vec3 {
        self.target + self.basis().2 * self.dist
    }
    pub fn vp(self, size: Vec2) -> Mat4 {
        Mat4::perspective_rh_gl(0.78, size.x / size.y, 0.04, 250.)
            * Mat4::look_at_rh(self.eye(), self.target, Vec3::Y)
    }
    pub fn project(self, size: Vec2, p: Vec3) -> Option<Vec2> {
        let clip = self.vp(size) * p.extend(1.);
        if clip.w <= 0.04 {
            return None;
        }
        Some(
            ((clip.truncate().truncate() / clip.w) * Vec2::new(0.5, -0.5) + Vec2::splat(0.5))
                * size,
        )
    }
    pub fn ray(self, size: Vec2, screen: Vec2) -> Vec3 {
        let xy =
            (screen / size * 2. - Vec2::ONE) * Vec2::new(size.x / size.y, -1.) * 0.39_f32.tan();
        let (right, up, back) = self.basis();
        (right * xy.x + up * xy.y - back).normalize()
    }
    pub fn units(self, height: f32) -> f32 {
        2. * self.dist * 0.39_f32.tan() / height
    }
    pub fn pan(&mut self, delta: Vec2, height: f32) {
        let (right, up, _) = self.basis();
        self.target = (self.target + (up * delta.y - right * delta.x) * self.units(height))
            .clamp(Vec3::splat(-100.), Vec3::splat(100.));
    }
}

#[derive(Clone, Serialize, Deserialize, Default)]
pub struct Scene {
    pub nodes: Vec<Node>,
    pub selected: Option<usize>,
    pub camera: Camera,
}
impl Scene {
    pub fn demo() -> Self {
        let mut cube = Node::new(Shape::Cube, Vec3::ZERO, 1.62, 0);
        cube.pose.rot.y = -0.14;
        cube.rest();
        let mut ring = Node::new(Shape::Ring, vec3(-2.12, 0., 1.08), 1.2, 4);
        ring.pose.rot = vec3(1.18, 0.98, 0.);
        ring.gloss = true;
        ring.rest();
        let mut ball = Node::new(Shape::Sphere, vec3(2.0, 0., -1.05), 1.18, 8);
        ball.rest();
        Self {
            nodes: vec![cube, ring, ball],
            selected: Some(0),
            ..Self::default()
        }
    }
    pub fn active(&self) -> Option<&Node> {
        self.selected
            .and_then(|i| self.nodes.get(i))
            .filter(|n| n.visible)
    }
    pub fn active_mut(&mut self) -> Option<&mut Node> {
        self.selected
            .and_then(|i| self.nodes.get_mut(i))
            .filter(|n| n.visible)
    }
    pub fn pick(&self, size: Vec2, p: Vec2) -> Option<(usize, Vec3)> {
        self.pick_surface(size, p).map(|(i, point, _)| (i, point))
    }
    pub(crate) fn pick_surface(&self, size: Vec2, p: Vec2) -> Option<(usize, Vec3, [u16; 3])> {
        let dir = self.camera.ray(size, p);
        let origin = self.camera.eye();
        let mut hit = None;
        let mut near = f32::INFINITY;
        for (i, node) in self.nodes.iter().enumerate().filter(|(_, n)| n.visible) {
            let inv = node.pose.matrix().inverse();
            let (o, d) = (inv.transform_point3(origin), inv.transform_vector3(dir));
            if let Some((t, tri)) = node.mesh().surface_before(o, d, near) {
                if t < near {
                    hit = Some((i, o + d * t, tri));
                    near = t;
                }
            }
        }
        hit
    }
    /// Only on insert, find the nearest available position near the requested
    /// point using actual transformed geometry. Coplanar sheets need clearance,
    /// while a solid resting on top of the floor should stay on that floor.
    pub(crate) fn place(&self, node: &mut Node, preferred: Vec3) -> bool {
        const GAP: f32 = 0.06;
        const EPS: f32 = 1e-5;
        let (lo, hi) = node.world_bounds();
        let mut obstacles = Vec::new();
        let mut xs = vec![preferred.x, 0.];
        let mut zs = vec![preferred.z, 0.];
        for n in self.nodes.iter().filter(|n| n.visible) {
            let (min, max) = n.world_bounds();
            let coplanar = (min.y - lo.y).abs() <= EPS && (max.y - hi.y).abs() <= EPS;
            if !coplanar && (max.y <= lo.y + EPS || hi.y <= min.y + EPS) {
                continue;
            }
            obstacles.push((min, max));
            xs.extend([min.x - hi.x - GAP, max.x - lo.x + GAP]);
            zs.extend([min.z - hi.z - GAP, max.z - lo.z + GAP]);
        }
        let mut best = None;
        let mut distance = f32::INFINITY;
        for x in xs {
            for &z in &zs {
                let delta = vec3(x, 0., z);
                let cost = delta.distance_squared(preferred);
                if cost >= distance
                    || std::iter::once(&node.pose)
                        .chain(node.keys.iter().flatten())
                        .any(|p| (p.pos + delta).abs().max_element() > 100.)
                {
                    continue;
                }
                if obstacles.iter().any(|(min, max)| {
                    lo.x + x < max.x + GAP - EPS
                        && hi.x + x > min.x - GAP + EPS
                        && lo.z + z < max.z + GAP - EPS
                        && hi.z + z > min.z - GAP + EPS
                }) {
                    continue;
                }
                best = Some(delta);
                distance = cost;
            }
        }
        let Some(offset) = best else {
            return false;
        };
        for pose in std::iter::once(&mut node.pose).chain(node.keys.iter_mut().flatten()) {
            pose.pos += offset;
        }
        true
    }

    pub fn focus(&mut self) {
        if let Some(n) = self.active() {
            let p = n.pose;
            let radius = n
                .mesh()
                .points
                .iter()
                .map(|v| (*v * p.scale).length())
                .fold(0., f32::max);
            self.camera.dist = (radius * 4.1).clamp(1., 100.);
            self.camera.target = p.pos;
        } else {
            self.camera = Camera::default()
        }
    }
    pub fn obj(&self) -> String {
        let mut bytes = Vec::new();
        self.write_obj(&mut bytes).expect("in-memory OBJ");
        String::from_utf8(bytes).expect("OBJ is UTF-8")
    }
    /// Stream vertices and faces straight to a buffered destination on Android.
    pub fn write_obj(&self, mut text: impl io::Write) -> io::Result<()> {
        writeln!(text, "# VORIX Rust - Y up")?;
        let mut base = 1;
        for (i, node) in self.nodes.iter().enumerate().filter(|(_, n)| n.visible) {
            let model = node.pose.matrix();
            let mesh = node.mesh();
            writeln!(text, "o {:?}_{}", node.shape, i + 1)?;
            // Export welded corners, including new faces. The GPU duplicates
            // some positions solely to shade the two sides of a crease.
            let points = mesh.model.as_ref().map_or(&mesh.points, |c| &c.points);
            for p in points {
                let v = model.transform_point3(*p);
                writeln!(text, "v {:.6} {:.6} {:.6}", v.x, v.y, v.z)?;
            }
            if let Some(cage) = &mesh.model {
                for [a, b, c] in cage.faces.iter().flat_map(|f| f.tris()) {
                    writeln!(
                        text,
                        "f {} {} {}",
                        base + a as usize,
                        base + b as usize,
                        base + c as usize
                    )?;
                }
            } else {
                for t in mesh.indices.chunks_exact(3) {
                    writeln!(
                        text,
                        "f {} {} {}",
                        base + t[0] as usize,
                        base + t[1] as usize,
                        base + t[2] as usize
                    )?;
                }
            }
            base += points.len();
        }
        text.flush()
    }
    fn validate(&mut self, version: u32) -> Result<(), String> {
        let c = self.camera;
        if self.nodes.len() > MAX
            || self.selected.is_some_and(|i| i >= self.nodes.len())
            || !c.yaw.is_finite()
            || !(-1.51..=1.51).contains(&c.pitch)
            || !(1.0..=100.).contains(&c.dist)
            || !c.target.is_finite()
            || c.target.abs().max_element() > 100.
        {
            return Err("invalid scene".into());
        }
        if self.active().is_none() {
            self.selected = None;
        }
        for n in &mut self.nodes {
            if n.color >= COLORS.len()
                || n.surface.is_some_and(|s| s.iter().any(|&v| v > 100))
                || !n.pose.valid()
                || !n.keys.iter().flatten().all(Pose::valid)
            {
                return Err("invalid transform".into());
            }
            if let Some(s) = n.sculpt.take() {
                if let Some(control) = &s.model {
                    if version < 2 || !s.points.is_empty() {
                        return Err("unexpected control data".into());
                    }
                    n.sculpt = Some(Arc::new(control.mesh()?));
                    continue;
                }
                let base = n.shape.geometry();
                if s.points.len() != base.points.len()
                    || s.points
                        .iter()
                        .any(|p| !p.is_finite() || p.abs().max_element() > 4.)
                {
                    return Err("invalid mesh".into());
                }
                n.sculpt = Some(Arc::new(base.deformed(Arc::unwrap_or_clone(s).points)));
            }
        }
        for n in &self.nodes {
            if let Some(mask) = &n.mask {
                if version < 3 || mask.len() != n.mesh().coordinates().len() {
                    return Err("invalid sculpt mask".into());
                }
            }
        }
        Ok(())
    }
}

#[derive(Serialize, Deserialize)]
struct FileData<T = Scene> {
    version: u32,
    scene: T,
}
pub(crate) fn encode(scene: &Scene) -> io::Result<Vec<u8>> {
    let edited = scene
        .nodes
        .iter()
        .any(|n| n.sculpt.as_ref().is_some_and(|m| m.model.is_some()));
    Ok(serde_json::to_vec(&FileData {
        version: if scene.nodes.iter().any(|n| n.mask.is_some()) {
            3
        } else if edited {
            2
        } else {
            1
        },
        scene,
    })?)
}

pub(crate) fn decode(data: &[u8]) -> io::Result<Scene> {
    // Check the version even when the scene layout is not recognised.
    let mut state: FileData = match serde_json::from_slice(data) {
        Ok(s) => s,
        Err(e) => {
            #[derive(Deserialize)]
            struct Header {
                version: u32,
            }
            if serde_json::from_slice::<Header>(data).is_ok_and(|h| !matches!(h.version, 1..=3)) {
                return Err(io::Error::new(
                    io::ErrorKind::Unsupported,
                    "unsupported format",
                ));
            }
            return Err(io::Error::new(io::ErrorKind::InvalidData, e));
        }
    };
    if !matches!(state.version, 1..=3) {
        return Err(io::Error::new(
            io::ErrorKind::Unsupported,
            "unsupported format",
        ));
    }
    state
        .scene
        .validate(state.version)
        .map_err(|e| io::Error::new(io::ErrorKind::InvalidData, e))?;
    Ok(state.scene)
}
pub fn save(path: &Path, scene: &Scene) -> io::Result<()> {
    let mut revision = crate::storage::open(path)?
        .map(|p| p.revision)
        .unwrap_or_default();
    revision.commit(path, scene)
}
pub fn load(path: &Path) -> Result<Scene, String> {
    crate::storage::read(path)
        .and_then(|data| decode(&data))
        .map_err(|e| e.to_string())
}
