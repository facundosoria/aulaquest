// @vitest-environment jsdom
import '@angular/compiler';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { resetSessionState } from '../../../core/auth/session-reset';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { EvaluationFormResponse, PendingSurvey, SubmitSurveyRequest } from './survey.models';
import { SurveysService } from './surveys.service';

describe('SurveysService', () => {
  let service: SurveysService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        SurveysService,
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(SurveysService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    TestBed.resetTestingModule();
  });

  it('should be created and have empty pending surveys by default', () => {
    expect(service).toBeTruthy();
    expect(service.pendingSurveys()).toEqual([]);
    expect(service.hasPendingSurveys()).toBe(false);
  });

  it('fetches pending surveys from wire in snake_case and converts to camelCase', () => {
    let result: PendingSurvey[] | undefined;

    service.getPendingSurveys().subscribe(surveys => {
      result = surveys;
    });

    const req = httpMock.expectOne('/api/course/students/me/pending-surveys');
    expect(req.request.method).toBe('GET');

    // Flush wire response in snake_case
    req.flush([
      {
        survey_id: 's-1',
        cohort_id: 'c-101',
        subject_name: 'PROGRAMACIÓN III',
        title: 'Evaluación Docente',
        description: 'Encuesta obligatoria',
        archived_at: '2026-10-17T12:00:00',
      },
    ]);

    expect(result).toBeDefined();
    expect(result?.length).toBe(1);
    expect(result?.[0].surveyId).toBe('s-1');
    expect(result?.[0].cohortId).toBe('c-101');
    expect(result?.[0].subjectName).toBe('PROGRAMACIÓN III');
  });

  it('refreshPendingSurveys updates pendingSurveys signal and hasPendingSurveys computed', () => {
    service.refreshPendingSurveys().subscribe();

    const req = httpMock.expectOne('/api/course/students/me/pending-surveys');
    req.flush([
      {
        survey_id: 's-2',
        cohort_id: 'c-202',
        subject_name: 'INGENIERÍA DE SOFTWARE',
        title: 'Evaluación Docente',
        description: 'Encuesta obligatoria',
        archived_at: '2026-10-17T14:00:00',
      },
    ]);

    expect(service.pendingSurveys().length).toBe(1);
    expect(service.hasPendingSurveys()).toBe(true);
    expect(service.pendingSurveys()[0].cohortId).toBe('c-202');
  });

  it('reuses a pending survey response only within the same navigation', () => {
    const results: PendingSurvey[][] = [];
    service.refreshPendingSurveys(10).subscribe(value => results.push(value));
    service.refreshPendingSurveys(10).subscribe(value => results.push(value));
    httpMock.expectOne('/api/course/students/me/pending-surveys').flush([]);
    service.refreshPendingSurveys(10).subscribe(value => results.push(value));
    httpMock.expectNone('/api/course/students/me/pending-surveys');
    expect(results).toEqual([[], [], []]);

    service.refreshPendingSurveys(11).subscribe();
    httpMock.expectOne('/api/course/students/me/pending-surveys').flush([]);
  });

  it('knows the pending surveys only after reading them, and forgets them on a session reset', () => {
    expect(service.pendingSurveysKnown()).toBe(false);

    service.refreshPendingSurveys().subscribe();
    httpMock.expectOne('/api/course/students/me/pending-surveys').flush([]);
    expect(service.pendingSurveysKnown()).toBe(true);

    resetSessionState();
    expect(service.pendingSurveysKnown()).toBe(false);
    expect(service.pendingSurveys()).toEqual([]);
  });

  it('ignores a check that answers after a session reset', () => {
    service.refreshPendingSurveys(50).subscribe();
    const late = httpMock.expectOne('/api/course/students/me/pending-surveys');

    resetSessionState();
    late.flush([{ survey_id: 's-1', cohort_id: 'c-1', subject_name: 'X', title: 'T' }]);

    expect(service.pendingSurveys()).toEqual([]);
    expect(service.pendingSurveysKnown()).toBe(false);
  });

  it('does not know the pending surveys after a failed read', () => {
    service.refreshPendingSurveys().subscribe({ error: () => undefined });
    httpMock
      .expectOne('/api/course/students/me/pending-surveys')
      .flush('Service Unavailable', { status: 503, statusText: 'Service Unavailable' });

    expect(service.pendingSurveysKnown()).toBe(false);
  });

  describe('watchForNewPendingSurveys', () => {
    const found = { survey_id: 's-9', cohort_id: 'c-909', subject_name: 'X', title: 'T' };

    it('emits only when the check finds a survey', () => {
      const results: PendingSurvey[][] = [];
      service.watchForNewPendingSurveys(20).subscribe(value => results.push(value));
      httpMock.expectOne('/api/course/students/me/pending-surveys').flush([]);
      expect(results).toEqual([]);

      service.watchForNewPendingSurveys(21).subscribe(value => results.push(value));
      httpMock.expectOne('/api/course/students/me/pending-surveys').flush([found]);
      expect(results.map(surveys => surveys.map(survey => survey.cohortId))).toEqual([['c-909']]);
      expect(service.hasPendingSurveys()).toBe(true);
    });

    it('starts a single check for the guards of one navigation', () => {
      const results: PendingSurvey[][] = [];
      service.watchForNewPendingSurveys(30).subscribe(value => results.push(value));
      service.watchForNewPendingSurveys(30).subscribe(value => results.push(value));

      httpMock.expectOne('/api/course/students/me/pending-surveys').flush([found]);
      expect(results).toHaveLength(1);
    });

    it('does not emit a check that answers after a session reset', () => {
      const results: PendingSurvey[][] = [];
      let completed = false;
      service.watchForNewPendingSurveys(60).subscribe({
        next: value => results.push(value),
        complete: () => (completed = true),
      });
      const late = httpMock.expectOne('/api/course/students/me/pending-surveys');

      resetSessionState();
      late.flush([found]);

      expect(results).toEqual([]);
      expect(completed).toBe(true);
    });

    it('completes in silence when the check fails', () => {
      let failed = false;
      let completed = false;
      service.watchForNewPendingSurveys(40).subscribe({
        error: () => (failed = true),
        complete: () => (completed = true),
      });
      httpMock
        .expectOne('/api/course/students/me/pending-surveys')
        .flush('Service Unavailable', { status: 503, statusText: 'Service Unavailable' });

      expect(failed).toBe(false);
      expect(completed).toBe(true);
    });
  });

  it('refreshPendingSurveys propagates the error on failure', () => {
    let receivedError: unknown;
    service.refreshPendingSurveys().subscribe({
      error: err => {
        receivedError = err;
      },
    });

    const req = httpMock.expectOne('/api/course/students/me/pending-surveys');
    req.flush('Service Unavailable', { status: 503, statusText: 'Service Unavailable' });

    expect(receivedError).toBeDefined();
  });

  it('reads the complete evaluation form of a cohort', async () => {
    const resource = TestBed.runInInjectionContext(() => service.surveyForm(() => 'c-101'));
    TestBed.tick();

    const req = httpMock.expectOne('/api/course/course-cohorts/c-101/survey');
    expect(req.request.method).toBe('GET');

    req.flush({
      survey_id: 's-1',
      cohort_id: 'c-101',
      subject_name: 'PROGRAMACIÓN III',
      title: 'Evaluación Docente',
      description: 'Obligatoria',
      professors: [
        {
          professor_id: 'p-1',
          role: 'TITULAR',
          institutional_email: 'usuario20@example.com',
        },
      ],
      sections: [
        {
          section_id: 'sec-1',
          title: '1. SOBRE LA ASIGNATURA',
          description: 'Seleccione opción',
          section_type: 'GENERAL',
          order_index: 1,
          questions: [
            {
              question_id: 'q-1',
              question_text: 'El desarrollo de la materia fue:',
              question_type: 'SCALE_UTN_STANDARD',
              required: true,
              order_index: 1,
              available_options: [
                'EXCELENTE',
                'MUY_BUENO',
                'BUENO',
                'REGULAR',
                'MALO',
                'NO_CONTESTA',
              ],
            },
          ],
        },
      ],
    });
    await TestBed.inject(ApplicationRef).whenStable();

    const form: EvaluationFormResponse | undefined = resource.value();
    expect(form).toBeDefined();
    expect(form?.surveyId).toBe('s-1');
    expect(form?.professors.length).toBe(1);
    expect(form?.professors[0].institutionalEmail).toBe('usuario20@example.com');
    expect(form?.sections[0].questions[0].questionType).toBe('SCALE_UTN_STANDARD');
  });

  it('submits survey responses converting camelCase payload to snake_case wire format and removes completed survey from pending', () => {
    service.pendingSurveys.set([
      {
        surveyId: 's-1',
        cohortId: 'c-101',
        subjectName: 'PROGRAMACIÓN III',
        title: 'Evaluación Docente',
        description: 'Obligatoria',
        archivedAt: '2026-10-17T12:00:00',
      },
    ]);

    const payload: SubmitSurveyRequest = {
      answers: [
        {
          questionId: 'q-1',
          targetProfessorId: 'p-1',
          selectedOption: 'EXCELENTE',
          numericValue: null,
          textValue: null,
        },
      ],
    };

    service.submitResponses('c-101', payload).subscribe();

    const req = httpMock.expectOne('/api/course/course-cohorts/c-101/survey/responses');
    expect(req.request.method).toBe('POST');
    // Verify snake_case wire body
    expect(req.request.body).toEqual({
      answers: [
        {
          question_id: 'q-1',
          target_professor_id: 'p-1',
          selected_option: 'EXCELENTE',
          numeric_value: null,
          text_value: null,
        },
      ],
    });

    req.flush(null);

    // After submit, the cohort survey is removed from pendingSurveys
    expect(service.pendingSurveys().length).toBe(0);
    expect(service.hasPendingSurveys()).toBe(false);
  });

  it('keeps the global error toast off when loading the survey form, because the screen shows its own error', () => {
    TestBed.runInInjectionContext(() => service.surveyForm(() => 'c-101'));
    TestBed.tick();

    const req = httpMock.expectOne('/api/course/course-cohorts/c-101/survey');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });

  it('keeps the global error toast off when submitting responses, because the screen shows its own error', () => {
    service.submitResponses('c-101', { answers: [] }).subscribe();

    const req = httpMock.expectOne('/api/course/course-cohorts/c-101/survey/responses');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush(null);
  });
});
