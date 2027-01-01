//! Run on a host with headless EGL/GLES. No Android device or display required.
#![cfg(not(target_os = "android"))]
use glam::Vec2;
use std::fs;
use vorix::{
    editor::{Action, Editor, Tool},
    graphics::Renderer,
};

fn pixels(gl: &mut Renderer, e: &Editor) -> Vec<u8> {
    assert!(gl.frame(e, None));
    gl.screenshot(800, 400)
}

#[test]
#[ignore = "requires a host EGL context"]
fn cached_and_fresh_contexts_agree_after_repeated_sculpt_and_undo() {
    let root = std::env::temp_dir().join(format!("vorix-gl-test-{}", std::process::id()));
    fs::create_dir(&root).unwrap();
    let mut e = Editor::new(root.clone());
    e.act(Action::Use(Tool::Sculpt));
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    pixels(&mut gl, &e);
    let size = gl.size;
    let center = size / 2.;
    e.start(center, size, None);
    e.motion(center + Vec2::X * 6., size);
    let first = pixels(&mut gl, &e);
    // Exercise the same editable slot repeatedly, including the weak-only path.
    for dx in [10., 14., 18., 22.] {
        e.motion(center + Vec2::X * dx, size);
        pixels(&mut gl, &e);
    }
    e.end(center + Vec2::X * 22., size, None);
    let last = pixels(&mut gl, &e);
    assert!(first != last);
    e.act(Action::Undo);
    assert!(last != pixels(&mut gl, &e));
    e.act(Action::Redo);
    assert!(last == pixels(&mut gl, &e));
    drop(gl);
    let mut fresh = Renderer::offscreen(800, 400).unwrap();
    assert!(last == pixels(&mut fresh, &e));
    fs::remove_dir_all(root).unwrap();
}

#[test]
#[ignore = "requires a host EGL context"]
fn switching_power_modes_keeps_the_same_view_and_restores_shadows() {
    let root = std::env::temp_dir().join(format!("vorix-gl-battery-{}", std::process::id()));
    fs::create_dir(&root).unwrap();
    let mut e = Editor::new(root.clone());
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    let normal = pixels(&mut gl, &e);
    e.act(Action::ToggleShadows);
    let simple = pixels(&mut gl, &e);
    assert_ne!(normal, simple);
    e.act(Action::ToggleShadows);
    e.act(Action::TogglePower);
    let eco = pixels(&mut gl, &e);
    // Exclude the badge; the scene should be identical to explicitly disabling shadows.
    for (a, b) in simple.chunks_exact(3200).zip(eco.chunks_exact(3200)) {
        assert_eq!(&a[160 * 4..], &b[160 * 4..]);
    }
    e.act(Action::TogglePower);
    assert!(normal == pixels(&mut gl, &e));
    e.act(Action::ToggleGrid);
    assert!(normal != pixels(&mut gl, &e));
    fs::remove_dir_all(root).unwrap();
}

#[test]
#[ignore = "requires a host EGL context"]
fn closing_an_independent_context_keeps_the_first_surface_alive() {
    let root = std::env::temp_dir().join(format!("vorix-gl-share-{}", std::process::id()));
    fs::create_dir(&root).unwrap();
    let e = Editor::new(root.clone());
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    let first = pixels(&mut gl, &e);
    std::thread::spawn(|| {
        drop(Renderer::offscreen(320, 180).unwrap());
    })
    .join()
    .unwrap();
    assert!(first == pixels(&mut gl, &e));
    fs::remove_dir_all(root).unwrap();
}

#[test]
#[ignore = "requires a host EGL context"]
fn compatibility_refreshes_indices_for_cuts_and_undo() {
    use vorix::{editor::Action::*, model::Operation::*};
    let root = std::env::temp_dir().join(format!("vorix-gl-topology-{}", std::process::id()));
    fs::create_dir(&root).unwrap();
    let mut e = Editor::new(root.clone());
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    e.act(ToggleEdit);
    let initial = pixels(&mut gl, &e);
    let size = gl.size;
    let p = size / 2.;
    e.start(p, size, None);
    e.end(p, size, None);
    e.act(Model(Extrude));
    let after = pixels(&mut gl, &e);
    assert!(after != initial);
    e.act(Model(Split));
    let dense = pixels(&mut gl, &e);
    assert!(after != dense);
    e.act(Undo);
    assert!(dense != pixels(&mut gl, &e));
    e.act(Redo);
    assert!(dense == pixels(&mut gl, &e));
    drop(gl);
    let mut fresh = Renderer::offscreen(800, 400).unwrap();
    assert!(dense == pixels(&mut fresh, &e));
    fs::remove_dir_all(root).unwrap();
}

mod support;

#[test]
#[ignore = "requires a headless GPU context"]
fn mask_tint_is_per_instance_and_removed_outside_sculpt() {
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    support::mask_overlay(|e| pixels(&mut gl, e));
}

#[test]
#[ignore = "requires a headless GPU context"]
fn adaptive_strokes_and_voxel_remesh_survive_undo_redo() {
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    support::adaptive_and_voxel(|e| pixels(&mut gl, e));
}

#[test]
#[ignore = "requires a host EGL context"]
fn home_replaces_scene_and_leaves_legacy_geometry_intact() {
    let root = std::env::temp_dir().join(format!("vorix-legacy-launch-{}", std::process::id()));
    fs::create_dir(&root).unwrap();
    let mut e = Editor::launch(root.clone());
    let mut gl = Renderer::offscreen(800, 400).unwrap();
    let home = pixels(&mut gl, &e);
    e.act(Action::Create(vorix::templates::Template::Robot));
    let first = pixels(&mut gl, &e);
    assert!(first != home);
    e.act(Action::Home);
    let with_project = pixels(&mut gl, &e);
    assert!(with_project != home);
    e.act(Action::Browse);
    assert!(pixels(&mut gl, &e) != with_project);
    e.act(Action::Project(0));
    assert!(first == pixels(&mut gl, &e));
    fs::remove_dir_all(root).unwrap();
}
