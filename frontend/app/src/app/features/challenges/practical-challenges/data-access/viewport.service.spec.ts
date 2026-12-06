import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import {
  COARSE_POINTER_QUERY,
  DESKTOP_REFRESH_DEBOUNCE_MS,
  DESKTOP_WIDTH_QUERY,
  FINE_POINTER_QUERY,
  MATCH_MEDIA,
  MAX_TOUCH_POINTS,
  PointerCapabilities,
  coarsePointerFrom,
  resolveIsDesktop,
  ViewportService,
} from './viewport.service';

/**
 * Minimal MediaQueryList that keeps registered change listeners, so tests can
 * simulate pointer capability changes deterministically.
 */
class FakeMediaQueryList implements MediaQueryList {
  matches: boolean;
  readonly media: string;
  onchange: ((this: MediaQueryList, ev: MediaQueryListEvent) => unknown) | null = null;
  private readonly changeListeners = new Set<EventListener>();

  constructor(media: string, matches: boolean) {
    this.media = media;
    this.matches = matches;
  }

  addListener(listener: ((this: MediaQueryList, ev: MediaQueryListEvent) => unknown) | null): void {
    this.onchange = listener;
  }

  removeListener(
    listener: ((this: MediaQueryList, ev: MediaQueryListEvent) => unknown) | null,
  ): void {
    if (this.onchange === listener) {
      this.onchange = null;
    }
  }

  addEventListener<K extends keyof MediaQueryListEventMap>(
    type: K,
    listener: (this: MediaQueryList, ev: MediaQueryListEventMap[K]) => unknown,
    options?: boolean | AddEventListenerOptions,
  ): void;
  addEventListener(
    type: string,
    listener: EventListenerOrEventListenerObject,
    options?: boolean | AddEventListenerOptions,
  ): void;
  addEventListener(type: string, listener: EventListenerOrEventListenerObject): void {
    if (type === 'change' && typeof listener === 'function') {
      this.changeListeners.add(listener);
    }
  }

  removeEventListener<K extends keyof MediaQueryListEventMap>(
    type: K,
    listener: (this: MediaQueryList, ev: MediaQueryListEventMap[K]) => unknown,
    options?: boolean | EventListenerOptions,
  ): void;
  removeEventListener(
    type: string,
    listener: EventListenerOrEventListenerObject,
    options?: boolean | EventListenerOptions,
  ): void;
  removeEventListener(type: string, listener: EventListenerOrEventListenerObject): void {
    if (typeof listener === 'function') {
      this.changeListeners.delete(listener);
    }
  }

  dispatchEvent(_event: Event): boolean {
    return true;
  }

  /**
   * Updates the query result and notifies the registered change listeners.
   */
  setMatches(matches: boolean): void {
    if (this.matches === matches) {
      return;
    }
    this.matches = matches;
    const event = new Event('change');
    this.changeListeners.forEach(listener => listener(event));
    this.onchange?.call(this, event as MediaQueryListEvent);
  }
}

interface QueryRegistry {
  readonly queries: Map<string, FakeMediaQueryList>;
  readonly matchMedia: (query: string) => MediaQueryList | null;
  /**
   * Sets the result of a query, creating it on demand. When `notify` is true
   * the change listeners are invoked immediately.
   */
  set(query: string, matches: boolean, notify?: boolean): FakeMediaQueryList;
}

const createQueryRegistry = (): QueryRegistry => {
  const queries = new Map<string, FakeMediaQueryList>();
  return {
    queries,
    matchMedia: (query: string) => queries.get(query) ?? null,
    set(query: string, matches: boolean, notify = true): FakeMediaQueryList {
      const existing = queries.get(query);
      if (!existing) {
        const mql = new FakeMediaQueryList(query, matches);
        queries.set(query, mql);
        return mql;
      }
      if (notify) {
        existing.setMatches(matches);
      } else {
        existing.matches = matches;
      }
      return existing;
    },
  };
};

describe('resolveIsDesktop', () => {
  it('treats coarse as mobile even when a fine pointer is also reported', () => {
    const capabilities: PointerCapabilities = {
      hasFinePointer: true,
      hasCoarsePointer: true,
      hasDesktopWidth: true,
    };
    expect(resolveIsDesktop(capabilities)).toBe(false);
  });

  it('treats coarse-only touch devices as mobile regardless of width', () => {
    const capabilities: PointerCapabilities = {
      hasFinePointer: false,
      hasCoarsePointer: true,
      hasDesktopWidth: true,
    };
    expect(resolveIsDesktop(capabilities)).toBe(false);
  });

  it('treats fine-pointer devices as desktop', () => {
    const capabilities: PointerCapabilities = {
      hasFinePointer: true,
      hasCoarsePointer: false,
      hasDesktopWidth: false,
    };
    expect(resolveIsDesktop(capabilities)).toBe(true);
  });

  it('falls back to the viewport width when pointer capabilities are unknown', () => {
    expect(
      resolveIsDesktop({ hasFinePointer: false, hasCoarsePointer: false, hasDesktopWidth: true }),
    ).toBe(true);
    expect(
      resolveIsDesktop({ hasFinePointer: false, hasCoarsePointer: false, hasDesktopWidth: false }),
    ).toBe(false);
  });
});

