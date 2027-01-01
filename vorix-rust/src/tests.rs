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
        for suffix in [
            "json",
            "bak",
            "previous",
            "damaged-1",
            "damaged-2",
            "bak.tmp",
            "json.tmp",
        ] {
            let _ = fs::remove_file(dir.join(format!("studio-{i}.{suffix}")));
        }
    }
    let _ = fs::remove_file(dir.join("active"));
    let _ = fs::remove_file(dir.join("grid"));
    let _ = fs::remove_file(dir.join("performance"));
    let _ = fs::remove_file(dir.join("graphics"));
    let _ = fs::remove_file(dir.join("brushes"));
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
            Panel::Formats,
            Panel::Performance,
            Panel::Graphics,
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
    assert!(e.moving());
    e.cancel();
    assert!(!e.moving());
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

fn project_dir(case: &str) -> std::path::PathBuf {
    std::env::temp_dir().join(format!("vorix-tests-{}-{}", std::process::id(), case))
}

#[test]
fn damaged_startup_never_traps_the_user_or_overwrites_a_file() {
    let case = "recovery-blocked";
    let _ = editor(case);
    let root = project_dir(case);
    let path = root.join("studio-1.json");
    fs::write(&path, b"broken").unwrap();
    fs::write(path.with_extension("bak"), b"{").unwrap();
    save(&root.join("studio-2.json"), &Scene::default()).unwrap();
    let mut e = Editor::new(root.clone());
    assert!(e.is_unavailable());
    assert_eq!(e.panel, crate::editor::Panel::Projects);
    e.act(Open(crate::editor::Panel::Closed));
    let sz = Vec2::new(800., 366.);
    e.start(sz / 2., sz, None);
    e.motion(sz / 2. + Vec2::splat(25.), sz);
    e.end(sz / 2., sz, None);
    e.two_fingers(Vec2::ZERO, sz, sz);
    e.act(Add(Shape::Cube));
    assert!(e.scene.nodes.is_empty());
    assert!(!e.flush(true));
    e.act(Project(1));
    assert_eq!(e.slot, 1);
    assert!(!e.is_unavailable());
    assert_eq!(fs::read(&path).unwrap(), b"broken");
    assert_eq!(fs::read(path.with_extension("bak")).unwrap(), b"{");
    e.act(Project(0));
    assert_eq!(e.slot, 1);
}

#[test]
fn backup_restores_last_good_scene_and_archives_bad_bytes() {
    let case = "restore";
    let mut e = editor(case);
    let root = project_dir(case);
    let main = root.join("studio-1.json");
    e.act(Use(Tool::Sculpt));
    let size = Vec2::new(810., 366.);
    e.start(size / 2., size, None);
    e.end(size / 2., size, None);
    let first = fs::read(&main).unwrap();
    assert_eq!(first, fs::read(main.with_extension("bak")).unwrap());
    let obj = e.scene.obj();
    e.act(Delete);
    assert!(e.flush(false));
    assert_ne!(first, fs::read(&main).unwrap());
    assert_eq!(first, fs::read(main.with_extension("bak")).unwrap());
    fs::write(&main, b"incomplete").unwrap();
    let restored = Editor::new(root.clone());
    assert_eq!(restored.scene.obj(), obj);
    assert_eq!(fs::read(&main).unwrap(), first);
    assert_eq!(
        fs::read(main.with_extension("damaged-1")).unwrap(),
        b"incomplete"
    );
    assert!(!restored.is_unavailable());
    fs::remove_file(&main).unwrap();
    assert_eq!(Editor::new(root).scene.obj(), obj);
}

#[test]
fn aborted_write_keeps_both_generations_and_retries() {
    let case = "abort-save";
    let mut e = editor(case);
    let root = project_dir(case);
    let main = root.join("studio-1.json");
    assert!(e.flush(true));
    e.act(Add(Shape::Cylinder));
    assert!(e.flush(false));
    let before = fs::read(&main).unwrap();
    let backup = fs::read(main.with_extension("bak")).unwrap();
    let obstacle = root.join("studio-1.json.tmp");
    fs::create_dir(&obstacle).unwrap();
    e.act(Delete);
    e.act(Project(1));
    assert_eq!(e.slot, 0);
    assert_eq!(fs::read(&main).unwrap(), before);
    assert_eq!(fs::read(main.with_extension("bak")).unwrap(), backup);
    fs::remove_dir(obstacle).unwrap();
    assert!(e.flush(false));
    assert_eq!(fs::read(main.with_extension("bak")).unwrap(), before);
}

