#!/usr/bin/env python3
"""webguard.py — the outbound web-fetch policy for minis-web.

Pure standard library, shared by the iSH (iOS) and PRoot (Android) guests.
The old `webmd.fetch()` called `urllib.request.urlopen(url)` on whatever the
model supplied: any scheme, any port, automatic redirects with no re-check,
`r.read()` with no size cap, and a Chrome-mobile User-Agent that pretended to
be a person. A single URL could reach `file:///`, the loopback CDP port inside
the sandbox, or 169.254.169.254. This module is the single place that fixes
that, with four layers (mirroring the safefetch / guarded-fetch architecture):

  1. URL pre-validation      scheme, credentials, port, literal IP, hostname
  2. DNS resolution check    every resolved address must be globally routable
  3. Connect-time IP pinning the socket connects to the *validated* address,
                             so a hostile resolver cannot rebind the name
                             between the check and connect (TOCTOU)
  4. Redirect validation     every hop re-runs 1-3, max 5 hops, credentials
                             dropped when the origin changes

Plus: a monotone deadline, bounded reads (compressed bodies included), a
Content-Type allowlist, RFC 9309 robots handling, per-host politeness pacing,
and one redacted NDJSON audit line per attempt. No URL, query string, header
value or page body ever enters the audit line.
"""

import gzip
import http.client
import io
import ipaddress
import json
import os
import re
import socket
import ssl
import sys
import time
import zlib
from urllib.parse import urljoin, urlsplit, urlunsplit

# An honest, descriptive UA. Site owners can identify us and find our policy;
# the old value impersonated a person's Chrome on Android.
USER_AGENT = "MinisWebFetch/1.0 (+https://github.com/ezuoju2-maker/Minis-Agent; docs/web-toolchain.md)"
PRODUCT_TOKEN = "MinisWebFetch"

MAX_URL_LENGTH = 2048
MAX_REDIRECTS = 5
DEFAULT_MAX_BYTES = 5 * 1024 * 1024
DEFAULT_TIMEOUT_MS = 25_000
ROBOTS_PARSE_LIMIT = 512 * 1024     # RFC 9309 requires at least 500 KiB
ROBOTS_CACHE_SECONDS = 24 * 60 * 60
ROBOTS_MAX_REDIRECTS = 5
MAX_CRAWL_DELAY_MS = 60_000
MAX_BACKOFF_MS = 60_000

ALLOWED_SCHEMES = ("http", "https")
ALLOWED_PORTS = (80, 443)
ALLOWED_CONTENT_TYPES = (
    "text/html", "application/xhtml+xml", "text/plain", "application/json",
    "application/xml", "text/xml", "application/rss+xml", "application/atom+xml",
)
BLOCKED_HOST_SUFFIXES = (".localhost", ".local", ".internal", ".home.arpa")


class WebFetchError(Exception):
    """Stable `code` for branching; `message` is safe to show the user."""

    def __init__(self, code, message):
        super().__init__(message)
        self.code = code
        self.message = message

    def __str__(self):
        return "%s: %s" % (self.code, self.message)


# --- Layer 1: URL pre-validation ---------------------------------------------

_BLOCKED_V4 = tuple(ipaddress.ip_network(n) for n in (
    "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8",
    "169.254.0.0/16", "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24",
    "192.168.0.0/16", "198.18.0.0/15", "198.51.100.0/24", "203.0.113.0/24",
    "224.0.0.0/4", "240.0.0.0/4", "255.255.255.255/32",
))
_BLOCKED_V6 = tuple(ipaddress.ip_network(n) for n in (
    "::/128", "::1/128", "::ffff:0:0/96", "64:ff9b::/96", "64:ff9b:1::/48",
    "100::/64", "2001::/23", "2001:db8::/32", "2002::/16", "fc00::/7",
    "fe80::/10", "ff00::/8",
))


