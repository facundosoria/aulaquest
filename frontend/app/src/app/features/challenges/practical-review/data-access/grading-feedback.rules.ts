import {
  CodeReviewList,
  GradingFeedback,
  GradingFeedbackComment,
  GradingFeedbackContent,
  GradingFeedbackDraft,
  GradingFeedbackEdit,
  GradingFeedbackView,
} from './code-review.models';

/** An empty view, for a read that has not answered or a response without automatic feedback. */
export const EMPTY_GRADING_FEEDBACK: GradingFeedbackView = { published: null, draft: null };

/**
 * Tolerant read of the automatic feedback of a code-review list. An older backend that does not
 * send `grading_feedback` yet answers as "no automatic feedback", never as an error.
 * @param list the read list, if any
 * @returns the published feedback and the caller's draft, both nullable
 */
export function gradingFeedbackOf(list: CodeReviewList | null | undefined): GradingFeedbackView {
  const view = list?.gradingFeedback;
  return {
    published: view?.published ?? null,
    draft: view?.draft ?? null,
    ...(view?.aiNotes ? { aiNotes: view.aiNotes } : {}),
  };
}

/** @returns whether the content has anything worth showing */
export function hasFeedbackContent(content: GradingFeedbackContent | null | undefined): boolean {
  if (!content) return false;
  return !!content.summary?.trim() || content.criteria.length > 0 || content.comments.length > 0;
}

/** @returns the label of a criterion, or its identifier while the rubric is unknown */
export function criterionLabel(
  criterionId: string,
  criteria: readonly { criterionId: string; label: string }[],
): string {
  return criteria.find(criterion => criterion.criterionId === criterionId)?.label ?? criterionId;
}

/** @returns the grade as text, or null while there is none */
export function gradeText(
  feedback: GradingFeedback | null | undefined,
  formatNumber: (value: number) => string,
): string | null {
  const grade = feedback?.grade;
  if (grade === null || grade === undefined || grade === '') return null;
  const value = typeof grade === 'number' ? grade : Number(grade);
  if (!Number.isFinite(value)) return String(grade);
  return formatNumber(value);
}

/** @returns the position of a comment, e.g. `src/Calculator.java:10-12` */
export function commentPosition(
  comment: Pick<GradingFeedbackComment, 'path' | 'startLine' | 'endLine'>,
): string {
  return comment.startLine === comment.endLine
    ? `${comment.path}:${comment.startLine}`
    : `${comment.path}:${comment.startLine}-${comment.endLine}`;
}

/**
 * Whether the teacher's draft carries changes the student cannot see yet.
 * @param view published feedback and the caller's draft
 * @returns true when a draft exists and differs from the publication
 */
export function hasUnpublishedDraft(view: GradingFeedbackView): boolean {
  if (!view.draft) return false;
  if (!view.published) return hasFeedbackContent(view.draft.content);
  return !sameContent(view.published.content, view.draft.content);
}

/** @returns whether two contents say the same thing */
export function sameContent(left: GradingFeedbackContent, right: GradingFeedbackContent): boolean {
  if ((left.summary ?? '') !== (right.summary ?? '')) return false;
  if (left.criteria.length !== right.criteria.length) return false;
  if (
    left.criteria.some(
      (criterion, index) =>
        criterion.criterionId !== right.criteria[index]?.criterionId ||
        criterion.feedback !== right.criteria[index]?.feedback,
    )
  ) {
    return false;
  }
  if (left.comments.length !== right.comments.length) return false;
  return left.comments.every((comment, index) => {
    const other = right.comments[index];
    return (
      !!other &&
      comment.commentId === other.commentId &&
      comment.body === other.body &&
      comment.path === other.path &&
      comment.startLine === other.startLine &&
      comment.endLine === other.endLine
    );
  });
}

/** The working copy of an edit: what the teacher sees while editing, before saving. */
export interface GradingFeedbackWorkingCopy {
  readonly summary: string;
  readonly language?: string | null;
  readonly criteria: readonly {
    criterionId: string;
    feedback: string;
    scoringGuidance?: string | null;
    strengths?: readonly string[] | null;
    improvements?: readonly string[] | null;
  }[];
  readonly comments: readonly GradingFeedbackComment[];
}

/** @returns the editable copy of a draft (or of the publication when no draft exists yet) */
export function workingCopyOf(
  source: GradingFeedbackDraft | GradingFeedback | null | undefined,
): GradingFeedbackWorkingCopy {
  return {
    summary: source?.content.summary ?? '',
    language: source?.content.language ?? null,
    criteria: (source?.content.criteria ?? []).map(criterion => ({ ...criterion })),
    comments: (source?.content.comments ?? []).map(comment => ({ ...comment })),
  };
}

/** @returns whether two server copies (draft or publication) carry the same content */
export function sameCopy(
  left: GradingFeedbackDraft | GradingFeedback | null | undefined,
  right: GradingFeedbackDraft | GradingFeedback | null | undefined,
): boolean {
  if (!left || !right) return !left && !right;
  return sameContent(left.content, right.content);
}

