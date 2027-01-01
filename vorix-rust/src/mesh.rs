use crate::model::{Cage, Face};
use glam::{vec3, Mat4, Vec3};
use serde::{Deserialize, Serialize};
use std::f32::consts::{PI, TAU};
use std::sync::{Arc, OnceLock};

#[derive(Clone, Copy, Debug, PartialEq, Eq, Deserialize, Serialize)]
pub enum Shape {
    Cube,
    Sphere,
    Cylinder,
    Cone,
    Ring,
    Plane,
    Pyramid,
    Capsule,
}
pub const SHAPES: [Shape; 8] = [
    Shape::Cube,
    Shape::Sphere,
    Shape::Cylinder,
    Shape::Cone,
    Shape::Ring,
    Shape::Plane,
    Shape::Pyramid,
    Shape::Capsule,
];

impl Shape {
    pub fn title(self) -> &'static str {
        [
            "مكعب",
            "كرة",
            "أسطوانة",
            "مخروط",
            "حلقة",
            "سطح",
            "هرم",
            "كبسولة",
        ][self as usize]
    }
    pub fn geometry(self) -> &'static Mesh {
        static BASE: [OnceLock<Mesh>; SHAPES.len()] = [const { OnceLock::new() }; SHAPES.len()];
        BASE[self as usize].get_or_init(|| generate(self, false))
    }
}

/// Object-space bounds, refreshed only when geometry changes. The small pad
/// keeps flat surfaces, grazing rays and clipped edges in the precise test.
#[derive(Clone, Copy, Default)]
pub(crate) struct Bounds {
    min: Vec3,
    max: Vec3,
}
impl Bounds {
    fn from_points(points: &[Vec3]) -> Self {
        let mut min = Vec3::splat(f32::INFINITY);
        let mut max = -min;
        for &p in points {
            min = min.min(p);
            max = max.max(p);
        }
        let pad = Vec3::splat(1e-4);
        Self {
            min: min - pad,
            max: max + pad,
        }
    }

    fn hit(self, o: Vec3, d: Vec3, mut far: f32) -> bool {
        let mut near = 0.0f32;
        for axis in 0..3 {
            let lo = self.min[axis] - o[axis];
            let hi = self.max[axis] - o[axis];
            if d[axis] == 0. {
                if lo > 0. || hi < 0. {
                    return false;
                }
                continue;
            }
            let a = lo / d[axis];
            let b = hi / d[axis];
            near = near.max(a.min(b));
            far = far.min(a.max(b));
            if near > far {
                return false;
            }
        }
        true
    }

    /// Reject only when the entire box lies outside the same GL clip plane.
    /// A separate test is needed for the shadow on the ground.
    pub(crate) fn visible(self, clip: Mat4) -> bool {
        let center = (self.min + self.max) * 0.5;
        let half = (self.max - self.min) * 0.5;
        let w = clip.row(3);
        for i in 0..3 {
            let axis = clip.row(i);
            for plane in [w + axis, w - axis] {
                let n = plane.truncate();
                if n.dot(center) + plane.w + n.abs().dot(half) < -1e-4 {
                    return false;
                }
            }
        }
        true
    }

    /// Closed surfaces can expose their inner faces when clipped by the near
    /// plane (z = -w). Only cull back faces when the whole box clears it.
    pub(crate) fn beyond_near(self, clip: Mat4) -> bool {
        let near = clip.row(3) + clip.row(2);
        let n = near.truncate();
        let center = (self.min + self.max) * 0.5;
        let half = (self.max - self.min) * 0.5;
        n.dot(center) + near.w - n.abs().dot(half) > 1e-4
    }

    // The caller removes yaw so shadows follow the object's rotation on the
    // ground. The box also accounts for non-uniform scale and sculpt edits.
    pub(crate) fn footprint(self, transform: Mat4) -> (Vec3, Vec3) {
        let half = (self.max - self.min) * 0.5;
        let size = transform.x_axis.truncate().abs() * half.x
            + transform.y_axis.truncate().abs() * half.y
            + transform.z_axis.truncate().abs() * half.z;
        (
            transform.transform_point3((self.min + self.max) * 0.5),
            size,
        )
    }

