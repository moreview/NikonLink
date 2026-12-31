//! Per-socket routing. A Nikon hotspot and a wired router can both be 192.168.1.1.
use anyhow::{Context, Result, bail, ensure};
use socket2::{Domain, Protocol, Socket, TcpKeepalive, Type};
use std::{
    io,
    net::{Ipv4Addr, SocketAddr, TcpStream},
    os::windows::io::AsRawSocket,
    time::Duration,
};
use windows_sys::Win32::{
    NetworkManagement::{IpHelper::*, Ndis::IfOperStatusUp},
    Networking::WinSock::{
        AF_INET, IP_UNICAST_IF, IPPROTO_IP, IpDadStatePreferred, WSAGetLastError, setsockopt,
    },
};

#[derive(Clone, Copy, Debug, PartialEq)]
struct Interface {
    index: u32,
    ip: Ipv4Addr,
    prefix: u8,
    wlan: bool,
    up: bool,
}

fn interfaces() -> io::Result<Vec<Interface>> {
    let mut table = std::ptr::null_mut();
    // SAFETY: AF_INET requests only IPv4 rows. The OS owns the variable-length
    // table until FreeMibTable; only copied fields escape this block.
    unsafe {
        let error = GetUnicastIpAddressTable(AF_INET, &mut table);
        if error != 0 {
            return Err(io::Error::from_raw_os_error(error as i32));
        }
        let mut result = Vec::new();
        let rows = std::slice::from_raw_parts(
            std::ptr::addr_of!((*table).Table).cast::<MIB_UNICASTIPADDRESS_ROW>(),
            (*table).NumEntries as usize,
        );
        for row in rows {
            if row.SkipAsSource || row.DadState != IpDadStatePreferred {
                continue;
            }
            let mut nic = MIB_IF_ROW2 {
                InterfaceIndex: row.InterfaceIndex,
                ..Default::default()
            };
            if GetIfEntry2(&mut nic) != 0 {
                continue;
            }
            result.push(Interface {
                index: row.InterfaceIndex,
                ip: Ipv4Addr::from(row.Address.Ipv4.sin_addr.S_un.S_addr.to_ne_bytes()),
                prefix: row.OnLinkPrefixLength,
                wlan: nic.Type == IF_TYPE_IEEE80211,
                up: nic.OperStatus == IfOperStatusUp,
            });
        }
        FreeMibTable(table.cast());
        Ok(result)
    }
}

fn choose(rows: &[Interface], target: Ipv4Addr) -> Result<Interface> {
    let candidates: Vec<_> = rows
        .iter()
        .filter(|r| r.wlan && r.up && !r.ip.is_link_local() && !r.ip.is_unspecified())
        .collect();
    let Some(first) = candidates.first() else {
        bail!("Wi-Fi 未连接或尚未取得地址。请先连接 NIKON_ 热点，等几秒再试。")
    };
    let mut best = None::<Interface>;
    let mut ambiguous = false;
    for &r in candidates.iter() {
        if !(1..=32).contains(&r.prefix) || r.ip == target {
            continue;
        }
        let mask = u32::MAX << (32 - r.prefix);
        if (u32::from(r.ip) ^ u32::from(target)) & mask != 0 {
            continue;
        }
        if best.is_none_or(|old| old.prefix < r.prefix) {
            best = Some(*r);
            ambiguous = false;
        } else if best.is_some_and(|old| old.prefix == r.prefix && old.index != r.index) {
            ambiguous = true;
        }
    }
    ensure!(
        !ambiguous,
        "有多张无线网卡与相机同网段，请只保持一张连接相机热点"
    );
    best.with_context(|| {
        format!(
            "无线地址 {} 与相机 {target} 不匹配，请确认已连上 NIKON_ 热点及相机 IP",
            first.ip
        )
    })
}

#[derive(Clone, Copy)]
pub(super) struct Route {
    addr: SocketAddr,
    source: Option<Interface>,
}
impl Route {
    pub(super) fn resolve(addr: SocketAddr, hotspot: bool) -> Result<Self> {
        let source = if hotspot {
            let SocketAddr::V4(v4) = addr else {
                bail!("相机热点需要 IPv4 地址")
            };
            Some(choose(
                &interfaces().context("无法读取无线网卡地址")?,
                *v4.ip(),
            )?)
        } else {
            None
        };
        Ok(Self { addr, source })
    }
    pub(super) fn label(self) -> String {
        match self.source {
            Some(nic) => format!("Wi-Fi {} → {}", nic.ip, self.addr),
            None => format!("同一网络 → {}", self.addr),
        }
    }
    pub(super) fn open(self) -> Result<TcpStream> {
        let socket = Socket::new(Domain::IPV4, Type::STREAM, Some(Protocol::TCP))?;
        if let Some(nic) = self.source {
            // IP_UNICAST_IF takes an interface index in network byte order, not the IP.
            let index = nic.index.to_be_bytes();
            // SAFETY: the socket and four-byte option value are live for the call.
            unsafe {
                if setsockopt(
                    socket.as_raw_socket() as usize,
                    IPPROTO_IP,
                    IP_UNICAST_IF,
                    index.as_ptr(),
                    4,
                ) != 0
                {
                    return Err(io::Error::from_raw_os_error(WSAGetLastError()))
                        .context("指定无线网卡失败");
                }
            }
            socket
                .bind(&SocketAddr::from((nic.ip, 0)).into())
                .context("无线地址已变化，请重新连接热点")?;
        }
        socket
            .connect_timeout(&self.addr.into(), Duration::from_secs(8))
            .with_context(|| format!("{} 连接失败，请确认机身 Wi-Fi 仍在等待连接", self.label()))?;
        let _ = socket.set_tcp_keepalive(
            &TcpKeepalive::new()
                .with_time(Duration::from_secs(20))
                .with_interval(Duration::from_secs(5)),
        );
        let _ = socket.set_recv_buffer_size(4 << 20);
        Ok(socket.into())
    }
}

