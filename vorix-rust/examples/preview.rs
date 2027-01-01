//! LIBRARY_PATH with EGL + GLESv2, EGL_PLATFORM=surfaceless cargo run --example preview
use vorix::{
    editor::{Action, Editor, Panel, Tool},
    graphics::Renderer,
};
fn main() {
    let mut e = Editor::new(std::env::temp_dir().join("vorix-ui-preview"));
    let mut gl = Renderer::offscreen(1536, 698).unwrap();
    for (name, panel) in [
        ("studio", Panel::Closed),
        ("add", Panel::Add),
        ("palette", Panel::Palette),
        ("layers", Panel::Layers),
        ("help", Panel::Help),
        ("projects", Panel::Projects),
        ("motion", Panel::Motion),
        ("move", Panel::Closed),
    ] {
        if name == "move" {
            e.act(Action::Use(Tool::Move))
        }
        e.panel = panel;
        assert!(gl.frame(&e, None));
        std::fs::write(format!("target/{name}.rgba"), gl.screenshot(1536, 698)).unwrap();
    }
}
