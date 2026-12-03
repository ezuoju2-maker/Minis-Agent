#!/usr/bin/env python3
"""HTTP 指纹与会话伪装：把请求做成「一个真人浏览器在这个站点上正常浏览」。

不是改 UA 那么简单——头顺序、Client Hints、sec-fetch-*、referer 链、cookie 复用、
每站连接复用、请求间隔抖动、碰到 403/429 自动降速换身份，才算得上会话级伪装。

  minis-stealth profiles                 列出内置浏览器身份
  minis-stealth get <url> [--p chrome-win] [--ref URL] [-H k:v] [--tls] [--h2]
  minis-stealth seq <url...> [--p ...]   按人速依次访问，自动带 referer 链
  minis-stealth ja3                      打印 TLS 层可控参数与自述指纹

身份：chrome-win / chrome-mac / chrome-android / safari-ios / firefox / wechat
"""
import gzip
import http.client
import json
import os
import random
import ssl
import sys
import time
import urllib.parse
import zlib

DIR = os.environ.get("MINIS_STEALTH_DIR", "/var/minis/stealth")
COOKIES = os.path.join(DIR, "cookies.json")

PROFILES = {
    "chrome-win": {
        "ua": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
              "Chrome/141.0.0.0 Safari/537.36",
        "ch_ua": '"Chromium";v="141", "Google Chrome";v="141", "Not?A_Brand";v="24"',
        "ch_platform": '"Windows"', "ch_mobile": "?0",
        "accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,"
                  "image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
        "lang": "zh-CN,zh;q=0.9,en;q=0.8",
        "order": ["Host", "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform", "Upgrade-Insecure-Requests",
                  "User-Agent", "Accept", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-User",
                  "Sec-Fetch-Dest", "Referer", "Accept-Encoding", "Accept-Language", "Cookie"],
        "think": (0.5, 2.2),
    },
    "chrome-mac": {
        "ua": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) "
              "Chrome/141.0.0.0 Safari/537.36",
        "ch_ua": '"Chromium";v="141", "Google Chrome";v="141", "Not?A_Brand";v="24"',
        "ch_platform": '"macOS"', "ch_mobile": "?0",
        "accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "lang": "zh-CN,zh;q=0.9",
        "order": ["Host", "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform", "Upgrade-Insecure-Requests",
                  "User-Agent", "Accept", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest",
                  "Referer", "Accept-Encoding", "Accept-Language", "Cookie"],
        "think": (0.6, 2.6),
    },
    "chrome-android": {
        "ua": "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) "
              "Chrome/141.0.0.0 Mobile Safari/537.36",
        "ch_ua": '"Chromium";v="141", "Google Chrome";v="141", "Not?A_Brand";v="24"',
        "ch_platform": '"Android"', "ch_mobile": "?1",
        "accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "lang": "zh-CN,zh;q=0.9",
        "order": ["Host", "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform", "Upgrade-Insecure-Requests",
                  "User-Agent", "Accept", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest",
                  "Referer", "Accept-Encoding", "Accept-Language", "Cookie"],
        "think": (0.4, 1.6),
    },
    "safari-ios": {
        "ua": "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/619.1.15 "
              "(KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1",
        "ch_ua": "", "ch_platform": "", "ch_mobile": "",
        "accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "lang": "zh-CN,zh-Hans;q=0.9",
        "order": ["Host", "User-Agent", "Accept", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest",
                  "Referer", "Accept-Encoding", "Accept-Language", "Cookie"],
        "think": (0.5, 2.0),
    },
    "firefox": {
        "ua": "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:135.0) Gecko/20100101 Firefox/135.0",
        "ch_ua": "", "ch_platform": "", "ch_mobile": "",
        "accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "lang": "zh-CN,zh;q=0.8,zh-TW;q=0.7,zh-HK;q=0.5,en-US;q=0.3,en;q=0.2",
        "order": ["Host", "User-Agent", "Accept", "Accept-Language", "Accept-Encoding", "Referer",
                  "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest", "Cookie"],
        "think": (0.4, 2.0),
    },
    "wechat": {
        "ua": "Mozilla/5.0 (Linux; Android 14; PJD110 Build/UKQ1.230924.001; wv) AppleWebKit/537.36 "
              "(KHTML, like Gecko) Version/4.0 Chrome/122.0.6261.120 Mobile Safari/537.36 "
              "MicroMessenger/8.0.50.2701(0x2800323C) WeChat/arm64 Weixin NetType/WIFI Language/zh_CN ABI/arm64",
        "ch_ua": "", "ch_platform": "", "ch_mobile": "",
        "accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,"
                  "image/apng,*/*;q=0.8",
        "lang": "zh-CN,zh;q=0.9",
        "order": ["Host", "User-Agent", "Accept", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest",
                  "Referer", "Accept-Encoding", "Accept-Language", "Cookie"],
        "think": (0.8, 3.0),
    },
}

