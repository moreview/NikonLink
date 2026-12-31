use super::*;
use crate::surface::{self, SlimScroll};
use crate::ui::{Y, accent, theme};
use egui::*;
use egui_phosphor::regular as ic;

// Keep icon, label and metadata aligned independently of string widths.
pub(super) fn nav_row(
    ui: &mut Ui,
    width: f32,
    icon: &str,
    label: &str,
    trailing: &str,
    selected: bool,
) -> Response {
    let (r, res) = ui.allocate_exact_size(vec2(width, 36.), Sense::click());
    res.widget_info(|| {
        WidgetInfo::selected(
            WidgetType::SelectableLabel,
            ui.is_enabled(),
            selected,
            label,
        )
    });
    let p = ui.painter_at(r);
    let visuals = ui.visuals();
    let fg = if selected {
        accent(ui)
    } else {
        visuals.text_color()
    };
    if selected || res.hovered() || res.has_focus() {
        let fill = if selected {
            visuals.selection.bg_fill
        } else {
            visuals.widgets.hovered.weak_bg_fill
        };
        p.rect_filled(r, 5., fill);
    }
    if selected {
        p.rect_filled(
            Rect::from_center_size(r.left_center() + vec2(1.5, 0.), vec2(3., 18.)),
            1.,
            accent(ui),
        );
    }
    let origin = r.left_center();
    p.text(
        origin + vec2(21., 0.),
        Align2::CENTER_CENTER,
        icon,
        FontId::proportional(18.),
        fg,
    );
    p.text(
        origin + vec2(41., 0.),
        Align2::LEFT_CENTER,
        label,
        FontId::proportional(14.),
        fg,
    );
    if !trailing.is_empty() {
        p.text(
            r.right_center() - vec2(12., 0.),
            Align2::RIGHT_CENTER,
            trailing,
            FontId::proportional(12.),
            if selected {
                fg
            } else {
                visuals.weak_text_color()
            },
        );
    }
    res.on_hover_cursor(CursorIcon::PointingHand)
}
fn caption_button(ui: &mut Ui, icon: &str, hint: &str, close: bool) -> bool {
    let (r, res) = ui.allocate_exact_size(vec2(42., 50.), Sense::click());
    let mut fg = ui.visuals().text_color();
    if res.hovered() {
        let fill = if close {
            fg = Color32::WHITE;
            Color32::from_rgb(196, 43, 28)
        } else {
            ui.visuals().widgets.hovered.bg_fill
        };
        ui.painter().rect_filled(r, 0., fill);
    }
    ui.painter().text(
        r.center(),
        Align2::CENTER_CENTER,
        icon,
        FontId::proportional(17.),
        fg,
    );
    res.on_hover_text(hint).clicked()
}
fn action(ui: &mut Ui, icon: &str, text: &str) -> bool {
    ui.add_sized(
        [28., 28.],
        Button::new(RichText::new(icon).size(19.)).frame(false),
    )
    .on_hover_text(text)
    .clicked()
}
impl Studio {
    pub(super) fn chrome(&mut self, ctx: &Context) {
        let maximized = ctx.input(|i| i.viewport().maximized.unwrap_or(false));
        TopBottomPanel::top("nav")
            .exact_height(58.)
            .show_separator_line(false)
            .frame(Frame::new().fill(ctx.style().visuals.panel_fill))
            .show(ctx, |ui| {
                surface::title(ui);
                ui.horizontal_centered(|ui| {
                    ui.spacing_mut().item_spacing.x = 4.;
                    ui.add_space(10.);
                    let logo = ui
                        .add(
                            Image::new(&self.logo)
                                .fit_to_exact_size(vec2(33., 33.))
                                .corner_radius(6)
                                .sense(Sense::click()),
                        )
                        .on_hover_text("NikonLink 菜单")
                        .on_hover_cursor(CursorIcon::PointingHand);
                    let menu = Id::new("program-menu");
                    if logo.clicked() {
                        ui.memory_mut(|m| m.toggle_popup(menu));
                    }
                    popup_below_widget(ui, menu, &logo, PopupCloseBehavior::CloseOnClick, |ui| {
                        let width = 226.;
                        ui.set_width(width);
                        ui.spacing_mut().item_spacing.y = 3.;
                        let (head, _) = ui.allocate_exact_size(vec2(width, 32.), Sense::hover());
                        ui.painter().text(
                            head.left_center() + vec2(12., 0.),
                            Align2::LEFT_CENTER,
                            "NikonLink",
                            FontId::proportional(15.),
                            ui.visuals().text_color(),
                        );
                        ui.painter().text(
                            head.right_center() - vec2(12., 0.),
                            Align2::RIGHT_CENTER,
                            concat!("v", env!("CARGO_PKG_VERSION")),
                            FontId::proportional(12.),
                            ui.visuals().weak_text_color(),
                        );
                        ui.separator();
                        for (i, (ico, label, shortcut)) in [
                            (ic::FILE_IMAGE, "打开照片", "Ctrl+O"),
                            (ic::FOLDER_OPEN, "打开文件夹", ""),
                            (ic::GEAR, "设置", "Ctrl+,"),
                            (ic::INFO, "关于 NikonLink", ""),
                            (ic::POWER, "退出", "Alt+F4"),
                        ]
                        .iter()
                        .enumerate()
                        {
                            if i == 2 || i == 4 {
                                ui.separator();
                            }
                            if nav_row(ui, width, ico, label, shortcut, false).clicked() {
                                match i {
                                    0 => self.open(false),
                                    1 => self.open(true),
                                    2 => {
                                        self.settings = true;
                                        self.about = false;
                                    }
                                    3 => {
                                        self.about = true;
                                        self.settings = false;
                                    }
                                    _ => ctx.send_viewport_cmd(ViewportCommand::Close),
                                }
                            }
                        }
                    });
                    ui.add_space(6.);
                    let brand = ui.label(RichText::new("NikonLink").size(22.).strong().italics());
                    title_drag(ui, brand.rect, maximized, "brand-drag");
                    ui.add_space(16.);
                    let width = (ui.available_width() - 410.).clamp(320., 510.);
                    let tab = surface::segments(
                        ui,
                        width,
                        &[
                            (ic::IMAGES, "相册"),
                            (ic::CAMERA, "遥控拍摄"),
                            (ic::SLIDERS_HORIZONTAL, "修图"),
                            (ic::CLOUD, "云创"),
                            (ic::SPARKLE, "AI 创作"),
                        ],
                        self.tab,
                    );
                    if tab != self.tab {
                        self.go(tab);
                        if tab > 0 {
                            self.right = true;
                        }
                    }
                    ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                        if caption_button(ui, ic::X, "关闭", true) {
                            ctx.send_viewport_cmd(ViewportCommand::Close);
                        }
                        if caption_button(
                            ui,
                            if maximized { ic::COPY } else { ic::SQUARE },
                            if maximized { "还原" } else { "最大化" },
                            false,
                        ) {
                            ctx.send_viewport_cmd(ViewportCommand::Maximized(!maximized));
                        }
                        if caption_button(ui, ic::MINUS, "最小化", false) {
                            ctx.send_viewport_cmd(ViewportCommand::Minimized(true));
                        }
                        ui.add_space(8.);
                        if crate::ui::panel_toggle(ui, self.right, true) {
                            self.right = !self.right;
                        }
                        if crate::ui::panel_toggle(ui, self.left, false) {
                            self.left = !self.left;
                        }
                        if action(
                            ui,
                            if self.prefs.light { ic::MOON } else { ic::SUN },
                            "切换深浅主题",
                        ) {
                            self.prefs.light = !self.prefs.light;
                            theme(ctx, self.prefs.light);
                        }
                        if action(ui, ic::GEAR, "设置   Ctrl+,") {
                            self.settings = true;
                            self.about = false;
                        }
                        ui.add_space(8.);
                        self.output_action(ui);
                        let r = ui.available_rect_before_wrap();
                        if r.width() > 0. {
                            title_drag(ui, r, maximized, "title-drag");
                        }
                    });
                });
            });
        if !maximized && !self.settings && !self.about && self.delete.is_empty() {
            resize_edges(ctx);
        }
    }
    fn output_action(&mut self, ui: &mut Ui) {
        if self.transfer {
            if ui.button("暂停下载").clicked()
                && let Some(l) = &self.link
            {
                l.cancel.store(true, Ordering::Relaxed);
            }
        } else if self.export {
            if ui.button("停止导出").clicked() {
                self.cancel.store(true, Ordering::Relaxed);
            }
        } else {
            let n = self.selected.len();
            let (icon, label) = if self.card {
                (ic::DOWNLOAD_SIMPLE, "下载")
            } else {
                (ic::EXPORT, "导出")
            };
            let text = if n > 1 {
                format!("{icon}  {label} · {n}")
            } else {
                format!("{icon}  {label}")
            };
            let enabled =
                n > 0 && (self.card || n > 1 || self.current.as_ref().is_some_and(|i| !i.video()));
            let tip = if self.card {
                "下载选中的原片"
            } else if n > 1 {
                "批量套用当前调整并导出"
            } else {
                "导出当前照片"
            };
            let btn = Button::new(
                RichText::new(text)
                    .color(if enabled {
                        crate::ui::INK
                    } else {
                        ui.visuals().text_color()
                    })
                    .strong(),
            )
            .min_size(vec2(78., 31.))
            .corner_radius(8);
            if ui
                .add_enabled(enabled, if enabled { btn.fill(Y) } else { btn })
                .on_hover_text(format!("{tip}\n{}", self.prefs.output.display()))
                .clicked()
            {
                if self.card {
                    self.download()
                } else {
                    self.export()
                }
            }
        }
    }
    pub(super) fn preferences(&mut self, ctx: &Context) {
        if self.about {
            let mut open = true;
            Window::new("关于 NikonLink")
                .open(&mut open)
                .anchor(Align2::CENTER_CENTER, Vec2::ZERO)
                .collapsible(false)
                .resizable(false)
                .show(ctx, |ui| {
                    ui.memory_mut(|m| m.set_modal_layer(ui.layer_id()));
                    ui.set_width(385.);
                    ui.add_space(14.);
                    ui.horizontal(|ui| {
                        ui.add(
                            Image::new(&self.logo)
                                .fit_to_exact_size(vec2(68., 68.))
                                .corner_radius(12),
                        );
                        ui.vertical(|ui| {
                            ui.label(RichText::new("NikonLink").size(27.).strong().italics());
                            ui.weak(format!(
                                "影像工作台   /   Windows x64   ·   v{}",
                                env!("CARGO_PKG_VERSION")
                            ));
                        });
                    });
                    ui.add_space(8.);
                    ui.separator();
                    ui.label("无线图传、遥控拍摄、RAW 显影与影像创作");
                    ui.weak("Rust  ·  egui  ·  Phosphor Icons  ·  fcs-raw  ·  ticoraw");
                    ui.weak("本项目为非官方工具，与尼康公司无关联。");
                    ui.hyperlink_to("NikonLink   ↗", "https://github.com/moreview/NikonLink");
                    ui.add_space(8.);
                });
            self.about = open && !ctx.input(|i| i.key_pressed(Key::Escape));
        }
        if !self.settings {
            return;
        }
        let mut open = true;
        let width = (ctx.screen_rect().width() - 72.).clamp(730., 980.);
        let height = (ctx.screen_rect().height() - 132.).clamp(397., 665.);
        Window::new("设置")
            .id(Id::new("preferences"))
            .open(&mut open)
            .collapsible(false)
            .resizable(false)
            .anchor(Align2::CENTER_CENTER, Vec2::ZERO)
            .show(ctx, |ui| {
                ui.memory_mut(|m| m.set_modal_layer(ui.layer_id()));
                ui.set_width(width);
                ui.horizontal_top(|ui| {
                    ui.allocate_ui_with_layout(
                        vec2(160., height),
                        Layout::top_down(Align::Min),
                        |ui| {
                            ui.add_space(10.);
                            ui.spacing_mut().item_spacing.y = 5.;
                            for (i, (icon, text)) in [
                                (ic::MONITOR, "工作区"),
                                (ic::HARD_DRIVE, "存储与导出"),
                                (ic::WIFI_HIGH, "相机连接"),
                                (ic::KEY, "AI 服务商"),
                                (ic::CLOUD, "云创与缓存"),
                                (ic::BOOK_OPEN, "操作指南"),
                            ]
                            .iter()
                            .enumerate()
                            {
                                if nav_row(ui, 160., icon, text, "", self.settings_page == i)
                                    .clicked()
                                {
                                    self.settings_page = i;
                                }
                            }
                        },
                    );
                    ui.allocate_space(vec2(1., height));
                    ui.painter().vline(
                        ui.cursor().left() - 5.,
                        ui.min_rect().y_range(),
                        ui.visuals().widgets.noninteractive.bg_stroke,
                    );
                    ui.add_space(16.);
                    ui.allocate_ui_with_layout(
                        vec2(width - 202., height),
                        Layout::top_down(Align::Min),
                        |ui| {
                            ui.spacing_mut().item_spacing = vec2(12., 12.);
                            ui.add_space(8.);
                            let top = ui.cursor().top();
                            crate::settings::page_header(ui, self.settings_page);
                            let header = ui.cursor().top() - top;
                            let footer = if self.settings_page == 3 { 78. } else { 0. };
                            ScrollArea::vertical()
                                .id_salt(("options", self.settings_page))
                                .max_height((height - header - footer - 20.).max(180.))
                                .auto_shrink([false, false])
                                .slim(ui, |ui| {
                                    ui.set_min_width(ui.available_width());
                                    self.options(ui);
                                });
                            if self.settings_page == 3 {
                                self.ai_settings_footer(ui);
                            }
                        },
                    );
                });
            });
        if !ctx.wants_keyboard_input()
            && self.confirm.is_empty()
            && ctx.input(|i| i.key_pressed(Key::Escape))
        {
            open = false;
        }
        if !open {
            self.save_prefs();
            self.confirm.clear();
        }
        self.settings = open;
    }
}

