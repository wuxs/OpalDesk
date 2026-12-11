# Desktop session coordination

## Admission rules

Modes: IDLE, LOCAL, WIRED, WIRELESS, REMOTE_DESKTOP, REMOTE_APP, MOONLIGHT.

| Current / requested | Local | Wired | Wireless | Remote desktop | Remote app | Moonlight |
|---|---|---|---|---|---|---|
| Idle | Start | Start | Start | Start | Start | Start |
| Local | Keep | Exit first | Exit first | Exit first | Exit first | Exit first |
| Wired | Exit first | Keep | Exit first | Exit first | Exit first | Exit first |
| Wireless | Exit first | Exit first | Keep | Exit first | Exit first | Exit first |
| Remote desktop | Exit first | Exit first | Exit first | Keep | Exit first | Exit first |
| Remote app | Exit first | Exit first | Exit first | Exit first | Keep | Exit first |
| Moonlight | Exit first | Exit first | Exit first | Exit first | Exit first | Keep |

The matrix is the target for session admission. Discovery, listening, idle Moonlight sharing,
background connections and file transfers do not constitute a desktop session.
Physical projection is blocked while a local workspace is alive (including while backgrounded).
Exit that workspace before projecting; no implicit destructive switch is made.

## First implementation

- Pure `DesktopSessionPolicy` defines the matrix and capabilities; `DesktopSessionLease`
  serializes helper-side local and physical workspace admission until Activity destruction.
- `DesktopSessionCoordinator` combines the lease with existing remote daemon status and
  external-session observations. It does not replace transport-specific state or input ownership.
- Main console, local/external Activities, projection service, quick tile, launcher shortcut and
  auto-enter now check the shared admission rules. The external trackpad does not offer an
  immediate switch into local DeX.
- Remote virtual display Activities are not physical displays and are exempt from the physical lease.
  Remote status still takes precedence when reported; this is not an atomic daemon-side handoff.
- Rejected Activities must not release another owner's input, IME or display resources.

## Phase 2 implementation

- Daemon `DesktopOwnership` is authoritative for admission. Local, physical and remote rendering
  acquire an IPC grant identified by a Binder owner and monotonically increasing generation;
  Binder death revokes the grant. OpalCast reserves before resource setup and retains the reservation
  until both setup and disconnect cleanup finish. Moonlight uses its own generation linked to its
  existing exclusive lease. IPv6, LAN and USB OpalCast share this admission path.
- Existing remote desktop/standalone-app coexistence is preserved inside the remote group. Companion,
  catalog and idle sharing do not acquire a desktop reservation.
- IPC protocol 3 requires a render grant on Surface attach/detach. Old generation requests cannot
  detach a new owner's Surface. Per-window holder generations and the serial bind executor remain
  in place; no admission check is added to the frame encode or input motion hot paths.
- Helper phase flow: IDLE, STARTING, ACTIVE, STOPPING, RECOVERING. Exit disposes composition and
  drains Surface, input and low-frequency desktop control queues before releasing the grant.
  Daemon release confirmation is retry-safe. Failed confirmation remains fail-closed; restart
  the engine if retries fail. Binder replacement invalidates the previous renderer.
- Presentation-to-Direct fallback waits for release confirmation. Display-0 fallback is classified
  as local and can be resumed without creating a second renderer. Automatic physical projection
  is reconsidered after release or remote disconnect.
- Main UI, phone trackpad routing and MCP workspace registration consult the shared state/grant.
  Existing phone apps and companion/file transfers do not require a renderer grant.

## Phase 3 implementation

- The final IPC protocol 3 extends the existing ownership gate with bounded physical launch reservations,
  process-token ownership, renderer-ready confirmation and generation-checked window operations.
  Physical launch reservations expire after 12 seconds and are consumed only by the matching
  display and token. The Helper tracks pending, ready and failed launches, with up to three
  automatic retry attempts before a manual launch is required.
- Remote setup waits for preceding desktop cleanup and for the new Compose renderer-ready
  acknowledgement. The acknowledgement confirms renderer initialization, not the first frame of
  every hosted application. Timeouts fail closed and do not keep retrying indefinitely.
- Surface cleanup retains failed detach handles for retry; ownership is not released until
  Daemon cleanup is confirmed. Helper process death uses the same gate and cleanup barrier.
- Window mutations, queued resize and key/motion operations, MCP launch/tap/capture and widget
  preparation are fenced by the renderer grant. Explicit idle console maintenance remains allowed
  without a renderer; global settings are not equivalent to renderer-owned window commands.
- Low-frequency controls and input rescue check the originating session. Video encoding, transport
  and receiver protocols are unchanged; input IPC retains its existing oneway path.

## Acceptance / known boundaries

The implementation uses explicit exit-first rather than automatic destructive switches.
Physical and remote launch reservations now guard the interval before Activity acquisition.
Remote replacement retains the existing transport lifecycle and adds bounded predecessor and
renderer waits. Independent rendering of the same task on multiple desktops remains unsupported.
Actual first-frame delivery, OEM-specific Surface behavior and performance still require hardware
verification. No claim of full end-to-end validation follows from mocked fault injection.

Run `bash scripts/verify-android.sh :bridge:test :helper:testDebugUnitTest :helper:assembleDebug`.
The IPC version change requires installing a matching Helper and restarting its Daemon together.
Before release, validate a physical TV/monitor, Presentation and Direct modes, system Mirror
fallback, cold Helper launch, Binder death, fast attach/detach, remote mode switching and handover,
Moonlight, IPv6, companion background operations, and performance on real devices. Unit tests and
APK build alone do not prove these end-to-end behaviors.
