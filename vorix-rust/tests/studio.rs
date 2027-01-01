//! Headless GPU regressions. Run explicitly on Linux with EGL and a Vulkan ICD.
#![cfg(not(target_os = "android"))]
use glam::Vec2;
use std::{fs, path::PathBuf};
use vorix::{
    display::Api,
    editor::{Action, Editor, Panel, Tool},
    studio::Studio,
};

fn scene(case: &str) -> (PathBuf, Editor) {
    let dir = std::env::temp_dir().join(format!("vorix-studio-{}-{case}", std::process::id()));
    fs::create_dir(&dir).unwrap();
    let e = Editor::new(dir.clone());
    (dir, e)
}
fn render(s: &mut Studio, e: &Editor) -> Vec<u8> {
    s.frame(e, None).unwrap();
    s.screenshot().unwrap()
}
fn changed(a: &[u8], b: &[u8]) -> usize {
    assert_eq!(a.len(), b.len());
    a.chunks_exact(4)
        .zip(b.chunks_exact(4))
        .filter(|(a, b)| (0..3).any(|i| a[i].abs_diff(b[i]) > 6))
        .count()
}

#[test]
#[ignore = "requires GLES 3 and a Vulkan device"]
fn drivers_agree_on_lights_geometry_and_content_insets() {
    let (root, mut e) = scene("compare");
    let mut gl = Studio::offscreen(Api::Gl3, 800, 400, 1024).unwrap();
    let mut vk = Studio::offscreen(Api::Vulkan, 800, 400, 1024).unwrap();
    for i in 0..4 {
        e.display.lighting = i % 3;
        e.scene.camera.yaw += 0.09;
        if i == 3 {
            e.panel = Panel::Graphics;
        }
        let area = Some([41, 2, 784, 390]);
        gl.frame(&e, area).unwrap();
        vk.frame(&e, area).unwrap();
        let (a, b) = (gl.screenshot().unwrap(), vk.screenshot().unwrap());
        assert_eq!(a.len(), 800 * 400 * 4);
        assert_eq!(gl.origin, Vec2::new(41., 2.));
        assert_eq!(gl.size, vk.size);
        assert!(changed(&a, &b) < 800 * 400 / 100);
    }
    fs::remove_dir_all(root).unwrap();
}

