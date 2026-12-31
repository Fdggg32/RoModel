//! Sculpt preferences live outside projects. Distances on the HUD are in
//! logical display units, independent of the selected rendering backend.
mod stroke;
mod symmetry;
pub(crate) use stroke::Stroke;

#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
#[repr(u8)]
pub enum Brush {
    #[default]
    Draw,
    Clay,
    Smooth,
    Inflate,
    Grab,
    Crease,
    Flatten,
    Pinch,
    Mask,
}
impl Brush {
    pub const ALL: [Self; 8] = [
        Self::Draw,
        Self::Clay,
        Self::Smooth,
        Self::Inflate,
        Self::Grab,
        Self::Crease,
        Self::Flatten,
        Self::Pinch,
    ];
    fn from_id(id: usize) -> Self {
        Self::ALL.get(id).copied().unwrap_or(Self::Mask)
    }
    pub fn title(self) -> &'static str {
        [
            "رسم",
            "طين",
            "تنعيم",
            "نفخ",
            "سحب",
            "أخدود",
            "تسطيح",
            "ضم",
            "قناع",
        ][self as usize]
    }
    pub fn directions(self) -> Option<[&'static str; 2]> {
        match self {
            Self::Draw | Self::Clay => Some(["رفع", "خفض"]),
            Self::Inflate => Some(["نفخ", "تقليص"]),
            Self::Crease => Some(["حفر", "بروز"]),
            Self::Mask => Some(["حماية", "ممحاة"]),
            Self::Pinch => Some(["ضم", "تفريق"]),
            _ => None,
        }
    }
    fn defaults(self) -> Profile {
        let [radius, strength, softness] = [
            [32, 42, 85],
            [38, 50, 52],
            [40, 60, 90],
            [36, 34, 85],
            [54, 85, 90],
            [24, 44, 86],
            [40, 52, 70],
            [34, 36, 80],
            [36, 100, 35],
        ][self as usize];
        Profile {
            radius,
            strength,
            softness,
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
#[repr(u8)]
pub enum Control {
    Radius,
    Strength,
    Softness,
}
impl Control {
    pub const ALL: [Self; 3] = [Self::Radius, Self::Strength, Self::Softness];
    pub fn range(self) -> (u8, u8) {
        match self {
            Self::Radius => (10, 96),
            Self::Strength => (1, 100),
            Self::Softness => (0, 100),
        }
    }
    // A generous full-height hit area with one inset for both drawing and input.
    pub(crate) fn track(self, width: f32) -> (f32, f32) {
        let stride = ((width - 304.) / 3.).min(168.);
        (width * 0.5 + (0.5 - self as u8 as f32) * stride, stride)
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub struct Profile {
    pub radius: u8,
    pub strength: u8,
    pub softness: u8,
}
impl Profile {
    pub fn value(self, which: Control) -> u8 {
        match which {
            Control::Radius => self.radius,
            Control::Strength => self.strength,
            Control::Softness => self.softness,
        }
    }
    pub fn fraction(self, which: Control) -> f32 {
        let (lo, hi) = which.range();
        f32::from(self.value(which) - lo) / f32::from(hi - lo)
    }
    pub(crate) fn weight(self, normalized: f32) -> f32 {
        if normalized >= 1. {
            return 0.;
        }
        let fade = (self.softness as f32 * 0.01).max(0.001);
        let t = ((1. - normalized) / fade).clamp(0., 1.);
        t * t * (3. - 2. * t)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Brushes {
    pub active: Brush,
    pub axes: u8,
    pub dynamic: bool,
    pub detail: u8,
    pub voxels: u8,
    profiles: [Profile; 9],
}
impl Default for Brushes {
    fn default() -> Self {
        Self {
            active: Brush::Draw,
            axes: 0,
            dynamic: false,
            detail: 1,
            voxels: 1,
            profiles: std::array::from_fn(|i| Brush::from_id(i).defaults()),
        }
    }
}
impl Brushes {
    pub fn current(&self) -> Profile {
        self.profiles[self.active as usize]
    }
    pub fn adjust(&mut self, which: Control, value: u8) {
        let p = &mut self.profiles[self.active as usize];
        let (lo, hi) = which.range();
        let field = match which {
            Control::Radius => &mut p.radius,
            Control::Strength => &mut p.strength,
            Control::Softness => &mut p.softness,
        };
        *field = value.clamp(lo, hi)
    }
    pub(crate) fn slider(&mut self, which: Control, x: f32, width: f32) {
        let (left, stride) = which.track(width);
        let (lo, hi) = which.range();
        let t = ((x - left - 14.) / (stride - 28.)).clamp(0., 1.);
        self.adjust(which, lo + (t * f32::from(hi - lo)).round() as u8)
    }
    pub(crate) fn reset(&mut self) {
        self.profiles[self.active as usize] = self.active.defaults()
    }
    pub(crate) fn encode(&self) -> [u8; 33] {
        let mut out = [0; 33];
        out[0] = 3;
        out[30..].copy_from_slice(&[u8::from(self.dynamic), self.detail, self.voxels]);
        out[29] = self.axes;
        out[1] = self.active as u8;
        for (p, slot) in self.profiles.iter().zip(out[2..29].chunks_exact_mut(3)) {
            slot.copy_from_slice(&[p.radius, p.strength, p.softness])
        }
        out
    }
    pub(crate) fn decode(bytes: &[u8]) -> Self {
        let axes = match bytes {
            [1, 0..=7, ..] if bytes.len() == 26 => 0,
            [2, 0..=8, .., axes @ 0..=7] if bytes.len() == 30 => *axes,
            [3, 0..=8, .., axes @ 0..=7, 0..=1, 0..=2, 0..=2] if bytes.len() == 33 => *axes,
            _ => return Self::default(),
        };
        let mut b = Self {
            axes,
            active: Brush::from_id(bytes[1] as usize),
            ..Self::default()
        };
        if bytes[0] == 3 {
            b.dynamic = bytes[30] != 0;
            b.detail = bytes[31];
            b.voxels = bytes[32];
        }
        for (p, slot) in b.profiles.iter_mut().zip(bytes[2..].chunks_exact(3)) {
            for (c, v) in Control::ALL.into_iter().zip(slot) {
                let (lo, hi) = c.range();
                if !(lo..=hi).contains(v) {
                    return Self::default();
                }
            }
            *p = Profile {
                radius: slot[0],
                strength: slot[1],
                softness: slot[2],
            };
        }
        b
    }
}
