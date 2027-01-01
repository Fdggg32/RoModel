//! Mesh overlay and landscape controls. The hit test uses the same projection.
use super::*;
use crate::editor::PickTool;
use crate::model::{Mode, Operation::*, Part, Projection};
const GOLD: u32 = 0xffc15e;
const INK: u32 = 0x091524;

impl Ui<'_> {
    pub(super) fn history_buttons(&mut self, e: &Editor) {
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
    }
    pub(super) fn axis_strip(&mut self, e: &Editor) {
        let cx = self.size.x * 0.5;
        let bottom = self.size.y - 62.;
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
    }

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
            Some(Part::Surface(i)) if view.visible[i] => Some(cage.faces[i]),
            _ => None,
        };
        for part in edit.all() {
            if self.vertices.len() > 13000 {
                break;
            }
            if let Part::Surface(i) = part {
                if !view.visible[i] {
                    continue;
                }
                for ids in cage.faces[i].tris() {
                    if let [Some(a), Some(b), Some(c)] = ids.map(|j| view.point(j)) {
                        self.tri(a, b, c, tint(0xff982f, 0.47));
                    }
                }
            }
        }
        let sparse = view.edges.len() < 170;
        for &(i, j) in &view.edges {
            if self.vertices.len() > 51000 {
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
            if self.vertices.len() > 64000 {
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
        for &part in &edit.others {
            if self.vertices.len() > 79000 {
                break;
            }
            match part {
                Part::Point(i) if view.vertices[i as usize] => {
                    if let Some(p) = view.point(i) {
                        self.boxed(Rect(p.x - 3., p.y - 3., 6., 6.), 0., GOLD, 1.)
                    }
                }
                Part::Line(i, j) if view.edges.contains(&(i.min(j), i.max(j))) => {
                    if let (Some(a), Some(b)) = (view.point(i), view.point(j)) {
                        self.line(a, b, 2.4, GOLD)
                    }
                }
                _ => (),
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
        self.history_buttons(e);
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
        self.btn(Rect(w - 155., 13., 70., 44.), EditSettings, "ضبط", false);
        if edit.part.is_none() && e.message.is_none() {
            let msg = match edit.mode {
                _ if e.pick_tool == PickTool::Box => "اسحب للتحديد",
                Mode::Vertex => "المس رأسًا ثم اسحبه",
                Mode::Edge => "المس حافة لتعديلها",
                Mode::Face => "المس وجهًا لتعديله",
            };
            self.boxed(Rect(cx - 82., 69., 164., 28.), 12., INK, 0.87);
            self.label(vec2(cx, 83.), msg, 13., WHITE);
        }

        let left = (h - 220.) / 2.;
        self.panel(Rect(12., left, 100., 220.));
        self.icon_btn(Rect(15., left + 2., 47., 44.), Focus, "focus", ICE);
        self.icon_btn(
            Rect(62., left + 2., 47., 44.),
            ToggleGrid,
            "grid",
            if e.grid { ICE } else { DIM },
        );
        for (i, (act, label, on)) in [
            (Pick(PickTool::Add), "متعدد", e.pick_tool == PickTool::Add),
            (Pick(PickTool::Box), "مستطيل", e.pick_tool == PickTool::Box),
            (MirrorDrag, "تناظر", edit.mirror),
            (Model(FlipX), "عكس أفقي", false),
        ]
        .into_iter()
        .enumerate()
        {
            self.btn(
                Rect(16., left + 46. + 42.5 * i as f32, 92., 42.5),
                act,
                label,
                on,
            );
        }
        if edit.part.is_some() {
            self.panel(Rect(w - 126., h - 57., 114., 45.));
            self.btn(
                Rect(w - 123., h - 55., 108., 41.),
                ClearSelection,
                "إلغاء التحديد",
                false,
            );
        }
        let actions: &[_] = match edit.mode {
            Mode::Face => &[
                (Extrude, "بثق"),
                (Inset, "إطار داخلي"),
                (Bevel, "شطف"),
                (DeleteFaces, "حذف الأوجه"),
            ],
            Mode::Edge => &[(Cut, "قطع حلقي"), (Fill, "سد الفتحة")],
            Mode::Vertex => &[(Merge, "دمج الرؤوس")],
        };
        let len = actions.len() + 2;
        let row = ((h - 146.) / len as f32).min(44.);
        let height = 8. + len as f32 * row;
        let top = (h - height) / 2.;
        self.panel(Rect(w - 118., top, 106., height));
        for (i, &(op, name)) in actions
            .iter()
            .chain(&[(Split, "تقسيم"), (Subdivide, "تنعيم")])
            .enumerate()
        {
            let r = Rect(w - 114., top + 4. + i as f32 * row, 98., row);
            if op == DeleteFaces {
                self.hits.push((r, Model(op)));
                self.boxed(r.pad(2.), 9., 0x382334, 1.);
                self.label(r.center(), name, 14., RED);
            } else {
                self.btn(r, Model(op), name, i == 0 && edit.part.is_some());
            }
        }

        let bottom = h - 62.;
        self.axis_strip(e);
        self.boxed(Rect(12., bottom + 6., 130., 40.), 12., PANEL, 0.94);
        for (x, mode, count) in [
            (31., Mode::Vertex, edit.cage.points.len()),
            (94., Mode::Face, edit.cage.faces.len()),
        ] {
            self.component_icon(vec2(x, bottom + 26.), mode, DIM);
            self.metric(vec2(x + 29., bottom + 26.), count as f64, 13., WHITE, false);
        }

        if edit.settings {
            use crate::model::Parameter::*;
            let profile = edit.profile;
            let x = cx - 163.;
            let y = (h - 264.) / 2.;
            self.boxed(Rect(0., 0., w, h), 0., 0x030916, 0.65);
            self.hits.push((Rect(0., 0., w, h), EditSettings));
            self.panel(Rect(x, y, 326., 264.));
            self.icon_btn(Rect(x + 4., y + 4., 40., 40.), EditSettings, "close", DIM);
            self.label(vec2(cx, y + 24.), "ضبط الأدوات", 17., WHITE);
            for (i, (param, label, value)) in [
                (Distance, "مسافة البثق", profile.tenths as f64 / 10.),
                (Width, "عرض الشطف", profile.percent as f64),
                (Segments, "عدد الدرجات", profile.segments as f64),
            ]
            .into_iter()
            .enumerate()
            {
                let top = y + 50. + 49. * i as f32;
                self.btn(Rect(x + 12., top, 46., 44.), Adjust(param, -1), "-", false);
                self.metric(vec2(x + 89., top + 22.), value, 15., ICE, param == Distance);
                if param == Width {
                    self.label(vec2(x + 108., top + 22.), "%", 13., DIM);
                }
                self.btn(Rect(x + 124., top, 46., 44.), Adjust(param, 1), "+", false);
                self.label(vec2(x + 244., top + 22.), label, 15., WHITE);
            }
            self.btn(Rect(x + 13., y + 206., 88., 44.), EditSettings, "تم", true);
            self.label(vec2(x + 211., y + 228.), "طبّق الأداة بعد الإغلاق", 13., DIM);
        }
    }
}
