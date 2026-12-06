import { firstValueFrom, of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { ShellPreloadStrategy } from './shell-preload.strategy';

describe('ShellPreloadStrategy', () => {
  const strategy = new ShellPreloadStrategy();

  it('loads the routes flagged for the sidebar', async () => {
    const load = vi.fn(() => of('loaded'));

    const result = await firstValueFrom(
      strategy.preload({ path: 'courses', data: { preload: true } }, load),
    );

    expect(load).toHaveBeenCalledTimes(1);
    expect(result).toBe('loaded');
  });

  it('leaves every other route to load on demand', async () => {
    const load = vi.fn(() => of('loaded'));

    expect(await firstValueFrom(strategy.preload({ path: 'admin' }, load))).toBeNull();
    expect(
      await firstValueFrom(strategy.preload({ path: 'roadmap', data: { preload: false } }, load)),
    ).toBeNull();
    expect(load).not.toHaveBeenCalled();
  });
});
