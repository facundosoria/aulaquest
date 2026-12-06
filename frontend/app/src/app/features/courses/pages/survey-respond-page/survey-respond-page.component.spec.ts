// @vitest-environment jsdom
import '@angular/compiler';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, type ParamMap, Router, convertToParamMap } from '@angular/router';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { BehaviorSubject, of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { EvaluationFormResponse } from '../../data-access/survey.models';
import { SurveysService } from '../../data-access/surveys.service';
import { SurveyRespondPageComponent } from './survey-respond-page.component';

const LOAD_FAILED =
  'No pudimos cargar la evaluación del curso. Verificá si la encuesta sigue vigente o reintentá.';
const SUBMIT_FAILED_TITLE = 'No pudimos enviar tu evaluación';
const SUBMIT_FAILED_BODY = 'Tus respuestas no se perdieron. Revisá tu conexión y volvé a intentar.';
const SERVICE_DOWN =
  'El servicio no está respondiendo bien en este momento. No es algo que hayas hecho vos; probá de nuevo en unos minutos.';

/** A course service failure with a contract code, as the auth interceptor hands it over. */
function serviceDown(): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Internal Server Error',
      status: 500,
      detail: 'NullPointerException in SurveyResponseService',
      instance: '/course/course-cohorts/cohort-101/survey/responses',
      requestId: 'req-1',
      code: 'COURSE_UNEXPECTED_FAILURE',
    },
    null,
  );
}

/** The evaluation form as the service hands it: a resource the spec answers by hand. */
function formResource(): {
  value: ReturnType<typeof signal<EvaluationFormResponse | undefined>>;
  error: ReturnType<typeof signal<unknown>>;
  isLoading: ReturnType<typeof signal<boolean>>;
  reload: ReturnType<typeof vi.fn>;
  hasValue: () => boolean;
} {
  const value = signal<EvaluationFormResponse | undefined>(undefined);
  const error = signal<unknown>(undefined);
  return {
    value,
    error,
    isLoading: signal(false),
    reload: vi.fn(() => true),
    hasValue: () => value() !== undefined && !error(),
  };
}

