/** Normalized travel rather than raw coordinates survives viewport resizing. */
export function toolbarTravel(viewport, child, margin = 8) {
  return Math.max(0, viewport - child - margin * 2);
}
export function toolbarOffset(fraction, viewport, child, margin = 8) {
  return margin + Math.max(0, Math.min(1, fraction)) * toolbarTravel(viewport, child, margin);
}
export function moveToolbar(fraction, delta, viewport, child, margin = 8) {
  const travel = toolbarTravel(viewport, child, margin);
  return travel > 0 && Number.isFinite(delta) ? Math.max(0, Math.min(1, fraction + delta / travel)) : fraction;
}
export function toolbarPopover(rect, width, height, vw, vh, margin = 8) {
  const below = rect.bottom + margin;
  const above = rect.top - margin - height;
  return {
    x: Math.max(margin, Math.min(vw - width - margin, rect.left + (rect.width - width) / 2)),
    y: Math.max(margin, Math.min(vh - height - margin, below + height <= vh - margin ? below : above)),
  };
}
