import type { CourseIntegrityRow, SimilarityLevel } from './evidence-integrity';

/** How much attention an attempt asks for when the professor decides what to open first. */
export type ReviewLevel = 'normal' | 'grave' | 'critical';

/**
 * Thresholds of a backend older than the calibrated levels, which sent only the score: from this similarity an
 * attempt is worth a look. A current backend sends the level and these are not used.
 */
export const SIMILARITY_GRAVE = 0.6;

/** Threshold of a backend older than the calibrated levels: from this similarity an attempt is opened first. */
export const SIMILARITY_CRITICAL = 0.85;

/** From this many signals to review an attempt is the first to open. */
export const SIGNALS_CRITICAL = 3;

/** The levels from the least to the most urgent; the position is the rank used to sort. */
export const REVIEW_LEVELS: readonly ReviewLevel[] = ['normal', 'grave', 'critical'];

/**
 * The attention the highest similarity of an attempt asks for: the level the backend calibrated, or, from an
 * older backend that sends only the score, the thresholds it used to share.
 */
export function similarityLevel(
  row: Pick<CourseIntegrityRow, 'maxSimilarity' | 'similarityLevel'>,
): SimilarityLevel {
  if (row.similarityLevel) {
    return row.similarityLevel;
  }
  if (row.maxSimilarity === null) {
    return 'NONE';
  }
  if (row.maxSimilarity >= SIMILARITY_CRITICAL) {
    return 'HIGH';
  }
  return row.maxSimilarity >= SIMILARITY_GRAVE ? 'MEDIUM' : 'LOW';
}

/**
 * The attention an attempt asks for, from its signals to review and its highest similarity. It orders the
 * attempts to open first and nothing else: it is not a verdict, it has no score and it never touches the
 * grade. A signal and a similar submission together ask for more than either alone. An attempt whose AI
 * grade is held under review (`aiDoubt`) asks for at least a grave look.
 */
export function reviewLevel(
  row: Pick<CourseIntegrityRow, 'priorityCount' | 'maxSimilarity' | 'similarityLevel'>,
  aiDoubt = false,
): ReviewLevel {
  const signals = row.priorityCount;
  const similarity = similarityLevel(row);
  const similar = similarity === 'MEDIUM' || similarity === 'HIGH';
  if (signals >= SIGNALS_CRITICAL || similarity === 'HIGH' || (signals >= 1 && similar)) {
    return 'critical';
  }
  // A grade the AI doubted is held until a teacher answers it: it is never below grave.
  return signals >= 1 || similar || aiDoubt ? 'grave' : 'normal';
}

/** The position of a level, 0 for normal, to sort by urgency. */
export function reviewRank(level: ReviewLevel): number {
  return REVIEW_LEVELS.indexOf(level);
}

/** Most urgent first; ties by signals, then by similarity, then by student for a stable order. */
export function compareByAttention(
  left: CourseIntegrityRow,
  right: CourseIntegrityRow,
  nameOf: (row: CourseIntegrityRow) => string,
  aiDoubtOf: (row: CourseIntegrityRow) => boolean = () => false,
): number {
  return (
    reviewRank(reviewLevel(right, aiDoubtOf(right))) -
      reviewRank(reviewLevel(left, aiDoubtOf(left))) ||
    Number(aiDoubtOf(right)) - Number(aiDoubtOf(left)) ||
    right.priorityCount - left.priorityCount ||
    (right.maxSimilarity ?? -1) - (left.maxSimilarity ?? -1) ||
    nameOf(left).localeCompare(nameOf(right))
  );
}