_jar = None


def jar():
    global _jar
    if _jar is None:
        try:
            _jar = json.load(open(COOKIES, encoding="utf-8"))
        except Exception:
            _jar = {}
    return _jar


def save_jar():
    try:
        os.makedirs(DIR, exist_ok=True)
        tmp = COOKIES + ".tmp"
        json.dump(jar(), open(tmp, "w", encoding="utf-8"), ensure_ascii=False)
        os.replace(tmp, COOKIES)
    except Exception:
        pass


def cookie_header(host):
    items = jar().get(host) or {}
    return "; ".join("%s=%s" % (k, v) for k, v in items.items())


def store_cookies(host, set_cookies):
    if not set_cookies:
        return
    box = jar().setdefault(host, {})
    for sc in set_cookies:
        first = sc.split(";")[0]
        if "=" in first:
            k, v = first.split("=", 1)
            box[k.strip()] = v.strip()
    save_jar()


def build_headers(profile, url, referer=None, extra=None):
    p = PROFILES.get(profile) or PROFILES["chrome-win"]
    up = urllib.parse.urlsplit(url)
    host = up.netloc
    h = {}
    if p["ch_ua"]:
        h["sec-ch-ua"] = p["ch_ua"]
        h["sec-ch-ua-mobile"] = p["ch_mobile"]
        h["sec-ch-ua-platform"] = p["ch_platform"]
    h["Upgrade-Insecure-Requests"] = "1"
    h["User-Agent"] = p["ua"]
    h["Accept"] = p["accept"]
    site = "same-origin" if referer and urllib.parse.urlsplit(referer).netloc == host else ("cross-site" if referer else "none")
    h["Sec-Fetch-Site"] = site
    h["Sec-Fetch-Mode"] = "navigate"
    h["Sec-Fetch-User"] = "?1"
    h["Sec-Fetch-Dest"] = "document"
    if referer:
        h["Referer"] = referer
    h["Accept-Encoding"] = "gzip, deflate"
    h["Accept-Language"] = p["lang"]
    ck = cookie_header(host)
    if ck:
        h["Cookie"] = ck
    for k, v in (extra or {}).items():
        h[k] = v
    order = [x for x in p["order"] if x in h]
    order += [k for k in h if k not in order]
    return [(k, h[k]) for k in order]


def _decode(body, headers):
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
            return body
    return body


def request(url, profile="chrome-win", referer=None, extra=None, timeout=15,
            use_tls=False, allow_redirect=True, use_h2=False):
    up = urllib.parse.urlsplit(url)
    if up.scheme not in ("http", "https"):
        raise ValueError("只支持 http/https")
    if use_h2 and up.scheme == "https":
        try:
            sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
            import h2fp
            hh = dict(build_headers(profile, url, referer, extra))
            hh["accept-language"] = PROFILES[profile]["lang"]
            r = h2fp.http2_get(url, hh, timeout)
            return {"status": r["status"], "headers": r["headers"], "body": r["body"],
                    "url": url, "tls": r["tls"], "proto": "h2"}
        except Exception:
            pass  # 协商不到 h2 或帧异常，回落到 HTTP/1.1 路径
    if use_tls:
        try:
            sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
            import tlsfp
            r = tlsfp.http_get(url, dict(build_headers(profile, url, referer, extra)), timeout,
                               {"Accept-Language": PROFILES[profile]["lang"]})
            return {"status": r["status"], "headers": r["headers"], "body": r["body"],
                    "url": url, "tls": r["tls"], "proto": "http/1.1"}
        except Exception:
            pass  # 自建握手失败就走系统 ssl，行为与指纹无关
    host = up.hostname
    port = up.port or (443 if up.scheme == "https" else 80)
    path = up.path or "/"
    if up.query:
        path += "?" + up.query
    if up.scheme == "https":
        ctx = ssl.create_default_context()
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        ctx.set_alpn_protocols(["http/1.1"])
        try:
            ctx.set_ciphers("ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:"
                            "ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:"
                            "ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384")
        except ssl.SSLError:
            pass
        conn = http.client.HTTPSConnection(host, port, timeout=timeout, context=ctx)
    else:
        conn = http.client.HTTPConnection(host, port, timeout=timeout)
    try:
        conn.putrequest("GET", path, skip_host=True, skip_accept_encoding=True)
        for k, v in build_headers(profile, url, referer, extra):
            conn.putheader(k, v)
        conn.endheaders()
        resp = conn.getresponse()
        body = resp.read()
        hdrs = {}
        for k, v in resp.getheaders():
            hdrs.setdefault(k.lower(), v)
        sc = resp.headers.get_all("Set-Cookie") or []
        store_cookies(up.netloc, sc)
        body = _decode(body, hdrs)
        res = {"status": resp.status, "headers": hdrs, "body": body, "url": url,
               "tls": {"version": "ssl(OpenSSL)", "ja3": "部分可控"}}
        if allow_redirect and resp.status in (301, 302, 303, 307, 308) and hdrs.get("location"):
            nxt = urllib.parse.urljoin(url, hdrs["location"])
            return request(nxt, profile, url, extra, timeout, use_tls, allow_redirect=False)
        return res
    finally:
        conn.close()


