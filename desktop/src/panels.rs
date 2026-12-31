use super::*;
use crate::surface::{self, SlimScroll};
use crate::ui::{accent, choice, heading, keyval, primary};
use egui::*;
use egui_phosphor::regular as ic;
fn slider_style(ui: &mut Ui) {
    ui.spacing_mut().interact_size.y = 19.;
    let v = ui.visuals_mut();
    v.widgets.inactive.weak_bg_fill = Color32::TRANSPARENT;
    v.widgets.inactive.bg_fill = Color32::from_gray(if v.dark_mode { 70 } else { 199 });
    v.selection.bg_fill = if v.dark_mode {
        Color32::from_rgb(178, 164, 45)
    } else {
        Color32::from_rgb(230, 204, 5)
    };
}
fn slider(ui: &mut Ui, label: &str, value: &mut f32, min: f32, max: f32) {
    ui.horizontal(|ui| {
        slider_style(ui);
        crate::ui::field_label(ui, 62., label);
        ui.spacing_mut().slider_width = (ui.available_width() - 54.).max(90.);
        ui.add(Slider::new(value, min..=max).integer());
    });
}
pub(super) fn format_prop(id: u32, n: i32) -> String {
    match id {
        0x500e => match n {
            1 => "M",
            2 => "P",
            3 => "A",
            4 => "S",
            32784 => "AUTO",
            32792 => "AUTO · 禁闪",
            32848 => "U1",
            32849 => "U2",
            32850 => "U3",
            _ => return n.to_string(),
        }
        .into(),
        0x5007 => format!("f/{:.1}", n as f32 / 100.),
        0x500d if n <= 0 => "—".into(),
        0x500d if n > 0 && n < 10000 => format!("1/{:.0} s", 10000. / n as f32),
        0x500d => format!("{} s", n as f32 / 10000.),
        0x5008 => format!("{} mm", n as f32 / 100.),
        0x5010 => format!("{:+.2} EV", n as f32 / 1000.),
        0x5005 => match n {
            2 => "自动",
            4 => "晴天",
            5 => "荧光灯",
            6 => "白炽灯",
            7 => "闪光灯",
            0x8010 => "阴天",
            0x8011 => "阴影",
            0x8012 => "色温",
            0x8013 => "预设",
            _ => return n.to_string(),
        }
        .into(),
        0x5013 if n == 1 => "单张".into(),
        0x5013 if n == 2 => "连拍".into(),
        _ => n.to_string(),
    }
}
impl Studio {
    pub fn tools(&mut self, ui: &mut Ui) {
        ui.set_min_width(ui.available_width());
        if self.tab == 0 && self.current.is_none() {
            heading(ui, "照片信息");
            ui.weak("选择一张照片，查看拍摄参数与文件信息。");
            return;
        }
        if self.tab == 0
            && (self.card || self.prefs.view != 2)
            && let Some(t) = &self.preview
        {
            let size = t.size_vec2();
            let w = ui.available_width();
            let (r, _) = ui.allocate_exact_size(
                vec2(w, (w * size.y / size.x).clamp(96., 216.)),
                Sense::hover(),
            );
            ui.painter()
                .rect_filled(r, 8., ui.visuals().extreme_bg_color);
            let image = Rect::from_center_size(r.center(), size * (r.size() / size).min_elem());
            ui.put(
                image,
                Image::new(t)
                    .fit_to_exact_size(image.size())
                    .corner_radius(7),
            );
            ui.add_space(4.);
        }
        if (self.tab == 0 || self.tab == 2) && self.src.is_some() {
            self.histogram(ui);
            ui.add_space(12.);
        }
        match self.tab {
            1 => self.capture(ui),
            3 => self.cloud(ui),
            4 => self.ai(ui),
            _ => self.adjustments(ui),
        }
    }
    fn histogram(&self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.label(RichText::new("直方图").strong());
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.weak("RGB");
            });
        });
        let (r, _) = ui.allocate_exact_size(vec2(ui.available_width(), 94.), Sense::hover());
        let p = ui.painter();
        p.rect_filled(r, 7., ui.visuals().extreme_bg_color);
        let line = ui.visuals().widgets.noninteractive.bg_stroke;
        for i in 1..4 {
            let x = r.left() + r.width() * i as f32 / 4.;
            p.vline(x, r.y_range(), line);
            let y = r.top() + r.height() * i as f32 / 4.;
            p.hline(r.x_range(), y, line);
        }
        let peak = (*self.hist.iter().flatten().max().unwrap()).max(1) as f32;
        for (data, color) in self.hist.iter().zip([
            Color32::from_rgb(253, 102, 98),
            Color32::from_rgb(104, 221, 165),
            Color32::from_rgb(104, 165, 255),
        ]) {
            if self.src.is_some() {
                let pts = data
                    .iter()
                    .enumerate()
                    .map(|(i, &v)| {
                        pos2(
                            r.left() + i as f32 / 127. * r.width(),
                            r.bottom() - r.height() * (v as f32 / peak).sqrt(),
                        )
                    })
                    .collect::<Vec<_>>();
                p.add(Shape::line(pts, Stroke::new(1.2_f32, color)));
            }
        }
    }
    fn adjustments(&mut self, ui: &mut Ui) {
        if self.tab == 0 {
            heading(ui, "文件属性");
            if let Some(i) = self.current.clone() {
                keyval(ui, "名称", &i.name);
                keyval(ui, "格式", i.format());
                keyval(ui, "大小", format!("{:.2} MB", i.size as f64 / 1048576.));
                if self.card {
                    keyval(ui, "拍摄时间", i.date);
                    keyval(
                        ui,
                        "状态",
                        if self.saved.contains_key(&i.handle) {
                            "已下载"
                        } else {
                            "相机原件"
                        },
                    );
                    if let Some(path) = self.saved.get(&i.handle).cloned()
                        && ui.button("打开本地副本").clicked()
                    {
                        self.add(vec![path], true);
                        self.go(2)
                    }
                } else {
                    for (k, v) in &self.meta {
                        keyval(ui, k, v)
                    }
                    if !i.video() && primary(ui, "进入修图", true).clicked() {
                        self.go(2)
                    }
                }
            }
            return;
        }
        self.inspector = surface::segments(
            ui,
            ui.available_width(),
            &[
                (ic::SLIDERS_HORIZONTAL, "调整"),
                (ic::CROP, "构图"),
                (ic::STACK, "图层"),
            ],
            self.inspector,
        );
        ui.horizontal(|ui| {
            surface::toolbar(ui);
            if ui
                .add_enabled(
                    !self.undo.is_empty(),
                    Button::new(format!(
                        "{} 撤销",
                        egui_phosphor::regular::ARROW_COUNTER_CLOCKWISE
                    )),
                )
                .clicked()
            {
                ui.ctx().data_mut(|d| d.insert_temp(Id::new("undo"), true))
            }
            if ui
                .add_enabled(
                    !self.redo.is_empty(),
                    Button::new(format!("{} 重做", egui_phosphor::regular::ARROW_CLOCKWISE)),
                )
                .clicked()
            {
                ui.ctx().data_mut(|d| d.insert_temp(Id::new("redo"), true))
            }
            if ui.button("全部重置").clicked() {
                self.edit = Edit::default()
            }
        });
        if self.card {
            ui.weak("相机预览不可修图，请下载原片并打开本地副本。");
            return;
        }
        if self.inspector == 2 {
            self.layers(ui, true);
            return;
        }
        let e = &mut self.edit;
        if self.inspector == 1 {
            heading(ui, "旋转与裁切");
            ui.horizontal(|ui| {
                if ui.button("左转 90°").clicked() {
                    e.rotate -= 1
                }
                if ui.button("右转 90°").clicked() {
                    e.rotate += 1
                }
            });
            ui.horizontal(|ui| {
                ui.checkbox(&mut e.flip[0], "水平翻转");
                ui.checkbox(&mut e.flip[1], "垂直翻转");
            });
            ui.horizontal(|ui| {
                ui.label("水平校正");
                ui.add(
                    Slider::new(&mut e.level, -15.0..=15.0)
                        .step_by(0.1)
                        .suffix("°"),
                );
            });
            ui.horizontal_wrapped(|ui| {
                for (i, (name, _)) in photo::RATIOS.iter().enumerate() {
                    ui.selectable_value(&mut e.aspect, i, *name);
                }
            });
            for i in [2, 3, 0, 1] {
                slider(
                    ui,
                    ["水平位置", "垂直位置", "保留宽度", "保留高度"][i],
                    &mut e.crop[i],
                    if i > 1 { 5. } else { 0. },
                    100.,
                );
            }
            return;
        }
        if self.current.as_ref().is_some_and(|i| photo::raw(&i.path))
            || e.raw != photo::Develop::default()
        {
            heading(ui, "RAW 显影");
            ui.horizontal(|ui| {
                slider_style(ui);
                crate::ui::field_label(ui, 62., "曝光");
                ui.spacing_mut().slider_width = (ui.available_width() - 80.).max(90.);
                ui.add(
                    Slider::new(&mut e.raw.ev, -4.0..=4.0)
                        .step_by(0.1)
                        .suffix(" EV"),
                );
            });
            ui.checkbox(&mut e.raw.recover, "恢复高光");
            ui.add_space(8.);
        }
        heading(ui, "滤镜");
        ui.horizontal_wrapped(|ui| {
            for (i, (label, _)) in photo::PRESETS.iter().enumerate() {
                ui.selectable_value(&mut e.preset, i, *label);
            }
        });
        if e.preset != 0 {
            slider(ui, "强度", &mut e.strength, 0., 100.)
        }
        if !e.recipe.is_empty() {
            keyval(ui, "云创", &e.recipe);
            if ui.small_button("移除云创").clicked() {
                e.cloud.clear();
                e.recipe.clear()
            }
        }
        for (label, range, show) in [
            ("光影", 0..6, true),
            ("色彩", 6..9, true),
            ("细节与效果", 9..13, false),
            ("美颜", 13..17, false),
        ] {
            ui.add_space(8.);
            CollapsingHeader::new(RichText::new(label).strong().size(15.))
                .default_open(show)
                .show(ui, |ui| {
                    for i in range {
                        slider(
                            ui,
                            photo::NAMES[i],
                            &mut e.tone[i],
                            if i >= 10 { 0. } else { -100. },
                            100.,
                        )
                    }
                });
        }
        ui.collapsing("HSL · 分色", |ui| {
            ui.horizontal_wrapped(|ui| {
                for (i, k) in ["红", "橙", "黄", "绿", "青", "蓝", "紫", "洋红"]
                    .iter()
                    .enumerate()
                {
                    ui.selectable_value(&mut self.band, i, *k);
                }
            });
            for (i, k) in ["色相", "饱和度", "明度"].iter().enumerate() {
                slider(ui, k, &mut e.hsl[self.band][i], -100., 100.)
            }
        });
        ui.collapsing("色调曲线", |ui| {
            ui.horizontal(|ui| {
                for (i, k) in ["RGB", "R", "G", "B"].iter().enumerate() {
                    ui.selectable_value(&mut self.curve, i, *k);
                }
            });
            for (i, v) in e.curves[self.curve].iter_mut().enumerate() {
                slider(ui, &format!("{}%", i * 25), v, -50., 50.)
            }
        });
        ui.weak("换图保留调整，批量导出按当前参数重新显影。");
    }
    pub fn history(&mut self, ctx: &Context) -> bool {
        let redo = ctx.data_mut(|d| d.remove_temp::<bool>(Id::new("redo")).unwrap_or(false))
            || ctx.input(|i| i.modifiers.command && i.key_pressed(egui::Key::Y));
        let undo = ctx.data_mut(|d| d.remove_temp::<bool>(Id::new("undo")).unwrap_or(false))
            || ctx.input(|i| i.modifiers.command && i.key_pressed(egui::Key::Z));
        if !ctx.wants_keyboard_input() && (redo || undo) {
            let (from, to) = if redo {
                (&mut self.redo, &mut self.undo)
            } else {
                (&mut self.undo, &mut self.redo)
            };
            if let Some(e) = from.pop() {
                to.push(std::mem::replace(&mut self.edit, e));
                self.drag = None;
                return true;
            }
        }
        false
    }
    fn layers(&mut self, ui: &mut Ui, edit: bool) {
        let e = &mut self.edit;
        for (i, s) in ["构图与裁切", "滤镜与云创", "调色与美颜", "文字图层"]
            .iter()
            .enumerate()
            .rev()
        {
            ui.checkbox(&mut e.enabled[i], *s);
        }
        ui.weak("底图   /   原始文件 · 只读");
        if !edit {
            return;
        }
        if ui.button("＋ 添加文字图层").clicked() {
            e.layers.push(Default::default())
        }
        let mut remove = None;
        if !e.layers.is_empty() {
            ui.weak("拖动画面中的黄色定位点可移动文字。");
        }
        let mut swap = None;
        for (i, l) in e.layers.iter_mut().enumerate().rev() {
            ui.push_id(i, |ui| {
                ui.separator();
                ui.horizontal(|ui| {
                    ui.checkbox(&mut l.visible, format!("文字 {}", i + 1));
                    if i > 0 && ui.small_button("下移").clicked() {
                        swap = Some(i)
                    }
                    if ui.small_button("移除").clicked() {
                        remove = Some(i)
                    }
                });
                ui.horizontal(|ui| {
                    ui.add(
                        TextEdit::singleline(&mut l.text)
                            .desired_width((ui.available_width() - 46.).max(80.)),
                    );
                    ui.color_edit_button_srgb(&mut l.rgb);
                });
                ui.checkbox(&mut l.shadow, "文字阴影");
                slider(ui, "水平", &mut l.x, 0., 100.);
                slider(ui, "垂直", &mut l.y, 0., 100.);
                slider(ui, "字号", &mut l.size, 1., 35.);
            });
        }
        if let Some(i) = remove {
            e.layers.remove(i);
        }
        if let Some(i) = swap {
            e.layers.swap(i, i - 1)
        }
    }
    fn capture(&mut self, ui: &mut Ui) {
        heading(ui, "遥控拍摄");
        ui.add_enabled_ui(!self.model.is_empty(), |ui| {
            if primary(
                ui,
                if self.live {
                    "结束取景"
                } else {
                    "启动实时取景"
                },
                true,
            )
            .clicked()
            {
                self.send(Cmd::Live(!self.live, self.prefs.quality))
            }
            ui.add_enabled_ui(!self.live, |ui| {
                ui.horizontal(|ui| {
                    for (i, name) in ["流畅", "标准", "高清"].iter().enumerate() {
                        ui.selectable_value(&mut self.prefs.quality, i as u8, *name);
                    }
                });
            });
            ui.horizontal(|ui| {
                if ui.button("AF 对焦").clicked() {
                    self.send(Cmd::Focus(None))
                }
                if primary(ui, "  释放快门  ", false).clicked() {
                    self.send(Cmd::Shoot(1, 1))
                }
            });
            ui.weak("点取景画面对焦 · 拍摄写入相机存储卡");
            ui.separator();
            heading(ui, "机身参数");
            let manual = self.props.iter().any(|p| p.id == 0x500e && p.value == 1);
            for p in &self.props {
                let label = match p.id {
                    0x5001 => continue,
                    0x500e => "模式",
                    0x5007 => "光圈",
                    0x500f => "ISO",
                    0x500d => "快门",
                    0x5010 => "曝光补偿",
                    0x5008 => "焦距",
                    0x5005 => "白平衡",
                    _ => "驱动模式",
                };
                let val = format_prop(p.id, p.value);
                if p.choices.is_empty() || manual && p.id == 0x5010 {
                    keyval(ui, label, val)
                } else {
                    ui.horizontal(|ui| {
                        ui.label(label);
                        ComboBox::from_id_salt(p.id)
                            .selected_text(val)
                            .show_ui(ui, |ui| {
                                for &n in &p.choices {
                                    if ui
                                        .selectable_label(p.value == n, format_prop(p.id, n))
                                        .clicked()
                                    {
                                        self.send(Cmd::Set(p.clone(), n))
                                    }
                                }
                            });
                    });
                }
            }
            ui.separator();
            if manual {
                ui.weak("M 挡下曝光补偿只影响测光显示。");
            }
            heading(ui, "间隔拍摄");
            ui.horizontal(|ui| {
                ui.add(DragValue::new(&mut self.count).range(1..=999).suffix(" 张"));
                ui.add(
                    DragValue::new(&mut self.seconds)
                        .range(1..=3600)
                        .suffix(" 秒"),
                );
            });
            ui.horizontal(|ui| {
                if ui.button("开始序列").clicked() {
                    self.send(Cmd::Shoot(self.count, self.seconds))
                }
                if ui.button("停止").clicked() {
                    self.send(Cmd::Shoot(0, 0))
                }
            });
        });
    }
    fn cloud(&mut self, ui: &mut Ui) {
        heading(ui, "云创滤镜");
        if self.card {
            ui.weak("请先下载原片并打开本地副本，再套用云创配方。");
        }
        let loaded = self.recipes.iter().filter(|r| !r.params.is_empty()).count();
        ui.horizontal(|ui| {
            ui.weak(format!("已缓存 {loaded} / {}", self.recipes.len()));
            if self.cloud_busy {
                ui.spinner();
            } else if ui.button("刷新目录").clicked() {
                self.refresh_cloud()
            }
        });
        ui.add(
            TextEdit::singleline(&mut self.cloud_find)
                .hint_text("搜索名称或作者")
                .desired_width(f32::INFINITY),
        );
        ui.horizontal(|ui| {
            ui.checkbox(&mut self.fav_only, "仅收藏");
            choice(
                ui,
                &mut self.cloud_sort,
                &["最新", "名称", "作者"],
                "cloudsort",
            );
        });
        if !self.edit.recipe.is_empty() {
            ui.label(RichText::new(&self.edit.recipe).color(accent(ui)));
            if ui
                .button(format!("{}  移除配方", egui_phosphor::regular::TRASH))
                .clicked()
            {
                self.edit.cloud.clear();
                self.edit.recipe.clear();
            }
        }
        ui.separator();
        let fav = &mut self.prefs.favorites;
        let find = self.cloud_find.to_lowercase();
        let mut rows: Vec<_> = self
            .recipes
            .iter()
            .filter(|r| {
                (!self.fav_only || fav.contains(&r.id)) && r.name.to_lowercase().contains(&find)
            })
            .collect();
        rows.sort_by(|a, b| match self.cloud_sort {
            0 => b.date.cmp(&a.date),
            1 => a.name.cmp(&b.name),
            _ => a
                .name
                .rsplit(" by ")
                .next()
                .cmp(&b.name.rsplit(" by ").next()),
        });
        for row in rows {
            ui.horizontal(|ui| {
                let starred = fav.contains(&row.id);
                if ui.button(if starred { "★" } else { "☆" }).clicked() {
                    if starred {
                        fav.retain(|id| id != &row.id)
                    } else {
                        fav.insert(0, row.id.clone())
                    }
                }
                ui.vertical(|ui| {
                    let (name, author) =
                        row.name.rsplit_once(" by ").unwrap_or((&row.name, "Nikon"));
                    if ui
                        .add_enabled(
                            !row.params.is_empty() && !self.card,
                            SelectableLabel::new(self.edit.recipe == row.name, name),
                        )
                        .clicked()
                    {
                        self.edit.cloud = row.params.clone();
                        self.edit.recipe = row.name.clone();
                        self.edit.enabled[1] = true;
                    }
                    ui.small(format!(
                        "{}   ·   {}",
                        author,
                        if row.params.is_empty() {
                            "未缓存"
                        } else {
                            &row.date
                        }
                    ));
                });
            });
        }
    }
    fn ai(&mut self, ui: &mut Ui) {
        heading(
            ui,
            if self.reference {
                "AI 修图"
            } else {
                "AI 创作"
            },
        );
        if ui.button("服务商与模型配置").clicked() {
            self.settings_page = 3;
            self.settings = true
        }
        let choices = self.cfg.choices();
        let current = choices.iter().find(|(p, m, k, _)| {
            p == &self.cfg.selected_provider
                && m == &self.cfg.selected_model
                && k == &self.cfg.selected_key
        });
        ui.weak("模型 / 密钥");
        ComboBox::from_id_salt("models")
            .width(ui.available_width())
            .truncate()
            .selected_text(current.map_or("选择模型", |v| v.3.as_str()))
            .show_ui(ui, |ui| {
                for (p, m, k, name) in &choices {
                    if ui
                        .selectable_label(
                            current.is_some_and(|r| &r.0 == p && &r.1 == m && &r.2 == k),
                            name,
                        )
                        .clicked()
                    {
                        self.cfg.selected_provider = p.clone();
                        self.cfg.selected_model = m.clone();
                        self.cfg.selected_key = k.clone();
                        if let Err(e) = self.cfg.save() {
                            self.status = e.to_string()
                        }
                    }
                }
            });
        let mode = surface::segments(
            ui,
            ui.available_width(),
            &[(ic::SPARKLE, "文生图"), (ic::IMAGE, "AI 修图")],
            usize::from(self.reference),
        );
        self.reference = mode == 1;
        if self.reference {
            if let Some(item) = self
                .current
                .as_ref()
                .filter(|i| i.handle == 0 && !i.video())
            {
                ui.add(Label::new(format!("参考图 · {}", item.name)).truncate())
                    .on_hover_text(&item.name);
                ui.horizontal_wrapped(|ui| {
                    for (label, instruction) in [
                        (
                            "人像精修",
                            "保留人物身份和皮肤纹理，轻微修饰瑕疵，肤色自然。",
                        ),
                        (
                            "清理背景",
                            "去掉背景中分散注意力的杂物，保留主体、构图和真实光影。",
                        ),
                        (
                            "自然调光",
                            "柔和恢复高光，提亮阴影，保持原有白平衡与真实质感。",
                        ),
                    ] {
                        if ui.small_button(label).on_hover_text(instruction).clicked()
                            && !self.prompt.contains(instruction)
                        {
                            if !self.prompt.is_empty() {
                                self.prompt.push(' ');
                            }
                            self.prompt.push_str(instruction);
                        }
                    }
                });
            } else {
                ui.weak("选择本地照片，或先下载相机原片。");
            }
        }
        ui.add(
            TextEdit::multiline(&mut self.prompt)
                .desired_width(f32::INFINITY)
                .desired_rows(5)
                .hint_text("描述画面、光线、镜头与风格…"),
        );
        ui.horizontal_wrapped(|ui| {
            for ratio in ["1:1", "3:4", "4:3", "3:2", "2:3", "16:9", "9:16"] {
                ui.selectable_value(&mut self.ratio, ratio.into(), ratio);
            }
        });
        ui.horizontal(|ui| {
            for res in ["1K", "2K", "4K"] {
                ui.selectable_value(&mut self.res, res.into(), res);
            }
        });
        ui.weak("尺寸取决于模型。生成会向所选服务商发送提示词，AI 修图还会上传当前修图预览，可能产生费用。");
        if self.generating {
            ui.spinner();
        } else if current.is_some()
            && !self.prompt.trim().is_empty()
            && (!self.reference
                || (self.reference_image.is_some() && self.revision == self.rendered))
        {
            if primary(ui, "生成并保存", true).clicked() {
                let cfg = self.cfg.clone();
                let source = if self.reference {
                    self.reference_image.clone().map(DynamicImage::ImageRgb8)
                } else {
                    None
                };
                let (prompt, ratio, res, dir, tx) = (
                    self.prompt.clone(),
                    self.ratio.clone(),
                    self.res.clone(),
                    self.prefs.output.clone(),
                    self.tx.clone(),
                );
                self.generating = true;
                thread::spawn(move || {
                    let _ = tx.send(Msg::Generated(service::generate(
                        cfg, prompt, source, ratio, res, dir,
                    )));
                });
            }
        } else {
            ui.weak("请先选择模型、填写提示词，AI 修图需要本地照片。");
        }
    }
}
fn field(ui: &mut Ui, name: &str, value: &mut String, secret: bool) {
    ui.horizontal(|ui| {
        crate::ui::field_label(ui, 102., name);
        ui.add(
            TextEdit::singleline(value)
                .password(secret)
                .desired_width(f32::INFINITY),
        );
    });
}
fn dropdown(ui: &mut Ui, label: &str, s: &mut String, list: &[(&str, &str)]) {
    let current = list.iter().find(|v| v.0 == s).map_or("未知", |v| v.1);
    ComboBox::from_id_salt(("protocol", label))
        .width(170.)
        .selected_text(current)
        .show_ui(ui, |ui| {
            for (key, name) in list {
                ui.selectable_value(s, (*key).into(), *name);
            }
        });
}
impl Studio {
    pub fn dialogs(&mut self, ctx: &Context) {
        if !self.delete.is_empty() {
            Modal::new(Id::new("delete")).show(ctx, |ui| {
                ui.heading("从相机永久删除？");
                ui.label(format!(
                    "将删除存储卡上 {} 个文件，无法恢复。本地副本不受影响。",
                    self.delete.len()
                ));
                ui.horizontal(|ui| {
                    if ui.button("取消").clicked() {
                        self.delete.clear()
                    }
                    if ui.button("确认永久删除").clicked() {
                        let v = std::mem::take(&mut self.delete);
                        self.send(Cmd::Delete(v))
                    }
                });
            });
        }
        self.preferences(ctx);
        if !self.confirm.is_empty() {
            Modal::new(Id::new("transfer")).show(ctx,|ui| {
                ui.set_max_width(400.);
                let export=self.confirm=="导出";
                ui.heading(format!("{} AI 配置",self.confirm));
                ui.label(if export {
                    "导出文件包含明文 API Key 和请求头。请仅传给自己的设备，并在完成导入后删除文件。"
                } else {
                    "导入会替换当前 AI 服务商、密钥和模型。请先备份，仅使用可信文件，并核对服务地址。"
                });
                ui.horizontal(|ui| {
                    if ui.button("取消").clicked(){self.confirm.clear()}
                    if primary(ui,"继续",false).clicked() {
                        self.confirm.clear();
                        if let Err(e)=self.transfer_config(export) { self.status=format!("配置操作失败：{e:#}") }
                        self.ai_notice = self.status.clone();
                    }
                });
            });
        }
    }
    pub(super) fn ai_settings(&mut self, ui: &mut Ui) {
        crate::settings::section(
            ui,
            "服务商管理",
            "添加服务连接，或在自己的设备间迁移配置。",
            |ui| {
                crate::settings::row(
                    ui,
                    "新增服务商",
                    "选择接口模板，再填写服务地址与密钥",
                    300.,
                    |ui| {
                        if primary(ui, "＋ 添加", false).clicked() {
                            self.cfg
                                .providers
                                .push(service::Provider::template(self.template));
                            self.ai_notice = "已添加服务商，填写后请保存到本机".into();
                        }
                        let names: Vec<_> = service::TEMPLATES.iter().map(|v| v.0).collect();
                        choice(ui, &mut self.template, &names, "templates");
                    },
                );
                crate::settings::row(
                    ui,
                    "配置迁移",
                    "导入将替换现有配置；导出文件包含明文密钥",
                    220.,
                    |ui| {
                        if ui
                            .add_enabled(!self.cfg.providers.is_empty(), Button::new("导出配置"))
                            .clicked()
                        {
                            self.confirm = "导出".into();
                        }
                        if ui.button("导入配置").clicked() {
                            if self.generating || !self.syncing.is_empty() {
                                self.ai_notice = "请在模型同步或生成结束后再导入".into();
                            } else {
                                self.confirm = "导入".into();
                            }
                        }
                    },
                );
            },
        );
        ui.add_space(6.);
        ui.horizontal(|ui| {
            ui.label(
                RichText::new(format!("已添加服务商 · {}", self.cfg.providers.len()))
                    .strong()
                    .size(15.),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.add(
                    TextEdit::singleline(&mut self.model_filter)
                        .hint_text("搜索模型名称或 ID")
                        .desired_width((ui.available_width() - 20.).min(230.)),
                );
            });
        });
        let mut remove = None;
        let mut jobs = vec![];
        ui.vertical(|ui| {
            if self.cfg.providers.is_empty() {
                ui.add_space(16.);
                ui.vertical_centered(|ui| {
                    ui.label(RichText::new(ic::KEY).size(30.).weak());
                    ui.label(RichText::new("尚未添加服务商").strong());
                    ui.weak("从上方选择模板并添加，或导入手机端配置。");
                });
                ui.add_space(16.);
            }
            for (idx, p) in self.cfg.providers.iter_mut().enumerate() {
                ui.push_id(p.id.clone(), |ui| {
                    Frame::new()
                        .fill(if ui.visuals().dark_mode {
                            Color32::from_rgb(38, 39, 43)
                        } else {
                            Color32::from_gray(246)
                        })
                        .corner_radius(10)
                        .inner_margin(14)
                        .show(ui, |ui| {
                            CollapsingHeader::new(
                                RichText::new(format!(
                                    "{}    ·    {} Key    /    {} 模型",
                                    p.name,
                                    p.keys.len(),
                                    p.models.len()
                                ))
                                .strong()
                                .size(16.),
                            )
                            .id_salt("provider")
                            .default_open(true)
                            .show(ui, |ui| {
                                field(ui, "服务商名称", &mut p.name, false);
                                field(ui, "Base URL", &mut p.base_url, false);
                                crate::settings::row(ui, "模型列表接口", "", 200., |ui| {
                                    dropdown(
                                        ui,
                                        "列表",
                                        &mut p.list_protocol,
                                        &[("openai", "OpenAI"), ("gemini", "Gemini")],
                                    );
                                });
                                crate::settings::row(ui, "生图接口", "", 200., |ui| {
                                    dropdown(
                                        ui,
                                        "生图",
                                        &mut p.image_protocol,
                                        &[
                                            ("auto", "自动"),
                                            ("openai_images", "OpenAI Images"),
                                            ("openai_chat", "Chat 多模态"),
                                            ("gemini_native", "Gemini 原生"),
                                            ("stability", "Stability v1"),
                                        ],
                                    );
                                });
                                crate::settings::row(ui, "鉴权方式", "", 200., |ui| {
                                    dropdown(
                                        ui,
                                        "鉴权",
                                        &mut p.auth_mode,
                                        &[
                                            ("bearer", "Bearer"),
                                            ("x_api_key", "x-api-key"),
                                            ("x_google_api_key", "x-goog-api-key"),
                                            ("query_key", "URL ?key="),
                                            ("none", "无"),
                                        ],
                                    );
                                });
                                ui.collapsing("接口路径与自定义请求头", |ui| {
                                    field(ui, "模型列表", &mut p.model_list_path, false);
                                    field(ui, "文生图", &mut p.text_to_image_path, false);
                                    field(ui, "图生图", &mut p.image_to_image_path, false);
                                    field(ui, "Chat", &mut p.chat_path, false);
                                    p.extra_headers.retain_mut(|h| {
                                        ui.horizontal(|ui| {
                                            let width =
                                                ((ui.available_width() - 70.) / 2.).max(50.);
                                            ui.add(
                                                TextEdit::singleline(&mut h.name)
                                                    .desired_width(width)
                                                    .hint_text("请求头名称"),
                                            );
                                            ui.add(
                                                TextEdit::singleline(&mut h.value)
                                                    .desired_width(width)
                                                    .password(true),
                                            );
                                            !ui.small_button("移除").clicked()
                                        })
                                        .inner
                                    });
                                    if ui.button("＋ 请求头").clicked() {
                                        p.extra_headers.push(Default::default())
                                    }
                                });
                                ui.add_space(8.);
                                ui.horizontal(|ui| {
                                    ui.label(RichText::new("API Key").strong());
                                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                        if ui.button("移除服务商").clicked() {
                                            remove = Some(idx);
                                        }
                                        if ui.button("全部同步").clicked() {
                                            for k in &p.keys {
                                                jobs.push((p.id.clone(), k.id.clone()));
                                            }
                                        }
                                        if ui.button("＋ 密钥").clicked() {
                                            p.add_key();
                                        }
                                    });
                                });
                                let mut removed = None;
                                let mut manual = vec![];
                                for (i, key) in p.keys.iter_mut().enumerate() {
                                    CollapsingHeader::new(format!(
                                        "{}   ·   {} 模型",
                                        key.label,
                                        p.models
                                            .iter()
                                            .filter(|m| m.key_ids.contains(&key.id))
                                            .count()
                                    ))
                                    .id_salt(&key.id)
                                    .default_open(true)
                                    .show(ui, |ui| {
                                        field(ui, "Key 备注", &mut key.label, false);
                                        field(ui, "API Key", &mut key.secret, true);
                                        ui.with_layout(
                                            Layout::right_to_left(Align::Center),
                                            |ui| {
                                                if self.syncing.contains(&key.id) {
                                                    ui.spinner();
                                                } else if ui.button("同步模型").clicked() {
                                                    jobs.push((p.id.clone(), key.id.clone()))
                                                }
                                                if ui.button("移除密钥").clicked() {
                                                    removed = Some(i)
                                                }
                                            },
                                        );
                                        ui.horizontal(|ui| {
                                            ui.add(
                                                TextEdit::singleline(&mut key.draft)
                                                    .hint_text("手动输入模型 ID")
                                                    .desired_width(
                                                        (ui.available_width() - 92.).max(90.),
                                                    ),
                                            );
                                            if ui.button("＋ 绑定").clicked()
                                                && !key.draft.trim().is_empty()
                                            {
                                                manual.push((
                                                    key.id.clone(),
                                                    key.draft.trim().to_owned(),
                                                ));
                                                key.draft.clear()
                                            }
                                        });
                                        let find = self.model_filter.to_lowercase();
                                        ScrollArea::vertical()
                                            .id_salt(&key.id)
                                            .max_height(185.)
                                            .slim(ui, |ui| {
                                                for m in p.models.iter_mut().filter(|m| {
                                                    m.key_ids.contains(&key.id)
                                                        && (m.id.to_lowercase().contains(&find)
                                                            || m.name
                                                                .to_lowercase()
                                                                .contains(&find))
                                                }) {
                                                    ui.horizontal(|ui| {
                                                        if m.manual_key_ids.contains(&key.id) {
                                                            ui.colored_label(accent(ui), "手动");
                                                        }
                                                        ui.add_sized(
                                                            [ui.available_width() - 70., 24.],
                                                            Label::new(&m.id).truncate(),
                                                        )
                                                        .on_hover_text(&m.name);
                                                        ui.with_layout(
                                                            Layout::right_to_left(Align::Center),
                                                            |ui| {
                                                                if ui.small_button("移除").clicked()
                                                                {
                                                                    m.key_ids
                                                                        .retain(|s| s != &key.id);
                                                                    m.manual_key_ids
                                                                        .retain(|s| s != &key.id);
                                                                }
                                                            },
                                                        );
                                                    });
                                                }
                                            });
                                    });
                                }
                                for (k, m) in manual {
                                    p.bind(&k, &m, &m, true)
                                }
                                if let Some(i) = removed {
                                    let k = p.keys.remove(i);
                                    for m in &mut p.models {
                                        m.key_ids.retain(|id| *id != k.id);
                                        m.manual_key_ids.retain(|id| *id != k.id)
                                    }
                                }
                                p.models.retain(|m| !m.key_ids.is_empty());
                            });
                        });
                });
                ui.add_space(14.);
            }
        });
        if let Some(idx) = remove {
            self.cfg.providers.remove(idx);
        }
        for (pid, kid) in jobs {
            if let Some(p) = self.cfg.providers.iter().find(|p| p.id == pid)
                && let Some(k) = p.keys.iter().find(|k| k.id == kid)
                && self.syncing.insert(kid.clone())
            {
                let (tx, p, k) = (self.tx.clone(), p.clone(), k.clone());
                thread::spawn(move || {
                    let _ = tx.send(Msg::Models(pid, kid, p.sync(&k)));
                });
            }
        }
    }
    fn transfer_config(&mut self, export: bool) -> Result<()> {
        let dlg = rfd::FileDialog::new().add_filter("NikonLink AI", &["json"]);
        if export {
            if let Some(path) = dlg.set_file_name("NikonLink-AI.json").save_file() {
                let b = serde_json::to_vec_pretty(&self.cfg)?;
                Config::parse(&b)?;
                fs::write(path, b)?;
                self.status = "配置已导出，文件含明文密钥".into();
            }
        } else if let Some(path) = dlg.pick_file() {
            anyhow::ensure!(path.metadata()?.len() <= 8 << 20, "文件过大");
            let cfg = Config::parse(&fs::read(path)?)?;
            anyhow::ensure!(!cfg.providers.is_empty(), "配置为空");
            cfg.save()?;
            self.cfg = cfg;
            self.status = "已导入 AI 服务商，请核对服务地址".into();
        }
        Ok(())
    }
}
