import { Injectable, signal } from '@angular/core';

/** Badges a course just granted to the student, as reported by the roadmap. */
export interface BadgeAward {
  /** Increments with each announcement, so two identical ones still reach the listener. */
  readonly sequence: number;
  readonly courseId: string;
  readonly badgeIds: readonly string[];
}

/**
 * Tells the app that the roadmap granted badges. The content read reports them in its own
 * response; challenges are watched until the roadmap catches up. The celebration host listens here.
 */
@Injectable({ providedIn: 'root' })
export class BadgeAwardAnnouncer {
  private readonly latestState = signal<BadgeAward | null>(null);
  private sequence = 0;

  private readonly activeCourseState = signal<string | null>(null);

  readonly latest = this.latestState.asReadonly();
  /** Course the student has open in the roadmap, used to look for badges after a challenge. */
  readonly activeCourseId = this.activeCourseState.asReadonly();

  /**
   * Remembers the course the student is playing, for screens outside the roadmap.
   * @param courseId course-cohort opened in the roadmap
   */
  setActiveCourse(courseId: string): void {
    this.activeCourseState.set(courseId);
  }

  /**
   * Announces badges granted now. Does nothing when there are none.
   * @param courseId course-cohort that granted them
   * @param badgeIds identifiers of the badges
   */
  announce(courseId: string, badgeIds: readonly string[] | null | undefined): void {
    if (!badgeIds?.length) return;
    this.latestState.set({ sequence: ++this.sequence, courseId, badgeIds });
  }
}
