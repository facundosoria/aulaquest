import { Injectable, Injector, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import { OrganizationScopedStorageService } from '../../core/organization/organization-scoped-storage.service';
import { TOUR_FEATURE, TOUR_RESUME_KEY, parseResumeFlag, resumeFlag } from './student-tour.resume';
import type { StudentTourService } from './student-tour.service';

/** The practice nodes of the tour's practice unit. */
export type PracticeNodeId = 'theory' | 'practical';

/**
 * Where each practice node leads (`:course` is the course the student is in) and the step the tour
 * goes on from when they are back. The theory quiz is told the tour opened it (`tour`), so it
 * announces its end.
 */
export const PRACTICE_NODES: Record<PracticeNodeId, { url: string; resumeAt: string }> = {
  theory: {
    url: '/challenges/theoretical/attempts/practica?courseId=:course&tour=1',
    resumeAt: 'practical',
  },
  practical: { url: '/desktop-setup?courseId=:course', resumeAt: 'goShop' },
};

/**
 * What the course page and the tour share without loading driver.js: whether the practice unit is
 * drawn, and the way into a practice node. The tour itself (and driver.js) is loaded only for the
 * student who is in it.
 */
@Injectable({ providedIn: 'root' })
export class StudentTourState {
  private readonly injector = inject(Injector);

  /**
   * The practice unit is on the course page: while the tour runs, and from a node to the course
   * that picks the tour up again. Nothing of it is stored: it is only drawn.
   */
  readonly practiceUnit = signal(false);

  /** The tour is on screen: the course must not take the practice unit away meanwhile. */
  readonly running = signal(false);

  /**
   * Set right before the tour is left on purpose (into a practice node, or back to the course from
   * the card of the quiz): the tour keeps the flag then. Any other end (the X, Escape, a click
   * outside, the student going elsewhere) drops it, so the tour never starts again by itself.
   */
  keepResume = false;

  /**
   * The course page opened (`course` is its id): the tour goes on from the step it left for when
   * the flag it left is for this course. A flag of another course, or none, starts nothing; the
   * flag of another course is dropped, so coming back to its own course does not start the tour
   * by itself later. The tour (and driver.js) is loaded only when it does go on.
   */
  resumeIn(course: string | undefined): void {
    const flag = this.storage().getSessionItem(TOUR_FEATURE, TOUR_RESUME_KEY);
    const owner = flag ? parseResumeFlag(flag).course : null;
    // A flag that names a course resumes only there; one that names none is not tied to a course.
    if (flag && (owner === null || owner === course)) {
      void this.withTour(tour => tour.resumeIfPending());
      return;
    }
    if (flag) this.clearResume();
    // While the tour runs (it is walking the course now) the unit stays.
    if (!this.running()) this.practiceUnit.set(false);
  }

  /**
   * The practice quiz the tour opened is done: one card says so and brings the student back to
   * the course `course`. Loaded on demand like `resumeIn`.
   */
  announce(id: string, course: string): void {
    void this.withTour(tour => tour.announce(id, course));
  }

  /** The student turned the tour down: nothing is left to go on from. */
  clearResume(): void {
    this.storage().removeSessionItem(TOUR_FEATURE, TOUR_RESUME_KEY);
  }

  /** Goes into a practice node, leaving the flag the course reads to go on with the tour. */
  enter(node: PracticeNodeId, courseId: string): void {
    const { url, resumeAt } = PRACTICE_NODES[node];
    this.storage().setSessionItem(TOUR_FEATURE, TOUR_RESUME_KEY, resumeFlag(resumeAt, courseId));
    this.keepResume = true;
    void this.injector
      .get(Router)
      .navigateByUrl(url.replace(':course', encodeURIComponent(courseId)));
  }

  private storage(): OrganizationScopedStorageService {
    return this.injector.get(OrganizationScopedStorageService);
  }

  /**
   * Loads the tour on demand, so the course page and its specs never carry it (nor driver.js).
   * Also the one place a spec replaces to keep the real tour out.
   */
  protected async withTour(use: (tour: StudentTourService) => void): Promise<void> {
    const { StudentTourService: Tour } = await import('./student-tour.service');
    use(this.injector.get(Tour));
  }
}