def is_blocked_ip(value):
    """`(blocked, reason)` for one address literal.

    IPv4-mapped, 6to4, Teredo and NAT64 addresses are unpacked and the
    embedded IPv4 is re-checked: a wrapper must not smuggle 127.0.0.1 past
    the IPv6 rule set. `is_global` is a second net, not the only one.
    """
    try:
        addr = ipaddress.ip_address(str(value).split("%")[0])
    except ValueError:
        return True, "invalid-ip-literal"
    # Unpack embedded IPv4 FIRST so the reason names the smuggled address;
    # a public embedded address still falls through to the wrapper ranges.
    embedded = _embedded_v4(addr)
    if embedded is not None:
        blocked, _ = is_blocked_ip(str(embedded))
        if blocked:
            return True, "embedded-private-ipv4"
    nets = _BLOCKED_V4 if addr.version == 4 else _BLOCKED_V6
    for net in nets:
        if addr in net:
            return True, "reserved-range-%s" % net
    if not addr.is_global:
        return True, "not-globally-routable"
    return False, "public"


def _embedded_v4(addr):
    if addr.version != 6:
        return None
    try:
        if addr.ipv4_mapped:
            return addr.ipv4_mapped
        packed = addr.packed
        if packed[:6] == b"\x00\x64\xff\x9b\x00\x00":       # 64:ff9b::/96
            return ipaddress.IPv4Address(packed[12:])
        if packed[:2] == b"\x20\x02":                        # 2002::/16 (6to4)
            return ipaddress.IPv4Address(packed[2:6])
        if packed[:4] == b"\x20\x01\x00\x00":               # 2001::/32 (Teredo)
            return ipaddress.IPv4Address(bytes(~b & 0xFF for b in packed[12:]))
    except (ValueError, ipaddress.AddressValueError):
        return None
    return None


def check_url(raw):
    """Validate a URL before any network I/O.

    Returns `(scheme, host, port, url)`. Raises `WebFetchError` with a stable
    code. Hostnames still need DNS validation (layer 2); literal IPs are
    rejected here so a numeric host never reaches the resolver.
    """
    if not isinstance(raw, str) or not raw.strip():
        raise WebFetchError("BAD_URL", "empty url")
    url = raw.strip()
    if len(url) > MAX_URL_LENGTH:
        raise WebFetchError("BAD_URL", "url longer than %d chars" % MAX_URL_LENGTH)
    if "\\" in url or any(ord(c) < 0x20 for c in url):
        raise WebFetchError("BAD_URL", "backslash or control character in url")
    try:
        parts = urlsplit(url)
    except ValueError as exc:
        raise WebFetchError("BAD_URL", str(exc))
    scheme = (parts.scheme or "").lower()
    if scheme not in ALLOWED_SCHEMES:
        raise WebFetchError("BAD_SCHEME", "only http/https are allowed, got %r" % scheme)
    if parts.username or parts.password:
        raise WebFetchError("CREDENTIALS_IN_URL", "userinfo in url is not allowed")
    try:
        port = parts.port
    except ValueError:
        raise WebFetchError("BAD_PORT", "invalid port")
    if port is None:
        port = 443 if scheme == "https" else 80
    if port not in ALLOWED_PORTS:
        raise WebFetchError("BAD_PORT", "only ports 80/443 are allowed, got %d" % port)
    host = (parts.hostname or "").rstrip(".").lower()
    if not host:
        raise WebFetchError("BAD_HOST", "missing host")
    if host == "localhost" or host.endswith(BLOCKED_HOST_SUFFIXES):
        raise WebFetchError("BLOCKED_HOST", "local/internal hostname is not allowed")
    # Decimal / hex / octal IP spellings resolve to loopback on many stacks.
    if re.fullmatch(r"(0x[0-9a-f]+|\d+)", host):
        raise WebFetchError("BLOCKED_HOST", "numeric host literal is not allowed")
    if ":" in host or re.fullmatch(r"[\d.]+", host):
        blocked, reason = is_blocked_ip(host)
        if blocked:
            raise WebFetchError("PRIVATE_IP", "%s is %s" % (host, reason))
    return scheme, host, port, url


def strip_query(url):
    """Audit/reporting helper: never carry a query string into the trace."""
    try:
        p = urlsplit(url)
        return urlunsplit((p.scheme, p.netloc, p.path, "", ""))
    except ValueError:
        return ""


