#!/usr/bin/env python3
"""minis-cap: offline, one-call capabilities for the agent.

Every action is a real standard-library implementation, not a command template.
Output is one bounded JSON object so a tool result never floods the context.
No network, no shell-out, no third-party dependency.
"""
from __future__ import annotations

import ast
import base64
import csv
import difflib
import hashlib
import io
import json
import math
import operator
import os
import re
import secrets
import string
import sys
import time
import urllib.parse
import uuid
import zipfile
from datetime import datetime, timezone

MAX_OUT = 4096
MAX_INPUT = 200_000

ACTIONS = (
    "catalog", "hash", "codec", "csv", "json", "regex", "diff", "math",
    "unit", "time", "uuid", "password", "jwt", "archive", "text",
)


def emit(action, ok, result, **extra):
    payload = {"event": "minis-cap", "action": action, "ok": bool(ok)}
    payload["result"] = str(result)[:MAX_OUT]
    for key, value in extra.items():
        payload[key] = value
    print(json.dumps(payload, ensure_ascii=False, separators=(",", ":")))
    return 0 if ok else 1


def bounded(text):
    return text if len(text) <= MAX_INPUT else text[:MAX_INPUT] + "\n[truncated]"


def read_arg(value):
    """An argument is either a literal or a path to a local file."""
    if os.path.isfile(value):
        with io.open(value, encoding="utf-8", errors="replace") as handle:
            return bounded(handle.read())
    return bounded(value)


def do_catalog(args):
    return emit("catalog", True, ", ".join(ACTIONS), actions=list(ACTIONS))


def do_hash(args):
    alg = (args[0] if args else "sha256").lower()
    text = read_arg(args[1] if len(args) > 1 else "")
    if alg not in ("md5", "sha1", "sha256", "sha512"):
        return emit("hash", False, "use md5|sha1|sha256|sha512")
    digest = hashlib.new(alg, text.encode("utf-8")).hexdigest()
    return emit("hash", True, digest, algorithm=alg, bytes=len(text.encode("utf-8")))


def do_codec(args):
    mode = (args[0] if args else "").lower()
    text = read_arg(args[1] if len(args) > 1 else "")
    try:
        if mode in ("b64e", "b64"):
            out = base64.b64encode(text.encode()).decode()
        elif mode == "b64d":
            out = base64.b64decode(text.encode(), validate=True).decode("utf-8", "replace")
        elif mode == "hexe":
            out = text.encode().hex()
        elif mode == "hexd":
            out = bytes.fromhex(text.strip()).decode("utf-8", "replace")
        elif mode == "urlenc":
            out = urllib.parse.quote(text)
        elif mode == "urldec":
            out = urllib.parse.unquote(text)
        else:
            return emit("codec", False, "use b64e|b64d|hexe|hexd|urlenc|urldec")
    except Exception as exc:
        return emit("codec", False, "codec error: %s" % type(exc).__name__)
    return emit("codec", True, out, mode=mode, chars=len(out))


def do_csv(args):
    mode = (args[0] if args else "head").lower()
    path = args[1] if len(args) > 1 else ""
    if not os.path.isfile(path):
        return emit("csv", False, "not a readable file: %s" % path[:120])
    try:
        with io.open(path, encoding="utf-8", errors="replace", newline="") as handle:
            reader = csv.reader(handle)
            rows = list(reader)
    except Exception as exc:
        return emit("csv", False, "csv parse error: %s" % type(exc).__name__)
    if not rows:
        return emit("csv", True, "", rows=0)
    if mode == "cols":
        return emit("csv", True, ", ".join(rows[0]), columns=len(rows[0]))
    limit = int(args[2]) if len(args) > 2 and args[2].isdigit() else 10
    head = rows[: min(limit + 1, 50)]
    body = "\n".join(" | ".join(row[:12]) for row in head)
    return emit("csv", True, body, rows=len(rows) - 1, showing=len(head) - 1)


