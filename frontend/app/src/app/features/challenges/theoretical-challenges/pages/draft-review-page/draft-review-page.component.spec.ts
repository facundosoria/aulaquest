import { HttpErrorResponse } from '@angular/common/http';
import { SKIP_ERROR_TOAST, type RequestOptions } from '../../../../../core/http';
import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { ApiError } from '../../../../../core/models/problem-details.model';

import { GenericButton, GenericViewToggle } from '@2026-p4-fe/ui';

import { DraftQuestion, DraftView } from '../../data-access/question-generator.models';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';
import { QuestionImportService } from '../../data-access/question-import';
import { DraftQuestionCardComponent } from '../../ui/draft-question-card/draft-question-card.component';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { DraftCategoryMenuComponent } from '../../ui/draft-category-menu/draft-category-menu.component';
import {
  DRAFT_REVIEW_VIEW_KEY,
  DraftReviewPageComponent,
  filterQuestions,
} from './draft-review-page.component';

interface FakeDraftResource {
  value: WritableSignal<DraftView | undefined>;
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
  hasValue: () => boolean;
  reload: Mock;
}

const question = (overrides: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id: 'q-1',
  position: 1,
  type: 'TRUE_FALSE',
  difficulty: 'EASY',
  statement: 'Una pila sigue la política LIFO.',
  correctAnswer: true,
  reviewStatus: 'PENDING',
  regenerationsUsed: 0,
  regenerationsLeft: 3,
  ...overrides,
});

const draftOf = (questions: DraftQuestion[], overrides: Partial<DraftView> = {}): DraftView => ({
  generationRequestId: 'req-1',
  version: 1,
  status: 'IN_REVIEW',
  counts: {
    pending: questions.filter(item => item.reviewStatus === 'PENDING').length,
    approved: questions.filter(item => item.reviewStatus === 'APPROVED').length,
    discarded: questions.filter(item => item.reviewStatus === 'DISCARDED').length,
  },
  questions,
  ...overrides,
});

/** What the page gets in the app: `authInterceptor` wraps every problem+json in an `ApiError`. */
const apiError = (status: number, body: object): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      detail: '',
      instance: '',
      requestId: '',
      status,
      ...body,
    },
    null,
  );

const conflict = (body: object): HttpErrorResponse =>
  new HttpErrorResponse({ status: 409, error: body });

