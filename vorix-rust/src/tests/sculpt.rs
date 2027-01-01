use super::*;
use crate::{
    editor::Panel,
    model::{Cage, Face, Operation},
    sculpt::{Brush, Brushes, Control},
    ui::{self, Atlas, Ui},
};
use glam::vec2;
use std::sync::Arc;

mod dynamic;
mod symmetry;

const SIZE: Vec2 = vec2(800., 366.);
const MID: Vec2 = vec2(400., 183.);

fn sphere(label: &str) -> Editor {
    let mut e = editor(label);
    e.scene.nodes = vec![Node::new(Shape::Sphere, Vec3::ZERO, 1., 0)];
    e.scene.camera.yaw = 0.;
    e.scene.camera.pitch = 0.;
    e.act(Focus);
    e.act(Use(Tool::Sculpt));
    e
}
fn tap(e: &mut Editor, p: Vec2) {
    e.start(p, SIZE, None);
    e.end(p, SIZE, None);
}
fn swipe(e: &mut Editor, from: Vec2, to: Vec2, steps: i32) {
    e.start(from, SIZE, None);
    for i in 1..=steps {
        e.motion(from.lerp(to, i as f32 / steps as f32), SIZE);
    }
    e.end(to, SIZE, None);
}
fn mesh(e: &Editor) -> &Mesh {
    e.scene.active().unwrap().mesh()
}

#[test]
fn each_brush_makes_distinct_persistent_geometry_and_one_undo() {
    let mut results = Vec::new();
    for brush in Brush::ALL {
        let case = format!("tool-{brush:?}");
        let mut e = sphere(&case);
        e.act(ChooseBrush(brush));
        for c in Control::ALL {
            e.brushes.adjust(c, 46);
        }
        let before = e.scene.obj();
        let topology = mesh(&e).indices.clone();
        swipe(&mut e, MID - vec2(13., 2.), MID + vec2(12., 6.), 12);
        let after = e.scene.obj();
        assert_ne!(before, after, "{brush:?}");
        assert!(
            !results.contains(&after),
            "{brush:?} duplicated another brush"
        );
        assert_eq!(e.undo.len(), 1, "{brush:?}");
        assert!(Arc::ptr_eq(&mesh(&e).indices, &topology));
        assert!(mesh(&e).normals.iter().all(|n| n.is_normalized()));
        assert_eq!(Editor::new(project_dir(&case)).scene.obj(), after);
        e.act(Undo);
        assert_eq!(e.scene.obj(), before);
        e.act(Redo);
        assert_eq!(e.scene.obj(), after);
        results.push(after);
    }
}

#[test]
fn reverse_directions_and_falloff_have_measurable_effects() {
    for brush in [
        Brush::Draw,
        Brush::Inflate,
        Brush::Clay,
        Brush::Crease,
        Brush::Pinch,
    ] {
        let mut e = sphere(&format!("direction-{brush:?}"));
        e.act(ChooseBrush(brush));
        let p = MID + vec2(2., -1.);
        let before = mesh(&e).points.clone();
        let i = before.iter().position(|v| v.z > 0.599).unwrap();
        let effect = |e: &Editor| {
            if brush == Brush::Pinch {
                mesh(e).points[i + 1].x - before[i + 1].x
            } else {
                mesh(e).points[i].z - before[i].z
            }
        };
        tap(&mut e, p);
        let plus = effect(&e);
        e.act(Undo);
        e.act(Pull);
        tap(&mut e, p);
        assert!(plus * effect(&e) < 0., "{brush:?}: {plus} {}", effect(&e));
    }
    let mut e = sphere("pressure");
    let mut dab = |size, strength, soft| {
        e.brushes.adjust(Control::Radius, size);
        e.brushes.adjust(Control::Strength, strength);
        e.brushes.adjust(Control::Softness, soft);
        let before = mesh(&e).points.clone();
        tap(&mut e, MID + vec2(2., 1.));
        let changes = mesh(&e)
            .points
            .iter()
            .zip(before)
            .map(|(a, b)| a.distance(b))
            .filter(|&v| v > 0.)
            .collect::<Vec<_>>();
        e.act(Undo);
        (changes.len(), changes.iter().sum::<f32>())
    };
    assert!(dab(60, 30, 70).0 > dab(20, 30, 70).0);
    assert!(dab(42, 80, 80).1 > dab(42, 20, 80).1 * 3.8);
    assert!(dab(52, 40, 0).1 > dab(52, 40, 100).1);
}

