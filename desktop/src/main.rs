#![windows_subsystem = "windows"]
mod albums;
mod camera;
mod chrome;
mod detail;
mod library;
mod panels;
mod photo;
mod route;
mod service;
mod settings;
mod surface;
mod ui;
use ab_glyph::FontArc;
use anyhow::Result;
use camera::{Cmd, Link, Property};
use eframe::egui::{self, TextureHandle, Vec2};
use image::{DynamicImage, RgbImage};
use photo::{Edit, Pixels};
use serde::{Deserialize, Serialize};
use service::{Config, Recipe};
use std::{
    collections::{HashMap, HashSet},
    fs,
    path::{Path, PathBuf},
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
        mpsc::{self, Receiver, Sender},
    },
    thread,
    time::{Duration, SystemTime, UNIX_EPOCH},
};
fn home() -> PathBuf {
    PathBuf::from(std::env::var_os("LOCALAPPDATA").unwrap_or_default()).join("NikonLink")
}
fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}
fn persist(name: &str, data: &[u8]) -> Result<()> {
    let dir = home();
    fs::create_dir_all(&dir)?;
    let temp = dir.join(format!("{}.tmp", uuid::Uuid::new_v4()));
    fs::write(&temp, data)?;
    fs::rename(temp, dir.join(name))?;
    Ok(())
}
fn ext(p: &Path) -> String {
    p.extension()
        .unwrap_or_default()
        .to_string_lossy()
        .to_ascii_uppercase()
}
fn unique(dir: &Path, name: &str) -> PathBuf {
    let p = dir.join(name);
    if !p.exists() {
        return p;
    }
    let stem = p.file_stem().unwrap_or_default().to_string_lossy();
    let suffix = p.extension().unwrap_or_default().to_string_lossy();
    for n in 1.. {
        let file = dir.join(format!("{stem} ({n}).{suffix}"));
        if !file.exists() {
            return file;
        }
    }
    unreachable!()
}
#[derive(Default, Clone, Eq, PartialEq, Hash, Debug)]
struct Item {
    name: String,
    path: PathBuf,
    size: u64,
    date: String,
    handle: u32,
    group: String,
}
impl Item {
    fn local(path: PathBuf) -> Option<Self> {
        let path = std::path::absolute(&path).ok()?;
        if !matches!(
            ext(&path).as_str(),
            "JPG"
                | "JPEG"
                | "PNG"
                | "TIF"
                | "TIFF"
                | "BMP"
                | "WEBP"
                | "NEF"
                | "NRW"
                | "DNG"
                | "MOV"
                | "MP4"
                | "AVI"
        ) {
            return None;
        }
        let m = path.metadata().ok()?;
        if !m.is_file() {
            return None;
        }
        Some(Self {
            name: path.file_name()?.to_string_lossy().into_owned(),
            size: m.len(),
            date: format!(
                "{:016}",
                m.modified()
                    .ok()?
                    .duration_since(UNIX_EPOCH)
                    .unwrap_or_default()
                    .as_millis()
            ),
            path,
            ..Default::default()
        })
    }
    fn format(&self) -> String {
        ext(Path::new(&self.name))
    }
    fn video(&self) -> bool {
        matches!(self.format().as_str(), "MOV" | "MP4" | "AVI")
    }
    fn stem(&self) -> String {
        Path::new(&self.name)
            .file_stem()
            .unwrap_or_default()
            .to_string_lossy()
            .to_uppercase()
    }
    fn key(&self) -> String {
        if self.handle != 0 {
            format!("card:{}", self.handle)
        } else {
            self.path.to_string_lossy().into_owned()
        }
    }
}
type Meta = Vec<(String, String)>;
type Histogram = [[u32; 128]; 3];
struct PreviewJob {
    src: Arc<Pixels>,
    edit: Edit,
    revision: u64,
}
struct Preview {
    src: Arc<Pixels>,
    image: RgbImage,
    hist: Histogram,
    revision: u64,
}
// Coalesce slider motion; never queue a full-resolution image for every mouse movement.
fn preview_worker(
    font: Option<FontArc>,
    tx: Sender<Msg>,
    ctx: egui::Context,
) -> Sender<PreviewJob> {
    let (send, rx) = mpsc::channel::<PreviewJob>();
    thread::spawn(move || {
        while let Ok(mut job) = rx.recv() {
            while let Ok(newer) = rx.try_recv() {
                job = newer;
            }
            let PreviewJob {
                src,
                edit,
                revision,
            } = job;
            let image =
                DynamicImage::ImageRgb16(edit.render((*src).clone(), font.as_ref())).into_rgb8();
            let mut hist = [[0; 128]; 3];
            for p in image.pixels() {
                for i in 0..3 {
                    hist[i][p[i] as usize / 2] += 1;
                }
            }
            if tx
                .send(Msg::Rendered(Box::new(Preview {
                    src,
                    image,
                    hist,
                    revision,
                })))
                .is_err()
            {
                break;
            }
            ctx.request_repaint();
        }
    });
    send
}
enum Msg {
    Info(String),
    Connected(camera::BodyInfo, String, bool),
    Storage(Vec<camera::Capacity>),
    Heartbeat,
    Disconnected(String),
    Props(Vec<Property>),
    Live(bool),
    Reconnecting(usize, u32, String, bool),
    CardItem(Item),
    NewPhoto(Item),
    ResetCard(usize),
    CardImage(u32, bool, RgbImage),
    Removed(u32),
    Downloaded(u32, PathBuf),
    TransferDone(String),
    Thumb(String, Option<RgbImage>),
    Rendered(Box<Preview>),
    Opened(
        String,
        photo::Develop,
        Result<(Arc<Pixels>, Arc<Pixels>, Meta)>,
    ),
    Exported(Vec<PathBuf>, String),
    Catalog(Vec<Recipe>),
    CloudDone(Result<()>),
    Models(String, String, Result<Vec<(String, String)>>),
    Generated(Result<service::Generated>),
}
#[derive(Serialize, Deserialize)]
#[serde(default)]
struct Prefs {
    keep_alive: bool,
    heartbeat: u32,
    retry: bool,
    rejoin: bool,
    light: bool,
    ap: bool,
    ip: String,
    sta: String,
    output: PathBuf,
    favorites: Vec<String>,
    pair: bool,
    quality: u8,
    format: usize,
    grid_size: usize,
    view: usize,
    sort: usize,
    album_roots: Vec<PathBuf>,
    album_folder: Option<PathBuf>,
    include_subfolders: bool,
}
impl Default for Prefs {
    fn default() -> Self {
        Self {
            keep_alive: true,
            heartbeat: 15,
            retry: true,
            rejoin: false,
            light: false,
            ap: true,
            ip: "192.168.1.1".into(),
            sta: String::new(),
            output: PathBuf::from(std::env::var_os("USERPROFILE").unwrap_or_default())
                .join("Pictures/NikonLink"),
            favorites: vec![],
            pair: true,
            quality: 1,
            format: 0,
            grid_size: 185,
            view: 0,
            sort: 0,
            album_roots: vec![],
            album_folder: None,
            include_subfolders: false,
        }
    }
}
impl Prefs {
    const INTERVALS: [u32; 4] = [10, 15, 30, 60];
    fn effective_heartbeat(&self) -> u32 {
        if self.keep_alive { self.heartbeat } else { 0 }
    }
}
struct Studio {
    prefs: Prefs,
    tx: Sender<Msg>,
    rx: Receiver<Msg>,
    thumb_tx: Sender<Item>,
    open_tx: Sender<(Item, photo::Develop)>,
    font: Option<FontArc>,
    logo: TextureHandle,
    left: bool,
    right: bool,
    tab: usize,
    card: bool,
    files: Vec<Item>,
    remote: Vec<Item>,
    card_handles: HashSet<u32>,
    selected: HashSet<String>,
    current: Option<Item>,
    filter: String,
    search: String,
    status: String,
    connection_error: Option<String>,
    thumbs: library::Thumbnails,
    index: library::Index,
    paths: HashSet<PathBuf>,
    scan: Option<library::Scan>,
    checking: Option<Receiver<HashSet<PathBuf>>>,
    saved: HashMap<u32, PathBuf>,
    folder: Option<PathBuf>,
    folders: albums::Folders,
    link: Option<Link>,
    last_beat: Option<std::time::Instant>,
    route_label: String,
    can_rejoin: bool,
    model: String,
    body: camera::BodyInfo,
    cards: Vec<camera::Capacity>,
    props: Vec<Property>,
    live: bool,
    frame: Option<TextureHandle>,
    count: u32,
    seconds: u64,
    transfer: bool,
    delete: Vec<Item>,
    src: Option<Arc<Pixels>>,
    render_tx: Sender<PreviewJob>,
    revision: u64,
    rendered: u64,
    reference_image: Option<RgbImage>,
    developed: photo::Develop,
    meta: Meta,
    original: Option<TextureHandle>,
    preview: Option<TextureHandle>,
    hist: Histogram,
    edit: Edit,
    undo: Vec<Edit>,
    redo: Vec<Edit>,
    drag: Option<Edit>,
    full: Option<Arc<Pixels>>,
    baseline: Option<Arc<Pixels>>,
    detail: detail::Detail,
    zoom: Option<f32>,
    scale: f32,
    pan: Vec2,
    compare: bool,
    export: bool,
    cancel: Arc<AtomicBool>,
    band: usize,
    curve: usize,
    inspector: usize,
    recipes: Vec<Recipe>,
    cloud_busy: bool,
    cloud_find: String,
    fav_only: bool,
    cloud_sort: usize,
    cfg: Config,
    settings: bool,
    ai_notice: String,
    settings_page: usize,
    about: bool,
    confirm: String,
    template: usize,
    prompt: String,
    reference: bool,
    generating: bool,
    ratio: String,
    res: String,
    model_filter: String,
    syncing: HashSet<String>,
}
fn texture(ctx: &egui::Context, im: &RgbImage) -> TextureHandle {
    ctx.load_texture(
        "NikonLink",
        egui::ColorImage::from_rgb([im.width() as usize, im.height() as usize], im.as_raw()),
        egui::TextureOptions::LINEAR,
    )
}
impl Studio {
    fn new(ctx: &egui::Context, args: Vec<PathBuf>) -> Self {
        let prefs: Prefs = fs::read(home().join("workspace.json"))
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default();
        Self::with_prefs(ctx, args, prefs)
    }
    fn with_prefs(ctx: &egui::Context, args: Vec<PathBuf>, mut prefs: Prefs) -> Self {
        if !Prefs::INTERVALS.contains(&prefs.heartbeat) {
            prefs.heartbeat = 15;
        }
        prefs.format = prefs.format.min(2);
        prefs.sort = prefs.sort.min(3);
        prefs.grid_size = prefs.grid_size.clamp(135, 335);
        prefs.view = prefs.view.min(2);
        let font = ui::style(ctx, prefs.light);
        let (tx, rx) = mpsc::channel();
        let (thumb_tx, tr) = mpsc::channel::<Item>();
        let (open_tx, or) = mpsc::channel::<(Item, photo::Develop)>();
        let tr = Arc::new(std::sync::Mutex::new(tr));
        for _ in 0..2 {
            let (out, tr, ctx) = (tx.clone(), tr.clone(), ctx.clone());
            thread::spawn(move || {
                loop {
                    let job = tr.lock().unwrap().recv();
                    let Ok(it) = job else {
                        break;
                    };
                    let im = photo::thumbnail(&it.path).ok();
                    if out.send(Msg::Thumb(it.key(), im)).is_err() {
                        break;
                    }
                    ctx.request_repaint();
                }
            });
        }
        let out = tx.clone();
        let wake = ctx.clone();
        thread::spawn(move || {
            while let Ok(mut job) = or.recv() {
                while let Ok(new) = or.try_recv() {
                    job = new
                }
                let (it, raw) = job;
                let res = photo::develop(&it.path, raw).map(|img| {
                    let mut meta = vec![(
                        "分辨率".into(),
                        format!("{} × {}", img.width(), img.height()),
                    )];
                    meta.extend(photo::metadata(&it.path));
                    let small = (img.width().max(img.height()) > 1920)
                        .then(|| Arc::new(img.thumbnail(1920, 1920).into_rgb16()));
                    let full = Arc::new(img.into_rgb16());
                    (small.unwrap_or_else(|| full.clone()), full, meta)
                });
                if out.send(Msg::Opened(it.key(), raw, res)).is_err() {
                    break;
                }
                wake.request_repaint();
            }
        });
        let logo = texture(
            ctx,
            &image::load_from_memory(include_bytes!("../../docs/brand.png"))
                .unwrap()
                .to_rgb8(),
        );
        let mut status = "就绪".to_string();
        let cfg = Config::load().unwrap_or_else(|e| {
            status = format!("AI 配置读取失败：{e}");
            Config::empty()
        });
        let render_tx = preview_worker(font.clone(), tx.clone(), ctx.clone());
        let mut app = Self {
            render_tx,
            revision: 0,
            rendered: 0,
            reference_image: None,
            developed: photo::Develop::default(),
            prefs,
            tx,
            rx,
            thumb_tx,
            open_tx,
            font: font.clone(),
            logo,
            left: true,
            right: true,
            tab: 0,
            card: false,
            files: vec![],
            remote: vec![],
            card_handles: HashSet::new(),
            selected: HashSet::new(),
            current: None,
            filter: String::new(),
            search: String::new(),
            status,
            connection_error: None,
            thumbs: Default::default(),
            index: Default::default(),
            paths: HashSet::new(),
            scan: None,
            checking: None,
            saved: HashMap::new(),
            folder: None,
            folders: Default::default(),
            link: None,
            last_beat: None,
            route_label: String::new(),
            can_rejoin: false,
            model: String::new(),
            body: Default::default(),
            cards: vec![],
            props: vec![],
            live: false,
            frame: None,
            count: 5,
            seconds: 5,
            transfer: false,
            delete: vec![],
            src: None,
            meta: vec![],
            original: None,
            preview: None,
            hist: [[0; 128]; 3],
            edit: Edit::default(),
            undo: vec![],
            redo: vec![],
            drag: None,
            full: None,
            baseline: None,
            detail: detail::Detail::new(ctx.clone(), font.clone()),
            zoom: None,
            scale: 1.,
            pan: Vec2::ZERO,
            compare: false,
            export: false,
            cancel: Arc::default(),
            band: 0,
            curve: 0,
            inspector: 0,
            recipes: service::catalog(),
            cloud_busy: false,
            cloud_find: String::new(),
            fav_only: false,
            cloud_sort: 0,
            cfg,
            settings: false,
            ai_notice: String::new(),
            settings_page: 0,
            about: false,
            confirm: String::new(),
            template: 0,
            prompt: String::new(),
            reference: false,
            generating: false,
            ratio: "1:1".into(),
            res: "1K".into(),
            model_filter: String::new(),
            syncing: HashSet::new(),
        };
        app.prefs.album_roots.truncate(128);
        if args.is_empty() {
            let roots = app.prefs.album_roots.clone();
            if let Some(folder) = app
                .prefs
                .album_folder
                .clone()
                .filter(|p| roots.iter().any(|root| p.starts_with(root)))
            {
                app.folders.reveal(&roots, &folder);
                app.choose_folder(folder);
            } else if !roots.is_empty() {
                app.add(roots, false);
            }
        }
        if !args.is_empty() {
            let single = args.len() == 1 && args[0].is_file();
            app.add(args, true);
            if single {
                app.go(2)
            }
        }
        app
    }
    fn save_prefs(&self) {
        #[cfg(not(test))]
        if let Ok(v) = serde_json::to_vec(&self.prefs) {
            let _ = persist("workspace.json", &v);
        }
    }
    fn send(&self, command: Cmd) {
        if let Some(l) = &self.link {
            l.send(command)
        }
    }
    fn go(&mut self, t: usize) {
        if self.tab == 1 && t != 1 {
            self.send(Cmd::Live(false, 0));
            self.frame = None
        }
        self.tab = t;
        self.compare = false;
        if t == 3
            && (self.recipes.is_empty() || self.recipes.iter().any(|r| r.params.is_empty()))
            && !self.cloud_busy
        {
            self.refresh_cloud()
        }
    }
    fn refresh_cloud(&mut self) {
        self.cloud_busy = true;
        let tx = self.tx.clone();
        let old = self.recipes.clone();
        thread::spawn(move || {
            let r = service::cloud(&tx, old);
            let _ = tx.send(Msg::CloudDone(r));
        });
    }
    fn source(&mut self, card: bool) {
        if card != self.card {
            if let Some(scan) = &mut self.scan {
                scan.cancel_focus();
            }
            self.selected.clear();
            self.clear_image();
            self.current = None;
            self.card = card;
            self.search.clear();
            self.filter.clear()
        }
        self.go(0)
    }
    fn clear_image(&mut self) {
        self.meta.clear();
        self.src = None;
        self.reference_image = None;
        self.preview = None;
        self.original = None;
        self.hist = [[0; 128]; 3];
        self.full = None;
        self.baseline = None;
        self.detail.invalidate();
        self.zoom = None;
        self.scale = 1.;
        self.pan = Vec2::ZERO;
    }
    fn select(&mut self, it: Item, multi: bool) {
        let key = it.key();
        if !multi {
            self.selected.clear()
        }
        if !self.selected.insert(key.clone()) {
            self.selected.remove(&key);
            if self.current.as_ref() == Some(&it)
                && let Some(next) = self.picked().pop()
            {
                self.selected.remove(&next.key());
                self.select(next, true);
            }
            return;
        }
        self.focus_item(it);
    }
    fn focus_item(&mut self, it: Item) {
        if let Some(scan) = &mut self.scan {
            scan.cancel_focus();
        }
        if self.current.as_ref() == Some(&it) && self.preview.is_some() {
            return;
        }
        self.clear_image();
        self.current = Some(it.clone());
        if it.video() {
            self.status = "视频可下载后使用系统播放器打开".into();
            return;
        }
        if it.handle != 0 {
            self.send(Cmd::Thumb(it.handle, true))
        } else {
            self.status = format!("正在读取  {}", it.name);
            // Preserve the real unadjusted original even when inheriting RAW edits from another photo.
            let _ = self.open_tx.send((it, photo::Develop::default()));
        }
    }
    fn items(&self) -> &[Item] {
        if self.card { &self.remote } else { &self.files }
    }
    fn picked(&self) -> Vec<Item> {
        self.items()
            .iter()
            .filter(|i| self.selected.contains(&i.key()))
            .cloned()
            .collect()
    }
    fn step(&mut self, n: isize) {
        let mut v = self.visible();
        let batch = self.selected.len() > 1;
        if batch {
            Arc::make_mut(&mut v).retain(|&i| self.selected.contains(&self.items()[i].key()));
        }
        if v.is_empty() {
            return;
        }
        let i = v
            .iter()
            .position(|&i| Some(&self.items()[i]) == self.current.as_ref())
            .unwrap_or(0);
        let j = (i as isize + n).rem_euclid(v.len() as isize) as usize;
        let it = self.items()[v[j]].clone();
        if batch {
            self.focus_item(it);
        } else {
            self.select(it, false);
        }
    }
    fn download(&mut self) {
        let mut items = self.picked();
        if self.prefs.pair {
            let stems: HashSet<_> = items
                .iter()
                .filter(|i| matches!(i.format().as_str(), "NEF" | "NRW"))
                .map(|i| (i.group.clone(), i.stem()))
                .collect();
            items.extend(
                self.remote
                    .iter()
                    .filter(|i| {
                        !self.selected.contains(&i.key())
                            && matches!(i.format().as_str(), "JPG" | "JPEG")
                            && stems.contains(&(i.group.clone(), i.stem()))
                    })
                    .cloned(),
            );
        }
        if let Some(l) = &self.link {
            l.cancel.store(false, Ordering::Relaxed);
            self.transfer = true;
            l.send(Cmd::Download(items, self.prefs.output.clone()))
        }
    }
    fn export(&mut self) {
        let items: Vec<_> = self
            .picked()
            .into_iter()
            .filter(|i| !i.video() && i.handle == 0)
            .collect();
        if items.is_empty() {
            self.status = "请先选择本地照片".into();
            return;
        }
        let dir = self.prefs.output.clone();
        let edit = self.edit.clone();
        let font = self.font.clone();
        let tx = self.tx.clone();
        let fmt = ["jpg", "png", "tif"][self.prefs.format];
        self.export = true;
        self.cancel.store(false, Ordering::Relaxed);
        let cancel = self.cancel.clone();
        thread::spawn(move || {
            let mut files = vec![];
            let mut errors = vec![];
            for (i, it) in items.iter().enumerate() {
                if cancel.load(Ordering::Relaxed) {
                    break;
                }
                let _ = tx.send(Msg::Info(format!(
                    "正在导出  {}/{}   {}",
                    i + 1,
                    items.len(),
                    it.name
                )));
                match edit.export(&it.path, &dir, fmt, font.as_ref()) {
                    Ok(f) => files.push(f),
                    Err(e) => errors.push(format!("{}: {e:#}", it.name)),
                }
            }
            let status = format!(
                "已导出 {} / {} 项   {}",
                files.len(),
                items.len(),
                errors.first().cloned().unwrap_or_default()
            );
            let _ = tx.send(Msg::Exported(files, status));
        });
    }
    fn redevelop(&mut self) {
        if let Some(i) = &self.current
            && photo::raw(&i.path)
        {
            self.reference_image = None;
            self.detail.invalidate();
            self.status = "正在重新显影 RAW…".into();
            let _ = self.open_tx.send((i.clone(), self.edit.raw));
        }
    }
    fn render(&mut self) {
        if let Some(src) = &self.src {
            self.detail.invalidate();
            self.revision = self.revision.wrapping_add(1);
            let _ = self.render_tx.send(PreviewJob {
                src: src.clone(),
                edit: self.edit.clone(),
                revision: self.revision,
            });
        }
    }
    fn messages(&mut self, ctx: &egui::Context) {
        if let Some(l) = &self.link
            && let Ok(im) = l.frames.try_recv()
            && self.tab == 1
        {
            self.frame = Some(texture(ctx, &im));
        }
        for _ in 0..64 {
            let Ok(m) = self.rx.try_recv() else { break };
            match m {
                Msg::Info(s) => self.status = s,
                Msg::Heartbeat => {
                    self.last_beat = self.prefs.keep_alive.then(std::time::Instant::now)
                }
                Msg::Storage(cards) => self.cards = cards,
                Msg::Connected(body, label, can_rejoin) => {
                    let reconnect = self.connection_error.is_some();
                    self.last_beat = None;
                    self.connection_error = None;
                    self.route_label = label;
                    self.can_rejoin = can_rejoin;
                    self.model = body.model.clone();
                    self.body = body;
                    self.status = "相机已连接，正在读取存储卡".into();
                    if !reconnect || self.tab == 0 && self.current.is_none() {
                        self.source(true);
                    }
                    self.send(Cmd::List)
                }
                Msg::Disconnected(s) => {
                    self.connection_error = self
                        .link
                        .as_ref()
                        .filter(|link| !link.quit.load(Ordering::Relaxed))
                        .map(|_| s.clone());
                    let cancelled = self
                        .link
                        .as_ref()
                        .is_some_and(|l| l.quit.load(Ordering::Relaxed));
                    self.link = None;
                    self.delete.clear();
                    self.live = false;
                    self.transfer = false;
                    self.model.clear();
                    self.cards.clear();
                    self.body = Default::default();
                    self.props.clear();
                    self.frame = None;
                    self.index = Default::default();
                    self.thumbs.reset(true);
                    self.remote.clear();
                    self.card_handles.clear();
                    self.saved.clear();
                    if self.card || self.tab == 1 {
                        self.source(false)
                    }
                    self.status = if cancelled {
                        "已断开相机".into()
                    } else {
                        s
                    }
                }
                Msg::Props(p) => self.props = p,
                Msg::Live(on) => {
                    self.live = on;
                    if !on {
                        self.frame = None
                    }
                }
                Msg::Reconnecting(attempt, wait, reason, joining) => {
                    self.connection_error = Some(format!(
                        "重连 {attempt}/30 · {}\n{reason}",
                        if joining {
                            "正在重新加入原热点"
                        } else {
                            "等待相机与网络恢复"
                        }
                    ));
                    self.model.clear();
                    self.cards.clear();
                    self.body = Default::default();
                    self.live = false;
                    self.transfer = false;
                    self.frame = None;
                    self.props.clear();
                    self.index = Default::default();
                    self.thumbs.reset(true);
                    self.remote.clear();
                    self.card_handles.clear();
                    self.delete.clear();
                    self.saved.clear();
                    if self.card || self.tab == 1 {
                        self.source(false)
                    }
                    self.status = format!("相机断开，{wait} 秒后重连，可在左侧取消");
                }
                Msg::ResetCard(n) => {
                    self.index = Default::default();
                    self.thumbs.reset(true);
                    self.remote.clear();
                    self.card_handles.clear();
                    self.saved.clear();

                    if self.card {
                        self.selected.clear();
                        self.current = None;
                        self.clear_image();
                    }
                    self.status = format!("存储卡 · {n} 个对象")
                }
                Msg::CardItem(i) => {
                    if self.card_handles.insert(i.handle) {
                        self.remote.push(i);
                    }
                }
                Msg::NewPhoto(i) => {
                    if self.card_handles.insert(i.handle) {
                        self.status = format!("拍摄完成 · {} 已加入相机存储卡", i.name);
                        self.remote.push(i);
                    }
                }
                Msg::CardImage(h, big, im) => {
                    if big && self.current.as_ref().is_some_and(|it| it.handle == h) {
                        let limit = ctx.input(|i| i.max_texture_side) as u32;
                        let im = if im.width().max(im.height()) > limit {
                            DynamicImage::ImageRgb8(im)
                                .thumbnail(limit, limit)
                                .into_rgb8()
                        } else {
                            im
                        };
                        self.preview = Some(texture(ctx, &im));
                    } else if !big {
                        self.thumbs.finish(ctx, format!("card:{h}"), Some(im));
                    }
                }
                Msg::Removed(h) => {
                    self.remote.retain(|i| i.handle != h);
                    self.card_handles.remove(&h);
                    self.index = Default::default();
                    self.thumbs.remove(&format!("card:{h}"));
                    self.saved.remove(&h);
                    self.selected.remove(&format!("card:{h}"));
                    if self.current.as_ref().is_some_and(|i| i.handle == h) {
                        self.current = None;
                        self.clear_image();
                    }
                    self.status = "已从存储卡删除".into()
                }
                Msg::Downloaded(h, p) => {
                    self.saved.insert(h, p.clone());
                    self.add(vec![p], false)
                }
                Msg::TransferDone(s) => {
                    self.transfer = false;
                    self.status = s
                }
                Msg::Thumb(k, im) => {
                    self.thumbs.finish(ctx, k, im);
                }
                Msg::Rendered(result) => {
                    // Never flash an old image after a selection change or a new RAW development.
                    if self.revision == result.revision
                        && self
                            .src
                            .as_ref()
                            .is_some_and(|src| Arc::ptr_eq(src, &result.src))
                    {
                        self.rendered = result.revision;
                        self.hist = result.hist;
                        self.preview = Some(texture(ctx, &result.image));
                        if self.developed == self.edit.raw
                            || self
                                .current
                                .as_ref()
                                .is_some_and(|item| !photo::raw(&item.path))
                        {
                            self.reference_image = Some(result.image);
                        }
                    }
                }
                Msg::Opened(k, raw, result) => {
                    let Some(i) = self.current.as_ref().filter(|i| i.key() == k) else {
                        continue;
                    };
                    let stale = photo::raw(&i.path) && raw != self.edit.raw;
                    if stale && raw != photo::Develop::default() {
                        continue;
                    }
                    match result {
                        Ok((im, full, meta)) => {
                            if raw == photo::Develop::default() {
                                self.baseline = Some(full.clone());
                                self.original = Some(texture(
                                    ctx,
                                    &DynamicImage::ImageRgb16((*im).clone()).into_rgb8(),
                                ));
                            }
                            if stale {
                                if self.src.is_none() {
                                    self.redevelop();
                                }
                                continue;
                            }
                            self.meta = meta;
                            self.developed = raw;
                            self.src = Some(im);
                            self.full = Some(full);
                            self.render();
                            self.status = "就绪".into()
                        }
                        Err(e) => self.status = format!("读取失败：{e:#}"),
                    }
                }
                Msg::Exported(paths, s) => {
                    self.export = false;
                    self.status = s;
                    self.add(paths, false)
                }
                Msg::Catalog(v) => self.recipes = v,
                Msg::CloudDone(r) => {
                    self.cloud_busy = false;
                    self.status = match r {
                        Ok(()) => format!(
                            "云创 · 已缓存 {}/{}",
                            self.recipes.iter().filter(|r| !r.params.is_empty()).count(),
                            self.recipes.len()
                        ),
                        Err(e) => format!("云创刷新失败，保留离线缓存：{e}"),
                    }
                }
                Msg::Models(id, key, r) => {
                    self.syncing.remove(&key);
                    if let Some(p) = self
                        .cfg
                        .providers
                        .iter_mut()
                        .find(|p| p.id == id && p.keys.iter().any(|k| k.id == key))
                    {
                        match r {
                            Ok(list) => {
                                self.status = format!("已同步 {} 个模型", list.len());
                                p.update(&key, list)
                            }
                            Err(e) => self.status = format!("模型同步失败：{e}"),
                        }
                        self.ai_notice = self.status.clone();
                    }
                }
                Msg::Generated(r) => {
                    self.generating = false;
                    match r {
                        Ok(result) => {
                            if let Some(k) = self
                                .cfg
                                .providers
                                .iter_mut()
                                .find(|p| p.id == result.provider)
                                .and_then(|p| p.keys.iter_mut().find(|k| k.id == result.key))
                            {
                                k.last_used_at = now();
                                // Record usage without committing any unrelated, unsaved edits.
                                if let Ok(mut saved) = Config::load()
                                    && let Some(stored) = saved
                                        .providers
                                        .iter_mut()
                                        .find(|p| p.id == result.provider)
                                        .and_then(|p| {
                                            p.keys.iter_mut().find(|k| k.id == result.key)
                                        })
                                {
                                    stored.last_used_at = k.last_used_at;
                                    let _ = saved.save();
                                }
                            }
                            let p = result.path;
                            if self.tab != 4 {
                                self.add(vec![p], false);
                                self.status = "AI 生成完成，已添加到本地资源库".into();
                                continue;
                            }
                            self.edit = Edit::default();
                            self.undo.clear();
                            self.redo.clear();
                            self.add(vec![p], true);
                            self.go(2)
                        }
                        Err(e) => self.status = format!("生成失败：{e}"),
                    }
                }
            }
        }
        self.scan_next(ctx);
    }
}
impl eframe::App for Studio {
    fn update(&mut self, ctx: &egui::Context, _: &mut eframe::Frame) {
        self.messages(ctx);
        self.interface(ctx);
        ctx.request_repaint_after(Duration::from_millis(if self.live { 25 } else { 100 }));
    }
    fn on_exit(&mut self, _: Option<&eframe::glow::Context>) {
        self.save_prefs();
        if let Some(l) = &self.link {
            l.quit.store(true, Ordering::Relaxed);
            l.cancel.store(true, Ordering::Relaxed);
            l.send(Cmd::Close);
            for _ in 0..25 {
                if matches!(
                    self.rx.recv_timeout(Duration::from_millis(50)),
                    Ok(Msg::Disconnected(_))
                ) {
                    break;
                }
            }
        }
    }
}
fn main() -> Result<()> {
    let icon = eframe::icon_data::from_png_bytes(include_bytes!("../../docs/brand.png"))?;
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_icon(icon)
            .with_decorations(false)
            .with_resizable(true)
            .with_inner_size([1440., 900.])
            .with_min_inner_size([1040., 650.]),
        centered: true,
        ..Default::default()
    };
    let r = eframe::run_native(
        concat!("NikonLink  ·  影像工作台  ·  v", env!("CARGO_PKG_VERSION")),
        options,
        Box::new(|cc| {
            surface::enable_shadow(cc);
            Ok(Box::new(Studio::new(
                &cc.egui_ctx,
                std::env::args_os().skip(1).map(PathBuf::from).collect(),
            )))
        }),
    );
    if let Err(e) = r {
        rfd::MessageDialog::new()
            .set_title("NikonLink")
            .set_description(e.to_string())
            .show();
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;
    #[test]
    fn workbench_preview_multiselect_and_batch_export() -> Result<()> {
        let ctx = egui::Context::default();
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        let im = DynamicImage::new_rgb16(120, 80);
        let a = photo::save(&im, &dir, "甲.png")?;
        let b = photo::save(&im, &dir, "乙.png")?;
        let mut app = Studio::with_prefs(&ctx, vec![a.clone(), b.clone()], Prefs::default());
        app.prefs = Prefs {
            output: dir.clone(),
            format: 1,
            ..Default::default()
        };
        app.cfg = Config::empty();
        app.cfg.providers.push(service::Provider::template(0));
        app.recipes = vec![Recipe::default()];
        app.all();
        app.step(1);
        assert_eq!(app.current.as_ref().unwrap().path, b);
        assert_eq!(app.selected.len(), 2);
        app.go(2);
        app.edit.tone[0] = 25.;
        app.edit.rotate = 1;
        let wait = |app: &mut Studio, ready: fn(&Studio) -> bool| {
            let start = Instant::now();
            while !ready(app) {
                app.messages(&ctx);
                assert!(start.elapsed() < Duration::from_secs(10), "{}", app.status);
                thread::sleep(Duration::from_millis(5));
            }
        };
        wait(&mut app, |s| s.reference_image.is_some());
        for i in 1..=15 {
            app.edit.tone[0] = i as f32;
            app.render();
        }
        wait(&mut app, |s| s.revision == s.rendered);
        let preview = app.reference_image.clone().unwrap();
        assert_eq!(preview.dimensions(), (80, 120));
        assert_eq!(app.hist[0].iter().sum::<u32>(), 9600);
        // Render every workspace and settings page at both supported window
        // sizes, themes and representative display scales, with a real image.
        for light in [false, true] {
            ui::theme(&ctx, light);
            app.prefs.light = light;
            for dpi in [1., 1.5, 2.] {
                ctx.set_pixels_per_point(dpi);
                for size in [Vec2::new(1040., 650.), Vec2::new(1440., 900.)] {
                    for page in 0_usize..12 {
                        app.settings = (5..11).contains(&page);
                        app.about = page == 11;
                        app.settings_page = page.saturating_sub(5);
                        app.tab = page.min(4);
                        for _ in 0..2 {
                            let output = ctx.run(
                                egui::RawInput {
                                    screen_rect: Some(egui::Rect::from_min_size(
                                        egui::Pos2::ZERO,
                                        size,
                                    )),
                                    ..Default::default()
                                },
                                |ctx| {
                                    app.interface(ctx);
                                    // Panel geometry belongs to the active pass, not to
                                    // Context after run() has moved the pass state out.
                                    let center = ctx.available_rect();
                                    assert!(center.is_finite() && center.width() > 200. && center.height() > 300.,
                                        "theme={light}, dpi={dpi}, size={size:?}, page={page}, center={center:?}");
                                },
                            );
                            assert!(!output.shapes.is_empty());
                            for primitive in ctx.tessellate(output.shapes, output.pixels_per_point)
                            {
                                if let egui::epaint::Primitive::Mesh(mesh) = primitive.primitive {
                                    assert!(mesh.vertices.iter().all(|v| v.pos.is_finite()));
                                }
                            }
                        }
                    }
                }
            }
        }
        app.settings = false;
        app.about = false;
        app.export();
        wait(&mut app, |s| !s.export);
        assert_eq!(app.files.len(), 4);
        for it in &app.files[2..] {
            assert_eq!(photo::decode(&it.path)?.into_rgb8(), preview);
        }
        assert_eq!(photo::decode(&a)?.into_rgb16(), im.to_rgb16());
        for it in &app.files {
            fs::remove_file(&it.path)?;
        }
        fs::remove_dir(dir)?;
        Ok(())
    }
}
