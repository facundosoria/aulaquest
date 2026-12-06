import { ComponentFixture } from '@angular/core/testing';
import { vi } from 'vitest';

/**
 * jsdom has no layout, so CDK's `FocusTrapFactory` would treat every element as
 * hidden and find nothing to focus. Call once per `beforeEach`; pair with
 * `vi.restoreAllMocks()` in `afterEach`.
 */
export function mockOverlayLayout(): void {
  vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(10);
  vi.spyOn(HTMLElement.prototype, 'offsetHeight', 'get').mockReturnValue(10);
}

/** Runs a fixture through change detection, stability, and one macrotask tick. */
export async function settle(fixture: ComponentFixture<unknown>): Promise<void> {
  fixture.detectChanges();
  await fixture.whenStable();
  fixture.detectChanges();
  await new Promise(resolve => setTimeout(resolve));
}

/** Dispatches a keydown for `key` on the currently focused element (or `body`). */
export function press(key: string, shiftKey = false): void {
  const target = document.activeElement ?? document.body;
  target.dispatchEvent(new KeyboardEvent('keydown', { key, shiftKey, bubbles: true }));
}