// Windows WLAN profiles contain the Wi-Fi configuration. We only keep the name
// in memory for this session, never request a password or switch an active Wi-Fi.
use std::ptr::{null, null_mut};
use windows_sys::{
    Win32::{Foundation::HANDLE, NetworkManagement::WiFi::*},
    core::GUID,
};
struct Wlan(HANDLE);
impl Drop for Wlan {
    fn drop(&mut self) {
        unsafe {
            WlanCloseHandle(self.0, null());
        }
    }
}
impl Wlan {
    fn open() -> Option<Self> {
        let mut handle = null_mut();
        let mut version = 0;
        let rc = unsafe { WlanOpenHandle(2, null(), &mut version, &mut handle) };
        if rc == 0 { Some(Self(handle)) } else { None }
    }
    // SAFETY: caller pairs the documented opcode with the exact C result type.
    unsafe fn query<T: Copy>(&self, id: &GUID, op: WLAN_INTF_OPCODE) -> Option<T> {
        let mut bytes = 0;
        let mut ptr = null_mut();
        let rc =
            unsafe { WlanQueryInterface(self.0, id, op, null(), &mut bytes, &mut ptr, null_mut()) };
        if rc != 0 || ptr.is_null() {
            return None;
        }
        let value =
            (bytes as usize >= size_of::<T>()).then(|| unsafe { ptr.cast::<T>().read_unaligned() });
        unsafe { WlanFreeMemory(ptr) };
        value
    }
}
pub(super) struct Hotspot {
    id: GUID,
    profile: [u16; 256],
}
impl Route {
    pub(super) fn remember(self) -> Option<Hotspot> {
        let mut nic = MIB_IF_ROW2 {
            InterfaceIndex: self.source?.index,
            ..Default::default()
        };
        if unsafe { GetIfEntry2(&mut nic) } != 0 {
            return None;
        }
        let id = nic.InterfaceGuid;
        let wlan = Wlan::open()?;
        let current = unsafe {
            wlan.query::<WLAN_CONNECTION_ATTRIBUTES>(&id, wlan_intf_opcode_current_connection)
        }?;
        let ssid = current.wlanAssociationAttributes.dot11Ssid;
        let name = ssid.ucSSID.get(..ssid.uSSIDLength as usize)?;
        let profile = current.strProfileName;
        if !name.starts_with(b"NIKON_") || profile[0] == 0 || !profile.contains(&0) {
            return None;
        }
        Some(Hotspot { id, profile })
    }
}
impl Hotspot {
    pub(super) fn rejoin(&self) -> bool {
        let Some(wlan) = Wlan::open() else {
            return false;
        };
        let state = unsafe {
            wlan.query::<WLAN_INTERFACE_STATE>(&self.id, wlan_intf_opcode_interface_state)
        };
        if state != Some(wlan_interface_state_disconnected) {
            return false;
        }
        let params = WLAN_CONNECTION_PARAMETERS {
            wlanConnectionMode: wlan_connection_mode_profile,
            strProfile: self.profile.as_ptr(),
            dot11BssType: dot11_BSS_type_infrastructure,
            ..Default::default()
        };
        unsafe { WlanConnect(wlan.0, &self.id, &params, null()) == 0 }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn same_gateway_never_uses_ethernet() {
        let target = Ipv4Addr::new(192, 168, 1, 1);
        let wired = Interface {
            index: 12,
            ip: Ipv4Addr::new(192, 168, 1, 12),
            prefix: 24,
            wlan: false,
            up: true,
        };
        let wifi = Interface {
            index: 13,
            ip: Ipv4Addr::new(192, 168, 1, 2),
            wlan: true,
            ..wired
        };
        assert_eq!(choose(&[wired, wifi], target).unwrap(), wifi);
        assert!(choose(&[wired, Interface { up: false, ..wifi }], target).is_err());
        assert!(
            choose(
                &[
                    wired,
                    Interface {
                        ip: Ipv4Addr::new(192, 168, 2, 2),
                        ..wifi
                    }
                ],
                target
            )
            .is_err()
        );
        assert!(choose(&[wired], target).is_err());
    }
    #[test]
    fn pin_both_channels_on_loopback() -> Result<()> {
        let listener = std::net::TcpListener::bind((Ipv4Addr::LOCALHOST, 0))?;
        let source = interfaces()?
            .into_iter()
            .find(|r| r.ip == Ipv4Addr::LOCALHOST)
            .context("loopback")?;
        let route = Route {
            addr: listener.local_addr()?,
            source: Some(source),
        };
        let cmd = route.open()?;
        let event = route.open()?;
        for s in [cmd, event] {
            assert_eq!(s.local_addr()?.ip(), source.ip);
        }
        Ok(())
    }
}
