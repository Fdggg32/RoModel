//! The mobile launcher does not load, modify or repair a project until Open.
use super::{
    Action::{self, *},
    Editor, Panel, Revision, Tool,
};
use crate::{jobs::Worker, preview::Thumbnail, scene, storage, templates::Template};
use std::{collections::BTreeMap, fs, io, path::PathBuf};

pub(super) fn valid_slot(id: usize) -> bool {
    id.checked_add(1)
        .is_some_and(|num| u32::try_from(num).is_ok())
}
const PAGE_SIZE: usize = 3;
pub(crate) struct Dashboard {
    pub library: bool,
    pub page: usize,
    pub ids: Vec<usize>,
    pub cards: Option<Vec<Option<Thumbnail>>>,
    attached: bool,
}
impl Dashboard {
    pub fn slots(&self) -> &[usize] {
        let start = self.page * PAGE_SIZE;
        &self.ids[start..(start + PAGE_SIZE).min(self.ids.len())]
    }
    pub fn pages(&self) -> usize {
        self.ids.len().div_ceil(PAGE_SIZE).max(1)
    }
}
type Request = (u64, Vec<PathBuf>);
type Page = (u64, Vec<Option<Thumbnail>>);
pub(super) type Previews = Worker<Request, Page>;
fn load_page((token, paths): Request) -> Page {
    let cards = paths
        .into_iter()
        .map(|path| {
            let read = |path: &std::path::Path| storage::read(path).and_then(|b| scene::decode(&b));
            let result = match read(&path) {
                Err(e)
                    if matches!(
                        e.kind(),
                        io::ErrorKind::NotFound | io::ErrorKind::InvalidData
                    ) =>
                {
                    read(&path.with_extension("bak"))
                }
                res => res,
            };
            result.ok().map(|s| Thumbnail::from_scene(&s))
        })
        .collect();
    (token, cards)
}
pub(super) fn is_control(a: Action) -> bool {
    matches!(
        a,
        Home | Browse
            | ProjectPage(_)
            | Open(Panel::Closed | Panel::Help)
            | Project(_)
            | Create(_)
            | Nothing
    )
}
impl Editor {
    pub fn launch(root: PathBuf) -> Self {
        let mut e = Self::preferences(root);
        e.catalog(false, false);
        e
    }
    pub fn on_home(&self) -> bool {
        self.home.is_some()
    }
    pub fn background_previews(&mut self, wake: impl Fn() + Send + 'static) -> io::Result<()> {
        if self.previews.is_none() {
            self.previews = Some(Worker::new("vorix-previews", load_page, wake)?);
        }
        Ok(())
    }
    pub(crate) fn catalog(&mut self, library: bool, attached: bool) {
        let mut items = BTreeMap::new();
        if let Ok(dir) = fs::read_dir(&self.root) {
            for entry in dir.flatten() {
                let name = entry.file_name();
                let Some(name) = name.to_str() else {
                    continue;
                };
                let Some(raw) = name
                    .strip_prefix("studio-")
                    .and_then(|n| n.strip_suffix(".json").or_else(|| n.strip_suffix(".bak")))
                else {
                    continue;
                };
                let Ok(n) = raw.parse::<u32>() else {
                    continue;
                };
                if n == 0 || raw != n.to_string() {
                    continue;
                }
                let stamp = entry.metadata().ok().and_then(|m| m.modified().ok());
                let date = items.entry(n as usize - 1).or_insert(None);
                *date = (*date).max(stamp);
            }
        }
        let mut rows: Vec<_> = items.into_iter().collect();
        rows.sort_unstable_by_key(|&(id, date)| std::cmp::Reverse((id == self.slot, date, id)));
        self.home = Some(Dashboard {
            library,
            page: 0,
            ids: rows.into_iter().map(|r| r.0).collect(),
            cards: None,
            attached,
        });
        self.request_previews();
    }
    fn request_previews(&mut self) {
        self.page_token = self.page_token.wrapping_add(1);
        let Some(home) = self
            .home
            .as_ref()
            .filter(|d| d.library && !d.ids.is_empty())
        else {
            return;
        };
        if self.previews.as_ref().is_some_and(|w| w.busy()) {
            return;
        }
        let req = (
            self.page_token,
            home.slots().iter().map(|i| self.path(*i)).collect(),
        );
        if let Some(w) = self.previews.as_mut() {
            if w.submit(req) {
                return;
            }
            self.note("تعذّر عرض المعاينة");
            return;
        }
        let (_, images) = load_page(req);
        self.home.as_mut().unwrap().cards = Some(images);
    }
    pub fn poll_previews(&mut self, wait: bool) -> bool {
        let Some(page) = self.previews.as_mut().and_then(|w| w.poll(wait)) else {
            return false;
        };
        let Some(home) = self.home.as_mut().filter(|d| d.library) else {
            return false;
        };
        match page {
            Ok((token, images)) if token == self.page_token => home.cards = Some(images),
            Ok(_) => self.request_previews(),
            Err(_) => self.note("تعذّر عرض المعاينة"),
        }
        true
    }
    pub(super) fn show_home(&mut self, library: bool) {
        self.cancel();
        if !self.readonly && !self.flush(false) {
            return;
        }
        self.play = None;
        self.exit_group();
        self.edit = None;
        self.panel = Panel::Closed;
        self.tool = Tool::Orbit;
        self.fullscreen = false;
        self.fps.reset();
        self.message = None;
        self.catalog(library, !self.readonly);
    }
    fn new_project(&mut self, template: Template) {
        // The gallery includes orphaned backups and damaged slots.
        let ids = &self.home.as_ref().unwrap().ids;
        let Some(slot) = ids
            .iter()
            .max()
            .map_or(Some(0), |i| i.checked_add(1))
            .filter(|&id| valid_slot(id))
        else {
            self.note("لا توجد مساحة كافية");
            return;
        };
        let path = self.path(slot);
        let scene = template.scene();
        let mut rev = Revision::default();
        if !matches!(path.with_extension("bak").try_exists(), Ok(false))
            || rev.commit(&path, &scene).is_err()
        {
            self.note("تعذّر الحفظ");
            return;
        }
        self.enter(slot, scene, rev, false);
    }
    pub(super) fn dashboard_action(&mut self, a: Action) {
        let d = self.home.as_mut().unwrap();
        if self.panel == Panel::Help {
            if matches!(a, Open(Panel::Closed | Panel::Help)) {
                self.panel = Panel::Closed;
            }
            return;
        }
        match a {
            Home | Browse => {
                if d.library == (a == Browse) {
                    return;
                }
                d.library = a == Browse;
                d.page = 0;
                d.cards = None;
                self.message = None;
                self.request_previews();
            }
            ProjectPage(dir) if d.library => {
                let next = d
                    .page
                    .saturating_add_signed(dir as isize)
                    .min(d.pages() - 1);
                if next == d.page {
                    return;
                }
                d.page = next;
                d.cards = None;
                self.request_previews();
            }
            Project(i) if d.ids.contains(&i) => {
                if d.attached && i == self.slot && !self.readonly {
                    self.home = None;
                    self.message = None;
                    self.panel = Panel::Closed;
                } else if self.path(i).is_file() || self.path(i).with_extension("bak").is_file() {
                    self.open(i);
                } else {
                    self.note("تعذّر فتح المشروع");
                }
            }
            Create(t) => self.new_project(t),
            Open(Panel::Help) => self.panel = Panel::Help,
            _ => (),
        }
    }
    pub fn handles_back(&self) -> bool {
        self.panel != Panel::Closed || self.home.as_ref().is_none_or(|d| d.library)
    }
    pub fn back(&mut self) {
        self.cancel();
        if self.panel != Panel::Closed {
            self.panel = Panel::Closed;
        } else if self.on_home() {
            self.act(Home);
        } else if self.fullscreen {
            self.fullscreen = false;
        } else if self.play.is_some() {
            self.play = None;
        } else if self.edit.as_ref().is_some_and(|edit| edit.settings) {
            self.act(EditSettings);
        } else if self.selecting_objects() {
            self.act(ToggleGroup);
        } else if self.edit_mode().is_some() {
            self.act(ToggleEdit);
        } else if self.tool == Tool::Sculpt {
            self.act(Use(Tool::Orbit));
        } else {
            self.act(Home);
        }
    }
}