    pub(crate) const QUAD: Self = Self {
        min: Vec3::new(-1., -1., 0.),
        max: Vec3::new(1., 1., 0.),
    };
}

#[derive(Clone, Default, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Mesh {
    #[serde(default)]
    pub points: Vec<Vec3>,
    #[serde(default)]
    pub(crate) model: Option<Arc<Cage>>,
    #[serde(skip)]
    pub(crate) cells: Arc<Vec<Face>>,
    #[serde(skip)]
    pub indices: Arc<Vec<u16>>,
    #[serde(skip)]
    pub(crate) bounds: Bounds,
    #[serde(skip)]
    pub normals: Vec<Vec3>,
}
// Render vertices on hard edges are split. Only write the compact, welded
// control mesh, or just the points for legacy sculpted primitives.
impl Serialize for Mesh {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeStruct;
        let mut state = serializer.serialize_struct("Mesh", 1)?;
        match &self.model {
            Some(control) => state.serialize_field("model", control)?,
            None => state.serialize_field("points", &self.points)?,
        }
        state.end()
    }
}
impl Mesh {
    // Record the patch cells before the drawing API splits them into triangles.
    // Pole rows use only the surviving triangle.
    fn quad(&mut self, a: usize, b: usize, c: usize, d: usize) {
        let start = self.indices.len();
        self.tri(a, b, c);
        self.tri(a, c, d);
        let face = match &self.indices[start..] {
            [a, b, c] => Face::triangle(*a, *b, *c),
            [a, b, c, _, _, d] => Face([*a, *b, *c, *d]),
            _ => return,
        };
        Arc::make_mut(&mut self.cells).push(face);
    }
    fn tri(&mut self, a: usize, b: usize, c: usize) {
        let p = &self.points;
        if (p[b] - p[a]).cross(p[c] - p[a]).length_squared() > 1e-14 {
            Arc::make_mut(&mut self.indices).extend([a as u16, b as u16, c as u16]);
        }
    }
    // Independent strips keep sharp creases at caps and cube edges.
    fn patch(&mut self, w: usize, h: usize, f: impl Fn(f32, f32) -> Vec3) {
        let base = self.points.len();
        for j in 0..=h {
            for i in 0..=w {
                self.points
                    .push(f(i as f32 / w as f32, j as f32 / h as f32));
                if i > 0 && j > 0 {
                    let a = base + (j - 1) * (w + 1) + i - 1;
                    self.quad(a, a + 1, a + w + 2, a + w + 1);
                }
            }
        }
    }
    fn revolve(&mut self, steps: usize, rows: usize, profile: impl Fn(f32) -> (f32, f32)) {
        let mut ids = Vec::<Vec<usize>>::new();
        for j in 0..=rows {
            let (r, y) = profile(j as f32 / rows as f32);
            let mut row = Vec::new();
            for i in 0..steps {
                if i > 0 && r.abs() < 0.00001 {
                    row.push(row[0]);
                    continue;
                }
                row.push(self.points.len());
                let (s, c) = (TAU * i as f32 / steps as f32).sin_cos();
                self.points.push(vec3(s * r, y, c * r));
            }
            if let Some(last) = ids.last() {
                for i in 0..steps {
                    let k = (i + 1) % steps;
                    self.quad(last[i], last[k], row[k], row[i]);
                }
            }
            ids.push(row);
        }
    }
    pub(crate) fn recalc(&mut self) {
        self.bounds = Bounds::from_points(&self.points);
        self.normals.clear();
        self.normals.resize(self.points.len(), Vec3::ZERO);
        for t in self.indices.chunks_exact(3) {
            let a = self.points[t[0] as usize];
            let n = (self.points[t[1] as usize] - a).cross(self.points[t[2] as usize] - a);
            for &i in t {
                self.normals[i as usize] += n
            }
        }
        for n in &mut self.normals {
            *n = n.try_normalize().unwrap_or(Vec3::Y);
        }
    }
    pub fn deformed(&self, points: Vec<Vec3>) -> Self {
        let mut changed = Self {
            points,
            indices: self.indices.clone(),
            cells: self.cells.clone(),
            ..Self::default()
        };
        changed.recalc();
        changed
    }
    /// The serialized coordinates are the control vertices for edited models,
    /// or the original, strip-split vertices for older primitive sculpts.
    pub(crate) fn coordinates(&self) -> &[Vec3] {
        self.model.as_ref().map_or(&self.points, |c| &c.points)
    }
    // Flat faces have a separate render vertex per corner. Both renderer
    // paths must use the same ordering as the editable control mesh.
    pub(crate) fn render_mask(&self, mask: &[u8], out: &mut Vec<u8>) {
        out.clear();
        if let Some(c) = self.model.as_ref().filter(|c| !c.smooth) {
            out.extend(
                c.faces
                    .iter()
                    .flat_map(|f| f.ids())
                    .map(|&i| mask[i as usize]),
            );
        } else {
            out.extend_from_slice(mask);
        }
        debug_assert_eq!(out.len(), self.points.len());
    }
    // Topology is unchanged for a brush stroke. Validate only moving data
    // before touching either the history or the renderer's weak cache key.
    pub(crate) fn valid_sculpt(&self, points: &[Vec3]) -> bool {
        if points.len() != self.coordinates().len()
            || points
                .iter()
                .any(|p| !p.is_finite() || p.abs().max_element() > 4.)
        {
            return false;
        }
        let valid = |[a, b, c]: [u16; 3]| {
            let [i, j, k] = [a, b, c].map(usize::from);
            let old = self.coordinates();
            if points[i] == old[i] && points[j] == old[j] && points[k] == old[k] {
                return true;
            }
            let normal = |v: &[Vec3]| (v[j] - v[i]).cross(v[k] - v[i]);
            let before = normal(old);
            let after = normal(points);
            after.dot(before) > 0. && after.length_squared() > 1e-20
        };
        match &self.model {
            Some(c) => c.faces.iter().flat_map(|f| f.tris()).all(valid),
            None => self
                .indices
                .chunks_exact(3)
                .all(|v| valid([v[0], v[1], v[2]])),
        }
    }
    pub(crate) fn set_sculpt(&mut self, points: &[Vec3]) {
        debug_assert!(self.valid_sculpt(points));
        if let Some(cage) = &mut self.model {
            let cage = Arc::make_mut(cage);
            cage.points.copy_from_slice(points);
            if !cage.smooth {
                for (id, point) in cage
                    .faces
                    .iter()
                    .flat_map(|f| f.ids())
                    .zip(&mut self.points)
                {
                    *point = points[*id as usize];
                }
                self.recalc();
                return;
            }
        }
        self.points.copy_from_slice(points);
        self.recalc();
    }
    #[cfg(test)]
    pub(crate) fn displace(&mut self, hit: Vec3, radius: f32, dir: Vec3, strength: f32) {
        let mut next = self.coordinates().to_vec();
        for p in &mut next {
            let w = (1. - p.distance(hit) / radius).clamp(0., 1.);
            *p += dir * (strength * w * w * (3. - 2. * w));
        }
        if self.valid_sculpt(&next) {
            self.set_sculpt(&next);
        }
    }