fn check_scene(api: Api, case: &str) {
    let (root, mut e) = scene(case);
    e.active_api = api;
    let mut s = Studio::offscreen(api, 800, 400, 1024).unwrap();
    let lit = render(&mut s, &e);
    assert_eq!(s.shadow_passes, 1);
    e.display.reflections = false;
    let dull = render(&mut s, &e);
    assert!(changed(&lit, &dull) > 120);
    e.settings.shadows = false;
    let clear = render(&mut s, &e);
    assert!(changed(&clear, &dull) > 500);
    e.settings.saver = true;
    e.display.reflections = true;
    e.settings.shadows = true;
    let saver = render(&mut s, &e);
    // Exclude the FPS and battery badge. The scene must match both effects disabled.
    for y in 0..400 {
        let slice = (y * 800 + 150) * 4..((y + 1) * 800) * 4;
        assert!(saver[slice.clone()] == clear[slice]);
    }
    e.settings.saver = false;
    assert!(lit == render(&mut s, &e));
    let n = s.shadow_passes;
    e.scene.camera.yaw += 0.04;
    e.scene.nodes[0].color = 4;
    e.panel = Panel::Graphics;
    let _ = render(&mut s, &e);
    assert_eq!(s.shadow_passes, n);
    e.panel = Panel::Closed;
    e.display.lighting = 1;
    let sunset = render(&mut s, &e);
    assert_eq!(s.shadow_passes, n + 1);
    e.display.lighting = 2;
    let cold = render(&mut s, &e);
    assert!(changed(&sunset, &cold) > 30000);
    e.scene.nodes[1].pose.pos.x += 0.5;
    e.act(Action::Use(Tool::Sculpt));
    let before = render(&mut s, &e);
    assert_eq!(s.shadow_passes, n + 3);
    let size = s.size;
    let p = size / 2.;
    e.start(p, size, None);
    for dx in [6., 12., 18.] {
        e.motion(p + Vec2::X * dx, size);
        s.frame(&e, None).unwrap();
    }
    e.end(p + Vec2::X * 18., size, None);
    let after = render(&mut s, &e);
    assert!(after != before);
    assert!(s.shadow_passes >= n + 6);
    e.act(Action::Undo);
    // Redo becomes enabled in the top toolbar after Undo.
    let undone = render(&mut s, &e);
    let redo = s
        .hits
        .iter()
        .find(|(_, a)| *a == Action::Redo)
        .expect("redo hit target")
        .0;
    let at = Vec2::new(redo.0, redo.1) * s.scale + s.origin;
    let end = at + Vec2::new(redo.2, redo.3) * s.scale;
    assert_ne!(before, undone, "redo must visibly switch to enabled");
    for (i, (a, b)) in before
        .chunks_exact(4)
        .zip(undone.chunks_exact(4))
        .enumerate()
    {
        if a == b {
            continue;
        }
        let pixel = Vec2::new((i % 800) as f32 + 0.5, (i / 800) as f32 + 0.5);
        assert!(
            pixel.cmpge(at).all() && pixel.cmplt(end).all(),
            "changed outside redo at {pixel:?}"
        );
    }
    e.act(Action::Redo);
    assert!(after == render(&mut s, &e));
    e.scene.nodes.clear();
    e.scene.selected = None;
    let empty = render(&mut s, &e);
    assert!(changed(&empty, &after) > 8000);
    e.settings.shadows = false;
    assert!(empty == render(&mut s, &e));
    drop(s);
    for res in [1, 512, 2048] {
        e.settings.saver = res == 1;
        e.settings.shadows = true;
        e.display.quality = if res == 2048 { 2 } else { 0 };
        e.act(Action::Add(vorix::mesh::Shape::Ring));
        let mut fresh = Studio::offscreen(api, 720, 366, res).unwrap();
        let frame = render(&mut fresh, &e);
        assert_eq!(frame.len(), 720 * 366 * 4);
        assert!(frame == render(&mut fresh, &e));
    }
    fs::remove_dir_all(root).unwrap();
}
#[test]
#[ignore = "requires GLES 3"]
fn gles3_shadow_cache_sculpt_undo_and_saver() {
    check_scene(Api::Gl3, "gl")
}
#[test]
#[ignore = "requires a Vulkan device"]
fn vulkan_shadow_cache_sculpt_undo_and_saver() {
    check_scene(Api::Vulkan, "vk")
}

#[test]
#[ignore = "requires GLES 3 and a Vulkan device"]
fn topology_replacements_render_identically_after_undo_and_context_recreation() {
    use vorix::{editor::Action::*, model::Operation::*};
    for api in [Api::Gl3, Api::Vulkan] {
        let (root, mut e) = scene(&format!("topology-{api:?}"));
        e.active_api = api;
        let mut s = Studio::offscreen(api, 800, 400, 1024).unwrap();
        e.act(ToggleEdit);
        let empty = render(&mut s, &e);
        let size = s.size;
        let p = size / 2.;
        e.start(p, size, None);
        e.end(p, size, None);
        let highlighted = render(&mut s, &e);
        assert!(changed(&empty, &highlighted) > 400);
        e.act(Model(Extrude));
        let extruded = render(&mut s, &e);
        assert!(changed(&extruded, &highlighted) > 400);
        e.act(Model(Subdivide));
        let smooth = render(&mut s, &e);
        assert!(changed(&smooth, &extruded) > 400);
        e.act(Undo);
        let raw = render(&mut s, &e);
        assert!(changed(&raw, &smooth) > 400);
        e.act(Redo);
        assert!(smooth == render(&mut s, &e));
        drop(s);
        let mut fresh = Studio::offscreen(api, 800, 400, 1024).unwrap();
        assert!(smooth == render(&mut fresh, &e));
        fs::remove_dir_all(root).unwrap();
    }
}

#[test]
#[ignore = "requires GLES 3 and a Vulkan device"]
fn packed_geometry_grows_shrinks_and_shares_copies_without_changing_pixels() {
    use vorix::model::Operation;
    for api in [Api::Gl3, Api::Vulkan] {
        let (root, mut e) = scene(&format!("packed-{api:?}"));
        e.active_api = api;
        e.scene.nodes.truncate(1);
        e.act(Action::ToggleEdit);
        for _ in 0..4 {
            e.act(Action::Model(Operation::Split));
        }
        e.act(Action::ToggleEdit);
        let mut s = Studio::offscreen(api, 800, 400, 512).unwrap();
        let initial = render(&mut s, &e);
        let single = e.scene.clone();
        let n = e.scene.nodes[0].clone();
        assert_eq!(n.mesh().points.len(), 6144);
        for i in 1..13 {
            let mut clone = n.clone();
            clone.pose.pos.x = (i as f32 - 6.5) * 0.46;
            e.scene.nodes.push(clone);
        }
        let shared = render(&mut s, &e);
        for node in &mut e.scene.nodes {
            node.sculpt = Some(std::sync::Arc::new(node.mesh().clone()));
        }
        let unique = render(&mut s, &e);
        assert!(shared == unique);
        e.scene = single;
        assert!(render(&mut s, &e) == initial);
        assert!(render(&mut s, &e) == initial);
        fs::remove_dir_all(root).unwrap();
    }
}

