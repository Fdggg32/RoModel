use super::*;
use crate::model::{Cage, Mode, Part, Projection, PICK};

pub(crate) struct Edit {
    pub cage: Arc<Cage>,
    pub mode: Mode,
    pub part: Option<Part>,
    pub mirror: bool,
}
impl Editor {
    pub fn edit_mode(&self) -> Option<Mode> {
        self.edit.as_ref().map(|m| m.mode)
    }
    pub(super) fn begin_edit(&mut self) {
        if let Some(node) = self.scene.active() {
            self.edit = Some(Edit {
                cage: Cage::of(node),
                mode: Mode::Face,
                part: None,
                mirror: false,
            });
            self.axis = 3;
            self.tool = Tool::Orbit;
            self.panel = Panel::Closed;
            self.message = None;
            self.play = None;
        } else {
            self.note("اختر مجسمًا أولًا")
        }
    }
    pub(super) fn edit_action(&mut self, action: Action) {
        use Action::*;
        let Some(edit) = self.edit.as_mut() else {
            return;
        };
        self.message = None;
        match action {
            Component(mode) => {
                edit.mode = mode;
                edit.part = None;
            }
            MirrorDrag => edit.mirror = !edit.mirror,
            Model(op) => {
                let mut next = (*edit.cage).clone();
                match next.operate(edit.part, op) {
                    Err(err) => self.note(err),
                    Ok(part) => self.commit_control(next, part, &mut false, false),
                }
            }
            Step(d) => {
                if edit.part.is_none() {
                    self.note(PICK);
                    return;
                }
                let axis = match self.axis {
                    0 => Vec3::X,
                    1 => Vec3::Y,
                    2 => Vec3::Z,
                    _ => {
                        if let Some(Part::Surface(id)) = edit.part {
                            let n = edit.cage.faces[id].normal(&edit.cage.points);
                            let model = self.scene.active().unwrap().pose.matrix();
                            model
                                .inverse()
                                .transpose()
                                .transform_vector3(n)
                                .normalize_or_zero()
                        } else {
                            Vec3::Y
                        }
                    }
                };
                self.move_component(axis * (0.1 * d as f32), &mut false);
            }
            _ => (),
        }
    }

    pub(super) fn part_at(&self, size: Vec2, p: Vec2) -> Option<Part> {
        let edit = self.edit.as_ref()?;
        self.scene.active()?;
        let projected = Projection::new(&edit.cage, &self.scene, size);
        projected.pick(&edit.cage, &self.scene, size, edit.mode, p)
    }
    fn commit_control(
        &mut self,
        control: Cage,
        part: Option<Part>,
        recorded: &mut bool,
        same_indices: bool,
    ) {
        let Some(node) = self.scene.active() else {
            return;
        };
        let control = Arc::new(control);
        let mut mesh = match control.mesh() {
            Err(err) => {
                self.note(err);
                return;
            }
            Ok(g) => g,
        };
        if same_indices && node.mesh().model.is_some() {
            mesh.indices = node.mesh().indices.clone();
        }
        // Detach only after all validation succeeds. An invalid action neither
        // changes the scene nor consumes an undo entry.
        if !*recorded {
            self.record();
            *recorded = true;
        }
        self.scene.active_mut().unwrap().sculpt = Some(Arc::new(mesh));
        let edit = self.edit.as_mut().unwrap();
        edit.cage = control;
        edit.part = part;
        self.dirty = true;
        self.message = None;
    }
    fn move_component(&mut self, world: Vec3, recorded: &mut bool) {
        let Some(edit) = &self.edit else { return };
        let Some(part) = edit.part else { return };
        let Some(n) = self.scene.active() else { return };
        let local = n.pose.matrix().inverse().transform_vector3(world);
        let mut next = (*edit.cage).clone();
        match next.shift(part, local, edit.mirror) {
            Ok(()) => self.commit_control(next, Some(part), recorded, true),
            Err(err) => self.note(err),
        }
    }
    pub(super) fn drag_part(&mut self, delta: Vec2, h: f32, recorded: &mut bool) {
        if delta == Vec2::ZERO {
            return;
        }
        let (Some(edit), Some(n)) = (&self.edit, self.scene.active()) else {
            return;
        };
        let Some(part) = edit.part else { return };
        let ids = edit.cage.ids(part);
        let center = ids
            .iter()
            .map(|&i| edit.cage.points[i as usize])
            .sum::<Vec3>()
            / ids.len() as f32;
        let cam = self.scene.camera;
        let (right, up, back) = cam.basis();
        let depth = (cam.eye() - n.pose.matrix().transform_point3(center))
            .dot(back)
            .max(0.04);
        let units = 2. * depth * 0.39_f32.tan() / h;
        let v = if self.axis < 3 {
            let axis = [Vec3::X, Vec3::Y, Vec3::Z][self.axis];
            let line = Vec2::new(axis.dot(right), -axis.dot(up));
            let amount = if line.length() < 0.15 {
                delta.x - delta.y
            } else {
                delta.dot(line.normalize())
            };
            axis * amount
        } else {
            right * delta.x - up * delta.y
        };
        self.move_component(v * units, recorded)
    }

    pub(super) fn reset_control(&mut self) {
        if let Some(edit) = &mut self.edit {
            if let Some(n) = self.scene.active() {
                edit.cage = Cage::of(n);
                edit.part = None;
            } else {
                self.edit = None;
            }
        }
    }
}
