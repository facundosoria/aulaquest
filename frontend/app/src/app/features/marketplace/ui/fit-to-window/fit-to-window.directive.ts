import { DOCUMENT } from '@angular/common';
import {
  DestroyRef,
  Directive,
  ElementRef,
  afterNextRender,
  afterRenderEffect,
  booleanAttribute,
  inject,
  input,
  signal,
} from '@angular/core';

import { MARKET_FIXED_VIEWPORT_QUERY } from '../../../../core/layout/market-viewport.constants';

/** Smallest zoom, as in the showcase: below it the text would no longer be readable. */
const MIN_SCALE = 0.45;
/**
 * Ratio between the window and its viewport from which the user has zoomed the browser in (the
 * window frame alone leaves it just above 1 at 100 %). `devicePixelRatio` is not used: it also
 * grows with the operating system's display scaling, which nobody asked to undo.
 */
const BROWSER_ZOOM_THRESHOLD = 1.05;
/** The fit stops once the zoom that fits is this close to the smallest one that does not. */
const FIT_PRECISION = 0.01;
/**
 * Part of a pixel the page may run past its area and still fit: a browser zoom leaves rounding
 * noise, but a whole pixel past the area already shows its scrollbar.
 */
const PIXEL_TOLERANCE = 0.05;
/** Zooms one fit may try; the search halves the gap, so a dozen already lands within precision. */
const MAX_FIT_STEPS = 24;

/**
 * Shrinks a market page with `zoom` until it fits the screen, as the showcase does with its cards:
 * on the market's desktop viewport (`MARKET_FIXED_VIEWPORT_QUERY`, where the shell stops scrolling
 * for a host with `data-market-viewport`) the page fits when it can. `zoom`
 * scales lengths, not percentages, so the page still fills its width. Outside that viewport
 * (phones, narrow or short windows) the page keeps its full size and scrolls like every market
 * page, so its text reflows instead of getting tiny (WCAG 1.4.10).
 *
 * The page is fitted to its `data-market-viewport` host, the area the shell leaves under its
 * header; without one, to the window.
 *
 * The value of the directive says what is on screen: give it a new string whenever the height of
 * the page may change (another tab, page, status, language...). The window size, the header and
 * the page's own size are followed on their own.
 *
 * A user who zoomed the browser in asked for bigger text: the page is never shrunk below its
 * full size then, it scrolls inside its area instead (WCAG 1.4.4, Resize Text).
 *
 * The whole search runs at once, on the element's own style, after Angular has rendered: it never
 * asks Angular for another render, so it cannot trip its limit on repeated refreshes (NG0103).
 *
 * Use it on the page itself, not on a dialog: a dialog inside it would be drawn smaller too.
 */
@Directive({ selector: '[appFitToWindow]' })
export class FitToWindowDirective {
  /** What changes the height of the page; a new value fits it again. */
  readonly content = input('', { alias: 'appFitToWindow' });
  /** Media query where the page fits the screen; outside it, it scrolls. */
  readonly fitFrom = input(MARKET_FIXED_VIEWPORT_QUERY);
  /**
   * The page also reaches the foot of its area when its content is shorter, at any zoom: a pager
   * at the end of the page then stays at the same height, as in the shop.
   */
  readonly fitFill = input(false, { transform: booleanAttribute });

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly document = inject(DOCUMENT);
  /** Bumped by the window, the header or the page changing size: fits the page again. */
  private readonly resized = signal(0);

  constructor() {
    const view = this.document.defaultView;
    const destroyRef = inject(DestroyRef);
    const refit = (): void => this.resized.update(n => n + 1);
    afterNextRender(() => {
      if (!view) return;
      view.addEventListener('resize', refit);
      destroyRef.onDestroy(() => view.removeEventListener('resize', refit));
      if (typeof ResizeObserver === 'undefined') return;
      const page = this.host.nativeElement;
      const area = page.closest<HTMLElement>('[data-market-viewport]');
      // The page (content that renders late: the kit pager, an image), the area and what shares it
      // (the shell's top bar, the market header loading its data). A fit that changes nothing
      // leaves their sizes as they were, so this never loops.
      const observer = new ResizeObserver(refit);
      observer.observe(page);
      if (area) {
        observer.observe(area);
        for (const child of Array.from(area.children)) {
          if (child !== page && !child.contains(page)) observer.observe(child);
        }
      }
      destroyRef.onDestroy(() => observer.disconnect());
    });
    afterRenderEffect(() => {
      this.resized();
      this.content();
      const media = this.fitFrom();
      // Without matchMedia (a test DOM) the page behaves as on a narrow screen.
      const fits = typeof view?.matchMedia === 'function' && view.matchMedia(media).matches;
      if (fits) this.fit();
      else this.apply(1, null);
    });
  }

