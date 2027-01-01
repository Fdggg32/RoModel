//! Compact, depth-tested scene thumbnails with no persistent graphics context.
use crate::{
    mesh,
    scene::{Scene, COLORS},
};
use glam::{vec2, vec3, Mat3, Quat, Vec2, Vec3};
use std::f32::consts::TAU;
pub(crate) struct Facet {
    pub p: [Vec2; 3],
    pub colors: [[u8; 4]; 3],
}
#[derive(Default)]
pub(crate) struct Thumbnail {
    pub facets: Vec<Facet>,
    #[cfg(target_os = "android")]
    pub android_pixels: Vec<i32>,
    pub size: Vec2,
    pub objects: usize,
    pub visible: usize,
    pub triangles: usize,
}
pub(crate) fn rgb(c: u32) -> Vec3 {
    let [_, r, g, b] = c.to_be_bytes();
    vec3(r as f32, g as f32, b as f32)
}
pub(crate) fn color(c: Vec3) -> [u8; 4] {
    [c.x as u8, c.y as u8, c.z as u8, 255]
}
impl Thumbnail {
    pub fn from_scene(s: &Scene) -> Self {
        let mut out = Self {
            objects: s.nodes.len(),
            ..Default::default()
        };
        for n in s.nodes.iter().filter(|n| n.visible) {
            out.visible += 1;
            out.triangles += n.mesh().indices.len() / 3;
        }
        let mut faces = Vec::new();
        let (right, up, back) = s.camera.basis();
        let view = Mat3::from_cols(right, up, back).transpose();
        let light = vec3(-0.52, 0.72, 0.49).normalize();
        let half = (light + Vec3::Z).normalize();
        for n in s.nodes.iter().filter(|n| n.visible) {
            let m = n
                .sculpt
                .as_deref()
                .unwrap_or_else(|| mesh::thumbnail(n.shape));
            let model = n.pose.matrix();
            let normals = view * Mat3::from_mat4(model).inverse().transpose();
            let pts: Vec<_> = m
                .points
                .iter()
                .map(|&v| view * model.transform_point3(v))
                .collect();
            let col = rgb(COLORS[n.color]);
            let shades: Vec<_> = m
                .normals
                .iter()
                .map(|&v| {
                    let v = (normals * v).normalize_or_zero();
                    let diffuse = 0.54 + 0.52 * v.dot(light).max(0.) + v.y * 0.14;
                    let highlight = v.dot(half).max(0.).powi(32) * if n.gloss { 81. } else { 34. };
                    let edge = (1. - v.z.clamp(0., 1.)).powi(3);
                    col * diffuse + vec3(32., 54., 83.) * edge + Vec3::splat(highlight)
                })
                .collect();
            for f in m.indices.chunks_exact(3) {
                let indices = [f[0], f[1], f[2]].map(usize::from);
                let [a, b, c] = indices.map(|i| pts[i]);
                let z = (b - a).cross(c - a).z;
                if z.abs() < 1e-10
                    || (z < 0. && n.shape != mesh::Shape::Plane && n.sculpt.is_none())
                {
                    continue;
                }
                // Never silently remove parts from the thumbnail. For unusually
                // heavy scenes show real object and triangle counts instead.
                if faces.len() >= 14000 {
                    return out;
                }
                faces.push(([a, b, c], indices.map(|i| shades[i])));
            }
        }
        if !faces.is_empty() {
            out.raster(&faces);
        }
        out
    }
    fn raster(&mut self, faces: &[([Vec3; 3], [Vec3; 3])]) {
        let mut lo = Vec2::splat(f32::INFINITY);
        let mut hi = -lo;
        for (p, _) in faces {
            for v in p {
                lo = lo.min(v.truncate());
                hi = hi.max(v.truncate());
            }
        }
        let extent = (hi - lo).max(Vec2::splat(0.0001));
        let factor = 208. / extent.max_element();
        let dim = (extent * factor)
            .ceil()
            .clamp(Vec2::ONE, Vec2::splat(208.))
            .as_uvec2();
        let (w, h) = (dim.x as usize, dim.y as usize);
        let mut pixels = vec![(f32::NEG_INFINITY, Vec3::ZERO); w * h];
        for &(points, [ca, cb, cc]) in faces {
            let [a, b, c] = points.map(|p| (p.truncate() - lo) * factor);
            let det = (b - a).perp_dot(c - a);
            if det.abs() < 0.0001 {
                continue;
            }
            let min = a.min(b).min(c).as_uvec2();
            let max = a.max(b).max(c).ceil().as_uvec2().min(dim);
            for y in min.y..max.y {
                let row = y as usize * w;
                for x in min.x..max.x {
                    let d = vec2(x as f32 + 0.5, y as f32 + 0.5) - a;
                    let v = d.perp_dot(c - a) / det;
                    let t = (b - a).perp_dot(d) / det;
                    let u = 1. - v - t;
                    if u.min(t).min(v) < -0.00001 {
                        continue;
                    }
                    let z = u * points[0].z + v * points[1].z + t * points[2].z;
                    let px = &mut pixels[row + x as usize];
                    if z > px.0 {
                        *px = (z, u * ca + v * cb + t * cc);
                    }
                }
            }
        }
        self.size = vec2(w as f32, h as f32);
        #[cfg(target_os = "android")]
        {
            self.android_pixels.reserve(w * h + 2);
            self.android_pixels.extend([w as i32, h as i32]);
            for row in pixels.chunks_exact(w).rev() {
                self.android_pixels.extend(row.iter().map(|(z, c)| {
                    if !z.is_finite() {
                        return 0;
                    }
                    let [r, g, b, a] = color(*c);
                    i32::from_be_bytes([a, r, g, b])
                }));
            }
        }
        // Fit scanline colour ramps to the shared HUD buffer.
        for step in [1, 2, 4] {
            self.facets.clear();
            for y in (0..h).step_by(step) {
                let row = &pixels[y * w..(y + 1) * w];
                let mut x = 0;
                while x < w {
                    let (z, start) = row[x];
                    if !z.is_finite() {
                        x += step;
                        continue;
                    }
                    let mut end = x + step;
                    let mut floor = Vec3::splat(f32::NEG_INFINITY);
                    let mut ceil = -floor;
                    while end < w && row[end].0.is_finite() {
                        let delta = row[end].1 - start;
                        let dx = (end - x) as f32;
                        floor = floor.max((delta - 6.) / dx);
                        ceil = ceil.min((delta + 6.) / dx);
                        if floor.cmpgt(ceil).any()
                            || (row[end].1 - row[end - step].1).abs().max_element() > 32.
                        {
                            break;
                        }
                        end += step;
                    }
                    let top = h - y;
                    let a = vec2(x as f32, top.saturating_sub(step) as f32) - self.size * 0.5;
                    let c = vec2(end.min(w) as f32, top as f32) - self.size * 0.5;
                    let b = vec2(c.x, a.y);
                    let d = vec2(a.x, c.y);
                    let (l, r) = (color(start), color(row[end - step].1));
                    self.facets.push(Facet {
                        p: [a, b, c],
                        colors: [l, r, r],
                    });
                    self.facets.push(Facet {
                        p: [a, c, d],
                        colors: [l, r, l],
                    });
                    x = end;
                }
            }
            if self.facets.len() <= 7500 {
                return;
            }
        }
    }
    // Parametric trefoil sculpture with two rim lights on the cover.
    pub fn knot() -> Self {
        const RINGS: usize = 208;
        const SIDES: usize = 36;
        let rotation = Quat::from_rotation_z(-0.41)
            * Quat::from_rotation_x(0.88)
            * Quat::from_rotation_y(-0.28);
        let curve = |t: f32| {
            let (s, c) = (2. * t).sin_cos();
            let r = 2.08 + 0.85 * (3. * t).cos();
            rotation * vec3(r * c, r * s, 1.16 * (3. * t).sin())
        };
        let mut samples = Vec::with_capacity(RINGS * SIDES);
        let light = vec3(-0.52, 0.77, 0.43).normalize();
        let half = vec3(-0.24, 0.75, 0.62).normalize();
        let rim = vec3(0.68, -0.18, 0.71).normalize();
        let mut lo = Vec2::splat(f32::INFINITY);
        let mut hi = -lo;
        for i in 0..RINGS {
            let t = TAU * i as f32 / RINGS as f32;
            let center = curve(t);
            let tangent = (curve(t + 0.001) - curve(t - 0.001)).normalize();
            let radial = (center - tangent * center.dot(tangent)).normalize();
            let cross = tangent.cross(radial);
            for j in 0..SIDES {
                let (s, c) = (TAU * j as f32 / SIDES as f32).sin_cos();
                let normal = radial * c + cross * s;
                let p = center + normal * 0.68;
                let hue = ((p.x - 0.22 * p.y) * 0.21 + 0.5).clamp(0., 1.);
                let base = rgb(0x13e4fa)
                    .lerp(rgb(0x426aff), (hue * 1.75).min(1.))
                    .lerp(rgb(0x9959ff), (hue * 2. - 1.).max(0.));
                let value = 0.48 + normal.dot(light).max(0.) * 0.59 + 0.11 * p.z;
                let shine = normal.dot(half).max(0.).powi(19) * 0.88
                    + normal.dot(rim).max(0.).powi(21) * 0.55;
                let edge = (1. - normal.z.clamp(0., 1.)).powi(3);
                let tone = base * value + rgb(0xddeaff) * shine + rgb(0x66dfff) * edge;
                samples.push((p, color(tone * if i % 2 == 0 { 1. } else { 0.84 })));
                lo = lo.min(p.truncate());
                hi = hi.max(p.truncate());
            }
        }
        let mut faces = Vec::new();
        for i in 0..RINGS {
            for j in 0..SIDES {
                let idx = |r: usize, k: usize| (r % RINGS) * SIDES + k % SIDES;
                let (a, b, c, d) = (idx(i, j), idx(i + 1, j), idx(i + 1, j + 1), idx(i, j + 1));
                for ids in [[a, d, c], [a, c, b]] {
                    let p = ids.map(|id| samples[id].0);
                    if (p[1] - p[0]).cross(p[2] - p[0]).z > 0. {
                        faces.push((
                            p[0].z + p[1].z + p[2].z,
                            Facet {
                                p: p.map(|q| (q.truncate() - (hi + lo) * 0.5) * vec2(1., -1.)),
                                colors: ids.map(|id| samples[id].1),
                            },
                        ));
                    }
                }
            }
        }
        faces.sort_unstable_by(|a, b| a.0.total_cmp(&b.0));
        Self {
            size: hi - lo,
            facets: faces.into_iter().map(|f| f.1).collect(),
            ..Default::default()
        }
    }
}