#[test]
#[ignore = "requires GLES 3 and a Vulkan device"]
fn sculpt_brushes_and_live_cursor_match_on_both_renderers() {
    use vorix::sculpt::Brush;
    let (root, mut e) = scene("brushes");
    let mut gl = Studio::offscreen(Api::Gl3, 800, 400, 512).unwrap();
    let mut vk = Studio::offscreen(Api::Vulkan, 800, 400, 512).unwrap();
    e.act(Action::Select(2));
    e.act(Action::Focus);
    e.act(Action::Use(Tool::Sculpt));
    let _ = render(&mut gl, &e);
    let size = gl.size;
    for brush in Brush::ALL.into_iter().chain([Brush::Mask]) {
        e.act(Action::ChooseBrush(brush));
        let start = size * 0.5 - Vec2::X * 14.;
        let end = start + Vec2::new(22., 4.);
        let old = e.undo.len();
        e.start(start, size, None);
        e.motion(end, size);
        let a = render(&mut gl, &e);
        let b = render(&mut vk, &e);
        assert!(changed(&a, &b) < 800 * 400 / 100, "{brush:?}");
        e.end(end, size, None);
        let after = render(&mut gl, &e);
        assert!(changed(&after, &a) > 30, "cursor should vanish on release");
        assert_eq!(e.undo.len(), old + 1, "{brush:?}");
        e.act(Action::Undo);
        let _ = render(&mut gl, &e);
        e.act(Action::Redo);
        assert!(after == render(&mut gl, &e), "{brush:?}");
        e.act(Action::Undo);
    }
    fs::remove_dir_all(root).unwrap();
}

mod support;

#[test]
#[ignore = "requires a headless GPU context"]
fn mask_tint_is_per_instance_and_removed_outside_sculpt() {
    for api in [Api::Gl3, Api::Vulkan] {
        let mut gl = Studio::offscreen(api, 800, 400, 512).unwrap();
        support::mask_overlay(|e| render(&mut gl, e));
    }
}

#[test]
#[ignore = "requires a headless GPU context"]
fn adaptive_strokes_and_voxel_remesh_survive_undo_redo() {
    for api in [Api::Gl3, Api::Vulkan] {
        let mut gl = Studio::offscreen(api, 800, 400, 512).unwrap();
        support::adaptive_and_voxel(|e| render(&mut gl, e));
    }
}

#[test]
#[ignore = "requires GLES 3 and a Vulkan device"]
fn launcher_gallery_editor_and_resume_draw_on_both_drivers() {
    use vorix::templates::Template;
    let (root, _) = scene("new-home");
    let mut e = Editor::launch(root.clone());
    let mut gl = Studio::offscreen(Api::Gl3, 960, 480, 1024).unwrap();
    let mut vk = Studio::offscreen(Api::Vulkan, 960, 480, 1024).unwrap();
    let mut draw = |e: &Editor| {
        let area = Some([15, 0, 950, 450]);
        gl.frame(e, area).unwrap();
        vk.frame(e, area).unwrap();
        let (a, b) = (gl.screenshot().unwrap(), vk.screenshot().unwrap());
        assert!(changed(&a, &b) < 960 * 480 / 100);
        assert_eq!(gl.hits.len(), vk.hits.len());
        a
    };
    let start = draw(&e);
    e.act(Action::Create(Template::Island));
    let edit = draw(&e);
    assert!(changed(&start, &edit) > 80_000);
    e.act(Action::Home);
    let resume = draw(&e);
    assert!(changed(&start, &resume) > 200);
    e.act(Action::Browse);
    let list = draw(&e);
    assert!(changed(&resume, &list) > 80_000);
    e.act(Action::Project(0));
    assert!(draw(&e) == edit);
    fs::remove_dir_all(root).unwrap();
}
