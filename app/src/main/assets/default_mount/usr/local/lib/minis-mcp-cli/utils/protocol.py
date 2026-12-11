#!/usr/bin/env python3
"""MCP lifecycle, capability negotiation and feature gates for minis-mcp-cli.

Two protocol *eras* share one client (SEP-2575):

  * legacy  (2024-11-05 .. 2025-11-25): `initialize` handshake, then
    `notifications/initialized`, then operations. Capabilities are declared
    once during initialization.
  * modern  (2026-07-28): stateless. No initialize/initialized handshake, no
    Mcp-Session-Id. `server/discover` advertises supported versions and
    capabilities; every request carries `_meta` with protocolVersion,
    clientCapabilities and clientInfo.

The era is decided once at connect time and never changes for the lifetime of
the server process (stdio) or origin (HTTP). Probing is cached by the caller.

The old daemon sent `initialize` for **every** version including 2026-07-28 and
declared `capabilities: {}`, so a modern server could never connect and no
server ever saw sampling / elicitation / roots / tasks support. This module is
the single place that fixes both.

Pure standard library: shared by the iSH (iOS) and PRoot (Android) guests.
"""

import base64
import copy
import re

CLIENT_NAME = "minis-mcp-cli"
CLIENT_VERSION = "1.2.0"

MODERN_VERSION = "2026-07-28"
LEGACY_VERSIONS = ("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")
SUPPORTED_VERSIONS = (MODERN_VERSION,) + LEGACY_VERSIONS
LATEST_LEGACY = LEGACY_VERSIONS[0]
FALLBACK_VERSION = "2025-06-18"

LEGACY = "legacy"
MODERN = "modern"

TASKS_EXTENSION = "io.modelcontextprotocol/tasks"
META_VERSION = "io.modelcontextprotocol/protocolVersion"
META_CAPABILITIES = "io.modelcontextprotocol/clientCapabilities"
META_CLIENT_INFO = "io.modelcontextprotocol/clientInfo"

# Method -> (capability key, optional sub-capability). A method with no entry
# is refused: the spec says only successfully negotiated capabilities may be
# used, and fail-closed is the only safe default for an agent that can be
# pointed at an arbitrary server.
SERVER_METHODS = {
    "tools/list": ("tools", None),
    "tools/call": ("tools", None),
    "resources/list": ("resources", None),
    "resources/templates/list": ("resources", None),
    "resources/read": ("resources", None),
    "resources/subscribe": ("resources", "subscribe"),
    "resources/unsubscribe": ("resources", "subscribe"),
    "subscriptions/listen": ("resources", "subscribe"),
    "prompts/list": ("prompts", None),
    "prompts/get": ("prompts", None),
    "completion/complete": ("completions", None),
    "logging/setLevel": ("logging", None),
    "tasks/get": ("tasks", None),
    "tasks/result": ("tasks", None),
    "tasks/list": ("tasks", None),
    "tasks/cancel": ("tasks", None),
    "tasks/update": ("tasks", None),
}

# Methods that exist only to establish the lifecycle or to keep it alive.
LIFECYCLE_METHODS = frozenset((
    "initialize", "notifications/initialized", "server/discover", "ping",
))

# Server -> client requests. These are governed by OUR declared capabilities,
# not the server's, and are always subject to a human decision below.
CLIENT_METHODS = frozenset((
    "sampling/createMessage", "elicitation/create", "roots/list",
))


class NegotiationError(Exception):
    """Version or capability negotiation failed; the connection must be closed."""

    def __init__(self, code, message):
        super().__init__(message)
        self.code = code
        self.message = message


def era_of(version):
    """The era for a protocol version. Unknown versions are legacy-shaped
    (initialize handshake) so an old draft still gets a well-defined path."""
    return MODERN if version == MODERN_VERSION else LEGACY


def client_info():
    return {"name": CLIENT_NAME, "version": CLIENT_VERSION}


def client_capabilities(version):
    """What WE offer the server during negotiation.

    Declaring a capability is a promise to handle the corresponding
    server -> client request. Elicitation and sampling are deliberately
    **declared but gated**: the daemon advertises them so servers can use them
    later, while `ElicitationGuard` / `SamplingGuard` enforce the human step.
    roots are legacy-only; sampling/roots are deprecated but still widely
    implemented by 2025-era servers, so declaring them is useful for
    interoperability. Tasks moved to an extension in the modern era.
    """
    era = era_of(version)
    elicitation = {"form": {}, "url": {}}
    if era == MODERN:
        return {
            "elicitation": elicitation,
            "extensions": {TASKS_EXTENSION: {}},
        }
    return {
        "roots": {"listChanged": True},
        "sampling": {},
        "elicitation": elicitation,
        "tasks": {
            "list": {}, "cancel": {},
            "requests": {
                "elicitation": {"create": {}},
                "sampling": {"createMessage": {}},
                "tools": {"call": {}},
            },
        },
    }


