//! Adaptive edge subdivision in the connected patch of a visible contact.
//! The temporary mesh is committed only together with a successful brush dab.
use super::*;
use crate::{scene::Camera, sculpt::Brushes};
use glam::Vec2;
use std::collections::{HashMap, HashSet};

pub(crate) struct SculptMesh {
    pub mesh: Mesh,
    pub mask: Option<Arc<Vec<u8>>>,
}

pub(super) struct Surface {
    pub cage: Cage,
    pub weights: Option<Vec<u8>>,
}

pub(crate) fn sculpt_counts(node: &Node) -> (usize, usize) {
    let m = node.mesh();
    let points = if let Some(c) = &m.model {
        c.points.len()
    } else {
        // Only compute primitive seam equivalence once for the live HUD.
        use std::sync::OnceLock;
        static COUNTS: [OnceLock<usize>; mesh::SHAPES.len()] =
            [const { OnceLock::new() }; mesh::SHAPES.len()];
        *COUNTS[node.shape as usize].get_or_init(|| {
            node.shape
                .geometry()
                .points
                .iter()
                .map(|&p| seam(p))
                .collect::<HashSet<_>>()
                .len()
        })
    };
    (points, m.indices.len() / 3)
}

fn seam(p: Vec3) -> [i32; 3] {
    (p * 100000.).round().as_ivec3().to_array()
}

impl Surface {
    pub fn new(n: &Node) -> Self {
        let m = n.mesh();
        if let Some(c) = &m.model {
            return Self {
                cage: (**c).clone(),
                weights: n.mask.as_deref().cloned(),
            };
        }
        // Use all samples, including on unedited planar patches. Weld by
        // original seam id, never by proximity of the sculpted positions.
        let mut points = Vec::new();
        let mut weights = n.mask.as_ref().map(|_| Vec::new());
        let mut seen = HashMap::new();
        let ids: Vec<_> = n
            .shape
            .geometry()
            .points
            .iter()
            .enumerate()
            .map(|(i, &p)| {
                *seen.entry(seam(p)).or_insert_with(|| {
                    if let (Some(from), Some(to)) = (&n.mask, &mut weights) {
                        to.push(from[i]);
                    }
                    points.push(m.points[i]);
                    (points.len() - 1) as u16
                })
            })
            .collect();
        let faces = m
            .cells
            .iter()
            .map(|f| Face(f.0.map(|i| ids[i as usize])))
            .collect();
        let smooth = matches!(n.shape, Shape::Sphere | Shape::Ring | Shape::Capsule);
        Self {
            cage: Cage {
                points,
                faces: Arc::new(faces),
                smooth,
            },
            weights,
        }
    }

    pub fn finish(self) -> Result<SculptMesh> {
        let mesh = Arc::new(self.cage).mesh()?;
        let mask = self
            .weights
            .filter(|v| v.iter().any(|&w| w != 0))
            .map(Arc::new);
        Ok(SculptMesh { mesh, mask })
    }

    fn average(&mut self, ids: &[u16]) -> Result<u16> {
        let count = ids.len() as f32;
        let p = ids
            .iter()
            .map(|&i| self.cage.points[i as usize])
            .sum::<Vec3>()
            / count;
        let id = self.cage.push(p)?;
        if let Some(mask) = &mut self.weights {
            let value = ids
                .iter()
                .map(|&i| f32::from(mask[i as usize]))
                .sum::<f32>()
                / count;
            mask.push(value.round() as u8);
        }
        Ok(id)
    }

