//! Lazy, asynchronous folder navigation. Directory discovery never runs in a UI frame.
use super::*;

pub enum Directory {
    Loading,
    Ready(Vec<PathBuf>),
    Error(String),
}
struct Listing {
    generation: u64,
    path: PathBuf,
    result: Result<Vec<PathBuf>, String>,
}
pub struct Folders {
    pub expanded: HashSet<PathBuf>,
    entries: HashMap<PathBuf, Directory>,
    requests: mpsc::SyncSender<(u64, PathBuf)>,
    results: Receiver<Listing>,
    generation: u64,
}

// Do not follow directory junctions or symbolic links. Apart from escaping an
// album, they can point back at an ancestor and cause unbounded recursive scans.
pub fn descend(entry: &fs::DirEntry) -> bool {
    let Ok(kind) = entry.file_type() else {
        return false;
    };
    if !kind.is_dir() || kind.is_symlink() {
        return false;
    }
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        if !entry
            .metadata()
            .is_ok_and(|m| m.file_attributes() & 0x400 == 0)
        {
            return false;
        }
    }
    true
}
fn children(path: &Path) -> Result<Vec<PathBuf>, String> {
    let dir = fs::read_dir(path).map_err(|e| e.to_string())?;
    let mut children: Vec<_> = dir.flatten().filter(descend).map(|e| e.path()).collect();
    children.sort_by_cached_key(|p| {
        p.file_name()
            .unwrap_or_default()
            .to_string_lossy()
            .to_lowercase()
    });
    Ok(children)
}
impl Default for Folders {
    fn default() -> Self {
        let (requests, receiver) = mpsc::sync_channel::<(u64, PathBuf)>(32);
        let (sender, results) = mpsc::channel();
        thread::spawn(move || {
            while let Ok((generation, path)) = receiver.recv() {
                let result = children(&path);
                if sender
                    .send(Listing {
                        generation,
                        path,
                        result,
                    })
                    .is_err()
                {
                    break;
                }
            }
        });
        Self {
            requests,
            results,
            expanded: HashSet::new(),
            entries: HashMap::new(),
            generation: 0,
        }
    }
}
impl Folders {
    pub fn entry(&self, path: &Path) -> Option<&Directory> {
        self.entries.get(path)
    }
    pub fn request(&mut self, path: &Path) {
        if !self.entries.contains_key(path)
            && self
                .requests
                .try_send((self.generation, path.to_owned()))
                .is_ok()
        {
            self.entries.insert(path.to_owned(), Directory::Loading);
        }
    }
    pub fn poll(&mut self) -> bool {
        let mut changed = false;
        for listing in self.results.try_iter().take(32) {
            if listing.generation == self.generation {
                self.entries.insert(
                    listing.path,
                    match listing.result {
                        Ok(paths) => Directory::Ready(paths),
                        Err(e) => Directory::Error(e),
                    },
                );
                changed = true;
            }
        }
        changed
    }
    pub fn refresh(&mut self) {
        self.generation += 1;
        self.entries.clear();
    }
    pub fn reveal(&mut self, roots: &[PathBuf], path: &Path) {
        for ancestor in path.ancestors() {
            if roots.iter().any(|root| ancestor.starts_with(root)) {
                self.expanded.insert(ancestor.to_owned());
            }
        }
    }
    pub fn rows(&self, roots: &[PathBuf]) -> Vec<(PathBuf, usize)> {
        let mut stack: Vec<_> = roots.iter().rev().map(|p| (p.clone(), 0)).collect();
        let mut rows = Vec::new();
        while let Some((path, depth)) = stack.pop() {
            if self.expanded.contains(&path)
                && let Some(Directory::Ready(children)) = self.entry(&path)
            {
                stack.extend(children.iter().rev().map(|p| (p.clone(), depth + 1)));
            }
            rows.push((path, depth));
        }
        rows
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn folders_are_lazy_sorted_and_refresh_discards_stale_results() -> Result<()> {
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        fs::create_dir_all(dir.join("zeta/child"))?;
        fs::create_dir_all(dir.join("Alpha"))?;
        fs::write(dir.join("image.jpg"), [])?;
        let mut tree = Folders::default();
        let roots = vec![dir.clone()];
        assert_eq!(tree.rows(&roots).len(), 1);
        tree.request(&dir);
        tree.refresh();
        tree.request(&dir);
        tree.expanded.insert(dir.clone());
        let start = std::time::Instant::now();
        loop {
            tree.poll();
            if let Some(Directory::Ready(paths)) = tree.entry(&dir) {
                assert_eq!(paths, &[dir.join("Alpha"), dir.join("zeta")]);
                break;
            }
            assert!(start.elapsed() < Duration::from_secs(5));
            thread::sleep(Duration::from_millis(5));
        }
        assert_eq!(tree.rows(&roots).len(), 3);
        assert!(tree.entry(&dir.join("zeta")).is_none());
        tree.reveal(&roots, &dir.join("zeta/child"));
        assert!(tree.expanded.contains(&dir.join("zeta")));
        fs::remove_file(dir.join("image.jpg"))?;
        fs::remove_dir(dir.join("zeta/child"))?;
        fs::remove_dir(dir.join("zeta"))?;
        fs::remove_dir(dir.join("Alpha"))?;
        fs::remove_dir(dir)?;
        Ok(())
    }
}
