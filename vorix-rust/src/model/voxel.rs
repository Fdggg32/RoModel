//! Bounded solid voxelization and dual surface extraction. Coordinates are
//! object-local with scale applied, so a voxel is cubic even after scaling.
use super::{surface::Surface, topology::oriented_closed, *};
use glam::{DVec2, DVec3};

const CLOSED: &str = "إعادة البناء تتطلب مجسمًا مغلقًا";
const RESOLUTION: &str = "جرّب دقة أخرى لإعادة البناء";
pub(crate) const SIZES: [usize; 3] = [8, 12, 16];

#[derive(Clone, Copy)]
struct Cut {
    t: f32,
    weight: f32,
}

struct Grid {
    side: usize,
    step: f32,
    center: Vec3,
    votes: Vec<u8>,
    cuts: Vec<[Option<Cut>; 3]>,
}

impl Grid {
    fn new(s: &Surface, scale: Vec3, size: usize) -> Result<Self> {
        let mut lo = Vec3::splat(f32::INFINITY);
        let mut hi = -lo;
        for &v in &s.cage.points {
            lo = lo.min(v * scale);
            hi = hi.max(v * scale);
        }
        let step = (hi - lo).max_element() / size as f32;
        if !step.is_finite() || step < 1e-7 {
            return Err(RESOLUTION);
        }
        // Half-cell border on each side places samples outside the bounds
        // and prevents a flat wall from lying exactly on the sample plane.
        let side = size + 2;
        let count = side * side * side;
        Ok(Self {
            side,
            step,
            center: (lo + hi) * 0.5,
            votes: vec![0; count],
            cuts: vec![[None; 3]; count],
        })
    }

    fn strides(&self) -> [usize; 3] {
        [1, self.side, self.side * self.side]
    }

    fn cast(&mut self, surface: &Surface, points: &[DVec3], axis: usize) {
        let n = self.side;
        let u = (axis + 1) % 3;
        let v = (axis + 2) % 3;
        let stride = self.strides();
        let mut change = vec![0i32; self.votes.len()];
        for tri in surface.cage.faces.iter().flat_map(|f| f.tris()) {
            let p = tri.map(|i| points[i as usize]);
            let [a, b, c] = p.map(|q| DVec2::new(q[u], q[v]));
            let area = (b - a).perp_dot(c - a);
            if area.abs() < 1e-12 {
                continue;
            }
            let lo = a.min(b).min(c).floor().max(DVec2::ONE).as_uvec2();
            let hi = a
                .max(b)
                .max(c)
                .ceil()
                .min(DVec2::splat((n - 2) as f64))
                .as_uvec2();
            for y in lo.y as usize..=hi.y as usize {
                for x in lo.x as usize..=hi.x as usize {
                    // The same sub-micron offset for every triangle makes
                    // shared edge hits deterministic across each scan line.
                    let q = DVec2::new(x as f64 + 1.37e-8, y as f64 + 3.19e-8);
                    let w0 = (b - q).perp_dot(c - q) / area;
                    let w1 = (c - q).perp_dot(a - q) / area;
                    let w2 = 1. - w0 - w1;
                    if w0.min(w1).min(w2) < 0. {
                        continue;
                    }
                    let t = p[0][axis] * w0 + p[1][axis] * w1 + p[2][axis] * w2;
                    if !(0.0..(n - 1) as f64).contains(&t) {
                        continue;
                    }
                    let i = x * stride[u] + y * stride[v] + (t.floor() as usize) * stride[axis];
                    change[i + stride[axis]] += if area > 0. { 1 } else { -1 };
                    let weight = surface.weights.as_ref().map_or(0., |mask| {
                        let [a, b, c] = tri.map(|id| f64::from(mask[id as usize]));
                        (a * w0 + b * w1 + c * w2) as f32
                    });
                    self.cuts[i][axis] = Some(Cut {
                        t: t.fract() as f32,
                        weight,
                    });
                }
            }
        }
        let jump = stride[axis];
        for i in 0..change.len() {
            let pos = (i / jump) % n;
            if pos > 0 {
                change[i] += change[i - jump];
            }
            if pos > 0 && pos < n - 1 && change[i] != 0 {
                self.votes[i] += 1;
            }
        }
    }

