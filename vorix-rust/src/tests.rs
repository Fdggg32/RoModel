use crate::{
    editor::{Action::*, Editor, Tool},
    mesh::*,
    scene::*,
};
use glam::{Vec2, Vec3};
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

#[test]
fn bounds_preserve_hits_for_edges_flat_and_deformed_geometry() {
    for shape in SHAPES {
        let base = shape.geometry();
        let mut points = base.points.clone();
        points[0].x = 1.8;
        let sculpted = base.deformed(points);
        for m in [base, &sculpted] {
            for axis in [Vec3::X, Vec3::Y, Vec3::Z] {
                for &p in m.points.iter().step_by(47) {
                    let origin = p + axis * 2.3;
                    let dir = axis * -0.7;
                    let exact = m.triangles(origin, dir);
                    assert_eq!(m.intersect(origin, dir), exact, "{shape:?}");
                    if let Some(t) = exact {
                        assert_eq!(m.intersect_before(origin, dir, t), exact);
                    }
                }
            }
        }
    }
}

#[test]
fn picking_matches_full_scan_with_non_uniform_scale_and_rotation() {
    let mut s = Scene::demo();
    for (i, n) in s.nodes.iter_mut().enumerate() {
        n.pose.scale = Vec3::new(0.1 + i as f32, 1.7, 0.83);
        n.pose.rot = Vec3::new(0.14, 0.52 * i as f32, 0.22);
    }
    let size = Vec2::new(800., 366.);
    for x in (0..800).step_by(37) {
        for y in (0..366).step_by(31) {
            let p = Vec2::new(x as f32, y as f32);
            let exact = s
                .nodes
                .iter()
                .enumerate()
                .filter_map(|(i, n)| {
                    let inv = n.pose.matrix().inverse();
                    let o = inv.transform_point3(s.camera.eye());
                    let d = inv.transform_vector3(s.camera.ray(size, p));
                    n.mesh().triangles(o, d).map(|t| (i, t, o + d * t))
                })
                .min_by(|a, b| a.1.total_cmp(&b.1))
                .map(|(i, _, p)| (i, p));
            assert_eq!(s.pick(size, p), exact);
        }
    }
}

#[test]
fn culling_keeps_near_plane_intersections_and_partially_visible_meshes() {
    use glam::Mat4;
    let b = Shape::Cube.geometry().bounds;
    assert!(b.visible(Mat4::IDENTITY));
    assert!(b.visible(Mat4::from_translation(Vec3::X * 1.5)));
    assert!(!b.visible(Mat4::from_translation(Vec3::X * 1.6)));
    assert!(Bounds::QUAD.visible(Mat4::from_scale(Vec3::splat(4.))));
    let projection = Mat4::perspective_rh_gl(0.78, 2., 0.04, 250.);
    assert!(b.visible(projection));
    assert!(!b.beyond_near(projection));
    assert!(!b.beyond_near(projection * Mat4::from_translation(-Vec3::Z * 0.53)));
    assert!(b.beyond_near(projection * Mat4::from_translation(-Vec3::Z * 2.)));
    assert!(b.visible(projection * Mat4::from_translation(-Vec3::Z * 2.)));
    assert!(!b.visible(projection * Mat4::from_translation(Vec3::Z * 2.)));
}

#[test]
fn sculpt_detaches_before_writing_and_undo_keeps_shared_geometry() {
    use std::sync::Arc;
    let mut e = editor("sculpt-copy");
    let size = Vec2::new(808., 366.);
    e.act(Use(Tool::Sculpt));
    e.start(size / 2., size, None);
    e.end(size / 2., size, None);
    let before = e.scene.obj();
    let snapshot = e.scene.active().unwrap().sculpt.clone().unwrap();
    let i = e.scene.selected.unwrap();
    e.act(Copy);
    let duplicate = e.scene.selected.unwrap();
    e.act(Use(Tool::Sculpt));
    let old_count = e.undo.len();
    e.start(size / 2., size, None);
    for dx in [6., 10., 14.] {
        e.motion(size / 2. + Vec2::X * dx, size);
    }
    e.end(size / 2. + Vec2::X * 14., size, None);
    assert_eq!(e.undo.len(), old_count + 1);
    let edited = e.scene.nodes[i].sculpt.as_ref().unwrap();
    assert!(!Arc::ptr_eq(edited, &snapshot));
    assert!(Arc::ptr_eq(&edited.indices, &snapshot.indices));
    assert!(Arc::ptr_eq(
        e.scene.nodes[duplicate].sculpt.as_ref().unwrap(),
        &snapshot
    ));
    let after = e.scene.obj();
    e.act(Undo);
    e.act(Undo);
    assert_eq!(e.scene.obj(), before);
    e.act(Redo);
    e.act(Redo);
    assert_eq!(e.scene.obj(), after);
}

#[test]
fn unchanged_selection_stays_clean_and_changes_still_persist() {
    let mut e = editor("clean-selection");
    let size = Vec2::new(804., 366.);
    e.act(Use(Tool::Move));
    for _ in 0..3 {
        e.start(size / 2., size, None);
        e.end(size / 2., size, None);
    }
    let dir = std::env::temp_dir().join(format!(
        "vorix-tests-{}-clean-selection",
        std::process::id()
    ));
    assert!(!dir.join("studio-1.json").exists());
    e.act(Select(2));
    e.act(Select(2));
    e.flush(false);
    assert_eq!(Editor::new(dir).scene.selected, Some(2));
}

#[test]
fn generated_solid_faces_point_outwards() {
    for shape in SHAPES {
        if shape == Shape::Plane {
            continue;
        }
        let geo = shape.geometry();
        for tri in geo.indices.chunks_exact(3) {
            let a = geo.points[tri[0] as usize];
            let b = geo.points[tri[1] as usize];
            let c = geo.points[tri[2] as usize];
            let center = (a + b + c) / 3.;
            let inner = if shape == Shape::Ring {
                Vec3::new(center.x, 0., center.z).normalize() * 0.55
            } else {
                Vec3::ZERO
            };
            assert!((b - a).cross(c - a).dot(center - inner) > 0., "{shape:?}");
        }
    }
}
