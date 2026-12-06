import { GradeAdjustment, GradeAdjustments, GradeChange } from './code-review.models';

/** The back accepts up to 2000 Unicode characters in the reason. */
export const REASON_MAX_LENGTH = 2000;

/** 0 to 100 with at most two decimals; the back rejects anything else instead of rounding it. */
const QUALITY_PATTERN = /^\d{1,3}(\.\d{1,2})?$/;

/** The grade typed by the teacher, or null when it is not a valid 0-100 grade. A comma is read as a point. */
export function parseQuality(text: string): number | null {
  const normalized = text.trim().replace(',', '.');
  if (!QUALITY_PATTERN.test(normalized)) return null;
  const value = Number(normalized);
  return value >= 0 && value <= 100 ? value : null;
}

export type QualityProblem = 'required' | 'invalid';
export type ReasonProblem = 'tooLong';

/** What the grade section says about what was typed in it. */
export interface GradeDraft {
  /** The teacher typed something there: an empty section means "do not adjust". */
  readonly touched: boolean;
  readonly change: GradeChange | null;
  readonly qualityProblem: QualityProblem | null;
  readonly reasonProblem: ReasonProblem | null;
}

/**
 * Reads the optional grade section. Both fields empty is "no adjustment"; once one has text, the
 * grade must be valid. The reason is optional, also with the waiver: an empty one travels as `''`
 * and the back stores its standard text instead. The waiver of the minimums travels with the grade
 * only when the teacher checked it.
 */
export function readGradeDraft(
  qualityText: string,
  reasonText: string,
  minimumsWaived = false,
): GradeDraft {
  const quality = qualityText.trim();
  const reason = reasonText.trim();
  if (quality === '' && reason === '') {
    return { touched: false, change: null, qualityProblem: null, reasonProblem: null };
  }
  const parsed = quality === '' ? null : parseQuality(quality);
  const qualityProblem: QualityProblem | null =
    quality === '' ? 'required' : parsed === null ? 'invalid' : null;
  const reasonProblem: ReasonProblem | null =
    [...reason].length > REASON_MAX_LENGTH ? 'tooLong' : null;
  const change: GradeChange | null =
    parsed !== null && reasonProblem === null
      ? { quality: parsed, reason, ...(minimumsWaived ? { minimumsWaived: true as const } : {}) }
      : null;
  return { touched: true, change, qualityProblem, reasonProblem };
}

/**
 * The automatic 0 of the integrity sanction when it is the grade in force: the newest revision was
 * appended by the platform (origin INTEGRITY) because the capture of the attempt was proven disabled.
 * Null otherwise, including after a professor corrected it.
 */
export function integritySanction(
  info: GradeAdjustments | null | undefined,
): GradeAdjustment | null {
  const latest = info?.adjustments[0];
  return latest?.origin === 'INTEGRITY' ? latest : null;
}
