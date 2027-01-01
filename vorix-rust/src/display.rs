//! Per-device renderer preferences. Project documents do not contain driver choices.
#[derive(Clone, Copy, PartialEq, Eq, Debug, Default)]
#[repr(u8)]
pub enum Api {
    #[default]
    Auto,
    Gl3,
    Vulkan,
    Compatibility,
}
impl Api {
    pub const ALL: [Api; 4] = [Self::Auto, Self::Gl3, Self::Vulkan, Self::Compatibility];
    pub fn name(self) -> &'static str {
        match self {
            Self::Auto => "تلقائي",
            Self::Gl3 => "GLES 3",
            Self::Vulkan => "Vulkan",
            Self::Compatibility => "GLES 2",
        }
    }
    /// Prefer the mature native GL path on mobile. Vulkan is always an explicit opt-in.
    pub fn candidates(self) -> &'static [Api] {
        match self {
            Self::Vulkan => &[Self::Vulkan, Self::Gl3, Self::Compatibility],
            Self::Compatibility => &[Self::Compatibility],
            _ => &[Self::Gl3, Self::Compatibility],
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Display {
    pub api: Api,
    pub quality: u8,
    pub lighting: u8,
    pub reflections: bool,
}
impl Default for Display {
    fn default() -> Self {
        Self {
            api: Api::Auto,
            quality: 1,
            lighting: 0,
            reflections: true,
        }
    }
}
impl Display {
    pub fn encode(self) -> [u8; 4] {
        [
            self.api as u8,
            self.quality,
            self.lighting,
            self.reflections as u8,
        ]
    }
    pub fn decode(data: &[u8]) -> Self {
        match *data {
            [api @ 0..=3, quality @ 0..=2, lighting @ 0..=2, r @ 0..=1] => Self {
                api: Api::ALL[api as usize],
                quality,
                lighting,
                reflections: r == 1,
            },
            _ => Self::default(),
        }
    }
    pub fn resolution(self, saver: bool) -> u32 {
        if saver {
            1
        } else {
            [512, 1024, 2048][self.quality.min(2) as usize]
        }
    }
}

/// Device-local appearance. No additions to the on-disk project format.
#[derive(Clone, Copy, Debug)]
pub struct Chrome {
    pub tools: bool,
    pub scene_list: bool,
    pub coordinates: bool,
    pub compass: bool,
    pub accent: u32,
    pub tips: bool,
    pub fps: bool,
    pub scale: f32,
    pub adaptive: bool,
}
impl Chrome {
    pub fn read(path: &std::path::Path) -> Self {
        let bars = std::fs::read(path.join("bars")).unwrap_or_default();
        let [tools, list, coords, axes] = match bars.as_slice() {
            [a @ 0..=1, b @ 0..=1, c @ 0..=1, d @ 0..=1] => [*a, *b, *c, *d],
            _ => [1; 4],
        };
        let bytes = std::fs::read(path.join("chrome")).unwrap_or_default();
        let data = match bytes.as_slice() {
            [0..=4, 85..=115, 0..=1, 0..=1, 0..=1] => bytes.as_slice(),
            _ => &[0, 100, 1, 1, 0],
        };
        Self {
            tools: tools != 0,
            scene_list: list != 0,
            coordinates: coords != 0,
            compass: axes != 0,
            accent: [0x16e9f4, 0x459cff, 0xb58aff, 0xff9a63, 0x6be898][data[0] as usize],
            scale: f32::from(data[1]) / 100.,
            tips: data[2] != 0,
            fps: data[3] != 0,
            adaptive: data[4] != 0,
        }
    }
}
