mod home;
mod model;
mod sculpt;
mod selection;
use crate::{
    display::Api,
    editor::{Action, Action::*, Editor, Panel, Tool},
    mesh::SHAPES,
    performance::LIMITS,
    scene::COLORS,
};
use glam::{vec2, Vec2, Vec3};
use std::{
    collections::HashMap,
    f32::consts::{FRAC_PI_2, TAU},
    sync::OnceLock,
};

const PANEL: u32 = 0x101927;
const SOFT: u32 = 0x202f44;
const STROKE: u32 = 0x35455d;
const WHITE: u32 = 0xf5f8ff;
const DIM: u32 = 0xbdcce0;
const BLUE: u32 = 0x295dd6;
const ICE: u32 = 0x60e5ff;
const RED: u32 = 0xff8085;
const AXIS: [u32; 3] = [RED, 0x66e6aa, 0x78acff];

pub fn rgba(c: u32, a: f32) -> [f32; 4] {
    [
        ((c >> 16) & 255) as f32 / 255.,
        ((c >> 8) & 255) as f32 / 255.,
        (c & 255) as f32 / 255.,
        a,
    ]
}

struct Label {
    uv: Vec2,
    span: Vec2,
    size: Vec2,
    top: f32,
}
pub struct Atlas {
    pub w: usize,
    pub h: usize,
    pub pixels: Vec<u8>,
    labels: HashMap<&'static str, Label>,
}
impl Atlas {
    pub fn read() -> Self {
        let bytes = include_bytes!("../assets/labels.rle");
        let short = |i| u16::from_le_bytes([bytes[i], bytes[i + 1]]) as usize;
        let (w, h) = (short(0), short(2));
        let dim = vec2(w as f32, h as f32);
        let mut labels = HashMap::new();
        let mut i = 6;
        for _ in 0..short(4) {
            let uv = vec2(short(i) as f32, short(i + 2) as f32) / dim;
            let size = vec2(short(i + 4) as f32, short(i + 6) as f32);
            let top = short(i + 8) as i16 as f32;
            let len = bytes[i + 10] as usize;
            i += 11;
            let key = std::str::from_utf8(&bytes[i..i + len]).unwrap();
            labels.insert(
                key,
                Label {
                    uv,
                    span: size / dim,
                    size,
                    top,
                },
            );
            i += len;
        }
        let mut pixels = Vec::with_capacity(w * h);
        while i < bytes.len() {
            let count = bytes[i];
            i += 1;
            let n = (count & 127) as usize + 1;
            if count >= 128 {
                pixels.resize(pixels.len() + n, bytes[i]);
                i += 1
            } else {
                pixels.extend_from_slice(&bytes[i..i + n]);
                i += n
            }
        }
        assert_eq!(pixels.len(), w * h);
        Self {
            w,
            h,
            pixels,
            labels,
        }
    }
}

#[derive(Clone, Copy)]
pub struct Rect(pub f32, pub f32, pub f32, pub f32);
impl Rect {
    fn center(self) -> Vec2 {
        vec2(self.0 + self.2 / 2., self.1 + self.3 / 2.)
    }
    fn contains(self, p: Vec2) -> bool {
        p.x >= self.0 && p.y >= self.1 && p.x < self.0 + self.2 && p.y < self.1 + self.3
    }
    fn pad(self, d: f32) -> Self {
        Self(self.0 + d, self.1 + d, self.2 - 2. * d, self.3 - 2. * d)
    }
}
#[repr(C)]
#[derive(Clone, Copy)]
pub struct UiVertex {
    pos: [f32; 2],
    uv: [u16; 2],
    color: [u8; 4],
}

// GLES normalizes packed texture coordinates and colors. Keep screen positions
// as floats for sub-pixel control handles. The vertex stride is 16 bytes.
fn tint(rgb: u32, alpha: f32) -> [u8; 4] {
    let [_, r, g, b] = rgb.to_be_bytes();
    [r, g, b, (alpha * 255.).round() as u8]
}

