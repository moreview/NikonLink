//! Nikon PTP/IP: one serialized command stream and an independent event socket.
use crate::{Item, Msg, route::Route};
use anyhow::{Context, Result, bail, ensure};
use std::{
    fs::{self, OpenOptions},
    io::{Read, Write},
    net::{Shutdown, SocketAddr, TcpStream},
    path::{Path, PathBuf},
    sync::{
        Arc,
        atomic::{AtomicBool, AtomicU32, Ordering},
        mpsc::{self, Receiver, Sender},
    },
    thread,
    time::{Duration, Instant},
};
const MAX: usize = 32 << 20;
fn send(s: &mut TcpStream, t: u32, b: &[u8]) -> Result<()> {
    s.write_all(
        &[
            &((b.len() + 8) as u32).to_le_bytes()[..],
            &t.to_le_bytes(),
            b,
        ]
        .concat(),
    )?;
    Ok(())
}
fn take<'a>(d: &mut &'a [u8], n: usize) -> Result<&'a [u8]> {
    let (x, r) = d.split_at_checked(n).context("PTP 数据截断")?;
    *d = r;
    Ok(x)
}
fn u16le(d: &mut &[u8]) -> Result<u16> {
    Ok(u16::from_le_bytes(take(d, 2)?.try_into()?))
}
fn u32le(d: &mut &[u8]) -> Result<u32> {
    Ok(u32::from_le_bytes(take(d, 4)?.try_into()?))
}
fn text(d: &mut &[u8]) -> Result<String> {
    let n = take(d, 1)?[0] as usize;
    let v = take(d, n * 2)?
        .as_chunks::<2>()
        .0
        .iter()
        .map(|b| u16::from_le_bytes([b[0], b[1]]))
        .take_while(|x| *x != 0)
        .collect::<Vec<_>>();
    Ok(String::from_utf16_lossy(&v))
}
fn array(mut d: &[u8]) -> Result<Vec<u32>> {
    let n = u32le(&mut d)? as usize;
    ensure!(n <= d.len() / 4, "PTP 数组损坏");
    (0..n).map(|_| u32le(&mut d)).collect()
}
// Same little-endian datasets as PtpDatasets.kt. Leading zeroes are significant.
fn pairing_code(data: &[u8]) -> Option<String> {
    let n = u32::from_le_bytes(data.get(16..20)?.try_into().ok()?) as usize;
    if !(1..=8).contains(&n) {
        return None;
    }
    data.get(20..20 + n)?
        .iter()
        .map(|&d| char::from_digit(d as u32, 10))
        .collect()
}
fn photo_events(mut data: &[u8]) -> Result<Vec<u32>> {
    let n = u16le(&mut data)? as usize;
    ensure!(n <= data.len() / 6, "相机事件不完整");
    let mut handles = Vec::new();
    for _ in 0..n {
        let code = u16le(&mut data)?;
        let handle = u32le(&mut data)?;
        if matches!(code, 0xc101 | 0x4002 | 0x400d)
            && !matches!(handle, 0 | u32::MAX)
            && !handles.contains(&handle)
        {
            handles.push(handle);
        }
    }
    Ok(handles)
}
fn packet(s: &mut TcpStream) -> Result<(u32, Vec<u8>)> {
    let mut header = [0; 8];
    s.read_exact(&mut header)?;
    let mut d = &header[..];
    let n = u32le(&mut d)? as usize;
    ensure!((8..=MAX).contains(&n), "PTP 数据包长度异常");
    let mut b = vec![0; n - 8];
    s.read_exact(&mut b)?;
    Ok((u32le(&mut d)?, b))
}
fn open(route: Route) -> Result<TcpStream> {
    let s = route.open()?;
    s.set_nodelay(true)?;
    s.set_read_timeout(Some(Duration::from_secs(12)))?;
    s.set_write_timeout(Some(Duration::from_secs(5)))?;
    thread::sleep(Duration::from_millis(350));
    Ok(s)
}
#[derive(Clone, Debug)]
pub struct Property {
    pub id: u32,
    pub size: usize,
    pub value: i32,
    pub choices: Vec<i32>,
}
fn prop(mut d: &[u8]) -> Result<Property> {
    let id = u16le(&mut d)? as u32;
    let ty = u16le(&mut d)?;
    let write = take(&mut d, 1)?[0] == 1;
    ensure!((1..=6).contains(&ty));
    let size = 1usize << ((ty - 1) / 2);
    let read = |d: &mut &[u8]| -> Result<i32> {
        let mut b = [0; 4];
        b[..size].copy_from_slice(take(d, size)?);
        let n = i32::from_le_bytes(b);
        let shift = 32 - size * 8;
        Ok(if ty % 2 == 1 {
            (n << shift) >> shift
        } else {
            n
        })
    };
    read(&mut d)?;
    let value = read(&mut d)?;
    let mut choices = vec![];
    if write && !matches!(id, 0x500d | 0x5008 | 0x5001 | 0x500e) {
        match take(&mut d, 1)?[0] {
            2 => {
                for _ in 0..u16le(&mut d)? {
                    choices.push(read(&mut d)?)
                }
            }
            1 => {
                let (min, max, step) = (read(&mut d)?, read(&mut d)?, read(&mut d)?);
                if step > 0 {
                    choices.extend((min..=max).step_by(step as usize).take(2048))
                }
            }
            _ => (),
        }
    }
    Ok(Property {
        id,
        size,
        value,
        choices,
    })
}
#[derive(Default, Debug)]
pub struct BodyInfo {
    pub model: String,
    pub firmware: String,
    pub serial: String,
    pub partial: bool,
}
#[derive(Debug, PartialEq)]
pub struct Capacity {
    pub total: u64,
    pub free: u64,
}
fn storage_capacity(data: &[u8]) -> Option<Capacity> {
    // StorageInfo: three UINT16 fields, then capacity and free bytes (UINT64).
    let total = u64::from_le_bytes(data.get(6..14)?.try_into().ok()?);
    let free = u64::from_le_bytes(data.get(14..22)?.try_into().ok()?);
    (total > 0 && total != u64::MAX && free <= total).then_some(Capacity { total, free })
}
struct Session {
    cmd: TcpStream,
    event: TcpStream,
    added: Receiver<u32>,
    txn: u32,
    live: bool,
    old: bool,
    identity: String,
}
impl Drop for Session {
    fn drop(&mut self) {
        let _ = self.event.shutdown(Shutdown::Both);
        let _ = self.cmd.shutdown(Shutdown::Both);
    }
}
impl Session {
    fn connect(addr: SocketAddr, route: Route) -> Result<Self> {
        let mut cmd = open(route).context("相机命令通道")?;
        let mut hello: Vec<u8> = (0..16).map(|i| i * 17).collect();
        hello.extend(
            "NikonLink (Windows)\0"
                .encode_utf16()
                .flat_map(u16::to_le_bytes),
        );
        hello.extend(0x10000u32.to_le_bytes());
        send(&mut cmd, 1, &hello)?;
        let (ty, b) = packet(&mut cmd).context("相机未响应 PTP/IP 握手，请退出手机端连接后重试")?;
        ensure!(
            ty == 2 && b.len() >= 4,
            "相机拒绝连接，请退出其他客户端并重启相机 Wi-Fi"
        );
        let (notice, added) = mpsc::channel();
        // Like Android, keep the event socket open even if an EXPEED 6 body
        // rejects the event handshake: closing it can end the Wi-Fi session.
        let mut s = open(route).context("相机事件通道")?;
        s.set_read_timeout(Some(Duration::from_secs(8)))?;
        let ready = send(&mut s, 3, &b[..4])
            .and_then(|_| packet(&mut s))
            .is_ok_and(|(t, _)| t == 4);
        s.set_read_timeout(None)?;
        if ready {
            let mut socket = s.try_clone()?;
            thread::spawn(move || {
                while let Ok((t, b)) = packet(&mut socket) {
                    if t == 13 && send(&mut socket, 14, &[]).is_err() {
                        break;
                    }
                    if t == 8
                        && b.len() >= 10
                        && matches!(u16::from_le_bytes([b[0], b[1]]), 0x4002 | 0xc101 | 0x400d)
                    {
                        let h = u32::from_le_bytes(b[6..10].try_into().unwrap());
                        let _ = notice.send(h);
                    }
                }
            });
        }
        let mut c = Self {
            cmd,
            event: s,
            added,
            txn: 0,
            live: false,
            old: false,
            identity: addr.to_string(),
        };
        c.get(0x1002, &[1]).context("打开相机会话失败")?;
        Ok(c)
    }
    fn get(&mut self, op: u16, args: &[u32]) -> Result<Vec<u8>> {
        self.call(op, args, &[])
    }
    fn call(&mut self, op: u16, args: &[u32], out: &[u8]) -> Result<Vec<u8>> {
        self.transaction(op, args, out, true)
    }
    fn transaction(&mut self, op: u16, args: &[u32], out: &[u8], retry: bool) -> Result<Vec<u8>> {
        self.txn = self.txn.wrapping_add(1);
        let id = self.txn.to_le_bytes();
        let mut req = if out.is_empty() { 1u32 } else { 2u32 }
            .to_le_bytes()
            .to_vec();
        req.extend(op.to_le_bytes());
        req.extend(id);
        req.extend(args.iter().flat_map(|v| v.to_le_bytes()));
        send(&mut self.cmd, 6, &req)?;
        if !out.is_empty() {
            send(
                &mut self.cmd,
                9,
                &[&id[..], &(out.len() as u64).to_le_bytes()].concat(),
            )?;
            send(&mut self.cmd, 12, &[&id[..], out].concat())?;
        }
        let mut data = vec![];
        loop {
            let (t, b) = packet(&mut self.cmd)?;
            match t {
                10 | 12 if b.starts_with(&id) => {
                    ensure!(data.len() + b.len() - 4 <= MAX, "相机返回数据过大");
                    data.extend_from_slice(&b[4..]);
                }
                7 => {
                    let mut d = &b[..];
                    let rc = u16le(&mut d)?;
                    if u32le(&mut d)? != self.txn {
                        continue;
                    }
                    if rc == 0x2003 && retry && !matches!(op, 0x1002 | 0x1003 | 0x100b | 0x9207) {
                        self.transaction(0x1002, &[1], &[], false)
                            .context("重新打开相机会话失败")
                            .context(LostLink)?;
                        return self.transaction(op, args, out, false);
                    }
                    if rc == 0x2003 && !matches!(op, 0x1002 | 0x1003) {
                        return Err(
                            anyhow::anyhow!("机身会话已关闭 · PTP {op:04X}").context(LostLink)
                        );
                    }
                    ensure!(
                        rc == 0x2001 || (op == 0x1002 && rc == 0x201e),
                        "PTP {op:04X} → {rc:04X}"
                    );
                    return Ok(data);
                }
                13 => send(&mut self.cmd, 14, &[])?,
                11 => bail!("相机已取消事务"),
                _ => (),
            }
        }
    }
    fn identify(&mut self) -> Result<BodyInfo> {
        let b = self.get(0x1001, &[])?;
        let mut d = &b[..];
        take(&mut d, 8)?;
        text(&mut d)?;
        take(&mut d, 2)?;
        let mut partial = false;
        for list in 0..5 {
            let n = u32le(&mut d)? as usize;
            let elements = take(&mut d, n * 2)?;
            if list == 0 {
                partial = elements
                    .as_chunks::<2>()
                    .0
                    .iter()
                    .any(|v| u16::from_le_bytes(*v) == 0x101b);
            }
        }
        text(&mut d)?;
        let model = text(&mut d)?;
        let ver = text(&mut d)?;
        let serial = text(&mut d)?;
        self.identity = format!("{}:{model}:{serial}", self.identity);
        Ok(BodyInfo {
            model,
            firmware: ver,
            serial: serial.trim().trim_start_matches('0').to_owned(),
            partial,
        })
    }
    fn handles(&mut self) -> Result<(Vec<u32>, Vec<Capacity>)> {
        let stores = array(&self.get(0x1004, &[])?)?;
        let mut ids = vec![];
        let mut cards = Vec::new();
        for s in stores {
            if s & 0xffff != 0 {
                match self.get(0x1005, &[s]) {
                    Ok(buf) => cards.extend(storage_capacity(&buf)),
                    Err(e) if e.is::<std::io::Error>() || e.is::<LostLink>() => return Err(e),
                    Err(_) => (), // Older bodies can decline StorageInfo but still list files.
                }
            }
            match self.get(0x1007, &[s, 0, 0]) {
                Ok(buf) => ids.extend(array(&buf)?),
                Err(e) if e.is::<std::io::Error>() || e.is::<LostLink>() => return Err(e),
                Err(_) => (),
            }
        }
        if ids.is_empty() {
            ids = array(&self.get(0x1007, &[u32::MAX, 0, 0])?)?;
        }
        Ok((ids, cards))
    }
    fn info(&mut self, h: u32) -> Result<Option<Item>> {
        let buf = self.get(0x1008, &[h])?;
        let mut d = &buf[..];
        let storage = u32le(&mut d)?;
        if u16le(&mut d)? == 0x3001 {
            return Ok(None);
        }
        take(&mut d, 2)?;
        let size = u32le(&mut d)? as u64;
        take(&mut d, 26)?;
        let parent = u32le(&mut d)?;
        take(&mut d, 10)?;
        let name = text(&mut d)?;
        let date = text(&mut d).unwrap_or_default();
        ensure!(
            !name.is_empty()
                && !name.contains(['/', '\\', ':', '\0'])
                && !name.ends_with(['.', ' ']),
            "无效文件名"
        );
        Ok(Some(Item {
            name,
            size,
            date,
            handle: h,
            group: format!("{storage}-{parent}"),
            ..Default::default()
        }))
    }
    fn download(
        &mut self,
        it: &Item,
        dir: &Path,
        cancel: &AtomicBool,
        tx: &Sender<Msg>,
    ) -> Result<PathBuf> {
        use std::hash::{Hash, Hasher};
        let h = it.handle;
        let now = self.info(h)?.context("相机文件已移除")?;
        ensure!(
            now == *it && it.size > 0 && it.size < u32::MAX as u64,
            "文件已变更或超出 32 位传输范围，请刷新"
        );
        fs::create_dir_all(dir)?;
        let mut hash = std::collections::hash_map::DefaultHasher::new();
        (&self.identity, it).hash(&mut hash);
        let tmp = dir.join(format!(".nl-{:016x}.part", hash.finish()));
        let mut f = OpenOptions::new().create(true).append(true).open(&tmp)?;
        let mut pos = f.metadata()?.len();
        ensure!(pos <= it.size, "断点文件异常");
        while pos < it.size {
            ensure!(!cancel.load(Ordering::Relaxed), "传输已暂停");
            let len = (it.size - pos).min(4 << 20);
            let data = self.get(0x101b, &[h, pos as u32, len as u32])?;
            ensure!(
                !data.is_empty() && data.len() <= len as usize,
                "相机分块不完整"
            );
            f.write_all(&data)?;
            pos += data.len() as u64;
            let _ = tx.send(Msg::Info(format!(
                "下载  {}   {}%",
                it.name,
                pos * 100 / it.size
            )));
        }
        f.sync_all()?;
        drop(f);
        let path = crate::unique(dir, &it.name);
        fs::rename(tmp, &path)?;
        Ok(path)
    }
    fn stop(&mut self) {
        if self.live {
            self.live = false;
            let _ = self.get(0x9202, &[]);
            let _ = self.get(0x90c2, &[0]);
            let _ = self.get(0x9435, &[0]);
        }
    }
    fn start(&mut self, q: u8) -> Result<()> {
        self.live = true;
        self.old = false;
        let _ = self.get(0x9435, &[1]);
        let _ = self.get(0x90c2, &[1]);
        for (id, v) in [
            (0xd1a6, 0),
            (0xd1ac, if q == 0 { 2 } else { 3 }),
            (0xd1bc, if q == 2 { 4 } else { 0 }),
        ] {
            let _ = self.call(0x1016, &[id], &[v]);
        }
        if let Err(e) = self.get(0x9201, &[]) {
            self.stop();
            return Err(e);
        }
        for _ in 0..20 {
            if self.get(0x90c8, &[]).is_ok() {
                break;
            }
            thread::sleep(Duration::from_millis(100));
        }
        Ok(())
    }
    fn frame(&mut self) -> Result<image::RgbImage> {
        let b = if !self.old {
            self.get(0x9428, &[]).or_else(|_| {
                let b = self.get(0x9203, &[])?;
                self.old = true;
                Ok::<_, anyhow::Error>(b)
            })?
        } else {
            self.get(0x9203, &[])?
        };
        let i = b
            .windows(3)
            .position(|w| w == [255, 216, 255])
            .context("无取景画面")?;
        Ok(image::load_from_memory(&b[i..])?.to_rgb8())
    }
}
pub enum Cmd {
    RefreshProps,
    List,
    Thumb(u32, bool),
    Download(Vec<Item>, PathBuf),
    Delete(Vec<Item>),
    Live(bool, u8),
    Focus(Option<(u32, u32)>),
    Shoot(u32, u64),
    Set(Property, i32),
    Pair,
    Close,
}
pub struct Link {
    pub tx: Sender<Cmd>,
    pub frames: Receiver<image::RgbImage>,
    pub cancel: Arc<AtomicBool>,
    pub quit: Arc<AtomicBool>,
    pub policy: Arc<Policy>,
}
pub struct Policy {
    pub heartbeat: AtomicU32,
    pub retry: AtomicBool,
    pub rejoin: AtomicBool,
}
impl Policy {
    pub fn update(&self, prefs: &crate::Prefs) {
        self.heartbeat
            .store(prefs.effective_heartbeat(), Ordering::Relaxed);
        self.retry.store(prefs.retry, Ordering::Relaxed);
        self.rejoin.store(prefs.rejoin, Ordering::Relaxed);
    }
}
fn backoff(attempt: usize) -> u32 {
    [1, 2, 4, 8, 16, 30][attempt.saturating_sub(1).min(5)]
}
struct Worker<'a> {
    tx: &'a Sender<Msg>,
    rx: &'a Receiver<Cmd>,
    cancel: &'a AtomicBool,
    quit: &'a AtomicBool,
    frames: &'a mpsc::SyncSender<image::RgbImage>,
    policy: &'a Policy,
}
impl Link {
    pub fn spawn(addr: SocketAddr, prefs: &crate::Prefs, tx: Sender<Msg>) -> Self {
        let hotspot = prefs.ap;
        let policy = Arc::new(Policy {
            heartbeat: AtomicU32::new(prefs.effective_heartbeat()),
            retry: AtomicBool::new(prefs.retry),
            rejoin: AtomicBool::new(prefs.rejoin),
        });
        let (send, rx) = mpsc::channel();
        let (frames, frame_rx) = mpsc::sync_channel(1);
        let link = Self {
            policy: policy.clone(),
            frames: frame_rx,
            tx: send,
            cancel: Arc::default(),
            quit: Arc::default(),
        };
        let (cancel, quit) = (link.cancel.clone(), link.quit.clone());
        thread::spawn(move || {
            let worker = Worker {
                tx: &tx,
                rx: &rx,
                cancel: &cancel,
                quit: &quit,
                frames: &frames,
                policy: &policy,
            };
            let mut profile = None;
            let mut attempt = 0;
            let res = loop {
                let result = run(addr, hotspot, &worker, &mut profile);
                if result.is_ok()
                    || quit.load(Ordering::Relaxed)
                    || !policy.retry.load(Ordering::Relaxed)
                {
                    break result;
                }
                if result.as_ref().is_err_and(|e| e.is::<LostLink>()) {
                    attempt = 0;
                } else if attempt == 0 {
                    break result;
                } // A failed first connection is not a lost session.
                if attempt >= 30 {
                    break result;
                }
                attempt += 1;
                let seconds = backoff(attempt);
                let reason = format!("{:#}", result.as_ref().unwrap_err());
                let joining = policy.rejoin.load(Ordering::Relaxed)
                    && profile.as_ref().is_some_and(|p| p.rejoin());
                let _ = tx.send(Msg::Reconnecting(attempt, seconds, reason, joining));
                for _ in 0..seconds * 10 {
                    if quit.load(Ordering::Relaxed) || !policy.retry.load(Ordering::Relaxed) {
                        break;
                    }
                    thread::sleep(Duration::from_millis(100));
                }
                if quit.load(Ordering::Relaxed) || !policy.retry.load(Ordering::Relaxed) {
                    break result;
                }
                // Do not replay queued shutter, delete or download commands on reconnect.
                while rx.try_recv().is_ok() {}
            };
            let _ = tx.send(Msg::Disconnected(
                res.err()
                    .map(|e| format!("{e:#}"))
                    .unwrap_or_else(|| "已断开相机".into()),
            ));
        });
        link
    }
    pub fn send(&self, c: Cmd) {
        let _ = self.tx.send(c);
    }
}
#[derive(Debug)]
struct LostLink;
impl std::fmt::Display for LostLink {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("相机连接中断")
    }
}
impl std::error::Error for LostLink {}
fn run(
    addr: SocketAddr,
    hotspot: bool,
    worker: &Worker<'_>,
    profile: &mut Option<crate::route::Hotspot>,
) -> Result<()> {
    let Worker {
        tx,
        rx,
        cancel,
        quit,
        frames,
        policy,
    } = *worker;
    let route = Route::resolve(addr, hotspot)?;
    let _ = tx.send(Msg::Info(format!("正在连接 · {}", route.label())));
    let mut c = Session::connect(addr, route)?;
    let model = c.identify().context("相机已响应，读取机身信息失败")?;
    if quit.load(Ordering::Relaxed) {
        let _ = c.get(0x1003, &[]);
        return Ok(());
    }
    if hotspot && policy.rejoin.load(Ordering::Relaxed) {
        *profile = route.remember();
    }
    // Discard commands queued while the sockets were opening, too.
    while rx.try_recv().is_ok() {}
    tx.send(Msg::Connected(model, route.label(), profile.is_some()))
        .ok();
    let mut ids = vec![];
    let mut last = Instant::now();
    let mut refresh_props = true;
    let mut beat = Instant::now();
    let mut poll_until = Instant::now();
    let mut poll_at = poll_until;
    // Metadata can lag the ObjectAdded event by several hundred milliseconds.
    let mut pending = std::collections::BTreeMap::<u32, (Instant, u8)>::new();
    let mut shots = 0;
    let mut delay = 0;
    let mut next = Instant::now();
    let mut fails = 0;
    while !quit.load(Ordering::Relaxed) {
        let wait = if !c.live && !ids.is_empty() {
            0
        } else if c.live {
            20
        } else {
            100
        };
        let cmd = match rx.recv_timeout(Duration::from_millis(wait)) {
            Ok(Cmd::Close) | Err(mpsc::RecvTimeoutError::Disconnected) => break,
            Ok(v) => Some(v),
            _ => None,
        };
        let task = (|| -> Result<()> {
            match cmd {
                Some(Cmd::Close) => unreachable!(),
                Some(Cmd::RefreshProps) => refresh_props = true,
                Some(Cmd::List) => {
                    let (objects, cards) = c.handles()?;
                    ids = objects;
                    let _ = tx.send(Msg::Storage(cards));
                    let _ = tx.send(Msg::ResetCard(ids.len()));
                }
                Some(Cmd::Pair) => {
                    c.get(0x9439, &[9])?;
                    let code = c.get(0x952b, &[]).ok().and_then(|b| pairing_code(&b));
                    let result = c.get(0x935a, &[0x2001]);
                    let _ = c.get(0x9439, &[13]);
                    result?;
                    let _ = tx.send(Msg::Info(match code {
                        Some(code) => format!("配对码 {code} · 请核对并在机身确认"),
                        None => "配对请求已发送，请在机身确认".into(),
                    }));
                }
                Some(Cmd::Live(on, q)) => {
                    c.stop();
                    shots = 0;
                    fails = 0;
                    if on {
                        let r = c.start(q);
                        let _ = tx.send(Msg::Live(c.live));
                        r?;
                    } else {
                        let _ = tx.send(Msg::Live(false));
                    }
                    refresh_props = true;
                }
                Some(Cmd::Focus(pos)) => {
                    if let Some((x, y)) = pos {
                        c.get(0x9205, &[x, y])?;
                    }
                    c.get(0x90c1, &[])?;
                }
                Some(Cmd::Shoot(n, secs)) => {
                    shots = n;
                    delay = secs;
                    next = Instant::now();
                }
                Some(Cmd::Set(p, v)) => {
                    ensure!(p.choices.contains(&v));
                    c.call(0x1016, &[p.id], &v.to_le_bytes()[..p.size])?;
                    thread::sleep(Duration::from_millis(450));
                    refresh_props = true;
                }
                Some(Cmd::Thumb(h, big)) => {
                    let result = (|| -> Result<_> {
                        let b = if big {
                            match c.get(0x90c4, &[h]) {
                                Err(e) if !e.is::<std::io::Error>() && !e.is::<LostLink>() => {
                                    c.get(0x100a, &[h])?
                                }
                                r => r?,
                            }
                        } else {
                            c.get(0x100a, &[h])?
                        };
                        Ok(image::load_from_memory(&b)?.to_rgb8())
                    })();
                    match result {
                        Ok(im) => {
                            let _ = tx.send(Msg::CardImage(h, big, im));
                        }
                        Err(e) => {
                            if !big {
                                let _ = tx.send(Msg::Thumb(format!("card:{h}"), None));
                            }
                            if big || e.is::<std::io::Error>() || e.is::<LostLink>() {
                                return Err(e);
                            }
                        }
                    }
                }
                Some(Cmd::Delete(items)) => {
                    for it in items {
                        if quit.load(Ordering::Relaxed) {
                            break;
                        }
                        ensure!(
                            c.info(it.handle)?.as_ref() == Some(&it),
                            "对象已更改，已停止删除"
                        );
                        c.get(0x100b, &[it.handle])?;
                        let _ = tx.send(Msg::Removed(it.handle));
                    }
                }
                Some(Cmd::Download(items, dir)) => {
                    let mut n = 0;
                    let mut errors = vec![];
                    for it in items {
                        if quit.load(Ordering::Relaxed) || cancel.load(Ordering::Relaxed) {
                            break;
                        }
                        match c.download(&it, &dir, cancel, tx) {
                            Ok(path) => {
                                n += 1;
                                let _ = tx.send(Msg::Downloaded(it.handle, path));
                            }
                            Err(e) if e.is::<LostLink>() => return Err(e),
                            Err(_) if cancel.load(Ordering::Relaxed) => break,
                            Err(e)
                                if e.downcast_ref::<std::io::Error>().is_some_and(|io| {
                                    matches!(
                                        io.kind(),
                                        std::io::ErrorKind::UnexpectedEof
                                            | std::io::ErrorKind::ConnectionReset
                                            | std::io::ErrorKind::ConnectionAborted
                                            | std::io::ErrorKind::TimedOut
                                            | std::io::ErrorKind::BrokenPipe
                                            | std::io::ErrorKind::WouldBlock
                                    )
                                }) =>
                            {
                                return Err(e);
                            }
                            Err(e) => errors.push(format!("{}: {e}", it.name)),
                        }
                    }
                    let _ = tx.send(Msg::TransferDone(format!(
                        "{} · 完成 {n} 项，失败 {} 项  {}",
                        if cancel.load(Ordering::Relaxed) {
                            "已暂停，再次下载可续传"
                        } else {
                            "下载结束"
                        },
                        errors.len(),
                        errors.first().cloned().unwrap_or_default()
                    )));
                }
                None => {
                    if shots > 0 && Instant::now() >= next {
                        let _ = c.get(0x90c8, &[]);
                        if let Err(e) = c.get(0x9207, &[u32::MAX, 0]) {
                            shots = 0;
                            return Err(e);
                        }
                        poll_at = Instant::now() + Duration::from_millis(350);
                        poll_until = poll_at + Duration::from_secs(16);
                        shots -= 1;
                        next = Instant::now() + Duration::from_secs(delay);
                        let _ = tx.send(Msg::Info(format!(
                            "已释放快门 · 剩余 {shots} 张，正在等待机身写入"
                        )));
                    }
                    let now = Instant::now();
                    for h in c.added.try_iter().filter(|&h| h != 0 && h != u32::MAX) {
                        pending.entry(h).or_insert((now, 0));
                    }
                    if now >= poll_at && now < poll_until {
                        poll_at = now + Duration::from_millis(400);
                        match c.get(0x90c7, &[]) {
                            Ok(data) => {
                                for h in photo_events(&data)? {
                                    pending.entry(h).or_insert((now, 0));
                                }
                            }
                            Err(e) if e.is::<std::io::Error>() || e.is::<LostLink>() => {
                                return Err(e);
                            }
                            Err(_) => poll_until = now, // legacy body: rely on event socket
                        }
                    }
                    if let Some((&h, &(_, retries))) =
                        pending.iter().find(|(_, (at, _))| *at <= now)
                    {
                        pending.remove(&h);
                        match c.info(h) {
                            Ok(Some(it)) if it.size > 0 => {
                                let _ = tx.send(Msg::NewPhoto(it));
                            }
                            Err(e) if e.is::<std::io::Error>() || e.is::<LostLink>() => {
                                return Err(e);
                            }
                            _ if retries < 6 => {
                                pending.insert(h, (now + Duration::from_millis(400), retries + 1));
                            }
                            _ => {
                                let _ = tx.send(Msg::Info("机身暂未返回照片，请刷新存储卡".into()));
                            }
                        }
                    }
                    if !c.live {
                        if let Some(h) = ids.pop()
                            && let Some(it) = c.info(h)?
                        {
                            let _ = tx.send(Msg::CardItem(it));
                        }
                    } else {
                        match c.frame() {
                            Ok(im) => {
                                fails = 0;
                                let _ = frames.try_send(im);
                            }
                            Err(e) if e.is::<std::io::Error>() || e.is::<LostLink>() => {
                                return Err(e);
                            }
                            Err(e) => {
                                fails += 1;
                                if fails >= 12 {
                                    c.stop();
                                    let _ = tx.send(Msg::Live(false));
                                    return Err(e);
                                }
                            }
                        }
                    }
                }
            }
            Ok(())
        })();
        if let Err(e) = task {
            if e.is::<LostLink>() {
                return Err(e);
            }
            if e.is::<std::io::Error>() {
                return Err(e.context(LostLink));
            }
            let _ = tx.send(Msg::Info(e.to_string()));
        }
        // Match Android keepAlive(): GetStorageIDs, serialized with the PTP transaction
        // stream. During capture, live view and downloads, actual traffic is sufficient.
        let interval = policy.heartbeat.load(Ordering::Relaxed);
        if !c.live
            && Instant::now() >= poll_until
            && interval > 0
            && beat.elapsed() >= Duration::from_secs(interval as u64)
        {
            let result = c.get(0x1004, &[]);
            match result {
                Ok(_) => {
                    let _ = tx.send(Msg::Heartbeat);
                }
                Err(e) if e.is::<LostLink>() => return Err(e),
                Err(e) if e.is::<std::io::Error>() => {
                    return Err(e.context("存储卡心跳中断").context(LostLink));
                }
                Err(_) => {} // A PTP busy response is proof that the link is alive.
            }
            beat = Instant::now();
        }
        if refresh_props || (c.live && last.elapsed() > Duration::from_secs(3)) {
            refresh_props = false;

            let mut props = vec![];
            for id in [
                0x5001, 0x500e, 0x5007, 0x500f, 0x500d, 0x5010, 0x5008, 0x5005, 0x5013,
            ] {
                match c.get(0x1014, &[id]) {
                    Ok(b) => {
                        if let Ok(p) = prop(&b) {
                            props.push(p)
                        }
                    }
                    Err(e) if e.is::<LostLink>() => return Err(e),
                    Err(e) if e.is::<std::io::Error>() => return Err(e.context(LostLink)),
                    _ => (),
                }
            }
            let _ = tx.send(Msg::Props(props));
            last = Instant::now();
        }
    }
    c.stop();
    let _ = c.get(0x1003, &[]);
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::TcpListener;
    #[test]
    fn independent_heartbeat_setting() {
        let mut p: crate::Prefs = serde_json::from_str("{}").unwrap();
        assert_eq!(p.effective_heartbeat(), 15);
        let policy = Policy {
            heartbeat: 0.into(),
            retry: false.into(),
            rejoin: false.into(),
        };
        for seconds in crate::Prefs::INTERVALS {
            p.heartbeat = seconds;
            p.keep_alive = false;
            p = serde_json::from_slice(&serde_json::to_vec(&p).unwrap()).unwrap();
            policy.update(&p);
            assert_eq!(policy.heartbeat.load(Ordering::Relaxed), 0);
            assert!(policy.retry.load(Ordering::Relaxed));
            p.keep_alive = true;
            policy.update(&p);
            assert_eq!(policy.heartbeat.load(Ordering::Relaxed), seconds);
        }
    }
    #[test]
    fn reconnect_matches_android() {
        assert_eq!(
            (1..=8).map(backoff).collect::<Vec<_>>(),
            [1, 2, 4, 8, 16, 30, 30, 30]
        );
    }
    #[test]
    fn pairing_and_card_event_datasets() -> Result<()> {
        let mut code = vec![0; 16];
        code.extend([4, 0, 0, 0, 0, 1, 7, 2]);
        assert_eq!(pairing_code(&code).as_deref(), Some("0172"));
        code[22] = 14;
        assert!(pairing_code(&code).is_none());
        let events = [
            4, 0, 6, 64, 1, 0, 0, 0, 2, 64, 7, 0, 0, 0, 1, 193, 7, 0, 0, 0, 13, 64, 8, 0, 0, 0,
        ];
        assert_eq!(photo_events(&events)?, [7, 8]);
        assert!(photo_events(&events[..24]).is_err());
        Ok(())
    }
    #[test]
    fn signed_ev_and_malformed_packets() -> Result<()> {
        let data = [
            0x10, 0x50, 3, 0, 1, 0, 0, 0x18, 0xfc, 2, 2, 0, 0x18, 0xfc, 0, 0,
        ];
        let ev = prop(&data)?;
        assert_eq!(ev.value, -1000);
        assert_eq!(ev.choices, [-1000, 0]);
        assert!(prop(&data[..10]).is_err());
        assert!(array(&u32::MAX.to_le_bytes()).is_err());
        let mut truncated = &[3, 1, 0][..];
        assert!(text(&mut truncated).is_err());
        Ok(())
    }
    fn string(v: &str) -> Vec<u8> {
        let mut out = vec![(v.encode_utf16().count() + 1) as u8];
        out.extend(v.encode_utf16().chain([0]).flat_map(u16::to_le_bytes));
        out
    }
    #[test]
    fn idle_heartbeat_then_link_loss_does_not_replay_commands() -> Result<()> {
        let listener = TcpListener::bind("127.0.0.1:0")?;
        let addr = listener.local_addr()?;
        let server = thread::spawn(move || -> Result<()> {
            for attempt in 0..2 {
                let (mut cmd, _) = listener.accept()?;
                cmd.set_read_timeout(Some(Duration::from_secs(6)))?;
                cmd.set_nodelay(true)?;
                assert_eq!(packet(&mut cmd)?.0, 1);
                send(&mut cmd, 2, &8u32.to_le_bytes())?;
                let (mut ev, _) = listener.accept()?;
                assert_eq!(packet(&mut ev)?.0, 3);
                send(&mut ev, 4, &[])?;
                // EXPEED-style event channel closure must not kill the command channel.
                drop(ev);
                let mut beats = 0;
                loop {
                    let (_, b) = packet(&mut cmd)?;
                    let op = u16::from_le_bytes(b[4..6].try_into()?);
                    let id = &b[6..10];
                    match op {
                        0x1001 => {
                            let mut data = vec![0; 31];
                            for v in ["Nikon", "test", "1.0", "123"] {
                                data.extend(string(v));
                            }
                            send(&mut cmd, 12, &[id, &data].concat())?;
                        }
                        0x1004 => {
                            beats += 1;
                            if attempt == 0 && beats == 2 {
                                break;
                            }
                        }
                        0x1002 | 0x1014 | 0x1003 => (),
                        _ => panic!("unexpected replay: {op:04X}"),
                    }
                    send(&mut cmd, 7, &[&0x2001u16.to_le_bytes()[..], id].concat())?;
                    if op == 0x1003 {
                        assert_eq!(attempt, 1);
                        assert!(beats >= 1);
                        break;
                    }
                }
            }
            Ok(())
        });
        let (tx, rx) = mpsc::channel();
        let prefs = crate::Prefs {
            ap: false,
            keep_alive: false,
            ..Default::default()
        };
        let link = Link::spawn(addr, &prefs, tx);
        let mut connected = 0;
        let mut beats = 0;
        loop {
            match rx.recv_timeout(Duration::from_secs(8))? {
                Msg::Connected(..) => {
                    connected += 1;
                }
                Msg::Props(_) if connected == 1 => {
                    assert!(rx.recv_timeout(Duration::from_millis(1150)).is_err());
                    link.policy.heartbeat.store(1, Ordering::Relaxed);
                }
                Msg::Reconnecting(1, 1, _, _) => {
                    assert_eq!(beats, 1);
                    link.send(Cmd::Shoot(1, 0));
                    link.send(Cmd::Delete(vec![Item {
                        handle: 123,
                        ..Default::default()
                    }]));
                }
                Msg::Heartbeat => {
                    beats += 1;
                    if connected == 2 {
                        link.send(Cmd::Close);
                    }
                }
                Msg::Disconnected(msg) => {
                    assert_eq!(connected, 2, "{msg}");
                    break;
                }
                Msg::Reconnecting(..) => panic!("unexpected retry"),
                _ => (),
            }
        }
        assert_eq!(beats, 2);
        server.join().unwrap()
    }
    #[test]
    fn simulated_nikon_session() -> Result<()> {
        let listener = TcpListener::bind("127.0.0.1:0")?;
        let addr = listener.local_addr()?;
        let server = thread::spawn(move || -> Result<()> {
            let (mut cmd, _) = listener.accept()?;
            cmd.set_read_timeout(Some(Duration::from_secs(4)))?;
            cmd.set_nodelay(true)?;
            let (kind, init) = packet(&mut cmd)?;
            assert_eq!(kind, 1);
            assert_eq!(init[..16], (0..16).map(|i| i * 17).collect::<Vec<u8>>());
            send(&mut cmd, 2, &8u32.to_le_bytes())?;
            let (mut event, _) = listener.accept()?;
            assert_eq!(packet(&mut event)?, (3, 8u32.to_le_bytes().to_vec()));
            send(&mut event, 4, &[])?;
            send(&mut event, 8, &[2, 64, 0, 0, 0, 0, 7, 0, 0, 0])?;
            send(&mut event, 13, &[])?;
            assert_eq!(packet(&mut event)?.0, 14);
            let mut n = 0;
            let mut reads = 0;
            for expected in [
                0x1002, 0x1001, 0x1004, 0x1005, 0x1007, 0x1008, 0x1008, 0x101b, 0x101b, 0x1008,
                0x101b, 0x9435, 0x90c2, 0x1016, 0x1016, 0x1016, 0x9201, 0x90c8, 0x9428, 0x9203,
                0x9202, 0x90c2, 0x9435, 0x1003,
            ] {
                let (t, b) = packet(&mut cmd)?;
                assert_eq!(t, 6);
                let mut d = &b[..];
                let phase = u32le(&mut d)?;
                let op = u16le(&mut d)?;
                assert_eq!(op, expected);
                n += 1;
                let id = u32le(&mut d)?;
                assert_eq!(id, n);
                let mut code = 0x2001u16;
                let mut data = vec![];
                match op {
                    0x1001 => {
                        data.resize(31, 0);
                        for v in ["Nikon", "Z50II", "1.11", "1234"] {
                            data.extend(string(v))
                        }
                    }
                    0x1005 => {
                        data.resize(6, 0);
                        data.extend((64u64 << 30).to_le_bytes());
                        data.extend((27u64 << 30).to_le_bytes());
                    }
                    0x1004 | 0x1007 => {
                        data.extend(1u32.to_le_bytes());
                        data.extend(7u32.to_le_bytes());
                    }
                    0x1008 => {
                        data.resize(52, 0);
                        data[8] = 6;
                        data.extend(string("DSC_1.NEF"));
                        data.extend(string("20261231T095500"));
                    }
                    0x101b => {
                        assert_eq!(u32le(&mut d)?, 7);
                        let pos = u32le(&mut d)?;
                        assert_eq!(pos, if reads == 0 { 0 } else { 3 });
                        match reads {
                            0 => data.extend(b"abc"),
                            1 => code = 0x2019,
                            _ => data.extend(b"def"),
                        };
                        reads += 1;
                    }
                    0x1016 => {
                        assert_eq!(phase, 2);
                        assert_eq!(packet(&mut cmd)?.0, 9);
                        let (end, val) = packet(&mut cmd)?;
                        assert_eq!(end, 12);
                        assert_eq!(&val[..4], &id.to_le_bytes());
                        assert_eq!(
                            val[4],
                            match u32le(&mut d)? {
                                0xd1a6 => 0,
                                0xd1ac => 3,
                                0xd1bc => 4,
                                _ => panic!(),
                            }
                        )
                    }
                    0x9428 => code = 0xa00b,
                    0x9203 => {
                        data.resize(32, 0);
                        data.extend(crate::photo::jpeg(&image::DynamicImage::new_rgb8(80, 60))?);
                    }
                    0x90c2 | 0x9435 => assert_eq!(u32le(&mut d)?, if n < 20 { 1 } else { 0 }),
                    _ => (),
                }
                let id = id.to_le_bytes();
                if !data.is_empty() {
                    send(
                        &mut cmd,
                        9,
                        &[&id[..], &(data.len() as u64).to_le_bytes()].concat(),
                    )?;
                    send(&mut cmd, 10, &[&id[..], &data[..1]].concat())?;
                    send(&mut cmd, 12, &[&id[..], &data[1..]].concat())?;
                }
                send(&mut cmd, 7, &[&code.to_le_bytes()[..], &id].concat())?;
            }
            Ok(())
        });
        let (tx, _rx) = mpsc::channel();
        let mut c = Session::connect(addr, Route::resolve(addr, false)?)?;
        let body = c.identify()?;
        assert_eq!(body.model, "Z50II");
        assert_eq!(body.firmware, "1.11");
        assert_eq!(body.serial, "1234");
        assert_eq!(c.added.recv_timeout(Duration::from_secs(1))?, 7);
        let (ids, storage) = c.handles()?;
        assert_eq!(ids, [7]);
        assert_eq!(
            storage,
            [Capacity {
                total: 64u64 << 30,
                free: 27u64 << 30
            }]
        );
        assert!(storage_capacity(&[0; 8]).is_none());
        assert!(storage_capacity(&[255; 26]).is_none());
        let it = c.info(7)?.unwrap();
        assert_eq!(it.name, "DSC_1.NEF");
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        let cancel = AtomicBool::new(false);
        assert!(c.download(&it, &dir, &cancel, &tx).is_err());
        let file = c.download(&it, &dir, &cancel, &tx)?;
        assert_eq!(fs::read(&file)?, b"abcdef");
        fs::remove_file(file)?;
        fs::remove_dir(dir)?;
        c.start(2)?;
        assert_eq!(c.frame()?.dimensions(), (80, 60));
        c.stop();
        c.get(0x1003, &[])?;
        server.join().unwrap()?;
        Ok(())
    }
}