def do_json(args):
    mode = (args[0] if args else "keys").lower()
    raw = read_arg(args[1] if len(args) > 1 else "")
    try:
        data = json.loads(raw)
    except Exception as exc:
        return emit("json", False, "invalid json: %s" % type(exc).__name__)
    if mode == "keys":
        keys = sorted(data.keys()) if isinstance(data, dict) else []
        return emit("json", True, ", ".join(map(str, keys)), kind=type(data).__name__)
    key = args[2] if len(args) > 2 else ""
    value = data
    for part in [p for p in key.split(".") if p]:
        if isinstance(value, dict) and part in value:
            value = value[part]
        elif isinstance(value, list) and part.isdigit() and int(part) < len(value):
            value = value[int(part)]
        else:
            return emit("json", False, "path not found: %s" % key[:80])
    out = value if isinstance(value, str) else json.dumps(value, ensure_ascii=False)
    return emit("json", True, out, path=key[:80])


def do_regex(args):
    pattern = args[0] if args else ""
    text = read_arg(args[1] if len(args) > 1 else "")
    try:
        found = list(re.finditer(pattern, text, re.MULTILINE))[:50]
    except re.error as exc:
        return emit("regex", False, "bad pattern: %s" % str(exc)[:120])
    lines = ["%d:%s" % (m.start(), m.group(0)[:120]) for m in found]
    return emit("regex", True, "\n".join(lines), matches=len(found), truncated=len(found) == 50)


def do_diff(args):
    left = read_arg(args[0] if args else "")
    right = read_arg(args[1] if len(args) > 1 else "")
    delta = list(difflib.unified_diff(left.splitlines(), right.splitlines(), lineterm=""))[:200]
    return emit("diff", True, "\n".join(delta), lines=len(delta))


_BINOPS = {
    ast.Add: operator.add, ast.Sub: operator.sub, ast.Mult: operator.mul,
    ast.Div: operator.truediv, ast.Mod: operator.mod, ast.Pow: operator.pow,
    ast.FloorDiv: operator.floordiv,
}
_FUNCS = {
    "sqrt": math.sqrt, "log": math.log, "log10": math.log10, "exp": math.exp,
    "sin": math.sin, "cos": math.cos, "tan": math.tan, "abs": abs,
    "round": round, "floor": math.floor, "ceil": math.ceil,
}


def _safe_eval(node):
    if isinstance(node, ast.Expression):
        return _safe_eval(node.body)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
        return node.value
    if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.UAdd, ast.USub)):
        value = _safe_eval(node.operand)
        return value if isinstance(node.op, ast.UAdd) else -value
    if isinstance(node, ast.BinOp) and type(node.op) in _BINOPS:
        return _BINOPS[type(node.op)](_safe_eval(node.left), _safe_eval(node.right))
    if isinstance(node, ast.Call) and isinstance(node.func, ast.Name) and node.func.id in _FUNCS:
        return _FUNCS[node.func.id](*[_safe_eval(a) for a in node.args])
    raise ValueError("unsupported expression")


def do_math(args):
    expression = " ".join(args)
    if not expression:
        return emit("math", False, "usage: minis-cap math '<expression>'")
    try:
        value = _safe_eval(ast.parse(expression, mode="eval"))
    except Exception as exc:
        return emit("math", False, "cannot evaluate: %s" % type(exc).__name__)
    return emit("math", True, repr(value), expression=expression[:120])


_LENGTH = {"m": 1.0, "km": 1000.0, "cm": 0.01, "mm": 0.001, "mi": 1609.344,
           "ft": 0.3048, "in": 0.0254, "yd": 0.9144}
_MASS = {"kg": 1.0, "g": 0.001, "mg": 0.000001, "lb": 0.45359237, "oz": 0.0283495}
_TIME = {"s": 1.0, "ms": 0.001, "us": 0.000001, "min": 60.0, "h": 3600.0, "d": 86400.0}


def do_unit(args):
    if len(args) < 3:
        return emit("unit", False, "usage: minis-cap unit <value> <from> <to>")
    try:
        value = float(args[0])
    except ValueError:
        return emit("unit", False, "value must be a number")
    src, dst = args[1].lower(), args[2].lower()
    if src.startswith("c") or dst.startswith("c"):
        if src in ("c", "°c") and dst in ("f", "°f"):
            out = value * 9 / 5 + 32
        elif src in ("f", "°f") and dst in ("c", "°c"):
            out = (value - 32) * 5 / 9
        else:
            return emit("unit", False, "temperature pair must be c/f")
        return emit("unit", True, "%.4f" % out, from_unit=src, to_unit=dst)
    for table in (_LENGTH, _MASS, _TIME):
        if src in table and dst in table:
            out = value * table[src] / table[dst]
            return emit("unit", True, "%.6f" % out, from_unit=src, to_unit=dst)
    return emit("unit", False, "unsupported unit pair: %s -> %s" % (src, dst))