#[test]
fn grab_uses_first_hit_even_after_pointer_leaves_the_silhouette() {
    let mut e = sphere("grab-anchor");
    e.act(ChooseBrush(Brush::Grab));
    let p = MID + vec2(77., -4.);
    tap(&mut e, p);
    assert!(e.undo.is_empty() && e.scene.active().unwrap().sculpt.is_none());
    let start = mesh(&e).points.clone();
    let outside = p + vec2(47., 0.);
    assert!(e.scene.pick(SIZE, outside).is_none());
    swipe(&mut e, p, outside, 5);
    let result = &mesh(&e).points;
    assert!(result.iter().zip(&start).any(|(q, b)| q.x > b.x + 0.04));
    for (q, b) in result.iter().zip(start) {
        if b.x < 0. {
            assert_eq!(*q, b);
        }
        assert_eq!(q.y, b.y);
        assert_eq!(q.z, b.z);
    }
}

#[test]
fn fixed_spacing_resists_event_batching_and_stationary_pressure() {
    let mut e = sphere("spacing");
    e.brushes.adjust(Control::Radius, 40);
    let from = MID - vec2(24., 1.);
    let to = from + vec2(48., 0.);
    swipe(&mut e, from, to, 1);
    let single = e.scene.obj();
    e.act(Undo);
    swipe(&mut e, from, to, 24);
    assert_eq!(e.scene.obj(), single);
    e.act(Undo);
    e.start(from, SIZE, None);
    e.motion(to, SIZE);
    for _ in 0..20 {
        e.motion(to, SIZE);
    }
    e.end(to, SIZE, None);
    assert_eq!(e.scene.obj(), single);
}

#[test]
fn only_the_connected_front_patch_moves_even_with_nearby_geometry() {
    let mut e = sphere("layers");
    let mut cells = vec![];
    let mut points = vec![];
    for z in [0.1, 0.09] {
        let id = points.len() as u16;
        for y in [-0.1, 0.1] {
            for x in [-0.1, 0.1] {
                points.push(Vec3::new(x, y, z))
            }
        }
        cells.push(Face([id, id + 1, id + 3, id + 2]));
    }
    let c = Arc::new(Cage {
        points: points.clone(),
        faces: Arc::new(cells),
        smooth: false,
    });
    e.scene.nodes[0].sculpt = Some(Arc::new(c.mesh().unwrap()));
    e.brushes.adjust(Control::Radius, 90);
    tap(&mut e, MID + vec2(2., 1.));
    let changed = mesh(&e).coordinates();
    assert_ne!(changed[..4], points[..4]);
    assert_eq!(changed[4..], points[4..]);
    assert!(mesh(&e).model.as_ref().unwrap().validate().is_ok());
}

#[test]
fn duplicate_and_hard_edges_stay_welded_during_real_brush_strokes() {
    let mut e = editor("edit-brush");
    e.scene.nodes.truncate(1);
    e.act(ToggleEdit);
    for _ in 0..3 {
        e.act(Model(Operation::Split));
    }
    e.act(ToggleEdit);
    let original = e.scene.nodes[0].sculpt.clone().unwrap();
    e.act(Copy);
    e.act(Select(0));
    e.act(Focus);
    e.act(Use(Tool::Sculpt));
    e.act(ChooseBrush(Brush::Inflate));
    swipe(&mut e, MID - vec2(25., 0.), MID + vec2(28., 0.), 10);
    assert!(Arc::ptr_eq(
        e.scene.nodes[1].sculpt.as_ref().unwrap(),
        &original
    ));
    let m = mesh(&e);
    assert_ne!(m.points, original.points);
    let c = m.model.as_ref().unwrap();
    assert_eq!(c.mesh().unwrap().points, m.points);
    assert_eq!(
        decode(&encode(&e.scene).unwrap()).unwrap().obj(),
        e.scene.obj()
    );
}

