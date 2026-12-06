import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../../testing/dom.testing';
import {
  AiAttemptEvaluation,
  AiCorrectionRequest,
  AiCorrectionResult,
} from '../../../../courses/data-access/ai-grade-review.models';
import { AiGradeReviewService } from '../../../../courses/data-access/ai-grade-review.service';
import { TeacherRulesService } from '../../../../course-calibration/data-access/teacher-rules-api';
import { TeacherRule } from '../../../../course-calibration/data-access/teacher-rules.models';
import {
  AiGradeReviewActionComponent,
  AiGradeReviewResult,
} from './ai-grade-review-action.component';

const evaluation = (patch: Partial<AiAttemptEvaluation> = {}): AiAttemptEvaluation => ({
  attempt_id: 'a1',
  course_cohort_id: 'c1',
  state: 'PUBLISHED',
  score: 62,
  dimensions: [
    { key: 'clarity', label: 'Claridad', weight: 60, score: 50 },
    { key: 'autonomy', label: 'Autonomía', weight: 40, score: 80 },
  ],
  ai_doubt: {
    state: 'UNDER_REVIEW',
    repetitions: [
      { score: 60, dimensions: { clarity: 45, autonomy: 80 } },
      { score: 70, dimensions: { clarity: 65, autonomy: 78 } },
    ],
    disagreeing_dimensions: ['clarity'],
    review_due_at: '2026-11-19T12:00:00Z',
  },
  ...patch,
});

const proposed: TeacherRule = {
  id: 'r1',
  origin_attempt_id: 'a1',
  criterion: 'Pedir que el alumno explique el caso límite.',
  state: 'PROPOSED',
  proposed_by: 'SYSTEM',
  conflicts: [],
};

const result: AiCorrectionResult = {
  correction_id: 'x',
  outcome: 'UPHELD',
  previous_score: 62,
  new_score: 62,
};

