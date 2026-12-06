import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { WorldEntryPrefetch } from './world-entry-prefetch.service';

function okResponse(): { ok: boolean; arrayBuffer: () => Promise<ArrayBuffer> } {
  return { ok: true, arrayBuffer: () => Promise.resolve(new ArrayBuffer(1)) };
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('WorldEntryPrefetch', () => {
  it('warms the running and general rigs of Adventure Mode once per session', async () => {
    const fetchMock = vi.fn().mockResolvedValue(okResponse());
    vi.stubGlobal('fetch', fetchMock);
    const service = TestBed.inject(WorldEntryPrefetch);

    service.warm();
    service.warm();
    await Promise.resolve();

    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(fetchMock).toHaveBeenCalledWith(
      '/assets/roadmap/world/characters/Rig_Medium_MovementBasic.glb',
    );
    expect(fetchMock).toHaveBeenCalledWith(
      '/assets/roadmap/world/characters/Rig_Medium_General.glb',
    );
  });

  it('never fails the navigation that asked for the warm-up', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('offline')));
    const service = TestBed.inject(WorldEntryPrefetch);

    expect(() => service.warm()).not.toThrow();
    await Promise.resolve();
  });

  it('ignores an answer that is not a file', async () => {
    const fetchMock = vi.fn().mockResolvedValue({ ok: false, arrayBuffer: vi.fn() });
    vi.stubGlobal('fetch', fetchMock);
    const service = TestBed.inject(WorldEntryPrefetch);

    service.warm();
    await Promise.resolve();

    expect(fetchMock).toHaveBeenCalled();
  });
});