    // Share each midpoint with the face on the other side of its edge,
    // including the transition from the refined patch to the original mesh.
    fn divide(&mut self, marked: &BTreeSet<Edge>) -> Result<()> {
        let mut mids = HashMap::with_capacity(marked.len());
        for &(a, b) in marked {
            mids.insert((a, b), self.average(&[a, b])?);
        }
        let faces = self.cage.faces.clone();
        let mut result = Vec::with_capacity(faces.len() + marked.len() * 2);
        for &face in faces.iter() {
            if !face.edges().any(|(a, b)| mids.contains_key(&edge(a, b))) {
                result.push(face);
                continue;
            }
            let ids = face.ids();
            if ids.len() == 4 {
                let normal = face.normal(&self.cage.points);
                let center = face.center(&self.cage.points);
                // On a concave or folded quad preserve the existing diagonal.
                if face.edges().all(|(i, j)| {
                    let a = self.cage.points[i as usize] - center;
                    let b = self.cage.points[j as usize] - center;
                    a.cross(b).dot(normal) > 1e-10
                }) {
                    let c = self.average(ids)?;
                    let [a, b, d, e] = face.0;
                    let corners = [a, b, d, e];
                    let cuts: [Option<u16>; 4] = std::array::from_fn(|k| {
                        mids.get(&edge(corners[k], corners[(k + 1) % 4])).copied()
                    });
                    for k in 0..4 {
                        let i = corners[k];
                        let j = corners[(k + 1) % 4];
                        if let Some(m) = cuts[k] {
                            if cuts.iter().all(Option::is_some) {
                                result.push(Face([i, m, c, cuts[(k + 3) % 4].unwrap()]));
                            } else {
                                result.extend([Face::triangle(i, m, c), Face::triangle(m, j, c)]);
                            }
                        } else {
                            result.push(Face::triangle(i, j, c));
                        }
                    }
                    continue;
                }
            }
            for tri in face.tris() {
                split_triangle(tri, &mids, &mut result);
            }
        }
        self.cage.faces = Arc::new(result);
        self.cage.validate()
    }
}

fn split_triangle([a, b, c]: [u16; 3], mids: &HashMap<Edge, u16>, out: &mut Vec<Face>) {
    let tri = Face::triangle;
    let mut v = [a, b, c];
    let mut m = [(a, b), (b, c), (c, a)].map(|(i, j)| mids.get(&edge(i, j)).copied());
    // Rotate so one split lies at AB or two splits lie at AB and BC.
    for _ in 0..3 {
        let [i, j, k] = v;
        match m {
            [None, None, None] => out.push(tri(i, j, k)),
            [Some(x), None, None] => out.extend([tri(i, x, k), tri(x, j, k)]),
            [Some(x), Some(y), None] => out.extend([tri(i, x, k), tri(x, y, k), tri(x, j, y)]),
            [Some(x), Some(y), Some(z)] => {
                out.extend([tri(i, x, z), tri(x, j, y), tri(y, k, z), tri(x, y, z)])
            }
            _ => {
                v.rotate_left(1);
                m.rotate_left(1);
                continue;
            }
        }
        return;
    }
}

fn fold(p: Vec3, axes: u8) -> [i32; 3] {
    let mut q = (p * 10000.).round().as_ivec3().to_array();
    for (k, x) in q.iter_mut().enumerate() {
        if axes & (1 << k) != 0 {
            *x = x.abs();
        }
    }
    q
}

