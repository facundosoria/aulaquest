import { DOCUMENT } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { DESKTOP_MEDIA_QUERY, DesktopViewportService } from './desktop-viewport.service';

type ChangeListener = (event: MediaQueryListEvent) => void;

interface FakeMediaQuery {
  readonly list: Pick<MediaQueryList, 'matches'> & {
    addEventListener(type: string, listener: ChangeListener): void;
  };
  emit(next: boolean): void;
}

/** A media query list the test can flip, as the browser does on a resize or a rotation. */
function fakeMediaQuery(matches: boolean): FakeMediaQuery {
  const listeners: ChangeListener[] = [];
  return {
    list: {
      matches,
      addEventListener: (_type, listener): void => {
        listeners.push(listener);
      },
    },
    emit: (next): void => {
      for (const listener of listeners) listener({ matches: next } as MediaQueryListEvent);
    },
  };
}

function serviceWith(matchMedia: unknown): DesktopViewportService {
  TestBed.configureTestingModule({
    providers: [{ provide: DOCUMENT, useValue: { defaultView: { matchMedia } } }],
  });
  return TestBed.inject(DesktopViewportService);
}

describe('DesktopViewportService', () => {
  it('asks for a wide screen with a precise pointer', () => {
    const matchMedia = vi.fn(() => fakeMediaQuery(true).list);

    serviceWith(matchMedia);

    expect(matchMedia).toHaveBeenCalledWith(DESKTOP_MEDIA_QUERY);
    expect(DESKTOP_MEDIA_QUERY).toBe('(min-width: 1024px) and (pointer: fine)');
  });

  it('calls matchMedia on the window, as the browser requires', () => {
    const matchMedia = vi.fn(() => fakeMediaQuery(true).list);

    serviceWith(matchMedia);

    expect(matchMedia.mock.contexts[0]).toBe(TestBed.inject(DOCUMENT).defaultView);
  });

  describe('first reading', () => {
    it('is desktop when the query matches', () => {
      const service = serviceWith(() => fakeMediaQuery(true).list);

      expect(service.isDesktop()).toBe(true);
    });

    it('is not desktop on a phone, a tablet or a small window', () => {
      const service = serviceWith(() => fakeMediaQuery(false).list);

      expect(service.isDesktop()).toBe(false);
    });

    it('is desktop when the browser has no matchMedia, as in a test DOM', () => {
      const service = serviceWith(undefined);

      expect(service.isDesktop()).toBe(true);
    });
  });

  describe('changes of the viewport', () => {
    it('stops being desktop when the window gets too small', () => {
      const query = fakeMediaQuery(true);
      const service = serviceWith(() => query.list);

      query.emit(false);

      expect(service.isDesktop()).toBe(false);
    });

    it('is desktop again when the window grows back', () => {
      const query = fakeMediaQuery(false);
      const service = serviceWith(() => query.list);

      query.emit(true);

      expect(service.isDesktop()).toBe(true);
    });
  });
});