# --- Layer 2 + 3: DNS validation and connect-time pinning --------------------

class _PinnedHTTPConnection(http.client.HTTPConnection):
    """Connect to the IP that was validated, while keeping the original Host
    header. The hostname is never resolved again."""

    def __init__(self, host, port, pin_ip, timeout, **kwargs):
        super().__init__(host, port, timeout=timeout, **kwargs)
        self._pin_ip = pin_ip

    def connect(self):
        self.sock = socket.create_connection(
            (self._pin_ip, self.port), self.timeout, self.source_address,
        )
        if self._tunnel_host:
            self._tunnel()


class _PinnedHTTPSConnection(http.client.HTTPSConnection):
    """Same pinning for TLS. SNI and certificate verification use the
    *original* hostname, so pinning does not weaken chain validation."""

    def __init__(self, host, port, pin_ip, timeout, context=None, **kwargs):
        super().__init__(host, port, timeout=timeout,
                         context=context or ssl.create_default_context(), **kwargs)
        self._pin_ip = pin_ip

    def connect(self):
        self.sock = socket.create_connection(
            (self._pin_ip, self.port), self.timeout, self.source_address,
        )
        if self._tunnel_host:
            self._tunnel()
        self.sock = self._context.wrap_socket(self.sock, server_hostname=self.host)


def resolve_public_ips(host, port, resolver=None):
    """Resolve once and require EVERY answer to be globally routable."""
    getaddrinfo = resolver or socket.getaddrinfo
    try:
        infos = getaddrinfo(host, port, 0, socket.SOCK_STREAM)
    except (socket.gaierror, OSError) as exc:
        raise WebFetchError("DNS_FAILURE", "cannot resolve %s: %s" % (host, exc))
    ips = []
    for _family, _type, _proto, _canon, sockaddr in infos:
        ip = sockaddr[0]
        blocked, reason = is_blocked_ip(ip)
        if blocked:
            raise WebFetchError("PRIVATE_IP", "%s resolves to %s (%s)" % (host, ip, reason))
        ips.append(ip)
    if not ips:
        raise WebFetchError("DNS_FAILURE", "no address for %s" % host)
    return list(dict.fromkeys(ips))


def _read_bounded(response, cap):
    """Read in chunks and stop at `cap`. Never materialises an unbounded body."""
    chunks = []
    total = 0
    truncated = False
    while True:
        remaining = cap - total
        if remaining <= 0:
            truncated = True
            break
        chunk = response.read(min(65536, remaining))
        if not chunk:
            break
        chunks.append(chunk)
        total += len(chunk)
    if total >= cap:
        # One extra read distinguishes "exactly cap" from "more bytes waiting".
        try:
            if response.read(1):
                truncated = True
        except (OSError, ValueError):
            pass
    return b"".join(chunks), total, truncated


def _decode_body(raw, encoding, cap):
    """Decompress with a hard output cap: a small gzip body must not expand
    into a heap-sized string (zip bomb). Unsupported encodings are refused."""
    encoding = (encoding or "").lower().strip()
    if not encoding or encoding == "identity":
        return raw, len(raw) >= cap
    if encoding == "gzip":
        wbits = 16 + zlib.MAX_WBITS
    elif encoding == "deflate":
        wbits = zlib.MAX_WBITS
    else:
        raise WebFetchError("UNSUPPORTED_ENCODING",
                            "Content-Encoding %r is not supported" % encoding)
    try:
        dec = zlib.decompressobj(wbits)
    except Exception as exc:  # noqa: BLE001
        raise WebFetchError("DECOMPRESS_ERROR", str(exc))
    out = bytearray()
    data = raw
    try:
        while data and len(out) < cap:
            piece = dec.decompress(data, cap - len(out))
            out.extend(piece)
            data = dec.unconsumed_tail
            if not piece and not data:
                break
        truncated = len(out) >= cap or bool(data) or not dec.eof
        return bytes(out), truncated
    except zlib.error as exc:
        if encoding == "deflate":
            try:
                alt = zlib.decompressobj(-zlib.MAX_WBITS)
                out2 = alt.decompress(raw, cap)
                return out2[:cap], len(out2) >= cap
            except zlib.error:
                pass
        raise WebFetchError("DECOMPRESS_ERROR", str(exc))


