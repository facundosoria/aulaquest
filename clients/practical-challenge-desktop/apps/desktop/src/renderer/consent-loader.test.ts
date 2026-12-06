import { describe, expect, it, vi } from 'vitest';
import type { ConsentView } from '../shared/ipc';
import { createConsentLoader } from './consent-loader';
const consent: ConsentView = { version: '2026-1', text: 'Consent text' };
function setup() {
  let resolve!: (value: ConsentView) => void;
  let reject!: (error: Error) => void;
  const load = vi.fn(
    () =>
      new Promise<ConsentView>((yes, no) => {
        resolve = yes;
        reject = no;
      }),
  );
  const events: unknown[] = [];
  const loader = createConsentLoader({
    load,
    display: (value) => {
      events.push(value);
    },
    enableAccept: (enabled) => {
      events.push(enabled);
    },
    failed: () => {
      events.push('failed');
    },
  });
  return {
    loader,
    load,
    events,
    resolve: () => {
      resolve(consent);
    },
    reject: () => {
      reject(new Error('unavailable'));
    },
  };
}
describe('consent loading after requirements', () => {
  it('holds a link received before checks, then displays consent before enabling Accept', async () => {
    const h = setup();
    h.loader.update(false, true);
    expect(h.load).not.toHaveBeenCalled();
    expect(h.events).toEqual([false]);
    h.loader.update(true, true);
    expect(h.load).toHaveBeenCalledOnce();
    expect(h.events.at(-1)).toBe(false);
    h.resolve();
    await Promise.resolve();
    expect(h.events.slice(-2)).toEqual([consent, true]);
  });
  it('does not enable Accept for failed or stale consent requests', async () => {
    const failed = setup();
    failed.loader.update(true, true);
    failed.reject();
    await Promise.resolve();
    expect(failed.events).not.toContain(true);
    expect(failed.events).toContain('failed');
    const stale = setup();
    stale.loader.update(true, true);
    stale.loader.update(true, false);
    stale.resolve();
    await Promise.resolve();
    expect(stale.events).not.toContain(consent);
    expect(stale.events).not.toContain(true);
  });
});
