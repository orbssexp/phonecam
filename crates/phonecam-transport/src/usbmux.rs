//! Minimal client for Apple Mobile Device Service ("usbmuxd") on Windows, `127.0.0.1:27015`.
//!
//! Protocol (plist flavour): every message is `u32 LE length (incl. header) | u32 LE version = 1 |
//! u32 LE request = 8 | u32 LE tag | XML plist`. `ListDevices` answers with a `DeviceList`;
//! `Listen` answers `Result 0` and then pushes `Attached` / `Detached` messages on the same socket;
//! `Connect {DeviceID, PortNumber}` (port in network byte order) answers `Result 0` and from then
//! on the socket is a raw TCP tunnel to that port on the phone.
use plist::{Dictionary, Value};
use socket2::{Domain, Protocol, Socket, Type};
use std::collections::BTreeSet;
use std::io::{self, Cursor, Read, Write};
use std::net::{Shutdown, SocketAddr, TcpStream};
use std::sync::mpsc::{self, RecvTimeoutError};
use std::sync::{Arc, Mutex};
use std::time::Duration;

pub const DEFAULT_ADDR: &str = "127.0.0.1:27015";
/// Pause between attempts to reach the service while it is absent or the subscription dropped.
pub const POLL_ABSENT: Duration = Duration::from_secs(10);
const PROG: &str = "PhoneCam";
const MAX_MSG: usize = 1024 * 1024;
const IO_TIMEOUT: Duration = Duration::from_secs(5);
const CONNECT_TIMEOUT: Duration = Duration::from_millis(1500);

pub fn default_addr() -> SocketAddr {
    DEFAULT_ADDR.parse().expect("valid default address")
}

/// A device the service reports.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Device {
    pub id: u32,
    pub connection_type: String,
}

impl Device {
    pub fn is_usb(&self) -> bool {
        self.connection_type == "USB"
    }
}

fn bad(msg: impl Into<String>) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, msg.into())
}

fn request(kind: &str) -> Dictionary {
    let mut d = Dictionary::new();
    d.insert("MessageType".into(), kind.into());
    d.insert("ClientVersionString".into(), PROG.into());
    d.insert("ProgName".into(), PROG.into());
    d.insert("kLibUSBMuxVersion".into(), 3u64.into());
    d
}

pub(crate) fn write_msg<W: Write>(w: &mut W, tag: u32, d: Dictionary) -> io::Result<()> {
    let mut body = Vec::new();
    Value::Dictionary(d).to_writer_xml(&mut body).map_err(|e| bad(e.to_string()))?;
    let mut out = Vec::with_capacity(16 + body.len());
    out.extend_from_slice(&(16 + body.len() as u32).to_le_bytes());
    out.extend_from_slice(&1u32.to_le_bytes());
    out.extend_from_slice(&8u32.to_le_bytes());
    out.extend_from_slice(&tag.to_le_bytes());
    out.extend_from_slice(&body);
    w.write_all(&out)
}

pub(crate) fn read_msg<R: Read>(r: &mut R) -> io::Result<Dictionary> {
    let mut h = [0u8; 16];
    r.read_exact(&mut h)?;
    let len = u32::from_le_bytes(h[0..4].try_into().expect("4 bytes")) as usize;
    if !(16..=MAX_MSG).contains(&len) {
        return Err(bad("usbmuxd message length out of range"));
    }
    let mut body = vec![0u8; len - 16];
    r.read_exact(&mut body)?;
    match Value::from_reader(Cursor::new(body)).map_err(|e| bad(format!("bad plist: {e}")))? {
        Value::Dictionary(d) => Ok(d),
        _ => Err(bad("usbmuxd message is not a dictionary")),
    }
}

fn uint(d: &Dictionary, key: &str) -> Option<u64> {
    let v = d.get(key)?;
    v.as_unsigned_integer().or_else(|| v.as_signed_integer().and_then(|i| u64::try_from(i).ok()))
}

fn text<'a>(d: &'a Dictionary, key: &str) -> Option<&'a str> {
    d.get(key)?.as_string()
}

/// `Attached` message (or `DeviceList` entry) to a [`Device`].
fn parse_device(d: &Dictionary) -> Option<Device> {
    let props = d.get("Properties")?.as_dictionary()?;
    let id = uint(d, "DeviceID").or_else(|| uint(props, "DeviceID"))?;
    Some(Device { id: u32::try_from(id).ok()?, connection_type: text(props, "ConnectionType").unwrap_or("").to_string() })
}

fn open(addr: SocketAddr) -> io::Result<TcpStream> {
    let sock = Socket::new(Domain::for_address(addr), Type::STREAM, Some(Protocol::TCP))?;
    sock.connect_timeout(&addr.into(), CONNECT_TIMEOUT)?;
    let s: TcpStream = sock.into();
    s.set_nodelay(true)?;
    Ok(s)
}

