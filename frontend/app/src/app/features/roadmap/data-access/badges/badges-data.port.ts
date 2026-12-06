import { type ResourceRef } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Observable, of } from 'rxjs';
import { BadgeCatalog, BadgeStat, NewBadge, StudentBadges } from './badges.models';

/**
 * Single data gateway for the badge catalog — same pattern as {@link RoadmapDataPort}.
 * The catalog is per course-cohort (HU-20, T-20.2: `/courses/{courseId}/badges`), not global.
 *
 * Switching implementation is one line in `roadmap.providers.ts`:
 *   { provide: BadgesDataPort, useClass: HttpBadgesAdapter }
 */
export abstract class BadgesDataPort {
  /** Reactive catalog for non-HTTP adapters; HTTP overrides this with httpResource. */
  catalogResource(courseId: () => string | undefined): ResourceRef<BadgeCatalog[] | undefined> {
    return rxResource({ params: courseId, stream: ({ params }) => this.getCatalog(params) });
  }

  /** GET /api/roadmap/courses/{courseId}/badges — SYSTEM + TEACHER badges */
  abstract getCatalog(courseCohortId: string): Observable<BadgeCatalog[]>;
  /** GET /api/roadmap/courses/{courseId}/students/{studentId}/badges — student's earned and pending badges. */
  abstract getStudentBadges(courseCohortId: string, studentId: string): Observable<StudentBadges>;
  /** POST /api/roadmap/courses/{courseId}/badges — PROFESOR / ADMIN only. */
  abstract create(courseCohortId: string, dto: NewBadge): Observable<BadgeCatalog>;
  /**
   * PUT /api/roadmap/courses/{courseId}/badges/{id} — PROFESOR / ADMIN only, and only the badges of
   * the course: the backend answers 403 for a system badge (DEC-006). Full replacement.
   */
  abstract update(courseCohortId: string, badgeId: string, dto: NewBadge): Observable<BadgeCatalog>;
  /**
   * DELETE /api/roadmap/courses/{courseId}/badges/{id} — PROFESOR / ADMIN only, and only the badges of
   * the course: the backend answers 403 for a system badge (DEC-006). Soft-delete (DEC-005): the badge
   * leaves the catalog and stops being awarded, but the badges already earned are kept.
   */
  abstract remove(courseCohortId: string, badgeId: string): Observable<void>;
  /**
   * PUT /api/roadmap/courses/{courseId}/badges/{id}/hidden — PROFESOR / ADMIN only. Turns a system badge
   * off in the course or back on: off, it is not awarded nor shown to the students, who keep what they
   * already earned. The backend answers 400 for a badge of the course (those are removed instead).
   */
  abstract setHidden(
    courseCohortId: string,
    badgeId: string,
    hidden: boolean,
  ): Observable<BadgeCatalog>;
  /**
   * GET /api/roadmap/courses/{courseId}/badges/stats — PROFESOR / ADMIN only: how many students earned
   * each badge of the course (the turned-off ones included), and how many students are active.
   */
  getStats(courseCohortId: string): Observable<BadgeStat[]> {
    void courseCohortId;
    return of([]);
  }

  /**
   * Number of levels of the course (the PAR-09 curve it really uses), or `null` when it cannot be
   * known. A level badge for a level beyond it could never be earned.
   */
  getLevelCount(courseCohortId: string): Observable<number | null> {
    void courseCohortId;
    return of(null);
  }
}