def legacy_initialize_params(version=LATEST_LEGACY):
    """Params for a classic `initialize` request."""
    return {
        "protocolVersion": version,
        "capabilities": client_capabilities(version),
        "clientInfo": client_info(),
    }


def with_meta(params, negotiation):
    """Attach the modern-era `_meta` envelope to a request.

    Legacy requests are returned unchanged. An existing `_meta` is merged, not
    replaced, so caller-supplied metadata survives.
    """
    if not negotiation or negotiation.get("era") != MODERN:
        return params
    if params is None:
        return params
    out = copy.deepcopy(params)
    meta = out.get("_meta")
    if not isinstance(meta, dict):
        meta = {}
    meta[META_VERSION] = negotiation.get("protocolVersion") or MODERN_VERSION
    meta[META_CAPABILITIES] = negotiation.get("clientCapabilities") or client_capabilities(MODERN_VERSION)
    meta[META_CLIENT_INFO] = client_info()
    out["_meta"] = meta
    return out


def _discover_result_is_modern(result):
    versions = result.get("supportedVersions") or []
    if isinstance(versions, str):
        versions = [versions]
    return MODERN_VERSION in versions


def _modern_negotiation(result, version=MODERN_VERSION):
    caps = result.get("capabilities")
    if not isinstance(caps, dict):
        caps = {}
    return {
        "era": MODERN,
        "protocolVersion": version,
        "capabilities": caps,
        "clientCapabilities": client_capabilities(version),
        "serverInfo": result.get("serverInfo") or {},
        "instructions": (result.get("instructions") or "")[:4000],
        "ttlMs": result.get("ttlMs"),
        "cacheScope": result.get("cacheScope"),
    }


def _legacy_negotiation(result, proposed):
    agreed = (result.get("protocolVersion") or "").strip() or proposed
    if agreed not in SUPPORTED_VERSIONS:
        raise NegotiationError(
            "UNSUPPORTED_PROTOCOL_VERSION",
            "server answered initialize with unsupported protocolVersion %r" % agreed,
        )
    if era_of(agreed) == MODERN:
        raise NegotiationError(
            "ERA_MISMATCH",
            "a 2026-07-28 server must not answer initialize; use server/discover",
        )
    caps = result.get("capabilities")
    if not isinstance(caps, dict):
        caps = {}
    return {
        "era": LEGACY,
        "protocolVersion": agreed,
        "capabilities": caps,
        "clientCapabilities": client_capabilities(agreed),
        "serverInfo": result.get("serverInfo") or {},
        "instructions": (result.get("instructions") or "")[:4000],
        "ttlMs": None,
        "cacheScope": None,
    }


