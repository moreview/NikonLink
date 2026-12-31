//! Shared surface treatment for the native frame, tools and album browser.
use crate::ui::Y;
use eframe::egui::*;
use raw_window_handle::{HasWindowHandle, RawWindowHandle};
use windows_sys::Win32::{Graphics::Dwm::*, UI::Controls::MARGINS};

// Ask DWM for the standard outer shadow, without restoring native captions.
// A one-pixel client border remains visible even if desktop effects are off.
pub fn enable_shadow(cc: &eframe::CreationContext<'_>) {
    let Ok(window) = cc.window_handle() else {
        return;
    };
    let RawWindowHandle::Win32(handle) = window.as_raw() else {
        return;
    };
    let hwnd = handle.hwnd.get() as _;
    let policy = DWMNCRP_ENABLED;
    let corners = DWMWCP_ROUND;
    let margins = MARGINS {
        cxLeftWidth: 1,
        cxRightWidth: 1,
        cyTopHeight: 1,
        cyBottomHeight: 1,
    };
    // SAFETY: CreationContext owns a live window and DWM copies both inputs synchronously.
    unsafe {
        DwmSetWindowAttribute(
            hwnd,
            DWMWA_NCRENDERING_POLICY as u32,
            std::ptr::from_ref(&policy).cast(),
            size_of_val(&policy) as u32,
        );
        DwmExtendFrameIntoClientArea(hwnd, &margins);
        DwmSetWindowAttribute(
            hwnd,
            DWMWA_WINDOW_CORNER_PREFERENCE as u32,
            std::ptr::from_ref(&corners).cast(),
            size_of_val(&corners) as u32,
        );
    }
}
pub fn border(ctx: &Context) {
    if ctx.input(|i| i.viewport().maximized.unwrap_or(false)) {
        return;
    }
    let active = ctx.input(|i| i.focused);
    let color = if ctx.style().visuals.dark_mode {
        if active {
            Color32::from_rgb(106, 109, 116)
        } else {
            Color32::from_gray(78)
        }
    } else {
        Color32::from_gray(if active { 132 } else { 176 })
    };
    let p = ctx.layer_painter(LayerId::new(Order::Foreground, Id::new("window-outline")));
    p.rect_stroke(
        ctx.screen_rect(),
        8.,
        Stroke::new(1. / ctx.pixels_per_point(), color),
        StrokeKind::Inside,
    );
}
fn gradient(p: &Painter, r: Rect, top: Color32, bottom: Color32) {
    if !r.is_positive() {
        return;
    }
    let mut m = Mesh::default();
    for (point, color) in [
        (r.left_top(), top),
        (r.right_top(), top),
        (r.right_bottom(), bottom),
        (r.left_bottom(), bottom),
    ] {
        m.colored_vertex(point, color);
    }
    m.add_triangle(0, 1, 2);
    m.add_triangle(0, 2, 3);
    p.add(m);
}
pub fn title(ui: &Ui) {
    let r = ui.max_rect();
    let p = ui.painter();
    let (top, bottom) = if ui.visuals().dark_mode {
        (Color32::from_rgb(34, 35, 39), Color32::from_rgb(25, 26, 29))
    } else {
        (Color32::WHITE, Color32::from_rgb(247, 248, 250))
    };
    gradient(p, r, top, bottom);
}
pub fn well(ui: &Ui, r: Rect) {
    gradient(
        ui.painter(),
        Rect::from_min_size(r.min, vec2(r.width(), 8.)),
        Color32::from_black_alpha(if ui.visuals().dark_mode { 58 } else { 14 }),
        Color32::TRANSPARENT,
    );
}
// Preserve button hit areas; only show the surface when the control is in use.
pub fn toolbar(ui: &mut Ui) {
    ui.visuals_mut().widgets.inactive.weak_bg_fill = Color32::TRANSPARENT;
    ui.spacing_mut().button_padding = vec2(7., 5.);
    ui.spacing_mut().item_spacing.x = 4.;
}
// egui uses the parent widget foreground for its scroll thumb. Restore the
// original style in the content UI so text, controls and nested views stay neutral.
fn scroll_style(ui: &mut Ui) -> std::sync::Arc<Style> {
    let normal = ui.style().clone();
    let s = ui.style_mut();
    let bar = &mut s.spacing.scroll;
    bar.floating = true;
    bar.foreground_color = true;
    bar.floating_width = 2.5;
    bar.bar_width = 5.;
    bar.floating_allocated_width = 8.;
    bar.bar_inner_margin = 1.;
    bar.bar_outer_margin = 0.;
    bar.handle_min_length = 28.;
    bar.dormant_handle_opacity = 0.70;
    bar.active_handle_opacity = 0.93;
    bar.interact_handle_opacity = 1.;
    bar.dormant_background_opacity = 0.;
    bar.active_background_opacity = 0.;
    bar.interact_background_opacity = 0.18;
    let widgets = &mut s.visuals.widgets;
    for state in [
        &mut widgets.inactive,
        &mut widgets.hovered,
        &mut widgets.active,
    ] {
        state.fg_stroke.color = Y;
        state.corner_radius = CornerRadius::same(3);
    }
    normal
}
pub trait SlimScroll {
    fn slim(self, ui: &mut Ui, content: impl FnOnce(&mut Ui));
    fn slim_rows(
        self,
        ui: &mut Ui,
        height: f32,
        count: usize,
        content: impl FnOnce(&mut Ui, std::ops::Range<usize>),
    );
}
impl SlimScroll for ScrollArea {
    fn slim(self, ui: &mut Ui, content: impl FnOnce(&mut Ui)) {
        let normal = scroll_style(ui);
        self.show(ui, |ui| {
            ui.set_style(normal.clone());
            content(ui)
        });
        ui.set_style(normal);
    }
    fn slim_rows(
        self,
        ui: &mut Ui,
        height: f32,
        count: usize,
        content: impl FnOnce(&mut Ui, std::ops::Range<usize>),
    ) {
        let normal = scroll_style(ui);
        self.show_rows(ui, height, count, |ui, rows| {
            ui.set_style(normal.clone());
            content(ui, rows)
        });
        ui.set_style(normal);
    }
}

