/** A bounded background surface and its original, continuous texture origin. */
export interface LayerRenderWindow {
  width: number;
  left: number;
  translate: number;
  backgroundPosition: number;
}

/**
 * Keeps two viewports plus the left review margin around the camera. The window moves in
 * viewport-sized steps; only its transform changes between steps. Compensating the background
 * origin preserves every texel without stretching the artwork or repainting it every frame.
 * `fullWidth` remains the authoritative right edge, including finite shorelines.
 */
export function layerRenderWindow(
  camera: number,
  viewportWidth: number,
  fullWidth: number,
  leftReach: number,
): LayerRenderWindow {
  const viewport = Math.max(1, Math.ceil(viewportWidth));
  const offset = Math.max(0, Math.floor(camera / viewport) * viewport);
  return {
    width: Math.max(0, Math.min(fullWidth - offset, 2 * viewport + leftReach + 2)),
    left: offset - leftReach,
    translate: -camera,
    backgroundPosition: leftReach - offset,
  };
}
