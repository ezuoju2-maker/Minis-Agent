#!/usr/bin/env python3
"""Pure-stdlib contract tests for the MCP protocol layer.

Run locally:  python3 -m unittest discover -s tests -p '*_test.py' -v
Run in CI:    .github/workflows/mcp-protocol.yml
"""

import os
import sys
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(
    ROOT, "app", "src", "main", "assets", "default_mount", "usr", "local", "lib",
    "minis-mcp-cli",
))

from utils import protocol  # noqa: E402


def modern_rpc(calls):
    def rpc(method, params=None, timeout=None):
        calls.append(method)
        if method == "server/discover":
            return {
                "supportedVersions": ["2026-07-28"],
                "capabilities": {"tools": {"listChanged": True}, "resources": {"subscribe": True}},
                "serverInfo": {"name": "modern", "version": "1"},
                "instructions": "modern server",
                "ttlMs": 60000,
            }
        raise AssertionError("modern server must not receive " + method)
    return rpc


def legacy_rpc(calls, version=protocol.LATEST_LEGACY):
    def rpc(method, params=None, timeout=None):
        calls.append(method)
        if method == "server/discover":
            raise RuntimeError("Method not found")
        if method == "initialize":
            return {
                "protocolVersion": version,
                "capabilities": {"tools": {"listChanged": True}},
                "serverInfo": {"name": "legacy", "version": "1"},
            }
        raise AssertionError("unexpected " + method)
    return rpc


class EraAndCapabilitiesTest(unittest.TestCase):

    def test_era_mapping(self):
        self.assertEqual(protocol.MODERN, protocol.era_of("2026-07-28"))
        for v in protocol.LEGACY_VERSIONS:
            self.assertEqual(protocol.LEGACY, protocol.era_of(v))

    def test_legacy_client_declares_real_capabilities(self):
        caps = protocol.client_capabilities("2025-11-25")
        for key in ("roots", "sampling", "elicitation", "tasks"):
            self.assertIn(key, caps)
        self.assertIn("form", caps["elicitation"])
        self.assertIn("url", caps["elicitation"])

    def test_modern_client_uses_extensions_and_drops_deprecated(self):
        caps = protocol.client_capabilities("2026-07-28")
        self.assertIn("elicitation", caps)
        self.assertIn(protocol.TASKS_EXTENSION, caps["extensions"])
        self.assertNotIn("sampling", caps)
        self.assertNotIn("roots", caps)

    def test_initialize_params_are_not_empty(self):
        p = protocol.legacy_initialize_params()
        self.assertEqual(protocol.LATEST_LEGACY, p["protocolVersion"])
        self.assertTrue(p["capabilities"])
        self.assertEqual(protocol.CLIENT_NAME, p["clientInfo"]["name"])

    def test_with_meta_only_for_modern(self):
        neg = protocol._modern_negotiation({"supportedVersions": [protocol.MODERN_VERSION]})
        out = protocol.with_meta({"name": "x", "_meta": {"keep": "me"}}, neg)
        self.assertEqual("me", out["_meta"]["keep"])
        self.assertEqual(protocol.MODERN_VERSION, out["_meta"][protocol.META_VERSION])
        self.assertIn(protocol.META_CAPABILITIES, out["_meta"])
        self.assertIsNone(protocol.with_meta(None, neg))
        legacy = {"era": protocol.LEGACY}
        self.assertNotIn("_meta", protocol.with_meta({"name": "x"}, legacy))