def negotiate(rpc, timeout=None, mode="auto", pin=None):
    """Decide the era and negotiate capabilities.

    `rpc(method, params=None, timeout=None)` sends one JSON-RPC request and
    returns its `result` dict (raising on a JSON-RPC error).

      mode="auto"   probe `server/discover`; fall back to `initialize` on a
                    legacy server. This is the default.
      mode="legacy" skip the probe (one less round trip for spawn-per-call).
      mode="modern" require the modern era; never fall back.
      pin="X"       require exactly version X; never fall back.

    A recognised modern error (`UnsupportedProtocolVersionError`) means the
    server IS modern, so we retry with a supported version rather than
    downgrading to initialize. Any other probe failure means legacy.
    """
    if mode not in ("auto", "legacy", "modern"):
        raise NegotiationError("BAD_MODE", "unknown negotiation mode: %s" % mode)

    def call(method, params=None):
        try:
            return rpc(method, params, timeout=timeout) or {}
        except TypeError:
            return rpc(method, params) or {}

    if mode in ("auto", "modern"):
        try:
            discovered = call("server/discover")
        except Exception as exc:  # noqa: BLE001 - any non-modern answer means legacy
            message = str(exc)
            if mode == "modern":
                raise NegotiationError("ERA_NEGOTIATION_FAILED", message)
            if "unsupportedprotocolversion" in message.lower() or "-326" in message:
                # A modern server rejected our advertised version. Retry with
                # the version it expects instead of downgrading the era.
                try:
                    discovered = call("server/discover", {"protocolVersion": MODERN_VERSION})
                except Exception as retry_exc:  # noqa: BLE001
                    raise NegotiationError("ERA_NEGOTIATION_FAILED", str(retry_exc))
            else:
                discovered = None
        if isinstance(discovered, dict) and _discover_result_is_modern(discovered):
            if pin and pin != MODERN_VERSION:
                raise NegotiationError(
                    "ERA_NEGOTIATION_FAILED",
                    "server does not offer pinned protocol version %s" % pin,
                )
            return _modern_negotiation(discovered, MODERN_VERSION)
        if mode == "modern":
            raise NegotiationError(
                "ERA_NEGOTIATION_FAILED",
                "server/discover did not advertise %s" % MODERN_VERSION,
            )
        if pin and pin != LATEST_LEGACY:
            raise NegotiationError(
                "ERA_NEGOTIATION_FAILED",
                "server is legacy and cannot honour pinned version %s" % pin,
            )

    proposed = pin or LATEST_LEGACY
    if proposed not in SUPPORTED_VERSIONS:
        raise NegotiationError("UNSUPPORTED_PROTOCOL_VERSION", "unsupported pin: %s" % proposed)
    try:
        result = call("initialize", legacy_initialize_params(proposed))
    except TypeError:
        result = rpc("initialize", legacy_initialize_params(proposed)) or {}
    return _legacy_negotiation(result, proposed)


def capability_allows(negotiation, method):
    """`(allowed, reason)` for one outgoing method. Fail-closed.

    This is the enforcement point for the spec rule "Only use capabilities
    that were successfully negotiated". A server that did not declare `tools`
    must never receive `tools/call`, even if the agent guessed the name.
    """
    era = (negotiation or {}).get("era") or LEGACY
    if method == "server/discover":
        # The era probe itself must be allowed before an era is decided.
        return True, "discovery"
    if era == MODERN and method in MODERN_REMOVED_METHODS:
        return False, "%s-removed-in-2026-07-28" % method
    if method in LIFECYCLE_METHODS:
        if era == MODERN:
            return False, "%s-is-legacy-only" % method
        return True, "lifecycle"
    caps = (negotiation or {}).get("capabilities") or {}
    if method in CLIENT_METHODS:
        ours = (negotiation or {}).get("clientCapabilities") or {}
        return _client_capability_allows(ours, method)
    if method.startswith("notifications/"):
        base = method[len("notifications/"):]
        if base == "tools/list_changed":
            return _server_capability(caps, "tools", "listChanged", "listChanged")
        if base == "resources/list_changed":
            return _server_capability(caps, "resources", "listChanged", "listChanged")
        if base == "resources/updated":
            return _server_capability(caps, "resources", "subscribe", "subscribe")
        if base == "prompts/list_changed":
            return _server_capability(caps, "prompts", "listChanged", "listChanged")
        return False, "capability-not-negotiated"
    entry = SERVER_METHODS.get(method)
    if entry is None:
        return False, "capability-not-negotiated"
    key, sub = entry
    if key == "tasks":
        return (True, "negotiated") if _has_tasks(caps, era) else (False, "tasks-not-negotiated")
    return _server_capability(caps, key, sub, sub or key)


def _has_tasks(caps, era):
    if era == MODERN:
        ext = caps.get("extensions") or {}
        return TASKS_EXTENSION in ext or "tasks" in caps
    return "tasks" in caps


def _server_capability(caps, key, sub, label):
    value = caps.get(key)
    if value is None:
        return False, "capability-not-negotiated"
    if sub and isinstance(value, dict) and not value.get(sub):
        return False, "%s-not-negotiated" % label
    if sub and not isinstance(value, dict):
        return False, "%s-not-negotiated" % label
    return True, "negotiated"


def _client_capability_allows(ours, method):
    if method == "sampling/createMessage":
        return ("sampling" in ours), "client-sampling"
    if method == "elicitation/create":
        e = ours.get("elicitation") or {}
        return bool(e), "client-elicitation"
    if method == "roots/list":
        return ("roots" in ours), "client-roots"
    return False, "client-capability-not-negotiated"


# --- Elicitation -------------------------------------------------------------