def _decode_text(raw, content_type):
    charset = "utf-8"
    m = re.search(r"charset=([\w\-]+)", content_type or "", re.I)
    if m:
        charset = m.group(1)
    else:
        m = re.search(rb'<meta[^>]+charset=["\']?([\w\-]+)', raw[:4096], re.I)
        if m:
            charset = m.group(1).decode("ascii", "ignore")
    try:
        return raw.decode(charset, "replace")
    except (LookupError, UnicodeError):
        return raw.decode("utf-8", "replace")


class FetchResult:
    def __init__(self, final_url, status, content_type, text, bytes_read,
                 truncated, chain, duration_ms, audit, headers=None):
        self.final_url = final_url
        self.status = status
        self.content_type = content_type
        self.text = text
        self.bytes_read = bytes_read
        self.truncated = truncated
        self.chain = chain
        self.duration_ms = duration_ms
        self.audit = audit
        self.headers = headers or {}

    def as_tuple(self):
        """Back-compat with `webmd.fetch(url)` -> (final, text, ctype)."""
        return self.final_url, self.text, self.content_type


# --- Layer 4: redirect chain --------------------------------------------------

def _request_once(scheme, host, port, url, headers, deadline, max_bytes,
                  resolver, connection_factory):
    """One pinned HTTP request. Returns (status, headers, body_bytes, truncated,
    final_url_or_location)."""
    check_url(url)
    ips = resolve_public_ips(host, port, resolver=resolver)
    remaining_ms = (deadline - time.monotonic()) * 1000
    if remaining_ms <= 0:
        raise WebFetchError("TIMEOUT", "fetch deadline exceeded before connect")
    timeout = max(0.1, min(remaining_ms / 1000, 10.0))
    parts = urlsplit(url)
    target = parts.path or "/"
    if parts.query:
        target += "?" + parts.query
    conn = connection_factory(scheme, host, port, ips[0], timeout)
    try:
        conn.request("GET", target, headers=headers)
        resp = conn.getresponse()
        resp_headers = {k.lower(): v for k, v in resp.getheaders()}
        location = resp_headers.get("location")
        if 300 <= resp.status < 400 and location:
            return resp.status, resp_headers, b"", False, location
        ctype = (resp_headers.get("content-type") or "").split(";")[0].strip().lower()
        if ctype and ctype not in ALLOWED_CONTENT_TYPES:
            raise WebFetchError("BAD_CONTENT_TYPE", "unexpected Content-Type %r" % ctype)
        raw, total, truncated = _read_bounded(resp, max_bytes)
        body, inflated_truncated = _decode_body(
            raw, resp_headers.get("content-encoding"), max_bytes,
        )
        return resp.status, resp_headers, body, truncated or inflated_truncated, None
    except WebFetchError:
        raise
    except (socket.timeout, TimeoutError):
        raise WebFetchError("TIMEOUT", "request timed out")
    except (OSError, http.client.HTTPException) as exc:
        raise WebFetchError("CONNECTION_ERROR", str(exc))
    finally:
        try:
            conn.close()
        except Exception:  # noqa: BLE001
            pass


def _default_connection_factory(scheme, host, port, pin_ip, timeout):
    cls = _PinnedHTTPSConnection if scheme == "https" else _PinnedHTTPConnection
    return cls(host, port, pin_ip, timeout)