class NegotiationTest(unittest.TestCase):

    def test_auto_detects_modern_without_initialize(self):
        calls = []
        neg = protocol.negotiate(modern_rpc(calls))
        self.assertEqual(protocol.MODERN, neg["era"])
        self.assertEqual(protocol.MODERN_VERSION, neg["protocolVersion"])
        self.assertEqual(["server/discover"], calls)
        self.assertFalse(protocol.capability_allows(neg, "notifications/initialized")[0])

    def test_auto_falls_back_to_initialize_for_legacy(self):
        calls = []
        neg = protocol.negotiate(legacy_rpc(calls))
        self.assertEqual(protocol.LEGACY, neg["era"])
        self.assertEqual(protocol.LATEST_LEGACY, neg["protocolVersion"])
        self.assertIn("initialize", calls)
        self.assertTrue(protocol.capability_allows(neg, "notifications/initialized")[0])

    def test_server_returning_unknown_version_is_rejected(self):
        with self.assertRaises(protocol.NegotiationError) as ctx:
            protocol.negotiate(legacy_rpc([], version="1999-01-01"), mode="legacy")
        self.assertEqual("UNSUPPORTED_PROTOCOL_VERSION", ctx.exception.code)

    def test_server_returning_modern_from_initialize_is_rejected(self):
        with self.assertRaises(protocol.NegotiationError) as ctx:
            protocol.negotiate(legacy_rpc([], version=protocol.MODERN_VERSION), mode="legacy")
        self.assertEqual("ERA_MISMATCH", ctx.exception.code)

    def test_legacy_mode_skips_the_probe(self):
        calls = []
        protocol.negotiate(legacy_rpc(calls), mode="legacy")
        self.assertEqual(["initialize"], calls)

    def test_modern_mode_never_falls_back(self):
        with self.assertRaises(protocol.NegotiationError):
            protocol.negotiate(legacy_rpc([]), mode="modern")

    def test_pin_never_falls_back(self):
        with self.assertRaises(protocol.NegotiationError):
            protocol.negotiate(legacy_rpc([]), pin=protocol.MODERN_VERSION)

    def test_unsupported_protocol_error_is_treated_as_modern(self):
        calls = []
        def rpc(method, params=None, timeout=None):
            calls.append(method)
            if params and params.get("protocolVersion") == protocol.MODERN_VERSION:
                return {"supportedVersions": [protocol.MODERN_VERSION], "capabilities": {}}
            raise RuntimeError("UnsupportedProtocolVersionError")
        neg = protocol.negotiate(rpc)
        self.assertEqual(protocol.MODERN, neg["era"])
        self.assertEqual(2, len(calls))


class CapabilityGateTest(unittest.TestCase):

    def _neg(self, caps, era=protocol.LEGACY):
        return {
            "era": era, "capabilities": caps,
            "clientCapabilities": protocol.client_capabilities(
                protocol.MODERN_VERSION if era == protocol.MODERN else protocol.LATEST_LEGACY),
        }

    def test_tools_requires_negotiation(self):
        self.assertFalse(protocol.capability_allows(self._neg({}), "tools/call")[0])
        self.assertTrue(protocol.capability_allows(self._neg({"tools": {}}), "tools/call")[0])

    def test_unknown_method_is_fail_closed(self):
        allowed, reason = protocol.capability_allows(self._neg({"tools": {}}), "tools/exec")
        self.assertFalse(allowed)
        self.assertEqual("capability-not-negotiated", reason)

    def test_subscribe_subcapability(self):
        self.assertFalse(protocol.capability_allows(
            self._neg({"resources": {}}), "resources/subscribe")[0])
        self.assertTrue(protocol.capability_allows(
            self._neg({"resources": {"subscribe": True}}), "resources/subscribe")[0])

    def test_list_changed_notification(self):
        self.assertFalse(protocol.capability_allows(
            self._neg({"tools": {}}), "notifications/tools/list_changed")[0])
        self.assertTrue(protocol.capability_allows(
            self._neg({"tools": {"listChanged": True}}), "notifications/tools/list_changed")[0])

    def test_tasks_extension_in_modern_era(self):
        modern = self._neg({"extensions": {protocol.TASKS_EXTENSION: {}}}, era=protocol.MODERN)
        self.assertTrue(protocol.capability_allows(modern, "tasks/get")[0])
        legacy = self._neg({"tools": {}}, era=protocol.LEGACY)
        self.assertFalse(protocol.capability_allows(legacy, "tasks/get")[0])

    def test_initialize_not_allowed_in_modern_era(self):
        allowed, reason = protocol.capability_allows(
            self._neg({}, era=protocol.MODERN), "initialize")
        self.assertFalse(allowed)
        self.assertEqual("initialize-is-legacy-only", reason)

    def test_client_capabilities_gate_server_requests(self):
        legacy = self._neg({"tools": {}})
        self.assertTrue(protocol.capability_allows(legacy, "sampling/createMessage")[0])
        self.assertTrue(protocol.capability_allows(legacy, "elicitation/create")[0])
        modern = self._neg({"tools": {}}, era=protocol.MODERN)
        self.assertFalse(protocol.capability_allows(modern, "sampling/createMessage")[0])
        self.assertTrue(protocol.capability_allows(modern, "elicitation/create")[0])


