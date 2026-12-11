# Display output and input stability

## Shared rules, independent adapters

The JVM modules (Bridge, Helper, Receiver) consume the same pure Java source in
`shared/input/src`. Preserve separate local/native and encoded output paths.

- `DisplayGeometryCore`: external logical/native size selection, mirror-collapse and
  anisotropic DPI detection, rotation normalization, aspect-fit viewport, frame size.
- `RectInputMatrix`: absolute and relative mapping, bounds, crop and hit testing.
- `DisplayGeometrySnapshot`: immutable remote input target and applied stream geometry.
  Each event reads one snapshot. Mode changes and encoder/Surface transitions invalidate
  the current generation; input is paused while the geometry is changing.
- `ExternalDesktopSession` remains the immutable native display state. External host
  ownership epochs invalidate stale rotation requests and posted trackpad operations.
- `DisplaySink` defines common output capabilities; `EncodedDisplaySink` alone owns
  bitrate, keyframe and encoder Surface controls. Native DP/HDMI never requires an encoder.

Do not merge EDID, Android Presentation/direct display, USB raw frames, TLS/WebSocket,
USB tethering, or vendor input injection into a single implementation. Preserve the
existing transport/protocol and device compatibility decisions. User-selected dimensions,
refresh rate, orientation and scaling remain authoritative on working devices.

## Resource ownership

Transport closure and resource cleanup are distinct, idempotent operations. Closing a
session prevents late VirtualDisplay binding, and cleanup releases the clipboard,
transfers, virtual display, input resources and encoder even if another cleanup step fails.
Surface reconfiguration commits geometry after successful resize/attachment. On failure,
the existing bounded encoder recovery path runs rather than reporting a successful resize.
Input state is reset when display geometry changes, and held keyboard keys retain their
original target.

Geometry generations are local to each endpoint; the existing wire protocol is unchanged.
They are not an end-to-end frame acknowledgment mechanism. Encoder first-frame logs describe
host emission, not proof of rendering on the receiver.

Media commands use a per-session FIFO; mode changes must retain their ordering with
partial resize requests. Do not collapse partial updates unless their semantics are
preserved. Input transactions acquire the session input lock before the geometry lock.
Geometry transitions invalidate input before releasing held state, without retaining
the input lock across encoder creation. Local trackpad and remote mouse cannot both
own an active synthetic drag. Shortcut held state is session-scoped; do not clear
other sessions' key state on a resize.

## Cross-platform verification

`shared/input/test-vectors/display-viewport.tsv` is the common geometry contract for
Bridge JVM, Web/Windows (Windows stages the Web frontend), and native macOS.
Mac retains its existing inclusive pixel-endpoint convention (within one pixel).
Do not change healthy native pointer behavior just to remove that subpixel difference.

Run:

- `bash scripts/verify-android.sh :bridge:test :helper:testDebugUnitTest :receiver:testDebugUnitTest :helper:assembleRelease`
- `node --test site/cast/test/*.test.mjs`
- `swift test --package-path macos/OpalDeskMac --filter CoordinateMapperTests`

Hardware acceptance still requires actual USB-C/HDMI plug/unplug, USB data/ADB, Wi-Fi,
USB tether, Presentation fallback, desktop and mirror switching, high-refresh and 4K
resizing, physical mouse/keyboard, touch, disconnect/reconnect, and long-run checks.
Do not mark user device-specific feedback resolved solely from unit tests.
