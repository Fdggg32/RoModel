pub(crate) mod home;
mod sculpting;
use crate::sculpt::{Brush, Brushes, Control, Stroke};
mod selection;
pub use selection::PickTool;
mod components;
use crate::display::{Api, Display};
use crate::mesh::Shape;
use crate::model::{Mode, Operation};
use crate::performance::{Settings, LIMITS};
use crate::scene::*;
use crate::storage::{self, Revision};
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
    Formats,
    Palette,
    Layers,
    Motion,
    Help,
    Topology,
    Performance,
    Graphics,
}
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Action {
    Home,
    Browse,
    ProjectPage(i8),
    Create(crate::templates::Template),
    Fullscreen,
    ToggleTools,
    Preferences,
    ToggleGroup,
    Pick(PickTool),
    Swap,
    CenterPair,
    Combine(crate::model::Boolean),
    ClearSelection,
    ToggleEdit,
    Component(Mode),
    Model(Operation),
    MirrorDrag,
    EditSettings,
    Adjust(crate::model::Parameter, i8),
    Measure,
    Driver(Api),
    Quality(u8),
    Lighting(u8),
    ToggleReflection,
    Limit(u8),
    TogglePower,
    ToggleShadows,
    Nothing,
    Open(Panel),
    Use(Tool),
    Axis(usize),
    Handle(usize),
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
    Export(crate::export::Format),
    Select(usize),
    Visibility(usize),
    Page(i32),
    Key(usize),
    Go(usize),
    Play,
    ClearKeys,
    ChooseBrush(Brush),
    ToggleSymmetry(usize),
    InvertMask,
    ClearMask,
    Slider(Control),
    Surface(usize),
    ResetBrush,
    ToggleDynamic,
    ToggleWire,
    Detail(u8),
    VoxelSize(u8),
    Remesh,
    Push,
    Pull,
    Rest,
    Step(i32),
}