#[test]
fn external_change_and_newer_version_are_preserved() {
    let case = "conflict";
    let mut e = editor(case);
    let root = project_dir(case);
    assert!(e.flush(true));
    let main = root.join("studio-1.json");
    let backup = fs::read(main.with_extension("bak")).unwrap();
    let other = br#"{"version":4,"scene":{"newer":1}}"#;
    fs::write(&main, other).unwrap();
    e.act(Delete);
    assert!(!e.flush(false));
    assert!(Editor::new(root).is_unavailable());
    assert_eq!(fs::read(&main).unwrap(), other);
    assert_eq!(fs::read(main.with_extension("bak")).unwrap(), backup);
}

#[test]
fn grid_preference_persists_without_altering_either_project() {
    let case = "persist-grid";
    let mut e = editor(case);
    e.act(ToggleGrid);
    e.act(Project(1));
    assert!(!e.grid);
    let mut e = Editor::new(project_dir(case));
    assert!(!e.grid);
    e.act(ToggleGrid);
    assert!(Editor::new(project_dir(case)).grid);
    assert!(!project_dir(case).join("studio-1.json").exists());
    assert!(!project_dir(case).join("studio-2.json").exists());
}

#[test]
fn repeated_property_actions_do_not_erase_redo() {
    let mut e = editor("redo");
    e.act(Palette(8));
    e.act(Undo);
    assert_eq!(e.scene.active().unwrap().color, 0);
    for action in [Palette(0), ClearKeys, Go(0), Rest] {
        e.act(action);
        assert_eq!((e.undo.len(), e.redo.len()), (0, 1));
    }
    e.act(Redo);
    assert_eq!(e.scene.active().unwrap().color, 8);
    e.act(Undo);
    e.act(Palette(2));
    assert!(e.redo.is_empty());
}

#[test]
fn dragging_rendered_handles_constrains_the_axis_instead_of_orbiting() {
    use crate::ui::{hit, Atlas, Ui};
    let atlas = Atlas::read();
    let mut e = editor("handles");
    e.act(Project(1));
    e.act(Add(Shape::Cylinder));
    let size = Vec2::new(366. * 1536. / 698., 366.);
    let cam = e.scene.camera;
    let (right, up, _) = cam.basis();
    let pose = e.scene.active().unwrap().pose;
    let center = cam.project(size, pose.pos).unwrap();
    for tool in [Tool::Move, Tool::Rotate, Tool::Scale] {
        for (i, d) in [Vec3::X, Vec3::Y, Vec3::Z].into_iter().enumerate() {
            e.act(Use(tool));
            let ui = Ui::build(&e, size, &atlas);
            let point = center + Vec2::new(d.dot(right), -d.dot(up)) * 75.;
            assert!(hit(&ui.hits, point) == Some(Handle(i)));
            let at = point + Vec2::new(12., -15.);
            e.start(point, size, hit(&ui.hits, point));
            e.motion(point.lerp(at, 0.5), size);
            e.motion(at, size);
            e.end(at, size, hit(&ui.hits, at));
            let changed = e.scene.active().unwrap().pose;
            let delta = match tool {
                Tool::Move => changed.pos - pose.pos,
                Tool::Rotate => changed.rot - pose.rot,
                _ => changed.scale - pose.scale,
            };
            assert!(delta[i].abs() > 1e-5);
            assert_eq!(delta - d * delta[i], Vec3::ZERO);
            assert_eq!(
                (e.scene.camera.yaw, e.scene.camera.pitch),
                (cam.yaw, cam.pitch)
            );
            e.act(Undo);
            assert_eq!(e.scene.active().unwrap().pose, pose);
        }
    }
}

