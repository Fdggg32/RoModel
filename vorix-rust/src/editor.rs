use crate::mesh::Shape;
use crate::scene::*;
use glam::{Vec2, Vec3};
use std::path::PathBuf;
use std::sync::Arc;
use std::time::Instant;

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Tool {
    Orbit,
    Move,
    Rotate,
    Scale,
    Sculpt,
}
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Panel {
    Closed,
    Add,
    Projects,
    Palette,
    Layers,
    Motion,
    Help,
}
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Action {
    Measure,
    Nothing,
    Open(Panel),
    Use(Tool),
    Axis(usize),
    Add(Shape),
    Palette(usize),
    Gloss,
    ToggleGrid,
    ResetView,
    Focus,
    Undo,
    Redo,
    Copy,
    Delete,
    Save,
    Project(usize),
    Export,
    Select(usize),
    Visibility(usize),
    Page(i32),
    Key(usize),
    Go(usize),
    Play,
    ClearKeys,
    Push,
    Pull,
    Rest,
    Step(i32),
}

#[derive(Clone, Copy)]
struct Drag {
    start: Vec2,
    last: Vec2,
    button: Option<Action>,
    moved: bool,
    recorded: bool,
    edit: bool,
}
pub struct Editor {
    pub fps: crate::fps::Meter,
    pub scene: Scene,
    pub panel: Panel,
    pub tool: Tool,
    pub axis: usize,
    pub grid: bool,
    pub push: bool,
    pub undo: Vec<Scene>,
    pub redo: Vec<Scene>,
    pub page: usize,
    pub slot: usize,
    pub play: Option<Instant>,
    pub message: Option<(&'static str, Instant)>,
    pub export: bool,
    root: PathBuf,
    dirty: bool,
    drag: Option<Drag>,
    pinch: Option<(Vec2, f32)>,
    readonly: bool,
}
impl Editor {
    pub fn new(root: PathBuf) -> Self {
        let slot = std::fs::read_to_string(root.join("active"))
            .ok()
            .and_then(|s| s.parse().ok())
            .filter(|n| *n < 3)
            .unwrap_or(0);
        let mut e = Self {
            fps: Default::default(),
            scene: Scene::demo(),
            panel: Panel::Closed,
            tool: Tool::Orbit,
            axis: 3,
            grid: true,
            push: true,
            undo: vec![],
            redo: vec![],
            page: 0,
            slot,
            play: None,
            message: None,
            export: false,
            root,
            dirty: false,
            drag: None,
            pinch: None,
            readonly: false,
        };
        e.open(slot);
        e
    }
    fn path(&self, slot: usize) -> PathBuf {
        self.root.join(format!("studio-{}.json", slot + 1))
    }
    pub fn exists(&self, slot: usize) -> bool {
        self.slot == slot || self.path(slot).is_file()
    }
    fn open(&mut self, slot: usize) {
        if slot >= 3 {
            return;
        }
        let path = self.path(slot);
        let scene = match path.try_exists() {
            Ok(false) if slot == 0 => Scene::demo(),
            Ok(false) => Scene::default(),
            _ => match load(&path) {
                Ok(s) => s,
                Err(_) => {
                    if slot == self.slot {
                        self.readonly = true;
                    }
                    self.note("تعذّر فتح المشروع");
                    return;
                }
            },
        };
        self.scene = scene;
        self.readonly = false;
        self.slot = slot;
        self.undo.clear();
        self.redo.clear();
        self.tool = Tool::Orbit;
        self.panel = Panel::Closed;
        self.play = None;
        self.dirty = false;
        self.axis = 3;
        let _ = std::fs::write(self.root.join("active"), slot.to_string());
    }
    pub fn note(&mut self, msg: &'static str) {
        self.message = Some((msg, Instant::now()))
    }
    pub fn flush(&mut self, explicit: bool) -> bool {
        if !explicit && !self.dirty {
            return true;
        }
        if self.readonly || save(&self.path(self.slot), &self.scene).is_err() {
            self.note("تعذّر الحفظ");
            return false;
        }
        self.dirty = false;
        if explicit {
            self.note("تم الحفظ")
        }
        true
    }
    pub fn time(&self) -> Option<f32> {
        self.play
            .map(|s| (1. - (s.elapsed().as_secs_f32() * std::f32::consts::FRAC_PI_2).cos()) * 0.5)
    }
    fn select(&mut self, selected: Option<usize>) {
        // A tap on the current selection must not serialize and sync the project.
        if self.scene.selected != selected {
            self.scene.selected = selected;
            self.dirty = true;
        }
    }
    fn record(&mut self) {
        if self.undo.len() >= 32 {
            self.undo.remove(0);
        }
        self.undo.push(self.scene.clone());
        self.redo.clear();
        self.dirty = true;
    }
    pub fn act(&mut self, a: Action) {
        use Action::*;
        if a != Measure && a != Play && a != Open(Panel::Closed) {
            self.play = None;
        }
        match a {
            Measure => {
                let measuring = self.fps.toggle(Instant::now());
                self.note(if measuring {
                    "قياس مباشر لمدة ١٠ ثوانٍ"
                } else {
                    "توقف القياس"
                });
            }
            Nothing => (),
            Open(p) => {
                self.page = 0;
                self.panel = if self.panel == p { Panel::Closed } else { p };
            }
            Use(t) => {
                self.tool = t;
                self.panel = Panel::Closed;
                self.axis = 3;
            }
            Axis(i) => self.axis = i,
            ToggleGrid => self.grid = !self.grid,
            ResetView => {
                self.scene.camera = Camera::default();
                self.dirty = true
            }
            Focus => {
                self.scene.focus();
                self.dirty = true
            }
            Save => {
                self.flush(true);
                self.panel = Panel::Closed;
            }
            Project(i) => {
                if i == self.slot {
                    self.panel = Panel::Closed
                } else if (self.readonly && !self.dirty) || self.flush(false) {
                    self.open(i)
                }
            }
            Export => {
                if self.scene.nodes.iter().any(|n| n.visible) {
                    self.export = true;
                    self.panel = Panel::Closed
                } else {
                    self.note("لا توجد مجسمات ظاهرة")
                }
            }
            Undo | Redo => {
                let (from, to) = if a == Undo {
                    (&mut self.undo, &mut self.redo)
                } else {
                    (&mut self.redo, &mut self.undo)
                };
                if let Some(mut s) = from.pop() {
                    s.camera = self.scene.camera;
                    to.push(std::mem::replace(&mut self.scene, s));
                    self.dirty = true;
                    self.panel = Panel::Closed
                }
            }
            Add(_) | Copy => {
                if self.scene.nodes.len() >= MAX {
                    self.note("وصلت إلى حد المجسمات");
                    return;
                }
                let side = self.scene.camera.basis().0;
                let n = if let Add(shape) = a {
                    let mut pos = self.scene.camera.target;
                    pos.y = 0.;
                    let mut n =
                        Node::new(shape, pos, 1., (self.scene.nodes.len() + 1) % COLORS.len());
                    n.rest();
                    // Find the first free location around the camera target.
                    for j in 0..=40 {
                        let angle = j as f32 * 2.4;
                        let r = 1.25 * (j as f32).sqrt();
                        n.pose.pos.x = (pos.x + r * angle.cos()).clamp(-100., 100.);
                        n.pose.pos.z = (pos.z + r * angle.sin()).clamp(-100., 100.);
                        if self.scene.nodes.iter().all(|o| {
                            !o.visible
                                || o.pose.pos.distance(n.pose.pos)
                                    > 0.6 * (1. + o.pose.scale.max_element())
                        }) {
                            break;
                        }
                    }
                    n
                } else if let Some(src) = self.scene.active() {
                    let mut n = src.clone();
                    let delta = side * (1.15 * n.pose.scale.max_element());
                    for pose in std::iter::once(&mut n.pose).chain(n.keys.iter_mut().flatten()) {
                        pose.pos = (pose.pos + delta).clamp(Vec3::splat(-100.), Vec3::splat(100.));
                    }
                    n.visible = true;
                    n
                } else {
                    return;
                };
                self.record();
                self.scene.selected = Some(self.scene.nodes.len());
                self.scene.nodes.push(n);
                self.panel = Panel::Closed;
                self.tool = Tool::Move;
                self.axis = 3;
                let p = self.scene.active().unwrap().pose.pos;
                let cam = &mut self.scene.camera;
                if p.distance(cam.target) > cam.dist * 0.32 {
                    cam.target = p
                }
            }
            Delete => {
                if let Some(i) = self.scene.selected {
                    self.record();
                    self.scene.nodes.remove(i);
                    self.scene.selected = self.scene.nodes.iter().rposition(|n| n.visible);
                    self.panel = Panel::Closed;
                }
            }
            Select(i) if i < self.scene.nodes.len() => {
                self.select(Some(i));
                self.panel = Panel::Closed;
            }
            Visibility(i) if i < self.scene.nodes.len() => {
                self.record();
                self.scene.nodes[i].visible = !self.scene.nodes[i].visible;
            }
            Page(d) => {
                self.page = (self.page as i32 + d)
                    .clamp(0, self.scene.nodes.len().saturating_sub(1) as i32 / 4)
                    as usize
            }
            Push | Pull => self.push = a == Push,
            Play => {
                if self.play.is_some() {
                    self.play = None
                } else if self
                    .scene
                    .nodes
                    .iter()
                    .any(|n| n.keys.iter().all(Option::is_some))
                {
                    self.play = Some(Instant::now());
                    self.panel = Panel::Closed;
                } else {
                    self.note("سجّل وضع البداية والنهاية")
                }
            }
            Step(d) if self.scene.selected.is_some() => {
                self.record();
                if self.tool == Tool::Move && self.axis < 3 {
                    let n = self.scene.active_mut().unwrap();
                    n.pose.pos[self.axis] =
                        (n.pose.pos[self.axis] + 0.1 * d as f32).clamp(-100., 100.);
                } else {
                    self.transform(Vec2::new(12. * d as f32, 0.), 400.);
                }
            }
            Palette(_) | Gloss | Key(_) | Go(_) | ClearKeys | Rest
                if self.scene.selected.is_some() =>
            {
                self.record();
                let n = self.scene.active_mut().unwrap();
                match a {
                    Palette(i) if i < COLORS.len() => n.color = i,
                    Gloss => n.gloss = !n.gloss,
                    Key(i) if i < 2 => {
                        n.keys[i] = Some(n.pose);
                        self.note("تم تسجيل الوضع");
                    }
                    Go(i) if i < 2 => {
                        if let Some(p) = n.keys[i] {
                            n.pose = p
                        }
                    }
                    ClearKeys => n.keys = [None, None],
                    Rest => n.rest(),
                    _ => (),
                }
            }
            _ => (),
        }
    }
    fn transform(&mut self, delta: Vec2, h: f32) {
        let cam = self.scene.camera;
        let Some(n) = self.scene.active_mut() else {
            return;
        };
        let (right, up, _) = cam.basis();
        let p = &mut n.pose;
        let axis = [Vec3::X, Vec3::Y, Vec3::Z, Vec3::ONE][self.axis];
        let amount = delta.x - delta.y;
        match self.tool {
            Tool::Move => {
                let v = if self.axis == 3 {
                    right * delta.x - up * delta.y
                } else {
                    let projected = Vec2::new(axis.dot(right), -axis.dot(up));
                    let s = if projected.length() < 0.15 {
                        amount
                    } else {
                        delta.dot(projected.normalize())
                    };
                    axis * s
                };
                p.pos = (p.pos + v * cam.units(h)).clamp(Vec3::splat(-100.), Vec3::splat(100.));
            }
            Tool::Rotate => {
                let v = if self.axis == 3 {
                    Vec3::new(delta.y, delta.x, 0.)
                } else {
                    amount * axis
                };
                p.rot = (p.rot + v * (5. / h)).clamp(Vec3::splat(-10000.), Vec3::splat(10000.));
            }
            Tool::Scale => {
                p.scale = (p.scale * (Vec3::ONE + axis * ((amount * 2.4 / h).exp() - 1.)))
                    .clamp(Vec3::splat(0.05), Vec3::splat(25.))
            }
            _ => (),
        }
    }
    pub fn start(&mut self, p: Vec2, size: Vec2, button: Option<Action>) {
        if button.is_none() {
            self.play = None
        }
        let mut edit = false;
        if button.is_none() && self.tool != Tool::Orbit {
            if let Some((id, _)) = self.scene.pick(size, p) {
                self.select(Some(id));
                edit = true;
            }
        }
        self.drag = Some(Drag {
            start: p,
            last: p,
            button,
            moved: false,
            recorded: false,
            edit,
        });
        self.pinch = None;
    }
    pub fn two_fingers(&mut self, a: Vec2, b: Vec2, size: Vec2) {
        if self.panel != Panel::Closed {
            self.drag = None;
            return;
        }
        self.drag = None;
        let center = (a + b) * 0.5;
        let gap = (a - b).length().max(1.);
        if let Some((last, prev)) = self.pinch {
            self.scene.camera.pan(center - last, size.y);
            self.scene.camera.dist = (self.scene.camera.dist * prev / gap).clamp(1., 100.);
            self.dirty = true;
        }
        self.pinch = Some((center, gap));
    }
    pub fn motion(&mut self, p: Vec2, size: Vec2) {
        let Some(mut d) = self.drag else { return };
        if d.button.is_some() || (!d.moved && p.distance(d.start) < 4.) {
            return;
        }
        d.moved = true;
        let delta = p - d.last;
        if d.edit {
            if self.tool == Tool::Sculpt {
                if delta.length() < 2. {
                    return;
                }
                self.sculpt(p, size, &mut d.recorded);
            } else {
                if !d.recorded {
                    self.record();
                    d.recorded = true
                }
                self.transform(delta, size.y)
            }
        } else {
            let c = &mut self.scene.camera;
            c.yaw = (c.yaw - delta.x * 0.009) % std::f32::consts::TAU;
            c.pitch = (c.pitch + delta.y * 0.009).clamp(-1.49, 1.49);
            self.dirty = true
        }
        d.last = p;
        self.drag = Some(d)
    }
    fn sculpt(&mut self, p: Vec2, size: Vec2, recorded: &mut bool) {
        let Some((id, point)) = self.scene.pick(size, p) else {
            return;
        };
        if Some(id) != self.scene.selected {
            return;
        }
        let strength = if self.push { 0.042 } else { -0.042 };
        const RADIUS: f32 = 0.28;
        let Some(dir) = self.scene.nodes[id].mesh().brush_direction(point, RADIUS) else {
            return;
        };
        if !*recorded {
            self.record();
            *recorded = true;
        }
        let node = &mut self.scene.nodes[id];
        let mesh = node
            .sculpt
            .get_or_insert_with(|| Arc::new(node.shape.geometry().clone()));
        // Only the first dab detaches from an undo snapshot or duplicate.
        Arc::make_mut(mesh).displace(point, RADIUS, dir, strength);
    }
    pub fn end(&mut self, p: Vec2, size: Vec2, button: Option<Action>) {
        if let Some(d) = self.drag.take() {
            if !d.moved && d.start.distance(p) < 12. && d.button == button {
                if let Some(a) = button {
                    self.act(a)
                } else if self.tool == Tool::Sculpt && d.edit {
                    let mut recorded = false;
                    self.sculpt(p, size, &mut recorded);
                } else if !d.edit || p != d.start {
                    self.select(self.scene.pick(size, p).map(|v| v.0));
                }
            }
        }
        self.pinch = None;
        self.flush(false);
    }
    pub fn cancel(&mut self) {
        self.drag = None;
        self.pinch = None;
        self.flush(false);
    }
}
