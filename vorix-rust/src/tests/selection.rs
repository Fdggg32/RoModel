use super::*;
use crate::{
    editor::PickTool,
    model::{Boolean::*, Mode, Projection},
};
use glam::vec2;
const VIEW: Vec2 = vec2(830., 366.);
fn pair(case: &str) -> Editor {
    let mut e = editor(case);
    e.scene.nodes = vec![
        Node::new(Shape::Cube, Vec3::ZERO, 1., 2),
        Node::new(Shape::Cube, Vec3::X * 0.45, 1., 1),
    ];
    e.act(ToggleGroup);
    e.act(Select(1));
    e
}
fn touch(e: &mut Editor, p: Vec2) {
    e.start(p, VIEW, None);
    e.end(p, VIEW, None)
}
fn rect(e: &mut Editor) {
    e.act(Pick(PickTool::Box));
    let a = vec2(90., 65.);
    let b = VIEW - a;
    e.start(a, VIEW, None);
    e.motion(b, VIEW);
    assert_eq!(e.marquee(), Some((a, b)));
    e.end(b, VIEW, None);
    assert!(e.marquee().is_none());
}
#[test]
fn ordered_subtraction_keeps_the_chosen_material_and_reopens() {
    let case = "pair-transaction";
    let mut e = pair(case);
    e.act(Swap);
    assert_eq!(e.selected_objects(), &[1, 0]);
    let original = e.scene.obj();
    e.act(Combine(Subtract));
    assert_eq!(e.undo.len(), 1);
    assert_eq!(e.scene.active().unwrap().color, 1);
    assert!(!e.scene.nodes[0].visible);
    let cut = e.scene.obj();
    assert_ne!(cut, original);
    e.act(Undo);
    assert_eq!(e.scene.obj(), original);
    e.act(Redo);
    assert_eq!(e.scene.obj(), cut);
    assert!(e.flush(true));
    let fresh = Editor::new(project_dir(case));
    assert_eq!(fresh.scene.obj(), cut);
    assert!(!fresh.scene.nodes[0].visible);
}
#[test]
fn empty_or_invalid_operation_keeps_redo_and_both_operands() {
    let mut e = pair("pair-rejected");
    e.act(CenterPair);
    let before = e.scene.obj();
    e.act(Combine(Subtract));
    assert_eq!(before, e.scene.obj());
    assert_eq!(e.undo.len(), 1);
    e.act(Undo);
    e.act(Select(1));
    e.scene.nodes[1].pose.pos.x = 3.;
    let before = e.scene.obj();
    e.act(Combine(Intersect));
    assert_eq!(before, e.scene.obj());
    assert_eq!(e.redo.len(), 1);
    assert!(e.undo.is_empty());
    e.scene.nodes[1].shape = Shape::Plane;
    e.act(Combine(Union));
    assert_eq!(e.message.unwrap().0, "اختر مجسمين مغلقين");
    assert!(e.undo.is_empty());
}
#[test]
fn object_marquee_and_translation_do_not_move_hidden_layers() {
    let mut e = editor("select-group");
    e.act(Visibility(2));
    e.act(ToggleGroup);
    rect(&mut e);
    assert_eq!(e.selected_objects(), &[0, 1]);
    let before = e.scene.clone();
    e.act(Pick(PickTool::Move));
    e.act(Axis(0));
    let p = VIEW * 0.5;
    e.start(p, VIEW, None);
    for k in 1..4 {
        e.motion(p + Vec2::X * k as f32 * 10., VIEW);
    }
    e.end(p + Vec2::X * 30., VIEW, None);
    let d = e.scene.nodes[0].pose.pos - before.nodes[0].pose.pos;
    assert!(d.x > 0.);
    assert!((e.scene.nodes[1].pose.pos - before.nodes[1].pose.pos - d).length() < 1e-5);
    assert_eq!(e.scene.nodes[2].pose, before.nodes[2].pose);
    assert_eq!(e.undo.len(), 2);
    e.act(Undo);
    assert_eq!(e.scene.obj(), before.obj());
    e.act(Project(1));
    assert!(!e.selecting_objects());
}
#[test]
fn edit_rectangles_translate_shared_corners_only_once() {
    let mut e = editor("select-subset");
    e.act(ToggleEdit);
    for mode in [Mode::Face, Mode::Edge, Mode::Vertex] {
        e.act(Component(mode));
        rect(&mut e);
        let edit = e.edit.as_ref().unwrap();
        assert!(edit.all().count() > 1);
        let ids = edit.ids();
        let initial = edit.cage.points.clone();
        let matrix = e.scene.active().unwrap().pose.matrix();
        e.act(Axis(1));
        e.act(Step(1));
        for (i, p) in initial.into_iter().enumerate() {
            let change = e.edit.as_ref().unwrap().cage.points[i] - p;
            let expected = if ids.contains(&(i as u16)) {
                Vec3::Y * 0.1
            } else {
                Vec3::ZERO
            };
            assert!((matrix.transform_vector3(change) - expected).length() < 1e-5);
        }
        e.act(Undo);
    }
    let edit = e.edit.as_ref().unwrap();
    let proj = Projection::new(&edit.cage, &e.scene, VIEW);
    let id = proj.vertices.iter().position(|v| *v).unwrap();
    let p = proj.point(id as u16).unwrap();
    touch(&mut e, p);
    assert_eq!(e.edit.as_ref().unwrap().all().count(), 1);
    touch(&mut e, p);
    assert_eq!(e.edit.as_ref().unwrap().all().count(), 0);
}

