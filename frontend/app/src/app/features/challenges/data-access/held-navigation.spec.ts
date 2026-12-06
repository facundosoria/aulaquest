import { Injector, runInInjectionContext, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Navigation, Router } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HeldNavigationRef, injectHeldNavigation } from './held-navigation';

describe('injectHeldNavigation', () => {
  const currentNavigation = signal<Partial<Navigation> | null>(null);
  let navigateByUrl: ReturnType<typeof vi.fn>;

  function create(): HeldNavigationRef {
    navigateByUrl = vi.fn(() => Promise.resolve(true));
    TestBed.configureTestingModule({
      providers: [{ provide: Router, useValue: { currentNavigation, navigateByUrl } }],
    });
    return runInInjectionContext(TestBed.inject(Injector), () => injectHeldNavigation());
  }

  beforeEach(() => currentNavigation.set(null));

  it('replays a held back link with its router state', async () => {
    const held = create();
    currentNavigation.set({
      trigger: 'imperative',
      extras: { state: { nodeHandBack: { nodeId: 'n-1' } } },
    });

    expect(held.hold('/courses/c-1/map')).toBe(true);
    held.confirm();
    await Promise.resolve();

    expect(navigateByUrl).toHaveBeenCalledWith('/courses/c-1/map', {
      state: { nodeHandBack: { nodeId: 'n-1' } },
      info: undefined,
      browserUrl: undefined,
    });
    expect(held.pending()).toBeNull();
  });

  it("replaces the restored history entry when the browser's Back was held", () => {
    const held = create();
    currentNavigation.set({ trigger: 'popstate', extras: {} });

    held.hold('/challenges');
    held.confirm();

    expect(navigateByUrl).toHaveBeenCalledWith(
      '/challenges',
      expect.objectContaining({ replaceUrl: true }),
    );
  });

  it('keeps the first navigation while the confirmation is open', () => {
    const held = create();

    expect(held.hold('/a')).toBe(true);
    expect(held.hold('/b')).toBe(false);
    expect(held.pending()?.url).toBe('/a');
  });

  it('drops the held navigation on cancel', () => {
    const held = create();
    held.hold('/a');

    held.cancel();
    held.confirm();

    expect(held.pending()).toBeNull();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('lets an allowed navigation through and swallows its rejection', async () => {
    const held = create();
    let fail!: () => void;
    const running = held.runUnguarded(
      () =>
        new Promise<boolean>((_resolve, reject) => {
          fail = (): void => reject(new Error('chunk'));
        }),
    );

    expect(held.isBypassed()).toBe(true);
    fail();

    await expect(running).resolves.toBe(false);
    expect(held.isBypassed()).toBe(false);
  });
});
