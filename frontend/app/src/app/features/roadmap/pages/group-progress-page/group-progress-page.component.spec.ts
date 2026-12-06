import type { HttpResourceRef } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import type { ResourceRef, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { BehaviorSubject } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  CohortGroup,
  CohortParticipantPageResponse,
} from '../../../courses/data-access/cohort-groups.models';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';
import { GroupProgressDataPort } from '../../data-access/group-progress/group-progress-data.port';
import type {
  GroupProgress,
  GroupProgressResult,
} from '../../data-access/group-progress/group-progress.models';
import { GroupProgressPageComponent } from './group-progress-page.component';

const COURSE = 'course-1';
const G_2W1: CohortGroup = { id: 'g-1', courseCohortId: COURSE, name: '2W1' };
const G_2W2: CohortGroup = { id: 'g-2', courseCohortId: COURSE, name: '2W2' };

/** Minimal stand-in for an `httpResource` already resolved, failed or still loading. */
function resource<T>(
  value: T | undefined,
  state: 'ok' | 'loading' | 'error' = 'ok',
): HttpResourceRef<T | undefined> & { reload: ReturnType<typeof vi.fn> } {
  return {
    value: signal(value),
    isLoading: signal(state === 'loading'),
    error: signal(state === 'error' ? new Error('boom') : undefined),
    hasValue: () => state === 'ok',
    reload: vi.fn(),
  } as unknown as HttpResourceRef<T | undefined> & { reload: ReturnType<typeof vi.fn> };
}

function progressOf(group: CohortGroup, students: GroupProgress['students']): GroupProgress {
  return { group: { id: group.id, name: group.name }, totalStudents: students.length, students };
}

/** What Roadmap answers for a group, on a given attempt (reloads bump it). */
type Answer = GroupProgress | 'loading' | 'error';
type AnswerFn = (groupId: string, attempt: number, page: number, pageSize: number) => Answer;
type CohortAnswerFn = (groupId: string, attempt: number) => Answer;

interface FakePort {
  port: GroupProgressDataPort;
  /** `[course, group]` of every query the page made, in order. */
  asked: [string, string][];
  /** `[page, size]` of every query the page made, in order. */
  askedPages: [number, number][];
  reload: ReturnType<typeof vi.fn>;
}

/** Reactive stand-in for the port: re-evaluates when the page changes the group or reloads. */
function fakePort(answer: AnswerFn, cohortAnswer?: CohortAnswerFn): FakePort {
  const asked: [string, string][] = [];
  const askedPages: [number, number][] = [];
  const attempt = signal(0);
  const reload = vi.fn(() => attempt.update(count => count + 1));
  const port: FakePort['port'] = {
    groupProgress: (courseCohortId, groupId, page, pageSize) => {
      const state = computed<Answer | undefined>(() => {
        const course = courseCohortId();
        const group = groupId();
        const currentPage = page();
        const currentSize = pageSize();
        if (!course || !group) return undefined;
        asked.push([course, group]);
        askedPages.push([currentPage, currentSize]);
        const current = answer(group, attempt(), currentPage, currentSize);
        if (typeof current !== 'object') return current;
        const from = currentPage * currentSize;
        return {
          ...current,
          students: current.students.slice(from, from + currentSize),
          page: currentPage,
          size: currentSize,
          totalElements: current.totalStudents,
          totalPages: Math.ceil(current.totalStudents / currentSize),
        };
      });
      const value = computed(() => {
        const current = state();
        return typeof current === 'object' ? current : undefined;
      });
      return {
        value,
        isLoading: computed(() => state() === 'loading'),
        error: computed(() => (state() === 'error' ? new Error('boom') : undefined)),
        hasValue: () => value() !== undefined,
        reload,
      } as unknown as HttpResourceRef<GroupProgress | undefined>;
    },
    cohortGroupsProgress: (courseCohortId, groupIds) => {
      const value = computed(() => {
        if (!cohortAnswer) return undefined;
        const course = courseCohortId();
        const groups = groupIds();
        if (!course || !groups) return undefined;
        const results = groups
          .map(gId => {
            const ans = cohortAnswer(gId, attempt());
            if (ans === 'error') {
              return { group: { id: gId, name: '' }, error: true as const };
            }
            if (typeof ans === 'object') {
              return ans;
            }
            return undefined;
          })
          .filter((r): r is GroupProgressResult => r !== undefined);
        return results.length === groups.length ? results : undefined;
      });
      return {
        value,
        isLoading: computed(() => false),
        error: computed(() => undefined),
        hasValue: () => value() !== undefined,
        reload,
      } as unknown as ResourceRef<GroupProgressResult[] | undefined>;
    },
  };
  return { port, asked, askedPages, reload };
}

