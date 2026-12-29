use glam::{vec3, Vec3};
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
        static BASE: OnceLock<Vec<Mesh>> = OnceLock::new();
        &BASE.get_or_init(|| SHAPES.iter().copied().map(generate).collect())[self as usize]
    }
}

#[derive(Default, Serialize, Deserialize)]
pub struct Mesh {
    pub points: Vec<Vec3>,
    #[serde(skip)]
    pub indices: Vec<u16>,
    #[serde(skip)]
    pub normals: Vec<Vec3>,
}
impl Mesh {
    fn tri(&mut self, a: usize, b: usize, c: usize) {
        let p = &self.points;
        if (p[b] - p[a]).cross(p[c] - p[a]).length_squared() > 1e-14 {
            self.indices.extend([a as u16, b as u16, c as u16]);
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
        self.normals = vec![Vec3::ZERO; self.points.len()];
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
            normals: vec![],
        };
        changed.recalc();
        changed
    }
    pub fn brush(&self, hit: Vec3, radius: f32, strength: f32) -> Option<Arc<Self>> {
        let mut out = self.points.clone();
        let mut changed = false;
        // Use a common displacement direction at seams so duplicated hard-edge corners stay welded.
        let dir = self
            .points
            .iter()
            .enumerate()
            .min_by(|(_, a), (_, b)| a.distance_squared(hit).total_cmp(&b.distance_squared(hit)))
            .map(|(i, _)| self.normals[i])?;
        for p in &mut out {
            let w = (1. - p.distance(hit) / radius).clamp(0., 1.);
            if w > 0. {
                *p = (*p + dir * (strength * w * w * (3. - 2. * w)))
                    .clamp(Vec3::splat(-4.), Vec3::splat(4.));
                changed = true;
            }
        }
        changed.then(|| Arc::new(self.deformed(out)))
    }
    // Ray parameter remains in world units because local direction is not renormalized.
    pub fn intersect(&self, origin: Vec3, direction: Vec3) -> Option<f32> {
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
