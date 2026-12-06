import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { ChallengesService } from '../../data-access/challenges.service';
import { ChallengeCatalog, ChallengeVersion } from '../../types/challenge-response';
import {
  injectTheoreticalContentResources,
  resolveTheoreticalContentId,
} from './theoretical-content';

describe('theoretical-content', () => {
  describe('resolveTheoreticalContentId', () => {
    it('resuelve contentReference para la versión vigente de un desafío teórico', () => {
      const challenge: Pick<ChallengeCatalog, 'type' | 'currentVersion'> = {
        type: 'THEORETICAL',
        currentVersion: 3,
      };
      const versions: Pick<ChallengeVersion, 'versionNumber' | 'contentReference'>[] = [
        { versionNumber: 1, contentReference: 'content-v1' },
        { versionNumber: 2, contentReference: 'content-v2' },
        { versionNumber: 3, contentReference: 'content-v3' },
      ];
      expect(resolveTheoreticalContentId(challenge, versions)).toBe('content-v3');
    });

    it('devuelve undefined si el desafío no es teórico', () => {
      const challenge: Pick<ChallengeCatalog, 'type' | 'currentVersion'> = {
        type: 'PRACTICAL',
        currentVersion: 1,
      };
      const versions = [{ versionNumber: 1, contentReference: 'content-v1' }];
      expect(resolveTheoreticalContentId(challenge, versions)).toBeUndefined();
    });

    it('devuelve undefined si no tiene versión vigente o versions es nulo/vacío', () => {
      expect(
        resolveTheoreticalContentId({ type: 'THEORETICAL', currentVersion: null }, []),
      ).toBeUndefined();
      expect(resolveTheoreticalContentId(null, [])).toBeUndefined();
      expect(
        resolveTheoreticalContentId({ type: 'THEORETICAL', currentVersion: 2 }, [
          { versionNumber: 1, contentReference: 'ref-1' },
        ]),
      ).toBeUndefined();
    });
  });

  describe('injectTheoreticalContentResources', () => {
    it('obtiene recursos de catálogo y versiones y calcula contentId reactivamente', () => {
      const challengeId = signal<string | undefined>('ch-1');
      const catalogValue = signal<ChallengeCatalog | undefined>({
        id: 'ch-1',
        type: 'THEORETICAL',
        currentVersion: 2,
      } as ChallengeCatalog);
      const catalogLoading = signal(false);
      const catalogError = signal<unknown>(undefined);

      const versionsValue = signal<ChallengeVersion[] | undefined>([
        { versionNumber: 1, contentReference: 'c-old' } as ChallengeVersion,
        { versionNumber: 2, contentReference: 'c-new' } as ChallengeVersion,
      ]);
      const versionsLoading = signal(false);
      const versionsError = signal<unknown>(undefined);

      const challengesMock = {
        getChallengeResource: vi.fn(() => ({
          value: catalogValue,
          isLoading: catalogLoading,
          error: catalogError,
          reload: vi.fn(),
        })),
        getChallengeVersionsResource: vi.fn(() => ({
          value: versionsValue,
          isLoading: versionsLoading,
          error: versionsError,
          reload: vi.fn(),
        })),
      };

      const resources = TestBed.runInInjectionContext(() =>
        injectTheoreticalContentResources(
          challengesMock as unknown as ChallengesService,
          challengeId,
        ),
      );

      expect(resources.contentId()).toBe('c-new');
      expect(resources.hasQuiz()).toBe(true);

      versionsValue.set([
        { versionNumber: 1, contentReference: 'c-old' } as ChallengeVersion,
        { versionNumber: 2, contentReference: null } as ChallengeVersion,
      ]);
      expect(resources.contentId()).toBeUndefined();
      expect(resources.hasQuiz()).toBe(true);

      versionsValue.set([{ versionNumber: 2, contentReference: null } as ChallengeVersion]);
      expect(resources.hasQuiz()).toBe(false);

      catalogLoading.set(true);
      expect(resources.contentId()).toBeUndefined();
      catalogLoading.set(false);

      versionsError.set(new Error('fail'));
      expect(resources.contentId()).toBeUndefined();
      expect(resources.hasQuiz()).toBe(false);
    });
  });
});