def get(url, profile="chrome-win", referer=None, extra=None, timeout=15, use_tls=False, use_h2=False):
    """带自适应：403/429/503 时指数退避，第三次还不行就换一个身份。"""
    profs = [profile] + [p for p in PROFILES if p != profile]
    delay = 1.0
    last = None
    for attempt in range(3):
        last = request(url, profs[attempt], referer, extra, timeout, use_tls, True, use_h2)
        if last["status"] not in (403, 429, 503):
            return last
        time.sleep(delay * (1 + random.random()))
        delay *= 2
    return last


def human_pause(profile="chrome-win", scale=1.0):
    lo, hi = PROFILES.get(profile, PROFILES["chrome-win"])["think"]
    time.sleep(random.uniform(lo, hi) * scale)


def main():
    args = sys.argv[1:]
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return
    cmd = args[0]
    profile = "chrome-win"
    ref = None
    extra = {}
    use_tls = "--tls" in args
    use_h2 = "--h2" in args
    vals = []
    i = 1
    while i < len(args):
        a = args[i]
        if a in ("--p", "--profile") and i + 1 < len(args):
            profile = args[i + 1]
            i += 2
        elif a in ("--ref", "--referer") and i + 1 < len(args):
            ref = args[i + 1]
            i += 2
        elif a == "-H" and i + 1 < len(args):
            k, _, v = args[i + 1].partition(":")
            extra[k.strip()] = v.strip()
            i += 2
        elif a in ("--tls", "--h2"):
            i += 1
        else:
            vals.append(a)
            i += 1
    if cmd == "profiles":
        for k, p in PROFILES.items():
            print("%-14s %s" % (k, p["ua"][:72]))
        return
    if cmd == "ja3":
        print("HTTP 层：头顺序 / Client Hints / sec-fetch / cookie 全部按身份固定")
        print("TLS 层：ciphers 顺序与 ALPN 由本工具显式设置；TLS1.3 套件顺序、扩展顺序受 OpenSSL 限制")
        try:
            import tlsfp
            s, h = tlsfp.ja3()
            print("自建 ClientHello 的 JA3（--tls 走这里）: %s  %s" % (s, h))
        except Exception:
            pass
        return
    if cmd == "get":
        if not vals:
            print("用法: minis-stealth get <url>")
            return
        r = get(vals[0], profile, ref, extra, use_tls=use_tls, use_h2=use_h2)
        print("状态 %s  %s %s" % (r["status"], r["tls"].get("version"), r.get("proto", "")))
        for k in ("content-type", "content-length", "server", "set-cookie", "location"):
            if k in r["headers"]:
                print("%s: %s" % (k, r["headers"][k][:160]))
        print("")
        sys.stdout.write(r["body"][:4000].decode("utf-8", "replace"))
        return
    if cmd == "seq":
        if not vals:
            print("用法: minis-stealth seq <url> <url> ...")
            return
        prev = ref
        for u in vals:
            r = get(u, profile, prev, extra, use_tls=use_tls, use_h2=use_h2)
            print("%s -> %s (%d B)" % (u, r["status"], len(r["body"])))
            prev = u
            human_pause(profile)
        return
    print("未知子命令: " + cmd)


if __name__ == "__main__":
    main()
