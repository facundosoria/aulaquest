import { beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';

import { of } from 'rxjs';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../core/i18n';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { CohortContextFacade } from './cohort-context.facade';
import {
  canRetryCourseCredits,
  isTransientCourseCreditsFailure,
  compareCreditDecimal,
  courseCreditDomain,
  courseCreditDomainsByCost,
  courseCreditStudentAlert,
  courseCreditUsd,
  createCourseCreditContext,
} from './course-ai-credit-context';
import type { CourseCreditGroup, ProfessorCreditStudent } from './course-ai-credit.models';

describe('transient credit read failures', () => {
  it.each([0, 408, 500, 503])('retries HTTP %s automatically', status => {
    expect(isTransientCourseCreditsFailure(new HttpErrorResponse({ status }))).toBe(true);
  });

  it.each([400, 401, 403, 422, 429])('does not retry HTTP %s on the poll', status => {
    expect(isTransientCourseCreditsFailure(new HttpErrorResponse({ status }))).toBe(false);
  });

  it('does not retry a non-HTTP failure or an absent error', () => {
    expect(isTransientCourseCreditsFailure(new Error('Invalid page'))).toBe(false);
    expect(isTransientCourseCreditsFailure(undefined)).toBe(false);
  });
});

describe('professor credit query context', () => {
  beforeEach(() => TestBed.resetTestingModule());
  it('reads ancestor cohort params and pauses queries for a different cohort, student role or logout', () => {
    const cohort = signal({ id: 'c1', aiEnabled: true });
    const subject = signal<string | null>('teacher');
    const isStudent = signal(false);
    const parent = {
      paramMap: of(convertToParamMap({ cohortId: 'c1' })),
      snapshot: { paramMap: convertToParamMap({ cohortId: 'c1' }) },
    };
    const child = {
      paramMap: of(convertToParamMap({ studentId: 's1' })),
      snapshot: { paramMap: convertToParamMap({ studentId: 's1' }) },
    };
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: ActivatedRoute, useValue: { ...child, pathFromRoot: [parent, child] } },
        { provide: CohortContextFacade, useValue: { cohort, isStudent, canWrite: signal(false) } },
        { provide: TokenStoreService, useValue: { userId: subject } },
      ],
    });
    const context = TestBed.runInInjectionContext(createCourseCreditContext);
    TestBed.inject(ApplicationRef).tick();
    expect(context.query()?.cohortId).toBe('c1');
    expect(context.studentId()).toBe('s1');
    expect(context.canWrite()).toBe(false);
    context.from.set('2026-02-29');
    context.to.set('2026-03-01');
    expect(context.applyRange()).toBe(false);
    expect(context.query()?.from).toBeUndefined();
    context.from.set('2026-10-01');
    context.to.set('2026-10-23');
    expect(context.applyRange()).toBe(true);
    context.setGranularity('week');
    expect(context.query()?.granularity).toBe('week');
    context.setGranularity('invalid');
    expect(context.query()?.granularity).toBe('week');
    context.clearRange();
    expect(context.query()?.from).toBeUndefined();
    cohort.set({ id: 'other', aiEnabled: true });
    expect(context.query()).toBeUndefined();
    cohort.set({ id: 'c1', aiEnabled: true });
    isStudent.set(true);
    expect(context.query()).toBeUndefined();
    isStudent.set(false);
    subject.set(null);
    expect(context.query()).toBeUndefined();
  });
  it('opens Until on today, which asks for no range until Since is typed, and clears back to it', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 3, 22, 30));
    try {
      const part = {
        paramMap: of(convertToParamMap({ cohortId: 'c1' })),
        snapshot: { paramMap: convertToParamMap({ cohortId: 'c1' }) },
      };
      TestBed.configureTestingModule({
        providers: [
          provideSpanishI18n(),
          { provide: ActivatedRoute, useValue: { ...part, pathFromRoot: [part] } },
          {
            provide: CohortContextFacade,
            useValue: {
              cohort: signal({ id: 'c1', aiEnabled: true }),
              isStudent: signal(false),
              canWrite: signal(false),
            },
          },
          { provide: TokenStoreService, useValue: { userId: signal('teacher') } },
        ],
      });
      const context = TestBed.runInInjectionContext(createCourseCreditContext);
      TestBed.inject(ApplicationRef).tick();
      expect(context.from()).toBe('');
      expect(context.to()).toBe('2026-11-03');
      expect(context.halfRange()).toBe(false);
      // Untouched, the two days still mean the whole history: no error and no range sent.
      expect(context.applyRange()).toBe(true);
      expect(context.rangeError()).toBe(false);
      expect(context.query()?.from).toBeUndefined();
      expect(context.query()?.to).toBeUndefined();
      // Since alone is enough to ask for a range up to today.
      context.from.set('2026-10-01');
      expect(context.applyRange()).toBe(true);
      expect(context.query()?.from).toBe('2026-10-01');
      expect(context.query()?.to).toBe('2026-11-03');
      // Another Until without Since is half a range, as before.
      context.from.set('');
      context.to.set('2026-10-20');
      expect(context.halfRange()).toBe(true);
      expect(context.applyRange()).toBe(false);
      context.clearRange();
      expect(context.from()).toBe('');
      expect(context.to()).toBe('2026-11-03');
      expect(context.rangeError()).toBe(false);
      expect(context.query()?.from).toBeUndefined();
    } finally {
      vi.useRealTimers();
    }
  });
  it('formats exact USD without rounding and handles unknown domains and denied access safely', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const i18n = TestBed.inject(I18nPort);
    expect(courseCreditUsd('900719925474099312345.00000001', i18n)).toBe(
      'US$ 900.719.925.474.099.312.345,00000001',
    );
    expect(courseCreditUsd(null, i18n)).toBe('Sin datos');
    expect(courseCreditDomain('authoring', i18n)).toBe('Generador prácticos');
    expect(courseCreditDomain('practical_grader', i18n)).toBe('Evaluador Práctico');
    expect(courseCreditDomain(null, i18n)).toBe('Sin funcionalidad informada');
    expect(courseCreditDomain('future', i18n)).toBe('Otro dominio');
    expect(canRetryCourseCredits(new HttpErrorResponse({ status: 403 }))).toBe(false);
    expect(canRetryCourseCredits(new HttpErrorResponse({ status: 503 }))).toBe(true);
  });

  it('orders decimal cost strings digit by digit without converting them to numbers', () => {
    expect(compareCreditDecimal('0.06000000', '0.00010000')).toBeGreaterThan(0);
    expect(compareCreditDecimal('10.5', '9.99999999')).toBeGreaterThan(0);
    expect(compareCreditDecimal('0.1', '0.10000000')).toBe(0);
    expect(compareCreditDecimal('900719925474099312345.00000001', '900719925474099312345')).toBe(1);
    // Negative balances (debt) order below zero, and a larger debt is lower.
    expect(compareCreditDecimal('-1', '0')).toBeLessThan(0);
    expect(compareCreditDecimal('-10', '-2')).toBeLessThan(0);
    expect(compareCreditDecimal('-0.000', '0')).toBe(0);
  });

  it('lists only used features, most expensive first, with unknown totals at their known cost', () => {
    const group = (
      key: string,
      cost: string | null,
      known: string,
      attempts: number,
    ): CourseCreditGroup =>
      ({
        key,
        totals: {
          usage: { recordedAttempts: attempts },
          costs: { costUsd: cost, knownCostUsd: known },
        },
      }) as unknown as CourseCreditGroup;
    const ordered = courseCreditDomainsByCost([
      group('moderation', '0.00010000', '0.00010000', 1),
      group('platform', '0', '0', 0),
      group('practical_grader', null, '0.02000000', 2),
      group('tutor', '0.06000000', '0.06000000', 1),
    ]);
    expect(ordered.map(domain => domain.key)).toEqual(['tutor', 'practical_grader', 'moderation']);
  });

  it('names overspending and the states of a limiting course, never a course without limits', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const i18n = TestBed.inject(I18nPort);
    const student = (
      status: string,
      debt = '0.000',
      initializationStatus = 'READY',
    ): ProfessorCreditStudent =>
      ({
        balance: { debt: { exactCredits: debt } },
        availability: { status, initializationStatus },
      }) as unknown as ProfessorCreditStudent;
    // Without limits the back never initializes accounts, even with credits: nothing to say.
    expect(courseCreditStudentAlert(student('NOT_ENFORCED', '0.000', 'UNINITIALIZED'), i18n)).toBe(
      '',
    );
    expect(courseCreditStudentAlert(student('NOT_ENFORCED'), i18n)).toBe('');
    expect(courseCreditStudentAlert(student('CHECK_ON_REQUEST'), i18n)).toBe('');
    expect(
      courseCreditStudentAlert(student('INITIALIZATION_REQUIRED', '0.000', 'UNINITIALIZED'), i18n),
    ).toBe('Se activa en el primer uso');
    expect(
      courseCreditStudentAlert(student('PENDING_COURSE_POOL', '0.000', 'PENDING_POOL'), i18n),
    ).toBe('Bloqueado: falta presupuesto del curso');
    expect(courseCreditStudentAlert(student('INSUFFICIENT_BUDGET'), i18n)).toBe(
      'Bloqueado: sin créditos',
    );
    expect(courseCreditStudentAlert(student('NOT_ENFORCED', '0.100'), i18n)).toBe(
      'Gastó más de lo asignado',
    );
    // A block is what stops the student, so it wins over spending above the allocation.
    expect(courseCreditStudentAlert(student('INSUFFICIENT_BUDGET', '0.100'), i18n)).toBe(
      'Bloqueado: sin créditos',
    );
    expect(
      courseCreditStudentAlert(student('INITIALIZATION_REQUIRED', '0.100', 'UNINITIALIZED'), i18n),
    ).toBe('Gastó más de lo asignado');
    expect(courseCreditStudentAlert(student('NOT_ENFORCED', '0.000', 'READY'), i18n)).toBe('');
  });
});
