use super::*;
use crate::sculpt::{Brush, Control};

impl Ui<'_> {
    fn brush_symbol(&mut self, at: Vec2, brush: Brush, color: u32) {
        let path = |ui: &mut Self, coords: &[(f32, f32)]| {
            for pair in coords.windows(2) {
                let [a, b] = [pair[0], pair[1]].map(|p| at + vec2(p.0, p.1));
                ui.line(a, b, 1.7, color);
            }
        };
        match brush {
            Brush::Mask => {
                for i in 0..6 {
                    let vertex =
                        |j: i32| at + Vec2::from_angle(TAU * j as f32 / 6. - TAU / 4.) * 10.;
                    self.line(vertex(i), vertex(i + 1), 1.7, color);
                }
                self.disk(at, 4.4, color);
            }
            Brush::Draw => self.glyph(at, "sculpt", color, 0.85),
            Brush::Clay => {
                path(
                    self,
                    &[
                        (-10., 4.),
                        (-8., 0.),
                        (-5., -1.),
                        (-4., -5.),
                        (4., -5.),
                        (6., -1.),
                        (9., 0.),
                        (10., 4.),
                        (-10., 4.),
                    ],
                );
                path(self, &[(-5., 0.), (5., 0.)]);
            }
            Brush::Smooth => {
                for y in [-4., 0., 4.] {
                    let mut last = at + vec2(-10., y);
                    for i in 1..=20 {
                        let here =
                            at + vec2(i as f32 - 10., y + (i as f32 * TAU / 20.).sin() * 1.9);
                        self.line(last, here, 1.35, color);
                        last = here;
                    }
                }
            }
            Brush::Inflate => {
                self.brush_ring(at, 7.6, 1.5, color, false);
                path(self, &[(-3.8, 0.), (3.8, 0.)]);
                path(self, &[(0., -3.8), (0., 3.8)]);
            }
            Brush::Grab => {
                path(self, &[(-9., 7.), (-3., -4.), (2., 1.), (9., -7.)]);
                path(self, &[(1., -7.), (9., -7.), (9., 1.)]);
                self.disk(at + vec2(-9., 7.), 2.2, color);
            }
            Brush::Crease => path(
                self,
                &[(-11., -4.), (-5., -4.), (0., 6.), (5., -4.), (11., -4.)],
            ),
            Brush::Flatten => {
                path(self, &[(-11., 6.), (-6., -1.), (6., -1.), (11., 6.)]);
                path(self, &[(-9., -5.), (9., -5.)]);
            }
            Brush::Pinch => {
                for sign in [-1., 1.] {
                    path(self, &[(7. * sign, -5.), (2. * sign, 0.), (7. * sign, 5.)]);
                    path(self, &[(2. * sign, 0.), (12. * sign, 0.)]);
                }
            }
        }
    }

    pub(super) fn brush_ring(&mut self, at: Vec2, r: f32, weight: f32, color: u32, dashed: bool) {
        let steps = if r > 15. { 64 } else { 24 };
        for i in 0..steps {
            if dashed && i % 2 == 0 {
                continue;
            }
            let p = |j: i32| at + Vec2::from_angle(TAU * j as f32 / steps as f32) * r;
            self.line(p(i), p(i + 1), weight, color);
        }
    }

    // Optional front-facing edge view of the actual sculpt samples.
    // A raw primitive keeps more samples than its initial edit-mode cage.
    pub(super) fn sculpt_wire(&mut self, e: &Editor) {
        use crate::model::{Cage, Projection};
        let Some(node) = e.scene.active() else {
            return;
        };
        let m = node.mesh();
        let fallback;
        let c = if let Some(model) = &m.model {
            model.as_ref()
        } else {
            fallback = Cage {
                points: m.points.clone(),
                faces: m.cells.clone(),
                smooth: false,
            };
            &fallback
        };
        let view = Projection::new(c, &e.scene, self.size);
        for &(i, j) in &view.edges {
            if let (Some(a), Some(b)) = (view.point(i), view.point(j)) {
                let d = (b - a).perp().normalize_or_zero() * 0.42;
                let ink = tint(0x0b2137, 0.58);
                self.tri(a - d, b - d, a + d, ink);
                self.tri(a + d, b - d, b + d, ink);
            }
        }
    }

    pub(super) fn topology(&mut self, e: &Editor, x: f32, y: f32, width: f32) {
        let left = x + 10.;
        let inner = width - 20.;
        let mid = x + width * 0.5;
        let right = x + width - 10.;
        let Some(node) = e.scene.active() else {
            self.label(vec2(mid, y + 80.), "اختر مجسمًا أولًا", 14., WHITE);
            return;
        };
        let (v, t) = crate::model::sculpt_counts(node);
        self.btn(Rect(left, y + 50., 82., 42.), ToggleWire, "الحواف", e.wire);
        for (dx, title, value) in [(46., "الرؤوس", v), (116., "المثلثات", t)] {
            self.label(vec2(right - dx, y + 62.), title, 11.5, DIM);
            self.metric(vec2(right - dx, y + 79.), value as f64, 15., ICE, false);
        }
        let prefs = e.brushes;
        self.line(vec2(left, y + 97.), vec2(right, y + 97.), 1., STROKE);
        self.btn(
            Rect(left, y + 101., 82., 41.),
            ToggleDynamic,
            if prefs.dynamic {
                "مفعّل"
            } else {
                "متوقف"
            },
            prefs.dynamic,
        );
        self.label(vec2(right - 49., y + 113.), "Dyntopo", 15., WHITE);
        self.label(vec2(right - 63., y + 133.), "تفاصيل تحت الفرشاة", 12., DIM);
        let w = inner / 3.;
        for (i, title) in ["خفيف", "متوسط", "دقيق"].into_iter().enumerate() {
            let k = i as u8;
            let start = left + w * i as f32;
            self.btn(
                Rect(start, y + 146., w, 40.),
                Detail(k),
                title,
                prefs.detail == k,
            );
            let r = Rect(start, y + 241., w, 39.);
            self.hits.push((r, VoxelSize(k)));
            self.boxed(
                r.pad(2.),
                8.,
                if prefs.voxels == k { BLUE } else { SOFT },
                1.,
            );
            self.metric(
                r.center(),
                crate::model::VOXEL_SIZES[i] as f64,
                15.,
                WHITE,
                false,
            );
        }
        self.line(vec2(left, y + 193.), vec2(right, y + 193.), 1., STROKE);
        self.label(vec2(right - 64., y + 208.), "Voxel Remesh", 15., WHITE);
        self.label(
            vec2(mid, y + 228.),
            if node.mask.is_some() {
                "يتغيّر السطح ويُعاد توزيع القناع"
            } else {
                "عدد الخلايا على أطول بُعد"
            },
            12.,
            DIM,
        );
        self.btn(
            Rect(left, y + 285., inner, 45.),
            Remesh,
            if e.calculating() {
                "الحساب جارٍ"
            } else {
                "إعادة بناء المجسم"
            },
            !e.calculating(),
        );
    }

    fn symmetry_and_mask(&mut self, e: &Editor) {
        let purple = 0xc7a6ff;
        self.panel(Rect(86., 69., 50., 77.));
        let fps = Rect(86., 69., 50., 38.);
        self.hits.push((fps, Measure));
        let color = if e.fps.live() || e.fps.is_average() {
            0x65ecbc
        } else {
            ICE
        };
        self.label(vec2(111., 81.), "FPS", 11.5, color);
        if let Some(r) = e.fps.reading() {
            self.metric(vec2(111., 96.), r.fps, 14., WHITE, false);
        } else {
            self.number(vec2(111., 96.), "--", 14., DIM);
        }
        self.icon_btn(
            Rect(86., 107., 50., 39.),
            Open(Panel::Layers),
            "layers",
            WHITE,
        );

        let y = 151. + (self.size.y - 366.).max(0.) * 0.24;
        self.panel(Rect(12., y, 126., 148.));
        self.label(vec2(75., y + 14.), "تناظر", 13., WHITE);
        for (i, label) in ["X", "Y", "Z"].into_iter().enumerate() {
            let r = Rect(15. + i as f32 * 40., y + 24., 40., 39.);
            self.hits.push((r, ToggleSymmetry(i)));
            let on = e.brushes.axes & (1 << i) != 0;
            self.boxed(r.pad(2.), 8., if on { AXIS[i] } else { SOFT }, 1.);
            self.label(r.center(), label, 16., if on { PANEL } else { AXIS[i] });
        }
        let mask = Rect(15., y + 65., 120., 41.);
        self.hits.push((mask, ChooseBrush(Brush::Mask)));
        let active = e.brushes.active == Brush::Mask;
        self.boxed(
            mask.pad(2.),
            8.,
            if active { 0x7541cc } else { 0x32284d },
            1.,
        );
        self.brush_symbol(
            mask.center() + vec2(36., 0.),
            Brush::Mask,
            if active { WHITE } else { purple },
        );
        self.label(mask.center() - vec2(7., 0.), "قناع", 15., WHITE);
        let painted = e.scene.active().is_some_and(|node| node.mask.is_some());
        if painted {
            self.disk(mask.center() - vec2(45., 0.), 3.5, purple);
        }
        self.btn(Rect(15., y + 106., 60., 39.), ClearMask, "مسح", false);
        self.btn(Rect(75., y + 106., 60., 39.), InvertMask, "عكس", false);
    }

    pub(super) fn sculpt_controls(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let mid = w * 0.5;
        let current = e.brushes.active;
        let profile = e.brushes.current();
        let ink = if !e.push {
            0xffbb70
        } else if current == Brush::Mask {
            0xc5a0ff
        } else {
            ICE
        };
        if let Some(p) = e.brush_cursor(self.size) {
            let radius = profile.radius as f32;
            self.brush_ring(p, radius, 3., 0x0b2233, false);
            self.brush_ring(p, radius, 1.6, ink, false);
            let core = radius * (1. - profile.softness as f32 / 100.);
            if core > 4. && core < radius - 3. {
                self.brush_ring(p, core, 1.1, WHITE, true);
            }
            self.disk(p, 2.5, PANEL);
            self.disk(p, 1.5, WHITE);
        }
        let x = mid - 134.;
        self.panel(Rect(x, 8., 268., 54.));
        if let Some([a, b]) = current.directions() {
            self.btn(Rect(x + 5., 12., 74., 46.), Pull, b, !e.push);
            self.btn(Rect(x + 79., 12., 74., 46.), Push, a, e.push);
        } else {
            let hint = match current {
                Brush::Smooth => "مرّر لإزالة النتوءات",
                Brush::Flatten => "مرّر لتسوية السطح",
                _ => "اسحب لتشكيل السطح",
            };
            self.label(vec2(x + 80., 35.), hint, 13.3, DIM);
        }
        self.line(vec2(x + 159., 22.), vec2(x + 159., 48.), 1., STROKE);
        self.label(vec2(x + 201., 35.), current.title(), 16., WHITE);
        self.brush_symbol(vec2(x + 244., 35.), current, ink);

        self.panel(Rect(w - 147., 10., 135., 50.));
        self.icon_btn(Rect(w - 145., 12., 47., 46.), Save, "save", WHITE);
        self.btn(Rect(w - 97., 12., 82., 46.), Use(Tool::Orbit), "تم", true);
        self.compass(e);
        self.symmetry_and_mask(e);
        self.panel(Rect(12., h - 59., 122., 48.));
        self.icon_btn(Rect(13., h - 58., 49., 46.), Focus, "focus", ICE);
        self.btn(Rect(62., h - 58., 70., 46.), ToggleEdit, "تعديل", false);

        let side = (h - 222.) * 0.5;
        self.panel(Rect(w - 138., side, 126., 222.));
        for (i, brush) in Brush::ALL.into_iter().enumerate() {
            let r = Rect(
                w - 75. - 58. * (i % 2) as f32,
                side + 5. + 53. * (i / 2) as f32,
                58.,
                53.,
            );
            let on = brush == current;
            self.hits.push((r, ChooseBrush(brush)));
            self.boxed(r.pad(2.), 9., if on { BLUE } else { SOFT }, 1.);
            self.brush_symbol(
                r.center() - vec2(0., 9.),
                brush,
                if on { WHITE } else { ICE },
            );
            self.label(
                r.center() + vec2(0., 10.),
                brush.title(),
                12.8,
                if on { WHITE } else { 0xd3deef },
            );
        }
        self.panel(Rect(w - 138., h - 59., 126., 48.));
        self.btn(Rect(w - 135., h - 57., 49., 44.), ResetBrush, "ضبط", false);
        let topology = Rect(w - 86., h - 57., 71., 44.);
        self.hits.push((topology, Open(Panel::Topology)));
        self.boxed(
            topology.pad(2.),
            8.,
            if e.brushes.dynamic { 0x10605f } else { SOFT },
            1.,
        );
        self.label(topology.center() - vec2(0., 8.), "الشبكة", 13., WHITE);
        if let Some(n) = e.scene.active() {
            let (count, _) = crate::model::sculpt_counts(n);
            self.metric(
                topology.center() + vec2(0., 9.),
                count as f64,
                12.5,
                if count >= crate::model::MAX_POINTS {
                    RED
                } else {
                    ICE
                },
                false,
            );
        }

        let (_, stride) = Control::Radius.track(w);
        let y = h - 64.;
        self.panel(Rect(mid - 1.5 * stride - 5., y, 3. * stride + 10., 54.));
        for (c, title) in Control::ALL.into_iter().zip(["الحجم", "القوة", "النعومة"])
        {
            let (left, width) = c.track(w);
            self.hits.push((Rect(left, y, width, 54.), Slider(c)));
            let a = vec2(left + 14., y + 37.);
            let b = vec2(left + width - 14., y + 37.);
            let v = a.lerp(b, profile.fraction(c));
            self.label(vec2(b.x - 20., y + 15.), title, 13., WHITE);
            self.metric(
                vec2(a.x + 9., y + 15.),
                profile.value(c) as f64,
                13.,
                ICE,
                false,
            );
            if c != Control::Radius {
                self.label(vec2(a.x + 29., y + 15.), "%", 11., ICE);
            }
            if c != Control::Softness {
                self.line(vec2(left, y + 10.), vec2(left, y + 44.), 1., STROKE)
            }
            self.line(a, b, 3.6, 0x475872);
            self.line(a, v, 3.6, BLUE);
            self.disk(v, 6.2, BLUE);
            self.disk(v, 4.1, WHITE);
        }
    }
}
