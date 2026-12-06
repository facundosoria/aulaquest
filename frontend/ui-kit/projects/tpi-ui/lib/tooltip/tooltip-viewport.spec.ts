import { OverlayContainer } from '@angular/cdk/overlay';
import { ViewportRuler } from '@angular/cdk/scrolling';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericTooltip } from './tooltip';

@Component({
  imports: [GenericTooltip],
  template: `<div style="overflow: hidden">
    <generic-tooltip text="A long explanation for the selected challenge" [position]="side()">
      <select aria-label="Challenge">
        <option>Challenge one</option>
      </select>
    </generic-tooltip>
  </div>`,
})
class ViewportHost {
  readonly side = signal<'top' | 'bottom' | 'left' | 'right'>('top');
}

function rect(x: number, y: number, width: number, height: number): DOMRect {
  return {
    x,
    y,
    top: y,
    left: x,
    right: x + width,
    bottom: y + height,
    width,
    height,
    toJSON: () => ({}),
  } as DOMRect;
}

describe('GenericTooltip viewport placement (E-10)', () => {
  afterEach(() => vi.restoreAllMocks());

  function setup(width: number, origin: DOMRect, preferred: 'top' | 'bottom' | 'left' | 'right') {
    const height = 240;
    const viewport = rect(0, 0, width, height);
    const ruler = TestBed.inject(ViewportRuler);
    vi.spyOn(ruler, 'getViewportRect').mockReturnValue(viewport);
    vi.spyOn(ruler, 'getViewportSize').mockReturnValue({ width, height });
    vi.spyOn(ruler, 'getViewportScrollPosition').mockReturnValue({ top: 0, left: 0 });
    vi.spyOn(document.documentElement, 'clientWidth', 'get').mockReturnValue(width);
    vi.spyOn(document.documentElement, 'clientHeight', 'get').mockReturnValue(height);
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: HTMLElement,
    ) {
      if (this.tagName === 'GENERIC-TOOLTIP') return origin;
      if (this.classList.contains('cdk-overlay-container')) return viewport;
      if (this.classList.contains('cdk-overlay-pane'))
        return rect(0, 0, Math.min(240, width - 16), 40);
      return rect(0, 0, 0, 0);
    });
    const fixture = TestBed.createComponent(ViewportHost);
    fixture.componentInstance.side.set(preferred);
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    select.focus();
    fixture.detectChanges();
    fixture.detectChanges();
    const bubble = TestBed.inject(OverlayContainer)
      .getContainerElement()
      .querySelector<HTMLElement>('[role="tooltip"]')!;
    return { fixture, select, bubble };
  }

  it.each([
    ['top', 140, 0, 'bottom'],
    ['bottom', 140, 220, 'top'],
    ['left', 0, 100, 'right'],
    ['right', 280, 100, 'left'],
  ] as const)('flips %s away from the viewport edge', (preferred, x, y, resolved) => {
    const { fixture, select, bubble } = setup(320, rect(x, y, 40, 20), preferred);
    expect(bubble.classList).toContain(`pos-${resolved}`);
    expect(fixture.nativeElement.contains(bubble)).toBe(false);
    expect(select.getAttribute('aria-describedby')).toContain(bubble.id);
    expect(document.activeElement).toBe(select);
  });

  it.each([320, 160])(
    'pushes a tooltip inside a %ipx viewport without moving the trigger',
    width => {
      const { select, bubble } = setup(width, rect(0, 100, 120, 20), 'top');
      const pane = bubble.closest('.cdk-overlay-pane') as HTMLElement;
      expect(pane.style.pointerEvents).toBe('none');
      const wrapper = pane.parentElement!;
      expect(pane.style.left, wrapper.style.cssText).toBe('8px');
      expect(bubble.classList).toContain('pos-top');
      expect(document.activeElement).toBe(select);
    },
  );

  it('allows moving from the trigger into the detached bubble without hiding it', () => {
    const { fixture, bubble } = setup(320, rect(140, 100, 40, 20), 'top');
    const host = fixture.nativeElement.querySelector('generic-tooltip') as HTMLElement;
    host.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    host.dispatchEvent(new MouseEvent('mouseleave', { relatedTarget: bubble }));
    bubble.dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(bubble.isConnected).toBe(true);
    expect(bubble.classList).toContain('hoverable');
  });
});
