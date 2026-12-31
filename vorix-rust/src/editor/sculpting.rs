use super::selection::{Task, Ticket};
use super::*;
use crate::model::{refine, remesh, SculptMesh};
use crate::sculpt::{Brush, Stroke};

impl Editor {
    pub(super) fn start_remesh(&mut self) {
        let (Some(id), Some(node)) = (self.scene.selected, self.scene.active()) else {
            self.note("اختر مجسمًا أولًا");
            return;
        };
        self.panel = Panel::Closed;
        let level = self.brushes.voxels;
        if let Some(worker) = &mut self.solids {
            if worker.submit(Task::Remesh(node.clone(), level)) {
                self.pending = Some(Ticket::Remesh(id));
            }
            self.note("الحساب جارٍ");
        } else {
            self.apply_remesh(id, remesh(node, level));
        }
    }
    pub(super) fn apply_remesh(&mut self, id: usize, result: Result<SculptMesh, &'static str>) {
        match result {
            Err(err) => self.note(err),
            Ok(output) => {
                self.record();
                self.stroke = None;
                let node = &mut self.scene.nodes[id];
                node.sculpt = Some(Arc::new(output.mesh));
                node.mask = output.mask;
                self.note("تمت إعادة بناء المجسم");
            }
        }
    }
    pub(super) fn persist_brushes(&mut self) {
        if storage::atomic_write(&self.root.join("brushes"), &self.brushes.encode()).is_err() {
            self.note("تعذّر حفظ التفضيلات");
        }
    }
    pub(super) fn brush_action(&mut self, a: Action) {
        if self.tool != Tool::Sculpt {
            return;
        }
        self.message = None;
        match a {
            Action::ToggleDynamic | Action::Detail(0..=2) | Action::VoxelSize(0..=2) => {
                match a {
                    Action::Detail(v) => self.brushes.detail = v,
                    Action::VoxelSize(v) => self.brushes.voxels = v,
                    _ => self.brushes.dynamic = !self.brushes.dynamic,
                }
                self.persist_brushes();
                return;
            }
            Action::ToggleSymmetry(axis) if axis < 3 => {
                self.brushes.axes ^= 1 << axis;
                self.persist_brushes();
                return;
            }
            Action::InvertMask | Action::ClearMask => {
                let Some(n) = self.scene.active() else {
                    self.note("اختر مجسمًا أولًا");
                    return;
                };
                let mask = if a == Action::InvertMask {
                    let data = n.mask.as_ref().map_or_else(
                        || vec![255; n.mesh().coordinates().len()],
                        |m| m.iter().map(|&v| 255 - v).collect::<Vec<_>>(),
                    );
                    data.iter().any(|&v| v != 0).then(|| Arc::new(data))
                } else {
                    if n.mask.is_none() {
                        return;
                    }
                    None
                };
                self.record();
                self.scene.active_mut().unwrap().mask = mask;
                return;
            }
            Action::ChooseBrush(brush) => self.brushes.active = brush,
            Action::ResetBrush => self.brushes.reset(),
            _ => return,
        }
        self.push = true;
        self.persist_brushes();
    }
    pub(crate) fn mask_overlay(&self, i: usize) -> Option<&Arc<Vec<u8>>> {
        if self.tool == Tool::Sculpt && self.scene.selected == Some(i) && self.play.is_none() {
            self.scene.nodes[i].mask.as_ref()
        } else {
            None
        }
    }
    pub(crate) fn brush_cursor(&self, size: Vec2) -> Option<Vec2> {
        if self.panel != Panel::Closed || self.play.is_some() || self.tool != Tool::Sculpt {
            return None;
        }
        let d = self.drag?;
        match d.button {
            Some(Action::Slider(_)) => Some(size * 0.5),
            None if d.edit => Some(d.contact),
            _ => None,
        }
    }
    pub(super) fn brush_motion(&mut self, d: &mut Drag, p: Vec2, size: Vec2) {
        let first = !d.moved;
        d.moved = true;
        if self.brushes.active == Brush::Grab {
            self.dab(d.start, size, p - d.start, &mut d.recorded);
            d.last = p;
            return;
        }
        // Sample by distance travelled rather than by Android event count.
        // Limit work on a large jump without bridging the gap with a long
        // burst of delayed events on the following frame.
        if first {
            self.dab(d.start, size, Vec2::ZERO, &mut d.recorded);
        }
        let offset = p - d.last;
        let dist = offset.length();
        let spacing = (self.brushes.current().radius as f32 * 0.15).clamp(2., 12.);
        let count = (dist / spacing).floor() as usize;
        if count == 0 {
            return;
        }
        let step = if count > 12 {
            offset / 12.
        } else {
            offset * (spacing / dist)
        };
        for _ in 0..count.min(12) {
            d.last += step;
            self.dab(d.last, size, Vec2::ZERO, &mut d.recorded);
        }
    }
    pub(super) fn dab(&mut self, p: Vec2, size: Vec2, delta: Vec2, recorded: &mut bool) {
        let Some(id) = self.scene.selected else {
            return;
        };
        let Some(n) = self.scene.active() else { return };
        let mut cached = self.stroke.take().filter(|s| s.matches(n.mesh()));
        let anchored = cached.as_ref().is_some_and(Stroke::grabbing);
        let mut hit = if anchored {
            None
        } else {
            self.scene
                .pick_surface(size, p)
                .filter(|v| v.0 == id)
                .map(|(_, point, tri)| (point, tri))
        };
        let mut candidate = None;
        let mut warning = None;
        let mut anchor = cached.as_ref().and_then(|s| s.refined_at);
        if let Some(contact) = hit {
            // Resample topology less often than brush falloff. A stationary
            // finger and a Grab drag must not repeatedly retessellate.
            let spacing = (f32::from(self.brushes.current().radius) * 0.5).max(8.);
            if self.brushes.dynamic
                && self.brushes.active != Brush::Mask
                && anchor.is_none_or(|last| p.distance(last) >= spacing)
            {
                anchor = Some(p);
                match refine(n, self.scene.camera, size, p, self.brushes, contact) {
                    Ok(Some((replacement, new_contact))) => {
                        candidate = Some(replacement);
                        hit = Some(new_contact);
                        cached = None;
                    }
                    Ok(None) => (),
                    Err(err) => warning = Some(err),
                }
            }
        }
        let current = candidate.as_ref().unwrap_or(n);
        let mut stroke = cached.unwrap_or_else(|| Stroke::new(current));
        stroke.refined_at = anchor;
        let mut changed = false;
        if let Some(contact) = hit {
            changed = stroke.dab(
                current,
                self.scene.camera,
                size.y,
                contact,
                self.brushes,
                self.push,
            );
            if !changed && !stroke.grabbing() && stroke.missed() && !*recorded && warning.is_none()
            {
                warning = Some("كبّر الفرشاة أو قسّم السطح");
            }
        }
        if self.brushes.active == Brush::Grab {
            changed = stroke.drag(current, delta);
        }
        if changed {
            self.message = None;
            if !*recorded {
                self.record();
                *recorded = true;
            }
            let node = &mut self.scene.nodes[id];
            if let Some(new) = candidate {
                node.sculpt = new.sculpt;
                node.mask = new.mask;
            }
            if self.brushes.active == Brush::Mask {
                if stroke.mask.iter().all(|&v| v == 0) {
                    node.mask = None;
                } else {
                    let mask = node.mask.get_or_insert_with(|| Arc::new(Vec::new()));
                    Arc::make_mut(mask).clone_from(&stroke.mask);
                }
            } else {
                let mesh = node
                    .sculpt
                    .get_or_insert_with(|| Arc::new(node.shape.geometry().clone()));
                Arc::make_mut(mesh).set_sculpt(&stroke.next);
            }
        }
        if let Some(msg) = warning {
            self.note(msg);
        }
        self.stroke = Some(stroke);
    }
}