pub struct Ui<'a> {
    pub vertices: Vec<UiVertex>,
    pub hits: Vec<(Rect, Action)>,
    pub size: Vec2,
    atlas: &'a Atlas,
}
const SOLID: [u16; 2] = [48, 48];
pub fn hit(regions: &[(Rect, Action)], p: Vec2) -> Option<Action> {
    regions
        .iter()
        .rev()
        .find(|(r, _)| r.contains(p))
        .map(|v| v.1)
}
impl<'a> Ui<'a> {
    fn tri(&mut self, a: Vec2, b: Vec2, c: Vec2, color: [u8; 4]) {
        for p in [a, b, c] {
            self.vertices.push(UiVertex {
                pos: p.to_array(),
                uv: SOLID,
                color,
            });
        }
    }
    fn line(&mut self, a: Vec2, b: Vec2, w: f32, c: u32) {
        let d = (b - a).perp().normalize_or_zero() * w * 0.5;
        self.tri(a - d, b - d, a + d, tint(c, 1.));
        self.tri(a + d, b - d, b + d, tint(c, 1.));
    }
    fn disk(&mut self, p: Vec2, r: f32, c: u32) {
        self.boxed(Rect(p.x - r, p.y - r, 2. * r, 2. * r), r, c, 1.)
    }
    fn boxed(&mut self, r: Rect, radius: f32, c: u32, opacity: f32) {
        let color = tint(c, opacity);
        let Rect(x, y, w, h) = r;
        let s = radius.min(w / 2.).min(h / 2.).max(0.);
        if s < 0.01 {
            self.tri(vec2(x, y), vec2(x + w, y), vec2(x, y + h), color);
            self.tri(vec2(x + w, y), vec2(x + w, y + h), vec2(x, y + h), color);
            return;
        }
        static CORNERS: OnceLock<[[Vec2; 7]; 4]> = OnceLock::new();
        let corners = CORNERS.get_or_init(|| {
            std::array::from_fn(|i| {
                std::array::from_fn(|j| Vec2::from_angle((i as f32 + j as f32 / 6.) * FRAC_PI_2))
            })
        });
        let mut prev = vec2(x + w, y + h - s);
        for (i, center) in [
            vec2(x + w - s, y + h - s),
            vec2(x + s, y + h - s),
            vec2(x + s, y + s),
            vec2(x + w - s, y + s),
        ]
        .into_iter()
        .enumerate()
        {
            for angle in corners[i] {
                let p = center + s * angle;
                self.tri(r.center(), prev, p, color);
                prev = p;
            }
        }
        self.tri(r.center(), prev, vec2(x + w, y + h - s), color);
    }
    fn panel(&mut self, r: Rect) {
        self.boxed(Rect(r.0, r.1 + 3., r.2, r.3), 14., 0x040911, 0.33);
        self.boxed(r, 14., STROKE, 1.);
        self.boxed(r.pad(0.8), 13.2, PANEL, 0.99);
        self.hits.push((r, Nothing));
    }
    fn label(&mut self, at: Vec2, s: &str, size: f32, c: u32) {
        let Some(t) = self.atlas.labels.get(s) else {
            debug_assert!(false, "missing label {s}");
            return;
        };
        let scale = size / 40.;
        let extent = t.size * scale;
        let tl = at - extent * 0.5;
        let offset = if s.len() == 1 && s.is_ascii() {
            vec2(0., (t.top + t.size.y * 0.5 + 14.) * scale)
        } else {
            Vec2::ZERO
        };
        for i in [
            Vec2::ZERO,
            Vec2::X,
            Vec2::ONE,
            Vec2::ONE,
            Vec2::Y,
            Vec2::ZERO,
        ] {
            self.vertices.push(UiVertex {
                pos: (tl + i * extent + offset).to_array(),
                uv: ((t.uv + i * t.span) * 65535.)
                    .round()
                    .as_u16vec2()
                    .to_array(),
                color: tint(c, 1.),
            });
        }
    }
    fn number(&mut self, p: Vec2, s: &str, h: f32, c: u32) {
        let step = h * 0.61;
        let first = p.x - step * (s.len() as f32 - 1.) * 0.5;
        for (i, k) in s.chars().enumerate() {
            self.label(
                vec2(first + step * i as f32, p.y),
                k.encode_utf8(&mut [0; 4]),
                h,
                c,
            );
        }
    }
    fn metric(&mut self, at: Vec2, value: f64, size: f32, color: u32, fraction: bool) {
        use std::io::Write;
        let mut storage = [0u8; 20];
        let mut buf = &mut storage[..];
        let places = usize::from(fraction && value < 100.);
        if write!(&mut buf, "{value:.places$}").is_err() {
            return;
        }
        let end = 20 - buf.len();
        self.number(
            at,
            std::str::from_utf8(&storage[..end]).unwrap(),
            size,
            color,
        );
    }
    fn btn(&mut self, r: Rect, a: Action, s: &str, on: bool) {
        self.hits.push((r, a));
        self.boxed(r.pad(2.), 9., if on { BLUE } else { SOFT }, 1.);
        self.label(r.center(), s, 14., WHITE);
    }
    fn glyph(&mut self, at: Vec2, icon: &str, c: u32, scale: f32) {
        let p = |x: f32, y: f32| at + vec2(x, y) * scale;
        let mut stroke = |path: &[(f32, f32)]| {
            for s in path.windows(2) {
                self.line(p(s[0].0, s[0].1), p(s[1].0, s[1].1), 1.8 * scale, c);
            }
        };
        match icon {
            "add" => {
                stroke(&[(-8., 0.), (8., 0.)]);
                stroke(&[(0., -8.), (0., 8.)]);
            }
            "house" => {
                stroke(&[(-10., -0.5), (0., -9.), (10., -0.5)]);
                stroke(&[
                    (-7.7, -2.),
                    (-7.7, 8.),
                    (-2.5, 8.),
                    (-2.5, 2.),
                    (2.5, 2.),
                    (2.5, 8.),
                    (7.7, 8.),
                    (7.7, -2.),
                ]);
            }
            "folder" => {
                stroke(&[
                    (-10., 7.),
                    (-10., -8.),
                    (-2.5, -8.),
                    (0.2, -5.),
                    (9.5, -5.),
                    (9.5, 7.),
                    (-10., 7.),
                ]);
                stroke(&[(-10., -2.), (9.5, -2.)]);
            }
            "question" => {
                stroke(&[
                    (-3., -3.),
                    (-1.8, -4.8),
                    (1.2, -5.),
                    (2.6, -3.5),
                    (2.5, -1.7),
                    (0., 0.5),
                    (0., 2.),
                ]);
                self.disk(p(0., 5.), 1.1 * scale, c);
                self.brush_ring(at, 9.6 * scale, 1.55 * scale, c, false);
            }
            "full" | "compact" => {
                for x in [-1., 1.] {
                    for y in [-1., 1.] {
                        let (a, b) = if icon == "full" { (8., 3.) } else { (3., 9.) };
                        stroke(&[(x * b, y * a), (x * a, y * a), (x * a, y * b)]);
                    }
                }
            }
            "arrow" => {
                stroke(&[(9., 0.), (-8., 0.)]);
                stroke(&[(-1., -7.), (-8., 0.), (-1., 7.)]);
            }
            "menu" => {
                for y in [-6., 0., 6.] {
                    stroke(&[(-8., y), (8., y)])
                }
            }
            "close" => {
                stroke(&[(-6., -6.), (6., 6.)]);
                stroke(&[(-6., 6.), (6., -6.)]);
            }
            "undo" | "redo" => {
                let d = if icon == "undo" { 1. } else { -1. };
                stroke(&[(-3. * d, -8.), (-9. * d, -2.), (-3. * d, 4.)]);
                stroke(&[
                    (-9. * d, -2.),
                    (3. * d, -2.),
                    (7. * d, 0.),
                    (9. * d, 4.),
                    (9. * d, 7.),
                ]);
            }
            "move" => {
                for (x, y) in [(1., 0.), (-1., 0.), (0., 1.), (0., -1.)] {
                    stroke(&[(0., 0.), (10. * x, 10. * y)]);
                    stroke(&[
                        (6. * x - 4. * y, 6. * y + 4. * x),
                        (10. * x, 10. * y),
                        (6. * x + 4. * y, 6. * y - 4. * x),
                    ]);
                }
            }
            "orbit" | "rotate" | "focus" => {
                static CIRCLE: OnceLock<[(f32, f32); 33]> = OnceLock::new();
                static ORBIT: OnceLock<[(f32, f32); 33]> = OnceLock::new();
                let cache = if icon == "orbit" { &ORBIT } else { &CIRCLE };
                let points = cache.get_or_init(|| {
                    std::array::from_fn(|i| {
                        let (s, k) = (i as f32 / 32. * TAU).sin_cos();
                        if icon == "orbit" {
                            (k * 9. + s * 2., s * 4. - k * 4.)
                        } else {
                            (k * 8., s * 8.)
                        }
                    })
                });
                if icon == "rotate" {
                    stroke(&points[1..=28]);
                    stroke(&[(0., -5.), (6., -5.), (6., -11.)]);
                } else {
                    stroke(points);
                    self.disk(at, 2.8 * scale, c);
                }
            }
            "scale" => {
                stroke(&[(-8., 8.), (8., -8.)]);
                stroke(&[(-8., 1.), (-8., 8.), (-1., 8.)]);
                stroke(&[(1., -8.), (8., -8.), (8., -1.)]);
            }
            "sculpt" => {
                stroke(&[
                    (-6., 3.),
                    (5., -9.),
                    (9., -5.),
                    (-3., 6.),
                    (-9., 9.),
                    (-6., 3.),
                ]);
                stroke(&[(-4., 1.), (0., 5.)]);
            }
            "tune" => {
                for (x, y) in [(-3., -6.), (4., 0.), (-1., 6.)] {
                    stroke(&[(-9., y), (x - 2., y)]);
                    stroke(&[(x + 2., y), (9., y)]);
                    stroke(&[
                        (x - 2., y),
                        (x, y - 2.),
                        (x + 2., y),
                        (x, y + 2.),
                        (x - 2., y),
                    ]);
                }
            }
            "layers" => {
                stroke(&[(0., -9.), (10., -4.), (0., 1.), (-10., -4.), (0., -9.)]);
                for y in [1., 6.] {
                    stroke(&[(-10., y), (0., y + 5.), (10., y)]);
                }
            }
            "save" => {
                stroke(&[
                    (-8., -8.),
                    (4., -8.),
                    (8., -4.),
                    (8., 8.),
                    (-8., 8.),
                    (-8., -8.),
                ]);
                stroke(&[(-4., 8.), (-4., 1.), (4., 1.), (4., 8.)]);
                stroke(&[(-4., -8.), (-4., -3.), (2., -3.), (2., -8.)]);
            }
            "grid" => {
                for t in [-8., -2.67, 2.67, 8.] {
                    stroke(&[(t, -8.), (t, 8.)]);
                    stroke(&[(-8., t), (8., t)])
                }
            }
            "copy" => {
                stroke(&[(-3., -3.), (8., -3.), (8., 8.), (-3., 8.), (-3., -3.)]);
                stroke(&[(-6., 3.), (-8., 3.), (-8., -8.), (3., -8.), (3., -6.)]);
            }
            "delete" => {
                stroke(&[(-7., -5.), (-6., 8.), (6., 8.), (7., -5.)]);
                stroke(&[(-10., -5.), (10., -5.)]);
                stroke(&[(-3., -6.), (-3., -9.), (3., -9.), (3., -6.)]);
                stroke(&[(-2., -2.), (-2., 5.)]);
                stroke(&[(2., -2.), (2., 5.)]);
            }
            "play" => {
                self.tri(p(-5., -8.), p(8., 0.), p(-5., 8.), tint(c, 1.));
            }
            "stop" => {
                self.boxed(Rect(at.x - 7., at.y - 7., 14., 14.), 3., c, 1.);
            }
            "color" => {
                for (x, y, col) in [(0., -4., 0x82baff), (-5., 4., 0xff936b), (5., 4., 0x64e2bb)] {
                    self.disk(p(x, y), 4.8 * scale, col);
                }
            }
            "eye" => {
                stroke(&[
                    (-10., 0.),
                    (-5., -5.),
                    (0., -6.),
                    (5., -5.),
                    (10., 0.),
                    (5., 5.),
                    (0., 6.),
                    (-5., 5.),
                    (-10., 0.),
                ]);
                self.disk(at, 3. * scale, c);
            }
            "tick" => stroke(&[(-6., 0.), (-1., 5.), (8., -5.)]),
            "left" => stroke(&[(4., -7.), (-3., 0.), (4., 7.)]),
            "right" => stroke(&[(-4., -7.), (3., 0.), (-4., 7.)]),
            _ => (),
        }
    }
    fn icon_btn(&mut self, r: Rect, a: Action, icon: &str, c: u32) {
        self.hits.push((r, a));
        self.glyph(r.center(), icon, c, 1.);
    }
    fn tile(&mut self, r: Rect, a: Action, icon: &str, label: &str, on: bool) {
        self.hits.push((r, a));
        if on {
            self.gradient(r.pad(1.5), 10., 0x1c4d65, 0x1a344b, false);
            self.boxed(Rect(r.center().x - 10., r.1 + 1., 20., 2.), 1., ICE, 1.);
        }
        self.glyph(
            r.center() - vec2(0., 7.),
            icon,
            if on { ICE } else { 0xe3ebf7 },
            0.94,
        );
        self.label(
            r.center() + vec2(0., 12.),
            label,
            12.8,
            if on { ICE } else { 0xd2deed },
        );
    }
    pub fn build(e: &Editor, size: Vec2, atlas: &'a Atlas) -> Self {
        Self::reuse(e, size, atlas, Vec::with_capacity(8000), Vec::new())
    }
    pub(crate) fn reuse(
        e: &Editor,
        size: Vec2,
        atlas: &'a Atlas,
        mut vertices: Vec<UiVertex>,
        mut hits: Vec<(Rect, Action)>,
    ) -> Self {
        vertices.clear();
        hits.clear();
        let mut ui = Self {
            vertices,
            hits,
            size,
            atlas,
        };
        ui.draw(e);
        ui
    }
    fn fps_badge(&mut self, e: &Editor) {
        self.panel(Rect(12., 151., 112., 112.));
        self.hits.push((Rect(12., 151., 112., 51.), Measure));
        let live = e.fps.live();
        let accent = if live || e.fps.is_average() {
            0x65ecbc
        } else {
            DIM
        };
        self.disk(vec2(24., 166.), 3.2, accent);
        self.label(vec2(45., 166.), "FPS", 12.5, WHITE);
        if let Some(r) = e.fps.reading() {
            self.metric(
                vec2(90., 166.),
                r.fps,
                if r.fps >= 999.5 { 15. } else { 20. },
                accent,
                false,
            );
            self.label(
                vec2(38., 186.),
                if e.fps.is_average() {
                    "متوسط"
                } else if live {
                    "مباشر"
                } else {
                    "آخر قياس"
                },
                10.8,
                DIM,
            );
            self.metric(vec2(83., 186.), r.millis, 10.8, WHITE, true);
            self.label(vec2(109., 186.), "ms", 9.5, DIM);
        } else {
            self.number(vec2(90., 166.), "--", 18., accent);
            self.label(
                vec2(68., 186.),
                if live {
                    "جار القياس"
                } else {
                    "اضغط للقياس"
                },
                11.,
                DIM,
            );
        }
        self.line(vec2(22., 201.), vec2(114., 201.), 1., STROKE);
        if let Some(t) = e.fps.progress(std::time::Instant::now()) {
            self.boxed(Rect(22., 200., 92. * t, 2.), 1., accent, 1.);
        }
        let saving = e.settings.saver;
        self.line(vec2(68., 212.), vec2(68., 253.), 0.85, STROKE);
        for (i, (panel, title)) in [(Panel::Performance, "الأداء"), (Panel::Graphics, "الرسومات")]
            .into_iter()
            .enumerate()
        {
            let r = Rect(13. + i as f32 * 55., 203., 55., 57.);
            self.hits.push((r, Open(panel)));
            let p = r.center() - vec2(0., 9.);
            let col = if i == 0 && saving { 0x64f7bd } else { ICE };
            if i == 0 {
                self.glyph(p, "tune", col, 0.9);
            } else {
                self.disk(p, 4.5, col);
                for j in 0..8 {
                    let dir = Vec2::from_angle(TAU * j as f32 / 8.);
                    self.line(p + dir * 7., p + dir * 9.5, 1.7, col);
                }
            }
            self.label(
                r.center() + vec2(0., 12.),
                title,
                11.6,
                if e.panel == panel { ICE } else { WHITE },
            );
        }
    }