def fetch_document(url, timeout_ms=DEFAULT_TIMEOUT_MS, max_bytes=DEFAULT_MAX_BYTES,
                   headers=None, resolver=None, connection_factory=None,
                   max_redirects=MAX_REDIRECTS):
    """The low-level fetch: no robots check, used for robots.txt itself too."""
    started = time.monotonic()
    deadline = started + max(1, timeout_ms) / 1000.0
    conn_factory = connection_factory or _default_connection_factory
    base_headers = {
        "User-Agent": USER_AGENT,
        "Accept": "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8",
        "Accept-Language": "zh-CN,zh;q=0.9,en;q=0.8",
        "Accept-Encoding": "gzip, deflate",
        "Connection": "close",
    }
    if headers:
        base_headers.update(headers)
    current = url
    chain = []
    origin = None
    for hop in range(max_redirects + 1):
        if time.monotonic() >= deadline:
            raise WebFetchError("TIMEOUT", "fetch deadline exceeded")
        scheme, host, port, current = check_url(current)
        new_origin = (scheme, host, port)
        if origin is not None and new_origin != origin:
            # Never forward credentials across origins.
            for key in ("Authorization", "Cookie", "Proxy-Authorization"):
                base_headers.pop(key, None)
        origin = new_origin
        status, resp_headers, body, truncated, location = _request_once(
            scheme, host, port, current, base_headers, deadline, max_bytes,
            resolver, conn_factory,
        )
        chain.append({"host": host, "status": status})
        if location is not None:
            if hop >= max_redirects:
                raise WebFetchError("TOO_MANY_REDIRECTS",
                                    "more than %d redirects" % max_redirects)
            current = urljoin(current, location)
            # The next iteration re-runs all four layers on the new target.
            continue
        text = _decode_text(body, resp_headers.get("content-type") or "")
        duration_ms = max(0, int((time.monotonic() - started) * 1000))
        return FetchResult(current, status, resp_headers.get("content-type") or "",
                           text, len(body), truncated, chain, duration_ms, None,
                           headers=resp_headers)
    raise WebFetchError("TOO_MANY_REDIRECTS", "redirect loop")


# --- RFC 9309 robots ---------------------------------------------------------

def _robots_pattern_regex(value):
    """RFC 9309 path pattern: `*` is a wildcard, a trailing `$` anchors."""
    out = []
    i = 0
    while i < len(value):
        c = value[i]
        if c == "*":
            out.append(".*")
        elif c == "$" and i == len(value) - 1:
            out.append("$")
        else:
            out.append(re.escape(c))
        i += 1
    return re.compile("^" + "".join(out))


class RobotsRules:
    """Parsed robots.txt for one origin. Treat the file as untrusted input."""

    def __init__(self, text, product_token=PRODUCT_TOKEN, status="ok"):
        self.status = status  # ok | undefined | allow_all
        self.crawl_delay_ms = None
        groups = []
        current = None
        for line in text[:ROBOTS_PARSE_LIMIT].splitlines():
            line = line.strip().lstrip("\ufeff")
            if not line or line.startswith("#"):
                continue
            if "#" in line:
                line = line.split("#", 1)[0].strip()
            if ":" not in line:
                continue
            field, value = line.split(":", 1)
            field = field.strip().lower()
            value = value.strip()
            if field == "user-agent":
                if current is None or current.get("closed"):
                    current = {"agents": [], "rules": [], "closed": False}
                    groups.append(current)
                current["agents"].append(value.lower())
                continue
            if current is None:
                current = {"agents": [], "rules": [], "closed": False}
                groups.append(current)
            if field in ("allow", "disallow"):
                if not value:
                    continue
                current["rules"].append((field, value))
                current["closed"] = True
            elif field == "crawl-delay":
                try:
                    seconds = float(value)
                    if seconds >= 0:
                        self.crawl_delay_ms = min(int(seconds * 1000), MAX_CRAWL_DELAY_MS)
                except ValueError:
                    pass
        self.groups = groups
        self.product = product_token.lower()

    def _group(self):
        best = None
        best_len = -1
        star = None
        for g in self.groups:
            for agent in g["agents"]:
                if agent == "*":
                    star = g
                elif agent and agent in self.product and len(agent) > best_len:
                    best, best_len = g, len(agent)
        return best if best is not None else star

    def allowed(self, url):
        if self.status == "allow_all":
            return True, "robots-not-found"
        if self.status == "undefined":
            return False, "robots-undefined"
        group = self._group()
        if group is None:
            return True, "no-applicable-group"
        try:
            p = urlsplit(url)
            path = (p.path or "/") + (("?" + p.query) if p.query else "")
        except ValueError:
            return False, "bad-path"
        winner = None
        winner_len = -1
        for field, value in group["rules"]:
            if not _robots_pattern_regex(value).match(path):
                continue
            if len(value) > winner_len or (len(value) == winner_len and field == "allow"):
                winner, winner_len = field, len(value)
        if winner == "disallow":
            return False, "robots-disallow"
        return True, "robots-allow"

    def delay_ms(self):
        return self.crawl_delay_ms


