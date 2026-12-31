//! Boundary representation CSG. Work in A's local coordinates in f64. The
//! explicit partition stack bounds native stack use even for a convex sphere.
use super::topology::{oriented_closed, polygon};
use super::*;
use glam::{DMat4, DVec3};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Boolean {
    Union,
    Subtract,
    Intersect,
}
const OPEN: &str = "اختر مجسمين مغلقين";
const EMPTY: &str = "النتيجة فارغة";
const APART: &str = "المجسمان لا يتداخلان";
const UNSAFE: &str = "تعذّر تكوين سطح مغلق";
const EPS: f64 = 1.0e-6;
const MERGE: f64 = 3.0e-6;
const FRAGMENTS: usize = 18000;
#[derive(Clone, Copy)]
struct Plane {
    n: DVec3,
    d: f64,
}
impl Plane {
    fn new(v: &[DVec3]) -> Self {
        let n = (v[1] - v[0]).cross(v[2] - v[0]).normalize_or_zero();
        Self { n, d: n.dot(v[0]) }
    }
    fn dist(self, p: DVec3) -> f64 {
        self.n.dot(p) - self.d
    }
}
struct Poly {
    plane: Plane,
    v: Vec<DVec3>,
}
fn boundaries(c: &Cage, m: DMat4) -> Result<Vec<Poly>> {
    c.validate()?;
    if !oriented_closed(&c.faces) {
        return Err(OPEN);
    }
    let points: Vec<_> = c
        .points
        .iter()
        .map(|p| m.transform_point3(p.as_dvec3()))
        .collect();
    let mut result = Vec::with_capacity(c.faces.len());
    for f in c.faces.iter() {
        let v: Vec<_> = f.ids().iter().map(|&i| points[i as usize]).collect();
        let plane = Plane::new(&v);
        if v.len() == 3
            || (plane.dist(v[3]).abs() < EPS
                && (0..4).all(|i| {
                    (v[(i + 1) % 4] - v[i])
                        .cross(v[(i + 2) % 4] - v[i])
                        .dot(plane.n)
                        > 0.
                }))
        {
            result.push(Poly { plane, v });
        } else {
            for t in f.tris() {
                let v = t.map(|i| points[i as usize]).to_vec();
                result.push(Poly {
                    plane: Plane::new(&v),
                    v,
                });
            }
        }
    }
    Ok(result)
}
#[derive(Clone, Copy)]
struct Rule {
    outside: bool,
    same_front: bool,
    opposite_front: bool,
}
impl Rule {
    fn for_operand(op: Boolean, first: bool) -> Self {
        // A owns coincident faces with matching normals in a union or an
        // intersection. Opposite touching walls disappear from the union.
        let (outside, same_front, opposite_front) = match (op, first) {
            (Boolean::Union, true) => (true, true, false),
            (Boolean::Union, false) => (true, false, false),
            (Boolean::Subtract, true) => (true, false, true),
            (Boolean::Subtract, false) => (false, true, true),
            (Boolean::Intersect, true) => (false, false, true),
            (Boolean::Intersect, false) => (false, true, true),
        };
        Self {
            outside,
            same_front,
            opposite_front,
        }
    }
}