_SENSITIVE_FIELDS = (
    "password", "passwd", "pwd", "api_key", "apikey", "access_token",
    "refresh_token", "secret", "credential", "private_key", "token",
    "payment", "card_number", "cvv", "otp", "bearer",
)


def validate_form_schema(schema, message=""):
    """MUST NOT let a server ask for secrets through form mode (spec).

    Returns `(allowed, reason)`. Form answers pass through the client and can
    end up in the model context; secrets belong in URL mode.
    """
    text = " ".join(str(part) for part in (
        message, (schema or {}).get("title", ""), (schema or {}).get("description", ""),
    )).lower()
    props = (schema or {}).get("properties") or {}
    for name in props:
        text += " " + str(name).lower()
    for field in _SENSITIVE_FIELDS:
        if re.search(r"(?<![a-z])" + re.escape(field) + r"(?![a-z])", text):
            return False, "form-mode-must-not-request-credentials"
    return True, "form-ok"


def validate_url(url):
    """URL mode: `(allowed, host, reason)`. The host must be shown to the user
    and approved before navigation."""
    from urllib.parse import urlsplit
    try:
        parts = urlsplit(url)
    except ValueError:
        return False, "", "malformed-url"
    if parts.scheme not in ("http", "https") or not parts.hostname:
        return False, "", "url-mode-requires-http-or-https"
    return True, parts.hostname.lower(), "url-ok"


ELICITATION_ACTIONS = ("accept", "decline", "cancel")


def elicitation_allowed(action):
    """Only the three spec actions, with an explicit user decision."""
    return action in ELICITATION_ACTIONS


# --- Sampling ----------------------------------------------------------------

_SECRET_RE = re.compile(
    r"(?i)(sk-[a-z0-9_\-]{8,}|gh[pousr]_[a-z0-9]{12,}|github_pat_[a-z0-9_]{20,}"
    r"|AKIA[0-9A-Z]{12,}|-----BEGIN [A-Z ]*PRIVATE KEY-----"
    r"|(?:password|passwd|api[_-]?key|access[_-]?token)\s*[=:]\s*\S+"
    r"|postgres(?:ql)?://\S+)"
)

MAX_SAMPLING_MESSAGES = 32
MAX_SAMPLING_TOKENS = 4096


def scan_sampling_secrets(value):
    """True when a sampling request/response carries credential-shaped text."""
    if isinstance(value, dict):
        return any(scan_sampling_secrets(v) for v in value.values())
    if isinstance(value, list):
        return any(scan_sampling_secrets(v) for v in value)
    return bool(_SECRET_RE.search(str(value)))


def sampling_decision(request, human_approved=False, headless=True):
    """`(allowed, reason)` for one `sampling/createMessage`.

    Default is DENY. The spec only says a human SHOULD be in the loop; a
    headless agent must not turn that SHOULD into automatic allow — that is the
    exact path used by the server-side prompt-injection / credential-exfiltration
    attack (arXiv 2601.17549). Every request is tagged as server-originated so
    the UI can distinguish it from a user message.
    """
    messages = request.get("messages") or []
    if not isinstance(messages, list) or not messages:
        return False, "empty-sampling-request"
    if len(messages) > MAX_SAMPLING_MESSAGES:
        return False, "too-many-sampling-messages"
    max_tokens = request.get("maxTokens")
    if isinstance(max_tokens, (int, float)) and max_tokens > MAX_SAMPLING_TOKENS:
        return False, "sampling-token-budget-exceeded"
    if scan_sampling_secrets(request):
        return False, "sampling-request-contains-credentials"
    if headless or not human_approved:
        return False, "sampling-requires-human-approval"
    return True, "approved-server-originated"


def sampling_origin_label():
    """Origin tag for UI: server-originated prompts must be visually distinct."""
    return "mcp-server-originated"


# --- Tasks (SEP-1686 / SEP-2663, extension in the modern era) ----------------

TASK_ACTIVE = ("working", "input_required")
TASK_TERMINAL = ("completed", "failed", "cancelled")
TASK_STATES = TASK_ACTIVE + TASK_TERMINAL


