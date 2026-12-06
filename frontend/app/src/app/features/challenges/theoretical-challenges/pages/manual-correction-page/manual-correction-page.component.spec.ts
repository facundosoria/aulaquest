import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AuthService } from '../../../../../core/auth/auth.service';
import { providePermissionsFromAuthRole } from '../../testing-permissions';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, type MockInstance, vi } from 'vitest';

import { GenericConfirmModal, GenericDrawer, GenericInput, GenericTextarea } from '@2026-p4-fe/ui';

import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../../core/models/problem-details.model';
import { CORRECTION_EXPIRED_MESSAGE } from '../../data-access/correction-deadline';
import {
  CorrectionHistoryEntry,
  CorrectionSuggestion,
  PendingByContent,
  PendingCorrection,
  Reanalysis,
} from '../../data-access/manual-correction.models';
import {
  CORRECTION_HISTORY_AVAILABLE,
  ManualCorrectionService,
} from '../../data-access/manual-correction.service';
import { Challenge } from '../../../types/challenge-response';
import { reasonError } from '../../data-access/correction-grading';
import { MiniProfileService } from '../../../../../core/services/mini-profile.service';
import { gradeError } from '../../data-access/grade-input';

import { CorrectorInputsService } from '../../data-access/corrector-inputs.service';
import { KeyTermsEditorComponent } from '../../ui/key-terms-editor/key-terms-editor.component';

import { ManualCorrectionPageComponent } from './manual-correction-page.component';

const answer = (overrides: Partial<PendingCorrection> = {}): PendingCorrection => ({
  correctionId: 'corr-1',
  contentId: 'content-1',
  statement: 'Explique la herencia',
  instructions: 'Maximo 10 lineas',
  rubric: 'Menciona polimorfismo',
  points: 25,
  answer: 'La herencia permite\nreusar comportamiento',
  gradeScale: 100,
  dueSoon: false,
  ...overrides,
});

const suggestion = (overrides: Partial<CorrectionSuggestion> = {}): CorrectionSuggestion => ({
  status: 'SUGGESTED',
  correct: true,
  suggestedPoints: 25,
  reviewReason: 'RUBRIC_MET',
  source: 'LLM_SERVICE',
  suspectAnswer: false,
  coverage: null,
  matchedTerms: null,
  missingTerms: null,
  needsReview: true,
  correctionPath: 'AI',
  aiOutcome: 'APPLIED',
  score: 1,
  justification: 'Define la herencia y da un ejemplo.',
  ...overrides,
});

