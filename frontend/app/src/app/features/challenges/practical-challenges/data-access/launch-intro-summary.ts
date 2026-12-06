import { computed, inject, Signal } from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import {
  IntroFact,
  IntroTranslate,
  IntroRules,
  formatIntroDate,
  introFacts,
} from '../../../courses/data-access/challenge-intro-facts';
import { ChallengeIntroService } from '../../../courses/data-access/challenge-intro.service';
import { CohortGradesService } from '../../../courses/data-access/cohort-grades.service';

/** What the introduction said about the rules of the attempt, for the summary of the wizard. */
export interface LaunchIntroSummary {
  /** Attempts, time, threshold, due date and rewards, in the words of the introduction. */
  readonly facts: Signal<readonly IntroFact[]>;
  /** Items and AI assistant allowances, in words. */
  readonly helpers: Signal<readonly string[]>;
  /** The statement the professor wrote, in HTML, or null while unread or empty. */
  readonly statement: Signal<string | null>;
}

/**
 * Reads the introduction of a challenge to show its rules in the launch wizard. It reuses the words
 * and the builder of the introduction screen, so both say the same. Without the course there is
 * nothing to read (the screen was opened from outside the course) and the summary is empty.
 * Call it in an injection context.
 * @param courseId course the student opened the challenge from
 * @param challengeId the challenge
 * @returns the facts and helpers, empty until read
 */
export function launchIntroSummary(
  courseId: () => string | undefined,
  challengeId: () => string | undefined,
  rules: () => IntroRules | undefined = () => undefined,
  introStatement: () => string | undefined = () => undefined,
): LaunchIntroSummary {
  const i18n = inject(I18nPort);
  const intro = inject(ChallengeIntroService).intro(courseId, challengeId);
  const history = inject(CohortGradesService).ownBreakdown(courseId);
  const data = computed(() => (intro.hasValue() ? (intro.value() ?? null) : null));
  const used = computed(() => {
    const own = history.hasValue()
      ? history.value()?.challenges.find(item => item.challengeId === challengeId())
      : undefined;
    if (!history.hasValue()) return null;
    return own?.attemptsUsed ?? own?.attempts.length ?? 0;
  });

  const facts = computed<readonly IntroFact[]>(() => {
    i18n.lang();
    const current = data();
    if (!current) return [];
    const t: IntroTranslate = (key, params) => i18n.t('courses.challengeIntro.' + key, params);
    return introFacts(
      current,
      t,
      rules() ?? {
        retries: current.retries,
        timeLimitMinutes: current.timeLimitMinutes,
        used: used(),
        isExam: false,
        livesPolicy: null,
        itemsAllowed: current.itemsAllowed,
        llmAllowed: current.llmAllowed === true,
      },
      value => formatIntroDate(value, i18n.locale()),
    );
  });
  const helpers = computed<readonly string[]>(() => {
    i18n.lang();
    const current = data();
    if (!current) return [];
    const words: string[] = [];
    const effective = rules();
    if (effective ? effective.itemsAllowed : current.itemsAllowed)
      words.push(i18n.t('courses.challengeIntro.itemsAllowed'));
    if (effective ? effective.llmAllowed : current.llmAllowed)
      words.push(i18n.t('courses.challengeIntro.llmAllowed'));
    return words;
  });
  // A statement made only of spaces is no statement: the README is shown instead.
  const statement = computed(() => {
    const cached = introStatement()?.trim() ?? '';
    const text = cached.length > 0 ? cached : (data()?.description?.trim() ?? '');
    return text.length > 0 ? text : null;
  });
  return { facts, helpers, statement };
}
