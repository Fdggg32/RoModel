//! Local geometry import. Never resolve paths supplied by an asset.
use crate::{
    mesh::Shape,
    model::{self, Cage, Face},
    scene::{self, Node, Scene},
    storage,
};
use glam::Vec3;
use std::{collections::HashMap, path::Path, sync::Arc};
mod gltf;
type Result<T> = std::result::Result<T, &'static str>;
const BAD: &str = "ملف غير صالح أو بيانات ناقصة";
const LARGE: &str = "تجاوز المجسّم حدود المشروع. قلّل التفاصيل وحاول مجددًا";
const UNSUPPORTED: &str = "نوع غير مدعوم. اختر OBJ أو STL أو GLB أو GLTF 2.0";
const EMPTY: &str = "لا توجد أوجه صالحة في الملف";
const BYTES: usize = 16 * 1024 * 1024;
const TRIANGLES: usize = 40000;

#[derive(Default)]
struct Part {
    points: Vec<Vec3>,
    ids: HashMap<[u32; 3], u16>,
    faces: Vec<Face>,
    count: usize,
}
#[derive(Default)]
struct Build {
    parts: Vec<Part>,
    total: usize,
}
impl Build {
    fn split(&mut self) -> Result<()> {
        if self.parts.last().is_some_and(|p| p.faces.is_empty()) {
            return Ok(());
        }
        if self.parts.len() >= scene::MAX {
            return Err(LARGE);
        }
        self.parts.push(Part::default());
        Ok(())
    }
    fn face(&mut self, v: &[Vec3]) -> Result<()> {
        if !(3..=128).contains(&v.len())
            || v.iter()
                .any(|p| !p.is_finite() || p.abs().max_element() > 1e15)
        {
            return Err(BAD);
        }
        self.total += v.len() - 2;
        if self.total > TRIANGLES {
            return Err(LARGE);
        }
        if v.len() == 3
            && (v[1] - v[0])
                .as_dvec3()
                .cross((v[2] - v[0]).as_dvec3())
                .length_squared()
                == 0.
        {
            return Ok(());
        }
        let key = |p: &Vec3| p.to_array().map(|n| if n == 0. { 0 } else { n.to_bits() });
        if self.parts.last().is_none_or(|p| {
            p.count + v.len() - 2 > model::MAX_INDICES / 3
                || (p.points.len() + v.len() > model::MAX_POINTS
                    && p.points.len() + v.iter().filter(|x| !p.ids.contains_key(&key(x))).count()
                        > model::MAX_POINTS)
        }) {
            self.split()?;
        }
        let p = self.parts.last_mut().ok_or(BAD)?;
        p.count += v.len() - 2;
        let mut ids = Vec::with_capacity(v.len());
        for x in v {
            let id = *p.ids.entry(key(x)).or_insert_with(|| {
                p.points.push(*x);
                (p.points.len() - 1) as u16
            });
            ids.push(id);
        }
        if v.len() == 3 {
            p.faces.push(Face::triangle(ids[0], ids[1], ids[2]));
        } else {
            // Tessellate in a unit frame so CAD units don't affect the ear tolerance.
            let span = v
                .iter()
                .map(|x| (*x - v[0]).abs().max_element())
                .fold(0., f32::max);
            if span <= 0. {
                return Err(BAD);
            }
            let local: Vec<_> = v.iter().map(|x| (*x - v[0]) / span).collect();
            let mut faces = Vec::new();
            model::polygon(&local, (0..v.len() as u16).collect(), &mut faces).map_err(|_| BAD)?;
            p.faces.extend(
                faces
                    .into_iter()
                    .map(|f| Face(f.0.map(|i| ids[i as usize]))),
            );
        }
        Ok(())
    }
    fn finish(self) -> Result<Scene> {
        let bounds = |points: &[Vec3]| {
            points.iter().fold(
                (Vec3::splat(f32::INFINITY), Vec3::splat(f32::NEG_INFINITY)),
                |(lo, hi), &p| (lo.min(p), hi.max(p)),
            )
        };
        let (lo, hi) = self
            .parts
            .iter()
            .map(|p| bounds(&p.points))
            .reduce(|a, b| (a.0.min(b.0), a.1.max(b.1)))
            .ok_or(EMPTY)?;
        let span = (hi - lo).max_element();
        if !(1e-14..=2e15).contains(&span) {
            return Err(EMPTY);
        }
        let scale = 2.6 / span;
        let origin = (hi + lo) * 0.5;
        let target = Vec3::Y * ((hi.y - lo.y) * 0.5 * scale + 0.015);
        let mut s = Scene::default();
        s.camera.target = target;
        s.camera.dist = 5.6;
        for part in self.parts.into_iter().filter(|p| !p.faces.is_empty()) {
            let (a, b) = bounds(&part.points);
            let mid = (a + b) * 0.5;
            let points = part.points.into_iter().map(|p| (p - mid) * scale).collect();
            let cage = Arc::new(Cage {
                points,
                faces: Arc::new(part.faces),
                smooth: false,
            });
            let mut node = Node::new(Shape::Plane, (mid - origin) * scale + target, 1., 8);
            node.sculpt = Some(Arc::new(cage.mesh().map_err(|_| BAD)?));
            s.nodes.push(node);
        }
        if s.nodes.is_empty() {
            return Err(EMPTY);
        }
        s.selected = Some(0);
        Ok(s)
    }
}
fn number(s: Option<&str>) -> Result<f32> {
    s.and_then(|v| v.parse::<f32>().ok())
        .filter(|v| v.is_finite())
        .ok_or(BAD)
}
fn xyz<'a>(mut words: impl Iterator<Item = &'a str>) -> Result<Vec3> {
    Ok(Vec3::new(
        number(words.next())?,
        number(words.next())?,
        number(words.next())?,
    ))
}
fn text(data: &[u8]) -> Result<&str> {
    Ok(std::str::from_utf8(data)
        .map_err(|_| BAD)?
        .trim_start_matches('\u{feff}'))
}
fn obj(data: &[u8], out: &mut Build) -> Result<()> {
    let mut points = Vec::new();
    for line in text(data)?.lines() {
        let mut words = line
            .split('#')
            .next()
            .unwrap_or("")
            .split_ascii_whitespace();
        match words.next() {
            Some("v") => {
                if points.len() >= 200000 {
                    return Err(LARGE);
                }
                points.push(xyz(words)?)
            }
            Some("o" | "g") => out.split()?,
            Some("f") => {
                let mut face = Vec::new();
                for token in words {
                    if face.len() >= 128 {
                        return Err(LARGE);
                    }
                    let raw = token
                        .split('/')
                        .next()
                        .ok_or(BAD)?
                        .parse::<i64>()
                        .map_err(|_| BAD)?;
                    let index = if raw < 0 {
                        points.len() as i64 + raw
                    } else {
                        raw - 1
                    };
                    face.push(
                        *points
                            .get(usize::try_from(index).map_err(|_| BAD)?)
                            .ok_or(BAD)?,
                    );
                }
                out.face(&face)?;
            }
            _ => {}
        }
    }
    Ok(())
}
fn u32le(b: &[u8]) -> Result<usize> {
    Ok(u32::from_le_bytes(b.get(..4).ok_or(BAD)?.try_into().map_err(|_| BAD)?) as usize)
}
fn point(b: &[u8]) -> Result<Vec3> {
    let f = |i| f32::from_le_bytes([b[i], b[i + 1], b[i + 2], b[i + 3]]);
    if b.len() < 12 {
        return Err(BAD);
    }
    Ok(Vec3::new(f(0), f(4), f(8)))
}
fn stl(data: &[u8], out: &mut Build) -> Result<()> {
    if data.len() >= 84
        && (data.len() - 84).is_multiple_of(50)
        && u32le(&data[80..])? == (data.len() - 84) / 50
    {
        for tri in data[84..].chunks_exact(50) {
            out.face(&[point(&tri[12..])?, point(&tri[24..])?, point(&tri[36..])?])?;
        }
        return Ok(());
    }
    let mut facet = false;
    let mut v = Vec::new();
    for line in text(data)?.lines() {
        let mut words = line.split_ascii_whitespace();
        let Some(tag) = words.next() else { continue };
        match tag.to_ascii_lowercase().as_str() {
            "solid" if !facet => out.split()?,
            "endsolid" if !facet => {}
            "facet" if !facet => facet = true,
            "outer" | "endloop" if facet => {}
            "vertex" if facet && v.len() < 3 => v.push(xyz(words)?),
            "endfacet" if facet && v.len() == 3 => {
                out.face(&v)?;
                v.clear();
                facet = false;
            }
            _ => return Err(BAD),
        }
    }
    if facet {
        return Err(BAD);
    }
    Ok(())
}
pub fn parse(name: &str, data: &[u8], attachments: &HashMap<String, Vec<u8>>) -> Result<Scene> {
    if data.len() > BYTES
        || attachments.len() > 16
        || attachments.values().map(Vec::len).sum::<usize>() > BYTES - data.len()
    {
        return Err(LARGE);
    }
    let mut out = Build::default();
    match name
        .rsplit('.')
        .next()
        .unwrap_or("")
        .to_ascii_lowercase()
        .as_str()
    {
        "obj" => obj(data, &mut out)?,
        "stl" => stl(data, &mut out)?,
        "glb" | "gltf" => gltf::read(data, attachments, &mut out)?,
        _ => return Err(UNSUPPORTED),
    }
    out.finish()
}
/// Called on the Android I/O worker. Project ids include orphaned backups.
pub fn save_new(root: &Path, scene: &Scene) -> Result<u32> {
    const SAVE: &str = "تعذّر حفظ المشروع المستورد";
    let mut max = 0u32;
    for f in std::fs::read_dir(root).map_err(|_| SAVE)? {
        let f = f.map_err(|_| SAVE)?.file_name();
        if let Some((id, "json" | "bak")) = f
            .to_str()
            .and_then(|n| n.strip_prefix("studio-"))
            .and_then(|n| n.split_once('.'))
        {
            if let Ok(id) = id.parse::<u32>() {
                max = max.max(id)
            }
        }
    }
    let id = max.checked_add(1).ok_or(SAVE)?;
    let path = root.join(format!("studio-{id}.json"));
    storage::Revision::default()
        .commit(&path, scene)
        .map_err(|_| SAVE)?;
    Ok(id)
}

/// Attachment names are lookup keys only. The picker supplies numbered copies.
pub fn from_picker(root: &Path, cache: &Path, names: &str) -> Result<u32> {
    let names: Vec<String> = serde_json::from_str(names).map_err(|_| BAD)?;
    if names.is_empty() || names.len() > 17 {
        return Err(BAD);
    }
    let mut left = BYTES;
    let mut main = None;
    let mut attachments = HashMap::new();
    for (i, name) in names.into_iter().enumerate() {
        let path = cache.join(i.to_string());
        let size = std::fs::metadata(&path).map_err(|_| BAD)?.len();
        if size > left as u64 {
            return Err(LARGE);
        }
        left -= size as usize;
        let bytes = std::fs::read(path).map_err(|_| BAD)?;
        if name.to_ascii_lowercase().ends_with(".bin") {
            if attachments.insert(name, bytes).is_some() {
                return Err(BAD);
            }
        } else if main.replace((name, bytes)).is_some() {
            return Err("اختر مجسّمًا واحدًا في كل مرة");
        }
    }
    let (name, bytes) = main.ok_or(UNSUPPORTED)?;
    let scene = parse(&name, &bytes, &attachments)?;
    save_new(root, &scene)
}

#[cfg(test)]
mod tests;
