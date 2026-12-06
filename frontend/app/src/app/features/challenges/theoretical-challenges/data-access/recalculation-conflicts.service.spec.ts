import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';

import {
  RECALCULATION_CONFLICTS_PATH,
  RecalculationConflictsService,
  TOTAL_GRADE_CONFLICTS_PATH,
  totalGradeConflictEndpoint,
} from './recalculation-conflicts.service';

describe('RecalculationConflictsService (O-6, HU53)', () => {
  let controller: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    controller = TestBed.inject(HttpTestingController);
  });

  afterEach(() => controller.verify());

  it('builds the paths under the corrections and the attempt, with the attempt id encoded', () => {
    expect(TOTAL_GRADE_CONFLICTS_PATH).toBe(
      '/theoretical-challenge/corrections/total-grade-conflicts',
    );
    expect(RECALCULATION_CONFLICTS_PATH).toBe(
      '/theoretical-challenge/corrections/recalculation-conflicts',
    );
    expect(totalGradeConflictEndpoint('att-1')).toBe(
      '/theoretical-challenge/attempts/att-1/total-grade-conflict',
    );
    expect(totalGradeConflictEndpoint('a/1')).toBe(
      '/theoretical-challenge/attempts/a%2F1/total-grade-conflict',
    );
  });

  it('asks for the total-grade conflicts and the score conflicts, each on its own path', async () => {
    const service = TestBed.inject(RecalculationConflictsService);
    const totalGrades = TestBed.runInInjectionContext(() => service.totalGradesFor(() => ''));
    const pointsConflicts = TestBed.runInInjectionContext(() =>
      service.pointsConflictsFor(() => ''),
    );
    TestBed.tick();

    controller.expectOne('/api/theoretical-challenge/corrections/total-grade-conflicts').flush([]);
    controller
      .expectOne('/api/theoretical-challenge/corrections/recalculation-conflicts')
      .flush([]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(totalGrades.value()).toEqual([]);
    expect(pointsConflicts.value()).toEqual([]);
  });

  it('asks for the conflicts of the course it is given (QA H-02)', async () => {
    const service = TestBed.inject(RecalculationConflictsService);
    const totalGrades = TestBed.runInInjectionContext(() =>
      service.totalGradesFor(() => 'cohort 1'),
    );
    const pointsConflicts = TestBed.runInInjectionContext(() =>
      service.pointsConflictsFor(() => 'cohort 1'),
    );
    TestBed.tick();

    controller
      .expectOne('/api/theoretical-challenge/corrections/total-grade-conflicts?cohortId=cohort%201')
      .flush([]);
    controller
      .expectOne(
        '/api/theoretical-challenge/corrections/recalculation-conflicts?cohortId=cohort%201',
      )
      .flush([]);
    await TestBed.inject(ApplicationRef).whenStable();

    expect(totalGrades.value()).toEqual([]);
    expect(pointsConflicts.value()).toEqual([]);
  });

  it('keeps the manual grade with the KEEP_MANUAL choice on the attempt endpoint', () => {
    const service = TestBed.inject(RecalculationConflictsService);
    let grade: unknown;
    service.resolveTotalGrade('att-1', 'KEEP_MANUAL').subscribe(result => (grade = result));

    const request = controller.expectOne(
      '/api/theoretical-challenge/attempts/att-1/total-grade-conflict',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ choice: 'KEEP_MANUAL' });
    request.flush({ grade: 80, grade_revision: 2, audit_id: null, changed: false });

    expect(grade).toEqual({ grade: 80, gradeRevision: 2, auditId: null, changed: false });
  });

  it('moves the grade to the calculated one with the USE_CALCULATED choice on the same endpoint', () => {
    const service = TestBed.inject(RecalculationConflictsService);
    service.resolveTotalGrade('att-1', 'USE_CALCULATED').subscribe();

    const request = controller.expectOne(
      '/api/theoretical-challenge/attempts/att-1/total-grade-conflict',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ choice: 'USE_CALCULATED' });
    request.flush({ grade: 60, grade_revision: 3, audit_id: 'audit-9', changed: true });
  });
});
