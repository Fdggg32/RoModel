//! Transient ordered selection. Only the active node is part of the project.
use super::*;
use crate::model::{boolean, Boolean, Projection};

use crate::{
    jobs::Worker,
    mesh::Mesh,
    model::{remesh, SculptMesh},
};
type Output = Result<Mesh, &'static str>;
pub(super) enum Ticket {
    Pair(usize, usize, Boolean),
    Remesh(usize),
}
pub(super) enum Task {
    Pair(Node, Node, Boolean),
    Remesh(Node, u8),
}
pub(super) type SolidWorker = Worker<Task, Result<SculptMesh, &'static str>>;

fn calculate(a: &Node, b: &Node, op: Boolean) -> Output {
    boolean(a, b, op).and_then(|c| Arc::new(c).mesh())
}

const PAIR: &str = "حدّد مجسمين فقط";
#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
pub enum PickTool {
    #[default]
    Single,
    Add,
    Box,
    Move,
}

impl Editor {
    pub fn selecting_objects(&self) -> bool {
        self.group.is_some()
    }
    pub fn selected_objects(&self) -> &[usize] {
        self.group
            .as_deref()
            .unwrap_or(self.scene.selected.as_slice())
    }
    pub(crate) fn outline(&self, i: usize) -> Option<u32> {
        if self.fullscreen || self.edit.is_some() || self.play.is_some() {
            return None;
        }
        if self.scene.selected == Some(i) {
            return Some(self.chrome.accent);
        }
        self.group
            .as_ref()
            .is_some_and(|s| s.contains(&i))
            .then_some(0xffbf5b)
    }
    pub(super) fn exit_group(&mut self) {
        self.pending = None;
        self.group = None;
        self.pick_tool = PickTool::Single;
    }
    pub(super) fn reset_group(&mut self) {
        self.pending = None;
        if let Some(ids) = self.group.as_mut() {
            ids.clear();
            ids.extend(self.scene.selected);
            self.pick_tool = PickTool::Add;
        }
    }
    pub(super) fn toggle_group(&mut self) {
        self.tool = Tool::Orbit;
        self.axis = 3;
        self.edit = None;
        self.message = None;
        self.panel = Panel::Closed;
        if self.group.is_some() {
            self.exit_group()
        } else {
            self.group = Some(Vec::new());
            self.reset_group()
        }
    }
    pub(super) fn toggle_node(&mut self, hit: Option<usize>) {
        self.pending = None;
        let Some(ids) = self.group.as_mut() else {
            return;
        };
        if let Some(id) = hit {
            if !self.scene.nodes.get(id).is_some_and(|n| n.visible) {
                self.note("أظهر المجسم أولًا");
                return;
            }
            if let Some(index) = ids.iter().position(|&i| i == id) {
                ids.remove(index);
            } else {
                ids.push(id);
            }
        } else {
            ids.clear()
        }
        let selected = ids.first().copied();
        self.select(selected);
        self.panel = Panel::Closed;
        self.message = None;
    }
    pub(super) fn pair_action(&mut self, act: Action) {
        let Some(&[a, b]) = self.group.as_deref() else {
            self.note(PAIR);
            return;
        };
        if !self.scene.nodes.get(a).is_some_and(|n| n.visible)
            || !self.scene.nodes.get(b).is_some_and(|n| n.visible)
            || a == b
        {
            self.note(PAIR);
            return;
        }
        let (first, second) = (&self.scene.nodes[a], &self.scene.nodes[b]);
        self.message = None;
        match act {
            Action::Swap => {
                self.pending = None;
                self.group.as_mut().unwrap().swap(0, 1);
                self.select(Some(b));
            }
            Action::CenterPair => {
                let pos = first.pose.pos;
                if pos != second.pose.pos {
                    self.record();
                    self.scene.nodes[b].pose.pos = pos;
                }
            }
            Action::Combine(op) => {
                if let Some(worker) = &mut self.solids {
                    if worker.submit(Task::Pair(first.clone(), second.clone(), op)) {
                        self.pending = Some(Ticket::Pair(a, b, op));
                    } else {
                        self.note("الحساب جارٍ")
                    }
                } else {
                    self.apply_solid(a, b, op, calculate(first, second, op));
                }
            }
            _ => (),
        }
    }
    pub fn background_solids(&mut self, wake: impl Fn() + Send + 'static) -> std::io::Result<()> {
        if self.solids.is_none() {
            self.solids = Some(Worker::new(
                "vorix-solid",
                |task| match task {
                    Task::Pair(a, b, op) => {
                        calculate(&a, &b, op).map(|mesh| SculptMesh { mesh, mask: None })
                    }
                    Task::Remesh(n, level) => remesh(&n, level),
                },
                wake,
            )?);
        }
        Ok(())
    }
    pub fn calculating(&self) -> bool {
        self.pending.is_some()
    }
    pub fn poll_solids(&mut self, wait: bool) -> bool {
        let Some(result) = self.solids.as_mut().and_then(|worker| worker.poll(wait)) else {
            return false;
        };
        // Every history write, operand change and project switch invalidates
        // the ticket. An old result must never overwrite a later gesture.
        let output = result.unwrap_or(Err(crate::model::INVALID));
        match self.pending.take() {
            Some(Ticket::Pair(a, b, op)) if self.selected_objects() == [a, b] => {
                self.apply_solid(a, b, op, output.map(|v| v.mesh))
            }
            Some(Ticket::Remesh(id))
                if self.scene.selected == Some(id)
                    && self.scene.active().is_some()
                    && self.tool == Tool::Sculpt =>
            {
                self.apply_remesh(id, output)
            }
            _ => return true,
        }
        self.autosave(false);
        true
    }
    fn apply_solid(&mut self, a: usize, b: usize, op: Boolean, result: Output) {
        match result {
            Err(err) => self.note(err),
            Ok(geo) => {
                self.record();
                self.scene.nodes[a].sculpt = Some(Arc::new(geo));
                self.scene.nodes[a].mask = None;
                // Keep the tool as a hidden layer with all of its properties.
                self.scene.nodes[b].visible = false;
                self.scene.selected = Some(a);
                self.reset_group();
                self.note(match op {
                    Boolean::Union => "تم الدمج",
                    Boolean::Subtract => "تم الطرح",
                    Boolean::Intersect => "تم التقاطع",
                });
            }
        }
    }
    pub(super) fn move_group(&mut self, delta: Vec3, recorded: &mut bool) {
        let Some(ids) = self.group.as_ref().filter(|s| !s.is_empty()) else {
            self.note("اختر مجسمًا أولًا");
            return;
        };
        let mut d = delta;
        for &i in ids {
            let p = self.scene.nodes[i].pose.pos;
            d = d.clamp(Vec3::splat(-100.) - p, Vec3::splat(100.) - p);
        }
        if d.length_squared() < 1e-14 {
            return;
        }
        if !*recorded {
            self.record();
            *recorded = true;
        }
        for &i in self.group.as_ref().unwrap() {
            self.scene.nodes[i].pose.pos += d;
        }
        self.message = None;
    }
    pub(super) fn group_drag(&mut self, delta: Vec2, h: f32, recorded: &mut bool) {
        let (r, u, _) = self.scene.camera.basis();
        let vector = if self.axis < 3 {
            let axis = [Vec3::X, Vec3::Y, Vec3::Z][self.axis];
            let line = Vec2::new(axis.dot(r), -axis.dot(u));
            axis * if line.length() < 0.15 {
                delta.x - delta.y
            } else {
                delta.dot(line.normalize())
            }
        } else {
            r * delta.x - u * delta.y
        };
        self.move_group(vector * self.scene.camera.units(h), recorded)
    }
    pub(crate) fn marquee(&self) -> Option<(Vec2, Vec2)> {
        let d = self.drag?;
        (self.pick_tool == PickTool::Box && d.button.is_none() && d.moved)
            .then_some((d.start.min(d.last), d.start.max(d.last)))
    }
    pub(super) fn box_select(&mut self, a: Vec2, b: Vec2, size: Vec2) {
        self.pending = None;
        let (lo, hi) = (a.min(b), a.max(b));
        let within = |p: Vec2| p.cmpge(lo).all() && p.cmple(hi).all();
        if let Some(edit) = self.edit.as_mut() {
            let v = Projection::new(&edit.cage, &self.scene, size);
            let parts = v.in_rect(&edit.cage, edit.mode, within);
            edit.replace(parts);
            self.pick_tool = PickTool::Add;
        } else if let Some(ids) = self.group.as_mut() {
            ids.clear();
            for (id, n) in self.scene.nodes.iter().enumerate() {
                if n.visible
                    && self
                        .scene
                        .camera
                        .project(size, n.pose.pos)
                        .is_some_and(within)
                {
                    ids.push(id)
                }
            }
            let first = ids.first().copied();
            self.select(first);
            self.pick_tool = PickTool::Add;
        }
        self.message = None;
    }
}