interface Setup {
  groups?: HttpResourceRef<CohortGroup[] | undefined>;
  /** Pages of the roster of Courses, in order. */
  roster?: CohortParticipantPageResponse[];
  nextRoster?: CohortParticipantPageResponse[];
  answer?: AnswerFn;
  cohort?: CohortAnswerFn;
}

interface Created {
  fixture: ComponentFixture<GroupProgressPageComponent>;
  roadmap: FakePort;
  /** Pages of the roster the page asked Courses for. */
  rosterPages: number[];
  navigateTo: (cohortId: string) => void;
}

function create(setup: Setup = {}): Created {
  const roadmap = fakePort(setup.answer ?? ((): Answer => 'loading'), setup.cohort);
  const rosterPages: number[] = [];
  const params = new BehaviorSubject(convertToParamMap({ id: COURSE }));
  const pages = setup.roster ?? [{ content: [] }];
  TestBed.configureTestingModule({
    imports: [GroupProgressPageComponent],
    providers: [
      provideRouter([]),
      provideSpanishI18n(),
      {
        provide: ActivatedRoute,
        useValue: { snapshot: { paramMap: params.value }, paramMap: params },
      },
      {
        provide: CohortGroupsService,
        useValue: {
          listGroups: (): HttpResourceRef<CohortGroup[] | undefined> =>
            setup.groups ?? resource([G_2W1, G_2W2]),
          listStudents: (
            cohortId: () => string | undefined,
            page: () => number,
          ): HttpResourceRef<CohortParticipantPageResponse | undefined> =>
            ({
              value: computed(() => {
                rosterPages.push(page());
                return (cohortId() === COURSE ? pages : setup.nextRoster)?.[page()];
              }),
              hasValue: () => true,
            }) as unknown as HttpResourceRef<CohortParticipantPageResponse | undefined>,
        },
      },
      { provide: GroupProgressDataPort, useValue: roadmap.port },
    ],
  });
  const fixture = TestBed.createComponent(GroupProgressPageComponent);
  fixture.detectChanges();
  return {
    fixture,
    roadmap,
    rosterPages,
    navigateTo: cohortId => params.next(convertToParamMap({ id: cohortId })),
  };
}

/** Protected members the specs need to drive. */
function internals(c: GroupProgressPageComponent): { groupId: WritableSignal<string> } {
  return c as unknown as ReturnType<typeof internals>;
}

async function pick(
  fixture: ComponentFixture<GroupProgressPageComponent>,
  groupId: string,
): Promise<void> {
  internals(fixture.componentInstance).groupId.set(groupId);
  await fixture.whenStable();
  fixture.detectChanges();
}

function text(fixture: ComponentFixture<GroupProgressPageComponent>): string {
  return (fixture.nativeElement as HTMLElement).textContent ?? '';
}

function bodyRows(fixture: ComponentFixture<GroupProgressPageComponent>): HTMLElement[] {
  return [
    ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.detail-container tbody tr',
    ),
  ];
}

