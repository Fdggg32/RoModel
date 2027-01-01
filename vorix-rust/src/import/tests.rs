use super::*;
use crate::{
    editor::{Action::*, Editor},
    templates::Template,
};
use serde_json::json;
use std::fs;
const OBJ: &[u8] = b"o test\nv 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf -4/1 -3/2 -2/3 -1/4 # quad";
fn read(name: &str, data: &[u8]) -> Result<Scene> {
    parse(name, data, &HashMap::new())
}
fn bin() -> Vec<u8> {
    let mut bytes = Vec::new();
    for p in [[0f32, 0., 0., 1.], [1., 0., 0., 1.], [0., 1., 0., 1.]] {
        for f in p {
            bytes.extend(f.to_le_bytes());
        }
    }
    bytes.extend([0, 0, 1, 0, 2, 0]);
    bytes
}
fn doc() -> serde_json::Value {
    json!({"asset":{"version":"2.0"},"buffers":[{"byteLength":54}],
 "bufferViews":[{"buffer":0,"byteLength":48,"byteStride":16},{"buffer":0,"byteOffset":48,"byteLength":6}],
 "accessors":[{"bufferView":0,"componentType":5126,"count":3,"type":"VEC3"},{"bufferView":1,"componentType":5123,"count":3,"type":"SCALAR"}],
 "meshes":[{"primitives":[{"attributes":{"POSITION":0},"indices":1}]}],
 "nodes":[{"children":[1,2],"translation":[1,0,0]},{"mesh":0},{"mesh":0,"scale":[-1,1,1],"translation":[4,0,0]}],"scenes":[{"nodes":[0]}]})
}
fn glb(doc: &serde_json::Value) -> Vec<u8> {
    let mut bytes = b"glTF\x02\0\0\0\0\0\0\0".to_vec();
    for (tag, mut chunk, pad) in [
        (b"JSON", doc.to_string().into_bytes(), 32),
        (b"BIN\0", bin(), 0),
    ] {
        while chunk.len() % 4 != 0 {
            chunk.push(pad);
        }
        bytes.extend((chunk.len() as u32).to_le_bytes());
        bytes.extend(tag);
        bytes.extend(chunk);
    }
    let n = bytes.len() as u32;
    bytes[8..12].copy_from_slice(&n.to_le_bytes());
    bytes
}
#[test]
fn negative_indices_and_concave_polygons() {
    let s = read("test.OBJ", OBJ).unwrap();
    let cage = model::Cage::of(&s.nodes[0]);
    assert_eq!(cage.faces.len(), 1);
    assert_eq!(cage.faces[0].ids().len(), 4);
    let concave = b"v 0 0 0\nv 3 0 0\nv 3 3 0\nv 2 1 0\nv 0 3 0\nf 1 2 3 4 5";
    assert_eq!(
        read("file.obj", concave).unwrap().nodes[0]
            .mesh()
            .indices
            .len(),
        9
    );
}
#[test]
fn stl_binary_with_solid_header_matches_ascii() {
    let ascii=b"solid a\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid a";
    let mut b = vec![0u8; 96];
    b[..5].copy_from_slice(b"solid");
    b[80] = 1;
    for p in bin()[..48].chunks_exact(16) {
        b.extend(&p[..12]);
    }
    b.extend([0, 0]);
    let s = read("file.stl", &b).unwrap();
    assert_eq!(s.obj(), read("file.stl", ascii).unwrap().obj());
    b.pop();
    assert!(read("bad.stl", &b).is_err());
}
#[test]
fn binary_scene_transforms_and_winding() {
    let b = glb(&doc());
    let s = read("a.glb", &b).unwrap();
    assert_eq!(s.nodes.len(), 2);
    assert!(s.nodes[0].pose.pos.x < s.nodes[1].pose.pos.x);
    for n in s.nodes {
        assert!(n.mesh().normals[0].z > 0.9);
    }
    for i in 0..b.len() {
        assert!(read("bad.glb", &b[..i]).is_err());
    }
}
#[test]
fn gltf_external_and_embedded() {
    let mut d = doc();
    d["buffers"][0]["uri"] = json!("folder/part%201.bin");
    assert!(read("x.gltf", d.to_string().as_bytes()).is_err());
    let files = HashMap::from([("part 1.bin".to_owned(), bin())]);
    let ext = parse("x.gltf", d.to_string().as_bytes(), &files).unwrap();
    d["buffers"][0]["uri"]=json!("data:application/octet-stream;base64,AAAAAAAAAAAAAAAAAACAPwAAgD8AAAAAAAAAAAAAgD8AAAAAAACAPwAAAAAAAIA/AAABAAIA");
    assert_eq!(
        read("x.gltf", d.to_string().as_bytes()).unwrap().obj(),
        ext.obj()
    );
}
#[test]
fn invalid_offsets_cycles_and_bad_indices() {
    let mut d = doc();
    d["nodes"][1]["children"] = json!([0]);
    assert!(read("bad.glb", &glb(&d)).is_err());
    for key in ["byteOffset", "count"] {
        let mut d = doc();
        d["accessors"][0][key] = json!(u64::MAX);
        assert!(read("bad.glb", &glb(&d)).is_err());
    }
    let mut b = glb(&doc());
    let len = b.len();
    b[len - 4] = 99;
    assert!(read("bad.glb", &b).is_err());
    for tail in ["f 1 2 5", "f 0 1 2", "f 1 -99 2", "v nan 2 0"] {
        let mut b = OBJ.to_vec();
        b.push(10);
        b.extend(tail.as_bytes());
        assert!(read("bad.obj", &b).is_err());
    }
}
#[test]
fn splits_keep_all_faces_and_survive_reopening() {
    let mut build = Build::default();
    for i in 0..900 {
        let p = Vec3::X * (i as f32 * 2.);
        build.face(&[p, p + Vec3::X, p + Vec3::Y]).unwrap();
    }
    let s = build.finish().unwrap();
    assert_eq!(s.nodes.len(), 2);
    let copy = scene::decode(&scene::encode(&s).unwrap()).unwrap();
    assert_eq!(
        copy.nodes
            .iter()
            .map(|n| n.mesh().indices.len())
            .sum::<usize>(),
        2700
    );
}
#[test]
fn picker_preserves_existing_projects_and_backups() {
    let dir = std::env::temp_dir().join(format!("vorix-import-{}", std::process::id()));
    fs::create_dir_all(&dir).unwrap();
    fs::write(dir.join("studio-5.bak"), b"keep").unwrap();
    fs::write(dir.join("0"), b"bad").unwrap();
    assert!(from_picker(&dir, &dir, r#"["shape.obj"]"#).is_err());
    assert!(!dir.join("studio-6.json").exists());
    fs::write(dir.join("0"), OBJ).unwrap();
    let id = from_picker(&dir, &dir, r#"["shape.obj"]"#).unwrap();
    assert_eq!(id, 6);
    assert_eq!(fs::read(dir.join("studio-5.bak")).unwrap(), b"keep");
    let mut e = Editor::launch(dir.clone());
    e.act(Project(5));
    assert!(!e.on_home());
    assert_eq!(e.scene.nodes.len(), 1);
    e.act(Palette(2));
    e.act(Undo);
    assert_eq!(e.scene.nodes[0].color, 8);
    e.act(Redo);
    assert!(e.flush(true));
    drop(e);
    let s = scene::load(&dir.join("studio-6.json")).unwrap();
    assert_eq!(s.nodes[0].color, 2);
    fs::remove_dir_all(dir).unwrap();
}
#[test]
fn round_trip_existing_export() {
    let s = Template::Robot.scene();
    let imported = read("robot.obj", s.obj().as_bytes()).unwrap();
    assert!(!imported.nodes.is_empty());
}
