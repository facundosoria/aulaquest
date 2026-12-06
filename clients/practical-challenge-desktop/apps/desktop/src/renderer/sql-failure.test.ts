import { describe, expect, it } from 'vitest';
import { describeSqlFailure } from './sql-failure';

describe('SQL failure notices', () => {
  it('tells how long to wait on a 429 and a 503, and keeps the attempt open', () => {
    expect(describeSqlFailure({ status: 429, retryAfterSeconds: 12 })).toMatchObject({
      closesAttempt: false,
      waitSeconds: 12,
    });
    expect(describeSqlFailure({ status: 429, retryAfterSeconds: 12 }).message).toContain('12 s');
    const busy = describeSqlFailure({ status: 503, retryAfterSeconds: 5 });
    expect(busy.message).toContain('no se perdió');
    expect(busy.closesAttempt).toBe(false);
    expect(busy.waitSeconds).toBe(5);
  });

  it('does not invent a wait when the server gave none', () => {
    const notice = describeSqlFailure({ status: 503 });
    expect(notice.waitSeconds).toBeUndefined();
    expect(notice.message).not.toContain('Esperá');
  });

  it('closes the attempt only on a 409', () => {
    expect(describeSqlFailure({ status: 409 }).closesAttempt).toBe(true);
    [0, 401, 403, 422, 429, 500, 503].forEach((status) => {
      expect(describeSqlFailure({ status }).closesAttempt).toBe(false);
    });
  });

  it('says the answer is still there when the network or the server fails', () => {
    expect(describeSqlFailure({ status: 0 }).message).toContain('sigue en el editor');
    expect(describeSqlFailure({ status: 500 }).message).toContain('no se perdió');
  });

  it('sends an unauthorized session back to the web instead of retrying', () => {
    expect(describeSqlFailure({ status: 403 }).message).toContain('desde la web');
    expect(describeSqlFailure({ status: 401 }).message).toContain('desde la web');
  });
});