fn expect_result(d: &Dictionary) -> io::Result<u64> {
    if text(d, "MessageType") != Some("Result") {
        return Err(bad("expected a Result message"));
    }
    uint(d, "Number").ok_or_else(|| bad("Result without Number"))
}

/// Plain-words meaning of a usbmuxd `Result` code.
pub fn describe_result(n: u64) -> String {
    match n {
        0 => "ok".into(),
        2 => "no such device (unplugged?)".into(),
        3 => "connection refused by the phone (is PhoneCam open on it?)".into(),
        5 => "bad message".into(),
        n => format!("usbmuxd result {n}"),
    }
}

/// One-shot `ListDevices`.
pub fn list_devices(addr: SocketAddr) -> io::Result<Vec<Device>> {
    let mut s = open(addr)?;
    s.set_read_timeout(Some(IO_TIMEOUT))?;
    s.set_write_timeout(Some(IO_TIMEOUT))?;
    write_msg(&mut s, 1, request("ListDevices"))?;
    let d = read_msg(&mut s)?;
    let list = d.get("DeviceList").and_then(Value::as_array).ok_or_else(|| bad("no DeviceList in the answer"))?;
    Ok(list.iter().filter_map(|v| v.as_dictionary().and_then(parse_device)).collect())
}

/// Opens a tunnel to `port` on device `device_id`. On success the returned socket carries the
/// phone's TCP stream (no timeouts set).
pub fn connect_device(addr: SocketAddr, device_id: u32, port: u16) -> io::Result<TcpStream> {
    let mut s = open(addr)?;
    s.set_read_timeout(Some(IO_TIMEOUT))?;
    s.set_write_timeout(Some(IO_TIMEOUT))?;
    let mut d = request("Connect");
    d.insert("DeviceID".into(), u64::from(device_id).into());
    // Network byte order, as an integer: htons(port).
    d.insert("PortNumber".into(), u64::from(port.to_be()).into());
    write_msg(&mut s, 2, d)?;
    let r = expect_result(&read_msg(&mut s)?)?;
    if r != 0 {
        return Err(io::Error::new(io::ErrorKind::ConnectionRefused, describe_result(r)));
    }
    s.set_read_timeout(None)?;
    s.set_write_timeout(None)?;
    Ok(s)
}

/// Background `Listen` subscription: calls `on_change` with the sorted ids of the attached USB
/// devices whenever that set changes (also once with an empty set when the service goes away).
/// Blocks on the socket, so it costs nothing while idle; while the service is absent it retries
/// every [`POLL_ABSENT`].
pub struct Watcher {
    stop: mpsc::Sender<()>,
    sock: Arc<Mutex<Option<TcpStream>>>,
}

impl Watcher {
    pub fn spawn(addr: SocketAddr, on_change: impl Fn(Vec<u32>) + Send + 'static) -> Watcher {
        Self::spawn_with(addr, POLL_ABSENT, on_change)
    }

    pub fn spawn_with(addr: SocketAddr, retry: Duration, on_change: impl Fn(Vec<u32>) + Send + 'static) -> Watcher {
        let (stop, stop_rx) = mpsc::channel::<()>();
        let sock: Arc<Mutex<Option<TcpStream>>> = Arc::default();
        let sock2 = sock.clone();
        std::thread::Builder::new()
            .name("phonecam-usbmux".into())
            .spawn(move || {
                let mut warned = false;
                loop {
                    match listen_once(addr, &sock2, &on_change) {
                        Ok(()) => warned = false,
                        Err(e) => {
                            if !warned {
                                tracing::info!("[usb] Apple Mobile Device Service not reachable at {addr} ({e}); polling every {} s", retry.as_secs());
                                warned = true;
                            }
                        }
                    }
                    on_change(vec![]);
                    if !matches!(stop_rx.recv_timeout(retry), Err(RecvTimeoutError::Timeout)) {
                        return;
                    }
                }
            })
            .expect("spawn usbmux thread");
        Watcher { stop, sock }
    }

    /// Wakes and ends the thread (does not wait for it).
    pub fn stop(&self) {
        let _ = self.stop.send(());
        if let Some(s) = self.sock.lock().unwrap_or_else(|e| e.into_inner()).take() {
            let _ = s.shutdown(Shutdown::Both);
        }
    }
}

