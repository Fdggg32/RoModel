use super::*;
use crate::{
    editor::home::Dashboard,
    preview::{color, rgb, Thumbnail},
    templates::Template,
};
const INK: u32 = 0x090f1b;
const PALE: u32 = 0xb8cbe2;
const MINT: u32 = 0x56e3ff;
const CARDS: [[u32; 2]; 3] = [
    [0x45376d, 0x1c203e],
    [0x13494c, 0x112431],
    [0x583140, 0x251e32],
];
impl Ui<'_> {
    pub(super) fn gradient(&mut self, r: Rect, radius: f32, from: u32, to: u32, across: bool) {
        let start = self.vertices.len();
        self.boxed(r, radius, from, 1.);
        for v in &mut self.vertices[start..] {
            let t = if across {
                (v.pos[0] - r.0) / r.2
            } else {
                (v.pos[1] - r.1) / r.3
            };
            v.color = color(rgb(from).lerp(rgb(to), t.clamp(0., 1.)));
        }
    }
    pub(super) fn aligned(&mut self, right: f32, y: f32, text: &str, height: f32, c: u32) {
        let w = self.atlas.labels[text].size.x * height / 40.;
        self.label(vec2(right - w * 0.5, y), text, height, c);
    }
    fn brand(&mut self, x: f32, y: f32) {
        let p = |u: f32, v: f32| vec2(x + u, y + v);
        let mut face = |a, b, c, t| self.tri(a, b, c, tint(t, 1.));
        let (top, mid, left, right, low) = (
            p(0., -11.),
            p(0., 3.),
            p(-13., -4.),
            p(13., -4.),
            p(0., 16.),
        );
        face(top, left, mid, 0xe5f6ff);
        face(top, mid, right, 0xf8fcff);
        face(mid, left, p(-13., 9.), 0x177acc);
        face(mid, p(-13., 9.), low, 0x177acc);
        face(mid, right, p(13., 9.), 0x2656b0);
        face(mid, p(13., 9.), low, 0x2656b0);
        face(mid, p(-9., -1.8), low, 0x65f1ff);
        face(mid, p(9., -1.8), low, 0x0ccefa);
        self.line(p(-14., -8.), p(0., -16.), 2.45, WHITE);
        self.line(p(0., -16.), p(14., -8.), 2.45, WHITE);
        self.label(p(54., 0.), "VORIX", 18., WHITE);
        self.label(p(104., 1.), "RUST", 12., ICE);
    }
    fn render_card(&mut self, art: &Thumbnail, rect: Rect) {
        let scale = (rect.2 / art.size.x).min(rect.3 / art.size.y);
        let pos = rect.center();
        self.vertices.reserve(art.facets.len() * 3);
        for f in &art.facets {
            for j in 0..3 {
                self.vertices.push(UiVertex {
                    pos: (pos + f.p[j] * scale).to_array(),
                    uv: SOLID,
                    color: f.colors[j],
                });
            }
        }
    }
    fn cover(&mut self, r: Rect, has_project: bool) {
        let Rect(x, y, w, h) = r;
        self.boxed(r, 17., 0x2d4e76, 1.);
        self.gradient(r.pad(0.85), 16., 0x113863, 0x151f3e, true);
        let c = vec2(x + w * 0.264, y + h * 0.5);
        let rx = (w * 0.23).min(h * 1.47);
        for i in 0..7 {
            let t = 1. - i as f32 * 0.115;
            self.boxed(
                Rect(c.x - rx * t, c.y - h * 0.47 * t, 2. * rx * t, h * 0.94 * t),
                h * t,
                0x1965c4,
                0.076,
            );
        }
        for i in 0..=12 {
            let k = i as f32 - 6.;
            self.line(
                c + vec2(k * rx / 7., h * 0.425),
                c + vec2(k * rx / 8., -h * 0.425),
                0.56,
                0x255587,
            );
        }
        for i in -3..=3 {
            let t = i as f32 / 3.;
            let z = rx * (0.81 + t * 0.055);
            let v = c + vec2(0., h * 0.112 * t);
            self.line(v - vec2(z, 0.), v + vec2(z, 0.), 0.53, 0x255587);
        }
        let tilt = Vec2::from_angle(-0.21);
        for j in 0..2 {
            let ellipse = |i: usize| {
                let (s, u) = (TAU * i as f32 / 96.).sin_cos();
                c + tilt * rx * u * (1. - j as f32 * 0.11)
                    + tilt.perp() * h * s * (0.22 + j as f32 * 0.08)
            };
            for i in 0..96 {
                self.line(
                    ellipse(i),
                    ellipse(i + 1),
                    0.72,
                    if j == 0 { 0x427dae } else { 0x35699e },
                );
            }
            self.disk(
                ellipse(if j == 0 { 90 } else { 42 }),
                2.45,
                if j == 0 { 0x91a7ff } else { MINT },
            );
        }
        static KNOT: OnceLock<Thumbnail> = OnceLock::new();
        self.render_card(
            KNOT.get_or_init(Thumbnail::knot),
            Rect(c.x - rx * 0.91, c.y - h * 0.465, rx * 1.82, h * 0.93),
        );
        let right = x + w - 26.;
        let cy = y + h * 0.5;
        self.aligned(right, cy - 39., "ابدأ التصميم", 27., WHITE);
        self.aligned(
            right,
            cy - 5.,
            if has_project {
                "أنشئ مشهدًا فارغًا أو تابع آخر مشروع"
            } else {
                "أنشئ مشهدًا فارغًا أو ابدأ من قالب"
            },
            14.,
            PALE,
        );
    }
    fn new_button(&mut self, r: Rect) {
        self.gradient(r, 10., 0x65eced, 0x52c6ff, true);
        self.glyph(r.center() + vec2(40., 0.), "add", INK, 0.85);
        self.label(r.center() - vec2(11., 0.), "مشروع جديد", 14., INK);
        self.hits.push((r, Create(Template::Empty)));
    }
    pub(super) fn home_screen(&mut self, d: &Dashboard) {
        let (w, h) = (self.size.x, self.size.y);
        let margin = (w * 0.032).clamp(21., 40.);
        let inner = w - 2. * margin;
        let right = w - margin;
        let all = Rect(0., 0., w, h);
        self.hits.push((all, Nothing));
        self.gradient(all, 0., 0x0d1524, INK, false);
        self.brand(margin + 14., 26.);
        for (i, (action, icon, text, on)) in [
            (Home, "house", "الرئيسية", !d.library),
            (Browse, "folder", "مشاريعي", d.library),
            (Open(Panel::Help), "question", "المساعدة", false),
        ]
        .into_iter()
        .enumerate()
        {
            let r = Rect(right - 96. - i as f32 * 107., 3., 96., 44.);
            self.hits.push((r, action));
            let tint = if on { MINT } else { PALE };
            self.glyph(r.center() + vec2(32., 0.), icon, tint, 0.86);
            self.label(r.center() - vec2(11., 0.), text, 14., tint);
            if on {
                self.boxed(Rect(r.0 + 5., 44., 86., 2.5), 1.25, MINT, 1.);
            }
        }
        if d.library {
            self.project_list(d, margin, inner);
            return;
        }
        let height = (h * 0.389).clamp(142., 218.);
        let hero = Rect(margin, 55., inner, height);
        let resume = d.ids.first().copied();
        self.cover(hero, resume.is_some());
        let by = hero.center().y + 15.;
        self.new_button(Rect(right - 156., by, 130., 42.));
        let secondary = Rect(right - 294., by, 128., 42.);
        self.boxed(secondary, 10., 0x4e6688, 1.);
        self.boxed(secondary.pad(1.), 9., 0x1b3050, 1.);
        self.glyph(secondary.center() + vec2(44., 0.), "play", MINT, 0.73);
        self.label(
            secondary.center() - vec2(9., 0.),
            if resume.is_some() {
                "متابعة المشروع"
            } else {
                "فتح المثال"
            },
            13.,
            WHITE,
        );
        self.hits.push((
            secondary,
            resume.map(Project).unwrap_or(Create(Template::Example)),
        ));
        let cy = hero.1 + height + 20.;
        self.aligned(right, cy, "قوالب جاهزة", 16., WHITE);
        let note = "تُحفظ التعديلات في مشروع مستقل";
        self.label(
            vec2(margin + self.atlas.labels[note].size.x * 0.15, cy),
            note,
            12.,
            DIM,
        );
        let top = cy + 18.;
        let cw = (inner - 24.) / 3.;
        static ART: [OnceLock<Thumbnail>; 3] = [const { OnceLock::new() }; 3];
        for (i, t) in Template::CARDS.into_iter().enumerate() {
            let r = Rect(right - (cw + 12.) * i as f32 - cw, top, cw, h - top - 14.);
            let art = ART[i].get_or_init(|| Thumbnail::from_scene(&t.scene()));
            self.hits.push((r, Create(t)));
            self.card_base(r, i);
            let image = Rect(r.0 + 6., r.1 + 5., cw - 12., r.3 - 39.);
            self.shadow(image);
            self.render_card(art, image);
            let fy = r.1 + r.3 - 17.;
            self.aligned(r.0 + cw - 13., fy, t.title(), 14., WHITE);
            self.glyph(vec2(r.0 + 21., fy), "arrow", PALE, 0.84);
        }
    }
    fn shadow(&mut self, r: Rect) {
        for i in 0..5 {
            let width = r.2 * (0.51 - 0.055 * i as f32);
            let height = r.3 * (0.076 - 0.009 * i as f32);
            let c = vec2(r.center().x, r.1 + r.3 - height * 0.3);
            self.boxed(
                Rect(c.x - width * 0.5, c.y - height * 0.5, width, height),
                height,
                0x020b15,
                0.17,
            );
        }
    }
    fn card_base(&mut self, r: Rect, id: usize) {
        let [a, b] = CARDS[id];
        self.boxed(r, 13., 0x36465e, 1.);
        self.gradient(r.pad(0.85), 12.2, a, b, true);
        let bar = Rect(r.0 + 0.85, r.1 + r.3 - 33., r.2 - 1.7, 32.15);
        self.boxed(bar, 12., 0x152031, 1.);
        self.boxed(Rect(bar.0, bar.1, bar.2, 14.), 0., 0x152031, 1.);
    }
    fn project_list(&mut self, d: &Dashboard, margin: f32, inner: f32) {
        let h = self.size.y;
        let right = margin + inner;
        self.aligned(right, 87., "مشاريعي", 22., WHITE);
        self.new_button(Rect(margin, 65., 130., 42.));
        if d.ids.is_empty() {
            let c = self.size * 0.5 + vec2(0., 13.);
            self.glyph(c - vec2(0., 36.), "folder", MINT, 2.);
            self.label(c + vec2(0., 5.), "لا توجد مشاريع بعد", 19., WHITE);
            self.btn(
                Rect(c.x - 80., c.y + 32., 160., 44.),
                Home,
                "قوالب جاهزة",
                false,
            );
            return;
        }
        let cw = (inner - 24.) / 3.;
        for (i, &slot) in d.slots().iter().enumerate() {
            let r = Rect(right - (cw + 12.) * i as f32 - cw, 121., cw, h - 194.);
            self.hits.push((r, Project(slot)));
            self.card_base(r, i);
            let image = Rect(r.0 + 12., r.1 + 12., cw - 24., r.3 - 72.);
            let at = vec2(r.center().x, r.1 + r.3 - 46.);
            match d.cards.as_ref().map(|rows| rows[i].as_ref()) {
                Some(Some(art)) => {
                    if !art.facets.is_empty() {
                        self.shadow(image);
                        self.render_card(art, image);
                    } else if art.visible > 0 {
                        self.shape_icon(image.center() - vec2(0., 11.), 0);
                        self.label(image.center() + vec2(27., 22.), "المثلثات", 12., DIM);
                        self.metric(
                            image.center() + vec2(-27., 22.),
                            art.triangles as f64,
                            13.,
                            WHITE,
                            false,
                        );
                    } else {
                        self.label(
                            image.center(),
                            if art.objects == 0 {
                                "مشهد فارغ"
                            } else {
                                "المجسمات مخفية"
                            },
                            15.,
                            PALE,
                        );
                    }
                    self.label(at + vec2(10., 0.), "المجسمات", 12., PALE);
                    self.metric(at - vec2(29., 0.), art.objects as f64, 13., WHITE, false);
                }
                Some(None) => self.label(image.center(), "تعذّر عرض المعاينة", 13., PALE),
                None => self.glyph(image.center(), "folder", PALE, 1.5),
            }
            let fy = r.1 + r.3 - 16.;
            let name = "مشروع";
            self.aligned(r.0 + cw - 11., fy, name, 14., WHITE);
            let num = (slot + 1).to_string();
            let tx = r.0 + cw - 17. - self.atlas.labels[name].size.x * 0.35 - num.len() as f32 * 4.;
            self.number(vec2(tx, fy), &num, 13., WHITE);
            self.glyph(vec2(r.0 + 21., fy), "arrow", ICE, 0.84);
            if d.ids.first() == Some(&slot) && num.len() < 5 {
                self.label(vec2(r.0 + 68., fy), "آخر مشروع", 11., MINT);
            }
        }
        let mid = self.size.x * 0.5;
        let y = h - 38.;
        if d.pages() == 1 {
            self.label(vec2(mid, y), "الحفظ تلقائي على هذا الجهاز", 13., DIM);
        } else {
            for (dir, icon, enabled) in [
                (-1, "right", d.page > 0),
                (1, "left", d.page + 1 < d.pages()),
            ] {
                let r = Rect(mid - 22. - dir as f32 * 81., y - 22., 44., 44.);
                if enabled {
                    self.hits.push((r, ProjectPage(dir)));
                }
                self.boxed(r, 11., if enabled { SOFT } else { PANEL }, 1.);
                self.glyph(r.center(), icon, if enabled { ICE } else { STROKE }, 1.);
            }
            self.number(
                vec2(mid, y),
                &format!("{}/{}", d.page + 1, d.pages()),
                14.,
                WHITE,
            );
        }
    }
}
