use super::*;
use crate::surface::{self, SlimScroll};
use egui::*;
use egui_phosphor::regular as ic;
pub const Y: Color32 = Color32::from_rgb(253, 232, 4);
pub const INK: Color32 = Color32::from_rgb(11, 11, 12);
pub fn accent(ui: &Ui) -> Color32 {
    if ui.visuals().dark_mode {
        Y
    } else {
        Color32::from_rgb(102, 78, 0)
    }
}
pub fn style(ctx: &Context, light: bool) -> Option<FontArc> {
    let mut fonts = FontDefinitions::default();
    let dir = PathBuf::from(std::env::var_os("WINDIR").unwrap_or_else(|| "C:/Windows".into()))
        .join("Fonts");
    let data = ["msyh.ttc", "simhei.ttf", "simsun.ttc", "msjh.ttc"]
        .into_iter()
        .find_map(|file| fs::read(dir.join(file)).ok());
    let font = data.and_then(|b| {
        fonts
            .font_data
            .insert("CJK".into(), Arc::new(FontData::from_owned(b.clone())));
        for fam in fonts.families.values_mut() {
            fam.push("CJK".into());
        }
        FontArc::try_from_vec(b).ok()
    });
    egui_phosphor::add_to_fonts(&mut fonts, egui_phosphor::Variant::Regular);
    ctx.set_fonts(fonts);
    theme(ctx, light);
    font
}
pub(super) fn theme(ctx: &Context, light: bool) {
    ctx.set_theme(if light { Theme::Light } else { Theme::Dark });
    let mut v = if light {
        Visuals::light()
    } else {
        Visuals::dark()
    };
    let line = if light {
        Color32::from_gray(216)
    } else {
        Color32::from_rgb(47, 47, 51)
    };
    v.panel_fill = if light {
        Color32::WHITE
    } else {
        Color32::from_rgb(23, 24, 27)
    };
    v.window_fill = if light {
        Color32::WHITE
    } else {
        Color32::from_rgb(31, 32, 36)
    };
    v.window_stroke = Stroke::new(
        1_f32,
        if light {
            Color32::from_gray(200)
        } else {
            Color32::from_gray(70)
        },
    );
    v.window_shadow = Shadow {
        offset: [0, 10],
        blur: 30,
        spread: 2,
        color: Color32::from_black_alpha(if light { 46 } else { 140 }),
    };
    v.popup_shadow = Shadow {
        offset: [0, 5],
        blur: 16,
        spread: 1,
        color: Color32::from_black_alpha(if light { 38 } else { 118 }),
    };
    for state in [
        &mut v.widgets.inactive,
        &mut v.widgets.active,
        &mut v.widgets.open,
        &mut v.widgets.hovered,
        &mut v.widgets.noninteractive,
    ] {
        state.corner_radius = CornerRadius::same(7);
    }
    v.widgets.hovered.weak_bg_fill = if light {
        Color32::from_gray(224)
    } else {
        Color32::from_rgb(62, 64, 70)
    };
    v.widgets.active.weak_bg_fill = if light {
        Color32::from_gray(213)
    } else {
        Color32::from_rgb(72, 74, 80)
    };
    v.widgets.inactive.bg_stroke = Stroke::NONE;
    v.extreme_bg_color = if light { Color32::from_gray(239) } else { INK };
    v.faint_bg_color = if light {
        Color32::from_gray(243)
    } else {
        Color32::from_rgb(29, 29, 32)
    };
    v.widgets.noninteractive.bg_stroke = Stroke::new(1_f32, line);
    v.widgets.noninteractive.fg_stroke.color = if light {
        INK
    } else {
        Color32::from_rgb(236, 237, 240)
    };
    v.widgets.inactive.weak_bg_fill = if light {
        Color32::from_gray(237)
    } else {
        Color32::from_rgb(43, 45, 50)
    };
    v.widgets.inactive.bg_fill = v.widgets.inactive.weak_bg_fill;
    v.widgets.inactive.fg_stroke.color = if light {
        Color32::from_gray(55)
    } else {
        Color32::from_gray(214)
    };
    v.widgets.hovered.bg_stroke = Stroke::NONE;
    v.widgets.active.bg_stroke = Stroke::new(1_f32, Y);
    v.selection.bg_fill = if light {
        Color32::from_rgb(255, 246, 175)
    } else {
        Color32::from_rgb(55, 51, 23)
    };
    v.selection.stroke = Stroke::new(1_f32, if light { INK } else { Y });
    v.slider_trailing_fill = true;
    v.window_corner_radius = CornerRadius::same(12);
    ctx.set_visuals(v);
    ctx.style_mut(|s| {
        s.spacing.item_spacing = vec2(8., 8.);
        s.spacing.button_padding = vec2(9., 5.);
        s.spacing.interact_size.y = 27.;
        s.spacing.slider_width = 124.;
        s.spacing.slider_rail_height = 4.;
        s.spacing.combo_width = 86.;
        s.spacing.text_edit_width = 170.;
        for t in [TextStyle::Body, TextStyle::Button] {
            s.text_styles.insert(t, FontId::proportional(14.));
        }
        s.text_styles
            .insert(TextStyle::Small, FontId::proportional(12.));
    });
}
pub fn primary(ui: &mut Ui, label: impl Into<String>, wide: bool) -> Response {
    let button = Button::new(RichText::new(label).color(INK).strong())
        .fill(Y)
        .min_size(vec2(0., 32.))
        .corner_radius(8);
    if wide {
        ui.add_sized([ui.available_width(), 32.], button)
    } else {
        ui.add(button)
    }
}
pub fn heading(ui: &mut Ui, title: &str) {
    ui.add_space(5.);
    ui.label(RichText::new(title).strong().size(15.));
    ui.add_space(2.);
}
pub(super) fn field_label(ui: &mut Ui, width: f32, label: &str) {
    let (r, _) = ui.allocate_exact_size(vec2(width, 24.), Sense::hover());
    ui.painter_at(r).text(
        r.left_center(),
        Align2::LEFT_CENTER,
        label,
        FontId::proportional(14.),
        ui.visuals().text_color(),
    );
}
pub fn keyval(ui: &mut Ui, k: &str, v: impl Into<String>) {
    ui.horizontal(|ui| {
        ui.weak(k);
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            let s = v.into();
            ui.add(Label::new(&s).truncate()).on_hover_text(s);
        });
    });
}
pub fn choice(ui: &mut Ui, idx: &mut usize, list: &[&str], id: &str) {
    ComboBox::from_id_salt(id)
        .selected_text(list[*idx])
        .show_ui(ui, |ui| {
            for (i, s) in list.iter().enumerate() {
                ui.selectable_value(idx, i, *s);
            }
        });
}
pub(super) fn panel_toggle(ui: &mut Ui, on: bool, right: bool) -> bool {
    let (r, res) = ui.allocate_exact_size(vec2(28., 28.), Sense::click());
    let color = if res.hovered() {
        accent(ui)
    } else {
        ui.visuals().text_color()
    };
    let r = r.shrink2(vec2(5., 6.));
    ui.painter()
        .rect_stroke(r, 2., Stroke::new(1_f32, color), StrokeKind::Inside);
    let x = if right { r.right() - 6. } else { r.left() + 2. };
    if on {
        ui.painter().rect_filled(
            Rect::from_min_size(pos2(x, r.top() + 2.), vec2(4., 12.)),
            1.,
            color,
        );
    }
    res.on_hover_text(if right { "属性栏" } else { "资源栏" })
        .clicked()
}
impl Studio {
    pub fn interface(&mut self, ctx: &Context) {
        let dropped = ctx.input(|i| {
            i.raw
                .dropped_files
                .iter()
                .filter_map(|f| f.path.clone())
                .collect::<Vec<_>>()
        });
        if !dropped.is_empty() {
            let single = dropped.len() == 1 && dropped[0].is_file();
            self.add(dropped, true);
            if single && self.selected.len() == 1 {
                self.go(2)
            }
        }
        if !ctx.wants_keyboard_input() && !self.settings && !self.about {
            if ctx.input(|i| i.modifiers.command && i.key_pressed(egui::Key::Comma)) {
                self.settings = true;
            }
            if ctx.input(|i| i.key_pressed(egui::Key::Tab)) {
                let show = !self.left && !self.right;
                self.left = show;
                self.right = show
            }
            if ctx.input(|i| i.key_pressed(egui::Key::ArrowLeft)) {
                self.step(-1)
            }
            if ctx.input(|i| i.key_pressed(egui::Key::ArrowRight)) {
                self.step(1)
            }
            if ctx.input(|i| i.modifiers.command && i.key_pressed(egui::Key::A)) {
                self.all()
            }
            if ctx.input(|i| i.modifiers.command && i.key_pressed(egui::Key::O)) {
                self.open(false)
            }
        }
        self.compare = false;
        let mut before = self.edit.clone();
        let old_tab = self.tab;
        self.chrome(ctx);
        TopBottomPanel::bottom("status")
            .exact_height(30.)
            .show_separator_line(false)
            .show(ctx, |ui| {
                ui.horizontal_centered(|ui| {
                    ui.add_space(8.);
                    ui.colored_label(
                        if !self.model.is_empty() {
                            accent(ui)
                        } else {
                            ui.visuals().weak_text_color()
                        },
                        "●",
                    );
                    ui.weak(if self.model.is_empty() {
                        "未连接"
                    } else {
                        &self.model
                    });
                    ui.separator();
                    ui.add(Label::new(&self.status).truncate())
                        .on_hover_text(&self.status);
                });
            });
        if self.left {
            SidePanel::left("resources")
                .default_width(268.)
                .width_range(252.0..=360.)
                .show_separator_line(false)
                .frame(Frame::side_top_panel(&ctx.style()).inner_margin(Margin {
                    left: 18,
                    right: 12,
                    top: 16,
                    bottom: 16,
                }))
                .show(ctx, |ui| {
                    ScrollArea::vertical()
                        .auto_shrink([false, false])
                        .slim(ui, |ui| self.library(ui));
                });
        }
        if self.right {
            SidePanel::right("inspector")
                .default_width(324.)
                .width_range(304.0..=445.)
                .show_separator_line(false)
                .frame(Frame::side_top_panel(&ctx.style()).inner_margin(Margin {
                    left: 18,
                    right: 12,
                    top: 16,
                    bottom: 16,
                }))
                .show(ctx, |ui| {
                    ScrollArea::vertical()
                        .id_salt(self.tab)
                        .auto_shrink([false, false])
                        .slim(ui, |ui| self.tools(ui));
                });
        }
        CentralPanel::default()
            .frame(
                Frame::new()
                    .fill(ctx.style().visuals.extreme_bg_color)
                    .inner_margin(14),
            )
            .show(ctx, |ui| {
                surface::well(ui, ui.max_rect().expand(14.));
                if self.tab == 0 {
                    self.browser(ui)
                } else {
                    self.workbench(ui)
                }
            });
        if !self.settings && !self.about && (self.tab == 2 || self.tab == 3) && self.history(ctx) {
            if before.raw != self.edit.raw {
                self.redevelop()
            }
            before = self.edit.clone();
            self.render()
        }
        if self.edit != before {
            if self.drag.is_none() {
                self.drag = Some(before)
            }
            self.render()
        }
        if !ctx.input(|i| i.pointer.primary_down())
            && let Some(start) = self.drag.take()
            && start != self.edit
        {
            if start.raw != self.edit.raw {
                self.redevelop()
            }
            self.undo.push(start);
            self.redo.clear();
            if self.undo.len() > 60 {
                self.undo.remove(0);
            }
        }
        if old_tab != self.tab {
            ctx.request_repaint()
        }
        self.dialogs(ctx);
        surface::border(ctx);
    }
    pub(super) fn open(&mut self, folder: bool) {
        if folder {
            if let Some(d) = rfd::FileDialog::new().pick_folder() {
                self.add(vec![d], true)
            }
        } else if let Some(paths) = rfd::FileDialog::new()
            .add_filter(
                "影像",
                &[
                    "nef", "nrw", "dng", "jpg", "jpeg", "png", "tiff", "tif", "bmp", "webp", "mov",
                    "mp4", "avi",
                ],
            )
            .pick_files()
        {
            let single = paths.len() == 1;
            self.add(paths, true);
            if single && !self.current.as_ref().is_some_and(|i| i.video()) {
                self.go(2)
            }
        }
    }
    fn library(&mut self, ui: &mut Ui) {
        ui.set_min_width(ui.available_width());
        self.device(ui);
        ui.add_space(20.);
        ui.vertical(|ui| {
            ui.horizontal(|ui| {
                ui.label(RichText::new("相册空间").strong().size(16.));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| self.add_menu(ui));
            });
            ui.add_space(2.);
            for (card, icon, label, count) in [
                (true, ic::SIM_CARD, "相机存储卡", self.remote.len()),
                (false, ic::FOLDER_SIMPLE, "本地资源库", self.files.len()),
            ] {
                let available = !card || !self.model.is_empty();
                let suffix = if available {
                    count.to_string()
                } else {
                    "离线".into()
                };
                ui.add_enabled_ui(available, |ui| {
                    if crate::chrome::nav_row(
                        ui,
                        ui.available_width(),
                        icon,
                        label,
                        &suffix,
                        self.card == card && (card || self.folder.is_none()),
                    )
                    .clicked()
                    {
                        if card { self.source(true); } else { self.show_local_library(); }
                    }
                });
            }
            ui.add_space(4.);
            let changed = ui.add_enabled_ui(!self.card && self.folder.is_some(), |ui| {
                ui.checkbox(&mut self.prefs.include_subfolders, "包含所有子文件夹")
                    .on_hover_text("开启后，右侧同时显示所选文件夹及全部子文件夹内的影像；不跟随目录链接。")
                    .changed()
            }).inner;
            if changed && let Some(folder) = self.folder.clone() { self.choose_folder(folder); }
            self.album_tree(ui);
        });
    }
    fn album_tree(&mut self, ui: &mut Ui) {
        if self.prefs.album_roots.is_empty() {
            ui.add_space(6.);
            ui.weak("添加文件夹，在这里浏览目录。");
            return;
        }
        let rows = self.folders.rows(&self.prefs.album_roots);
        let spacing = ui.spacing().item_spacing.y;
        ui.spacing_mut().item_spacing.y = 0.;
        ScrollArea::vertical()
            .id_salt("album-folders")
            .max_height((ui.ctx().screen_rect().height() * 0.42).clamp(170., 360.))
            .auto_shrink([false, true])
            .slim_rows(ui, 30., rows.len(), |ui, range| {
                ui.spacing_mut().item_spacing.y = 0.;
                for (path, depth) in &rows[range] {
                    let expanded = self.folders.expanded.contains(path);
                    if expanded { self.folders.request(path); }
                    let leaf = matches!(self.folders.entry(path), Some(albums::Directory::Ready(paths)) if paths.is_empty());
                    let (r, response) = ui.allocate_exact_size(vec2(ui.available_width(), 30.), Sense::click());
                    let selected = !self.card && self.folder.as_ref() == Some(path);
                    response.widget_info(|| WidgetInfo::selected(WidgetType::SelectableLabel, true, selected, path.display().to_string()));
                    let painter = ui.painter_at(r);
                    let fg = if selected { accent(ui) } else { ui.visuals().text_color() };
                    if selected || response.hovered() || response.has_focus() {
                        painter.rect_filled(r, 5., if selected { ui.visuals().selection.bg_fill } else { ui.visuals().widgets.hovered.weak_bg_fill });
                    }
                    let indent = (12. * *depth as f32).min((r.width() - 108.).max(0.)) + 6.;
                    let origin = r.left_center() + vec2(indent, 0.);
                    if !leaf {
                        painter.text(origin + vec2(7., 0.), Align2::CENTER_CENTER, if expanded { ic::CARET_DOWN } else { ic::CARET_RIGHT }, FontId::proportional(11.), ui.visuals().weak_text_color());
                    }
                    painter.text(origin + vec2(28., 0.), Align2::CENTER_CENTER, if expanded { ic::FOLDER_OPEN } else { ic::FOLDER_SIMPLE }, FontId::proportional(17.), fg);
                    let name = path.file_name().filter(|v| !v.is_empty()).unwrap_or(path.as_os_str()).to_string_lossy();
                    let x = origin.x + 44.;
                    let mut job = text::LayoutJob::simple_singleline(name.into_owned(), FontId::proportional(13.), fg);
                    job.wrap = text::TextWrapping::truncate_at_width((r.right() - x - 15.).max(1.));
                    let galley = painter.layout_job(job);
                    painter.galley(pos2(x, r.center().y - galley.size().y / 2.), galley, fg);
                    if matches!(self.folders.entry(path), Some(albums::Directory::Loading)) {
                        painter.text(r.right_center() - vec2(7., 0.), Align2::CENTER_CENTER, "·", FontId::proportional(14.), fg);
                    }
                    if response.clicked() {
                        if !leaf && response.interact_pointer_pos().is_some_and(|pos| pos.x < origin.x + 17.) {
                            if expanded { self.folders.expanded.remove(path); }
                            else { self.folders.expanded.insert(path.clone()); self.folders.request(path); }
                        } else { self.choose_folder(path.clone()); }
                    }
                    let hint = match self.folders.entry(path) {
                        Some(albums::Directory::Error(error)) => format!("{}\n未能读取目录：{error}\n可点击上方刷新重试。", path.display()),
                        _ => path.display().to_string(),
                    };
                    let response = response.on_hover_text(hint).on_hover_cursor(CursorIcon::PointingHand);
                    if *depth == 0 {
                        response.context_menu(|ui| {
                            if ui.button("从相册空间移除此文件夹").clicked() {
                                self.remove_album(path);
                                ui.close_menu();
                            }
                            ui.weak("仅移除索引，不删除磁盘原文件。");
                        });
                    }
                }
            });
        ui.spacing_mut().item_spacing.y = spacing;
    }
    fn add_menu(&mut self, ui: &mut Ui) {
        let btn = ui.add(
            Button::new(RichText::new(format!("{} 添加", ic::PLUS)).size(13.))
                .min_size(vec2(62., 28.)),
        );
        let menu = btn.id.with("add-media");
        if btn.clicked() {
            ui.memory_mut(|m| m.toggle_popup(menu));
        }
        popup_below_widget(ui, menu, &btn, PopupCloseBehavior::CloseOnClick, |ui| {
            ui.set_width(194.);
            ui.spacing_mut().item_spacing.y = 3.;
            if crate::chrome::nav_row(ui, 194., ic::FILE_IMAGE, "添加照片", "Ctrl+O", false)
                .clicked()
            {
                self.open(false);
            }
            if crate::chrome::nav_row(ui, 194., ic::FOLDER_OPEN, "添加文件夹", "", false).clicked()
            {
                self.open(true);
            }
        });
    }
    fn device(&mut self, ui: &mut Ui) {
        let connected = !self.model.is_empty();
        ui.horizontal(|ui| {
            ui.label(RichText::new(ic::CAMERA).size(20.).color(accent(ui)));
            ui.label(
                RichText::new(if connected {
                    "我的相机"
                } else {
                    "相机连接"
                })
                .strong()
                .size(16.),
            );
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if ui
                    .add(Button::new(RichText::new(ic::GEAR).size(17.)).frame(false))
                    .on_hover_text("相机连接设置")
                    .clicked()
                {
                    self.settings_page = 2;
                    self.settings = true;
                }
                if ui
                    .add(Button::new(RichText::new(ic::WIFI_HIGH).size(17.)).frame(false))
                    .on_hover_text("打开系统 Wi-Fi 设置")
                    .clicked()
                {
                    let _ = std::process::Command::new("explorer.exe")
                        .arg("ms-settings:network-wifi")
                        .spawn();
                }
                if connected
                    && ui
                        .add(
                            Button::new(RichText::new(ic::ARROWS_CLOCKWISE).size(17.)).frame(false),
                        )
                        .on_hover_text("刷新机身参数")
                        .clicked()
                {
                    self.send(Cmd::RefreshProps);
                }
            });
        });
        if !connected {
            let old = self.prefs.ap;
            ui.add_enabled_ui(self.link.is_none(), |ui| {
                let mode = surface::toggle_buttons(
                    ui,
                    ui.available_width(),
                    &[(ic::WIFI_HIGH, "相机热点"), (ic::HOUSE, "同一 Wi-Fi")],
                    usize::from(!self.prefs.ap),
                );
                self.prefs.ap = mode == 0;
            });
            if old != self.prefs.ap {
                self.save_prefs();
            }
            let ip = if self.prefs.ap {
                &mut self.prefs.ip
            } else {
                &mut self.prefs.sta
            };
            let addr = ui.add(
                TextEdit::singleline(ip)
                    .hint_text("相机 IPv4 地址")
                    .desired_width(f32::INFINITY)
                    .margin(8),
            );
            if self.link.is_none() {
                if primary(ui, "连接相机", true).clicked()
                    || (addr.lost_focus() && ui.input(|i| i.key_pressed(Key::Enter)))
                {
                    self.connection_error = None;
                    match ip.trim().parse::<std::net::Ipv4Addr>() {
                        Ok(ip) => {
                            self.link = Some(camera::Link::spawn(
                                (ip, 15740).into(),
                                &self.prefs,
                                self.tx.clone(),
                            ));
                            self.status = format!("正在连接 {ip} …");
                            self.save_prefs();
                        }
                        Err(_) => self.status = "请检查相机 IP 地址".into(),
                    }
                }
            } else if ui
                .add_sized([ui.available_width(), 32.], Button::new("取消连接"))
                .clicked()
            {
                self.disconnect();
            }
            if let Some(reason) = &self.connection_error {
                ui.add(Label::new(RichText::new(reason).color(accent(ui))).wrap());
                if ui.small_button("复制连接错误").clicked() {
                    ui.ctx().copy_text(reason.clone());
                }
            } else {
                ui.weak(if self.prefs.ap {
                    "请先连接相机的 NIKON_ 热点。"
                } else {
                    "相机与电脑需连接同一路由器。"
                });
            }
            return;
        }
        let battery = self
            .props
            .iter()
            .find(|p| p.id == 0x5001 && (0..=100).contains(&p.value))
            .map(|p| p.value);
        ui.horizontal(|ui| {
            if let Some(level) = battery {
                let icon = match level {
                    0..=20 => ic::BATTERY_LOW,
                    21..=55 => ic::BATTERY_MEDIUM,
                    56..=80 => ic::BATTERY_HIGH,
                    _ => ic::BATTERY_FULL,
                };
                ui.label(RichText::new(format!("{icon} {level}%")).color(accent(ui)))
                    .on_hover_text("机身电量");
            }
            ui.add(Label::new(RichText::new(&self.model).size(16.).strong()).truncate())
                .on_hover_text(&self.model);
        });
        let (r, _) = ui.allocate_exact_size(vec2(ui.available_width(), 100.), Sense::hover());
        let p = ui.painter_at(r);
        p.rect_filled(r, 7., ui.visuals().extreme_bg_color);
        let row_h = r.height() / 2.;
        let col_w = r.width() / 3.;
        for (i, (id, label)) in [
            (0x500e, "模式"),
            (0x5007, "光圈"),
            (0x500d, "快门"),
            (0x500f, "ISO"),
            (0x5010, "补偿"),
            (0x5008, "焦距"),
        ]
        .iter()
        .enumerate()
        {
            let value = self
                .props
                .iter()
                .find(|p| p.id == *id)
                .map(|v| {
                    crate::panels::format_prop(*id, v.value)
                        .replace(" EV", "")
                        .replace(" mm", "mm")
                        .replace(" s", "s")
                })
                .unwrap_or_else(|| "—".into());
            let center = r.min
                + vec2(
                    (i % 3) as f32 * col_w + col_w * 0.5,
                    (i / 3) as f32 * row_h + row_h * 0.5,
                );
            let text_size = if value.chars().count() > 7 { 11.5 } else { 14. };
            let cell = p.with_clip_rect(Rect::from_center_size(center, vec2(col_w, row_h)));
            cell.text(
                center - vec2(0., 10.),
                Align2::CENTER_CENTER,
                label,
                FontId::proportional(12.),
                ui.visuals().weak_text_color(),
            );
            cell.text(
                center + vec2(0., 9.),
                Align2::CENTER_CENTER,
                value,
                FontId::proportional(text_size),
                ui.visuals().text_color(),
            );
        }
        for (n, card) in self.cards.iter().enumerate() {
            let gb = |bytes: u64| bytes as f64 / 1_000_000_000.;
            keyval(
                ui,
                &if self.cards.len() > 1 {
                    format!("卡 {} 剩余", n + 1)
                } else {
                    "存储卡剩余".into()
                },
                format!("{:.1} / {:.1} GB", gb(card.free), gb(card.total)),
            );
            let (track, _) = ui.allocate_exact_size(vec2(ui.available_width(), 4.), Sense::hover());
            ui.painter()
                .rect_filled(track, 2., ui.visuals().extreme_bg_color);
            let remaining = card.free as f32 / card.total as f32;
            if remaining > 0. {
                ui.painter().rect_filled(
                    Rect::from_min_size(track.min, vec2(track.width() * remaining, 4.)),
                    2.,
                    Y,
                );
            }
        }
        if let Some(p) = self.props.iter().find(|p| p.id == 0x5005) {
            keyval(ui, "白平衡", crate::panels::format_prop(p.id, p.value));
        }
        if !self.body.firmware.is_empty() {
            keyval(ui, "固件", &self.body.firmware);
        }
        let beat = if !self.prefs.keep_alive {
            "心跳已关闭".into()
        } else if self.live {
            "实时取景中".into()
        } else if let Some(t) = self.last_beat {
            format!("上次心跳 · {} 秒前", t.elapsed().as_secs())
        } else {
            format!("心跳间隔 · {} 秒", self.prefs.heartbeat)
        };
        ui.small(beat).on_hover_text(&self.route_label);
        ui.collapsing("设备与传输信息", |ui| {
            if !self.body.serial.is_empty() {
                keyval(ui, "序列号", &self.body.serial);
            }
            keyval(ui, "传输分块", "4 MiB");
            keyval(
                ui,
                "断点续传",
                if self.body.partial {
                    "支持"
                } else {
                    "机身未声明"
                },
            );
            ui.small(&self.route_label);
        });
        if primary(ui, format!("{}  遥控拍摄", ic::APERTURE), true).clicked() {
            self.go(1);
            self.right = true;
        }
        ui.columns(2, |cols| {
            if cols[0]
                .add_sized([cols[0].available_width(), 28.], Button::new("配对"))
                .clicked()
            {
                self.send(Cmd::Pair);
            }
            if cols[1]
                .add_sized([cols[1].available_width(), 28.], Button::new("断开连接"))
                .clicked()
            {
                self.disconnect();
            }
        });
    }
    fn disconnect(&mut self) {
        if let Some(l) = &self.link {
            l.quit.store(true, Ordering::Relaxed);
            l.cancel.store(true, Ordering::Relaxed);
            l.send(Cmd::Close);
            self.status = "正在断开相机 …".into()
        }
    }
    pub(super) fn all(&mut self) {
        self.selected = self
            .visible()
            .iter()
            .copied()
            .map(|i| self.items()[i].key())
            .collect();
        if self
            .current
            .as_ref()
            .is_none_or(|item| !self.selected.contains(&item.key()))
            && let Some(i) = self.picked().into_iter().next()
        {
            self.selected.remove(&i.key());
            self.select(i, true)
        }
    }
    fn browser(&mut self, ui: &mut Ui) {
        if !self.card
            && let Some(folder) = &self.folder
        {
            ui.horizontal(|ui| {
                ui.label(RichText::new(ic::FOLDER_OPEN).color(accent(ui)).size(18.));
                let name = folder
                    .file_name()
                    .unwrap_or(folder.as_os_str())
                    .to_string_lossy();
                ui.add(Label::new(RichText::new(name).size(16.).strong()).truncate())
                    .on_hover_text(folder.display().to_string());
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    ui.weak(if self.prefs.include_subfolders {
                        "含全部子文件夹"
                    } else {
                        "仅当前文件夹"
                    });
                });
            });
            ui.add_space(4.);
        }
        ui.horizontal_wrapped(|ui| {
            self.prefs.view = surface::segments(
                ui,
                if ui.available_width() > 605. {
                    218.
                } else {
                    122.
                },
                &[
                    (ic::GRID_FOUR, "网格"),
                    (ic::LIST, "列表"),
                    (ic::IMAGE, "单图"),
                ],
                self.prefs.view,
            );
            choice(
                ui,
                &mut self.prefs.sort,
                &["最新在前", "最早在前", "名称 A–Z", "名称 Z–A"],
                "sort",
            );
            ComboBox::from_id_salt("kind")
                .width(70.)
                .selected_text(if self.filter.is_empty() {
                    "全部"
                } else {
                    &self.filter
                })
                .show_ui(ui, |ui| {
                    for name in ["", "RAW", "JPG", "视频"] {
                        ui.selectable_value(
                            &mut self.filter,
                            name.into(),
                            if name.is_empty() { "全部" } else { name },
                        );
                    }
                });
            ui.add(
                TextEdit::singleline(&mut self.search)
                    .desired_width(105.)
                    .hint_text("搜索文件名"),
            );
            if ui
                .button(RichText::new(ic::ARROWS_CLOCKWISE).size(16.))
                .on_hover_text("刷新相册")
                .clicked()
            {
                if self.card {
                    self.send(Cmd::List)
                } else {
                    self.refresh_files();
                }
            }
        });
        ui.add_space(4.);
        if self.items().is_empty() {
            if self.scan.is_some() && !self.card {
                ui.horizontal(|ui| {
                    ui.spinner();
                    ui.label("正在加载相册…");
                });
                return;
            }
            if !self.card && self.folder.is_some() {
                ui.vertical_centered(|ui| {
                    ui.add_space((ui.available_height() * 0.4).max(0.));
                    ui.label("此文件夹内没有可显示的影像");
                    ui.weak("可选择其他目录，或开启左侧的“包含所有子文件夹”。");
                });
            } else {
                self.empty(ui);
            }
            return;
        }
        let v = self.visible();
        if v.is_empty() && self.search.is_empty() && self.filter.is_empty() {
            if self.scan.is_some() && !self.card {
                ui.horizontal(|ui| {
                    ui.spinner();
                    ui.weak("正在读取当前文件夹…");
                });
            } else {
                ui.vertical_centered(|ui| {
                    ui.add_space((ui.available_height() * 0.4).max(0.));
                    ui.label("此文件夹内没有可显示的影像");
                    ui.weak("可选择其他目录，或开启左侧的“包含所有子文件夹”。");
                });
            }
            return;
        }
        if v.is_empty() && (!self.search.is_empty() || !self.filter.is_empty()) {
            ui.vertical_centered(|ui| {
                ui.add_space((ui.available_height() * 0.45).max(0.));
                ui.weak("没有符合条件的照片");
                if ui.button("清除筛选").clicked() {
                    self.search.clear();
                    self.filter.clear();
                }
            });
            return;
        }
        let mut removed = false;
        if self.prefs.view == 2
            && self.current.is_none()
            && let Some(i) = v.first()
        {
            self.select(self.items()[*i].clone(), false)
        }
        ui.horizontal_wrapped(|ui| {
            surface::toolbar(ui);
            ui.weak(format!(
                "{} 项    /    已选 {}",
                v.len(),
                self.selected.len()
            ));
            if !self.card && self.scan.is_some() {
                ui.spinner();
                ui.weak("继续加载中…");
            }
            if ui.small_button("全选").clicked() {
                self.all()
            }
            if ui.small_button("清空选择").clicked() {
                self.selected.clear()
            }
            if !self.selected.is_empty() {
                if self.card {
                    if ui.button(format!("{}  从相机删除", ic::TRASH)).clicked() {
                        self.delete = self.picked()
                    }
                } else {
                    if ui
                        .button(format!("{}  修图", ic::SLIDERS_HORIZONTAL))
                        .clicked()
                    {
                        self.go(2);
                        self.right = true;
                    }
                    self.ai_shortcut(ui);
                    if ui
                        .button("移出资源库")
                        .on_hover_text("不会删除磁盘原件")
                        .clicked()
                    {
                        self.files.retain(|i| !self.selected.contains(&i.key()));
                        self.reindex_files();
                        removed = true;
                        self.selected.clear();
                        self.current = None;
                        self.clear_image();
                    }
                }
            }
        });
        if removed {
            return;
        }
        if self.prefs.view == 2 {
            self.workbench(ui);
            return;
        }
        let grid = self.prefs.view == 0;
        let cols = if grid {
            (ui.available_width() / self.prefs.grid_size as f32)
                .floor()
                .max(1.) as usize
        } else {
            1
        };
        let w = (ui.available_width() - 8.) / cols as f32 - 8.;
        let h = if grid { w * 0.68 + 34. } else { 60. };
        ScrollArea::vertical().slim_rows(ui, h, v.len().div_ceil(cols), |ui, rows| {
            for row in rows.clone() {
                ui.horizontal(|ui| {
                    for &i in v.iter().skip(row * cols).take(cols) {
                        let item = self.items()[i].clone();
                        let key = item.key();
                        self.request_thumbnail(&item);
                        let (rect, r) = ui.allocate_exact_size(vec2(w, h), Sense::click());
                        let p = ui.painter_at(rect);
                        let selected = self.selected.contains(&key);
                        if selected && !grid {
                            p.rect_filled(rect, 7., ui.visuals().selection.bg_fill);
                        } else if r.hovered() || r.has_focus() {
                            p.rect_filled(rect, 7., ui.visuals().widgets.hovered.weak_bg_fill);
                        }
                        let image = if grid {
                            Rect::from_min_size(rect.min + vec2(5., 5.), vec2(w - 10., h - 37.))
                        } else {
                            Rect::from_min_size(rect.min + vec2(6., 5.), vec2(76., 50.))
                        };
                        let photo = if let Some(t) = self.thumbs.get(&key) {
                            draw(&p, t, image, 1., Vec2::ZERO)
                        } else {
                            p.text(
                                image.center(),
                                Align2::CENTER_CENTER,
                                item.format(),
                                FontId::proportional(14.),
                                ui.visuals().weak_text_color(),
                            );
                            image
                        };
                        if grid && selected {
                            p.rect_stroke(
                                photo.expand(3.),
                                4.,
                                Stroke::new(2_f32, Y),
                                StrokeKind::Inside,
                            );
                        }
                        let pos = if grid {
                            rect.left_bottom() + vec2(5., -15.)
                        } else {
                            rect.left_center() + vec2(94., 0.)
                        };
                        let col = if selected {
                            accent(ui)
                        } else {
                            ui.visuals().text_color()
                        };
                        let tag = if self.saved.contains_key(&item.handle) {
                            "已下载".into()
                        } else if grid {
                            item.format()
                        } else {
                            format!("{:.1} MB", item.size as f64 / 1048576.)
                        };
                        let tag_rect = p.text(
                            pos2(rect.right() - 5., pos.y),
                            Align2::RIGHT_CENTER,
                            tag,
                            FontId::proportional(12.),
                            ui.visuals().weak_text_color(),
                        );
                        let name = if grid {
                            item.name
                                .rsplit_once('.')
                                .map_or(item.name.as_str(), |(base, _)| base)
                        } else {
                            &item.name
                        };
                        let mut job = text::LayoutJob::simple_singleline(
                            name.to_owned(),
                            FontId::proportional(13.),
                            col,
                        );
                        job.wrap = text::TextWrapping::truncate_at_width(
                            (tag_rect.left() - pos.x - 8.).max(1.),
                        );
                        let text = p.layout_job(job);
                        p.galley(pos - vec2(0., text.size().y * 0.5), text, col);
                        if r.clicked() {
                            self.click_item(ui, item.clone(), &v, false)
                        }
                        if r.double_clicked() {
                            if item.video() {
                                if !self.card {
                                    let _ = std::process::Command::new("explorer.exe")
                                        .arg(&item.path)
                                        .spawn();
                                }
                            } else if self.card {
                                self.prefs.view = 2
                            } else {
                                self.go(2)
                            }
                        }
                        r.on_hover_text(&item.name);
                    }
                });
            }
            // Spend any remaining slots immediately outside the viewport.
            for row in [rows.end, rows.end + 1, rows.start.saturating_sub(1)] {
                for &i in v.iter().skip(row * cols).take(cols) {
                    self.request_thumbnail(&self.items()[i].clone());
                }
            }
        });
    }
    fn empty(&mut self, ui: &mut Ui) {
        let r = ui.available_rect_before_wrap();
        let center = r.center() - vec2(0., 58.);
        let p = ui.painter();
        let c = ui.visuals().weak_text_color();
        for sign in [-1., 1.] {
            for side in [-1., 1.] {
                let a = center + vec2(sign * 54., side * 42.);
                for v in [vec2(-sign * 13., 0.), vec2(0., -side * 13.)] {
                    p.line_segment([a, a + v], Stroke::new(1.5_f32, c));
                }
            }
        }
        let polar = |i: f32| Vec2::angled(i * std::f32::consts::TAU / 6.);
        p.circle_stroke(center, 30., Stroke::new(1.5_f32, c));
        for i in 0..6 {
            let v = i as f32;
            p.line_segment(
                [center + polar(v) * 29., center + polar(v + 1.6) * 12.],
                Stroke::new(2_f32, if i == 4 { Y } else { c }),
            );
        }
        let text = if self.tab == 1 {
            "实时取景"
        } else if self.card {
            "等待相机文件"
        } else if self.tab == 4 {
            "AI 创作"
        } else {
            "添加照片到相册"
        };
        p.text(
            center + vec2(0., 80.),
            Align2::CENTER_CENTER,
            text,
            FontId::proportional(21.),
            ui.visuals().text_color(),
        );
        p.text(
            center + vec2(0., 113.),
            Align2::CENTER_CENTER,
            if self.tab == 1 {
                if self.model.is_empty() {
                    "连接相机后，在右侧启动取景"
                } else {
                    "在右侧启动实时取景"
                }
            } else if self.card {
                "连接后刷新存储卡，或切换到本地文件"
            } else if self.tab == 4 {
                "选择模型，输入提示词，或打开照片作为参考"
            } else {
                "拖放文件或文件夹至此  ·  NEF   JPEG   TIFF   PNG"
            },
            FontId::proportional(14.),
            c,
        );
        if !self.card && self.tab != 1 {
            ui.add_space((r.height() * 0.5 + 78.).max(0.));
            ui.horizontal(|ui| {
                ui.add_space((ui.available_width() * 0.5 - 36.).max(0.));
                self.add_menu(ui);
            });
        }
    }
    fn ai_shortcut(&mut self, ui: &mut Ui) {
        if self
            .current
            .as_ref()
            .is_some_and(|i| i.handle == 0 && !i.video())
            && ui
                .button(if ui.max_rect().width() < 520. {
                    ic::SPARKLE.to_owned()
                } else {
                    format!("{}  AI 修图", ic::SPARKLE)
                })
                .on_hover_text("AI 修图 · 以当前照片的调色预览作为参考，不会自动上传")
                .clicked()
        {
            self.reference = true;
            self.right = true;
            self.go(4);
            if let Some(tex) = &self.preview {
                let [w, h] = tex.size();
                let aspect = w as f32 / h as f32;
                self.ratio = [
                    ("1:1", 1.),
                    ("3:4", 0.75),
                    ("4:3", 4. / 3.),
                    ("3:2", 1.5),
                    ("2:3", 2. / 3.),
                    ("16:9", 16. / 9.),
                    ("9:16", 9. / 16.),
                ]
                .into_iter()
                .min_by(|a, b| (aspect - a.1).abs().total_cmp(&(aspect - b.1).abs()))
                .unwrap()
                .0
                .to_owned();
            }
        }
    }
    fn click_item(&mut self, ui: &Ui, item: Item, visible: &[usize], strip: bool) {
        let modifiers = ui.input(|i| i.modifiers);
        if modifiers.shift
            && let Some(anchor) = &self.current
            && let Some(a) = visible.iter().position(|&i| &self.items()[i] == anchor)
            && let Some(b) = visible.iter().position(|&i| self.items()[i] == item)
        {
            if !modifiers.command {
                self.selected.clear();
            }
            for &index in &visible[a.min(b)..=a.max(b)] {
                let key = self.items()[index].key();
                self.selected.insert(key);
            }
            self.focus_item(item);
        } else if strip
            && !modifiers.command
            && self.selected.len() > 1
            && self.selected.contains(&item.key())
        {
            self.focus_item(item);
        } else {
            self.select(item, modifiers.command);
        }
    }
    fn filmstrip(&mut self, ui: &mut Ui) {
        let v = self.visible();
        let index = self.film_position(&v);
        let count = ((ui.available_width() + 6.) / 101.).floor().max(1.) as usize;
        let start = index
            .saturating_sub(count / 2)
            .min(v.len().saturating_sub(count));
        ui.horizontal(|ui| {
            for &i in v.iter().skip(start).take(count) {
                let item = self.items()[i].clone();
                let key = item.key();
                self.request_thumbnail(&item);
                let (r, res) = ui.allocate_exact_size(vec2(94., 64.), Sense::click());
                let p = ui.painter_at(r);
                p.rect_filled(r, 3., ui.visuals().faint_bg_color);
                if let Some(t) = self.thumbs.get(&key) {
                    draw(&p, t, r.shrink(3.), 1., Vec2::ZERO);
                } else {
                    p.text(
                        r.center(),
                        Align2::CENTER_CENTER,
                        item.format(),
                        FontId::proportional(12.),
                        ui.visuals().weak_text_color(),
                    );
                }
                if self.selected.contains(&key) || res.hovered() {
                    p.rect_stroke(
                        r,
                        3.,
                        Stroke::new(
                            2_f32,
                            if self.selected.contains(&key) {
                                Y
                            } else {
                                ui.visuals().weak_text_color()
                            },
                        ),
                        StrokeKind::Inside,
                    );
                }
                if res.clicked() {
                    self.click_item(ui, item.clone(), &v, true);
                }
                res.on_hover_text(&item.name);
            }
        });
    }
    fn workbench(&mut self, ui: &mut Ui) {
        let live = self.tab == 1;
        ui.horizontal_wrapped(|ui| {
            surface::toolbar(ui);
            if live {
                ui.label(RichText::new("LIVE VIEW").strong().color(accent(ui)));
                ui.weak(&self.model);
            } else {
                if ui
                    .button(ic::CARET_LEFT)
                    .on_hover_text("上一张  ←")
                    .clicked()
                {
                    self.step(-1)
                }
                if ui
                    .button(ic::CARET_RIGHT)
                    .on_hover_text("下一张  →")
                    .clicked()
                {
                    self.step(1)
                }
                if let Some(i) = &self.current {
                    let width = (ui.max_rect().width() - 412.).clamp(96., 310.);
                    ui.add_sized(
                        [width, 27.],
                        Label::new(RichText::new(&i.name).strong()).truncate(),
                    )
                    .on_hover_text(&i.name);
                }
                if !self.card {
                    self.compare = ui
                        .button(if ui.max_rect().width() < 520. {
                            ic::EYE.to_owned()
                        } else {
                            format!("{}  按住对比", ic::EYE)
                        })
                        .on_hover_text("按住对比原图，松开恢复当前调整")
                        .is_pointer_button_down_on();
                    if self.tab == 2 || self.tab == 3 {
                        self.ai_shortcut(ui);
                    }
                    if self.revision != self.rendered && self.src.is_some() {
                        ui.spinner();
                    }
                    if self.selected.len() > 1 {
                        ui.weak(format!("批量 · {} 张", self.selected.len()));
                    }
                }
                if self.card
                    && let Some(path) = self
                        .current
                        .as_ref()
                        .and_then(|i| self.saved.get(&i.handle))
                        .cloned()
                    && ui.button("编辑已下载原图").clicked()
                {
                    self.add(vec![path], true);
                    self.go(2)
                }
            }
            if !live {
                if ui.button("适应").clicked() {
                    self.zoom = None;
                    self.pan = Vec2::ZERO;
                }
                if self.card {
                    ui.weak("机身预览 · 下载后可看原图");
                } else if self.full.is_some() {
                    if ui
                        .button("1:1")
                        .on_hover_text("一个图像像素对应一个屏幕像素")
                        .clicked()
                    {
                        self.zoom = Some(1.);
                        self.pan = Vec2::ZERO;
                    }
                    ui.weak(format!("{:.0}%", self.scale * 100.));
                    if self.detail.loading {
                        ui.spinner();
                        ui.weak("载入原图");
                    }
                }
            }
        });
        ui.add_space(4.);
        if !live && self.items().len() > 1 && ui.available_height() > 360. {
            TopBottomPanel::bottom("filmstrip")
                .exact_height(82.)
                .show_separator_line(false)
                .frame(Frame::new().inner_margin(Margin::symmetric(0, 4)))
                .show_inside(ui, |ui| self.filmstrip(ui));
        }
        let tex = if live {
            &self.frame
        } else if self.compare {
            &self.original
        } else {
            &self.preview
        };
        let Some(t) = tex else {
            if !live && let Some(item) = &self.current {
                let r = ui.available_rect_before_wrap();
                let text = if item.video() {
                    "视频 · 下载后可使用系统播放器打开"
                } else if self.status.starts_with("读取失败") {
                    &self.status
                } else if self.card {
                    "等待机身预览 · 可直接下载原件"
                } else {
                    "正在解码影像…"
                };
                ui.painter().text(
                    r.center(),
                    Align2::CENTER_CENTER,
                    text,
                    FontId::proportional(16.),
                    ui.visuals().weak_text_color(),
                );
                return;
            }
            self.empty(ui);
            return;
        };
        let (r, resp) = ui.allocate_exact_size(ui.available_size(), Sense::click_and_drag());
        let painter = ui.painter_at(r);
        let img = if live {
            draw(&painter, t, r, 1., Vec2::ZERO)
        } else {
            let source = if self.compare {
                self.baseline.as_ref()
            } else {
                self.full.as_ref()
            };
            let edit = (!self.compare).then_some(&self.edit);
            let dims = source
                .map(|full| edit.map_or(full.dimensions(), |e| e.output_size(full.dimensions())))
                .unwrap_or((t.size()[0] as u32, t.size()[1] as u32));
            let size = vec2(dims.0 as f32, dims.1 as f32);
            let dpi = ui.ctx().pixels_per_point();
            let fit = (r.size() / size).min_elem() * dpi;
            if resp.hovered() {
                let delta = ui.input(|i| i.smooth_scroll_delta.y);
                if delta != 0. {
                    let old = self.zoom.unwrap_or(fit);
                    let new = (old * (delta * 0.002).exp()).clamp(fit.min(1.), fit.max(12.));
                    let anchor = resp.hover_pos().unwrap_or(r.center()) - r.center();
                    self.pan = anchor + (self.pan - anchor) * (new / old);
                    self.zoom = (new != fit).then_some(new);
                }
            }
            self.pan += resp.drag_delta();
            if resp.double_clicked() {
                self.zoom = None;
                self.pan = Vec2::ZERO;
            }
            self.scale = self.zoom.unwrap_or(fit);
            let display = size * (self.scale / dpi);
            let limit = ((display - r.size()) * 0.5).max(Vec2::ZERO);
            self.pan = self.pan.clamp(-limit, limit);
            let origin = r.center() + self.pan - display * 0.5;
            let img = Rect::from_min_size(
                pos2(
                    (origin.x * dpi).round() / dpi,
                    (origin.y * dpi).round() / dpi,
                ),
                display,
            );
            if self.zoom.is_none() {
                ui.painter().add(
                    Shadow {
                        offset: [0, 3],
                        blur: 12,
                        spread: 0,
                        color: Color32::from_black_alpha(if ui.visuals().dark_mode {
                            110
                        } else {
                            34
                        }),
                    }
                    .as_shape(img, 0),
                );
            }
            painter.image(
                t.id(),
                img,
                Rect::from_min_max(Pos2::ZERO, pos2(1., 1.)),
                Color32::WHITE,
            );
            self.detail.loading = false;
            if let Some(full) = source
                && (display * dpi - t.size_vec2()).max_elem() > 0.5
                && (self.compare
                    || (self.rendered == self.revision
                        && (self.developed == self.edit.raw
                            || self
                                .current
                                .as_ref()
                                .is_some_and(|it| !photo::raw(&it.path)))))
            {
                self.detail
                    .paint(&painter, img, full, edit, dims, self.scale);
            }
            img
        };
        if self.tab == 2
            && self.inspector == 2
            && self.right
            && self.edit.enabled[3]
            && !self.compare
            && !self.card
        {
            for (index, layer) in self
                .edit
                .layers
                .iter_mut()
                .enumerate()
                .filter(|(_, l)| l.visible)
            {
                let pos = img.min + img.size() * vec2(layer.x, layer.y) / 100.;
                let handle = Rect::from_center_size(pos, vec2(20., 20.)).intersect(r);
                let drag = ui
                    .interact(handle, ui.id().with(("caption", index)), Sense::drag())
                    .on_hover_cursor(CursorIcon::Grab);
                if r.contains(pos) {
                    ui.painter_at(r).circle(
                        pos,
                        if drag.hovered() { 7. } else { 5. },
                        Y,
                        Stroke::new(1_f32, Color32::BLACK),
                    );
                }
                if drag.dragged()
                    && let Some(at) = drag.interact_pointer_pos()
                {
                    let pct = (at - img.min) / img.size() * 100.;
                    layer.x = pct.x.clamp(0., 99.);
                    layer.y = pct.y.clamp(0., 99.);
                }
            }
        }
        if live
            && resp.clicked()
            && let Some(pos) = resp.interact_pointer_pos().filter(|p| img.contains(*p))
        {
            let d = (pos - img.min) / img.size();
            self.send(Cmd::Focus(Some((
                (d.x * 1024.).min(1023.) as u32,
                (d.y * 768.).min(767.) as u32,
            ))));
        }
    }
}
fn draw(p: &Painter, t: &TextureHandle, r: Rect, zoom: f32, pan: Vec2) -> Rect {
    let size = t.size_vec2();
    let scale = (r.size() / size).min_elem() * zoom;
    let image = Rect::from_center_size(r.center() + pan, size * scale);
    p.image(
        t.id(),
        image,
        Rect::from_min_max(Pos2::ZERO, pos2(1., 1.)),
        Color32::WHITE,
    );
    image
}
