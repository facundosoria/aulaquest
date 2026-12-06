import { describe, expect, it } from 'vitest';

import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { BackendChallengePoolItem } from './backend-challenge-pool.dto';
import {
  backendChallengePoolToItems,
  toChallengeDifficulty,
  toChallengePoolType,
  toNodeDifficulty,
} from './challenge-pool-mapper';
import { challengePoolTypeOf, emptyChallengePoolCatalog } from './challenge-pool.models';

function envelope(data: BackendChallengePoolItem[]): ApiResponse<BackendChallengePoolItem[]> {
  return { data, success: true, timestamp: '2026-10-11T00:00:00Z' };
}

describe('challenge-pool-mapper', () => {
  describe('backendChallengePoolToItems', () => {
    it('maps the envelope to front challenges', () => {
      const items = backendChallengePoolToItems(
        envelope([
          {
            challengeId: 'ch-1',
            type: 'PRACTICAL',
            title: 'Práctica de punteros',
            difficulty: 'MEDIUM',
            authorId: 'a-1',
          },
        ]),
      );

      expect(items).toEqual([
        {
          challengeId: 'ch-1',
          type: 'PRACTICAL',
          title: 'Práctica de punteros',
          difficulty: 'MEDIUM',
          authorId: 'a-1',
        },
      ]);
    });

    it('accepts a lowercase type and difficulty', () => {
      const items = backendChallengePoolToItems(
        envelope([
          {
            challengeId: 'ch-2',
            type: 'theoretical',
            title: 'Quiz',
            difficulty: 'advanced',
            authorId: 'a-2',
          },
        ]),
      );

      expect(items[0].type).toBe('THEORETICAL');
      expect(items[0].difficulty).toBe('ADVANCED');
    });

    it('drops an item without a challenge id or with an unknown type', () => {
      const items = backendChallengePoolToItems(
        envelope([
          { challengeId: '', type: 'PRACTICAL', title: 'x', difficulty: 'BASIC', authorId: 'a' },
          {
            challengeId: 'ch-3',
            type: 'ESSAY',
            title: 'x',
            difficulty: 'BASIC',
            authorId: 'a',
          },
        ]),
      );

      expect(items).toEqual([]);
    });

    it('degrades an unknown difficulty to MEDIUM', () => {
      const items = backendChallengePoolToItems(
        envelope([
          {
            challengeId: 'ch-4',
            type: 'PRACTICAL',
            title: 'x',
            difficulty: 'IMPOSSIBLE',
            authorId: 'a',
          },
        ]),
      );

      expect(items[0].difficulty).toBe('IMPOSSIBLE');
    });

    it('reads an empty envelope as no challenges', () => {
      expect(backendChallengePoolToItems(envelope([]))).toEqual([]);
    });
  });

  describe('type and difficulty helpers', () => {
    it('recognizes the two known modalities', () => {
      expect(toChallengePoolType('practical')).toBe('PRACTICAL');
      expect(toChallengePoolType('THEORETICAL')).toBe('THEORETICAL');
      expect(toChallengePoolType('other')).toBeUndefined();
      expect(toChallengePoolType(undefined)).toBeUndefined();
    });

    it('recognizes the three known difficulties and defaults the rest', () => {
      expect(toChallengeDifficulty('BASIC')).toBe('BASIC');
      expect(toChallengeDifficulty('medium')).toBe('MEDIUM');
      expect(toChallengeDifficulty('ADVANCED')).toBe('ADVANCED');
      expect(toChallengeDifficulty(null)).toBe('MEDIUM');
    });

    it('keeps a custom difficulty as it comes so it still matches PAR-01', () => {
      expect(toChallengeDifficulty('very_hard')).toBe('very_hard');
      expect(toNodeDifficulty('very_hard')).toBe('very_hard');
      expect(toNodeDifficulty('MEDIUM')).toBe('medium');
    });
  });

  describe('challengePoolTypeOf', () => {
    it('maps only challenge node types', () => {
      expect(challengePoolTypeOf('practical-challenge')).toBe('PRACTICAL');
      expect(challengePoolTypeOf('theoretical-challenge')).toBe('THEORETICAL');
      expect(challengePoolTypeOf('theory')).toBeUndefined();
      expect(challengePoolTypeOf('boss')).toBeUndefined();
    });
  });

  describe('emptyChallengePoolCatalog', () => {
    it('starts both modalities in loading with no challenges', () => {
      const catalog = emptyChallengePoolCatalog();
      expect(catalog.PRACTICAL).toEqual({ status: 'loading', challenges: [] });
      expect(catalog.THEORETICAL).toEqual({ status: 'loading', challenges: [] });
    });
  });
});
