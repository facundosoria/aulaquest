import { GradeScale, toScaleCents } from './grade-scale';

/** One question as the preview sees it: its maximum and what it has now, both on 100. */
export interface PreviewQuestion {
  /** Any id that tells the questions apart; the preview never sends it. */
  readonly key: string;
  readonly pointsPossible: number;
  /** Null while nobody graded the question: the total cannot be computed then. */
  readonly pointsObtained: number | null;
}

/** Points the professor typed for some questions, by `key`, on 100. Untouched ones keep theirs. */
export type PreviewEdits = Readonly<Record<string, number>>;

/**
 * The total grade before and after the edits, in the scale of the content (10 or 100), with the
 * difference. It does not say whether the grade crosses the approval mark: the engine owns that threshold and
 * the front does not know it (an assignment may ask for 70). Null where the total cannot be computed.
 */
export interface TotalGradePreview {
  readonly before: number | null;
  readonly after: number | null;
  /** `after` minus `before`, in the scale; null when either one is null. */
  readonly delta: number | null;
}

/** Half up to whole cents of the value, the way the backend rounds (CI-69). Negative values stay signed. */
const toCents = (value: number): number => Math.round(value * 100);

/**
 * The total on 100, in cents: the points obtained over the points possible, times 100, rounded
 * half up and kept between 0 and 100. The points of each question are summed in cents first, so
 * the float drift of `33.33 * 3` never reaches the total.
 * @returns the total in cents of 100, or null when a question has no points or the maximum is 0
 */
const totalCentsOn100 = (
  questions: readonly PreviewQuestion[],
  edits: PreviewEdits,
): number | null => {
  let obtained = 0;
  let possible = 0;
  for (const question of questions) {
    const value = edits[question.key] ?? question.pointsObtained;
    if (value === null || value === undefined) {
      return null;
    }
    obtained += toCents(value);
    possible += toCents(question.pointsPossible);
  }
  if (possible <= 0) {
    return null;
  }
  // obtained / possible is a share; on 100 it is that share times 100, in cents: times 10000.
  const raw = (obtained * 10000) / possible;
  return Math.min(10000, Math.max(0, Math.round(raw)));
};

/**
 * Previews the total grade the professor would get if the edits were applied. It is the same
 * formula as the backend: total = sum(obtained) / sum(possible) * 100, half up to two decimals and
 * kept between 0 and 100, then divided by 10 for a scale of 10. It only reads: no call is made.
 * @param questions the questions with their maximum and their points now, on 100
 * @param edits the points the professor typed, by question key, on 100
 * @param gradeScale the scale the grade is shown in
 * @returns the totals before and after, and their difference
 */
export const previewTotalGrade = (
  questions: readonly PreviewQuestion[],
  edits: PreviewEdits,
  gradeScale: GradeScale,
): TotalGradePreview => {
  const beforeOn100 = totalCentsOn100(questions, {});
  const afterOn100 = totalCentsOn100(questions, edits);
  const before = beforeOn100 === null ? null : toScaleCents(beforeOn100 / 100, gradeScale);
  const after = afterOn100 === null ? null : toScaleCents(afterOn100 / 100, gradeScale);
  return {
    before: before === null ? null : before / 100,
    after: after === null ? null : after / 100,
    delta: before === null || after === null ? null : (after - before) / 100,
  };
};