/// One subscription; returns `Ok` when it ended after having worked, `Err` when it never started.
fn listen_once(addr: SocketAddr, slot: &Mutex<Option<TcpStream>>, on_change: &impl Fn(Vec<u32>)) -> io::Result<()> {
    let mut s = open(addr)?;
    s.set_write_timeout(Some(IO_TIMEOUT))?;
    s.set_read_timeout(Some(IO_TIMEOUT))?;
    write_msg(&mut s, 1, request("Listen"))?;
    let r = expect_result(&read_msg(&mut s)?)?;
    if r != 0 {
        return Err(io::Error::other(describe_result(r)));
    }
    s.set_read_timeout(None)?;
    *slot.lock().unwrap_or_else(|e| e.into_inner()) = s.try_clone().ok();
    tracing::info!("[usb] subscribed to Apple Mobile Device Service");
    let mut ids = BTreeSet::new();
    loop {
        let d = match read_msg(&mut s) {
            Ok(d) => d,
            Err(e) => {
                tracing::info!("[usb] subscription ended: {e}");
                return Ok(());
            }
        };
        let before = ids.clone();
        match text(&d, "MessageType") {
            Some("Attached") => {
                if let Some(dev) = parse_device(&d).filter(Device::is_usb) {
                    ids.insert(dev.id);
                }
            }
            Some("Detached") => {
                if let Some(id) = uint(&d, "DeviceID") {
                    ids.remove(&(id as u32));
                }
            }
            _ => {}
        }
        if ids != before {
            tracing::info!("[usb] {} USB device(s) attached", ids.len());
            on_change(ids.iter().copied().collect());
        }
    }
}

#[cfg(test)]
pub(crate) mod fake {
    //! Fake Apple Mobile Device Service: plist framing, ListDevices / Listen / Connect, tunnelling
    //! to a local "phone" listener.
    use super::*;
    use std::net::TcpListener;
    use std::sync::atomic::{AtomicBool, Ordering};

    #[derive(Clone, Default)]
    pub struct State {
        /// `(id, ConnectionType)`.
        pub devices: Arc<Mutex<Vec<(u32, &'static str)>>>,
        /// `(DeviceID, port as the phone would see it)` of every Connect.
        pub connects: Arc<Mutex<Vec<(u32, u16)>>>,
        pub stop: Arc<AtomicBool>,
    }

    fn attached(id: u32, ct: &str) -> Dictionary {
        let mut props = Dictionary::new();
        props.insert("ConnectionType".into(), ct.into());
        props.insert("DeviceID".into(), u64::from(id).into());
        let mut d = Dictionary::new();
        d.insert("MessageType".into(), "Attached".into());
        d.insert("DeviceID".into(), u64::from(id).into());
        d.insert("Properties".into(), Value::Dictionary(props));
        d
    }

    fn result(n: u64) -> Dictionary {
        let mut d = Dictionary::new();
        d.insert("MessageType".into(), "Result".into());
        d.insert("Number".into(), n.into());
        d
    }

    /// Starts the fake on an ephemeral port; Connect tunnels to `phone`.
    pub fn start(phone: SocketAddr) -> (SocketAddr, State) {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = l.local_addr().unwrap();
        let st = State::default();
        let st2 = st.clone();
        std::thread::spawn(move || {
            for c in l.incoming() {
                let Ok(c) = c else { return };
                if st2.stop.load(Ordering::SeqCst) {
                    return;
                }
                let st3 = st2.clone();
                std::thread::spawn(move || serve(c, st3, phone));
            }
        });
        (addr, st)
    }

