import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { overlayTrigger } from './overlay-focus.directive';

describe('overlayTrigger', () => {
  let first: HTMLButtonElement;
  let second: HTMLButtonElement;

  beforeEach(() => {
    first = document.createElement('button');
    second = document.createElement('button');
    second.innerHTML = '<span class="label">B</span>';
    document.body.append(first, second);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    first.remove();
    second.remove();
    // Consume any pointer record left by the test.
    overlayTrigger(document);
  });

  const pointerDown = (target: HTMLElement): void => {
    target.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
  };

  it('records the clicked control even when another one still has focus', () => {
    first.focus();
    pointerDown(second.querySelector<HTMLElement>('.label')!);

    expect(overlayTrigger(document)).toBe(second);
  });

  it('uses the focused element for a keyboard activation after an older pointerdown', () => {
    pointerDown(second);
    first.focus();
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

    expect(overlayTrigger(document)).toBe(first);
  });

  it('ignores a pointerdown that is no longer part of the current interaction', () => {
    const now = vi.spyOn(performance, 'now');
    now.mockReturnValue(1000);
    pointerDown(second);
    first.focus();
    now.mockReturnValue(5000);

    expect(overlayTrigger(document)).toBe(first);
  });

  it('consumes the pointer record so it cannot win a second time', () => {
    pointerDown(second);
    first.focus();
    expect(overlayTrigger(document)).toBe(second);
    expect(overlayTrigger(document)).toBe(first);
  });

  it('returns null when nothing is focused and there was no pointer', () => {
    (document.activeElement as HTMLElement | null)?.blur();
    overlayTrigger(document);
    expect(overlayTrigger(document)).toBeNull();
  });
});