    fn graphics(&mut self, e: &Editor, x: f32, y: f32, width: f32) {
        let left = x + 12.;
        let inner = width - 24.;
        let prefs = e.display;
        let basic = e.active_api == Api::Compatibility;
        let saving = e.settings.saver;
        let enabled = !basic && !saving;
        let fallback = prefs.api.candidates()[0] != e.active_api;
        self.label(
            vec2(x + width - 65., y + 64.),
            if fallback {
                "محرك بديل"
            } else {
                "المحرك النشط"
            },
            13.5,
            WHITE,
        );
        self.label(
            vec2(left + 36., y + 64.),
            e.active_api.name(),
            13.5,
            if fallback { 0xffbc80 } else { ICE },
        );
        let span = inner / 4.;
        for (i, api) in Api::ALL.into_iter().enumerate() {
            let r = Rect(left + (3 - i) as f32 * span, y + 77., span, 42.);
            self.hits.push((r, Driver(api)));
            self.boxed(
                r.pad(2.),
                9.,
                if prefs.api == api { BLUE } else { SOFT },
                1.,
            );
            self.label(r.center(), api.name(), 12.9, WHITE);
        }
        let right = x + width - 60.;
        self.label(
            vec2(right, y + 137.),
            "جودة الظلال",
            13.5,
            if enabled { WHITE } else { DIM },
        );
        if basic || saving {
            self.label(
                vec2(left + 56., y + 137.),
                if basic {
                    "وضع التوافق"
                } else {
                    "توفير الطاقة مفعّل"
                },
                11.8,
                0xffbc80,
            );
        } else {
            self.metric(
                vec2(left + 30., y + 137.),
                prefs.resolution(false).into(),
                13.,
                ICE,
                false,
            );
        }
        self.label(
            vec2(right, y + 209.),
            "إضاءة المشهد",
            13.5,
            if basic { DIM } else { WHITE },
        );
        let span = inner / 3.;
        for (names, selected, choice, row, available) in [
            (
                ["خفيفة", "متوازنة", "عالية"],
                prefs.quality,
                Quality as fn(u8) -> Action,
                150.,
                enabled,
            ),
            (
                ["استوديو", "غروب", "باردة"],
                prefs.lighting,
                Lighting,
                222.,
                !basic,
            ),
        ] {
            for (i, name) in names.into_iter().enumerate() {
                let r = Rect(left + (2 - i) as f32 * span, y + row, span, 42.);
                if available {
                    self.hits.push((r, choice(i as u8)));
                }
                self.boxed(
                    r.pad(2.),
                    9.,
                    if available && selected == i as u8 {
                        BLUE
                    } else {
                        SOFT
                    },
                    1.,
                );
                self.label(r.center(), name, 13.5, if available { WHITE } else { DIM });
            }
        }
        self.line(
            vec2(left, y + 277.),
            vec2(left + inner, y + 277.),
            1.,
            STROKE,
        );
        for (i, (label, action, on, available)) in [
            ("الظلال", ToggleShadows, e.settings.cast_shadows(), !saving),
            (
                "الانعكاسات",
                ToggleReflection,
                prefs.reflections && enabled,
                enabled,
            ),
        ]
        .into_iter()
        .enumerate()
        {
            let span = inner / 2.;
            let r = Rect(left + (1 - i) as f32 * span, y + 283., span, 46.);
            if available {
                self.hits.push((r, action));
            }
            let cy = r.center().y;
            self.label(
                vec2(r.0 + span - 46., cy),
                label,
                13.4,
                if available { WHITE } else { DIM },
            );
            self.boxed(
                Rect(r.0 + 6., cy - 11., 42., 22.),
                11.,
                if on { BLUE } else { STROKE },
                1.,
            );
            self.disk(
                vec2(r.0 + if on { 17. } else { 37. }, cy),
                8.,
                if available { WHITE } else { DIM },
            );
        }
    }

