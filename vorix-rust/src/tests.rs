use crate::{
    editor::{Action::*, Editor, Tool},
    mesh::*,
    scene::*,
};
use glam::Vec2;
use std::fs;

fn editor(case: &str) -> Editor {
    let dir = std::env::temp_dir().join(format!("vorix-tests-{}-{}", std::process::id(), case));
    fs::create_dir_all(&dir).unwrap();
    for i in 1..=3 {
        let _ = fs::remove_file(dir.join(format!("studio-{i}.json")));
    }
    let _ = fs::remove_file(dir.join("active"));
    Editor::new(dir)
}
#[test]
fn all_shapes_form_valid_triangle_meshes() {
    for s in SHAPES {
        let m = s.geometry();
        assert!(m.indices.len() >= 3 && m.indices.len() % 3 == 0);
        assert!(m.indices.iter().all(|i| (*i as usize) < m.points.len()));
        assert!(m.normals.iter().all(|n| n.is_normalized()));
        assert!(m.points.iter().all(|p| p.is_finite()));
    }
}
#[test]
fn nearest_surface_wins_and_hiding_removes_it_from_picking() {
    let size = Vec2::new(840., 390.);
    let mut s = Scene::default();
    let a = s.camera.target;
    s.nodes.push(Node::new(Shape::Sphere, a, 1., 0));
    s.nodes
        .push(Node::new(Shape::Cube, a + s.camera.basis().2 * 2., 1.5, 2));
    assert_eq!(s.pick(size, size / 2.).unwrap().0, 1);
    s.nodes[1].visible = false;
    assert_eq!(s.pick(size, size / 2.).unwrap().0, 0);
}
#[test]
fn preview_never_bakes_over_live_pose() {
    let mut e = editor("keys");
    let initial = e.scene.active().unwrap().pose;
    e.act(Key(0));
    e.act(Use(Tool::Rotate));
    e.act(Step(1));
    e.act(Key(1));
    let n = e.scene.active().unwrap();
    let end = n.pose;
    assert_ne!(initial, end);
    assert_eq!(initial, n.sampled(Some(0.)));
    assert_eq!(end, n.sampled(Some(1.)));
    assert_eq!(n.pose, end);
}
#[test]
fn gesture_is_one_undo_and_a_new_edit_clears_redo() {
    let mut e = editor("drag");
    let size = Vec2::new(800., 380.);
    e.act(Use(Tool::Move));
    let before = e.scene.active().unwrap().pose;
    e.start(size / 2., size, None);
    for i in 1..=32 {
        e.motion(size / 2. + Vec2::X * i as f32, size);
    }
    e.end(size / 2. + Vec2::X * 32., size, None);
    assert_eq!(e.undo.len(), 1);
    let after = e.scene.active().unwrap().pose;
    assert_ne!(before, after);
    e.act(Undo);
    assert_eq!(before, e.scene.active().unwrap().pose);
    e.act(Redo);
    assert_eq!(after, e.scene.active().unwrap().pose);
    e.act(Undo);
    e.act(Palette(7));
    assert!(e.redo.is_empty());
}
#[test]
fn sculpt_and_project_switch_round_trip() {
    let mut e = editor("storage");
    let size = Vec2::new(800., 380.);
    let original = e.scene.obj();
    e.act(Use(Tool::Sculpt));
    e.start(size / 2., size, None);
    e.end(size / 2., size, None);
    let result = e.scene.obj();
    assert_ne!(original, result);
    e.act(Project(1));
    assert!(e.scene.nodes.is_empty());
    e.act(Add(Shape::Capsule));
    e.act(Project(0));
    assert_eq!(e.scene.obj(), result);
    e.act(Project(1));
    assert_eq!(e.scene.nodes.len(), 1);
}
#[test]
fn corrupt_project_is_preserved() {
    let path = std::env::temp_dir().join(format!("vorix-corrupt-{}", std::process::id()));
    fs::create_dir_all(&path).unwrap();
    let file = path.join("studio-1.json");
    fs::write(&file, "bad").unwrap();
    let mut e = Editor::new(path);
    assert!(!e.flush(true));
    assert_eq!(fs::read_to_string(file).unwrap(), "bad");
}
#[test]
fn exported_indices_are_in_range_and_hidden_meshes_excluded() {
    let mut e = editor("obj");
    e.act(Visibility(1));
    let obj = e.scene.obj();
    assert!(!obj.contains("Ring"));
    let mut vertices = 0;
    for line in obj.lines() {
        if line.starts_with("v ") {
            vertices += 1;
        }
        if let Some(face) = line.strip_prefix("f ") {
            for n in face.split_whitespace() {
                assert!((1..=vertices).contains(&n.parse::<usize>().unwrap()));
            }
        }
    }
    assert!(vertices > 0);
}
#[test]
fn history_and_scene_are_bounded() {
    let mut e = editor("limits");
    for _ in 0..100 {
        e.act(Copy)
    }
    assert_eq!(e.scene.nodes.len(), MAX);
    assert_eq!(e.undo.len(), 32);
    e.act(Delete);
    e.act(Undo);
    assert_eq!(e.scene.nodes.len(), MAX);
}
#[test]
fn ui_commands_fit_common_screen_sizes_and_modal_blocks_the_viewport() {
    use crate::{editor::Panel, ui::*};
    let mut e = editor("ui");
    let atlas = Atlas::read();
    for size in [
        Vec2::new(720., 366.),
        Vec2::new(818., 366.),
        Vec2::new(945., 366.),
        Vec2::new(720., 540.),
    ] {
        for panel in [
            Panel::Closed,
            Panel::Add,
            Panel::Motion,
            Panel::Help,
            Panel::Projects,
            Panel::Layers,
            Panel::Palette,
        ] {
            e.panel = panel;
            let ui = Ui::build(&e, size, &atlas);
            assert!(ui.hits.iter().all(|(r, _)| r.0 >= 0.
                && r.1 >= 0.
                && r.0 + r.2 <= size.x
                && r.1 + r.3 <= size.y));
            if panel != Panel::Closed {
                assert!(hit(&ui.hits, Vec2::new(4., 5.)) == Some(Open(Panel::Closed)));
            } else {
                assert!(hit(&ui.hits, size / 2.).is_none());
                assert!(hit(&ui.hits, Vec2::new(size.x - 48., 35.)) == Some(Open(Panel::Add)));
            }
        }
    }
}
#[test]
fn axis_buttons_move_in_the_requested_direction() {
    let mut e = editor("axis");
    e.act(Use(Tool::Move));
    for i in 0..3 {
        let p = e.scene.active().unwrap().pose.pos;
        e.act(Axis(i));
        e.act(Step(1));
        assert!((e.scene.active().unwrap().pose.pos[i] - p[i] - 0.1).abs() < 1e-5);
        e.act(Undo);
        assert_eq!(e.scene.active().unwrap().pose.pos, p);
    }
}
#[test]
fn pinch_never_leaves_a_pointer_dragging_the_object() {
    let mut e = editor("pinch");
    let size = Vec2::new(720., 366.);
    let p = e.scene.active().unwrap().pose;
    let dist = e.scene.camera.dist;
    e.act(Use(Tool::Move));
    e.start(size / 2., size, None);
    e.two_fingers(Vec2::ZERO, Vec2::splat(20.), size);
    e.two_fingers(Vec2::ZERO, Vec2::splat(40.), size);
    assert_eq!(dist / 2., e.scene.camera.dist);
    e.motion(size / 2. + Vec2::splat(10.), size);
    assert_eq!(e.scene.active().unwrap().pose, p);
}
#[test]
fn fps_badge_handles_taps_without_mutating_the_scene_or_stopping_playback() {
    use crate::ui::{hit, Atlas, Ui};
    let atlas = Atlas::read();
    let mut e = editor("fps");
    let size = Vec2::new(366. * 1536. / 698., 366.);
    let p = Vec2::new(60., 170.);
    let before = e.scene.obj();
    e.play = Some(std::time::Instant::now());
    let time = e.play;
    for on in [true, false] {
        let ui = Ui::build(&e, size, &atlas);
        let button = hit(&ui.hits, p);
        assert!(button == Some(Measure));
        e.start(p, size, button);
        e.end(p, size, button);
        assert_eq!(e.fps.continuous(), on);
        assert_eq!(e.scene.obj(), before);
        assert!(e.undo.is_empty());
        assert_eq!(e.play, time);
    }
}
