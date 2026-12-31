use super::*;
use std::time::Instant;

type IndexKey = (bool, usize, String, String, Option<PathBuf>, bool);
fn in_folder(path: &Path, folder: Option<&Path>, recursive: bool) -> bool {
    folder.is_none_or(|folder| {
        if recursive {
            path.starts_with(folder)
        } else {
            path.parent() == Some(folder)
        }
    })
}

#[derive(Default)]
pub struct Index {
    key: IndexKey,
    indexed: usize,
    order: Arc<Vec<usize>>,
    focus: Option<(String, usize)>,
}
impl Index {
    fn update(&mut self, items: &[Item], key: IndexKey) -> Arc<Vec<usize>> {
        if key != self.key || items.len() < self.indexed {
            *self = Self {
                key,
                ..Default::default()
            };
        }
        if self.indexed != items.len() {
            self.focus = None;
            let (_, sort, filter, text, folder, recursive) = &self.key;
            let order = Arc::make_mut(&mut self.order);
            order.extend((self.indexed..items.len()).filter(|&n| {
                let i = &items[n];
                in_folder(&i.path, folder.as_deref(), *recursive)
                    && (text.is_empty() || i.name.to_lowercase().contains(text))
                    && match filter.as_str() {
                        "RAW" => matches!(i.format().as_str(), "NEF" | "NRW" | "DNG"),
                        "JPG" => matches!(i.format().as_str(), "JPG" | "JPEG"),
                        "视频" => i.video(),
                        _ => true,
                    }
            }));
            order.sort_by(|&a, &b| {
                let (a, b) = (&items[a], &items[b]);
                match sort {
                    0 => b.date.cmp(&a.date).then(b.name.cmp(&a.name)),
                    1 => a.date.cmp(&b.date),
                    2 => a.name.cmp(&b.name),
                    _ => b.name.cmp(&a.name),
                }
            });
            self.indexed = items.len();
        }
        self.order.clone()
    }
}