    fn performance(&mut self, e: &Editor, x: f32, y: f32, width: f32) {
        let mid = x + width * 0.5;
        let prefs = e.settings;
        let left = x + 16.;
        let inner = width - 32.;
        self.label(vec2(x + width - 66., y + 64.), "حد الإطارات", 14., WHITE);
        self.label(vec2(x + 41., y + 64.), "FPS", 11., ICE);
        for (i, limit) in LIMITS.into_iter().enumerate() {
            let span = inner / 5.;
            let r = Rect(left + (4 - i) as f32 * span, y + 77., span, 43.);
            let on = prefs.active_limit() == limit;
            let disabled = prefs.saver;
            if !disabled {
                self.hits.push((r, Limit(limit)));
            }
            self.boxed(r.pad(2.), 9., if on && !disabled { BLUE } else { SOFT }, 1.);
            let c = if disabled {
                if on {
                    0x65ecbc
                } else {
                    0x8292a8
                }
            } else {
                WHITE
            };
            if limit == 0 {
                self.label(r.center(), "تلقائي", 13.5, c)
            } else {
                self.metric(r.center(), limit.into(), 14., c, false)
            }
        }
        for (i, (name, on, action)) in [
            ("توفير الطاقة", prefs.saver, TogglePower),
            ("ظلال المجسمات", prefs.cast_shadows(), ToggleShadows),
        ]
        .into_iter()
        .enumerate()
        {
            let r = Rect(left, y + 123. + i as f32 * 42., inner, 42.);
            let locked = i == 1 && prefs.saver;
            if !locked {
                self.hits.push((r, action));
            }
            let cy = r.center().y;
            self.label(
                vec2(x + width - 77., cy),
                name,
                14.,
                if locked { DIM } else { WHITE },
            );
            self.boxed(
                Rect(left + 6., cy - 11., 42., 22.),
                11.,
                if on { BLUE } else { STROKE },
                1.,
            );
            self.disk(
                vec2(left + if on { 17. } else { 37. }, cy),
                8.,
                if locked { DIM } else { WHITE },
            );
        }
        self.label(
            vec2(mid, y + 218.),
            if prefs.saver {
                "٣٠ إطارًا في الثانية بدون ظلال"
            } else {
                "يتحدد المعدل الفعلي حسب الشاشة والجهاز"
            },
            11.6,
            if prefs.saver { 0x65ecbc } else { DIM },
        );
        self.line(
            vec2(left, y + 235.),
            vec2(left + inner, y + 235.),
            1.,
            STROKE,
        );
        let measuring = e.fps.progress(std::time::Instant::now()).is_some();
        if let Some(r) = e.fps.result() {
            self.label(
                vec2(x + width - 76., y + 256.),
                "متوسط آخر اختبار",
                12.5,
                DIM,
            );
            self.metric(vec2(left + 26., y + 256.), r.fps, 14., ICE, true);
            self.label(vec2(left + 60., y + 256.), "FPS", 10., WHITE);
            self.metric(vec2(left + 116., y + 256.), r.millis, 14., ICE, true);
            self.label(vec2(left + 146., y + 256.), "ms", 10., WHITE);
        } else if !measuring {
            self.label(
                vec2(mid, y + 256.),
                "اضغط لبدء اختبار مدته ١٠ ثوانٍ",
                12.,
                DIM,
            );
        } else {
            self.label(vec2(mid, y + 256.), "جار القياس", 12., ICE);
        }
        self.btn(
            Rect(left, y + 271., inner, 44.),
            Measure,
            if measuring {
                "إيقاف الاختبار"
            } else {
                "اختبار ١٠ ثوانٍ"
            },
            true,
        );
    }