    // Ray parameter remains in world units because local direction is not renormalized.
    pub fn intersect(&self, origin: Vec3, direction: Vec3) -> Option<f32> {
        self.intersect_before(origin, direction, f32::INFINITY)
    }
    pub(crate) fn intersect_before(&self, origin: Vec3, direction: Vec3, far: f32) -> Option<f32> {
        self.surface_before(origin, direction, far).map(|s| s.0)
    }
    pub(crate) fn surface_before(
        &self,
        origin: Vec3,
        direction: Vec3,
        far: f32,
    ) -> Option<(f32, [u16; 3])> {
        if !self.bounds.hit(origin, direction, far) {
            return None;
        }
        self.surface(origin, direction)
    }
    #[cfg(test)]
    pub(crate) fn triangles(&self, origin: Vec3, direction: Vec3) -> Option<f32> {
        self.surface(origin, direction).map(|s| s.0)
    }
    fn surface(&self, origin: Vec3, direction: Vec3) -> Option<(f32, [u16; 3])> {
        let mut nearest = f32::INFINITY;
        let mut face = [0; 3];
        for t in self.indices.chunks_exact(3) {
            let a = self.points[t[0] as usize];
            let e1 = self.points[t[1] as usize] - a;
            let e2 = self.points[t[2] as usize] - a;
            let p = direction.cross(e2);
            let det = e1.dot(p);
            if det.abs() < 1e-9 {
                continue;
            }
            let s = origin - a;
            let u = s.dot(p) / det;
            if !(0.0..=1.0).contains(&u) {
                continue;
            }
            let q = s.cross(e1);
            let v = direction.dot(q) / det;
            if v < 0. || u + v > 1. {
                continue;
            }
            let d = e2.dot(q) / det;
            if d > 0.001 && d < nearest {
                nearest = d;
                face.copy_from_slice(t);
            }
        }
        nearest.is_finite().then_some((nearest, face))
    }
}

