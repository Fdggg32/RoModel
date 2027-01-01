use super::*;
use glam::{Mat4, Quat};
use serde::Deserialize;
use std::collections::HashSet;
const BIN: &str = "حدّد ملف GLTF وملفات BIN التابعة له معًا";
const FEATURE: &str = "يتطلب الملف بيانات هندسية غير مدعومة. صدّر شبكة مثلثات غير مضغوطة";
#[derive(Deserialize)]
struct Asset {
    version: String,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct File {
    asset: Asset,
    buffers: Vec<Buffer>,
    buffer_views: Vec<View>,
    accessors: Vec<Accessor>,
    meshes: Vec<Mesh>,
    #[serde(default)]
    nodes: Vec<Object>,
    #[serde(default)]
    scenes: Vec<Stage>,
    #[serde(default)]
    scene: usize,
}
#[derive(Deserialize)]
struct Stage {
    #[serde(default)]
    nodes: Vec<usize>,
}
#[derive(Deserialize)]
struct Object {
    matrix: Option<[f32; 16]>,
    translation: Option<[f32; 3]>,
    scale: Option<[f32; 3]>,
    rotation: Option<[f32; 4]>,
    mesh: Option<usize>,
    #[serde(default)]
    children: Vec<usize>,
}
#[derive(Deserialize)]
struct Mesh {
    primitives: Vec<Primitive>,
}
#[derive(Deserialize)]
struct Primitive {
    attributes: HashMap<String, usize>,
    indices: Option<usize>,
    mode: Option<u32>,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Buffer {
    uri: Option<String>,
    byte_length: usize,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct View {
    buffer: usize,
    #[serde(default)]
    byte_offset: usize,
    byte_length: usize,
    byte_stride: Option<usize>,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Accessor {
    buffer_view: Option<usize>,
    #[serde(default)]
    byte_offset: usize,
    count: usize,
    component_type: u32,
    #[serde(rename = "type")]
    kind: String,
    sparse: Option<serde::de::IgnoredAny>,
}
fn unpack(input: &[u8]) -> Result<(&[u8], Option<&[u8]>)> {
    if !input.starts_with(b"glTF") {
        return Ok((input, None));
    }
    if input.len() < 20 || u32le(&input[4..])? != 2 || u32le(&input[8..])? != input.len() {
        return Err(BAD);
    }
    let mut rest = &input[12..];
    let mut doc = None;
    let mut bin = None;
    while !rest.is_empty() {
        if rest.len() < 8 {
            return Err(BAD);
        }
        let n = u32le(rest)?;
        let tag = &rest[4..8];
        rest = &rest[8..];
        if n % 4 != 0 || n > rest.len() {
            return Err(BAD);
        }
        let chunk = &rest[..n];
        rest = &rest[n..];
        match tag {
            b"JSON" if doc.is_none() => doc = Some(chunk),
            b"BIN\0" if bin.is_none() && doc.is_some() => bin = Some(chunk),
            _ if doc.is_none() || tag == b"JSON" || tag == b"BIN\0" => return Err(BAD),
            _ => {}
        }
    }
    Ok((doc.ok_or(BAD)?, bin))
}
fn base64(s: &str) -> Result<Vec<u8>> {
    let mut value = 0u32;
    let mut bits = 0;
    let mut out = Vec::with_capacity(s.len() / 4 * 3);
    let raw = s.trim_end_matches('=');
    if s.len() - raw.len() > 2
        || raw.len() % 4 == 1
        || (s.len() != raw.len() && !s.len().is_multiple_of(4))
    {
        return Err(BAD);
    }
    for c in raw.bytes() {
        let n = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            _ => return Err(BAD),
        };
        value = (value << 6) | u32::from(n);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push((value >> bits) as u8);
        }
    }
    Ok(out)
}
fn local_name(uri: &str) -> Result<String> {
    if uri.contains([':', '?', '#', '\\']) || uri.starts_with('/') {
        return Err(BIN);
    }
    let bytes = uri.rsplit('/').next().ok_or(BIN)?.as_bytes();
    let mut out = Vec::new();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' {
            let hex = bytes.get(i + 1..i + 3).ok_or(BIN)?;
            out.push(
                u8::from_str_radix(std::str::from_utf8(hex).map_err(|_| BIN)?, 16)
                    .map_err(|_| BIN)?,
            );
            i += 3;
        } else {
            out.push(bytes[i]);
            i += 1;
        }
    }
    String::from_utf8(out).map_err(|_| BIN)
}
struct Stream<'a> {
    bytes: &'a [u8],
    stride: usize,
    count: usize,
    kind: u32,
}
impl Stream<'_> {
    fn at(&self, i: usize) -> Result<&[u8]> {
        if i >= self.count {
            return Err(BAD);
        }
        Ok(&self.bytes[i * self.stride..])
    }
    fn index(&self, i: usize) -> Result<usize> {
        let b = self.at(i)?;
        match self.kind {
            5121 => Ok(b[0] as usize),
            5123 => Ok(u16::from_le_bytes([b[0], b[1]]) as usize),
            5125 => u32le(b),
            _ => Err(BAD),
        }
    }
}
impl File {
    fn stream<'a>(&self, data: &'a [Vec<u8>], i: usize, position: bool) -> Result<Stream<'a>> {
        let a = self.accessors.get(i).ok_or(BAD)?;
        if a.sparse.is_some() {
            return Err(FEATURE);
        }
        let size = match (position, a.kind.as_str(), a.component_type) {
            (true, "VEC3", 5126) => 12,
            (false, "SCALAR", 5121) => 1,
            (false, "SCALAR", 5123) => 2,
            (false, "SCALAR", 5125) => 4,
            _ => return Err(FEATURE),
        };
        let v = self
            .buffer_views
            .get(a.buffer_view.ok_or(FEATURE)?)
            .ok_or(BAD)?;
        let buf = data.get(v.buffer).ok_or(BAD)?;
        let bytes = buf
            .get(v.byte_offset..)
            .and_then(|b| b.get(..v.byte_length))
            .and_then(|b| b.get(a.byte_offset..))
            .ok_or(BAD)?;
        let stride = v.byte_stride.unwrap_or(size);
        if stride < size
            || stride > 252
            || a.count == 0
            || bytes.len() < size
            || a.count - 1 > (bytes.len() - size) / stride
        {
            return Err(BAD);
        }
        Ok(Stream {
            bytes,
            stride,
            count: a.count,
            kind: a.component_type,
        })
    }
    fn mesh(&self, data: &[Vec<u8>], id: usize, m: Mat4, out: &mut Build) -> Result<()> {
        let mesh = self.meshes.get(id).ok_or(BAD)?;
        for p in &mesh.primitives {
            let pos = self.stream(data, *p.attributes.get("POSITION").ok_or(BAD)?, true)?;
            let idx = p.indices.map(|i| self.stream(data, i, false)).transpose()?;
            let n = idx.as_ref().map_or(pos.count, |s| s.count);
            let mode = p.mode.unwrap_or(4);
            let count = match mode {
                4 if n % 3 == 0 => n / 3,
                5 | 6 if n >= 3 => n - 2,
                _ => return Err(FEATURE),
            };
            if count > TRIANGLES - out.total {
                return Err(LARGE);
            }
            out.split()?;
            let vertex = |k| -> Result<Vec3> {
                let i = if let Some(s) = &idx { s.index(k)? } else { k };
                Ok(m.transform_point3(point(pos.at(i)?)?))
            };
            let mirror = m.determinant() < 0.;
            for j in 0..count {
                let mut ids = match mode {
                    4 => [3 * j, 3 * j + 1, 3 * j + 2],
                    5 if j % 2 == 1 => [j + 1, j, j + 2],
                    5 => [j, j + 1, j + 2],
                    _ => [0, j + 1, j + 2],
                };
                if mirror {
                    ids.swap(1, 2)
                }
                out.face(&[vertex(ids[0])?, vertex(ids[1])?, vertex(ids[2])?])?;
            }
        }
        Ok(())
    }
}
impl Object {
    fn transform(&self) -> Result<Mat4> {
        if let Some(matrix) = self.matrix {
            if self.translation.is_some()
                || self.rotation.is_some()
                || self.scale.is_some()
                || matrix[3] != 0.
                || matrix[7] != 0.
                || matrix[11] != 0.
                || matrix[15] != 1.
            {
                return Err(BAD);
            }
            return Ok(Mat4::from_cols_array(&matrix));
        }
        let q = Quat::from_array(self.rotation.unwrap_or([0., 0., 0., 1.]));
        if !q.is_normalized() {
            return Err(BAD);
        }
        Ok(Mat4::from_scale_rotation_translation(
            self.scale.unwrap_or([1.; 3]).into(),
            q,
            self.translation.unwrap_or([0.; 3]).into(),
        ))
    }
}
pub(super) fn read(input: &[u8], extra: &HashMap<String, Vec<u8>>, out: &mut Build) -> Result<()> {
    let (json, bin) = unpack(input)?;
    let file: File = serde_json::from_str(text(json)?).map_err(|_| BAD)?;
    if file.asset.version != "2.0" {
        return Err(UNSUPPORTED);
    }
    if file.nodes.len() > 8192 || file.buffers.len() > 32 || file.meshes.len() > 4096 {
        return Err(LARGE);
    }
    let mut data = Vec::new();
    let mut budget = BYTES;
    for (i, b) in file.buffers.iter().enumerate() {
        budget = budget.checked_sub(b.byte_length).ok_or(LARGE)?;
        let mut raw = match b.uri.as_deref() {
            None if i == 0 => bin.ok_or(BIN)?.to_vec(),
            None => return Err(BIN),
            Some(uri) if uri.starts_with("data:") => {
                base64(uri.split_once(";base64,").ok_or(BAD)?.1)?
            }
            Some(uri) => extra
                .get(&local_name(uri)?)
                .ok_or(BIN)?
                .get(..b.byte_length)
                .ok_or(BAD)?
                .to_vec(),
        };
        if raw.len() < b.byte_length {
            return Err(BAD);
        }
        raw.truncate(b.byte_length);
        data.push(raw);
    }
    if file.nodes.is_empty() && file.scenes.is_empty() {
        for i in 0..file.meshes.len() {
            file.mesh(&data, i, Mat4::IDENTITY, out)?
        }
        return Ok(());
    }
    let roots = if file.scenes.is_empty() {
        let children: HashSet<_> = file
            .nodes
            .iter()
            .flat_map(|o| o.children.iter().copied())
            .collect();
        (0..file.nodes.len())
            .filter(|i| !children.contains(i))
            .collect()
    } else {
        file.scenes.get(file.scene).ok_or(BAD)?.nodes.clone()
    };
    if roots.len() > file.nodes.len() {
        return Err(BAD);
    }
    let mut stack: Vec<_> = roots
        .into_iter()
        .rev()
        .map(|n| (n, Mat4::IDENTITY))
        .collect();
    let mut seen = HashSet::new();
    while let Some((id, parent)) = stack.pop() {
        let n = file.nodes.get(id).ok_or(BAD)?;
        if !seen.insert(id) || stack.len() + n.children.len() > file.nodes.len() {
            return Err(BAD);
        }
        let model = parent * n.transform()?;
        if !model.is_finite() {
            return Err(BAD);
        }
        if let Some(mesh) = n.mesh {
            file.mesh(&data, mesh, model, out)?;
        }
        stack.extend(n.children.iter().rev().map(|&c| (c, model)));
    }
    if file.scenes.is_empty() && seen.len() != file.nodes.len() {
        return Err(BAD);
    }
    Ok(())
}