pub fn segments(ui: &mut Ui, width: f32, labels: &[(&str, &str)], active: usize) -> usize {
    segmented(ui, width, labels, active, false)
}
pub fn toggle_buttons(ui: &mut Ui, width: f32, labels: &[(&str, &str)], active: usize) -> usize {
    segmented(ui, width, labels, active, true)
}
fn segmented(
    ui: &mut Ui,
    width: f32,
    labels: &[(&str, &str)],
    active: usize,
    yellow: bool,
) -> usize {
    let mut chosen = active;
    let (r, group) = ui.allocate_exact_size(vec2(width, 34.), Sense::hover());
    let dark = ui.visuals().dark_mode;
    let p = ui.painter_at(r);
    p.rect_filled(
        r,
        9.,
        if dark {
            Color32::from_black_alpha(64)
        } else {
            Color32::from_black_alpha(13)
        },
    );
    let inner = r.shrink(3.);
    let w = inner.width() / labels.len() as f32;
    for (i, &(icon, text)) in labels.iter().enumerate() {
        let cell = Rect::from_min_size(inner.min + vec2(w * i as f32, 0.), vec2(w, inner.height()));
        let res = ui.interact(cell, group.id.with(i), Sense::click());
        res.widget_info(|| {
            WidgetInfo::selected(
                WidgetType::SelectableLabel,
                ui.is_enabled(),
                i == active,
                text,
            )
        });
        if res.clicked() {
            chosen = i;
        }
        let selected = i == active;
        let fg = if selected {
            if yellow {
                crate::ui::INK
            } else if dark {
                Y
            } else {
                crate::ui::INK
            }
        } else if res.hovered() {
            ui.visuals().text_color()
        } else {
            ui.visuals().widgets.inactive.fg_stroke.color
        };
        if selected || res.hovered() || res.has_focus() {
            let fill = if selected && yellow {
                Y
            } else {
                match (selected, dark) {
                    (true, true) => Color32::from_rgb(55, 56, 61),
                    (true, false) => Y,
                    (false, true) => Color32::from_white_alpha(14),
                    _ => Color32::from_black_alpha(8),
                }
            };
            if selected {
                p.add(
                    Shadow {
                        offset: [0, 1],
                        blur: 4,
                        spread: 0,
                        color: Color32::from_black_alpha(if dark { 68 } else { 28 }),
                    }
                    .as_shape(cell, 7),
                );
            }
            p.rect_filled(cell, 7., fill);
            if res.has_focus() && !res.hovered() {
                p.rect_stroke(
                    cell,
                    7.,
                    Stroke::new(1_f32, crate::ui::accent(ui)),
                    StrokeKind::Inside,
                );
            }
        }
        let compact = !icon.is_empty() && (w < 70. || (labels.len() == 5 && w < 88.));
        let font = FontId::proportional(13.5);
        let label = p.layout_no_wrap(text.into(), font, fg);
        let icon_width = if icon.is_empty() { 0. } else { 23. };
        let x = cell.center().x - (label.size().x + icon_width) * 0.5;
        if !icon.is_empty() {
            p.text(
                if compact {
                    cell.center()
                } else {
                    pos2(x + 8., cell.center().y)
                },
                Align2::CENTER_CENTER,
                icon,
                FontId::proportional(17.),
                fg,
            );
        }
        if !compact {
            p.galley(
                pos2(x + icon_width, cell.center().y - label.size().y * 0.5),
                label,
                fg,
            );
        }
        let res = res.on_hover_cursor(CursorIcon::PointingHand);
        if compact {
            res.on_hover_text(text);
        }
    }
    chosen
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn segmented_controls_keep_independent_click_targets() {
        let ctx = Context::default();
        let mut values = [0, 0];
        let mut rects = [Rect::NOTHING; 2];
        let mut draw = |events: Vec<Event>| {
            let _ = ctx.run(
                RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(800., 600.))),
                    events,
                    ..Default::default()
                },
                |ctx| {
                    CentralPanel::default().show(ctx, |ui| {
                        for i in 0..2 {
                            rects[i] = Rect::from_min_size(ui.cursor().min, vec2(240., 34.));
                            values[i] =
                                segments(ui, 240., &[("", "First"), ("", "Second")], values[i]);
                        }
                    });
                },
            );
            (values, rects)
        };
        let (_, r) = draw(vec![]);
        for group in [1, 0] {
            let pos = r[group].center() + vec2(60., 0.);
            draw(vec![
                Event::PointerMoved(pos),
                Event::PointerButton {
                    pos,
                    button: PointerButton::Primary,
                    pressed: true,
                    modifiers: Modifiers::NONE,
                },
            ]);
            let (v, _) = draw(vec![Event::PointerButton {
                pos,
                button: PointerButton::Primary,
                pressed: false,
                modifiers: Modifiers::NONE,
            }]);
            assert_eq!(v, if group == 1 { [0, 1] } else { [1, 1] });
        }
    }

    #[test]
    fn slim_scrolling_restores_the_content_and_parent_style() {
        let ctx = Context::default();
        crate::ui::theme(&ctx, false);
        let _ = ctx.run(RawInput::default(), |ctx| {
            CentralPanel::default().show(ctx, |ui| {
                let fg = ui.visuals().widgets.inactive.fg_stroke.color;
                let spacing = ui.spacing().scroll.floating_width;
                ScrollArea::vertical()
                    .max_height(100.)
                    .slim_rows(ui, 24., 10000, |ui, rows| {
                        assert_eq!(ui.visuals().widgets.inactive.fg_stroke.color, fg);
                        assert!(rows.len() < 12, "only visible rows should be drawn");
                        for i in rows {
                            ui.label(format!("Photo {i}"));
                        }
                    });
                assert_eq!(ui.visuals().widgets.inactive.fg_stroke.color, fg);
                assert_eq!(ui.spacing().scroll.floating_width, spacing);
            });
        });
    }
}
