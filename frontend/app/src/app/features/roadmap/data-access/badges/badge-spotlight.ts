import { Injectable, signal } from '@angular/core';

/** Badges to point out in «Mis insignias» of a course, because the student just earned them. */
export interface BadgeSpotlightRequest {
  readonly courseId: string;
  readonly badgeIds: readonly string[];
}

/**
 * Hands the badges of a celebration over to «Mis insignias»: when the student asks to see them,
 * that screen shows where they are and flies each one to its card.
 */
@Injectable({ providedIn: 'root' })
export class BadgeSpotlight {
  private readonly requestState = signal<BadgeSpotlightRequest | null>(null);

  readonly request = this.requestState.asReadonly();

  /**
   * Asks «Mis insignias» to point out these badges. Does nothing when there are none.
   * @param courseId course-cohort the badges belong to
   * @param badgeIds the badges just earned
   */
  show(courseId: string, badgeIds: readonly string[]): void {
    if (badgeIds.length) this.requestState.set({ courseId, badgeIds });
  }

  /** Takes the request, so it is shown once. */
  clear(): void {
    this.requestState.set(null);
  }
}
