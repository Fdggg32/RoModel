//! The editor is the only writer. Never publish a partial scene or replace
//! an unrecognised file with an empty project.
use crate::scene::{decode, encode, Scene};
use std::{
    fs::{self, File, OpenOptions},
    hash::{DefaultHasher, Hasher},
    io::{self, ErrorKind, Write},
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
fn fingerprint(data: &[u8]) -> u64 {
    let mut h = DefaultHasher::new();
    h.write(data);
    h.finish()
}

#[derive(Default)]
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
    pub fn commit(&mut self, path: &Path, scene: &Scene) -> io::Result<()> {
        let bytes = encode(scene)?;
        let old = optional(path)?;
        if old.as_deref().map(fingerprint) != self.0 {
            return Err(io::Error::new(
                ErrorKind::InvalidData,
                "project changed since open",
            ));
        }
        if old.as_deref() == Some(&bytes) {
            return Ok(());
        }
        // Do all potentially large writes before rotating the backup.
        let staged = stage(path, &bytes)?;
        let backup = path.with_extension("bak");
        // Existing saves are immutable (published by rename). A hard link to
        // the previous file avoids a second large write. Use a separate copy
        // on the very first save or if the filesystem doesn't support links.
        if let Some(previous) = old {
            let link = path.with_extension("previous");
            if link.try_exists()? {
                fs::remove_file(&link)?;
            }
            if fs::hard_link(path, &link).is_ok() {
                fs::rename(&link, &backup)?;
                sync_dir(&backup);
            } else {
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