// Dropping the receiver cancels an obsolete scan. At most four batches can
// wait for the UI; camera events and preview results have a separate channel.
pub struct Scan {
    batches: Receiver<Vec<Item>>,
    focus: bool,
    found: bool,
    cancelled: Arc<AtomicBool>,
    error: Arc<std::sync::Mutex<Option<String>>>,
}
impl Drop for Scan {
    fn drop(&mut self) {
        self.cancelled.store(true, Ordering::Relaxed);
    }
}
impl Scan {
    pub fn cancel_focus(&mut self) {
        self.focus = false;
    }
    fn start(paths: Vec<PathBuf>, focus: bool, recursive: bool) -> Self {
        let (tx, batches) = mpsc::sync_channel(4);
        let cancelled = Arc::new(AtomicBool::new(false));
        let cancel = cancelled.clone();
        let error = Arc::new(std::sync::Mutex::new(None));
        let failure = error.clone();
        thread::spawn(move || {
            let mut batch = Vec::with_capacity(256);
            let mut push = |p| {
                if let Some(item) = Item::local(p) {
                    batch.push(item);
                }
                batch.len() < 256 || tx.send(std::mem::take(&mut batch)).is_ok()
            };
            let mut stack = paths;
            let mut visited = HashSet::new();
            while let Some(path) = stack.pop() {
                if cancel.load(Ordering::Relaxed) {
                    return;
                }
                if path.is_dir() {
                    if !visited.insert(path.clone()) {
                        continue;
                    }
                    match fs::read_dir(&path) {
                        Ok(dir) => {
                            for entry in dir.flatten() {
                                if cancel.load(Ordering::Relaxed) {
                                    return;
                                }
                                if albums::descend(&entry) {
                                    if recursive {
                                        stack.push(entry.path());
                                    }
                                } else if !push(entry.path()) {
                                    return;
                                }
                            }
                        }
                        Err(e) => {
                            *failure.lock().unwrap() = Some(format!("{}：{e}", path.display()));
                        }
                    }
                } else if !push(path) {
                    return;
                }
            }
            if !batch.is_empty() {
                let _ = tx.send(batch);
            }
        });
        Self {
            batches,
            focus,
            found: false,
            cancelled,
            error,
        }
    }
}
#[derive(Default)]
pub struct Thumbnails {
    ready: HashMap<String, (TextureHandle, u64)>,
    pending: HashSet<String>,
    failed: HashMap<String, Instant>,
    clock: u64,
}
impl Thumbnails {
    pub fn get(&mut self, key: &str) -> Option<&TextureHandle> {
        let (tex, used) = self.ready.get_mut(key)?;
        self.clock += 1;
        *used = self.clock;
        Some(tex)
    }
    fn reserve(&mut self, key: &str, card: bool) -> bool {
        if self.ready.contains_key(key)
            || self.pending.contains(key)
            || self
                .failed
                .get(key)
                .is_some_and(|t| t.elapsed() < Duration::from_secs(30))
        {
            return false;
        }
        let limit = if card { 1 } else { 4 };
        if self
            .pending
            .iter()
            .filter(|k| k.starts_with("card:") == card)
            .count()
            >= limit
        {
            return false;
        }
        self.pending.insert(key.to_owned())
    }
    pub fn finish(&mut self, ctx: &egui::Context, key: String, image: Option<RgbImage>) {
        if !self.pending.remove(&key) {
            return;
        }
        if let Some(im) = image {
            self.failed.remove(&key);
            if self.ready.len() >= 420
                && let Some(old) = self
                    .ready
                    .iter()
                    .min_by_key(|(_, (_, t))| *t)
                    .map(|(k, _)| k.clone())
            {
                self.ready.remove(&old);
            }
            self.clock += 1;
            self.ready.insert(key, (texture(ctx, &im), self.clock));
        } else {
            self.failed
                .retain(|_, t| t.elapsed() < Duration::from_secs(30));
            self.failed.insert(key, Instant::now());
        }
    }
    pub fn remove(&mut self, key: &str) {
        self.ready.remove(key);
        self.pending.remove(key);
        self.failed.remove(key);
    }
    pub fn reset(&mut self, card: bool) {
        self.ready.retain(|k, _| k.starts_with("card:") != card);
        self.failed.retain(|k, _| k.starts_with("card:") != card);
        self.pending.retain(|k| k.starts_with("card:") != card);
    }
}
impl Studio {
    pub(super) fn visible(&mut self) -> Arc<Vec<usize>> {
        let key = (
            self.card,
            self.prefs.sort,
            self.filter.clone(),
            self.search.to_lowercase(),
            if self.card { None } else { self.folder.clone() },
            self.prefs.include_subfolders,
        );
        self.index
            .update(if self.card { &self.remote } else { &self.files }, key)
    }
    pub(super) fn film_position(&mut self, v: &[usize]) -> usize {
        let Some(item) = &self.current else {
            return 0;
        };
        let key = item.key();
        if let Some((cached, n)) = &self.index.focus
            && cached == &key
        {
            return *n;
        }
        let pos = v
            .iter()
            .position(|&i| &self.items()[i] == item)
            .unwrap_or(0);
        self.index.focus = Some((key, pos));
        pos
    }
    pub(super) fn request_thumbnail(&mut self, item: &Item) {
        if item.video() || (self.card && (self.transfer || self.link.is_none())) {
            return;
        }
        if self.thumbs.reserve(&item.key(), self.card) {
            if self.card {
                self.send(Cmd::Thumb(item.handle, false))
            } else {
                let _ = self.thumb_tx.send(item.clone());
            }
        }
    }
    fn register_folder(&mut self, folder: PathBuf) -> bool {
        if self
            .prefs
            .album_roots
            .iter()
            .any(|root| folder.starts_with(root))
        {
            return false;
        }
        self.prefs
            .album_roots
            .retain(|root| !root.starts_with(&folder));
        self.prefs.album_roots.push(folder);
        true
    }
    fn reset_folder_selection(&mut self) {
        self.selected.clear();
        self.current = None;
        self.clear_image();
        self.index = Index::default();
        self.filter.clear();
        self.search.clear();
    }
    pub(super) fn choose_folder(&mut self, folder: PathBuf) {
        let folder = std::path::absolute(&folder).unwrap_or(folder);
        self.scan = None;
        self.source(false);
        self.folder = Some(folder.clone());
        self.prefs.album_folder = Some(folder.clone());
        self.reset_folder_selection();
        self.folders.reveal(&self.prefs.album_roots, &folder);
        self.scan = Some(Scan::start(
            vec![folder],
            true,
            self.prefs.include_subfolders,
        ));
        self.status = "正在扫描本地资源库…".into();
        self.save_prefs();
    }
    pub(super) fn show_local_library(&mut self) {
        self.source(false);
        if self.folder.take().is_some() {
            self.reset_folder_selection();
            self.prefs.album_folder = None;
            if let Some(scan) = &mut self.scan {
                scan.cancel_focus();
            }
            self.save_prefs();
        }
    }
    pub(super) fn remove_album(&mut self, root: &Path) {
        // Catalogue-only operation. Never remove or move anything on disk.
        self.scan = None;
        self.prefs.album_roots.retain(|p| p != root);
        self.files.retain(|item| !item.path.starts_with(root));
        self.reindex_files();
        let active_removed = self.folder.as_ref().is_some_and(|p| p.starts_with(root));
        if active_removed {
            self.folder = None;
            self.prefs.album_folder = None;
        }
        if !self.card {
            self.selected
                .retain(|key| !Path::new(key).starts_with(root));
            if active_removed {
                self.reset_folder_selection();
            } else if self
                .current
                .as_ref()
                .is_some_and(|item| item.path.starts_with(root))
            {
                self.current = None;
                self.clear_image();
            }
        }
        self.folders.refresh();
        self.save_prefs();
        self.status = "已从相册空间移除文件夹，磁盘原文件保留不变".into();
    }
    pub(super) fn add(&mut self, paths: Vec<PathBuf>, focus: bool) {
        let paths: Vec<_> = paths
            .into_iter()
            .map(|p| std::path::absolute(&p).unwrap_or(p))
            .collect();
        let directories: Vec<_> = paths.iter().filter(|p| p.is_dir()).cloned().collect();
        let mut changed = false;
        for path in &paths {
            let folder = if directories.contains(path) {
                Some(path.clone())
            } else if path.extension().is_some() {
                path.parent().map(Path::to_owned)
            } else {
                None
            };
            if let Some(folder) = folder {
                changed |= self.register_folder(folder);
            }
        }
        if focus {
            self.source(false);
            self.scan = None;
            self.folder = directories.first().cloned().or_else(|| {
                let first = paths.first()?.parent()?;
                paths
                    .iter()
                    .all(|p| p.parent() == Some(first))
                    .then(|| first.to_owned())
            });
            self.prefs.album_folder = self.folder.clone();
            self.reset_folder_selection();
        }
        if let Some(folder) = &self.folder {
            self.folders.reveal(&self.prefs.album_roots, folder);
        }
        if changed || focus {
            self.save_prefs();
        }
        if !directories.is_empty() || (focus && paths.len() > 64) {
            self.scan = Some(Scan::start(paths, focus, self.prefs.include_subfolders));
            self.status = "正在扫描本地资源库…".into();
        } else {
            self.append(paths.into_iter().filter_map(Item::local).collect(), focus);
        }
    }
    fn append(&mut self, items: Vec<Item>, focus: bool) {
        let first = items
            .iter()
            .find(|i| {
                in_folder(
                    &i.path,
                    self.folder.as_deref(),
                    self.prefs.include_subfolders,
                )
            })
            .cloned();
        for i in items {
            if self.paths.insert(i.path.clone()) {
                self.files.push(i);
            }
        }
        if focus {
            if let Some(i) = first {
                self.source(false);
                self.filter.clear();
                self.search.clear();
                self.select(i, false);
            } else {
                self.status = "未找到支持的照片或视频".into();
            }
        }
    }
    pub(super) fn refresh_files(&mut self) {
        if self.checking.is_some() {
            return;
        }
        self.thumbs.reset(false);
        let paths = self.paths.clone();
        let (tx, rx) = mpsc::channel();
        self.checking = Some(rx);
        thread::spawn(move || {
            let missing = paths.into_iter().filter(|p| !p.is_file()).collect();
            let _ = tx.send(missing);
        });
        self.folders.refresh();
        let folders = self
            .folder
            .clone()
            .map(|p| vec![p])
            .unwrap_or_else(|| self.prefs.album_roots.clone());
        if !folders.is_empty() {
            self.scan = Some(Scan::start(folders, false, self.prefs.include_subfolders));
            self.status = "正在扫描本地资源库…".into();
        }
    }
    pub(super) fn scan_next(&mut self, ctx: &egui::Context) {
        if self.folders.poll() {
            ctx.request_repaint();
        }
        if let Some(rx) = &self.checking
            && let Ok(missing) = rx.try_recv()
        {
            self.checking = None;
            if !missing.is_empty() {
                self.files.retain(|i| !missing.contains(&i.path));
                self.reindex_files();
                if !self.card {
                    self.selected
                        .retain(|key| !missing.contains(Path::new(key)));
                    if self
                        .current
                        .as_ref()
                        .is_some_and(|i| missing.contains(&i.path))
                    {
                        self.current = None;
                        self.clear_image();
                    }
                }
            }
        }
        let Some(mut scan) = self.scan.take() else {
            return;
        };
        for _ in 0..2 {
            match scan.batches.try_recv() {
                Ok(items) => {
                    self.append(items, scan.focus && !scan.found);
                    scan.found = true;
                    ctx.request_repaint();
                }
                Err(mpsc::TryRecvError::Empty) => break,
                Err(mpsc::TryRecvError::Disconnected) => {
                    if let Some(error) = scan.error.lock().unwrap().take() {
                        self.status = format!("部分目录未能读取 · {error}");
                    } else if self.status == "正在扫描本地资源库…" {
                        self.status = if scan.found {
                            format!("本地资源库 · {} 项", self.files.len())
                        } else {
                            "未找到可读取的照片或视频".into()
                        };
                    }
                    return;
                }
            }
        }
        self.scan = Some(scan);
    }
    pub(super) fn reindex_files(&mut self) {
        self.paths = self.files.iter().map(|i| i.path.clone()).collect();
        self.index = Index::default();
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn reuse_index_and_bound_thumbnail_work() {
        let mut items: Vec<_> = (0..50_000)
            .map(|i| Item {
                name: format!("DSC_{i:05}.NEF"),
                ..Default::default()
            })
            .collect();
        let mut index = Index::default();
        let key = (false, 2, "RAW".to_owned(), String::new(), None, false);
        let order = index.update(&items, key.clone());
        assert_eq!(order.len(), 50_000);
        assert!(Arc::ptr_eq(&order, &index.update(&items, key.clone())));
        items.push(Item {
            name: "A.NEF".into(),
            ..Default::default()
        });
        assert_eq!(index.update(&items, key)[0], 50_000);
        assert_eq!(
            index
                .update(
                    &items,
                    (false, 2, "RAW".into(), "dsc_002".into(), None, false)
                )
                .len(),
            100
        );
        let mut cache = Thumbnails::default();
        for i in 0..2000 {
            cache.reserve(&i.to_string(), false);
            cache.reserve(&format!("card:{i}"), true);
        }
        assert_eq!(cache.pending.len(), 5);
        cache.reset(true);
        assert_eq!(cache.pending.len(), 4);
        let ctx = egui::Context::default();
        cache.reset(false);
        for i in 0..421 {
            let k = i.to_string();
            assert!(cache.reserve(&k, false));
            if i == 420 {
                assert!(cache.get("0").is_some());
            }
            cache.finish(&ctx, k, Some(RgbImage::new(1, 1)));
        }
        assert_eq!(cache.ready.len(), 420);
        assert!(cache.get("0").is_some() && cache.get("1").is_none());
    }
    #[test]
    fn index_scope_changes_do_not_leak_sibling_folders() {
        let root = PathBuf::from("photos/trip");
        let paths = [
            root.join("one.jpg"),
            root.join("child/two.jpg"),
            PathBuf::from("photos/trip-other/three.jpg"),
        ];
        let items: Vec<_> = paths
            .into_iter()
            .enumerate()
            .map(|(n, path)| Item {
                path,
                name: format!("{n}.jpg"),
                ..Default::default()
            })
            .collect();
        let mut index = Index::default();
        let direct = (
            false,
            2,
            String::new(),
            String::new(),
            Some(root.clone()),
            false,
        );
        assert_eq!(&**index.update(&items, direct.clone()), &[0]);
        let mut recursive = direct.clone();
        recursive.5 = true;
        assert_eq!(&**index.update(&items, recursive), &[0, 1]);
        assert_eq!(&**index.update(&items, direct), &[0]);
        let child = (
            false,
            2,
            String::new(),
            String::new(),
            Some(root.join("child")),
            false,
        );
        assert_eq!(&**index.update(&items, child), &[1]);
    }

    #[test]
    fn recursive_folders_selection_and_legacy_preferences() -> Result<()> {
        let old: Prefs = serde_json::from_str(r#"{"heartbeat":30}"#)?;
        assert!(old.album_roots.is_empty() && !old.include_subfolders);
        assert_eq!(old.heartbeat, 30);
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        let child = dir.join("child");
        let deep = child.join("deep");
        let empty = dir.join("empty");
        fs::create_dir_all(&deep)?;
        fs::create_dir(&empty)?;
        let photos = [
            dir.join("one.png"),
            child.join("two.png"),
            deep.join("three.png"),
        ];
        for path in &photos {
            RgbImage::new(8, 8).save(path)?;
        }
        let ctx = egui::Context::default();
        let mut app = Studio::with_prefs(&ctx, vec![], Prefs::default());
        let wait = |app: &mut Studio| {
            let start = Instant::now();
            while app.scan.is_some() {
                app.messages(&ctx);
                assert!(start.elapsed() < Duration::from_secs(5));
                thread::sleep(Duration::from_millis(5));
            }
        };
        app.add(vec![dir.clone()], true);
        wait(&mut app);
        assert_eq!(app.visible().len(), 1);
        assert_eq!(app.prefs.album_roots.as_slice(), std::slice::from_ref(&dir));
        app.prefs.include_subfolders = true;
        app.choose_folder(dir.clone());
        wait(&mut app);
        assert_eq!(app.visible().len(), 3);
        app.all();
        assert_eq!(app.picked().len(), 3);
        app.prefs.include_subfolders = false;
        app.choose_folder(child.clone());
        wait(&mut app);
        assert_eq!(app.visible().len(), 1);
        app.all();
        assert_eq!(app.picked()[0].path, photos[1]);
        // Rapid folder changes drop old batches and cancel their worker.
        app.choose_folder(empty.clone());
        let cancellation = app.scan.as_ref().unwrap().cancelled.clone();
        app.choose_folder(dir.clone());
        assert!(cancellation.load(Ordering::Relaxed));
        wait(&mut app);
        assert_eq!(app.visible().len(), 1);
        let original = Item::local(photos[0].clone()).unwrap();
        let alternate = Item::local(PathBuf::from(
            photos[0].to_string_lossy().replace('\\', "/"),
        ))
        .unwrap();
        assert_eq!(original.key(), alternate.key());
        app.folders.request(&dir);
        let start = Instant::now();
        while !matches!(app.folders.entry(&dir), Some(albums::Directory::Ready(_))) {
            app.folders.poll();
            assert!(start.elapsed() < Duration::from_secs(5));
            thread::sleep(Duration::from_millis(5));
        }
        app.folders.expanded.remove(&child);
        let draw = |app: &mut Studio, events| {
            ctx.run(
                egui::RawInput {
                    screen_rect: Some(egui::Rect::from_min_size(
                        egui::Pos2::ZERO,
                        Vec2::new(1440., 900.),
                    )),
                    events,
                    ..Default::default()
                },
                |ctx| app.interface(ctx),
            )
        };
        draw(&mut app, vec![]);
        let output = draw(&mut app, vec![]);
        let text = output
            .shapes
            .iter()
            .find_map(|s| match &s.shape {
                egui::Shape::Text(t) if t.galley.job.text == "child" => {
                    Some(egui::Rect::from_min_size(t.pos, t.galley.size()))
                }
                _ => None,
            })
            .expect("folder name should be visible in the tree");
        let click = |app: &mut Studio, pos| {
            draw(
                app,
                vec![
                    egui::Event::PointerMoved(pos),
                    egui::Event::PointerButton {
                        pos,
                        button: egui::PointerButton::Primary,
                        pressed: true,
                        modifiers: egui::Modifiers::NONE,
                    },
                ],
            );
            draw(
                app,
                vec![egui::Event::PointerButton {
                    pos,
                    button: egui::PointerButton::Primary,
                    pressed: false,
                    modifiers: egui::Modifiers::NONE,
                }],
            );
        };
        click(&mut app, egui::pos2(text.left() - 37., text.center().y));
        assert!(app.folders.expanded.contains(&child));
        assert_eq!(
            app.folder.as_ref(),
            Some(&dir),
            "the disclosure arrow must not change the selected album"
        );
        click(&mut app, text.center());
        assert_eq!(app.folder.as_ref(), Some(&child));
        wait(&mut app);
        assert_eq!(app.visible().len(), 1);
        let restored: Prefs = serde_json::from_slice(&serde_json::to_vec(&app.prefs)?)?;
        assert_eq!(restored.album_folder.as_ref(), Some(&child));
        assert!(!restored.include_subfolders);
        let mut reload = Studio::with_prefs(&ctx, vec![], restored);
        wait(&mut reload);
        assert_eq!(reload.folder.as_ref(), Some(&child));
        assert_eq!(reload.visible().len(), 1);
        for _ in 0..10 {
            reload.messages(&ctx);
            thread::sleep(Duration::from_millis(5));
        }
        drop(reload);
        app.show_local_library();
        assert!(app.folder.is_none());
        assert_eq!(app.visible().len(), 3);
        app.folder = Some(child.clone());
        app.prefs.album_folder = Some(child.clone());
        app.card = true;
        app.selected = HashSet::from(["card:1".to_owned()]);
        app.remove_album(&dir);
        assert!(app.prefs.album_roots.is_empty() && app.files.is_empty());
        assert!(app.folder.is_none() && app.prefs.album_folder.is_none());
        assert!(
            app.card && app.selected.contains("card:1"),
            "removing a local root must not disrupt camera selection"
        );
        assert!(
            photos.iter().all(|path| path.is_file()),
            "removing a root must never delete originals"
        );
        // All preview jobs above use tiny files; drain the active one before cleanup.
        for _ in 0..25 {
            app.messages(&ctx);
            thread::sleep(Duration::from_millis(5));
        }
        drop(app);
        for path in photos {
            fs::remove_file(path)?;
        }
        fs::remove_dir(empty)?;
        fs::remove_dir(deep)?;
        fs::remove_dir(child)?;
        fs::remove_dir(dir)?;
        Ok(())
    }

    #[test]
    fn folder_batches() -> Result<()> {
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        fs::create_dir(&dir)?;
        for i in 0..270 {
            fs::write(dir.join(format!("{i}.jpg")), [])?;
        }
        let s = Scan::start(vec![dir.clone()], true, false);
        let sizes: Vec<_> = s.batches.iter().map(|b| b.len()).collect();
        assert_eq!(sizes, [256, 14]);
        for i in 0..270 {
            fs::remove_file(dir.join(format!("{i}.jpg")))?;
        }
        fs::remove_dir(dir)?;
        Ok(())
    }
}