describe('SurveyRespondPageComponent', () => {
  let component: SurveyRespondPageComponent;
  let fixture: ComponentFixture<SurveyRespondPageComponent>;
  let router: Router;
  let params: BehaviorSubject<ParamMap>;
  let form: ReturnType<typeof formResource>;
  let mockSurveysService: {
    surveyForm: ReturnType<typeof vi.fn>;
    submitResponses: ReturnType<typeof vi.fn>;
  };
  let mockToast: {
    success: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
  };

  const sampleForm: EvaluationFormResponse = {
    surveyId: 's-1',
    cohortId: 'cohort-101',
    subjectName: 'PROGRAMACIÓN III',
    title: 'Evaluación Docente',
    description: 'Obligatoria',
    professors: [
      {
        professorId: 'p-1',
        role: 'TITULAR',
        institutionalEmail: 'usuario93@example.com',
      },
    ],
    sections: [
      {
        sectionId: 'sec-1',
        title: '1. SOBRE LA ASIGNATURA',
        description: 'Materia',
        sectionType: 'GENERAL',
        orderIndex: 1,
        questions: [
          {
            questionId: 'q-1',
            questionText: 'Desarrollo general',
            questionType: 'SCALE_UTN_STANDARD',
            required: true,
            orderIndex: 1,
            availableOptions: ['EXCELENTE', 'MUY_BUENO', 'BUENO', 'REGULAR', 'MALO', 'NO_CONTESTA'],
          },
        ],
      },
      {
        sectionId: 'sec-2',
        title: '2. SOBRE EL DOCENTE',
        description: 'Docente',
        sectionType: 'PER_PROFESSOR',
        orderIndex: 2,
        questions: [
          {
            questionId: 'q-2',
            questionText: 'Claridad',
            questionType: 'SCALE_UTN_STANDARD',
            required: true,
            orderIndex: 1,
            availableOptions: ['EXCELENTE', 'MUY_BUENO', 'BUENO', 'REGULAR', 'MALO', 'NO_CONTESTA'],
          },
        ],
      },
    ],
  };

  beforeEach(async (): Promise<void> => {
    form = formResource();
    form.value.set(sampleForm);
    mockSurveysService = {
      surveyForm: vi.fn().mockReturnValue(form),
      submitResponses: vi.fn().mockReturnValue(of(undefined)),
    };
    mockToast = {
      success: vi.fn(),
      error: vi.fn(),
    };

    params = new BehaviorSubject(convertToParamMap({ cohortId: 'cohort-101' }));
    await TestBed.configureTestingModule({
      imports: [SurveyRespondPageComponent],
      providers: [
        { provide: SurveysService, useValue: mockSurveysService },
        { provide: ToastService, useValue: mockToast },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { paramMap: convertToParamMap({ cohortId: 'cohort-101' }) },
            paramMap: params,
          },
        },
        provideSpanishI18n(),
      ],
    }).compileComponents();

    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);

    fixture = TestBed.createComponent(SurveyRespondPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('loads the survey form of the cohort in the route', () => {
    const cohortOf = mockSurveysService.surveyForm.mock.calls[0][0] as () => string | undefined;
    expect(cohortOf()).toBe('cohort-101');
    expect(component.form()).toEqual(sampleForm);
    expect(component.loading()).toBe(false);
    expect(component.steps().length).toBe(2);
  });

  it('starts over with the form of another cohort when the page is reused', () => {
    component.answers.set({ q1: { questionId: 'q1', selectedOption: 'A' } });
    component.currentStepIndex.set(1);

    params.next(convertToParamMap({ cohortId: 'cohort-202' }));
    fixture.detectChanges();

    expect(component.cohortId()).toBe('cohort-202');
    // The form resource reads the cohort from this signal, so it asks for the new one.
    const cohortOf = mockSurveysService.surveyForm.mock.calls[0][0] as () => string | undefined;
    expect(cohortOf()).toBe('cohort-202');
    expect(component.answers()).toEqual({});
    expect(component.currentStepIndex()).toBe(0);
  });

  it('opens another cohort with its buttons enabled while a send of the previous one is in flight', () => {
    const response = new Subject<void>();
    mockSurveysService.submitResponses.mockReturnValue(response);
    component.onAnswerSelected({ questionId: 'q-1', selectedOption: 'EXCELENTE' });
    component.onAnswerSelected({
      questionId: 'q-2',
      targetProfessorId: 'p-1',
      selectedOption: 'MUY_BUENO',
    });
    component.submitSurvey();
    expect(component.submitting()).toBe(true);

    params.next(convertToParamMap({ cohortId: 'cohort-202' }));
    fixture.detectChanges();
    expect(component.submitting()).toBe(false);

    // The previous cohort's answer arrives: the student stays on the new survey.
    response.next();
    response.complete();
    expect(router.navigate).not.toHaveBeenCalled();
    expect(mockToast.success).not.toHaveBeenCalled();
  });

  it('calculates missing required questions accurately across general and per-professor questions', () => {
    // Both q-1 (general) and q-2 (for prof p-1) are required and unanswered
    expect(component.requiredMissingCount()).toBe(2);
    expect(component.canSubmit()).toBe(false);

    // Answer q-1
    component.onAnswerSelected({
      questionId: 'q-1',
      selectedOption: 'EXCELENTE',
    });
    expect(component.requiredMissingCount()).toBe(1);
    expect(component.canSubmit()).toBe(false);

    // Answer q-2 for p-1
    component.onAnswerSelected({
      questionId: 'q-2',
      targetProfessorId: 'p-1',
      selectedOption: 'MUY_BUENO',
    });
    expect(component.requiredMissingCount()).toBe(0);
    expect(component.canSubmit()).toBe(true);
  });

  it('navigates through steps with nextStep and prevStep', () => {
    expect(component.currentStepIndex()).toBe(0);

    component.nextStep();
    expect(component.currentStepIndex()).toBe(1);

    component.prevStep();
    expect(component.currentStepIndex()).toBe(0);
  });

  it('submits answers and navigates to dashboard on completion', () => {
    // Fill all required answers
    component.onAnswerSelected({
      questionId: 'q-1',
      selectedOption: 'EXCELENTE',
    });
    component.onAnswerSelected({
      questionId: 'q-2',
      targetProfessorId: 'p-1',
      selectedOption: 'MUY_BUENO',
    });

    component.submitSurvey();

    expect(mockSurveysService.submitResponses).toHaveBeenCalledWith('cohort-101', {
      answers: [
        { questionId: 'q-1', selectedOption: 'EXCELENTE' },
        { questionId: 'q-2', targetProfessorId: 'p-1', selectedOption: 'MUY_BUENO' },
      ],
    });
    expect(mockToast.success).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/dashboard']);
    expect(component.canLeave()).toBe(true);
  });

  describe('leaving with answers not sent', () => {
    it('lets the student leave a survey without answers at once', () => {
      expect(component.canLeave()).toBe(true);
      expect(component.leaving()).toBe(false);
    });

    it('asks first, and staying keeps the answers', async () => {
      component.onAnswerSelected({ questionId: 'q-1', selectedOption: 'EXCELENTE' });

      const answer = component.canLeave();
      expect(component.leaving()).toBe(true);

      component.answerLeave(false);

      await expect(answer).resolves.toBe(false);
      expect(component.leaving()).toBe(false);
      expect(component.answers()['q-1']?.selectedOption).toBe('EXCELENTE');
    });

    it('leaves once the student confirms', async () => {
      component.onAnswerSelected({ questionId: 'q-1', selectedOption: 'EXCELENTE' });

      const answer = component.canLeave();
      component.answerLeave(true);

      await expect(answer).resolves.toBe(true);
    });
  });

  it('displays error callout when form fails to load', () => {
    form.error.set(new Error('Not found'));
    fixture.detectChanges();

    expect(component.loadError()).toBe(LOAD_FAILED);
    expect(component.loading()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(LOAD_FAILED);
  });

  it('reads the form again from the retry button', () => {
    form.error.set(new Error('Not found'));
    fixture.detectChanges();

    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
      .find(button => button.textContent?.includes('Reintentar'))
      ?.click();

    expect(form.reload).toHaveBeenCalledTimes(1);
  });

  it('shows the shared status text, never the backend detail, when the form fails to load', () => {
    form.error.set(serviceDown());
    fixture.detectChanges();

    expect(component.loadError()).toBe(SERVICE_DOWN);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'NullPointerException',
    );
  });

  describe('when the submission fails', () => {
    beforeEach(() => {
      component.onAnswerSelected({ questionId: 'q-1', selectedOption: 'EXCELENTE' });
      component.onAnswerSelected({
        questionId: 'q-2',
        targetProfessorId: 'p-1',
        selectedOption: 'MUY_BUENO',
      });
    });

    it('tells the student the service failed instead of blaming unanswered questions', () => {
      mockSurveysService.submitResponses.mockReturnValue(throwError(() => serviceDown()));

      component.submitSurvey();

      expect(mockToast.error).toHaveBeenCalledWith(SUBMIT_FAILED_TITLE, SERVICE_DOWN);
      expect(component.submitting()).toBe(false);
      expect(router.navigate).not.toHaveBeenCalled();
    });

    it('keeps the answers and uses the screen text when the failure has no status text', () => {
      mockSurveysService.submitResponses.mockReturnValue(
        throwError(() => new Error('Http failure response: 0 Unknown Error')),
      );

      component.submitSurvey();

      expect(mockToast.error).toHaveBeenCalledWith(SUBMIT_FAILED_TITLE, SUBMIT_FAILED_BODY);
      expect(Object.keys(component.answers()).length).toBe(2);
    });
  });
});
