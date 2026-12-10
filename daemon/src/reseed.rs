//! `--reseed`: make the engine import config.dae again.
//!
//! honk's embedded store imports `initial_config` only while its config database holds no revision;
//! after that every start runs the active revision and never reads config.dae again. A config that changed
//! while the engine could not take it through the API (restart-required settings, engine stopped) therefore
//! needs the revisions cleared before the start. Only the revision history goes: node selections, delay
//! samples, subscription bodies, DNS cache and traffic usage in the same database are kept.
//! The database files are copied aside first, so a config that fails to import is rolled back to the old one.

use anyhow::{Context, Result};
use std::fs;
use std::os::unix::fs::PermissionsExt;
use std::path::{Path, PathBuf};

const FILES: [&str; 3] = ["honk.db", "honk.db-wal", "honk.db-shm"];

pub enum Prepared {
    /// No database yet: the start imports config.dae by itself.
    Fresh,
    /// Revisions cleared; the copy taken before allows a rollback.
    Cleared(Backup),
}

pub struct Backup {
    state: PathBuf,
    dir: PathBuf,
    files: Vec<&'static str>,
}

fn private(path: &Path, mode: u32) {
    let _ = fs::set_permissions(path, fs::Permissions::from_mode(mode));
}

fn fix_modes(state: &Path) {
    for f in FILES {
        let p = state.join(f);
        if p.exists() {
            private(&p, 0o600);
        }
    }
}

pub fn prepare(data_dir: &Path) -> Result<Prepared> {
    let state = data_dir.join("state");
    let db = state.join("honk.db");
    if !db.exists() {
        return Ok(Prepared::Fresh);
    }
    let dir = data_dir.join("state.reseed-bak");
    let _ = fs::remove_dir_all(&dir);
    fs::create_dir_all(&dir).context("creating backup dir")?;
    private(&dir, 0o700);
    let mut files = Vec::new();
    for f in FILES {
        let p = state.join(f);
        if p.exists() {
            fs::copy(&p, dir.join(f)).with_context(|| format!("backing up {f}"))?;
            files.push(f);
        }
    }
    {
        let mut c = rusqlite::Connection::open_with_flags(
            &db,
            rusqlite::OpenFlags::SQLITE_OPEN_READ_WRITE | rusqlite::OpenFlags::SQLITE_OPEN_NO_MUTEX,
        )
        .context("opening config db")?;
        c.busy_timeout(std::time::Duration::from_secs(3))?;
        let tx = c.transaction().context("config db transaction")?;
        let revisions = tx
            .query_row("SELECT count(*) FROM revision", [], |r| r.get::<_, i64>(0))
            .context("reading revisions")?;
        tx.execute_batch(
            "DELETE FROM head; DELETE FROM revision; DELETE FROM listener_secret;",
        )
        .context("clearing revisions")?;
        tx.commit().context("commit")?;
        eprintln!("honk-tund: reseed: cleared {revisions} config revision(s); node selections and caches kept");
    }
    fix_modes(&state);
    Ok(Prepared::Cleared(Backup { state, dir, files }))
}

impl Backup {
    /// Puts the database back exactly as it was before [`prepare`].
    pub fn restore(self) -> Result<()> {
        for f in FILES {
            let _ = fs::remove_file(self.state.join(f));
        }
        for f in &self.files {
            fs::copy(self.dir.join(f), self.state.join(f)).with_context(|| format!("restoring {f}"))?;
        }
        fix_modes(&self.state);
        Ok(())
    }
}
