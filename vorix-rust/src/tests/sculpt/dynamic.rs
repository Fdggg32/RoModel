use super::*;
use crate::model::{remesh, sculpt_counts, MAX_INDICES, MAX_POINTS};
use std::collections::HashSet;

fn closed(m: &Mesh) {
    let c = m.model.as_ref().unwrap();
    c.validate().unwrap();
    assert!(c.points.len() <= MAX_POINTS && m.indices.len() <= MAX_INDICES);
    let mut edges = HashSet::new();
    for (a, b) in c.faces.iter().flat_map(Face::edges) {
        assert!(edges.insert((a, b)), "duplicate half-edge {a} {b}");
    }
    assert!(edges.iter().all(|&(a, b)| edges.contains(&(b, a))));
    let volume: f32 = c
        .faces
        .iter()
        .flat_map(|f| f.tris())
        .map(|tri| {
            let [a, b, c] = tri.map(|i| c.points[i as usize]);
            a.dot(b.cross(c)) / 6.
        })
        .sum();
    assert!(volume > 0.);
}

#[test]
fn adaptive_detail_is_opt_in_local_and_undoable_with_the_brush() {
    let mut levels = Vec::new();
    for level in 0..3 {
        let case = format!("density-{level}");
        let mut e = sphere(&case);
        assert!(!e.brushes.dynamic);
        let original = mesh(&e).points.clone();
        let before = encode(&e.scene).unwrap();
        e.act(ToggleDynamic);
        e.act(Detail(level));
        tap(&mut e, MID + vec2(14., 7.));
        let after = encode(&e.scene).unwrap();
        let count = sculpt_counts(&e.scene.nodes[0]).0;
        assert!(count > original.len(), "{level} {count} {:?}", e.message);
        levels.push(count);
        closed(mesh(&e));
        for p in original.iter().filter(|p| p.z < 0.) {
            assert!(mesh(&e).points.contains(p));
        }
        assert_eq!(e.undo.len(), 1);
        e.act(Undo);
        assert_eq!(encode(&e.scene).unwrap(), before);
        e.act(Redo);
        assert_eq!(encode(&e.scene).unwrap(), after);
        assert!(e.flush(true));
        let reopened = Editor::new(project_dir(&case));
        assert_eq!(encode(&reopened.scene).unwrap(), after);
        assert_eq!(reopened.brushes, e.brushes);
    }
    assert!(
        levels.windows(2).all(|pair| pair[0] < pair[1]),
        "{levels:?}"
    );
}

#[test]
fn dynamic_grab_refines_once_and_protected_strokes_preserve_history() {
    let mut e = sphere("dynamic-grab");
    e.act(ToggleDynamic);
    e.act(Detail(2));
    e.act(ChooseBrush(Brush::Grab));
    let start = MID + vec2(15., -10.);
    e.act(InvertMask);
    let sealed = encode(&e.scene).unwrap();
    swipe(&mut e, start, start + vec2(40., -14.), 4);
    assert_eq!(encode(&e.scene).unwrap(), sealed);
    assert_eq!(e.undo.len(), 1);
    e.act(Undo);
    e.start(start, SIZE, None);
    e.motion(start + vec2(10., 0.), SIZE);
    let ids = mesh(&e).indices.clone();
    assert!(mesh(&e).model.is_some());
    e.motion(start + vec2(20., -16.), SIZE);
    e.end(start + vec2(20., -16.), SIZE, None);
    assert!(Arc::ptr_eq(&ids, &mesh(&e).indices));
    assert_eq!(e.undo.len(), 1);
    closed(mesh(&e));
}

#[test]
fn subdivision_follows_symmetry_preserves_masks_and_keeps_copies_independent() {
    let mut e = sphere("dynamic-axes");
    e.act(ToggleSymmetry(0));
    e.act(ToggleDynamic);
    e.act(ChooseBrush(Brush::Mask));
    let spot = MID + vec2(44., 10.);
    tap(&mut e, spot);
    assert!(e.scene.nodes[0].sculpt.is_none());
    let old = e.scene.nodes[0].clone();
    e.scene.nodes.push(old.clone());
    e.scene.nodes[1].visible = false;
    e.act(ChooseBrush(Brush::Draw));
    e.act(Detail(2));
    tap(&mut e, spot + Vec2::Y * 22.);
    let n = &e.scene.nodes[0];
    let weights = n.mask.as_ref().unwrap();
    let v = n.mesh().coordinates();
    assert_eq!(v.len(), weights.len());
    let original = old.mesh().coordinates();
    assert!(v.len() > original.len(), "{:?}", e.message);
    for (i, &w) in old.mask.as_ref().unwrap().iter().enumerate() {
        if w == 255 {
            assert!(v.contains(&original[i]));
        }
    }
    for p in v {
        let mirrored = *p * Vec3::new(-1., 1., 1.);
        assert!(v.iter().any(|q| q.distance(mirrored) < 2e-5), "{p:?}");
    }
    assert_eq!(e.scene.nodes[1].mask, old.mask);
    assert!(e.scene.nodes[1].sculpt.is_none());
    assert!(decode(&encode(&e.scene).unwrap()).is_ok());
}

