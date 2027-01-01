//! The same controls and hit map feed ES2, ES3 and Vulkan.
use super::*;

impl Ui<'_> {
    pub(super) fn header(&mut self, e: &Editor) {
        let w = self.size.x;
        self.panel(Rect(12., 9., 144., 42.));
        self.icon_btn(Rect(12., 9., 42., 42.), Home, "right", WHITE);
        self.icon_btn(
            Rect(112., 9., 44., 42.),
            Open(Panel::Projects),
            "folder",
            ICE,
        );
        let id = e.slot + 1;
        if id < 100_000 {
            self.metric(vec2(82., 30.), id as f64, 15., WHITE, false);
        } else {
            self.label(vec2(82., 30.), "مشروع", 14., WHITE);
        }
        self.hits
            .push((Rect(54., 9., 58., 42.), Open(Panel::Projects)));
        let x = (w - 276.) * 0.5 - 20.;
        self.panel(Rect(x, 9., 276., 42.));
        let sculpt = e.tool == Tool::Sculpt && e.scene.active().is_some();
        let paint = e.panel == Panel::Palette;
        for (i, (title, action, glyph, on)) in [
            ("خامات", Open(Panel::Palette), "color", paint),
            ("نحت", Use(Tool::Sculpt), "sculpt", sculpt && !paint),
            ("نمذجة", Use(Tool::Orbit), "layers", !sculpt && !paint),
        ]
        .into_iter()
        .enumerate()
        {
            let r = Rect(x + 92. * i as f32, 9., 92., 42.);
            if on {
                self.boxed(r.pad(2.), 12., 0x087793, 1.);
                self.boxed(Rect(r.0 + 25., r.1 + 38., 42., 2.), 1., ICE, 1.);
            }
            self.hits.push((r, action));
            self.glyph(
                r.center() + vec2(27., 0.),
                glyph,
                if on { ICE } else { WHITE },
                0.81,
            );
            self.label(r.center() - vec2(10., 0.), title, 14., WHITE);
        }
        let x = w - 215.;
        self.panel(Rect(x, 9., 124., 42.));
        for (i, (action, icon, live)) in [
            (Undo, "undo", !e.undo.is_empty()),
            (Redo, "redo", !e.redo.is_empty()),
            (Save, "save", true),
        ]
        .into_iter()
        .enumerate()
        {
            self.icon_btn(
                Rect(x + i as f32 * 41., 9., 41., 42.),
                action,
                icon,
                if live { WHITE } else { 0x617b90 },
            );
        }
        let add = Rect(w - 84., 9., 72., 42.);
        self.hits.push((add, Open(Panel::Add)));
        self.boxed(add, 13., ICE, 1.);
        self.label(add.center() - vec2(10., 0.), "إضافة", 13.5, PANEL);
        self.glyph(add.center() + vec2(22., 0.), "add", PANEL, 0.82);
    }
    fn tool_rail(&mut self, e: &Editor) {
        let h = self.size.y;
        let y = 60.;
        let dy = ((h - 154.) / 6.).min(43.);
        let width = (42. * e.chrome.scale).clamp(38., 49.);
        let fold = Rect(12., y, width, 40.);
        if !e.chrome.tools {
            self.panel(fold);
            self.icon_btn(fold, ToggleTools, "right", ICE);
        } else {
            self.panel(Rect(12., y, width, 6. * dy + 4.));
            for (i, (a, icon, name)) in [
                (Use(Tool::Orbit), "pointer", "مدار"),
                (Use(Tool::Move), "move", "تحريك"),
                (Use(Tool::Rotate), "rotate", "تدوير"),
                (Use(Tool::Scale), "scale", "تحجيم"),
                (ToggleGroup, "select", "تحديد"),
                (ToggleEdit, "sculpt", "تعديل"),
            ]
            .into_iter()
            .enumerate()
            {
                let r = Rect(12., y + 2. + i as f32 * dy, width, dy);
                let on = matches!(a,Use(t) if t==e.tool);
                if on {
                    self.boxed(r.pad(3.), 9., ICE, 1.);
                    if i > 0 && e.chrome.tips && !e.moving() {
                        let tip = Rect(18. + width, r.center().y - 12., 56., 24.);
                        self.boxed(tip, 8., PANEL, 0.94);
                        self.label(tip.center(), name, 12., WHITE);
                    }
                }
                self.hits.push((r, a));
                self.glyph(
                    r.center(),
                    icon,
                    if on { PANEL } else { WHITE },
                    e.chrome.scale * 0.92,
                );
            }
            let collapse = Rect(18. + width, h - 84., 37., 37.);
            self.panel(collapse);
            self.icon_btn(collapse, ToggleTools, "left", DIM);
        }
        for (y, act, name) in [(h - 84., Fullscreen, "full"), (h - 43., Focus, "focus")] {
            self.panel(Rect(12., y, width, 37.));
            self.icon_btn(Rect(12., y, width, 37.), act, name, WHITE);
        }
        if !e.chrome.compass {
            return;
        }
        let c = vec2(107., 79.);
        let (right, up, _) = e.scene.camera.basis();
        for (i, v) in [Vec3::X, Vec3::Y, Vec3::Z].into_iter().enumerate() {
            let end = c + vec2(v.dot(right), -v.dot(up)) * 19.;
            self.line(c, end, 1.3, AXIS[i]);
            self.disk(end, 6.6, AXIS[i]);
            self.label(end, ["X", "Y", "Z"][i], 9.5, PANEL);
        }
        self.hits.push((Rect(76., 53., 62., 49.), ResetView));
    }
    fn scene_panel(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let x = w - 185.;
        let top = 63.;
        let count = e.scene.nodes.len();
        let row = ((h - 220.) / 4.).clamp(33., 42.);
        let start = e
            .scene
            .selected
            .unwrap_or_default()
            .saturating_sub(1)
            .min(count.saturating_sub(4));
        let visible = if e.chrome.scene_list {
            count.clamp(1, 4)
        } else {
            0
        };
        let y = top + 39. + row * visible as f32;
        self.panel(Rect(x, top, 173., y - top + 4.));
        self.hits
            .push((Rect(x, top, 173., 38.), Open(Panel::Layers)));
        self.glyph(vec2(x + 21., top + 19.), "layers", DIM, 0.9);
        self.metric(vec2(x + 52., top + 19.), count as f64, 13., ICE, false);
        self.label(vec2(x + 126., top + 19.), "المشهد", 15., WHITE);
        if e.chrome.scene_list {
            self.line(
                vec2(x + 10., top + 37.),
                vec2(x + 163., top + 37.),
                1.,
                STROKE,
            );
            for (i, node) in e.scene.nodes.iter().enumerate().skip(start).take(4) {
                let r = Rect(x + 3., top + 39. + (i - start) as f32 * row, 167., row);
                let p = r.center();
                if e.scene.selected == Some(i) {
                    self.boxed(r.pad(1.), 9., 0x0b4966, 1.);
                    self.boxed(
                        Rect(x + 168., r.1 + 4., 3., row - 8.),
                        1.5,
                        e.chrome.accent,
                        1.,
                    );
                }
                self.hits.push((r, Select(i)));
                self.icon_btn(
                    Rect(x + 3., r.1, 38., row),
                    Visibility(i),
                    "eye",
                    if node.visible { WHITE } else { STROKE },
                );
                self.metric(vec2(x + 53., p.y), (i + 1) as f64, 12., DIM, false);
                self.label(
                    vec2(x + 103., p.y),
                    node.shape.title(),
                    13.,
                    if node.visible { WHITE } else { DIM },
                );
                self.disk(vec2(x + 148., p.y), 9., COLORS[node.color]);
                self.disk(vec2(x + 145., p.y - 3.), 2.2, WHITE);
            }
            if count == 0 {
                self.label(vec2(x + 86., top + 57.), "إضافة مجسم", 14., ICE);
                self.hits
                    .push((Rect(x + 1., top + 39., 169., row), Open(Panel::Add)));
            }
        }
        self.panel(Rect(x, y + 12., 120., 40.));
        self.icon_btn(Rect(x, y + 12., 40., 40.), Copy, "copy", WHITE);
        self.icon_btn(
            Rect(x + 40., y + 12., 40., 40.),
            Open(Panel::Layers),
            "tune",
            WHITE,
        );
        let playing = e.play.is_some();
        self.icon_btn(
            Rect(x + 80., y + 12., 40., 40.),
            if playing { Play } else { Open(Panel::Motion) },
            if playing { "stop" } else { "play" },
            ICE,
        );
        if e.scene.active().is_some() {
            self.panel(Rect(x + 131., y + 12., 42., 40.));
            self.icon_btn(Rect(x + 131., y + 12., 42., 40.), Delete, "delete", RED);
        }
    }
    pub(super) fn status(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let x = w - 185.;
        let y = h - 51.;
        self.panel(Rect(x + 132., y, 41., 41.));
        self.icon_btn(Rect(x + 132., y, 41., 41.), Preferences, "gear", WHITE);
        self.panel(Rect(x, y, 42., 41.));
        self.icon_btn(
            Rect(x, y, 42., 41.),
            Open(Panel::Graphics),
            "display",
            WHITE,
        );
        let r = Rect(x + 47., y, 80., 41.);
        self.panel(r);
        self.hits.push((r, Open(Panel::Performance)));
        if e.chrome.fps {
            self.hits.push((Rect(r.0, r.1, 40., 41.), Measure));
            let (left, right) = (r.center() - vec2(19., 0.), r.center() + vec2(17., 0.));
            if let Some(value) = e.fps.reading() {
                self.metric(left, value.fps.min(999.), 14., ICE, false);
            } else {
                self.number(left, "--", 14., ICE);
            }
            self.label(right, "FPS", 12., WHITE);
            if let Some(t) = e.fps.progress(std::time::Instant::now()) {
                self.boxed(Rect(r.0 + 5., r.1 + 36., 70. * t, 2.), 1., ICE, 1.);
            }
        } else {
            self.label(r.center(), "الأداء", 13., WHITE);
        }
    }
    pub(super) fn dock(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let y = h - 54.;
        if let Some(n) = e.scene.active() {
            let adjust = matches!(e.tool, Tool::Move | Tool::Rotate | Tool::Scale);
            let width = if adjust { 354. } else { 294. };
            let x = (w / 2. - width / 2.).min(w - 195. - width);
            self.panel(Rect(x, y, width, 46.));
            let pose = match e.tool {
                Tool::Scale => n.pose.scale,
                Tool::Rotate => n.pose.rot * (180. / std::f32::consts::PI),
                _ => n.pose.pos,
            };
            for i in 0..3 {
                let r = Rect(x + 3. + i as f32 * 73., y + 2., 73., 42.);
                if e.axis == i && adjust {
                    self.boxed(r.pad(2.), 8., BLUE, 1.);
                }
                self.hits
                    .push((r, if adjust { Axis(i) } else { Use(Tool::Move) }));
                self.label(r.center() - vec2(24., 0.), ["X", "Y", "Z"][i], 14., AXIS[i]);
                let value = pose[i].clamp(-999., 999.);
                let places = if value.abs() >= 100. {
                    0
                } else if value.abs() >= 10. {
                    1
                } else {
                    2
                };
                self.number(
                    r.center() + vec2(7., 0.),
                    &format!("{value:.places$}"),
                    12.,
                    WHITE,
                );
            }
            if adjust {
                self.icon_btn(Rect(x + 222., y + 2., 36., 42.), Step(-1), "minus", WHITE);
                self.icon_btn(Rect(x + 258., y + 2., 36., 42.), Step(1), "add", WHITE);
            }
            let free = Rect(x + width - 62., y + 2., 32., 42.);
            if adjust {
                self.hits.push((free, Axis(3)));
                self.label(
                    free.center(),
                    "حر",
                    13.,
                    if e.axis == 3 { ICE } else { WHITE },
                );
            } else {
                self.icon_btn(free, Open(Panel::Palette), "color", ICE);
            }
            self.icon_btn(
                Rect(x + width - 31., y + 2., 31., 42.),
                ToggleGrid,
                "grid",
                if e.grid { ICE } else { DIM },
            );
        } else {
            self.btn(
                Rect(w / 2. - 100., y, 200., 46.),
                Open(Panel::Add),
                "إضافة مجسم",
                false,
            );
        }
    }
    pub(super) fn model_controls(&mut self, e: &Editor) {
        self.tool_rail(e);
        self.scene_panel(e);
        self.status(e);
        if e.chrome.coordinates {
            self.dock(e);
        }
    }
}

