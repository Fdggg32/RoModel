//! Welded control geometry for edit mode. Faces have persistent boundaries:
//! triangulation diagonals are never exposed as editable edges.
use crate::{
    mesh::{self, Mesh, Shape},
    scene::Node,
};
use glam::Vec3;
use serde::{Deserialize, Serialize};
use std::{
    collections::{BTreeMap, BTreeSet},
    sync::Arc,
};
mod picking;
pub(crate) use picking::Projection;

pub(crate) const MAX_POINTS: usize = 1024;
pub(crate) const MAX_INDICES: usize = 6144;
pub(crate) const DRAW_POINTS: usize = 4096;
pub(crate) const LIMIT: &str = "بلغت حد تفاصيل المجسم";
pub(crate) const INVALID: &str = "تعذّر تعديل هذا الجزء";
pub(crate) const PICK: &str = "حدّد جزءًا أولًا";
type Result<T> = std::result::Result<T, &'static str>;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Vertex,
    Edge,
    Face,
}
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Operation {
    Extrude,
    Inset,
    Bevel,
    Cut,
    Subdivide,
    Split,
    FlipX,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Part {
    Point(u16),
    Line(u16, u16),
    Surface(usize),
}
#[derive(Clone, Copy, Debug, Serialize, Deserialize, PartialEq, Eq)]
pub(crate) struct Face(pub [u16; 4]);
type Edge = (u16, u16);

fn edge(a: u16, b: u16) -> Edge {
    (a.min(b), a.max(b))
}
impl Face {
    pub fn triangle(a: u16, b: u16, c: u16) -> Self {
        Self([a, b, c, c])
    }
    pub fn ids(&self) -> &[u16] {
        if self.0[2] == self.0[3] {
            &self.0[..3]
        } else {
            &self.0
        }
    }
    pub fn edges(&self) -> impl Iterator<Item = Edge> + '_ {
        let v = self.ids();
        v.iter().copied().zip(v.iter().copied().cycle().skip(1))
    }
    pub fn tris(self) -> impl Iterator<Item = [u16; 3]> {
        let [a, b, c, d] = self.0;
        [[a, b, c], [a, c, d]]
            .into_iter()
            .take(if c == d { 1 } else { 2 })
    }
    fn center(&self, p: &[Vec3]) -> Vec3 {
        self.ids().iter().map(|&i| p[i as usize]).sum::<Vec3>() / self.ids().len() as f32
    }
    pub(crate) fn normal(self, p: &[Vec3]) -> Vec3 {
        self.tris()
            .map(|t| {
                let [a, b, c] = t.map(|i| p[i as usize]);
                (b - a).cross(c - a)
            })
            .sum::<Vec3>()
            .normalize_or_zero()
    }
    fn flip(&mut self) {
        if self.ids().len() == 3 {
            self.0.swap(0, 1)
        } else {
            self.0.swap(1, 3)
        }
    }
}

#[derive(Clone, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct Cage {
    pub points: Vec<Vec3>,
    pub faces: Arc<Vec<Face>>,
    pub smooth: bool,
}
impl Cage {
    pub fn of(node: &Node) -> Arc<Self> {
        if let Some(model) = &node.mesh().model {
            return model.clone();
        }
        // Plain planar patches need only their corners. Never discard an
        // existing sculpt, which can carry detail at every sample.
        let simple;
        let mesh = if node.sculpt.is_none()
            && !matches!(node.shape, Shape::Sphere | Shape::Ring | Shape::Capsule)
        {
            simple = mesh::generate(node.shape, true);
            &simple
        } else {
            node.mesh()
        };
        let mut points = Vec::new();
        let mut ids = BTreeMap::new();
        let mut faces = Vec::with_capacity(mesh.cells.len());
        for cell in mesh.cells.iter() {
            let face = cell.0.map(|i| {
                let p = mesh.points[i as usize];
                let key = (p * 100000.).round().as_ivec3().to_array();
                *ids.entry(key).or_insert_with(|| {
                    points.push(p);
                    (points.len() - 1) as u16
                })
            });
            faces.push(Face(face));
        }
        Arc::new(Self {
            points,
            faces: Arc::new(faces),
            smooth: matches!(node.shape, Shape::Sphere | Shape::Ring | Shape::Capsule),
        })
    }

    pub(crate) fn validate(&self) -> Result<()> {
        if self.points.len() > MAX_POINTS || self.faces.len() > MAX_INDICES / 3 {
            return Err(LIMIT);
        }
        if self.faces.is_empty()
            || self
                .points
                .iter()
                .any(|p| !p.is_finite() || p.abs().max_element() > 4.)
        {
            return Err(INVALID);
        }
        let mut used = vec![false; self.points.len()];
        let mut corners = 0;
        let mut count = 0;
        for face in self.faces.iter() {
            let v = face.ids();
            corners += v.len();
            for (j, &i) in v.iter().enumerate() {
                if i as usize >= self.points.len() || v[..j].contains(&i) {
                    return Err(INVALID);
                }
                used[i as usize] = true;
            }
            for t in face.tris() {
                count += 3;
                let [a, b, c] = t.map(|i| self.points[i as usize]);
                if (b - a).cross(c - a).length_squared() <= 1e-14 {
                    return Err(INVALID);
                }
            }
        }
        if count > MAX_INDICES || (!self.smooth && corners > DRAW_POINTS) {
            return Err(LIMIT);
        }
        if used.contains(&false) {
            return Err(INVALID);
        }
        Ok(())
    }

