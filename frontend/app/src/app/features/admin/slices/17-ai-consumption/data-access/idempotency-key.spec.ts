import { IdempotencyKeyTracker } from './idempotency-key';

describe('IdempotencyKeyTracker', () => {
  function sequentialKeys(): () => string {
    let next = 0;
    return () => `key-${++next}`;
  }

  it('reuses the key when the same payload is sent again, so a retry is not applied twice', () => {
    const tracker = new IdempotencyKeyTracker(sequentialKeys());

    const first = tracker.keyFor({ amountUsd: '20.0000', reason: 'Recarga' });
    const retry = tracker.keyFor({ amountUsd: '20.0000', reason: 'Recarga' });

    expect(first).toBe('key-1');
    expect(retry).toBe('key-1');
  });

  it('issues a new key when the payload changes, so the service does not answer 409', () => {
    const tracker = new IdempotencyKeyTracker(sequentialKeys());

    tracker.keyFor({ amountUsd: '20.0000', reason: 'Recarga' });
    const changed = tracker.keyFor({ amountUsd: '25.0000', reason: 'Recarga' });

    expect(changed).toBe('key-2');
  });

  it('issues a new key for the same payload once the previous submission succeeded', () => {
    const tracker = new IdempotencyKeyTracker(sequentialKeys());

    tracker.keyFor({ amountUsd: '20.0000', reason: 'Recarga' });
    tracker.reset();
    const next = tracker.keyFor({ amountUsd: '20.0000', reason: 'Recarga' });

    expect(next).toBe('key-2');
  });

  it('generates UUIDs by default', () => {
    const key = new IdempotencyKeyTracker().keyFor({ amountUsd: '1' });

    expect(key).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  });
});
