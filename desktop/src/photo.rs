//! Camera originals are never modified. Thumbnails alone may use an embedded JPEG.
use ab_glyph::{Font, FontArc, PxScale, ScaleFont, point};
use anyhow::{Context, Result, ensure};
use image::{
    DynamicImage, ImageBuffer, ImageDecoder, Rgb, RgbImage, imageops as ops, metadata::Orientation,
};
use rayon::prelude::*;
use serde::{Deserialize, Serialize};
use std::{
    collections::BTreeMap,
    fs,
    io::{BufReader, BufWriter, Write},
    path::{Path, PathBuf},
};
pub type Pixels = ImageBuffer<Rgb<u16>, Vec<u16>>;
pub type Params = BTreeMap<String, String>;
pub const NAMES: [&str; 17] = [
    "亮度",
    "对比度",
    "高光",
    "阴影",
    "白色色阶",
    "黑色色阶",
    "饱和度",
    "色温",
    "色调",
    "清晰度",
    "锐化",
    "褪色",
    "暗角",
    "磨皮",
    "美白",
    "红润",
    "柔光",
];
pub const RATIOS: [(&str, f32); 8] = [
    ("自由", 0.),
    ("1:1", 1.),
    ("3:4", 0.75),
    ("4:5", 0.8),
    ("4:3", 4. / 3.),
    ("3:2", 1.5),
    ("16:9", 16. / 9.),
    ("9:16", 9. / 16.),
];
#[derive(Clone, PartialEq, Serialize, Deserialize)]
pub struct Caption {
    pub text: String,
    pub x: f32,
    pub y: f32,
    pub size: f32,
    pub rgb: [u8; 3],
    pub visible: bool,
    pub shadow: bool,
}
impl Default for Caption {
    fn default() -> Self {
        Self {
            text: "NikonLink".into(),
            x: 5.,
            y: 85.,
            size: 5.,
            rgb: [255; 3],
            visible: true,
            shadow: true,
        }
    }
}
#[derive(Clone, PartialEq, Serialize, Deserialize)]
pub struct Edit {
    pub raw: Develop,
    pub tone: [f32; 17],
    pub preset: usize,
    pub strength: f32,
    pub cloud: Params,
    pub recipe: String,
    pub rotate: i32,
    pub level: f32,
    pub flip: [bool; 2],
    pub aspect: usize,
    pub crop: [f32; 4],
    pub layers: Vec<Caption>,
    pub enabled: [bool; 4],
    pub curves: [[f32; 5]; 4],
    pub hsl: [[f32; 3]; 8],
}
impl Default for Edit {
    fn default() -> Self {
        Self {
            raw: Develop::default(),
            tone: [0.; 17],
            preset: 0,
            strength: 100.,
            cloud: Params::new(),
            recipe: String::new(),
            rotate: 0,
            level: 0.,
            flip: [false; 2],
            aspect: 0,
            crop: [50., 50., 100., 100.],
            layers: vec![],
            enabled: [true; 4],
            curves: [[0.; 5]; 4],
            hsl: [[0.; 3]; 8],
        }
    }
}
#[derive(Debug, Clone, Copy, PartialEq, Default, Serialize, Deserialize)]
pub struct Develop {
    pub ev: f32,
    pub recover: bool,
}
pub fn raw(p: &Path) -> bool {
    matches!(crate::ext(p).as_str(), "NEF" | "NRW" | "DNG")
}
pub fn decode(p: &Path) -> Result<DynamicImage> {
    develop(p, Develop::default())
}
pub fn develop(p: &Path, settings: Develop) -> Result<DynamicImage> {
    let (mut img, o) = if raw(p) {
        let data = fs::read(p)?;
        // For HE and HE* feed the actual Bayer samples into the same 16-bit development path.
        let mut sensor = if ticoraw::inspect_nef(&data).is_ok_and(|info| info.codestream.is_some())
        {
            let he = ticoraw::decode_nef(&data).context("NEF 高效率解码失败")?;
            fcs_raw::decode(&ticoraw::dng::encode_uncompressed_dng(&he)?)?
        } else {
            fcs_raw::decode(&data)?
        };
        ensure!(
            sensor.source.is_sensor() && !sensor.partial,
            "不支持的 RAW 压缩或文件损坏，拒绝使用内嵌 JPEG 代替原片"
        );
        sensor.exposure += settings.ev.clamp(-4., 4.);
        sensor.recover_highlights = settings.recover;
        let rgb = sensor.develop16()?;
        let buf = Pixels::from_raw(rgb.width as u32, rgb.height as u32, rgb.pixels)
            .context("RAW 尺寸异常")?;
        (
            DynamicImage::ImageRgb16(buf),
            Orientation::from_exif(sensor.orientation as u8).unwrap_or(Orientation::NoTransforms),
        )
    } else {
        let mut decoder = image::ImageReader::open(p)?
            .with_guessed_format()?
            .into_decoder()?;
        let o = decoder.orientation().unwrap_or(Orientation::NoTransforms);
        (DynamicImage::from_decoder(decoder)?, o)
    };
    img.apply_orientation(o);
    Ok(img)
}
pub fn thumbnail(p: &Path) -> Result<RgbImage> {
    if raw(p) {
        let mut f = fs::File::open(p)?;
        if let Ok(info) = fcs_raw::inspect_from(&mut f) {
            for v in info.previews.iter().rev() {
                if v.width >= 180
                    && let Ok(r) = v.picture_from(&mut f, info.orientation)
                    && let Some(i) = RgbImage::from_raw(r.width as u32, r.height as u32, r.pixels)
                {
                    return Ok(ops::thumbnail(
                        &i,
                        220,
                        ((220. * i.height() as f32 / i.width() as f32) as u32).clamp(1, 360),
                    ));
                }
            }
        }
    }
    Ok(decode(p)?.thumbnail(240, 240).to_rgb8())
}
pub fn metadata(p: &Path) -> Vec<(String, String)> {
    use exif::Tag as T;
    let mut rows = vec![];
    if let Ok(f) = fs::File::open(p)
        && let Ok(ex) = exif::Reader::new().read_from_container(&mut BufReader::new(f))
    {
        for (name, t) in [
            ("相机", T::Model),
            ("镜头", T::LensModel),
            ("拍摄时间", T::DateTimeOriginal),
            ("光圈", T::FNumber),
            ("快门", T::ExposureTime),
            ("ISO", T::PhotographicSensitivity),
            ("焦距", T::FocalLength),
            ("曝光补偿", T::ExposureBiasValue),
        ] {
            if let Some(field) = ex.get_field(t, exif::In::PRIMARY) {
                rows.push((
                    name.into(),
                    if let exif::Value::Ascii(parts) = &field.value {
                        parts
                            .iter()
                            .filter(|b| !b.is_empty())
                            .map(|b| String::from_utf8_lossy(b).trim().to_owned())
                            .collect::<Vec<_>>()
                            .join(" ")
                    } else {
                        field
                            .display_value()
                            .with_unit(&ex)
                            .to_string()
                            .trim_matches('"')
                            .into()
                    },
                ))
            }
        }
    }
    rows
}
fn smooth(a: f32, b: f32, x: f32) -> f32 {
    let t = ((x - a) / (b - a)).clamp(0., 1.);
    t * t * (3. - 2. * t)
}
fn clamp(v: f32) -> f32 {
    v.clamp(0., 1.)
}
fn luma([r, g, b]: [f32; 3]) -> f32 {
    r * 0.2126 + g * 0.7152 + b * 0.0722
}
fn sat(rgb: [f32; 3], s: f32) -> [f32; 3] {
    let l = luma(rgb);
    rgb.map(|x| clamp(l + (x - l) * s))
}
fn sharpen(im: &mut Pixels, amount: f32) {
    if amount.abs() < 0.001 {
        return;
    }
    let (w, h) = im.dimensions();
    let src = im.clone();
    im.par_chunks_mut(w as usize * 3)
        .enumerate()
        .for_each(|(y, row)| {
            for (x, pix) in row.as_chunks_mut::<3>().0.iter_mut().enumerate() {
                let mut sum = [0u32; 3];
                let mut n = 0;
                for j in (y as u32).saturating_sub(1)..=(y as u32 + 1).min(h - 1) {
                    for i in (x as u32).saturating_sub(1)..=(x as u32 + 1).min(w - 1) {
                        let p = src.get_pixel(i, j);
                        for k in 0..3 {
                            sum[k] += p[k] as u32
                        }
                        n += 1
                    }
                }
                for k in 0..3 {
                    let v = pix[k] as f32;
                    pix[k] = (v + (v - sum[k] as f32 / n as f32) * amount) as u16;
                }
            }
        });
}
fn apply_cloud(im: &mut Pixels, map: &Params) {
    let get = |k: &str| {
        map.get(k)
            .and_then(|v| {
                v.split(|c: char| !c.is_ascii_digit() && c != '-' && c != '.')
                    .find_map(|s| s.parse::<f32>().ok())
            })
            .unwrap_or_default()
            .clamp(-100., 100.)
    };
    let [s, c, h, l, w, b, br, cl, m, sh] = [
        "saturation",
        "contrast",
        "highlight",
        "shadow",
        "whiteLevel",
        "blackLevel",
        "brightness",
        "clarity",
        "middleRangeSharp",
        "sharpening",
    ]
    .map(get);
    let (sn, cs) = get("hue").to_radians().sin_cos();
    let warm = map
        .get("baseName")
        .is_some_and(|n| n.to_uppercase().contains("MORNING"));
    im.par_chunks_exact_mut(3).for_each(|p| {
        let [r, g, bl] = sat([0, 1, 2].map(|i| p[i] as f32 / 65535.), 1. + s / 100.);
        for (i, x) in [r, g * cs + bl * sn, -g * sn + bl * cs]
            .into_iter()
            .enumerate()
        {
            let mut v = clamp(x);
            v += l * 0.002 * (1. - smooth(0., 0.68, v)) + h * 0.002 * smooth(0.32, 1., v);
            v += b * 0.0014 * (1. - smooth(0., 0.38, v));
            v += w * 0.0014 * smooth(0.62, 1., v) + br * 0.0012;
            v = clamp(0.5 + (v - 0.5) * (1. + c * 0.0082 + cl * 0.010 + m * 0.004));
            if warm {
                v = v * [1.045, 1., 0.955][i] + 0.012
            }
            p[i] = (v * 65535. + 0.5) as u16;
        }
    });
    sharpen(im, (sh * 0.01 + cl * 0.008 + m * 0.004).clamp(0., 0.5));
}
fn grade(rgb: [f32; 3], e: &Edit) -> [f32; 3] {
    let [r, g, b] = rgb;
    let max = r.max(g).max(b);
    let min = r.min(g).min(b);
    let d = max - min;
    let mut out = rgb;
    if d > 0.00001 {
        let hue = if max == r {
            (g - b) / d
        } else if max == g {
            2. + (b - r) / d
        } else {
            4. + (r - g) / d
        };
        let h = (hue * 60.).rem_euclid(360.);
        let mut a = [0.; 3];
        let mut weight = 0.;
        for (band, mid) in e
            .hsl
            .iter()
            .zip([0., 30., 60., 120., 180., 240., 275., 320.])
        {
            let diff = (h - mid).abs();
            let k = (1. - diff.min(360. - diff) / 60.).max(0.);
            weight += k;
            for i in 0..3 {
                a[i] += band[i] * k;
            }
        }
        let [dh, ds, dl] = a.map(|v| v / weight / 100.);
        let l = clamp((max + min) * 0.5 + dl * 0.4);
        let s = clamp(d / (1. - (max + min - 1.).abs()).max(0.00001) * (1. + ds));
        let amp = s * l.min(1. - l);
        out = [0., 8., 4.].map(|n| {
            let k = (n + h / 30. + 2. * dh) % 12.;
            l - amp * (k - 3.).min(9. - k).clamp(-1., 1.)
        });
    }
    let curve = |v: f32, c: [f32; 5]| {
        let t = clamp(v) * 4.;
        let i = (t as usize).min(3);
        clamp(v + (c[i] + (c[i + 1] - c[i]) * (t - i as f32)) / 100.)
    };
    [0, 1, 2].map(|i| curve(curve(out[i], e.curves[0]), e.curves[i + 1]))
}
// Inverse rotation with a centered, edge-free crop. Interpolate directly in RGB16.
fn straighten(src: &Pixels, degrees: f32) -> Pixels {
    let (w, h) = src.dimensions();
    let (sn, cs) = degrees.to_radians().sin_cos();
    let cx = (w - 1) as f32 * 0.5;
    let cy = (h - 1) as f32 * 0.5;
    let scale = (cs.abs() + sn.abs() * (cx / cy.max(0.5)).max(cy / cx.max(0.5))).recip();
    let mut out = Pixels::new(w, h);
    out.par_chunks_mut(w as usize * 3)
        .enumerate()
        .for_each(|(y, row)| {
            let dy = (y as f32 - cy) * scale;
            for (x, p) in row.as_chunks_mut::<3>().0.iter_mut().enumerate() {
                let dx = (x as f32 - cx) * scale;
                let sx = (cx + dx * cs + dy * sn).clamp(0., 2. * cx);
                let sy = (cy - dx * sn + dy * cs).clamp(0., 2. * cy);
                let (x0, y0) = (sx as u32, sy as u32);
                let (x1, y1) = ((x0 + 1).min(w - 1), (y0 + 1).min(h - 1));
                let mix = |a: f32, b: f32, t: f32| a + (b - a) * t;
                for (k, v) in p.iter_mut().enumerate() {
                    let line = |j| mix(src[(x0, j)][k] as f32, src[(x1, j)][k] as f32, sx.fract());
                    *v = mix(line(y0), line(y1), sy.fract()).round() as u16;
                }
            }
        });
    out
}
impl Edit {
    pub fn output_size(&self, (w, h): (u32, u32)) -> (u32, u32) {
        if !self.enabled[0] {
            return (w, h);
        }
        if self.rotate.rem_euclid(2) == 1 {
            self.crop_size(h, w)
        } else {
            self.crop_size(w, h)
        }
    }
    fn crop_size(&self, w: u32, h: u32) -> (u32, u32) {
        let [_, _, width, height] = self.crop;
        let mut cw = ((width * w as f32 / 100.) as u32).clamp(1, w);
        let mut ch = ((height * h as f32 / 100.) as u32).clamp(1, h);
        let ratio = RATIOS[self.aspect].1;
        if ratio > 0. {
            cw = cw.min((ch as f32 * ratio).round() as u32).max(1);
            ch = ch.min((cw as f32 / ratio).round() as u32).max(1);
        }
        (cw, ch)
    }
    pub fn render(&self, mut im: Pixels, font: Option<&FontArc>) -> Pixels {
        if self.enabled[0] {
            im = match self.rotate.rem_euclid(4) {
                1 => ops::rotate90(&im),
                2 => ops::rotate180(&im),
                3 => ops::rotate270(&im),
                _ => im,
            };
            if self.flip[0] {
                ops::flip_horizontal_in_place(&mut im)
            }
            if self.flip[1] {
                ops::flip_vertical_in_place(&mut im)
            }
            if self.level.abs() > 0.001 {
                im = straighten(&im, self.level);
            }
            let (w, h) = im.dimensions();
            let [left, top, ..] = self.crop;
            let (cw, ch) = self.crop_size(w, h);
            if (cw, ch) != (w, h) {
                im = ops::crop_imm(
                    &im,
                    ((w - cw) as f32 * left / 100.) as u32,
                    ((h - ch) as f32 * top / 100.) as u32,
                    cw,
                    ch,
                )
                .to_image()
            }
        }
        if self.enabled[1] && !self.cloud.is_empty() {
            apply_cloud(&mut im, &self.cloud)
        }
        let (w, h) = im.dimensions();
        let mut t = if self.enabled[2] { self.tone } else { [0.; 17] };
        if self.enabled[1] {
            for (v, add) in t.iter_mut().zip(PRESETS[self.preset].1) {
                *v += add * self.strength / 100.;
            }
        }
        let t = t.map(|v| v.clamp(-100., 100.) / 100.);
        let grading = self.enabled[2] && (self.curves != [[0.; 5]; 4] || self.hsl != [[0.; 3]; 8]);
        if t != [0.; 17] || grading {
            im.par_chunks_mut(w as usize * 3)
                .enumerate()
                .for_each(|(y, row)| {
                    for (x, p) in row.as_chunks_mut::<3>().0.iter_mut().enumerate() {
                        let rgb = sat([0, 1, 2].map(|i| p[i] as f32 / 65535.), 1. + t[6]);
                        let l = luma(rgb);
                        let a = t[0] * 0.16
                            + t[3] * 0.22 * (1. - smooth(0., 0.68, l))
                            + t[2] * 0.20 * smooth(0.32, 1., l)
                            + t[4] * 0.16 * smooth(0.62, 1., l)
                            + t[5] * 0.16 * (1. - smooth(0., 0.38, l));
                        let [r, g, b] = rgb.map(|v| {
                            clamp(
                                (0.5 + (v + a - 0.5) * (1. + t[1] * 0.82)) * (1. - t[11] * 0.16)
                                    + t[11] * 0.20,
                            )
                        });
                        let nx = 2. * x as f32 / (w - 1).max(1) as f32 - 1.;
                        let ny = 2. * y as f32 / (h - 1).max(1) as f32 - 1.;
                        let edge = 1.
                            - t[12] * 0.58 * smooth(0.28, 1., ((nx * nx + ny * ny) * 0.5).sqrt());
                        let mut rgb = [
                            r * (1. + t[7] * 0.13 + t[8] * 0.035) + t[8] * 0.035,
                            g * (1. - t[8].abs() * 0.045),
                            b * (1. - t[7] * 0.13 + t[8] * 0.045) + t[8] * 0.025,
                        ]
                        .map(|v| clamp(v) * edge);
                        if grading {
                            rgb = grade(rgb, self)
                        }
                        for i in 0..3 {
                            p[i] = (rgb[i] * 65535. + 0.5) as u16
                        }
                    }
                });
            sharpen(&mut im, (t[10] * 0.72 + t[9] * 0.42).clamp(-0.45, 0.85));
            if t[13..].iter().any(|&v| v != 0.) {
                let soft = ops::blur(&im, 1. + 4. * t[13] + 2. * t[16]);
                im.par_iter_mut().enumerate().for_each(|(i, v)| {
                    let f = *v as f32;
                    let s = soft.as_raw()[i] as f32;
                    *v = (f
                        + (s - f) * (0.72 * t[13] + 0.12 * t[16])
                        + t[14] * 8224.
                        + t[15] * [6682., 0., -2056.][i % 3]
                        + t[16] * 0.2 * s * (1. - f / 65535.)) as u16;
                });
            }
        }
        if self.enabled[3]
            && let Some(font) = font
        {
            for layer in self.layers.iter().filter(|a| a.visible) {
                let scale = PxScale::from(layer.size * h as f32 / 100.);
                let face = font.as_scaled(scale);
                let passes: &[bool] = if layer.shadow {
                    &[true, false]
                } else {
                    &[false]
                };
                for &shadow in passes {
                    let offset = if shadow {
                        (scale.y * 0.045).max(1.)
                    } else {
                        0.
                    };
                    let mut x = layer.x * w as f32 / 100. + offset;
                    let y = layer.y * h as f32 / 100. + face.ascent() + offset;
                    for ch in layer.text.chars() {
                        let id = font.glyph_id(ch);
                        if let Some(g) =
                            font.outline_glyph(id.with_scale_and_position(scale, point(x, y)))
                        {
                            let bb = g.px_bounds();
                            g.draw(|u, v, alpha| {
                                let i = u as i32 + bb.min.x as i32;
                                let j = v as i32 + bb.min.y as i32;
                                if i >= 0 && j >= 0 && i < w as i32 && j < h as i32 {
                                    let p = im.get_pixel_mut(i as u32, j as u32);
                                    let alpha = if shadow { alpha * 0.55 } else { alpha };
                                    let color = if shadow { [0u8; 3] } else { layer.rgb };
                                    for k in 0..3 {
                                        p[k] = (p[k] as f32 * (1. - alpha)
                                            + color[k] as f32 * 257. * alpha)
                                            as u16;
                                    }
                                }
                            });
                        }
                        x += face.h_advance(id);
                    }
                }
            }
        }
        im
    }
    pub fn export(
        &self,
        path: &Path,
        dir: &Path,
        fmt: &str,
        font: Option<&FontArc>,
    ) -> Result<PathBuf> {
        let output = self.render(develop(path, self.raw)?.into_rgb16(), font);
        let im = DynamicImage::ImageRgb16(output);
        let stem = path.file_stem().unwrap_or_default().to_string_lossy();
        save(&im, dir, &format!("{stem}_NikonLink.{fmt}"))
    }
}
pub fn jpeg(im: &DynamicImage) -> Result<Vec<u8>> {
    let mut bytes = vec![];
    image::codecs::jpeg::JpegEncoder::new_with_quality(&mut bytes, 95)
        .encode_image(&im.to_rgb8())?;
    Ok(bytes)
}
pub fn save(im: &DynamicImage, dir: &Path, name: &str) -> Result<PathBuf> {
    fs::create_dir_all(dir)?;
    let path = crate::unique(dir, name);
    let tmp = dir.join(format!("{}.part", uuid::Uuid::new_v4()));
    let res = (|| -> Result<()> {
        let mut f = BufWriter::new(fs::File::create_new(&tmp)?);
        if crate::ext(&path) == "JPG" {
            image::codecs::jpeg::JpegEncoder::new_with_quality(&mut f, 95)
                .encode_image(&im.to_rgb8())?
        } else {
            im.write_to(&mut f, image::ImageFormat::from_path(&path)?)?
        }
        f.flush()?;
        drop(f);
        fs::rename(&tmp, &path)?;
        Ok(())
    })();
    if res.is_err() {
        let _ = fs::remove_file(tmp);
    }
    res?;
    Ok(path)
}
pub const PRESETS: &[(&str, [f32; 13])] = &[
    ("原图", [0.; 13]),
    (
        "清透",
        [0., 8., -5., 12., 0., 0., 8., -3., 0., 6., 10., 0., 0.],
    ),
    (
        "胶片",
        [0., -6., -12., 10., 0., 0., -8., 8., 3., -4., 0., 20., 10.],
    ),
    (
        "暖阳",
        [5., 0., -8., 0., 0., 0., 12., 22., 4., 0., 0., 0., 6.],
    ),
    (
        "冷境",
        [0., 8., -8., 0., 0., 0., -6., -18., -3., 4., 0., 0., 0.],
    ),
    (
        "黑金",
        [0., 22., 0., 0., 0., -15., -25., 12., 0., 12., 0., 0., 20.],
    ),
    (
        "森系",
        [0., 0., -10., 14., 0., 0., -12., -5., -4., 0., 0., 8., 0.],
    ),
    (
        "奶油",
        [8., -10., -12., 12., 0., 0., -6., 12., 0., 0., 0., 18., 0.],
    ),
    (
        "港风",
        [0., 15., 0., 6., 0., 0., 12., 8., -4., 0., 0., 8., 16.],
    ),
    (
        "樱花",
        [6., -6., 0., 0., 0., 0., 6., 10., 12., 0., 0., 10., 0.],
    ),
    (
        "赛博",
        [0., 18., -20., 18., 0., 0., 22., -10., 16., 0., 0., 0., 0.],
    ),
    (
        "黑白",
        [0., 16., 0., 0., 0., 0., -100., 0., 0., 10., 0., 4., 12.],
    ),
    (
        "银盐",
        [0., 10., 0., 0., 0., 0., -75., -4., 0., 12., 0., 14., 16.],
    ),
];

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn same_pipeline_for_preview_and_export() -> Result<()> {
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        let input = DynamicImage::ImageRgb16(Pixels::from_fn(20, 14, |x, y| {
            Rgb([x as u16 * 123, y as u16 * 81, 30001])
        }));
        let file = save(&input, &dir, "original.png")?;
        let mut edit = Edit::default();
        assert_eq!(
            edit.render(decode(&file)?.into_rgb16(), None),
            input.to_rgb16()
        );
        let uniform = Pixels::from_pixel(17, 29, Rgb([23, 456, 50000]));
        assert_eq!(straighten(&uniform, -12.5), uniform);
        edit.level = 7.5;
        edit.rotate = 1;
        edit.aspect = 1;
        edit.tone[0] = 35.;
        edit.cloud.insert("saturation".into(), "+25".into());
        let preview = edit.render(input.to_rgb16(), None);
        assert_eq!(preview.dimensions(), (14, 14));
        for fmt in ["png", "tif", "jpg"] {
            let output = edit.export(&file, &dir, fmt, None)?;
            let im = decode(&output)?;
            if fmt != "jpg" {
                assert_eq!(im.into_rgb16(), preview)
            } else {
                assert_eq!(im.width(), 14)
            }
        }
        let other = edit.export(&file, &dir, "png", None)?;
        assert!(other.ends_with("original_NikonLink (1).png"));
        assert_eq!(decode(&file)?.into_rgb16(), input.to_rgb16());
        for f in fs::read_dir(&dir)? {
            fs::remove_file(f?.path())?;
        }
        fs::remove_dir(dir)?;
        Ok(())
    }
    #[test]
    fn disguised_jpeg_is_not_raw() -> Result<()> {
        let path = std::env::temp_dir().join(format!("{}.NEF", uuid::Uuid::new_v4()));
        fs::write(&path, jpeg(&DynamicImage::new_rgb8(64, 64))?)?;
        let result = decode(&path);
        fs::remove_file(path)?;
        assert!(result.is_err());
        Ok(())
    }
    #[test]
    #[ignore = "Set NIKONLINK_NEF_DIR to a directory of real NEF samples"]
    fn camera_samples() -> Result<()> {
        let dir = PathBuf::from(std::env::var_os("NIKONLINK_NEF_DIR").unwrap());
        let mut n = 0;
        for entry in fs::read_dir(&dir)? {
            let p = entry?.path();
            if crate::ext(&p) != "NEF" {
                continue;
            }
            n += 1;
            let thumb = thumbnail(&p)?;
            let im = decode(&p)?;
            let rgb = im.as_rgb16().context("not RGB16")?;
            println!(
                "{:?}: {} x {} / thumb {} x {} / {:?}",
                p.file_name(),
                im.width(),
                im.height(),
                thumb.width(),
                thumb.height(),
                metadata(&p)
            );
            assert!(rgb.width() > 2000 && rgb.height() > 2000);
            assert!(rgb.as_raw().iter().any(|v| v % 257 != 0));
            let mut edit = Edit::default();
            edit.tone[0] = 10.;
            let reference = rgb
                .as_raw()
                .iter()
                .step_by(149)
                .map(|&x| x as u64)
                .sum::<u64>();
            drop(im);
            edit.raw.ev = 1.;
            let brighter = develop(&p, edit.raw)?.into_rgb16();
            assert!(
                brighter
                    .as_raw()
                    .iter()
                    .step_by(149)
                    .map(|&x| x as u64)
                    .sum::<u64>()
                    > reference
            );
            let adjusted = edit.render(brighter, None);
            let tmp = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
            let output = save(
                &DynamicImage::ImageRgb16(adjusted),
                &tmp,
                &format!("{}.jpg", p.file_stem().unwrap().to_string_lossy()),
            )?;
            assert!(image::image_dimensions(&output)?.0 > 2000);
            fs::remove_file(output)?;
            fs::remove_dir(tmp)?;
        }
        assert!(n > 0);
        Ok(())
    }
}
