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

    fn brush_ring(&mut self, at: Vec2, r: f32, weight: f32, color: u32, dashed: bool) {
        let steps = if r > 15. { 64 } else { 24 };
        for i in 0..steps {
            if dashed && i % 2 == 0 {
                continue;
            }
            let p = |j: i32| at + Vec2::from_angle(TAU * j as f32 / steps as f32) * r;
            self.line(p(i), p(i + 1), weight, color);
        }
    }

    pub(super) fn sculpt_controls(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let mid = w * 0.5;
        let current = e.brushes.active;
        let profile = e.brushes.current();
        let ink = if e.push { ICE } else { 0xffbb70 };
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
        self.fps_badge(e);
        self.panel(Rect(12., h - 59., 122., 48.));
        self.icon_btn(Rect(13., h - 58., 49., 46.), Focus, "focus", ICE);
        self.btn(Rect(62., h - 58., 70., 46.), ToggleEdit, "تعديل", false);
        self.panel(Rect(87., 86., 47., 48.));
        self.icon_btn(
            Rect(87., 86., 47., 48.),
            Open(Panel::Layers),
            "layers",
            WHITE,
        );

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
        self.btn(
            Rect(w - 135., h - 57., 120., 44.),
            ResetBrush,
            "ضبط افتراضي",
            false,
        );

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
