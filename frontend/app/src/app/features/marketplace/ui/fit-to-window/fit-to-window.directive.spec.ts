import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { FitToWindowDirective } from './fit-to-window.directive';

@Component({
  imports: [FitToWindowDirective],
  template: `
    <div data-market-viewport>
      <section class="page" [appFitToWindow]="content()" [fitFill]="fill()"></section>
    </div>
  `,
})
class HostComponent {
  readonly content = signal('a');
  readonly fill = signal(false);
}

/** Top of the page and bottom of its area, in window pixels. */
const PAGE_TOP = 100;
const AREA_BOTTOM = 600;

describe('FitToWindowDirective', () => {
  let fixture: ComponentFixture<HostComponent>;
  /** Height of the page content at full size; it shrinks with the zoom, as in a browser. */
  let contentHeight = 0;

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const page = (): HTMLElement => root().querySelector<HTMLElement>('.page')!;
  const zoom = (): number => Number(page().style.zoom || 1);

  /** jsdom lays nothing out: the page and its area report what a browser would. */
  const fakeLayout = (): void => {
    const area = root().querySelector<HTMLElement>('[data-market-viewport]')!;
    vi.spyOn(area, 'getBoundingClientRect').mockReturnValue(new DOMRect(0, 0, 1000, AREA_BOTTOM));
    vi.spyOn(page(), 'getBoundingClientRect').mockImplementation(() => {
      const minHeight = parseFloat(page().style.minHeight) || 0;
      const height = Math.max(contentHeight, minHeight) * zoom();
      return new DOMRect(0, PAGE_TOP, 1000, height);
    });
  };

  const render = async (desktop: boolean): Promise<void> => {
    vi.stubGlobal(
      'matchMedia',
      desktop
        ? (query: string): { matches: boolean; media: string } => ({ matches: true, media: query })
        : undefined,
    );
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    fakeLayout();
    // A new content value runs the fit again, now with the layout above.
    fixture.componentInstance.content.set('b');
    fixture.detectChanges();
    await fixture.whenStable();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [HostComponent] });
    // No browser zoom unless a test says so. jsdom's window sizes are whatever earlier specs of
    // the same run left behind; a ratio above the threshold reads as a zoomed-in browser and the
    // page is never shrunk, so only the full suite failed these cases.
    vi.spyOn(window, 'outerWidth', 'get').mockReturnValue(window.innerWidth);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('keeps the full size where the market scrolls (no desktop viewport)', async () => {
    contentHeight = 2000;
    await render(false);
    expect(zoom()).toBe(1);
    expect(page().style.minHeight).toBe('');
  });

  it('keeps the full size when the page already fits', async () => {
    contentHeight = 400;
    await render(true);
    expect(zoom()).toBe(1);
  });

  it('shrinks the page just enough to fit its area', async () => {
    contentHeight = 800;
    await render(true);
    // 500px of room for 800px of content: 0.625, found within the search precision and the
    // rounding noise the fit lets through (a twentieth of a pixel).
    expect(zoom()).toBeCloseTo(0.625, 2);
    expect(PAGE_TOP + contentHeight * zoom()).toBeLessThanOrEqual(AREA_BOTTOM + 0.05);
  });

  it('never shrinks a page the user zoomed in with the browser (WCAG 1.4.4)', async () => {
    contentHeight = 800;
    // At 200 % the window is twice as wide as the viewport it shows.
    vi.spyOn(window, 'outerWidth', 'get').mockReturnValue(window.innerWidth * 2);
    await render(true);
    expect(zoom()).toBe(1);
  });

  it('never shrinks below the smallest readable zoom', async () => {
    contentHeight = 5000;
    await render(true);
    expect(zoom()).toBe(0.45);
  });

  it('takes a short page to the foot of its area with fitFill', async () => {
    contentHeight = 300;
    fixture = TestBed.createComponent(HostComponent);
    fixture.componentInstance.fill.set(true);
    vi.stubGlobal('matchMedia', (query: string): { matches: boolean; media: string } => ({
      matches: true,
      media: query,
    }));
    fixture.detectChanges();
    fakeLayout();
    fixture.componentInstance.content.set('b');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(zoom()).toBe(1);
    expect(page().style.minHeight).toBe(`${AREA_BOTTOM - PAGE_TOP}px`);
  });
});
