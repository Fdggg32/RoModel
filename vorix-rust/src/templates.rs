//! Templates consist entirely of editable native primitives.
use crate::{
    mesh::Shape::{self, *},
    scene::{Node, Scene},
};
use glam::{vec3 as v, Vec3};
use std::f32::consts::{FRAC_PI_2, FRAC_PI_4, PI};
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Template {
    Empty,
    Example,
    Robot,
    Island,
    Rocket,
}
impl Template {
    pub const CARDS: [Self; 3] = [Self::Robot, Self::Island, Self::Rocket];
    pub fn title(self) -> &'static str {
        match self {
            Self::Robot => "روبوت",
            Self::Island => "جزيرة الصنوبر",
            Self::Rocket => "صاروخ",
            Self::Empty => "مشهد فارغ",
            Self::Example => "مشهد تجريبي",
        }
    }
    pub fn scene(self) -> Scene {
        let mut s = Scene::default();
        let mut part = |shape: Shape, c: usize, p: Vec3, scale: Vec3, rot: Vec3| {
            let c = if self == Self::Robot && c == 7 { 12 } else { c };
            let mut n = Node::new(shape, p, 1., c);
            n.pose.scale = scale;
            n.pose.rot = rot;
            n.gloss = matches!(c, 0 | 1 | 4 | 7 | 11 | 12);
            s.nodes.push(n);
        };
        let z = Vec3::ZERO;
        let front = Vec3::X * FRAC_PI_2;
        let (yaw, pitch, dist, target) = match self {
            Self::Empty => return s,
            Self::Example => return Scene::demo(),
            Self::Robot => {
                part(Sphere, 8, v(0., 1.93, 0.), v(1.51, 1.27, 1.34), z);
                part(Sphere, 11, v(0., 1.96, 0.38), v(1.31, 0.98, 0.88), z);
                part(Capsule, 8, v(0., 0.91, 0.), v(1.15, 0.84, 0.95), z);
                part(Sphere, 7, v(0., 0.88, 0.24), v(0.72, 0.57, 0.43), z);
                part(Cylinder, 1, v(0., 0.88, 0.49), v(0.21, 0.06, 0.21), front);
                part(Cylinder, 10, v(0., 2.76, 0.), v(0.09, 0.38, 0.09), z);
                part(Sphere, 1, v(0., 3.01, 0.), Vec3::splat(0.26), z);
                for t in [-1., 1.] {
                    part(
                        Capsule,
                        1,
                        v(t * 0.264, 1.99, 0.874),
                        v(0.175, 0.20, 0.1),
                        z,
                    );
                    part(Sphere, 7, v(t * 0.866, 1.93, -0.03), v(0.30, 0.57, 0.52), z);
                    part(
                        Capsule,
                        8,
                        v(t * 0.64, 0.88, 0.),
                        v(0.35, 0.5, 0.43),
                        Vec3::Z * t * 0.43,
                    );
                    part(Sphere, 7, v(t * 0.79, 0.56, 0.), Vec3::splat(0.30), z);
                    part(Sphere, 7, v(t * 0.31, 0.22, 0.10), v(0.47, 0.36, 0.65), z);
                }
                (0.37, 0.18, 6.1, 1.52)
            }
            Self::Island => {
                part(Cylinder, 2, v(0., 1.12, 0.), v(4.65, 0.34, 4.25), z);
                part(Cone, 10, v(0., 0.51, 0.), v(4.52, 0.92, 4.15), Vec3::X * PI);
                part(Sphere, 0, v(-0.65, 1.29, 1.), v(1.55, 0.095, 0.84), z);
                for (x, d, c, k) in [
                    (-1.26, -0.68, 1, 1.09),
                    (-0.25, -1., 2, 0.84),
                    (1.37, -0.83, 1, 0.72),
                    (-1.71, 0.13, 2, 0.57),
                ] {
                    part(
                        Cylinder,
                        10,
                        v(x, 1.3 + 0.31 * k, d),
                        v(0.23, 0.62, 0.23) * k,
                        z,
                    );
                    for i in 0..3 {
                        let a = i as f32;
                        part(
                            Cone,
                            c,
                            v(x, 1.3 + (0.86 + 0.50 * a) * k, d),
                            v(1.13 - a * 0.19, 1.04, 1.13 - a * 0.19) * k,
                            z,
                        );
                    }
                }
                part(Cube, 3, v(0.72, 1.76, 0.42), v(1.06, 0.91, 0.94), z);
                part(Pyramid, 5, v(0.72, 2.53, 0.42), v(1.53, 0.72, 1.46), z);
                part(Cube, 10, v(0.69, 1.63, 0.91), v(0.30, 0.63, 0.07), z);
                part(Cube, 8, v(1., 2.64, 0.24), v(0.21, 0.76, 0.24), z);
                for i in 0..3 {
                    part(
                        Cylinder,
                        8,
                        v(0.69, 1.33, 1.1 + 0.32 * i as f32),
                        v(0.38, 0.065, 0.22),
                        z,
                    );
                }
                (0.46, 0.44, 9.65, 1.8)
            }
            Self::Rocket => {
                part(Capsule, 8, v(0., 1.87, 0.), v(1.52, 1.7, 1.52), z);
                part(Cone, 4, v(0., 3.32, 0.), v(1.29, 1.24, 1.29), z);
                part(Ring, 4, v(0., 1.17, 0.), v(1.01, 0.65, 1.01), z);
                part(Ring, 0, v(0., 2.23, 0.61), Vec3::splat(0.56), front);
                part(Sphere, 11, v(0., 2.23, 0.61), v(0.43, 0.43, 0.28), z);
                part(Sphere, 1, v(-0.073, 2.31, 0.754), Vec3::splat(0.079), z);
                part(Cylinder, 10, v(0., 0.76, 0.), v(0.87, 0.34, 0.87), z);
                part(Cone, 3, v(0., 0.32, 0.), v(0.65, 0.58, 0.65), Vec3::X * PI);
                for t in [-1., 1.] {
                    part(
                        Capsule,
                        4,
                        v(t * 0.71, 0.96, 0.),
                        v(0.55, 1.05, 0.94),
                        Vec3::Z * t * 0.39,
                    );
                    part(
                        Pyramid,
                        4,
                        v(t * 0.83, 0.64, 0.),
                        v(0.64, 0.99, 0.64),
                        Vec3::Y * FRAC_PI_4,
                    );
                }
                (0.4, 0.19, 8.4, 2.03)
            }
        };
        s.selected = Some(0);
        s.camera.yaw = yaw;
        s.camera.pitch = pitch;
        s.camera.dist = dist;
        s.camera.target.y = target;
        s
    }
}