#[test]
fn dynamic_on_sparse_edited_cube_and_long_strokes_stays_conforming() {
    let mut e = editor("localized-cube");
    e.scene.nodes.truncate(1);
    e.act(ToggleEdit);
    e.act(Model(Operation::Split));
    e.act(ToggleEdit);
    e.act(Focus);
    e.act(Use(Tool::Sculpt));
    let before = e.scene.obj();
    e.act(ToggleDynamic);
    let history = e.undo.len();
    swipe(&mut e, MID - Vec2::X * 39., MID + Vec2::X * 39., 10);
    assert!(mesh(&e).coordinates().len() > 26, "{:?}", e.message);
    closed(mesh(&e));
    assert_eq!(e.undo.len(), history + 1);
    e.act(Undo);
    assert_eq!(before, e.scene.obj());
    e.act(Redo);
    for i in 0..7 {
        e.act(Detail(2));
        tap(&mut e, MID + vec2(-45. + i as f32 * 13., 36.));
        closed(mesh(&e));
    }
    assert!(decode(&encode(&e.scene).unwrap()).is_ok());
}

#[test]
fn all_closed_primitives_voxelize_at_three_resolutions() {
    for shape in SHAPES {
        let n = Node::new(shape, Vec3::ZERO, 1., 0);
        if shape == Shape::Plane {
            assert!(remesh(&n, 1).is_err());
            continue;
        }
        let mut last = 0;
        for level in 0..3 {
            let out = remesh(&n, level).unwrap_or_else(|err| panic!("{shape:?} {level}: {err}"));
            let m = &out.mesh;
            closed(m);
            assert!(m.points.len() > last, "{shape:?} {level}");
            last = m.points.len();
            assert!(out.mask.is_none());
            if shape == Shape::Sphere {
                for p in &m.points {
                    assert!((p.length() - 0.6).abs() < 0.035);
                }
            }
            if shape == Shape::Ring {
                assert!(m.intersect(Vec3::Y * 3., -Vec3::Y).is_none());
            }
        }
    }
}

#[test]
fn remesh_preserves_pose_material_and_transfers_protection() {
    let mut e = sphere("voxel-masked");
    let n = &mut e.scene.nodes[0];
    n.pose.rot = Vec3::new(0.24, -0.5, 0.11);
    n.pose.scale = Vec3::new(1.08, 0.92, 1.3);
    n.gloss = true;
    n.keys[0] = Some(n.pose);
    e.act(ChooseBrush(Brush::Mask));
    tap(&mut e, MID);
    let before = encode(&e.scene).unwrap();
    let old = e.scene.nodes[0].clone();
    e.act(VoxelSize(2));
    e.act(Remesh);
    let n = &e.scene.nodes[0];
    assert_eq!(n.pose, old.pose);
    assert_eq!(n.keys, old.keys);
    assert_eq!(n.color, old.color);
    assert!(n.gloss);
    closed(n.mesh());
    let mask = n.mask.as_ref().unwrap();
    assert!(
        mask.contains(&255) && mask.contains(&0),
        "old max {:?} after max {:?} min {:?}",
        old.mask.as_ref().unwrap().iter().max(),
        mask.iter().max(),
        mask.iter().min()
    );
    assert!(mask.iter().any(|&v| v > 0 && v < 255));
    assert_eq!(mask.len(), n.mesh().coordinates().len());
    let after = encode(&e.scene).unwrap();
    assert_eq!(e.undo.len(), 2);
    e.act(Undo);
    assert_eq!(encode(&e.scene).unwrap(), before);
    e.act(Redo);
    assert_eq!(encode(&e.scene).unwrap(), after);
    assert!(e.flush(true));
    let restored = Editor::new(project_dir("voxel-masked"));
    assert_eq!(restored.scene.obj(), e.scene.obj());
    assert_eq!(restored.scene.nodes[0].mask, e.scene.nodes[0].mask);
}

#[test]
fn invalid_and_stale_voxel_results_never_replace_other_edits() {
    let mut e = sphere("async-voxel");
    e.scene.nodes[0].shape = Shape::Plane;
    e.act(Remesh);
    assert!(e.undo.is_empty());
    assert!(e.message.is_some());
    e.scene.nodes[0].shape = Shape::Sphere;
    e.background_solids(|| {}).unwrap();
    e.act(Remesh);
    assert!(e.calculating());
    tap(&mut e, MID);
    let manual = encode(&e.scene).unwrap();
    assert!(e.poll_solids(true));
    assert_eq!(encode(&e.scene).unwrap(), manual);
    assert_eq!(e.undo.len(), 1);
    e.act(Remesh);
    assert!(e.poll_solids(true));
    assert_eq!(e.undo.len(), 2);
    closed(mesh(&e));
    e.act(Remesh);
    e.act(Project(1));
    assert!(e.poll_solids(true));
    assert!(e.scene.nodes.is_empty());
}

#[test]
fn topology_panel_and_v2_preferences_work_at_phone_size() {
    let atlas = Atlas::read();
    let mut e = sphere("mesh-panel");
    let mut data = e.brushes.encode()[..30].to_vec();
    data[0] = 2;
    data[29] = 5;
    let migrated = Brushes::decode(&data);
    assert_eq!(migrated.axes, 5);
    assert!(!migrated.dynamic);
    for size in [vec2(720., 366.), vec2(902., 422.), vec2(720., 520.)] {
        button(&e, size, &atlas, Open(Panel::Topology));
        button(&e, size, &atlas, ResetBrush);
        e.act(Open(Panel::Topology));
        for a in [
            ToggleDynamic,
            ToggleWire,
            Detail(0),
            Detail(1),
            Detail(2),
            VoxelSize(0),
            VoxelSize(1),
            VoxelSize(2),
            Remesh,
        ] {
            button(&e, size, &atlas, a);
        }
        assert!(
            ui::hit(&Ui::build(&e, size, &atlas).hits, vec2(45., 53.)) == Some(Open(Panel::Closed))
        );
        e.act(Open(Panel::Closed));
    }
}