    fn compass(&mut self, e: &Editor) {
        // View compass and camera reset.
        let c = vec2(49., 110.);
        self.hits.push((Rect(12., 72., 74., 74.), ResetView));
        let (right, up, _) = e.scene.camera.basis();
        for (i, v) in [Vec3::X, Vec3::Y, Vec3::Z].into_iter().enumerate() {
            let end = c + vec2(v.dot(right), -v.dot(up)) * 29.;
            self.line(c, end, 1.4, AXIS[i]);
            self.disk(end, 8., AXIS[i]);
            self.label(end, ["X", "Y", "Z"][i], 10., PANEL);
        }
        self.disk(c, 3., WHITE);
    }
    fn editor_controls(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let center = w / 2.;
        let scene = &e.scene;
        let active = scene.active();
        // Always draw scene handles under chrome, and only while editing transforms.
        if let Some(n) = active.filter(|n| {
            n.visible
                && matches!(e.tool, Tool::Move | Tool::Scale | Tool::Rotate)
                && e.play.is_none()
        }) {
            let cam = scene.camera;
            if let Some(start) = cam.project(self.size, n.pose.pos) {
                let (r, u, _) = cam.basis();
                for (i, d) in [Vec3::X, Vec3::Y, Vec3::Z].into_iter().enumerate() {
                    let end = start + vec2(r.dot(d), -u.dot(d)) * 75.;
                    self.line(start, end, 2., AXIS[i]);
                    self.disk(end, if e.axis == i { 6. } else { 4. }, AXIS[i]);
                    // Handles are behind toolbars and modal hit regions. A foreshortened
                    // axis must not consume a free drag at the object's centre.
                    let radius = (end.distance(start) * 0.48).min(14.);
                    if radius > 1. {
                        let left = (end.x - radius).max(0.);
                        let top = (end.y - radius).max(0.);
                        let width = (end.x + radius).min(w) - left;
                        let height = (end.y + radius).min(h) - top;
                        if width > 0. && height > 0. {
                            self.hits.push((Rect(left, top, width, height), Handle(i)));
                        }
                    }
                }
                self.disk(start, 3., WHITE);
            }
        }
        self.panel(Rect(12., 10., 178., 50.));
        self.icon_btn(Rect(13., 11., 44., 48.), Home, "house", ICE);
        self.icon_btn(
            Rect(57., 11., 44., 48.),
            Open(Panel::Projects),
            "folder",
            WHITE,
        );
        self.line(vec2(102., 21.), vec2(102., 49.), 1., STROKE);
        self.icon_btn(
            Rect(104., 12., 42., 46.),
            Undo,
            "undo",
            if e.undo.is_empty() { 0x55677e } else { WHITE },
        );
        self.icon_btn(
            Rect(146., 12., 42., 46.),
            Redo,
            "redo",
            if e.redo.is_empty() { 0x55677e } else { WHITE },
        );
        if e.tool == Tool::Sculpt && e.play.is_none() && active.is_some() {
            self.sculpt_controls(e);
            return;
        }
        let tw = ((w - 416.) / 5.).clamp(58., 70.);
        let l = center - tw * 2.5 - 5.;
        self.panel(Rect(l, 8., tw * 5. + 10., 56.));
        for (i, (tool, icon, name)) in [
            (Tool::Orbit, "orbit", "مدار"),
            (Tool::Move, "move", "تحريك"),
            (Tool::Rotate, "rotate", "تدوير"),
            (Tool::Scale, "scale", "تحجيم"),
            (Tool::Sculpt, "sculpt", "نحت"),
        ]
        .into_iter()
        .enumerate()
        {
            self.tile(
                Rect(l + 5. + tw * i as f32, 11., tw, 50.),
                Use(tool),
                icon,
                name,
                tool == e.tool,
            );
        }
        self.panel(Rect(w - 153., 10., 141., 50.));
        self.icon_btn(Rect(w - 153., 10., 47., 50.), Save, "save", WHITE);
        let add = Rect(w - 106., 14., 90., 42.);
        self.gradient(add, 10., 0x65eced, 0x52c6ff, true);
        self.glyph(vec2(w - 37., 35.), "add", 0x0b1725, 0.88);
        self.label(vec2(w - 72., 35.), "إضافة", 15., 0x0b1725);
        self.hits.push((add, Open(Panel::Add)));

        let x = w - 78.;
        let y = (h - 220.) / 2.;
        self.panel(Rect(x, y, 66., 220.));
        for (i, (action, icon, label, on)) in [
            (Open(Panel::Layers), "layers", "العناصر", false),
            (Open(Panel::Palette), "color", "الخامة", false),
            (
                if e.play.is_some() {
                    Play
                } else {
                    Open(Panel::Motion)
                },
                if e.play.is_some() { "stop" } else { "play" },
                if e.play.is_some() {
                    "إيقاف"
                } else {
                    "التحريك"
                },
                e.play.is_some(),
            ),
            (ToggleGrid, "grid", "الشبكة", e.grid),
        ]
        .into_iter()
        .enumerate()
        {
            self.tile(
                Rect(x + 4., y + 4. + 53. * i as f32, 58., 53.),
                action,
                icon,
                label,
                on,
            );
        }
        self.compass(e);
        self.fps_badge(e);
        self.panel(Rect(12., h - 62., 102., 51.));
        self.icon_btn(Rect(14., h - 61., 48., 49.), Fullscreen, "full", WHITE);
        self.line(vec2(63., h - 49.), vec2(63., h - 24.), 1., STROKE);
        self.icon_btn(Rect(64., h - 61., 48., 49.), Focus, "focus", ICE);
        if e.play.is_none() {
            let edit = active.is_some();
            let span = if edit { 124. } else { 79. };
            let x = w - 12. - span;
            self.panel(Rect(x, h - 62., span, 51.));
            let sel = Rect(x + 3., h - 59., if edit { 55. } else { 73. }, 45.);
            self.hits.push((sel, ToggleGroup));
            self.label(sel.center(), "تحديد", 13., WHITE);
            if edit {
                let button = Rect(w - 76., h - 58., 60., 43.);
                self.boxed(button, 10., 0x1a414e, 1.);
                self.hits.push((button, ToggleEdit));
                self.label(button.center(), "تعديل", 13., ICE);
            }
        }
        let by = h - 63.;
        if let Some(n) = active {
            let adjust = matches!(e.tool, Tool::Move | Tool::Rotate | Tool::Scale);
            let bw = if adjust { 433. } else { 292. };
            let bx = center - bw / 2.;
            self.panel(Rect(bx, by, bw, 52.));
            self.icon_btn(Rect(bx + 2., by, 43., 52.), Delete, "delete", RED);
            self.icon_btn(Rect(bx + 46., by, 43., 52.), Copy, "copy", WHITE);
            self.line(
                vec2(bx + 91., by + 13.),
                vec2(bx + 91., by + 39.),
                1.,
                STROKE,
            );
            if adjust {
                for (i, label) in ["X", "Y", "Z", "حر"].iter().enumerate() {
                    let r = Rect(bx + 96. + i as f32 * 38., by + 6., 38., 40.);
                    self.hits.push((r, Axis(i)));
                    self.boxed(r.pad(2.), 8., if i == e.axis { BLUE } else { SOFT }, 1.);
                    self.label(
                        r.center(),
                        label,
                        14.,
                        if i < 3 && i != e.axis { AXIS[i] } else { WHITE },
                    );
                }
                self.btn(Rect(bx + 251., by + 6., 38., 40.), Step(-1), "-", false);
                self.btn(Rect(bx + 289., by + 6., 38., 40.), Step(1), "+", false);
            } else {
                let layers = Rect(bx + 95., by + 5., 94., 42.);
                self.hits.push((layers, Open(Panel::Layers)));
                self.boxed(layers, 9., SOFT, 1.);
                self.glyph(layers.center() + vec2(24., 0.), "layers", ICE, 0.8);
                self.metric(
                    layers.center() - vec2(16., 0.),
                    scene.nodes.len() as f64,
                    14.,
                    WHITE,
                    false,
                );
            }
            let tx = bx + bw - 52.;
            self.hits
                .push((Rect(tx - 47., by, 94., 52.), Open(Panel::Palette)));
            self.label(
                vec2(tx - 11., by + 26.),
                n.shape.title(),
                14.,
                if n.visible { WHITE } else { DIM },
            );
            self.disk(vec2(tx + 27., by + 26.), 10., COLORS[n.color]);
        } else {
            self.boxed(Rect(center - 107., by + 6., 214., 40.), 14., PANEL, 0.93);
            self.label(
                vec2(center, by + 26.),
                "اضغط على مجسم أو أضف واحدًا",
                14.,
                WHITE,
            );
        }
    }

