use std::fs;
use vorix::editor::{Action, Editor, Tool};

pub fn mask_overlay(mut frame: impl FnMut(&Editor) -> Vec<u8>) {
    use vorix::{mesh::Shape, scene::Node, sculpt::Brush};
    let root = std::env::temp_dir().join(format!("vorix-masks-{}", std::process::id()));
    fs::create_dir(&root).unwrap();
    let mut e = Editor::new(root.clone());
    e.scene.nodes = vec![Node::new(Shape::Sphere, glam::Vec3::ZERO, 1., 8)];
    e.scene.camera.yaw = 0.;
    e.scene.camera.pitch = 0.;
    e.act(Action::Focus);
    let mut other = e.scene.nodes[0].clone();
    other.pose.pos.x = 1.42;
    e.scene.nodes.push(other);
    e.scene.camera.target.x = 0.71;
    e.scene.camera.dist = 3.8;
    e.act(Action::Use(Tool::Sculpt));
    e.act(Action::ChooseBrush(Brush::Mask));

    let before = frame(&e);
    e.act(Action::InvertMask);
    let masked = frame(&e);
    // Exclude toolbars because undo and redo icons change state. GL2
    // reads pixels bottom-up, while the modern backends return top-down.
    let scene_matches =
        |a: &[u8], b: &[u8]| a[800 * 4 * 72..800 * 4 * 328] == b[800 * 4 * 72..800 * 4 * 328];
    let diff = |a: &[u8], b: &[u8], x: usize| {
        (154..246)
            .flat_map(|y| (x..x + 100).map(move |i| 4 * (y * 800 + i)))
            .filter(|&i| a[i..i + 3] != b[i..i + 3])
            .count()
    };
    assert!(diff(&masked, &before, 250) > 4000);
    assert_eq!(diff(&masked, &before, 450), 0);
    e.act(Action::Undo);
    assert!(scene_matches(&before, &frame(&e)));
    e.act(Action::Redo);
    assert!(scene_matches(&masked, &frame(&e)));
    e.act(Action::Select(1));
    e.act(Action::InvertMask);
    assert!(diff(&masked, &frame(&e), 450) > 4000);
    e.act(Action::Use(Tool::Orbit));
    let hidden = frame(&e);
    assert_eq!(diff(&hidden, &before, 450), 0);
    e.act(Action::Use(Tool::Sculpt));
    e.act(Action::ClearMask);
    e.act(Action::Select(0));
    e.act(Action::ClearMask);
    assert!(scene_matches(&before, &frame(&e)));

    fs::remove_dir_all(root).unwrap();
}