fn partition(input: Vec<Poly>, s: Plane, rule: Option<Rule>) -> (Vec<Poly>, Vec<Poly>) {
    let mut front = Vec::new();
    let mut back = Vec::new();
    for poly in input {
        let mut lo = f64::INFINITY;
        let mut hi = f64::NEG_INFINITY;
        for &v in &poly.v {
            let d = s.dist(v);
            lo = lo.min(d);
            hi = hi.max(d);
        }
        if lo >= -EPS && hi <= EPS {
            if let Some(r) = rule {
                let forward = if s.n.dot(poly.plane.n) > 0. {
                    r.same_front
                } else {
                    r.opposite_front
                };
                if forward {
                    front.push(poly)
                } else {
                    back.push(poly)
                }
            }
        } else if lo >= -EPS {
            front.push(poly)
        } else if hi <= EPS {
            back.push(poly)
        } else {
            let mut positive = Vec::with_capacity(poly.v.len() + 1);
            let mut negative = Vec::with_capacity(poly.v.len() + 1);
            for (&a, &b) in poly.v.iter().zip(poly.v.iter().cycle().skip(1)) {
                let (x, y) = (s.dist(a), s.dist(b));
                if x >= -EPS {
                    positive.push(a)
                }
                if x <= EPS {
                    negative.push(a)
                }
                if (x > EPS && y < -EPS) || (x < -EPS && y > EPS) {
                    let p = a.lerp(b, x / (x - y));
                    positive.push(p);
                    negative.push(p);
                }
            }
            if positive.len() >= 3 {
                front.push(Poly {
                    plane: poly.plane,
                    v: positive,
                });
            }
            if negative.len() >= 3 {
                back.push(Poly {
                    plane: poly.plane,
                    v: negative,
                });
            }
        }
    }
    (front, back)
}
fn clip(source: Vec<Poly>, against: Vec<Poly>, rule: Rule) -> Result<Vec<Poly>> {
    let mut todo = vec![(source, against)];
    let mut output = Vec::new();
    let mut work = 0usize;
    while let Some((polys, mut walls)) = todo.pop() {
        // Use a spread of planes, instead of walking every latitude in order.
        let mut seed = 0x9e3779b9_u32;
        let mut first = polys;
        loop {
            work += first.len() + walls.len();
            if work > 14_000_000 || first.len() + walls.len() + output.len() > FRAGMENTS {
                return Err(LIMIT);
            }
            seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
            let p = walls.swap_remove(seed as usize % walls.len()).plane;
            let (front, back) = partition(first, p, Some(rule));
            let (outer, inner) = partition(walls, p, None);
            let mut branch = None;
            for (pieces, planes, outside) in [(front, outer, true), (back, inner, false)] {
                if pieces.is_empty() {
                    continue;
                }
                if planes.is_empty() {
                    if rule.outside == outside {
                        output.extend(pieces)
                    }
                } else if branch.is_none() {
                    branch = Some((pieces, planes))
                } else {
                    todo.push((pieces, planes))
                }
            }
            let Some((next, rest)) = branch else { break };
            first = next;
            walls = rest;
        }
    }
    Ok(output)
}