    // Only the GPU mesh needs duplicate positions for hard edges.
    pub fn mesh(self: &Arc<Self>) -> Result<Mesh> {
        self.validate()?;
        let mut out = Mesh {
            model: Some(self.clone()),
            ..Mesh::default()
        };
        if self.smooth {
            out.points.clone_from(&self.points)
        }
        let mut indices = Vec::with_capacity(self.faces.len() * 6);
        for f in self.faces.iter() {
            if self.smooth {
                indices.extend(f.tris().flatten());
            } else {
                let base = out.points.len() as u16;
                out.points
                    .extend(f.ids().iter().map(|&i| self.points[i as usize]));
                indices.extend([base, base + 1, base + 2]);
                if f.ids().len() == 4 {
                    indices.extend([base, base + 2, base + 3]);
                }
            }
        }
        out.indices = Arc::new(indices);
        out.recalc();
        Ok(out)
    }

    fn push(&mut self, p: Vec3) -> Result<u16> {
        if self.points.len() >= MAX_POINTS {
            return Err(LIMIT);
        }
        let id = self.points.len() as u16;
        self.points.push(p);
        Ok(id)
    }
    fn ring(&mut self, index: usize, op: Operation) -> Result<()> {
        let face = *self.faces.get(index).ok_or(PICK)?;
        let center = face.center(&self.points);
        let normal = face.normal(&self.points);
        let diameter = face
            .edges()
            .map(|(i, j)| self.points[i as usize].distance(self.points[j as usize]))
            .fold(f32::INFINITY, f32::min);
        let (height, inset) = match op {
            Operation::Extrude => ((diameter * 0.28).clamp(0.06, 0.3), 0.),
            Operation::Inset => (0., 0.28),
            Operation::Bevel => ((diameter * 0.10).min(0.14), 0.20),
            _ => return Err(INVALID),
        };
        let mut top = [0; 4];
        let n = face.ids().len();
        for (j, &id) in face.ids().iter().enumerate() {
            top[j] = self.push(self.points[id as usize].lerp(center, inset) + normal * height)?;
        }
        if n == 3 {
            top[3] = top[2]
        }
        let faces = Arc::make_mut(&mut self.faces);
        // Keep the cap at the same face ID for the next operation.
        faces[index] = Face(top);
        for (j, (a, b)) in face.edges().enumerate() {
            faces.push(Face([a, b, top[(j + 1) % n], top[j]]));
        }
        Ok(())
    }

    fn cut(&mut self, a: u16, b: u16) -> Result<Part> {
        // Walk both ways around a quad strip. Share a single midpoint on
        // each crossed edge. Reject a pole or a self-crossing strip atomically.
        let mut adjacent = BTreeMap::<Edge, Vec<(usize, usize)>>::new();
        for (i, f) in self.faces.iter().enumerate() {
            for (j, (v, w)) in f.edges().enumerate() {
                adjacent.entry(edge(v, w)).or_default().push((i, j));
            }
        }
        let mut cuts = BTreeMap::new();
        let mut mid = BTreeMap::new();
        let mut pending = vec![edge(a, b)];
        while let Some(key) = pending.pop() {
            if mid.contains_key(&key) {
                continue;
            }
            let side = adjacent.get(&key).ok_or(PICK)?;
            if side.len() > 2 {
                return Err(INVALID);
            }
            let point = (self.points[key.0 as usize] + self.points[key.1 as usize]) * 0.5;
            mid.insert(key, self.push(point)?);
            for &(i, j) in side {
                let f = self.faces[i];
                if f.ids().len() != 4 {
                    return Err("اختر حلقة من أوجه رباعية");
                }
                if cuts.insert(i, j % 2).is_some_and(|k| k != j % 2) {
                    return Err(INVALID);
                }
                pending.push(edge(f.0[(j + 2) % 4], f.0[(j + 3) % 4]));
            }
        }
        let faces = Arc::make_mut(&mut self.faces);
        let mut selected = None;
        for (i, j) in cuts {
            let mut ids = faces[i].0;
            ids.rotate_left(j);
            let [v, w, x, y] = ids;
            let m = mid[&edge(v, w)];
            let n = mid[&edge(x, y)];
            faces[i] = Face([v, m, n, y]);
            faces.push(Face([m, w, x, n]));
            if m == mid[&edge(a, b)] || n == mid[&edge(a, b)] {
                selected = Some(Part::Line(m, n))
            }
        }
        selected.ok_or(INVALID)
    }

