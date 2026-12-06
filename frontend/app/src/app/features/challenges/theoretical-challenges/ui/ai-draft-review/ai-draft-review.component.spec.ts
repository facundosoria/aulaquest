import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Subject, of, throwError } from 'rxjs';
import { type Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { AiQuizDraft, AiQuizError, AiQuizResult } from '../../data-access/ai-quiz.rules';
import { AiQuizService } from '../../data-access/ai-quiz.service';
import {
  DraftQuestion,
  DraftQuestionReviewStatus,
} from '../../data-access/question-generator.models';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';
import { DraftQuestionCardComponent } from '../draft-question-card/draft-question-card.component';
import { AiDraftReviewComponent } from './ai-draft-review.component';

const COHORT = 'c-1';
const REQUEST = 'req-1';

const question = (
  position: number,
  reviewStatus: DraftQuestionReviewStatus = 'PENDING',
): DraftQuestion => ({
  id: `q-${position}`,
  position,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'MEDIUM',
  statement: `¿Pregunta ${position}?`,
  options: ['Uno', 'Dos', 'Tres', 'Cuatro'],
  correctOptionIndex: 1,
  reviewStatus,
  edited: false,
  regenerationsUsed: 0,
  regenerationsLeft: 3,
  generationFailed: false,
  failureReasons: [],
});

const draftOf = (questions: DraftQuestion[]): AiQuizDraft => ({
  requestId: REQUEST,
  draft: {
    generationRequestId: REQUEST,
    version: 1,
    status: 'IN_REVIEW',
    counts: { pending: 0, approved: 0, discarded: 0 },
    questions,
  },
});

const RESULT: AiQuizResult = { requestId: REQUEST, items: [], imports: [], skipped: 1 };

/** The review of the generated questions inside the quiz, with llm-service replaced by stubs. */
describe('AiDraftReviewComponent', () => {
  let fixture: ComponentFixture<AiDraftReviewComponent>;
  let reviewQuestion: Mock<QuestionGeneratorService['reviewQuestion']>;
  let regenerateQuestion: Mock<QuestionGeneratorService['regenerateQuestion']>;
  let fetchDraft: Mock<QuestionGeneratorService['fetchDraft']>;
  let addApproved: Mock<AiQuizService['addApproved']>;
  let adding: Subject<AiQuizResult>;
  const added = vi.fn();
  const dismissed = vi.fn();

  beforeEach(() => {
    added.mockReset();
    dismissed.mockReset();
    adding = new Subject<AiQuizResult>();
    reviewQuestion = vi.fn<QuestionGeneratorService['reviewQuestion']>(
      (_cohort, _request, questionId, status) =>
        of({ ...question(Number(questionId.slice(2))), reviewStatus: status }),
    );
    regenerateQuestion = vi.fn<QuestionGeneratorService['regenerateQuestion']>();
    fetchDraft = vi.fn<QuestionGeneratorService['fetchDraft']>();
    addApproved = vi.fn<AiQuizService['addApproved']>(() => adding);
    TestBed.configureTestingModule({
      imports: [AiDraftReviewComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: QuestionGeneratorService,
          useValue: { reviewQuestion, regenerateQuestion, fetchDraft, editQuestion: vi.fn() },
        },
        { provide: AiQuizService, useValue: { addApproved } },
      ],
    });
    fixture = TestBed.createComponent(AiDraftReviewComponent);
    fixture.componentRef.setInput('cohortId', COHORT);
    fixture.componentRef.setInput('startAt', 3);
    fixture.componentInstance.added.subscribe(added);
    fixture.componentInstance.dismissed.subscribe(dismissed);
  });

  const show = (questions: DraftQuestion[]): void => {
    fixture.componentRef.setInput('draft', draftOf(questions));
    fixture.detectChanges();
  };
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const cards = (): DraftQuestionCardComponent[] =>
    fixture.debugElement
      .queryAll(By.directive(DraftQuestionCardComponent))
      .map(card => card.componentInstance as DraftQuestionCardComponent);
  const button = (label: string): HTMLButtonElement | undefined =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === label,
    );

  const rows = (): HTMLElement[] =>
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
        'li[app-quiz-question-row]',
      ),
    );

  it('shows every generated question as a row of the quiz list, numbered after the quiz questions', () => {
    show([question(1), question(2)]);

    expect(text()).toContain('Preguntas generadas con IA');
    expect(text()).toContain('2 por revisar · 0 aprobadas');
    expect(rows().map(row => row.querySelector('.question-number')?.textContent?.trim())).toEqual([
      '4',
      '5',
    ]);
    expect(rows()[0].textContent).toContain('¿Pregunta 1?');
    expect(rows()[0].textContent).toContain('IA · sin revisar');
    // The card of the generator only opens on demand: the list stays as compact as the quiz.
    expect(cards()).toEqual([]);
  });

  it('follows the view the quiz list uses: compact cards in a grid, the open card across it', () => {
    show([question(1), question(2)]);
    const list = (fixture.nativeElement as HTMLElement).querySelector('.ai-review-list');

    expect(list?.classList.contains('is-grid')).toBe(false);
    expect(rows().some(row => row.classList.contains('is-compact'))).toBe(false);

    fixture.componentRef.setInput('view', 'cards');
    fixture.detectChanges();

    expect(list?.classList.contains('is-grid')).toBe(true);
    expect(rows().every(row => row.classList.contains('is-compact'))).toBe(true);
  });

  it('adds nothing until the professor approves a question', () => {
    show([question(1), question(2)]);

    expect(button('Agregar 0 al cuestionario')?.disabled).toBe(true);
  });

  it('approves a question from its row in llm-service and keeps the draft up to date (E6)', () => {
    show([question(1), question(2)]);

    button('Aprobar')!.click();
    fixture.detectChanges();

    expect(reviewQuestion).toHaveBeenCalledWith(
      COHORT,
      REQUEST,
      'q-1',
      'APPROVED',
      expect.anything(),
    );
    expect(fixture.componentInstance.draft().draft.questions[0].reviewStatus).toBe('APPROVED');
    expect(rows()[0].textContent).toContain('IA · aprobada');
    expect(text()).toContain('1 por revisar · 1 aprobadas');
    expect(button('Agregar 1 al cuestionario')?.disabled).toBe(false);
  });

  it('discards a question from its row, which leaves the list (E6)', () => {
    show([question(1), question(2)]);

    button('Descartar')!.click();
    fixture.detectChanges();

    expect(reviewQuestion).toHaveBeenCalledWith(
      COHORT,
      REQUEST,
      'q-1',
      'DISCARDED',
      expect.anything(),
    );
    expect(rows().map(row => row.textContent)).toEqual([expect.stringContaining('¿Pregunta 2?')]);
    expect(rows()[0].querySelector('.question-number')?.textContent?.trim()).toBe('4');
  });

  it('opens the card of the generator in a side drawer, to edit or regenerate it (E5, E7)', () => {
    regenerateQuestion.mockReturnValue(of({ ...question(2), statement: '¿Otra pregunta?' }));
    show([question(1), question(2)]);

    const view = rows()[1].querySelector<HTMLButtonElement>(
      '[aria-label="Ver la pregunta 5 generada con IA"] button',
    )!;
    view.click();
    fixture.detectChanges();
    // Beside the list, not inside it: the rows keep their place.
    const drawer = (fixture.nativeElement as HTMLElement).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Pregunta 5 generada con IA');
    expect(drawer?.contains(rows()[1])).toBe(false);
    expect(cards().map(card => card.question().id)).toEqual(['q-2']);
    expect(cards()[0].editable()).toBe(true);

    cards()[0].action.emit({ kind: 'regenerate' });
    fixture.detectChanges();
    expect(regenerateQuestion).toHaveBeenCalledWith(COHORT, REQUEST, 'q-2');
    expect(rows()[1].textContent).toContain('¿Otra pregunta?');

    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('generic-drawer button[aria-label="Cerrar"]')!
      .click();
    fixture.detectChanges();
    expect(cards()).toEqual([]);
  });

  describe('moving between the generated questions inside the drawer', () => {
    const openRow = (index: number): void => {
      rows()[index].querySelector<HTMLButtonElement>('[aria-haspopup="dialog"] button')!.click();
      fixture.detectChanges();
    };
    const drawerText = (): string =>
      (fixture.nativeElement as HTMLElement).querySelector('generic-drawer')?.textContent ?? '';
    const nav = (label: string): HTMLButtonElement =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          'generic-drawer .ai-nav button',
        ),
      ).find(candidate => candidate.textContent?.includes(label))!;

    it('goes to the next and the previous question without closing it, saying where it is', () => {
      show([question(1), question(2), question(3)]);
      openRow(1);

      expect(drawerText()).toContain('2 de 3');
      nav('Siguiente').click();
      fixture.detectChanges();

      expect(cards().map(card => card.question().id)).toEqual(['q-3']);
      expect(drawerText()).toContain('Pregunta 6 generada con IA');
      expect(drawerText()).toContain('3 de 3');
      expect(nav('Siguiente').disabled).toBe(true);

      nav('Anterior').click();
      nav('Anterior').click();
      fixture.detectChanges();

      expect(cards().map(card => card.question().id)).toEqual(['q-1']);
      expect(nav('Anterior').disabled).toBe(true);
    });

    it('moves on to the next question once the open one is discarded', () => {
      show([question(1), question(2), question(3)]);
      openRow(1);

      cards()[0].action.emit({ kind: 'review', status: 'DISCARDED' });
      fixture.detectChanges();

      expect(cards().map(card => card.question().id)).toEqual(['q-3']);
      expect(drawerText()).toContain('2 de 2');
    });

    it('closes when the last question left is discarded', () => {
      show([question(1)]);
      openRow(0);

      cards()[0].action.emit({ kind: 'review', status: 'DISCARDED' });
      fixture.detectChanges();

      expect(cards()).toEqual([]);
    });
  });

  describe('a regeneration cut by the gateway (504)', () => {
    const regenerateSecond = (): void => {
      regenerateQuestion.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 504 })));
      show([question(1), question(2)]);
      rows()[1]
        .querySelector<HTMLButtonElement>(
          '[aria-label="Ver la pregunta 5 generada con IA"] button',
        )!
        .click();
      fixture.detectChanges();
      cards()[0].action.emit({ kind: 'regenerate' });
      fixture.detectChanges();
    };

    it('reads the draft again, since llm-service may have finished it', () => {
      fetchDraft.mockImplementation(() =>
        of({
          ...fixture.componentInstance.draft().draft,
          questions: [question(1), { ...question(2), statement: '¿Regenerada igual?' }],
        }),
      );
      regenerateSecond();

      expect(fetchDraft).toHaveBeenCalledWith(COHORT, REQUEST);
      expect(rows()[1].textContent).toContain('¿Regenerada igual?');
      expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
    });

    it('keeps the draft as it was when reading it again fails too, and still says what happened', () => {
      fetchDraft.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
      regenerateSecond();

      expect(fetchDraft).toHaveBeenCalled();
      expect(rows()[1].textContent).toContain('¿Pregunta 2?');
      expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
    });
  });

  it('says when an action failed and leaves the question as it was', () => {
    reviewQuestion.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 503, statusText: 'Unavailable' })),
    );
    show([question(1)]);

    button('Aprobar')!.click();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
    expect(fixture.componentInstance.draft().draft.questions[0].reviewStatus).toBe('PENDING');
  });

  it('adds the approved questions to the quiz through the bank, saying how it goes (CA2)', () => {
    show([question(1, 'APPROVED'), question(2)]);

    button('Agregar 1 al cuestionario')!.click();
    fixture.detectChanges();

    expect(addApproved).toHaveBeenCalledWith(COHORT, REQUEST, expect.any(Function));
    expect(text()).toContain('Agregando las preguntas');
    expect(button('Agregar 1 al cuestionario')?.disabled).toBe(true);

    adding.next(RESULT);
    fixture.detectChanges();
    expect(added).toHaveBeenCalledWith(RESULT);
  });

  it('locks the review while adding, so the draft is not changed or closed halfway', () => {
    show([question(1, 'APPROVED'), question(2)]);

    button('Agregar 1 al cuestionario')!.click();
    fixture.detectChanges();

    expect(button('Cerrar sin agregar')?.disabled).toBe(true);
    expect(button('Aprobar')?.disabled).toBe(true);
    expect(button('Descartar')?.disabled).toBe(true);

    adding.error(new AiQuizError('importAll', REQUEST));
    fixture.detectChanges();
    // A failed add gives the review back.
    expect(button('Cerrar sin agregar')?.disabled).toBe(false);
    expect(button('Aprobar')?.disabled).toBe(false);
  });

  it('says why the questions could not be added, and lets the professor try again', () => {
    show([question(1, 'APPROVED')]);

    button('Agregar 1 al cuestionario')!.click();
    adding.error(new AiQuizError('importAll', REQUEST));
    fixture.detectChanges();

    expect(text()).toContain('No se pudieron agregar las preguntas');
    expect(added).not.toHaveBeenCalled();
    expect(button('Agregar 1 al cuestionario')?.disabled).toBe(false);
  });

  it('closes without adding anything: the request stays in the generator', () => {
    show([question(1)]);

    button('Cerrar sin agregar')!.click();

    expect(dismissed).toHaveBeenCalled();
    expect(addApproved).not.toHaveBeenCalled();
  });

  describe('as the picker of the «Agregar preguntas» panel (Figma 2.11f)', () => {
    beforeEach(() => fixture.componentRef.setInput('layout', 'picker'));

    it('lists the drafts with a check, the «Borrador» tag and the pencil, without the list review', () => {
      fixture.componentRef.setInput('picked', new Set(['q-1']));
      show([question(1), question(2)]);

      const checks = fixture.debugElement.queryAll(By.css('generic-checkbox'));
      expect(text()).toContain('Borradores (2)');
      expect(text()).toContain('Borrador');
      expect(checks.length).toBe(2);
      expect(rows()).toEqual([]);
      expect(button('Aprobar')).toBeUndefined();
    });

    it('approves the ticked drafts, leaves the rest pending and adds the approved ones', () => {
      fixture.componentRef.setInput('picked', new Set(['q-1']));
      show([question(1), question(2, 'APPROVED'), question(3)]);

      fixture.componentInstance.addPicked();

      expect(reviewQuestion.mock.calls.map(call => [call[2], call[3]])).toEqual([
        ['q-1', 'APPROVED'],
        ['q-2', 'PENDING'],
      ]);
      expect(addApproved).toHaveBeenCalledTimes(1);
      expect(fixture.componentInstance.adding()).toBe(true);
      adding.next(RESULT);
      expect(added).toHaveBeenCalledWith(RESULT);
      expect(fixture.componentInstance.adding()).toBe(false);
    });
  });
});
