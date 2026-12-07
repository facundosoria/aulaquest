import { Injectable, inject, signal } from '@angular/core';
import { Observable, catchError, defer, map, of } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ApiResponse } from '../../../../core/models';

/**
 * The biomes of roadmap (Hoja de ruta), the closed list its `SectionEntity.biome`
 * has and the `world` of `GET /api/roadmap/challenges/{id}/world` carries. The
 * catalog belongs to roadmap: it must match theirs.
 */
export const ROADMAP_WORLDS = [
  'MEADOW',
  'DESERT',
  'SNOW',
  'LAVA',
  'SPACE',
  'ZOMBIE',
  'CYBERPUNK',
  'CEMETERY',
  'JAPAN',
  'PIRATE_ISLAND',
] as const;

export type RoadmapWorld = (typeof ROADMAP_WORLDS)[number];

/** What the arcade shows when roadmap has no world for the challenge (404) or cannot answer. */
export const DEFAULT_WORLD: RoadmapWorld = 'MEADOW';

/**
 * Whether a value roadmap sent is one of the worlds the front has art for.
 * @param value the `world` of the response
 * @returns true when it is a known world
 */
export const isRoadmapWorld = (value: unknown): value is RoadmapWorld =>
  typeof value === 'string' && (ROADMAP_WORLDS as readonly string[]).includes(value);

/**
 * The `data` of `GET /api/roadmap/challenges/{challengeId}/world`: Roadmap wraps every successful
 * response in `{ data, message, success, timestamp }`, and the interceptor converts the case.
 */
export interface ChallengeWorldResponse {
  challengeId: string;
  sectionId: string;
  courseId: string;
  world: string;
}

/** API path of the world of a challenge, behind the gateway's `/api/roadmap/**`. */
export const challengeWorldEndpoint = (challengeId: string): string =>
  `/roadmap/challenges/${challengeId}/world`;

/**
 * The world of the challenge being solved, which gives the arcade modes their
 * scene (HU74): the professor does not pick it. It belongs to roadmap, which
 * answers with the biome of the section that holds the challenge's node. Until
 * it answers, and whenever it cannot (no node, an unknown biome, a network
 * error), it is the default world: the scene is decoration and must never
 * block the attempt. The test attempts set theirs. Every fallback leaves a warning in the
 * log, to tell "roadmap answered the meadow" from "roadmap did not answer".
 */
@Injectable({ providedIn: 'root' })
export class ChallengeWorldService {
  private readonly http = inject(HttpGenericService);
  private readonly logger = inject(LoggerService);
  private readonly current = signal<RoadmapWorld>(DEFAULT_WORLD);

  /** The world whose scene to draw. */
  readonly world = this.current.asReadonly();

  /**
   * Asks roadmap for the world of the challenge and draws it. Cold: the caller
   * cancels it by unsubscribing, so a slow answer never paints over the attempt
   * that replaced it.
   * @param challengeId the challenge of the attempt; none keeps the default world
   * @returns the course roadmap placed the challenge in, to ask for the student's pet
   *     there, or null when there is none
   */
  resolve(challengeId: string | null | undefined): Observable<string | null> {
    return defer(() => {
      this.current.set(DEFAULT_WORLD);
      if (!challengeId) return of(null);
      return (
        this.http
          // A failure draws the meadow (catchError below): no toast.
          .get<ApiResponse<ChallengeWorldResponse>>(challengeWorldEndpoint(challengeId), {
            context: skipErrorToast(),
          })
          .pipe(
            map(({ data: response }) => {
              // Roadmap names its biomes in capitals; a stray space or case must not lose the scene.
              const world = response.world?.trim().toUpperCase();
              if (isRoadmapWorld(world)) {
                this.current.set(world);
              } else {
                this.logger.warn(
                  'Roadmap sent a world the arcade has no art for: drawing the meadow',
                  {
                    challengeId,
                    world: response.world,
                  },
                );
              }
              // The course is known even when its biome is not: the student's pet lives there.
              return response.courseId ?? null;
            }),
            catchError((error: unknown) => {
              this.logger.warn('Roadmap has no world for the challenge: drawing the meadow', {
                challengeId,
                status: (error as { status?: number } | null)?.status,
              });
              return of(null);
            }),
          )
      );
    });
  }

  /**
   * Sets the world, only for the test attempts.
   * @param world the world of the test attempt
   */
  use(world: RoadmapWorld): void {
    this.current.set(world);
  }
}
