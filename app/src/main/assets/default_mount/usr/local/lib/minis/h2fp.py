#!/usr/bin/env python3
"""HTTP/2 指纹客户端：ALPN 协商 h2，SETTINGS / WINDOW_UPDATE / 优先级帧按 Chrome 的值发，
请求头用 HPACK 编码（不做 Huffman，合法且更接近真实浏览器体积），响应头完整解码。

  minis-h2 get <url> [-H k:v ...] [--json]
  minis-h2 fp                     打印本实现的 HTTP/2 指纹参数

配合 tlsfp 使用：TLS 层 ClientHello 自控（JA3），HTTP 层帧参数自控（Akamai 指纹），
两层都不是系统默认值。
"""
import base64
import gzip
import json
import struct
import sys
import urllib.parse
import zlib
import os

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import tlsfp  # noqa: E402

_BLOB = ("eNqVVV2vo0YM/StVnictw3yy71UfW6l9W+0DIpMbtAlEQO7HVv3vtRnbQLiqVIXAmWOP7Tkehr8PzeHL16ijVdHE6HxUpY/WOFt6QUHQYq0YmUKQFlQq7UMIurJKF8EEq2O5+BlBK/My2QmSEoyUYKQEIyVYCW0lii2X0KWQktlaQZLOSjor6ayks5LOSToH6QrIoz3egrJFVSgQE0KCBecWcx064g0CYJACq8AYUBYgqyCCAox1KNQaplUKZAU9K+S1MmXwFu6YQEOocs7iFShZwWVV5VTlVRVUFVVVgcdcFXrC38AfhXbwx0ID/LEg8NPgp8FPg58GPw2yOMRQjDOYJChXwg4oEcMkbyIUZueKnDIKmgUDrwAHBb2BpkAK1GOWQ0FDQAGAGDwqkB0KVKC5Bjk0igdKaZBCgxYY1KNAdk6kMeeiOi7FRucwaGVLF2ms6VkSX+WnJz+vaWczX+ZxKOhJ9sC8oaflPeyIcEx4BoFC8hQxRCICPXlc5SdoWBZVQJ1yAHr7YMl5TCkj1RQNB+ZFeAoQaPGGeK6IEvJrjTty9meeE1M8EGNOUBZcGRtInUgriTHbS/IrqWJQL4+5Yp5P0lSkdsXdsmTnp6OnJz/qZqAFsYKw3X2A7RvhZSBgKKLLO5WUYKkrSoDb1jg8IWSiZeAYQP+MLXXweG4REmNgiTRHMjmjpaVLaVEmLwEDGyuhIgdk7TgQp4T3h4Aca9Bons6BAr7shFhdz6FZnEChqe9R05h5lpfaEEl+2Hi0VsvAcWjLQMql3sOqiTBSGItuWXQ8Asi2eFlBi9ULkkPZLX5RkMihRQ482QhJfr98Fsw3dbjC1w/6iAdx/OyyeBBnLGB//YcJLkw5X3CCwR6BExALm6kZogf+3Pzzm19AFyRxcpHnh//xizkCSFzNd4uhchr+59TozNjP2BHiH3ZeYwSdxcpfsIJByR+0fF9flu92+ehtHPRubvbUq+DiaZixq4nZpHnWOtS+vAz8fBWozGJyzOdPcZgBfhRnN73lA9egeUpka5jz2vkuVa2Ld/OVNfFcT9imlivuGPj2F7B9R9i+Xw9f6sd06Yd2+jiow+GbAuaWgDnB8Ldf/3pi/vj9T6Lu9XQB4pftqO1O6f3ny3S7Zn5sLumWwHKZpvsn1EjcVE+PETj4huwYu2P8E2N2PnYXx+58HPnUTZPu07G51MOYJlaB2NQ1/antXoB++dHe1U+ndL7WU1r7XOvu5VG/pKepA9Bp3JLr0Tgem76bhv56rK/X/u0IXXhpO3FZBUSzDHK/ftRT24tzU4OqHE5IGKZuOp7a8d6P7cafTKvlbfjnJQmfupe501u2b+rPos8KPJPTx33F9d9bGZ1QV8JpqqWo9H5PzbQatcOi63nob4wv/Shu7fl4q6fmsh7DUs9tOh3HtmvSytD1Xdp5b4qH8aP7fP61HicJLWTbfRf8pM6tfj+e++GtHk6yivvQv38csbUgUdushFgsu6ZvKhzSOQ1pWA1BpMsynAaIcp4WjzENr+sRvAGbbozT0DbQLsgC22eYjmNqHutzYrZA0t0mekDoI2yeTprxWg8y7bWtGb69ve3X/O2ffwF9316p")