    fn draw(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        if let Some(d) = &e.home {
            self.home_screen(d);
            if e.panel == Panel::Help {
                self.dialog(e);
            }
            if let Some((msg, _)) = e.message {
                let toast = Rect(w / 2. - 132., h - 56., 264., 40.);
                self.boxed(toast, 12., 0x293c57, 1.);
                self.label(toast.center(), msg, 14., WHITE);
            }
            return;
        }
        if e.fullscreen {
            let rect = Rect(12., 12., 46., 46.);
            self.panel(rect);
            self.icon_btn(rect, Fullscreen, "compact", ICE);
            return;
        }
        self.box_overlay(e);
        if e.tool == Tool::Sculpt && e.wire && e.play.is_none() && e.edit.is_none() {
            self.sculpt_wire(e);
        }
        if e.selecting_objects() {
            self.object_controls(e);
            if e.panel != Panel::Closed {
                self.dialog(e)
            }
        } else if e.edit.is_some() && e.scene.active().is_some() {
            self.edit_controls(e);
        } else if e.panel == Panel::Topology {
            self.dialog(e);
        } else if e.panel == Panel::Graphics {
            // Leave only the live preview and performance shortcuts visible.
            self.dialog(e);
            self.fps_badge(e);
        } else {
            self.editor_controls(e);
            if e.panel != Panel::Closed {
                self.dialog(e);
            }
        }
        if let Some((msg, _)) = e.message {
            let center = if matches!(e.panel, Panel::Graphics | Panel::Topology) {
                (w - 324.) / 2.
            } else {
                w / 2.
            };
            let top = if e.panel == Panel::Performance {
                h - 38.
            } else {
                70.
            };
            self.boxed(Rect(center - 117., top, 234., 36.), 14., 0x0a1321, 0.97);
            self.label(vec2(center, top + 18.), msg, 14., ICE);
        }
    }
    fn dialog(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let title = match e.panel {
            Panel::Projects => "ملف المشروع",
            Panel::Add => "إضافة مجسم",
            Panel::Layers => "العناصر",
            Panel::Palette => "الخامة",
            Panel::Motion => "لقطات الحركة",
            Panel::Help => "طريقة الاستخدام",
            Panel::Performance => "الأداء والطاقة",
            Panel::Graphics => "محرك الرسومات",
            Panel::Topology => "شبكة النحت",
            _ => return,
        };
        let wide = e.panel == Panel::Add;
        let graphics = e.panel == Panel::Graphics;
        let side = graphics
            || matches!(
                e.panel,
                Panel::Motion | Panel::Palette | Panel::Layers | Panel::Topology
            );
        let perf = e.panel == Panel::Performance;
        let width = if graphics {
            312.
        } else if perf {
            376.
        } else if wide {
            460.
        } else if side {
            258.
        } else {
            336.
        };
        let height = if graphics || e.panel == Panel::Topology {
            338.
        } else if perf {
            328.
        } else if wide {
            228.
        } else {
            279.
        };
        let x = if side {
            w - width - 12.
        } else {
            (w - width) / 2.
        };
        let y = (h - height) / 2.;
        let mid = x + width / 2.;
        self.boxed(
            Rect(0., 0., w, h),
            0.,
            0x010610,
            if graphics {
                0.
            } else if side {
                0.24
            } else {
                0.58
            },
        );
        self.hits.push((Rect(0., 0., w, h), Open(Panel::Closed)));
        self.panel(Rect(x, y, width, height));
        self.icon_btn(
            Rect(x + 3., y + 2., 44., 44.),
            Open(Panel::Closed),
            "close",
            DIM,
        );
        self.line(
            vec2(x + 12., y + 46.),
            vec2(x + width - 12., y + 46.),
            1.,
            STROKE,
        );
        self.label(vec2(mid, y + 24.), title, 17., WHITE);
        let left = x + 12.;
        let inner = width - 24.;
        match e.panel {
            Panel::Topology => self.topology(e, x, y, width),
            Panel::Performance => self.performance(e, x, y, width),
            Panel::Graphics => self.graphics(e, x, y, width),
            Panel::Add => {
                for (i, shape) in SHAPES.into_iter().enumerate() {
                    let r = Rect(
                        left + 109. * (3 - i % 4) as f32,
                        y + 54. + 81. * (i / 4) as f32,
                        109.,
                        81.,
                    );
                    self.hits.push((r, Add(shape)));
                    self.boxed(r.pad(3.), 11., SOFT, 1.);
                    let c = r.center() - vec2(0., 10.);
                    self.shape_icon(c, i);
                    self.label(r.center() + vec2(0., 20.), shape.title(), 14., WHITE);
                }
            }
            Panel::Projects => {
                let slot = (e.slot + 1).to_string();
                self.aligned(x + width - 20., y + 72., "مشروع", 16., WHITE);
                self.number(
                    vec2(x + width - 74. - slot.len() as f32 * 4.5, y + 72.),
                    &slot,
                    14.,
                    ICE,
                );
                self.label(
                    vec2(left + 79., y + 72.),
                    if e.is_unavailable() {
                        "تعذّر الفتح"
                    } else {
                        "الحفظ تلقائي على هذا الجهاز"
                    },
                    12.,
                    DIM,
                );
                for (i, (action, icon, text)) in [
                    (Browse, "folder", "مشاريعي"),
                    (Save, "save", "حفظ"),
                    (Export, "arrow", "تصدير المجسمات"),
                ]
                .into_iter()
                .enumerate()
                {
                    let r = Rect(left + 4., y + 94. + 46. * i as f32, inner - 8., 42.);
                    let enabled = i == 0 || !e.is_unavailable();
                    self.boxed(r, 10., if i == 0 { 0x184251 } else { SOFT }, 1.);
                    if enabled {
                        self.hits.push((r, action));
                    }
                    self.glyph(
                        vec2(r.0 + r.2 - 22., r.center().y),
                        icon,
                        if enabled { ICE } else { DIM },
                        0.86,
                    );
                    self.aligned(
                        r.0 + r.2 - 45.,
                        r.center().y,
                        text,
                        14.,
                        if enabled { WHITE } else { DIM },
                    );
                    if i == 2 {
                        self.label(vec2(r.0 + 27., r.center().y), "OBJ", 11., ICE);
                    }
                }
                self.hits
                    .push((Rect(left, y + 232., inner, 43.), Open(Panel::Help)));
                self.label(vec2(mid, y + 251.), "طريقة الاستخدام", 14., ICE);
            }
            Panel::Layers => {
                let start = e.page * 4;
                if e.scene.nodes.is_empty() {
                    self.label(vec2(mid, y + 134.), "ابدأ بمشهد فارغ", 14., DIM)
                }
                for (i, node) in e.scene.nodes.iter().enumerate().skip(start).take(4) {
                    let r = Rect(left, y + 52. + 43. * (i - start) as f32, inner, 43.);
                    let on = e.outline(i).is_some();
                    self.boxed(
                        r.pad(1.5),
                        8.,
                        if on && e.scene.selected != Some(i) {
                            0x855725
                        } else if on {
                            BLUE
                        } else {
                            SOFT
                        },
                        1.,
                    );
                    self.hits.push((r, Select(i)));
                    self.icon_btn(
                        Rect(left, r.1, 44., 43.),
                        Visibility(i),
                        "eye",
                        if node.visible { WHITE } else { 0x5e7086 },
                    );
                    if !node.visible {
                        self.line(
                            vec2(left + 13., r.1 + 12.),
                            vec2(left + 31., r.1 + 31.),
                            1.8,
                            RED,
                        )
                    }
                    self.label(
                        vec2(left + 153., r.center().y),
                        node.shape.title(),
                        13.,
                        WHITE,
                    );
                    self.number(
                        vec2(left + 80., r.center().y),
                        &(i + 1).to_string(),
                        13.,
                        WHITE,
                    );
                    self.disk(vec2(left + 211., r.center().y), 9., COLORS[node.color]);
                }
                self.icon_btn(
                    Rect(left, y + 226., 46., 48.),
                    Page(-1),
                    "left",
                    if e.page == 0 { STROKE } else { WHITE },
                );
                self.icon_btn(
                    Rect(left + inner - 46., y + 226., 46., 48.),
                    Page(1),
                    "right",
                    if start + 4 >= e.scene.nodes.len() {
                        STROKE
                    } else {
                        WHITE
                    },
                );
                self.btn(
                    Rect(mid - 54., y + 229., 108., 42.),
                    Open(Panel::Add),
                    "إضافة",
                    true,
                );
            }
            Panel::Help => {
                for (i, s) in [
                    "اضغط على مجسم لتحديده",
                    "اسحب في الفراغ لتدوير الكاميرا",
                    "قرّب بإصبعين أو اسحبهما لنقل المشهد",
                    "اختر أداة ثم اسحب فوق المجسم",
                ]
                .iter()
                .enumerate()
                {
                    self.label(vec2(mid, y + 76. + 40. * i as f32), s, 15., WHITE);
                }
                self.btn(
                    Rect(left, y + 221., inner, 45.),
                    Open(Panel::Closed),
                    "إغلاق",
                    true,
                );
            }
            Panel::Palette | Panel::Motion if e.scene.active().is_none() => {
                self.label(vec2(mid, y + 139.), "اختر مجسمًا أولًا", 16., DIM);
                self.btn(
                    Rect(left, y + 219., inner, 45.),
                    Open(Panel::Layers),
                    "العناصر",
                    true,
                );
            }
            Panel::Palette => {
                let n = e.scene.active().unwrap();
                for (i, c) in COLORS.into_iter().enumerate() {
                    let r = Rect(
                        left + (i % 4) as f32 * 58.5,
                        y + 50. + 41. * (i / 4) as f32,
                        58.5,
                        41.,
                    );
                    self.hits.push((r, Palette(i)));
                    if n.color == i {
                        self.disk(r.center(), 19., WHITE);
                        self.disk(r.center(), 17., PANEL);
                    }
                    self.disk(r.center(), 14.5, c);
                    if n.color == i {
                        self.glyph(r.center(), "tick", if i >= 9 { WHITE } else { PANEL }, 0.8)
                    }
                }
                self.btn(
                    Rect(left, y + 178., inner / 2., 42.),
                    if n.gloss { Nothing } else { Gloss },
                    "لامع",
                    n.gloss,
                );
                self.btn(
                    Rect(mid, y + 178., inner / 2., 42.),
                    if n.gloss { Gloss } else { Nothing },
                    "مطفي",
                    !n.gloss,
                );
                self.btn(
                    Rect(left, y + 224., inner, 42.),
                    Rest,
                    "تثبيت على الأرض",
                    false,
                );
            }
            Panel::Motion => {
                let n = e.scene.active().unwrap();
                for i in 0..2 {
                    let y = y + 55. + 53. * i as f32;
                    let on = n.keys[i].is_some();
                    self.btn(
                        Rect(left, y, 90., 48.),
                        if on { Go(i) } else { Nothing },
                        ["البداية", "النهاية"][i],
                        on,
                    );
                    self.btn(
                        Rect(left + 93., y, inner - 93., 48.),
                        Key(i),
                        ["تسجيل البداية", "تسجيل النهاية"][i],
                        false,
                    );
                }
                self.btn(Rect(left, y + 166., inner, 48.), Play, "تشغيل", true);
                self.btn(
                    Rect(left, y + 218., inner, 48.),
                    ClearKeys,
                    "مسح الحركة",
                    false,
                );
            }
            _ => {}
        }
    }
    fn shape_icon(&mut self, p: Vec2, i: usize) {
        let line = |s: &mut Self, a: Vec2, b: Vec2| s.line(p + a, p + b, 1.5, ICE);
        let oval = |s: &mut Self, x: f32, y: f32, r: f32| {
            for j in 0..32 {
                let pt = |t: f32| vec2(x, y) * Vec2::from_angle(TAU * t / 32.) + vec2(0., r);
                line(s, pt(j as f32), pt((j + 1) as f32));
            }
        };
        let poly = |s: &mut Self, v: &[(f32, f32)]| {
            for w in v.windows(2) {
                line(s, vec2(w[0].0, w[0].1), vec2(w[1].0, w[1].1))
            }
        };
        match i {
            0 => {
                poly(
                    self,
                    &[
                        (0., -16.),
                        (14., -9.),
                        (14., 8.),
                        (0., 16.),
                        (-14., 8.),
                        (-14., -9.),
                        (0., -16.),
                    ],
                );
                poly(self, &[(-14., -9.), (0., -1.), (14., -9.)]);
                line(self, vec2(0., -1.), vec2(0., 16.));
            }
            1 => {
                oval(self, 15., 15., 0.);
                oval(self, 7., 15., 0.);
                oval(self, 15., 5., 0.);
            }
            2 => {
                oval(self, 12., 5., -10.);
                oval(self, 12., 5., 10.);
                for x in [-12., 12.] {
                    line(self, vec2(x, -10.), vec2(x, 10.))
                }
            }
            3 => {
                oval(self, 14., 5., 10.);
                poly(self, &[(-14., 10.), (0., -16.), (14., 10.)]);
            }
            4 => {
                oval(self, 18., 11., 0.);
                oval(self, 10., 4., 0.)
            }
            5 => poly(
                self,
                &[(-18., 0.), (-1., -9.), (18., 0.), (1., 10.), (-18., 0.)],
            ),
            6 => {
                poly(
                    self,
                    &[(-16., 9.), (0., -16.), (16., 9.), (-3., 15.), (-16., 9.)],
                );
                line(self, vec2(-3., 15.), vec2(0., -16.));
            }
            _ => {
                self.boxed(Rect(p.x - 9., p.y - 16., 18., 32.), 9., ICE, 1.);
                self.boxed(Rect(p.x - 7., p.y - 14., 14., 28.), 7., SOFT, 1.);
            }
        }
    }
}
