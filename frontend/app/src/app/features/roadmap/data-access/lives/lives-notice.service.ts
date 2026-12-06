import { Injectable } from '@angular/core';

/**
 * The attempt that may have spent the student's last life, as the screen that opened it knows it.
 */
interface AttemptOrigin {
  readonly courseId: string;
  /** Unit the attempt was opened from; `null` when the screen did not know it. */
  readonly sectionId: string | null;
  /** Lives the screen knew when the attempt opened; `null` when it did not know them. */
  readonly livesBefore: number | null;
}

/** Where the student has to go back to after running out of lives. */
export interface OutOfLivesNotice {
  /** Unit the attempt was opened from, so «back to the roadmap» lands on that 3D section. */
  readonly sectionId: string | null;
}

/**
 * Notices when an attempt spends the student's last life, so the world can say it once.
 *
 * It is deliberately memory-only: a reload with no lives is not «you just ran out», and the notice
 * must never greet the student again every time the page opens.
 */
@Injectable({ providedIn: 'root' })
export class LivesNoticeService {
  /** The attempt waiting to be explained, or `null` when there is none. */
  private pending: AttemptOrigin | null = null;

  /** Lives last seen per course, as a fallback for screens that could not read them on opening. */
  private readonly lastSeen = new Map<string, number>();

  /**
   * Remembers the attempt that was just opened: from here on, reaching zero lives deserves the
   * notice. Called by every screen that opens an attempt through the roadmap.
   * @param courseId course the attempt belongs to
   * @param sectionId unit the attempt was opened from
   * @param livesBefore free lives when it was opened, or `null` when the screen did not know them
   */
  markAttemptOpened(
    courseId: string,
    sectionId: string | null | undefined,
    livesBefore: number | null | undefined,
  ): void {
    this.pending = {
      courseId,
      sectionId: sectionId ?? null,
      livesBefore: livesBefore ?? null,
    };
  }

  /**
   * Records the lives of a course and answers whether the student just ran out because of the last
   * attempt. True at most once: the attempt is consumed so a second read does not repeat the notice.
   * @param courseId course whose lives were read
   * @param lives free lives the backend reports now
   * @returns where to go back to, or `null` when there is nothing to tell
   */
  observe(courseId: string, lives: number): OutOfLivesNotice | null {
    const previous = this.lastSeen.get(courseId);
    this.lastSeen.set(courseId, lives);

    const pending = this.pending;
    if (!pending) return null;
    if (pending.courseId !== courseId || lives > 0) return null;
    // Without a known «before», only a course we saw open counts: a page load with zero lives is
    // the student's situation, not something that just happened.
    const before = pending.livesBefore ?? previous ?? 0;
    if (before <= 0) return null;

    this.pending = null;
    return { sectionId: pending.sectionId };
  }
}
