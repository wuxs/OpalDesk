# AI automation and MCP implementation plan

## Source audit and boundaries

The Android application is `:helper`; the Java shell daemon is `:bridge`; Android receiving client is `:receiver`. Keep the privileged Binder service and its caller UID/signature verification unchanged. Use the existing `BridgeClient` status, scene and remote status flows for read-only observations. Do not start a daemon from an automation request. Use the existing workspace/controller path for mutations, including window transitions and surface readiness; do not treat Binder acceptance as completion.

## Implementation order

1. Automation gateway: explicit typed tool registry, read-only state, bounded state waits, capability reporting; no new runtime work when disabled.
2. Transport: helper-side loopback Streamable HTTP endpoint, version negotiation, initialize/list/call and protocol tests; validate Host/Origin, authorization and request sizes, cap concurrent connections, close on disable/service destruction. No arbitrary shell or unauthenticated local access.
3. Settings: explicit enable (off by default), independent random credentials, permissions, rotation/revocation, bounded redacted audit; copy configuration without logging secrets.
4. Semantic mutations: use the existing app catalog and workspace controllers; validate identity and scene generation, preserve animation/input pathways and distinguish accepted/completed. Add display capture only with existing supported capture capability; respect secure surfaces. Input must use per-display routing, never globally redirect coordinates.
5. Trace and regression: bounded event buffer, monotonic clock, opt-in trace, state-based waits and assertions; no pressure tests without explicit consent.
6. P1: reuse existing TLS primitives with independent MCP authorization, explicit pairing and pin validation; OpalCast proxy must not inherit casting trust. Reuse production workspace, dock, widgets and layout stores; expose semantic node IDs only when valid and return unsupported for unavailable third-party trees.
7. Validate JVM tests, helper and receiver builds, on-device loopback handshake, authorization/revocation, real window/display/input/cast regression and disabled overhead before release.

## Local implementation

The local preview provides a helper-side loopback HTTP endpoint on port 8766, an ephemeral 256-bit bearer credential, Host/Origin validation, bounded request parsing and workers, and a bounded in-memory audit buffer. Enable it explicitly from the console settings while the daemon is connected; disable it to revoke the credential. It is also stopped on daemon disconnect or BridgeService destruction. It is never automatically enabled after process restart. Window control, capture and input are separate optional session permissions and are off by default. Credential rotation retains the current session permissions; disabling revokes access, but already dispatched production operations cannot be recalled.

The preview accepts the MCP 2025 handshake family with a stateless JSON response transport. No SSE notification stream or remote OAuth flow is implemented. Runtime snapshots are observations of independently updated flows, not atomic daemon transactions.

| Permission | Tools |
| --- | --- |
| Diagnostics (default) | `runtime.get_state`, `device.get_capabilities`, `window.list`, `window.get_state`, `display.list`, `cast.get_state`, `state.wait_for_scene_after`, `state.wait_for_window`, `trace.begin`, `trace.read`, `trace.end`, `diagnostics.get_events`, `audit.list`, `test.check_runtime` |
| Window control | `app.list`, `app.launch`, `window.action`, `window.set_frame` |
| Capture | `capture.window`, `capture.display` |
| Input | `input.key`, `input.tap` |

Window operations require the most recent scene sequence. App launch uses the active workspace catalog. Window operations are dispatched through existing controllers; `dispatched` does not mean that a visual transition has completed. Use `state.wait_for_window` or a fresh `window.get_state` to verify. The latter reports first-frame readiness. Stage mode routes focus and snapping through its own controller; other Stage mutations currently return unsupported. Floating window restore after a snap may require explicit frame placement.

Capture returns bounded JPEG content from a fresh, rendered managed virtual display; it never falls back to cached or frozen previews. Secure-capable/protected displays, missing display metadata, and physical displays are refused. Input requires a focused verified live window. Taps additionally require the matching daemon, use content-pixel coordinates, and validate Task/display identity and geometry in the daemon before injection. General swipe/text entry are not exposed.

Trace is opt-in, lasts at most two minutes, and uses a bounded in-memory ring with monotonic timestamps. It records state snapshots, first-frame/detach signals and tool outcomes; state flows are conflated and the trace is not an exhaustive low-level event recorder. Diagnostic log metadata omits raw messages. Current-session audit is bounded and not persisted. No raw tokens, application contents, or request bodies are logged by the MCP transport.

For a local development client, enable the service, copy the sensitive connection configuration from the settings card, and forward the same port:

```sh
adb forward tcp:8766 tcp:8766
```

Connect to `http://127.0.0.1:8766/mcp` and provide the copied `Authorization: Bearer …` header. The settings panel exposes separate copy actions for the URL, token, ADB forwarding command, JSON configuration and Codex TOML snippet. The Codex snippet references the host environment variable `OPALDESK_MCP_TOKEN` rather than embedding the secret. Merge the snippet into the existing client configuration rather than replacing it. Use a client that supports the handshake-era Streamable HTTP JSON response transport. Never paste the credential into source, issue trackers, or logs. Disabling the preview or confirming token rotation invalidates the old token; enabling it again creates a new one.

## Regression validation

After enabling MCP and forwarding its port, set the copied token as the host environment variable, then run:

```sh
python3 scripts/mcp-smoke.py
```

The smoke test checks initialization, discovery, live daemon state, runtime invariants and trace lifecycle. To exercise a disposable, currently floating live window, grant window control and explicitly pass its ID:

```sh
python3 scripts/mcp-smoke.py --exercise-window 123
```

The optional exercise maximizes the selected window, waits for the state transition, and attempts restoration only if its Task/display identity and state still match. It reports checks in JSON and never prints the token or private state. Do not use it while actively manipulating the selected window.

JVM verification exercises authentication, Host/Origin rejection, discovery, scoped permissions, state calls, bounded waits, trace revocation and runtime checks. Physical Android/ADB MCP client interoperability, real gesture/capture verification, and performance measurements are still required before release. LAN TLS, per-client pairing, OpalCast proxy, full Stage/Dock/widget/layout controls, UI-tree tools, persistent audit, and P1/P2 workflows remain outstanding.
