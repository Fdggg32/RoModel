use super::*;
use crate::{
    model::{Cage, Mode, Operation::*, Part, Projection},
    ui::{self, Atlas, Ui},
};
use glam::vec2;
use std::{collections::BTreeMap, sync::Arc};

const SIZE: Vec2 = vec2(802., 366.);
fn closed(c: &Arc<Cage>) {
    let g = c.mesh().unwrap();
    assert!(g.normals.iter().all(|n| n.is_normalized()));
    let mut edges = BTreeMap::new();
    for (a, b) in c.faces.iter().flat_map(|f| f.edges()) {
        let entry = edges.entry((a.min(b), a.max(b))).or_insert((0, 0));
        entry.0 += 1;
        entry.1 += if a < b { 1 } else { -1 };
    }
    for (k, v) in edges {
        assert_eq!(v, (2, 0), "edge {k:?}");
    }
}
fn cage(e: &Editor) -> &Arc<Cage> {
    &e.edit.as_ref().unwrap().cage
}
fn touch(e: &mut Editor, p: Vec2) {
    e.start(p, SIZE, None);
    e.end(p, SIZE, None);
}
fn face(e: &mut Editor) {
    e.act(ToggleEdit);
    touch(e, SIZE / 2.);
    assert!(matches!(
        e.edit.as_ref().unwrap().part,
        Some(Part::Surface(_))
    ));
}
#[test]
fn welds_seams_and_poles_on_all_shapes_without_losing_existing_sculpt_detail() {
    for shape in SHAPES {
        let mut n = Node::new(shape, Vec3::ZERO, 1., 0);
        for dense in [false, true] {
            if dense {
                let mut m = shape.geometry().clone();
                m.displace(m.points[0], 0.28, Vec3::Y, 0.02);
                n.sculpt = Some(Arc::new(m));
            }
            let c = Cage::of(&n);
            let m = c.mesh().unwrap_or_else(|e| panic!("{shape:?} {dense} {e}"));
            if dense {
                assert_eq!(m.indices.len(), n.mesh().indices.len());
            }
            if shape != Shape::Plane {
                closed(&c)
            }
        }
    }
}

