// A single continuous chapter timeline, shared by the DOM and WebGL stage.
export const clamp = (v, lo = 0, hi = 1) => Math.max(lo, Math.min(hi, v));
export const mix = (a, b, t) => a + (b - a) * t;
export const ease = t => { t = clamp(t); return t * t * (3 - 2 * t); };
export const damp = (from, to, dt, rate = 8) => mix(from, to, 1 - Math.exp(-Math.max(0, dt) * rate));

export function chapterProgress(scrollY, anchors) {
  if (anchors.length < 2) return 0;
  const y = clamp(scrollY, anchors[0], anchors[anchors.length - 1]);
  for (let i = 0; i < anchors.length - 1; i++) {
    if (y <= anchors[i + 1]) return i + clamp((y - anchors[i]) / Math.max(1, anchors[i + 1] - anchors[i]));
  }
  return anchors.length - 1;
}

// Hold the composition at both ends; overlap adjacent chapters without a dead zone.
export function chapterWeights(progress, count) {
  const p = clamp(progress, 0, count - 1);
  const i = Math.min(count - 1, Math.floor(p));
  const f = ease((p - i - .12) / .76);
  return Array.from({ length: count }, (_, j) => j === i ? 1 - f : j === i + 1 ? f : 0);
}

export function scenePresence(distance) {
  return 1 - ease((Math.abs(distance) - .08) / .92);
}