/** The filters of the list, each with its count; the first one is all the questions. */
const filterCounts = (fixture: ComponentFixture<DraftReviewPageComponent>): string[] =>
  [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-segmented button')]
    .slice(1)
    .map(option => option.textContent?.trim().replace(/\s+/g, ' ') ?? '');

/** On the last step the list is folded: this opens it, when it is closed. */
const openReview = (fixture: ComponentFixture<DraftReviewPageComponent>): void => {
  [...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-button')]
    .find(button => button.textContent?.includes('Ver todas en la revisión'))
    ?.dispatchEvent(new Event('click'));
  fixture.detectChanges();
};

const categoryService = {
  useCourse: vi.fn(),
  categories: {
    hasValue: (): boolean => true,
    value: (): { id: number; name: string; itemCount: number; parentId: null }[] => [
      { id: 1, name: 'Angular', itemCount: 2, parentId: null },
      { id: 2, name: 'Scrum', itemCount: 0, parentId: null },
    ],
    isLoading: (): boolean => false,
    error: (): undefined => undefined,
  },
  create: vi.fn(),
  reload: vi.fn(),
};

describe('filterQuestions', () => {
  it('keeps the questions of the filter in position order', () => {
    const questions = [
      question({ id: 'b', position: 2, reviewStatus: 'APPROVED' }),
      question({ id: 'a', position: 1 }),
    ];

    expect(filterQuestions(questions, 'ALL').map(item => item.id)).toEqual(['a', 'b']);
    expect(filterQuestions(questions, 'APPROVED').map(item => item.id)).toEqual(['b']);
  });
});

describe('DraftReviewPageComponent (HU86, HU87)', () => {
  let resource: FakeDraftResource;
  let generator: Record<string, Mock>;
  let importItem: Mock;
  let cohort: WritableSignal<{ id: string; aiEnabled?: boolean; courseBaseName?: string } | null>;
  let cohortLoading: WritableSignal<boolean>;
  let cohortError: WritableSignal<string | null>;
  let cohortReload: Mock;

  beforeEach(() => {
    cohortReload = vi.fn();
    const value = signal<DraftView | undefined>(undefined);
    resource = {
      value,
      isLoading: signal(false),
      error: signal<unknown>(undefined),
      hasValue: (): boolean => value() !== undefined,
      reload: vi.fn(),
    };
    generator = {
      reviewQuestion: vi.fn(),
      editQuestion: vi.fn(),
      regenerateQuestion: vi.fn(),
      approveDraft: vi.fn(),
      openDraftVersion: vi.fn(),
    };
    importItem = vi.fn();
    // The course of the request, with AI: the correction of the open questions depends on it.
    cohort = signal<{ id: string; aiEnabled?: boolean; courseBaseName?: string } | null>({
      id: 'cohort-1',
      aiEnabled: true,
    });
    cohortLoading = signal(false);
    cohortError = signal<string | null>(null);
    TestBed.configureTestingModule({
      imports: [DraftReviewPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: QuestionGeneratorService,
          useValue: { ...generator, draftResource: (): FakeDraftResource => resource },
        },
        { provide: QuestionImportService, useValue: { importItem } },
        { provide: ItemCategoryService, useValue: categoryService },
        {
          provide: CohortContextFacade,
          useValue: { cohort, isLoading: cohortLoading, error: cohortError, reload: cohortReload },
        },
      ],
    });
  });

  const render = (draft: DraftView): ComponentFixture<DraftReviewPageComponent> => {
    resource.value.set(draft);
    const fixture = TestBed.createComponent(DraftReviewPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.componentRef.setInput('requestId', 'req-1');
    fixture.detectChanges();
    return fixture;
  };

  const text = (fixture: ComponentFixture<DraftReviewPageComponent>): string =>
    (fixture.nativeElement as HTMLElement).textContent ?? '';

  const click = (fixture: ComponentFixture<DraftReviewPageComponent>, label: string): void => {
    const element = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(candidate =>
        (candidate.nativeElement as HTMLElement).textContent?.trim().startsWith(label),
      );
    if (!element) {
      throw new Error(`No button "${label}"`);
    }
    (element.nativeElement as HTMLElement).dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };

  const dialog = (fixture: ComponentFixture<DraftReviewPageComponent>): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('[role="alertdialog"]');

  /** Presses a button of the open confirmation. */
  const answer = (fixture: ComponentFixture<DraftReviewPageComponent>, label: string): void => {
    const button = Array.from(dialog(fixture)?.querySelectorAll('button') ?? []).find(
      candidate => candidate.textContent?.trim() === label,
    );
    if (!button) {
      throw new Error(`No confirmation button "${label}"`);
    }
    button.click();
    fixture.detectChanges();
  };

  const cards = (
    fixture: ComponentFixture<DraftReviewPageComponent>,
  ): DraftQuestionCardComponent[] =>
    fixture.debugElement
      .queryAll(By.directive(DraftQuestionCardComponent))
      .map(element => element.componentInstance as DraftQuestionCardComponent);

  it('CA1 - shows every question with the counts by review state', () => {
    const fixture = render(
      draftOf([question(), question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' })]),
    );

    expect(cards(fixture)).toHaveLength(2);
    expect(filterCounts(fixture)).toEqual(['Pendientes 1', 'Aprobadas 0', 'Descartadas 1']);
  });

  it('HU92 - filters the questions with a segmented control that says how many each one has', () => {
    const fixture = render(
      draftOf([question(), question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' })]),
    );
    const host = fixture.nativeElement as HTMLElement;
    const options = (): HTMLButtonElement[] => [
      ...host.querySelectorAll<HTMLButtonElement>('generic-segmented button'),
    ];

    expect(options().map(option => option.textContent?.trim().replace(/\s+/g, ' '))).toEqual([
      'Todas 2',
      'Pendientes 1',
      'Aprobadas 0',
      'Descartadas 1',
    ]);
    expect(host.querySelector('generic-segmented [role="group"]')?.getAttribute('aria-label')).toBe(
      'Filtrar preguntas',
    );
    expect(host.querySelector('[role="tab"]')).toBeNull();

    options()[3].click();
    fixture.detectChanges();

    expect(cards(fixture).map(card => card.question().id)).toEqual(['q-2']);
    expect(options()[3].getAttribute('aria-pressed')).toBe('true');
  });

  describe('the step of adding to the bank (HU92)', () => {
    const approvedDraft = (): DraftView =>
      draftOf(
        [
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
          question({ id: 'q-3', position: 3, reviewStatus: 'DISCARDED' }),
        ],
        { status: 'APPROVED' },
      );

    it('says how many go in, by type, and that the bank does not keep the difficulty', () => {
      const fixture = render(approvedDraft());
      const chips = (fixture.nativeElement as HTMLElement).querySelectorAll(
        '.type-chips generic-badge',
      );

      expect(text(fixture)).toContain('Se añadirán 2 preguntas al banco del curso');
      expect([...chips].map(chip => chip.textContent?.trim())).toEqual(['2 Verdadero o falso']);
    });

    it('names the course once the page has it', () => {
      cohort.set({ id: 'cohort-1', courseBaseName: 'Bases de datos' });
      const fixture = render(approvedDraft());

      expect(text(fixture)).toContain('Se añadirán 2 preguntas a Bases de datos');
      expect(text(fixture).split('Bases de datos')).toHaveLength(2);
    });

    it('H-50 - numbers the questions to add from 1, whatever their position in the draft', () => {
      const fixture = render(
        draftOf(
          [
            question({ reviewStatus: 'DISCARDED' }),
            question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
            question({ id: 'q-3', position: 3, reviewStatus: 'APPROVED' }),
          ],
          { status: 'APPROVED' },
        ),
      );
      const numbers = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll('.preview-statement strong'),
      ].map(number => number.textContent?.trim());

      expect(numbers).toEqual(['1.', '2.']);
    });

    it('leaves only the success once every question went in', () => {
      importItem.mockReturnValue(of({ item: { itemId: 10 }, created: true }));
      const fixture = render(approvedDraft());

      click(fixture, 'Añadir');
      answer(fixture, 'Añadir 2');

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.add-to-bank')).toBeNull();
      expect(text(fixture)).toContain('2 preguntas ya están en el banco');
      expect(text(fixture)).toContain('Ir al banco de preguntas');
      expect(text(fixture)).toContain('Realizar otra solicitud');
    });
  });

  it('HU92 - says one question in singular on the card and on its confirmation', () => {
    const fixture = render(
      draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
    );

    expect(text(fixture)).toContain('Se añadirá 1 pregunta al banco del curso');

    click(fixture, 'Añadir 1 pregunta al banco');

    expect(dialog(fixture)?.textContent).toContain('¿Añadir 1 pregunta al banco?');
  });

  it('HU92 - closes the review after the questions, saying why it cannot be approved yet', () => {
    const fixture = render(draftOf([question()]));
    const host = fixture.nativeElement as HTMLElement;
    const closing = host.querySelector('.approve-set');
    const lastQuestion = host.querySelector('.question-list');

    expect(closing?.textContent).toContain('Aprobar el conjunto y continuar');
    expect(closing?.textContent).toContain('añadir las preguntas aprobadas al banco');
    expect(
      lastQuestion!.compareDocumentPosition(closing!) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('HU92 - drops the explanation once the set can be approved', () => {
    const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));

    expect((fixture.nativeElement as HTMLElement).querySelector('.approve-set .hint')).toBeNull();
  });

  describe('the way to the last step', () => {
    const closingButton = (fixture: ComponentFixture<DraftReviewPageComponent>): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.approve-set button')!;

    it('goes down to «Aprobar el conjunto» and focuses it when the last question is approved', async () => {
      const fixture = render(draftOf([question({ reviewStatus: 'PENDING' })]));
      const scrollSpy = vi.fn();
      (fixture.nativeElement as HTMLElement).querySelector('.approve-set')!.scrollIntoView =
        scrollSpy;

      resource.value.set(draftOf([question({ reviewStatus: 'APPROVED' })]));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(scrollSpy).toHaveBeenCalledOnce();
      expect(document.activeElement).toBe(closingButton(fixture));
    });

    it('does not move the page when a review that is already complete is opened', async () => {
      const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));
      const scrollSpy = vi.fn();
      (fixture.nativeElement as HTMLElement).querySelector('.approve-set')!.scrollIntoView =
        scrollSpy;
      await fixture.whenStable();

      expect(scrollSpy).not.toHaveBeenCalled();
    });
  });

  it('HU92 - says the version in review in a badge beside the title', () => {
    const fixture = render(draftOf([question()]));

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.header generic-badge')?.textContent,
    ).toContain('Versión 1 · En revisión');
  });

  it('HU92 - says how many questions the filter leaves', () => {
    const fixture = render(
      draftOf([question(), question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' })]),
    );

    expect(text(fixture)).toContain('Mostrando 2 de 2 preguntas');
  });

  it('HU92 - the last step shows a sample of what it adds and folds the review', () => {
    const fixture = render(
      draftOf(
        [1, 2, 3, 4, 5].map(position =>
          question({
            id: `q-${position}`,
            position,
            statement: `Enunciado ${position}`,
            reviewStatus: 'APPROVED',
          }),
        ),
        { status: 'APPROVED' },
      ),
    );
    const host = fixture.nativeElement as HTMLElement;

    expect(text(fixture)).toContain('Añadir las preguntas al banco');
    expect(host.querySelectorAll('.preview-statement')).toHaveLength(5);
    expect(cards(fixture)).toHaveLength(0);

    openReview(fixture);

    expect(cards(fixture)).toHaveLength(5);
  });

  it('HU92 - has no closing of the review once the version is approved', () => {
    const fixture = render(
      draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
    );

    expect((fixture.nativeElement as HTMLElement).querySelector('.approve-set')).toBeNull();
  });

  it('HU92 - hides "Aprobar todas las pendientes" when no pending question can be approved', () => {
    const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));

    expect(text(fixture)).not.toContain('Aprobar todas las pendientes');
  });

  it('CA2 - editing an approved question sends it back to pending and updates the counts', () => {
    const approved = question({ reviewStatus: 'APPROVED' });
    generator['editQuestion'].mockReturnValue(
      of({ ...approved, reviewStatus: 'PENDING', edited: true }),
    );
    const fixture = render(draftOf([approved]));

    cards(fixture)[0]?.action.emit({
      kind: 'edit',
      edit: { statement: 'Una pila sigue LIFO, ¿verdadero?', correctAnswer: true },
    });
    fixture.detectChanges();

    expect(generator['editQuestion']).toHaveBeenCalledWith('cohort-1', 'req-1', 'q-1', {
      statement: 'Una pila sigue LIFO, ¿verdadero?',
      correctAnswer: true,
    });
    expect(filterCounts(fixture)).toEqual(['Pendientes 1', 'Aprobadas 0', 'Descartadas 0']);
  });

  it('CA3 - reports regeneration_limit_reached without changing the question', () => {
    generator['regenerateQuestion'].mockReturnValue(
      throwError(() => conflict({ error: 'regeneration_limit_reached', limit: 3 })),
    );
    const fixture = render(draftOf([question()]));

    cards(fixture)[0]?.action.emit({ kind: 'regenerate' });
    fixture.detectChanges();
    answer(fixture, 'Regenerar');

    expect(text(fixture)).toContain('ya se regeneró 3 veces');
    expect(cards(fixture)[0]?.question().regenerationsLeft).toBe(3);
  });

  it('HU92 - a regeneration in a course without AI says so, behind authInterceptor', () => {
    generator['regenerateQuestion'].mockReturnValue(
      throwError(() => apiError(409, { error: 'ai_disabled', code: 'AI_DISABLED' })),
    );
    const fixture = render(draftOf([question()]));

    cards(fixture)[0]?.action.emit({ kind: 'regenerate' });
    fixture.detectChanges();
    answer(fixture, 'Regenerar');

    expect(text(fixture)).toContain('no usa IA');
    expect(text(fixture)).not.toContain('cambió');
  });

  it('reads the draft again when the gateway cuts a regeneration (504)', () => {
    generator['regenerateQuestion'].mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 504 })),
    );
    const fixture = render(draftOf([question()]));

    cards(fixture)[0]?.action.emit({ kind: 'regenerate' });
    fixture.detectChanges();
    answer(fixture, 'Regenerar');

    expect(resource.reload).toHaveBeenCalled();
  });

  it('H-54 - asks before regenerating one question, and says how many attempts stay after it', () => {
    generator['regenerateQuestion'].mockReturnValue(of(question({ regenerationsLeft: 2 })));
    const fixture = render(draftOf([question()]));

    cards(fixture)[0]?.action.emit({ kind: 'regenerate' });
    fixture.detectChanges();

    expect(dialog(fixture)?.textContent).toContain('¿Regenerar la pregunta 1?');
    expect(dialog(fixture)?.textContent).toContain('después te quedan 2 de 3');
    expect(generator['regenerateQuestion']).not.toHaveBeenCalled();

    answer(fixture, 'Regenerar');

    expect(generator['regenerateQuestion']).toHaveBeenCalledWith('cohort-1', 'req-1', 'q-1');
  });

  it('H-54 - cancelling the confirmation spends no attempt', () => {
    const fixture = render(draftOf([question()]));

    cards(fixture)[0]?.action.emit({ kind: 'regenerate' });
    fixture.detectChanges();
    answer(fixture, 'Cancelar');

    expect(generator['regenerateQuestion']).not.toHaveBeenCalled();
  });

  it('H-55 - a batch makes busy only the questions it replaces, not the others', () => {
    const pending = new Subject<DraftQuestion>();
    generator['regenerateQuestion'].mockReturnValue(pending);
    const fixture = render(draftOf([question(), question({ id: 'q-2', position: 2 })]));
    click(fixture, 'Seleccionar varias');
    cards(fixture)[0]?.selected.set(true);
    fixture.detectChanges();

    click(fixture, 'Regenerar seleccionadas (1)');
    answer(fixture, 'Regenerar');

    expect(cards(fixture).map(card => card.busy())).toEqual([true, false]);
  });

  it('H-55 - a batch does not keep the notice of an earlier regeneration', () => {
    generator['regenerateQuestion'].mockReturnValueOnce(
      of(question({ id: 'q-2', position: 2, statement: 'Nueva' })),
    );
    const fixture = render(draftOf([question(), question({ id: 'q-2', position: 2 })]));
    cards(fixture)[1]?.action.emit({ kind: 'regenerate' });
    fixture.detectChanges();
    answer(fixture, 'Regenerar');
    expect(text(fixture)).toContain('Pregunta 2 regenerada.');

    generator['regenerateQuestion'].mockReturnValue(new Subject<DraftQuestion>());
    click(fixture, 'Seleccionar varias');
    cards(fixture)[0]?.selected.set(true);
    fixture.detectChanges();
    click(fixture, 'Regenerar seleccionadas (1)');
    answer(fixture, 'Regenerar');

    expect(text(fixture)).not.toContain('Pregunta 2 regenerada.');
  });

  it('CA4 - approving the set with pending questions highlights them and does not approve', () => {
    generator['approveDraft'].mockReturnValue(
      throwError(() => conflict({ error: 'pending_questions', pendingQuestionIds: ['q-2'] })),
    );
    const fixture = render(
      draftOf([
        question({ reviewStatus: 'APPROVED' }),
        question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' }),
      ]),
    );

    click(fixture, 'Aprobar el conjunto');
    answer(fixture, 'Aprobar la versión');

    expect(text(fixture)).toContain('no puede quedar ninguna pregunta pendiente');
    expect(
      cards(fixture)
        .find(card => card.question().id === 'q-2')
        ?.highlighted(),
    ).toBe(true);
    expect(text(fixture)).toContain('En revisión');
  });

  it('CA5 - with retired sources, the professor can confirm and approve anyway', () => {
    generator['approveDraft']
      .mockReturnValueOnce(
        throwError(() => conflict({ error: 'retired_sources', affectedQuestionIds: ['q-1'] })),
      )
      .mockReturnValueOnce(
        of(draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' })),
      );
    const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));

    click(fixture, 'Aprobar el conjunto');
    answer(fixture, 'Aprobar la versión');
    expect(cards(fixture)[0]?.highlighted()).toBe(true);
    click(fixture, 'Aprobar igual');
    expect(generator['approveDraft']).toHaveBeenCalledTimes(1);
    expect(dialog(fixture)?.textContent).toContain('material retirado');
    answer(fixture, 'Aprobar igual');

    const [cohortId, requestId, approval, options] = generator['approveDraft'].mock.lastCall as [
      string,
      string,
      unknown,
      RequestOptions,
    ];
    expect([cohortId, requestId, approval]).toEqual([
      'cohort-1',
      'req-1',
      { acknowledgeRetiredSources: true },
    ]);
    // The page says a failed approval itself: no global toast.
    expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(text(fixture)).toContain('Aprobada');
  });

  it('approves every pending question that can be approved', () => {
    generator['reviewQuestion'].mockImplementation((_c: string, _r: string, id: string) =>
      of(question({ id, position: id === 'q-1' ? 1 : 2, reviewStatus: 'APPROVED' })),
    );
    const fixture = render(
      draftOf([
        question(),
        question({ id: 'q-2', position: 2 }),
        question({ id: 'q-3', position: 3, generationFailed: true }),
      ]),
    );

    click(fixture, 'Aprobar todas las pendientes');
    expect(dialog(fixture)?.textContent).toContain('¿Aprobar 2 preguntas pendientes?');
    answer(fixture, 'Aprobar 2');

    expect(generator['reviewQuestion']).toHaveBeenCalledTimes(2);
    expect(filterCounts(fixture)).toEqual(['Pendientes 1', 'Aprobadas 2', 'Descartadas 0']);
  });

  it('CA6 - an approved version is read-only and offers a new version', () => {
    generator['openDraftVersion'].mockReturnValue(
      of(draftOf([question({ reviewStatus: 'APPROVED' })], { version: 2 })),
    );
    const fixture = render(
      draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
    );

    openReview(fixture);
    expect(cards(fixture)[0]?.editable()).toBe(false);
    click(fixture, 'Abrir una versión nueva');

    expect(text(fixture)).toContain('Versión 2');
    expect(cards(fixture)[0]?.editable()).toBe(true);
  });

  it('HU87 CA5 - a draft in review cannot be imported', () => {
    const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));

    expect(text(fixture)).not.toMatch(/preguntas? al banco/);
  });

  it('HU87 CA1, CA4, CA6 - imports only the approved questions and summarizes the result', () => {
    importItem
      .mockReturnValueOnce(of({ item: { itemId: 10 }, created: true }))
      .mockReturnValueOnce(of({ item: { itemId: 11 }, created: false }))
      .mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 400,
              error: { message: 'statement: item.statement.too_long' },
            }),
        ),
      );
    const fixture = render(
      draftOf(
        [
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
          question({ id: 'q-3', position: 3, reviewStatus: 'APPROVED' }),
          question({ id: 'q-4', position: 4, reviewStatus: 'DISCARDED' }),
        ],
        { status: 'APPROVED' },
      ),
    );

    click(fixture, 'Añadir');
    expect(dialog(fixture)?.textContent).toContain('¿Añadir 3 preguntas al banco?');
    answer(fixture, 'Añadir 3');

    expect(importItem).toHaveBeenCalledTimes(3);
    const origins = importItem.mock.calls.map(call => (call[0] as { origin: unknown }).origin);
    expect(origins).toEqual([
      { generationRequestId: 'req-1', position: 1, courseCohortId: 'cohort-1' },
      { generationRequestId: 'req-1', position: 2, courseCohortId: 'cohort-1' },
      { generationRequestId: 'req-1', position: 3, courseCohortId: 'cohort-1' },
    ]);
    // HU111: the bank answers 400 course_mismatch when the query and the origin name other cohorts.
    expect(importItem.mock.calls.map(call => call[1] as unknown)).toEqual([
      'cohort-1',
      'cohort-1',
      'cohort-1',
    ]);
    expect(text(fixture)).toContain('1 creada en tu banco.');
    expect(text(fixture)).toContain('1 ya estaba en el banco.');
    expect(text(fixture)).toContain(
      'Pregunta 3: El banco rechazó la pregunta y no pudimos identificar el motivo. Revisá su contenido e intentá de nuevo.',
    );
  });

  it('HU120 - closes the summary of an import with failures with its X, and the focus goes to the top', () => {
    importItem.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    const fixture = render(
      draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
    );
    click(fixture, 'Añadir');
    answer(fixture, 'Añadir 1');
    expect(text(fixture)).toContain('Pregunta 1:');

    const close = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button[aria-label="Cerrar el resumen"]',
    );
    close?.click();
    fixture.detectChanges();

    expect(text(fixture)).not.toContain('Pregunta 1:');
    expect(document.activeElement).toBe(
      (fixture.nativeElement as HTMLElement).querySelector('header.header'),
    );
  });

  it('keeps the way to the bank after a clean import, with no X that would offer to add them again', () => {
    // Imported again: every question was already in the bank and nothing new was created.
    importItem.mockReturnValue(of({ item: { itemId: 10 }, created: false }));
    const fixture = render(
      draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
    );
    click(fixture, 'Añadir');
    answer(fixture, 'Añadir 1');

    const host = fixture.nativeElement as HTMLElement;
    expect(text(fixture)).toContain('Ir al banco de preguntas');
    expect(host.querySelector('button[aria-label="Cerrar el resumen"]')).toBeNull();
    expect(host.querySelector('.add-to-bank')).toBeNull();
  });

  it('HU87 CA2, CA3 - importing again only creates what was missing', () => {
    importItem
      .mockReturnValueOnce(of({ item: { itemId: 10 }, created: false }))
      .mockReturnValueOnce(of({ item: { itemId: 11 }, created: true }));
    const fixture = render(
      draftOf(
        [
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
        ],
        { status: 'APPROVED' },
      ),
    );

    click(fixture, 'Añadir');
    answer(fixture, 'Añadir 2');

    expect(text(fixture)).toContain('1 nueva · 1 existente, no duplicada');
  });

  describe('the categories of the questions on import', () => {
    const approvedDraft = (): DraftView =>
      draftOf(
        [
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
        ],
        { status: 'APPROVED' },
      );

    const importAll = (fixture: ComponentFixture<DraftReviewPageComponent>): void => {
      click(fixture, 'Añadir');
      answer(fixture, 'Añadir 2');
    };

    /** The menus of the card: the one for all first, then one per row. */
    const menus = (
      fixture: ComponentFixture<DraftReviewPageComponent>,
    ): DraftCategoryMenuComponent[] =>
      fixture.debugElement
        .queryAll(By.directive(DraftCategoryMenuComponent))
        .map(menu => menu.componentInstance as DraftCategoryMenuComponent);

    beforeEach(() => {
      importItem.mockReturnValue(of({ item: { itemId: 10 }, created: true }));
      categoryService.create.mockReset();
    });

    it('adds no explanations to the card', () => {
      const fixture = render(approvedDraft());
      const content = (fixture.nativeElement as HTMLElement).textContent;

      expect(content).not.toContain('no guarda la dificultad');
      expect(content).not.toContain('Elegí las categorías');
    });

    it('numbers each row like the menu that names it', () => {
      const fixture = render(approvedDraft());
      const rows = (fixture.nativeElement as HTMLElement).querySelectorAll('.preview-statement');

      expect(rows[1].querySelector('strong')?.textContent).toBe('2.');
    });

    it('offers one menu for all the questions and one in each row', () => {
      const fixture = render(approvedDraft());

      expect(menus(fixture).map(menu => menu.label())).toEqual([
        'Categorías para todas las preguntas',
        'Categorías de la pregunta 1',
        'Categorías de la pregunta 2',
      ]);
    });

    it('sends no category when none was chosen', () => {
      const fixture = render(approvedDraft());

      importAll(fixture);

      expect(importItem.mock.calls[0][0]).not.toHaveProperty('categoryIds');
    });

    it('sends what each row chose', () => {
      const fixture = render(approvedDraft());

      menus(fixture)[2].toggled.emit({ id: 2, checked: true });
      fixture.detectChanges();
      importAll(fixture);

      const requests = importItem.mock.calls.map(call => call[0] as object);
      expect(requests[0]).not.toHaveProperty('categoryIds');
      expect(requests[1]).toMatchObject({ categoryIds: [2] });
    });

    it('marks a category in every row from the menu for all', () => {
      const fixture = render(approvedDraft());

      menus(fixture)[0].toggled.emit({ id: 1, checked: true });
      fixture.detectChanges();

      expect(menus(fixture).map(menu => menu.selected())).toEqual([[1], [1], [1]]);
    });

    it('checks a category for all only while every row has it', () => {
      const fixture = render(approvedDraft());

      menus(fixture)[0].toggled.emit({ id: 1, checked: true });
      menus(fixture)[1].toggled.emit({ id: 1, checked: false });
      fixture.detectChanges();

      expect(menus(fixture).map(menu => menu.selected())).toEqual([[], [], [1]]);
    });

    it('takes a category out of every row from the menu for all', () => {
      const fixture = render(approvedDraft());

      menus(fixture)[1].toggled.emit({ id: 1, checked: true });
      menus(fixture)[0].toggled.emit({ id: 1, checked: false });
      fixture.detectChanges();

      expect(menus(fixture).map(menu => menu.selected())).toEqual([[], [], []]);
    });

    it('creates a category from a row and leaves it chosen in that row', () => {
      categoryService.create.mockReturnValue(
        of({ id: 3, name: 'Testing', itemCount: 0, parentId: null }),
      );
      const fixture = render(approvedDraft());

      menus(fixture)[1].create.emit('Testing');
      fixture.detectChanges();

      expect(categoryService.create).toHaveBeenCalledWith('Testing');
      expect(menus(fixture).map(menu => menu.selected())).toEqual([[], [3], []]);
      expect(menus(fixture)[1].newName()).toBe('');
    });

    it('creates a category from the menu for all and leaves it chosen in every row', () => {
      categoryService.create.mockReturnValue(
        of({ id: 3, name: 'Testing', itemCount: 0, parentId: null }),
      );
      const fixture = render(approvedDraft());

      menus(fixture)[0].create.emit('Testing');
      fixture.detectChanges();

      expect(
        menus(fixture)
          .slice(1)
          .map(menu => menu.selected()),
      ).toEqual([[3], [3]]);
    });

    it('says when the categories could not be added to a question already in the bank', () => {
      importItem.mockReturnValue(
        of({ item: { itemId: 10 }, created: false, categoriesApplied: false }),
      );
      const fixture = render(approvedDraft());

      importAll(fixture);

      expect((fixture.nativeElement as HTMLElement).textContent).toContain(
        'No se pudieron añadir las categorías a 2 preguntas que ya estaban en el banco',
      );
    });

    it('offers no categories while the version is still in review', () => {
      const fixture = render(draftOf([question()]));

      expect(menus(fixture)).toHaveLength(0);
    });
  });

  describe('AI correction of the open questions on import', () => {
    const openQuestion = (id: string, position: number): DraftQuestion =>
      question({
        id,
        position,
        type: 'OPEN_ANSWER',
        correctAnswer: undefined,
        expectedAnswer: 'Una estructura LIFO',
        reviewStatus: 'APPROVED',
      });

    const approvedDraft = (): DraftView =>
      draftOf(
        [
          openQuestion('q-1', 1),
          openQuestion('q-2', 2),
          question({ id: 'q-3', position: 3, reviewStatus: 'APPROVED' }),
        ],
        { status: 'APPROVED' },
      );

    const importAll = (fixture: ComponentFixture<DraftReviewPageComponent>): void => {
      click(fixture, 'Añadir');
      answer(fixture, 'Añadir 3');
    };

    it('offers no switch: the AI correction comes from the course', () => {
      const fixture = render(approvedDraft());
      openReview(fixture);

      expect((fixture.nativeElement as HTMLElement).querySelector('generic-switch')).toBeNull();
    });

    it('imports the open questions asking the AI correction and no other type', () => {
      importItem.mockReturnValue(of({ item: { itemId: 10 }, created: true }));
      const fixture = render(approvedDraft());

      importAll(fixture);

      const requests = importItem.mock.calls.map(call => call[0] as object);
      expect(requests[0]).toMatchObject({ type: 'OPEN_ANSWER', aiCorrection: true });
      expect(requests[1]).toMatchObject({ type: 'OPEN_ANSWER', aiCorrection: true });
      expect(requests[2]).not.toHaveProperty('aiCorrection');
    });

    it('imports the open questions with the AI correction off in a course without AI', () => {
      cohort.set({ id: 'cohort-1', aiEnabled: false });
      importItem.mockReturnValue(of({ item: { itemId: 10 }, created: true }));
      const fixture = render(approvedDraft());

      importAll(fixture);

      const requests = importItem.mock.calls.map(call => call[0] as object);
      expect(requests[0]).toMatchObject({ aiCorrection: false });
      expect(requests[1]).toMatchObject({ aiCorrection: false });
    });

    it('waits for the course before importing while it is read', () => {
      cohort.set(null);
      cohortLoading.set(true);
      const fixture = render(approvedDraft());

      const importButton = fixture.debugElement
        .queryAll(By.directive(GenericButton))
        .find(candidate =>
          (candidate.nativeElement as HTMLElement).textContent?.trim().startsWith('Añadir'),
        )?.componentInstance as GenericButton;
      expect(importButton.disabled()).toBe(true);
      expect(importItem).not.toHaveBeenCalled();
    });

    it.each([
      ['another course in context', { id: 'cohort-2', aiEnabled: true }],
      ['no course in context', null],
    ])('imports with the AI correction off with %s', (_label, context) => {
      cohort.set(context);
      importItem.mockReturnValue(of({ item: { itemId: 10 }, created: true }));
      const fixture = render(approvedDraft());

      importAll(fixture);

      const requests = importItem.mock.calls.map(call => call[0] as object);
      expect(requests[0]).toMatchObject({ aiCorrection: false });
    });

    it('says the AI is not confirmed and still imports the open questions by key terms', () => {
      cohort.set(null);
      cohortError.set('No se pudo cargar el curso');
      importItem.mockReturnValue(of({ item: { itemId: 10 }, created: true }));
      const fixture = render(approvedDraft());
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('[data-course-ai-unconfirmed]')?.textContent).toContain(
        'se importan igual y se corrigen por términos clave',
      );
      click(fixture, 'Reintentar');
      expect(cohortReload).toHaveBeenCalled();

      importAll(fixture);

      const requests = importItem.mock.calls.map(call => call[0] as object);
      expect(requests[0]).toMatchObject({ aiCorrection: false });
      expect(requests[1]).toMatchObject({ aiCorrection: false });
    });
  });

  describe('HU110 and HU111 on import', () => {
    const approvedDraft = (): DraftView =>
      draftOf(
        [
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
        ],
        { status: 'APPROVED' },
      );

    const bankLink = (
      fixture: ComponentFixture<DraftReviewPageComponent>,
    ): HTMLAnchorElement | undefined =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).find(link =>
        link.textContent?.includes('Ir al banco de preguntas'),
      );

    const importAll = (fixture: ComponentFixture<DraftReviewPageComponent>): void => {
      click(fixture, 'Añadir');
      answer(fixture, 'Añadir 2');
    };

    it('says which existing questions show in no course bank', () => {
      importItem
        .mockReturnValueOnce(of({ item: { itemId: 10 }, created: false, outsideCourse: true }))
        .mockReturnValueOnce(of({ item: { itemId: 11 }, created: false, outsideCourse: false }));
      const fixture = render(approvedDraft());

      importAll(fixture);

      expect(text(fixture)).toContain(
        '1 se importó antes de que el banco fuera por curso: no aparece en el banco de este curso.',
      );
    });

    it('offers the course bank once questions were created', () => {
      importItem
        .mockReturnValueOnce(of({ item: { itemId: 10 }, created: true }))
        .mockReturnValueOnce(of({ item: { itemId: 11 }, created: false, outsideCourse: false }));
      const fixture = render(approvedDraft());

      expect(bankLink(fixture)).toBeUndefined();
      importAll(fixture);

      expect(bankLink(fixture)?.getAttribute('href')).toBe('/courses/cohort-1/question-bank');
    });

    it('offers the bank also when nothing new was created: it is the way back after importing', () => {
      importItem.mockReturnValue(
        of({ item: { itemId: 10 }, created: false, outsideCourse: false }),
      );
      const fixture = render(approvedDraft());

      importAll(fixture);

      expect(bankLink(fixture)).toBeDefined();
    });
  });

  describe('reviewing several questions at once (HU120)', () => {
    const three = (): DraftQuestion[] => [
      question(),
      question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
      question({ id: 'q-3', position: 3, reviewStatus: 'DISCARDED' }),
    ];

    beforeEach(() => {
      generator['reviewQuestion'].mockImplementation(
        (_cohort: string, _request: string, id: string, status: DraftQuestion['reviewStatus']) =>
          of({ ...three().find(item => item.id === id)!, reviewStatus: status }),
      );
    });

    const renderSelecting = (): ComponentFixture<DraftReviewPageComponent> => {
      const fixture = render(draftOf(three()));
      click(fixture, 'Seleccionar varias');
      return fixture;
    };
    const pick = (fixture: ComponentFixture<DraftReviewPageComponent>, ...ids: string[]): void => {
      for (const card of cards(fixture)) {
        if (ids.includes(card.question().id)) {
          card.selected.set(true);
        }
      }
      fixture.detectChanges();
    };
    const reviewed = (): [string, string][] =>
      (generator['reviewQuestion'].mock.calls as [string, string, string, string][]).map(
        ([, , id, status]) => [id, status],
      );

    describe('regenerating the picked questions (HU92)', () => {
      const regenerated = (): string[] =>
        (generator['regenerateQuestion'].mock.calls as [string, string, string][]).map(
          ([, , id]) => id,
        );
      const renderRegenerating = (
        questions: DraftQuestion[],
      ): ComponentFixture<DraftReviewPageComponent> => {
        const fixture = render(draftOf(questions));
        click(fixture, 'Seleccionar varias');
        pick(fixture, ...questions.map(item => item.id));
        return fixture;
      };

      beforeEach(() => {
        generator['regenerateQuestion'].mockImplementation(
          (_cohort: string, _request: string, id: string) =>
            of(question({ id, statement: `Nueva ${id}`, regenerationsLeft: 2 })),
        );
      });

      describe('all the pending ones at once', () => {
        const mixed = (): DraftQuestion[] => [
          question(),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
          question({ id: 'q-3', position: 3, reviewStatus: 'DISCARDED' }),
          question({ id: 'q-4', position: 4, regenerationsLeft: 0 }),
          question({ id: 'q-5', position: 5 }),
        ];

        it('regenerates only the pending ones with attempts left, after asking', () => {
          const fixture = render(draftOf(mixed()));

          click(fixture, 'Regenerar pendientes (2)');
          expect(text(fixture)).toContain('¿Regenerar 2 preguntas pendientes?');
          expect(generator['regenerateQuestion']).not.toHaveBeenCalled();

          answer(fixture, 'Regenerar');

          expect(regenerated()).toEqual(['q-1', 'q-5']);
        });

        it('counts them whatever the tab shows', () => {
          const fixture = render(draftOf(mixed()));
          Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
            .find(button => button.textContent?.trim().startsWith('Aprobadas'))!
            .click();
          fixture.detectChanges();

          expect(text(fixture)).toContain('Regenerar pendientes (2)');
        });

        it('is not offered without pending ones to regenerate, nor while selecting', () => {
          const none = render(draftOf([question({ reviewStatus: 'APPROVED' })]));
          expect(text(none)).not.toContain('Regenerar pendientes');

          const selecting = render(draftOf(mixed()));
          click(selecting, 'Seleccionar varias');
          expect(text(selecting)).not.toContain('Regenerar pendientes');
        });

        it('picks nothing when one fails, and says which went wrong', () => {
          generator['regenerateQuestion'].mockImplementation(
            (_cohort: string, _request: string, id: string) =>
              id === 'q-1'
                ? throwError(() => conflict({ error: 'regeneration_limit_reached', limit: 3 }))
                : of(question({ id, statement: `Nueva ${id}` })),
          );
          const fixture = render(draftOf(mixed()));

          click(fixture, 'Regenerar pendientes (2)');
          answer(fixture, 'Regenerar');
          fixture.detectChanges();

          expect(regenerated()).toEqual(['q-1', 'q-5']);
          expect(cards(fixture).some(card => card.selected())).toBe(false);
          expect(text(fixture)).toContain('No se pudo regenerar 1 pregunta.');
        });
      });

      it('asks first, because it replaces the questions and uses the model', () => {
        const fixture = renderRegenerating([question(), question({ id: 'q-2', position: 2 })]);

        click(fixture, 'Regenerar seleccionadas (2)');

        expect(text(fixture)).toContain('¿Regenerar 2 preguntas?');
        expect(generator['regenerateQuestion']).not.toHaveBeenCalled();
      });

      it('leaves out the approved ones and those without regenerations left', () => {
        const fixture = renderRegenerating([
          question(),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
          question({ id: 'q-3', position: 3, regenerationsLeft: 0 }),
          question({ id: 'q-4', position: 4, reviewStatus: 'DISCARDED' }),
        ]);

        click(fixture, 'Regenerar seleccionadas (2)');
        answer(fixture, 'Regenerar');

        expect(regenerated()).toEqual(['q-1', 'q-4']);
      });

      it('replaces each one, lets them go and says how many', () => {
        const fixture = renderRegenerating([question(), question({ id: 'q-2', position: 2 })]);

        click(fixture, 'Regenerar seleccionadas (2)');
        answer(fixture, 'Regenerar');
        fixture.detectChanges();

        expect(cards(fixture).map(card => card.question().statement)).toEqual([
          'Nueva q-1',
          'Nueva q-2',
        ]);
        expect(cards(fixture).some(card => card.selected())).toBe(false);
        expect(text(fixture)).toContain('Se regeneraron 2 preguntas.');
      });

      it('reserves every question of the batch while the first one is still waiting', () => {
        const first = new Subject<DraftQuestion>();
        generator['regenerateQuestion'].mockImplementation(
          (_cohort: string, _request: string, id: string) =>
            id === 'q-1' ? first : of(question({ id, statement: `Nueva ${id}` })),
        );
        const fixture = renderRegenerating([question(), question({ id: 'q-2', position: 2 })]);
        const busy = (): string[] =>
          [
            ...(
              fixture.componentInstance as unknown as { busyIds(): ReadonlySet<string> }
            ).busyIds(),
          ].sort();

        click(fixture, 'Regenerar seleccionadas (2)');
        answer(fixture, 'Regenerar');

        expect(regenerated()).toEqual(['q-1']);
        expect(busy()).toEqual(['q-1', 'q-2']);

        first.next(question({ id: 'q-1', statement: 'Nueva q-1' }));
        first.complete();
        fixture.detectChanges();

        expect(regenerated()).toEqual(['q-1', 'q-2']);
        expect(busy()).toEqual([]);
      });

      it('a failure does not stop the others, and only that one stays picked', () => {
        generator['regenerateQuestion'].mockImplementation(
          (_cohort: string, _request: string, id: string) =>
            id === 'q-1'
              ? throwError(() => conflict({ error: 'regeneration_limit_reached', limit: 3 }))
              : of(question({ id, statement: `Nueva ${id}` })),
        );
        const fixture = renderRegenerating([question(), question({ id: 'q-2', position: 2 })]);

        click(fixture, 'Regenerar seleccionadas (2)');
        answer(fixture, 'Regenerar');
        fixture.detectChanges();

        expect(regenerated()).toEqual(['q-1', 'q-2']);
        expect(cards(fixture)[1]?.question().statement).toBe('Nueva q-2');
        expect(cards(fixture).map(card => card.selected())).toEqual([true, false]);
        expect(text(fixture)).toContain('No se pudo regenerar 1 pregunta.');
        expect(text(fixture)).toContain('ya se regeneró 3 veces');
      });
    });

    it('HU92 - starts without checkboxes nor the bar of the selection', () => {
      const fixture = render(draftOf(three()));

      expect(cards(fixture).some(card => card.selectable())).toBe(false);
      expect(text(fixture)).not.toContain('Seleccionar todas');
      expect(text(fixture)).toContain('Seleccionar varias');
    });

    it('HU92 - leaving the selection hides it and lets the picked ones go', () => {
      const fixture = renderSelecting();
      pick(fixture, 'q-1');

      click(fixture, 'Terminar la selección');

      expect(cards(fixture).some(card => card.selectable())).toBe(false);
      expect(text(fixture)).not.toContain('Seleccionar todas');

      click(fixture, 'Seleccionar varias');
      expect(text(fixture)).toContain('0 seleccionadas');
    });

    it('HU92 - stays in the selection after reviewing the picked ones', () => {
      const fixture = renderSelecting();
      pick(fixture, 'q-1');

      click(fixture, 'Aprobar seleccionadas (1)');

      expect(cards(fixture).every(card => card.selectable())).toBe(true);
    });

    it('offers a checkbox on every question once the selection is on', () => {
      const fixture = renderSelecting();

      expect(cards(fixture).every(card => card.selectable())).toBe(true);
      expect(text(fixture)).toContain('0 seleccionadas');
    });

    it('"Seleccionar todas" picks every question of the filter, and lets them go again', () => {
      const fixture = renderSelecting();

      click(fixture, 'Seleccionar todas');
      expect(text(fixture)).toContain('3 seleccionadas');
      expect(cards(fixture).every(card => card.selected())).toBe(true);

      click(fixture, 'Quitar la selección');
      expect(text(fixture)).toContain('0 seleccionadas');
    });

    it('approves only the picked ones that change, one by one, and lets them go', () => {
      const fixture = renderSelecting();
      pick(fixture, 'q-1', 'q-2');

      click(fixture, 'Aprobar seleccionadas (1)');

      expect(reviewed()).toEqual([['q-1', 'APPROVED']]);
      expect(text(fixture)).toContain('0 seleccionadas');
    });

    it('asks before discarding the picked ones, as the card does for one', () => {
      const fixture = renderSelecting();
      pick(fixture, 'q-1', 'q-2');

      click(fixture, 'Descartar seleccionadas (2)');
      expect(reviewed()).toEqual([]);
      answer(fixture, 'Descartar');

      expect(reviewed()).toEqual([
        ['q-1', 'DISCARDED'],
        ['q-2', 'DISCARDED'],
      ]);
    });

    it('sends the reviewed picked ones back to pending', () => {
      const fixture = renderSelecting();
      pick(fixture, 'q-1', 'q-2', 'q-3');

      click(fixture, 'Volver a pendiente (2)');

      expect(reviewed()).toEqual([
        ['q-2', 'PENDING'],
        ['q-3', 'PENDING'],
      ]);
    });

    it('lets the picked ones go when another filter is chosen', () => {
      const fixture = renderSelecting();
      pick(fixture, 'q-1');

      const option = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          'generic-segmented button',
        ),
      ].find(candidate => candidate.textContent?.trim().startsWith('Pendientes'));
      option!.click();
      fixture.detectChanges();

      expect(text(fixture)).toContain('0 seleccionadas');
    });

    it('has no selection once the version is approved, nor the hint to review', () => {
      const fixture = render(draftOf(three(), { status: 'APPROVED' }));

      expect(cards(fixture).some(card => card.selectable())).toBe(false);
      expect(text(fixture)).not.toContain('Seleccionar varias');
      expect(text(fixture)).not.toContain('podés editarla, regenerarla o descartarla');
    });
  });

  describe('the help of the version and of the import (HU120)', () => {
    const helpButton = (
      fixture: ComponentFixture<DraftReviewPageComponent>,
      topic: string,
    ): HTMLButtonElement | undefined =>
      [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ].find(button => button.getAttribute('aria-label') === `Ayuda: ${topic}`);

    it('explains the version beside its heading, never inside it', () => {
      const fixture = render(draftOf([question()]));

      const help = helpButton(fixture, 'Versión');
      expect(help).toBeDefined();
      expect(help?.closest('h2')).toBeNull();
      expect(text(fixture)).not.toContain('Para aprobar el conjunto no puede quedar');
    });

    it('explains the import beside its button, once the version is approved', () => {
      const fixture = render(
        draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
      );

      const help = helpButton(fixture, 'Añadir al banco');
      expect(help?.closest('.button-with-help')?.textContent).toMatch(/preguntas? al banco/);
    });
  });

  describe('going back to the top (HU120)', () => {
    const originalScrollTo = window.scrollTo;
    const originalMatchMedia = window.matchMedia;

    beforeEach(() => {
      window.scrollTo = vi.fn();
      window.matchMedia = vi.fn().mockReturnValue({ matches: false });
    });

    afterEach(() => {
      window.scrollTo = originalScrollTo;
      window.matchMedia = originalMatchMedia;
      Object.defineProperty(window, 'scrollY', { value: 0, configurable: true });
    });

    const scrollDown = (fixture: ComponentFixture<DraftReviewPageComponent>, y: number): void => {
      Object.defineProperty(window, 'scrollY', { value: y, configurable: true });
      window.dispatchEvent(new Event('scroll'));
      fixture.detectChanges();
    };
    const backButton = (
      fixture: ComponentFixture<DraftReviewPageComponent>,
    ): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('button[aria-label="Volver arriba"]');

    it('shows once the page went far down, and takes the view and the focus to the top', () => {
      const fixture = render(draftOf([question()]));
      expect(backButton(fixture)).toBeNull();

      scrollDown(fixture, 700);
      backButton(fixture)!.click();

      expect(window.scrollTo).toHaveBeenCalledWith({ top: 0, behavior: 'smooth' });
      expect(document.activeElement).toBe(
        (fixture.nativeElement as HTMLElement).querySelector('header.header'),
      );
    });

    describe('going to the end from the start', () => {
      const tallPage = (height: number): void => {
        Object.defineProperty(document.documentElement, 'scrollHeight', {
          value: height,
          configurable: true,
        });
      };
      const endButton = (
        fixture: ComponentFixture<DraftReviewPageComponent>,
      ): HTMLButtonElement | null =>
        (fixture.nativeElement as HTMLElement).querySelector('button[aria-label="Ir al final"]');

      afterEach(() => {
        delete (document.documentElement as unknown as Record<string, unknown>)['scrollHeight'];
      });

      it('offers the end at the start of a long page, and the same button goes back later', () => {
        tallPage(5000);
        const fixture = render(draftOf([question()]));
        fixture.detectChanges();
        const button = endButton(fixture);

        button!.click();
        expect(window.scrollTo).toHaveBeenCalledWith({ top: 5000, behavior: 'smooth' });

        scrollDown(fixture, 700);
        expect(endButton(fixture)).toBeNull();
        expect(backButton(fixture)).toBe(button);
      });

      it('goes back from the end of a page too short to pass the distance of the button', () => {
        tallPage(window.innerHeight + 200);
        const fixture = render(draftOf([question()]));

        scrollDown(fixture, 200);

        expect(backButton(fixture)).not.toBeNull();
      });

      it('offers nothing on a page that does not scroll', () => {
        tallPage(window.innerHeight);
        const fixture = render(draftOf([question()]));
        fixture.detectChanges();

        expect(endButton(fixture)).toBeNull();
        expect(backButton(fixture)).toBeNull();
      });
    });

    it('goes back without motion when less of it was asked for', () => {
      window.matchMedia = vi.fn().mockReturnValue({ matches: true });
      const fixture = render(draftOf([question()]));

      scrollDown(fixture, 700);
      backButton(fixture)!.click();

      expect(window.scrollTo).toHaveBeenCalledWith({ top: 0, behavior: 'auto' });
    });
  });

  it('says in its trail that it hangs from the bank of the course', () => {
    render(draftOf([question()]));

    const labels = TestBed.inject(BreadcrumbService)
      .items()
      .map(item => item.label);

    expect(labels[0]).toBe('Mis cursos');
    expect(labels.at(-1)).toBe('Banco de preguntas');
  });

  it('makes approving the set as wide as the column of the page', () => {
    const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));
    const approve = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(element =>
        (element.nativeElement as HTMLElement).textContent?.includes('Aprobar el conjunto'),
      )?.componentInstance as GenericButton;

    expect(approve.block()).toBe(true);
  });

  it('approving the set freezes the draft and opens the import', () => {
    const reviewed = [
      question({ reviewStatus: 'APPROVED' }),
      question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' }),
    ];
    generator['approveDraft'].mockReturnValue(of(draftOf(reviewed, { status: 'APPROVED' })));
    const fixture = render(draftOf(reviewed));
    expect(text(fixture)).not.toMatch(/preguntas? al banco/);

    click(fixture, 'Aprobar el conjunto');
    answer(fixture, 'Aprobar la versión');

    expect(generator['approveDraft']).toHaveBeenCalledTimes(1);
    const [cohortId, requestId, approval, options] = generator['approveDraft'].mock.calls[0] as [
      string,
      string,
      unknown,
      RequestOptions,
    ];
    expect([cohortId, requestId, approval]).toEqual(['cohort-1', 'req-1', {}]);
    expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(text(fixture)).toMatch(/preguntas? al banco/);
    expect(text(fixture)).not.toContain('Aprobar el conjunto');
    expect(text(fixture)).toContain('Abrir una versión nueva');
    expect(cards(fixture).every(card => !card.editable())).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('p[aria-live="polite"]')?.textContent,
    ).toContain('El conjunto quedó aprobado');
  });

  it('does not import twice on a double click while importing', () => {
    importItem.mockReturnValue(new Subject());
    const fixture = render(
      draftOf(
        [
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'APPROVED' }),
        ],
        { status: 'APPROVED' },
      ),
    );

    click(fixture, 'Añadir');
    answer(fixture, 'Añadir 2');
    click(fixture, 'Añadiendo');

    expect(importItem).toHaveBeenCalledTimes(1);
  });

  describe('bulk and irreversible actions ask first', () => {
    it('does not approve the pending questions when the professor cancels', () => {
      const fixture = render(draftOf([question(), question({ id: 'q-2', position: 2 })]));

      click(fixture, 'Aprobar todas las pendientes');
      answer(fixture, 'Cancelar');

      expect(dialog(fixture)).toBeNull();
      expect(generator['reviewQuestion']).not.toHaveBeenCalled();
    });

    it('states what the approval of the set keeps before approving it', () => {
      const fixture = render(
        draftOf([
          question({ reviewStatus: 'APPROVED' }),
          question({ id: 'q-2', position: 2, reviewStatus: 'DISCARDED' }),
        ]),
      );

      click(fixture, 'Aprobar el conjunto');

      expect(dialog(fixture)?.textContent).toContain('¿Aprobar la versión 1?');
      expect(dialog(fixture)?.textContent).toContain('1 aprobada y 1 descartada');
      expect(generator['approveDraft']).not.toHaveBeenCalled();
      answer(fixture, 'Cancelar');
      expect(generator['approveDraft']).not.toHaveBeenCalled();
    });

    it('marks the approval with retired sources as destructive', () => {
      generator['approveDraft'].mockReturnValue(
        throwError(() => conflict({ error: 'retired_sources', affectedQuestionIds: ['q-1'] })),
      );
      const fixture = render(draftOf([question({ reviewStatus: 'APPROVED' })]));
      click(fixture, 'Aprobar el conjunto');
      answer(fixture, 'Aprobar la versión');

      click(fixture, 'Aprobar igual');

      const confirmButton = fixture.debugElement
        .queryAll(By.directive(GenericButton))
        .filter(element => (element.nativeElement as HTMLElement).closest('[role="alertdialog"]'))
        .map(element => element.componentInstance as GenericButton)
        .find(button => button.variant() === 'danger');
      expect(confirmButton).toBeDefined();
    });

    it('does not import when the professor cancels', () => {
      const fixture = render(
        draftOf([question({ reviewStatus: 'APPROVED' })], { status: 'APPROVED' }),
      );

      click(fixture, 'Añadir');
      answer(fixture, 'Cancelar');

      expect(importItem).not.toHaveBeenCalled();
    });

    it('keeps the review of a single question one click, since it can be undone', () => {
      generator['reviewQuestion'].mockReturnValue(of(question({ reviewStatus: 'APPROVED' })));
      const fixture = render(draftOf([question()]));

      cards(fixture)[0]?.action.emit({ kind: 'review', status: 'APPROVED' });
      fixture.detectChanges();

      expect(dialog(fixture)).toBeNull();
      expect(generator['reviewQuestion']).toHaveBeenCalledTimes(1);
    });
  });

  it('explains a draft that is not ready yet', () => {
    resource.error.set(conflict({ error: 'request_not_ready' }));
    const fixture = TestBed.createComponent(DraftReviewPageComponent);
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.componentRef.setInput('requestId', 'req-1');
    fixture.detectChanges();

    expect(text(fixture)).toContain('todavía no está listo para revisar');
  });

  describe('the view of the questions', () => {
    afterEach(() => localStorage.removeItem(DRAFT_REVIEW_VIEW_KEY));

    const list = (fixture: ComponentFixture<DraftReviewPageComponent>): HTMLElement =>
      (fixture.nativeElement as HTMLElement).querySelector('.question-list')!;
    const toggle = (fixture: ComponentFixture<DraftReviewPageComponent>): GenericViewToggle =>
      fixture.debugElement.query(By.directive(GenericViewToggle))
        .componentInstance as GenericViewToggle;

    it('starts on the list, shows the grid when asked and remembers it', () => {
      const fixture = render(draftOf([question()]));
      expect(toggle(fixture).mode()).toBe('list');
      expect(list(fixture).classList.contains('cards')).toBe(false);

      toggle(fixture).mode.set('cards');
      fixture.detectChanges();

      expect(list(fixture).classList.contains('cards')).toBe(true);
      expect(cards(fixture)[0]?.contained()).toBe(true);
      expect(localStorage.getItem(DRAFT_REVIEW_VIEW_KEY)).toBe('cards');
      expect(toggle(render(draftOf([question()]))).mode()).toBe('cards');
    });
  });
});
