import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject, of, throwError } from 'rxjs';
import { type Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericDrawer, GenericModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { AiQuizDraft, AiQuizError, AiQuizProgress } from '../../data-access/ai-quiz.rules';
import { AiQuizService } from '../../data-access/ai-quiz.service';
import {
  DEFAULT_GENERATION_FORM,
  GenerationFormValue,
} from '../../data-access/question-generator.rules';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';
import { GenerationRequestFormComponent } from '../generation-request-form/generation-request-form.component';
import { AiQuizDialogComponent } from './ai-quiz-dialog.component';

const COHORT = 'c-1';
const DOCUMENTS = [
  { id: 'doc-1', name: 'Apuntes.pdf', pageCount: 12 },
  { id: 'doc-2', name: 'Guia.pdf', pageCount: 3 },
];

const DRAFT: AiQuizDraft = {
  requestId: 'req-1',
  draft: {
    generationRequestId: 'req-1',
    version: 1,
    status: 'IN_REVIEW',
    counts: { pending: 0, approved: 0, discarded: 0 },
    questions: [],
  },
};

/** The dialog of "Crear con IA" with the generator and the flow replaced by stubs. */
describe('AiQuizDialogComponent', () => {
  let fixture: ComponentFixture<AiQuizDialogComponent>;
  let flow: Subject<AiQuizDraft>;
  let unsubscribed: boolean;
  let generate: Mock<AiQuizService['generate']>;
  let report: (progress: AiQuizProgress) => void;
  let materialCohort: (() => string | undefined) | undefined;
  let documents: typeof DOCUMENTS;
  const generated = vi.fn();
  const reviewDraft = vi.fn();

  beforeEach(() => {
    flow = new Subject<AiQuizDraft>();
    unsubscribed = false;
    documents = DOCUMENTS;
    generated.mockReset();
    reviewDraft.mockReset();
    generate = vi.fn<AiQuizService['generate']>((_cohort, _payload, _key, onProgress) => {
      report = onProgress;
      // Telling when the dialog unsubscribes, as cancelling does.
      return new Observable<AiQuizDraft>(subscriber => {
        const subscription = flow.subscribe(subscriber);
        return (): void => {
          unsubscribed = true;
          subscription.unsubscribe();
        };
      });
    });
    TestBed.configureTestingModule({
      imports: [AiQuizDialogComponent],
      providers: [
        provideSpanishI18n(),
        { provide: AiQuizService, useValue: { generate } },
        {
          provide: QuestionGeneratorService,
          useValue: {
            materialResource: (cohort: () => string | undefined): object => {
              materialCohort = cohort;
              return {
                isLoading: (): boolean => false,
                hasValue: (): boolean => true,
                value: (): object => ({ items: documents }),
              };
            },
          },
        },
      ],
    });
    fixture = TestBed.createComponent(AiQuizDialogComponent);
    fixture.componentRef.setInput('cohortId', COHORT);
    fixture.componentInstance.generated.subscribe(generated);
    fixture.componentInstance.reviewDraft.subscribe(reviewDraft);
  });

  const openDialog = (): void => {
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  };

  it('starts with the documents the recovery section suggested', () => {
    fixture.componentRef.setInput('suggestedDocumentIds', ['doc-2', 'not-in-the-course']);
    openDialog();

    expect(requestForm().value().documents).toEqual([
      { documentId: 'doc-2', pageFrom: null, pageTo: null },
    ]);
  });
  it('starts the automatic recovery with a random section-scoped preset, without a form', () => {
    fixture.componentRef.setInput('suggestedDocumentIds', ['doc-2']);
    fixture.componentRef.setInput('suggestedDocumentNames', []);
    fixture.componentRef.setInput('autoGenerate', true);
    openDialog();

    expect(generate).toHaveBeenCalledTimes(1);
    const payload = generate.mock.calls[0][1];
    expect(payload.documents).toEqual([{ documentId: 'doc-2' }]);
    expect(payload.totalQuestions).toBeLessThanOrEqual(3);
    expect(payload.totalQuestions).toBeGreaterThan(0);
    expect(payload.typePercent.openAnswer).toBe(0);
    expect(payload.typePercent.matching).toBeUndefined();
    expect(fixture.debugElement.query(By.directive(GenerationRequestFormComponent))).toBeNull();
  });

  it('does not start the automatic recovery when the section has no readable material', () => {
    fixture.componentRef.setInput('suggestedDocumentIds', ['not-in-the-course']);
    fixture.componentRef.setInput('autoGenerate', true);
    openDialog();

    expect(generate).not.toHaveBeenCalled();
    expect(text()).toContain('Esta sección no tiene material que la IA pueda leer');
  });

  it('retries with fewer questions when the material of the section runs short', () => {
    const firstFlow = new Subject<AiQuizDraft>();
    const secondFlow = new Subject<AiQuizDraft>();
    generate.mockReturnValueOnce(firstFlow).mockReturnValueOnce(secondFlow);
    fixture.componentRef.setInput('suggestedDocumentIds', ['doc-1']);
    fixture.componentRef.setInput('autoGenerate', true);
    openDialog();
    const firstTotal = generate.mock.calls[0][1].totalQuestions;

    firstFlow.error(new AiQuizError('generation', 'req-1', 'INSUFFICIENT_MATERIAL'));
    fixture.detectChanges();

    expect(generate).toHaveBeenCalledTimes(2);
    expect(generate.mock.calls[1][1].totalQuestions).toBeLessThan(firstTotal);
    expect(generate.mock.calls[1][1].documents).toEqual([{ documentId: 'doc-1' }]);
  });

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const requestForm = (): GenerationRequestFormComponent =>
    fixture.debugElement.query(By.directive(GenerationRequestFormComponent))
      .componentInstance as GenerationRequestFormComponent;
  const fillForm = (overrides: Partial<GenerationFormValue> = {}): void => {
    requestForm().value.set({
      ...DEFAULT_GENERATION_FORM,
      documents: [{ documentId: 'doc-1', pageFrom: null, pageTo: null }],
      ...overrides,
    });
    fixture.detectChanges();
  };
  const submit = (): void => {
    requestForm().submitted.emit();
    fixture.detectChanges();
  };
  const click = (label: string): void => {
    const button = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      candidate => candidate.textContent?.trim() === label,
    );
    button!.click();
    fixture.detectChanges();
  };

  it('opens in a side panel the whole height of the screen, as the bank of the quiz does', () => {
    openDialog();

    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    expect(drawer.side()).toBe('right');
    expect(drawer.size()).toBe('xl');
    expect(drawer.title()).toBe('Crear cuestionario con IA');
    expect(fixture.debugElement.query(By.directive(GenericModal))).toBeNull();
  });

  it('reads the material of the course only while it is open', () => {
    fixture.detectChanges();
    expect(materialCohort?.()).toBeUndefined();
    openDialog();
    expect(materialCohort?.()).toBe(COHORT);
  });

  it('asks for the quiz with the same form as the generator, with nothing in between', () => {
    openDialog();
    expect(text()).toContain('Crear cuestionario con IA');
    expect(text()).not.toContain('solo las que apruebes se guardan en el banco');
    expect(requestForm()).toBeTruthy();
  });

  it('says so when the course has no material, instead of showing a form that cannot be sent', () => {
    documents = [];
    openDialog();
    expect(text()).toContain('Este curso no tiene material');
    expect(fixture.debugElement.query(By.directive(GenerationRequestFormComponent))).toBeNull();
  });

  it('does not start while the form is invalid and shows what to fix', () => {
    openDialog();
    submit();
    expect(generate).not.toHaveBeenCalled();
    expect(text()).toContain('Elegí al menos un documento');
  });

  it('starts the request from the challenge being composed, without a notice about it', () => {
    fixture.componentRef.setInput('context', {
      title: 'Normalización',
      description: 'Formas normales de 1FN a 3FN.',
      difficulty: 'BASIC',
    });
    openDialog();

    expect(requestForm().value().focusTopic).toBe('Normalización');
    expect(requestForm().value().instructions).toBe('Formas normales de 1FN a 3FN.');
    expect(
      Object.values(requestForm().value().typePlans).every(plan => plan?.mode === 'EASY'),
    ).toBe(true);
    expect(text()).not.toContain('Lo completamos con los datos del desafío');

    requestForm().value.update(value => ({
      ...value,
      documents: [{ documentId: 'doc-1', pageFrom: null, pageTo: null }],
    }));
    fixture.detectChanges();
    submit();
    expect(generate.mock.calls[0][1]).toMatchObject({
      focusTopic: 'Normalización',
      instructions: 'Formas normales de 1FN a 3FN.',
      difficultyPercent: { easy: 100, medium: 0, hard: 0 },
    });
  });

  it('takes the challenge once it loads, without undoing what the professor wrote', () => {
    openDialog();
    requestForm().value.update(value => ({ ...value, instructions: 'Sin código.' }));
    fixture.detectChanges();

    fixture.componentRef.setInput('context', {
      title: 'Normalización',
      description: 'Formas normales.',
    });
    fixture.detectChanges();

    expect(requestForm().value().focusTopic).toBe('Normalización');
    expect(requestForm().value().instructions).toBe('Sin código.');
  });

  it('sets the level again only when the challenge changes it, so the split the professor chose stays', () => {
    fixture.componentRef.setInput('context', { difficulty: 'BASIC' });
    openDialog();
    const modeOf = (): string | undefined => requestForm().value().typePlans.MULTIPLE_CHOICE?.mode;
    expect(modeOf()).toBe('EASY');

    // The professor picks another split for one type.
    requestForm().value.update(value => ({
      ...value,
      typePlans: {
        ...value.typePlans,
        MULTIPLE_CHOICE: { ...value.typePlans.MULTIPLE_CHOICE!, mode: 'RANDOM' },
      },
    }));
    fixture.detectChanges();

    // The challenge changes something else: the professor's split stays.
    fixture.componentRef.setInput('context', { title: 'Índices', difficulty: 'BASIC' });
    fixture.detectChanges();
    expect(modeOf()).toBe('RANDOM');
    expect(requestForm().value().focusTopic).toBe('Índices');

    // The challenge changes its level: every type follows it again.
    fixture.componentRef.setInput('context', { title: 'Índices', difficulty: 'ADVANCED' });
    fixture.detectChanges();
    expect(
      Object.values(requestForm().value().typePlans).every(plan => plan?.mode === 'HARD'),
    ).toBe(true);
  });

  it('drops the documents chosen when the course changes, and keeps the rest of the form', () => {
    fixture.componentRef.setInput('context', { title: 'Normalización' });
    openDialog();
    fillForm({ focusTopic: 'Normalización' });

    fixture.componentRef.setInput('cohortId', 'c-2');
    fixture.detectChanges();

    // The documents belong to the course: another one has other material.
    expect(requestForm().value().documents).toEqual([]);
    expect(requestForm().value().focusTopic).toBe('Normalización');
  });

  it('starts the flow with the course, the payload and a key, and shows its steps (CA1)', () => {
    openDialog();
    fillForm();
    submit();
    expect(generate).toHaveBeenCalledTimes(1);
    const [cohort, payload, key] = generate.mock.calls[0];
    expect(cohort).toBe(COHORT);
    expect(payload).toMatchObject({
      kind: 'THEORY',
      totalQuestions: 10,
      documents: [{ documentId: 'doc-1' }],
    });
    expect(key).toEqual(expect.any(String));
    expect(text()).toContain('Enviando el pedido');

    report({ stage: 'generating', done: 0, total: 0 });
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[role="status"]')?.textContent,
    ).toContain('Generando las preguntas');
    // The review and the import happen later, in the quiz, with the professor.
    expect(text()).not.toContain('Revisando las preguntas');
    expect(text()).not.toContain('Guardando las preguntas en el banco');
  });

  it('closes and hands the draft back, to be reviewed in the quiz (CA2)', () => {
    openDialog();
    fillForm();
    submit();
    flow.next(DRAFT);
    fixture.detectChanges();
    expect(generated).toHaveBeenCalledWith(DRAFT);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('stops following when the professor cancels, and goes back to the form', () => {
    openDialog();
    fillForm();
    submit();
    click('Cancelar');
    expect(unsubscribed).toBe(true);
    expect(fixture.debugElement.query(By.directive(GenerationRequestFormComponent))).not.toBeNull();
  });

  it('tells a failed generation and keeps the dialog open, with nothing handed back (CA4)', () => {
    openDialog();
    fillForm();
    submit();
    flow.error(new AiQuizError('generation', 'req-1', 'INSUFFICIENT_MATERIAL'));
    fixture.detectChanges();
    expect(text()).toContain('No se pudo crear el cuestionario');
    expect(text()).toContain('El material elegido no alcanzó');
    expect(generated).not.toHaveBeenCalled();
    expect(fixture.componentInstance.open()).toBe(true);
  });

  it('takes the professor to the draft when it was left to review by hand', () => {
    openDialog();
    fillForm();
    submit();
    flow.error(new AiQuizError('nothing', 'req-9'));
    fixture.detectChanges();
    click('Revisar el borrador');
    expect(reviewDraft).toHaveBeenCalledWith('req-9');
  });

  it('asks again with the same key after a failure that can be repeated (CA5)', () => {
    openDialog();
    fillForm();
    submit();
    const firstKey = generate.mock.calls[0][2];
    flow.error(new HttpErrorResponse({ status: 0 }));
    fixture.detectChanges();
    click('Volver al pedido');
    flow = new Subject<AiQuizDraft>();
    submit();
    expect(generate).toHaveBeenCalledTimes(2);
    expect(generate.mock.calls[1][2]).toBe(firstKey);
  });

  it('uses a new key when the failure would repeat with the same request', () => {
    openDialog();
    fillForm();
    submit();
    const firstKey = generate.mock.calls[0][2];
    flow.error(new AiQuizError('generation', 'req-1', 'INSUFFICIENT_MATERIAL'));
    fixture.detectChanges();
    click('Volver al pedido');
    flow = new Subject<AiQuizDraft>();
    submit();
    expect(generate.mock.calls[1][2]).not.toBe(firstKey);
  });

  it('retries a retryable failure with the configured backoff and emits the draft', () => {
    vi.useFakeTimers();
    try {
      fixture.componentRef.setInput('retryDelaysMs', [1000]);
      generate
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
        .mockReturnValueOnce(of(DRAFT));
      const exhausted = vi.fn();
      fixture.componentInstance.retryExhausted.subscribe(exhausted);
      openDialog();
      fillForm();
      submit();

      expect(generate).toHaveBeenCalledTimes(1);
      vi.advanceTimersByTime(1000);

      expect(generate).toHaveBeenCalledTimes(2);
      expect(generated).toHaveBeenCalledWith(DRAFT);
      expect(exhausted).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('reports exhaustion after the configured retries', () => {
    vi.useFakeTimers();
    try {
      fixture.componentRef.setInput('retryDelaysMs', [1000]);
      generate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
      const exhausted = vi.fn();
      fixture.componentInstance.retryExhausted.subscribe(exhausted);
      openDialog();
      fillForm();
      submit();

      vi.advanceTimersByTime(1000);

      expect(generate).toHaveBeenCalledTimes(2);
      expect(exhausted).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });
});