  /**
   * The largest zoom at which the page fits its area. A smaller page is also wider, so its text
   * takes fewer lines: the first guess, scaled by what is missing, falls short, and the gap to the
   * last zoom that overflowed is halved until it is closed. Each try sets the style and measures it
   * at once (the browser lays the page out on the read), so nothing is drawn until it is done.
   */
  private fit(): void {
    const floor = this.browserZoomed() ? 1 : MIN_SCALE;
    let fitted = 0;
    let overflowed = Number.POSITIVE_INFINITY;
    let scale = 1;
    for (let step = 0; step < MAX_FIT_STEPS; step++) {
      this.apply(scale, this.fitFill() ? this.fillTarget(scale) : null);
      const overflow = this.overflow();
      if (overflow > 0) {
        overflowed = scale;
        if (scale <= floor) break;
        scale =
          fitted > 0 ? (fitted + scale) / 2 : Math.max(floor, scale * this.shrinkRatio(overflow));
      } else {
        fitted = scale;
        if (scale >= 1 || overflowed - scale < FIT_PRECISION) return;
        scale = Math.min(1, (scale + overflowed) / 2);
      }
    }
    // Out of tries, or at the smallest scale: the last scale that fitted, if any did.
    if (fitted > 0) this.apply(fitted, this.fitFill() ? this.fillTarget(fitted) : null);
  }

  /** Whether the user zoomed the browser in: the window is wider than the viewport it shows. */
  private browserZoomed(): boolean {
    const view = this.document.defaultView;
    if (!view || view.innerWidth <= 0 || view.outerWidth <= 0) return false;
    return view.outerWidth / view.innerWidth > BROWSER_ZOOM_THRESHOLD;
  }

  /**
   * Sets the zoom and the minimum height of the page on its own style.
   * @param scale zoom of the page
   * @param minHeight minimum height in the page's own pixels, or `null` for none
   */
  private apply(scale: number, minHeight: number | null): void {
    const style = this.host.nativeElement.style;
    style.zoom = scale === 1 ? '' : String(scale);
    style.minHeight = minHeight === null ? '' : `${minHeight}px`;
  }

  /**
   * Height that takes the page to the foot of its area at `scale`, in the page's own pixels.
   * @param scale zoom of the page
   */
  private fillTarget(scale: number): number | null {
    const page = this.host.nativeElement;
    const area = page.closest<HTMLElement>('[data-market-viewport]');
    if (!area) return null;
    const padding = parseFloat(getComputedStyle(area).paddingBottom) || 0;
    const room = area.getBoundingClientRect().bottom - padding - page.getBoundingClientRect().top;
    return room > 0 ? Math.floor(room / scale) : null;
  }

  /** Pixels the page runs past the bottom of its area: 0 when everything fits. */
  private overflow(): number {
    const page = this.host.nativeElement;
    const area = page.closest<HTMLElement>('[data-market-viewport]');
    if (!area) {
      const root = this.document.documentElement;
      return Math.max(0, root.scrollHeight - root.clientHeight);
    }
    const padding = parseFloat(getComputedStyle(area).paddingBottom) || 0;
    const bottom = area.getBoundingClientRect().bottom - padding;
    const past = page.getBoundingClientRect().bottom - bottom;
    return past > PIXEL_TOLERANCE ? Math.ceil(past) : 0;
  }

  /**
   * First guess of the zoom change: the page, the only part of the screen that grows, gives up
   * what it runs past its area.
   * @param overflow pixels the page runs past its area
   */
  private shrinkRatio(overflow: number): number {
    const height = this.host.nativeElement.getBoundingClientRect().height;
    return height > overflow ? (height - overflow) / height : 0;
  }
}