impl Ui<'_> {
    fn sample_ball(&mut self, p: Vec2, r: f32, c: u32, chosen: bool) {
        if chosen {
            self.disk(p, r + 3.3, ICE);
            self.disk(p, r + 1.6, PANEL);
        }
        let [_, red, green, blue] = c.to_be_bytes();
        let base = |a: f32| {
            u32::from_be_bytes([
                0,
                (f32::from(red) * a) as u8,
                (f32::from(green) * a) as u8,
                (f32::from(blue) * a) as u8,
            ])
        };
        self.disk(p, r, base(0.55));
        self.disk(p - vec2(0., r * 0.12), 0.87 * r, base(0.81));
        self.disk(p - vec2(0.15 * r, 0.27 * r), 0.64 * r, c);
        self.disk(p - vec2(0.24 * r, 0.39 * r), 0.14 * r, WHITE);
    }
    pub(super) fn material_panel(&mut self, e: &Editor) {
        let n = e.scene.active().unwrap();
        let (w, h) = (self.size.x, self.size.y);
        self.hits.push((Rect(0., 0., w, h), Open(Panel::Closed)));
        self.header(e);
        self.tool_rail(e);
        let x = w - 259.;
        self.panel(Rect(x, 63., 247., 226.));
        self.icon_btn(
            Rect(x + 2., 63., 40., 38.),
            Open(Panel::Closed),
            "close",
            DIM,
        );
        self.label(vec2(x + 169., 82.), "خصائص الخامة", 15., WHITE);
        self.line(vec2(x + 12., 100.), vec2(x + 235., 100.), 1., STROKE);
        self.sample_ball(vec2(x + 194., 126.), 18., COLORS[n.color], false);
        self.label(vec2(x + 119., 126.), n.shape.title(), 15., WHITE);
        self.icon_btn(Rect(x + 9., 105., 45., 40.), Rest, "focus", DIM);
        for (i, (value, label)) in n
            .material()
            .into_iter()
            .zip(["المعدنية", "الخشونة"])
            .enumerate()
        {
            let y = 166. + 42. * i as f32;
            self.label(vec2(x + 205., y), label, 13., WHITE);
            self.metric(vec2(x + 156., y), value as f64, 12., ICE, false);
            self.label(vec2(x + 173., y), "%", 11., DIM);
            let left = vec2(w - 235., y);
            let right = left + vec2(112., 0.);
            let knob = left.lerp(right, f32::from(value) * 0.01);
            self.line(left, right, 4., STROKE);
            self.line(left, knob, 4., ICE);
            self.disk(knob, 6., WHITE);
            self.hits
                .push((Rect(left.x - 12., y - 20., 141., 40.), Surface(i)));
        }
        self.btn(
            Rect(x + 9., 237., 70., 42.),
            if n.gloss { Nothing } else { Gloss },
            "لامع",
            n.gloss,
        );
        self.btn(
            Rect(x + 79., 237., 70., 42.),
            if n.gloss { Gloss } else { Nothing },
            "مطفي",
            !n.gloss,
        );
        self.btn(
            Rect(x + 149., 237., 89., 42.),
            ToggleReflection,
            "الانعكاس",
            e.display.reflections,
        );
        let span = ((w - 130.) / 14.).min(45.);
        let first = w * 0.5 - span * 7.;
        self.panel(Rect(first - 5., h - 62., span * 14. + 10., 52.));
        for (j, id) in [8, 12, 13, 9, 10, 11, 0, 1, 2, 3, 4, 5, 6, 7]
            .into_iter()
            .enumerate()
        {
            let r = Rect(first + j as f32 * span, h - 60., span, 48.);
            self.hits.push((r, Palette(id)));
            self.sample_ball(r.center(), 14.5, COLORS[id], n.color == id);
        }
    }
}
