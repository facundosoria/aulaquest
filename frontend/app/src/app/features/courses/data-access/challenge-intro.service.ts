import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { type Observable, map } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';

/** Kind of challenge, as the Motor names it. */
export type ChallengeIntroType = 'THEORETICAL' | 'PRACTICAL';

/**
 * `GET /engine-challenge/courses/{courseId}/challenges/{challengeId}/intro`: what a student reads
 * before opening an attempt (row 83 of the pending tasks). Fields arrive in camelCase through the
 * case-converter interceptor.
 */
export interface ChallengeIntro {
  challengeId: string;
  title: string;
  /** The author's HTML statement; it is sanitized again when shown. */
  description: string | null;
  type: ChallengeIntroType;
  difficulty: string;
  /** Attempts allowed, null when unlimited. */
  retries: number | null;
  timeLimitMinutes: number | null;
  dueDate: string | null;
  approvalThreshold: number | null;
  thresholdInclusive: boolean | null;
  xp: number | null;
  coins: number | null;
  itemsAllowed: boolean | null;
  llmAllowed: boolean | null;
}

/**
 * `GET /engine-challenge/courses/{courseId}/challenges/{challengeId}/item-policy?node_id=`: the item
 * rules the student's next attempt would follow, the same ones the Motor sends to Accounting when
 * it reserves (back #489). With an open attempt, the rules frozen in it.
 */
export interface ChallengeItemPolicy {
  /** Whether any item enters the attempt. */
  itemsAllowed: boolean;
  /** Accounting effect codes that may enter; empty means every effect when items are allowed. */
  allowedItemEffects: string[];
  /** Most items per attempt, null for no limit. */
  maxItemsPerAttempt: number | null;
  /** Whether the attempt opens as an exam. */
  exam: boolean;
}

/** Path of a challenge introduction, shared by the live read and the one-off read. */
function challengeIntroUrl(courseId: string, challengeId: string): string {
  return `/engine-challenge/courses/${encodeURIComponent(courseId)}/challenges/${encodeURIComponent(challengeId)}/intro`;
}

/** Reads the introduction of a challenge for the student about to open it. */
@Injectable({ providedIn: 'root' })
export class ChallengeIntroService {
  private readonly http = inject(HttpGenericService);

  /**
   * Live read of a challenge introduction; idle while either id is missing.
   * Its failures are shown by the page itself, so they never raise the global toast.
   */
  intro(
    courseId: () => string | undefined,
    challengeId: () => string | undefined,
  ): HttpResourceRef<ChallengeIntro | undefined> {
    return this.http.resource<ChallengeIntro>(() => {
      const course = courseId();
      const challenge = challengeId();
      return course && challenge
        ? {
            url: challengeIntroUrl(course, challenge),
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * One-off read of a challenge introduction, for a check that runs once (the entry question).
   * Its failures are handled by the caller, so they never raise the global toast.
   * @param courseId course-cohort of the challenge
   * @param challengeId challenge to read
   */
  read(courseId: string, challengeId: string): Observable<ChallengeIntro> {
    return this.http.get<ChallengeIntro>(challengeIntroUrl(courseId, challengeId), {
      context: skipErrorToast(),
    });
  }

  /**
   * One-off read of the item rules the student's next attempt would follow, for the entry question.
   * Its failures are handled by the caller, so they never raise the global toast.
   * @param courseId course-cohort of the challenge
   * @param challengeId challenge to read
   * @param nodeId roadmap node the attempt opens from; without it only the version rules answer
   */
  itemPolicy(
    courseId: string,
    challengeId: string,
    nodeId?: string,
  ): Observable<ChallengeItemPolicy> {
    const base = `/engine-challenge/courses/${encodeURIComponent(courseId)}/challenges/${encodeURIComponent(challengeId)}/item-policy`;
    const url = nodeId ? `${base}?node_id=${encodeURIComponent(nodeId)}` : base;
    return this.http.get<ChallengeItemPolicy>(url, { context: skipErrorToast() });
  }

  /**
   * Modality of one challenge, for a screen that has to choose how to open it before the student
   * reads the introduction (a roadmap exam node, which the roadmap itself types as `boss`).
   *
   * This is the only challenge read a student may make: the catalog lookup is staff-only and
   * answers 403, so guessing the modality would send a practical exam to the theoretical screen.
   * Its failure belongs to the caller, which tells it instead of the global toast.
   *
   * @param courseId course cohort the student is playing
   * @param challengeId challenge behind the node
   * @returns its modality as the Motor names it
   */
  modality(courseId: string, challengeId: string): Observable<ChallengeIntroType> {
    return this.read(courseId, challengeId).pipe(map(intro => intro.type));
  }
}
