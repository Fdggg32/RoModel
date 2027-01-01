use super::*;
use crate::{
    editor::Panel,
    preview::Thumbnail,
    templates::Template,
    ui::{hit, Atlas, Ui},
};
use glam::vec2;
fn launch(case: &str) -> Editor {
    let dir = project_dir(case);
    fs::create_dir(&dir).unwrap();
    Editor::launch(dir)
}
fn tap(e: &mut Editor, atlas: &Atlas, size: Vec2, a: crate::editor::Action) {
    let u = Ui::build(e, size, atlas);
    assert!(u.vertices.len() * 16 < 1536 * 1024);
    let r = u
        .hits
        .iter()
        .rev()
        .find(|(_, action)| *action == a)
        .expect("missing control")
        .0;
    let p = vec2(r.0 + r.2 / 2., r.1 + r.3 / 2.);
    assert!(hit(&u.hits, p) == Some(a));
    e.start(p, size, Some(a));
    e.end(p, size, Some(a));
}
#[test]
fn launch_and_touches_outside_buttons_never_modify_a_project() {
    let mut e = launch("startup");
    assert!(e.on_home() && !e.handles_back());
    let atlas = Atlas::read();
    for size in [
        vec2(720., 366.),
        vec2(804., 366.),
        vec2(960., 366.),
        vec2(720., 540.),
    ] {
        let ui = Ui::build(&e, size, &atlas);
        assert!(ui.hits.iter().all(|(r, _)| r.0 >= 0.
            && r.1 >= 0.
            && r.0 + r.2 <= size.x + 0.001
            && r.1 + r.3 <= size.y + 0.001));
        for (r, a) in &ui.hits[1..] {
            assert!(hit(&ui.hits, vec2(r.0 + r.2 / 2., r.1 + r.3 / 2.)) == Some(*a));
        }
        let p = size * 0.25;
        e.start(p, size, None);
        e.two_fingers(p, p * 2., size);
        e.two_fingers(p * 2., p * 4., size);
        e.end(p, size, None);
        assert!(!e.moving());
        tap(&mut e, &atlas, size, Open(Panel::Help));
        assert!(e.handles_back());
        assert!(hit(&Ui::build(&e, size, &atlas).hits, p) == Some(Open(Panel::Closed)));
        e.back();
        tap(&mut e, &atlas, size, Browse);
        assert!(e.handles_back());
        e.back();
        assert!(!e.handles_back());
    }
    e.act(Delete);
    assert_eq!(e.scene.camera.dist, Camera::default().dist);
    assert_eq!(fs::read_dir(project_dir("startup")).unwrap().count(), 0);
}
#[test]
fn templates_create_independent_editable_scenes_and_keep_legacy_slots() {
    let mut e = editor("homeslots");
    let dir = project_dir("homeslots");
    for i in 0..3 {
        e.act(Project(i));
        e.act(Add(Shape::Ring));
        assert!(e.flush(true));
    }
    let before: Vec<_> = (1..=3)
        .map(|n| fs::read(dir.join(format!("studio-{n}.json"))).unwrap())
        .collect();
    let mut e = Editor::launch(dir.clone());
    let atlas = Atlas::read();
    let size = vec2(720., 366.);
    tap(&mut e, &atlas, size, Project(2));
    assert_eq!(e.slot, 2);
    tap(&mut e, &atlas, size, Home);
    for (i, t) in Template::CARDS.into_iter().enumerate() {
        tap(&mut e, &atlas, size, Create(t));
        assert_eq!(e.slot, i + 3);
        assert!(!e.on_home());
        let original = t.scene();
        assert!(!Thumbnail::from_scene(&original).facets.is_empty());
        assert_eq!(e.scene.obj(), original.obj());
        tap(&mut e, &atlas, size, Delete);
        assert_eq!(e.scene.nodes.len() + 1, original.nodes.len());
        tap(&mut e, &atlas, size, Home);
        tap(&mut e, &atlas, size, Project(i + 3));
        tap(&mut e, &atlas, size, Undo);
        assert_eq!(e.scene.obj(), original.obj());
        tap(&mut e, &atlas, size, Home);
    }
    let e = Editor::new(dir.clone());
    assert_eq!(e.slot, 5);
    assert_eq!(e.scene.obj(), Template::Rocket.scene().obj());
    for (i, old) in before.iter().enumerate() {
        assert_eq!(
            *old,
            fs::read(dir.join(format!("studio-{}.json", i + 1))).unwrap()
        );
    }
}
#[test]
fn deferred_previews_ignore_stale_pages_and_survive_backgrounding() {
    let mut e = launch("cards");
    e.background_saves(|| {}).unwrap();
    e.background_previews(|| {}).unwrap();
    for t in [
        Template::Example,
        Template::Robot,
        Template::Island,
        Template::Empty,
    ] {
        e.act(Create(t));
        e.act(Home);
    }
    e.act(Browse);
    e.act(ProjectPage(1));
    assert!(e.poll_previews(true));
    assert!(e.poll_previews(true));
    let d = e.home.as_ref().unwrap();
    assert_eq!(d.slots(), &[0]);
    assert_eq!(d.cards.as_ref().unwrap()[0].as_ref().unwrap().objects, 3);
    e.act(ProjectPage(-1));
    e.act(Home);
    e.act(Project(0));
    e.poll_previews(true);
    assert!(!e.on_home());
    assert_eq!(e.slot, 0);
    e.act(Copy);
    e.act(Home);
    assert_eq!(Editor::new(project_dir("cards")).scene.nodes.len(), 4);
}
#[test]
fn backup_only_and_unrecognized_files_are_not_overwritten_or_repaired_by_browsing() {
    let mut e = launch("orphan");
    let dir = project_dir("orphan");
    e.act(Create(Template::Example));
    drop(e);
    fs::remove_file(dir.join("studio-1.json")).unwrap();
    fs::write(dir.join("studio-2.json"), b"damaged").unwrap();
    let mut e = Editor::launch(dir.clone());
    e.act(Browse);
    assert!(!dir.join("studio-1.json").exists());
    e.act(Project(1));
    assert!(e.on_home() && e.message.is_some());
    e.act(Create(Template::Empty));
    assert_eq!(e.slot, 2);
    assert!(e.scene.nodes.is_empty());
    assert_eq!(fs::read(dir.join("studio-2.json")).unwrap(), b"damaged");
    e.act(Browse);
    e.act(Project(0));
    assert_eq!(e.scene.obj(), Scene::demo().obj());
    assert!(dir.join("studio-1.json").is_file());
}
#[test]
fn failed_save_blocks_exit_and_preserves_scene_and_history() {
    let mut e = launch("failhome");
    e.act(Create(Template::Example));
    let dir = project_dir("failhome");
    fs::write(dir.join("studio-1.json"), b"external change").unwrap();
    e.act(Delete);
    e.act(Home);
    assert!(!e.on_home());
    assert_eq!(e.scene.nodes.len(), 2);
    assert_eq!(e.undo.len(), 1);
    assert_eq!(e.message.unwrap().0, "تعذّر الحفظ");
    assert_eq!(
        fs::read(dir.join("studio-1.json")).unwrap(),
        b"external change"
    );
}
#[test]
fn fullscreen_drag_only_orbits_and_back_unwinds_one_layer() {
    let mut e = launch("back");
    e.act(Create(Template::Example));
    let size = vec2(850., 366.);
    let atlas = Atlas::read();
    let original = e.scene.obj();
    let yaw = e.scene.camera.yaw;
    tap(&mut e, &atlas, size, Use(Tool::Move));
    tap(&mut e, &atlas, size, Fullscreen);
    assert!(e.outline(0).is_none());
    let p = size * 0.5;
    e.start(p, size, None);
    e.motion(p + vec2(37., 0.), size);
    e.end(p + vec2(37., 0.), size, None);
    assert_eq!(e.scene.obj(), original);
    assert_ne!(yaw, e.scene.camera.yaw);
    e.back();
    assert!(!e.fullscreen);
    tap(&mut e, &atlas, size, Use(Tool::Sculpt));
    tap(&mut e, &atlas, size, Open(Panel::Topology));
    e.back();
    assert!(e.tool == Tool::Sculpt);
    e.back();
    assert!(e.tool == Tool::Orbit);
    e.back();
    assert!(e.on_home());
    tap(&mut e, &atlas, size, Browse);
    e.back();
    assert!(!e.handles_back());
}
