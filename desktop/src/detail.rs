//! Full-resolution development stays off the UI thread. Only visible tiles cross
//! the CPU/GPU boundary, including for sensors wider than the GPU texture limit.
use super::*;
use egui::{Color32, ColorImage, Painter, Rect, TextureOptions, pos2, vec2};
use std::sync::atomic::AtomicU64;
const SIDE: u32 = 512;
type Tile = (u32, u32);
struct Request {
    generation: u64,
    src: Arc<Pixels>,
    edit: Option<Edit>,
    half: bool,
    wanted: Vec<Tile>,
}
struct Ready {
    generation: u64,
    tile: Tile,
    pixels: ColorImage,
    uv: Rect,
}
fn extract(im: &RgbImage, (x, y): Tile) -> (ColorImage, Rect) {
    // A one-pixel gutter lets bilinear sampling cross tile boundaries.
    let (w, h) = im.dimensions();
    let (l, t) = (x.saturating_sub(1), y.saturating_sub(1));
    let (r, b) = ((x + SIDE + 1).min(w), (y + SIDE + 1).min(h));
    let mut bytes = Vec::with_capacity(((r - l) * (b - t) * 3) as usize);
    for row in t..b {
        bytes.extend_from_slice(
            &im.as_raw()[((row * w + l) * 3) as usize..((row * w + r) * 3) as usize],
        );
    }
    let uv = |a: u32, c: u32| {
        pos2(
            (a - l) as f32 / (r - l) as f32,
            (c - t) as f32 / (b - t) as f32,
        )
    };
    (
        ColorImage::from_rgb([(r - l) as usize, (b - t) as usize], &bytes),
        Rect::from_min_max(uv(x, y), uv((x + SIDE).min(w), (y + SIDE).min(h))),
    )
}
pub struct Detail {
    tx: Sender<Request>,
    rx: Receiver<Ready>,
    generation: Arc<AtomicU64>,
    mode: Option<(bool, bool)>,
    tiles: HashMap<Tile, (TextureHandle, Rect)>,
    pending: HashSet<Tile>,
    pub loading: bool,
}
impl Detail {
    pub fn new(ctx: egui::Context, font: Option<FontArc>) -> Self {
        let (tx, requests) = mpsc::channel::<Request>();
        let (out, rx) = mpsc::sync_channel(6);
        let generation = Arc::new(AtomicU64::new(1));
        let active = generation.clone();
        thread::spawn(move || {
            let mut cache = None;
            loop {
                let mut job = match requests.recv_timeout(Duration::from_secs(2)) {
                    Ok(job) => job,
                    Err(mpsc::RecvTimeoutError::Disconnected) => break,
                    Err(mpsc::RecvTimeoutError::Timeout) => {
                        if matches!(cache,Some((id,_)) if id!=active.load(Ordering::Relaxed)) {
                            cache = None;
                        }
                        continue;
                    }
                };
                while let Ok(new) = requests.try_recv() {
                    job = new;
                }
                let stale = || active.load(Ordering::Relaxed) != job.generation;
                if stale() {
                    continue;
                }
                if !matches!(cache,Some((id,_)) if id==job.generation) {
                    drop(cache.take());
                    let pixels = match job.edit {
                        Some(edit) => edit.render((*job.src).clone(), font.as_ref()),
                        None => (*job.src).clone(),
                    };
                    if stale() {
                        continue;
                    }
                    let mut rgb = DynamicImage::ImageRgb16(pixels).into_rgb8();
                    if job.half {
                        rgb = image::imageops::thumbnail(
                            &rgb,
                            rgb.width().div_ceil(2),
                            rgb.height().div_ceil(2),
                        );
                    }
                    cache = Some((job.generation, rgb));
                }
                let im = &cache.as_ref().unwrap().1;
                for tile in job.wanted {
                    if stale() {
                        break;
                    }
                    let (pixels, uv) = extract(im, tile);
                    if out
                        .send(Ready {
                            generation: job.generation,
                            tile,
                            pixels,
                            uv,
                        })
                        .is_err()
                    {
                        return;
                    }
                    ctx.request_repaint();
                }
            }
        });
        Self {
            tx,
            rx,
            generation,
            mode: None,
            tiles: HashMap::new(),
            pending: HashSet::new(),
            loading: false,
        }
    }
    pub fn invalidate(&mut self) {
        self.generation.fetch_add(1, Ordering::Relaxed);
        self.mode = None;
        self.tiles.clear();
        self.pending.clear();
        self.loading = false;
        while self.rx.try_recv().is_ok() {}
    }
    pub fn paint(
        &mut self,
        p: &Painter,
        img: Rect,
        src: &Arc<Pixels>,
        edit: Option<&Edit>,
        (w, h): (u32, u32),
        scale: f32,
    ) {
        let half = scale < 0.46;
        let mode = (edit.is_none(), half);
        if self.mode != Some(mode) {
            self.invalidate();
            self.mode = Some(mode);
        }
        let generation = self.generation.load(Ordering::Relaxed);
        let (w, h) = if half {
            (w.div_ceil(2), h.div_ceil(2))
        } else {
            (w, h)
        };
        let step = img.size() / vec2(w as f32, h as f32);
        let visible = p.clip_rect().intersect(img);
        if !visible.is_positive() {
            return;
        }
        let start = (visible.min - img.min) / step;
        let end = (visible.max - img.min) / step;
        let mut wanted = Vec::new();
        for y in (start.y as u32 / SIDE * SIDE..(end.y.ceil() as u32).min(h)).step_by(SIDE as usize)
        {
            for x in
                (start.x as u32 / SIDE * SIDE..(end.x.ceil() as u32).min(w)).step_by(SIDE as usize)
            {
                wanted.push((x, y));
            }
        }
        // Keep a small pan buffer without letting an entire card accumulate on the GPU.
        if self.tiles.len() > wanted.len() + 24 {
            self.tiles.retain(|k, _| wanted.contains(k));
        }
        for _ in 0..5 {
            let Ok(t) = self.rx.try_recv() else { break };
            if t.generation != generation {
                continue;
            }
            self.pending.remove(&t.tile);
            if wanted.contains(&t.tile) {
                self.tiles.insert(
                    t.tile,
                    (
                        p.ctx()
                            .load_texture("detail", t.pixels, TextureOptions::LINEAR),
                        t.uv,
                    ),
                );
            }
        }
        wanted.retain(|&(x, y)| {
            let Some((tex, uv)) = self.tiles.get(&(x, y)) else {
                return true;
            };
            let at = |a: u32, b: u32| img.min + vec2(a.min(w) as f32, b.min(h) as f32) * step;
            p.image(
                tex.id(),
                Rect::from_min_max(at(x, y), at(x + SIDE, y + SIDE)),
                *uv,
                Color32::WHITE,
            );
            false
        });
        self.loading = !wanted.is_empty();
        if self.loading && self.pending.is_empty() {
            wanted.sort_by_key(|&(x, y)| {
                (img.min + vec2(x as f32 + 256., y as f32 + 256.) * step - visible.center())
                    .length_sq() as u64
            });
            wanted.truncate(6);
            self.pending.extend(&wanted);
            let _ = self.tx.send(Request {
                generation,
                src: src.clone(),
                edit: edit.cloned(),
                half,
                wanted,
            });
        }
        if self.loading {
            p.ctx().request_repaint_after(Duration::from_millis(25));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn one_to_one_tiles_match_full_edited_image() -> Result<()> {
        let src = Arc::new(Pixels::from_fn(8257, 122, |x, y| {
            image::Rgb([((x % 2) * 65535) as u16, (x * 7) as u16, (y * 512) as u16])
        }));
        let mut edit = Edit {
            rotate: 1,
            crop: [50., 50., 87., 89.],
            ..Default::default()
        };
        edit.tone[0] = 20.;
        let expected = DynamicImage::ImageRgb16(edit.render((*src).clone(), None)).into_rgb8();
        assert_eq!(edit.output_size(src.dimensions()), expected.dimensions());
        let d = Detail::new(egui::Context::default(), None);
        let y = expected.height() / SIDE * SIDE;
        d.tx.send(Request {
            generation: 1,
            src,
            edit: Some(edit),
            half: false,
            wanted: vec![(0, y)],
        })
        .unwrap();
        let result = d.rx.recv_timeout(Duration::from_secs(10))?;
        assert_eq!(result.tile, (0, y));
        for i in y..expected.height() {
            let rgb = expected[(55, i)].0;
            assert_eq!(
                result.pixels[(55, (i - y + 1) as usize)].to_array()[..3],
                rgb
            );
        }
        Ok(())
    }
}
