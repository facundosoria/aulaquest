import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import { SuggestionView } from './correction-suggestion.rules';
import { KeyTermsResponse } from './corrector-inputs.models';
import { CorrectorInputsService } from './corrector-inputs.service';
import { KeyTermsAdjustment } from './key-terms-adjustment';

describe('KeyTermsAdjustment', () => {
  const byTerms = (): SuggestionView => ({
    kind: 'terms',
    correct: false,
    points: '0',
    matchedTerms: ['herencia'],
    missingTerms: ['polimorfismo', 'herencia'],
    aiFailed: false,
    aiFailedReason: null,
  });

  const kept = signal<KeyTermsResponse | undefined>(undefined);
  const readError = signal<unknown>(undefined);
  const loading = signal(false);
  const inputs = {
    keyTermsResource: vi.fn((_id: () => string | undefined) => ({
      value: (): KeyTermsResponse | undefined => kept(),
      isLoading: (): boolean => loading(),
      hasValue: (): boolean => kept() !== undefined,
      error: (): unknown => readError(),
    })),
    saveKeyTerms: vi.fn(),
  };

  let savedCalls: number;
  let adjustment: KeyTermsAdjustment;

  beforeEach(() => {
    kept.set(undefined);
    readError.set(undefined);
    loading.set(false);
    inputs.keyTermsResource.mockClear();
    inputs.saveKeyTerms.mockReset();
    savedCalls = 0;
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: CorrectorInputsService, useValue: inputs }],
    });
    const create = (): KeyTermsAdjustment =>
      new KeyTermsAdjustment(() => {
        savedCalls++;
      });
    adjustment = TestBed.runInInjectionContext(create);
  });

  it('reads the terms only for the answer whose editor is open', () => {
    const key = inputs.keyTermsResource.mock.calls[0][0];
    expect(key()).toBeUndefined();

    adjustment.open('corr-1', byTerms());
    expect(key()).toBe('corr-1');

    adjustment.close();
    expect(key()).toBeUndefined();
  });

  it('starts from the terms of the suggestion, once each', () => {
    adjustment.open('corr-1', byTerms());

    expect(adjustment.editorTerms()).toEqual([
      { term: 'herencia', synonyms: [] },
      { term: 'polimorfismo', synonyms: [] },
    ]);
    expect(adjustment.own()).toBe(false);
  });

  it('starts empty from a suggestion without terms', () => {
    adjustment.open('corr-1', { kind: 'noMaterial' });

    expect(adjustment.editorTerms()).toEqual([]);
  });

  it('starts from the terms the professor kept for the question', () => {
    kept.set({
      contentItemId: 7,
      keyTerms: [{ term: 'encapsulamiento', synonyms: ['ocultamiento'] }],
      revision: 2,
      requested: 0,
    });
    adjustment.open('corr-1', byTerms());

    expect(adjustment.editorTerms()).toEqual([
      { term: 'encapsulamiento', synonyms: ['ocultamiento'] },
    ]);
    expect(adjustment.own()).toBe(true);
  });

  it('keeps the same starting terms when they are read again, so edits are not undone', () => {
    const response = (): KeyTermsResponse => ({
      contentItemId: 7,
      keyTerms: [{ term: 'encapsulamiento', synonyms: [] }],
      revision: 2,
      requested: 0,
    });
    kept.set(response());
    adjustment.open('corr-1', byTerms());
    const before = adjustment.editorTerms();

    kept.set(response());

    expect(adjustment.editorTerms()).toBe(before);
  });

  it('says while the terms are read and when they could not be', () => {
    loading.set(true);
    expect(adjustment.loading()).toBe(true);

    loading.set(false);
    readError.set(new HttpErrorResponse({ status: 500 }));
    expect(adjustment.error()).toContain('No se pudieron leer los términos guardados');
  });

  it('saves the terms for every answer, closes the editor and tells the screen', () => {
    inputs.saveKeyTerms.mockReturnValue(
      of({ contentItemId: 7, keyTerms: [], revision: 1, requested: 3 }),
    );
    adjustment.open('corr-1', byTerms());

    adjustment.save('corr-1', [{ term: 'polimorfismo', synonyms: ['polimórfico'] }]);

    expect(inputs.saveKeyTerms).toHaveBeenCalledWith('corr-1', [
      { term: 'polimorfismo', synonyms: ['polimórfico'] },
    ]);
    expect(adjustment.openFor()).toBeNull();
    expect(adjustment.saving()).toBe(false);
    expect(savedCalls).toBe(1);
  });

  it('says how many answers ask again, only for the answer it was made from', () => {
    inputs.saveKeyTerms.mockReturnValue(
      of({ contentItemId: 7, keyTerms: [], revision: 1, requested: 3 }),
    );
    adjustment.open('corr-1', byTerms());
    adjustment.save('corr-1', []);

    expect(adjustment.confirmationOf('corr-1')).toBe(
      'Términos guardados. 3 entregas pendientes se vuelven a corregir con ellos.',
    );
    expect(adjustment.confirmationOf('corr-2')).toBe('');

    adjustment.open('corr-1', byTerms());
    expect(adjustment.confirmationOf('corr-1')).toBe('');
  });

  it('keeps the editor open with the reason when the save fails', () => {
    inputs.saveKeyTerms.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    adjustment.open('corr-1', byTerms());

    adjustment.save('corr-1', []);

    expect(adjustment.openFor()).toBe('corr-1');
    expect(adjustment.error()).toBe('Revisá la conexión y volvé a intentarlo.');
    expect(adjustment.saving()).toBe(false);
    expect(savedCalls).toBe(0);
  });

  it('forgets the reason of a failed save when the editor is closed', () => {
    inputs.saveKeyTerms.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
    adjustment.open('corr-1', byTerms());
    adjustment.save('corr-1', []);

    adjustment.close();

    expect(adjustment.error()).toBe('');
    expect(adjustment.openFor()).toBeNull();
  });

  it('sends nothing more while a save is on its way', () => {
    const pending = new Subject<KeyTermsResponse>();
    inputs.saveKeyTerms.mockReturnValue(pending);
    adjustment.open('corr-1', byTerms());

    adjustment.save('corr-1', []);
    adjustment.save('corr-1', []);

    expect(adjustment.saving()).toBe(true);
    expect(inputs.saveKeyTerms).toHaveBeenCalledTimes(1);
  });
});