#[derive(Default)]
struct Weld {
    buckets: BTreeMap<[i32; 3], Vec<u16>>,
    points: Vec<DVec3>,
}
impl Weld {
    fn id(&mut self, p: DVec3) -> Result<u16> {
        let [x, y, z] = (p / MERGE).floor().as_ivec3().to_array();
        for a in x - 1..=x + 1 {
            for b in y - 1..=y + 1 {
                for c in z - 1..=z + 1 {
                    if let Some(ids) = self.buckets.get(&[a, b, c]) {
                        for &id in ids {
                            if self.points[id as usize].distance_squared(p) <= MERGE * MERGE {
                                return Ok(id);
                            }
                        }
                    }
                }
            }
        }
        if self.points.len() >= MAX_POINTS {
            return Err(LIMIT);
        }
        let id = self.points.len() as u16;
        self.points.push(p);
        self.buckets.entry([x, y, z]).or_default().push(id);
        Ok(id)
    }
}
fn edges(ids: &[u16]) -> impl Iterator<Item = (u16, u16)> + '_ {
    ids.iter().copied().zip(ids.iter().copied().cycle().skip(1))
}
fn assemble(polys: Vec<Poly>) -> Result<Cage> {
    if polys.is_empty() {
        return Err(EMPTY);
    }
    let mut w = Weld::default();
    let mut loops = Vec::new();
    let mut pending = BTreeSet::new();
    for f in polys {
        let mut ids = Vec::new();
        for point in f.v {
            let id = w.id(point)?;
            if ids.last() != Some(&id) {
                ids.push(id)
            }
        }
        if ids.first() == ids.last() {
            ids.pop();
        }
        if ids.len() < 3 {
            continue;
        }
        for (u, v) in edges(&ids) {
            if !pending.remove(&(v, u)) && !pending.insert((u, v)) {
                return Err(UNSAFE);
            }
        }
        loops.push(ids);
    }
    // A plane that split one polygon may have stopped before its neighbour.
    // Split only unmatched sides at the other boundary's vertices.
    let ends: BTreeSet<_> = pending.iter().flat_map(|&(a, b)| [a, b]).collect();
    let points: Vec<_> = w.points.iter().map(|p| p.as_vec3()).collect();
    let mut faces = Vec::new();
    let mut mids = Vec::new();
    for ids in loops {
        let mut path = Vec::with_capacity(ids.len());
        for (i, j) in edges(&ids) {
            path.push(i);
            if !pending.contains(&(i, j)) {
                continue;
            }
            let a = w.points[i as usize];
            let line = w.points[j as usize] - a;
            let d = line.length_squared();
            mids.clear();
            for &k in &ends {
                if k == i || k == j {
                    continue;
                }
                let delta = w.points[k as usize] - a;
                let t = delta.dot(line) / d;
                if t > 0. && t < 1. && (delta - t * line).length_squared() < MERGE * MERGE {
                    mids.push((t, k));
                }
            }
            mids.sort_unstable_by(|a, b| a.0.total_cmp(&b.0));
            path.extend(mids.iter().map(|p| p.1));
        }
        polygon(&points, path, &mut faces).map_err(|_| UNSAFE)?;
        if faces.len() > MAX_INDICES / 3 {
            return Err(LIMIT);
        }
    }
    if faces.is_empty() {
        return Err(EMPTY);
    }
    if !oriented_closed(&faces) {
        return Err(UNSAFE);
    }
    let cage = Cage {
        points,
        faces: Arc::new(faces),
        smooth: false,
    };
    cage.validate()?;
    Ok(cage)
}

