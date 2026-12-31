use crate::{Msg, photo::Params};
use anyhow::{Context, Result, bail, ensure};
use base64::{Engine, engine::general_purpose::STANDARD as B64};
use reqwest::blocking::{
    Client, RequestBuilder,
    multipart::{Form, Part},
};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::{fs, io::Read, path::PathBuf, sync::mpsc::Sender, time::Duration};
fn uid() -> String {
    uuid::Uuid::new_v4().to_string()
}
#[derive(Default, Serialize, Deserialize, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Config {
    pub format: String,
    pub version: u32,
    pub providers: Vec<Provider>,
    #[serde(default)]
    pub selected_provider: String,
    #[serde(default)]
    pub selected_key: String,
    #[serde(default)]
    pub selected_model: String,
}
#[derive(Default, Serialize, Deserialize, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Provider {
    pub id: String,
    pub name: String,
    pub base_url: String,
    pub auth_mode: String,
    pub list_protocol: String,
    pub image_protocol: String,
    pub model_list_path: String,
    pub text_to_image_path: String,
    pub image_to_image_path: String,
    pub chat_path: String,
    pub extra_headers: Vec<Header>,
    pub keys: Vec<Key>,
    pub models: Vec<Model>,
    #[serde(default)]
    pub last_sync_at: u64,
}
#[derive(Default, Serialize, Deserialize, Clone, PartialEq)]
pub struct Header {
    pub name: String,
    pub value: String,
}
#[derive(Default, Serialize, Deserialize, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Key {
    pub id: String,
    pub label: String,
    pub secret: String,
    #[serde(default)]
    pub last_error: Option<String>,
    #[serde(default)]
    pub last_sync_at: u64,
    #[serde(default)]
    pub last_used_at: u64,
    #[serde(default)]
    pub model_count: usize,
    #[serde(skip)]
    pub draft: String,
}
#[derive(Default, Serialize, Deserialize, Clone, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Model {
    pub id: String,
    pub name: String,
    pub key_ids: Vec<String>,
    #[serde(default)]
    pub manual_key_ids: Vec<String>,
}
pub const TEMPLATES: [(&str, &str, &str); 7] = [
    ("OpenAI", "https://api.openai.com/v1", "openai_images"),
    ("OpenRouter", "https://openrouter.ai/api/v1", "openai_chat"),
    ("硅基流动", "https://api.siliconflow.cn/v1", "openai_images"),
    (
        "Google Gemini",
        "https://generativelanguage.googleapis.com/v1beta",
        "gemini_native",
    ),
    ("中转站 · Chat 生图", "", "openai_chat"),
    ("Stability AI", "https://api.stability.ai", "stability"),
    ("自定义服务商", "", "auto"),
];
impl Config {
    pub fn empty() -> Self {
        Self {
            format: "nikonlink.ai".into(),
            version: 1,
            ..Default::default()
        }
    }
    pub fn parse(bytes: &[u8]) -> Result<Self> {
        let c: Self = serde_json::from_slice(bytes.strip_prefix(&[239, 187, 191]).unwrap_or(bytes))
            .context("无法解析 AI 配置")?;
        ensure!(
            c.format == "nikonlink.ai" && c.version == 1,
            "不支持的配置版本"
        );
        let mut ids = std::collections::HashSet::new();
        for p in &c.providers {
            ensure!(
                !p.id.trim().is_empty() && ids.insert(&p.id) && !p.name.trim().is_empty(),
                "服务商标识或名称无效"
            );
            ensure!(
                matches!(p.list_protocol.as_str(), "openai" | "gemini")
                    && matches!(
                        p.auth_mode.as_str(),
                        "bearer" | "none" | "query_key" | "x_api_key" | "x_google_api_key"
                    )
                    && matches!(
                        p.image_protocol.as_str(),
                        "auto" | "openai_images" | "openai_chat" | "gemini_native" | "stability"
                    ),
                "不支持的服务商协议"
            );
            let mut models = std::collections::HashSet::new();
            let mut keys = std::collections::HashSet::new();
            for k in &p.keys {
                ensure!(
                    !k.id.trim().is_empty() && keys.insert(&k.id),
                    "密钥标识重复"
                );
            }
            for m in &p.models {
                ensure!(
                    !m.id.trim().is_empty()
                        && m.id.trim() == m.id
                        && models.insert(&m.id)
                        && m.key_ids.iter().all(|k| keys.contains(k))
                        && m.manual_key_ids.iter().all(|k| m.key_ids.contains(k)),
                    "模型绑定无效"
                );
            }
        }
        Ok(c)
    }
    pub fn load() -> Result<Self> {
        let path = crate::home().join("providers.dat");
        if !path.exists() {
            return Ok(Self::empty());
        }
        Self::parse(&protect(fs::read(path)?, false)?)
    }
    pub fn save(&self) -> Result<()> {
        let bytes = serde_json::to_vec(self)?;
        Self::parse(&bytes)?;
        crate::persist("providers.dat", &protect(bytes, true)?)
    }
    pub fn choices(&self) -> Vec<(String, String, String, String)> {
        let mut v = vec![];
        for p in &self.providers {
            for m in &p.models {
                if m.key_ids.is_empty() {
                    continue;
                }
                v.push((
                    p.id.clone(),
                    m.id.clone(),
                    String::new(),
                    format!("{} / {}", p.name, m.name),
                ));
                for k in &p.keys {
                    if m.key_ids.contains(&k.id) {
                        v.push((
                            p.id.clone(),
                            m.id.clone(),
                            k.id.clone(),
                            format!("{} / {} · {}", p.name, m.name, k.label),
                        ));
                    }
                }
            }
        }
        v
    }
    pub fn generate(
        &self,
        prompt: &str,
        source: Option<Vec<u8>>,
        ratio: &str,
        res: &str,
    ) -> Result<(image::DynamicImage, String)> {
        let p = self
            .providers
            .iter()
            .find(|p| p.id == self.selected_provider)
            .context("请选择服务商")?;
        let m = p
            .models
            .iter()
            .find(|m| m.id == self.selected_model)
            .context("请选择模型")?;
        let mut keys: Vec<_> = p
            .keys
            .iter()
            .filter(|k| {
                m.key_ids.contains(&k.id)
                    && (self.selected_key.is_empty() || self.selected_key == k.id)
            })
            .collect();
        keys.sort_by_key(|k| k.last_used_at);
        let client = client(180)?;
        let mut error = anyhow::anyhow!("没有绑定密钥");
        for k in keys {
            let protocols = match p.image_protocol.as_str() {
                "auto" if p.list_protocol == "gemini" => {
                    vec!["gemini_native", "openai_images", "openai_chat"]
                }
                "auto" => vec!["openai_images", "openai_chat"],
                s => vec![s],
            };
            for protocol in protocols {
                let r = p
                    .generate_request(
                        &client,
                        k,
                        &m.id,
                        protocol,
                        prompt,
                        source.as_deref(),
                        ratio,
                        res,
                    )?
                    .send()
                    .map_err(|e| e.without_url())?;
                let status = r.status().as_u16();
                if r.status().is_success() {
                    let json: Value = serde_json::from_slice(&body(r)?)?;
                    let value = picture(&json).context("服务商没有返回图片，请检查模型能力")?;
                    let bytes = if value.starts_with("https://") {
                        body(client.get(value).send().map_err(|e| e.without_url())?)?
                    } else {
                        B64.decode(value.split_once("base64,").map_or(value, |(_, b)| b))?
                    };
                    return Ok((image::load_from_memory(&bytes)?, k.id.clone()));
                }
                error = anyhow::anyhow!("{} / {} · HTTP {status}", p.name, k.label);
                if matches!(status, 401 | 403 | 429) {
                    break;
                }
                if !matches!(status, 400 | 404 | 405 | 422 | 501) {
                    return Err(error);
                }
            }
        }
        Err(error)
    }
}
// Windows DPAPI binds local credentials to the current account. Only an explicit export is portable.
fn protect(mut bytes: Vec<u8>, encrypt: bool) -> Result<Vec<u8>> {
    use std::ptr::{null, null_mut};
    use windows_sys::Win32::{Foundation::LocalFree, Security::Cryptography::*};
    let input = CRYPT_INTEGER_BLOB {
        cbData: bytes.len().try_into()?,
        pbData: bytes.as_mut_ptr(),
    };
    let mut out = CRYPT_INTEGER_BLOB::default();
    // SAFETY: input lives for both calls; DPAPI allocates the result with LocalAlloc.
    unsafe {
        let ok = if encrypt {
            CryptProtectData(
                &input,
                null(),
                null(),
                null(),
                null(),
                CRYPTPROTECT_UI_FORBIDDEN,
                &mut out,
            )
        } else {
            CryptUnprotectData(
                &input,
                null_mut(),
                null(),
                null(),
                null(),
                CRYPTPROTECT_UI_FORBIDDEN,
                &mut out,
            )
        };
        if ok == 0 {
            return Err(std::io::Error::last_os_error().into());
        }
        let result = std::slice::from_raw_parts(out.pbData, out.cbData as usize).to_vec();
        LocalFree(out.pbData.cast());
        Ok(result)
    }
}
fn body(r: reqwest::blocking::Response) -> Result<Vec<u8>> {
    ensure!(r.status().is_success(), "HTTP {}", r.status());
    let mut data = vec![];
    r.take((64 << 20) + 1).read_to_end(&mut data)?;
    ensure!(data.len() <= 64 << 20, "服务响应过大");
    Ok(data)
}
// Match AiClient.dimensionsForSize, including rounding the short edge.
fn dimensions(ratio: &str, res: &str) -> (u32, u32) {
    let (w, h) = match ratio {
        "3:4" => (3, 4),
        "4:3" => (4, 3),
        "3:2" => (3, 2),
        "2:3" => (2, 3),
        "16:9" => (16, 9),
        "9:16" => (9, 16),
        _ => (1u32, 1u32),
    };
    let major = w.max(h);
    let edge = match res {
        "4K" => 4096,
        "2K" => 2048,
        _ => 1024,
    };
    (
        (edge * w + major / 2) / major,
        (edge * h + major / 2) / major,
    )
}
fn client(seconds: u64) -> Result<Client> {
    Ok(Client::builder()
        .user_agent("Mozilla/5.0 NikonLink")
        .redirect(reqwest::redirect::Policy::none())
        .connect_timeout(Duration::from_secs(12))
        .timeout(Duration::from_secs(seconds))
        .build()?)
}
fn picture(v: &Value) -> Option<&str> {
    match v {
        Value::Array(a) => a.iter().find_map(picture),
        Value::Object(map) => {
            for key in [
                "b64_json",
                "bytesBase64Encoded",
                "base64",
                "url",
                "image_url",
                "data",
            ] {
                if let Some(s) = v[key].as_str()
                    && (s.starts_with("https://") || s.starts_with("data:image/") || s.len() > 100)
                {
                    return Some(s);
                }
            }
            map.values().find_map(picture)
        }
        Value::String(s) => s
            .split_once("](")
            .and_then(|(_, u)| u.split_once(')'))
            .map(|(u, _)| u)
            .filter(|u| u.starts_with("https://") || u.starts_with("data:image/")),
        _ => None,
    }
}
impl Provider {
    pub fn template(n: usize) -> Self {
        let (name, url, protocol) = TEMPLATES[n];
        let mut p = Self {
            id: uid(),
            name: name.into(),
            base_url: url.into(),
            list_protocol: "openai".into(),
            auth_mode: "bearer".into(),
            image_protocol: protocol.into(),
            model_list_path: "/models".into(),
            text_to_image_path: "/images/generations".into(),
            image_to_image_path: "/images/edits".into(),
            chat_path: "/chat/completions".into(),
            ..Default::default()
        };
        if n == 3 {
            p.auth_mode = "x_google_api_key".into();
            p.list_protocol = "gemini".into();
            p.chat_path = "/models/{model}:generateContent".into();
            p.text_to_image_path = p.chat_path.clone();
            p.image_to_image_path = p.chat_path.clone();
        } else if n == 5 {
            p.model_list_path = "/v1/engines/list".into();
            p.text_to_image_path = "/v1/generation/{model}/text-to-image".into();
            p.image_to_image_path = "/v1/generation/{model}/image-to-image".into();
        }
        p.add_key();
        p
    }
    pub fn add_key(&mut self) {
        self.keys.push(Key {
            id: uid(),
            label: format!("Key {}", self.keys.len() + 1),
            ..Default::default()
        })
    }
    pub fn bind(&mut self, key: &str, id: &str, name: &str, manual: bool) {
        if id.trim().is_empty() {
            return;
        }
        let i = self
            .models
            .iter()
            .position(|m| m.id == id)
            .unwrap_or_else(|| {
                self.models.push(Model {
                    id: id.into(),
                    name: name.into(),
                    ..Default::default()
                });
                self.models.len() - 1
            });
        let m = &mut self.models[i];
        if !m.key_ids.iter().any(|k| k == key) {
            m.key_ids.push(key.into())
        }
        if manual && !m.manual_key_ids.iter().any(|k| k == key) {
            m.manual_key_ids.push(key.into())
        }
    }
    pub fn update(&mut self, key: &str, list: Vec<(String, String)>) {
        for m in &mut self.models {
            if !m.manual_key_ids.iter().any(|s| s == key) {
                m.key_ids.retain(|s| s != key)
            }
        }
        for (id, name) in list {
            self.bind(key, &id, &name, false)
        }
        self.models.retain(|m| !m.key_ids.is_empty());
        if let Some(k) = self.keys.iter_mut().find(|k| k.id == key) {
            k.model_count = self
                .models
                .iter()
                .filter(|m| m.key_ids.contains(&k.id))
                .count();
            k.last_sync_at = crate::now();
            self.last_sync_at = k.last_sync_at;
            k.last_error = None;
        }
    }
    fn request(&self, c: &Client, k: &Key, path: &str, post: bool) -> Result<RequestBuilder> {
        let url = reqwest::Url::parse(&format!(
            "{}/{}",
            self.base_url.trim().trim_end_matches('/'),
            path.trim_start_matches('/')
        ))?;
        ensure!(
            url.scheme() == "https"
                || matches!(url.host_str(), Some("localhost" | "127.0.0.1" | "[::1]")),
            "服务商需使用 HTTPS 或本机服务"
        );
        let mut b = if post { c.post(url) } else { c.get(url) };
        let token = k.secret.trim();
        ensure!(
            self.auth_mode == "none" || !token.is_empty(),
            "请先填写 API Key"
        );
        b = match self.auth_mode.as_str() {
            "x_api_key" => b.header("x-api-key", token),
            "x_google_api_key" => b.header("x-goog-api-key", token),
            "query_key" => b.query(&[("key", token)]),
            "none" => b,
            "bearer" => b.bearer_auth(token),
            _ => bail!("未知鉴权方式"),
        };
        for h in &self.extra_headers {
            if !h.name.trim().is_empty() {
                b = b.header(h.name.trim(), &h.value)
            }
        }
        Ok(b)
    }
    pub fn sync(&self, k: &Key) -> Result<Vec<(String, String)>> {
        let c = client(30)?;
        let mut token = String::new();
        let mut list = vec![];
        for _ in 0..6 {
            let mut req = self.request(&c, k, &self.model_list_path, false)?;
            if self.list_protocol == "gemini" {
                req = req.query(&[("pageSize", "1000")]);
                if !token.is_empty() {
                    req = req.query(&[("pageToken", &token)])
                }
            }
            let v: Value =
                serde_json::from_slice(&body(req.send().map_err(|e| e.without_url())?)?)?;
            for path in ["", "/models", "/engines", "/data", "/data/models"] {
                if let Some(arr) = v.pointer(path).and_then(Value::as_array) {
                    for o in arr {
                        if let Some(id) =
                            ["id", "model", "name"].iter().find_map(|&k| o[k].as_str())
                        {
                            let id = id.trim_start_matches("models/");
                            list.push((
                                id.into(),
                                o["displayName"]
                                    .as_str()
                                    .or(o["display_name"].as_str())
                                    .unwrap_or(id)
                                    .into(),
                            ));
                        }
                    }
                }
            }
            token = v["nextPageToken"].as_str().unwrap_or_default().into();
            if token.is_empty() {
                break;
            }
        }
        ensure!(!list.is_empty(), "模型列表为空，保留现有绑定");
        Ok(list)
    }
    #[allow(clippy::too_many_arguments)]
    fn generate_request(
        &self,
        c: &Client,
        k: &Key,
        id: &str,
        protocol: &str,
        prompt: &str,
        src: Option<&[u8]>,
        ratio: &str,
        res: &str,
    ) -> Result<RequestBuilder> {
        let path = if src.is_some() {
            &self.image_to_image_path
        } else {
            &self.text_to_image_path
        };
        let path = if self.image_protocol == "auto"
            && protocol == "gemini_native"
            && path.starts_with("/images/")
        {
            "/models/{model}:generateContent"
        } else {
            path
        };
        let req = |s: &str| self.request(c, k, &s.replace("{model}", id), true);
        let file = |bytes: &[u8]| {
            Part::bytes(bytes.to_vec())
                .file_name("reference.jpg")
                .mime_str("image/jpeg")
        };
        let (width, height) = dimensions(ratio, res);
        let size = format!("{width}x{height}");
        Ok(match protocol {
            "openai_chat" => {
                let mut parts = vec![json!({"type":"text","text":prompt})];
                if let Some(b) = src {
                    parts.push(json!({"type":"image_url","image_url":{"url":format!("data:image/jpeg;base64,{}",B64.encode(b))}}))
                }
                req(&self.chat_path)?.json(&json!({"model":id,"messages":[{"role":"user","content":parts}],"modalities":["image","text"],"image_config":{"aspect_ratio":ratio,"image_size":res},"stream":false}))
            }
            "gemini_native" if id.starts_with("imagen") => {
                ensure!(src.is_none(), "Imagen 当前仅支持文生图");
                req("/models/{model}:predict")?.json(&json!({"instances":[{"prompt":prompt}],"parameters":{"sampleCount":1,"aspectRatio":ratio}}))
            }
            "gemini_native" => {
                let mut parts = vec![json!({"text":prompt})];
                if let Some(b) = src {
                    parts.push(json!({"inlineData":{"mimeType":"image/jpeg","data":B64.encode(b)}}))
                }
                req(path)?.json(&json!({"contents":[{"parts":parts}],"generationConfig":{"responseModalities":["TEXT","IMAGE"],"imageConfig":{"aspectRatio":ratio,"imageSize":res}}}))
            }
            "stability" => {
                if let Some(b) = src {
                    req(path)?.multipart(
                        Form::new()
                            .text("text_prompts[0][text]", prompt.to_string())
                            .text("image_strength", "0.55")
                            .part("init_image", file(b)?),
                    )
                } else {
                    req(path)?.json(&json!({"text_prompts":[{"text":prompt}],"samples":1}))
                }
            }
            "openai_images" => {
                if let Some(b) = src {
                    req(path)?.multipart(
                        Form::new()
                            .text("model", id.to_owned())
                            .text("prompt", prompt.to_owned())
                            .text("size", size)
                            .part("image", file(b)?),
                    )
                } else {
                    req(path)?.json(&json!({"model":id,"prompt":prompt,"size":size,"n":1}))
                }
            }
            _ => bail!("未识别的生图协议"),
        })
    }
}
#[derive(Default, Clone, Serialize, Deserialize)]
pub struct Recipe {
    pub id: String,
    pub name: String,
    pub date: String,
    pub params: Params,
}
pub fn catalog() -> Vec<Recipe> {
    fs::read(crate::home().join("cloud.json"))
        .ok()
        .and_then(|b| serde_json::from_slice(&b).ok())
        .unwrap_or_default()
}
fn recipe_params(c: &Client, id: &str) -> Result<Params> {
    let url = format!(
        "https://api.user.ir.imagingcloud.nikon.com.cn/publicrecipe/0000000000000001/{id}?sortType=0&isPagenation=false"
    );
    let r = c
        .get(url)
        .header("Origin", "https://imagingcloud.nikon.com.cn")
        .send()?;
    let value: Value = serde_json::from_slice(&body(r)?)?;
    Ok(value["pictureControl"]
        .as_object()
        .context("缺少配方参数")?
        .iter()
        .map(|(k, v)| {
            (
                k.clone(),
                v.as_str()
                    .map(str::to_owned)
                    .unwrap_or_else(|| v.to_string()),
            )
        })
        .collect())
}
pub fn cloud(tx: &Sender<Msg>, old: Vec<Recipe>) -> Result<()> {
    let c = client(25)?;
    let origin = "https://imagingcloud.nikon.com.cn";
    let r = c
        .post("https://api.user.cwp.imagingcloud.nikon.com.cn/bff/recipe/release")
        .header("Origin", origin)
        .json(&json!({
            "ownerUserId":"nikon", "bookId":"01HXDNNTHY1AZ6RVMMXSXY3BTK",
            "sortType":0,"lang_code":"zhCn","country":"CN"
        }))
        .send()?;
    let list: Value = serde_json::from_slice(&body(r)?)?;
    let mut recipes = vec![];
    for item in list["recipe"].as_array().context("云创目录异常")? {
        let Some(id) = item["id"].as_str() else {
            continue;
        };
        let params = old
            .iter()
            .find(|r| r.id == id)
            .map(|r| r.params.clone())
            .unwrap_or_default();
        recipes.push(Recipe {
            id: id.into(),
            name: item["name"].as_str().unwrap_or(id).into(),
            date: item["public_date"]
                .as_str()
                .unwrap_or_default()
                .chars()
                .take(10)
                .collect(),
            params,
        });
    }
    ensure!(!recipes.is_empty(), "云创目录为空，已保留缓存");
    let _ = tx.send(Msg::Catalog(recipes.clone()));
    for batch in (0..recipes.len()).step_by(6) {
        let end = (batch + 6).min(recipes.len());
        if recipes[batch..end].iter().all(|row| !row.params.is_empty()) {
            continue;
        }
        std::thread::scope(|s| {
            for row in &mut recipes[batch..end] {
                if !row.params.is_empty() {
                    continue;
                }
                let c = &c;
                s.spawn(move || {
                    if let Ok(params) = recipe_params(c, &row.id) {
                        row.params = params;
                    }
                });
            }
        });
        crate::persist("cloud.json", &serde_json::to_vec(&recipes)?)?;
        let _ = tx.send(Msg::Catalog(recipes.clone()));
    }
    crate::persist("cloud.json", &serde_json::to_vec(&recipes)?)?;
    Ok(())
}
pub struct Generated {
    pub path: PathBuf,
    pub provider: String,
    pub key: String,
}
pub fn generate(
    cfg: Config,
    prompt: String,
    reference: Option<image::DynamicImage>,
    ratio: String,
    res: String,
    dir: PathBuf,
) -> Result<Generated> {
    let src = reference.as_ref().map(crate::photo::jpeg).transpose()?;
    let (im, key) = cfg.generate(&prompt, src, &ratio, &res)?;
    let path = crate::photo::save(&im, &dir, &format!("AI_{}.png", crate::now()))?;
    Ok(Generated {
        path,
        provider: cfg.selected_provider,
        key,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    const FIXTURE: &[u8] = include_bytes!("../../app/src/test/resources/nikonlink-ai-v1.json");
    #[test]
    fn android_transfer_v1() -> Result<()> {
        let cfg = Config::parse(&[b"\xef\xbb\xbf".as_slice(), FIXTURE].concat())?;
        assert_eq!(cfg.selected_key, "b");
        assert_eq!(cfg.providers[0].models[0].manual_key_ids, ["b"]);
        assert_eq!(
            serde_json::to_value(&cfg)?,
            serde_json::from_slice::<Value>(FIXTURE)?
        );
        for invalid in ["authMode", "listProtocol", "imageProtocol"] {
            let mut v = serde_json::to_value(&cfg)?;
            v["providers"][0][invalid] = json!("unknown");
            assert!(Config::parse(&serde_json::to_vec(&v)?).is_err());
        }
        Ok(())
    }
    #[test]
    fn local_provider_sync_generate_edit_and_rotate() -> Result<()> {
        use std::io::{BufRead, BufReader, Write};
        let server = std::net::TcpListener::bind("127.0.0.1:0")?;
        let mut cfg = Config::parse(FIXTURE)?;
        cfg.providers[0].base_url = format!("http://{}/v1", server.local_addr()?);
        let task = std::thread::spawn(move || -> Result<()> {
            let jpg = B64.encode(crate::photo::jpeg(&image::DynamicImage::new_rgb8(23, 11))?);
            for (path, key) in [
                ("GET /v1/models", "b"),
                ("POST /v1/images/generations", "b"),
                ("POST /v1/images/edits", "a"),
            ] {
                let (mut stream, _) = server.accept()?;
                stream.set_read_timeout(Some(Duration::from_secs(5)))?;
                let mut reader = BufReader::new(&stream);
                let mut lines = Vec::new();
                for line in reader.by_ref().lines() {
                    let line = line?;
                    if line.is_empty() {
                        break;
                    }
                    lines.push(line.to_lowercase());
                }
                assert!(lines[0].starts_with(&path.to_lowercase()));
                assert!(lines.contains(&format!("authorization: bearer fake-{key}")));
                assert!(lines.contains(&"x-studio: example".to_owned()));
                let len = lines
                    .iter()
                    .find_map(|h| h.strip_prefix("content-length: "))
                    .unwrap_or("0")
                    .parse()?;
                let mut payload = vec![0; len];
                reader.read_exact(&mut payload)?;
                if path.ends_with("edits") {
                    assert!(String::from_utf8_lossy(&payload).contains("reference.jpg"));
                }
                if path.ends_with("generations") {
                    assert_eq!(
                        serde_json::from_slice::<Value>(&payload)?["size"],
                        "1024x576"
                    );
                }
                let result = if path.starts_with("GET") {
                    json!({"data":[{"id":"demo-image"}]})
                } else {
                    json!({"data":[{"b64_json":jpg}]})
                }
                .to_string();
                write!(
                    stream,
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    result.len(),
                    result
                )?;
            }
            Ok(())
        });
        let p = &cfg.providers[0];
        assert_eq!(p.sync(&p.keys[1])?[0].0, "demo-image");
        let (im, key) = cfg.generate("test", None, "16:9", "1K")?;
        assert_eq!(im.width(), 23);
        assert_eq!(key, "b");
        cfg.providers[0].keys[1].last_used_at = crate::now();
        cfg.selected_key.clear();
        assert_eq!(
            cfg.generate("edit", Some(crate::photo::jpeg(&im)?), "1:1", "1K")?
                .1,
            "a"
        );
        task.join().unwrap()
    }
    #[test]
    fn roundtrip_and_manual_bindings() -> Result<()> {
        let mut cfg = Config::empty();
        let mut p = Provider::template(3);
        p.add_key();
        let a = p.keys[0].id.clone();
        let b = p.keys[1].id.clone();
        p.bind(&a, "model-1", "Model", true);
        p.bind(&b, "model-1", "Model", false);
        p.update(&a, vec![("model-2".into(), "m2".into())]);
        p.update(&b, vec![]);
        assert_eq!(p.models[0].key_ids, std::slice::from_ref(&a));
        cfg.selected_key = a;
        cfg.selected_provider = p.id.clone();
        cfg.selected_model = "model-1".into();
        cfg.providers.push(p);
        let bytes = serde_json::to_vec(&cfg)?;
        let enc = protect(bytes.clone(), true)?;
        assert_ne!(bytes, enc);
        let parsed = Config::parse(&protect(enc, false)?)?;
        assert!(parsed == cfg);
        cfg.providers[0].keys.clear();
        assert!(Config::parse(&serde_json::to_vec(&cfg)?).is_err());
        Ok(())
    }
    #[test]
    fn image_responses() {
        assert_eq!(
            picture(
                &json!({"choices":[{"message":{"images":[{"image_url":{"url":"https://example.org/img"}}]}}]})
            ),
            Some("https://example.org/img")
        );
        assert!(picture(&json!({"candidates":[{"content":{"parts":[{"inlineData":{"data":"a".repeat(600)}}]}}]})).is_some());
    }
    #[test]
    #[ignore = "Fetches the public Nikon catalogue and caches recipe parameters"]
    fn live_catalog() -> Result<()> {
        let (tx, _rx) = std::sync::mpsc::channel();
        cloud(&tx, catalog())?;
        let data = catalog();
        println!(
            "cached {}/{}",
            data.iter().filter(|r| !r.params.is_empty()).count(),
            data.len()
        );
        assert!(data.iter().any(|r| r.params.contains_key("saturation")));
        Ok(())
    }
}
