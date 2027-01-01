//! The editor is the only writer. Never publish a partial scene or replace
//! an unrecognised file with an empty project.
use crate::{
    jobs::Worker,
    scene::{decode, encode, Scene},
};
use std::{
    fs::{self, File, OpenOptions},
    hash::{DefaultHasher, Hasher},
    io::{self, ErrorKind, Read, Write},
    path::{Path, PathBuf},
};

const LIMIT: u64 = 8 * 1024 * 1024;

pub(crate) fn read(path: &Path) -> io::Result<Vec<u8>> {
    if fs::metadata(path)?.len() > LIMIT {
        return Err(io::Error::new(ErrorKind::InvalidInput, "project too large"));
    }
    fs::read(path)
}

fn sync_dir(path: &Path) {
    if let Some(dir) = path.parent() {
        // Some filesystems don't support directory fsync. The rename has
        // already committed in that case, so don't report a failed edit.
        let _ = File::open(dir).and_then(|f| f.sync_all());
    }
}

fn stage(path: &Path, bytes: &[u8]) -> io::Result<PathBuf> {
    let mut staging = path.as_os_str().to_owned();
    staging.push(".tmp");
    let tmp = Path::new(&staging);
    let mut file = File::create(tmp)?;
    file.write_all(bytes)?;
    file.sync_all()?;
    Ok(tmp.to_owned())
}

pub(crate) fn atomic_write(path: &Path, bytes: &[u8]) -> io::Result<()> {
    let tmp = stage(path, bytes)?;
    fs::rename(tmp, path)?;
    sync_dir(path);
    Ok(())
}

// Compare to the last validated bytes. Avoid deserializing the whole previous
// sculpt on every gesture, and never rotate unexpected bytes into the backup.
const CHUNK: usize = 16 * 1024;
fn fingerprint(data: &[u8]) -> u64 {
    let mut h = DefaultHasher::new();
    for chunk in data.chunks(CHUNK) {
        h.write(chunk);
    }
    h.finish()
}

#[derive(Default, Clone, Copy)]
pub(crate) struct Revision(Option<u64>);

fn optional(path: &Path) -> io::Result<Option<Vec<u8>>> {
    match read(path) {
        Ok(data) => Ok(Some(data)),
        Err(e) if e.kind() == ErrorKind::NotFound => Ok(None),
        Err(e) => Err(e),
    }
}

fn archive(path: &Path, bytes: &[u8]) -> io::Result<()> {
    for i in 1.. {
        let dest = path.with_extension(format!("damaged-{i}"));
        let mut file = match OpenOptions::new().create_new(true).write(true).open(&dest) {
            Ok(f) => f,
            Err(e) if e.kind() == ErrorKind::AlreadyExists => continue,
            Err(e) => return Err(e),
        };
        file.write_all(bytes)?;
        file.sync_all()?;
        sync_dir(&dest);
        return Ok(());
    }
    unreachable!()
}

pub(crate) struct Opened {
    pub scene: Scene,
    pub revision: Revision,
    pub recovered: bool,
}
pub(crate) fn open(path: &Path) -> io::Result<Option<Opened>> {
    let primary = optional(path)?;
    let bak = path.with_extension("bak");
    if let Some(data) = primary.as_deref() {
        match decode(data) {
            Ok(scene) => {
                // Seed protection for old installations, even before the first edit.
                if matches!(bak.try_exists(), Ok(false)) {
                    let _ = atomic_write(&bak, data);
                }
                return Ok(Some(Opened {
                    scene,
                    revision: Revision(Some(fingerprint(data))),
                    recovered: false,
                }));
            }
            // Never downgrade a project from a newer file format.
            Err(e) if e.kind() != ErrorKind::InvalidData => return Err(e),
            Err(_) => {}
        }
    }
    let Some(data) = optional(&bak)? else {
        return if primary.is_none() {
            Ok(None)
        } else {
            Err(io::Error::new(ErrorKind::InvalidData, "no intact copy"))
        };
    };
    let scene = decode(&data)?;
    if let Some(broken) = primary {
        archive(path, &broken)?;
    }
    atomic_write(path, &data)?;
    Ok(Some(Opened {
        scene,
        revision: Revision(Some(fingerprint(&data))),
        recovered: true,
    }))
}