fn volume(c: &Cage) -> f64 {
    c.faces
        .iter()
        .flat_map(|f| f.tris())
        .map(|t| {
            let [a, b, d] = t.map(|i| c.points[i as usize].as_dvec3());
            a.dot(b.cross(d)) / 6.
        })
        .sum()
}
pub(crate) fn boolean(a: &Node, b: &Node, op: Boolean) -> Result<Cage> {
    let left = Cage::of(a);
    let right = Cage::of(b);
    let transform = a.pose.matrix().as_dmat4().inverse() * b.pose.matrix().as_dmat4();
    let mut pieces = clip(
        boundaries(&left, DMat4::IDENTITY)?,
        boundaries(&right, transform)?,
        Rule::for_operand(op, true),
    )?;
    let mut rhs = clip(
        boundaries(&right, transform)?,
        boundaries(&left, DMat4::IDENTITY)?,
        Rule::for_operand(op, false),
    )?;
    if op == Boolean::Subtract {
        for p in &mut rhs {
            p.v.reverse()
        }
    }
    pieces.extend(rhs);
    let result = assemble(pieces)?;
    let v = volume(&result);
    if v <= 1e-10 {
        return Err(EMPTY);
    }
    if op == Boolean::Subtract && v >= volume(&left) - 1e-8 {
        return Err(APART);
    }
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    use glam::vec3;
    use Boolean::*;
    fn cube(x: f32) -> Node {
        Node::new(Shape::Cube, vec3(x, 0., 0.), 1., 1)
    }
    fn check(a: &Node, b: &Node, op: Boolean, expected: f64) {
        let c = boolean(a, b, op).unwrap_or_else(|e| panic!("{op:?} {expected} {e}"));
        let v = volume(&c);
        assert!((v - expected).abs() < 2e-5, "{op:?} {v} != {expected}");
        assert!(oriented_closed(&c.faces));
    }
    #[test]
    fn coplanar_touching_overlapping_identical_and_disjoint() {
        let a = cube(0.);
        for x in [0.2, 0.5, 0.91] {
            let b = cube(x);
            check(&a, &b, Union, 1. + x as f64);
            check(&a, &b, Subtract, x as f64);
            check(&a, &b, Intersect, 1. - x as f64);
        }
        check(&a, &a, Union, 1.);
        check(&a, &a, Intersect, 1.);
        assert!(matches!(boolean(&a, &a, Subtract), Err(EMPTY)));
        for x in [1., 2.] {
            check(&a, &cube(x), Union, 2.);
            assert!(boolean(&a, &cube(x), Intersect).is_err());
            assert!(boolean(&a, &cube(x), Subtract).is_err());
        }
    }
    #[test]
    fn rotated_non_uniform_through_cut_and_hollow_shell() {
        let mut a = cube(1.2);
        a.pose.scale = vec3(1.6, 1.3, 1.6);
        a.pose.rot.y = 0.36;
        let mut b = a.clone();
        b.pose.scale *= vec3(0.5, 2., 0.5);
        b.pose.rot.y += 0.7;
        for (op, v) in [(Union, 1.25), (Intersect, 0.25), (Subtract, 0.75)] {
            check(&a, &b, op, v)
        }
        b.pose.scale.y *= 0.25;
        for (op, v) in [(Union, 1.), (Intersect, 0.125), (Subtract, 0.875)] {
            check(&a, &b, op, v)
        }
    }
    #[test]
    fn curves_and_double_cut() {
        let a = cube(0.);
        let mut b = Node::new(Shape::Cylinder, Vec3::ZERO, 1., 2);
        b.pose.scale = vec3(0.5, 1.5, 0.5);
        let hole = 0.26f64.powi(2) * 16. * (std::f64::consts::PI / 16.).sin();
        check(&a, &b, Subtract, 1. - hole);
        let mut cut = a.clone();
        cut.sculpt = Some(Arc::new(
            Arc::new(boolean(&a, &b, Subtract).unwrap()).mesh().unwrap(),
        ));
        let mut block = cube(0.51);
        block.pose.rot.y = 0.27;
        assert!(boolean(&cut, &block, Subtract).is_ok());
    }
    #[test]
    fn closed_shape_sweep() {
        let a = cube(0.);
        for s in crate::mesh::SHAPES {
            if s == Shape::Plane {
                continue;
            }
            let b = Node::new(s, vec3(0.32, 0.12, 0.03), 0.87, 1);
            let vol =
                |op| volume(&boolean(&a, &b, op).unwrap_or_else(|e| panic!("{s:?} {op:?} {e}")));
            let overlap = vol(Intersect);
            assert!((vol(Subtract) + overlap - 1.).abs() < 1e-4);
            let bv = volume(&Cage::of(&b)) * b.pose.scale.element_product() as f64;
            assert!((vol(Union) + overlap - 1. - bv).abs() < 1e-4);
        }
    }
    #[test]
    fn nested_and_angled() {
        let mut a = cube(0.);
        a.pose.rot.y = -0.14;
        for shape in [Shape::Sphere, Shape::Cylinder, Shape::Ring, Shape::Capsule] {
            for size in [0.52, 0.82, 1.12] {
                let mut b = Node::new(shape, Vec3::ZERO, size, 1);
                if shape == Shape::Ring {
                    b.pose.rot = vec3(1.18, 0.98, 0.);
                }
                for op in [Subtract, Intersect, Union] {
                    let c = boolean(&a, &b, op);
                    if let Err(e) = c {
                        panic!("{shape:?} {size} {op:?} {e}")
                    }
                }
            }
        }
    }
}
