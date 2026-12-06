import { describe, expect, it } from 'vitest';

import {
  earnedSince,
  enqueueCelebration,
  newlyEarned,
  readSeen,
  seenKey,
  writeSeen,
  type PendingCelebration,
} from './badge-celebration';

describe('badge celebration', () => {
  describe('seenKey', () => {
    it('is one per student and course', () => {
      expect(seenKey('course-1', 'student-1')).toBe('tpi.badges.seen.course-1.student-1');
      expect(seenKey('course-2', 'student-1')).not.toBe(seenKey('course-1', 'student-1'));
    });
  });

  describe('readSeen', () => {
    it('is null the first time, when nothing was stored', () => {
      expect(readSeen({ getItem: () => null }, 'k')).toBeNull();
    });

    it('reads the ids that were stored', () => {
      expect(readSeen({ getItem: () => '["a","b"]' }, 'k')).toEqual(new Set(['a', 'b']));
    });

    it('is null for something that is not a list of ids, instead of breaking the page', () => {
      expect(readSeen({ getItem: () => '{"a":1}' }, 'k')).toBeNull();
      expect(readSeen({ getItem: () => 'no es json' }, 'k')).toBeNull();
    });

    it('is null when the storage cannot be read, or there is none', () => {
      const blocked = {
        getItem: (): string => {
          throw new Error('blocked');
        },
      };
      expect(readSeen(blocked, 'k')).toBeNull();
      expect(readSeen(undefined, 'k')).toBeNull();
    });
  });

  describe('writeSeen', () => {
    it('stores the ids as a list', () => {
      let stored = '';
      const ok = writeSeen(
        { setItem: (_k: string, v: string) => (stored = v) },
        'k',
        new Set(['a', 'b']),
      );

      expect(ok).toBe(true);
      expect(JSON.parse(stored)).toEqual(['a', 'b']);
    });

    it('says it could not when the storage is blocked or full', () => {
      const full = {
        setItem: (): void => {
          throw new Error('quota');
        },
      };
      expect(writeSeen(full, 'k', ['a'])).toBe(false);
      expect(writeSeen(undefined, 'k', ['a'])).toBe(false);
    });
  });

  describe('newlyEarned', () => {
    const earned = [{ badgeId: 'a' }, { badgeId: 'b' }, { badgeId: 'c' }];

    it('is none the first time, so the old ones are not all celebrated at once', () => {
      expect(newlyEarned(earned, null)).toEqual([]);
    });

    it('is the ones not seen yet, in order', () => {
      expect(newlyEarned(earned, new Set(['a']))).toEqual([{ badgeId: 'b' }, { badgeId: 'c' }]);
    });

    it('is none when everything was seen', () => {
      expect(newlyEarned(earned, new Set(['a', 'b', 'c']))).toEqual([]);
    });
  });

  describe('earnedSince', () => {
    const since = Date.parse('2026-10-31T20:00:00Z');
    const badge = (
      badgeId: string,
      grantedIn?: string,
    ): { badgeId: string; grantedIn?: string } => ({
      badgeId,
      grantedIn,
    });

    it('finds a badge awarded after the session began with no history at all', () => {
      // A student who never visited «Mis insignias» wins a first badge and Kafka is fast: the very
      // first reading already has it, and it must still be announced.
      const earned = [badge('new', '2026-10-31T20:00:03Z')];
      expect(earnedSince(earned, new Set(), since).map(b => b.badgeId)).toEqual(['new']);
    });

    it('ignores the badges earned before the session, even with no history', () => {
      const earned = [badge('old', '2026-09-01T10:00:00Z'), badge('new', '2026-10-31T20:05:00Z')];
      expect(earnedSince(earned, new Set(), since).map(b => b.badgeId)).toEqual(['new']);
    });

    it('does not repeat what was already celebrated', () => {
      const earned = [badge('new', '2026-10-31T20:05:00Z')];
      expect(earnedSince(earned, new Set(['new']), since)).toEqual([]);
    });

    it('skips a badge with no usable award date', () => {
      expect(earnedSince([badge('a'), badge('b', 'not a date')], new Set(), since)).toEqual([]);
    });
  });

  describe('enqueueCelebration', () => {
    type Queue = PendingCelebration<{ badgeId: string }, string>[];
    const a = { badgeId: 'a' };
    const b = { badgeId: 'b' };

    it('keeps the badges of each course with their own course and nodes', () => {
      let queue: Queue = [];
      queue = enqueueCelebration(queue, 'course-A', [a], 'nodes-A');
      queue = enqueueCelebration(queue, 'course-B', [b], 'nodes-B');

      expect(queue).toEqual([
        { courseId: 'course-A', badges: [a], nodes: 'nodes-A' },
        { courseId: 'course-B', badges: [b], nodes: 'nodes-B' },
      ]);
    });

    it('gathers the badges of the same course in one celebration, without repeating', () => {
      let queue: Queue = [];
      queue = enqueueCelebration(queue, 'course-A', [a], 'nodes-1');
      queue = enqueueCelebration(queue, 'course-A', [a, b], 'nodes-2');

      expect(queue).toEqual([{ courseId: 'course-A', badges: [a, b], nodes: 'nodes-2' }]);
    });
  });
});