describe('ManualCorrectionPageComponent', () => {
  const pendingValue = signal<PendingCorrection[] | undefined>(undefined);
  const pendingLoading = signal(false);
  const pendingError = signal<Error | undefined>(undefined);
  const countValue = signal<PendingByContent[] | undefined>(undefined);
  const countError = signal<Error | undefined>(undefined);
  const challenges = signal(new Map<string, Challenge>());
  const namesOf = vi.fn((ids: readonly string[]) =>
    of(new Map(ids.map(id => [id, 'Ada Lovelace'] as const))),
  );

  const service = {
    pending: { value: pendingValue, isLoading: pendingLoading, error: pendingError },
    pendingByContent: { value: countValue, error: countError },
    challengesById: challenges,
    settle: vi.fn(),
    acceptSuggestion: vi.fn(),
    reanalyze: vi.fn(),
    history: vi.fn(),
    reload: vi.fn(),
  };

  interface KeyTermsRead {
    contentItemId: number;
    keyTerms: { term: string; synonyms: string[] }[];
    revision: number;
    requested: number;
  }

  const keyTermsValue = signal<KeyTermsRead | undefined>(undefined);
  const keyTermsFor: (string | undefined)[] = [];

  /**
   * A read resource that remembers what it was asked for.
   * @param key what the page asks to read
   * @param asked where to note each read
   * @param read what it reads
   * @returns the stub of the resource
   */
  const readStub = <T>(
    key: () => string | undefined,
    asked: (string | undefined)[],
    read: () => T | undefined,
  ): {
    value: () => T | undefined;
    isLoading: () => boolean;
    hasValue: () => boolean;
    error: () => undefined;
  } => ({
    value: (): T | undefined => {
      asked.push(key());
      return key() ? read() : undefined;
    },
    isLoading: (): boolean => false,
    hasValue: (): boolean => true,
    error: (): undefined => undefined,
  });

  const correctorInputs = {
    keyTermsResource: vi.fn((id: () => string | undefined) =>
      readStub(id, keyTermsFor, () => keyTermsValue()),
    ),
    saveKeyTerms: vi.fn(),
  };

  let navigate: MockInstance<Router['navigate']>;

  /** Pretends the page was opened at `/courses/<cohortId>/grades/corrections`. */
  const openInCourse = (cohortId: string): void => {
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue(
      `/courses/${cohortId}/grades/corrections?content=content-1`,
    );
  };

  /**
   * Renders the page: the challenge being graded, or nothing to show without a `content`.
   * @param content the `?content=` of the challenge to grade, if any
   * @returns the fixture
   */
  const render = (content?: string): ComponentFixture<ManualCorrectionPageComponent> => {
    // The router has no routes here: the redirect must not try to match a real one. Spied here, not in
    // `beforeEach`, because injecting the router instantiates the module and a spec may still override providers.
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(ManualCorrectionPageComponent);
    if (content) {
      fixture.componentRef.setInput('content', content);
    }
    fixture.detectChanges();
    return fixture;
  };

  const host = (fixture: ComponentFixture<ManualCorrectionPageComponent>): HTMLElement =>
    fixture.nativeElement as HTMLElement;

  const text = (fixture: ComponentFixture<ManualCorrectionPageComponent>): string =>
    host(fixture).textContent ?? '';

  const typeGrade = (
    fixture: ComponentFixture<ManualCorrectionPageComponent>,
    value: string,
  ): void => {
    // The grade field of the form on screen, not the search box of the rail.
    const input = fixture.debugElement
      .query(By.css('app-correction-grade-form'))
      .query(By.directive(GenericInput)).componentInstance as GenericInput;
    input.value.set(value);
    fixture.detectChanges();
  };

  const typeFeedback = (
    fixture: ComponentFixture<ManualCorrectionPageComponent>,
    value: string,
  ): void => {
    const textarea = fixture.debugElement.query(By.directive(GenericTextarea))
      .componentInstance as GenericTextarea;
    textarea.value.set(value);
    fixture.detectChanges();
  };

  const click = (fixture: ComponentFixture<ManualCorrectionPageComponent>, label: string): void => {
    // Icon buttons (the arrows) carry their name in the accessible label, not in the text.
    const button = [...host(fixture).querySelectorAll('generic-button')].find(
      element =>
        element.textContent?.includes(label) ||
        element.querySelector('button')?.getAttribute('aria-label')?.includes(label),
    ) as HTMLElement | undefined;
    button?.dispatchEvent(new Event('click'));
    fixture.detectChanges();
  };

  /** What the grade form on screen says, with its maximum. */
  const gradeFormText = (fixture: ComponentFixture<ManualCorrectionPageComponent>): string =>
    host(fixture).querySelector('app-correction-grade-form')?.textContent ?? '';

  /** The rows of the answer rail, in the order of the challenge. */
  const rows = (fixture: ComponentFixture<ManualCorrectionPageComponent>): HTMLButtonElement[] => [
    ...host(fixture).querySelectorAll<HTMLButtonElement>('.answer-rail [data-answer-row]'),
  ];

  /** Presses a native button of the page (a rail row, "Anterior", "Siguiente" or a toggle). */
  const press = (
    fixture: ComponentFixture<ManualCorrectionPageComponent>,
    button: HTMLElement | undefined,
  ): void => {
    button?.click();
    fixture.detectChanges();
  };

  /** Opens the whole statement and the rubric from the bar's "Rúbrica". */
  const openRubric = (fixture: ComponentFixture<ManualCorrectionPageComponent>): void =>
    press(fixture, host(fixture).querySelector<HTMLElement>('[data-rubric-toggle]') ?? undefined);

  /** The student's name in a rail row, without the initials of its avatar. */
  const rowName = (row: Element): string | undefined =>
    row.querySelector('.rail-name')?.textContent?.trim();

  const shown = (
    fixture: ComponentFixture<ManualCorrectionPageComponent>,
  ): string | null | undefined =>
    host(fixture).querySelector('[data-correction]')?.getAttribute('data-correction');

  /** The back does not answer the history yet; these specs exercise the drawer behind the flag. */
  const enableHistory = (): void => {
    TestBed.overrideProvider(CORRECTION_HISTORY_AVAILABLE, { useValue: true });
  };

  beforeEach(() => {
    pendingValue.set(undefined);
    pendingLoading.set(false);
    pendingError.set(undefined);
    countValue.set(undefined);
    countError.set(undefined);
    challenges.set(new Map());
    service.settle.mockReset();
    service.acceptSuggestion.mockReset();
    service.reanalyze.mockReset();
    service.history.mockReset();
    service.reload.mockReset();
    namesOf.mockClear();
    keyTermsValue.set(undefined);
    keyTermsFor.length = 0;
    correctorInputs.saveKeyTerms.mockReset();

    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: ManualCorrectionService, useValue: service },
        { provide: CorrectorInputsService, useValue: correctorInputs },
        { provide: MiniProfileService, useValue: { names: namesOf } },
        { provide: AuthService, useValue: { currentUser: signal({ role: 'PROFESSOR' }) } },
        providePermissionsFromAuthRole(),
        {
          provide: CohortContextFacade,
          useValue: { cohort: signal(null), canWrite: signal(true) },
        },
      ],
    });
  });

  it('oculta la acción de corregir al GESTOR', () => {
    TestBed.inject(AuthService).currentUser.set({ role: 'GESTOR' } as never);
    pendingValue.set([answer()]);
    const fixture = render('content-1');
    expect(text(fixture)).not.toContain('Asentar nota');
    expect(host(fixture).querySelector('app-correction-grade-form')).not.toBeNull();
  });

  describe('the challenge on screen (HU123)', () => {
    it('names the challenge by its engine title, or by its place in the queue without one', () => {
      pendingValue.set([answer({ challengeId: 'ch-1' })]);
      challenges.set(new Map([['ch-1', { id: 'ch-1', title: 'Parcial 1' } as Challenge]]));
      expect(host(render('content-1')).querySelector('#focus-title')?.textContent).toContain(
        'Parcial 1',
      );

      challenges.set(new Map());
      expect(host(render('content-1')).querySelector('#focus-title')?.textContent).toContain(
        'Desafío sin nombre (1)',
      );
    });

    it('asks the course layout to step aside and uses the page scroll', () => {
      pendingValue.set([answer()]);

      const grading = render('content-1');
      // Grading is a focused task reached from the tracking screen: no course header or tabs.
      expect(host(grading).hasAttribute('data-focus-task')).toBe(true);
      expect(host(grading).hasAttribute('data-fit-viewport')).toBe(false);
    });
  });

  describe('the way back', () => {
    const backLink = (
      fixture: ComponentFixture<ManualCorrectionPageComponent>,
    ): HTMLAnchorElement | null => host(fixture).querySelector<HTMLAnchorElement>('.focus-back a');

    it('goes back to the tracking screen of the challenge, in this course', () => {
      openInCourse('cohort-9');
      pendingValue.set([answer({ challengeId: 'ch-1' })]);

      const back = backLink(render('content-1'));

      expect(back?.getAttribute('href')).toBe('/challenges/ch-1/tracking?cohortId=cohort-9');
      expect(back?.textContent).toContain('Volver al seguimiento de entregas');
    });

    it('puts the way back first and the refresh last, in the one bar', () => {
      openInCourse('cohort-9');
      pendingValue.set([answer({ challengeId: 'ch-1' })]);

      const fixture = render('content-1');
      const bar = host(fixture).querySelector('.focus-bar .bar-context');

      expect(bar?.firstElementChild?.matches('.focus-back')).toBe(true);
      expect(bar?.lastElementChild?.matches('.bar-refresh')).toBe(true);
      expect(host(fixture).querySelector('.focus-top')).toBeNull();
      expect(backLink(fixture)?.classList.contains('tpi-btn-quiet')).toBe(true);
    });

    it('offers the whole statement only when there is more of it to see', () => {
      pendingValue.set([answer({ statement: 'Corto', instructions: '' })]);

      // A short statement with no code: nothing hides behind the clamp (jsdom measures no overflow).
      expect(host(render('content-1')).querySelector('[data-statement-toggle]')).toBeNull();
    });

    it('narrows the rail with the search, ignoring case, and says when nothing matches', () => {
      pendingValue.set([
        answer({ correctionId: 'a' }),
        answer({ correctionId: 'b' }),
        answer({ correctionId: 'c' }),
      ]);
      const fixture = render('content-1');
      const search = host(fixture).querySelector<HTMLInputElement>('.rail-search input');
      const type = (text: string): void => {
        search!.value = text;
        search!.dispatchEvent(new Event('input'));
        fixture.detectChanges();
      };

      type('RESPUESTA 2');
      expect(rows(fixture).map(rowName)).toEqual(['Respuesta 2']);

      type('nadie');
      expect(rows(fixture).length).toBe(0);
      expect(host(fixture).querySelector('.rail-empty')?.textContent).toContain(
        'Ninguna respuesta coincide',
      );

      type('');
      expect(rows(fixture).length).toBe(3);
    });

    it('finds the course when the route is inside an organization', () => {
      vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue(
        '/o/tup/courses/cohort-9/grades/corrections?content=content-1',
      );
      pendingValue.set([answer()]);

      expect(backLink(render('content-1'))?.getAttribute('href')).toBe('/courses/cohort-9/grades');
    });

    it('falls back to the gradebook when the challenge is not known', () => {
      openInCourse('cohort-9');
      pendingValue.set([answer()]);

      const back = backLink(render('content-1'));

      expect(back?.getAttribute('href')).toBe('/courses/cohort-9/grades');
      expect(back?.textContent).toContain('Volver a calificaciones');
    });

    it('falls back to the courses without a course in the route', () => {
      pendingValue.set([answer({ challengeId: 'ch-1' })]);

      expect(backLink(render('content-1'))?.getAttribute('href')).toBe('/courses');
    });

    it('keeps the same way out in the done notice, next to the next challenge', () => {
      openInCourse('cohort-9');
      pendingValue.set([
        answer({ currentScore: 20, challengeId: 'ch-1' }),
        answer({ correctionId: 'corr-2', contentId: 'content-2', challengeId: 'ch-2' }),
      ]);

      const actions = host(render('content-1')).querySelectorAll('.done-actions a');

      expect(actions[0]?.getAttribute('href')).toBe('/challenges/ch-1/tracking?cohortId=cohort-9');
      expect(actions[0]?.textContent).toContain('Volver al seguimiento de entregas');
      expect(actions[1]?.getAttribute('href')).toContain('content=content-2');
    });

    it('is still there while the queue loads, fails or has nothing for the challenge', () => {
      openInCourse('cohort-9');
      const href = (fixture: ComponentFixture<ManualCorrectionPageComponent>): string | null =>
        backLink(fixture)?.getAttribute('href') ?? null;

      pendingLoading.set(true);
      expect(href(render('content-1'))).toBe('/courses/cohort-9/grades');

      pendingLoading.set(false);
      pendingError.set(new Error('boom'));
      expect(href(render('content-1'))).toBe('/courses/cohort-9/grades');

      pendingError.set(undefined);
      pendingValue.set([]);
      const empty = render('content-1');
      expect(href(empty)).toBe('/courses/cohort-9/grades');
      expect(text(empty)).toContain('No tenés respuestas para corregir');
    });
  });

  describe('without a challenge to grade', () => {
    it('sends the professor to the gradebook of the course', () => {
      openInCourse('cohort-9');
      pendingValue.set([answer()]);

      render();

      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-9', 'grades'], {
        replaceUrl: true,
      });
    });

    it('sends the professor to the courses when the route has no course', () => {
      render();

      expect(navigate).toHaveBeenCalledWith(['/courses'], { replaceUrl: true });
    });

    it('does not redirect while a challenge is on screen', () => {
      openInCourse('cohort-9');
      pendingValue.set([answer()]);

      render('content-1');

      expect(navigate).not.toHaveBeenCalled();
    });
  });

  describe('correction workspace regions', () => {
    it('keeps the question, rubric, student answer and AI evidence together beside the grading form', () => {
      pendingValue.set([answer({ suggestion: suggestion({ suspectAnswer: true }) })]);
      const fixture = render('content-1');
      const root = host(fixture);
      const content = root.querySelector('[data-correction-content]');
      const grading = root.querySelector('[data-grading-panel]');
      expect(content).not.toBeNull();
      expect(grading).not.toBeNull();
      // The question is named in the bar; its whole statement and rubric open from it.
      expect(root.querySelector('.focus-bar')?.textContent).toContain('Explique la herencia');
      expect(root.querySelector('.rubric-panel')).toBeNull();
      openRubric(fixture);
      const panel = root.querySelector('.rubric-panel');
      expect(panel?.textContent).toContain('Maximo 10 lineas');
      expect(panel?.textContent).toContain('Menciona polimorfismo');
      expect(content?.textContent).not.toContain('Menciona polimorfismo');
      expect(grading?.textContent).not.toContain('Menciona polimorfismo');
      expect(content?.textContent).toContain('La herencia permite');
      expect(content?.querySelector('app-correction-suggestion')).not.toBeNull();
      expect(content?.querySelector('app-correction-grade-form')).toBeNull();
      expect(grading?.querySelector('app-correction-grade-form')).not.toBeNull();
      expect(content?.parentElement).toBe(grading?.parentElement);
      expect(
        (content?.compareDocumentPosition(grading!) ?? 0) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    });

    it('retains the same reading order without optional rubric or AI evidence', () => {
      pendingValue.set([answer({ rubric: '', instructions: '' })]);
      const root = host(render('content-1'));
      const content = root.querySelector('[data-correction-content]');
      const grading = root.querySelector('[data-grading-panel]');
      expect(content).not.toBeNull();
      expect(grading).not.toBeNull();
      expect(root.querySelector('.focus-bar')?.textContent).toContain('Explique la herencia');
      expect(content?.textContent).toContain('La herencia permite');
      expect(content?.querySelector('app-correction-suggestion')).toBeNull();
      expect(root.querySelector('.rubric-panel')).toBeNull();
      expect(grading?.querySelectorAll('app-correction-grade-form').length).toBe(1);
      expect(content?.parentElement).toBe(grading?.parentElement);
    });
  });

  it('names the student of each answer in one batch read, and never shows the id', () => {
    pendingValue.set([
      answer({ studentId: 'alumno-secreto-42' }),
      answer({ correctionId: 'corr-2', studentId: 'alumno-7' }),
      answer({ correctionId: 'corr-3', studentId: 'alumno-7' }),
    ]);

    const fixture = render('content-1');
    const html = host(fixture).innerHTML;

    expect(namesOf).toHaveBeenCalledOnce();
    expect(namesOf).toHaveBeenCalledWith(['alumno-7', 'alumno-secreto-42']);
    expect(host(fixture).querySelector('.student')?.textContent).toContain('Ada Lovelace');
    expect(html).not.toContain('alumno-secreto-42');
    expect(html).not.toContain('alumno-7');
  });

  it('shows no student line, and asks for no names, when the queue does not say who wrote it', () => {
    pendingValue.set([answer()]);

    const fixture = render('content-1');

    expect(namesOf).not.toHaveBeenCalled();
    expect(host(fixture).querySelector('.student')).toBeNull();
  });

  it('HU36 CA1: shows the answer on screen with its statement, instructions, rubric and full text', () => {
    pendingValue.set([answer(), answer({ correctionId: 'corr-2', statement: 'Defina interfaz' })]);

    const fixture = render('content-1');

    expect(host(fixture).querySelectorAll('[data-correction]').length).toBe(1);
    expect(rows(fixture)[0].getAttribute('aria-current')).toBe('true');
    expect(rows(fixture)[1].getAttribute('aria-current')).toBeNull();
    expect(text(fixture)).toContain('Explique la herencia');
    openRubric(fixture);
    expect(text(fixture)).toContain('Maximo 10 lineas');
    expect(text(fixture)).toContain('Menciona polimorfismo');
    expect(text(fixture)).toContain('La herencia permite\nreusar comportamiento');
  });

  it('says the instructions only when they add something to the statement', () => {
    pendingValue.set([
      answer({ statement: 'Di chau en ingles', instructions: 'Di chau en ingles' }),
      answer({
        correctionId: 'corr-2',
        statement: 'Explique la herencia',
        instructions: 'Maximo 10 lineas',
      }),
    ]);

    const fixture = render('content-1');
    openRubric(fixture);

    expect(host(fixture).querySelector('.rubric-panel')).not.toBeNull();
    expect(host(fixture).querySelector('.instructions')).toBeNull();
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 10, challengeGraded: false }),
    );
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');
    expect(host(fixture).querySelector('.instructions')?.textContent).toContain('Maximo 10 lineas');
  });

  it('puts the grade under the answer, across the whole card, so no space is left empty', () => {
    pendingValue.set([answer()]);

    const card = host(render('content-1')).querySelector('[data-correction]')!;
    const written = card.querySelector('.answer-box')!;
    const form = card.querySelector('app-correction-grade-form')!;

    expect(written.compareDocumentPosition(form) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(card.querySelector('.answer-body, .answer-main, .answer-grade')).toBeNull();
  });

  it('keeps the grading panel in view while the long answer scrolls, with no inner scroll', () => {
    pendingValue.set([answer()]);

    const editor = host(render('content-1')).querySelector<HTMLElement>('.correction-editor')!;
    const style = getComputedStyle(editor);

    expect(style.position).toBe('sticky');
    // A box with its own scroll hid the save button: a taller card scrolls with the page.
    expect(style.overflowY).toBe('visible');
    expect(style.maxHeight).toBe('none');
  });

  it('shows the professor the code the question asked about, to grade the answer', () => {
    pendingValue.set([answer({ statement: '¿Qué imprime?\n\n```java\nprint(6);\n```' })]);

    const fixture = render('content-1');
    const root = host(fixture);
    openRubric(fixture);

    // The whole statement, with its code, opens from the bar.
    expect(root.querySelector('.rubric-panel generic-code-block')).not.toBeNull();
    expect(root.textContent).not.toContain('```');
  });

  it('HU36 CA2: settles the typed grade, reloads the queue and moves on to the next answer', () => {
    pendingValue.set([answer(), answer({ correctionId: 'corr-2', statement: 'Defina interfaz' })]);
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 17.5, challengeGraded: true }),
    );

    const fixture = render('content-1');
    typeGrade(fixture, '17,5');
    click(fixture, 'Guardar');

    expect(service.settle).toHaveBeenCalledWith('corr-1', 17.5, null, undefined);
    expect(service.reload).toHaveBeenCalled();
    expect(text(fixture)).toContain('la nota del desafío ya quedó calculada');
    expect(rows(fixture)[1].getAttribute('aria-current')).toBe('true');
    expect(text(fixture)).toContain('Defina interfaz');
  });

  it('keeps the focus on the done notice when the last answer is graded', async () => {
    pendingValue.set([answer()]);
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 10, challengeGraded: true }),
    );

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');
    await fixture.whenStable();

    const done = host(fixture).querySelector('generic-empty-state');
    expect(text(fixture)).toContain('Corregiste todas las respuestas');
    expect(done?.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(done);
  });

  it('still says the challenge is done when its last answer empties the whole queue', async () => {
    pendingValue.set([answer()]);
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 10, challengeGraded: true }),
    );
    // The service answers the reload with nothing left to grade anywhere.
    service.reload.mockImplementationOnce(() => pendingValue.set([]));

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');
    await fixture.whenStable();

    expect(text(fixture)).toContain('Corregiste todas las respuestas');
    expect(text(fixture)).not.toContain('No tenés respuestas para corregir');
  });

  it('HU123: sends the feedback the professor wrote along with the grade', () => {
    pendingValue.set([answer()]);
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 10, challengeGraded: false }),
    );

    const fixture = render('content-1');
    typeFeedback(fixture, 'Faltó un ejemplo.');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');

    expect(service.settle).toHaveBeenCalledWith('corr-1', 10, null, 'Faltó un ejemplo.');
    expect(text(fixture)).toContain('la nota del desafío se calcula con la última');
  });

  it('HU71: with scale 10 shows the maximum in that scale and sends the grade out of 100', () => {
    pendingValue.set([answer({ points: 25, gradeScale: 10 })]);
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 22.5, challengeGraded: true }),
    );

    const fixture = render('content-1');
    expect(gradeFormText(fixture)).toContain('2,50');
    typeGrade(fixture, '2,25');
    click(fixture, 'Guardar');

    expect(service.settle).toHaveBeenCalledWith('corr-1', 22.5, null, undefined);
  });

  it('HU71: with scale 10 a 33,34-point question tops at 3,33, the same maximum on screen', () => {
    pendingValue.set([answer({ points: 33.34, gradeScale: 10 })]);
    service.settle.mockReturnValue(
      of({ correctionId: 'corr-1', pointsObtained: 33.3, challengeGraded: true }),
    );

    const fixture = render('content-1');
    expect(gradeFormText(fixture)).toContain('3,33');
    typeGrade(fixture, '3,33');
    click(fixture, 'Guardar');

    expect(service.settle).toHaveBeenCalledWith('corr-1', 33.3, null, undefined);
  });

  it('rejects an out-of-range grade on screen and sends nothing', () => {
    pendingValue.set([answer()]);

    const fixture = render('content-1');
    typeGrade(fixture, '30');
    click(fixture, 'Guardar');

    expect(service.settle).not.toHaveBeenCalled();
    expect(text(fixture)).toContain('La nota tiene que estar entre 0 y 25,00.');
  });

  it("HU36 CA3: a 403 for someone else's content shows localized copy, not the service message (UUID-014)", () => {
    pendingValue.set([answer()]);
    service.settle.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: { message: 'la correccion es de un contenido ajeno' },
          }),
      ),
    );

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');

    expect(text(fixture)).toContain('No tenés permiso para corregir esta respuesta.');
    expect(text(fixture)).not.toContain('la correccion es de un contenido ajeno');
    expect(service.reload).toHaveBeenCalledTimes(1);
  });

  it('shows the stale callout for a 409 the interceptor wrapped in an ApiError, never its detail', () => {
    pendingValue.set([answer()]);
    const body: ProblemDetails = {
      type: 'https://tpi.utn.frc/errors/conflict',
      title: 'Conflict',
      status: 409,
      detail: 'la correccion ya fue asentada por otro docente',
      instance: '/theoretical-challenge/corrections/c-1',
      requestId: 'r1',
    };
    service.settle.mockReturnValue(throwError(() => new ApiError(body, problemTypeSlug(body))));

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');

    expect(text(fixture)).toContain('estado actual de la respuesta');
    expect(text(fixture)).not.toContain(
      'No pudimos confirmar que la nota se haya guardado. Actualizá el estado de las respuestas antes de volver a intentar.',
    );
    expect(text(fixture)).not.toContain('la correccion ya fue asentada');
    expect(service.reload).toHaveBeenCalledTimes(1);
  });

  it('shows the settle failure for a generic ApiError, never its detail', () => {
    pendingValue.set([answer()]);
    const body: ProblemDetails = {
      type: 'about:blank',
      title: 'Internal Server Error',
      status: 500,
      detail: 'NullPointerException at CorrectionService',
      instance: '/theoretical-challenge/corrections/c-1',
      requestId: 'r1',
    };
    service.settle.mockReturnValue(throwError(() => new ApiError(body, problemTypeSlug(body))));

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');

    expect(text(fixture)).toContain('No se pudo completar la solicitud de corrección.');
    expect(text(fixture)).not.toContain('NullPointerException');
  });

  it('HU82 CA4: marks an answer due soon with text, not only color', () => {
    pendingValue.set([answer({ dueSoon: true })]);

    expect(host(render('content-1')).querySelector('[data-correction]')?.textContent).toContain(
      'Vence pronto',
    );
  });

  describe('the professor deadline and the handoff to the AI (HU96)', () => {
    const counts = (teacherDueAt: string): PendingByContent[] => [
      {
        contentId: 'content-1',
        pending: 1,
        nextDueAt: '2026-10-13T11:00:00Z',
        nextTeacherDueAt: teacherDueAt,
        nextEditableUntil: '2026-10-13T10:50:00Z',
      },
    ];

    const atNoon = (check: () => void): void => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date('2026-10-11T12:00:00Z'));
      try {
        check();
      } finally {
        vi.useRealTimers();
      }
    };

    it('shows only the real cutoff in the bar, not the professor deadline nor the HU82 one', () => {
      atNoon(() => {
        pendingValue.set([answer()]);
        countValue.set(counts('2026-10-11T17:00:00Z'));

        const focus = text(render('content-1'));
        expect(focus).not.toContain('Tu plazo vence');
        expect(focus).toContain('Cierra en 46 h');
      });
    });

    it('leaves only the cutoff once the professor deadline passed', () => {
      atNoon(() => {
        pendingValue.set([answer({ handedToAi: true })]);
        countValue.set(counts('2026-10-11T11:00:00Z'));

        const focus = text(render('content-1'));
        expect(focus).not.toContain('Tu plazo vence');
        expect(focus).toContain('Cierra en 46 h');
      });
    });

    it('marks a handed answer with text, over "Vence pronto"', () => {
      pendingValue.set([answer({ handedToAi: true, dueSoon: true })]);

      const card = host(render('content-1')).querySelector('[data-correction]')?.textContent ?? '';
      expect(card).toContain('En manos de la IA');
      expect(card).not.toContain('Vence pronto');
    });

    it('asks to confirm the AI grade of a handed answer the system will not settle', () => {
      pendingValue.set([answer({ handedToAi: true, suggestion: suggestion() })]);

      const card = host(render('content-1')).querySelector('[data-correction]')?.textContent ?? '';
      expect(card).toContain('Venció tu plazo');
      expect(card).toContain('La IA sugiere una nota, pero necesita que la confirmes');
      expect(card).toContain('la entrega vence sin nota');
      expect(card).not.toContain('No tiene nota sugerida');
      expect(card).not.toContain('Pasó a la IA');
    });

    it('says a grade suggested by key terms is not settled on its own', () => {
      pendingValue.set([
        answer({
          handedToAi: true,
          suggestion: suggestion({
            correctionPath: 'NO_AI',
            aiOutcome: 'NOT_APPLIED',
            reviewReason: 'PARTIAL_COVERAGE',
            justification: null,
          }),
        }),
      ]);

      const card = host(render('content-1')).querySelector('[data-correction]')?.textContent ?? '';
      expect(card).toContain('Hay una nota sugerida por términos clave');
      expect(card).not.toContain('Aceptar 25,00');
    });

    it('divides the suggestion by the points of the question (50, not 100)', () => {
      // A 50-point question with three AI criteria (33,33 % + 33,33 % + 33,34 %), two met.
      // The back sends the suggested points in the question's points: 33,34 of 50.
      pendingValue.set([
        answer({ correctionId: 'a', statement: 'Primera', points: 50, currentScore: 0 }),
        answer({
          correctionId: 'b',
          statement: 'Segunda',
          points: 50,
          suggestion: suggestion({ suggestedPoints: 33.34, score: 0.6668 }),
        }),
      ]);

      const fixture = render('content-1');
      const ai = host(fixture).querySelector('.ai-block')?.textContent ?? '';

      expect(ai).toContain('33,34');
      expect(ai).toContain('/ 50,00');
      expect(ai).toContain('Aceptar 33,34');
      expect(ai).not.toContain('/ 100');
      expect(rows(fixture)[0].textContent).toContain('0,00');
      expect(rows(fixture)[0].textContent).not.toContain('/100');
    });

    it('says a handed answer without a suggestion has none', () => {
      pendingValue.set([
        answer({ handedToAi: true, suggestion: suggestion({ status: 'NO_ORIGIN' }) }),
      ]);

      const card = host(render('content-1')).querySelector('[data-correction]')?.textContent ?? '';
      expect(card).toContain('No tiene nota sugerida');
      expect(card).not.toContain('La IA sugiere una nota');
    });

    it('puts the AI suggestion and its actions in their own box, under the answer; the rubric opens from the bar', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);

      const fixture = render('content-1');
      const root = host(fixture);
      const card = root.querySelector('[data-correction]')!;
      const written = card.querySelector('.answer-box')!;
      const ai = card.querySelector('.ai-block')!;

      expect(ai.querySelector('app-correction-suggestion')).not.toBeNull();
      expect(ai.textContent).toContain('Sugerencia de la IA');
      expect(ai.textContent).toContain('Solo la ves vos');
      expect(ai.textContent).toContain('Aceptar 25,00');
      // The suggestion sits in the centre column, under the answer; the grade card has none of it.
      expect(ai.closest('[data-correction-content]')).not.toBeNull();
      expect(root.querySelector('[data-grading-panel] .ai-block')).toBeNull();
      expect(ai.textContent).toContain('Copiar a la devolución');
      expect(card.querySelector('.grade-row')?.textContent).not.toContain('Aceptar 25,00');
      // The answer comes first, then what the AI says about it.
      expect(written.compareDocumentPosition(ai) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      openRubric(fixture);
      const rubric = root.querySelector('.rubric-panel')!;
      expect(rubric.textContent).toContain('Menciona polimorfismo');
      expect(rubric.closest('[data-correction]')).toBeNull();
    });

    it('leaves the answer alone when there is no rubric nor anything of the AI', () => {
      pendingValue.set([answer({ rubric: null })]);

      const fixture = render('content-1');
      const root = host(fixture);
      openRubric(fixture);
      expect(root.querySelector('.rubric-text')).toBeNull();
      expect(root.querySelector('.ai-block')).toBeNull();
    });

    it('never promises the settling of a settleable suggestion', () => {
      pendingValue.set([
        answer({ handedToAi: true, suggestionSettleable: true, suggestion: suggestion() }),
      ]);

      const card = host(render('content-1')).querySelector('[data-correction]')?.textContent ?? '';
      expect(card).toContain('Pasó a la IA');
      expect(card).toContain('solo si todas las respuestas pendientes de su entrega');
      expect(card).not.toContain('Venció tu plazo');
    });

    it('shows nothing of the handoff before it happens', () => {
      pendingValue.set([answer({ suggestion: suggestion(), suggestionSettleable: false })]);

      const card = host(render('content-1')).querySelector('[data-correction]')?.textContent ?? '';
      expect(card).not.toContain('En manos de la IA');
      expect(card).not.toContain('Venció tu plazo');
      expect(card).not.toContain('Pasó a la IA');
    });

    it('recognizes the cutoff 409 as the service sends it: a problem the interceptor wraps', () => {
      pendingValue.set([answer({ handedToAi: true })]);
      const body: ProblemDetails = {
        type: 'about:blank',
        title: 'Conflict',
        status: 409,
        detail: CORRECTION_EXPIRED_MESSAGE,
        code: 'THEORY_CORRECTION_DEADLINE_PASSED',
        instance: '/theoretical-challenge/corrections/corr-1',
        requestId: 'r1',
      };
      service.settle.mockReturnValue(throwError(() => new ApiError(body, problemTypeSlug(body))));

      const fixture = render('content-1');
      typeGrade(fixture, '10');
      click(fixture, 'Guardar');

      expect(text(fixture)).toContain('Venció el plazo de corrección');
      expect(text(fixture)).toContain('Terminó el plazo para guardar notas');
      expect(text(fixture)).not.toContain('Esa respuesta ya no está en tu cola');
      expect(service.reload).toHaveBeenCalled();
    });

    it('moves its clock and reads the queue again when the professor deadline passes', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(new Date('2026-10-11T16:59:30Z'));
      try {
        pendingValue.set([answer()]);
        countValue.set(counts('2026-10-11T17:00:00Z'));

        const fixture = render('content-1');

        vi.advanceTimersByTime(60_000);
        fixture.detectChanges();
        expect(service.reload).toHaveBeenCalledTimes(1);

        // Once more after the service's sweep surely marked the handoff.
        vi.advanceTimersByTime(120_000);
        expect(service.reload).toHaveBeenCalledTimes(2);
      } finally {
        vi.useRealTimers();
      }
    });

    it('reads the queue again now and then while an answer waits, since the count keeps the closest deadline', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(new Date('2026-10-11T17:10:00Z'));
      try {
        // Two submissions of one content: the first was handed at 17:00 and keeps the minimum.
        pendingValue.set([
          answer({ handedToAi: true }),
          answer({ correctionId: 'corr-2', handedToAi: false }),
        ]);
        countValue.set(counts('2026-10-11T17:00:00Z'));
        render('content-1');

        vi.advanceTimersByTime(240_000);
        expect(service.reload).not.toHaveBeenCalled();
        vi.advanceTimersByTime(60_000);
        expect(service.reload).toHaveBeenCalledTimes(1);

        // Handed answers still wait for the cutoff: reading again goes on.
        pendingValue.set([answer({ handedToAi: true })]);
        vi.advanceTimersByTime(300_000);
        expect(service.reload).toHaveBeenCalledTimes(2);
      } finally {
        vi.useRealTimers();
      }
    });

    it('reads the queue again when the real cutoff passes, with every answer already handed', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(new Date('2026-10-13T10:49:30Z'));
      try {
        pendingValue.set([answer({ handedToAi: true })]);
        countValue.set(counts('2026-10-11T17:00:00Z'));
        render('content-1');

        vi.advanceTimersByTime(60_000);
        expect(service.reload).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('stops reading again once nothing is pending', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(new Date('2026-10-11T17:10:00Z'));
      try {
        pendingValue.set([answer()]);
        countValue.set(counts('2026-10-11T17:00:00Z'));
        const fixture = render('content-1');
        service.settle.mockReturnValue(
          of({ correctionId: 'corr-1', pointsObtained: 10, challengeGraded: true }),
        );
        typeGrade(fixture, '10');
        click(fixture, 'Guardar');
        service.reload.mockClear();

        vi.advanceTimersByTime(900_000);
        expect(service.reload).not.toHaveBeenCalled();
      } finally {
        vi.useRealTimers();
      }
    });

    it('keeps retrying, without reading the groups, when the counts failed', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      vi.setSystemTime(new Date('2026-10-11T17:10:00Z'));
      try {
        pendingValue.set([answer({ handedToAi: true })]);
        render('content-1');
        countError.set(new Error('counts failed'));

        expect(() => vi.advanceTimersByTime(300_000)).not.toThrow();
        expect(service.reload).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(300_000);
        expect(service.reload).toHaveBeenCalledTimes(2);
      } finally {
        vi.useRealTimers();
      }
    });

    it('explains the 409 of the cutoff without saying the attempt closed', () => {
      pendingValue.set([answer({ handedToAi: true })]);
      service.settle.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: {
                code: 'THEORY_CORRECTION_DEADLINE_PASSED',
                message: CORRECTION_EXPIRED_MESSAGE,
              },
            }),
        ),
      );

      const fixture = render('content-1');
      typeGrade(fixture, '10');
      click(fixture, 'Guardar');

      expect(text(fixture)).toContain('Terminó el plazo para guardar notas');
      expect(text(fixture)).not.toContain('El intento ya se cerró');
    });
  });

  it('HU82 CA7: a grade sent after the deadline is explained as an alert and the queue reloads', () => {
    pendingValue.set([answer()]);
    service.settle.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'THEORY_CORRECTION_DEADLINE_PASSED',
              message: CORRECTION_EXPIRED_MESSAGE,
            },
          }),
      ),
    );

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');

    expect(text(fixture)).toContain('Venció el plazo de corrección');
    expect(host(fixture).querySelector('[role="alert"]')).not.toBeNull();
    expect(service.reload).toHaveBeenCalled();
  });

  it('keeps a 400 from the service under the answer, without reloading (UUID-014)', () => {
    pendingValue.set([answer()]);
    service.settle.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: { message: 'la nota tiene que estar entre 0 y 25.00' },
          }),
      ),
    );

    const fixture = render('content-1');
    typeGrade(fixture, '10');
    click(fixture, 'Guardar');

    expect(text(fixture)).toContain('No se pudo completar la solicitud de corrección.');
    expect(text(fixture)).not.toContain('la nota tiene que estar entre 0 y 25.00');
    expect(service.reload).not.toHaveBeenCalled();
  });

  it.each([0, 403, 404, 409])(
    'refreshes the queue after refused or uncertain writes (%s)',
    status => {
      pendingValue.set([answer()]);
      service.settle.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
      const fixture = render('content-1');
      typeGrade(fixture, '10');
      click(fixture, 'Guardar');
      expect(service.reload).toHaveBeenCalledTimes(1);
      expect(text(fixture)).not.toContain('Venció el plazo de corrección');
    },
  );

  describe('moving between answers (HU123)', () => {
    it('allows leaving a clean page and asks before discarding an unsaved correction', async () => {
      pendingValue.set([answer()]);
      const fixture = render('content-1');
      const page = fixture.componentInstance as ManualCorrectionPageComponent & {
        canLeave(): boolean | Promise<boolean>;
        confirmLeave(): void;
        cancelLeave(): void;
      };
      expect(page.canLeave()).toBe(true);
      typeGrade(fixture, '0');
      const cancelled = page.canLeave();
      fixture.detectChanges();
      expect(text(fixture)).toContain('¿Salir sin guardar la corrección?');
      page.cancelLeave();
      expect(await cancelled).toBe(false);
      const confirmed = page.canLeave();
      page.confirmLeave();
      expect(await confirmed).toBe(true);
    });

    it('protects a feedback-only draft but allows leaving after the correction is saved', () => {
      pendingValue.set([answer()]);
      const fixture = render('content-1');
      const page = fixture.componentInstance as ManualCorrectionPageComponent & {
        canLeave(): boolean | Promise<boolean>;
        cancelLeave(): void;
      };
      typeFeedback(fixture, 'Do not lose this feedback');
      expect(page.canLeave()).toBeInstanceOf(Promise);
      page.cancelLeave();
      service.settle.mockReturnValue(
        of({ correctionId: 'corr-1', pointsObtained: 10, challengeGraded: true }),
      );
      typeGrade(fixture, '10');
      click(fixture, 'Guardar');
      expect(page.canLeave()).toBe(true);
    });

    it('keeps the current draft when returning to the queue and reopening the challenge', () => {
      pendingValue.set([answer(), answer({ correctionId: 'corr-2' })]);
      const fixture = render('content-1');
      typeGrade(fixture, '12');
      typeFeedback(fixture, 'An explanation to retain');
      fixture.componentRef.setInput('content', undefined);
      fixture.detectChanges();
      fixture.componentRef.setInput('content', 'content-1');
      fixture.detectChanges();
      const grade = fixture.debugElement
        .query(By.css('app-correction-grade-form'))
        .query(By.directive(GenericInput)).componentInstance as GenericInput;
      const feedback = fixture.debugElement.query(By.directive(GenericTextarea))
        .componentInstance as GenericTextarea;
      expect(grade.value()).toBe('12');
      expect(feedback.value()).toBe('An explanation to retain');
      expect(host(fixture).querySelectorAll('app-correction-grade-form').length).toBe(1);
    });

    it('reconciles an answer removed by a refresh without displaying stale controls', () => {
      pendingValue.set([
        answer(),
        answer({ correctionId: 'corr-2', statement: 'Next remaining question' }),
      ]);
      const fixture = render('content-1');
      typeGrade(fixture, '12');
      pendingValue.set([answer({ correctionId: 'corr-2', statement: 'Next remaining question' })]);
      fixture.detectChanges();
      expect(
        host(fixture).querySelector('[data-correction]')?.getAttribute('data-correction'),
      ).toBe('corr-2');
      expect(text(fixture)).toContain('Next remaining question');
      const input = fixture.debugElement
        .query(By.css('app-correction-grade-form'))
        .query(By.directive(GenericInput)).componentInstance as GenericInput;
      expect(input.value()).toBe('');
    });

    it('stays on the current answer and retains its draft when saving fails', () => {
      pendingValue.set([answer(), answer({ correctionId: 'corr-2' })]);
      service.settle.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
      const fixture = render('content-1');
      typeGrade(fixture, '12');
      typeFeedback(fixture, 'Keep this feedback');
      click(fixture, 'Guardar');
      expect(
        host(fixture).querySelector('[data-correction]')?.getAttribute('data-correction'),
      ).toBe('corr-1');
      const input = fixture.debugElement
        .query(By.css('app-correction-grade-form'))
        .query(By.directive(GenericInput)).componentInstance as GenericInput;
      const feedback = fixture.debugElement.query(By.directive(GenericTextarea))
        .componentInstance as GenericTextarea;
      expect(input.value()).toBe('12');
      expect(feedback.value()).toBe('Keep this feedback');
    });

    const three = (): PendingCorrection[] => [
      answer({ correctionId: 'a', statement: 'Primera' }),
      answer({ correctionId: 'b', statement: 'Segunda' }),
      answer({ correctionId: 'c', statement: 'Tercera' }),
    ];

    it('shows only the active answer and one grading form', () => {
      pendingValue.set(three());

      const fixture = render('content-1');
      const rows = [...host(fixture).querySelectorAll('[data-correction]')];

      expect(rows.map(row => row.getAttribute('data-correction'))).toEqual(['a']);
      expect(text(fixture)).not.toContain('Segunda');
      expect(host(fixture).querySelectorAll('app-correction-grade-form').length).toBe(1);
      expect(text(fixture)).toContain('Guardar y continuar');
    });

    it('puts the answers to the same question under one statement', () => {
      pendingValue.set([
        answer({ correctionId: 'a', statement: 'Misma pregunta' }),
        answer({ correctionId: 'b', statement: 'Misma pregunta' }),
        answer({ correctionId: 'c', statement: 'Otra pregunta' }),
      ]);

      const root = host(render('content-1'));
      const questions = [...root.querySelectorAll('.question')];

      expect(questions.length).toBe(1);
      expect(questions[0].querySelectorAll('[data-correction]').length).toBe(1);
      expect(root.querySelector('.focus-bar')?.textContent).toContain('Misma pregunta');
    });

    it('keeps apart two questions that repeat the statement with another rubric', () => {
      pendingValue.set([
        answer({ correctionId: 'a', statement: 'Igual', rubric: 'Rúbrica uno' }),
        answer({ correctionId: 'b', statement: 'Igual', rubric: 'Rúbrica dos' }),
      ]);

      const fixture = render('content-1');
      openRubric(fixture);
      expect(text(fixture)).toContain('Rúbrica uno');
      expect(text(fixture)).not.toContain('Rúbrica dos');
      service.settle.mockReturnValue(
        of({ correctionId: 'a', pointsObtained: 10, challengeGraded: false }),
      );
      typeGrade(fixture, '10');
      click(fixture, 'Guardar');
      expect(host(fixture).querySelector('.rubric-panel')?.textContent).toContain('Rúbrica dos');
    });

    it('follows the first pending answer and reads the graded one from its chip', () => {
      pendingValue.set([
        answer({
          correctionId: 'a',
          statement: 'Primera',
          currentScore: 20,
          teacherFeedback: 'Bien explicado',
        }),
        answer({ correctionId: 'b', statement: 'Segunda' }),
      ]);

      const fixture = render('content-1');

      // The graded answer shows as a chip with its points; the workspace has the pending one.
      expect(rows(fixture)[0].textContent).toContain('20,00');
      expect(
        host(fixture).querySelector('[data-correction]')?.getAttribute('data-correction'),
      ).toBe('b');
      expect(host(fixture).querySelectorAll('app-correction-grade-form').length).toBe(1);
    });

    it('settling one answer leaves the others in place and moves the focus to the grade of the next one', async () => {
      pendingValue.set(three());
      service.settle.mockReturnValue(
        of({ correctionId: 'a', pointsObtained: 10, challengeGraded: false }),
      );

      const fixture = render('content-1');
      typeGrade(fixture, '10');
      click(fixture, 'Guardar');
      await fixture.whenStable();

      expect(host(fixture).querySelectorAll('[data-correction]').length).toBe(1);
      expect(rows(fixture)[0].textContent).toContain('10,00');
      const focused = document.activeElement as HTMLElement;
      expect(focused.tagName).toBe('INPUT');
      expect(focused.closest('[data-correction]')?.getAttribute('data-correction')).toBe('b');
    });

    it('says the challenge is done once every answer is graded', () => {
      pendingValue.set([answer({ currentScore: 20 })]);

      const fixture = render('content-1');
      expect(text(fixture)).toContain('¡Listo! Corregiste todas las respuestas de este desafío');
      expect(text(fixture)).not.toContain('Seguir con');
    });

    it('offers the next challenge with answers waiting once this one is done', () => {
      pendingValue.set([
        answer({ currentScore: 20 }),
        answer({ correctionId: 'corr-2', contentId: 'content-2' }),
      ]);

      const fixture = render('content-1');
      const next = [...host(fixture).querySelectorAll('generic-empty-state a')].find(link =>
        link.textContent?.includes('Seguir con'),
      );
      expect(next?.getAttribute('href')).toContain('content=content-2');
      // Both ways out share one spaced row, so they do not render glued together.
      expect(next?.closest('.done-actions')?.querySelectorAll('a').length).toBe(2);
      const actions = next?.parentElement?.querySelectorAll('a');
      expect(actions?.[0]?.textContent).toContain('Volver a calificaciones');
      expect(actions?.[1]).toBe(next);
    });
  });

  describe('the answer strip, editing and feedback', () => {
    const mixed = (): PendingCorrection[] => [
      answer({
        correctionId: 'a',
        statement: 'Primera',
        currentScore: 20,
        teacherFeedback: 'Bien',
      }),
      answer({ correctionId: 'b', statement: 'Primera' }),
      answer({ correctionId: 'c', statement: 'Primera' }),
    ];

    it('draws one rail row per answer, with the score of the graded ones and a state that is not only color', () => {
      pendingValue.set(mixed());

      const fixture = render('content-1');
      const all = rows(fixture);

      expect(all.length).toBe(3);
      expect(all[0].textContent).toContain('Respuesta 1');
      expect(all[0].textContent).toContain('20,00');
      expect(all[0].getAttribute('aria-label')).toContain('corregida');
      expect(all[0].getAttribute('data-state')).toBe('done');
      expect(all[1].textContent).not.toContain('20,00');
      expect(all[1].getAttribute('aria-label')).toContain('pendiente');
      expect(all[1].getAttribute('data-state')).toBe('pending');
      // The first pending answer is the current one by default.
      expect(all.map(row => row.getAttribute('aria-current'))).toEqual([null, 'true', null]);
      expect(host(fixture).querySelector('.answer-rail')?.getAttribute('aria-label')).toBeTruthy();
    });

    it('names each row after its student and marks the answers to review', () => {
      pendingValue.set([
        answer({ correctionId: 'a', studentId: 's-1' }),
        answer({
          correctionId: 'b',
          studentId: 's-2',
          suggestion: suggestion({ suspectAnswer: true }),
        }),
      ]);

      const all = rows(render('content-1'));

      expect(all[0].textContent).toContain('Ada Lovelace');
      expect(all[0].getAttribute('data-state')).toBe('pending');
      expect(all[1].getAttribute('data-state')).toBe('flagged');
      expect(all[1].getAttribute('aria-label')).toContain('revisar');
    });

    it('narrows the rail to the pending answers, keeping the one on screen', () => {
      pendingValue.set(mixed());

      const fixture = render('content-1');
      const pendingOnly = [
        ...host(fixture).querySelectorAll<HTMLButtonElement>(
          '.answer-rail generic-segmented button',
        ),
      ].find(button => button.textContent?.includes('Pendientes'));
      press(fixture, pendingOnly);

      // The graded first answer leaves the rail; the second (current) and third stay.
      expect(rows(fixture).length).toBe(2);
      expect(rows(fixture)[0].getAttribute('aria-current')).toBe('true');
    });

    it('leaves the counters, the position and Anterior / Siguiente out of the bar: the rail has them', () => {
      pendingValue.set([
        answer({ correctionId: 'a', suggestion: suggestion({ suspectAnswer: true }) }),
        answer({ correctionId: 'b' }),
      ]);

      const bar = host(render('content-1')).querySelector('.focus-bar')!;

      expect(bar.textContent).not.toContain('corregidas');
      expect(bar.textContent).not.toContain('para revisar');
      expect(bar.textContent).not.toContain('Respuesta 1 de 2');
      expect(
        bar.querySelector('generic-progress, [data-answer-prev], [data-answer-next]'),
      ).toBeNull();
    });

    it('marks its own way back, so the shell does not draw a second one above the bar', () => {
      pendingValue.set(mixed());

      const back = host(render('content-1')).querySelectorAll('.focus-bar a[data-own-back]');

      expect(back.length).toBe(1);
    });

    it('centres the filter over the rail', () => {
      pendingValue.set(mixed());

      const filter = host(render('content-1')).querySelector<HTMLElement>('.rail-filter')!;

      expect(getComputedStyle(filter).justifySelf).toBe('center');
    });

    it('shows the answer of the row that is pressed', () => {
      pendingValue.set(mixed());

      const fixture = render('content-1');
      press(fixture, rows(fixture)[2]);

      expect(shown(fixture)).toBe('c');
      expect(rows(fixture)[2].getAttribute('aria-current')).toBe('true');
      expect(rows(fixture)[1].getAttribute('aria-current')).toBeNull();
    });

    it('re-opens a graded answer with its grade and feedback, asking for the reason to change it', () => {
      pendingValue.set(mixed());
      service.settle.mockReturnValue(
        of({ correctionId: 'a', pointsObtained: 15, challengeGraded: false }),
      );

      const fixture = render('content-1');
      press(fixture, rows(fixture)[0]);

      expect(shown(fixture)).toBe('a');
      const grade = fixture.debugElement
        .query(By.css('app-correction-grade-form'))
        .query(By.directive(GenericInput)).componentInstance as GenericInput;
      const [feedback, reason] = fixture.debugElement
        .queryAll(By.directive(GenericTextarea))
        .map(element => element.componentInstance as GenericTextarea);
      expect(grade.value()).toBe('20,00');
      expect(feedback.value()).toBe('Bien');
      expect(text(fixture)).toContain('Guardar cambio');

      // Without the reason of the change the grade is not sent (HU34).
      typeGrade(fixture, '15');
      click(fixture, 'Guardar cambio');
      expect(service.settle).not.toHaveBeenCalled();
      expect(text(fixture)).toContain('Escribí el motivo de la modificación.');

      reason.value.set('Corregí la nota');
      fixture.detectChanges();
      click(fixture, 'Guardar cambio');
      expect(service.settle).toHaveBeenCalledWith('a', 15, 'Corregí la nota', 'Bien');
      // The edited answer stays on screen with its new points.
      expect(shown(fixture)).toBe('a');
      expect(rows(fixture)[0].textContent).toContain('15,00');
    });

    it('confirms a save in a polite live region and says which answer comes next', () => {
      pendingValue.set(mixed());
      service.settle.mockReturnValue(
        of({ correctionId: 'b', pointsObtained: 7, challengeGraded: false }),
      );

      const fixture = render('content-1');
      const region = host(fixture).querySelector('.save-confirmation')!;
      expect(region.getAttribute('role')).toBe('status');
      expect(region.textContent?.trim()).toBe('');

      typeGrade(fixture, '7');
      click(fixture, 'Guardar');

      expect(region.textContent).toContain('Guardada: 7,00 de 25,00. Ahora respuesta 3 de 3.');
    });

    it('confirms the last save without promising a next answer', () => {
      pendingValue.set([answer()]);
      service.settle.mockReturnValue(
        of({ correctionId: 'corr-1', pointsObtained: 7, challengeGraded: false }),
      );

      const fixture = render('content-1');
      typeGrade(fixture, '7');
      click(fixture, 'Guardar');

      expect(host(fixture).querySelector('.save-confirmation')?.textContent).toContain(
        'Guardada: 7,00 de 25,00. No quedan respuestas pendientes.',
      );
    });

    it('opens the whole statement and the rubric from the bar, above the answer', () => {
      pendingValue.set(mixed());

      const fixture = render('content-1');
      const root = host(fixture);
      const toggle = root.querySelector<HTMLButtonElement>('[data-rubric-toggle]')!;

      expect(toggle.textContent).toContain('Enunciado');
      expect(toggle.textContent).not.toContain('Tu rúbrica');
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(root.querySelector('.rubric-panel')).toBeNull();

      press(fixture, toggle);

      const panel = root.querySelector('.rubric-panel')!;
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(panel.textContent).toContain('Primera');
      // The rubric text reads as the model answer.
      expect(panel.textContent).toContain('Respuesta modelo');
      expect(panel.textContent).not.toContain('Tu rúbrica');
      expect(panel.textContent).toContain('Menciona polimorfismo');
      expect(root.querySelector('.correction-editor .rubric-panel')).toBeNull();
      expect(
        panel.compareDocumentPosition(root.querySelector('[data-correction]')!) &
          Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();

      press(fixture, toggle);
      expect(root.querySelector('.rubric-panel')).toBeNull();
    });

    it('names the question in the bar: its number and its statement on one line, without its worth', () => {
      pendingValue.set([
        answer({ correctionId: 'a' }),
        answer({ correctionId: 'b', statement: 'Otra pregunta' }),
      ]);

      const fixture = render('content-1');
      const question = host(fixture).querySelector('.bar-question')!;
      const number = (): string =>
        question.querySelector('[data-question-number]')?.textContent?.trim() ?? '';

      expect(number()).toBe('1.');
      expect(question.textContent).not.toContain('Pregunta 1');
      expect(question.querySelector('.statement-text')?.textContent).toContain(
        'Explique la herencia',
      );
      expect(question.querySelector('.statement-text')?.classList.contains('is-clamped')).toBe(
        true,
      );
      expect(question.textContent).not.toContain('Máx.');

      press(fixture, rows(fixture)[1]);
      expect(number()).toBe('2.');
      expect(question.textContent).toContain('Otra pregunta');
    });

    it('shows the code of the statement in the panel, not in the bar', () => {
      pendingValue.set([answer({ statement: '¿Qué imprime?\n\n```java\nprint(6);\n```' })]);

      const fixture = render('content-1');
      const root = host(fixture);

      expect(root.querySelector('.bar-question')?.textContent).toContain('¿Qué imprime?');
      expect(root.querySelector('generic-code-block')).toBeNull();
      openRubric(fixture);
      expect(root.querySelector('.rubric-panel generic-code-block')).not.toBeNull();
    });

    it('shows the whole answer with no scroll of its own', () => {
      pendingValue.set([answer()]);

      const written = host(render('content-1')).querySelector<HTMLElement>('.answer-text')!;
      const style = getComputedStyle(written);

      expect(style.maxHeight).toBe('none');
      expect(style.overflowY).not.toBe('auto');
      expect(written.hasAttribute('tabindex')).toBe(false);
    });

    it('keeps the heading levels sequential, from the title of the bar down', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);

      const levels = [...host(render('content-1')).querySelectorAll('h1,h2,h3,h4,h5,h6')].map(
        heading => Number(heading.tagName.slice(1)),
      );

      expect(levels[0]).toBe(2);
      levels.forEach((level, index) => {
        if (index > 0) {
          expect(level - Math.max(...levels.slice(0, index))).toBeLessThanOrEqual(1);
        }
      });
    });

    it('shows every status badge, none hidden behind a tooltip', () => {
      pendingValue.set([
        answer({
          dueSoon: true,
          integrityFlags: 2,
          suggestion: suggestion({ suspectAnswer: true }),
        }),
      ]);

      const head = host(render('content-1')).querySelector('.answer-head')!;

      expect(head.querySelectorAll('generic-badge').length).toBe(3);
      expect(head.textContent).toContain('Sospechosa');
      expect(head.querySelector('app-integrity-flags-badge')).not.toBeNull();
      expect(head.textContent).not.toContain('+2');
    });
  });

  describe('the AI suggestion (HU123)', () => {
    const confirmModal = (
      fixture: ComponentFixture<ManualCorrectionPageComponent>,
    ): GenericConfirmModal | undefined =>
      fixture.debugElement.query(By.directive(GenericConfirmModal))?.componentInstance as
        GenericConfirmModal | undefined;

    it('HU96: asks before accepting, then settles the suggestion with the feedback written', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);
      service.acceptSuggestion.mockReturnValue(
        of({ correctionId: 'corr-1', pointsObtained: 25, challengeGraded: false }),
      );

      const fixture = render('content-1');
      typeFeedback(fixture, 'Muy bien.');
      click(fixture, 'Aceptar 25,00');

      expect(service.acceptSuggestion).not.toHaveBeenCalled();
      expect(text(fixture)).toContain('¿Asentar la nota que sugiere la IA?');
      expect(text(fixture)).toContain('Se asienta 25,00 / 25,00');

      confirmModal(fixture)?.confirmed.emit();
      fixture.detectChanges();

      expect(service.acceptSuggestion).toHaveBeenCalledWith('corr-1', 'Muy bien.');
      expect(service.reload).toHaveBeenCalled();
      expect(confirmModal(fixture)).toBeUndefined();
    });

    it('HU96: sends nothing when the acceptance is cancelled', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);

      const fixture = render('content-1');
      click(fixture, 'Aceptar 25,00');
      confirmModal(fixture)?.cancelled.emit();
      fixture.detectChanges();

      expect(service.acceptSuggestion).not.toHaveBeenCalled();
      expect(confirmModal(fixture)).toBeUndefined();
    });

    it('offers no acceptance for a suggestion by key terms, but still shows what it found', () => {
      pendingValue.set([
        answer({
          suggestion: suggestion({
            correctionPath: 'NO_AI',
            aiOutcome: 'NOT_APPLIED',
            reviewReason: 'PARTIAL_COVERAGE',
            justification: null,
            matchedTerms: ['pila'],
            missingTerms: ['cola'],
          }),
        }),
      ]);

      const fixture = render('content-1');

      expect(text(fixture)).toContain('Por términos clave');
      expect(text(fixture)).toContain('pila');
      expect(text(fixture)).not.toContain('Aceptar 25,00');
      expect(text(fixture)).not.toContain('Copiar a la devolución');
    });

    /** An answer whose suggestion comes from the key terms, with the AI left out. */
    const byTerms = (): PendingCorrection =>
      answer({
        suggestion: suggestion({
          correctionPath: 'NO_AI',
          aiOutcome: 'NOT_APPLIED',
          reviewReason: 'PARTIAL_COVERAGE',
          justification: null,
          matchedTerms: ['pila'],
          missingTerms: ['cola'],
        }),
      });

    it('titles the card by who suggested it: the AI, or the key terms', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);
      const fixture = render('content-1');
      expect(host(fixture).querySelector('[data-ai-title]')?.textContent).toContain(
        'Sugerencia de la IA',
      );

      pendingValue.set([byTerms()]);
      fixture.detectChanges();
      const title = host(fixture).querySelector('[data-ai-title]')?.textContent ?? '';
      expect(title).toContain('Sugerencia por términos clave');
      expect(title).not.toContain('Sugerencia de la IA');
    });

    it('fills the grade field with the points suggested by key terms, without saving them', () => {
      pendingValue.set([byTerms()]);

      const fixture = render('content-1');
      click(fixture, 'Aceptar sugerencia');

      const form = fixture.debugElement.query(By.css('app-correction-grade-form'));
      expect(
        (form.query(By.directive(GenericInput)).componentInstance as GenericInput).value(),
      ).toBe('25,00');
      expect(service.settle).not.toHaveBeenCalled();
      expect(service.acceptSuggestion).not.toHaveBeenCalled();
    });

    it('offers "Aceptar sugerencia" only for a suggestion by key terms', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);

      expect(host(render('content-1')).querySelector('[data-accept-terms]')).toBeNull();
    });

    it('offers no acceptance for a suggestion to review', () => {
      pendingValue.set([answer({ suggestion: suggestion({ reviewReason: 'REVIEW' }) })]);

      const fixture = render('content-1');

      expect(text(fixture)).toContain('La IA no pudo decidir: revisala vos.');
      expect(text(fixture)).not.toContain('Aceptar 25,00');
    });

    it('copies the justification into an empty feedback, and asks first when there is text', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);

      const fixture = render('content-1');
      click(fixture, 'Copiar a la devolución');
      const textarea = fixture.debugElement.query(By.directive(GenericTextarea))
        .componentInstance as GenericTextarea;
      expect(textarea.value()).toBe('Define la herencia y da un ejemplo.');

      typeFeedback(fixture, 'Mi texto');
      click(fixture, 'Copiar a la devolución');
      expect(fixture.debugElement.query(By.directive(GenericConfirmModal))).not.toBeNull();
      expect(textarea.value()).toBe('Mi texto');
    });

    it('warns about a suspicious answer, whatever the suggestion says', () => {
      pendingValue.set([answer({ suggestion: suggestion({ suspectAnswer: true }) })]);

      expect(text(render('content-1'))).toContain('Respuesta sospechosa');
    });
  });

  describe('a new AI analysis of the suggestion', () => {
    const offered = (overrides: Partial<Reanalysis> = {}): Reanalysis => ({
      status: null,
      count: 0,
      max: 3,
      available: true,
      unavailableReason: null,
      ...overrides,
    });

    const reanalysisBlock = (
      fixture: ComponentFixture<ManualCorrectionPageComponent>,
    ): HTMLElement | null => host(fixture).querySelector('app-correction-reanalysis');

    const contextField = (
      fixture: ComponentFixture<ManualCorrectionPageComponent>,
    ): GenericTextarea | undefined =>
      fixture.debugElement
        .queryAll(By.directive(GenericTextarea))
        .map(element => element.componentInstance as GenericTextarea)
        .find(textarea => textarea.label().includes('Contexto para la IA'));

    const acceptButton = (
      fixture: ComponentFixture<ManualCorrectionPageComponent>,
    ): HTMLButtonElement | null | undefined =>
      [...host(fixture).querySelectorAll('generic-button')]
        .find(element => element.textContent?.includes('Aceptar 25,00'))
        ?.querySelector('button');

    const conflict = (code: string, params?: Record<string, unknown>): ApiError => {
      const body: ProblemDetails = {
        type: 'about:blank',
        title: 'Conflict',
        status: 409,
        detail: 'detalle interno del servicio',
        code,
        ...(params ? { params } : {}),
        instance: '/theoretical-challenge/corrections/corr-1/reanalyze',
        requestId: 'r1',
      };
      return new ApiError(body, problemTypeSlug(body));
    };

    const registered = offered({
      status: 'REQUESTED',
      count: 1,
      available: false,
      unavailableReason: 'IN_PROGRESS',
    });

    it('looks as before with a service that does not send it: no action, no state', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);

      const fixture = render('content-1');

      expect(reanalysisBlock(fixture)).toBeNull();
      expect(text(fixture)).not.toContain('Nuevo análisis');
      expect(acceptButton(fixture)?.disabled).toBe(false);
    });

    it('offers the action only when the service says it would be accepted', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);
      expect(text(render('content-1'))).toContain('Nuevo análisis');

      for (const unavailableReason of ['NO_AI_RESULT', 'IN_PROGRESS', 'NO_SUGGESTION']) {
        pendingValue.set([
          answer({
            suggestion: suggestion(),
            reanalysis: offered({ available: false, unavailableReason }),
          }),
        ]);
        expect(text(render('content-1'))).not.toContain('Nuevo análisis');
      }
    });

    it('hides the action from a person who cannot correct', () => {
      TestBed.inject(AuthService).currentUser.set({ role: 'GESTOR' } as never);
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);

      expect(text(render('content-1'))).not.toContain('Nuevo análisis');
    });

    it('hides the action from an answer handed to the AI or already graded', () => {
      pendingValue.set([
        answer({ suggestion: suggestion(), reanalysis: offered(), handedToAi: true }),
      ]);
      expect(text(render('content-1'))).not.toContain('Nuevo análisis');

      pendingValue.set([
        answer({ suggestion: suggestion(), reanalysis: offered(), currentScore: 20 }),
      ]);
      expect(text(render('content-1'))).not.toContain('Nuevo análisis');
    });

    it('says the limit was reached instead of offering the action', () => {
      pendingValue.set([
        answer({
          suggestion: suggestion(),
          reanalysis: offered({
            status: 'COMPLETED',
            count: 3,
            available: false,
            unavailableReason: 'LIMIT_REACHED',
          }),
        }),
      ]);

      const fixture = render('content-1');

      expect(text(fixture)).toContain('Ya se usaron los 3 nuevos análisis de esta respuesta.');
      expect(text(fixture)).not.toContain('Nuevo análisis');
    });

    it('offers it in the AI card when the AI failed with nothing by key terms', () => {
      pendingValue.set([
        answer({
          suggestion: suggestion({
            aiOutcome: 'UNAVAILABLE',
            reviewReason: 'REVIEW',
            correct: null,
            suggestedPoints: null,
            justification: null,
          }),
          reanalysis: offered(),
        }),
      ]);

      const fixture = render('content-1');

      expect(host(fixture).querySelector('.ai-note')).toBeNull();
      expect(host(fixture).querySelector('.ai-block')?.textContent).toContain(
        'La IA no pudo corregir esta respuesta',
      );
      expect(text(fixture)).toContain('Nuevo análisis');
    });

    it('asks without a context, then shows it running and keeps the old suggestion unaccepted', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);
      service.reanalyze.mockReturnValue(of(registered));

      const fixture = render('content-1');
      click(fixture, 'Nuevo análisis');
      expect(contextField(fixture)).toBeDefined();
      click(fixture, 'Re-analizar');

      expect(service.reanalyze).toHaveBeenCalledWith('corr-1', undefined);
      expect(service.reload).toHaveBeenCalled();
      expect(contextField(fixture)).toBeUndefined();
      expect(text(fixture)).toContain('Re-analizando con IA…');
      expect(text(fixture)).toContain('Define la herencia y da un ejemplo.');
      expect(acceptButton(fixture)?.disabled).toBe(true);
      expect(text(fixture)).toContain('Pedimos un nuevo análisis a la IA.');
    });

    it('sends the context written for the AI', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);
      service.reanalyze.mockReturnValue(of(registered));

      const fixture = render('content-1');
      click(fixture, 'Nuevo análisis');
      const field = contextField(fixture);
      expect(field?.maxLength()).toBe(1000);
      field?.value.set('Pedía solo dos ejemplos.');
      fixture.detectChanges();
      click(fixture, 'Re-analizar');

      expect(service.reanalyze).toHaveBeenCalledWith('corr-1', 'Pedía solo dos ejemplos.');
    });

    it('sends nothing when the panel is cancelled', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);

      const fixture = render('content-1');
      click(fixture, 'Nuevo análisis');
      click(fixture, 'Cancelar');

      expect(service.reanalyze).not.toHaveBeenCalled();
      expect(contextField(fixture)).toBeUndefined();
      expect(text(fixture)).toContain('Nuevo análisis');
    });

    it('drops the context written when the panel is cancelled: leaving asks nothing', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);

      const fixture = render('content-1');
      const page = fixture.componentInstance as ManualCorrectionPageComponent & {
        canLeave(): boolean | Promise<boolean>;
      };
      click(fixture, 'Nuevo análisis');
      contextField(fixture)?.value.set('Pedía dos ejemplos.');
      fixture.detectChanges();
      expect(page.canLeave()).not.toBe(true);

      click(fixture, 'Cancelar');
      expect(page.canLeave()).toBe(true);

      click(fixture, 'Nuevo análisis');
      expect(contextField(fixture)?.value()).toBe('');
    });

    it('closes the panel and drops its context when a read says it is no longer available', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);

      const fixture = render('content-1');
      click(fixture, 'Nuevo análisis');
      contextField(fixture)?.value.set('Pedía dos ejemplos.');
      fixture.detectChanges();

      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: registered })]);
      fixture.detectChanges();
      expect(contextField(fixture)).toBeUndefined();

      pendingValue.set([
        answer({ suggestion: suggestion(), reanalysis: offered({ status: 'FAILED', count: 1 }) }),
      ]);
      fixture.detectChanges();
      expect(contextField(fixture)).toBeUndefined();
      expect(text(fixture)).toContain('Nuevo análisis');
      click(fixture, 'Nuevo análisis');
      expect(contextField(fixture)?.value()).toBe('');
    });

    it('shows a running analysis from the queue with the accept action disabled', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: registered })]);

      const fixture = render('content-1');

      expect(text(fixture)).toContain('Re-analizando con IA…');
      expect(acceptButton(fixture)?.disabled).toBe(true);
      expect(text(fixture)).not.toContain('Nuevo análisis');
    });

    it('warns when the last one failed and keeps the previous suggestion acceptable', () => {
      pendingValue.set([
        answer({ suggestion: suggestion(), reanalysis: offered({ status: 'FAILED', count: 1 }) }),
      ]);

      const fixture = render('content-1');

      expect(text(fixture)).toContain(
        'No se pudo hacer el nuevo análisis. Se mantiene la sugerencia anterior.',
      );
      expect(acceptButton(fixture)?.disabled).toBe(false);
    });

    it('says the AI was not applied, not that it failed, when a new analysis did not use it', () => {
      pendingValue.set([
        answer({
          suggestion: suggestion(),
          reanalysis: offered({ status: 'NOT_APPLIED', count: 0 }),
        }),
      ]);

      const fixture = render('content-1');

      expect(text(fixture)).toContain('La IA no se aplicó. Se mantiene la sugerencia anterior.');
      expect(text(fixture)).not.toContain('No se pudo hacer el nuevo análisis');
      expect(acceptButton(fixture)?.disabled).toBe(false);
    });

    it('notes a suggestion that came from a new analysis, with the count as it comes', () => {
      pendingValue.set([
        answer({
          suggestion: suggestion(),
          reanalysis: offered({ status: 'COMPLETED', count: 1 }),
        }),
      ]);

      expect(text(render('content-1'))).toContain('Sugerencia re-analizada (1/3)');
    });

    it('reads the queue every 5 s while one runs, and stops once it ends', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      try {
        pendingValue.set([answer({ suggestion: suggestion(), reanalysis: registered })]);
        const fixture = render('content-1');

        vi.advanceTimersByTime(5_000);
        expect(service.reload).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(5_000);
        expect(service.reload).toHaveBeenCalledTimes(2);

        pendingValue.set([
          answer({
            suggestion: suggestion(),
            reanalysis: offered({ status: 'COMPLETED', count: 1 }),
          }),
        ]);
        fixture.detectChanges();
        vi.advanceTimersByTime(20_000);
        expect(service.reload).toHaveBeenCalledTimes(2);
      } finally {
        vi.useRealTimers();
      }
    });

    it('stops reading the queue after 3 minutes even if it still runs', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      try {
        pendingValue.set([answer({ suggestion: suggestion(), reanalysis: registered })]);
        render('content-1');

        vi.advanceTimersByTime(180_000);
        const calls = service.reload.mock.calls.length;
        vi.advanceTimersByTime(50_000);

        // Only the minute clock may read it again, never every 5 s.
        expect(service.reload.mock.calls.length - calls).toBeLessThanOrEqual(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('says it is taking long once it stops reading, and reads it again on request', () => {
      vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
      try {
        pendingValue.set([answer({ suggestion: suggestion(), reanalysis: registered })]);
        const fixture = render('content-1');
        expect(text(fixture)).not.toContain('Está tardando más de lo esperado');

        vi.advanceTimersByTime(180_000);
        fixture.detectChanges();

        expect(text(fixture)).toContain('Está tardando más de lo esperado');
        // The old suggestion is still not accepted, but grading by hand stays open.
        expect(acceptButton(fixture)?.disabled).toBe(true);

        service.reload.mockClear();
        host(fixture).querySelector('[data-reanalysis-refresh]')?.dispatchEvent(new Event('click'));
        fixture.detectChanges();
        expect(service.reload).toHaveBeenCalledTimes(1);
        expect(text(fixture)).not.toContain('Está tardando más de lo esperado');

        vi.advanceTimersByTime(5_000);
        expect(service.reload).toHaveBeenCalledTimes(2);
      } finally {
        vi.useRealTimers();
      }
    });

    it('keeps the feedback, the grade and the context typed when the queue is read again', () => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);

      const fixture = render('content-1');
      typeGrade(fixture, '20');
      typeFeedback(fixture, 'Bien encaminada.');
      click(fixture, 'Nuevo análisis');
      contextField(fixture)?.value.set('Pedía dos ejemplos.');
      fixture.detectChanges();

      pendingValue.set([
        answer({ suggestion: suggestion(), reanalysis: offered({ status: 'FAILED', count: 1 }) }),
      ]);
      fixture.detectChanges();

      expect(contextField(fixture)?.value()).toBe('Pedía dos ejemplos.');
      const form = fixture.debugElement.query(By.css('app-correction-grade-form'));
      expect(
        (form.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea).value(),
      ).toBe('Bien encaminada.');
      expect(
        (form.query(By.directive(GenericInput)).componentInstance as GenericInput).value(),
      ).toBe('20');
    });

    it.each([
      ['THEORY_REANALYSIS_IN_PROGRESS', undefined, 'Ya hay un nuevo análisis en curso'],
      ['THEORY_REANALYSIS_LIMIT_REACHED', { max: 3 }, 'Ya se pidieron los 3 nuevos análisis'],
      [
        'THEORY_REANALYSIS_NOT_AVAILABLE',
        { reason: 'HANDED_TO_AI' },
        'Esta respuesta ya no admite un nuevo análisis de la IA',
      ],
      ['THEORY_CORRECTION_DEADLINE_PASSED', undefined, 'Venció el plazo de corrección'],
      ['CONFLICT', undefined, 'puede que ya tenga nota'],
    ])('tells the 409 %s with its own text and reads the queue again', (code, params, message) => {
      pendingValue.set([answer({ suggestion: suggestion(), reanalysis: offered() })]);
      service.reanalyze.mockReturnValue(throwError(() => conflict(code, params)));

      const fixture = render('content-1');
      click(fixture, 'Nuevo análisis');
      click(fixture, 'Re-analizar');

      expect(text(fixture)).toContain(message);
      expect(text(fixture)).not.toContain('detalle interno del servicio');
      expect(service.reload).toHaveBeenCalledTimes(1);
    });
  });

  it('HU34: hides the Historial action while the service does not answer the history', () => {
    pendingValue.set([answer()]);

    const fixture = render('content-1');
    click(fixture, 'Historial');

    expect(text(fixture)).not.toContain('Historial');
    expect(service.history).not.toHaveBeenCalled();
    expect(fixture.debugElement.query(By.directive(GenericDrawer))).toBeNull();
  });

  it('HU34 (Task #4802): opens drawer and fetches history when clicking Historial', () => {
    pendingValue.set([answer()]);
    const historyEntries: CorrectionHistoryEntry[] = [
      {
        correctionId: 'corr-1',
        previousScore: null,
        newScore: 60,
        reason: null,
        professorId: 'prof-1',
        createdAt: '2026-10-04T12:00:00Z',
      },
      {
        correctionId: 'corr-1',
        previousScore: 60,
        newScore: 75,
        reason: 'se contempló el punto 3',
        professorId: 'prof-1',
        createdAt: '2026-10-05T14:30:00Z',
      },
    ];
    service.history.mockReturnValue(of(historyEntries));

    enableHistory();
    const fixture = render('content-1');
    click(fixture, 'Historial');

    expect(service.history).toHaveBeenCalledWith('corr-1');
    expect(fixture.debugElement.query(By.directive(GenericDrawer))).not.toBeNull();
    expect(text(fixture)).toContain('Historial auditado de corrección');
    expect(text(fixture)).toContain('Primera corrección');
    expect(text(fixture)).toContain('75,00');
    expect(text(fixture)).toContain('se contempló el punto 3');
  });

  it('HU34 (Task #4802): shows empty state when correction has no history records', () => {
    pendingValue.set([answer()]);
    service.history.mockReturnValue(of([]));

    enableHistory();
    const fixture = render('content-1');
    click(fixture, 'Historial');

    expect(text(fixture)).toContain('Sin historial registrado');
  });

  it('HU34 (Task #4802): shows error callout when history fetch fails', () => {
    pendingValue.set([answer()]);
    service.history.mockReturnValue(throwError(() => new Error('Network error')));

    enableHistory();
    const fixture = render('content-1');
    click(fixture, 'Historial');

    expect(text(fixture)).toContain(
      'No pudimos cargar el historial de esta corrección. Volvé a intentar la consulta.',
    );
    expect(text(fixture)).toContain('No pudimos cargar el historial');
    service.history.mockReturnValue(of([]));
    click(fixture, 'Reintentar');
    expect(service.history).toHaveBeenCalledTimes(2);
    expect(text(fixture)).toContain('Sin historial registrado');
  });

  it('HU34 (Task #4802): closes drawer when close button is clicked', () => {
    pendingValue.set([answer()]);
    service.history.mockReturnValue(of([]));

    enableHistory();
    const fixture = render('content-1');
    click(fixture, 'Historial');
    expect(fixture.debugElement.query(By.directive(GenericDrawer))).not.toBeNull();

    click(fixture, 'Cerrar');

    expect(fixture.debugElement.query(By.directive(GenericDrawer))).toBeNull();
  });

  describe('the professor adjusts what the no-AI corrector uses (llm 4.109.0)', () => {
    const byTerms = (): PendingCorrection =>
      answer({
        suggestion: suggestion({
          correctionPath: 'NO_AI',
          aiOutcome: 'NOT_APPLIED',
          reviewReason: 'PARTIAL_COVERAGE',
          justification: null,
          matchedTerms: ['herencia'],
          missingTerms: ['polimorfismo', 'herencia'],
        }),
      });

    const editor = (
      fixture: ComponentFixture<ManualCorrectionPageComponent>,
    ): KeyTermsEditorComponent | undefined =>
      fixture.debugElement.query(By.directive(KeyTermsEditorComponent))?.componentInstance as
        KeyTermsEditorComponent | undefined;

    it('opens the key terms from a suggestion by terms, starting from its terms once each', () => {
      pendingValue.set([byTerms()]);
      const fixture = render('content-1');

      expect(editor(fixture)).toBeUndefined();
      click(fixture, 'Ajustar términos clave');

      expect(keyTermsFor).toContain('corr-1');
      expect(editor(fixture)?.initial()).toEqual([
        { term: 'herencia', synonyms: [] },
        { term: 'polimorfismo', synonyms: [] },
      ]);
      expect(editor(fixture)?.own()).toBe(false);
    });

    it('starts from the terms the professor kept for the question', () => {
      keyTermsValue.set({
        contentItemId: 7,
        keyTerms: [{ term: 'encapsulamiento', synonyms: ['ocultamiento'] }],
        revision: 2,
        requested: 0,
      });
      pendingValue.set([byTerms()]);
      const fixture = render('content-1');

      click(fixture, 'Ajustar términos clave');

      expect(editor(fixture)?.initial()).toEqual([
        { term: 'encapsulamiento', synonyms: ['ocultamiento'] },
      ]);
      expect(editor(fixture)?.own()).toBe(true);
    });

    it('keeps the same starting terms when the queue is read again, so edits are not undone', () => {
      pendingValue.set([byTerms()]);
      const fixture = render('content-1');
      click(fixture, 'Ajustar términos clave');
      const before = editor(fixture)?.initial();

      pendingValue.set([byTerms()]);
      fixture.detectChanges();

      expect(editor(fixture)?.initial()).toBe(before);
    });

    it('saves the terms for every answer, says how many ask again and reads the queue', () => {
      correctorInputs.saveKeyTerms.mockReturnValue(
        of({ contentItemId: 7, keyTerms: [], revision: 1, requested: 3 }),
      );
      pendingValue.set([byTerms()]);
      const fixture = render('content-1');
      click(fixture, 'Ajustar términos clave');

      editor(fixture)?.saved.emit([{ term: 'polimorfismo', synonyms: ['polimórfico'] }]);
      fixture.detectChanges();

      expect(correctorInputs.saveKeyTerms).toHaveBeenCalledWith('corr-1', [
        { term: 'polimorfismo', synonyms: ['polimórfico'] },
      ]);
      expect(editor(fixture)).toBeUndefined();
      expect(text(fixture)).toContain('3 entregas pendientes se vuelven a corregir');
      expect(service.reload).toHaveBeenCalled();
    });

    it('keeps the editor open with the reason when the save fails', () => {
      correctorInputs.saveKeyTerms.mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      pendingValue.set([byTerms()]);
      const fixture = render('content-1');
      click(fixture, 'Ajustar términos clave');

      editor(fixture)?.saved.emit([]);
      fixture.detectChanges();

      expect(editor(fixture)?.error()).toBe('Revisá la conexión y volvé a intentarlo.');
      expect(editor(fixture)?.saving()).toBe(false);
    });

    it('closes the editor on cancel without saving', () => {
      pendingValue.set([byTerms()]);
      const fixture = render('content-1');
      click(fixture, 'Ajustar términos clave');

      editor(fixture)?.cancelled.emit();
      fixture.detectChanges();

      expect(editor(fixture)).toBeUndefined();
      expect(correctorInputs.saveKeyTerms).not.toHaveBeenCalled();
    });

    it('offers the key terms whatever the suggestion, also one of the AI', () => {
      pendingValue.set([answer({ suggestion: suggestion() })]);
      expect(text(render('content-1'))).toContain('Ajustar términos clave');
    });

    it('offers no key terms to whom cannot correct', () => {
      TestBed.inject(AuthService).currentUser.set({ role: 'GESTOR' } as never);
      pendingValue.set([byTerms()]);
      expect(text(render('content-1'))).not.toContain('Ajustar términos clave');
    });

    it('offers the key terms under the "no material" note, where they matter most', () => {
      pendingValue.set([
        answer({
          suggestion: suggestion({
            correctionPath: 'NO_AI',
            aiOutcome: 'NOT_APPLIED',
            reviewReason: 'NO_SUPPORT',
            justification: null,
            matchedTerms: [],
            missingTerms: [],
          }),
        }),
      ]);
      const fixture = render('content-1');

      expect(text(fixture)).toContain('Sin material para sugerir');
      click(fixture, 'Ajustar términos clave');

      expect(keyTermsFor).toContain('corr-1');
      expect(editor(fixture)?.initial()).toEqual([]);
    });

    describe('while a suggestion is on its way', () => {
      const onItsWay = (): PendingCorrection =>
        answer({ suggestion: suggestion({ status: 'REQUESTED' }) });
      const keyTermsButton = (
        fixture: ComponentFixture<ManualCorrectionPageComponent>,
      ): HTMLButtonElement | null =>
        host(fixture).querySelector<HTMLButtonElement>('[data-key-terms-open] button');

      it('shows the button waiting, reads the queue every 5 s and stops once it arrives', () => {
        vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
        try {
          pendingValue.set([onItsWay()]);
          const fixture = render('content-1');
          expect(keyTermsButton(fixture)?.disabled).toBe(true);
          expect(
            host(fixture).querySelector('[data-key-terms-open] ~ generic-spinner'),
          ).not.toBeNull();

          vi.advanceTimersByTime(5_000);
          expect(service.reload).toHaveBeenCalledTimes(1);
          vi.advanceTimersByTime(5_000);
          expect(service.reload).toHaveBeenCalledTimes(2);

          pendingValue.set([byTerms()]);
          fixture.detectChanges();
          vi.advanceTimersByTime(20_000);

          expect(service.reload).toHaveBeenCalledTimes(2);
          expect(keyTermsButton(fixture)?.disabled).toBe(false);
        } finally {
          vi.useRealTimers();
        }
      });

      it('waits again, from zero, when new terms are saved after the limit', () => {
        vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
        try {
          correctorInputs.saveKeyTerms.mockReturnValue(
            of({ contentItemId: 7, keyTerms: [], revision: 2, requested: 1 }),
          );
          pendingValue.set([onItsWay()]);
          const fixture = render('content-1');
          vi.advanceTimersByTime(180_000);
          fixture.detectChanges();
          expect(keyTermsButton(fixture)?.disabled).toBe(false);

          click(fixture, 'Ajustar términos clave');
          editor(fixture)?.saved.emit([{ term: 'herencia', synonyms: [] }]);
          fixture.detectChanges();
          service.reload.mockClear();

          // Still "on its way" as before, but a new save waits for its own result.
          expect(keyTermsButton(fixture)?.disabled).toBe(true);
          vi.advanceTimersByTime(5_000);
          expect(service.reload).toHaveBeenCalledTimes(1);
        } finally {
          vi.useRealTimers();
        }
      });

      it('stops reading after 3 minutes and lets the professor adjust the terms again', () => {
        vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
        try {
          pendingValue.set([onItsWay()]);
          const fixture = render('content-1');

          vi.advanceTimersByTime(175_000);
          fixture.detectChanges();
          expect(keyTermsButton(fixture)?.disabled).toBe(true);

          vi.advanceTimersByTime(5_000);
          fixture.detectChanges();
          const calls = service.reload.mock.calls.length;
          vi.advanceTimersByTime(60_000);

          // The minute clock may read it once, never every 5 s.
          expect(service.reload.mock.calls.length - calls).toBeLessThanOrEqual(1);
          expect(keyTermsButton(fixture)?.disabled).toBe(false);
          expect(host(fixture).querySelector('[data-key-terms-open] ~ generic-spinner')).toBeNull();
          // The wait of a suggestion is not the wait of a new analysis: that card says nothing...
          expect(text(fixture)).not.toContain('actualizar el estado más tarde');
          // ...but the note of the suggestion says it is taking long, with a way to read it again.
          expect(host(fixture).querySelector('[data-ai-note]')?.textContent).toContain(
            'Está tardando más de lo esperado: podés corregirla a mano mientras tanto.',
          );
          expect(host(fixture).querySelector('[data-suggestion-refresh]')).not.toBeNull();
        } finally {
          vi.useRealTimers();
        }
      });

      it('reads the queue again and waits from zero when the professor refreshes it', () => {
        vi.useFakeTimers({ toFake: ['Date', 'setInterval', 'clearInterval'] });
        try {
          pendingValue.set([onItsWay()]);
          const fixture = render('content-1');
          vi.advanceTimersByTime(180_000);
          fixture.detectChanges();
          service.reload.mockClear();

          host(fixture)
            .querySelector<HTMLButtonElement>('[data-suggestion-refresh] button')
            ?.click();
          fixture.detectChanges();

          expect(service.reload).toHaveBeenCalledTimes(1);
          expect(host(fixture).querySelector('[data-suggestion-refresh]')).toBeNull();
          vi.advanceTimersByTime(5_000);
          expect(service.reload).toHaveBeenCalledTimes(2);
        } finally {
          vi.useRealTimers();
        }
      });
    });

    describe('when the AI could not grade an answer', () => {
      it('says why in the note under the answer, then to grade it by hand', () => {
        pendingValue.set([
          answer({
            suggestion: suggestion({
              status: 'UNAVAILABLE',
              correct: null,
              suggestedPoints: null,
              reviewReason: null,
              aiOutcome: null,
              score: null,
              justification: null,
              unavailableReason: 'TEACHER_KEY_SUSPENDED',
            }),
          }),
        ]);

        const fixture = render('content-1');

        expect(
          host(fixture).querySelector('[data-ai-note]')?.textContent?.replace(/\s+/g, ' ').trim(),
        ).toBe('Tu clave de IA está suspendida. Corregila a mano.');
      });
    });
  });
});

