import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';

import {
  CodeComment,
  CodeCommentDraft,
  CodeReview,
  CodeReviewList,
  CodeReviewView,
  PublishedCommentRetract,
  PublishedCommentSave,
  ReviewError,
  StudentCodeReviews,
} from '../../data-access/code-review.models';
import { SubmissionDiff, SubmissionFile } from '../../data-access/attempt-feedback.models';
import { CODE_TOKENIZER, SubmissionCodeViewerComponent } from './submission-code-viewer.component';

const PATH = 'src/Calculator.java';

/** Twelve lines; line 10 holds the statement a teacher corrects with a suggestion. */
const FILE_LINES = Array.from({ length: 12 }, (_, index) =>
  index === 9 ? '        return total' : `line ${index + 1}`,
);
const files: SubmissionFile[] = [{ path: PATH, content: `${FILE_LINES.join('\n')}\n` }];

const CALCULATOR_PATCH = [
  '@@ -3,2 +3,3 @@ public class Calculator {',
  ' int a;',
  '-int b;',
  '+int b = 1;',
  '+int c;',
].join('\n');

const diff: SubmissionDiff = {
  attemptId: 'a1',
  baseSha: 'a'.repeat(40),
  submittedSha: 'b'.repeat(40),
  truncated: false,
  files: [
    {
      path: PATH,
      previousPath: null,
      status: 'MODIFIED',
      additions: 2,
      deletions: 1,
      patch: CALCULATOR_PATCH,
    },
  ],
};

const STAMP = '2026-10-20T10:00:00Z';

function comment(commentId: string, overrides: Partial<CodeComment> = {}): CodeComment {
  return {
    commentId,
    path: PATH,
    startLine: 10,
    endLine: 10,
    body: 'Falta el punto y coma.',
    suggestion: 'return total;',
    createdAt: STAMP,
    updatedAt: STAMP,
    ...overrides,
  };
}

function review(
  state: 'DRAFT' | 'PUBLISHED',
  comments: CodeComment[],
  publishedAt: string | null = null,
): CodeReview {
  return {
    reviewId: `review-${state}`,
    submissionSha: 'b'.repeat(40),
    reviewerId: 'teacher-1',
    state,
    summary: null,
    createdAt: STAMP,
    updatedAt: STAMP,
    publishedAt,
    comments,
  };
}

const withDraft: CodeReviewList = {
  draft: review('DRAFT', [comment('c1')]),
  published: [
    review(
      'PUBLISHED',
      [
        comment('c2', {
          startLine: 2,
          endLine: 2,
          body: 'Nombre poco claro.',
          suggestion: null,
        }),
      ],
      '2026-10-19T12:00:00Z',
    ),
  ],
};

/** What the student's endpoint answers: the published rounds only, with no draft member. */
const studentRounds: StudentCodeReviews = {
  published: [
    {
      summary: 'Buena estructura; corregí dos puntos.',
      publishedAt: '2026-10-19T12:00:00Z',
      comments: [
        {
          commentId: 's1',
          path: PATH,
          startLine: 2,
          endLine: 2,
          body: 'Nombre poco claro.',
          suggestion: null,
        },
        {
          commentId: 's2',
          path: PATH,
          startLine: 10,
          endLine: 10,
          body: 'Falta el punto y coma.',
          suggestion: 'return total;',
        },
      ],
    },
  ],
};

