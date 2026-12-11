#!/usr/bin/env python3
"""Local MCP smoke test. Uses a token from the environment; never prints it."""
import argparse
import http.client
import json
import os
import sys


class Client:
    def __init__(self, port, token):
        self.port = port
        self.token = token
        self.request_id = 0

    def request(self, method, params=None, notification=False):
        self.request_id += 1
        body = {"jsonrpc": "2.0", "method": method}
        if not notification:
            body["id"] = self.request_id
        if params is not None:
            body["params"] = params
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=15)
        try:
            conn.request("POST", "/mcp", json.dumps(body), {
                "Authorization": "Bearer " + self.token,
                "Content-Type": "application/json",
                "Accept": "application/json, text/event-stream",
                "MCP-Protocol-Version": "2025-11-25",
            })
            response = conn.getresponse()
            data = response.read(2_000_001)
            if notification and response.status == 202:
                return {}
            if response.status != 200 or len(data) > 2_000_000:
                raise RuntimeError("HTTP " + str(response.status))
            value = json.loads(data)
            if value.get("id") != self.request_id or "error" in value:
                raise RuntimeError("RPC failure: " + method)
            return value["result"]
        finally:
            conn.close()

    def tool(self, name, args=None):
        result = self.request("tools/call", {"name": name, "arguments": args or {}})
        if result.get("isError"):
            raise RuntimeError("Tool rejected: " + name)
        return json.loads(result["content"][0]["text"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8766)
    parser.add_argument("--exercise-window", type=int, metavar="WINDOW_ID",
                        help="Explicitly authorize maximize and restore of one floating window")
    args = parser.parse_args()
    token = os.environ.get("OPALDESK_MCP_TOKEN")
    if not token:
        parser.error("set OPALDESK_MCP_TOKEN to the current session token")
    client = Client(args.port, token)
    report = {"checks": []}

    def check(name, condition):
        report["checks"].append({"name": name, "passed": bool(condition)})
        if not condition:
            raise RuntimeError("check failed: " + name)

    def window_state(window_id):
        scene = client.tool("window.list")
        return scene, next((w for w in scene["windows"] if w["windowId"] == window_id), None)

    trace_id = None
    try:
        init = client.request("initialize", {
            "protocolVersion": "2025-11-25", "capabilities": {},
            "clientInfo": {"name": "opaldesk-smoke", "version": "1"},
        })
        check("initialize", init["protocolVersion"] == "2025-11-25")
        client.request("notifications/initialized", notification=True)
        names = {t["name"] for t in client.request("tools/list")["tools"]}
        check("required_tools", {"runtime.get_state", "window.list", "test.check_runtime",
                                "trace.begin", "trace.read", "trace.end"} <= names)
        check("daemon_connected", client.tool("runtime.get_state")["daemon"]["connected"])
        check("runtime_invariants", client.tool("test.check_runtime")["outcome"] == "passed")
        trace_id = client.tool("trace.begin")["traceId"]
        client.tool("cast.get_state")
        if args.exercise_window is not None:
            check("window_grant", "window.action" in names)
            wid = args.exercise_window
            scene, window = window_state(wid)
            check("floating_window", window is not None and window["presentation"] == "FLOATING"
                  and window["state"] == "LIVE")
            identity = (window["taskId"], window["displayId"])
            sequence = scene["sequence"]
            dispatched = client.tool("window.action", {"windowId": wid, "sequence": sequence, "action": "maximize"})
            check("maximize_dispatched", dispatched["outcome"] == "dispatched")
            try:
                waited = client.tool("state.wait_for_window", {"windowId": wid, "after": sequence,
                                     "condition": "maximized", "timeoutMs": 10000})
                check("maximize_observed", waited["outcome"] == "matched")
            finally:
                # Restore only the same verified target in the expected state, never an arbitrary window.
                latest, current = window_state(wid)
                if current and (current["taskId"], current["displayId"]) == identity and current["presentation"] == "MAXIMIZED":
                    restored = client.tool("window.action", {"windowId": wid, "sequence": latest["sequence"], "action": "restore"})
                    check("restore_dispatched", restored["outcome"] == "dispatched")
                    check("restore_observed", client.tool("state.wait_for_window", {
                        "windowId": wid, "after": latest["sequence"], "condition": "floating",
                        "timeoutMs": 10000})["outcome"] == "matched")
                else:
                    check("restore_target_safe", False)
        client.tool("trace.end", {"traceId": trace_id})
        trace = client.tool("trace.read", {"traceId": trace_id, "after": 0})
        check("trace_stopped", not trace["running"])
        check("trace_events", len(trace["events"]) >= 2)
        trace_id = None
        report["passed"] = True
    except Exception as exc:
        report["passed"] = False
        # Do not dump server bodies, headers, exception reprs or private window state.
        report["error"] = type(exc).__name__
    finally:
        if trace_id is not None:
            try:
                client.tool("trace.end", {"traceId": trace_id})
            except Exception:
                pass
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
