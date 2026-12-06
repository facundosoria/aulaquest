import { describe, expect, it } from 'vitest';

import {
  GradingFeedbackComment,
  GradingFeedbackContent,
  GradingFeedbackDraft,
} from './code-review.models';
import {
  commentPosition,
  criterionLabel,
  editHasChanges,
  editOf,
  hasBlankText,
  gradeText,
  gradingFeedbackOf,
  hasFeedbackContent,
  hasUnpublishedDraft,
  isFixedPlanSummary,
  rebaseWorkingCopy,
  sameContent,
  sameCopy,
  workingCopyOf,
} from './grading-feedback.rules';

const comment = (overrides: Partial<GradingFeedbackComment> = {}): GradingFeedbackComment => ({
  commentId: 'g1',
  criterionId: 'code_quality',
  path: 'src/Calculator.java',
  startLine: 10,
  endLine: 12,
  body: 'Extraé la constante.',
  ...overrides,
});

const content = (overrides: Partial<GradingFeedbackContent> = {}): GradingFeedbackContent => ({
  summary: 'Buen trabajo.',
  criteria: [{ criterionId: 'code_quality', feedback: 'Mejorar nombres.' }],
  comments: [comment()],
  ...overrides,
});

const draft = (overrides: Partial<GradingFeedbackDraft> = {}): GradingFeedbackDraft => ({
  feedbackId: 'f1',
  baseRevision: 1,
  content: content(),
  ...overrides,
});