class RobotsPolicy:
    """24-hour cache, max 5 redirects, fail-closed on unavailable files."""

    def __init__(self, product_token=PRODUCT_TOKEN, fetcher=None,
                 clock=time.monotonic, ttl_seconds=ROBOTS_CACHE_SECONDS):
        self.product = product_token
        self._fetcher = fetcher or (lambda u: fetch_document(
            u, timeout_ms=8_000, max_bytes=ROBOTS_PARSE_LIMIT,
            max_redirects=ROBOTS_MAX_REDIRECTS,
        ))
        self._clock = clock
        self._ttl = ttl_seconds
        self._cache = {}

    def _origin(self, url):
        p = urlsplit(url)
        return "%s://%s" % (p.scheme.lower(), p.netloc.lower())

    def check(self, url):
        """`(allowed, reason, crawl_delay_ms)`."""
        origin = self._origin(url)
        now = self._clock()
        cached = self._cache.get(origin)
        if cached and now - cached[0] < self._ttl:
            rules = cached[1]
            allowed, reason = rules.allowed(url)
            return allowed, reason, rules.delay_ms()
        robots_url = origin + "/robots.txt"
        try:
            result = self._fetcher(robots_url)
            if 400 <= result.status < 500:
                rules = RobotsRules("", self.product, status="allow_all")
            elif result.status >= 500 or result.status < 200:
                rules = RobotsRules("", self.product, status="undefined")
            else:
                rules = RobotsRules(result.text, self.product, status="ok")
        except WebFetchError:
            # Unreachable / timeout / malformed: permissions are UNDEFINED,
            # not "allow everything" (RFC 9309 / polite crawling practice).
            rules = RobotsRules("", self.product, status="undefined")
        self._cache[origin] = (now, rules)
        allowed, reason = rules.allowed(url)
        return allowed, reason, rules.delay_ms()

    def clear(self):
        self._cache.clear()

    def __len__(self):
        return len(self._cache)


# --- Politeness ---------------------------------------------------------------

class HostPacer:
    """Per-host minimum interval, Crawl-delay, and jittered 429/5xx backoff."""

    def __init__(self, min_interval_ms=1_000, clock=time.monotonic,
                 sleeper=time.sleep, jitter=lambda: 0.0):
        self.min_interval = min_interval_ms / 1000.0
        self._clock = clock
        self._sleep = sleeper
        self._jitter = jitter
        self._last = {}
        self._backoff_until = {}
        self._backoff_step = {}

    def wait(self, host, crawl_delay_ms=None):
        now = self._clock()
        interval = max(self.min_interval, (crawl_delay_ms or 0) / 1000.0)
        if host in self._last:
            earliest = max(self._last[host] + interval,
                           self._backoff_until.get(host, 0.0))
            delay = max(0.0, earliest - now) + self._jitter()
        else:
            # The first request to a host must not pay an artificial delay.
            delay = max(0.0, self._backoff_until.get(host, 0.0) - now)
        if delay > 0:
            self._sleep(min(delay, MAX_BACKOFF_MS / 1000.0))
        self._last[host] = self._clock()

    def note(self, host, status, headers=None):
        headers = headers or {}
        if status == 429 or 500 <= status < 600:
            step = min(self._backoff_step.get(host, 0) + 1, 6)
            self._backoff_step[host] = step
            seconds = min(2 ** step, MAX_BACKOFF_MS / 1000.0)
            retry_after = headers.get("retry-after")
            if retry_after:
                try:
                    seconds = max(seconds, min(float(retry_after), MAX_BACKOFF_MS / 1000.0))
                except (TypeError, ValueError):
                    pass
            self._backoff_until[host] = self._clock() + seconds
        elif status < 400:
            self._backoff_step.pop(host, None)
            self._backoff_until.pop(host, None)

    def backoff_seconds(self, host):
        return max(0.0, self._backoff_until.get(host, 0.0) - self._clock())