#[test]
fn hidden_objects_cannot_be_edited_deleted_or_played_alone() {
    let mut e = editor("visibility");
    e.act(Key(0));
    e.act(Use(Tool::Move));
    e.act(Step(1));
    e.act(Key(1));
    e.act(Visibility(0));
    assert!(e.scene.selected.is_none());
    let before = encode(&e.scene).unwrap();
    for a in [Select(0), Palette(4), Step(-1), ClearKeys, Delete, Copy] {
        e.act(a);
    }
    assert_eq!(before, encode(&e.scene).unwrap());
    e.act(Select(1));
    e.act(Play);
    assert!(e.play.is_none());
    e.act(Visibility(0));
    e.act(Play);
    assert!(e.play.is_some());
    e.act(Visibility(0));
    assert!(e.play.is_none());
    assert_eq!(e.scene.selected, Some(1));
}

#[test]
fn old_hidden_selection_is_cleared_on_load() {
    let mut scene = Scene::demo();
    scene.nodes[0].visible = false;
    let fixed = decode(&encode(&scene).unwrap()).unwrap();
    assert_eq!(fixed.selected, None);
    assert_eq!(fixed.nodes.len(), 3);
    assert!(!fixed.nodes[0].visible);
}

#[test]
fn inserted_and_copied_planes_have_separate_footprints() {
    let mut e = editor("separate-planes");
    e.act(Project(1));
    for _ in 0..4 {
        e.act(Add(Shape::Plane));
    }
    e.act(Key(0));
    e.act(Copy);
    assert_eq!(e.scene.nodes.len(), 5);
    for (i, node) in e.scene.nodes.iter().enumerate() {
        for prev in &e.scene.nodes[..i] {
            let distance = (node.pose.pos - prev.pose.pos).abs();
            assert!(distance.x >= 2. || distance.z >= 2.);
        }
    }
    let n = e.scene.active().unwrap();
    assert_eq!(n.pose, n.keys[0].unwrap());
}

#[test]
fn surfaces_still_support_objects_and_failed_placement_keeps_history() {
    let mut e = editor("plane-floor");
    e.act(Project(1));
    e.act(Add(Shape::Plane));
    e.act(Add(Shape::Cube));
    assert_eq!(e.scene.active().unwrap().pose.pos, Vec3::Y * 0.5);
    let mut floor = Node::new(Shape::Plane, Vec3::ZERO, 25., 0);
    let mut mesh = floor.mesh().points.clone();
    for point in &mut mesh {
        *point *= 4.;
    }
    floor.sculpt = Some(std::sync::Arc::new(floor.mesh().deformed(mesh)));
    e.scene.nodes = vec![floor];
    e.scene.selected = Some(0);
    let undo = e.undo.len();
    e.act(Add(Shape::Plane));
    assert_eq!(e.scene.nodes.len(), 1);
    assert_eq!(e.undo.len(), undo);
}

#[test]
fn latest_completed_gesture_wins_and_backups_survive_switch() {
    use std::sync::{
        atomic::{AtomicUsize, Ordering},
        Arc,
    };
    let case = "bg-switch";
    let mut e = editor(case);
    let dir = project_dir(case);
    let wakes = Arc::new(AtomicUsize::new(0));
    let counter = wakes.clone();
    e.background_saves(move || {
        counter.fetch_add(1, Ordering::SeqCst);
    })
    .unwrap();
    e.act(Palette(1));
    e.cancel();
    let first = e.scene.active().unwrap().color;
    for i in 2..=101 {
        e.act(Palette(i % 12));
        e.cancel();
    }
    let last = e.scene.active().unwrap().color;
    e.act(Project(1));
    assert_eq!(e.slot, 1);
    let path = dir.join("studio-1.json");
    assert_eq!(load(&path).unwrap().active().unwrap().color, last);
    assert_eq!(
        load(&path.with_extension("bak"))
            .unwrap()
            .active()
            .unwrap()
            .color,
        first
    );
    assert!(wakes.load(Ordering::SeqCst) <= 2);
    e.act(Add(Shape::Cone));
    e.cancel();
    e.act(Project(0));
    assert_eq!(e.scene.active().unwrap().color, last);
    assert_eq!(
        load(&dir.join("studio-2.json")).unwrap().nodes[0].shape,
        Shape::Cone
    );
}

