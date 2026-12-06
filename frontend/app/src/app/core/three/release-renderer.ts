import type { WebGLRenderer } from 'three';

/**
 * Frees a WebGL renderer and gives its context back to the browser.
 *
 * `WebGLRenderer.dispose()` releases the programs, buffers and listener wiring, but it does **not**
 * lose the context: the canvas keeps it alive until the garbage collector reaches it. Browsers cap
 * the number of live contexts (16 in Chrome) and evict the oldest one when the cap is reached, which
 * is how a map that has been open for a while goes black after the student visits enough 3D screens.
 * `forceContextLoss()` is the call that actually returns the context, so every teardown needs both.
 *
 * Detach any `webglcontextlost` listener in the caller before calling this: losing the context
 * notifies it, and a screen that treats a loss as "WebGL unavailable" would flash its fallback
 * while it is being torn down.
 *
 * @param renderer renderer to free; `null` and `undefined` are ignored so a repeated teardown is safe
 */
export function releaseRenderer(renderer: WebGLRenderer | null | undefined): void {
  if (!renderer) return;
  try {
    // An already lost context (the browser may have evicted it) throws on some drivers.
    renderer.forceContextLoss();
  } catch {
    // The context was already gone: dispose below still frees what the renderer holds.
  }
  renderer.dispose();
}
