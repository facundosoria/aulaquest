import { PendingByContent, PendingCorrection } from './manual-correction.models';

/**
 * An answer the professor graded in this visit (HU123). The service takes it
 * out of the queue, so the page keeps it to show it as done until a reload.
 */
export interface GradedAnswer {
  readonly item: PendingCorrection;
  /** The settled grade, already on the content's scale, e.g. "2,50". */
  readonly points: string;
  /** What the professor wrote for the student, if anything. */
  readonly feedback: string | null;
  /** Whether it was the last open answer of its submission. */
  readonly challengeGraded: boolean;
}

/** One answer of a group, in its fixed place: still to grade, or graded in this visit. */
export interface QueueAnswer {
  readonly item: PendingCorrection;
  readonly graded: GradedAnswer | null;
}

/** The answers of one content, as the queue shows them (HU123). */
export interface QueueGroup {
  readonly contentId: string;
  /** The engine challenge of the content, to name it; null until the service sends it. */
  readonly challengeId: string | null;
  /** 1-based, in the order the queue shows the groups: names a group without a title. */
  readonly position: number;
  /**
   * HU96: the closest last moment to grade (ISO-8601 UTC), or null. Falls back
   * to the HU82 deadline when the service does not send the HU96 cutoff.
   */
  readonly dueAt: string | null;
  /** HU96: the closest professor's deadline (ISO-8601 UTC), or null. */
  readonly teacherDueAt: string | null;
  /** Every answer in the order the queue first showed it, so each keeps its number. */
  readonly answers: readonly QueueAnswer[];
  /** The answers still to grade, in the same order. */
  readonly pending: readonly PendingCorrection[];
  /** How many were graded in this visit. */
  readonly gradedCount: number;
}

/**
 * Puts the answers to the same question together, so the professor grades a whole
 * question with one rubric before moving to the next. The service does not send
 * which question an answer belongs to (HU56), so the statement names it. Stable:
 * questions keep the order of their first answer, answers keep theirs.
 * @param answers the answers of one content, in the order the queue first showed them
 * @returns the same answers, question by question
 */
const byQuestion = (answers: readonly QueueAnswer[]): QueueAnswer[] => {
  const questions = new Map<string, QueueAnswer[]>();
  for (const answer of answers) {
    const sameQuestion = questions.get(answer.item.statement) ?? [];
    sameQuestion.push(answer);
    questions.set(answer.item.statement, sameQuestion);
  }
  return [...questions.values()].flat();
};

/**
 * Groups the queue by content, and each content question by question. Each answer
 * keeps the place it had the first time the queue showed it, so a graded answer
 * stays where it was instead of moving to the end. Each answer is identified only
 * by its correctionId (HU56).
 * @param items the pending answers, oldest first
 * @param counts how many answers wait in each content, with its closest deadline
 * @param graded the answers graded in this visit
 * @param order every correctionId in the order the queue first showed it
 * @returns one group per content, in the order of its first answer
 */
export const groupQueue = (
  items: readonly PendingCorrection[],
  counts: readonly PendingByContent[],
  graded: readonly GradedAnswer[],
  order: readonly string[],
): QueueGroup[] => {
  const gradedById = new Map(graded.map(answer => [answer.item.correctionId, answer]));
  const byId = new Map<string, QueueAnswer>();
  for (const item of items) {
    byId.set(item.correctionId, { item, graded: gradedById.get(item.correctionId) ?? null });
  }
  for (const answer of graded) {
    byId.set(answer.item.correctionId, { item: answer.item, graded: answer });
  }
  const rank = new Map(order.map((id, index) => [id, index]));
  const sorted = [...byId.values()].sort(
    (a, b) =>
      (rank.get(a.item.correctionId) ?? Number.MAX_SAFE_INTEGER) -
      (rank.get(b.item.correctionId) ?? Number.MAX_SAFE_INTEGER),
  );

  const contents: string[] = [];
  const answersOf = new Map<string, QueueAnswer[]>();
  for (const answer of sorted) {
    const contentId = answer.item.contentId;
    if (!answersOf.has(contentId)) {
      contents.push(contentId);
      answersOf.set(contentId, []);
    }
    answersOf.get(contentId)?.push(answer);
  }

  const countOf = new Map(counts.map(count => [count.contentId, count]));
  return contents.map((contentId, index) => {
    const answers = byQuestion(answersOf.get(contentId) ?? []);
    const count = countOf.get(contentId);
    const challengeId =
      answers.find(answer => answer.item.challengeId)?.item.challengeId ??
      count?.challengeId ??
      null;
    return {
      contentId,
      challengeId,
      position: index + 1,
      dueAt: count?.nextEditableUntil ?? count?.nextDueAt ?? null,
      teacherDueAt: count?.nextTeacherDueAt ?? null,
      answers,
      pending: answers.filter(answer => !answer.graded).map(answer => answer.item),
      gradedCount: answers.filter(answer => answer.graded).length,
    };
  });
};

/**
 * The answer to show after grading one: the next one still to grade after it,
 * or the first one before it, so the professor moves forward (HU123).
 * @param group the group, as it was before grading
 * @param gradedId the answer just graded
 * @returns the next answer to grade, or null when every answer is graded
 */
export const nextToGrade = (group: QueueGroup, gradedId: string): string | null => {
  const index = group.answers.findIndex(answer => answer.item.correctionId === gradedId);
  const waiting = (answer: QueueAnswer): boolean =>
    !answer.graded && answer.item.correctionId !== gradedId;
  const after = group.answers.slice(index + 1).find(waiting);
  const before = group.answers.slice(0, Math.max(index, 0)).find(waiting);
  return (after ?? before)?.item.correctionId ?? null;
};