const i18n = spanishI18n();

describe('gradeError', () => {
  it('accepts 0, the maximum and a comma as decimal separator', () => {
    expect(gradeError(i18n, '0', answer())).toBeNull();
    expect(gradeError(i18n, '25', answer())).toBeNull();
    expect(gradeError(i18n, '12,75', answer())).toBeNull();
  });

  it('rejects empty, negative, non numeric, above the maximum and more than 2 decimals', () => {
    expect(gradeError(i18n, ' ', answer())).toBe('Escribí la nota.');
    expect(gradeError(i18n, '-1', answer())).toContain('entre 0 y 25');
    expect(gradeError(i18n, 'abc', answer())).toContain('entre 0 y 25');
    expect(gradeError(i18n, '25.01', answer())).toContain('entre 0 y 25');
    expect(gradeError(i18n, '1.234', answer())).toBe('Usá hasta 2 decimales.');
  });
});

describe('reasonError (HU34)', () => {
  it('allows empty reason when grade is not previously settled', () => {
    expect(reasonError(i18n, '', false)).toBeNull();
    expect(reasonError(i18n, null, false)).toBeNull();
    expect(reasonError(i18n, '   ', false)).toBeNull();
  });

  it('requires reason when grade is already settled', () => {
    expect(reasonError(i18n, '', true)).toBe('Escribí el motivo de la modificación.');
    expect(reasonError(i18n, '   ', true)).toBe('Escribí el motivo de la modificación.');
  });

  it('requires at least 10 characters', () => {
    expect(reasonError(i18n, 'cambio', true)).toBe(
      'El motivo tiene que tener al menos 10 caracteres.',
    );
  });

  it('rejects meaningless punctuation only reason', () => {
    expect(reasonError(i18n, '..........', true)).toBe(
      'Escribí un motivo válido con una explicación clara.',
    );
  });

  it('accepts valid reason with letters and 10+ characters', () => {
    expect(reasonError(i18n, 'se contempló el desarrollo del punto 3', true)).toBeNull();
  });
});
