import { HttpErrorResponse } from '@angular/common/http';
import { computed, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';

import { snakeToCamel, transformKeys } from '../../../../../core/utils/case-converter.util';
import { NEVER, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ResourceInvalidationService } from '../../../../../core/realtime/resource-invalidation.service';
import { MiniProfileService } from '../../../../../core/services/mini-profile.service';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { CohortParticipant } from '../../../../courses/data-access/cohort-groups.models';
import { CohortGroupsService } from '../../../../courses/data-access/cohort-groups.service';
import { StudentException } from '../../../../roadmap/data-access/student-exceptions/student-exception.models';
import { StudentExceptionsService } from '../../../../roadmap/data-access/student-exceptions/student-exceptions.service';
import { ChallengesService } from '../../../data-access/challenges.service';
import {
  TrackingAttempt,
  TrackingHeader,
  TrackingPage,
  TrackingPageQuery,
  TrackingRow,
  TrackingSummary,
} from '../../../data-access/submission-tracking.models';
import { SubmissionTrackingService } from '../../../data-access/submission-tracking.service';
import { AppealsCountService } from '../../data-access/appeals-count.service';
import { ChallengeAudience } from '../../data-access/challenge-audience.models';
import { ChallengeAudienceService } from '../../data-access/challenge-audience.service';
import { ContentCatalogService } from '../../data-access/content-catalog.service';
import { PendingCorrection, SuggestionStatus } from '../../data-access/manual-correction.models';
import { ManualCorrectionService } from '../../data-access/manual-correction.service';
import { TheoreticalSubmissionTrackingPageComponent } from './submission-tracking-page.component';

const attempt = (overrides: Partial<TrackingAttempt> = {}): TrackingAttempt => ({
  attemptId: 'a1',
  challengeId: 'challenge-1',
  courseId: 'cohort-1',
  studentId: 's1',
  attemptNumber: 1,
  status: 'STARTED',
  score: null,
  effectiveScore: null,
  verdict: null,
  closureReason: null,
  late: false,
  startedAt: '2026-10-03T10:00:00',
  submittedAt: null,
  completedAt: null,
  ...overrides,
});

const studentRow = (overrides: Partial<TrackingRow> = {}): TrackingRow => ({
  id: 's1',
  studentId: 's1',
  name: 'Test Student',
  studentNumber: '001',
  enrolled: true,
  attempt: attempt(),
  attemptCount: 1,
  ...overrides,
});

const defaultHeader: TrackingHeader = {
  context: { challengeId: 'challenge-1', cohortId: 'cohort-1' },
  challenge: {
    id: 'challenge-1',
    title: 'Test challenge',
    currentVersion: 2,
    type: 'THEORETICAL',
  },
  cohort: {
    id: 'cohort-1',
    courseBaseId: 'base-1',
    courseBaseName: 'Course',
    status: 'ACTIVE',
    startDate: '2026-01-01',
    endDate: '2026-12-01',
    professorRole: 'PROFESSOR',
  },
};

const defaultSummary: TrackingSummary = {
  total: 1,
  solving: 1,
  pending: 0,
  finished: 0,
  notStarted: 0,
  other: 0,
};

const defaultPage = (overrides: Partial<TrackingPage> = {}): TrackingPage => ({
  rows: [studentRow()],
  total: 1,
  variantPool: null,
  ...overrides,
});

describe('TheoreticalSubmissionTrackingPageComponent', () => {
  let hasEvidenceCapability = false;
  const headerValue = signal<TrackingHeader | undefined>(defaultHeader);
  const headerLoading = signal(false);
  const headerStatus = signal<'loading' | 'resolved' | 'error'>('resolved');
  const headerError = signal<unknown>(undefined);
  const headerReload = vi.fn();

  const summaryValue = signal<TrackingSummary | undefined>(defaultSummary);
  const summaryReload = vi.fn();

  const pageValue = signal<TrackingPage | undefined>(defaultPage());
  const pageLoading = signal(false);
  const pageStatus = signal<'loading' | 'resolved' | 'error'>('resolved');
  const pageError = signal<unknown>(undefined);
  const pageReload = vi.fn();
  let capturedQuery: (() => TrackingPageQuery | undefined) | undefined;

  const studentHistory = vi.fn(() => of<TrackingAttempt[]>([]));
  let watched: { scope: () => unknown; onChange: () => void } | undefined;
  const watch = vi.fn(
    (_resource: string, scope: () => unknown, onChange: () => void): (() => void) => {
      watched = { scope, onChange };
      return () => undefined;
    },
  );

  const namesOf = vi.fn((ids: readonly string[]) =>
    of(new Map(ids.map(id => [id, 'Ana Perez'] as const))),
  );
  let isProfessor = true;
  let canCorrectTheory = true;
  let canAuthorAudience = true;
  let canEditRoadmap = true;

  /** The nodes the challenge sits on in the course, read by the exceptions service. */
  const reopenNodes = vi.fn(() => of<string[]>(['node-1']));
  const reopenList = vi.fn(() => of<StudentException[]>([]));
  const exceptionsServiceMock = {
    nodesOfChallenge: reopenNodes,
    listStudentExceptions: reopenList,
    putStudentException: vi.fn(),
    deleteStudentException: vi.fn(),
  };

  /** The groups of the cohort and its students with their groups, read for the batch selector. */
  const cohortGroupsValue = signal<
    { id: string; courseCohortId: string; name: string }[] | undefined
  >(undefined);
  const cohortRosterValue = signal<{ content: CohortParticipant[] } | undefined>(undefined);
  const rosterLoading = signal(false);
  const cohortGroupsMock = {
    listGroups: (): unknown => ({
      value: cohortGroupsValue,
      hasValue: (): boolean => cohortGroupsValue() !== undefined,
      isLoading: (): boolean => false,
      error: (): undefined => undefined,
    }),
    listAllStudents: (): unknown => ({
      students: computed(() => cohortRosterValue()?.content ?? []),
      loading: rosterLoading,
      error: (): null => null,
    }),
  };

  const pendingGroups = signal<
    { contentId: string; challengeId?: string | null; pending: number }[] | undefined
  >(undefined);
  const queueValue = signal<PendingCorrection[] | undefined>(undefined);
  const queueReload = vi.fn();
  const countReload = vi.fn();
  let courseOf: () => string | undefined = () => undefined;
  const manualCorrectionMock = {
    courseCorrections: vi.fn((cohortId: () => string | undefined) => {
      courseOf = cohortId;
      return {
        queue: {
          value: queueValue,
          hasValue: (): boolean => queueValue() !== undefined,
          isLoading: (): boolean => false,
          reload: queueReload,
        },
        pendingByContent: {
          value: pendingGroups,
          hasValue: (): boolean => pendingGroups() !== undefined,
          isLoading: (): boolean => false,
          reload: countReload,
        },
      };
    }),
  };

  /** One open answer of the course queue, written by student s1 in the tracked challenge. */
  const queued = (
    status: SuggestionStatus,
    overrides: Partial<PendingCorrection> = {},
  ): PendingCorrection =>
    ({
      correctionId: 'c1',
      contentId: 'content-1',
      challengeId: 'challenge-1',
      studentId: 's1',
      statement: 'Definí observabilidad',
      instructions: null,
      rubric: null,
      points: 100,
      answer: 'Es entender el sistema',
      gradeScale: 100,
      dueSoon: false,
      suggestion: { status },
      ...overrides,
    }) as PendingCorrection;

  /** The tracked attempt, delivered and waiting for its grade. */
  const delivered = (status = 'PENDING_MANUAL'): TrackingPage =>
    defaultPage({
      rows: [studentRow({ attempt: attempt({ status, submittedAt: '2026-10-03T10:30:00' }) })],
    });

  const annul = vi.fn();
  const success = vi.fn();

  const headerResource = {
    value: headerValue,
    hasValue: (): boolean => headerValue() !== undefined,
    isLoading: headerLoading,
    status: headerStatus,
    error: headerError,
    reload: headerReload,
  };
  const summaryResource = {
    value: summaryValue,
    hasValue: (): boolean => summaryValue() !== undefined,
    isLoading: signal(false),
    status: signal<'resolved'>('resolved'),
    error: signal<unknown>(undefined),
    reload: summaryReload,
  };
  const pageResource = {
    value: pageValue,
    hasValue: (): boolean => pageValue() !== undefined,
    isLoading: pageLoading,
    status: pageStatus,
    error: pageError,
    reload: pageReload,
  };

  /** The quiz history: its versions, or a failed read, whose value() throws as the real resource's. */
  const historyEntries = signal<{ versionNumber: number }[] | undefined>(undefined);
  const historyFails = signal(false);

  const catalogValue = signal({ id: 'challenge-1', type: 'THEORETICAL', currentVersion: 2 });
  const versionsValue = signal([
    { versionNumber: 1, contentReference: 'old-content' },
    { versionNumber: 2, contentReference: 'content-1' },
  ]);
  const catalogLoading = signal(false);
  const catalogError = signal<unknown>(undefined);
  const versionsLoading = signal(false);
  const versionsError = signal<unknown>(undefined);

  const appealsValue = signal<{ pending: number } | undefined>({ pending: 0 });
  const appealsLoading = signal(false);
  const appealsError = signal<unknown>(undefined);
  const appealsResourceMock = {
    value: appealsValue,
    isLoading: appealsLoading,
    error: appealsError,
    reload: vi.fn(),
  };

  const appealsServiceMock = {
    resource: vi.fn((_idFn: () => string | undefined) => appealsResourceMock),
  };

  /** The audience stored for the challenge: read when the drawer opens, written on save. */
  const storedAudience = signal<ChallengeAudience | undefined>(undefined);
  /** A failed read of the audience. Like Angular's resource, `value()` then throws. */
  const audienceError = signal<Error | undefined>(undefined);
  const audienceSave = vi.fn();
  const audienceServiceMock = {
    audienceResource: vi.fn(() => ({
      value: (): ChallengeAudience | undefined => {
        const error = audienceError();
        if (error) throw error;
        return storedAudience();
      },
      hasValue: (): boolean => !audienceError() && storedAudience() !== undefined,
      error: audienceError,
      isLoading: (): boolean => false,
      reload: vi.fn(),
    })),
    saveAudience: audienceSave,
  };

  const challengesServiceMock = {
    getChallengeResource: vi.fn(() => ({
      value: catalogValue,
      isLoading: catalogLoading,
      error: catalogError,
      reload: vi.fn(),
    })),
    getChallengeVersionsResource: vi.fn(() => ({
      value: versionsValue,
      isLoading: versionsLoading,
      error: versionsError,
      reload: vi.fn(),
    })),
  };

  beforeEach(() => {
    hasEvidenceCapability = false;
    isProfessor = true;
    canCorrectTheory = true;
    canAuthorAudience = true;
    pendingGroups.set(undefined);
    queueValue.set(undefined);
    queueReload.mockReset();
    countReload.mockReset();
    namesOf.mockClear();

    storedAudience.set(undefined);
    audienceError.set(undefined);
    headerValue.set(defaultHeader);
    headerLoading.set(false);
    headerStatus.set('resolved');
    headerError.set(undefined);
    headerReload.mockReset();

    summaryValue.set(defaultSummary);
    summaryReload.mockReset();

    pageValue.set(defaultPage());
    pageLoading.set(false);
    pageStatus.set('resolved');
    pageError.set(undefined);
    pageReload.mockReset();
    capturedQuery = undefined;

    studentHistory.mockReset();
    studentHistory.mockImplementation(() => of<TrackingAttempt[]>([]));
    watch.mockClear();
    watched = undefined;
    annul.mockReset();

    canEditRoadmap = true;
    reopenNodes.mockReset();
    reopenNodes.mockImplementation(() => of<string[]>(['node-1']));
    reopenList.mockReset();
    reopenList.mockImplementation(() => of<StudentException[]>([]));
    exceptionsServiceMock.putStudentException.mockReset();
    exceptionsServiceMock.putStudentException.mockImplementation(
      (_nodeId: string, studentId: string) =>
        of({ studentId, availableUntil: null, allowedRetries: 1, note: null }),
    );
    cohortGroupsValue.set(undefined);
    cohortRosterValue.set(undefined);
    rosterLoading.set(false);
    success.mockReset();

    catalogValue.set({ id: 'challenge-1', type: 'THEORETICAL', currentVersion: 2 });
    versionsValue.set([
      { versionNumber: 1, contentReference: 'old-content' },
      { versionNumber: 2, contentReference: 'content-1' },
    ]);
    catalogLoading.set(false);
    catalogError.set(undefined);
    versionsLoading.set(false);
    versionsError.set(undefined);

    appealsValue.set({ pending: 0 });
    appealsLoading.set(false);
    appealsError.set(undefined);

    appealsServiceMock.resource.mockClear();
    challengesServiceMock.getChallengeResource.mockClear();
    challengesServiceMock.getChallengeVersionsResource.mockClear();

    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              paramMap: convertToParamMap({ challengeId: 'challenge-1' }),
              queryParamMap: convertToParamMap({ cohortId: 'cohort-1' }),
            },
            paramMap: of(convertToParamMap({ challengeId: 'challenge-1' })),
            queryParamMap: of(convertToParamMap({ cohortId: 'cohort-1' })),
          },
        },
        {
          provide: SubmissionTrackingService,
          useValue: {
            headerResource: (): typeof headerResource => headerResource,
            summaryResource: (): typeof summaryResource => summaryResource,
            pageResource: (query: () => TrackingPageQuery | undefined): typeof pageResource => {
              capturedQuery = query;
              return pageResource;
            },
            studentHistory,
            annul,
          },
        },
        { provide: ResourceInvalidationService, useValue: { watch } },
        { provide: ChallengesService, useValue: challengesServiceMock },
        { provide: ChallengeAudienceService, useValue: audienceServiceMock },
        { provide: AppealsCountService, useValue: appealsServiceMock },
        {
          provide: ContentCatalogService,
          useValue: {
            historyResource: () => ({
              hasValue: () => !historyFails() && historyEntries() !== undefined,
              value: () => {
                if (historyFails()) throw new Error('ResourceValueError');
                return historyEntries();
              },
            }),
          },
        },
        { provide: ManualCorrectionService, useValue: manualCorrectionMock },
        { provide: ToastService, useValue: { success } },
        { provide: StudentExceptionsService, useValue: exceptionsServiceMock },
        { provide: CohortGroupsService, useValue: cohortGroupsMock },
        { provide: MiniProfileService, useValue: { names: namesOf } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              (capability === 'viewAttemptEvidence' && hasEvidenceCapability) ||
              (capability === 'correctTheoreticalAnswers' && canCorrectTheory) ||
              (capability === 'authorChallenges' && canAuthorAudience) ||
              (capability === 'editRoadmap' && canEditRoadmap),
          },
        },
      ],
    });
    vi.spyOn(TestBed.inject(TokenStoreService), 'hasAnyRole').mockImplementation(() => isProfessor);
  });

  afterEach(() => vi.useRealTimers());

  /** The tracked cohort with three students on the visible page. */
  const threeStudents = (): TrackingPage =>
    defaultPage({
      total: 3,
      rows: [
        studentRow({ id: 's1', studentId: 's1', name: 'Test Student', studentNumber: '001' }),
        studentRow({
          id: 's2',
          studentId: 's2',
          name: 'Lucia Gomez',
          studentNumber: '002',
          attempt: null,
          attemptCount: 0,
        }),
        studentRow({
          id: 's3',
          studentId: 's3',
          name: 'Mateo Ruiz',
          studentNumber: '003',
          attempt: null,
          attemptCount: 0,
        }),
      ],
    });

  const batchRequest = {
    availableUntil: '2030-01-10T23:59:00.000Z',
    allowedRetries: 1,
    note: 'Faltó a la clase',
  };

  it('groupPickIncludesStudentsOnOtherPages', () => {
    cohortGroupsValue.set([{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }]);
    cohortRosterValue.set({
      content: [
        {
          userId: 's1',
          firstName: 'Test',
          lastName: 'Student',
          groups: [{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }],
        },
        {
          userId: 's3',
          firstName: 'Mateo',
          lastName: 'Ruiz',
          groups: [{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }],
        },
        {
          userId: 's9',
          firstName: 'Sofia',
          lastName: 'Diaz',
          groups: [{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }],
        },
        { userId: 's2', firstName: 'Lucia', lastName: 'Gomez', groups: [] },
      ] as CohortParticipant[],
    });
    // Only s1 and s2 are on the currently visible page; s3 and s9 live on other pages.
    pageValue.set(
      defaultPage({
        total: 4,
        rows: [
          studentRow({ id: 's1', studentId: 's1', name: 'Test Student' }),
          studentRow({
            id: 's2',
            studentId: 's2',
            name: 'Lucia Gomez',
            attempt: null,
            attemptCount: 0,
          }),
        ],
      }),
    );
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.batch-group')).not.toBeNull();

    fixture.componentInstance.pickGroup('g1');
    fixture.detectChanges();

    expect([...fixture.componentInstance.batchPicked()].sort()).toEqual(['s1', 's3', 's9']);
    expect(host.querySelector('.batch-count')?.textContent).toContain('3 alumnos seleccionados');
  });

  it('batchTargetsPickedStudentsFromOtherPages', () => {
    cohortRosterValue.set({
      content: [
        { userId: 's1', firstName: 'Test', lastName: 'Student', groups: [] },
        { userId: 's9', firstName: 'Sofia', lastName: 'Diaz', groups: [] },
      ] as CohortParticipant[],
    });
    // Page 1 shows s1 only; s9 lives on page 2.
    pageValue.set(defaultPage({ total: 2, rows: [studentRow()] }));
    const fixture = render();
    const component = fixture.componentInstance;

    component.selectTableRows(['s1']);
    component.toggleBatchStudent('s9', true);

    // Selecting/unselecting on page 1 keeps s9 from page 2 intact.
    component.selectTableRows(['s1']);
    expect([...component.batchPicked()].sort()).toEqual(['s1', 's9']);

    component.openBatch();
    fixture.detectChanges();
    expect(component.batchTargets()).toEqual([
      { studentId: 's1', name: 'Test Student' },
      { studentId: 's9', name: 'Sofia Diaz' },
    ]);

    component.saveBatch(batchRequest);
    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledTimes(2);
    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledWith(
      'node-1',
      's1',
      batchRequest,
    );
    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledWith(
      'node-1',
      's9',
      batchRequest,
    );
  });

  it('hideNotStartedUsesTheAttemptsView', async () => {
    summaryValue.set({ ...defaultSummary, total: 3, solving: 1, notStarted: 2 });
    pageValue.set(threeStudents());
    const fixture = render();
    const page = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(capturedQuery?.()).toMatchObject({ hideNotStarted: false, sort: 'name', page: 0 });
    page.onPageChange(2);
    expect(capturedQuery?.()?.page).toBe(2);

    const toggle = host.querySelector<HTMLInputElement>('.not-started-switch input[role="switch"]');
    expect(toggle).not.toBeNull();
    toggle!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(page.hideNotStarted()).toBe(true);
    // Switches the server query to the attempts view (resets page to 0), without client filtering.
    expect(capturedQuery?.()).toMatchObject({
      hideNotStarted: true,
      sort: 'started_at_desc',
      page: 0,
    });
    expect(page.tableRows().length).toBe(page.rows().length);
  });

  it('reloadsTheSamePageOnInvalidation', () => {
    const fixture = render();
    const page = fixture.componentInstance;
    page.search.set('Lucia');
    page.applySearchNow();
    page.onPageChange(1);
    fixture.detectChanges();

    expect(watched?.scope()).toEqual({ courseId: 'cohort-1', challengeId: 'challenge-1' });
    pageReload.mockClear();
    summaryReload.mockClear();

    watched?.onChange();
    fixture.detectChanges();

    expect(pageReload).toHaveBeenCalledTimes(1);
    expect(summaryReload).toHaveBeenCalledTimes(1);
    expect(capturedQuery?.()).toMatchObject({ page: 1, search: 'Lucia' });
  });

  it('abre la rectificación en una ruta aparte conservando el contexto del curso', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture.componentInstance.rectify();
    expect(navigate).toHaveBeenCalledWith(['/challenges/theoretical', 'challenge-1', 'rectify'], {
      queryParams: { cohortId: 'cohort-1' },
    });
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Rectificar respuestas');
  });

  it('ofrece Corregir pendientes del curso a quien puede corregir, abriendo el contenido del desafío si se conoce', () => {
    pendingGroups.set([
      { contentId: 'content-9', challengeId: 'other', pending: 1 },
      { contentId: 'content-1', challengeId: 'challenge-1', pending: 3 },
    ]);
    const host = render().nativeElement as HTMLElement;
    const link = host.querySelector('a[href^="/courses/cohort-1/grades/corrections"]');

    expect(link?.textContent).toContain('Corregir pendientes');
    expect(link?.getAttribute('href')).toBe(
      '/courses/cohort-1/grades/corrections?content=content-1',
    );
  });

  it('no ofrece Corregir pendientes mientras no se conocen los pendientes del desafío', () => {
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelector('a[href^="/courses/cohort-1/grades/corrections"]')).toBeNull();
  });

  it('no ofrece Corregir pendientes si el desafío no tiene respuestas pendientes', () => {
    pendingGroups.set([
      { contentId: 'content-1', challengeId: 'challenge-1', pending: 0 },
      { contentId: 'content-9', challengeId: 'other', pending: 4 },
    ]);
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelector('a[href^="/courses/cohort-1/grades/corrections"]')).toBeNull();
  });

  it('no ofrece Corregir pendientes a quien no puede corregir', () => {
    canCorrectTheory = false;
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelector('a[href^="/courses/cohort-1/grades/corrections"]')).toBeNull();
  });

  it('nombra por su cuenta al alumno que el padrón no encuentra, en una sola lectura', () => {
    pageValue.set(defaultPage({ rows: [studentRow({ name: null })] }));
    const fixture = render();
    expect(namesOf).toHaveBeenCalledTimes(1);
    expect(namesOf).toHaveBeenCalledWith(['s1']);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.student-name')?.textContent).toContain('Ana Perez');
    expect(host.textContent).not.toContain('Nombre no disponible');
  });

  it('no pide nombres de cuentas si la fila ya trae nombre', () => {
    render();
    expect(namesOf).not.toHaveBeenCalled();
  });

  const rowsOf = (...ids: string[]): TrackingPage =>
    defaultPage({
      rows: [
        studentRow({ studentId: 's1', id: 's1', attempt: attempt({ status: 'SUBMITTED' }) }),
        ...ids.map(id => studentRow({ studentId: id, id, attempt: null, attemptCount: 0 })),
      ],
    });

  it('deja afuera de la pagina a quien la audiencia no admite, pero no a quien ya tiene un intento (QA H-07)', () => {
    pageValue.set(rowsOf('s2', 's3'));
    storedAudience.set({
      mode: 'RESTRICTED',
      groups: [{ id: 'g-1', name: 'Grupo C' }],
      students: [],
      updatedBy: null,
      updatedAt: null,
      admittedStudentIds: ['s3'],
    });
    const page = render().componentInstance;

    expect(page.rows().map(row => row.studentId)).toEqual(['s1', 's3']);
    storedAudience.set(undefined);
  });

  it('muestra a todos mientras no se sabe quien esta en la audiencia', () => {
    pageValue.set(rowsOf('s2'));
    storedAudience.set({
      mode: 'RESTRICTED',
      groups: [{ id: 'g-1', name: 'Grupo C' }],
      students: [],
      updatedBy: null,
      updatedAt: null,
      admittedStudentIds: null,
    });
    const page = render().componentInstance;

    expect(page.rows().map(row => row.studentId)).toContain('s2');
    storedAudience.set(undefined);
  });

  describe('contrato combinado con el back, audiencia restringida (QA H-07)', () => {
    const LOOSE = 'c4a0c0de-0000-4000-8000-000000000012';
    const IN_GROUP = 'c4a0c0de-0000-4000-8000-000000000011';
    const OUTSIDE = 'c4a0c0de-0000-4000-8000-000000000013';
    const GROUP = 'c4a0c0de-0000-4000-8000-00000000000a';
    const TEACHER = 'c4a0c0de-0000-4000-8000-000000000021';

    const fromBack = (json: string): ChallengeAudience =>
      transformKeys(JSON.parse(json), snakeToCamel) as ChallengeAudience;

    const withRoster = `{"mode":"RESTRICTED","groups":[{"id":"${GROUP}","name":"Grupo A"}],"students":[{"id":"${LOOSE}"}],"updated_by":"${TEACHER}","admitted_student_ids":["${LOOSE}","${IN_GROUP}"]}`;
    const withoutRoster = `{"mode":"RESTRICTED","groups":[{"id":"${GROUP}","name":null}],"students":[{"id":"${LOOSE}"}],"updated_by":"${TEACHER}","admitted_student_ids":["${LOOSE}"]}`;

    it('con roster: los admitidos sin intentos aparecen y el que no entra no aparece', () => {
      pageValue.set(rowsOf(LOOSE, IN_GROUP, OUTSIDE));
      storedAudience.set(fromBack(withRoster));
      const page = render().componentInstance;

      const ids = page.rows().map(row => row.studentId);
      expect(ids).toEqual(expect.arrayContaining(['s1', LOOSE, IN_GROUP]));
      expect(ids).not.toContain(OUTSIDE);
    });

    it('sin roster: entran solo los alumnos sueltos, y el de un grupo sin intentos queda afuera', () => {
      pageValue.set(rowsOf(LOOSE, IN_GROUP, OUTSIDE));
      storedAudience.set(fromBack(withoutRoster));
      const page = render().componentInstance;

      const ids = page.rows().map(row => row.studentId);
      expect(ids).toEqual(expect.arrayContaining(['s1', LOOSE]));
      expect(ids).not.toContain(IN_GROUP);
      expect(ids).not.toContain(OUTSIDE);
    });
  });

  it('ofrece Ver entrega aunque la cohorte no informe el rol, y lleva al detalle con el alumno', () => {
    headerValue.set({
      ...defaultHeader,
      cohort: { ...defaultHeader.cohort, professorRole: undefined },
    });
    pageValue.set(
      defaultPage({
        rows: [
          studentRow({
            name: null,
            attempt: attempt({ status: 'SUBMITTED', submittedAt: '2026-10-03T11:00:00' }),
          }),
        ],
      }),
    );
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const host = fixture.nativeElement as HTMLElement;
    const button = Array.from(host.querySelectorAll('generic-button')).find(candidate =>
      candidate.textContent?.includes('Ver entrega'),
    );
    expect(button).toBeDefined();

    fixture.componentInstance.openTeacherReview('a1', fixture.componentInstance.rows()[0]);
    expect(navigate).toHaveBeenCalledWith(['/challenges/theoretical/teacher/attempts', 'a1'], {
      queryParams: {
        cohortId: 'cohort-1',
        challengeId: 'challenge-1',
        studentId: 's1',
        from: 'tracking',
      },
      state: { studentName: 'Ana Perez' },
    });
  });

  it('no ofrece Ver entrega de un intento que el alumno todavía no entregó', () => {
    const host = render().nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('Ver entrega');
  });

  it('no ofrece Ver entrega a quien no es profesor', () => {
    isProfessor = false;
    const host = render().nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('Ver entrega');
  });

  it('vuelve al curso de donde se abrió el seguimiento', () => {
    const host = render().nativeElement as HTMLElement;
    const link = host.querySelector<HTMLAnchorElement>('app-back-link a');
    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/submissions');
    expect(link?.textContent).toContain('Volver al curso');
  });

  it('ofrece rectificar aunque el rol en la cohorte no permita anular intentos', () => {
    headerValue.set({
      ...defaultHeader,
      cohort: { ...defaultHeader.cohort, professorRole: undefined },
    });
    const fixture = render();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Rectificar respuestas');
  });

  it('ubica el botón Rectificar respuestas en la fila del resumen con variante primary y fuera del header', () => {
    const host = render().nativeElement as HTMLElement;
    const headerButton = host.querySelector('header generic-button');
    expect(headerButton).toBeNull();

    const summaryRow = host.querySelector('.summary-row');
    expect(summaryRow).not.toBeNull();
    const button = Array.from(summaryRow?.querySelectorAll('generic-button') ?? []).find(
      candidate => candidate.textContent?.includes('Rectificar respuestas'),
    );
    expect(button).toBeDefined();
    expect(button?.getAttribute('variant')).toBe('primary');
  });

  it('ofrece Reabrir para este alumno en cada fila a quien puede editar el mapa y el desafío está en un nodo', () => {
    const host = render().nativeElement as HTMLElement;
    const actions = Array.from(host.querySelectorAll('generic-button')).filter(candidate =>
      candidate.textContent?.includes('Reabrir para este alumno'),
    );
    expect(actions.length).toBe(1);
    expect(reopenNodes).toHaveBeenCalledWith('cohort-1', 'challenge-1');
  });

  it('no ofrece ni lee reaperturas a quien no puede editar el mapa', () => {
    canEditRoadmap = false;
    const host = render().nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('Reabrir para este alumno');
    expect(host.textContent).not.toContain('Reaperturas vigentes');
    expect(reopenNodes).not.toHaveBeenCalled();
  });

  it('no ofrece reabrir cuando el desafío no está en el mapa del curso', () => {
    reopenNodes.mockImplementation(() => of<string[]>([]));
    const host = render().nativeElement as HTMLElement;
    expect(host.textContent).not.toContain('Reabrir para este alumno');
    expect(host.textContent).toContain('no está en el mapa de la cohorte');
  });

  it('ofrece la casilla de cada alumno y la barra de lote a quien puede editar el mapa', () => {
    pageValue.set(threeStudents());
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelectorAll('tbody input[type="checkbox"]').length).toBe(3);
    expect(host.querySelector('.batch-bar')).toBeNull();
  });

  it('no ofrece casillas ni lote a quien no puede editar el mapa', () => {
    canEditRoadmap = false;
    cohortGroupsValue.set([{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }]);
    pageValue.set(threeStudents());
    const host = render().nativeElement as HTMLElement;
    expect(host.querySelector('tbody input[type="checkbox"]')).toBeNull();
    expect(host.querySelector('.batch-bar')).toBeNull();
  });

  it('reabre en lote a los alumnos marcados con la misma fecha, intentos y motivo', () => {
    pageValue.set(threeStudents());
    const fixture = render();
    const component = fixture.componentInstance;
    component.toggleBatchStudent('s1', true);
    component.toggleBatchStudent('s2', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.batch-count')?.textContent).toContain('2 alumnos seleccionados');

    component.openBatch();
    fixture.detectChanges();
    expect(component.batchTargets()?.map(target => target.studentId)).toEqual(['s1', 's2']);

    component.saveBatch(batchRequest);
    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledTimes(2);
    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledWith(
      'node-1',
      's1',
      batchRequest,
    );
    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledWith(
      'node-1',
      's2',
      batchRequest,
    );
    fixture.detectChanges();
    expect(component.batchTargets()).toBeNull();
    expect(component.batchSummary()).toEqual({ created: 2, failed: [] });
    expect(component.batchCount()).toBe(0);
    expect(host.querySelector('.batch-bar')).toBeNull();
    expect(host.textContent).toContain('2 excepciones creadas');
  });

  it('no marca a los alumnos de un grupo mientras la lista completa todavía se lee', () => {
    cohortGroupsValue.set([{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }]);
    cohortRosterValue.set({
      content: [
        { userId: 's1', groups: [{ id: 'g1', courseCohortId: 'cohort-1', name: 'Grupo A' }] },
      ] as CohortParticipant[],
    });
    rosterLoading.set(true);
    const fixture = render();
    fixture.componentInstance.pickGroup('g1');
    expect(fixture.componentInstance.batchCount()).toBe(0);
    rosterLoading.set(false);
    fixture.componentInstance.pickGroup('g1');
    expect(fixture.componentInstance.batchCount()).toBe(1);
  });

  it('nombra al alumno en la casilla de cada fila, sin repetir el nombre en pantalla', () => {
    pageValue.set(threeStudents());
    const host = render().nativeElement as HTMLElement;
    const check = host.querySelector('tbody input[type="checkbox"]');
    expect(check?.getAttribute('aria-label')).toContain('Elegir a Test Student');
    expect(host.querySelector('tbody')?.textContent).not.toContain('Elegir a');
  });

  it('marca al alumno con la selección de la tabla y lo desmarca al destildarlo', () => {
    pageValue.set(threeStudents());
    const fixture = render();
    const component = fixture.componentInstance;
    const firstKey = String(component.tableRows()[0]['id']);

    component.selectTableRows([firstKey]);
    expect(component.batchCount()).toBe(1);
    expect(component.selectedRowKeys()).toEqual([firstKey]);

    component.selectTableRows([]);
    expect(component.batchCount()).toBe(0);
  });

  it('cuenta los alumnos del lote que ya tienen una reapertura, para avisar que se reemplaza', () => {
    reopenList.mockImplementation(() =>
      of<StudentException[]>([
        {
          studentId: 's1',
          availableUntil: '2026-11-20T23:59:00Z',
          allowedRetries: null,
          note: null,
          createdBy: null,
          createdAt: null,
          updatedBy: null,
          updatedAt: null,
        },
      ]),
    );
    pageValue.set(threeStudents());
    const fixture = render();
    const component = fixture.componentInstance;
    component.toggleBatchStudent('s1', true);
    component.toggleBatchStudent('s2', true);
    component.openBatch();
    fixture.detectChanges();
    expect(component.batchOverwriteCount()).toBe(1);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-student-exception-drawer')
        ?.textContent,
    ).toContain('1 de los alumnos elegidos ya tienen una reapertura');
  });

  it('no abre el lote mientras la lista de reaperturas no está cargada', () => {
    reopenList.mockImplementation(() => NEVER);
    pageValue.set(threeStudents());
    const fixture = render();
    const component = fixture.componentInstance;
    component.toggleBatchStudent('s1', true);
    component.openBatch();
    expect(component.batchReady()).toBe(false);
    expect(component.batchTargets()).toBeNull();
  });

  it('no cierra el lote mientras se guarda', () => {
    pageValue.set(threeStudents());
    const fixture = render();
    const component = fixture.componentInstance;
    component.toggleBatchStudent('s1', true);
    component.openBatch();
    component.batchSaving.set(true);
    component.closeBatch();
    expect(component.batchTargets()).not.toBeNull();
    component.batchSaving.set(false);
    component.closeBatch();
    expect(component.batchTargets()).toBeNull();
  });

  it('vuelve a abrir la confirmación de quitar una reapertura después de un fallo', () => {
    exceptionsServiceMock.deleteStudentException.mockImplementation(() =>
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    const fixture = render();
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;
    component.askRemovalFromList('s1');
    fixture.detectChanges();
    expect(host.querySelector('generic-confirm-modal')).not.toBeNull();

    component.confirmRemoval();
    fixture.detectChanges();
    expect(component.removalFailed()).toBe(true);
    expect(host.querySelector('generic-confirm-modal')).toBeNull();

    component.askRemovalFromList('s1');
    fixture.detectChanges();
    expect(host.querySelector('generic-confirm-modal')).not.toBeNull();
  });

  it('un fallo parcial no corta el lote: sigue con los demás y resume quién no se pudo reabrir y por qué', () => {
    exceptionsServiceMock.putStudentException.mockImplementation(
      (_nodeId: string, studentId: string) =>
        studentId === 's2'
          ? throwError(() => new HttpErrorResponse({ status: 422 }))
          : of({ studentId, availableUntil: null, allowedRetries: 1, note: null }),
    );
    pageValue.set(threeStudents());
    const fixture = render();
    const component = fixture.componentInstance;
    component.toggleBatchStudent('s1', true);
    component.toggleBatchStudent('s2', true);
    component.toggleBatchStudent('s3', true);
    component.openBatch();
    component.saveBatch(batchRequest);
    fixture.detectChanges();

    expect(exceptionsServiceMock.putStudentException).toHaveBeenCalledTimes(3);
    const summary = component.batchSummary();
    expect(summary?.created).toBe(2);
    expect(summary?.failed.map(item => [item.studentId, item.reason])).toEqual([
      ['s2', 'notEnrolled'],
    ]);
    expect([...component.batchPicked()]).toEqual(['s2']);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('2 excepciones creadas; 1 no se pudieron crear');
    expect(host.querySelector('.batch-failures')?.textContent).toContain('Lucia Gomez');
    expect(host.querySelector('.batch-failures')?.textContent).toContain('no está inscripto');
  });

  it('lista las reaperturas vigentes con el nombre del alumno y su cierre', () => {
    reopenList.mockImplementation(() =>
      of<StudentException[]>([
        {
          studentId: 's1',
          availableUntil: '2026-11-20T23:59:00Z',
          allowedRetries: null,
          note: 'Viaje',
          createdBy: 'prof-1',
          createdAt: '2026-11-13T10:00:00Z',
          updatedBy: 'prof-1',
          updatedAt: '2026-11-13T10:00:00Z',
        },
      ]),
    );
    const host = render().nativeElement as HTMLElement;
    const item = host.querySelector('.reopening');
    expect(item?.textContent).toContain('Test Student');
    expect(item?.textContent).toContain('Motivo: Viaje');
    expect(item?.textContent).toContain('Editar');
    expect(item?.textContent).toContain('Quitar');
  });

  it('no ofrece editar la audiencia desde el seguimiento, ni a quien puede escribir el desafío', () => {
    canAuthorAudience = true;
    const host = render().nativeElement as HTMLElement;
    const action = Array.from(host.querySelectorAll('generic-button')).find(candidate =>
      candidate.textContent?.includes('Audiencia'),
    );
    expect(action).toBeUndefined();
  });

  it('abre la revisión de integridad del desafío en este curso, con las dos cosas en la URL', () => {
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const host = fixture.nativeElement as HTMLElement;
    const button = Array.from(host.querySelectorAll('.summary-row generic-button')).find(
      candidate => candidate.textContent?.includes('Revisión de integridad'),
    );
    expect(button).toBeDefined();

    fixture.componentInstance.openIntegrity();
    expect(navigate).toHaveBeenCalledWith(['/challenges/theoretical/integrity'], {
      queryParams: { cohortId: 'cohort-1', challengeId: 'challenge-1' },
    });
  });

  it('muestra los 6 contadores de resumen compactos con sus etiquetas y valores correspondientes', () => {
    appealsValue.set({ pending: 3 });
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const stats = host.querySelectorAll('.stats generic-stat');
    expect(stats.length).toBe(6);

    const statsText = host.querySelector('.stats')?.textContent ?? '';
    expect(statsText).toContain('Alumnos');
    expect(statsText).toContain('Resolviendo');
    expect(statsText).toContain('Esperando corrección');
    expect(statsText).toContain('Finalizados');
    expect(statsText).toContain('Sin empezar');
    expect(statsText).toContain('Preguntas con apelación');
  });

  it('muestra el número de preguntas apeladas y tono de atención si pending > 0', () => {
    appealsValue.set({ pending: 4 });
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const statElements = host.querySelectorAll('.stats generic-stat');
    const appealsStat = statElements[5];
    expect(appealsStat.textContent).toContain('4');
    expect(appealsStat.querySelector('.tone-gold')).not.toBeNull();
    expect(fixture.componentInstance.appealsTone()).toBe('gold');
  });

  it('usa tono neutral si pending es 0', () => {
    appealsValue.set({ pending: 0 });
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const statElements = host.querySelectorAll('.stats generic-stat');
    const appealsStat = statElements[5];
    expect(appealsStat.textContent).toContain('0');
    expect(appealsStat.querySelector('.tone-neutral')).not.toBeNull();
    expect(fixture.componentInstance.appealsTone()).toBe('neutral');
  });

  it('muestra "—" durante la carga sin alterar los otros 5 contadores', () => {
    appealsLoading.set(true);
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const statElements = host.querySelectorAll('.stats generic-stat');
    const appealsStat = statElements[5];
    expect(appealsStat.textContent).toContain('—');
    expect(appealsStat.querySelector('.tone-neutral')).not.toBeNull();
    expect(fixture.componentInstance.appealsTone()).toBe('neutral');
    expect(statElements[0].textContent).toContain('1');
  });

  it('muestra "—" con aviso accesible discreto ante error sin romper el resto de la página', () => {
    appealsError.set(new Error('Network error'));
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const statElements = host.querySelectorAll('.stats generic-stat');
    const appealsStat = statElements[5];
    expect(appealsStat.textContent).toContain('—');
    expect(appealsStat.querySelector('.tone-neutral')).not.toBeNull();
    expect(fixture.componentInstance.appealsTone()).toBe('neutral');
    expect(appealsStat.getAttribute('aria-label')).toContain(
      'No se pudieron consultar las apelaciones',
    );
    expect(host.querySelector('.table-scroll')).not.toBeNull();
  });

  it('muestra "—" y no solicita apelaciones si ninguna versión tiene cuestionario', () => {
    versionsValue.set([]);
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const statElements = host.querySelectorAll('.stats generic-stat');
    const appealsStat = statElements[5];
    expect(appealsStat.textContent).toContain('—');
    expect(appealsStat.getAttribute('aria-label')).toContain('Sin cuestionario asociado');
    expect(appealsServiceMock.resource.mock.calls[0]?.[0]()).toBeUndefined();
  });

  it('cuenta aunque la versión vigente no tenga cuestionario, si una anterior lo tiene', () => {
    versionsValue.set([
      { versionNumber: 1, contentReference: 'content-old' },
      { versionNumber: 2, contentReference: null },
    ] as never);
    const fixture = render();
    expect(appealsServiceMock.resource.mock.calls[0]?.[0]()).toBe('challenge-1');
    expect(fixture.componentInstance.appealsTooltipText()).not.toBe('Sin cuestionario asociado');
  });

  it('muestra la versión del cuestionario, la misma del Historial', () => {
    historyEntries.set([{ versionNumber: 1 }, { versionNumber: 6 }, { versionNumber: 3 }]);
    const fixture = render();
    expect((fixture.nativeElement as HTMLElement).querySelector('.context')?.textContent).toContain(
      '6',
    );
  });

  it('si falla la lectura del historial, Seguimiento sigue visible con la versión del Motor', () => {
    historyFails.set(true);
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.context')?.textContent).toContain('2');
    expect(host.querySelectorAll('.stats generic-stat').length).toBeGreaterThan(0);
  });

  it('cuenta las apelaciones por desafío, para sumar las de todas sus versiones', () => {
    render();
    expect(appealsServiceMock.resource.mock.calls[0]?.[0]()).toBe('challenge-1');
  });

  it('incluye tooltip y texto accesible con la descripción de apelaciones pendientes', () => {
    appealsValue.set({ pending: 2 });
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const stat = host.querySelectorAll('.stats generic-stat')[5];
    expect(stat.getAttribute('aria-label')).toContain(
      'Apelaciones de alumnos pendientes de revisar en este cuestionario',
    );
    expect(fixture.componentInstance.appealsTooltipText()).toBe(
      'Apelaciones de alumnos pendientes de revisar en este cuestionario',
    );
  });

  it('no afecta a los otros 5 contadores cuando cambia el estado de apelaciones', () => {
    appealsValue.set({ pending: 5 });
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const stats = host.querySelectorAll('.stats generic-stat');
    expect(stats[0].textContent).toContain('Alumnos');
    expect(stats[1].textContent).toContain('Resolviendo');
    expect(stats[2].textContent).toContain('Esperando corrección');
    expect(stats[3].textContent).toContain('Finalizados');
    expect(stats[4].textContent).toContain('Sin empezar');
    expect(fixture.componentInstance.summary().total).toBe(1);
    expect(fixture.componentInstance.summary().solving).toBe(1);
    expect(fixture.componentInstance.summary().finished).toBe(0);
  });

  describe('progreso de la corrección', () => {
    const stateText = (fixture: ComponentFixture<unknown>): string =>
      (fixture.nativeElement as HTMLElement).querySelector('.attempt-state')?.textContent?.trim() ??
      '';

    it('lee la cola del curso de la URL solo para quien puede corregir', () => {
      render();
      expect(courseOf()).toBe('cohort-1');
    });

    it('no lee la cola a quien no puede corregir', () => {
      canCorrectTheory = false;
      render();
      expect(courseOf()).toBeUndefined();
    });

    it('marca la corrección en proceso mientras la sugerencia no llegó, con un indicador', () => {
      pageValue.set(delivered());
      queueValue.set([queued('REQUESTED')]);
      const fixture = render();

      expect(stateText(fixture)).toBe('Corrección en proceso');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.attempt-state generic-spinner'),
      ).not.toBeNull();
    });

    it('marca la entrega lista para corregir cuando todas sus respuestas tienen sugerencia', () => {
      pageValue.set(delivered());
      queueValue.set([queued('SUGGESTED'), queued('NO_ORIGIN', { correctionId: 'c2' })]);
      const fixture = render();

      expect(stateText(fixture)).toBe('Lista para corregir');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.attempt-state generic-spinner'),
      ).toBeNull();
    });

    it('conserva el estado del motor mientras la cola no se conoce', () => {
      pageValue.set(delivered());
      const fixture = render();

      expect(stateText(fixture)).toBe('Esperando corrección');
    });

    it('vuelve a leer la cola y los pendientes mientras hay una corrección en proceso', () => {
      vi.useFakeTimers();
      pageValue.set(delivered());
      queueValue.set([queued('REQUESTED')]);
      render();

      vi.advanceTimersByTime(5_000);

      expect(queueReload).toHaveBeenCalledTimes(1);
      expect(countReload).toHaveBeenCalledTimes(1);
      expect(pageReload).not.toHaveBeenCalled();
    });

    it('no relee ni la cola ni los intentos por timer cuando ninguna corrección está en proceso', () => {
      vi.useFakeTimers();
      pageValue.set(delivered());
      queueValue.set([queued('SUGGESTED')]);
      render();

      // The 10 s base poll is gone (replaced by SSE push); the 5 s poll is idle when no correction runs.
      vi.advanceTimersByTime(15_000);

      expect(queueReload).not.toHaveBeenCalled();
      expect(pageReload).not.toHaveBeenCalled();
      expect(summaryReload).not.toHaveBeenCalled();
    });

    it('relee también los intentos en segundo plano mientras una entrega todavía no llegó a la cola', () => {
      vi.useFakeTimers();
      pageValue.set(delivered('SUBMITTED'));
      queueValue.set([]);
      const fixture = render();

      vi.advanceTimersByTime(5_000);

      expect(queueReload).toHaveBeenCalledTimes(1);
      expect(pageReload).toHaveBeenCalledTimes(1);
      expect(summaryReload).toHaveBeenCalledTimes(1);
      // The background read keeps the table on screen instead of the skeleton.
      fixture.detectChanges();
      expect((fixture.nativeElement as HTMLElement).querySelector('generic-skeleton')).toBeNull();
      expect(stateText(fixture)).toBe('Corrección en proceso');
    });

    it('anuncia la entrega que pasa a estar lista para corregir', () => {
      pageValue.set(delivered());
      queueValue.set([queued('REQUESTED')]);
      const fixture = render();
      const status = (): string =>
        (fixture.nativeElement as HTMLElement)
          .querySelector('[role="status"].tpi-sr-only')
          ?.textContent?.trim() ?? '';
      expect(status()).toBe('');

      queueValue.set([queued('SUGGESTED')]);
      fixture.detectChanges();

      expect(status()).toBe('Ya se puede corregir la entrega de Test Student.');
      expect(stateText(fixture)).toBe('Lista para corregir');
    });
  });

  function render(): ComponentFixture<TheoreticalSubmissionTrackingPageComponent> {
    const fixture = TestBed.createComponent(TheoreticalSubmissionTrackingPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('renders the real context, student identity and pending score without mock placeholders', () => {
    const fixture = render();
    const text = (fixture.nativeElement as HTMLElement).textContent;
    expect(text).toContain('Test challenge');
    expect(text).toContain('Test Student');
    expect(text).toContain('001');
    expect(fixture.componentInstance.scoreLabel(fixture.componentInstance.rows()[0])).toBe('—');
  });

  it('keeps a real zero score and does not invent a /100 scale', () => {
    pageValue.set(defaultPage({ rows: [studentRow({ attempt: attempt({ score: 0 }) })] }));
    const page = render().componentInstance;
    expect(page.scoreLabel(page.rows()[0])).toBe('0');
  });

  it('shows the effective score and keeps the original when the retry penalty applied', () => {
    pageValue.set(
      defaultPage({
        rows: [studentRow({ attempt: attempt({ score: 8, effectiveScore: 6.4 }) })],
      }),
    );
    const page = render().componentInstance;

    expect(page.scoreLabel(page.rows()[0])).toBe('6,4');
    expect(page.rawScoreLabel(page.rows()[0])).toContain('8');
  });
});
