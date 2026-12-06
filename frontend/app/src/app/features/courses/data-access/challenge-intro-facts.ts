import { I18nParams } from '../../../core/i18n';
import { ChallengeIntro } from './challenge-intro.service';

/** One fact of the rules of an attempt, already in words. */
export interface IntroFact {
  key: string;
  label: string;
  value: string;
}

/** Translator of the introduction keys (`courses.challengeIntro.*`). */
export type IntroTranslate = (key: string, params?: I18nParams) => string;

/** Effective node rules and the student's known attempt history. */
export interface IntroRules {
  readonly retries: number | null;
  readonly timeLimitMinutes: number | null;
  readonly used: number | null;
  readonly isExam: boolean;
  readonly livesPolicy: string | null;
  readonly itemsAllowed: boolean | null;
  readonly llmAllowed: boolean;
}

/** Attempts in the words appropriate to the node's policy. */
export function introAttemptsValue(rules: IntroRules, t: IntroTranslate): string {
  if (rules.livesPolicy === 'RECOVERY') return t('facts.recoveryAttempts');
  const free = rules.retries;
  if (free === null) return t('facts.unlimited');
  if (rules.isExam) {
    const total = free + 1;
    return rules.used === null
      ? t('facts.attemptsTotal', { total })
      : t('facts.attemptsOf', { used: rules.used, total });
  }
  if (free === 0) return t('facts.attemptsFreeNone');
  if (rules.used === null) return t('facts.attemptsFreeTotal', { total: free });
  return rules.used < free
    ? t('facts.attemptsFreeOf', { used: rules.used, total: free })
    : t('facts.attemptsFreeUsed');
}

/**
 * The rules that decide how an attempt goes, only the ones the challenge defines. Shared by the
 * introduction and the launch wizard, so both say the same thing with the same words.
 * @param intro the introduction the Motor returned
 * @param t translator of the introduction keys
 * @param rules effective node rules and attempt history
 * @param formatDate formats the due date of the challenge
 * @returns the facts, in display order
 */
export function introFacts(
  intro: ChallengeIntro,
  t: IntroTranslate,
  rules: IntroRules,
  formatDate: (value: string) => string,
): IntroFact[] {
  const facts: IntroFact[] = [];
  // A challenge that puts no life at stake (`LLM`) has no "attempts without losing a life": the
  // number would only confuse next to "Este desafío no usa vidas".
  if (rules.isExam || rules.livesPolicy !== 'LLM') {
    facts.push({
      key: 'attempts',
      label: t(
        rules.livesPolicy === 'RECOVERY'
          ? 'facts.lives'
          : rules.isExam
            ? 'facts.attempts'
            : 'facts.freeAttempts',
      ),
      value: introAttemptsValue(rules, t),
    });
  }
  facts.push({
    key: 'time',
    label: t('facts.time'),
    value:
      rules.timeLimitMinutes === null || rules.timeLimitMinutes === 0
        ? t('facts.noTimeLimit')
        : t('facts.minutes', { minutes: rules.timeLimitMinutes }),
  });
  if (intro.approvalThreshold !== null) {
    facts.push({
      key: 'threshold',
      label: t('facts.threshold'),
      value: t(intro.thresholdInclusive ? 'facts.thresholdFrom' : 'facts.thresholdAbove', {
        score: intro.approvalThreshold,
      }),
    });
  }
  if (intro.dueDate) {
    facts.push({ key: 'due', label: t('facts.due'), value: formatDate(intro.dueDate) });
  }
  if (intro.xp !== null) {
    facts.push({
      key: 'xp',
      label: t('facts.xp'),
      value: t('facts.xpValue', { amount: intro.xp }),
    });
  }
  if (intro.coins !== null) {
    facts.push({
      key: 'coins',
      label: t('facts.coins'),
      value: t('facts.coinsValue', { amount: intro.coins }),
    });
  }
  return facts;
}

/**
 * A date the way the introduction says it: day and time, in the language of the page.
 * @param value ISO date
 * @param locale locale of the page
 * @returns the date in words, or the value itself when it is not a date
 */
export function formatIntroDate(value: string, locale: string): string {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}
