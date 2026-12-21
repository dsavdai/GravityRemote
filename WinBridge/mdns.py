"""Small IPv4 DNS-SD responder for GravityRemote."""
import socket
import struct
import threading
import time

GROUP = ("224.0.0.251", 5353)
SERVICE = "_antigravity._tcp.local"
ENUM = "_services._dns-sd._udp.local"


def name(value):
    return b"".join(label(p) for p in value.split(".")) + b"\0"


def label(value):
    data = value.encode("utf-8")
    return bytes([len(data)]) + data


def questions(packet):
    _, flags, count = struct.unpack_from("!HHH", packet)
    if flags & 0x8000 or count > 64:
        return
    offset = 12
    for _ in range(count):
        labels, resume = [], None
        for _ in range(128):
            length = packet[offset]
            if length >= 192:
                resume = resume or offset + 2
                offset = struct.unpack_from("!H", packet, offset)[0] & 0x3FFF
                continue
            offset += 1
            if not length:
                break
            if length > 63:
                return
            labels.append(packet[offset:offset+length].decode("utf-8"))
            offset += length
        else:
            return
        offset = resume or offset
        kind, cls = struct.unpack_from("!HH", packet, offset)
        offset += 4
        if cls & 0x7FFF in (1, 255):
            yield ".".join(labels).lower(), kind, bool(cls & 0x8000)


class Advertisement(threading.Thread):
    def __init__(self, host, port, addresses, version):
        super().__init__(name="mDNS", daemon=True)
        self.instance = host + "." + SERVICE
        self.host = host + "-gravityremote.local"
        self.port = port
        self.addresses = addresses
        self.version = version
        self.done = threading.Event()
        self.active = False

    def packet(self, ip, ts, ttl=120, enum=False, ident=0):
        def rr(owner, kind, data):
            return name(owner) + struct.pack("!HHIH", kind, 1 if kind == 12 else 0x8001, ttl, len(data)) + data
        txt = label("version=" + self.version()) + label("lan=" + ip)
        if ts:
            txt += label("ts=" + ts)
        records = [rr(SERVICE, 12, name(self.instance)),
                   rr(self.instance, 33, struct.pack("!HHH", 0, 0, self.port) + name(self.host)),
                   rr(self.instance, 16, txt), rr(self.host, 1, socket.inet_aton(ip))]
        if enum:
            records.append(rr(ENUM, 12, name(SERVICE)))
        return struct.pack("!6H", ident, 0x8400, 0, len(records), 0, 0) + b"".join(records)

    def run(self):
        while not self.done.is_set():
            ip, ts = self.addresses()
            if ip != "127.0.0.1":
                try:
                    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
                        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                        sock.bind(("", GROUP[1]))
                        interface = socket.inet_aton(ip)
                        sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_IF, interface)
                        sock.setsockopt(socket.IPPROTO_IP, socket.IP_MULTICAST_TTL, 255)
                        sock.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton(GROUP[0]) + interface)
                        sock.settimeout(0.5)
                        self.listen(sock, ip, ts)
                except OSError as exc:
                    print("mDNS:", exc, flush=True)
                finally:
                    self.active = False
            self.done.wait(3)

    def listen(self, sock, ip, ts):
        next_send = last_reply = 0
        while not self.done.is_set() and (ip, ts) == self.addresses():
            now = time.monotonic()
            if now >= next_send:
                sock.sendto(self.packet(ip, ts), GROUP)
                next_send = now + 60
                self.active = True
            try:
                data, peer = sock.recvfrom(9000)
                for q, kind, qu in questions(data):
                    if q not in (SERVICE, ENUM, self.instance.lower(), self.host.lower()) or kind not in (1, 12, 16, 33, 255):
                        continue
                    legacy = peer[1] != GROUP[1]
                    if now - last_reply > 0.05:
                        ident = int.from_bytes(data[:2], "big") if legacy else 0
                        sock.sendto(self.packet(ip, ts, 10 if legacy else 120, q == ENUM, ident),
                                    peer if qu or legacy else GROUP)
                        last_reply = now
                    break
            except (TimeoutError, UnicodeError, IndexError, struct.error):
                continue
        sock.sendto(self.packet(ip, ts, 0), GROUP)