_data = None


def _tables():
    global _data
    if _data is None:
        d = json.loads(zlib.decompress(base64.b64decode(_BLOB)).decode())
        codes = d["c"]
        lens = d["l"]
        dec = {}
        for sym, (code, ln) in enumerate(zip(codes, lens)):
            dec[(ln, code)] = sym
        _data = {"static": [tuple(x) for x in d["s"]], "dec": dec}
    return _data


# ---------------------------------------------------------------- HPACK
class HPack:
    def __init__(self):
        t = _tables()
        self.static = t["static"]
        self.dynamic = []
        self.dsize = 0
        self.dmax = 4096
        self.dec = t["dec"]

    # ---- 编码
    @staticmethod
    def _int(n, prefix_bits, first=0):
        limit = (1 << prefix_bits) - 1
        if n < limit:
            return bytes([first | n])
        out = bytearray([first | limit])
        n -= limit
        while n >= 128:
            out.append((n & 0x7F) | 0x80)
            n >>= 7
        out.append(n)
        return bytes(out)

    @classmethod
    def _str(cls, s):
        b = s.encode() if isinstance(s, str) else s
        return cls._int(len(b), 7, 0) + b

    def encode(self, headers):
        out = bytearray()
        for name, value in headers:
            idx = None
            for i, (n, v) in enumerate(self.static, 1):
                if n == name and v == value:
                    idx = i
                    break
            if idx:
                out += self._int(idx, 7, 0x80)
                continue
            nidx = None
            for i, (n, v) in enumerate(self.static, 1):
                if n == name:
                    nidx = i
                    break
            if nidx:
                out += self._int(nidx, 6, 0x40) + self._str(value)
            else:
                out += b"\x40" + self._str(name) + self._str(value)
        return bytes(out)

    # ---- 解码
    def _dec_int(self, buf, pos, prefix_bits):
        limit = (1 << prefix_bits) - 1
        n = buf[pos] & limit
        pos += 1
        if n < limit:
            return n, pos
        m = 0
        while True:
            b = buf[pos]
            pos += 1
            n += (b & 0x7F) << m
            m += 7
            if not (b & 0x80):
                return n, pos

    def _dec_str(self, buf, pos):
        huff = bool(buf[pos] & 0x80)
        ln, pos = self._dec_int(buf, pos, 7)
        raw = buf[pos:pos + ln]
        pos += ln
        if huff:
            return self._huff(raw), pos
        return raw.decode("utf-8", "replace"), pos

    def _huff(self, data):
        out = bytearray()
        cur = 0
        bits = 0
        for byte in data:
            cur = (cur << 8) | byte
            bits += 8
            while bits >= 5:
                found = False
                for ln in range(5, min(bits, 30) + 1):
                    code = (cur >> (bits - ln)) & ((1 << ln) - 1)
                    sym = self.dec.get((ln, code))
                    if sym is not None:
                        if sym == 256:
                            return out.decode("utf-8", "replace")
                        out.append(sym)
                        bits -= ln
                        cur &= (1 << bits) - 1 if bits else 0
                        found = True
                        break
                if not found:
                    break
        return out.decode("utf-8", "replace")

    def _add_dyn(self, name, value):
        self.dynamic.insert(0, (name, value))
        self.dsize += len(name) + len(value) + 32
        while self.dsize > self.dmax and self.dynamic:
            n, v = self.dynamic.pop()
            self.dsize -= len(n) + len(v) + 32

    def decode(self, buf):
        out = []
        pos = 0
        while pos < len(buf):
            b = buf[pos]
            if b & 0x80:  # indexed
                idx, pos = self._dec_int(buf, pos, 7)
                out.append(self._get(idx))
            elif b & 0x40:  # literal with incremental indexing
                idx, pos = self._dec_int(buf, pos, 6)
                if idx:
                    name = self._get(idx)[0]
                else:
                    name, pos = self._dec_str(buf, pos)
                value, pos = self._dec_str(buf, pos)
                self._add_dyn(name, value)
                out.append((name, value))
            elif b & 0x20:  # table size update
                _, pos = self._dec_int(buf, pos, 5)
            else:  # literal without indexing / never indexed
                idx, pos = self._dec_int(buf, pos, 4)
                if idx:
                    name = self._get(idx)[0]
                else:
                    name, pos = self._dec_str(buf, pos)
                value, pos = self._dec_str(buf, pos)
                out.append((name, value))
        return out

    def _get(self, idx):
        if idx == 0:
            return ("", "")
        if idx <= len(self.static):
            return self.static[idx - 1]
        j = idx - len(self.static) - 1
        if 0 <= j < len(self.dynamic):
            return self.dynamic[j]
        return ("", "")


