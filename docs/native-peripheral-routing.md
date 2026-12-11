# Native peripheral routing

## Operation

The default mouse, keyboard, IME and window routes remain unchanged. In DeX settings,
External Input & Shortcuts exposes the session-only Native Peripheral Routing (Beta)
switch. It is off by default and enabling it directly uses native routing with Android source
masks, without requiring specific vendor names, exclusive device capabilities or
absolute-axis combinations. Android remains responsible for hardware recognition.
There is no separate strict mode or compatibility switch.

Mouse and keyboard retain their existing owner. Other external physical interfaces
use the verified descriptor association lifecycle. When routing is enabled, pen and
touchscreen can choose the external physical display or the host/system route.
A composite descriptor is indivisible and follows the pen target when it reports
pen and touch capabilities. Host/system releases associations owned by the special
peripheral router; a system-created external association is not overwritten.
Existing external associations whose ownership cannot be verified are not seized.
Gamepads retain focused-window routing; virtual and built-in inputs are not taken over.

Settings reflect daemon acknowledgements. The diagnostics panel lists device names,
runtime IDs, source masks, observed display associations and managed binding state.
A foreign visible task on the physical screen is a possible conflict indicator,
not definitive detection of another surface replacing the display content. The
rescan action uses the existing display lifecycle, without forcing another app off
screen. Temporary host-input rescue suspends native peripheral associations.

## Pen data

Local window forwarding carries orientation, tilt, distance, pressure and up to
16 historical MOVE samples per packet when Android supplies them. Historical
coordinates use the same cropped window mapping as current samples. When native
routing is enabled pen hover deduplicates same-timestamp events rather than
imposing the normal 16 ms interval. Finger and ordinary mouse packet formats
remain unchanged. The per-window virtual-display architecture still requires
coordinate mapping and event injection; native association to the physical
desktop is not direct per-app pen passthrough. UHID fallback and Compose-generated
hover may not expose all advanced pen axes.

Mixed finger/pen contact source stabilization is now a default window input
behavior, independent of the optional native peripheral association switch.
Contact identity is maintained from DOWN through UP/CANCEL even when a pen
joins a finger gesture or vice versa. Ordinary mouse events bypass this state
tracking; existing passive hover and scroll policies are retained.
The former pen/finger compatibility preference is no longer consulted.
Verify pen-first and finger-first gestures on built-in touchscreens as well as
external tablets before promoting this change to a release.

## Hardware acceptance checklist (manual)

1. Baseline with native peripheral routing off: USB/Bluetooth mouse, keyboard, scroll,
   IME, multi-window focus, drag, trackpad, disconnect/reconnect.
2. USB touch monitor and pen display: identify source capabilities in diagnostics;
   switch each independently where descriptors differ, then switch a composite
   interface and confirm it follows one target.
3. WPS PDF annotation, a note-taking app and a drawing app: distinguish finger
   and pen, hover, pressure, tilt, eraser, fast strokes and palm rejection where
   Android/app supports them.
4. Test corners and center at 0/90/180/270 degrees, display scaling, overscan,
   different resolutions, fullscreen and resized windows; verify pen alignment.
5. Open a second display application: inspect visible-task hint, stop the other
   application, rescan and verify recovery. Exercise temporary host-input rescue,
   expiry, engine restart and display unplug while holding an input.
6. Compare frame pacing and stroke responsiveness with the default route.

Hardware acceptance requires the actual peripherals and target apps; JVM tests
and APK assembly do not establish their physical behavior.