#[test]
fn cap_and_side_faces_survive_undo_redo_save_and_export() {
    let case = "control-roundtrip";
    let mut e = editor(case);
    e.scene.nodes.truncate(1);
    let initial = encode(&e.scene).unwrap();
    assert_eq!(
        serde_json::from_slice::<serde_json::Value>(&initial).unwrap()["version"],
        1
    );
    face(&mut e);
    assert_eq!(encode(&e.scene).unwrap(), initial);
    assert_eq!(cage(&e).points.len(), 8);
    for (i, op) in [Extrude, Inset, Bevel].into_iter().enumerate() {
        e.act(Model(op));
        closed(cage(&e));
        assert_eq!(cage(&e).points.len(), 12 + 4 * i);
        assert_eq!(cage(&e).faces.len(), 10 + 4 * i);
    }
    let obj = e.scene.obj();
    assert_eq!(obj.lines().filter(|l| l.starts_with("v ")).count(), 20);
    assert_eq!(obj.lines().filter(|l| l.starts_with("f ")).count(), 36);
    let final_data = encode(&e.scene).unwrap();
    for n in [14, 10, 6] {
        e.act(Undo);
        assert_eq!(cage(&e).faces.len(), n);
        assert!(e.edit.as_ref().unwrap().part.is_none());
    }
    assert_eq!(encode(&e.scene).unwrap(), initial);
    for _ in 0..3 {
        e.act(Redo);
    }
    assert_eq!(encode(&e.scene).unwrap(), final_data);
    assert!(e.flush(true));
    let fresh = Editor::new(project_dir(case));
    assert_eq!(fresh.scene.obj(), obj);
    assert_eq!(encode(&fresh.scene).unwrap(), final_data);
    let mut bad: serde_json::Value = serde_json::from_slice(&final_data).unwrap();
    assert_eq!(bad["version"], 2);
    bad["scene"]["nodes"][0]["sculpt"]["model"]["faces"][0][0] = 65535.into();
    assert!(decode(&serde_json::to_vec(&bad).unwrap()).is_err());
}
#[test]
fn corner_drag_moves_three_faces_and_records_a_single_undo_step() {
    let mut e = editor("control-corner");
    e.act(ToggleEdit);
    e.act(Component(Mode::Vertex));
    let view = Projection::new(cage(&e), &e.scene, SIZE);
    let i = view.vertices.iter().position(|v| *v).unwrap();
    let p = view.point(i as u16).unwrap();
    let before = cage(&e).clone();
    e.act(Axis(1));
    e.start(p, SIZE, None);
    assert_eq!(e.edit.as_ref().unwrap().part, Some(Part::Point(i as u16)));
    for k in 1..=4 {
        e.motion(p - Vec2::Y * 5. * k as f32, SIZE);
    }
    e.end(p - Vec2::Y * 20., SIZE, None);
    let moved = cage(&e).points[i];
    assert!(moved.y > before.points[i].y);
    assert_eq!(
        e.scene
            .active()
            .unwrap()
            .mesh()
            .points
            .iter()
            .filter(|&&p| p == moved)
            .count(),
        3
    );
    closed(cage(&e));
    assert_eq!(e.undo.len(), 1);
    e.act(Undo);
    assert_eq!(cage(&e).points, before.points);
    e.act(Redo);
    assert_eq!(cage(&e).points[i], moved);
}
#[test]
fn cut_traces_quad_strip_and_rejects_triangle_strip() {
    let mut e = editor("control-cut");
    e.act(ToggleEdit);
    e.act(Component(Mode::Edge));
    let v = Projection::new(cage(&e), &e.scene, SIZE);
    let &(a, b) = v.edges.first().unwrap();
    let p = (v.point(a).unwrap() + v.point(b).unwrap()) / 2.;
    touch(&mut e, p);
    assert_eq!(e.edit.as_ref().unwrap().part, Some(Part::Line(a, b)));
    e.act(Model(Cut));
    assert_eq!(cage(&e).faces.len(), 10);
    assert_eq!(cage(&e).points.len(), 12);
    closed(cage(&e));
    e.act(Step(1));
    closed(cage(&e));
    let n = Node::new(Shape::Pyramid, Vec3::ZERO, 1., 0);
    let mut c = (*Cage::of(&n)).clone();
    let (a, b) = c.faces[0].edges().next().unwrap();
    assert!(c
        .operate(&[Part::Line(a, b)], Cut, Default::default())
        .is_err());
}
#[test]
fn mirror_drag_tracks_partner_and_flip_preserves_winding() {
    let mut e = editor("control-mirror");
    e.act(ToggleEdit);
    e.act(Component(Mode::Vertex));
    let v = Projection::new(cage(&e), &e.scene, SIZE);
    let i = v.vertices.iter().position(|v| *v).unwrap();
    let p = v.point(i as u16).unwrap();
    touch(&mut e, p);
    e.act(MirrorDrag);
    e.act(Axis(0));
    let old = cage(&e).clone();
    e.act(Step(1));
    let pts = &cage(&e).points;
    let changes = pts.iter().zip(&old.points).filter(|(p, q)| p != q).count();
    assert_eq!(changes, 2);
    let refl = Vec3::new(-1., 1., 1.);
    assert!(pts.contains(&(pts[i] * refl)));
    let copy = pts.clone();
    e.act(Model(FlipX));
    closed(cage(&e));
    for f in cage(&e).faces.iter() {
        let points = &cage(&e).points;
        assert!(f.normal(points).dot(points[f.ids()[0] as usize]) > 0.);
    }
    e.act(Model(FlipX));
    assert_eq!(cage(&e).points, copy);
}
#[test]
fn subdivision_respects_corners_boundaries_and_limits_without_losing_history() {
    let mut e = editor("control-subdivide");
    e.act(ToggleEdit);
    e.act(Model(Split));
    assert!(!cage(&e).smooth);
    assert_eq!((cage(&e).points.len(), cage(&e).faces.len()), (26, 24));
    assert_eq!(cage(&e).points[0].abs(), Vec3::splat(0.5));
    e.act(Undo);
    e.act(Model(Subdivide));
    assert!(cage(&e).smooth);
    assert!((cage(&e).points[0].abs() - Vec3::splat(5. / 18.)).length() < 1e-5);
    closed(cage(&e));
    e.act(Model(Subdivide));
    e.act(Model(Subdivide));
    e.act(Model(Subdivide));
    assert_eq!(cage(&e).points.len(), 1538);
    assert_eq!(e.undo.len(), 4);
    let before = encode(&e.scene).unwrap();
    e.act(Model(Subdivide));
    assert_eq!(e.message.unwrap().0, crate::model::LIMIT);
    assert_eq!(e.undo.len(), 4);
    assert_eq!(encode(&e.scene).unwrap(), before);
    e.act(Add(Shape::Plane));
    e.act(ToggleEdit);
    e.act(Model(Subdivide));
    assert_eq!(cage(&e).faces.len(), 4);
    assert_eq!(cage(&e).points[0].abs(), Vec3::new(0.75, 0., 0.75));
}
#[test]
fn hidden_components_cannot_be_picked_or_edited_through_an_object() {
    let mut e = editor("control-occlusion");
    let cam = e.scene.camera;
    e.scene.nodes.push(Node::new(
        Shape::Cube,
        cam.target + cam.basis().2 * 2.,
        1.1,
        2,
    ));
    e.act(ToggleEdit);
    touch(&mut e, SIZE / 2.);
    assert!(e.edit.as_ref().unwrap().part.is_none());
    e.act(Model(Extrude));
    assert!(e.undo.is_empty());
    assert_eq!(e.message.unwrap().0, crate::model::PICK);
}
#[test]
fn editing_and_sculpting_keep_duplicate_geometry_independent() {
    let mut e = editor("control-sculpt");
    face(&mut e);
    e.act(Model(Extrude));
    e.act(Model(Split));
    e.act(Model(Split));
    e.act(ToggleEdit);
    let original = e.scene.active().unwrap().sculpt.clone().unwrap();
    e.act(Copy);
    let n = e.scene.active_mut().unwrap();
    let m = Arc::make_mut(n.sculpt.as_mut().unwrap());
    m.displace(m.points[0], 0.28, Vec3::Y, 0.05);
    assert_ne!(original.points, m.points);
    let saved = decode(&encode(&e.scene).unwrap()).unwrap();
    assert_eq!(
        saved.active().unwrap().mesh().points,
        e.scene.active().unwrap().mesh().points
    );
    assert_eq!(saved.nodes[0].mesh().points, original.points);
}
#[test]
fn edit_controls_are_reachable_and_fit_the_hud_buffer() {
    let atlas = Atlas::read();
    let mut e = editor("control-hit");
    for width in [720., 802., 890., 1024.] {
        let size = vec2(width, 366.);
        for a in [
            ToggleEdit,
            Component(Mode::Vertex),
            MirrorDrag,
            Component(Mode::Edge),
            Model(Cut),
            Component(Mode::Face),
            Model(Extrude),
            Model(Inset),
            Model(Bevel),
            Model(FlipX),
            Model(Split),
            Model(Subdivide),
            Axis(0),
            Step(1),
            Undo,
            Redo,
            Save,
            ToggleEdit,
        ] {
            let u = Ui::build(&e, size, &atlas);
            assert!(u.vertices.len() * 16 <= 512 * 1024);
            let (r, _) = u.hits.iter().find(|(_, id)| *id == a).unwrap();
            let p = vec2(r.0 + r.2 * 0.5, r.1 + r.3 * 0.5);
            assert!(ui::hit(&u.hits, p) == Some(a));
            e.start(p, size, Some(a));
            e.end(p, size, Some(a));
        }
        assert!(e.edit_mode().is_none());
    }
    e.act(Select(2));
    e.act(ToggleEdit);
    e.act(Component(Mode::Vertex));
    let ui = Ui::build(&e, SIZE, &atlas);
    assert!(ui.vertices.len() * 16 <= 512 * 1024);
}

#[test]
fn sculpt_cannot_collapse_an_edited_face_and_corrupt_a_save() {
    let n = Node::new(Shape::Cube, Vec3::ZERO, 1., 0);
    let cage = Cage::of(&n);
    let mut m = cage.mesh().unwrap();
    let [a, b, _, _] = cage.faces[0].0.map(|i| cage.points[i as usize]);
    let before = m.points.clone();
    m.displace(a, 0.28, b - a, 1.);
    assert_eq!(m.points, before);
    assert_eq!(m.model.as_ref().unwrap().points, cage.points);
}
