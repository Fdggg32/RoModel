use super::{edge, Cage, Mode, Part};
use crate::scene::Scene;
use glam::{vec2, Vec2};
use std::collections::BTreeSet;

#[derive(Clone, Copy)]
struct Pixel {
    xy: Vec2,
    inverse: f32,
}

/// Projection shared by the wire overlay and the touch hit test. Cull back
/// faces of solids, keep the two sides of an open sheet selectable.
pub(crate) struct Projection {
    points: Vec<Option<Pixel>>,
    pub edges: BTreeSet<(u16, u16)>,
    pub visible: Vec<bool>,
    pub vertices: Vec<bool>,
}
fn inside(p: Vec2, [a, b, c]: [Pixel; 3]) -> Option<f32> {
    let u = b.xy - a.xy;
    let v = c.xy - a.xy;
    let d = p - a.xy;
    let area = u.perp_dot(v);
    if area.abs() < 0.00001 {
        return None;
    }
    let x = d.perp_dot(v) / area;
    let y = u.perp_dot(d) / area;
    let z = 1. - x - y;
    if x.min(y).min(z) < -0.0001 {
        return None;
    }
    Some(x * b.inverse + y * c.inverse + z * a.inverse)
}
impl Projection {
    pub fn new(cage: &Cage, scene: &Scene, size: Vec2) -> Self {
        let n = scene.active().expect("edit requires a visible object");
        let matrix = n.pose.matrix();
        let m = scene.camera.vp(size) * matrix;
        let eye = matrix.inverse().transform_point3(scene.camera.eye());
        let points: Vec<_> = cage
            .points
            .iter()
            .map(|p| {
                let v = m * p.extend(1.);
                if v.w <= 0.04 || v.z > v.w {
                    return None;
                }
                let xy = (vec2(v.x, -v.y) / v.w + Vec2::ONE) * 0.5 * size;
                Some(Pixel {
                    xy,
                    inverse: v.w.recip(),
                })
            })
            .collect();
        let mut edges = BTreeSet::new();
        let mut vertices = vec![false; points.len()];
        let visible = cage
            .faces
            .iter()
            .map(|f| {
                let front = f.tris().any(|ids| {
                    let [a, b, c] = ids.map(|i| cage.points[i as usize]);
                    (b - a).cross(c - a).dot(eye - a) > 0.
                });
                if !front && n.shape != crate::mesh::Shape::Plane {
                    return false;
                }
                for (a, b) in f.edges() {
                    if points[a as usize].is_some() && points[b as usize].is_some() {
                        edges.insert(edge(a, b));
                        vertices[a as usize] = true;
                        vertices[b as usize] = true;
                    }
                }
                true
            })
            .collect();
        Self {
            points,
            edges,
            visible,
            vertices,
        }
    }
    pub fn point(&self, id: u16) -> Option<Vec2> {
        self.points.get(id as usize)?.map(|v| v.xy)
    }
    fn surface(&self, cage: &Cage, p: Vec2) -> Option<(usize, f32)> {
        let mut best = None;
        for (i, f) in cage.faces.iter().enumerate() {
            if !self.visible[i] {
                continue;
            }
            for t in f.tris() {
                let [Some(a), Some(b), Some(c)] = t.map(|v| self.points[v as usize]) else {
                    continue;
                };
                if let Some(depth) = inside(p, [a, b, c]) {
                    if best.is_none_or(|(_, d)| depth > d) {
                        best = Some((i, depth))
                    }
                }
            }
        }
        best
    }
    pub fn pick(
        &self,
        cage: &Cage,
        scene: &Scene,
        size: Vec2,
        mode: Mode,
        p: Vec2,
    ) -> Option<Part> {
        // A foreground object must not pass a touch to an occluded face.
        let blocked = |q| {
            scene
                .pick(size, q)
                .is_some_and(|(id, _)| Some(id) != scene.selected)
        };
        if blocked(p) {
            return None;
        }
        if mode == Mode::Face {
            return self.surface(cage, p).map(|(i, _)| Part::Surface(i));
        }
        let mut best = None;
        let mut distance = 16_f32.powi(2);
        let mut nearest = 0.;
        let mut choose = |part: Part, pt: Pixel| {
            let d = pt.xy.distance_squared(p);
            if d > distance || (d == distance && pt.inverse <= nearest) {
                return;
            }
            distance = d;
            nearest = pt.inverse;
            best = Some((part, pt));
        };
        if mode == Mode::Vertex {
            for (id, &show) in self.vertices.iter().enumerate() {
                if show {
                    choose(Part::Point(id as u16), self.points[id].unwrap())
                }
            }
        } else {
            for &(a, b) in &self.edges {
                let u = self.points[a as usize].unwrap();
                let v = self.points[b as usize].unwrap();
                let segment = v.xy - u.xy;
                let t =
                    ((p - u.xy).dot(segment) / segment.length_squared().max(0.00001)).clamp(0., 1.);
                choose(
                    Part::Line(a, b),
                    Pixel {
                        xy: u.xy.lerp(v.xy, t),
                        inverse: u.inverse * (1. - t) + v.inverse * t,
                    },
                );
            }
        }
        let (part, pt) = best?;
        if self
            .surface(cage, pt.xy)
            .is_some_and(|(_, d)| d > pt.inverse * 1.001)
            || blocked(pt.xy)
        {
            return None;
        }
        Some(part)
    }
}

impl Projection {
    /// Select visible-facing components by their screen-space centres. Vertex
    /// IDs and real face boundaries match the overlay, including welded seams.
    pub(crate) fn in_rect(
        &self,
        cage: &Cage,
        mode: Mode,
        inside: impl Fn(Vec2) -> bool,
    ) -> Vec<Part> {
        let mut picked = Vec::new();
        match mode {
            Mode::Vertex => {
                for (i, &show) in self.vertices.iter().enumerate() {
                    if show && self.point(i as u16).is_some_and(&inside) {
                        picked.push(Part::Point(i as u16))
                    }
                }
            }
            Mode::Edge => {
                for &(a, b) in &self.edges {
                    if let (Some(u), Some(v)) = (self.point(a), self.point(b)) {
                        if inside((u + v) * 0.5) {
                            picked.push(Part::Line(a, b))
                        }
                    }
                }
            }
            Mode::Face => {
                for (i, f) in cage.faces.iter().enumerate() {
                    if !self.visible[i] {
                        continue;
                    }
                    let Some(sum) = f
                        .ids()
                        .iter()
                        .try_fold(Vec2::ZERO, |s, &j| Some(s + self.point(j)?))
                    else {
                        continue;
                    };
                    if inside(sum / f.ids().len() as f32) {
                        picked.push(Part::Surface(i))
                    }
                }
            }
        }
        picked
    }
}