/**
 * Moves the teacher's unsaved texts onto a newer server copy of the same draft: a field the
 * teacher changed keeps the local text, every other field takes the server one, so an added
 * observation or a saved edit shows up without losing what is still being written.
 * @param next the newer server copy
 * @param local what the teacher sees now
 * @param base the server copy the local texts started from
 * @returns the working copy over the newer server copy
 */
export function rebaseWorkingCopy(
  next: GradingFeedbackWorkingCopy,
  local: GradingFeedbackWorkingCopy,
  base: GradingFeedbackWorkingCopy,
): GradingFeedbackWorkingCopy {
  return {
    summary: local.summary !== base.summary ? local.summary : next.summary,
    language: next.language ?? null,
    criteria: next.criteria.map(criterion => {
      const mine = local.criteria.find(item => item.criterionId === criterion.criterionId);
      const before = base.criteria.find(item => item.criterionId === criterion.criterionId);
      return mine && before && mine.feedback !== before.feedback
        ? { ...criterion, feedback: mine.feedback }
        : criterion;
    }),
    comments: next.comments.map(comment => {
      const mine = local.comments.find(item => item.commentId === comment.commentId);
      const before = base.comments.find(item => item.commentId === comment.commentId);
      return mine && before && mine.body !== before.body
        ? { ...comment, body: mine.body }
        : comment;
    }),
  };
}

/** Builds the textual edit of the working copy against what is stored in the draft. */
export function editOf(
  working: GradingFeedbackWorkingCopy,
  stored: GradingFeedbackDraft | GradingFeedback | null | undefined,
  removedComments: readonly string[],
): GradingFeedbackEdit {
  const edit: {
    summary?: string | null;
    criterionFeedback?: Record<string, string>;
    commentBodies?: Record<string, string>;
    removedComments?: readonly string[];
  } = {};

  // The backend reads a null summary as "keep the current one" and refuses a blank one, so a
  // blank summary is never sent: the editor blocks it (see `hasBlankText`).
  const storedSummary = stored?.content.summary ?? '';
  if (working.summary !== storedSummary && working.summary.trim()) {
    edit.summary = working.summary;
  }

  const criterionChanges: Record<string, string> = {};
  for (const criterion of working.criteria) {
    const original = stored?.content.criteria.find(
      item => item.criterionId === criterion.criterionId,
    );
    if ((original?.feedback ?? '') !== criterion.feedback) {
      criterionChanges[criterion.criterionId] = criterion.feedback;
    }
  }
  if (Object.keys(criterionChanges).length > 0) edit.criterionFeedback = criterionChanges;

  const commentChanges: Record<string, string> = {};
  for (const comment of working.comments) {
    // A removed comment keeps its edited text locally; the backend refuses an id in both lists.
    if (removedComments.includes(comment.commentId)) continue;
    const original = stored?.content.comments.find(item => item.commentId === comment.commentId);
    if (original && original.body !== comment.body) {
      commentChanges[comment.commentId] = comment.body;
    }
  }
  if (Object.keys(commentChanges).length > 0) edit.commentBodies = commentChanges;

  if (removedComments.length > 0) edit.removedComments = removedComments;

  return edit;
}

/**
 * The backend refuses blank texts in a feedback: the summary, the explanation of a criterion and
 * the body of a comment that stays. The editor blocks saving instead of sending them.
 * @param working what the teacher sees
 * @param removedComments comments the teacher removed locally, which no longer count
 * @returns whether some text that has to be there is blank
 */
export function hasBlankText(
  working: GradingFeedbackWorkingCopy,
  removedComments: readonly string[],
): boolean {
  return (
    !working.summary.trim() ||
    working.criteria.some(criterion => !criterion.feedback.trim()) ||
    working.comments.some(
      comment => !removedComments.includes(comment.commentId) && !comment.body.trim(),
    )
  );
}

/** @returns whether the edit carries anything to save */
export function editHasChanges(edit: GradingFeedbackEdit): boolean {
  return (
    edit.summary !== undefined ||
    edit.criterionFeedback !== undefined ||
    edit.commentBodies !== undefined ||
    (edit.removedComments?.length ?? 0) > 0
  );
}

/**
 * The summary the backend writes by itself when a grading plan is published
 * (`GradingPlanPublicationService`): it says to read the breakdown, which is what the table
 * already is, so it is never worth showing. A summary the evaluator wrote is not this text.
 */
const FIXED_PLAN_SUMMARY =
  'Automatic evaluation completed. Consult the original criterion breakdown and required minima.';

/** @returns whether the text is the fixed summary of a plan publication, which says nothing */
export function isFixedPlanSummary(text: string | null | undefined): boolean {
  return (text ?? '').trim() === FIXED_PLAN_SUMMARY;
}