#[test]
fn failed_background_write_keeps_latest_edit_and_blocks_switch_until_retry() {
    use std::{sync::mpsc, time::Duration};
    let case = "bg-error";
    let mut e = editor(case);
    let dir = project_dir(case);
    assert!(e.flush(true));
    let main = dir.join("studio-1.json");
    let before = fs::read(&main).unwrap();
    let obstacle = dir.join("studio-1.json.tmp");
    fs::create_dir(&obstacle).unwrap();
    let (tx, rx) = mpsc::channel();
    e.background_saves(move || tx.send(()).unwrap()).unwrap();
    e.act(Delete);
    e.cancel();
    e.act(Palette(6));
    e.cancel();
    rx.recv_timeout(Duration::from_secs(3)).unwrap();
    assert!(e.poll_saves());
    assert_eq!(e.message.unwrap().0, "تعذّر الحفظ");
    e.act(Project(2));
    assert_eq!(e.slot, 0);
    assert_eq!(fs::read(&main).unwrap(), before);
    fs::remove_dir(&obstacle).unwrap();
    e.act(Save);
    rx.recv_timeout(Duration::from_secs(3)).unwrap();
    assert!(e.poll_saves());
    assert_eq!(e.message.unwrap().0, "تم الحفظ");
    let stored = load(&main).unwrap();
    assert_eq!(stored.nodes.len(), 2);
    assert_eq!(stored.active().unwrap().color, 6);
    assert_eq!(fs::read(main.with_extension("bak")).unwrap(), before);
}

#[test]
fn in_flight_write_cannot_clear_a_later_unscheduled_change() {
    let case = "bg-final";
    let mut e = editor(case);
    e.background_saves(|| {}).unwrap();
    e.act(Palette(1));
    e.cancel();
    e.act(Palette(9));
    assert!(e.flush(false));
    assert_eq!(
        load(&project_dir(case).join("studio-1.json"))
            .unwrap()
            .active()
            .unwrap()
            .color,
        9
    );
}

#[test]
fn streamed_export_is_a_snapshot_and_rejects_partial_writes() {
    use crate::jobs::Worker;
    let mut e = editor("bg-export");
    let original = e.scene.obj();
    e.act(Export(crate::export::Format::Obj));
    e.act(Delete);
    let mut worker = Worker::new(
        "test-export",
        |s: Scene| {
            let mut bytes = Vec::new();
            s.write_obj(&mut bytes).unwrap();
            bytes
        },
        || {},
    )
    .unwrap();
    assert!(worker.submit(e.export.take().unwrap().0));
    assert!(!worker.submit(e.scene.clone()));
    assert_eq!(worker.poll(true).unwrap().unwrap(), original.as_bytes());
    assert_ne!(e.scene.obj(), original);
    let mut short = [0u8; 64];
    assert!(e.scene.write_obj(short.as_mut_slice()).is_err());
}

#[test]
fn performance_buttons_preserve_project_settings_and_restore_limits() {
    use crate::{
        editor::Panel,
        ui::{hit, Atlas, Ui},
    };
    let case = "performance";
    let mut e = editor(case);
    let original = e.scene.obj();
    let atlas = Atlas::read();
    let size = Vec2::new(720., 366.);
    let tap = |e: &mut Editor, action| {
        let ui = Ui::build(e, size, &atlas);
        let r = ui.hits.iter().rev().find(|h| h.1 == action).unwrap().0;
        let p = Vec2::new(r.0 + r.2 / 2., r.1 + r.3 / 2.);
        let button = hit(&ui.hits, p);
        assert!(button == Some(action));
        e.start(p, size, button);
        e.end(p, size, button);
    };
    tap(&mut e, Open(Panel::Performance));
    for limit in [30, 60, 120, 0, 90] {
        tap(&mut e, Limit(limit));
        assert_eq!(e.settings.active_limit(), limit);
    }
    tap(&mut e, TogglePower);
    assert_eq!(e.settings.active_limit(), 30);
    assert!(!e.settings.cast_shadows());
    assert!(!Ui::build(&e, size, &atlas)
        .hits
        .iter()
        .any(|h| matches!(h.1, Limit(_) | ToggleShadows)));
    let mut e = Editor::new(project_dir(case));
    assert!(e.settings.saver);
    tap(&mut e, Open(Panel::Performance));
    tap(&mut e, TogglePower);
    assert_eq!(e.settings.active_limit(), 90);
    assert!(e.settings.cast_shadows());
    tap(&mut e, ToggleShadows);
    assert!(!e.settings.cast_shadows());
    tap(&mut e, Measure);
    assert!(e.fps.continuous());
    assert_eq!(e.panel, Panel::Closed);
    tap(&mut e, Open(Panel::Performance));
    tap(&mut e, Limit(60));
    assert!(!e.fps.continuous());
    assert!(e.fps.result().is_none());
    assert_eq!(original, e.scene.obj());
    assert!(e.undo.is_empty());
    assert!(!project_dir(case).join("studio-1.json").exists());
    let mut e = Editor::new(project_dir(case));
    assert_eq!(e.settings.limit, 60);
    assert!(!e.settings.cast_shadows());
    e.act(Limit(2));
    assert_eq!(e.settings.limit, 60);
    fs::write(project_dir(case).join("performance"), [25, 8, 1]).unwrap();
    assert_eq!(Editor::new(project_dir(case)).settings, Default::default());
}

