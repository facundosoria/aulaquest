import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Observable, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { ToastService } from '../../../core/services/toast.service';
import { CALIBRATION_SCOPE } from './authoring-scope';
import { RetireTarget, RubricRetirement } from './rubric-retirement';

const TARGET: RetireTarget = { id: 'p1', label: 'Entrega TP1 · v2' };

describe('RubricRetirement', () => {
  const rubricsReload = vi.fn();
  const casesReload = vi.fn();
  const toast = { success: vi.fn(), error: vi.fn() };
  let retire: ReturnType<typeof vi.fn<(id: string) => Observable<void>>>;
  let canAuthor: ReturnType<typeof signal<boolean>>;
  let platform: boolean;

  function build(): RubricRetirement {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
        {
          provide: CALIBRATION_SCOPE,
          useValue: {
            platform,
            canAuthor,
            retireRubric: retire,
            rubrics: { reload: rubricsReload },
            cases: { reload: casesReload },
          },
        },
      ],
    });
    return TestBed.runInInjectionContext(() => new RubricRetirement());
  }

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.resetTestingModule();
    retire = vi.fn(() => of(undefined));
    canAuthor = signal(true);
    platform = false;
  });

  it('asks first, naming the rubric, and does nothing until confirmed', () => {
    const retirement = build();
    retirement.ask(TARGET);
    expect(retirement.open()).toBe(true);
    expect(retirement.title()).toContain('Entrega TP1 · v2');
    expect(retire).not.toHaveBeenCalled();
  });

  it('does not ask without permission to author', () => {
    canAuthor.set(false);
    const retirement = build();
    retirement.ask(TARGET);
    expect(retirement.open()).toBe(false);
    expect(retirement.target()).toBeNull();
  });

  it('retires the rubric, reloads the lists and tells the caller', () => {
    const retirement = build();
    const retired = vi.fn();
    retirement.ask(TARGET);
    retirement.confirm(retired);
    expect(retire).toHaveBeenCalledWith('p1');
    expect(retirement.open()).toBe(false);
    expect(retirement.target()).toBeNull();
    expect(retirement.busy()).toBe(false);
    expect(toast.success).toHaveBeenCalledTimes(1);
    expect(rubricsReload).toHaveBeenCalledTimes(1);
    expect(casesReload).toHaveBeenCalledTimes(1);
    expect(retired).toHaveBeenCalledWith('p1');
  });

  it('does nothing when confirmed without a rubric asked', () => {
    const retirement = build();
    retirement.confirm();
    expect(retire).not.toHaveBeenCalled();
  });

  it('ignores a second confirmation while the first is in flight', () => {
    const pending = new Subject<void>();
    retire.mockReturnValueOnce(pending);
    const retirement = build();
    retirement.ask(TARGET);
    retirement.confirm();
    expect(retirement.busy()).toBe(true);
    retirement.confirm();
    retirement.ask({ id: 'p2', label: 'Otra' });
    expect(retire).toHaveBeenCalledTimes(1);
    expect(retirement.target()).toEqual(TARGET);
    pending.next();
    pending.complete();
    expect(retirement.busy()).toBe(false);
  });

  it('explains a rubric in use (409) without an error toast', () => {
    retire.mockReturnValueOnce(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { code: 'LLM_RESOURCE_IN_USE' } }),
      ),
    );
    const retirement = build();
    const retired = vi.fn();
    retirement.ask(TARGET);
    retirement.confirm(retired);
    expect(retirement.open()).toBe(false);
    expect(retirement.conflict()).toContain('La rúbrica está en uso');
    expect(toast.error).not.toHaveBeenCalled();
    expect(retired).not.toHaveBeenCalled();
    expect(rubricsReload).not.toHaveBeenCalled();
  });

  it('words the conflict for the platform on its own', () => {
    platform = true;
    retire.mockReturnValueOnce(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { code: 'LLM_RESOURCE_IN_USE' } }),
      ),
    );
    const retirement = build();
    retirement.ask(TARGET);
    retirement.confirm();
    expect(retirement.conflict()).not.toBe('');
    expect(toast.error).not.toHaveBeenCalled();
  });

  it('shows any other 409 as the error it is, not as a rubric in use', () => {
    retire.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 409, error: { code: 'CONFLICT' } })),
    );
    const retirement = build();
    retirement.ask(TARGET);
    retirement.confirm();
    expect(retirement.conflict()).toBe('');
    expect(toast.error).toHaveBeenCalledTimes(1);
  });

  it('takes a rubric already gone (404) as retired, silently, and refreshes the lists', () => {
    retire.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
    const retirement = build();
    const retired = vi.fn();
    retirement.ask(TARGET);
    retirement.confirm(retired);
    expect(retirement.open()).toBe(false);
    expect(retirement.target()).toBeNull();
    expect(retirement.conflict()).toBe('');
    expect(toast.error).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
    expect(rubricsReload).toHaveBeenCalledTimes(1);
    expect(casesReload).toHaveBeenCalledTimes(1);
    expect(retired).toHaveBeenCalledWith('p1');
  });

  it('shows any other failure in the error toast, once, and keeps the lists', () => {
    retire.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    const retirement = build();
    const retired = vi.fn();
    retirement.ask(TARGET);
    retirement.confirm(retired);
    expect(retirement.open()).toBe(false);
    expect(toast.error).toHaveBeenCalledTimes(1);
    expect(retired).not.toHaveBeenCalled();
    expect(rubricsReload).not.toHaveBeenCalled();
    expect(retirement.busy()).toBe(false);
  });
});
