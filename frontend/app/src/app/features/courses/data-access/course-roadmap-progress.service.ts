import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of } from 'rxjs';

import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { ApiResponse } from '../../../core/models/api-response.model';
import { LoggerService } from '../../../core/logger/logger.service';

/**
 * Level of the authenticated student as resolved by backend against PAR-09 curve.
 */
export interface BackendStudentLevel {
  readonly level: number;
  readonly totalXp: number;
  readonly currentLevelXp: number;
  readonly nextLevelXp: number | null;
  readonly xpToNextLevel: number | null;
  readonly maxLevel: boolean;
}

export interface CourseStudentXpMetrics {
  readonly totalXp: number;
  readonly level: number;
  readonly currentXp: number;
  readonly levelXp: number;
}

export function backendLevelToMetrics(levelData: BackendStudentLevel): CourseStudentXpMetrics {
  const currentXp = Math.max(levelData.totalXp - levelData.currentLevelXp, 0);
  const levelXp =
    levelData.nextLevelXp !== null
      ? Math.max(levelData.nextLevelXp - levelData.currentLevelXp, 1)
      : Math.max(currentXp, 1);

  return {
    totalXp: levelData.totalXp,
    level: levelData.level,
    currentXp,
    levelXp,
  };
}

/**
 * Service scoped to /courses that communicates with Roadmap (/api/roadmap)
 * to retrieve the canonical student level resolved by the backend (PAR-09).
 */
@Injectable({ providedIn: 'root' })
export class CourseRoadmapProgressService {
  private readonly http = inject(HttpGenericService);
  private readonly logger = inject(LoggerService);

  /**
   * Level of the student in one cohort, or `null` when it cannot be read: the screens then leave
   * the XP blank. It runs once per cohort, so a failure must not toast once per course.
   */
  getCourseXp(courseCohortId: string): Observable<CourseStudentXpMetrics | null> {
    const url = `/roadmap/courses/${encodeURIComponent(courseCohortId)}/students/me/level`;
    return this.http.get<ApiResponse<BackendStudentLevel>>(url, { context: skipErrorToast() }).pipe(
      map(res => backendLevelToMetrics(res.data)),
      catchError(error => {
        this.logger.warn(`Could not load level for cohort ${courseCohortId}`, error);
        return of(null);
      }),
    );
  }
}
