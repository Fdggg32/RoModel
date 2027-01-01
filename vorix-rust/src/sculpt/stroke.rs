use super::{symmetry::Mirrors, Brush, Brushes, Profile};
use crate::{
    mesh::Mesh,
    scene::{Camera, Node},
};
use glam::{Vec2, Vec3};
use std::{collections::HashMap, sync::Arc};

/// The rendering mesh may split a single vertex across many sharp faces.
/// Trace these copies back to their original IDs, never by proximity of the
/// deformed positions. Two surfaces touching after a drag stay independent.
struct Surface {
    render: Vec<usize>,
    canonical: Vec<usize>,
    adjacent: Vec<Vec<usize>>,
}
impl Surface {
    fn new(n: &Node) -> Self {
        let m = n.mesh();
        let count = m.coordinates().len();
        let (render, canonical) = if let Some(c) = &m.model {
            let ids = if c.smooth {
                (0..count).collect()
            } else {
                c.faces
                    .iter()
                    .flat_map(|f| f.ids())
                    .map(|&v| v as usize)
                    .collect()
            };
            (ids, (0..count).collect::<Vec<_>>())
        } else {
            let mut seen = HashMap::with_capacity(count);
            let ids: Vec<_> = n
                .shape
                .geometry()
                .points
                .iter()
                .enumerate()
                .map(|(i, p)| {
                    let key = (*p * 100000.).round().as_ivec3().to_array();
                    *seen.entry(key).or_insert(i)
                })
                .collect();
            (ids.clone(), ids)
        };
        let mut adjacent = vec![Vec::new(); count];
        // Use actual polygon boundaries, not triangulation diagonals, to
        // avoid a diagonal bias in Laplacian smoothing.
        let faces = m.model.as_ref().map_or(&m.cells, |c| &c.faces);
        for f in faces.iter() {
            for (a, b) in f.edges() {
                let (a, b) = (canonical[a as usize], canonical[b as usize]);
                if a != b {
                    adjacent[a].push(b);
                    adjacent[b].push(a);
                }
            }
        }
        for ring in &mut adjacent {
            ring.sort_unstable();
            ring.dedup();
        }
        Self {
            render,
            canonical,
            adjacent,
        }
    }
}

/// Local axes with object scale applied. A round brush remains round on
/// non-uniformly scaled objects. Rotation is only needed for the grab vector.
#[derive(Clone, Copy)]
struct Contact {
    hit: Vec3,
    triangle: [usize; 3],
    scale: Vec3,
    radius: f32,
}

