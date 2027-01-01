//! Orbit of each canonical point under local reflections. Pair once on first
//! contact and keep the pairing fixed for the whole gesture, including Grab.
use crate::scene::Node;
use glam::Vec3;
use std::collections::HashMap;

#[derive(Default, Clone, Copy)]
struct Sample {
    delta: Vec3,
    weight: f32,
    count: u8,
}

pub(super) struct Mirrors {
    // Index of an orbit, and reflection into its positive octant. A zero
    // sign pins the normal component of a point on a mirror plane.
    links: Vec<(usize, Vec3)>,
    samples: Vec<Sample>,
}
impl Mirrors {
    pub fn new(node: &Node, axes: u8, canonical: &[usize]) -> Self {
        // Primitive ids remain stable after asymmetric sculpting. Edited
        // meshes instead use their current welded control coordinates.
        let mesh = node.mesh();
        let points = if mesh.model.is_some() {
            mesh.coordinates()
        } else {
            &node.shape.geometry().points
        };
        let mut links = vec![(0, Vec3::ONE); points.len()];
        let mut groups = HashMap::with_capacity(points.len());
        let mut count = 0;
        for (i, &point) in points.iter().enumerate() {
            if canonical[i] != i {
                continue;
            }
            let mut key = (point * 10000.).round().as_ivec3().to_array();
            let mut sign = Vec3::ONE;
            let mut side = 0;
            for axis in 0..3 {
                if axes & (1 << axis) != 0 {
                    if key[axis] < 0 {
                        side |= 1 << axis;
                    }
                    sign[axis] = key[axis].signum() as f32;
                    key[axis] = key[axis].abs();
                }
            }
            let (id, taken) = groups.entry(key).or_insert_with(|| {
                count += 1;
                (count - 1, 0u8)
            });
            // Do not weld unrelated vertices at the same location.
            let slot = if *taken & (1 << side) == 0 {
                *taken |= 1 << side;
                *id
            } else {
                count += 1;
                count - 1
            };
            links[i] = (slot, sign);
        }
        Self {
            links,
            samples: vec![Sample::default(); count],
        }
    }

    // Use the strongest footprint only, averaging exact ties in reflected
    // space. A stroke crossing a plane must not stamp the seam twice.
    pub fn gather(&mut self, inside: &[usize], weights: &[f32], motion: impl Fn(usize) -> Vec3) {
        self.samples.fill(Sample::default());
        for &i in inside {
            let (slot, sign) = self.links[i];
            let s = &mut self.samples[slot];
            let w = weights[i];
            if w > s.weight {
                *s = Sample {
                    delta: sign * motion(i),
                    weight: w,
                    count: 1,
                };
            } else if w == s.weight && w > 0. {
                s.delta += sign * motion(i);
                s.count += 1;
            }
        }
    }

    pub fn weight(&self, index: usize) -> f32 {
        self.samples[self.links[index].0].weight
    }
    pub fn delta(&self, index: usize) -> Vec3 {
        let (slot, sign) = self.links[index];
        let sample = self.samples[slot];
        sign * sample.delta / f32::from(sample.count.max(1))
    }
}