#[test]
fn parameter_changes_are_not_mesh_edits_and_bevel_is_one_step() {
    use crate::model::{Operation::*, Parameter::*};
    let mut e = editor("params");
    e.act(ToggleEdit);
    touch(&mut e, VIEW * 0.5);
    e.act(EditSettings);
    e.act(Adjust(Distance, 1));
    e.act(Adjust(Width, 1));
    for _ in 0..3 {
        e.act(Adjust(Segments, 1));
    }
    e.act(EditSettings);
    assert!(e.undo.is_empty());
    let control = e.edit.as_ref().unwrap();
    let pts = control.ids();
    let before = control.cage.points[pts[0] as usize];
    e.act(Model(Extrude));
    let after = &e.edit.as_ref().unwrap().cage;
    assert!((before.distance(after.points[8]) - 0.4).abs() < 0.00001);
    let extruded = e.scene.obj();
    e.act(Model(Bevel));
    let c = &e.edit.as_ref().unwrap().cage;
    assert_eq!((c.points.len(), c.faces.len()), (28, 26));
    let diagonal = c.points[24].distance(c.points[26]);
    assert!((diagonal - 0.75 * 2f32.sqrt()).abs() < 1e-5);
    assert_eq!(e.undo.len(), 2);
    e.act(Undo);
    assert_eq!(e.scene.obj(), extruded);
}
#[test]
fn deletion_fill_and_merge_preserve_editability() {
    use crate::model::{Operation::*, Part};
    let mut e = editor("rebuild");
    e.act(ToggleEdit);
    touch(&mut e, VIEW / 2.);
    e.act(Model(DeleteFaces));
    let c = &e.edit.as_ref().unwrap().cage;
    assert_eq!(c.faces.len(), 5);
    let mut open = std::collections::BTreeSet::new();
    for (a, b) in c.faces.iter().flat_map(|f| f.edges()) {
        if !open.remove(&(b, a)) {
            open.insert((a, b));
        }
    }
    let &(a, b) = open.first().unwrap();
    e.act(Component(Mode::Edge));
    e.edit.as_mut().unwrap().replace(vec![Part::Line(a, b)]);
    e.act(Model(Fill));
    let c = &e.edit.as_ref().unwrap().cage;
    assert_eq!(c.faces.len(), 6);
    let (a, b) = c.faces[0].edges().next().unwrap();
    e.act(Component(Mode::Vertex));
    e.edit
        .as_mut()
        .unwrap()
        .replace(vec![Part::Point(a), Part::Point(b)]);
    e.act(Model(Merge));
    let c = &e.edit.as_ref().unwrap().cage;
    assert_eq!(c.points.len(), 7);
    assert_eq!(c.faces.iter().filter(|f| f.ids().len() == 3).count(), 2);
    assert!(decode(&encode(&e.scene).unwrap()).is_ok());
    e.act(Undo);
    assert_eq!(e.edit.as_ref().unwrap().cage.points.len(), 8);
    e.act(Undo);
    assert_eq!(e.edit.as_ref().unwrap().cage.faces.len(), 5);
}
#[test]
fn group_and_component_tools_fit_landscape_and_settings_are_modal() {
    use crate::{
        model::{Operation::*, Parameter::*},
        ui::{self, Atlas, Ui},
    };
    let atlas = Atlas::read();
    for size in [vec2(720., 366.), vec2(818., 366.), vec2(720., 540.)] {
        let mut e = editor(&format!("screen-{}-{}", size.x, size.y));
        let check = |e: &Editor, actions: &[_]| {
            let view = Ui::build(e, size, &atlas);
            for &a in actions {
                let (r, _) = view.hits.iter().rev().find(|(_, id)| *id == a).unwrap();
                let p = vec2(r.0 + r.2 * 0.5, r.1 + r.3 * 0.5);
                assert!(ui::hit(&view.hits, p) == Some(a));
                assert!(r.0 >= 0. && r.1 >= 0. && r.0 + r.2 <= size.x && r.1 + r.3 <= size.y);
            }
        };
        check(&e, &[ToggleGroup, ToggleEdit, Copy, Delete]);
        e.act(ToggleGroup);
        e.act(Select(2));
        check(
            &e,
            &[
                ToggleGroup,
                Pick(PickTool::Box),
                Pick(PickTool::Add),
                Pick(PickTool::Move),
                Combine(Union),
                Combine(Intersect),
                Combine(Subtract),
                Swap,
                CenterPair,
                ClearSelection,
            ],
        );
        e.act(ToggleGroup);
        e.act(ToggleEdit);
        check(
            &e,
            &[
                Model(Extrude),
                Model(DeleteFaces),
                Model(Subdivide),
                Model(Bevel),
                EditSettings,
                ToggleEdit,
            ],
        );
        e.act(EditSettings);
        check(
            &e,
            &[
                Adjust(Distance, 1),
                Adjust(Width, -1),
                Adjust(Segments, 1),
                EditSettings,
            ],
        );
        assert!(ui::hit(&Ui::build(&e, size, &atlas).hits, vec2(18., 18.)) == Some(EditSettings));
    }
}

#[test]
fn solid_worker_discards_stale_results_and_persists_only_completed_operations() {
    let case = "background-csg";
    let mut e = pair(case);
    e.background_solids(|| {}).unwrap();
    e.background_saves(|| {}).unwrap();
    e.act(Combine(Subtract));
    assert!(e.calculating());
    e.act(Swap);
    assert!(!e.calculating());
    assert!(e.poll_solids(true));
    assert!(e.undo.is_empty());
    assert!(e.scene.nodes[1].visible);
    e.act(Combine(Union));
    e.act(Project(1));
    e.poll_solids(true);
    assert!(e.scene.nodes.is_empty());
    e.act(Project(0));
    e.act(ToggleGroup);
    e.act(Select(0));
    e.act(Combine(Intersect));
    assert!(e.poll_solids(true));
    assert_eq!(e.undo.len(), 1);
    assert!(e.flush(true));
    assert_eq!(Editor::new(project_dir(case)).scene.obj(), e.scene.obj());
}