    fn extract(&self, scale: Vec3, source: &Surface) -> Result<SculptMesh> {
        // One shared vertex per active cell, placed at the centroid of
        // its edge intersections. Each inside/outside transition emits a
        // single oriented quad, rather than six block faces per voxel.
        let n = self.side;
        let stride = self.strides();
        let mut ids = vec![None; self.votes.len()];
        let mut sums: Vec<(Vec3, f32, u16)> = Vec::new();
        let mut faces = Vec::new();
        for (i, &vote) in self.votes.iter().enumerate() {
            let xyz = stride.map(|s| (i / s) % n);
            let inside = vote >= 2;
            for axis in 0..3 {
                let u = (axis + 1) % 3;
                let v = (axis + 2) % 3;
                if xyz[axis] + 1 == n || inside == (self.votes[i + stride[axis]] >= 2) {
                    continue;
                }
                if xyz[u] == 0 || xyz[v] == 0 || xyz[u] + 1 == n || xyz[v] + 1 == n {
                    return Err(RESOLUTION);
                }
                let cut = self.cuts[i][axis].ok_or(RESOLUTION)?;
                let mut point = Vec3::from_array(xyz.map(|j| j as f32));
                point[axis] += cut.t.clamp(0.015, 0.985);
                let corners = [i - stride[u] - stride[v], i - stride[v], i, i - stride[u]];
                let mut quad = [0; 4];
                for (k, id) in corners.into_iter().enumerate() {
                    let j = *ids[id].get_or_insert_with(|| {
                        sums.push((Vec3::ZERO, 0., 0));
                        sums.len() - 1
                    });
                    if j >= MAX_POINTS || (faces.len() + 1) * 6 > MAX_INDICES {
                        return Err(LIMIT);
                    }
                    let entry = &mut sums[j];
                    entry.0 += point;
                    entry.1 += cut.weight;
                    entry.2 += 1;
                    quad[k] = j as u16;
                }
                let mut face = Face(quad);
                if !inside {
                    face.flip();
                }
                faces.push(face);
            }
        }
        if !oriented_closed(&faces) {
            return Err(RESOLUTION);
        }
        let mut points = Vec::with_capacity(sums.len());
        let mut weights = source
            .weights
            .is_some()
            .then(|| Vec::with_capacity(sums.len()));
        for (sum, mask, count) in sums {
            let grid = sum / f32::from(count) - Vec3::splat((n - 1) as f32 * 0.5);
            points.push((self.center + grid * self.step) / scale);
            if let Some(w) = &mut weights {
                w.push((mask / f32::from(count)).round() as u8);
            }
        }
        if let (Some(old), Some(mask)) = (&source.weights, &mut weights) {
            // Interpolation alone can turn a fully protected peak into a
            // partially editable one. Project each nonzero sample onto its
            // closest local cell vertex and keep the greater protection.
            for (&p, &w) in source.cage.points.iter().zip(old) {
                if w == 0 {
                    continue;
                }
                let p = p * scale;
                let grid = (p - self.center) / self.step + Vec3::splat((n - 1) as f32 * 0.5);
                let [x, y, z] = grid.floor().as_uvec3().to_array().map(|v| v as usize);
                let cells = |i: usize| i.saturating_sub(1)..=(i + 1).min(n - 2);
                let mut best = None;
                let mut dist = self.step * self.step * 1.5;
                for k in cells(z) {
                    for j in cells(y) {
                        for i in cells(x) {
                            let Some(v) = ids[i + n * (j + n * k)] else {
                                continue;
                            };
                            let d = (points[v] * scale).distance_squared(p);
                            if d < dist {
                                dist = d;
                                best = Some(v);
                            }
                        }
                    }
                }
                if let Some(v) = best {
                    mask[v] = mask[v].max(w);
                }
            }
        }
        Surface {
            cage: Cage {
                points,
                faces: Arc::new(faces),
                smooth: true,
            },
            weights,
        }
        .finish()
    }
}

pub(crate) fn remesh(n: &Node, level: u8) -> Result<SculptMesh> {
    let size = *SIZES.get(level as usize).ok_or(RESOLUTION)?;
    let input = Surface::new(n);
    input.cage.validate()?;
    if !oriented_closed(&input.cage.faces) {
        return Err(CLOSED);
    }
    let scale = n.pose.scale;
    let mut grid = Grid::new(&input, scale, size)?;
    let mid = DVec3::splat((grid.side - 1) as f64 * 0.5);
    let points: Vec<_> = input
        .cage
        .points
        .iter()
        .map(|&p| (p * scale - grid.center).as_dvec3() / f64::from(grid.step) + mid)
        .collect();
    for axis in 0..3 {
        grid.cast(&input, &points, axis);
    }
    grid.extract(scale, &input)
}
