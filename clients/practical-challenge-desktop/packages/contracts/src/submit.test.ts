import { describe, expect, it } from 'vitest';
import { fixtures } from '../../../mock-server/fixtures';
import { submitPath, submitResponseSchema, type SubmitResponse } from './submit';
import { submitResponseFromWire, submitResponseToWire } from './wire';

const SHA = 'a'.repeat(40);

const firstFreezeWire = {
  attempt_id: '1001',
  submitted_sha: SHA,
  mode: 'MANUAL',
  frozen_at: '2026-10-09T12:00:00Z',
  already_frozen: false,
  dispatch_status: 'PARTIAL_PENDING',
};

describe('submit route', () => {
  it('builds the private path of the attempt and encodes the id', () => {
    expect(submitPath('1001')).toBe('/api/practical-challenge/assessment/attempts/1001/submit');
    expect(submitPath('a/b')).toBe('/api/practical-challenge/assessment/attempts/a%2Fb/submit');
  });
});

describe('submit response (CON-208)', () => {
  it('reads the snake_case wire of a first freeze', () => {
    const parsed = submitResponseSchema.parse(submitResponseFromWire(firstFreezeWire));
    expect(parsed).toEqual({
      attemptId: '1001',
      submittedSha: SHA,
      mode: 'MANUAL',
      frozenAt: '2026-10-09T12:00:00Z',
      alreadyFrozen: false,
      dispatchStatus: 'PARTIAL_PENDING',
    });
  });

  it('accepts the shared wire fixture', () => {
    expect(
      submitResponseSchema.safeParse(submitResponseFromWire(fixtures.submitResponse.valid)).success,
    ).toBe(true);
  });

  it('accepts a repeated call: already frozen and no dispatch status', () => {
    const parsed = submitResponseSchema.parse(
      submitResponseFromWire({
        ...firstFreezeWire,
        dispatch_status: undefined,
        already_frozen: true,
      }),
    );
    expect(parsed.alreadyFrozen).toBe(true);
    expect(parsed).not.toHaveProperty('dispatchStatus');
  });

  it('accepts a freeze that has no sha or instant (members the backend omits when null)', () => {
    const parsed = submitResponseSchema.parse(
      submitResponseFromWire({ attempt_id: '1001', mode: 'AUTO_DEADLINE', already_frozen: true }),
    );
    expect(parsed.mode).toBe('AUTO_DEADLINE');
    expect(parsed.submittedSha).toBeUndefined();
    expect(parsed.frozenAt).toBeUndefined();
  });

  it.each([
    ['a body that is not an object', 'nope'],
    ['no attempt id', { ...firstFreezeWire, attempt_id: undefined }],
    ['a non-boolean already_frozen', { ...firstFreezeWire, already_frozen: 'false' }],
    ['a frozen_at that is not an instant', { ...firstFreezeWire, frozen_at: 'yesterday' }],
    ['camelCase members (the wire is snake_case)', { attemptId: '1001', mode: 'MANUAL' }],
  ])('refuses %s', (_name, wire) => {
    expect(submitResponseSchema.safeParse(submitResponseFromWire(wire)).success).toBe(false);
  });

  it('round-trips through the wire the mock server answers', () => {
    const response = submitResponseSchema.parse(
      submitResponseFromWire(firstFreezeWire),
    ) satisfies SubmitResponse;
    expect(submitResponseToWire(response)).toEqual(firstFreezeWire);
  });

  it('leaves absent members out of the wire', () => {
    expect(
      submitResponseToWire({ attemptId: '1001', mode: 'MANUAL', alreadyFrozen: true }),
    ).toEqual({ attempt_id: '1001', mode: 'MANUAL', already_frozen: true });
  });

  it('maps late of the submit response both ways', () => {
    const parsed = submitResponseSchema.parse(
      submitResponseFromWire({
        attempt_id: '1001',
        mode: 'MANUAL',
        already_frozen: false,
        late: true,
      }),
    );
    expect(parsed.late).toBe(true);
    expect(submitResponseToWire(parsed)).toMatchObject({ late: true });
  });

  it('an old server without late still parses and leaves it unknown', () => {
    const parsed = submitResponseSchema.parse(
      submitResponseFromWire({ attempt_id: '1001', mode: 'MANUAL', already_frozen: false }),
    );
    expect(parsed.late).toBeUndefined();
    expect(submitResponseToWire(parsed)).not.toHaveProperty('late');
  });
});
