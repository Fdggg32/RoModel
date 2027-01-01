//! Shared topology checks for the solid tools and boundary repair.
use super::*;
use glam::DVec3;

pub(super) fn oriented_closed(faces: &[Face]) -> bool {
    let mut seen = BTreeSet::new();
    for (a, b) in faces.iter().flat_map(|f| f.edges()) {
        if !seen.insert((a, b)) {
            return false;
        }
    }
    !seen.is_empty() && seen.iter().all(|&(i, j)| seen.contains(&(j, i)))
}

/// Tessellate a simple boundary with its original winding. Including points
/// lying on a candidate diagonal prevents T-junctions along split cell edges.
pub(crate) fn polygon(points: &[Vec3], mut ids: Vec<u16>, out: &mut Vec<Face>) -> Result<()> {
    if ids.len() < 3 || ids.len() > 512 {
        return Err(INVALID);
    }
    let at = |i: u16| points[i as usize].as_dvec3();
    let origin = at(ids[0]);
    let normal = ids
        .iter()
        .copied()
        .zip(ids.iter().copied().cycle().skip(1))
        .map(|(i, j)| (at(i) - origin).cross(at(j) - origin))
        .sum::<DVec3>()
        .normalize_or_zero();
    let area = |i, j, k| (at(j) - at(i)).cross(at(k) - at(i)).dot(normal);
    let valid = |i, j, k| area(i, j, k) > 1.1e-10 + 3.0e-7 * at(i).distance(at(k));
    while ids.len() > 3 {
        if ids.len() == 4 && (0..4).all(|i| valid(ids[i], ids[(i + 1) % 4], ids[(i + 2) % 4])) {
            out.push(Face([ids[0], ids[1], ids[2], ids[3]]));
            return Ok(());
        }
        let ear = (0..ids.len())
            .find_map(|i| {
                let (a, b, c) = (
                    ids[(i + ids.len() - 1) % ids.len()],
                    ids[i],
                    ids[(i + 1) % ids.len()],
                );
                if !valid(a, b, c) {
                    return None;
                }
                if ids.iter().copied().any(|j| {
                    j != a
                        && j != b
                        && j != c
                        && area(a, b, j) >= -1.0e-7
                        && area(b, c, j) >= -1.0e-7
                        && area(c, a, j) >= -1.0e-7
                }) {
                    return None;
                }
                Some((i, Face::triangle(a, b, c)))
            })
            .ok_or(INVALID)?;
        ids.remove(ear.0);
        out.push(ear.1);
    }
    if !valid(ids[0], ids[1], ids[2]) {
        return Err(INVALID);
    }
    out.push(Face::triangle(ids[0], ids[1], ids[2]));
    Ok(())
}

const BORDER: &str = "اختر حافة فتحة واحدة";
const WELD: &str = "حدّد رأسين أو أكثر";

impl Cage {
    // Drop unused corners and rebuild the dense ID table on topology edits.
    fn remap(&mut self, faces: Vec<Face>) -> Result<()> {
        if faces.is_empty() {
            return Err("أبق وجهًا واحدًا على الأقل");
        }
        let mut edges = BTreeSet::new();
        let mut sets = BTreeSet::new();
        let mut table = vec![u16::MAX; self.points.len()];
        let mut points = Vec::new();
        let mut next = Vec::new();
        for f in faces {
            let mut key = f.ids().to_vec();
            key.sort_unstable();
            if !sets.insert(key) || !f.edges().all(|e| edges.insert(e)) {
                return Err(INVALID);
            }
            let ids = f.0.map(|i| {
                let j = &mut table[i as usize];
                if *j == u16::MAX {
                    *j = points.len() as u16;
                    points.push(self.points[i as usize]);
                }
                *j
            });
            next.push(Face(ids));
        }
        self.points = points;
        self.faces = Arc::new(next);
        self.validate()
    }
    pub(super) fn remove_faces(&mut self, parts: &[Part]) -> Result<()> {
        let ids: BTreeSet<_> = parts
            .iter()
            .filter_map(|p| match p {
                Part::Surface(i) => Some(*i),
                _ => None,
            })
            .collect();
        if ids.is_empty() {
            return Err(PICK);
        }
        let keep = self
            .faces
            .iter()
            .enumerate()
            .filter(|(i, _)| !ids.contains(i))
            .map(|(_, f)| *f)
            .collect();
        self.remap(keep)
    }
    pub(super) fn merge_points(&mut self, parts: &[Part]) -> Result<()> {
        let ids: BTreeSet<_> = parts
            .iter()
            .filter_map(|p| match p {
                Part::Point(i) => Some(*i),
                _ => None,
            })
            .collect();
        if ids.len() < 2 {
            return Err(WELD);
        }
        let target = *ids.first().unwrap();
        let center = ids.iter().map(|&i| self.points[i as usize]).sum::<Vec3>() / ids.len() as f32;
        let mut next = Vec::new();
        for f in self.faces.iter() {
            let mut path = Vec::with_capacity(4);
            for &i in f.ids() {
                let id = if ids.contains(&i) { target } else { i };
                if path.last() != Some(&id) {
                    path.push(id)
                }
            }
            if path.first() == path.last() {
                path.pop();
            }
            match *path.as_slice() {
                [a, b, c, d] => next.push(Face([a, b, c, d])),
                [a, b, c] => next.push(Face::triangle(a, b, c)),
                _ => (),
            }
        }
        self.points[target as usize] = center;
        self.remap(next)
    }
    /// Walk the selected open boundary in reverse to preserve the winding of
    /// adjacent faces. Reject forks rather than bridging unrelated holes.
    pub(super) fn fill(&mut self, part: Option<Part>) -> Result<()> {
        let Some(Part::Line(u, v)) = part else {
            return Err(BORDER);
        };
        let mut edges = BTreeSet::new();
        for (i, j) in self.faces.iter().flat_map(|f| f.edges()) {
            if !edges.remove(&(i, j)) && !edges.insert((j, i)) {
                return Err(INVALID);
            }
        }
        let start = if edges.contains(&(u, v)) {
            u
        } else if edges.contains(&(v, u)) {
            v
        } else {
            return Err(BORDER);
        };
        let mut around = BTreeMap::new();
        for (i, j) in edges {
            if around.insert(i, j).is_some() {
                return Err(BORDER);
            }
        }
        let mut path = vec![start];
        let mut current = start;
        loop {
            let k = around.remove(&current).ok_or(BORDER)?;
            if k == start {
                break;
            }
            path.push(k);
            current = k;
        }
        let mut next = (*self.faces).clone();
        polygon(&self.points, path, &mut next)?;
        self.remap(next)
    }
}
