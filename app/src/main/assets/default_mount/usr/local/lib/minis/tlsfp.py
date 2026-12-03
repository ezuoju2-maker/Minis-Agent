#!/usr/bin/env python3
"""纯 Python TLS 1.3 + Chrome 风格 ClientHello，用来控制自己的 JA3 指纹。

不依赖 OpenSSL 的默认参数：GREASE、cipher 顺序、扩展顺序、分组、ALPN 全部自己排，
所以同一段代码在手机上跑，和桌面上跑，出去的是同一个指纹。

  minis-tlsfp ja3                      打印本实现的 JA3 / JA3 字符串
  minis-tlsfp get <url> [-H k:v ...]   用自建 ClientHello 发一个 GET，返回状态/头/正文
  minis-tlsfp bench <url>              对比自建握手与系统 ssl 的耗时

只做 TLS1.3 + HTTP/1.1；服务端不支持 1.3 时自动退回系统 ssl（并提示指纹已变）。
证书不校验（等价 curl -k），这是侦察工具，不是浏览器。
"""
import gzip
import hashlib
import hmac
import json
import os
import re
import socket
import ssl
import struct
import sys
import time
import urllib.parse
import zlib

P25519 = 2 ** 255 - 19


# ---------------------------------------------------------------- X25519
def x25519(scalar, u):
    k = bytearray(scalar)
    k[0] &= 248
    k[31] &= 127
    k[31] |= 64
    n = int.from_bytes(k, "little")
    x1 = int.from_bytes(u, "little") % P25519
    x2, z2, x3, z3 = 1, 0, x1, 1
    swap = 0
    for t in range(254, -1, -1):
        kt = (n >> t) & 1
        swap ^= kt
        if swap:
            x2, x3 = x3, x2
            z2, z3 = z3, z2
        swap = kt
        a = (x2 + z2) % P25519
        aa = a * a % P25519
        b = (x2 - z2) % P25519
        bb = b * b % P25519
        e = (aa - bb) % P25519
        c = (x3 + z3) % P25519
        d = (x3 - z3) % P25519
        da = d * a % P25519
        cb = c * b % P25519
        x3 = (da + cb) % P25519
        x3 = x3 * x3 % P25519
        z3 = (da - cb) % P25519
        z3 = z3 * z3 % P25519
        z3 = z3 * x1 % P25519
        x2 = aa * bb % P25519
        z2 = e * (aa + 121665 * e) % P25519
    if swap:
        x2, x3 = x3, x2
        z2, z3 = z3, z2
    return (x2 * pow(z2, P25519 - 2, P25519) % P25519).to_bytes(32, "little")


BASE = b"\x09" + b"\x00" * 31


def x25519_base(k):
    return x25519(k, BASE)


# ---------------------------------------------------------------- AES-128 + GCM
def _aes_tables():
    """用本原元 3（x+1）建 log/exp 表，再算 S 盒；避免手抄 256 项抄错。"""
    def xt(a):
        a <<= 1
        return (a ^ 0x1B) & 0xFF if a & 0x100 else a

    exp = [0] * 512
    log = [0] * 256
    x = 1
    for i in range(255):
        exp[i] = x
        log[x] = i
        x ^= xt(x)          # 乘 3
    sbox = [0] * 256
    sbox[0] = 0x63
    for i in range(2, 256):
        inv = exp[(255 - log[i]) % 255]
        s = inv
        b = inv
        for _ in range(4):
            b = ((b << 1) | (b >> 7)) & 0xFF
            s ^= b
        sbox[i] = s ^ 0x63
    sbox[1] = 0x7C
    return sbox, exp, log


SBOX, EXP, LOG = _aes_tables()
RCON = [0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1B, 0x36]


def _xtime(a):
    a <<= 1
    if a & 0x100:
        a = (a ^ 0x1B) & 0xFF
    return a


