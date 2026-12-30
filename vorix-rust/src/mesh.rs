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
        BASE[self as usize].get_or_init(|| generate(self))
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

#[derive(Clone, Default, Serialize, Deserialize)]
pub struct Mesh {
    pub points: Vec<Vec3>,
    #[serde(skip)]
    pub indices: Arc<Vec<u16>>,
    #[serde(skip)]
    pub(crate) bounds: Bounds,
    #[serde(skip)]
    pub normals: Vec<Vec3>,
}
impl Mesh {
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
                    self.tri(a, a + 1, a + w + 2);
                    self.tri(a, a + w + 2, a + w + 1);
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
                    self.tri(last[i], last[k], row[k]);
                    self.tri(last[i], row[k], row[i]);
                }
            }
            ids.push(row);
        }
    }
    fn recalc(&mut self) {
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
            ..Self::default()
        };
        changed.recalc();
        changed
    }
    // Check the footprint before recording undo or obtaining a mutable mesh.
    pub(crate) fn brush_direction(&self, hit: Vec3, radius: f32) -> Option<Vec3> {
        let mut nearest = radius * radius;
        let mut dir = None;
        for (p, n) in self.points.iter().zip(&self.normals) {
            let distance = p.distance_squared(hit);
            if distance < nearest {
                nearest = distance;
                dir = Some(*n);
            }
        }
        dir.filter(|_| nearest.sqrt() < radius)
    }
    pub(crate) fn displace(&mut self, hit: Vec3, radius: f32, dir: Vec3, strength: f32) {
        // One direction at seams keeps duplicated hard-edge corners welded.
        for p in &mut self.points {
            let w = (1. - p.distance(hit) / radius).clamp(0., 1.);
            if w > 0. {
                *p = (*p + dir * (strength * w * w * (3. - 2. * w)))
                    .clamp(Vec3::splat(-4.), Vec3::splat(4.));
            }
        }
        self.recalc();
    }

    // Ray parameter remains in world units because local direction is not renormalized.
    pub fn intersect(&self, origin: Vec3, direction: Vec3) -> Option<f32> {
        self.intersect_before(origin, direction, f32::INFINITY)
    }
    pub(crate) fn intersect_before(&self, origin: Vec3, direction: Vec3, far: f32) -> Option<f32> {
        if !self.bounds.hit(origin, direction, far) {
            return None;
        }
        self.triangles(origin, direction)
    }
    pub(crate) fn triangles(&self, origin: Vec3, direction: Vec3) -> Option<f32> {
        let mut nearest = f32::INFINITY;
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
            if d > 0.001 {
                nearest = nearest.min(d)
            }
        }
        nearest.is_finite().then_some(nearest)
    }
}

fn generate(shape: Shape) -> Mesh {
    let mut m = Mesh::default();
    let (x, y, z) = (Vec3::X, Vec3::Y, Vec3::Z);
    match shape {
        Shape::Cube | Shape::Plane => {
            if shape == Shape::Plane {
                m.patch(18, 18, |u, v| vec3(2. * u - 1., 0., 1. - 2. * v));
            } else {
                for (a, b) in [(x, y), (-x, y), (z, y), (-z, y), (x, -z), (x, z)] {
                    m.patch(9, 9, |u, v| {
                        a * (u - 0.5) + b * (v - 0.5) + a.cross(b) * 0.5
                    });
                }
            }
        }
        Shape::Sphere | Shape::Capsule => m.revolve(36, 24, |t| {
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
                    m.tri(a, b, d);
                    m.tri(a, d, c);
                }
            }
        }
        Shape::Pyramid => {
            m.patch(8, 8, |u, v| vec3(u - 0.5, -0.5, v - 0.5));
            for (a, b) in [(x, z), (z, -x), (-x, -z), (-z, x)] {
                m.patch(8, 8, |u, v| {
                    (a * (u - 0.5) + b * 0.5) * (1. - v) + y * (v - 0.5)
                });
            }
        }
        Shape::Cylinder | Shape::Cone => {
            let cone = shape == Shape::Cone;
            m.revolve(32, 5, |t| (t * 0.52, -0.55));
            m.revolve(32, 10, |t| {
                (if cone { 0.52 * (1. - t) } else { 0.52 }, 1.1 * t - 0.55)
            });
            if !cone {
                m.revolve(32, 5, |t| ((1. - t) * 0.52, 0.55));
            }
        }
    }
    m.recalc();
    m
}
