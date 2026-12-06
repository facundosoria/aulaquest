import { describe, expect, it } from 'vitest';

import { HttpErrorResponse } from '@angular/common/http';

import { challengePublicationErrorKey } from './challenge-page-errors';
import { PublicationFreezeRejectedError } from './publication-freeze-rejected.error';
import { PublicationBaselineUnusableError } from './publication-baseline-wait';

describe('PublicationFreezeRejectedError', () => {
  const refused = (body: unknown, status = 409) => new HttpErrorResponse({ status, error: body });

  it('reads a REJECTED freeze body and keeps its diagnostics', () => {
    const error = PublicationFreezeRejectedError.from(
      refused({ status: 'REJECTED', diagnostics: ['COMPOSITION_NOT_PUBLISHABLE', 3] }),
    );
    expect(error?.freezeStatus).toBe('REJECTED');
    expect(error?.diagnostics).toEqual(['COMPOSITION_NOT_PUBLISHABLE']);
  });

  it('reads a SUPERSEDED freeze body without diagnostics', () => {
    expect(
      PublicationFreezeRejectedError.from(refused({ status: 'SUPERSEDED' }))?.diagnostics,
    ).toEqual([]);
  });

  it('ignores any other failure', () => {
    expect(PublicationFreezeRejectedError.from(refused({ status: 'REJECTED' }, 500))).toBeNull();
    expect(PublicationFreezeRejectedError.from(refused({ status: 'CONFIRMED' }))).toBeNull();
    expect(PublicationFreezeRejectedError.from(refused(null))).toBeNull();
    expect(PublicationFreezeRejectedError.from(new Error('x'))).toBeNull();
  });

  it('is told apart from the generic invalid-state conflict', () => {
    const error = new PublicationFreezeRejectedError('REJECTED', []);
    expect(challengePublicationErrorKey(error)).toBe('teacherCatalog.publication.freezeRejected');
    expect(challengePublicationErrorKey(new HttpErrorResponse({ status: 409 }))).toBe(
      'teacherCatalog.publication.invalidState',
    );
  });
});

// #2950: the engine relays each practical diagnostic as "CODE: message" or "CODE (component): message", and the
// practical service sends objects; only the code is kept, so callers compare codes and never show the message.
describe('PublicationFreezeRejectedError with the diagnostics as they arrive', () => {
  const refused = (diagnostics: unknown[]): PublicationFreezeRejectedError | null =>
    PublicationFreezeRejectedError.from(
      new HttpErrorResponse({ status: 409, error: { status: 'REJECTED', diagnostics } }),
    );

  it('keeps the code of the engine "CODE: message" and "CODE (component): message" strings', () => {
    expect(
      refused([
        'BASELINE_NOT_READY: The baseline has not been validated for the current template; wait.',
        'COMPOSITION_NOT_PUBLISHABLE (web): The component cannot be published: it has no stack.',
      ])?.diagnostics,
    ).toEqual(['BASELINE_NOT_READY', 'COMPOSITION_NOT_PUBLISHABLE']);
  });

  it('keeps the code of a practical {code, component_id, message} object and of a bare code', () => {
    expect(
      refused([{ code: 'STATEMENT_EMPTY', component_id: null, message: 'x' }, 'BASELINE_STALE'])
        ?.diagnostics,
    ).toEqual(['STATEMENT_EMPTY', 'BASELINE_STALE']);
  });

  it('drops entries that carry no code, so no backend sentence is kept', () => {
    expect(
      refused(['The baseline is not ready', { message: 'no code' }, null, 7, ''])?.diagnostics,
    ).toEqual([]);
  });

  it('shows the specific text for the real wire format', () => {
    expect(
      challengePublicationErrorKey(
        refused([
          'BASELINE_NOT_READY: The baseline has not been validated for the current template',
        ]),
      ),
    ).toBe('teacherCatalog.publication.baselineNotReady');
  });
});

describe('challengePublicationErrorKey for a refused freeze', () => {
  it.each<[string, string]>([
    ['STATEMENT_EMPTY', 'teacherCatalog.publication.statementEmpty'],
    ['BASELINE_STALE', 'teacherCatalog.publication.baselineStale'],
  ])('maps the new diagnostic %s', (code, key) => {
    expect(
      challengePublicationErrorKey(new PublicationFreezeRejectedError('REJECTED', [code])),
    ).toBe(key);
  });

  it('tells what the teacher must fix before what only needs waiting', () => {
    expect(
      challengePublicationErrorKey(
        new PublicationFreezeRejectedError('REJECTED', ['BASELINE_NOT_READY', 'STATEMENT_EMPTY']),
      ),
    ).toBe('teacherCatalog.publication.statementEmpty');
  });

  // Review of PR 2952: INVALID means opposite things per modality, so each one has its own text.
  it.each<['INVALID' | 'FAILED', 'BUG_FIXING' | 'REFACTORING', string]>([
    ['INVALID', 'BUG_FIXING', 'teacherCatalog.publication.baselineInvalid'],
    ['INVALID', 'REFACTORING', 'teacherCatalog.publication.refactoringBaselineInvalid'],
    ['FAILED', 'BUG_FIXING', 'teacherCatalog.publication.baselineFailed'],
    ['FAILED', 'REFACTORING', 'teacherCatalog.publication.baselineFailed'],
  ])('tells a baseline that ended %s in %s with its own text', (status, modality, key) => {
    expect(
      challengePublicationErrorKey(new PublicationBaselineUnusableError(status, modality)),
    ).toBe(key);
  });

  it.each<[string, string]>([
    ['BASELINE_NOT_READY', 'teacherCatalog.publication.baselineNotReady'],
    ['COMPOSITION_NOT_PUBLISHABLE', 'teacherCatalog.publication.compositionNotPublishable'],
    ['HIDDEN_TEST_OUTSIDE_COMPONENT', 'teacherCatalog.publication.hiddenTestOutsideComponent'],
    ['HIDDEN_TEST_SYNTAX_ERROR', 'teacherCatalog.publication.hiddenTestSyntaxError'],
    ['POOL_VARIANTS_NOT_PUBLISHABLE', 'teacherCatalog.publication.poolVariantsNotPublishable'],
    ['SOMETHING_ELSE', 'teacherCatalog.publication.freezeRejected'],
  ])('maps the diagnostic %s', (code, key) => {
    expect(
      challengePublicationErrorKey(new PublicationFreezeRejectedError('REJECTED', [code])),
    ).toBe(key);
  });

  // A misplaced hidden test of a stack challenge reached the professor as the generic text (2026-11-22).
  it('names the misplaced hidden test even when the engine relays it as "CODE: message"', () => {
    const relayed = new HttpErrorResponse({
      status: 409,
      error: {
        status: 'REJECTED',
        diagnostics: [
          'HIDDEN_TEST_OUTSIDE_COMPONENT: tests/src/test/java/ar/edu/utn/hidden/ExtraTest.java is not under tests/components/<component id>/',
        ],
      },
    });

    expect(challengePublicationErrorKey(PublicationFreezeRejectedError.from(relayed))).toBe(
      'teacherCatalog.publication.hiddenTestOutsideComponent',
    );
  });

  it('keeps the generic text without diagnostics', () => {
    expect(challengePublicationErrorKey(new PublicationFreezeRejectedError('REJECTED', []))).toBe(
      'teacherCatalog.publication.freezeRejected',
    );
  });
});
