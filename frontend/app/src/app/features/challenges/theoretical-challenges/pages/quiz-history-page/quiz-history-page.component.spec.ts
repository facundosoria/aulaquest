import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { CohortParticipantsService } from '../../../../courses/data-access/cohort-participants.service';
import { ChallengesService } from '../../../data-access/challenges.service';
import { ContentCatalogService } from '../../data-access/content-catalog.service';
import { ChallengeHistoryEntry } from '../../data-access/content-catalog.models';
import { QuizHistoryPageComponent } from './quiz-history-page.component';

/** The course's people who can edit, as the participants service answers each role. */
const participants = {
  getCohortParticipantsResource: (
    _cohort: () => string,
    _search: () => string,
    role: () => string,
  ) => ({
    hasValue: () => true,
    value: () => ({
      content:
        role() === 'PROFESSOR'
          ? [{ userId: 'teacher-1', fullName: 'Ana Pérez', role: 'PROFESSOR' }]
          : [{ userId: 'manager-1', firstName: 'Luis', lastName: 'Gómez', role: 'GESTOR' }],
    }),
  }),
};

describe('QuizHistoryPageComponent', () => {
  const entry: ChallengeHistoryEntry = {
    id: 1,
    contentId: 'content-1',
    versionNumber: 1,
    operation: 'CREATE',
    actorId: 'teacher-1',
    actorRole: 'PROFESSOR',
    restoredFromContentId: null,
    detail: { after: { items: [{ item_version_id: 1, points: 100 }] } },
    occurredAt: '2026-10-27T12:00:00Z',
  };

  it('muestra el historial y restaura solo al escritor del curso', () => {
    const reload = vi.fn();
    const restore = vi.fn(() => of({ contentId: 'content-2' }));
    const context = {
      cohort: signal({ id: 'cohort-1' }),
      canWrite: signal(true),
      membership: signal(null),
      loadCohort: vi.fn(),
    };
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortParticipantsService, useValue: participants },
        { provide: CohortContextFacade, useValue: context },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        {
          provide: ChallengesService,
          useValue: {
            getChallengeResource: () => ({
              hasValue: () => true,
              value: () => ({ status: 'PUBLISHED' }),
            }),
          },
        },
        {
          provide: ContentCatalogService,
          useValue: {
            historyResource: () => ({
              isLoading: () => false,
              error: () => null,
              hasValue: () => true,
              value: () => [entry],
              reload,
            }),
            restore,
            reload,
          },
        },
      ],
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = TestBed.createComponent(QuizHistoryPageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Historial del cuestionario',
    );
    expect(fixture.componentInstance.canRestore()).toBe(true);
    fixture.componentInstance.restore(entry);
    expect(restore).toHaveBeenCalledWith('challenge-1', 'content-1', 1);
    // The restored version is the challenge's content now: it goes back to the editor, not to the list.
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(String(navigate.mock.calls[0]?.[0])).toContain(
      '/challenges/theoretical/authoring/challenge-1',
    );
    context.canWrite.set(false);
    expect(fixture.componentInstance.canRestore()).toBe(false);
  });

  const cohortId = '80673be8-e9a8-4e93-a833-1228df0cfb4c';

  /** The crumb back from the history, opened with these query params. */
  let lastFixture: { nativeElement: unknown } | undefined;
  function crumbFor(query: Record<string, string>): PageCrumb | null | undefined {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortParticipantsService, useValue: participants },
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: convertToParamMap(query),
            },
          },
        },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal(null),
            canWrite: signal(false),
            membership: signal(null),
            loadCohort: vi.fn(),
          },
        },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        {
          provide: ChallengesService,
          useValue: {
            getChallengeResource: () => ({ hasValue: () => false, value: () => undefined }),
          },
        },
        {
          provide: ContentCatalogService,
          useValue: {
            historyResource: () => ({
              isLoading: () => false,
              error: () => null,
              hasValue: () => true,
              value: () => [],
              reload: vi.fn(),
            }),
          },
        },
      ],
    });
    let parent: (() => ParentCrumb) | undefined;
    vi.spyOn(TestBed.inject(BreadcrumbService), 'bindParentCrumb').mockImplementation(answer => {
      parent = answer;
    });
    const fixture = TestBed.createComponent(QuizHistoryPageComponent);
    lastFixture = fixture;
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    return parent?.() as PageCrumb | null | undefined;
  }

  it('names the editor it came from as the way back, with the course and the way out it had', () => {
    const crumb = crumbFor({
      courseCohortId: cohortId,
      origin: 'course',
      returnUrl: '/courses/course-1',
    });

    expect(crumb?.label).toBe('Mi cuestionario');
    const url = new URL(crumb?.path ?? '', 'http://x');
    expect(url.pathname).toBe('/challenges/theoretical/authoring/challenge-1');
    expect(Object.fromEntries(url.searchParams)).toEqual({
      edit: '1',
      origin: 'course',
      courseCohortId: cohortId,
      returnUrl: '/courses/course-1',
    });
  });

  it('goes back to «Contenido» of the challenge steps when it was opened from there', () => {
    const steps = '/courses/course-1/general/challenge/node-1/edit?resume=content';

    const crumb = crumbFor({ courseCohortId: cohortId, returnUrl: steps, returnTo: 'content' });

    expect(crumb?.path).toBe(steps);
    expect(crumb?.label).toBe('Volver a la edición del desafío');
    // The link above the title keeps the query as a query, not as part of the path.
    const back = (lastFixture?.nativeElement as HTMLElement).querySelector('app-back-link a');
    expect(back?.getAttribute('href')).toBe(steps);
  });

  function render(entries: ChallengeHistoryEntry[]): HTMLElement {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: CohortParticipantsService, useValue: participants },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal(null),
            canWrite: signal(false),
            membership: signal(null),
            loadCohort: vi.fn(),
          },
        },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        {
          provide: ChallengesService,
          useValue: {
            getChallengeResource: () => ({ hasValue: () => false, value: () => undefined }),
          },
        },
        {
          provide: ContentCatalogService,
          useValue: {
            historyResource: () => ({
              isLoading: () => false,
              error: () => null,
              hasValue: () => true,
              value: () => entries,
              reload: vi.fn(),
            }),
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(QuizHistoryPageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentRef.setInput('courseCohortId', 'cohort-1');
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('names who changed the quiz and says whether they are a teacher or a manager', () => {
    const page = render([
      entry,
      { ...entry, id: 2, actorId: 'manager-1', actorRole: 'GESTOR' },
      { ...entry, id: 3, actorId: 'gone-9', actorRole: null },
    ]);

    const text = page.textContent;
    expect(text).toContain('Cambió: Ana Pérez · rol: Profesor');
    expect(text).toContain('Cambió: Luis Gómez · rol: Gestor');
    expect(text).toContain('Cambió: Un docente del curso');
    expect(text).not.toContain('teacher-1');
  });

  it('lists the questions whose points changed, in the scale of the quiz, and counts the rest', () => {
    const items = (points: number[]): object[] =>
      points.map((value, index) => ({ itemVersionId: index + 1, order: index + 1, points: value }));
    const page = render([
      {
        ...entry,
        operation: 'EDIT_POINTS',
        detail: {
          before: { items: items([50, 50, 0, 0, 0, 0, 0]) },
          after: { gradeScale: 10, items: items([60, 40, 10, 10, 10, 10, 10]) },
          affectedCount: 3,
        },
      },
    ]);

    const lines = Array.from(page.querySelectorAll('.point-change')).map(line => line.textContent);
    expect(lines).toEqual([
      'Pregunta 1: 5,00 → 6,00',
      'Pregunta 2: 5,00 → 4,00',
      'Pregunta 3: 0,00 → 1,00',
      'Pregunta 4: 0,00 → 1,00',
      'Pregunta 5: 0,00 → 1,00',
      'y 2 preguntas más',
    ]);
  });

  it('links each version to its preview saying it comes from the history of this quiz', () => {
    const page = render([entry]);

    const href = page.querySelector('a[href*="preview"]')?.getAttribute('href') ?? '';
    expect(href).toContain('/challenges/theoretical/quizzes/content-1/preview');
    expect(href).toContain('from=history');
    expect(href).toContain('challengeId=challenge-1');
  });
});