#[derive(Clone, Copy)]
struct Drag {
    start: Vec2,
    last: Vec2,
    contact: Vec2,
    button: Option<Action>,
    moved: bool,
    recorded: bool,
    edit: bool,
    toggle: Option<crate::model::Part>,
}
pub struct Editor {
    pub(crate) home: Option<home::Dashboard>,
    previews: Option<home::Previews>,
    page_token: u64,
    pub fullscreen: bool,
    pub preferences_requested: bool,
    pub chrome: crate::display::Chrome,
    solids: Option<selection::SolidWorker>,
    pending: Option<selection::Ticket>,
    pub(crate) group: Option<Vec<usize>>,
    pub pick_tool: PickTool,
    pub(crate) edit: Option<components::Edit>,
    pub fps: crate::fps::Meter,
    pub scene: Scene,
    pub panel: Panel,
    pub tool: Tool,
    pub axis: usize,
    pub grid: bool,
    pub push: bool,
    pub brushes: Brushes,
    pub wire: bool,
    stroke: Option<Stroke>,
    pub undo: Vec<Scene>,
    pub redo: Vec<Scene>,
    pub page: usize,
    pub slot: usize,
    pub play: Option<Instant>,
    pub message: Option<(&'static str, Instant)>,
    pub export: Option<(Scene, crate::export::Format)>,
    pub settings: Settings,
    pub display: Display,
    pub active_api: Api,
    autosave: Option<storage::Autosave>,
    confirm_save: bool,
    root: PathBuf,
    dirty: bool,
    drag: Option<Drag>,
    pinch: Option<(Vec2, f32)>,
    readonly: bool,
    revision: Revision,
}
impl Editor {
    pub fn new(root: PathBuf) -> Self {
        let mut editor = Self::preferences(root);
        editor.open(editor.slot);
        editor
    }
    fn preferences(root: PathBuf) -> Self {
        let slot = std::fs::read_to_string(root.join("active"))
            .ok()
            .and_then(|s| s.parse().ok())
            .filter(|n| home::valid_slot(*n))
            .unwrap_or(0);
        Self {
            home: None,
            fullscreen: false,
            preferences_requested: false,
            chrome: crate::display::Chrome::read(&root),
            previews: None,
            page_token: 0,
            solids: None,
            pending: None,
            group: None,
            pick_tool: PickTool::Single,
            edit: None,
            fps: Default::default(),
            scene: Scene::default(),
            panel: Panel::Closed,
            tool: Tool::Orbit,
            axis: 3,
            grid: std::fs::read(root.join("grid")).as_deref().ok() != Some(b"0"),
            push: true,
            wire: false,
            brushes: Brushes::decode(&std::fs::read(root.join("brushes")).unwrap_or_default()),
            stroke: None,
            undo: vec![],
            redo: vec![],
            page: 0,
            slot,
            play: None,
            message: None,
            export: None,
            active_api: Api::Auto,
            display: Display::decode(&std::fs::read(root.join("graphics")).unwrap_or_default()),
            settings: Settings::decode(
                &std::fs::read(root.join("performance")).unwrap_or_default(),
            ),
            autosave: None,
            confirm_save: false,
            root,
            dirty: false,
            drag: None,
            pinch: None,
            readonly: false,
            revision: Revision::default(),
        }
    }
    pub fn shadow_resolution(&self) -> u32 {
        let desired = self.display.resolution(self.settings.saver);
        if !self.chrome.adaptive || desired <= 512 {
            return desired;
        }
        let triangles: usize = self
            .scene
            .nodes
            .iter()
            .filter(|n| n.visible)
            .map(|n| n.mesh().indices.len() / 3)
            .sum();
        desired.min(if triangles > 120000 {
            512
        } else if triangles > 50000 {
            1024
        } else {
            2048
        })
    }
    pub fn reload_preferences(&mut self) {
        self.display =
            Display::decode(&std::fs::read(self.root.join("graphics")).unwrap_or_default());
        self.settings =
            Settings::decode(&std::fs::read(self.root.join("performance")).unwrap_or_default());
        self.chrome = crate::display::Chrome::read(&self.root);
        self.grid = std::fs::read(self.root.join("grid")).as_deref().ok() != Some(b"0");
    }
    fn path(&self, slot: usize) -> PathBuf {
        self.root.join(format!("studio-{}.json", slot + 1))
    }
    pub fn moving(&self) -> bool {
        self.pinch.is_some() || self.drag.is_some_and(|d| d.moved)
    }
    pub fn is_unavailable(&self) -> bool {
        self.readonly
    }
    pub fn exists(&self, slot: usize) -> bool {
        self.slot == slot
            || self.path(slot).is_file()
            || self.path(slot).with_extension("bak").is_file()
    }
    fn open(&mut self, slot: usize) {
        if !home::valid_slot(slot) {
            return;
        }
        let path = self.path(slot);
        let (scene, revision, recovered) = match storage::open(&path) {
            Ok(Some(project)) => (project.scene, project.revision, project.recovered),
            Ok(None) => (
                if slot == 0 {
                    Scene::demo()
                } else {
                    Scene::default()
                },
                Revision::default(),
                false,
            ),
            Err(_) => {
                if slot == self.slot && self.home.is_none() {
                    self.readonly = true;
                    self.panel = Panel::Projects;
                }
                self.note("تعذّر فتح المشروع");
                return;
            }
        };
        self.enter(slot, scene, revision, recovered);
    }
    fn enter(&mut self, slot: usize, scene: Scene, revision: Revision, recovered: bool) {
        self.home = None;
        self.fullscreen = false;
        self.edit = None;
        self.exit_group();
        self.scene = scene;
        self.stroke = None;
        self.revision = revision;
        self.message = None;
        if recovered {
            self.note("استُعيدت نسخة احتياطية");
        }
        self.readonly = false;
        self.slot = slot;
        self.undo.clear();
        self.redo.clear();
        self.tool = Tool::Orbit;
        self.panel = Panel::Closed;
        self.play = None;
        self.dirty = false;
        self.axis = 3;
        if storage::atomic_write(&self.root.join("active"), slot.to_string().as_bytes()).is_err() {
            self.note("تعذّر حفظ التفضيلات");
        }
    }
    pub fn note(&mut self, msg: &'static str) {
        self.message = Some((msg, Instant::now()))
    }
    /// The host tools also use this editor synchronously. Android installs a
    /// looper wake-up so a failed save surfaces even while rendering sleeps.
    pub fn background_saves(&mut self, wake: impl Fn() + Send + 'static) -> std::io::Result<()> {
        if self.autosave.is_none() {
            self.autosave = Some(storage::Autosave::new(wake)?);
        }
        Ok(())
    }
    fn autosave(&mut self, explicit: bool) {
        if !self.dirty && !explicit {
            return;
        }
        if self.autosave.is_none() {
            self.flush(explicit);
            return;
        }
        let path = self.path(self.slot);
        if self.readonly
            || !self
                .autosave
                .as_mut()
                .unwrap()
                .submit(path, &self.scene, self.revision)
        {
            self.dirty = true;
            self.note("تعذّر الحفظ");
        } else {
            self.confirm_save |= explicit;
            self.dirty = false;
        }
    }
    fn saved(&mut self, wait: bool) -> bool {
        let Some(ok) = self
            .autosave
            .as_mut()
            .and_then(|s| s.poll(&mut self.revision, wait))
        else {
            return false;
        };
        let confirm = std::mem::take(&mut self.confirm_save);
        if !ok {
            self.dirty = true;
            self.note("تعذّر الحفظ");
        } else if confirm {
            self.note("تم الحفظ");
        }
        !ok || confirm
    }
    pub fn poll_saves(&mut self) -> bool {
        self.saved(false)
    }
    /// A barrier only when switching projects or leaving the activity. Never
    /// release a dirty scene on failure, or clear edits made during a write.
    pub fn flush(&mut self, explicit: bool) -> bool {
        self.saved(true);
        if !explicit && !self.dirty {
            return true;
        }
        let path = self.path(self.slot);
        if self.readonly || self.revision.commit(&path, &self.scene).is_err() {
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
            self.pending = None;
            self.scene.selected = selected;
            self.dirty = true;
        }
    }
    fn record(&mut self) {
        self.pending = None;
        if self.undo.len() >= 32 {
            self.undo.remove(0);
        }
        self.undo.push(self.scene.clone());
        self.redo.clear();
        self.dirty = true;
    }
    pub fn act(&mut self, a: Action) {
        use Action::*;
        if self.home.is_some() {
            self.dashboard_action(a);
            return;
        }
        if self.fullscreen && !matches!(a, Fullscreen | Home | Browse) {
            return;
        }
        if matches!(a, Home | Browse) {
            self.show_home(a == Browse);
            return;
        }
        if matches!(
            a,
            Undo | Redo | Use(_) | ToggleEdit | Project(_) | ToggleGroup | Play
        ) {
            self.pending = None;
        }
        if self.readonly
            && !matches!(
                a,
                Project(_)
                    | Open(
                        Panel::Projects
                            | Panel::Help
                            | Panel::Closed
                            | Panel::Performance
                            | Panel::Graphics
                    )
                    | Driver(_)
                    | Quality(_)
                    | Lighting(_)
                    | ToggleReflection
                    | Limit(_)
                    | TogglePower
                    | ToggleShadows
                    | Nothing
                    | ToggleGrid
                    | Measure
            )
        {
            self.panel = Panel::Projects;
            self.note("اختر مشروعًا سليمًا");
            return;
        }
        if !matches!(
            a,
            Measure
                | Play
                | Fullscreen
                | Open(Panel::Closed | Panel::Performance | Panel::Graphics)
                | Driver(_)
                | Quality(_)
                | Lighting(_)
                | ToggleReflection
                | TogglePower
                | ToggleShadows
                | Limit(_)
                | Nothing
        ) {
            self.play = None;
        }
        if self.group.is_some()
            && matches!(
                a,
                Use(_)
                    | Add(_)
                    | Copy
                    | Delete
                    | ToggleEdit
                    | Play
                    | Open(
                        Panel::Projects
                            | Panel::Palette
                            | Panel::Motion
                            | Panel::Add
                            | Panel::Graphics
                            | Panel::Performance
                    )
            )
        {
            self.exit_group();
        }
        if self.edit.is_some()
            && matches!(
                a,
                Use(_)
                    | Add(_)
                    | Copy
                    | Delete
                    | Select(_)
                    | Visibility(_)
                    | Play
                    | Open(
                        Panel::Layers
                            | Panel::Projects
                            | Panel::Palette
                            | Panel::Motion
                            | Panel::Add
                    )
            )
        {
            self.edit = None;
            self.pick_tool = PickTool::Single;
        }
        match a {
            Preferences => {
                self.preferences_requested = true;
                self.panel = Panel::Closed;
            }
            ToggleGroup => self.toggle_group(),
            Combine(_) | Swap | CenterPair => self.pair_action(a),
            Pick(mode) if self.group.is_some() || self.edit.is_some() => {
                self.pick_tool = if mode == self.pick_tool && self.edit.is_some() {
                    PickTool::Single
                } else {
                    mode
                };
                self.message = None;
            }
            ClearSelection => {
                if let Some(edit) = self.edit.as_mut() {
                    edit.replace(Vec::new())
                } else {
                    self.toggle_node(None);
                }
            }
            Select(i) if self.group.is_some() => self.toggle_node(Some(i)),
            Step(d) if self.group.is_some() => {
                let axis = [Vec3::X, Vec3::Y, Vec3::Z, Vec3::Y][self.axis];
                self.move_group(axis * (0.1 * d as f32), &mut false);
            }
            ToggleEdit => {
                self.pick_tool = PickTool::Single;
                if self.edit.take().is_none() {
                    self.begin_edit()
                } else {
                    self.tool = Tool::Orbit;
                    self.axis = 3;
                    self.message = None;
                }
            }
            Component(_) | Model(_) | MirrorDrag | EditSettings | Adjust(_, _) => {
                self.edit_action(a)
            }
            Step(_) if self.edit.is_some() => self.edit_action(a),
            Driver(_) | Quality(_) | Lighting(_) | ToggleReflection => {
                let mut next = self.display;
                match a {
                    Driver(api) => next.api = api,
                    Quality(q)
                        if q < 3
                            && !self.settings.saver
                            && self.active_api != Api::Compatibility =>
                    {
                        next.quality = q
                    }
                    Lighting(i) if i < 3 && self.active_api != Api::Compatibility => {
                        next.lighting = i
                    }
                    ToggleReflection
                        if !self.settings.saver && self.active_api != Api::Compatibility =>
                    {
                        next.reflections = !next.reflections
                    }
                    _ => return,
                }
                if next != self.display {
                    if storage::atomic_write(&self.root.join("graphics"), &next.encode()).is_ok() {
                        self.display = next;
                        self.fps.reset();
                        self.message = None;
                    } else {
                        self.note("تعذّر حفظ التفضيلات");
                    }
                }
            }
            Limit(_) | TogglePower | ToggleShadows => {
                let mut settings = self.settings;
                match a {
                    TogglePower => settings.saver = !settings.saver,
                    Limit(n) if LIMITS.contains(&n) && !settings.saver => settings.limit = n,
                    ToggleShadows if !settings.saver => settings.shadows = !settings.shadows,
                    _ => return,
                }
                if self.settings != settings {
                    if storage::atomic_write(&self.root.join("performance"), &settings.encode())
                        .is_ok()
                    {
                        self.settings = settings;
                        let interrupted = self.fps.progress(Instant::now()).is_some();
                        self.fps.reset();
                        if interrupted {
                            self.note("توقف القياس")
                        }
                    } else {
                        self.note("تعذّر حفظ التفضيلات")
                    }
                }
            }
            Measure => {
                if matches!(self.panel, Panel::Performance | Panel::Graphics) {
                    self.panel = Panel::Closed;
                }
                let measuring = self.fps.toggle(Instant::now());
                self.note(if measuring {
                    "قياس مباشر لمدة ١٠ ثوانٍ"
                } else {
                    "توقف القياس"
                });
            }
            Fullscreen
                if self.panel == Panel::Closed
                    && self.edit.is_none()
                    && self.group.is_none()
                    && self.tool != Tool::Sculpt =>
            {
                self.fullscreen = !self.fullscreen
            }
            ToggleTools => self.chrome.tools = !self.chrome.tools,
            Nothing => (),
            Open(Panel::Topology) if self.tool != Tool::Sculpt => (),
            Open(p) => {
                self.page = 0;
                self.panel = if self.panel == p { Panel::Closed } else { p };
            }
            Use(t) => {
                self.tool = t;
                self.panel = Panel::Closed;
                self.axis = 3;
            }
            Axis(i) if i <= 3 => self.axis = i,
            Handle(i) if i < 3 => self.axis = i,
            ToggleGrid => {
                let value = if self.grid { b"0" } else { b"1" };
                if storage::atomic_write(&self.root.join("grid"), value).is_ok() {
                    self.grid = !self.grid;
                } else {
                    self.note("تعذّر حفظ التفضيلات");
                }
            }
            ResetView => {
                self.scene.camera = Camera::default();
                self.dirty = true
            }
            Focus => {
                self.scene.focus();
                self.dirty = true
            }
            Save => {
                self.autosave(true);
                self.panel = Panel::Closed;
            }
            Project(i) => {
                if i == self.slot && !self.readonly {
                    self.panel = Panel::Closed
                } else if self.readonly || self.flush(false) {
                    self.open(i)
                }
            }
            Export(format) => {
                if self.scene.nodes.iter().any(|n| n.visible) {
                    self.export = Some((self.scene.clone(), format));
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
                    self.reset_group();
                    self.reset_control();
                    self.message = None;
                    self.dirty = true;
                    self.panel = Panel::Closed
                }
            }
            Add(_) | Copy => {
                if self.scene.nodes.len() >= MAX {
                    self.note("وصلت إلى حد المجسمات");
                    return;
                }
                let (mut n, offset) = if let Add(shape) = a {
                    let mut node = Node::new(
                        shape,
                        self.scene.camera.target,
                        1.,
                        (self.scene.nodes.len() + 1) % COLORS.len(),
                    );
                    node.rest();
                    (node, Vec3::ZERO)
                } else if let Some(src) = self.scene.active() {
                    (
                        src.clone(),
                        self.scene.camera.basis().0 * (1.15 * src.pose.scale.max_element()),
                    )
                } else {
                    return;
                };
                if !self.scene.place(&mut n, offset) {
                    self.note("لا توجد مساحة كافية");
                    return;
                }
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
            Delete if self.scene.active().is_some() => {
                if let Some(i) = self.scene.selected {
                    self.record();
                    self.scene.nodes.remove(i);
                    self.scene.selected = self.scene.nodes.iter().rposition(|n| n.visible);
                    self.panel = Panel::Closed;
                }
            }
            Select(i) if i < self.scene.nodes.len() => {
                if self.scene.nodes[i].visible {
                    self.select(Some(i));
                    self.panel = Panel::Closed;
                } else {
                    self.note("أظهر المجسم أولًا");
                }
            }
            Visibility(i) if i < self.scene.nodes.len() => {
                self.record();
                self.scene.nodes[i].visible = !self.scene.nodes[i].visible;
                if !self.scene.nodes[i].visible && self.scene.selected == Some(i) {
                    self.select(None);
                } else if self.scene.nodes[i].visible && self.scene.selected.is_none() {
                    self.select(Some(i));
                }
                if let Some(ids) = self.group.as_mut() {
                    ids.retain(|&id| self.scene.nodes[id].visible);
                    let active = ids.first().copied();
                    self.select(active);
                }
            }
            Page(d) => {
                self.page = (self.page as i32 + d)
                    .clamp(0, self.scene.nodes.len().saturating_sub(1) as i32 / 4)
                    as usize
            }
            ToggleWire if self.tool == Tool::Sculpt => self.wire = !self.wire,
            Remesh if self.tool == Tool::Sculpt => self.start_remesh(),
            ToggleDynamic | Detail(_) | VoxelSize(_) | ChooseBrush(_) | ResetBrush
            | ToggleSymmetry(_) | InvertMask | ClearMask => self.brush_action(a),
            Push | Pull => self.push = a == Push,
            Play => {
                if self.play.is_some() {
                    self.play = None
                } else if self
                    .scene
                    .nodes
                    .iter()
                    .any(|n| n.visible && n.keys.iter().all(Option::is_some))
                {
                    self.play = Some(Instant::now());
                    self.panel = Panel::Closed;
                } else if self
                    .scene
                    .nodes
                    .iter()
                    .any(|n| n.keys.iter().all(Option::is_some))
                {
                    self.note("لا توجد حركة ظاهرة")
                } else {
                    self.note("سجّل وضع البداية والنهاية")
                }
            }
            Step(_) | Palette(_) | Gloss | Key(_) | Go(_) | ClearKeys | Rest => {
                let Some(current) = self.scene.active() else {
                    return;
                };
                // Preview small property changes on a shallow copy. Only an actual
                // edit may create an undo entry and invalidate the redo stack.
                let mut next = current.clone();
                match a {
                    Step(d) if self.tool == Tool::Move && self.axis < 3 => {
                        next.pose.pos[self.axis] =
                            (next.pose.pos[self.axis] + 0.1 * d as f32).clamp(-100., 100.);
                    }
                    Step(d) => {
                        next.pose =
                            self.transformed(current.pose, Vec2::new(12. * d as f32, 0.), 400.)
                    }
                    Palette(i) if i < COLORS.len() => next.color = i,
                    Gloss => {
                        next.gloss = !next.gloss;
                        next.surface = None;
                    }
                    Key(i) if i < 2 => next.keys[i] = Some(next.pose),
                    Go(i) if i < 2 => {
                        if let Some(pose) = next.keys[i] {
                            next.pose = pose
                        }
                    }
                    ClearKeys => next.keys = [None, None],
                    Rest => next.rest(),
                    _ => return,
                }
                if (next.color, next.gloss, next.surface, next.keys, next.pose)
                    != (
                        current.color,
                        current.gloss,
                        current.surface,
                        current.keys,
                        current.pose,
                    )
                {
                    self.record();
                    *self.scene.active_mut().unwrap() = next;
                }
                if matches!(a, Key(_)) {
                    self.note("تم تسجيل الوضع");
                }
            }
            _ => (),
        }
    }
    fn transformed(&self, mut p: Pose, delta: Vec2, h: f32) -> Pose {
        let cam = self.scene.camera;
        let (right, up, _) = cam.basis();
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
        p
    }
    fn slide_surface(&mut self, channel: usize, x: f32, w: f32, recorded: &mut bool) {
        if channel > 1 || self.readonly || self.panel != Panel::Palette || self.on_home() {
            return;
        }
        let Some(n) = self.scene.active() else { return };
        let mut pair = n.material();
        let value = (((x - (w - 235.)) / 112.).clamp(0., 1.) * 100.).round() as u8;
        if value == pair[channel] {
            return;
        }
        if !*recorded {
            self.record();
            *recorded = true;
        }
        pair[channel] = value;
        let n = self.scene.active_mut().unwrap();
        n.surface = Some(pair);
        n.gloss = pair[1] < 50;
    }
    pub fn start(&mut self, p: Vec2, size: Vec2, button: Option<Action>) {
        if self.on_home() {
            self.drag = None;
            self.pinch = None;
            if !button.is_some_and(home::is_control) {
                return;
            }
        } else if button
            .is_some_and(|action| matches!(action, Action::Create(_) | Action::ProjectPage(_)))
        {
            return;
        }
        if self.readonly && button.is_none() {
            self.panel = Panel::Projects;
            self.note("اختر مشروعًا سليمًا");
            return;
        }
        if let Some(stroke) = &mut self.stroke {
            stroke.release();
        }
        if let Some(Action::Slider(c)) = button {
            if self.tool != Tool::Sculpt || self.panel != Panel::Closed {
                return;
            }
            self.message = None;
            self.brushes.slider(c, p.x, size.x);
        }
        if button.is_none() {
            if self.tool == Tool::Sculpt {
                self.pending = None;
            }
            self.play = None
        }
        let mut edit = false;
        let mut toggle = None;
        if button.is_none() && self.pick_tool == PickTool::Box {
            self.message = None;
        } else if self.group.is_some() && button.is_none() {
            edit = self.pick_tool == PickTool::Move;
        } else if self.edit.is_some() && button.is_none() {
            let part = self.part_at(size, p);
            if let Some(hit) = part {
                let state = self.edit.as_mut().unwrap();
                if self.pick_tool == PickTool::Add {
                    if state.contains(hit) {
                        toggle = Some(hit)
                    } else {
                        state.add(hit)
                    }
                } else {
                    state.replace(vec![hit])
                }
            }
            self.message = None;
            edit = part.is_some();
        } else if let Some(Action::Handle(i)) = button {
            if i >= 3
                || self.scene.active().is_none()
                || self.play.is_some()
                || self.panel != Panel::Closed
            {
                return;
            }
            self.axis = i;
            edit = true;
        } else if !self.fullscreen && button.is_none() && self.tool != Tool::Orbit {
            if let Some((id, _)) = self.scene.pick(size, p) {
                self.select(Some(id));
                edit = true;
            }
        }
        self.drag = Some(Drag {
            start: p,
            last: p,
            contact: p,
            button,
            moved: false,
            recorded: false,
            toggle,
            edit,
        });
        self.pinch = None;
        if matches!(button, Some(Action::Surface(_))) {
            self.motion(p, size);
        }
    }
    pub fn two_fingers(&mut self, a: Vec2, b: Vec2, size: Vec2) {
        self.stroke = None;
        if self
            .drag
            .is_some_and(|d| matches!(d.button, Some(Action::Slider(_))))
        {
            self.persist_brushes();
            self.drag = None;
            return;
        }
        if self.readonly
            || self.on_home()
            || self.panel != Panel::Closed
            || self.edit.as_ref().is_some_and(|e| e.settings)
        {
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
        if let Some(Action::Surface(channel)) = d.button {
            self.slide_surface(channel, p.x, size.x, &mut d.recorded);
            self.drag = Some(d);
            return;
        }
        if let Some(Action::Slider(c)) = d.button {
            self.brushes.slider(c, p.x, size.x);
            return;
        }
        if self.tool == Tool::Sculpt && d.edit {
            d.contact = p;
            self.drag = Some(d);
        }
        if !matches!(d.button, None | Some(Action::Handle(_)))
            || (!d.moved && p.distance(d.start) < 4.)
        {
            return;
        }
        if d.edit && self.tool == Tool::Sculpt && self.edit.is_none() && self.group.is_none() {
            self.brush_motion(&mut d, p, size);
            self.drag = Some(d);
            return;
        }
        d.moved = true;
        let delta = p - d.last;
        if self.pick_tool == PickTool::Box {
            d.last = p;
            self.drag = Some(d);
            return;
        }
        if d.edit {
            if self.group.is_some() {
                self.group_drag(delta, size.y, &mut d.recorded);
            } else if self.edit.is_some() {
                self.drag_part(delta, size.y, &mut d.recorded);
            } else if let Some(node) = self.scene.active() {
                let pose = self.transformed(node.pose, delta, size.y);
                if pose != node.pose {
                    if !d.recorded {
                        self.record();
                        d.recorded = true;
                    }
                    self.scene.active_mut().unwrap().pose = pose;
                }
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
    pub(crate) fn pressed(&self) -> Option<(Vec2, Action)> {
        let d = self.drag?;
        if d.moved {
            return None;
        }
        Some((d.last, d.button?))
    }
    pub fn end(&mut self, p: Vec2, size: Vec2, button: Option<Action>) {
        if self.tool == Tool::Sculpt
            && self
                .drag
                .is_some_and(|d| d.edit && d.button.is_none() && p != d.last)
        {
            self.motion(p, size);
        }
        if let Some(mut d) = self.drag.take() {
            if let Some(Action::Surface(channel)) = d.button {
                self.slide_surface(channel, p.x, size.x, &mut d.recorded);
            } else if let Some(Action::Slider(c)) = d.button {
                self.brushes.slider(c, p.x, size.x);
                self.persist_brushes();
            } else if d.button.is_none()
                && self.pick_tool == PickTool::Box
                && (d.moved || d.start.distance(p) > 4.)
            {
                self.box_select(d.start, p, size);
            } else if !d.moved && d.start.distance(p) < 12. && d.button == button {
                if let Some(a) = button {
                    self.act(a)
                } else if self.group.is_some() {
                    if self.pick_tool != PickTool::Move && self.pick_tool != PickTool::Box {
                        self.toggle_node(self.scene.pick(size, p).map(|v| v.0));
                    }
                } else if let Some(edit) = &mut self.edit {
                    if let Some(part) = d.toggle {
                        edit.remove(part)
                    } else if !d.edit && self.pick_tool == PickTool::Single {
                        edit.replace(Vec::new())
                    }
                } else if self.tool == Tool::Sculpt {
                    let mut recorded = false;
                    if d.edit && self.brushes.active != Brush::Grab {
                        self.dab(p, size, Vec2::ZERO, &mut recorded);
                    }
                } else if !self.fullscreen && (!d.edit || p != d.start) {
                    self.select(self.scene.pick(size, p).map(|v| v.0));
                }
            }
        }
        self.pinch = None;
        // Reuse adjacency and scratch buffers between strokes. No snapshot or
        // brush anchor survives the release.
        if self.tool == Tool::Sculpt {
            if let Some(stroke) = &mut self.stroke {
                stroke.release()
            }
        } else {
            self.stroke = None;
        }
        self.autosave(false);
    }
    pub fn cancel(&mut self) {
        if self
            .drag
            .is_some_and(|d| matches!(d.button, Some(Action::Slider(_))))
        {
            self.persist_brushes();
        }
        self.drag = None;
        self.pinch = None;
        self.stroke = None;
        self.autosave(false);
    }
}
