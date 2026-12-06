// @vitest-environment jsdom
import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { SIGNAL } from '@angular/core/primitives/signals';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  AnswerSubmission,
  EvaluationFormResponse,
  PendingSurvey,
} from '../../data-access/survey.models';
import { SurveyModalComponent } from './survey-modal.component';

function setSignalInput<T>(inputSignal: unknown, value: T): void {
  const node = (
    inputSignal as Record<symbol, { applyValueToInputSignal: (n: unknown, v: T) => void }>
  )[SIGNAL];
  if (node && typeof node.applyValueToInputSignal === 'function') {
    node.applyValueToInputSignal(node, value);
  }
}

describe('SurveyModalComponent', () => {
  let component: SurveyModalComponent;
  let fixture: ComponentFixture<SurveyModalComponent>;

  const samplePending: PendingSurvey = {
    surveyId: 's-1',
    cohortId: 'cohort-101',
    subjectName: 'PROGRAMACIÓN IV',
    title: 'Evaluación Docente',
    description: 'Obligatoria',
    archivedAt: '2026-10-01',
  };

  const sampleForm: EvaluationFormResponse = {
    surveyId: 's-1',
    cohortId: 'cohort-101',
    subjectName: 'PROGRAMACIÓN IV',
    title: 'Evaluación Docente',
    description: 'Obligatoria',
    professors: [],
    sections: [
      {
        sectionId: 'sec-1',
        title: 'Materia y Contenido',
        description: 'Aspectos generales',
        sectionType: 'GENERAL',
        orderIndex: 1,
        questions: [
          {
            questionId: 'q-1',
            questionText: 'Contenido adecuado',
            questionType: 'SCALE_UTN_STANDARD',
            required: true,
            orderIndex: 1,
            availableOptions: ['EXCELENTE', 'MUY_BUENO', 'BUENO', 'REGULAR', 'MALO', 'NO_CONTESTA'],
          },
          {
            questionId: 'q-nps',
            questionText: '¿Recomendarías este curso?',
            questionType: 'SCALE_NPS_1_10',
            required: true,
            orderIndex: 2,
            availableOptions: [],
          },
        ],
      },
    ],
  };

  const answerAll = (): void => {
    component.onAnswerSelected({ questionId: 'q-1', selectedOption: 'EXCELENTE' });
    component.onAnswerSelected({ questionId: 'q-nps', numericValue: 9 });
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SurveyModalComponent],
      providers: [provideSpanishI18n()],
    });

    fixture = TestBed.createComponent(SurveyModalComponent);
    component = fixture.componentInstance;
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('calculates missing required questions accurately and prevents submit when incomplete', () => {
    setSignalInput(component.form, sampleForm);

    expect(component.requiredMissingCount()).toBe(2);
    expect(component.canSubmit()).toBe(false);

    component.onAnswerSelected({ questionId: 'q-1', selectedOption: 'EXCELENTE' });
    expect(component.requiredMissingCount()).toBe(1);

    component.onAnswerSelected({ questionId: 'q-nps', numericValue: 10 });
    expect(component.requiredMissingCount()).toBe(0);
    expect(component.canSubmit()).toBe(true);
  });

  it('hands the answers to the container instead of submitting them itself', () => {
    setSignalInput(component.survey, samplePending);
    setSignalInput(component.form, sampleForm);
    answerAll();

    const emitted: AnswerSubmission[][] = [];
    component.submitAnswers.subscribe(answers => emitted.push(answers));

    component.submitSurvey();

    expect(emitted).toEqual([
      [
        { questionId: 'q-1', selectedOption: 'EXCELENTE' },
        { questionId: 'q-nps', numericValue: 9 },
      ],
    ]);
  });

  it('does not emit while answers are missing or a submission is in flight', () => {
    setSignalInput(component.form, sampleForm);
    let emitted = 0;
    component.submitAnswers.subscribe(() => emitted++);

    component.submitSurvey();
    answerAll();
    setSignalInput(component.submitting, true);
    component.submitSurvey();

    expect(emitted).toBe(0);
  });

  it('starts a new form from its first section with no answers', () => {
    setSignalInput(component.form, sampleForm);
    answerAll();
    component.currentStepIndex.set(1);

    setSignalInput(component.form, { ...sampleForm, surveyId: 's-2' });

    expect(component.answers()).toEqual({});
    expect(component.currentStepIndex()).toBe(0);
  });

  it('shows the subject in the subtitle, or the institution when there is none', () => {
    setSignalInput(component.form, sampleForm);
    expect(component.modalSubtitle()).toBe('PROGRAMACIÓN IV • UTN FRC');

    setSignalInput(component.form, null);
    expect(component.modalSubtitle()).toBe('Universidad Tecnológica Nacional');
  });

  it('enforces modal to remain open and prevents dismissal when survey is mandatory', () => {
    setSignalInput(component.survey, samplePending);
    component.open.set(true);

    let closedEmitted = false;
    component.closed.subscribe(() => {
      closedEmitted = true;
    });

    component.onModalClosed();

    expect(component.isMandatory()).toBe(true);
    expect(component.open()).toBe(true);
    expect(closedEmitted).toBe(false);
  });

  it('lets the student close a pending survey that is still within its grace period', () => {
    setSignalInput(component.survey, samplePending);
    setSignalInput(component.mandatory, false);
    component.open.set(true);

    let closedEmitted = false;
    component.closed.subscribe(() => {
      closedEmitted = true;
    });

    component.onModalClosed();

    expect(component.canLeave()).toBe(true);
    expect(closedEmitted).toBe(true);
  });

  it('lets the student leave a mandatory survey whose form could not load', () => {
    setSignalInput(component.survey, samplePending);
    setSignalInput(component.loadError, 'No pudimos cargar la encuesta.');
    component.open.set(true);
    let closedEmitted = false;
    component.closed.subscribe(() => {
      closedEmitted = true;
    });

    component.onModalClosed();

    expect(component.canLeave()).toBe(true);
    expect(closedEmitted).toBe(true);
  });

  it('keeps the survey mandatory again once the form loads', () => {
    setSignalInput(component.survey, samplePending);
    setSignalInput(component.loadError, 'No pudimos cargar la encuesta.');
    expect(component.canLeave()).toBe(true);

    setSignalInput(component.loadError, null);

    expect(component.canLeave()).toBe(false);
  });

  it('allows dismissal when mandatory is explicitly false and no pending survey', () => {
    setSignalInput(component.mandatory, false);
    setSignalInput(component.survey, null);

    let closedEmitted = false;
    component.closed.subscribe(() => {
      closedEmitted = true;
    });

    component.onModalClosed();

    expect(component.isMandatory()).toBe(false);
    expect(closedEmitted).toBe(true);
  });
});