#[test]
fn multi_chunk_save_detects_changes_near_the_end_of_a_sculpt() {
    let case = "long-save";
    let mut e = editor(case);
    let shape = Shape::Sphere;
    for _ in 0..5 {
        e.act(Add(shape));
        e.scene.active_mut().unwrap().sculpt = Some(std::sync::Arc::new(shape.geometry().clone()));
    }
    let path = project_dir(case).join("studio-1.json");
    assert!(e.flush(true));
    let original = fs::read(&path).unwrap();
    assert!(original.len() > 65536);
    let mut e = Editor::new(project_dir(case));
    assert!(e.flush(true));
    e.act(Delete);
    assert!(e.flush(false));
    assert_eq!(fs::read(path.with_extension("bak")).unwrap(), original);
    let mut modified = fs::read(&path).unwrap();
    *modified.last_mut().unwrap() = b' ';
    fs::write(&path, &modified).unwrap();
    e.act(Delete);
    assert!(!e.flush(false));
    assert_eq!(fs::read(&path).unwrap(), modified);
    assert_eq!(fs::read(path.with_extension("bak")).unwrap(), original);
}

#[test]
fn shadow_footprints_follow_sculpted_points_and_non_uniform_scale() {
    use glam::{vec3, Mat4};
    for shape in SHAPES {
        let mut mesh = shape.geometry().clone();
        mesh.points[0] += vec3(0.23, 0.17, -0.32);
        let sculpt = shape.geometry().deformed(mesh.points);
        let transform = Mat4::from_translation(vec3(-2., 0.62, 3.))
            * Mat4::from_rotation_x(0.67)
            * Mat4::from_scale(vec3(3., 0.4, 1.7));
        let (center, half) = sculpt.bounds.footprint(transform);
        for p in &sculpt.points {
            assert!((transform.transform_point3(*p) - center)
                .abs()
                .cmple(half)
                .all());
        }
    }
}

#[test]
fn ui_vertices_stay_packed_for_gles() {
    use crate::ui::UiVertex;
    assert_eq!(std::mem::size_of::<UiVertex>(), 16);
}

