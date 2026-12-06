import { type Provider, signal } from '@angular/core';
import { of } from 'rxjs';

import { ChallengesService } from '../../challenges/data-access/challenges.service';
import type { ChallengePreview } from '../../challenges/types/challenge-preview';
import type { ChallengePoolChoices } from '../data-access/challenge-pool/challenge-pool.models';
import { ChallengePoolStore } from '../data-access/challenge-pool/challenge-pool.store';
import { BASE_DIFFICULTY_OPTIONS } from '../data-access/course-parameters/course-parameters.models';
import { CourseParametersStore } from '../data-access/course-parameters/course-parameters.store';
import { InMemoryRoadmapAdapter } from '../data-access/roadmap/in-memory-roadmap.adapter';
import { RoadmapDataPort } from '../data-access/roadmap/roadmap-data.port';
import { RoadmapSelection } from '../data-access/roadmap/roadmap-selection';
import { RoadmapStore } from '../data-access/roadmap/roadmap.store';
import { RecoveryService } from '../data-access/recovery/recovery.service';
import { RecoveryStore } from '../data-access/recovery/recovery.store';

/** A pool that was read and has no challenges: the screens offer the editor instead. */
const EMPTY_POOL: ChallengePoolChoices = { status: 'empty', challenges: [] };

/**
 * `provideRoadmapEditor()` for specs: the in-memory roadmap (seed course included) instead of
 * `tpi-roadmap`, and an empty Motor pool and history, so a page that embeds the roadmap editor
 * renders without HTTP.
 */
export function provideRoadmapEditorTesting(): Provider[] {
  return [
    { provide: RoadmapDataPort, useClass: InMemoryRoadmapAdapter },
    RoadmapSelection,
    RoadmapStore,
    RecoveryStore,
    {
      provide: RecoveryService,
      useValue: {
        listJobs: (): ReturnType<RecoveryService['listJobs']> => of([]),
        pool: (): ReturnType<RecoveryService['pool']> =>
          of({ sectionId: '', sectionName: '', jobs: [], candidates: [], rotation: [] }),
      },
    },
    {
      provide: ChallengePoolStore,
      useValue: {
        catalog: signal({
          PRACTICAL: EMPTY_POOL,
          THEORETICAL: EMPTY_POOL,
        }),
        reload: (): void => undefined,
        enable: (): void => undefined,
      },
    },
    {
      provide: CourseParametersStore,
      useValue: {
        difficultyOptions: signal(BASE_DIFFICULTY_OPTIONS),
        maxRetries: signal(5),
        examTimeLimitMinutes: signal(60),
        xpOf: (key: string): number | null =>
          BASE_DIFFICULTY_OPTIONS.find(option => option.key === key)?.xp ?? null,
      },
    },
    {
      provide: ChallengesService,
      useValue: {
        getChallengePreview: () =>
          of({
            challengeId: 'preview-1',
            title: 'Preview del desafío',
            description: null,
            type: 'THEORETICAL',
            difficulty: 'MEDIUM',
            status: 'PUBLISHED',
            currentVersion: 1,
            contentReference: null,
            dueDate: null,
            approvalThreshold: 70,
            mandatory: false,
            retries: 3,
            theoreticalContent: null,
          } satisfies ChallengePreview),
        getChallenge: () =>
          of({ id: 'c', status: 'PUBLISHED', currentVersion: 1, type: 'THEORETICAL' }),
        getChallengeVersions: () => of([]),
        getOwnChallenges: () => of({ content: [] }),
      },
    },
  ];
}