def _expand_key(key):
    w = [list(key[i:i + 4]) for i in range(0, 16, 4)]
    for i in range(4, 44):
        t = list(w[i - 1])
        if i % 4 == 0:
            t = t[1:] + t[:1]
            t = [SBOX[b] for b in t]
            t[0] ^= RCON[i // 4 - 1]
        w.append([w[i - 4][j] ^ t[j] for j in range(4)])
    return w


def _encrypt_block(w, block):
    s = [block[i] ^ w[i // 4][i % 4] for i in range(16)]
    for rnd in range(1, 11):
        s = [SBOX[b] for b in s]
        # ShiftRows
        s = [s[0], s[5], s[10], s[15], s[4], s[9], s[14], s[3],
             s[8], s[13], s[2], s[7], s[12], s[1], s[6], s[11]]
        if rnd != 10:
            ns = []
            for c in range(4):
                a0, a1, a2, a3 = s[4 * c:4 * c + 4]
                t = a0 ^ a1 ^ a2 ^ a3
                ns += [a0 ^ t ^ _xtime(a0 ^ a1),
                       a1 ^ t ^ _xtime(a1 ^ a2),
                       a2 ^ t ^ _xtime(a2 ^ a3),
                       a3 ^ t ^ _xtime(a3 ^ a0)]
            s = ns
        s = [s[i] ^ w[rnd * 4 + i // 4][i % 4] for i in range(16)]
    return bytes(s)


def _gmul(x, y):
    z = 0
    v = y
    for i in range(128):
        if (x >> (127 - i)) & 1:
            z ^= v
        if v & 1:
            v = (v >> 1) ^ 0xE1000000000000000000000000000000
        else:
            v >>= 1
    return z


def _ghash(h, aad, ct):
    y = 0
    for chunk in (aad, ct):
        for i in range(0, len(chunk), 16):
            blk = chunk[i:i + 16].ljust(16, b"\x00")
            y = _gmul(y ^ int.from_bytes(blk, "big"), h)
    lens = struct.pack(">QQ", len(aad) * 8, len(ct) * 8)
    y = _gmul(y ^ int.from_bytes(lens, "big"), h)
    return y.to_bytes(16, "big")


class AESGCM:
    def __init__(self, key):
        self.w = _expand_key(key)
        self.h = int.from_bytes(_encrypt_block(self.w, b"\x00" * 16), "big")

    def _ctr(self, nonce, data):
        out = bytearray()
        # GCM 的数据块从 J0+1 开始，即计数器 = nonce||0x00000002（||1 只用于 tag 掩码）
        ctr = int.from_bytes(nonce + b"\x00\x00\x00\x02", "big")
        for i in range(0, len(data), 16):
            ks = _encrypt_block(self.w, ctr.to_bytes(16, "big"))
            blk = data[i:i + 16]
            out += bytes(a ^ b for a, b in zip(blk, ks))
            ctr = (ctr & ~0xFFFFFFFF) | ((ctr + 1) & 0xFFFFFFFF)
        return bytes(out)

    def seal(self, nonce, plaintext, aad):
        ct = self._ctr(nonce, plaintext)
        tag = _ghash(self.h, aad, ct)
        s = _encrypt_block(self.w, nonce + b"\x00\x00\x00\x01")
        return ct + bytes(a ^ b for a, b in zip(tag, s))

    def open(self, nonce, data, aad):
        ct, tag = data[:-16], data[-16:]
        want = _ghash(self.h, aad, ct)
        s = _encrypt_block(self.w, nonce + b"\x00\x00\x00\x01")
        if not hmac.compare_digest(bytes(a ^ b for a, b in zip(want, s)), tag):
            raise ValueError("bad tag")
        return self._ctr(nonce, ct)


# ---------------------------------------------------------------- HKDF
def hkdf_extract(salt, ikm):
    return hmac.new(salt, ikm, hashlib.sha256).digest()


def hkdf_expand(prk, info, length):
    out, t, i = b"", b"", 1
    while len(out) < length:
        t = hmac.new(prk, t + info + bytes([i]), hashlib.sha256).digest()
        out += t
        i += 1
    return out[:length]


def traffic_keys(secret, key_len=16, iv_len=12):
    """TLS 1.3 的 traffic secret 不是密钥本身：key/iv 要用 label 再展开一次。"""
    return (expand_label(secret, "key", b"", key_len),
            expand_label(secret, "iv", b"", iv_len))


def expand_label(secret, label, context, length):
    full = b"tls13 " + label.encode()
    info = struct.pack(">H", length) + bytes([len(full)]) + full
    info += bytes([len(context)]) + context
    return hkdf_expand(secret, info, length)


# ---------------------------------------------------------------- ClientHello
GREASE = [0x0a0a, 0x1a1a, 0x2a2a, 0x3a3a, 0x4a4a, 0x5a5a, 0x6a6a, 0x7a7a,
          0x8a8a, 0x9a9a, 0xaaaa, 0xbaba, 0xcaca, 0xdada, 0xeaea, 0xfafa]

CHROME_CIPHERS = [0x1301, 0x1302, 0x1303, 0xC02B, 0xC02F, 0xC02C, 0xC030,
                  0xCCA9, 0xCCA8, 0xC013, 0xC014, 0x009C, 0x009D, 0x002F, 0x0035]
CHROME_GROUPS = [29, 23, 24]
SIG_ALGS = [0x0403, 0x0804, 0x0401, 0x0503, 0x0805, 0x0501, 0x0806, 0x0601]


def _ext(t, body):
    return struct.pack(">HH", t, len(body)) + body


def build_client_hello(sni, alpn=("http/1.1",), grease=True):
    g = GREASE[int.from_bytes(os.urandom(1), "big") % len(GREASE)] if grease else None
    priv = os.urandom(32)
    pub = x25519_base(priv)
    exts = []
    if g:
        exts.append(_ext(g, b""))
    name = sni.encode()
    exts.append(_ext(0, struct.pack(">H", len(name) + 3) + b"\x00" + struct.pack(">H", len(name)) + name))
    exts.append(_ext(23, b""))
    exts.append(_ext(65281, b"\x00"))
    groups = ([g] if g else []) + CHROME_GROUPS
    exts.append(_ext(10, struct.pack(">H", len(groups) * 2) + b"".join(struct.pack(">H", x) for x in groups)))
    exts.append(_ext(11, b"\x01\x00"))
    exts.append(_ext(35, b""))
    alpns = b"".join(bytes([len(a)]) + a.encode() for a in alpn)
    exts.append(_ext(16, struct.pack(">H", len(alpns)) + alpns))
    exts.append(_ext(5, b"\x01\x00\x00\x00\x00"))
    exts.append(_ext(13, struct.pack(">H", len(SIG_ALGS) * 2) + b"".join(struct.pack(">H", s) for s in SIG_ALGS)))
    exts.append(_ext(18, b""))
    ks = [struct.pack(">HH", 29, 32) + pub]
    exts.append(_ext(51, struct.pack(">H", sum(len(k) for k in ks)) + b"".join(ks)))
    exts.append(_ext(45, b"\x01\x01"))
    vers = ([g] if g else []) + [0x0304, 0x0303]
    exts.append(_ext(43, bytes([len(vers) * 2]) + b"".join(struct.pack(">H", v) for v in vers)))
    exts.append(_ext(27, b"\x02\x00\x02"))
    # 把 ClientHello 补到 512 字节附近，和浏览器的包长同量级
    body = b"\x03\x03" + os.urandom(32) + b"\x20" + os.urandom(32)
    ciphers = ([g] if g else []) + CHROME_CIPHERS
    body += struct.pack(">H", len(ciphers) * 2) + b"".join(struct.pack(">H", c) for c in ciphers)
    body += b"\x01\x00"
    ext = b"".join(exts)
    padlen = max(0, 512 - (len(body) + len(ext) + 4) - 4)
    if padlen > 4:
        ext += _ext(21, b"\x00" * (padlen - 4))
    body += struct.pack(">H", len(ext)) + ext
    hs = b"\x01" + struct.pack(">I", len(body))[1:] + body
    rec = b"\x16\x03\x01" + struct.pack(">H", len(hs)) + hs
    return rec, hs, priv, g


def ja3_string():
    ciphers = ",".join(str(c) for c in CHROME_CIPHERS)
    exts = "0-23-65281-10-11-35-16-5-13-18-51-45-43-27"
    groups = ",".join(str(g) for g in CHROME_GROUPS)
    return "771,%s,%s,%s,0" % (ciphers, exts, groups)


def ja3():
    s = ja3_string()
    return s, hashlib.md5(s.encode()).hexdigest()


# ---------------------------------------------------------------- TLS 1.3
class TLSError(Exception):
    pass


class TLS13:
    def __init__(self, host, port=443, timeout=12, alpn=("http/1.1",)):
        self.host, self.port, self.timeout = host, port, timeout
        self.sock = socket.create_connection((host, port), timeout=timeout)
        self.sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.rec, self.ch, self.priv, self.grease = build_client_hello(host, alpn)
        self.transcript = self.ch
        self.seq_c = 0
        self.seq_s = 0
        self._finished_seen = False
        self.buf = b""
        self.rbuf = bytearray()
        self.app = None
        self.alpn = "http/1.1"
        self.handshake()

    # ---- record helpers
    def _send_record(self, ctype, payload):
        self.sock.sendall(bytes([ctype, 3, 3]) + struct.pack(">H", len(payload)) + payload)

    def _read_record(self, timeout=None):
        if timeout:
            self.sock.settimeout(timeout)
        hdr = self._recv_exact(5)
        t, _, ln = hdr[0], hdr[1], struct.unpack(">H", hdr[3:5])[0]
        return t, self._recv_exact(ln)

    def _recv_exact(self, n):
        out = b""
        while len(out) < n:
            try:
                b = self.sock.recv(n - len(out))
            except socket.timeout:
                raise TLSError("timeout")
            if not b:
                raise TLSError("closed")
            out += b
        return out

    def _nonce(self, iv, seq):
        pad = b"\x00" * (12 - 8) + seq.to_bytes(8, "big")
        return bytes(a ^ b for a, b in zip(iv, pad))

    def _enc(self, key, iv, seq, data, inner=23):
        aead = AESGCM(key)
        plain = data + bytes([inner])
        hdr = b"\x17\x03\x03" + struct.pack(">H", len(plain) + 16)
        rec = aead.seal(self._nonce(iv, seq), plain, hdr)
        return hdr + rec

    def _dec(self, key, iv, seq, payload):
        aead = AESGCM(key)
        hdr = b"\x17\x03\x03" + struct.pack(">H", len(payload))
        plain = aead.open(self._nonce(iv, seq), payload, hdr)
        return plain[:-1], plain[-1]

    def handshake(self):
        self._send_record(22, self.ch)
        server_hello = None
        while server_hello is None:
            t, payload = self._read_record()
            if t == 22:
                server_hello = payload
            elif t == 21:
                raise TLSError("alert from server")
        # 解析 ServerHello
        if server_hello[0] != 2:
            raise TLSError("not ServerHello")
        body = server_hello[4:]
        if body[0:2] != b"\x03\x03":
            raise TLSError("bad version")
        sid_len = body[34]
        p = 35 + sid_len
        self.cipher = struct.unpack(">H", body[p:p + 2])[0]
        p += 2
        if self.cipher != 0x1301:
            raise TLSError("cipher %04x unsupported" % self.cipher)
        p += 1
        ext_len = struct.unpack(">H", body[p:p + 2])[0]
        p += 2
        end = p + ext_len
        server_pub = None
        while p < end:
            et, el = struct.unpack(">HH", body[p:p + 4])
            ed = body[p + 4:p + 4 + el]
            if et == 51 and ed[0:2] == b"\x00\x1d":
                server_pub = ed[4:36]
            p += 4 + el
        if not server_pub:
            raise TLSError("no x25519 share")
        self.transcript += server_hello
        shared = x25519(self.priv, server_pub)
        zeros = b"\x00" * 32
        early = hkdf_extract(zeros, zeros)
        derived = expand_label(early, "derived", hashlib.sha256(b"").digest(), 32)
        hs = hkdf_extract(derived, shared)
        thash = hashlib.sha256(self.transcript).digest()
        self.c_hs = expand_label(hs, "c hs traffic", thash, 32)
        self.s_hs = expand_label(hs, "s hs traffic", thash, 32)
        self.c_hs_keys = traffic_keys(self.c_hs)
        self.s_hs_keys = traffic_keys(self.s_hs)
        # 读加密的握手消息
        self._read_hs(True)
        # 客户端 Finished（用「到 server Finished 为止」的 transcript）
        thash = hashlib.sha256(self.transcript).digest()
        thash_sf = thash
        fk = expand_label(self.c_hs, "finished", b"", 32)
        verify = hmac.new(fk, thash, hashlib.sha256).digest()
        fin_hs = b"\x14" + struct.pack(">I", len(verify))[1:] + verify
        self.transcript += fin_hs
        self.sock.sendall(bytes([20, 3, 3, 0, 1, 1]))
        rec = self._enc(*self.c_hs_keys, self.seq_c, fin_hs, 22)
        self.seq_c += 1
        self.sock.sendall(rec)
        # 换 epoch：序列号从 0 重新计数（否则应用数据必然 bad tag）
        self.seq_c = 0
        self.seq_s = 0
        # 应用密钥
        derived2 = expand_label(hs, "derived", hashlib.sha256(b"").digest(), 32)
        master = hkdf_extract(derived2, zeros)
        # 应用密钥的上下文是 ClientHello..server Finished，不含客户端 Finished
        self.c_ap = expand_label(master, "c ap traffic", thash_sf, 32)
        self.s_ap = expand_label(master, "s ap traffic", thash_sf, 32)
        self.c_ap_keys = traffic_keys(self.c_ap)
        self.s_ap_keys = traffic_keys(self.s_ap)

    def _read_hs(self, pre_finished=True):
        """读服务端握手直到其 Finished（包含 EncryptedExtensions/Cert/CertVerify）。"""
        pending = b""
        while not self._finished_seen:
            t, payload = self._read_record()
            if t == 20:
                continue
            if t == 21:
                raise TLSError("alert during handshake")
            if t != 23:
                continue
            data, _ = self._dec(*self.s_hs_keys, self.seq_s, payload)
            self.seq_s += 1
            msgs = pending + data
            while len(msgs) >= 4:
                ln = int.from_bytes(msgs[1:4], "big")
                if len(msgs) < 4 + ln:
                    break
                msg, msgs = msgs[:4 + ln], msgs[4 + ln:]
                self.transcript += msg
                if msg[0] == 8 and len(msg) > 6:
                    p2 = 6
                    elen = int.from_bytes(msg[4:6], "big")
                    end2 = min(len(msg), p2 + elen)
                    while p2 + 4 <= end2:
                        et = int.from_bytes(msg[p2:p2 + 2], "big")
                        ln2 = int.from_bytes(msg[p2 + 2:p2 + 4], "big")
                        body2 = msg[p2 + 4:p2 + 4 + ln2]
                        if et == 16 and len(body2) >= 3:
                            n2 = body2[2]
                            self.alpn = body2[3:3 + n2].decode("ascii", "replace")
                        p2 += 4 + ln2
                if msg[0] == 20:
                    self._finished_seen = True
            pending = msgs

    def send(self, data):
        rec = self._enc(*self.c_ap_keys, self.seq_c, data)
        self.seq_c += 1
        self.sock.sendall(rec)

    def recv(self, timeout=None):
        if timeout:
            self.sock.settimeout(timeout)
        while True:
            try:
                t, payload = self._read_record()
            except (TLSError, OSError):
                return b""
            if t in (20, 21):
                continue
            if t != 23:
                continue
            data, itype = self._dec(*self.s_ap_keys, self.seq_s, payload)
            self.seq_s += 1
            if itype != 23:
                continue  # NewSessionTicket / KeyUpdate 之类，跳过
            return data

    def recv_bytes(self, n, timeout=None):
        while len(self.rbuf) < n:
            chunk = self.recv(timeout)
            if not chunk:
                break
            self.rbuf += chunk
        out = bytes(self.rbuf[:n])
        self.rbuf = self.rbuf[n:]
        return out

    def close(self):
        try:
            self.sock.close()
        except Exception:
            pass


# ---------------------------------------------------------------- HTTP/1.1
def _decode_body(body, headers):
    enc = (headers.get("content-encoding") or "").lower()
    if "gzip" in enc:
        try:
            return gzip.decompress(body)
        except Exception:
            return body
    if "deflate" in enc:
        try:
            return zlib.decompress(body, -15)
        except Exception:
            try:
                return zlib.decompress(body)
            except Exception:
                return body
    return body


def _dechunk(body):
    out, p = b"", 0
    while True:
        e = body.find(b"\r\n", p)
        if e < 0:
            break
        try:
            ln = int(body[p:e].split(b";")[0], 16)
        except ValueError:
            break
        if ln == 0:
            break
        out += body[e + 2:e + 2 + ln]
        p = e + 2 + ln + 2
    return out


def http_get(url, headers=None, timeout=15, profile_headers=None):
    up = urllib.parse.urlsplit(url)
    host = up.hostname
    port = up.port or (443 if up.scheme == "https" else 80)
    path = up.path or "/"
    if up.query:
        path += "?" + up.query
    if up.scheme != "https":
        raise TLSError("only https")
    t0 = time.time()
    tls = TLS13(host, port, timeout)
    hs_ms = int((time.time() - t0) * 1000)
    hdrs = [("Host", host)]
    base = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                          "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36",
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,*/*;q=0.8",
            "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.8",
            "Accept-Encoding": "gzip, deflate",
            "Connection": "close"}
    base.update(profile_headers or {})
    base.update(headers or {})
    for k, v in base.items():
        if k.lower() == "host":
            continue
        hdrs.append((k, v))
    req = "GET %s HTTP/1.1\r\n" % path + "".join("%s: %s\r\n" % (k, v) for k, v in hdrs) + "\r\n"
    tls.send(req.encode())
    raw = b""
    while True:
        b = tls.recv(timeout=timeout)
        if not b:
            break
        raw += b
    tls.close()
    if not raw:
        raise TLSError("empty response")
    head, _, body = raw.partition(b"\r\n\r\n")
    lines = head.decode("iso-8859-1").split("\r\n")
    status = 0
    m = re.match(r"HTTP/1\.[01] (\d{3})", lines[0] or "")
    if m:
        status = int(m.group(1))
    resp_headers = {}
    for line in lines[1:]:
        if ":" in line:
            k, v = line.split(":", 1)
            resp_headers[k.strip().lower()] = v.strip()
    if resp_headers.get("transfer-encoding", "").lower() == "chunked":
        body = _dechunk(body)
    body = _decode_body(body, resp_headers)
    return {"status": status, "headers": resp_headers, "body": body,
            "tls": {"version": "TLS1.3", "cipher": "TLS_AES_128_GCM_SHA256",
                    "ja3": ja3()[1], "handshake_ms": hs_ms, "port": port}}


def ssl_get(url, headers=None, timeout=15):
    up = urllib.parse.urlsplit(url)
    host = up.hostname
    port = up.port or 443
    ctx = ssl.create_default_context()
    ctx.check_hostname = False
    ctx.verify_mode = ssl.CERT_NONE
    ctx.set_alpn_protocols(["http/1.1"])
    try:
        ctx.set_ciphers("ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:"
                        "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384")
    except ssl.SSLError:
        pass
    raw_sock = socket.create_connection((host, port), timeout=timeout)
    s = ctx.wrap_socket(raw_sock, server_hostname=host)
    path = up.path or "/"
    if up.query:
        path += "?" + up.query
    req = ("GET %s HTTP/1.1\r\nHost: %s\r\n" % (path, host))
    for k, v in (headers or {}).items():
        req += "%s: %s\r\n" % (k, v)
    req += "Connection: close\r\nAccept-Encoding: identity\r\n\r\n"
    s.sendall(req.encode())
    raw = b""
    while True:
        try:
            b = s.recv(65536)
        except Exception:
            break
        if not b:
            break
        raw += b
    ver = s.version()
    s.close()
    head, _, body = raw.partition(b"\r\n\r\n")
    lines = head.decode("iso-8859-1").split("\r\n")
    m = re.match(r"HTTP/1\.[01] (\d{3})", lines[0] or "")
    hs = {}
    for line in lines[1:]:
        if ":" in line:
            k, v = line.split(":", 1)
            hs[k.strip().lower()] = v.strip()
    if hs.get("transfer-encoding", "").lower() == "chunked":
        body = _dechunk(body)
    return {"status": int(m.group(1)) if m else 0, "headers": hs,
            "body": _decode_body(body, hs), "tls": {"version": ver, "ja3": "stdlib(不可控)"}}


def fetch(url, headers=None, prefer_custom=True, timeout=15, profile_headers=None):
    """先自建指纹，失败再退回系统 ssl；返回里 tls.note 说明走了哪条路。"""
    if prefer_custom:
        try:
            return http_get(url, headers, timeout, profile_headers)
        except Exception as e:
            r = ssl_get(url, headers, timeout)
            r["tls"]["note"] = "自建握手失败(%s)，已退回系统 ssl，指纹不再是 Chrome" % type(e).__name__
            return r
    r = ssl_get(url, headers, timeout)
    r["tls"]["note"] = "系统 ssl"
    return r


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return
    if args[0] == "ja3":
        s, h = ja3()
        print("JA3 字符串: " + s)
        print("JA3 指纹  : " + h)
        print("说明: 本实现固定 cipher/扩展/分组顺序，GREASE 每次随机（不影响 JA3 的 md5）。")
        return
    if args[0] in ("get", "bench"):
        url = args[1] if len(args) > 1 else ""
        if not url:
            print("用法: minis-tlsfp get <url>")
            return
        hdrs = {}
        i = 2
        while i < len(args):
            if args[i] == "-H" and i + 1 < len(args):
                k, _, v = args[i + 1].partition(":")
                hdrs[k.strip()] = v.strip()
                i += 2
            else:
                i += 1
        if args[0] == "bench":
            t0 = time.time()
            r1 = http_get(url, hdrs)
            t1 = time.time() - t0
            t0 = time.time()
            r2 = ssl_get(url, hdrs)
            t2 = time.time() - t0
            print("自建指纹: %s  %dms  JA3 %s" % (r1["status"], int(t1 * 1000), r1["tls"]["ja3"]))
            print("系统 ssl: %s  %dms" % (r2["status"], int(t2 * 1000)))
            return
        r = fetch(url, hdrs)
        print("状态 %s  TLS %s  JA3 %s  握手 %sms" % (
            r["status"], r["tls"].get("version"), r["tls"].get("ja3"), r["tls"].get("handshake_ms", "-")))
        for k in ("content-type", "content-length", "server"):
            if k in r["headers"]:
                print("%s: %s" % (k, r["headers"][k]))
        print("")
        sys.stdout.write(r["body"][:4000].decode("utf-8", "replace"))


if __name__ == "__main__":
    main()
