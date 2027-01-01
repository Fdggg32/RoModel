//! Static visible geometry, streamed on the export worker.
use crate::scene::{Scene, COLORS};
use glam::Vec3;
use serde_json::json;
use std::io::{self, Write};
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Format {
    Obj,
    Glb,
    Stl,
}
impl Format {
    pub fn target(self) -> (&'static str, &'static str) {
        match self {
            Self::Obj => ("VORIX-Scene.obj", "model/obj"),
            Self::Glb => ("VORIX-Scene.glb", "model/gltf-binary"),
            Self::Stl => ("VORIX-Scene.stl", "model/stl"),
        }
    }
    pub fn write(self, s: &Scene, mut w: impl Write) -> io::Result<()> {
        if !s.nodes.iter().any(|n| n.visible) {
            return Err(io::ErrorKind::InvalidInput.into());
        }
        match self {
            Self::Obj => s.write_obj(&mut w),
            Self::Glb => glb(s, &mut w),
            Self::Stl => stl(s, &mut w),
        }?;
        w.flush()
    }
}
fn vector(w: &mut impl Write, v: Vec3) -> io::Result<()> {
    for x in v.to_array() {
        w.write_all(&x.to_le_bytes())?
    }
    Ok(())
}
fn stl(s: &Scene, w: &mut impl Write) -> io::Result<()> {
    let visible = s.nodes.iter().filter(|n| n.visible);
    let count = visible
        .clone()
        .map(|n| n.mesh().indices.len() / 3)
        .sum::<usize>();
    let mut head = [0; 80];
    head[..5].copy_from_slice(b"VORIX");
    w.write_all(&head)?;
    w.write_all(&(count as u32).to_le_bytes())?;
    for n in visible {
        let m = n.mesh();
        let transform = n.pose.matrix();
        for t in m.indices.chunks_exact(3) {
            let [a, b, c] =
                [t[0], t[1], t[2]].map(|i| transform.transform_point3(m.points[i as usize]));
            for v in [(b - a).cross(c - a).normalize_or_zero(), a, b, c] {
                vector(w, v)?
            }
            w.write_all(&[0, 0])?;
        }
    }
    Ok(())
}
fn linear(x: u32) -> f32 {
    let s = (x & 255) as f32 / 255.;
    if s <= 0.04045 {
        s / 12.92
    } else {
        ((s + 0.055) / 1.055).powf(2.4)
    }
}
fn glb(s: &Scene, w: &mut impl Write) -> io::Result<()> {
    let visible = s.nodes.iter().filter(|n| n.visible);
    let mut nodes = Vec::new();
    let mut meshes = Vec::new();
    let mut materials = Vec::new();
    let mut views = Vec::new();
    let mut accessors = Vec::new();
    let mut size = 0usize;
    for (i, n) in visible.clone().enumerate() {
        let m = n.mesh();
        let p = m.points.len();
        let k = m.indices.len();
        let base = views.len();
        let mut low = Vec3::splat(f32::INFINITY);
        let mut high = -low;
        for &v in &m.points {
            low = low.min(v);
            high = high.max(v)
        }
        for (len, target) in [(12 * p, 34962), (12 * p, 34962), (2 * k, 34963)] {
            views.push(json!({"buffer":0,"byteOffset":size,"byteLength":len,"target":target}));
            size += len.next_multiple_of(4);
        }
        accessors.push(json!({"bufferView":base,"componentType":5126,"count":p,"type":"VEC3","min":low.to_array(),"max":high.to_array()}));
        accessors.push(json!({"bufferView":base+1,"componentType":5126,"count":p,"type":"VEC3"}));
        accessors.push(json!({"bufferView":base+2,"componentType":5123,"count":k,"type":"SCALAR"}));
        let color = COLORS[n.color];
        let [metal, rough] = n.material();
        materials.push(json!({"pbrMetallicRoughness":{"baseColorFactor":[linear(color>>16),linear(color>>8),linear(color),1.0],"metallicFactor":metal as f32/100.,"roughnessFactor":rough as f32/100.}}));
        meshes.push(json!({"primitives":[{"attributes":{"POSITION":base,"NORMAL":base+1},"indices":base+2,"material":i}]}));
        nodes.push(json!({"name":format!("{:?}_{}",n.shape,i+1),"mesh":i,"matrix":n.pose.matrix().to_cols_array()}));
    }
    let ids: Vec<_> = (0..nodes.len()).collect();
    let mut doc = serde_json::to_vec(
        &json!({"asset":{"version":"2.0","generator":"VORIX Rust"},"scene":0,"scenes":[{"nodes":ids}],"nodes":nodes,"meshes":meshes,"materials":materials,"accessors":accessors,"bufferViews":views,"buffers":[{"byteLength":size}]}),
    )?;
    doc.resize(doc.len().next_multiple_of(4), b' ');
    w.write_all(b"glTF")?;
    for x in [2, 28 + doc.len() + size, doc.len()] {
        w.write_all(&(x as u32).to_le_bytes())?
    }
    w.write_all(b"JSON")?;
    w.write_all(&doc)?;
    w.write_all(&(size as u32).to_le_bytes())?;
    w.write_all(b"BIN\0")?;
    for n in visible {
        let m = n.mesh();
        for &v in &m.points {
            vector(w, v)?
        }
        for &v in &m.normals {
            vector(w, v.try_normalize().unwrap_or(Vec3::Y))?
        }
        for index in m.indices.iter() {
            w.write_all(&index.to_le_bytes())?
        }
        if m.indices.len() % 2 == 1 {
            w.write_all(&[0, 0])?
        }
    }
    Ok(())
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::import::parse;
    #[test]
    fn visible_geometry_returns_in_all_formats() {
        let mut s = Scene::demo();
        s.nodes[0].pose.scale = Vec3::new(1., 2., 3.);
        s.nodes[0].surface = Some([25, 50]);
        s.nodes[2].visible = false;
        let count = s.nodes[..2]
            .iter()
            .map(|n| n.mesh().indices.len() / 3)
            .sum::<usize>();
        for f in [Format::Glb, Format::Obj, Format::Stl] {
            let mut b = vec![];
            f.write(&s, &mut b).unwrap();
            let back = parse(f.target().0, &b, &Default::default()).unwrap();
            assert_eq!(
                back.nodes
                    .iter()
                    .map(|n| n.mesh().indices.len() / 3)
                    .sum::<usize>(),
                count
            );
            if f == Format::Stl {
                assert_eq!(b.len(), 84 + 50 * count)
            } else {
                assert_eq!(back.nodes.len(), 2)
            }
            if f == Format::Glb {
                let len = u32::from_le_bytes(b[12..16].try_into().unwrap()) as usize;
                let d: serde_json::Value = serde_json::from_slice(&b[20..20 + len]).unwrap();
                assert_eq!(
                    d["materials"][0]["pbrMetallicRoughness"]["metallicFactor"],
                    0.25
                );
                assert_eq!(
                    d["materials"][0]["pbrMetallicRoughness"]["roughnessFactor"],
                    0.5
                );
                assert_eq!(d["buffers"][0]["byteLength"], b.len() - 28 - len);
            }
        }
    }
    #[test]
    fn odd_triangle_alignment_and_errors() {
        let mut s = parse(
            "one.obj",
            b"v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n",
            &Default::default(),
        )
        .unwrap();
        s.nodes.push(s.nodes[0].clone());
        let mut b = vec![];
        Format::Glb.write(&s, &mut b).unwrap();
        assert_eq!(
            parse("two.glb", &b, &Default::default())
                .unwrap()
                .nodes
                .len(),
            2
        );
        for f in [Format::Glb, Format::Obj, Format::Stl] {
            assert!(f.write(&s, &mut [0; 20][..]).is_err());
            assert!(f.write(&Scene::default(), Vec::new()).is_err());
        }
    }
}