    fn serve(mut c: TcpStream, st: State, phone: SocketAddr) {
        let Ok(req) = read_msg(&mut c) else { return };
        match text(&req, "MessageType") {
            Some("ListDevices") => {
                let list: Vec<Value> = st.devices.lock().unwrap().iter().map(|(i, t)| Value::Dictionary(attached(*i, t))).collect();
                let mut d = Dictionary::new();
                d.insert("DeviceList".into(), Value::Array(list));
                let _ = write_msg(&mut c, 1, d);
            }
            Some("Listen") => {
                let _ = write_msg(&mut c, 1, result(0));
                let mut sent: Vec<(u32, &'static str)> = vec![];
                while !st.stop.load(Ordering::SeqCst) {
                    let now = st.devices.lock().unwrap().clone();
                    for (i, t) in &now {
                        if !sent.contains(&(*i, t)) && write_msg(&mut c, 0, attached(*i, t)).is_err() {
                            return;
                        }
                    }
                    for (i, _) in sent.iter().filter(|x| !now.contains(x)) {
                        let mut d = Dictionary::new();
                        d.insert("MessageType".into(), "Detached".into());
                        d.insert("DeviceID".into(), u64::from(*i).into());
                        if write_msg(&mut c, 0, d).is_err() {
                            return;
                        }
                    }
                    sent = now;
                    std::thread::sleep(Duration::from_millis(20));
                }
            }
            Some("Connect") => {
                let id = uint(&req, "DeviceID").unwrap() as u32;
                let port = u16::from_be(uint(&req, "PortNumber").unwrap() as u16);
                st.connects.lock().unwrap().push((id, port));
                if !st.devices.lock().unwrap().iter().any(|(i, _)| *i == id) {
                    let _ = write_msg(&mut c, 2, result(2));
                    return;
                }
                let Ok(p) = TcpStream::connect(phone) else {
                    let _ = write_msg(&mut c, 2, result(3));
                    return;
                };
                if write_msg(&mut c, 2, result(0)).is_err() {
                    return;
                }
                let (mut c2, mut p2) = (c.try_clone().unwrap(), p.try_clone().unwrap());
                let (mut c, mut p) = (c, p);
                std::thread::spawn(move || {
                    let _ = io::copy(&mut c2, &mut p2);
                    let _ = p2.shutdown(Shutdown::Both);
                });
                let _ = io::copy(&mut p, &mut c);
                let _ = c.shutdown(Shutdown::Both);
            }
            _ => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::TcpListener;
    use std::time::Instant;

    fn dead_addr() -> SocketAddr {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        l.local_addr().unwrap()
    }

    #[test]
    fn list_devices_and_connect_framing() {
        let phone = TcpListener::bind("127.0.0.1:0").unwrap();
        let (addr, st) = fake::start(phone.local_addr().unwrap());
        *st.devices.lock().unwrap() = vec![(7, "USB"), (9, "Network")];
        let devs = list_devices(addr).unwrap();
        assert_eq!(devs, vec![Device { id: 7, connection_type: "USB".into() }, Device { id: 9, connection_type: "Network".into() }]);
        assert!(devs[0].is_usb() && !devs[1].is_usb());

        let mut t = connect_device(addr, 7, 47810).unwrap();
        let (mut p, _) = phone.accept().unwrap();
        t.write_all(b"ping").unwrap();
        let mut b = [0u8; 4];
        p.read_exact(&mut b).unwrap();
        assert_eq!(&b, b"ping");
        assert_eq!(*st.connects.lock().unwrap(), vec![(7, 47810)]);

        let e = connect_device(addr, 8, 1).unwrap_err();
        assert_eq!(e.kind(), io::ErrorKind::ConnectionRefused);
        assert!(e.to_string().contains("no such device"));
        st.stop.store(true, std::sync::atomic::Ordering::SeqCst);
    }

    #[test]
    fn port_goes_out_in_network_byte_order() {
        // 47810 = 0xBAC2 -> on the wire as integer 0xC2BA = 49850.
        assert_eq!(u64::from(47810u16.to_be()), if cfg!(target_endian = "little") { 0xC2BA } else { 0xBAC2 });
    }

    #[test]
    fn watcher_reports_only_usb_devices_and_changes() {
        let (addr, st) = fake::start(dead_addr());
        let (tx, rx) = mpsc::channel();
        let w = Watcher::spawn_with(addr, Duration::from_millis(100), move |v| {
            let _ = tx.send(v);
        });
        let wait = |want: Vec<u32>| {
            let end = Instant::now() + Duration::from_secs(5);
            loop {
                match rx.recv_timeout(Duration::from_millis(50)) {
                    Ok(v) if v == want => return,
                    _ if Instant::now() > end => panic!("never saw {want:?}"),
                    _ => {}
                }
            }
        };
        st.devices.lock().unwrap().push((3, "Network"));
        st.devices.lock().unwrap().push((4, "USB"));
        wait(vec![4]);
        st.devices.lock().unwrap().retain(|d| d.0 != 4);
        wait(vec![]);
        w.stop();
        st.stop.store(true, std::sync::atomic::Ordering::SeqCst);
    }

    #[test]
    fn absent_service_is_an_error_and_watcher_keeps_polling_quietly() {
        let addr = dead_addr();
        assert!(list_devices(addr).is_err());
        let (tx, rx) = mpsc::channel();
        let w = Watcher::spawn_with(addr, Duration::from_millis(50), move |v| {
            let _ = tx.send(v);
        });
        // Empty sets keep coming (service absent) and nothing crashes.
        for _ in 0..3 {
            assert_eq!(rx.recv_timeout(Duration::from_secs(5)).unwrap(), Vec::<u32>::new());
        }
        w.stop();
    }

    /// Needs Apple Mobile Device Service on 127.0.0.1:27015; run with `--ignored --nocapture`.
    #[test]
    #[ignore]
    fn real_service_list_devices() {
        let devs = list_devices(default_addr()).unwrap();
        println!("real service: {} device(s), types {:?}", devs.len(), devs.iter().map(|d| d.connection_type.clone()).collect::<Vec<_>>());
    }
}