pub(crate) fn generate(shape: Shape, control: bool) -> Mesh {
    tessellate(shape, control, 36, 24)
}
pub(crate) fn thumbnail(shape: Shape) -> &'static Mesh {
    static BASE: [OnceLock<Mesh>; SHAPES.len()] = [const { OnceLock::new() }; SHAPES.len()];
    BASE[shape as usize].get_or_init(|| tessellate(shape, true, 22, 16))
}
fn tessellate(shape: Shape, control: bool, sides: usize, stacks: usize) -> Mesh {
    let slices = |n| if control { 1 } else { n };
    let mut m = Mesh::default();
    let (x, y, z) = (Vec3::X, Vec3::Y, Vec3::Z);
    match shape {
        Shape::Cube | Shape::Plane => {
            if shape == Shape::Plane {
                m.patch(slices(18), slices(18), |u, v| {
                    vec3(2. * u - 1., 0., 1. - 2. * v)
                });
            } else {
                for (a, b) in [(x, y), (-x, y), (z, y), (-z, y), (x, -z), (x, z)] {
                    m.patch(slices(9), slices(9), |u, v| {
                        a * (u - 0.5) + b * (v - 0.5) + a.cross(b) * 0.5
                    });
                }
            }
        }
        Shape::Sphere | Shape::Capsule => m.revolve(sides, stacks, |t| {
            let phi = (t - 0.5) * PI;
            if shape == Shape::Sphere {
                (0.6 * phi.cos(), 0.6 * phi.sin())
            } else {
                (
                    0.42 * phi.cos(),
                    0.42 * phi.sin() + 0.34 * (phi * 9.).clamp(-1., 1.),
                )
            }
        }),
        Shape::Ring => {
            let (w, h) = (40, 16);
            for i in 0..w {
                for j in 0..h {
                    let (s, c) = (TAU * i as f32 / w as f32).sin_cos();
                    let (v, u) = (TAU * j as f32 / h as f32).sin_cos();
                    let r = 0.55 + 0.18 * u;
                    m.points.push(vec3(r * s, 0.18 * v, r * c));
                }
            }
            for i in 0..w {
                for j in 0..h {
                    let a = i * h + j;
                    let b = ((i + 1) % w) * h + j;
                    let c = i * h + (j + 1) % h;
                    let d = ((i + 1) % w) * h + (j + 1) % h;
                    m.quad(a, b, d, c);
                }
            }
        }
        Shape::Pyramid => {
            m.patch(slices(8), slices(8), |u, v| vec3(u - 0.5, -0.5, v - 0.5));
            for (a, b) in [(x, z), (z, -x), (-x, -z), (-z, x)] {
                m.patch(slices(8), slices(8), |u, v| {
                    (a * (u - 0.5) + b * 0.5) * (1. - v) + y * (v - 0.5)
                });
            }
        }
        Shape::Cylinder | Shape::Cone => {
            let cone = shape == Shape::Cone;
            m.revolve(32, slices(5), |t| (t * 0.52, -0.55));
            m.revolve(32, slices(10), |t| {
                (if cone { 0.52 * (1. - t) } else { 0.52 }, 1.1 * t - 0.55)
            });
            if !cone {
                m.revolve(32, slices(5), |t| ((1. - t) * 0.52, 0.55));
            }
        }
    }
    m.recalc();
    m
}