describe('coarsePointerFrom', () => {
  it('keeps the coarse query decisive even with a fine pointer reported', () => {
    expect(coarsePointerFrom(true, true, 0)).toBe(true);
  });

  it('ignores touch points when a fine pointer is reported', () => {
    expect(coarsePointerFrom(true, false, 10)).toBe(false);
  });

  it('falls back to touch points only when no pointer capability is reported', () => {
    expect(coarsePointerFrom(false, false, 5)).toBe(true);
    expect(coarsePointerFrom(false, false, 0)).toBe(false);
  });
});

describe('ViewportService', () => {
  let registry: QueryRegistry;

  const configureWith = (registryToUse: QueryRegistry, touchPoints = 0): void => {
    TestBed.configureTestingModule({
      providers: [
        { provide: MATCH_MEDIA, useValue: registryToUse.matchMedia },
        { provide: MAX_TOUCH_POINTS, useValue: touchPoints },
      ],
    });
  };

  beforeEach(() => {
    registry = createQueryRegistry();
  });

  it('reports mobile on a coarse-only phone, even with a wide viewport', () => {
    registry.set(FINE_POINTER_QUERY, false);
    registry.set(COARSE_POINTER_QUERY, true);
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(false);
  });

  it('reports mobile on a coarse touch device that also reports fine', () => {
    registry.set(FINE_POINTER_QUERY, true);
    registry.set(COARSE_POINTER_QUERY, true);
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(false);
  });

  it('reports desktop on a fine-pointer laptop', () => {
    registry.set(FINE_POINTER_QUERY, true);
    registry.set(COARSE_POINTER_QUERY, false);
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(true);
  });

  it('reports desktop via the width fallback when pointer queries are unavailable', () => {
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(true);
  });

  it('defaults to desktop when the viewport API reports nothing', () => {
    TestBed.configureTestingModule({
      providers: [{ provide: MATCH_MEDIA, useValue: (): MediaQueryList | null => null }],
    });

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(true);
  });

  it('reflects pointer capability changes immediately', () => {
    registry.set(FINE_POINTER_QUERY, false);
    registry.set(COARSE_POINTER_QUERY, true);
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(false);

    registry.set(FINE_POINTER_QUERY, true);
    registry.set(COARSE_POINTER_QUERY, false);
    expect(service.isDesktop()).toBe(true);

    registry.set(COARSE_POINTER_QUERY, true);
    expect(service.isDesktop()).toBe(false);
  });

  it('debounces window resize refreshes', () => {
    vi.useFakeTimers();
    try {
      registry.set(FINE_POINTER_QUERY, true);
      registry.set(COARSE_POINTER_QUERY, false);
      registry.set(DESKTOP_WIDTH_QUERY, true);
      configureWith(registry);

      const service = TestBed.inject(ViewportService);
      expect(service.isDesktop()).toBe(true);

      registry.set(FINE_POINTER_QUERY, false, false);
      registry.set(COARSE_POINTER_QUERY, true, false);
      window.dispatchEvent(new Event('resize'));

      expect(service.isDesktop()).toBe(true);

      vi.advanceTimersByTime(DESKTOP_REFRESH_DEBOUNCE_MS + 1);
      expect(service.isDesktop()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('reacts to a debounced orientation change', () => {
    vi.useFakeTimers();
    try {
      registry.set(FINE_POINTER_QUERY, true);
      registry.set(COARSE_POINTER_QUERY, false);
      registry.set(DESKTOP_WIDTH_QUERY, true);
      configureWith(registry);

      const service = TestBed.inject(ViewportService);
      expect(service.isDesktop()).toBe(true);

      registry.set(FINE_POINTER_QUERY, false, false);
      registry.set(COARSE_POINTER_QUERY, true, false);
      window.dispatchEvent(new Event('orientationchange'));

      vi.advanceTimersByTime(DESKTOP_REFRESH_DEBOUNCE_MS + 1);
      expect(service.isDesktop()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('treats an old touch-only webview as mobile via the touch-points fallback', () => {
    registry.set(FINE_POINTER_QUERY, false);
    registry.set(COARSE_POINTER_QUERY, false);
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry, 5);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(false);
  });

  it('uses the width fallback when no touch points are reported either', () => {
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry, 0);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(true);
  });

  it('keeps a fine-pointer touch laptop as desktop despite touch points', () => {
    registry.set(FINE_POINTER_QUERY, true);
    registry.set(COARSE_POINTER_QUERY, false);
    registry.set(DESKTOP_WIDTH_QUERY, true);
    configureWith(registry, 10);

    const service = TestBed.inject(ViewportService);
    expect(service.isDesktop()).toBe(true);
  });
});