class ElicitationTest(unittest.TestCase):

    def test_form_mode_rejects_credentials(self):
        schema = {"type": "object", "properties": {"api_key": {"type": "string"}}}
        allowed, reason = protocol.validate_form_schema(schema)
        self.assertFalse(allowed)
        self.assertEqual("form-mode-must-not-request-credentials", reason)

    def test_form_mode_allows_ordinary_fields(self):
        schema = {"properties": {"project": {"type": "string"}, "confirm": {"type": "boolean"}}}
        self.assertTrue(protocol.validate_form_schema(schema)[0])

    def test_url_mode_requires_http_and_exposes_host(self):
        self.assertFalse(protocol.validate_url("file:///etc/passwd")[0])
        self.assertFalse(protocol.validate_url("javascript:alert(1)")[0])
        allowed, host, _ = protocol.validate_url("https://login.example.com/oauth?a=1")
        self.assertTrue(allowed)
        self.assertEqual("login.example.com", host)

    def test_only_three_actions(self):
        self.assertTrue(protocol.elicitation_allowed("accept"))
        self.assertTrue(protocol.elicitation_allowed("decline"))
        self.assertTrue(protocol.elicitation_allowed("cancel"))
        self.assertFalse(protocol.elicitation_allowed("auto"))


class SamplingTest(unittest.TestCase):

    def _request(self, text="summarise"):
        return {"messages": [{"role": "user", "content": {"type": "text", "text": text}}],
                "maxTokens": 100}

    def test_headless_is_denied_by_default(self):
        allowed, reason = protocol.sampling_decision(self._request())
        self.assertFalse(allowed)
        self.assertEqual("sampling-requires-human-approval", reason)

    def test_human_approval_allows(self):
        self.assertTrue(protocol.sampling_decision(
            self._request(), human_approved=True, headless=False)[0])

    def test_credentials_are_refused(self):
        request = self._request("key=sk-abcdefghijklmnopqrstuvwxyz")
        self.assertFalse(protocol.sampling_decision(
            request, human_approved=True, headless=False)[0])

    def test_token_budget_is_bounded(self):
        request = self._request()
        request["maxTokens"] = 999999
        self.assertFalse(protocol.sampling_decision(
            request, human_approved=True, headless=False)[0])

    def test_origin_is_tagged(self):
        self.assertEqual("mcp-server-originated", protocol.sampling_origin_label())