describe('GroupProgressPageComponent', () => {
  it('offers the groups of the cohort and waits for the teacher to pick one', () => {
    const { fixture, roadmap } = create();
    const options = [...(fixture.nativeElement as HTMLElement).querySelectorAll('option')].map(
      option => option.textContent?.trim(),
    );

    expect(options).toContain('2W1');
    expect(options).toContain('2W2');
    expect(text(fixture)).toContain('Todavía no elegiste una comisión');
    expect(roadmap.asked).toEqual([]);
  });

  it('shows the progress of every student of the chosen group, with the name from Courses', async () => {
    const { fixture, roadmap } = create({
      answer: () =>
        progressOf(G_2W1, [
          { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
          { studentId: 'u-beto', xpTotal: 400, completedNodes: 1, totalNodes: 6 },
        ]),
      roster: [
        {
          content: [
            { userId: 'u-ana', fullName: 'Ana Sosa' },
            { userId: 'u-beto', firstName: 'Beto', lastName: 'Ruiz' },
          ],
        },
      ],
    });

    await pick(fixture, G_2W1.id);
    const rows = bodyRows(fixture);

    expect(roadmap.asked.at(-1)).toEqual([COURSE, G_2W1.id]);
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('Ana Sosa');
    expect(rows[0].textContent).toContain('900');
    expect(rows[0].textContent).toContain('5 de 6 nodos');
    expect(rows[1].textContent).toContain('Beto Ruiz');
    expect(rows[1].textContent).toContain('1 de 6 nodos');
    expect(text(fixture)).toContain('2 alumnos en 2W1');
  });

  it('renders the rows with the kit table, inside a region named after the group', async () => {
    const { fixture } = create({
      answer: () =>
        progressOf(G_2W1, [{ studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 }]),
    });

    await pick(fixture, G_2W1.id);
    const el = fixture.nativeElement as HTMLElement;
    const region = el.querySelector('[role="region"]');
    const headers = [...el.querySelectorAll('generic-table thead th')].map(th =>
      th.textContent?.trim(),
    );

    expect(region?.getAttribute('aria-label')).toBe('Avance de los alumnos de 2W1');
    expect(region?.querySelector('generic-table')).not.toBeNull();
    expect(headers).toEqual(['Alumno', 'XP', 'Avance']);
  });

  it('names a student that Courses brings on the second page of the roster', async () => {
    const { fixture, rosterPages } = create({
      answer: () =>
        progressOf(G_2W1, [
          { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
          { studentId: 'u-zoe', xpTotal: 100, completedNodes: 1, totalNodes: 6 },
        ]),
      roster: [
        { content: [{ userId: 'u-ana', fullName: 'Ana Sosa' }], totalPages: 2 },
        { content: [{ userId: 'u-zoe', fullName: 'Zoe Vera' }], totalPages: 2 },
      ],
    });

    await pick(fixture, G_2W1.id);
    const rows = bodyRows(fixture);

    expect(rosterPages).toContain(1);
    expect(rosterPages).not.toContain(2);
    expect(rows[0].textContent).toContain('Ana Sosa');
    expect(rows[1].textContent).toContain('Zoe Vera');
    expect(text(fixture)).not.toContain('Estudiante u-zoe');
  });

  it('reloads the roster and clears the selected group when the route changes cohort', async () => {
    const { fixture, roadmap, rosterPages, navigateTo } = create({
      answer: () =>
        progressOf(G_2W1, [{ studentId: 'u-ana', xpTotal: 30, completedNodes: 1, totalNodes: 2 }]),
      roster: [
        { content: [], totalPages: 2 },
        { content: [{ userId: 'u-ana', fullName: 'Ana Sosa' }], totalPages: 2 },
      ],
      nextRoster: [{ content: [{ userId: 'u-ana', fullName: 'Ana Vera' }], totalPages: 1 }],
    });
    await pick(fixture, G_2W1.id);
    expect(text(fixture)).toContain('Ana Sosa');
    expect(rosterPages.at(-1)).toBe(1);

    navigateTo('course-2');
    await fixture.whenStable();
    fixture.detectChanges();
    expect(internals(fixture.componentInstance).groupId()).toBe('');
    expect(rosterPages.at(-1)).toBe(0);
    expect(text(fixture)).not.toContain('Ana Sosa');

    await pick(fixture, G_2W1.id);
    expect(roadmap.asked.at(-1)).toEqual(['course-2', G_2W1.id]);
    expect(text(fixture)).toContain('Ana Vera');
  });

  it('pages the roster instead of rendering every student at once', async () => {
    const students = Array.from({ length: 12 }, (_, index) => ({
      studentId: `u-${index}`,
      xpTotal: 100 - index,
      completedNodes: 0,
      totalNodes: 5,
    }));
    const { fixture } = create({ answer: () => progressOf(G_2W1, students) });

    await pick(fixture, G_2W1.id);

    expect(bodyRows(fixture)).toHaveLength(10);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-pagination'),
    ).not.toBeNull();
  });

  it('keeps the total of each student: it may differ inside the same group', async () => {
    const { fixture } = create({
      answer: () =>
        progressOf(G_2W1, [
          { studentId: 'u-ana', xpTotal: 900, completedNodes: 0, totalNodes: 11 },
          { studentId: 'u-beto', xpTotal: 400, completedNodes: 0, totalNodes: 6 },
        ]),
    });

    await pick(fixture, G_2W1.id);
    const rows = bodyRows(fixture);

    expect(rows[0].textContent).toContain('0 de 11 nodos');
    expect(rows[1].textContent).toContain('0 de 6 nodos');
  });

  it('falls back to a generic label, never the id, when Courses does not bring the name', async () => {
    const { fixture } = create({
      answer: () =>
        progressOf(G_2W1, [
          { studentId: 'abcdef12-3456', xpTotal: 100, completedNodes: 0, totalNodes: 4 },
        ]),
    });

    await pick(fixture, G_2W1.id);

    expect(text(fixture)).toContain('Estudiante sin identificar');
    expect(text(fixture)).not.toContain('abcdef12');
  });

  it('says there are no nodes instead of drawing an empty bar', async () => {
    const { fixture } = create({
      answer: () =>
        progressOf(G_2W1, [{ studentId: 'u-ana', xpTotal: 0, completedNodes: 0, totalNodes: 0 }]),
    });

    await pick(fixture, G_2W1.id);

    expect(text(fixture)).toContain('Sin nodos disponibles');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-progress')).toBeNull();
  });

  it('asks again when the teacher changes the group', async () => {
    const { fixture, roadmap } = create({
      answer: groupId =>
        progressOf(groupId === G_2W1.id ? G_2W1 : G_2W2, [
          { studentId: `u-${groupId}`, xpTotal: 1, completedNodes: 0, totalNodes: 1 },
        ]),
    });

    await pick(fixture, G_2W1.id);
    await pick(fixture, G_2W2.id);

    expect(roadmap.asked.at(-1)).toEqual([COURSE, G_2W2.id]);
    expect(text(fixture)).toContain('1 alumnos en 2W2');
    expect(text(fixture)).not.toContain('2W1 ');
  });

  it('shows the page loading, not a spinner, while the progress of the group is loading', async () => {
    const { fixture } = create({ answer: () => 'loading' });

    await pick(fixture, G_2W1.id);
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.detail-container generic-page-loading')).not.toBeNull();
    expect(el.querySelector('table')).toBeNull();
  });

  it('shows the empty state of a group without students', async () => {
    const { fixture } = create({ answer: () => progressOf(G_2W1, []) });

    await pick(fixture, G_2W1.id);

    expect(text(fixture)).toContain('Esta comisión no tiene alumnos');
    expect((fixture.nativeElement as HTMLElement).querySelector('table')).toBeNull();
  });

  it('shows the error state when the progress fails and reloads it on demand', async () => {
    const { fixture, roadmap } = create({
      answer: (_groupId, attempt) =>
        attempt === 0
          ? 'error'
          : progressOf(G_2W1, [
              { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
            ]),
    });

    await pick(fixture, G_2W1.id);
    expect(text(fixture)).toContain('No pudimos traer el avance de la comisión');

    (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('generic-button')?.click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(roadmap.reload).toHaveBeenCalledTimes(1);
    expect(text(fixture)).toContain('5 de 6 nodos');
  });

  it('says the course has no groups when Courses answers an empty list', () => {
    const { fixture } = create({ groups: resource<CohortGroup[]>([]) });

    expect(text(fixture)).toContain('Este curso no tiene comisiones');
    expect((fixture.nativeElement as HTMLElement).querySelector('select')).toBeNull();
  });

  it('shows the error state when the groups cannot be loaded and reloads them on demand', () => {
    const groups = resource<CohortGroup[]>(undefined, 'error');
    const { fixture } = create({ groups });
    const el = fixture.nativeElement as HTMLElement;

    expect(text(fixture)).toContain('No pudimos traer las comisiones');
    el.querySelector<HTMLElement>('generic-button')?.click();

    expect(groups.reload).toHaveBeenCalled();
  });

  it('reminds that the ranking belongs to the whole cohort and links to it', () => {
    const { fixture } = create();
    const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
      'a.note-link',
    );

    expect(text(fixture)).toContain('El ranking es de todo el curso');
    expect(link?.getAttribute('href')).toBe(`/ranking/${COURSE}`);
  });

  it('shows the comparison table with N rows when there are at least 2 groups', async () => {
    const { fixture } = create({
      cohort: groupId =>
        groupId === G_2W1.id
          ? progressOf(G_2W1, [
              { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
            ])
          : progressOf(G_2W2, [
              { studentId: 'u-beto', xpTotal: 300, completedNodes: 2, totalNodes: 6 },
            ]),
    });
    await fixture.whenStable();
    fixture.detectChanges();

    const comparisonTable = (fixture.nativeElement as HTMLElement).querySelector(
      'app-group-comparison-table',
    );
    expect(comparisonTable).not.toBeNull();

    const rows = comparisonTable?.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);
    expect(rows?.[0].textContent).toContain('2W1');
    expect(rows?.[1].textContent).toContain('2W2');
  });

  it('does not show the comparison table when there is only 1 group', async () => {
    const { fixture } = create({
      groups: resource([G_2W1]),
      cohort: () =>
        progressOf(G_2W1, [{ studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 }]),
    });
    await fixture.whenStable();
    fixture.detectChanges();

    const comparisonTable = (fixture.nativeElement as HTMLElement).querySelector(
      'app-group-comparison-table',
    );
    expect(comparisonTable).toBeNull();
  });

  it('sets groupId and moves focus to the student detail when a comparison row is selected', async () => {
    const { fixture, roadmap } = create({
      cohort: groupId =>
        groupId === G_2W1.id
          ? progressOf(G_2W1, [
              { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
            ])
          : progressOf(G_2W2, [
              { studentId: 'u-beto', xpTotal: 300, completedNodes: 2, totalNodes: 6 },
            ]),
      answer: groupId =>
        progressOf(groupId === G_2W1.id ? G_2W1 : G_2W2, [
          { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
        ]),
    });
    await fixture.whenStable();
    fixture.detectChanges();

    const selectButtons = (
      fixture.nativeElement as HTMLElement
    ).querySelectorAll<HTMLButtonElement>('app-group-comparison-table tbody tr button');
    expect(selectButtons.length).toBeGreaterThanOrEqual(2);

    selectButtons[0].click();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(internals(fixture.componentInstance).groupId()).toBe(G_2W1.id);
    expect(roadmap.asked.at(-1)).toEqual([COURSE, G_2W1.id]);
    expect(text(fixture)).toContain('1 alumnos en 2W1');
  });

  it('reloads the comparison from a failed row and restores its actual progress', async () => {
    const { fixture, roadmap } = create({
      cohort: (groupId, attempt) =>
        groupId === G_2W2.id && attempt === 0
          ? 'error'
          : progressOf(groupId === G_2W1.id ? G_2W1 : G_2W2, []),
    });
    await fixture.whenStable();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const retry = root.querySelector<HTMLButtonElement>('button[aria-label*="Volver a consultar"]');
    expect(retry).not.toBeNull();
    retry?.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(roadmap.reload).toHaveBeenCalledTimes(1);
    expect(root.textContent).not.toContain('No pudimos cargar el avance');
    expect(root.querySelectorAll('app-group-comparison-table tbody tr')).toHaveLength(2);
  });

  it('keeps remaining groups visible when one group fails to load', async () => {
    const { fixture } = create({
      cohort: groupId =>
        groupId === G_2W1.id
          ? progressOf(G_2W1, [
              { studentId: 'u-ana', xpTotal: 900, completedNodes: 5, totalNodes: 6 },
            ])
          : 'error',
    });
    await fixture.whenStable();
    fixture.detectChanges();

    const comparisonTable = (fixture.nativeElement as HTMLElement).querySelector(
      'app-group-comparison-table',
    );
    expect(comparisonTable).not.toBeNull();

    const rows = comparisonTable?.querySelectorAll('tbody tr');
    expect(rows).toHaveLength(2);
    expect(rows?.[0].textContent).toContain('2W1');
    expect(rows?.[0].textContent).toContain('83% de avance promedio');
    expect(rows?.[1].textContent).toContain('2W2');
    expect(rows?.[1].textContent).toContain('No pudimos cargar el avance');
  });
});