# --- Audit + untrusted boundary ----------------------------------------------

def audit_line(host=None, status=None, blocked=None, bytes_read=0,
               truncated=False, redirects=0, duration_ms=0, robots=None,
               tool="minis-web"):
    """One single-line, redacted NDJSON record. No URL, query, body or header
    values — exactly the rule `SandboxAuditLine` established on board 8."""
    safe_host = re.sub(r"[^a-z0-9.\-:\[\]]", "", (host or "").lower())[:96]
    record = {
        "event": "web_fetch",
        "tool": tool,
        "host": safe_host or None,
        "status": status,
        "blocked": blocked,
        "bytes": int(bytes_read),
        "truncated": bool(truncated),
        "redirects": int(redirects),
        "duration_ms": int(duration_ms),
        "robots": robots,
    }
    return json.dumps(record, ensure_ascii=False, separators=(",", ":"))


_CLOSE_VARIANTS = re.compile(r"</\s*external_content[^>]*>", re.I)
_OPEN_VARIANTS = re.compile(r"<\s*external_content\b", re.I)


def wrap_external(content, tool="minis-web"):
    """Wrap page text in the same `<external_content>` boundary the Kotlin side
    uses, escaping any attempt by the page to close or forge that boundary.
    The CLI does not wrap by default (tool results are already wrapped once by
    `ToolResultWrap`); this is for consumers that read stdout directly."""
    if not content:
        return content
    body = _CLOSE_VARIANTS.sub(lambda _m: "<\\/external_content>", content)
    body = _OPEN_VARIANTS.sub(lambda _m: "<\\external_content", body)
    return "<external_content tool=\"%s\">\n%s\n</external_content>" % (tool, body)


# --- Public entry point -------------------------------------------------------

def safe_fetch(url, timeout_ms=DEFAULT_TIMEOUT_MS, max_bytes=DEFAULT_MAX_BYTES,
               robots=None, pacer=None, enforce_robots=True, resolver=None,
               connection_factory=None, audit_sink=None):
    """Fetch one public URL under every guard above.

    Returns a `FetchResult`. On refusal raises `WebFetchError` and emits the
    audit line to `audit_sink` (stderr by default) so stdout stays clean for
    the CLI's JSON.
    """
    sink = audit_sink or (lambda line: sys.stderr.write(line + "\n"))
    started = time.monotonic()
    host = None
    try:
        _scheme, host, _port, _checked = check_url(url)
        robot_reason = None
        crawl_delay = None
        if enforce_robots:
            policy = robots or RobotsPolicy()
            allowed, robot_reason, crawl_delay = policy.check(url)
            if not allowed:
                raise WebFetchError(
                    "ROBOTS_DENIED" if robot_reason != "robots-undefined" else "ROBOTS_UNDEFINED",
                    "robots.txt does not permit this fetch (%s)" % robot_reason,
                )
        if pacer is not None:
            pacer.wait(host, crawl_delay)
        result = fetch_document(
            url, timeout_ms=timeout_ms, max_bytes=max_bytes,
            resolver=resolver, connection_factory=connection_factory,
        )
        if pacer is not None:
            pacer.note(host, result.status, result.headers)
        result.audit = audit_line(
            host=urlsplit(result.final_url).hostname or host,
            status=result.status, bytes_read=result.bytes_read,
            truncated=result.truncated, redirects=max(0, len(result.chain) - 1),
            duration_ms=result.duration_ms, robots=robot_reason,
        )
        sink(result.audit)
        return result
    except WebFetchError as exc:
        if host is None:
            try:
                host = urlsplit(url).hostname
            except ValueError:
                pass
        sink(audit_line(host=host, blocked=exc.code,
                        duration_ms=int((time.monotonic() - started) * 1000)))
        raise