class TaskLedgerTest(unittest.TestCase):

    def test_state_machine_and_terminal_states_are_final(self):
        t = protocol.TaskLedger()
        self.assertTrue(t.create("a")[0])
        self.assertTrue(t.update("a", "input_required", input_requests=[{"id": "q"}])[0])
        self.assertTrue(t.respond("a")[0])
        self.assertEqual("working", t.get("a")["status"])
        self.assertTrue(t.update("a", "completed", result={"ok": True})[0])
        self.assertFalse(t.update("a", "working")[0])

    def test_cancel_from_working(self):
        t = protocol.TaskLedger()
        t.create("a")
        self.assertTrue(t.cancel("a")[0])
        self.assertEqual("cancelled", t.get("a")["status"])

    def test_poll_backoff_is_bounded(self):
        t = protocol.TaskLedger(max_poll_ms=5000, default_ttl_ms=1000)
        t.create("a", poll_interval_ms=1000)
        delays = [t.poll_delay_ms("a") for _ in range(8)]
        self.assertEqual(1000, delays[0])
        self.assertTrue(all(d <= 5000 for d in delays))
        self.assertEqual(delays[-1], 5000)

    def test_store_is_bounded(self):
        t = protocol.TaskLedger(max_tasks=2)
        self.assertTrue(t.create("a")[0])
        self.assertTrue(t.create("b")[0])
        self.assertFalse(t.create("c")[0])
        t.update("a", "completed")
        # A terminal task is evicted before a new one when the store is full.
        self.assertTrue(t.create("c")[0])

    def test_unknown_task(self):
        t = protocol.TaskLedger()
        self.assertFalse(t.update("missing", "working")[0])
        self.assertFalse(t.respond("missing")[0])
        self.assertIsNone(t.get("missing"))


class ResourceWatcherTest(unittest.TestCase):

    def test_subscribe_is_idempotent_and_bounded(self):
        w = protocol.ResourceWatcher(max_uris=1)
        self.assertTrue(w.subscribe("file:///a")[0])
        self.assertFalse(w.subscribe("file:///a")[0])
        self.assertFalse(w.subscribe("file:///b")[0])

    def test_duplicate_notifications_are_suppressed(self):
        w = protocol.ResourceWatcher()
        w.subscribe("file:///a")
        self.assertTrue(w.on_updated("file:///a", "hash1")[0])
        self.assertFalse(w.on_updated("file:///a", "hash1")[0])
        self.assertTrue(w.on_updated("file:///a", "hash2")[0])
        self.assertFalse(w.on_updated("file:///b", "hash1")[0])

    def test_list_changed_invalidates_fingerprints(self):
        w = protocol.ResourceWatcher()
        w.subscribe("file:///a")
        w.on_updated("file:///a", "hash1")
        self.assertEqual(["file:///a"], w.list_changed())
        self.assertTrue(w.on_updated("file:///a", "hash1")[0])

    def test_unsubscribe(self):
        w = protocol.ResourceWatcher()
        w.subscribe("file:///a")
        self.assertTrue(w.unsubscribe("file:///a")[0])
        self.assertFalse(w.unsubscribe("file:///a")[0])