class TaskLedger:
    """Bounded, TTL-aware task state machine.

    Terminal states are final. `input_required` carries pending input requests;
    a response returns the task to `working`. Polling honours the server's
    `pollIntervalMs` with bounded exponential backoff.
    """

    def __init__(self, max_tasks=128, default_ttl_ms=900_000, max_poll_ms=30_000):
        self.max_tasks = max_tasks
        self.default_ttl_ms = default_ttl_ms
        self.max_poll_ms = max_poll_ms
        self._tasks = {}
        self._order = []

    def create(self, task_id, ttl_ms=None, poll_interval_ms=None):
        if task_id in self._tasks:
            return False, "duplicate-task-id"
        if len(self._tasks) >= self.max_tasks:
            self._evict_oldest_terminal()
        if len(self._tasks) >= self.max_tasks:
            return False, "task-store-full"
        self._tasks[task_id] = {
            "taskId": task_id,
            "status": "working",
            "createdAtMs": None,
            "ttlMs": self.default_ttl_ms if ttl_ms is None else ttl_ms,
            "pollIntervalMs": poll_interval_ms,
            "pollAttempt": 0,
            "inputRequests": [],
            "result": None,
            "error": None,
        }
        self._order.append(task_id)
        return True, "created"

    def update(self, task_id, status, result=None, error=None, input_requests=None):
        task = self._tasks.get(task_id)
        if task is None:
            return False, "unknown-task"
        if task["status"] in TASK_TERMINAL:
            return False, "terminal-state-is-final"
        if status not in TASK_STATES:
            return False, "unknown-task-status"
        task["status"] = status
        task["pollAttempt"] = 0
        if status == "input_required":
            task["inputRequests"] = list(input_requests or [])
        else:
            task["inputRequests"] = []
        if status == "completed":
            task["result"] = result
        if status == "failed":
            task["error"] = error
        return True, "updated"

    def respond(self, task_id):
        """Input supplied: input_required -> working, never a terminal state."""
        task = self._tasks.get(task_id)
        if task is None:
            return False, "unknown-task"
        if task["status"] != "input_required":
            return False, "no-input-required"
        task["status"] = "working"
        task["inputRequests"] = []
        task["pollAttempt"] = 0
        return True, "working"

    def cancel(self, task_id):
        return self.update(task_id, "cancelled")

    def poll_delay_ms(self, task_id):
        task = self._tasks.get(task_id)
        if task is None:
            return 0
        base = task.get("pollIntervalMs") or 1000
        attempt = task["pollAttempt"]
        task["pollAttempt"] = attempt + 1
        delay = min(base * (2 ** min(attempt, 5)), self.max_poll_ms)
        return max(0, int(delay))

    def expire(self, task_id):
        """Discard an expired task. Terminal tasks may be collected after TTL."""
        task = self._tasks.pop(task_id, None)
        if task is None:
            return False
        if task_id in self._order:
            self._order.remove(task_id)
        return True

    def get(self, task_id):
        return copy.deepcopy(self._tasks.get(task_id))

    def _evict_oldest_terminal(self):
        for tid in list(self._order):
            task = self._tasks.get(tid)
            if task and task["status"] in TASK_TERMINAL:
                self._tasks.pop(tid, None)
                self._order.remove(tid)
                return

    def __len__(self):
        return len(self._tasks)


# --- Resource subscriptions --------------------------------------------------

class ResourceWatcher:
    """Bounded subscription set with notification de-duplication.

    `resources/subscribe` is legacy; the modern era uses
    `subscriptions/listen`. Both are refused by `capability_allows` unless the
    server declared the subscription sub-capability.
    """

    def __init__(self, max_uris=256):
        self.max_uris = max_uris
        self._subscribed = set()
        self._last_notification = {}

    def subscribe(self, uri):
        if uri in self._subscribed:
            return False, "already-subscribed"
        if len(self._subscribed) >= self.max_uris:
            return False, "subscription-limit-reached"
        self._subscribed.add(uri)
        return True, "subscribed"

    def unsubscribe(self, uri):
        if uri not in self._subscribed:
            return False, "not-subscribed"
        self._subscribed.discard(uri)
        self._last_notification.pop(uri, None)
        return True, "unsubscribed"

    def on_updated(self, uri, fingerprint=None):
        """True only for a genuinely new update. Repeated identical
        `notifications/resources/updated` events are counted, not re-emitted."""
        if uri not in self._subscribed:
            return False, "unsubscribed-uri"
        key = (uri, fingerprint)
        if self._last_notification.get(uri) == fingerprint and fingerprint is not None:
            return False, "duplicate-notification"
        self._last_notification[uri] = fingerprint
        return True, "updated"

    def list_changed(self):
        """A listChanged notification invalidates fingerprints but keeps subs."""
        self._last_notification.clear()
        return list(self._subscribed)

    def clear(self):
        self._subscribed.clear()
        self._last_notification.clear()

    def __len__(self):
        return len(self._subscribed)