#[test]
fn graphics_preferences_survive_reopen_without_touching_projects_or_history() {
    use crate::{
        display::{Api, Display},
        editor::Panel,
        ui::{hit, Atlas, Ui},
    };
    let case = "graphics";
    let mut e = editor(case);
    let atlas = Atlas::read();
    let size = Vec2::new(720., 366.);
    let tap = |e: &mut Editor, a| {
        let ui = Ui::build(e, size, &atlas);
        let r = ui
            .hits
            .iter()
            .rev()
            .find(|(_, action)| *action == a)
            .unwrap()
            .0;
        let p = Vec2::new(r.0 + r.2 / 2., r.1 + r.3 / 2.);
        let b = hit(&ui.hits, p);
        assert!(b == Some(a));
        e.start(p, size, b);
        e.end(p, size, b);
    };
    e.act(Copy);
    e.act(Undo);
    assert!(e.flush(true));
    let path = project_dir(case).join("studio-1.json");
    let saved = fs::read(&path).unwrap();
    let time = Some(std::time::Instant::now());
    e.play = time;
    e.active_api = Api::Gl3;
    tap(&mut e, Open(Panel::Graphics));
    for api in [Api::Compatibility, Api::Gl3, Api::Auto, Api::Vulkan] {
        tap(&mut e, Driver(api));
        assert_eq!(e.display.api, api);
    }
    for i in 0..=2 {
        tap(&mut e, Quality(i));
        tap(&mut e, Lighting(i));
        assert_eq!(e.display.resolution(false), 512 << i);
        assert_eq!(e.display.lighting, i);
    }
    tap(&mut e, ToggleReflection);
    tap(&mut e, ToggleShadows);
    assert!(!e.settings.cast_shadows());
    assert_eq!(e.play, time);
    let chosen = Display {
        api: Api::Vulkan,
        quality: 2,
        lighting: 2,
        reflections: false,
    };
    assert_eq!(e.display, chosen);
    assert!(e.undo.is_empty());
    assert_eq!(e.redo.len(), 1);
    let mut reopened = Editor::new(project_dir(case));
    assert_eq!(reopened.display, chosen);
    assert!(!reopened.settings.cast_shadows());
    reopened.panel = Panel::Graphics;
    reopened.active_api = Api::Compatibility;
    let ui = Ui::build(&reopened, size, &atlas);
    assert!(!ui
        .hits
        .iter()
        .any(|h| matches!(h.1, Quality(_) | Lighting(_) | ToggleReflection)));
    for a in [Quality(1), Lighting(1), ToggleReflection] {
        reopened.act(a)
    }
    assert_eq!(reopened.display, chosen);
    tap(&mut reopened, Driver(Api::Gl3));
    reopened.active_api = Api::Gl3;
    reopened.act(TogglePower);
    let ui = Ui::build(&reopened, size, &atlas);
    assert!(!ui
        .hits
        .iter()
        .any(|h| matches!(h.1, Quality(_) | ToggleReflection | ToggleShadows)));
    assert_eq!(reopened.display.resolution(reopened.settings.saver), 1);
    reopened.act(TogglePower);
    assert_eq!(reopened.display.resolution(reopened.settings.saver), 2048);
    assert_eq!(saved, fs::read(path).unwrap());
}

#[test]
fn invalid_graphics_data_and_unavailable_drivers_have_safe_defaults() {
    use crate::display::{Api::*, Display};
    for bytes in [
        &[][..],
        &[3, 3, 0, 1],
        &[2, 1, 0, 4],
        &[8, 2, 1, 0],
        &[2, 0, 3, 0],
        &[1, 1, 1, 1, 1],
    ] {
        assert_eq!(Display::decode(bytes), Display::default());
    }
    assert_eq!(Auto.candidates(), &[Gl3, Compatibility]);
    assert_eq!(Vulkan.candidates(), &[Vulkan, Gl3, Compatibility]);
    assert_eq!(Compatibility.candidates(), &[Compatibility]);
    let mut e = editor("prefs-fail");
    fs::create_dir(project_dir("prefs-fail").join("graphics")).unwrap();
    e.act(Driver(Vulkan));
    assert_eq!(e.display.api, Auto);
    assert!(e.message.is_some());
}

mod modeling;

mod selection;

mod home;
mod sculpt;

#[test]
fn material_gesture_is_one_revision_and_keeps_old_files_compatible() {
    use crate::{
        editor::Panel,
        ui::{hit, Atlas, Ui},
    };
    let mut e = editor("material-drag");
    let size = Vec2::new(800., 366.);
    let atlas = Atlas::read();
    let before = e.scene.active().unwrap().material();
    e.act(Open(Panel::Palette));
    let p = Vec2::new(576., 166.);
    let button = hit(&Ui::build(&e, size, &atlas).hits, p);
    assert!(button == Some(Surface(0)));
    e.start(p, size, button);
    for x in 589..695 {
        e.motion(Vec2::new(x as f32, 166.), size);
    }
    e.end(Vec2::new(700., 166.), size, None);
    assert_eq!(e.scene.active().unwrap().material(), [100, before[1]]);
    assert_eq!(e.undo.len(), 1);
    e.act(Undo);
    assert_eq!(e.scene.active().unwrap().material(), before);
    e.act(Redo);
    assert!(e.flush(true));
    let loaded = Editor::new(project_dir("material-drag"));
    assert_eq!(loaded.scene.active().unwrap().material(), [100, before[1]]);
}

