import { describe, expect, it, vi } from 'vitest';

import { createEngineReturnedRecovery } from './engine-returned-recovery';

describe('engine returned recovery', () => {
  it('rescans the leftovers first and then recovers the tutorial (Docker was down at start)', async () => {
    const calls: string[] = [];
    const rescan = vi.fn((live: string | undefined) => {
      calls.push(`rescan:${live ?? 'none'}`);
      return Promise.resolve();
    });
    const recover = vi.fn(() => {
      calls.push('tutorial');
      return Promise.resolve();
    });
    const handler = createEngineReturnedRecovery({
      recovery: () => ({ rescanAfterDaemonReturn: rescan }),
      liveSessionId: () => 's-live',
      tutorial: () => ({ recover }),
    });
    await handler();
    expect(calls).toEqual(['rescan:s-live', 'tutorial']);
  });

  it('does not fail when the tutorial or the coordinator is not built yet', async () => {
    const handler = createEngineReturnedRecovery({
      recovery: () => null,
      liveSessionId: () => undefined,
      tutorial: () => null,
    });
    await expect(handler()).resolves.toBeUndefined();
  });
});
