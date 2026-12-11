# External navigation gestures — R1

## Scope and design

Opt-in, persisted, off by default. Available for physical external monitor
Presentation and direct extended desktop hosts, not the phone desktop,
wireless TV or OpalCast virtual sessions. It is independent of native
peripheral routing and desktop backdrop multi-finger gestures.

1. Reserve a configurable outer rail (4–24dp, default 8dp, bounded by viewport size)
   outside the Compose content using existing overscan margins. Existing
   overscan is never reduced; disabling restores the original margins. No extra top margin.
2. Accept only native, nonvirtual, single-finger touchscreen DOWNs in the
   rail. Corners/top rail are not gesture targets. Do not intercept,
   cancel, replay or delay a content-area touch.
3. Use direction and distance thresholds; an upward swipe with a stationary
   hold of 320ms opens overview on release. Commit at most one action on UP.
   CANCEL, multitouch, tool changes, focus loss, disable or geometry changes
   invalidate the candidate.
4. Route commands through the owning workspace, using its modal/IME,
   focused-window Back, minimize-all, overview and focus actions. In Stage
   Manager, Home follows the existing non-destructive overview behavior
   rather than exiting Stage Manager and discarding task groups. Horizontal
   switching stays within its active group.
5. Edge motion draws a lightweight, non-interactive arrow overlay with
   progress and fade-out; no extra reserved space or view hierarchy.
6. Optional four-finger downward swipe (off by default) is limited to the
   current fullscreen window. Four fingers must join within 250ms, then
   each travel at least 64dp predominantly downward. The original stream
   is cancelled once recognized; exit fullscreen on release, never close
   the app. It can conflict with in-app four-finger gestures; disable it
   when using apps that require them.

## Manual acceptance

- Toggle off: unchanged layout, normal touchscreen, stylus, mouse, phone
  trackpad, remote cast and multi-finger gestures.
- Toggle on: check bottom/left/right/top Dock, auto-hide pull-out, floating
  orb, icon drag, menu bar, stage rail, window resizing and fullscreen.
  Start gestures only outside content; confirm taps and swipes inside
  every toolbar and app remain delivered normally.
- Test Back with app, IME, modal and empty desktop; Home and overview with
  visible/minimized windows; horizontal switch with one/multiple windows;
  repeat in Stage Manager.
- Verify rotation, overscan, disconnect/reconnect, disable during swipe,
  second finger/pen, cancellation and failed/diagonal gestures.
- Android/OEM system gestures may preempt events before this host receives
  them; no global gesture-exclusion or OEM-specific API is used.

JVM tests validate thresholds, reserved regions and default preference.
Actual display hardware and UI interactions require physical acceptance.
