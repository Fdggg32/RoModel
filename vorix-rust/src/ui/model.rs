//! Mesh overlay and landscape controls. The hit test uses the same projection.
use super::*;
use crate::model::{Mode, Operation::*, Part, Projection};
const GOLD: u32 = 0xffc15e;
const INK: u32 = 0x091524;

impl Ui<'_> {
    fn component_icon(&mut self, p: Vec2, mode: Mode, color: u32) {
        let pts = [vec2(-7., -4.), vec2(4., -7.), vec2(7., 4.), vec2(-4., 7.)].map(|v| v + p);
        if mode == Mode::Face {
            self.tri(pts[0], pts[1], pts[2], tint(color, 0.6));
            self.tri(pts[0], pts[2], pts[3], tint(color, 0.6));
        }
        for i in 0..4 {
            self.line(
                pts[i],
                pts[(i + 1) % 4],
                if mode == Mode::Edge && i == 0 {
                    3.8
                } else {
                    1.2
                },
                color,
            );
        }
        if mode == Mode::Vertex {
            for p in pts {
                self.boxed(Rect(p.x - 2., p.y - 2., 4., 4.), 0., color, 1.);
            }
        }
    }
    fn wire(&mut self, e: &Editor) {
        let edit = e.edit.as_ref().unwrap();
        let cage = &edit.cage;
        let view = Projection::new(cage, &e.scene, self.size);
        let selected = match edit.part {
            Some(Part::Surface(i)) if view.visible[i] => {
                for ids in cage.faces[i].tris() {
                    if let [Some(a), Some(b), Some(c)] = ids.map(|j| view.point(j)) {
                        self.tri(a, b, c, tint(0xff982f, 0.47));
                    }
                }
                Some(cage.faces[i])
            }
            _ => None,
        };
        let sparse = view.edges.len() < 170;
        for &(i, j) in &view.edges {
            if self.vertices.len() > 17000 {
                break;
            }
            if let (Some(a), Some(b)) = (view.point(i), view.point(j)) {
                if sparse {
                    self.line(a, b, 2.7, INK);
                }
                self.line(
                    a,
                    b,
                    if sparse { 1.25 } else { 0.85 },
                    if sparse { 0xbbdefc } else { 0x25394f },
                );
            }
        }
        for (i, &visible) in view.vertices.iter().enumerate() {
            if self.vertices.len() > 21000 {
                break;
            }
            if !visible {
                continue;
            }
            let Some(p) = view.point(i as u16) else {
                continue;
            };
            let r = if edit.mode == Mode::Vertex {
                if sparse {
                    4.
                } else {
                    2.
                }
            } else if sparse {
                2.1
            } else {
                continue;
            };
            if cage.points.len() < 45 && edit.mode == Mode::Vertex {
                self.disk(p, r + 1.6, INK);
                self.disk(p, r, WHITE);
            } else {
                self.boxed(Rect(p.x - r, p.y - r, 2. * r, 2. * r), 0., WHITE, 1.);
            }
        }
        let mut highlight = |i, j| {
            if let (Some(a), Some(b)) = (view.point(i), view.point(j)) {
                self.line(a, b, 4., INK);
                self.line(a, b, 2.6, GOLD);
                self.disk(a, 3., GOLD);
                self.disk(b, 3., GOLD);
            }
        };
        if let Some(face) = selected {
            for (i, j) in face.edges() {
                highlight(i, j);
            }
        } else if let Some(Part::Line(i, j)) = edit.part {
            if view.edges.contains(&(i.min(j), i.max(j))) {
                highlight(i, j);
            }
        } else if let Some(Part::Point(i)) = edit.part {
            if let Some(p) = view.point(i).filter(|_| view.vertices[i as usize]) {
                self.disk(p, 7.2, INK);
                self.disk(p, 5.6, GOLD);
            }
        }
    }
    pub(super) fn edit_controls(&mut self, e: &Editor) {
        self.wire(e);
        let edit = e.edit.as_ref().unwrap();
        let (w, h) = (self.size.x, self.size.y);
        let cx = w * 0.5;
        self.panel(Rect(12., 10., 144., 50.));
        self.icon_btn(
            Rect(14., 12., 46., 46.),
            Undo,
            "undo",
            if e.undo.is_empty() { STROKE } else { WHITE },
        );
        self.icon_btn(
            Rect(60., 12., 46., 46.),
            Redo,
            "redo",
            if e.redo.is_empty() { STROKE } else { WHITE },
        );
        self.icon_btn(Rect(106., 12., 46., 46.), Save, "save", ICE);
        self.panel(Rect(cx - 145., 8., 290., 54.));
        for (i, (mode, name)) in [
            (Mode::Vertex, "رؤوس"),
            (Mode::Edge, "حواف"),
            (Mode::Face, "أوجه"),
        ]
        .into_iter()
        .enumerate()
        {
            let r = Rect(cx - 141. + i as f32 * 94., 12., 94., 46.);
            self.hits.push((r, Component(mode)));
            let active = edit.mode == mode;
            if active {
                self.boxed(r.pad(1.), 10., BLUE, 1.);
            }
            self.component_icon(
                r.center() - vec2(25., 0.),
                mode,
                if active { WHITE } else { DIM },
            );
            self.label(
                r.center() + vec2(12., 0.),
                name,
                15.,
                if active { WHITE } else { DIM },
            );
        }
        self.panel(Rect(w - 158., 10., 146., 50.));
        self.btn(Rect(w - 84., 13., 69., 44.), ToggleEdit, "تم", true);
        self.label(vec2(w - 121., 35.), "تعديل", 15., ICE);
        if edit.part.is_none() && e.message.is_none() {
            let msg = match edit.mode {
                Mode::Vertex => "المس رأسًا ثم اسحبه",
                Mode::Edge => "المس حافة لتعديلها",
                Mode::Face => "المس وجهًا لتعديله",
            };
            self.boxed(Rect(cx - 82., 69., 164., 28.), 12., INK, 0.87);
            self.label(vec2(cx, 83.), msg, 13., WHITE);
        }

        let left = (h - 142.) / 2.;
        self.panel(Rect(12., left, 100., 142.));
        self.icon_btn(Rect(15., left + 2., 47., 45.), Focus, "focus", ICE);
        self.icon_btn(
            Rect(62., left + 2., 47., 45.),
            ToggleGrid,
            "grid",
            if e.grid { ICE } else { DIM },
        );
        self.btn(
            Rect(16., left + 47., 92., 45.),
            MirrorDrag,
            "تناظر",
            edit.mirror,
        );
        self.btn(
            Rect(16., left + 92., 92., 45.),
            Model(FlipX),
            "عكس أفقي",
            false,
        );

        let actions: &[_] = match edit.mode {
            Mode::Face => &[(Extrude, "بثق"), (Inset, "إطار داخلي"), (Bevel, "شطف")],
            Mode::Edge => &[(Cut, "قطع حلقي")],
            Mode::Vertex => &[],
        };
        let len = actions.len() + 2;
        let height = 8. + len as f32 * 44.;
        let top = (h - height) / 2.;
        self.panel(Rect(w - 118., top, 106., height));
        for (i, &(op, name)) in actions
            .iter()
            .chain(&[(Split, "تقسيم"), (Subdivide, "تنعيم")])
            .enumerate()
        {
            let r = Rect(w - 114., top + 4. + i as f32 * 44., 98., 44.);
            self.btn(
                r,
                Model(op),
                name,
                i == 0 && !actions.is_empty() && edit.part.is_some(),
            );
        }

        let bottom = h - 62.;
        self.panel(Rect(cx - 148., bottom, 296., 52.));
        for (i, label) in ["X", "Y", "Z", "حر"].iter().enumerate() {
            let r = Rect(cx - 144. + i as f32 * 46., bottom + 4., 46., 44.);
            self.hits.push((r, Axis(i)));
            self.boxed(r.pad(2.), 8., if i == e.axis { BLUE } else { SOFT }, 1.);
            self.label(
                r.center(),
                label,
                15.,
                if i < 3 && i != e.axis { AXIS[i] } else { WHITE },
            );
        }
        self.line(
            vec2(cx + 46., bottom + 12.),
            vec2(cx + 46., bottom + 40.),
            1.,
            STROKE,
        );
        self.btn(Rect(cx + 52., bottom + 4., 46., 44.), Step(-1), "-", false);
        self.btn(Rect(cx + 98., bottom + 4., 46., 44.), Step(1), "+", false);
        self.boxed(Rect(12., bottom + 6., 130., 40.), 12., PANEL, 0.94);
        for (x, mode, count) in [
            (31., Mode::Vertex, edit.cage.points.len()),
            (94., Mode::Face, edit.cage.faces.len()),
        ] {
            self.component_icon(vec2(x, bottom + 26.), mode, DIM);
            self.metric(vec2(x + 29., bottom + 26.), count as f64, 13., WHITE, false);
        }
    }
}