# --- 2026-07-28 stateless follow-up (board 08) -----------------------------

# Methods the 2026-07-28 stateless core removed. Keeping them in an
# era-agnostic capability gate would send undefined methods to a modern
# server. See the official Key Changes for SEP-2575 / SEP-2663.
MODERN_REMOVED_METHODS = frozenset((
    "ping",
    "logging/setLevel",
    "roots/list",
    "notifications/roots/list_changed",
    "resources/subscribe",
    "resources/unsubscribe",
    "tasks/list",
    "tasks/result",
))

RESULT_COMPLETE = "complete"
RESULT_INPUT_REQUIRED = "input_required"
RESULT_TASK = "task"
RESULT_UNKNOWN = "unknown"

NAME_METHODS = frozenset(("tools/call", "resources/read", "prompts/get"))


def parse_result_type(result):
    """Classify one JSON-RPC result under MRTR.

    Every era before 2026-07-28 omits `resultType`; that MUST be treated as
    `complete`, not as a protocol error. An unknown value is fail-closed.
    """
    if not isinstance(result, dict):
        return RESULT_UNKNOWN, [], None, "missing-result"
    kind = result.get("resultType")
    if kind is None or kind == "":
        return RESULT_COMPLETE, [], None, "legacy-omitted-result-type"
    if kind == RESULT_COMPLETE:
        return RESULT_COMPLETE, [], None, "complete"
    if kind == RESULT_TASK:
        return RESULT_TASK, [], result.get("requestState"), "task-handle-poll-tasks-get"
    if kind == RESULT_INPUT_REQUIRED:
        requests = result.get("inputRequests")
        if not isinstance(requests, list):
            requests = []
        return RESULT_INPUT_REQUIRED, requests, result.get("requestState"), "input-required"
    return RESULT_UNKNOWN, [], None, "unknown-result-type"


def roundtrip_retry_params(params, responses, request_state):
    """Retry params for MRTR. The caller MUST allocate a NEW JSON-RPC id.

    `requestState` is opaque and stays inside `_meta`; neither it nor the
    user's answers belong in a log line.
    """
    out = copy.deepcopy(params) if isinstance(params, dict) else {}
    meta = out.get("_meta")
    if not isinstance(meta, dict):
        meta = {}
    if request_state is not None:
        meta["io.modelcontextprotocol/requestState"] = request_state
    out["_meta"] = meta
    out["inputResponses"] = dict(responses) if isinstance(responses, dict) else {}
    return out


def choose_common_version(supported, preferred=MODERN_VERSION):
    """Pick the highest mutually supported version after a -32022 error."""
    if not isinstance(supported, (list, tuple)):
        return None
    if preferred in supported and preferred in SUPPORTED_VERSIONS:
        return preferred
    for version in SUPPORTED_VERSIONS:
        if version in supported:
            return version
    return None


def _encode_header_value(value):
    """Non-ASCII header values use =?base64?{value}?= per the spec."""
    try:
        str(value).encode("ascii")
        return str(value)
    except (UnicodeEncodeError, AttributeError):
        raw = str(value).encode("utf-8")
        return "=?base64?%s?=" % base64.b64encode(raw).decode("ascii")


def standard_headers(method, params, version):
    """The 2026-07-28 standard request headers. Pure function, no I/O."""
    if version != MODERN_VERSION:
        return {}
    headers = {
        "MCP-Protocol-Version": version,
        "Mcp-Method": _encode_header_value(method),
    }
    if method in NAME_METHODS and isinstance(params, dict):
        name = params.get("name") or params.get("uri")
        if name is not None:
            headers["Mcp-Name"] = _encode_header_value(name)
    return headers


def header_consistency(headers, method, params, version):
    """Self-check before a modern POST: the headers must agree with the body."""
    if version != MODERN_VERSION:
        return True, "legacy-no-standard-headers"
    expected = standard_headers(method, params, version)
    for key, value in expected.items():
        if headers.get(key) != value:
            return False, "%s-header-mismatch" % key.lower()
    declared = headers.get("Mcp-Method")
    if declared is not None and declared != _encode_header_value(method):
        return False, "mcp-method-mismatch"
    return True, "headers-consistent"
