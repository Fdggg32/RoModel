use super::*;
use crate::sculpt::{Brush, Stroke};

impl Editor {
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
        let mut stroke = self
            .stroke
            .take()
            .filter(|s| s.matches(n.mesh()))
            .unwrap_or_else(|| Stroke::new(n));
        let grabbing = self.brushes.active == Brush::Grab;
        let mut changed = false;
        if !stroke.grabbing() {
            if let Some((_, point, tri)) = self.scene.pick_surface(size, p).filter(|s| s.0 == id) {
                changed = stroke.dab(
                    n,
                    self.scene.camera,
                    size.y,
                    (point, tri),
                    self.brushes,
                    self.push,
                );
                if !changed && !stroke.grabbing() && stroke.missed() && !*recorded {
                    self.note("كبّر الفرشاة أو قسّم السطح")
                }
            }
        }
        if grabbing {
            changed = stroke.drag(&self.scene.nodes[id], delta);
        }
        if changed {
            self.message = None;
            if !*recorded {
                self.record();
                *recorded = true;
            }
            let node = &mut self.scene.nodes[id];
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
        self.stroke = Some(stroke);
    }
}
