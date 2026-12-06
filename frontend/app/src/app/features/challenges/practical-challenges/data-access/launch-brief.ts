import { I18nPort } from '../../../../core/i18n';
import { Difficulty, PracticalChallengeDetail } from './practical-challenges.models';
import { RunCommandShell } from './run-command';

/** One terminal the student can pick. */
export interface LaunchShellOption {
  readonly id: RunCommandShell;
  readonly label: string;
}

/** One fact about the challenge, shown as a chip. */
export interface LaunchBriefChip {
  readonly label: string;
  readonly tone: 'neutral' | 'success' | 'gold' | 'danger';
  /** Which fact this is, when a screen shows it apart from the others (the summary rows). */
  readonly kind?: 'language' | 'difficulty' | 'modality';
}

const DIFFICULTY_TONES: Record<Difficulty, LaunchBriefChip['tone']> = {
  [Difficulty.Basic]: 'success',
  [Difficulty.Medium]: 'gold',
  [Difficulty.Advanced]: 'danger',
};

/**
 * Language, difficulty and modality of a challenge as brief chips. Shared by the preparing and the
 * attempt launch pages, so both describe the challenge the same way.
 * @param i18n translator of the page
 * @param challenge the challenge, once read
 * @param languageLabel display label of the challenge language, from the language catalog
 * @returns the chips, in display order
 */
export function challengeBriefChips(
  i18n: I18nPort,
  challenge: PracticalChallengeDetail,
  languageLabel: string,
): readonly LaunchBriefChip[] {
  const labelOrKey = (key: string, fallback: string): string =>
    i18n.has(key) ? i18n.t(key) : fallback;
  const chips: LaunchBriefChip[] = [
    {
      label: languageLabel,
      tone: 'neutral',
      kind: 'language',
    },
  ];
  if (challenge.difficulty) {
    chips.push({
      label: i18n.t('attemptLaunch.difficultyChip', {
        level: labelOrKey(
          `practicalLabels.difficulty.${challenge.difficulty}`,
          challenge.difficulty,
        ),
      }),
      tone: DIFFICULTY_TONES[challenge.difficulty] ?? 'neutral',
      kind: 'difficulty',
    });
  }
  chips.push({
    label: labelOrKey(`practicalLabels.modality.${challenge.type}`, challenge.type),
    tone: 'neutral',
    kind: 'modality',
  });
  return chips;
}