#[test]
fn device_appearance_and_45fps_reload_without_resetting_history() {
    let mut e = editor("phone-theme");
    e.act(Copy);
    let s = e.scene.obj();
    let d = project_dir("phone-theme");
    fs::write(d.join("chrome"), [2, 110, 0, 0, 1]).unwrap();
    fs::write(d.join("performance"), [45, 0, 1]).unwrap();
    e.reload_preferences();
    assert_eq!(e.settings.active_limit(), 45);
    assert_eq!(e.chrome.accent, 0xb58aff);
    assert!(e.chrome.adaptive && !e.chrome.fps && !e.chrome.tips);
    assert_eq!(e.scene.obj(), s);
    assert_eq!(e.undo.len(), 1);
    fs::write(d.join("chrome"), [112, 120, 0, 0, 1]).unwrap();
    e.reload_preferences();
    assert_eq!(e.chrome.scale, 1.);
    assert!(e.chrome.fps);
}

#[test]
fn compact_controls_are_reachable_in_their_actual_positions() {
    use crate::{
        editor::Panel,
        ui::{hit, Atlas, Ui},
    };
    let mut e = editor("new-hud");
    let atlas = Atlas::read();
    for size in [
        Vec2::new(720., 366.),
        Vec2::new(805., 366.),
        Vec2::new(992., 392.),
        Vec2::new(720., 540.),
    ] {
        for tool in [Tool::Orbit, Tool::Move, Tool::Scale, Tool::Rotate] {
            e.act(Use(tool));
            let ui = Ui::build(&e, size, &atlas);
            for expected in [
                Preferences,
                Home,
                Open(Panel::Add),
                Open(Panel::Layers),
                Open(Panel::Palette),
                Use(Tool::Sculpt),
                ToggleEdit,
                ToggleGroup,
                Save,
                Undo,
                Redo,
                Copy,
                Delete,
                Focus,
                Fullscreen,
                ToggleGrid,
                Measure,
                Open(Panel::Graphics),
            ] {
                let (r, _) = ui.hits.iter().find(|h| h.1 == expected).unwrap();
                assert!(
                    hit(&ui.hits, Vec2::new(r.0 + r.2 * 0.5, r.1 + r.3 * 0.5)) == Some(expected)
                );
            }
        }
        e.act(Open(Panel::Palette));
        let ui = Ui::build(&e, size, &atlas);
        for id in 0..COLORS.len() {
            let (r, _) = ui.hits.iter().find(|h| h.1 == Palette(id)).unwrap();
            assert!(
                hit(&ui.hits, Vec2::new(r.0 + r.2 * 0.5, r.1 + r.3 * 0.5)) == Some(Palette(id))
            );
        }
        e.act(Open(Panel::Closed));
    }
}
#[test]
fn custom_bars_can_be_restored_without_editing_projects() {
    use crate::{
        editor::Panel,
        ui::{hit, Atlas, Ui},
    };
    let mut e = editor("custom-bars");
    let root = project_dir("custom-bars");
    let atlas = Atlas::read();
    let before = e.scene.obj();
    for bits in 0..16u8 {
        fs::write(
            root.join("bars"),
            [bits & 1, (bits >> 1) & 1, (bits >> 2) & 1, bits >> 3],
        )
        .unwrap();
        e.reload_preferences();
        for size in [
            Vec2::new(720., 366.),
            Vec2::new(805., 366.),
            Vec2::new(720., 540.),
        ] {
            let ui = Ui::build(&e, size, &atlas);
            let has = |a| ui.hits.iter().any(|h| h.1 == a);
            assert_eq!(has(Use(Tool::Rotate)), bits & 1 != 0);
            assert_eq!(has(Select(0)), bits & 2 != 0);
            assert_eq!(has(ToggleGrid), bits & 4 != 0);
            assert_eq!(has(ResetView), bits & 8 != 0);
            for a in [
                ToggleTools,
                Preferences,
                Fullscreen,
                Open(Panel::Layers),
                Home,
                Save,
            ] {
                let r = ui.hits.iter().find(|h| h.1 == a).unwrap().0;
                assert!(hit(&ui.hits, Vec2::new(r.0 + r.2 * 0.5, r.1 + r.3 * 0.5)) == Some(a));
            }
        }
        e.act(ToggleTools);
        assert_eq!(e.chrome.tools, bits & 1 == 0);
    }
    fs::write(root.join("bars"), [0, 0, 0, 2]).unwrap();
    e.reload_preferences();
    assert!(e.chrome.tools && e.chrome.scene_list && e.chrome.coordinates && e.chrome.compass);
    assert!(e.undo.is_empty());
    assert_eq!(before, e.scene.obj());
}