pub(crate) struct Stroke {
    surface: Surface,
    indices: Arc<Vec<u16>>,
    visited: Vec<bool>,
    inside: Vec<usize>,
    normals: Vec<Vec3>,
    weights: Vec<f32>,
    grab: Option<(Vec<Vec3>, Vec3, Vec3)>,
    mirrors: Option<Mirrors>,
    pub refined_at: Option<Vec2>,
    pub next: Vec<Vec3>,
    pub mask: Vec<u8>,
}
impl Stroke {
    pub fn new(n: &Node) -> Self {
        let count = n.mesh().coordinates().len();
        Self {
            surface: Surface::new(n),
            indices: n.mesh().indices.clone(),
            visited: vec![false; count],
            inside: Vec::with_capacity(count),
            normals: vec![Vec3::ZERO; count],
            weights: vec![0.; count],
            next: Vec::with_capacity(count),
            mask: Vec::new(),
            mirrors: None,
            grab: None,
            refined_at: None,
        }
    }
    pub fn release(&mut self) {
        self.grab = None;
        self.refined_at = None;
        self.mirrors = None;
    }
    pub fn matches(&self, m: &Mesh) -> bool {
        Arc::ptr_eq(&self.indices, &m.indices)
    }
    pub fn missed(&self) -> bool {
        self.inside.is_empty()
    }
    pub fn grabbing(&self) -> bool {
        self.grab.is_some()
    }
    fn footprint(&mut self, m: &Mesh, c: Contact, profile: Profile) -> Option<Vec3> {
        let pts = m.coordinates();
        let [a, b, d] = c.triangle.map(|i| pts[i] * c.scale);
        let face = (b - a).cross(d - a).try_normalize()?;
        self.inside.clear();
        self.visited.fill(false);
        self.weights.fill(0.);
        self.normals.fill(Vec3::ZERO);
        // Area weights at shared seams keep inflation continuous across caps.
        for t in m.indices.chunks_exact(3) {
            let ids = [t[0], t[1], t[2]].map(|i| self.surface.render[i as usize]);
            let [p, q, r] = ids.map(|i| pts[i] * c.scale);
            let normal = (q - p).cross(r - p);
            for i in ids {
                self.normals[i] += normal;
            }
        }
        // Walk only the connected patch under the first visible triangle.
        // Reject back-facing turns so a large radius doesn't pierce thin parts.
        let mut total = Vec3::ZERO;
        let mut visit = |i: usize, inside: &mut Vec<usize>| {
            if self.visited[i] {
                return;
            }
            self.visited[i] = true;
            let distance = (pts[i] * c.scale).distance(c.hit);
            if distance >= c.radius {
                return;
            }
            let normal = self.normals[i].try_normalize().unwrap_or(face);
            if normal.dot(face) < -0.05 {
                return;
            }
            let w = profile.weight(distance / c.radius);
            self.normals[i] = normal;
            self.weights[i] = w;
            inside.push(i);
            total += normal * w;
        };
        for i in c.triangle {
            visit(i, &mut self.inside);
        }
        let mut j = 0;
        while j < self.inside.len() {
            for &v in &self.surface.adjacent[self.inside[j]] {
                visit(v, &mut self.inside);
            }
            j += 1;
        }
        if self.inside.is_empty() {
            return None;
        }
        Some(total.try_normalize().unwrap_or(face))
    }

    /// Compute a candidate in scratch space. Never detach an undo snapshot
    /// unless the complete, validated dab will change at least one vertex.
    pub fn dab(
        &mut self,
        n: &Node,
        camera: Camera,
        height: f32,
        hit: (Vec3, [u16; 3]),
        brushes: Brushes,
        positive: bool,
    ) -> bool {
        let m = n.mesh();
        let p = brushes.current();
        let transform = n.pose.matrix();
        let (right, up, back) = camera.basis();
        let depth = (camera.eye() - transform.transform_point3(hit.0)).dot(back);
        if !depth.is_finite() || depth <= 0.04 || height <= 0. {
            return false;
        }
        let units = camera.units(height) * (depth / camera.dist);
        let scale = n.pose.scale;
        let c = Contact {
            hit: hit.0 * scale,
            triangle: hit.1.map(|i| self.surface.render[i as usize]),
            scale,
            radius: p.radius as f32 * units,
        };
        let Some(axis) = self.footprint(m, c, p) else {
            return false;
        };
        let points = m.coordinates();
        if brushes.axes != 0 && self.mirrors.is_none() {
            self.mirrors = Some(Mirrors::new(n, brushes.axes, &self.surface.canonical));
        }
        if brushes.active == Brush::Mask {
            return self.paint(n, p.strength, positive);
        }
        if brushes.active == Brush::Grab {
            // Pin the initial footprint. Moving past the silhouette must not
            // re-pick other objects or accumulate motion on already moved points.
            let inv = transform.inverse();
            let amount = units * p.strength as f32 * 0.01;
            self.grab = Some((
                points.to_vec(),
                inv.transform_vector3(right) * amount,
                inv.transform_vector3(-up) * amount,
            ));
            return false;
        }
        let mut mean = 0.;
        let mut sum = 0.;
        for &i in &self.inside {
            mean += (points[i] * scale - c.hit).dot(axis) * self.weights[i];
            sum += self.weights[i];
        }
        mean /= sum.max(1e-8);
        let s = p.strength as f32 * 0.01;
        let sign = if positive { 1. } else { -1. };
        self.next.clear();
        self.next.extend_from_slice(points);
        for &i in &self.inside {
            let q = points[i] * scale;
            let offset = q - c.hit;
            let height = offset.dot(axis);
            let inward = axis * height - offset;
            let w = self.weights[i];
            let delta = match brushes.active {
                Brush::Draw => axis * (sign * c.radius * 0.155 * s * w),
                Brush::Clay => {
                    // Build up to a broad plane, filling valleys before peaks.
                    let gap = (mean - height) * sign + c.radius * 0.105;
                    axis * (sign * gap.clamp(0., c.radius * 0.27) * s * w.sqrt())
                }
                Brush::Smooth => {
                    let ring = &self.surface.adjacent[i];
                    if ring.is_empty() {
                        continue;
                    }
                    let avg = ring.iter().map(|&k| points[k] - points[i]).sum::<Vec3>()
                        / ring.len() as f32;
                    avg * scale * (s * w * 0.82)
                }
                Brush::Inflate => self.normals[i] * (sign * c.radius * 0.135 * s * w),
                Brush::Crease => (inward * 0.24 - axis * (sign * c.radius * 0.135 * w)) * (w * s),
                Brush::Flatten => axis * ((mean - height) * w * s),
                Brush::Pinch => inward * (0.42 * w * s * sign),
                Brush::Grab | Brush::Mask => unreachable!(),
            };
            self.next[i] = points[i] + delta / scale;
        }
        self.finish(n)
    }