describe('grading feedback rules', () => {
  it('reads the automatic feedback tolerantly when the backend does not send it', () => {
    expect(gradingFeedbackOf(null)).toEqual({ published: null, draft: null });
    expect(gradingFeedbackOf({ published: [], draft: null })).toEqual({
      published: null,
      draft: null,
    });
    expect(
      gradingFeedbackOf({
        published: [],
        draft: null,
        gradingFeedback: { published: null, draft: draft() },
      }).draft?.feedbackId,
    ).toBe('f1');
  });

  it('knows when there is something to show', () => {
    expect(hasFeedbackContent(null)).toBe(false);
    expect(hasFeedbackContent(content({ summary: '  ', criteria: [], comments: [] }))).toBe(false);
    expect(hasFeedbackContent(content({ summary: null }))).toBe(true);
  });

  it('falls back to the criterion id while the rubric is unknown', () => {
    expect(criterionLabel('code_quality', [])).toBe('code_quality');
    expect(
      criterionLabel('code_quality', [{ criterionId: 'code_quality', label: 'Code quality' }]),
    ).toBe('Code quality');
  });

  it('delegates numeric grades to the active formatter and preserves empty or textual grades', () => {
    const values: number[] = [];
    const format = (value: number): string => {
      values.push(value);
      return String(value);
    };
    expect(gradeText({ content: content(), grade: 85.5 }, format)).toBe('85.5');
    expect(gradeText({ content: content(), grade: '100.00' }, format)).toBe('100');
    expect(gradeText({ content: content(), grade: 0 }, format)).toBe('0');
    expect(gradeText({ content: content(), grade: 'PASS' }, format)).toBe('PASS');
    expect(gradeText({ content: content(), grade: null }, format)).toBeNull();
    expect(gradeText({ content: content(), grade: '' }, format)).toBeNull();
    expect(gradeText(null, format)).toBeNull();
    expect(values).toEqual([85.5, 100, 0]);
  });

  it('names the position of a comment', () => {
    expect(commentPosition(comment())).toBe('src/Calculator.java:10-12');
    expect(commentPosition(comment({ endLine: 10 }))).toBe('src/Calculator.java:10');
  });

  it('detects a draft that differs from the publication', () => {
    expect(hasUnpublishedDraft({ published: null, draft: null })).toBe(false);
    expect(hasUnpublishedDraft({ published: content({}) as never, draft: null })).toBe(false);
    expect(
      hasUnpublishedDraft({
        published: { content: content() },
        draft: draft({ content: content() }),
      }),
    ).toBe(false);
    expect(
      hasUnpublishedDraft({
        published: { content: content() },
        draft: draft({ content: content({ summary: 'Otro resumen.' }) }),
      }),
    ).toBe(true);
  });

  it('compares the collections, not only the summary', () => {
    expect(sameContent(content(), content())).toBe(true);
    expect(sameContent(content(), content({ criteria: [] }))).toBe(false);
    expect(sameContent(content(), content({ comments: [comment({ body: 'Otro' })] }))).toBe(false);
    expect(sameContent(content(), content({ comments: [comment({ endLine: 13 })] }))).toBe(false);
  });

  it('builds the working copy from a draft or a publication', () => {
    expect(workingCopyOf(null)).toEqual({
      summary: '',
      language: null,
      criteria: [],
      comments: [],
    });
    const working = workingCopyOf(draft());
    expect(working.summary).toBe('Buen trabajo.');
    expect(working.comments[0]?.commentId).toBe('g1');
  });

  it('sends only the texts that changed', () => {
    const stored = draft();
    const working = workingCopyOf(stored);
    const edit = editOf(
      {
        ...working,
        summary: 'Otro resumen.',
        criteria: [{ criterionId: 'code_quality', feedback: 'Mejorar nombres y métodos.' }],
        comments: [{ ...working.comments[0], body: 'Otro comentario.' }],
      },
      stored,
      ['g2'],
    );

    expect(edit).toEqual({
      summary: 'Otro resumen.',
      criterionFeedback: { code_quality: 'Mejorar nombres y métodos.' },
      commentBodies: { g1: 'Otro comentario.' },
      removedComments: ['g2'],
    });
  });

  it('sends nothing when the working copy has not changed', () => {
    const stored = draft();
    const edit = editOf(workingCopyOf(stored), stored, []);
    expect(editHasChanges(edit)).toBe(false);
    expect(edit).toEqual({});
  });

  it('compares server copies by content, null included', () => {
    expect(sameCopy(null, undefined)).toBe(true);
    expect(sameCopy(draft(), null)).toBe(false);
    expect(sameCopy(draft(), draft({ feedbackId: 'other' }))).toBe(true);
    expect(sameCopy(draft(), draft({ content: content({ comments: [] }) }))).toBe(false);
  });

  it('keeps unsaved texts when a newer copy of the same draft arrives', () => {
    const base = workingCopyOf(draft());
    const local = { ...base, summary: 'Escribiendo...' };
    const next = workingCopyOf(
      draft({
        content: content({
          criteria: [{ criterionId: 'code_quality', feedback: 'Del servidor.' }],
          comments: [comment(), comment({ commentId: 'g2', body: 'Nuevo.' })],
        }),
      }),
    );

    const rebased = rebaseWorkingCopy(next, local, base);

    expect(rebased.summary).toBe('Escribiendo...');
    expect(rebased.criteria[0]?.feedback).toBe('Del servidor.');
    expect(rebased.comments.map(item => item.commentId)).toEqual(['g1', 'g2']);
  });

  it('keeps an unsaved criterion text and comment body over the newer copy', () => {
    const base = workingCopyOf(draft());
    const local = {
      ...base,
      criteria: [{ criterionId: 'code_quality', feedback: 'Mío.' }],
      comments: [{ ...base.comments[0], body: 'Cuerpo mío.' }],
    };

    const rebased = rebaseWorkingCopy(base, local, base);

    expect(rebased.criteria[0]?.feedback).toBe('Mío.');
    expect(rebased.comments[0]?.body).toBe('Cuerpo mío.');
  });

  it('never sends a blank summary: null would keep the old one and the backend refuses ""', () => {
    const edit = editOf({ summary: '', criteria: [], comments: [] }, draft(), []);
    expect(edit.summary).toBeUndefined();
    expect(editHasChanges(edit)).toBe(false);
  });

  it('does not send the edited body of a comment that was removed', () => {
    const stored = draft();
    const working = workingCopyOf(stored);
    const edit = editOf(
      { ...working, comments: [{ ...working.comments[0], body: 'Texto editado.' }] },
      stored,
      ['g1'],
    );

    expect(edit.commentBodies).toBeUndefined();
    expect(edit.removedComments).toEqual(['g1']);
  });

  it('reports a blank summary, criterion or kept comment, and ignores a removed one', () => {
    const working = workingCopyOf(draft());

    expect(hasBlankText(working, [])).toBe(false);
    expect(hasBlankText({ ...working, summary: '  ' }, [])).toBe(true);
    expect(
      hasBlankText({ ...working, criteria: [{ criterionId: 'code_quality', feedback: '' }] }, []),
    ).toBe(true);
    const blankComment = { ...working, comments: [{ ...working.comments[0], body: ' ' }] };
    expect(hasBlankText(blankComment, [])).toBe(true);
    expect(hasBlankText(blankComment, [working.comments[0].commentId])).toBe(false);
  });
});

describe('isFixedPlanSummary', () => {
  it('knows the summary the backend writes by itself, and only that one', () => {
    expect(
      isFixedPlanSummary(
        '  Automatic evaluation completed. Consult the original criterion breakdown and required minima.  ',
      ),
    ).toBe(true);
    expect(isFixedPlanSummary('Buen trabajo en general.')).toBe(false);
    expect(isFixedPlanSummary('Automatic evaluation completed.')).toBe(false);
    expect(isFixedPlanSummary(null)).toBe(false);
  });
});
