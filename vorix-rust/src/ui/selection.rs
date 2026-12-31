use super::*;
use crate::{editor::PickTool, model::Boolean};
const GOLD: u32 = 0xffbf5b;
impl Ui<'_> {
    pub(super) fn box_overlay(&mut self, e: &Editor) {
        if let Some((lo, hi)) = e.marquee() {
            let a = vec2(hi.x, lo.y);
            let b = vec2(lo.x, hi.y);
            self.tri(lo, a, hi, tint(ICE, 0.16));
            self.tri(lo, hi, b, tint(ICE, 0.16));
            for (p, q) in [(lo, a), (a, hi), (hi, b), (b, lo)] {
                self.line(p, q, 1.3, ICE);
            }
        }
    }
    fn venn(&mut self, c: Vec2, op: Boolean, enabled: bool) {
        let ink = if enabled { ICE } else { DIM };
        let (l, r) = (c - vec2(4., 0.), c + vec2(4., 0.));
        for center in [l, r] {
            let mut last = center + vec2(8., 0.);
            for k in 1..=24 {
                let p = center + Vec2::from_angle(TAU * k as f32 / 24.) * 8.;
                self.line(last, p, 1.1, ink);
                last = p;
            }
        }
        for y in -7..=7 {
            let d = (64. - (y * y) as f32).sqrt();
            let (left, right) = match op {
                Boolean::Union => (-4. - d, 4. + d),
                Boolean::Subtract => (-4. - d, (4. - d).min(-4. + d)),
                Boolean::Intersect => (4. - d, -4. + d),
            };
            if left < right {
                self.line(c + vec2(left, y as f32), c + vec2(right, y as f32), 1., ink);
            }
        }
    }
    pub(super) fn object_controls(&mut self, e: &Editor) {
        let (w, h) = (self.size.x, self.size.y);
        let cx = w * 0.5;
        let ids = e.selected_objects();
        self.history_buttons(e);
        self.panel(Rect(cx - 145., 8., 290., 54.));
        for (i, (tool, label)) in [
            (PickTool::Add, "متعدد"),
            (PickTool::Box, "مستطيل"),
            (PickTool::Move, "تحريك"),
        ]
        .into_iter()
        .enumerate()
        {
            let r = Rect(cx - 141. + 94. * i as f32, 12., 94., 46.);
            self.btn(r, Pick(tool), label, e.pick_tool == tool);
        }
        self.panel(Rect(w - 158., 10., 146., 50.));
        self.btn(Rect(w - 84., 13., 69., 44.), ToggleGroup, "تم", true);
        self.label(vec2(w - 121., 35.), "تحديد", 15., ICE);
        if e.message.is_none() {
            let msg = match e.pick_tool {
                _ if e.calculating() => "الحساب جارٍ",
                PickTool::Box => "اسحب لتحديد المجسمات",
                PickTool::Move => "اسحب لتحريك التحديد",
                _ if ids.len() == 2 => "الطرح يحفر الأزرق بالذهبي",
                _ if ids.len() > 2 => "حدّد مجسمين فقط",
                _ => "المس مجسمًا لإضافته",
            };
            self.boxed(Rect(cx - 111., 69., 222., 28.), 12., PANEL, 0.95);
            self.label(vec2(cx, 83.), msg, 13., WHITE);
        }
        let left = (h - 186.) * 0.5;
        self.panel(Rect(12., left, 104., 186.));
        for (i, (act, label)) in [
            (Open(Panel::Layers), "العناصر"),
            (Swap, "تبديل"),
            (CenterPair, "توسيط"),
            (ClearSelection, "إلغاء التحديد"),
        ]
        .into_iter()
        .enumerate()
        {
            self.btn(
                Rect(16., left + 5. + 44. * i as f32, 96., 44.),
                act,
                label,
                false,
            );
        }
        let top = (h - 166.) * 0.5;
        self.panel(Rect(w - 126., top, 114., 166.));
        for (i, (op, name)) in [
            (Boolean::Union, "دمج"),
            (Boolean::Subtract, "طرح"),
            (Boolean::Intersect, "تقاطع"),
        ]
        .into_iter()
        .enumerate()
        {
            let r = Rect(w - 122., top + 5. + i as f32 * 52., 106., 52.);
            self.hits.push((r, Combine(op)));
            self.boxed(
                r.pad(2.),
                10.,
                if ids.len() == 2 { 0x203e68 } else { SOFT },
                1.,
            );
            self.venn(r.center() - vec2(27., 0.), op, ids.len() == 2);
            self.label(
                r.center() + vec2(17., 0.),
                name,
                15.,
                if ids.len() == 2 { WHITE } else { DIM },
            );
        }
        self.axis_strip(e);
        self.panel(Rect(12., h - 57., 128., 45.));
        for (i, (&letter, color)) in [(&"A", ICE), (&"B", GOLD)].into_iter().enumerate() {
            let p = vec2(30. + 61. * i as f32, h - 34.);
            self.label(p, letter, 14., color);
            if let Some(index) = ids.get(i) {
                self.metric(p + vec2(26., 0.), (index + 1) as f64, 15., WHITE, false);
            } else {
                self.label(p + vec2(26., 0.), "-", 15., DIM);
            }
        }
        self.panel(Rect(w - 126., h - 57., 114., 45.));
        self.label(vec2(w - 53., h - 34.), "المحدد", 14., DIM);
        self.metric(vec2(w - 102., h - 34.), ids.len() as f64, 15., WHITE, false);
    }
}