struct Patch {
    hit: Vec3,
    scale: Vec3,
    radius: f32,
    target: f32,
    axes: u8,
}
impl Patch {
    fn edges(&self, surface: &Surface, seed: usize) -> BTreeSet<Edge> {
        let c = &surface.cage;
        let points: Vec<_> = c.points.iter().map(|&p| p * self.scale).collect();
        let normal = c.faces[seed].normal(&points);
        let mut adjacent = vec![Vec::new(); points.len()];
        for (i, face) in c.faces.iter().enumerate() {
            for &v in face.ids() {
                adjacent[v as usize].push(i);
            }
        }
        let mut seen = vec![false; c.faces.len()];
        let mut stack = vec![seed];
        seen[seed] = true;
        let mut marked = BTreeSet::new();
        while let Some(i) = stack.pop() {
            let f = c.faces[i];
            if normal.dot(f.normal(&points)) < -0.05 {
                continue;
            }
            let locked = surface
                .weights
                .as_ref()
                .is_some_and(|w| f.ids().iter().all(|&j| w[j as usize] == 255));
            for (a, b) in f.edges() {
                let p = points[a as usize];
                let d = points[b as usize] - p;
                let len = d.length_squared();
                if len > self.target * self.target && (!locked || self.axes != 0) {
                    marked.insert(edge(a, b));
                }
                let t = ((self.hit - p).dot(d) / len.max(1e-20)).clamp(0., 1.);
                if (p + t * d).distance_squared(self.hit) >= self.radius * self.radius {
                    continue;
                }
                // Cross only a true shared edge, never a nearby disconnected shell.
                for &j in &adjacent[a as usize] {
                    if !seen[j] && c.faces[j].edges().any(|(u, v)| edge(u, v) == edge(a, b)) {
                        seen[j] = true;
                        stack.push(j);
                    }
                }
            }
        }
        if self.axes != 0 && !marked.is_empty() {
            let key = |(a, b): Edge| {
                let (p, q) = (c.points[a as usize], c.points[b as usize]);
                let (x, y) = (fold(p, self.axes), fold(q, self.axes));
                (x.min(y), x.max(y), fold((p + q) * 0.5, self.axes))
            };
            let keys: HashSet<_> = marked.iter().copied().map(key).collect();
            for (i, j) in c.faces.iter().flat_map(Face::edges) {
                if keys.contains(&key((i, j))) {
                    marked.insert(edge(i, j));
                }
            }
        }
        marked
    }
}

type Contact = (Vec3, [u16; 3]);

/// Refine before pinning a Grab or computing a regular dab. Re-pick after
/// every pass, since both hard-face render indices and hit triangles change.
pub(crate) fn refine(
    n: &Node,
    cam: Camera,
    size: Vec2,
    pos: Vec2,
    brushes: Brushes,
    mut hit: Contact,
) -> Result<Option<(Node, Contact)>> {
    let mut candidate = n.clone();
    let mut changed = false;
    let inv = n.pose.matrix().inverse();
    let origin = inv.transform_point3(cam.eye());
    let direction = inv.transform_vector3(cam.ray(size, pos));
    let target = [0.60, 0.38, 0.24][brushes.detail.min(2) as usize];
    for _ in 0..6 {
        let depth = (cam.eye() - n.pose.matrix().transform_point3(hit.0)).dot(cam.basis().2);
        if depth <= 0.04 || !depth.is_finite() {
            return Err(INVALID);
        }
        let radius = f32::from(brushes.current().radius) * cam.units(size.y) * depth / cam.dist;
        let mut s = Surface::new(&candidate);
        let mut offset = candidate
            .mesh()
            .indices
            .chunks_exact(3)
            .position(|tri| tri == hit.1)
            .ok_or(INVALID)?;
        let seed = s
            .cage
            .faces
            .iter()
            .position(|f| {
                let count = f.ids().len() - 2;
                if offset < count {
                    true
                } else {
                    offset -= count;
                    false
                }
            })
            .ok_or(INVALID)?;
        let patch = Patch {
            hit: hit.0 * n.pose.scale,
            scale: n.pose.scale,
            radius,
            target: radius * target,
            axes: brushes.axes,
        };
        let edges = patch.edges(&s, seed);
        if edges.is_empty() {
            break;
        }
        // Budget a whole conforming level, never a half-split boundary.
        if s.cage.points.len() + edges.len() > MAX_POINTS {
            if changed {
                break;
            }
            return Err(LIMIT);
        }
        if let Err(err) = s.divide(&edges) {
            if changed && err == LIMIT {
                break;
            }
            return Err(err);
        }
        let generated = s.finish()?;
        let (t, tri) = generated
            .mesh
            .surface_before(origin, direction, f32::INFINITY)
            .ok_or(INVALID)?;
        hit = (origin + direction * t, tri);
        candidate.sculpt = Some(Arc::new(generated.mesh));
        candidate.mask = generated.mask;
        changed = true;
    }
    Ok(changed.then_some((candidate, hit)))
}