# ---------------------------------------------------------------- 帧
PREFACE = b"PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n"
CHROME_SETTINGS = [(1, 65536), (2, 0), (4, 6291456), (6, 262144)]


def frame(ftype, flags, sid, payload=b""):
    return struct.pack(">I", len(payload))[1:] + bytes([ftype, flags]) + struct.pack(">I", sid & 0x7FFFFFFF) + payload


def settings_frame(pairs):
    return frame(4, 0, 0, b"".join(struct.pack(">HI", k, v) for k, v in pairs))


def chrome_headers():
    return [
        (":method", "GET"),
        (":authority", None),  # 运行时填
        (":scheme", "https"),
        (":path", "/"),
        ("sec-ch-ua", '"Chromium";v="141", "Google Chrome";v="141", "Not?A_Brand";v="24"'),
        ("sec-ch-ua-mobile", "?0"),
        ("sec-ch-ua-platform", '"Windows"'),
        ("upgrade-insecure-requests", "1"),
        ("user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
                       "Chrome/141.0.0.0 Safari/537.36"),
        ("accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"),
        ("sec-fetch-site", "none"),
        ("sec-fetch-mode", "navigate"),
        ("sec-fetch-user", "?1"),
        ("sec-fetch-dest", "document"),
        ("accept-encoding", "gzip, deflate"),
        ("accept-language", "zh-CN,zh;q=0.9"),
    ]


