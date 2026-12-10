//! Connection owner lookup for honk's per-app rules and the Connections page, replacing
//! ConnectivityManager.getConnectionOwnerUid: reads /proc/net/{tcp,udp}{,6} as root.

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};

fn parse_addr(hex: &str) -> Option<SocketAddr> {
    let (ip, port) = hex.split_once(':')?;
    let port = u16::from_str_radix(port, 16).ok()?;
    let ip = match ip.len() {
        8 => {
            let v = u32::from_str_radix(ip, 16).ok()?;
            // The kernel prints the network-order address as a host (little-endian) u32.
            IpAddr::V4(Ipv4Addr::from(v.to_le_bytes()))
        }
        32 => {
            let mut b = [0u8; 16];
            for word in 0..4 {
                let v = u32::from_str_radix(&ip[word * 8..word * 8 + 8], 16).ok()?;
                b[word * 4..word * 4 + 4].copy_from_slice(&v.to_le_bytes());
            }
            let v6 = Ipv6Addr::from(b);
            match v6.to_ipv4_mapped() {
                Some(v4) => IpAddr::V4(v4),
                None => IpAddr::V6(v6),
            }
        }
        _ => return None,
    };
    Some(SocketAddr::new(ip, port))
}

fn scan(path: &str, local: SocketAddr, remote: SocketAddr, udp: bool) -> Option<u32> {
    let text = std::fs::read_to_string(path).ok()?;
    let mut port_only = None;
    for line in text.lines().skip(1) {
        let f: Vec<&str> = line.split_whitespace().collect();
        if f.len() < 8 {
            continue;
        }
        let (Some(l), Some(r)) = (parse_addr(f[1]), parse_addr(f[2])) else {
            continue;
        };
        let Ok(uid) = f[7].parse::<u32>() else { continue };
        if l.port() != local.port() {
            continue;
        }
        if r == remote && (l.ip() == local.ip() || l.ip().is_unspecified()) {
            return Some(uid);
        }
        // Unconnected UDP sockets show 0.0.0.0:0 as the remote.
        if udp && r.port() == 0 {
            port_only.get_or_insert(uid);
        }
    }
    port_only
}

/// protocol: 6 = TCP, 17 = UDP (IP protocol numbers, as honk passes them).
pub fn owner(protocol: u8, local: SocketAddr, remote: SocketAddr) -> Option<u32> {
    let (a, b, udp) = match protocol {
        6 => ("/proc/net/tcp", "/proc/net/tcp6", false),
        17 => ("/proc/net/udp", "/proc/net/udp6", true),
        _ => return None,
    };
    scan(a, local, remote, udp).or_else(|| scan(b, local, remote, udp))
}
