import { describe, expect, it } from 'vitest';

import {
  PRESENCE_BATCH_LIMIT,
  PRESENCE_REFRESH_MS,
  channelPresenceCount,
  distinctUserIds,
  hasPresenceIndicator,
  mergePresence,
  presenceBatches,
  presenceMap,
  presenceRound,
  presenceStatusOf,
  sameCounts,
  samePresence,
  sameUserIdSet,
  statusFor,
} from './presence.logic';
import type { ChannelPresenceCount, PresenceStatus, UserPresence } from './presence.models';

describe('presence.logic', () => {
  describe('distinctUserIds', () => {
    it('drops duplicates and keeps the first order', () => {
      expect(distinctUserIds(['b', 'a', 'b'])).toEqual(['b', 'a']);
    });

    it('drops blank ids', () => {
      expect(distinctUserIds(['a', '', '   '])).toEqual(['a']);
    });

    it('trims the ids it keeps', () => {
      expect(distinctUserIds([' a '])).toEqual(['a']);
    });
  });

  describe('presenceBatches', () => {
    it('returns no batch for an empty list', () => {
      expect(presenceBatches([])).toEqual([]);
    });

    it('keeps a list within the limit in one batch', () => {
      const ids = Array.from({ length: PRESENCE_BATCH_LIMIT }, (_, index) => `u-${index}`);
      const batches = presenceBatches(ids);
      expect(batches).toHaveLength(1);
      expect(batches[0]).toHaveLength(PRESENCE_BATCH_LIMIT);
    });

    it('splits a list longer than the limit, because more than 50 ids answers 400', () => {
      const ids = Array.from({ length: PRESENCE_BATCH_LIMIT + 1 }, (_, index) => `u-${index}`);
      const batches = presenceBatches(ids);
      expect(batches).toHaveLength(2);
      expect(batches[0]).toHaveLength(PRESENCE_BATCH_LIMIT);
      expect(batches[1]).toEqual([`u-${PRESENCE_BATCH_LIMIT}`]);
    });

    it('never exceeds the limit in any batch', () => {
      const ids = Array.from({ length: 137 }, (_, index) => `u-${index}`);
      for (const batch of presenceBatches(ids)) {
        expect(batch.length).toBeLessThanOrEqual(PRESENCE_BATCH_LIMIT);
      }
    });

    it('de-duplicates before splitting, since the endpoint answers per distinct person', () => {
      expect(presenceBatches(['a', 'a', 'b'], 2)).toEqual([['a', 'b']]);
    });
  });

  describe('presenceStatusOf', () => {
    it('keeps ONLINE', () => {
      expect(presenceStatusOf('ONLINE')).toBe('ONLINE');
    });

    it('keeps OFFLINE', () => {
      expect(presenceStatusOf('OFFLINE')).toBe('OFFLINE');
    });

    it('keeps UNKNOWN', () => {
      expect(presenceStatusOf('UNKNOWN')).toBe('UNKNOWN');
    });

    it('reads an unrecognised status as UNKNOWN and never as OFFLINE', () => {
      expect(presenceStatusOf('AWAY')).toBe('UNKNOWN');
      expect(presenceStatusOf(null)).toBe('UNKNOWN');
      expect(presenceStatusOf(undefined)).toBe('UNKNOWN');
    });
  });

  describe('presenceMap', () => {
    const entries: readonly UserPresence[] = [
      { userId: 'a', status: 'ONLINE' },
      { userId: 'b', status: 'OFFLINE' },
      { userId: 'c', status: 'UNKNOWN' },
    ];

    it('indexes every entry by user id', () => {
      const map = presenceMap(entries);
      expect(map.get('a')).toBe('ONLINE');
      expect(map.get('b')).toBe('OFFLINE');
    });

    it('keeps UNKNOWN as UNKNOWN instead of folding it into OFFLINE', () => {
      expect(presenceMap(entries).get('c')).toBe('UNKNOWN');
    });

    it('tolerates a null body', () => {
      expect(presenceMap(null).size).toBe(0);
    });

    it('skips an entry without a user id', () => {
      expect(presenceMap([{ userId: '  ', status: 'ONLINE' }]).size).toBe(0);
    });
  });

  describe('mergePresence', () => {
    it('keeps what the new batch does not mention', () => {
      const current = new Map<string, PresenceStatus>([['a', 'ONLINE']]);
      const loaded = new Map<string, PresenceStatus>([['b', 'OFFLINE']]);
      const merged = mergePresence(current, loaded);
      expect(merged.get('a')).toBe('ONLINE');
      expect(merged.get('b')).toBe('OFFLINE');
    });

    it('lets the new batch win', () => {
      const current = new Map<string, PresenceStatus>([['a', 'ONLINE']]);
      const loaded = new Map<string, PresenceStatus>([['a', 'OFFLINE']]);
      expect(mergePresence(current, loaded).get('a')).toBe('OFFLINE');
    });

    it('does not mutate the map it was given', () => {
      const current = new Map<string, PresenceStatus>([['a', 'ONLINE']]);
      mergePresence(current, new Map([['b', 'OFFLINE']]));
      expect(current.size).toBe(1);
    });
  });

  describe('sameUserIdSet', () => {
    it('treats the same people in a different order as the same set', () => {
      // The panel sorts rows by unread count, so the same people arrive
      // reordered on every incoming message; that must not count as a change.
      expect(sameUserIdSet(['a', 'b'], ['b', 'a'])).toBe(true);
    });

    it('sees a different set', () => {
      expect(sameUserIdSet(['a', 'b'], ['a', 'c'])).toBe(false);
    });

    it('sees a different length', () => {
      expect(sameUserIdSet(['a'], ['a', 'b'])).toBe(false);
    });

    it('treats two empty lists as the same', () => {
      expect(sameUserIdSet([], [])).toBe(true);
    });
  });

  describe('samePresence', () => {
    it('is true for equal content in different map instances', () => {
      const a = new Map<string, PresenceStatus>([['u', 'ONLINE']]);
      const b = new Map<string, PresenceStatus>([['u', 'ONLINE']]);
      expect(samePresence(a, b)).toBe(true);
    });

    it('is false when a status changed', () => {
      const a = new Map<string, PresenceStatus>([['u', 'ONLINE']]);
      const b = new Map<string, PresenceStatus>([['u', 'OFFLINE']]);
      expect(samePresence(a, b)).toBe(false);
    });

    it('is false when someone was added or removed', () => {
      const a = new Map<string, PresenceStatus>([['u', 'ONLINE']]);
      expect(samePresence(a, new Map())).toBe(false);
      expect(samePresence(new Map(), a)).toBe(false);
    });

    it('is true for two empty states', () => {
      expect(samePresence(new Map(), new Map())).toBe(true);
    });
  });

  describe('sameCounts', () => {
    it('is true for equal content', () => {
      const a = new Map<string, ChannelPresenceCount>([['c', { available: true, online: 2 }]]);
      const b = new Map<string, ChannelPresenceCount>([['c', { available: true, online: 2 }]]);
      expect(sameCounts(a, b)).toBe(true);
    });

    it('is false when the number changed', () => {
      const a = new Map<string, ChannelPresenceCount>([['c', { available: true, online: 2 }]]);
      const b = new Map<string, ChannelPresenceCount>([['c', { available: true, online: 3 }]]);
      expect(sameCounts(a, b)).toBe(false);
    });

    it('tells an available zero from an unavailable count', () => {
      const zero = new Map<string, ChannelPresenceCount>([['c', { available: true, online: 0 }]]);
      const unavailable = new Map<string, ChannelPresenceCount>([['c', { available: false }]]);
      expect(sameCounts(zero, unavailable)).toBe(false);
    });

    it('is true for two empty states', () => {
      expect(sameCounts(new Map(), new Map())).toBe(true);
    });
  });

  describe('presenceRound', () => {
    it('takes the status of everyone the round answered for', () => {
      const round = presenceRound(
        ['a', 'b'],
        new Map<string, PresenceStatus>([
          ['a', 'ONLINE'],
          ['b', 'OFFLINE'],
        ]),
      );
      expect(round.get('a')).toBe('ONLINE');
      expect(round.get('b')).toBe('OFFLINE');
    });

    it('marks someone asked about but not answered for as UNKNOWN', () => {
      const round = presenceRound(['a', 'b'], new Map<string, PresenceStatus>([['a', 'ONLINE']]));
      expect(round.get('b')).toBe('UNKNOWN');
    });

    it('marks everyone as UNKNOWN when the round answered for nobody', () => {
      const round = presenceRound(['a', 'b'], new Map());
      expect(round.get('a')).toBe('UNKNOWN');
      expect(round.get('b')).toBe('UNKNOWN');
    });

    it('is authoritative: it does not carry a previous status forward', () => {
      // A round that stops mentioning someone must drop their indicator, not
      // keep the dot of the round before it.
      const first = presenceRound(['a'], new Map<string, PresenceStatus>([['a', 'ONLINE']]));
      const second = presenceRound(['a'], new Map());
      expect(first.get('a')).toBe('ONLINE');
      expect(second.get('a')).toBe('UNKNOWN');
    });

    it('drops anyone the round did not ask about', () => {
      const round = presenceRound(['a'], new Map<string, PresenceStatus>([['z', 'ONLINE']]));
      expect(round.has('z')).toBe(false);
      expect(round.size).toBe(1);
    });

    it('returns an empty state when nobody is asked about', () => {
      expect(presenceRound([], new Map<string, PresenceStatus>([['a', 'ONLINE']])).size).toBe(0);
    });

    it('de-duplicates the ids it was asked about', () => {
      expect(
        presenceRound(['a', 'a'], new Map<string, PresenceStatus>([['a', 'ONLINE']])).size,
      ).toBe(1);
    });
  });

  describe('statusFor', () => {
    const presence = new Map<string, PresenceStatus>([['a', 'ONLINE']]);

    it('reads a known person', () => {
      expect(statusFor(presence, 'a')).toBe('ONLINE');
    });

    it('reads a person the backend left out as UNKNOWN, not as OFFLINE', () => {
      expect(statusFor(presence, 'missing')).toBe('UNKNOWN');
    });

    it('reads a null id as UNKNOWN', () => {
      expect(statusFor(presence, null)).toBe('UNKNOWN');
    });
  });

  describe('hasPresenceIndicator', () => {
    it('shows an indicator for ONLINE', () => {
      expect(hasPresenceIndicator('ONLINE')).toBe(true);
    });

    it('shows an indicator for OFFLINE, a state distinct from UNKNOWN', () => {
      expect(hasPresenceIndicator('OFFLINE')).toBe(true);
    });

    it('shows NO indicator for UNKNOWN: not a green dot, not a grey one', () => {
      expect(hasPresenceIndicator('UNKNOWN')).toBe(false);
    });
  });

  describe('channelPresenceCount', () => {
    it('reads an available count', () => {
      expect(channelPresenceCount({ available: true, online: 5 })).toEqual({
        available: true,
        online: 5,
      });
    });

    it('keeps an available zero, which is a real answer', () => {
      expect(channelPresenceCount({ available: true, online: 0 })).toEqual({
        available: true,
        online: 0,
      });
    });

    it('reads available:false as unavailable, never as zero online', () => {
      expect(channelPresenceCount({ available: false, online: 0 })).toEqual({ available: false });
    });

    it('reads a missing body as unavailable', () => {
      expect(channelPresenceCount(null)).toEqual({ available: false });
      expect(channelPresenceCount(undefined)).toEqual({ available: false });
    });

    it('reads an available count without a number as unavailable', () => {
      expect(channelPresenceCount({ available: true })).toEqual({ available: false });
      expect(channelPresenceCount({ available: true, online: null })).toEqual({
        available: false,
      });
    });

    it('reads a negative count as unavailable', () => {
      expect(channelPresenceCount({ available: true, online: -1 })).toEqual({ available: false });
    });
  });

  describe('PRESENCE_REFRESH_MS', () => {
    it('polls below the 25 s heartbeat, so a live person is never shown as away', () => {
      expect(PRESENCE_REFRESH_MS).toBeLessThan(25_000);
    });

    it('polls well inside the 60 s server expiry', () => {
      expect(PRESENCE_REFRESH_MS).toBeLessThanOrEqual(20_000);
    });
  });
});