describe('AiGradeReviewActionComponent', () => {
  let fixture: ComponentFixture<AiGradeReviewActionComponent>;
  let component: AiGradeReviewActionComponent;
  let current: AiAttemptEvaluation;
  let correct: ReturnType<typeof vi.fn>;
  let resolved: AiGradeReviewResult[];
  let propose: ReturnType<typeof vi.fn>;
  let readFailure: HttpErrorResponse | null = null;

  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  };

  const setup = async (
    served: AiAttemptEvaluation = evaluation(),
    answer: () => Observable<AiCorrectionResult> = () => of(result),
  ): Promise<void> => {
    TestBed.resetTestingModule();
    current = served;
    readFailure = null;
    correct = vi.fn(answer);
    resolved = [];
    propose = vi.fn(() => of(proposed));
    TestBed.configureTestingModule({
      imports: [AiGradeReviewActionComponent],
      providers: [
        provideSpanishI18n(),
        { provide: TeacherRulesService, useValue: { propose } },
        {
          provide: AiGradeReviewService,
          useValue: {
            evaluation: (): Observable<AiAttemptEvaluation> =>
              readFailure ? throwError(() => readFailure) : of(current),
            correct,
          },
        },
      ],
    });
    fixture = TestBed.createComponent(AiGradeReviewActionComponent);
    component = fixture.componentInstance;
    component.resolved.subscribe(value => resolved.push(value));
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('attemptId', 'a1');
    fixture.detectChanges();
    await settle();
  };

  beforeEach(() => TestBed.resetTestingModule());

  it('shows nothing unless the grade is held under review', async () => {
    await setup(evaluation({ ai_doubt: { ...evaluation().ai_doubt!, state: 'AUTO_RELEASED' } }));
    expect(component.visible()).toBe(false);
    expect(textOf(fixture)).toBe('');

    await setup(evaluation({ ai_doubt: null }));
    expect(component.visible()).toBe(false);
  });

  it('says so and offers to retry when the read of the evaluation fails, instead of vanishing', async () => {
    await setup();
    readFailure = new HttpErrorResponse({ status: 500 });
    fixture.componentRef.setInput('attemptId', 'a2');
    await settle();
    expect(component.visible()).toBe(true);
    expect(textOf(fixture)).toContain('No pudimos leer cómo evaluó la IA');
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();

    readFailure = null;
    current = evaluation({ attempt_id: 'a2' });
    component.retryRead();
    await settle();
    expect(component.readFailed()).toBe(false);
    expect(textOf(fixture)).toContain('La IA dudó con esta nota');
  });

  it('shows nothing when the attempt has no AI evaluation (404)', async () => {
    await setup();
    readFailure = new HttpErrorResponse({ status: 404 });
    fixture.componentRef.setInput('attemptId', 'a2');
    await settle();
    expect(component.readFailed()).toBe(false);
    expect(component.visible()).toBe(false);
    expect(textOf(fixture)).toBe('');
  });

  it('says why the AI doubted: its grades per repetition, the dimension in disagreement and the deadline', async () => {
    await setup();
    const text = textOf(fixture);
    expect(text).toContain('La IA dudó con esta nota');
    expect(text).toContain('Repetición 1');
    expect(text).toContain('Repetición 2');
    expect(text).toContain('Claridad 45');
    expect(text).toContain('Dimensiones en desacuerdo');
    expect(component.disagreeing()).toEqual(['Claridad']);
    expect(text).toContain('Si nadie la revisa, se libera con la nota de la IA');
    expect(text).toContain('62 / 100');
  });

  it('says the grade has no course calibration behind it, only when it has none', async () => {
    await setup(evaluation({ uncalibrated: true }));
    expect(textOf(fixture)).toContain('sin una calibración del curso que la respalde');
    await setup();
    expect(textOf(fixture)).not.toContain('sin una calibración del curso que la respalde');
  });

  it('shows what each member of the team quoted and how the arbiter settled it', async () => {
    const base = evaluation();
    await setup(
      evaluation({
        ai_doubt: {
          ...base.ai_doubt!,
          team: {
            clarity: {
              a: { level: 'medium', score: 50, quote: 'Pedí aclarar el paso 2' },
              b: { level: 'high', score: 75, quote: 'Reformulé el error con mis palabras' },
              arbiter: {
                decision: 'DOUBT',
                rule: 'Ante la duda, el nivel inferior',
                reason: 'Ambas citas valen',
              },
            },
            autonomy: {
              a: { level: 'high', score: 80, quote: null },
              b: { level: 'high', score: 78, quote: 'Probé antes de preguntar' },
            },
          },
        },
      }),
    );
    const text = textOf(fixture);
    expect(component.team().map(item => item.key)).toEqual(['clarity', 'autonomy']);
    expect(text).toContain('Evaluador principal');
    expect(text).toContain('Segundo evaluador');
    expect(text).toContain('Nivel: Medio');
    expect(text).not.toMatch(/Nivel: (low|medium|high)/);
    expect(text).toContain('Pedí aclarar el paso 2');
    expect(text).toContain('Reformulé el error con mis palabras');
    expect(text).toContain('Sin cita del alumno');
    expect(text).toContain('Árbitro');
    expect(text).toContain('Declaró duda');
    expect(text).toContain('Resolvió aplicando una regla de la rúbrica.');
    expect(text).not.toContain('Ante la duda, el nivel inferior');
    expect(text).toContain('Motivo: Ambas citas valen');
  });

  it('reads an arbiter decision it does not know as unspecified, never as it came', async () => {
    await setup();
    expect(component.decisionText('MAYBE')).toBe('Sin especificar');
    expect(component.decisionText('A')).toBe('Se quedó con el evaluador principal');
    expect(component.levelText('SOMETHING')).toBe('Sin especificar');
    expect(component.levelText('HIGH')).toBe('Alto');
    expect(component.decisionText(null)).toBe('');
  });

  it('confirms the AI grade with a reason, a correlation key and tells the page', async () => {
    await setup();
    component.confirm();
    await settle();

    expect(correct).toHaveBeenCalledTimes(1);
    const [course, attempt, request, key] = correct.mock.calls[0] as [
      string,
      string,
      AiCorrectionRequest,
      string,
    ];
    expect([course, attempt]).toEqual(['c1', 'a1']);
    expect([request.origin, request.outcome]).toEqual(['LOW_CONFIDENCE', 'UPHELD']);
    expect(request.reason).not.toBe('');
    expect(request.score).toBeUndefined();
    expect(request.dimensions).toBeUndefined();
    expect(key).toBeTruthy();
    expect(resolved).toEqual(['UPHELD']);
    expect(component.result()).toBe('UPHELD');
    expect(textOf(fixture)).toContain('Confirmaste la nota de la IA');
  });

  it('asks for the rule of the case once the teacher answered, and not when the grade was already released', async () => {
    await setup();
    expect(propose).not.toHaveBeenCalled();
    component.confirm();
    await settle();

    expect(propose).toHaveBeenCalledWith('c1', 'a1');
    expect(textOf(fixture)).toContain('Pedir que el alumno explique el caso límite.');

    await setup(undefined, failWith(409));
    component.confirm();
    await settle();
    expect(propose).not.toHaveBeenCalled();
    expect(textOf(fixture)).not.toContain('Regla para la IA');
  });

  it('shows the difference against the AI grade as it is typed, and the weighted total', async () => {
    await setup();
    component.startCorrecting();
    component.setScore('clarity', '55');
    fixture.detectChanges();

    expect(component.rows().map(row => row.delta)).toEqual([5, 0]);
    expect(component.total()).toBe(65);
    expect(component.totalDelta()).toBe(3);
    const text = textOf(fixture);
    expect(text).toContain('La IA puso 50');
    expect(text).toContain('Diferencia: +5');
    expect(text).toContain('65 / 100');
  });

  it('does not offer a correction that changes nothing or has no reason', async () => {
    await setup();
    component.startCorrecting();
    component.reason.set('Motivo');
    expect(component.canSend()).toBe(false);

    component.setScore('clarity', '55');
    component.reason.set('  ');
    expect(component.canSend()).toBe(false);
    component.reason.set('Revisé la conversación');
    expect(component.canSend()).toBe(true);
  });

  it('asks to confirm a change of more than 20 points next to its field, and again after editing it', async () => {
    await setup();
    component.startCorrecting();
    component.setScore('clarity', '75');
    component.reason.set('El alumno sí contrastó la respuesta');
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('Es un cambio de 25 puntos');
    expect(component.canSend()).toBe(false);
    component.confirmChange('clarity', true);
    expect(component.canSend()).toBe(true);

    component.setScore('clarity', '80');
    expect(component.isConfirmed('clarity')).toBe(false);
    expect(component.canSend()).toBe(false);
  });

  it('sends the corrected total with every dimension and the reason', async () => {
    await setup(undefined, () => of({ ...result, outcome: 'CORRECTED', new_score: 77 }));
    component.startCorrecting();
    component.setScore('clarity', '75');
    component.setScore('autonomy', '79');
    component.confirmChange('clarity', true);
    component.reason.set('  Ya contrastó el resultado  ');
    component.sendCorrection();
    await settle();

    expect(correct.mock.calls[0][2]).toEqual({
      origin: 'LOW_CONFIDENCE',
      outcome: 'CORRECTED',
      score: 77,
      dimensions: { clarity: 75, autonomy: 79 },
      reason: 'Ya contrastó el resultado',
    });
    expect(resolved).toEqual(['CORRECTED']);
    expect(component.correcting()).toBe(false);
    expect(textOf(fixture)).toContain('Corregiste la nota');
  });

  it('keeps what was typed when going back', async () => {
    await setup();
    component.startCorrecting();
    component.setScore('clarity', '55');
    component.reason.set('abc');
    component.cancelCorrecting();
    component.startCorrecting();
    expect(component.rows()[0].typed).toBe('55');
    expect(component.reason()).toBe('abc');
  });

  it('ignores a second answer while one is in flight', async () => {
    const pending = new Subject<AiCorrectionResult>();
    await setup(undefined, () => pending);
    component.confirm();
    component.confirm();
    expect(component.sending()).toBe(true);
    expect(correct).toHaveBeenCalledTimes(1);
    pending.next(result);
    pending.complete();
    await settle();
    expect(component.sending()).toBe(false);
  });

  const failWith =
    (
      status: number,
      code = status === 409 ? 'LLM_DOUBT_ALREADY_RELEASED' : undefined,
    ): (() => Observable<AiCorrectionResult>) =>
    () =>
      throwError(() => new HttpErrorResponse({ status, error: { code } }));

  it.each([
    [400, 'validation', 'Revisá las notas y el motivo'],
    [403, 'forbidden', 'No tenés permiso'],
    [404, 'notFound', 'No se encontró la evaluación'],
    [503, 'unavailable', 'No se pudo enviar tu respuesta'],
  ])('explains a %i failure and lets the teacher try again', async (status, kind, sentence) => {
    await setup(undefined, failWith(status));
    component.confirm();
    await settle();

    expect(component.failure()).toBe(kind);
    expect(textOf(fixture)).toContain(sentence);
    expect(component.sending()).toBe(false);
    expect(component.result()).toBeNull();
    expect(resolved).toEqual([]);
  });

  it('reuses the key of a retry after a lost answer, and a new one after a success', async () => {
    let attempts = 0;
    await setup(undefined, () => (attempts++ === 0 ? failWith(503)() : of(result)));
    component.confirm();
    await settle();
    component.confirm();
    await settle();

    const keys = correct.mock.calls.map((call: unknown[]) => String(call[3]));
    expect(keys[0]).toBe(keys[1]);
  });

  it('keeps the review open when the server reports the grade is still under review', async () => {
    await setup(undefined, failWith(409, 'LLM_GRADE_UNDER_REVIEW'));
    component.confirm();
    await settle();
    expect(component.failure()).toBe('underReview');
    expect(component.result()).toBeNull();
    expect(resolved).toEqual([]);
  });

  it('says the grade was already released on a conflict, and tells the page to read it again', async () => {
    await setup(undefined, failWith(409));
    component.confirm();
    await settle();

    expect(component.failure()).toBe('released');
    expect(component.result()).toBe('released');
    expect(resolved).toEqual(['released']);
    expect(textOf(fixture)).toContain('Esta nota ya se liberó');
  });
});