impl Revision {
    /// Validate the previous revision and detect identical saves in one
    /// bounded pass, without a second project-sized allocation.
    fn unchanged(&self, path: &Path, candidate: &[u8]) -> io::Result<bool> {
        let conflict = || io::Error::new(ErrorKind::InvalidData, "project changed since open");
        let mut file = match File::open(path) {
            Ok(f) => f,
            Err(err) if err.kind() == ErrorKind::NotFound && self.0.is_none() => return Ok(false),
            Err(err) => return Err(err),
        };
        let expected = self.0.ok_or_else(conflict)?;
        let len = file.metadata()?.len();
        if len > LIMIT {
            return Err(conflict());
        }
        let mut h = DefaultHasher::new();
        let mut same = candidate.len() == len as usize;
        let mut buffer = [0u8; CHUNK];
        for start in (0..len as usize).step_by(CHUNK) {
            let count = CHUNK.min(len as usize - start);
            file.read_exact(&mut buffer[..count])?;
            h.write(&buffer[..count]);
            same = same && buffer[..count] == candidate[start..start + count];
        }
        if file.read(&mut buffer[..1])? != 0 || expected != h.finish() {
            return Err(conflict());
        }
        Ok(same)
    }
    pub fn commit(&mut self, path: &Path, scene: &Scene) -> io::Result<()> {
        let bytes = encode(scene)?;
        if bytes.len() as u64 > LIMIT {
            return Err(io::Error::new(ErrorKind::InvalidInput, "project too large"));
        }
        if self.unchanged(path, &bytes)? {
            return Ok(());
        }
        // Do all potentially large writes before rotating the backup.
        let staged = stage(path, &bytes)?;
        let backup = path.with_extension("bak");
        // Existing saves are immutable (published by rename). A hard link to
        // the previous file avoids a second large write. Use a separate copy
        // on the very first save or if the filesystem doesn't support links.
        if self.0.is_some() {
            let link = path.with_extension("previous");
            if link.try_exists()? {
                fs::remove_file(&link)?;
            }
            if fs::hard_link(path, &link).is_ok() {
                fs::rename(&link, &backup)?;
                sync_dir(&backup);
            } else {
                let previous = read(path)?;
                if Some(fingerprint(&previous)) != self.0 {
                    return Err(io::Error::new(
                        ErrorKind::InvalidData,
                        "project changed before backup",
                    ));
                }
                atomic_write(&backup, &previous)?;
            }
        } else {
            atomic_write(&backup, &bytes)?;
        }
        fs::rename(staged, path)?;
        sync_dir(path);
        self.0 = Some(fingerprint(&bytes));
        Ok(())
    }
}

struct Save {
    path: PathBuf,
    scene: Scene,
    revision: Revision,
}
impl Save {
    fn write(mut self) -> io::Result<Revision> {
        self.revision.commit(&self.path, &self.scene)?;
        Ok(self.revision)
    }
}

/// Only the newest completed gesture waits behind an active disk write.
/// The next revision is always taken from the preceding successful commit.
pub(crate) struct Autosave {
    worker: Worker<Save, io::Result<Revision>>,
    queued: Option<Save>,
}
impl Autosave {
    pub fn new(wake: impl Fn() + Send + 'static) -> io::Result<Self> {
        Ok(Self {
            worker: Worker::new("vorix-save", Save::write, wake)?,
            queued: None,
        })
    }
    pub fn submit(&mut self, path: PathBuf, scene: &Scene, revision: Revision) -> bool {
        let task = Save {
            path,
            scene: scene.clone(),
            revision,
        };
        if self.worker.busy() {
            self.queued = Some(task);
            true
        } else {
            self.worker.submit(task)
        }
    }
    pub fn poll(&mut self, revision: &mut Revision, wait: bool) -> Option<bool> {
        loop {
            let done = self.worker.poll(wait)?;
            let Ok(Ok(next)) = done else {
                // The editor still owns the latest scene and marks it dirty on error.
                self.queued = None;
                return Some(false);
            };
            *revision = next;
            let Some(mut pending) = self.queued.take() else {
                return Some(true);
            };
            pending.revision = next;
            if !self.worker.submit(pending) {
                return Some(false);
            }
        }
    }
}
impl Drop for Autosave {
    fn drop(&mut self) {
        self.poll(&mut Revision::default(), true);
    }
}
