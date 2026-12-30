//! Host-only comparison. Reuse this file in both revisions, with identical GL settings.
use glam::vec2;
use std::{fs, hint::black_box, time::Instant};
use vorix::{
    editor::{Action, Editor, Tool},
    graphics::Renderer,
    mesh::Shape,
    scene::{Camera, Node, Scene, MAX},
};

#[link(name = "GLESv2")]
extern "C" {
    fn glFinish();
}

fn scene(spread: bool) -> Scene {
    let camera = Camera {
        yaw: 0.,
        pitch: 0.16,
        ..Camera::default()
    };
    let (right, up, _) = camera.basis();
    let mut nodes = Vec::new();
    for i in 0..MAX {
        let mut p = camera.target + right * ((i % 8) as f32 - 4.) + up * ((i / 8) as f32 - 2.);
        if spread && i % 10 != 0 {
            p.x += 24.;
        }
        nodes.push(Node::new(Shape::Sphere, p, 0.72, i % 12));
    }
    Scene {
        camera,
        nodes,
        selected: Some(20),
    }
}

fn measure(name: &str, n: usize, mut run: impl FnMut(usize)) {
    run(0);
    let mut samples = [0.; 5];
    for s in &mut samples {
        let start = Instant::now();
        for i in 0..n {
            run(i)
        }
        *s = start.elapsed().as_secs_f64() * 1e6 / n as f64;
    }
    samples.sort_by(f64::total_cmp);
    println!("{name:20} {:>10.2} us/op", samples[2]);
}

fn main() {
    let dir = std::env::temp_dir().join(format!("vorix-perf-{}", std::process::id()));
    fs::create_dir(&dir).unwrap();
    let mut e = Editor::new(dir.clone());
    let size = vec2(1536., 698.);
    let dense = scene(false);
    assert_eq!(dense.pick(size, size / 2.).unwrap().0, 20);
    measure("pick-40", 256, |i| {
        let p = vec2((i * 271 % 1536) as f32, (i * 127 % 698) as f32);
        black_box(dense.pick(size, p));
    });
    let center = size / 2.;
    e.act(Action::Use(Tool::Sculpt));
    measure("brush-40", 128, |i| {
        if i % 16 == 0 {
            e.scene = dense.clone();
            e.start(center, size, None);
            assert_eq!(e.scene.selected, Some(20));
        }
        e.push = i % 2 == 0;
        let angle = i as f32 * std::f32::consts::FRAC_PI_8;
        e.motion(center + vec2(angle.cos(), angle.sin()) * 16., size);
        black_box(e.scene.active().unwrap().mesh());
    });
    assert!(e.scene.active().unwrap().sculpt.is_some());
    e.act(Action::Use(Tool::Orbit));
    e.undo.clear();
    let mut gl = Renderer::offscreen(1536, 698).unwrap();
    for (name, s) in [
        ("demo", Scene::demo()),
        ("dense-40", dense),
        ("spread-40", scene(true)),
    ] {
        e.scene = s;
        let yaw = e.scene.camera.yaw;
        let mut frame = |i: usize| {
            e.scene.camera.yaw = yaw + 0.08 * (i as f32 * 0.31).sin();
            assert!(gl.frame(&e, None));
            // Include completion of the draw. A pbuffer does not wait for a display refresh.
            unsafe {
                glFinish();
            }
        };
        for i in 0..5 {
            frame(i);
        }
        measure(name, 16, frame);
        let pixels = gl.screenshot(1536, 698);
        if std::env::var_os("VORIX_DUMP").is_some() {
            fs::write(format!("target/{name}.rgba"), pixels).unwrap();
        }
    }
    fs::remove_dir_all(dir).unwrap();
}