describe('SubmissionCodeViewerComponent review', () => {
  let fixture: ComponentFixture<SubmissionCodeViewerComponent>;
  let root: HTMLElement;

  const component = (): SubmissionCodeViewerComponent => fixture.componentInstance;
  const $ = (selector: string): HTMLElement | null => root.querySelector<HTMLElement>(selector);
  const $$ = (selector: string): HTMLElement[] =>
    Array.from(root.querySelectorAll<HTMLElement>(selector));
  const text = (): string => root.textContent ?? '';
  const trigger = (line: number): HTMLElement | null =>
    $(`[data-comment-trigger][data-comment-line="${line}"]`);
  const row = (line: number): HTMLElement | null =>
    $(`.row[data-file="${PATH}"][data-new-line="${line}"]`);
  const flush = (): void => {
    TestBed.tick();
    fixture.detectChanges();
  };
  const shiftClick = (element: HTMLElement | null): void => {
    element?.dispatchEvent(new MouseEvent('click', { bubbles: true, shiftKey: true }));
  };

  /** Teacher or student mode with the changes view; `files` switches to the whole file. */
  function setup(
    reviewable: boolean,
    list: CodeReviewView | null = null,
    view: 'changes' | 'files' = 'changes',
  ): void {
    fixture.componentRef.setInput('reviewable', reviewable);
    fixture.componentRef.setInput('review', list);
    fixture.componentRef.setInput('diff', diff);
    fixture.componentRef.setInput('files', files);
    fixture.componentRef.setInput('selectedPath', PATH);
    flush();
    component().view.set(view);
    flush();
  }

  beforeEach(() => {
    // The worktree tree scrolls its current file into view; jsdom does not implement it.
    Element.prototype.scrollIntoView = vi.fn();
    TestBed.configureTestingModule({
      imports: [SubmissionCodeViewerComponent],
      providers: [
        provideSystemSettingsTesting(),
        provideFakeI18n(),
        {
          provide: CODE_TOKENIZER,
          useValue: (): Promise<() => never[][]> => Promise.resolve(() => []),
        },
      ],
    });
    fixture = TestBed.createComponent(SubmissionCodeViewerComponent);
    root = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('changesState', 'ready');
    fixture.componentRef.setInput('filesState', 'ready');
    fixture.componentRef.setInput('languageCode', 'JAVA');
  });

  describe('published comments of the author', () => {
    const published = (overrides: Partial<CodeComment> = {}): CodeReviewList => ({
      draft: null,
      published: [
        review('PUBLISHED', [comment('p1', { revision: 3, ...overrides })], '2026-10-19T12:00:00Z'),
      ],
    });
    const actions = (): HTMLElement[] => $$('.thread-actions generic-button');

    it('offers edit and delete only on a standing published comment of the signed-in author', () => {
      fixture.componentRef.setInput('currentUserId', 'teacher-1');
      setup(true, published(), 'files');
      expect(actions()).toHaveLength(2);

      fixture.componentRef.setInput('currentUserId', 'teacher-2');
      flush();
      expect(actions()).toHaveLength(0);

      fixture.componentRef.setInput('currentUserId', 'teacher-1');
      fixture.componentRef.setInput('review', published({ retractedAt: STAMP }));
      flush();
      expect(actions()).toHaveLength(0);
    });

    it('edits through the composer and emits the revision it saw', () => {
      fixture.componentRef.setInput('currentUserId', 'teacher-1');
      setup(true, published({ editedAt: STAMP }), 'files');
      expect(text()).toContain('practicalReview.code.review.edited');
      const saved: PublishedCommentSave[] = [];
      component().publishedCommentSave.subscribe(value => saved.push(value));

      actions()[0]?.click();
      flush();
      component().setBody('Texto nuevo');
      component().submitComposer();

      expect(saved).toEqual([
        {
          commentId: 'p1',
          expectedRevision: 3,
          values: { startLine: 10, endLine: 10, body: 'Texto nuevo', suggestion: 'return total;' },
        },
      ]);
    });

    it('asks before retracting and emits the revision on confirm', () => {
      fixture.componentRef.setInput('currentUserId', 'teacher-1');
      setup(true, published(), 'files');
      const retracted: PublishedCommentRetract[] = [];
      component().publishedCommentRetract.subscribe(value => retracted.push(value));

      actions()[1]?.click();
      flush();
      expect(retracted).toEqual([]);
      expect(component().pendingRetract()?.commentId).toBe('p1');

      component().cancelRetract();
      expect(component().pendingRetract()).toBeNull();

      actions()[1]?.click();
      component().confirmRetract();
      expect(retracted).toEqual([{ commentId: 'p1', expectedRevision: 3 }]);
    });

    it('labels the retract button "Retirar" and shows its failure inside the thread', () => {
      fixture.componentRef.setInput('currentUserId', 'teacher-1');
      setup(true, published(), 'files');
      expect(actions()[1]?.textContent).toContain('practicalReview.code.review.retract');
      expect(actions()[1]?.textContent).not.toContain('practicalReview.code.review.delete');

      actions()[1]?.click();
      component().confirmRetract();
      fixture.componentRef.setInput('reviewError', {
        action: 'retractPublished',
        kind: 'conflict',
        fields: [],
      } satisfies ReviewError);
      flush();

      const notice = $('article[data-comment-id="p1"] generic-callout.retract-notice');
      expect(notice).not.toBeNull();
      expect($$('generic-callout.retract-notice')).toHaveLength(1);
    });

    it('shows a retracted comment muted with a badge and no buttons', () => {
      fixture.componentRef.setInput('currentUserId', 'teacher-1');
      setup(true, published({ retractedAt: STAMP }), 'files');

      expect($('.thread.thread-retracted')).not.toBeNull();
      expect(text()).toContain('practicalReview.code.review.retracted');
      expect(actions()).toHaveLength(0);
    });
  });

  describe('student mode', () => {
    it('shows no "+" or composer, even with a review', () => {
      setup(false, withDraft);

      expect($('.comment-trigger')).toBeNull();
      expect($('[data-composer]')).toBeNull();
    });

    it('shows the published comments in line, read only and with the suggestion', () => {
      setup(false, studentRounds, 'files');

      const plain = $('article[data-comment-id="s1"]');
      const suggested = $('article[data-comment-id="s2"]');
      expect($$('article.thread')).toHaveLength(2);
      expect(plain?.textContent).toContain('Nombre poco claro.');
      expect(plain?.querySelector('.suggestion')).toBeNull();
      expect(suggested?.querySelector('.suggestion')).not.toBeNull();
      expect(suggested?.textContent).toContain('practicalReview.code.review.publishedOn');
      expect(root.querySelector('.thread-actions')).toBeNull();
      expect(root.querySelector('[data-comment-trigger]')).toBeNull();
    });

    it('puts the comment after the row of its last line in the changes view too', () => {
      setup(false, studentRounds, 'changes');

      expect(row(10)?.nextElementSibling?.querySelector('[data-comment-id="s2"]')).not.toBeNull();
    });

    it('shows the summary of a round published without comments', () => {
      setup(false, {
        published: [
          { summary: '  Buen trabajo.  ', publishedAt: '2026-10-20T12:00:00Z', comments: [] },
          { summary: '   ', publishedAt: '2026-10-19T12:00:00Z', comments: [] },
        ],
      });

      const summaries = $$('.round-summary');
      expect(summaries).toHaveLength(1);
      expect(summaries[0].querySelector('.thread-body')?.textContent).toBe('Buen trabajo.');
      expect(summaries[0].textContent).toContain('practicalReview.code.review.publishedOn');
      expect($$('article.thread')).toHaveLength(0);
    });

    it('shows no summary when no round has one', () => {
      setup(false, withDraft);

      expect($('.round-summaries')).toBeNull();
    });

    it('shows no card when the student has no published round', () => {
      setup(false, { published: [] });

      expect($$('article.thread')).toHaveLength(0);
    });
  });

  describe('teacher mode triggers', () => {
    it('offers "+" only on rows with a line of the submitted file, never on deleted rows', () => {
      setup(true);

      const commentable = $$(`.row[data-file="${PATH}"]`).filter(element =>
        element.hasAttribute('data-new-line'),
      );
      expect($$('.comment-trigger')).toHaveLength(commentable.length);
      expect($$('.row-del .comment-trigger')).toHaveLength(0);
    });

    it('opens the composer on one line, and extends the range with shift+click', () => {
      setup(true, null, 'files');

      trigger(3)?.click();
      flush();
      expect(component().composer()).toMatchObject({ startLine: 3, endLine: 3, commentId: null });

      shiftClick(trigger(6));
      flush();
      expect(component().composer()).toMatchObject({ startLine: 3, endLine: 6 });
      expect(row(4)?.classList.contains('row-selected')).toBe(true);
      expect(row(7)?.classList.contains('row-selected')).toBe(false);
    });

    it('opens the composer on the line of a request from outside, once per request', () => {
      setup(true, null, 'files');

      fixture.componentRef.setInput('commentRequest', {
        path: PATH,
        line: 5,
        seq: 1,
        mode: 'compose',
      });
      flush();
      expect(component().composer()).toMatchObject({ startLine: 5, endLine: 5, commentId: null });

      component().closeComposer();
      flush();
      expect(component().composer()).toBeNull();
    });

    it('reveals the comment of a link: scrolls to it, focuses it and never opens the composer', () => {
      const scrolled: Element[] = [];
      const original = HTMLElement.prototype.scrollIntoView;
      HTMLElement.prototype.scrollIntoView = function (this: HTMLElement): void {
        scrolled.push(this);
      };
      try {
        setup(true, withDraft, 'files');
        fixture.componentRef.setInput('commentRequest', {
          path: PATH,
          line: 2,
          seq: 1,
          mode: 'reveal',
        });
        flush();
        flush();
      } finally {
        HTMLElement.prototype.scrollIntoView = original;
      }

      const thread = $('[data-comment-id="c2"]');
      expect(thread).not.toBeNull();
      expect(scrolled).toContain(thread);
      expect(document.activeElement).toBe(thread);
      expect(thread?.classList.contains('is-revealed')).toBe(true);
      expect(component().composer()).toBeNull();
    });

    it('starts a new comment on shift+click once the previous composer is closed', () => {
      setup(true, null, 'files');
      trigger(3)?.click();
      flush();
      component().closeComposer();
      flush();

      shiftClick(trigger(6));
      flush();

      expect(component().composer()).toMatchObject({ startLine: 6, endLine: 6, commentId: null });
    });

    it('keeps the text of the composer when a shift+click extends its range', () => {
      setup(true, null, 'files');
      trigger(3)?.click();
      flush();
      component().setBody('Revisar este bloque');

      shiftClick(trigger(5));
      flush();
      expect(component().composer()).toMatchObject({
        body: 'Revisar este bloque',
        startLine: 3,
        endLine: 5,
      });
    });
  });

  describe('composer', () => {
    beforeEach(() => setup(true, null, 'files'));

    it('saves a trimmed comment without suggestion, and stays open until the save ends', () => {
      const saved: CodeCommentDraft[] = [];
      component().commentSave.subscribe(value => saved.push(value));
      trigger(3)?.click();
      flush();
      component().setBody('  Cuidado con el nombre  ');

      component().submitComposer();
      expect(saved).toEqual([
        {
          commentId: null,
          path: PATH,
          startLine: 3,
          endLine: 3,
          body: 'Cuidado con el nombre',
          suggestion: null,
        },
      ]);
      fixture.componentRef.setInput('reviewBusy', true);
      flush();
      expect(component().composer()).not.toBeNull();

      fixture.componentRef.setInput('reviewBusy', false);
      flush();
      expect(component().composer()).toBeNull();
    });

    it('does not submit an empty body', () => {
      const saved: CodeCommentDraft[] = [];
      component().commentSave.subscribe(value => saved.push(value));
      trigger(3)?.click();
      flush();

      component().submitComposer();
      expect(saved).toHaveLength(0);
      expect(component().canSubmit(component().composer()!)).toBe(false);
    });

    it('closes with Esc and gives the focus back to the "+" of the line', () => {
      trigger(3)?.click();
      flush();

      $('[data-composer]')?.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
      );
      flush();
      expect(component().composer()).toBeNull();
      expect(trigger(3)?.contains(document.activeElement)).toBe(true);
    });

    it('pre-fills "Sugerir cambio" with the code of the lines and keeps later edits', () => {
      trigger(10)?.click();
      flush();

      component().toggleSuggestion();
      expect(component().composer()?.suggestion).toBe('        return total');
      component().setSuggestion('        return total;');
      component().toggleSuggestion();
      component().toggleSuggestion();
      expect(component().composer()?.suggestion).toBe('        return total');
    });

    it('keeps the typed text when a field error comes back, and shows it on the field', () => {
      trigger(3)?.click();
      flush();
      component().setBody('Hola');
      component().submitComposer();

      fixture.componentRef.setInput('reviewBusy', true);
      flush();
      const error: ReviewError = { action: 'save', kind: 'validation', fields: ['body'] };
      fixture.componentRef.setInput('reviewError', error);
      fixture.componentRef.setInput('reviewBusy', false);
      flush();

      expect(component().composer()?.body).toBe('Hola');
      expect(text()).toContain('practicalReview.code.review.fields.body');
      expect(component().saveNotice()).toBeNull();
    });

    it('shows a callout for a failure that is not a field, and keeps the composer', () => {
      trigger(3)?.click();
      flush();
      component().setBody('Hola');
      component().submitComposer();
      fixture.componentRef.setInput('reviewBusy', false);
      fixture.componentRef.setInput('reviewError', {
        action: 'save',
        kind: 'conflict',
        fields: [],
      } satisfies ReviewError);
      flush();

      expect(component().composer()?.body).toBe('Hola');
      expect($('.composer generic-callout')?.textContent).toContain(
        'practicalReview.code.review.errors.conflictSave',
      );
    });
  });

  describe('threads', () => {
    it('puts a draft card after the row of its last line, with the suggestion as - and + lines', () => {
      setup(true, withDraft, 'files');

      const card = $('article[data-comment-id="c1"]');
      expect(card?.previousElementSibling?.getAttribute('data-new-line')).toBe('10');
      expect(card?.classList.contains('thread-draft')).toBe(true);
      expect(text()).toContain('practicalReview.code.review.pending');
      expect(card?.querySelector('.suggestion-row.is-removed')?.textContent).toContain(
        '        return total',
      );
      expect(card?.querySelector('.suggestion-row.is-added')?.textContent).toContain(
        'return total;',
      );
    });

    it('shows a published comment with its date and no actions', () => {
      setup(true, withDraft, 'files');

      const card = $('article[data-comment-id="c2"]');
      expect(card?.classList.contains('thread-draft')).toBe(false);
      expect(card?.textContent).toContain('practicalReview.code.review.publishedOn');
      expect(card?.querySelector('.thread-actions')).toBeNull();
    });

    it('puts a comment on a hidden line after the nearest visible row above it', () => {
      setup(true, withDraft);

      const card = $('article[data-comment-id="c1"]');
      expect(card?.previousElementSibling?.getAttribute('data-new-line')).toBe('5');
    });

    it('edits a draft in the composer, and sends the change through the output', () => {
      setup(true, withDraft, 'files');
      const saved: CodeCommentDraft[] = [];
      component().commentSave.subscribe(value => saved.push(value));

      $$('.thread-actions generic-button')[0]?.click();
      flush();
      expect(component().composer()).toMatchObject({
        commentId: 'c1',
        body: 'Falta el punto y coma.',
      });
      expect($('article[data-comment-id="c1"]')).toBeNull();

      component().setBody('Falta el punto y coma final.');
      component().submitComposer();
      expect(saved[0]).toMatchObject({ commentId: 'c1', body: 'Falta el punto y coma final.' });
      fixture.componentRef.setInput('reviewBusy', true);
      flush();
      fixture.componentRef.setInput('reviewBusy', false);
      flush();
      expect(component().composer()).toBeNull();
    });

    it('deletes a draft comment through the output', () => {
      setup(true, withDraft, 'files');
      const deleted: string[] = [];
      component().commentDelete.subscribe(value => deleted.push(value));

      $$('.thread-actions generic-button')[1]?.click();
      flush();
      expect(deleted).toEqual([]);
      expect(component().pendingDelete()?.commentId).toBe('c1');

      component().cancelDelete();
      expect(component().pendingDelete()).toBeNull();

      $$('.thread-actions generic-button')[1]?.click();
      component().confirmDelete();
      flush();
      expect(deleted).toEqual(['c1']);
    });
  });
});