def do_time(args):
    raw = args[0] if args else "now"
    if raw == "now":
        now = datetime.now(timezone.utc)
        return emit("time", True, now.isoformat(), epoch_ms=int(now.timestamp() * 1000))
    try:
        parsed = datetime.fromisoformat(raw.replace("Z", "+00:00"))
        if parsed.tzinfo is None:
            parsed = parsed.replace(tzinfo=timezone.utc)
    except ValueError:
        return emit("time", False, "use an ISO-8601 timestamp or 'now'")
    delta = (datetime.now(timezone.utc) - parsed).total_seconds()
    return emit("time", True, parsed.isoformat(), epoch_ms=int(parsed.timestamp() * 1000),
                seconds_from_now=round(delta, 3))


def do_uuid(args):
    return emit("uuid", True, str(uuid.uuid4()))


def do_password(args):
    try:
        length = max(8, min(int(args[0]), 128)) if args else 20
    except ValueError:
        return emit("password", False, "length must be a number")
    alphabet = string.ascii_letters + string.digits + "!@#%_+-"
    return emit("password", True, "".join(secrets.choice(alphabet) for _ in range(length)),
                length=length, entropy_bits=round(length * math.log2(len(alphabet)), 1))


def do_jwt(args):
    token = args[0] if args else ""
    parts = token.split(".")
    if len(parts) != 3:
        return emit("jwt", False, "expected header.payload.signature")
    def decode(part):
        padded = part + "=" * (-len(part) % 4)
        return json.loads(base64.urlsafe_b64decode(padded).decode("utf-8", "replace"))
    try:
        header, payload = decode(parts[0]), decode(parts[1])
    except Exception as exc:
        return emit("jwt", False, "undecodable jwt: %s" % type(exc).__name__)
    warnings = []
    if str(header.get("alg", "")).lower() in ("none", ""):
        warnings.append("alg-none")
    if not parts[2]:
        warnings.append("empty-signature")
    exp = payload.get("exp")
    if isinstance(exp, (int, float)) and exp < time.time():
        warnings.append("expired")
    return emit("jwt", True, json.dumps({"header": header, "payload": payload},
                                        ensure_ascii=False, separators=(",", ":")),
                warnings=warnings, signature_verified=False)


def do_archive(args):
    mode = (args[0] if args else "list").lower()
    path = args[1] if len(args) > 1 else ""
    if not os.path.isfile(path):
        return emit("archive", False, "not a readable file: %s" % path[:120])
    try:
        with zipfile.ZipFile(path) as archive:
            names = archive.namelist()[:200]
    except Exception as exc:
        return emit("archive", False, "not a zip: %s" % type(exc).__name__)
    return emit("archive", True, "\n".join(names), entries=len(names), truncated=len(names) == 200)


def do_text(args):
    mode = (args[0] if args else "stats").lower()
    text = read_arg(args[1] if len(args) > 1 else "")
    if mode == "head":
        n = int(args[2]) if len(args) > 2 and args[2].isdigit() else 20
        return emit("text", True, "\n".join(text.splitlines()[:n]), lines=n)
    lines = text.splitlines()
    words = re.findall(r"\S+", text)
    return emit("text", True, "chars=%d lines=%d words=%d" % (len(text), len(lines), len(words)),
                chars=len(text), lines=len(lines), words=len(words))


DISPATCH = {
    "catalog": do_catalog, "hash": do_hash, "codec": do_codec, "csv": do_csv,
    "json": do_json, "regex": do_regex, "diff": do_diff, "math": do_math,
    "unit": do_unit, "time": do_time, "uuid": do_uuid, "password": do_password,
    "jwt": do_jwt, "archive": do_archive, "text": do_text,
}


def main(argv):
    if not argv or argv[0] in ("-h", "--help", "help"):
        return do_catalog([])
    action = argv[0].lower()
    if action not in DISPATCH:
        return emit(action, False, "unknown action; available: %s" % ", ".join(ACTIONS))
    try:
        return DISPATCH[action](argv[1:])
    except Exception as exc:
        return emit(action, False, "unexpected error: %s" % type(exc).__name__)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
