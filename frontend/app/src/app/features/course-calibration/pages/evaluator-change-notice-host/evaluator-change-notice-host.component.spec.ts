import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import {
  CANDIDATE_NOT_ACTIVATABLE_CODE,
  EvaluatorChangeNotice,
  EvaluatorChangeNoticeService,
} from '../../data-access/evaluator-change-notice-api';
import { EvaluatorChangeNoticeComponent } from '../../ui/evaluator-change-notice/evaluator-change-notice.component';
import { EvaluatorChangeNoticeHostComponent } from './evaluator-change-notice-host.component';

const NOTICE: EvaluatorChangeNotice = {
  kept_deployment_id: 'd4',
  kept_model: 'claude-sonnet-5-5',
  offered_deployment_id: 'd5',
  offered_model: 'gpt-4.1',
  created_at: '2026-11-06T12:00:00Z',
};

describe('EvaluatorChangeNoticeHostComponent', () => {
  let fixture: ComponentFixture<EvaluatorChangeNoticeHostComponent>;
  let value: ReturnType<typeof signal<EvaluatorChangeNotice | null | undefined>>;
  let canWrite: ReturnType<typeof signal<boolean>>;
  let decide: ReturnType<typeof vi.fn<(id: string, d: string) => Observable<unknown>>>;
  let readCourse: () => string | undefined;
  let reloadNotice: ReturnType<typeof vi.fn>;
  let navigate: ReturnType<typeof vi.spyOn>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const notice = (): EvaluatorChangeNoticeComponent | undefined =>
    fixture.debugElement.query(By.directive(EvaluatorChangeNoticeComponent))?.componentInstance as
      EvaluatorChangeNoticeComponent | undefined;

  function render(writable = true): void {
    value = signal<EvaluatorChangeNotice | null | undefined>(NOTICE);
    canWrite = signal(writable);
    decide = vi.fn<(id: string, d: string) => Observable<unknown>>(() => of(NOTICE));
    reloadNotice = vi.fn();
    TestBed.configureTestingModule({
      imports: [EvaluatorChangeNoticeHostComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { canWrite } },
        {
          provide: EvaluatorChangeNoticeService,
          useValue: {
            noticeResource: (courseId: () => string | undefined): object => {
              readCourse = courseId;
              return {
                value,
                isLoading: signal(false),
                error: signal(undefined),
                reload: reloadNotice,
              };
            },
            decide,
          },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(EvaluatorChangeNoticeHostComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
  }

  function refuse(status: number, error: unknown = null): void {
    decide.mockReturnValue(throwError(() => new HttpErrorResponse({ status, error })));
  }

  function press(output: 'keep' | 'switchModel'): void {
    notice()?.[output].emit();
    fixture.detectChanges();
  }

  it('reads the notice of its course and shows it with both buttons', () => {
    render();
    expect(readCourse()).toBe('c1');
    expect(notice()?.notice()).toEqual(NOTICE);
    expect(notice()?.canDecide()).toBe(true);
    expect(fixture.debugElement.queryAll(By.directive(GenericButton))).toHaveLength(2);
  });

  it('shows nothing when the course has no notice (204)', () => {
    render();
    value.set(null);
    fixture.detectChanges();
    expect(notice()).toBeUndefined();
    expect(host().querySelector('generic-callout')).toBeNull();
  });

  it('KEEP saves the answer and hides the notice without navigating', () => {
    render();
    press('keep');
    expect(decide).toHaveBeenCalledWith('c1', 'KEEP');
    expect(notice()).toBeUndefined();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('SWITCH saves the answer and opens the calibration launch of the course', () => {
    render();
    press('switchModel');
    expect(decide).toHaveBeenCalledWith('c1', 'SWITCH');
    expect(navigate).toHaveBeenCalledWith([
      '/courses',
      'c1',
      'ai-consumption',
      'calibration',
      'launch',
    ]);
  });

  it('marks the decision being saved and ignores a second press meanwhile', () => {
    render();
    const pending = new Subject<unknown>();
    decide.mockReturnValue(pending);
    press('switchModel');
    expect(notice()?.busy()).toBe('SWITCH');
    press('keep');
    expect(decide).toHaveBeenCalledTimes(1);
    pending.next(NOTICE);
    pending.complete();
    fixture.detectChanges();
    expect(notice()).toBeUndefined();
  });

  it('409: explains that the model can no longer be used and hides the notice', () => {
    render();
    refuse(409, { code: CANDIDATE_NOT_ACTIVATABLE_CODE });
    press('switchModel');
    expect(notice()).toBeUndefined();
    expect(navigate).not.toHaveBeenCalled();
    const callout = fixture.debugElement.query(By.directive(GenericCallout))
      .componentInstance as GenericCallout;
    expect(callout.tone()).toBe('warning');
    expect(text()).toContain('ya no se puede usar para calibrar');
  });

  it('409 CONFLICT: reads the notice again and keeps it up until the read says otherwise', () => {
    render();
    refuse(409, { code: 'CONFLICT' });
    press('keep');
    expect(reloadNotice).toHaveBeenCalledTimes(1);
    expect(notice()).toBeDefined();
    expect(host().querySelector('generic-callout[tone="warning"]')).toBeNull();
    value.set({ ...NOTICE, offered_model: 'gpt-5' });
    fixture.detectChanges();
    // The notice stays up with the offered model by its readable name, never by its identifier.
    expect(text()).toContain('Evaluador nuevo');
    expect(text()).not.toContain('gpt-5');
  });

  it('does not carry what it said about one course over to the next', () => {
    render();
    refuse(409, { code: CANDIDATE_NOT_ACTIVATABLE_CODE });
    press('switchModel');
    expect(text()).toContain('ya no se puede usar para calibrar');
    fixture.componentRef.setInput('courseId', 'c2');
    fixture.detectChanges();
    expect(text()).not.toContain('ya no se puede usar para calibrar');
    expect(notice()).toBeDefined();
  });

  it('404: the notice was already answered, so it is hidden without an error', () => {
    render();
    refuse(404);
    press('keep');
    expect(notice()).toBeUndefined();
    expect(host().querySelector('generic-callout')).toBeNull();
  });

  it('403: keeps the notice and says the person may not change the model', () => {
    render();
    refuse(403);
    press('keep');
    expect(notice()?.error()).toBe('calibrationFlow.notice.errors.forbidden');
    expect(text()).toContain('No tenés permiso para cambiar el modelo evaluador');
  });

  it('any other failure keeps the notice and asks to try again', () => {
    render();
    refuse(500);
    press('switchModel');
    expect(notice()?.error()).toBe('calibrationFlow.notice.errors.failed');
    expect(notice()?.busy()).toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('read only: shows the notice without buttons and never answers it', () => {
    render(false);
    expect(notice()?.canDecide()).toBe(false);
    expect(fixture.debugElement.queryAll(By.directive(GenericButton))).toHaveLength(0);
    fixture.componentInstance.decide('KEEP');
    expect(decide).not.toHaveBeenCalled();
  });
});

describe('EvaluatorChangeNoticeHostComponent (no notice yet)', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvaluatorChangeNoticeHostComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortContextFacade, useValue: { canWrite: signal(true) } },
        {
          provide: EvaluatorChangeNoticeService,
          useValue: {
            noticeResource: (): object => ({
              value: signal(undefined),
              isLoading: signal(true),
              error: signal(undefined),
              reload: vi.fn(),
            }),
            decide: vi.fn(),
          },
        },
      ],
    });
  });

  it('renders nothing while the notice is read', () => {
    const fixture = TestBed.createComponent(EvaluatorChangeNoticeHostComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).children).toHaveLength(0);
  });
});