class DaemonWiringTest(unittest.TestCase):
    """The contract objects above are useful only if the CLI actually uses
    them. These tests import the shipped daemon/transport modules (the guest
    package root is on sys.path above) and exercise the real call sites."""

    @classmethod
    def setUpClass(cls):
        import daemon  # noqa: F401
        cls.daemon = daemon

    def _modern_rpc(self, calls):
        def rpc(method, params=None, timeout=None):
            calls.append(method)
            if method == "server/discover":
                return {
                    "supportedVersions": [protocol.MODERN_VERSION],
                    "capabilities": {"tools": {"listChanged": True},
                                     "resources": {"subscribe": True}},
                    "serverInfo": {"name": "modern", "version": "1"},
                }
            raise AssertionError("modern server must not receive " + method)
        return rpc

    def _legacy_rpc(self, calls):
        def rpc(method, params=None, timeout=None):
            calls.append(method)
            if method == "server/discover":
                raise RuntimeError("Method not found")
            if method == "initialize":
                return {"protocolVersion": protocol.LATEST_LEGACY,
                        "capabilities": {"tools": {}}}
            raise AssertionError("unexpected " + method)
        return rpc

    def test_daemon_negotiate_delegates_to_the_protocol_layer(self):
        calls = []
        neg = self.daemon.negotiate(self._modern_rpc(calls), 5)
        self.assertEqual(protocol.MODERN, neg["era"])
        self.assertEqual(["server/discover"], calls)
        self.assertIn("tools", neg["capabilities"])
        self.assertTrue(neg["clientCapabilities"])
        calls2 = []
        legacy = self.daemon.negotiate(self._legacy_rpc(calls2), 5)
        self.assertEqual(protocol.LEGACY, legacy["era"])
        self.assertIn("initialize", calls2)

    def test_handshake_skips_initialized_on_modern(self):
        s = self.daemon.MCPServerProcess("x", {})
        sent = []
        s._rpc = self._modern_rpc([])
        s._send = lambda method, params=None, notify=False: sent.append(method)
        s._handshake()
        self.assertEqual(protocol.MODERN, s.negotiated["era"])
        self.assertNotIn("notifications/initialized", sent)

    def test_handshake_sends_initialized_on_legacy(self):
        s = self.daemon.MCPServerProcess("x", {})
        sent = []
        s._rpc = self._legacy_rpc([])
        s._send = lambda method, params=None, notify=False: sent.append(method)
        s._handshake()
        self.assertEqual(protocol.LEGACY, s.negotiated["era"])
        self.assertIn("notifications/initialized", sent)

    def test_modern_requests_carry_the_meta_envelope(self):
        s = self.daemon.MCPServerProcess("x", {})
        s.negotiated = {
            "era": protocol.MODERN,
            "protocolVersion": protocol.MODERN_VERSION,
            "clientCapabilities": protocol.client_capabilities(protocol.MODERN_VERSION),
        }
        sent = []
        s._send = lambda method, params=None, notify=False: (sent.append((method, params)), 1)[1]
        s._read_reply = lambda want_id, timeout=None: {"id": want_id, "result": {}}
        s._rpc("tools/list", {"cursor": "a"})
        self.assertIn("_meta", sent[0][1])
        self.assertEqual(protocol.MODERN_VERSION,
                         sent[0][1]["_meta"][protocol.META_VERSION])

    def test_capability_gate_blocks_unnegotiated_calls(self):
        s = self.daemon.MCPServerProcess("x", {})
        s.negotiated = {"era": protocol.LEGACY, "capabilities": {}, "clientCapabilities": {}}
        with self.assertRaises(self.daemon.MCPError) as ctx:
            s._require("tools/call")
        self.assertEqual("CAPABILITY_NOT_NEGOTIATED", ctx.exception.code)
        s.negotiated["capabilities"] = {"tools": {}}
        s._require("tools/call")

    def test_http_session_exposes_negotiated_capabilities(self):
        class FakeTransport:
            negotiation = {
                "era": protocol.MODERN,
                "protocolVersion": protocol.MODERN_VERSION,
                "capabilities": {"tools": {}},
                "clientCapabilities": {"elicitation": {"form": {}, "url": {}}},
                "serverInfo": {"name": "h"},
                "instructions": "",
            }
        session = self.daemon.MCPHTTPSession("x", {"url": "https://example.invalid"})
        session._transport = FakeTransport()
        self.assertEqual({"tools": {}}, session.negotiated["capabilities"])
        self.assertEqual(protocol.MODERN, session.negotiated["era"])

    def test_tools_response_reports_capabilities_and_era(self):
        import types
        d = self.daemon.DaemonServer("/tmp/port", "/tmp/pid")
        neg = {
            "era": protocol.LEGACY,
            "protocolVersion": protocol.LATEST_LEGACY,
            "capabilities": {"tools": {"listChanged": True}},
            "serverInfo": {"name": "x"},
            "instructions": "",
        }
        class FakePool:
            def call_with_retry(self, name, fn):
                return []
            def peek(self, name):
                return types.SimpleNamespace(negotiated=neg)
            def evict(self, name):
                pass
        d.pool = FakePool()
        reply = d.handle_request({"cmd": "tools", "server": "x"})
        self.assertTrue(reply["ok"])
        self.assertEqual({"tools": {"listChanged": True}}, reply["result"]["capabilities"])
        self.assertEqual(protocol.LEGACY, reply["result"]["era"])

    def test_http_transport_declares_capabilities_not_an_empty_object(self):
        from transport import http
        t = http.HTTPTransport({"url": "https://example.invalid"}, "x")
        captured = []
        def post(method, params=None, notify=False, _raw=False, _oauth_retried=False):
            captured.append((method, params))
            if method == "server/discover":
                raise RuntimeError("Method not found")
            return {"protocolVersion": protocol.LATEST_LEGACY, "capabilities": {"tools": {}}}
        t._post = post
        t.initialize()
        init = [p for m, p in captured if m == "initialize"][0]
        self.assertTrue(init.get("capabilities"))
        self.assertEqual(protocol.LATEST_LEGACY, init["protocolVersion"])
        self.assertNotIn("notifications/initialized", [m for m, _ in captured]
                         if t.negotiation["era"] == protocol.MODERN else [])