fn title_drag(ui: &mut Ui, r: Rect, max: bool, id: &str) {
    let drag = ui.interact(
        r.shrink2(vec2(0., 4.)),
        Id::new(id),
        Sense::click_and_drag(),
    );
    if drag.double_clicked() {
        ui.ctx().send_viewport_cmd(ViewportCommand::Maximized(!max));
    } else if drag.drag_started_by(PointerButton::Primary) {
        ui.ctx().send_viewport_cmd(ViewportCommand::StartDrag);
    }
}
fn resize_edges(ctx: &Context) {
    use egui::ResizeDirection::*;
    let Some(p) = ctx.pointer_hover_pos() else {
        return;
    };
    let r = ctx.screen_rect();
    let left = p.x < r.left() + 5.;
    let right = p.x > r.right() - 5.;
    let top = p.y < r.top() + 5.;
    let bottom = p.y > r.bottom() - 5.;
    let (dir, cursor) = match (left, right, top, bottom) {
        (true, _, true, _) => (NorthWest, CursorIcon::ResizeNwSe),
        (_, true, true, _) => (NorthEast, CursorIcon::ResizeNeSw),
        (true, _, _, true) => (SouthWest, CursorIcon::ResizeNeSw),
        (_, true, _, true) => (SouthEast, CursorIcon::ResizeNwSe),
        (true, _, _, _) => (West, CursorIcon::ResizeHorizontal),
        (_, true, _, _) => (East, CursorIcon::ResizeHorizontal),
        (_, _, true, _) => (North, CursorIcon::ResizeVertical),
        (_, _, _, true) => (South, CursorIcon::ResizeVertical),
        _ => return,
    };
    ctx.set_cursor_icon(cursor);
    if ctx.input(|i| i.pointer.primary_pressed()) {
        ctx.send_viewport_cmd(ViewportCommand::BeginResize(dir));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn navigation_columns_do_not_follow_label_length() {
        let ctx = Context::default();
        crate::ui::style(&ctx, false);
        for dpi in [1., 1.25, 1.5, 2.] {
            ctx.set_pixels_per_point(dpi);
            let output = ctx.run(RawInput::default(), |ctx| {
                CentralPanel::default().show(ctx, |ui| {
                    nav_row(ui, 226., ic::GEAR, "设置", "Ctrl+,", true);
                    nav_row(ui, 226., ic::FOLDER_OPEN, "打开文件夹", "1", false);
                    nav_row(ui, 226., ic::INFO, "关于 NikonLink", "123456", false);
                });
            });
            let text: Vec<_> = output
                .shapes
                .into_iter()
                .filter_map(|s| match s.shape {
                    Shape::Text(t) => Some(Rect::from_min_size(t.pos, t.galley.size())),
                    _ => None,
                })
                .collect();
            assert_eq!(text.len(), 9);
            for row in text.as_chunks::<3>().0 {
                assert!((row[0].center().x - text[0].center().x).abs() < 0.75);
                assert!((row[1].left() - text[1].left()).abs() < 0.75);
                assert!((row[2].right() - text[2].right()).abs() < 0.75);
                assert!(row[0].right() < row[1].left() && row[1].right() < row[2].left());
            }
        }
    }
}
