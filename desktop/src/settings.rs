//! Grouped settings: labels describe intent on the left, values and actions
//! share a consistent right-hand edge. Only semantic sections get a surface.
use super::*;
use crate::{
    surface,
    ui::{choice, primary},
};
use egui::*;
use egui_phosphor::regular as ic;

pub fn page_header(ui: &mut Ui, page: usize) {
    let (title, detail) = match page {
        0 => ("工作区", "让外观与浏览方式适合你的工作习惯。"),
        1 => ("存储与导出", "集中管理原片下载、成片位置与输出格式。"),
        2 => ("相机连接", "管理后台保活与断线恢复，不打断拍摄和传输。"),
        3 => ("AI 服务商", "管理服务连接、API Key 与可用模型。"),
        4 => ("云创与缓存", "先缓存，再连接相机热点，离线也能浏览配方。"),
        _ => ("操作指南", "常用操作与快捷键。"),
    };
    ui.label(RichText::new(title).size(22.).strong());
    ui.weak(detail);
    ui.add_space(4.);
}
pub fn section<R>(ui: &mut Ui, title: &str, detail: &str, content: impl FnOnce(&mut Ui) -> R) -> R {
    ui.label(RichText::new(title).size(15.).strong());
    if !detail.is_empty() {
        ui.weak(detail);
    }
    Frame::new()
        .fill(if ui.visuals().dark_mode {
            Color32::from_rgb(38, 39, 43)
        } else {
            Color32::from_gray(246)
        })
        .corner_radius(10)
        .inner_margin(14)
        .show(ui, |ui| {
            ui.set_min_width(ui.available_width());
            content(ui)
        })
        .inner
}
pub fn row<R>(
    ui: &mut Ui,
    title: &str,
    detail: &str,
    width: f32,
    control: impl FnOnce(&mut Ui) -> R,
) -> R {
    let width = width.min(ui.available_width() * 0.57);
    ui.horizontal_top(|ui| {
        let left = (ui.available_width() - width - ui.spacing().item_spacing.x).max(60.);
        ui.allocate_ui_with_layout(vec2(left, 28.), Layout::top_down(Align::Min), |ui| {
            ui.set_min_width(left);
            ui.spacing_mut().item_spacing.y = 4.;
            ui.label(title);
            if !detail.is_empty() {
                ui.add(Label::new(RichText::new(detail).weak().size(12.)).wrap());
            }
        });
        ui.allocate_ui_with_layout(
            vec2(width, 32.),
            Layout::right_to_left(Align::Center),
            |ui| {
                ui.set_min_width(width);
                control(ui)
            },
        )
        .inner
    })
    .inner
}
pub fn switch(ui: &mut Ui, value: &mut bool) -> Response {
    let (r, mut response) = ui.allocate_exact_size(vec2(40., 28.), Sense::click());
    if response.clicked() {
        *value = !*value;
        response.mark_changed();
    }
    response.widget_info(|| {
        WidgetInfo::selected(WidgetType::Checkbox, ui.is_enabled(), *value, "开关")
    });
    let t = ui.ctx().animate_bool(response.id, *value);
    let track = Rect::from_center_size(r.center(), vec2(38., 21.));
    let fill = if *value {
        crate::ui::Y
    } else {
        Color32::from_gray(if ui.visuals().dark_mode { 78 } else { 168 })
    };
    ui.painter().rect_filled(track, 11., fill);
    ui.painter().circle_filled(
        track.left_center() + vec2(10.5 + 17. * t, 0.),
        7.5,
        if *value {
            crate::ui::INK
        } else {
            Color32::WHITE
        },
    );
    if response.has_focus() {
        ui.painter().rect_stroke(
            r.expand(2.),
            9.,
            Stroke::new(1_f32, crate::ui::accent(ui)),
            StrokeKind::Inside,
        );
    }
    response.on_hover_cursor(CursorIcon::PointingHand)
}
impl Studio {
    pub(super) fn options(&mut self, ui: &mut Ui) {
        match self.settings_page {
            0 => {
                section(ui, "外观与浏览", "", |ui| {
                    row(
                        ui,
                        "界面主题",
                        "保留尼康黄作为操作强调色",
                        200.,
                        |ui| {
                            let old = self.prefs.light;
                            self.prefs.light = surface::segments(
                                ui,
                                176.,
                                &[(ic::MOON, "深色"), (ic::SUN, "浅色")],
                                usize::from(self.prefs.light),
                            ) == 1;
                            if old != self.prefs.light {
                                crate::ui::theme(ui.ctx(), self.prefs.light);
                            }
                        },
                    );
                    row(ui, "默认视图", "", 186., |ui| {
                        choice(
                            ui,
                            &mut self.prefs.view,
                            &["网格", "列表", "单图"],
                            "default-view",
                        )
                    });
                    row(ui, "文件排序", "", 186., |ui| {
                        choice(
                            ui,
                            &mut self.prefs.sort,
                            &["最新在前", "最早在前", "名称 A–Z", "名称 Z–A"],
                            "default-sort",
                        )
                    });
                    row(ui, "缩略图大小", "仅影响相册网格", 230., |ui| {
                        ui.add(Slider::new(&mut self.prefs.grid_size, 135..=335).suffix(" px"));
                    });
                });
                ui.add_space(6.);
                section(
                    ui,
                    "侧栏",
                    "按 Tab 可同时隐藏或恢复两栏。",
                    |ui| {
                        row(ui, "相机与相册", "左侧导航", 44., |ui| {
                            switch(ui, &mut self.left)
                        });
                        row(ui, "照片属性与工具", "右侧检查器", 44., |ui| {
                            switch(ui, &mut self.right)
                        });
                    },
                );
            }
            1 => {
                section(
                    ui,
                    "文件位置",
                    "下载与成片使用同一个目标目录，不会改写原片。",
                    |ui| {
                        row(ui, "下载与成片目录", "", 210., |ui| {
                            if ui.button("更改目录").clicked()
                                && let Some(path) = rfd::FileDialog::new().pick_folder()
                            {
                                self.prefs.output = path;
                            }
                            if ui
                                .add(Button::new(RichText::new(ic::FOLDER_OPEN).size(18.)))
                                .on_hover_text("在资源管理器中打开")
                                .clicked()
                            {
                                let _ = fs::create_dir_all(&self.prefs.output);
                                let _ = std::process::Command::new("explorer.exe")
                                    .arg(&self.prefs.output)
                                    .spawn();
                            }
                        });
                        ui.add(
                            Label::new(
                                RichText::new(self.prefs.output.display().to_string()).weak(),
                            )
                            .wrap(),
                        );
                    },
                );
                ui.add_space(6.);
                section(ui, "下载与输出", "", |ui| {
                    row(
                        ui,
                        "同时下载同名 JPG",
                        "下载 RAW 时，查找同卡同文件夹的 JPG",
                        44.,
                        |ui| switch(ui, &mut self.prefs.pair),
                    );
                    row(
                        ui,
                        "成片格式",
                        "JPEG 使用 95% 品质；PNG / TIFF 为 16 位",
                        190.,
                        |ui| {
                            choice(
                                ui,
                                &mut self.prefs.format,
                                &["JPEG 95%", "PNG 16 位", "TIFF 16 位"],
                                "output-format",
                            )
                        },
                    );
                });
                ui.weak("导出文件使用 _NikonLink 后缀，重名时自动编号。原片保留不变。");
            }
            2 => {
                let before = (
                    self.prefs.effective_heartbeat(),
                    self.prefs.retry,
                    self.prefs.rejoin,
                );
                section(
                    ui,
                    "保持连接",
                    "取景、拍摄等待与传输时暂停额外心跳。",
                    |ui| {
                        row(
                            ui,
                            "保持连接活跃",
                            "定期读取存储卡列表，减少空闲断线",
                            44.,
                            |ui| switch(ui, &mut self.prefs.keep_alive),
                        );
                        ui.add_enabled_ui(self.prefs.keep_alive, |ui| {
                            row(
                                ui,
                                "心跳间隔",
                                "默认 15 秒；关闭保活后记住所选间隔",
                                260.,
                                |ui| {
                                    ComboBox::from_id_salt("heartbeat-interval")
                                        .selected_text(format!("{} 秒", self.prefs.heartbeat))
                                        .width(112.)
                                        .show_ui(ui, |ui| {
                                            for n in Prefs::INTERVALS {
                                                ui.selectable_value(
                                                    &mut self.prefs.heartbeat,
                                                    n,
                                                    format!("{n} 秒"),
                                                );
                                            }
                                        });
                                },
                            );
                        });
                    },
                );
                ui.add_space(6.);
                section(
                    ui,
                    "断线恢复",
                    "恢复连接不会重复执行快门、删除或下载命令。",
                    |ui| {
                        row(
                            ui,
                            "意外断开后自动重连",
                            "等待从 1 秒逐步延长到 30 秒，最多尝试 30 次",
                            44.,
                            |ui| switch(ui, &mut self.prefs.retry),
                        );
                        ui.add_enabled_ui(self.prefs.retry, |ui| {
                            row(
                                ui,
                                "重新加入原相机热点",
                                "仅在无线网卡未连接时尝试，不切换其他 Wi-Fi",
                                44.,
                                |ui| switch(ui, &mut self.prefs.rejoin),
                            );
                        });
                        if self.prefs.rejoin {
                            ui.small(
                                "使用 Windows 保存的 NIKON_ 热点配置，开启后请重新连接一次相机。",
                            );
                        }
                    },
                );
                if before
                    != (
                        self.prefs.effective_heartbeat(),
                        self.prefs.retry,
                        self.prefs.rejoin,
                    )
                {
                    if !self.prefs.keep_alive {
                        self.last_beat = None;
                    }
                    if let Some(link) = &self.link {
                        link.policy.update(&self.prefs);
                    }
                    self.save_prefs();
                }
                ui.add_space(6.);
                section(ui, "当前连接", "", |ui| {
                    row(ui, "相机状态", &self.route_label, 190., |ui| {
                        ui.label(if self.model.is_empty() {
                            "未连接"
                        } else {
                            &self.model
                        });
                    });
                    if self.prefs.rejoin
                        && self.prefs.ap
                        && !self.can_rejoin
                        && !self.model.is_empty()
                    {
                        ui.weak("未取得可重连的热点配置，请使用系统 Wi-Fi 手动连接。");
                    }
                    if let Some(error) = &self.connection_error {
                        ui.add(Label::new(error).wrap());
                    }
                });
            }
            3 => self.ai_settings(ui),
            4 => {
                section(
                    ui,
                    "云创配方",
                    "建议在连接相机热点之前完成缓存。",
                    |ui| {
                        row(
                            ui,
                            "本地缓存",
                            "已缓存的配方可离线使用",
                            180.,
                            |ui| {
                                ui.label(format!(
                                    "{} / {}",
                                    self.recipes.iter().filter(|r| !r.params.is_empty()).count(),
                                    self.recipes.len()
                                ));
                            },
                        );
                        row(ui, "收藏", "", 180., |ui| {
                            ui.label(format!("{} 项", self.prefs.favorites.len()));
                        });
                        row(
                            ui,
                            "更新目录与配方",
                            "会使用当前网络连接",
                            210.,
                            |ui| {
                                if self.cloud_busy {
                                    ui.spinner();
                                } else if ui.button("刷新并补齐缓存").clicked() {
                                    self.refresh_cloud();
                                }
                            },
                        );
                    },
                );
                ui.add_space(6.);
                section(
                    ui,
                    "本地数据",
                    "工作区偏好、云创缓存与当前账户加密保存的 AI 配置。",
                    |ui| {
                        row(ui, "应用数据目录", "", 170., |ui| {
                            if ui.button("打开目录").clicked() {
                                let _ = fs::create_dir_all(home());
                                let _ = std::process::Command::new("explorer.exe")
                                    .arg(home())
                                    .spawn();
                            }
                        });
                        ui.add(
                            Label::new(RichText::new(home().display().to_string()).weak()).wrap(),
                        );
                    },
                );
            }
            _ => {
                section(ui, "浏览与窗口", "", |ui| {
                    for (key, action) in [
                        ("Ctrl + O", "添加本地照片"),
                        ("Ctrl + A", "选择当前筛选下的照片"),
                        ("Ctrl / Shift + 单击", "多选 / 连选"),
                        ("左右方向键", "切换图片"),
                        ("Tab", "显示或隐藏双侧栏"),
                        ("Ctrl + ,", "打开设置"),
                    ] {
                        row(ui, action, "", 210., |ui| {
                            ui.weak(key);
                        });
                    }
                });
                ui.add_space(6.);
                section(ui, "照片与修图", "", |ui| {
                    for (key, action) in [
                        ("滚轮 / 拖动", "缩放 / 平移"),
                        ("1:1", "按屏幕物理像素检查原图"),
                        ("双击照片", "恢复适应窗口"),
                        ("Ctrl + Z / Y", "撤销 / 重做"),
                    ] {
                        row(ui, action, "", 210., |ui| {
                            ui.weak(key);
                        });
                    }
                });
                ui.weak("相机存储卡只显示机身预览；下载并打开本地原片后，才可查看完整像素。");
            }
        }
    }
    pub(super) fn ai_settings_footer(&mut self, ui: &mut Ui) {
        ui.horizontal(|ui| {
            ui.weak("API Key 在本机加密保存");
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if primary(ui, "保存到本机", false).clicked() {
                    self.ai_notice = match self.cfg.save() {
                        Ok(()) => "AI 配置已加密保存".into(),
                        Err(e) => format!("配置未保存：{e}"),
                    };
                    self.status = self.ai_notice.clone();
                }
            });
        });
        if !self.ai_notice.is_empty() {
            ui.add(Label::new(RichText::new(&self.ai_notice).weak()).truncate())
                .on_hover_text(&self.ai_notice);
        } else {
            ui.small("修改服务商、密钥与模型绑定后，请保存。生成可能产生费用。");
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn settings_values_align_right_without_expanding_row_height() {
        let ctx = Context::default();
        crate::ui::style(&ctx, false);
        for width in [480., 748.] {
            for _ in 0..2 {
                let _ = ctx.run(RawInput {
                    screen_rect: Some(Rect::from_min_size(Pos2::ZERO, vec2(width, 640.))),
                    ..Default::default()
                }, |ctx| {
                    CentralPanel::default().show(ctx, |ui| {
                        ui.spacing_mut().item_spacing = vec2(12., 12.);
                        let edge = ui.max_rect().right();
                        let start = ui.cursor().top();
                        let a = row(ui, "Connection mode", "A longer description that wraps within its label column, not under its control.", 200., |ui| ui.button("Choose").rect);
                        let b = row(ui, "Keep connection active", "", 44., |ui| switch(ui, &mut true).rect);
                        assert!((a.right() - b.right()).abs() < 1.);
                        assert!((b.right() - edge).abs() < 1.);
                        assert!(ui.cursor().top() - start < 180.);
                        assert!(a.bottom() < b.top());
                    });
                });
            }
        }
    }
}