    pub fn drag(&mut self, n: &Node, delta: Vec2) -> bool {
        let Some((base, right, down)) = &self.grab else {
            return false;
        };
        self.next.clone_from(base);
        let movement = *right * delta.x + *down * delta.y;
        for &i in &self.inside {
            self.next[i] += movement * self.weights[i];
        }
        self.finish(n)
    }
    fn paint(&mut self, n: &Node, strength: u8, protect: bool) -> bool {
        if !protect && n.mask.is_none() {
            return false;
        }
        if let Some(mirrors) = &mut self.mirrors {
            mirrors.gather(&self.inside, &self.weights, |_| Vec3::ZERO);
        }
        self.mask.clear();
        let mut changed = false;
        for (i, &k) in self.surface.canonical.iter().enumerate() {
            let old = n.mask.as_ref().map_or(0, |m| m[i]);
            let weight = self
                .mirrors
                .as_ref()
                .map_or(self.weights[k], |m| m.weight(k));
            // Apply opacity once even when consecutive samples overlap.
            let ink = (weight * f32::from(strength) * 2.55).round() as u8;
            let value = if protect {
                old.max(ink)
            } else {
                old.min(255 - ink)
            };
            changed |= old != value;
            self.mask.push(value);
        }
        changed
    }

    fn finish(&mut self, n: &Node) -> bool {
        let m = n.mesh();
        let points = m.coordinates();
        let base = self.grab.as_ref().map_or(points, |g| g.0.as_slice());
        if let Some(mirrors) = &mut self.mirrors {
            mirrors.gather(&self.inside, &self.weights, |i| self.next[i] - base[i]);
        }
        let mut changed = false;
        for (i, &origin) in base.iter().enumerate() {
            if self.surface.canonical[i] != i {
                continue;
            }
            if let Some(mirrors) = &self.mirrors {
                self.next[i] = origin + mirrors.delta(i);
            }
            // The destination mask is independent of the source. A protected
            // vertex must stay fixed even when only its reflection was hit.
            if let Some(mask) = &n.mask {
                let freedom = f32::from(255 - mask[i]) / 255.;
                self.next[i] = origin + (self.next[i] - origin) * freedom;
            }
            let p = self.next[i].clamp(Vec3::splat(-4.), Vec3::splat(4.));
            if !p.is_finite() {
                return false;
            }
            if p.distance_squared(points[i]) > 1e-14 {
                self.next[i] = p;
                changed = true;
            } else {
                self.next[i] = points[i]
            }
        }
        if !changed {
            return false;
        }
        for (i, &canonical) in self.surface.canonical.iter().enumerate() {
            if i != canonical && points[canonical] != self.next[canonical] {
                self.next[i] = self.next[canonical];
            }
        }
        // Scale back steep steps rather than flipping a triangle or
        // collapsing one of the short edges from a cut or a pole.
        for _ in 0..6 {
            if m.valid_sculpt(&self.next) {
                return self.next != points;
            }
            for (point, &prev) in self.next.iter_mut().zip(points) {
                *point = prev + (*point - prev) * 0.5;
            }
        }
        false
    }
}