    fn subdivide(&mut self, round: bool) -> Result<()> {
        let corners: usize = self.faces.iter().map(|f| f.ids().len()).sum();
        if corners > MAX_INDICES / 6 {
            return Err(LIMIT);
        }
        let mut incident = BTreeMap::<Edge, Vec<usize>>::new();
        let mut around = vec![Vec::<usize>::new(); self.points.len()];
        let mut boundary = vec![Vec::new(); self.points.len()];
        let mut neighbors = vec![Vec::new(); self.points.len()];
        let mut centers = Vec::new();
        for (i, f) in self.faces.iter().enumerate() {
            centers.push(f.center(&self.points));
            for (a, b) in f.edges() {
                around[a as usize].push(i);
                incident.entry(edge(a, b)).or_default().push(i);
            }
        }
        if self.points.len() + centers.len() + incident.len() > MAX_POINTS {
            return Err(LIMIT);
        }
        let old = self.points.clone();
        let mut ids = BTreeMap::new();
        for (&(a, b), touching) in &incident {
            if touching.len() > 2 {
                return Err(INVALID);
            }
            let (x, y) = (a as usize, b as usize);
            neighbors[x].push(old[y]);
            neighbors[y].push(old[x]);
            if touching.len() == 1 {
                boundary[x].push(old[y]);
                boundary[y].push(old[x]);
            }
            let point = if round && touching.len() == 2 {
                (old[x] + old[y] + centers[touching[0]] + centers[touching[1]]) * 0.25
            } else {
                (old[x] + old[y]) * 0.5
            };
            ids.insert((a, b), self.push(point)?);
        }
        if round {
            for (i, &p) in old.iter().enumerate() {
                self.points[i] = match boundary[i].as_slice() {
                    [a, b] => (p * 6. + *a + *b) / 8.,
                    [] if around[i].len() == neighbors[i].len() && !around[i].is_empty() => {
                        let n = around[i].len() as f32;
                        let f = around[i].iter().map(|&k| centers[k]).sum::<Vec3>() / n;
                        let two_r = p + neighbors[i].iter().sum::<Vec3>() / n;
                        (f + two_r + (n - 3.) * p) / n
                    }
                    _ => return Err(INVALID),
                };
            }
            self.smooth = true;
        }
        let mut result = Vec::with_capacity(corners);
        for (i, c) in centers.into_iter().enumerate() {
            let center = self.push(c)?;
            let v = self.faces[i].ids();
            for (k, &a) in v.iter().enumerate() {
                let next = ids[&edge(a, v[(k + 1) % v.len()])];
                let prev = ids[&edge(a, v[(k + v.len() - 1) % v.len()])];
                result.push(Face([a, next, center, prev]));
            }
        }
        self.faces = Arc::new(result);
        Ok(())
    }
    pub fn operate(&mut self, part: Option<Part>, op: Operation) -> Result<Option<Part>> {
        let after = match op {
            Operation::Extrude | Operation::Inset | Operation::Bevel => {
                let Some(Part::Surface(id)) = part else {
                    return Err(PICK);
                };
                self.ring(id, op)?;
                part
            }
            Operation::Cut => {
                let Some(Part::Line(a, b)) = part else {
                    return Err(PICK);
                };
                Some(self.cut(a, b)?)
            }
            Operation::Split | Operation::Subdivide => {
                self.subdivide(op == Operation::Subdivide)?;
                None
            }
            Operation::FlipX => {
                for p in &mut self.points {
                    p.x = -p.x
                }
                for f in Arc::make_mut(&mut self.faces) {
                    f.flip()
                }
                part
            }
        };
        Ok(after)
    }
    pub fn ids(&self, p: Part) -> Vec<u16> {
        match p {
            Part::Point(i) => vec![i],
            Part::Line(a, b) => vec![a, b],
            Part::Surface(i) => self.faces[i].ids().to_vec(),
        }
    }
    pub fn shift(&mut self, part: Part, delta: Vec3, mirror: bool) -> Result<()> {
        let ids = self.ids(part);
        let mut edits = Vec::new();
        if mirror {
            let reflection = Vec3::new(-1., 1., 1.);
            let mut paired = BTreeSet::new();
            for &i in &ids {
                if paired.contains(&i) {
                    continue;
                }
                let p = self.points[i as usize];
                if p.x.abs() < 1e-5 {
                    edits.push((i, Vec3::new(0., delta.y, delta.z)));
                } else {
                    let Some(j) = self
                        .points
                        .iter()
                        .position(|v| v.distance_squared(p * reflection) < 1e-9)
                    else {
                        return Err("لا يوجد جزء متناظر");
                    };
                    let j = j as u16;
                    // If both sides belong to the same selection, drag along
                    // the symmetry plane instead of stretching it arbitrarily.
                    let d = if ids.contains(&j) {
                        Vec3::new(0., delta.y, delta.z)
                    } else {
                        delta
                    };
                    edits.push((i, d));
                    edits.push((j, d * reflection));
                    paired.insert(j);
                }
            }
        } else {
            edits.extend(ids.into_iter().map(|i| (i, delta)))
        }
        if edits.iter().all(|(_, d)| d.length_squared() < 1e-15) {
            return Err("غيّر محور التحريك");
        }
        for (id, d) in edits {
            self.points[id as usize] += d
        }
        Ok(())
    }
}
