import { DimensionScores, GoldenSetCase } from './calibration.models';
import { ScoreSource } from './calibration-bundle.models';
import { TeamRehearsal } from './copilot/copilot.models';

/** A reference score and the model's rehearsal differ from this many points: worth a look. */
export const DOUBT_GAP = 15;

/** A test case as the review reads it: the golden set case plus what the backend adds to it. */
export type ReviewCase = GoldenSetCase & {
  /** Where each reference score comes from; a missing key reads as the teacher's. */
  score_sources?: Partial<Record<string, ScoreSource>> | null;
  /** What the model scored in a rehearsal, only to compare: never the reference. */
  rehearsal_scores?: DimensionScores | null;
  rehearsal_team?: TeamRehearsal | null;
  /** The model gave very different scores across the rehearsals of this case. */
  unstable?: boolean | null;
};

/** @returns the i18n key of the origin of a reference score ("Tu nota", "Objetivo del caso"...) */
export function scoreSourceKey(source: ScoreSource | undefined | null): string {
  switch (source) {
    case 'TARGET':
      return 'calibrationFlow.review.source.TARGET';
    case 'MODEL_ACCEPTED':
      return 'calibrationFlow.review.source.MODEL_ACCEPTED';
    default:
      return 'calibrationFlow.review.source.TEACHER';
  }
}

/**
 * @returns the dimensions where the rehearsal and the reference differ by {@link DOUBT_GAP} points
 *   or more; none when the case came without a rehearsal
 */
export function doubtfulDimensions(item: ReviewCase, keys: readonly string[]): string[] {
  if (item.rehearsal_team) {
    return item.rehearsal_team.dimensions
      .filter(dimension => dimension.outcome !== 'AGREED' && keys.includes(dimension.key))
      .map(dimension => dimension.key);
  }
  const rehearsal = item.rehearsal_scores;
  if (!rehearsal) return [];
  return keys.filter(key => {
    const reference = item.reference_scores[key];
    const tried = rehearsal[key];
    return (
      typeof reference === 'number' &&
      typeof tried === 'number' &&
      Math.abs(reference - tried) >= DOUBT_GAP
    );
  });
}

/** @returns whether the card of the case is highlighted: a big gap, or an unstable case */
export function isDoubtful(item: ReviewCase, keys: readonly string[]): boolean {
  if (item.rehearsal_team) return item.rehearsal_team.has_differences;
  return item.unstable === true || doubtfulDimensions(item, keys).length > 0;
}