def http2_get(url, extra_headers=None, timeout=20, profile="chrome"):
    up = urllib.parse.urlsplit(url)
    if up.scheme != "https":
        raise ValueError("h2 只走 https")
    host = up.hostname
    port = up.port or 443
    path = up.path or "/"
    if up.query:
        path += "?" + up.query
    tls = tlsfp.TLS13(host, port, timeout, alpn=("h2",))
    if getattr(tls, "alpn", "h2") != "h2":
        tls.close()
        raise RuntimeError("服务端没选 h2")
    hp = HPack()
    ov = {k.lower(): v for k, v in (extra_headers or {}).items()}
    hdrs = []
    for k, v in chrome_headers():
        if k == ":authority":
            v = host
        elif k == ":path":
            v = path
        if k in ov:
            v = ov.pop(k)
        hdrs.append((k, v))
    for k, v in ov.items():
        if k in ("host", "connection", "accept-encoding"):
            continue
        hdrs.append((k, v))
    block = hp.encode(hdrs)
    out = bytearray(PREFACE)
    out += settings_frame(CHROME_SETTINGS)
    out += frame(8, 0, 0, struct.pack(">I", 15663105))  # WINDOW_UPDATE conn
    prio = struct.pack(">I", 0x80000000) + bytes([255])  # dep=0,E=1,weight=256
    out += frame(1, 0x25, 1, prio + block)  # END_STREAM|END_HEADERS|PRIORITY
    tls.send(bytes(out))

    status = 0
    headers = {}
    body = bytearray()
    done = False
    while not done:
        hdr = tls.recv_bytes(9, timeout)
        if not hdr:
            break
        ln = int.from_bytes(hdr[0:3], "big")
        ftype, flags = hdr[3], hdr[4]
        sid = int.from_bytes(hdr[5:9], "big") & 0x7FFFFFFF
        payload = tls.recv_bytes(ln, timeout) if ln else b""
        if ftype == 4:  # SETTINGS
            if not flags & 1:
                tls.send(frame(4, 1, 0))
        elif ftype == 6:  # PING
            tls.send(frame(6, 1, 0, payload))
        elif ftype in (1, 9):  # HEADERS / CONTINUATION
            frag = payload
            if ftype == 1 and flags & 0x08:  # PADDED
                pad = frag[0]
                frag = frag[1:len(frag) - pad]
            if ftype == 1 and flags & 0x20:  # PRIORITY
                frag = frag[5:]
            for k, v in hp.decode(frag):
                if k == ":status":
                    status = int(v or 0)
                elif not k.startswith(":"):
                    headers[k] = (headers[k] + ", " + v) if k in headers else v
        elif ftype == 0:  # DATA
            if flags & 0x08:
                payload = payload[1:len(payload) - payload[0]]
            body += payload
        elif ftype in (3, 7):  # RST_STREAM / GOAWAY
            break
        if sid == 1 and flags & 0x01 and ftype in (0, 1):
            done = True
    tls.close()
    raw = bytes(body)
    enc = (headers.get("content-encoding") or "").lower()
    if "gzip" in enc:
        try:
            raw = gzip.decompress(raw)
        except Exception:
            pass
    elif "deflate" in enc:
        try:
            raw = zlib.decompress(raw, -15)
        except Exception:
            pass
    return {"status": status, "headers": headers, "body": raw,
            "tls": {"version": "TLS1.3", "alpn": "h2", "ja3": tlsfp.ja3()[1],
                    "h2_settings": CHROME_SETTINGS}}


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return
    if args[0] == "fp":
        print("ALPN: h2")
        print("SETTINGS:", ", ".join("%d=%d" % kv for kv in CHROME_SETTINGS))
        print("WINDOW_UPDATE: 15663105")
        print("HEADERS: PRIORITY(E=1, dep=0, weight=256)，头块不做 Huffman")
        return
    if args[0] == "get":
        url = args[1] if len(args) > 1 else ""
        if not url:
            print("用法: minis-h2 get <url> [-H k:v]")
            return
        extra = {}
        i = 2
        while i < len(args):
            if args[i] == "-H" and i + 1 < len(args):
                k, _, v = args[i + 1].partition(":")
                extra[k.strip()] = v.strip()
                i += 2
            else:
                i += 1
        r = http2_get(url, extra)
        print("状态 %s  HTTP/2  JA3 %s" % (r["status"], r["tls"]["ja3"]))
        for k in ("content-type", "content-length", "server"):
            if k in r["headers"]:
                print("%s: %s" % (k, r["headers"][k][:160]))
        print("")
        sys.stdout.write(r["body"][:3000].decode("utf-8", "replace"))
        return
    print("未知子命令: " + args[0])


if __name__ == "__main__":
    main()
