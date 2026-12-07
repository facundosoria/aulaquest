import { Challenge } from '../types/challenge-response';
import {
  canManageChallenge,
  dueDateProblem,
  dueDateToSend,
  formatChallengeDate,
  baseXpFor,
  settingsContext,
  wholeNumberOrNull,
  xpRangeFor,
  xpRangeOrProductDefault,
} from './challenge-authoring.util';

describe('canManageChallenge', () => {
  const challenge: Challenge = {
    id: 'ch-1',
    authorId: 'user-100',
    title: 'Test',
    description: null,
    type: 'PRACTICAL',
    status: 'DRAFT',
    incomplete: false,
    currentVersion: 1,
    difficulty: 'BASIC',
    mandatory: true,
    retries: 2,
    approvalThreshold: 70,
    createdAt: '2026-10-01T00:00:00Z',
  };

  it('returns true if the user is an admin', () => {
    expect(canManageChallenge(challenge, 'user-999', true)).toBe(true);
  });

  it('returns true if the user is the author', () => {
    expect(canManageChallenge(challenge, 'user-100', false)).toBe(true);
  });

  it('returns false if the user is neither admin nor the author', () => {
    expect(canManageChallenge(challenge, 'user-200', false)).toBe(false);
  });

  it('returns false if currentUserId is null and user is not admin', () => {
    expect(canManageChallenge(challenge, null, false)).toBe(false);
  });
});

describe('formatChallengeDate', () => {
  const formatter = { dateTime: (value: string): string => `central:${value}` };

  it('returns emptyFallback when value is empty or undefined', () => {
    expect(formatChallengeDate(null, 'Sin fecha', 'No disponible', formatter)).toBe('Sin fecha');
    expect(formatChallengeDate('', 'Sin fecha', 'No disponible', formatter)).toBe('Sin fecha');
    expect(formatChallengeDate(undefined, 'Sin fecha', 'No disponible', formatter)).toBe(
      'Sin fecha',
    );
  });

  it('returns unavailableFallback when value is not a valid date', () => {
    expect(formatChallengeDate('invalid-date', 'Sin fecha', 'No disponible', formatter)).toBe(
      'No disponible',
    );
  });

  it('delegates valid ISO dates to the regional formatter', () => {
    expect(
      formatChallengeDate('2026-10-15T14:30:00Z', 'Sin fecha', 'No disponible', formatter),
    ).toBe('central:2026-10-15T14:30:00Z');
  });
});

describe('dueDateProblem', () => {
  const now = new Date('2026-10-12T10:00').getTime();

  it('accepts an empty due date, with or without a loaded one, and clears it (el equipo del módulo-HU39)', () => {
    expect(dueDateProblem('', null, now)).toBe('');
    expect(dueDateProblem('', '2026-10-20T18:00:00', now)).toBe('');
  });

  it('accepts a new or moved due date only when it lies after now', () => {
    expect(dueDateProblem('2026-10-12T10:01', null, now)).toBe('');
    expect(dueDateProblem('2026-10-12T10:00', null, now)).toBe('deadlinePast');
    expect(dueDateProblem('2026-10-01T10:00', '2026-10-20T18:00:00', now)).toBe('deadlinePast');
    expect(dueDateProblem('not-a-date', null, now)).toBe('deadlinePast');
  });

  it('keeps the loaded due date even after it passed', () => {
    expect(dueDateProblem('2026-10-01T09:30', '2026-10-01T09:30:45', now)).toBe('');
  });
});

describe('dueDateToSend', () => {
  it('sends the loaded value while the input still shows it', () => {
    expect(dueDateToSend('2026-10-01T09:30', '2026-10-01T09:30:45')).toBe('2026-10-01T09:30:45');
  });

  it('sends the input once the professor moves it, and null when empty', () => {
    expect(dueDateToSend('2026-11-01T09:30', '2026-10-01T09:30:45')).toBe('2026-11-01T09:30');
    expect(dueDateToSend('2026-11-01T09:30', null)).toBe('2026-11-01T09:30');
    expect(dueDateToSend('', '2026-10-01T09:30:45')).toBeNull();
  });
});