fn button(e: &Editor, size: Vec2, atlas: &Atlas, a: crate::editor::Action) -> Vec2 {
    let view = Ui::build(e, size, atlas);
    assert!(view.vertices.len() * 16 <= 512 * 1024);
    let r = view.hits.iter().rev().find(|(_, act)| *act == a).unwrap().0;
    assert!(r.0 >= 0. && r.1 >= 0. && r.0 + r.2 <= size.x && r.1 + r.3 <= size.y);
    let pos = vec2(r.0 + r.2 * 0.5, r.1 + r.3 * 0.5);
    assert!(ui::hit(&view.hits, pos) == Some(a));
    pos
}
#[test]
fn all_brush_controls_fit_the_phone_and_leave_the_center_clear() {
    let atlas = Atlas::read();
    let mut e = sphere("fit-brushes");
    for size in [vec2(720., 366.), SIZE, vec2(945., 366.), vec2(720., 540.)] {
        for b in Brush::ALL.into_iter().chain([Brush::Mask]) {
            let a = ChooseBrush(b);
            let pos = button(&e, size, &atlas, a);
            e.start(pos, size, Some(a));
            e.end(pos, size, Some(a));
            assert_eq!(e.brushes.active, b);
            for c in Control::ALL {
                button(&e, size, &atlas, Slider(c));
            }
            for id in [
                Save,
                Undo,
                Redo,
                Use(Tool::Orbit),
                ResetBrush,
                Measure,
                ToggleSymmetry(0),
                ToggleSymmetry(1),
                ToggleSymmetry(2),
                ClearMask,
                InvertMask,
                Focus,
                ToggleEdit,
                Open(Panel::Layers),
            ] {
                button(&e, size, &atlas, id);
            }
            if b.directions().is_some() {
                button(&e, size, &atlas, Push);
                button(&e, size, &atlas, Pull);
            }
            assert!(ui::hit(&Ui::build(&e, size, &atlas).hits, size * 0.5).is_none());
        }
    }
    e.act(Open(Panel::Layers));
    assert!(ui::hit(&Ui::build(&e, SIZE, &atlas).hits, MID) == Some(Open(Panel::Closed)));
}
#[test]
fn sliders_capture_drag_persist_per_brush_and_keep_redo() {
    let case = "brush-profile";
    let atlas = Atlas::read();
    let mut e = sphere(case);
    tap(&mut e, MID + Vec2::X);
    e.act(Undo);
    let snapshot = e.scene.obj();
    let before = e.brushes.current();
    for c in Control::ALL {
        let a = Slider(c);
        let p = button(&e, SIZE, &atlas, a);
        e.start(p, SIZE, Some(a));
        assert_eq!(e.brush_cursor(SIZE), Some(MID));
        e.motion(vec2(-100., 30.), SIZE);
        assert_eq!(e.brushes.current().value(c), c.range().0);
        e.motion(vec2(1000., 35.), SIZE);
        e.end(vec2(1000., 35.), SIZE, None);
        assert_eq!(e.brushes.current().value(c), c.range().1);
        assert_eq!(e.brush_cursor(SIZE), None);
    }
    let custom = e.brushes.current();
    assert_ne!(custom, before);
    e.act(ChooseBrush(Brush::Clay));
    assert_ne!(e.brushes.current(), custom);
    e.act(ResetBrush);
    assert_eq!(e.scene.obj(), snapshot);
    assert!(e.undo.is_empty() && e.redo.len() == 1);
    let mut reopened = Editor::new(project_dir(case));
    assert_eq!(reopened.brushes, e.brushes);
    reopened.act(Use(Tool::Sculpt));
    reopened.act(ChooseBrush(Brush::Draw));
    assert_eq!(reopened.brushes.current(), custom);
    reopened.act(ResetBrush);
    assert_eq!(reopened.brushes.current(), before);
}
#[test]
fn invalid_preference_fields_fall_back_without_affecting_scene_data() {
    let mut b = Brushes::default();
    b.active = Brush::Crease;
    let data = b.encode();
    for i in 0..data.len() {
        let mut bad = data;
        bad[i] = 255;
        assert_eq!(Brushes::decode(&bad), Brushes::default());
        assert_eq!(Brushes::decode(&data[..i]), Brushes::default());
    }
    assert_eq!(Brushes::decode(&data), b);
}
#[test]
fn pinch_zoom_and_sparse_face_misses_do_not_sculpt_or_lose_redo() {
    let mut e = editor("brush-zoom");
    e.act(ToggleEdit);
    e.act(Model(Operation::FlipX));
    e.act(ToggleEdit);
    e.act(Copy);
    e.act(Undo);
    e.act(Use(Tool::Sculpt));
    let saved = e.scene.obj();
    let previous = e.undo.len();
    e.brushes.adjust(Control::Radius, 10);
    tap(&mut e, MID);
    assert!(e.message.is_some());
    e.start(MID, SIZE, None);
    e.two_fingers(MID - Vec2::X * 20., MID + Vec2::X * 20., SIZE);
    e.two_fingers(MID - Vec2::X * 27., MID + Vec2::X * 27., SIZE);
    e.cancel();
    assert_eq!(e.scene.obj(), saved);
    assert_eq!(e.undo.len(), previous);
    assert_eq!(e.redo.len(), 1);
    assert!(e.brush_cursor(SIZE).is_none());
}
#[test]
fn reject_single_step_flips_and_invalid_values() {
    let mut e = sphere("brush-invalid");
    let m = mesh(&e);
    let mut moved = m.points.clone();
    moved.swap(m.indices[0] as usize, m.indices[1] as usize);
    assert!(!m.valid_sculpt(&moved));
    moved.clone_from(&m.points);
    moved[0].x = f32::NAN;
    assert!(!m.valid_sculpt(&moved));
    for b in Brush::ALL.into_iter().chain([Brush::Mask]) {
        e.act(ChooseBrush(b));
        e.brushes.adjust(Control::Radius, 72);
        e.brushes.adjust(Control::Softness, 0);
        e.brushes.adjust(Control::Strength, 100);
        swipe(&mut e, MID - vec2(20., 10.), MID + vec2(48., -10.), 5);
        assert!(decode(&encode(&e.scene).unwrap()).is_ok());
        let m = mesh(&e);
        assert!(m.indices.chunks_exact(3).all(|t| {
            let [a, b, c] = [t[0], t[1], t[2]].map(|v| m.points[v as usize]);
            (b - a).cross(c - a).length_squared() > 1e-20
        }));
    }
}

#[test]
fn repeated_grabs_reset_the_anchor_and_cursor_tracks_sub_step_motion() {
    let mut e = sphere("fresh-grab");
    e.act(ChooseBrush(Brush::Grab));
    let left = MID - vec2(58., 0.);
    let right = MID + vec2(58., 0.);
    e.start(left, SIZE, None);
    e.motion(left + Vec2::X, SIZE);
    assert_eq!(e.brush_cursor(SIZE), Some(left + Vec2::X));
    e.end(left - vec2(16., 0.), SIZE, None);
    let first = mesh(&e).points.clone();
    swipe(&mut e, right, right + vec2(18., 0.), 6);
    assert_ne!(&first, &mesh(&e).points);
    for (p, q) in first.iter().zip(&mesh(&e).points) {
        if p.x < 0. {
            assert_eq!(p, q)
        }
    }
    assert_eq!(e.undo.len(), 2);
}