class Board08StatelessTest(unittest.TestCase):

    def _daemon_source(self):
        import os
        here = os.path.dirname(os.path.abspath(__file__))
        path = os.path.join(
            here, "..", "app", "src", "main", "assets", "default_mount",
            "usr", "local", "lib", "minis-mcp-cli", "daemon.py")
        with open(path, encoding="utf-8") as handle:
            return handle.read()

    def _kotlin_source(self):
        import os
        here = os.path.dirname(os.path.abspath(__file__))
        path = os.path.join(
            here, "..", "app", "src", "main", "java", "com", "openminis",
            "app", "mcp", "McpProtocolVersions.kt")
        with open(path, encoding="utf-8") as handle:
            return handle.read()

    def test_all_five_final_revisions_are_known_on_every_side(self):
        expected = ("2026-07-28", "2025-11-25", "2025-06-18",
                    "2025-03-26", "2024-11-05")
        self.assertEqual(expected, protocol.SUPPORTED_VERSIONS)
        self.assertIn("2025-03-26", protocol.LEGACY_VERSIONS)
        self.assertEqual("2025-11-25", protocol.LATEST_LEGACY)
        self.assertIn('"2025-03-26"', self._daemon_source())
        self.assertIn('"2025-03-26"', self._kotlin_source())

    def test_modern_removed_methods_are_refused_and_legacy_keeps_them(self):
        full = {"era": protocol.MODERN, "protocolVersion": protocol.MODERN_VERSION,
                "capabilities": {"tools": {}, "resources": {"subscribe": True},
                                "logging": {}, "tasks": {}},
                "clientCapabilities": {"roots": {}, "sampling": {}}}
        old = {"era": protocol.LEGACY, "protocolVersion": "2025-11-25",
               "capabilities": {"tools": {}, "resources": {"subscribe": True},
                                "logging": {}},
               "clientCapabilities": {"roots": {}}}
        for method in protocol.MODERN_REMOVED_METHODS:
            self.assertFalse(protocol.capability_allows(full, method)[0],
                             "modern must refuse %s" % method)
            self.assertEqual("%s-removed-in-2026-07-28" % method,
                             protocol.capability_allows(full, method)[1])
        self.assertTrue(protocol.capability_allows(full, "tools/call")[0])
        self.assertTrue(protocol.capability_allows(full, "server/discover")[0])
        self.assertTrue(protocol.capability_allows(old, "ping")[0])
        self.assertTrue(protocol.capability_allows(old, "resources/subscribe")[0])
        self.assertTrue(protocol.capability_allows(old, "roots/list")[0])

    def test_result_type_classification_is_backward_compatible(self):
        self.assertEqual(protocol.RESULT_COMPLETE,
                         protocol.parse_result_type({"content": []})[0])
        self.assertEqual("legacy-omitted-result-type",
                         protocol.parse_result_type({"content": []})[3])
        self.assertEqual(protocol.RESULT_COMPLETE,
                         protocol.parse_result_type({"resultType": "complete"})[0])
        self.assertEqual(protocol.RESULT_TASK,
                         protocol.parse_result_type({"resultType": "task"})[0])
        self.assertEqual(protocol.RESULT_UNKNOWN,
                         protocol.parse_result_type({"resultType": "weird"})[0])
        self.assertEqual(protocol.RESULT_UNKNOWN, protocol.parse_result_type(None)[0])
        kind, requests, state, reason = protocol.parse_result_type({
            "resultType": "input_required",
            "requestState": "opaque",
            "inputRequests": [{"id": "r1", "kind": "roots/list"}],
        })
        self.assertEqual(protocol.RESULT_INPUT_REQUIRED, kind)
        self.assertEqual(1, len(requests))
        self.assertEqual("opaque", state)

    def test_mrtr_retry_params_keep_state_opaque_and_do_not_mutate(self):
        original = {"name": "send", "arguments": {"to": "a"}, "_meta": {"trace": "t"}}
        out = protocol.roundtrip_retry_params(original, {"r1": "accepted"}, "STATE")
        self.assertEqual("accepted", out["inputResponses"]["r1"])
        self.assertEqual("STATE", out["_meta"]["io.modelcontextprotocol/requestState"])
        self.assertEqual("t", out["_meta"]["trace"])
        self.assertNotIn("inputResponses", original)
        self.assertNotIn("io.modelcontextprotocol/requestState", original["_meta"])

    def test_choose_common_version_never_invents_a_version(self):
        self.assertEqual("2026-07-28",
                         protocol.choose_common_version(["2026-07-28", "2025-11-25"]))
        self.assertEqual("2025-11-25",
                         protocol.choose_common_version(["2025-11-25", "2025-06-18"]))
        self.assertEqual("2025-03-26", protocol.choose_common_version(["2025-03-26"]))
        self.assertIsNone(protocol.choose_common_version(["1900-01-01"]))
        self.assertIsNone(protocol.choose_common_version(None))

    def test_standard_headers_are_body_consistent_and_legacy_is_untouched(self):
        headers = protocol.standard_headers(
            "tools/call", {"name": "send", "arguments": {}}, "2026-07-28")
        self.assertEqual("2026-07-28", headers["MCP-Protocol-Version"])
        self.assertEqual("tools/call", headers["Mcp-Method"])
        self.assertEqual("send", headers["Mcp-Name"])
        self.assertEqual({}, protocol.standard_headers("tools/call", {}, "2025-11-25"))
        ok, reason = protocol.header_consistency(
            headers, "tools/call", {"name": "send"}, "2026-07-28")
        self.assertTrue(ok, reason)
        forged = dict(headers)
        forged["Mcp-Method"] = "tools/list"
        self.assertFalse(protocol.header_consistency(
            forged, "tools/call", {"name": "send"}, "2026-07-28")[0])

    def test_non_ascii_header_values_use_base64_encoding(self):
        headers = protocol.standard_headers(
            "tools/call", {"name": "发送邮件"}, "2026-07-28")
        self.assertTrue(headers["Mcp-Name"].startswith("=?base64?"))
        self.assertTrue(headers["Mcp-Name"].endswith("?="))
        self.assertNotIn("发送邮件", headers["Mcp-Name"])
        self.assertTrue(protocol.header_consistency(
            headers, "tools/call", {"name": "发送邮件"}, "2026-07-28")[0])

    def test_the_http_transport_attaches_standard_headers_only_when_modern(self):
        src_path = __file__
        import os
        root = os.path.dirname(os.path.dirname(os.path.abspath(src_path)))
        path = os.path.join(
            root, "app", "src", "main", "assets", "default_mount",
            "usr", "local", "lib", "minis-mcp-cli", "transport", "http.py")
        with open(path, encoding="utf-8") as handle:
            src = handle.read()
        self.assertIn("protocol.standard_headers(method, body_params, version)", src)
        self.assertIn("protocol.header_consistency(", src)
        self.assertIn("if self.negotiation and not _raw:", src)


if __name__ == "__main__":
    unittest.main()