describe('wholeNumberOrNull', () => {
  it('reads whole numbers, ignoring surrounding spaces', () => {
    expect(wholeNumberOrNull('0')).toBe(0);
    expect(wholeNumberOrNull(' 12 ')).toBe(12);
  });

  it('answers null for anything that is not a whole number', () => {
    for (const raw of ['', '   ', 'a', '1.5', '-1', '1e3', '2 3', '0x10']) {
      expect(wholeNumberOrNull(raw)).toBeNull();
    }
  });
});

describe('baseXpFor', () => {
  const table = { easy: 80, medium: 202, hard: 500 };

  it('reads the Backoffice experience of each difficulty', () => {
    expect(baseXpFor(table, 'BASIC')).toBe(80);
    expect(baseXpFor(table, 'MEDIUM')).toBe(202);
    expect(baseXpFor(table, 'ADVANCED')).toBe(500);
  });

  it('is null while the table is unknown or has no usable value', () => {
    expect(baseXpFor(null, 'MEDIUM')).toBeNull();
    expect(baseXpFor({ easy: 80 }, 'MEDIUM')).toBeNull();
    expect(baseXpFor({ medium: 0 }, 'MEDIUM')).toBeNull();
  });
});

describe('xpRangeFor', () => {
  const table = { easy: 80, medium: 202, hard: 500 };

  it('ends each difficulty where the next one starts', () => {
    expect(xpRangeFor(table, 'BASIC')).toEqual({ min: 0, max: 202 });
    expect(xpRangeFor(table, 'MEDIUM')).toEqual({ min: 202, max: 500 });
    expect(xpRangeFor(table, 'ADVANCED')).toEqual({ min: 500, max: 50000 });
  });

  it('is null while the table lacks a base the range needs', () => {
    expect(xpRangeFor(null, 'BASIC')).toBeNull();
    expect(xpRangeFor({ easy: 80, medium: 202 }, 'MEDIUM')).toBeNull();
    expect(xpRangeFor({ easy: 80, hard: 500 }, 'BASIC')).toBeNull();
  });

  it('is null when the medium base is above the advanced base', () => {
    const inverted = { medium: 500, hard: 202 };
    expect(xpRangeFor(inverted, 'BASIC')).toBeNull();
    expect(xpRangeFor(inverted, 'MEDIUM')).toBeNull();
    expect(xpRangeFor(inverted, 'ADVANCED')).toBeNull();
  });

  it('is null when the hardest difficulty base exceeds the product ceiling', () => {
    expect(xpRangeFor({ medium: 202, hard: 50001 }, 'BASIC')).toBeNull();
    expect(xpRangeFor({ medium: 202, hard: 50001 }, 'MEDIUM')).toBeNull();
    expect(xpRangeFor({ medium: 202, hard: 50001 }, 'ADVANCED')).toBeNull();
    expect(xpRangeFor({ hard: 50001 }, 'ADVANCED')).toBeNull();
  });

  it('rejects fractional and above-ceiling difficulty bases', () => {
    expect(baseXpFor({ easy: 80.5 }, 'BASIC')).toBeNull();
    expect(baseXpFor({ hard: 50001 }, 'ADVANCED')).toBeNull();
  });
});

describe('settingsContext', () => {
  it('turns the basic fields into the context the settings need', () => {
    expect(settingsContext('0', '70', 250, { min: 250, max: 500 })).toEqual({
      retries: 0,
      approvalThreshold: 70,
      baseXp: 250,
      xpRange: { min: 250, max: 500 },
    });
  });

  it('keeps null for the fields that hold no number yet', () => {
    expect(settingsContext('', 'abc')).toEqual({
      retries: null,
      approvalThreshold: null,
      baseXp: null,
      xpRange: null,
    });
  });
});

describe('xpRangeOrProductDefault', () => {
  it('uses the product ceiling when Backoffice has no range', () => {
    expect(xpRangeOrProductDefault(null)).toEqual({ min: 0, max: 50000 });
    expect(xpRangeOrProductDefault({ min: 500, max: 202 })).toEqual({ min: 0, max: 50000 });
    expect(xpRangeOrProductDefault({ min: 0, max: 50001 })).toEqual({ min: 0, max: 50000 });
  });
});
