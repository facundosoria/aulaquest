import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';

import { Subject, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  mockOverlayLayout,
  press,
  settle,
} from '../../../../core/a11y/testing/overlay-focus-test-helpers';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { ApiError, ErrorTypeSlug } from '../../../../core/models/problem-details.model';
import { ResourceInvalidationService } from '../../../../core/realtime/resource-invalidation.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  TrackingAttempt,
  TrackingHeader,
  TrackingPage,
  TrackingPageQuery,
  TrackingRow,
  TrackingSummary,
} from '../../data-access/submission-tracking.models';
import { SubmissionTrackingService } from '../../data-access/submission-tracking.service';
import { ChallengeVariant } from '../../practical-challenges/data-access/challenge-variants.models';
import { CourseIntegrityRow } from '../../practical-challenges/evidence/data-access/evidence-integrity';
import { IntegrityBoardService } from '../../practical-challenges/evidence/data-access/integrity-board.service';
import { SubmissionTrackingPageComponent } from './submission-tracking-page.component';

/** A Motor refusal as the auth interceptor hands it over: an `ApiError`, not an `HttpErrorResponse`. */
function problem(status: number, slug: ErrorTypeSlug): ApiError {
  return new ApiError(
    {
      type: 'https://tpi.utn.frc/errors/' + slug,
      title: slug,
      status,
      detail: 'Refused.',
      instance: '/api/engine-challenge',
      requestId: 'request-1',
    },
    slug,
  );
}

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
    type: 'PRACTICAL',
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

describe('SubmissionTrackingPageComponent', () => {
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

  const boardRead = new Subject<ReadonlyMap<string, CourseIntegrityRow>>();
  const signalsOf = (
    attemptId: string,
    priorityCount: number,
    similarity: number | null,
  ): CourseIntegrityRow => ({
    attemptId,
    studentId: 's1',
    submitted: true,
    reviewSignalCount: priorityCount,
    integritySignalCount: 0,
    priorityCount,
    maxSimilarity: similarity,
    similarityStatus: 'DONE',
    origin: 'ENVIRONMENT',
  });

  const annul = vi.fn();
  const studentHistory = vi.fn(() => of<TrackingAttempt[]>([]));
  const success = vi.fn();

  let watched: { scope: () => unknown; onChange: () => void } | undefined;
  const watch = vi.fn(
    (_resource: string, scope: () => unknown, onChange: () => void): (() => void) => {
      watched = { scope, onChange };
      return () => undefined;
    },
  );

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

  beforeEach(() => {
    hasEvidenceCapability = false;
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

    annul.mockReset();
    studentHistory.mockReset();
    studentHistory.mockImplementation(() => of<TrackingAttempt[]>([]));
    success.mockReset();
    watch.mockClear();
    watched = undefined;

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
        {
          provide: IntegrityBoardService,
          useValue: { board: (): Subject<ReadonlyMap<string, CourseIntegrityRow>> => boardRead },
        },
        { provide: ToastService, useValue: { success } },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'viewAttemptEvidence' && hasEvidenceCapability,
          },
        },
      ],
    });
  });

  afterEach(() => vi.useRealTimers());

  function render(): ComponentFixture<SubmissionTrackingPageComponent> {
    const fixture = TestBed.createComponent(SubmissionTrackingPageComponent);
    fixture.detectChanges();
    return fixture;
  }

  it('showsOneRowPerStudentWithAttemptCount', () => {
    pageValue.set(
      defaultPage({
        total: 2,
        rows: [
          studentRow({ id: 's1', studentId: 's1', name: 'Ana Perez', attemptCount: 3 }),
          studentRow({
            id: 's2',
            studentId: 's2',
            name: 'Luis Gomez',
            attempt: null,
            attemptCount: 0,
          }),
        ],
      }),
    );
    const fixture = render();
    const element = fixture.nativeElement as HTMLElement;

    expect(fixture.componentInstance.tableRows()).toEqual([{ id: 's1' }, { id: 's2' }]);
    expect(element.textContent).toContain('3 intentos');
    expect(fixture.componentInstance.canExpandRow({ id: 's1' })).toBe(true);
    expect(fixture.componentInstance.canExpandRow({ id: 's2' })).toBe(false);
  });

  it('historyLoadsOnExpandAndCanAnnulAnOlderAttempt', () => {
    const older = attempt({ attemptId: 'a-old', attemptNumber: 1, status: 'PENDING_MANUAL' });
    const latest = attempt({ attemptId: 'a-new', attemptNumber: 2, status: 'COMPLETED' });
    pageValue.set(defaultPage({ rows: [studentRow({ attempt: latest, attemptCount: 2 })] }));
    studentHistory.mockReturnValue(of([latest, older]));
    annul.mockReturnValue(of({ status: 'FAILED', closureReason: 'CANCELLED' }));

    const fixture = render();
    const page = fixture.componentInstance;
    expect(studentHistory).not.toHaveBeenCalled();

    page.expandedRowKeys.set(['s1']);
    fixture.detectChanges();

    expect(studentHistory).toHaveBeenCalledTimes(1);
    expect(studentHistory).toHaveBeenCalledWith(
      { challengeId: 'challenge-1', cohortId: 'cohort-1' },
      's1',
    );
    expect(page.historyOf('s1')?.attempts.map(item => item.attemptId)).toEqual(['a-new', 'a-old']);

    // Latest is COMPLETED (not annullable), older is PENDING_MANUAL (annullable from detail).
    expect(page.annullable(page.rows()[0])).toBe(false);
    expect(page.canAnnulSpecificAttempt(older)).toBe(true);

    page.openAnnulment(page.rows()[0], older);
    page.reason.set('Duplicate older submission');
    page.submitAnnulment(new Event('submit'));

    expect(annul).toHaveBeenCalledWith(
      { challengeId: 'challenge-1', cohortId: 'cohort-1' },
      'a-old',
      'Duplicate older submission',
    );
    expect(pageReload).toHaveBeenCalledTimes(1);
    expect(summaryReload).toHaveBeenCalledTimes(1);
    // Expanded row history refreshes after annulment clears the cache.
    expect(studentHistory).toHaveBeenCalledTimes(2);
  });

  it('sortByStatusSwitchesToTheAttemptsView', () => {
    const fixture = render();
    const page = fixture.componentInstance;
    expect(capturedQuery?.()).toMatchObject({ sort: 'name', page: 0, hideNotStarted: false });

    page.onPageChange(2);
    expect(capturedQuery?.()?.page).toBe(2);

    page.setSort('status');
    fixture.detectChanges();

    expect(capturedQuery?.()).toMatchObject({ sort: 'status', page: 0 });
  });

  it('reloadsTheSamePageOnInvalidation', () => {
    const fixture = render();
    const page = fixture.componentInstance;
    page.search.set('Ana');
    page.applySearchNow();
    page.setSort('score_desc');
    page.onPageChange(2);
    fixture.detectChanges();

    expect(watched?.scope()).toEqual({ courseId: 'cohort-1', challengeId: 'challenge-1' });
    pageReload.mockClear();
    summaryReload.mockClear();

    watched?.onChange();
    fixture.detectChanges();

    expect(pageReload).toHaveBeenCalledTimes(1);
    expect(summaryReload).toHaveBeenCalledTimes(1);
    expect(page.page()).toBe(2);
    expect(page.search()).toBe('Ana');
    expect(page.sort()).toBe('score_desc');
    expect(capturedQuery?.()).toMatchObject({ page: 2, search: 'Ana', sort: 'score_desc' });
  });

  it('noPollingTimerIsRegistered', () => {
    vi.useFakeTimers();
    const intervalSpy = vi.spyOn(globalThis, 'setInterval');
    render();

    vi.advanceTimersByTime(60_000);

    expect(intervalSpy).not.toHaveBeenCalled();
    expect(pageReload).not.toHaveBeenCalled();
    expect(summaryReload).not.toHaveBeenCalled();
  });

  it('keeps the previous page without flashing an error callout when a background reload fails', () => {
    const fixture = render();
    watched?.onChange();
    pageLoading.set(true);
    fixture.detectChanges();
    pageLoading.set(false);
    pageStatus.set('error');
    pageError.set(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();

    expect(fixture.componentInstance.isPageError()).toBe(false);
    expect(fixture.componentInstance.rows()).toHaveLength(1);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).toBeNull();
  });

  it('jumps to the last page when the current page comes back empty with total > 0', () => {
    const fixture = render();
    const page = fixture.componentInstance;
    page.onPageChange(3);
    pageValue.set(defaultPage({ rows: [], total: 25 }));
    fixture.detectChanges();

    expect(page.page()).toBe(1);
  });

  it('shows a refine message when the attempts-view search matched more than 100 students', () => {
    pageValue.set(defaultPage({ rows: [], total: 0, tooBroad: true }));
    const fixture = render();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('más de 100 alumnos');
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-table')).toBeNull();
  });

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

  it('shows the variant column and numbers each variant by its position in the pool', () => {
    const pool = (id: string): ChallengeVariant => ({
      id,
      challengeId: 'challenge-1',
      provisioningStatus: 'READY',
      creationDatetime: '2026-10-01T10:00:00Z',
    });
    pageValue.set(
      defaultPage({
        total: 2,
        rows: [
          studentRow({
            id: 's1',
            studentId: 's1',
            attempt: attempt({ attemptId: 'a1', variantId: 'variant-2' }),
          }),
          studentRow({
            id: 's2',
            studentId: 's2',
            attempt: attempt({ attemptId: 'a2', studentId: 's2', variantId: 'challenge-1' }),
          }),
        ],
        variantPool: [pool('challenge-1'), pool('variant-1'), pool('variant-2')],
      }),
    );
    const page = render().componentInstance;

    expect(page.columns().map(column => column.key)).toContain('variant');
    expect(page.variantText(page.rows()[0])).toBe('Variante 2');
    expect(page.variantText(page.rows()[1])).toBe('Base');
  });

  it('keeps the variant column out of a table without variant attempts', () => {
    pageValue.set(
      defaultPage({ rows: [studentRow({ attempt: attempt({ variantId: 'challenge-1' }) })] }),
    );
    const page = render().componentInstance;

    expect(page.columns().map(column => column.key)).not.toContain('variant');
  });

  it('names a variant by its short id when the pool cannot be read', () => {
    pageValue.set(
      defaultPage({
        rows: [studentRow({ attempt: attempt({ variantId: 'b7f3c2d9-4e5a' }) })],
        variantPool: null,
      }),
    );
    const page = render().componentInstance;

    expect(page.columns().map(column => column.key)).toContain('variant');
    expect(page.variantText(page.rows()[0])).toBe('Variante b7f3c2d9');
  });

  it('requires a non-blank reason and never makes an optimistic local cancellation', () => {
    const page = render().componentInstance;
    const pending = new Subject<unknown>();
    annul.mockReturnValue(pending);
    page.openAnnulment(page.rows()[0]);
    page.reason.set('   ');
    page.submitAnnulment(new Event('submit'));
    expect(annul).not.toHaveBeenCalled();
    page.reason.set('Real reason');
    page.submitAnnulment(new Event('submit'));
    page.submitAnnulment(new Event('submit'));
    expect(annul).toHaveBeenCalledTimes(1);
    expect(page.rows()[0].attempt?.status).toBe('STARTED');
    expect(pageReload).not.toHaveBeenCalled();
    pending.next({ status: 'FAILED', closureReason: 'CANCELLED' });
    pending.complete();
    expect(pageReload).toHaveBeenCalledTimes(1);
    expect(summaryReload).toHaveBeenCalledTimes(1);
    expect(success).toHaveBeenCalledTimes(1);
    expect(page.selected()).toBeNull();
    expect(page.submitting()).toBe(false);
  });

  it('focuses the required reason when annulment is invalid', async () => {
    const fixture = render();
    const page = fixture.componentInstance;
    page.openAnnulment(page.rows()[0]);
    await fixture.whenStable();
    page.submitAnnulment(new Event('submit'));
    await fixture.whenStable();

    expect(document.activeElement).toBe(
      (fixture.nativeElement as HTMLElement).querySelector('.annul-form textarea'),
    );
    expect(annul).not.toHaveBeenCalled();
  });

  it.each(['THEORETICAL', 'PRACTICAL'] as const)(
    'preserves the reason after an unclassified conflict in a %s challenge',
    type => {
      headerValue.set({ ...defaultHeader, challenge: { ...defaultHeader.challenge, type } });
      const page = render().componentInstance;
      const pending = new Subject<unknown>();
      annul.mockReturnValue(pending);
      page.openAnnulment(page.rows()[0]);
      page.reason.set('Keep this reason');
      page.submitAnnulment(new Event('submit'));
      pending.error(new HttpErrorResponse({ status: 409 }));
      expect(page.reason()).toBe('Keep this reason');
      expect(page.mutationError()).toContain('por su estado actual');
      expect(page.mutationError()).not.toContain('ya está cerrado');
      expect(success).not.toHaveBeenCalled();
      expect(page.submitting()).toBe(false);
    },
  );

  it.each(['THEORETICAL', 'PRACTICAL'] as const)(
    'handles the Motor problem response in a %s challenge without inferring closure',
    type => {
      headerValue.set({ ...defaultHeader, challenge: { ...defaultHeader.challenge, type } });
      const page = render().componentInstance;
      const pending = new Subject<unknown>();
      annul.mockReturnValue(pending);
      page.openAnnulment(page.rows()[0]);
      page.reason.set('Keep this reason');
      page.submitAnnulment(new Event('submit'));
      pending.error(problem(409, 'attempt-already-closed'));
      expect(page.mutationError()).toContain('por su estado actual');
      expect(page.reason()).toBe('Keep this reason');
    },
  );

  it('does not offer cancellation to a read-only cohort professor', () => {
    headerValue.set({
      ...defaultHeader,
      cohort: { ...defaultHeader.cohort, professorRole: 'PROFESSOR_READ_ONLY' },
    });
    const page = render().componentInstance;
    page.openAnnulment(page.rows()[0]);
    expect(page.selected()).toBeNull();
    expect(page.canAnnul(page.rows()[0])).toBe(false);
  });

  it('shows the evidence hand-off to a read-only professor with the capability, without annulment', () => {
    hasEvidenceCapability = true;
    headerValue.set({
      ...defaultHeader,
      cohort: { ...defaultHeader.cohort, professorRole: 'PROFESSOR_READ_ONLY' },
    });
    const fixture = render();
    const page = fixture.componentInstance;
    const element = fixture.nativeElement as HTMLElement;

    expect(page.columns().map(column => column.key)).toContain('action');
    expect(element.querySelector('app-evidence-entry-link generic-button')).not.toBeNull();
    expect(page.annullable(page.rows()[0])).toBe(false);
    expect(
      Array.from(element.querySelectorAll('generic-table generic-button')).some(button =>
        button.textContent?.includes('Anular'),
      ),
    ).toBe(false);
  });

  it('does not render the evidence hand-off without the capability', () => {
    const element = render().nativeElement as HTMLElement;
    expect(element.querySelector('app-evidence-entry-link generic-button')).toBeNull();
  });

  it('does not render the evidence hand-off for theoretical challenges', () => {
    hasEvidenceCapability = true;
    headerValue.set({
      ...defaultHeader,
      challenge: { ...defaultHeader.challenge, type: 'THEORETICAL' },
    });
    const element = render().nativeElement as HTMLElement;
    expect(element.querySelector('app-evidence-entry-link')).toBeNull();
  });

  it('offers no action column for a theoretical challenge a read-only professor may review', () => {
    hasEvidenceCapability = true;
    headerValue.set({
      ...defaultHeader,
      challenge: { ...defaultHeader.challenge, type: 'THEORETICAL' },
      cohort: { ...defaultHeader.cohort, professorRole: 'PROFESSOR_READ_ONLY' },
    });
    const fixture = render();
    const page = fixture.componentInstance;
    const element = fixture.nativeElement as HTMLElement;

    expect(page.showsEvidence()).toBe(false);
    expect(page.columns().map(column => column.key)).not.toContain('action');
    expect(element.querySelector('app-evidence-entry-link')).toBeNull();
  });

  it('names the student in the per-row evidence control for a practical challenge', () => {
    hasEvidenceCapability = true;
    const fixture = render();
    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'app-evidence-entry-link button',
    );

    expect(button).not.toBeNull();
    expect(button?.textContent?.trim()).toBe('Ver entrega');
    expect(button?.getAttribute('aria-label')).toBe('Ver entrega de Test Student');
  });

  it('navigates from a practical attempt row to the teacher review of its delivery', () => {
    hasEvidenceCapability = true;
    const fixture = render();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const link = (fixture.nativeElement as HTMLElement).querySelector(
      'app-evidence-entry-link generic-button',
    );

    expect(link).not.toBeNull();
    link?.dispatchEvent(new MouseEvent('click', { bubbles: true }));

    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/attempts', 'a1', 'review'], {
      queryParams: { challengeId: 'challenge-1', cohortId: 'cohort-1' },
    });
  });

  it('puts the signals and the similarity of each attempt next to it, once they are read', () => {
    hasEvidenceCapability = true;
    const fixture = render();
    const page = fixture.componentInstance;
    const row = page.rows()[0];

    expect(page.columns().map(column => column.key)).toEqual(
      expect.arrayContaining(['signals', 'similarity']),
    );
    expect(page.boardState()).toBe('loading');
    expect(page.signalsLabel(row)).toBe('…');

    boardRead.next(new Map([['a1', signalsOf('a1', 2, 0.826)]]));
    fixture.detectChanges();
    expect(page.boardState()).toBe('ready');
    expect(page.signalsLabel(row)).toBe('2');
    expect(page.similarityLabel(row)).toBe('83 %');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('no cambian la nota');
  });

  it('shows a dash when an attempt has no similarity and says when the signals could not be read', () => {
    hasEvidenceCapability = true;
    const fixture = render();
    const page = fixture.componentInstance;

    boardRead.next(new Map([['a1', signalsOf('a1', 0, null)]]));
    expect(page.signalsLabel(page.rows()[0])).toBe('0');
    expect(page.similarityLabel(page.rows()[0])).toBe('—');

    boardRead.error(new Error('boom'));
    expect(page.boardState()).toBe('failed');
  });

  it('keeps the signals out of the table for who may not read the evidence', () => {
    const page = render().componentInstance;
    expect(page.columns().map(column => column.key)).not.toContain('signals');
    expect(page.boardState()).toBe('idle');
  });

  it('does not enable annulment when Courses omits the professor role', () => {
    headerValue.set({
      ...defaultHeader,
      cohort: { ...defaultHeader.cohort, professorRole: undefined },
    });
    const page = render().componentInstance;
    expect(page.canAnnul(page.rows()[0])).toBe(false);
  });

  it('shows a skeleton while the initial request is loading', () => {
    pageValue.set(undefined);
    pageLoading.set(true);
    pageStatus.set('loading');
    const fixture = render();
    expect(fixture.componentInstance.rows()).toEqual([]);
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-table')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-skeleton')).not.toBeNull();
  });

  it('gives pending correction its own card and names the student in the annul action', () => {
    summaryValue.set({ ...defaultSummary, solving: 0, pending: 1 });
    pageValue.set(
      defaultPage({ rows: [studentRow({ attempt: attempt({ status: 'SUBMITTED' }) })] }),
    );
    const fixture = render();
    const element = fixture.nativeElement as HTMLElement;
    expect(fixture.componentInstance.summary().pending).toBe(1);
    expect(element.querySelectorAll('generic-stat')).toHaveLength(5);
    expect(fixture.componentInstance.annulLabel(fixture.componentInstance.rows()[0])).toBe(
      'Anular intento de Test Student',
    );
  });

  it('shows no annul button for a closed attempt and no raw identifiers as text', () => {
    pageValue.set(
      defaultPage({
        rows: [
          studentRow({
            name: null,
            attempt: attempt({ status: 'COMPLETED', verdict: 'PASSED' }),
          }),
        ],
      }),
    );
    const fixture = render();
    const element = fixture.nativeElement as HTMLElement;
    expect(fixture.componentInstance.annullable(fixture.componentInstance.rows()[0])).toBe(false);
    expect(element.querySelector('generic-table generic-button')).toBeNull();
    expect(element.textContent).not.toContain('cohort-1');
    expect(element.textContent).not.toContain('s1');
    expect(element.querySelector('.student-name')?.getAttribute('title')).toBe('s1');
  });

  it('drops the action column for a read-only professor', () => {
    headerValue.set({
      ...defaultHeader,
      cohort: { ...defaultHeader.cohort, professorRole: 'PROFESSOR_READ_ONLY' },
    });
    const page = render().componentInstance;
    expect(page.columns().map(column => column.key)).not.toContain('action');
  });

  it('separates an annulled attempt from a failed grade', () => {
    pageValue.set(
      defaultPage({
        total: 2,
        rows: [
          studentRow({
            id: 's1',
            studentId: 's1',
            attempt: attempt({ status: 'FAILED', closureReason: 'CANCELLED' }),
          }),
          studentRow({
            id: 's2',
            studentId: 's2',
            attempt: attempt({
              attemptId: 'a2',
              studentId: 's2',
              status: 'COMPLETED',
              verdict: 'FAILED',
            }),
          }),
        ],
      }),
    );
    const page = render().componentInstance;
    const [cancelled, notPassed] = page.rows();
    expect(page.stateAppearance(cancelled)).toBe('outline');
    expect(page.stateAppearance(notPassed)).toBe('soft');
  });

  it('links back to the Entregas tab of the cohort it came from, inside the app', () => {
    const element = render().nativeElement as HTMLElement;
    const back = element.querySelector<HTMLAnchorElement>('.breadcrumb a');
    expect(back?.getAttribute('href')).toBe('/courses/cohort-1/submissions');
  });

  it('renders explicit failure instead of an empty successful table', () => {
    headerError.set(new HttpErrorResponse({ status: 403 }));
    headerStatus.set('error');
    headerValue.set(undefined);
    const fixture = render();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.textContent).toContain('No tenés permiso');
    expect(element.querySelector('generic-table')).toBeNull();
  });

  it('explains the forbidden cohort Motor sends as a problem response', () => {
    pageError.set(problem(403, 'course-not-assigned'));
    pageStatus.set('error');
    pageValue.set(undefined);
    const element = render().nativeElement as HTMLElement;
    expect(element.textContent).toContain('No tenés permiso');
  });

  it('titles a load failure after the tracking, not a vague operation', () => {
    pageError.set(new HttpErrorResponse({ status: 500 }));
    pageStatus.set('error');
    pageValue.set(undefined);
    const element = render().nativeElement as HTMLElement;
    expect(element.textContent).toContain('No pudimos cargar el seguimiento de entregas');
    expect(element.textContent).not.toContain('No se pudo completar la operación');
  });

  it('shows the screen text for a generic failure, never the backend detail', () => {
    pageError.set(problem(500, 'internal-error' as ErrorTypeSlug));
    pageStatus.set('error');
    pageValue.set(undefined);
    const element = render().nativeElement as HTMLElement;
    expect(element.textContent).toContain('No pudimos cargar los datos del seguimiento');
    expect(element.textContent).not.toContain('Refused.');
  });

  it('keeps the screen 403 text over the generic access-denied type', () => {
    pageError.set(problem(403, 'access-denied'));
    pageStatus.set('error');
    pageValue.set(undefined);
    const element = render().nativeElement as HTMLElement;
    expect(element.textContent).toContain(
      'No tenés permiso para completar esta acción en el seguimiento',
    );
  });

  it('shows the agreed text of a known error type', () => {
    const unavailable = problem(503, 'service-unavailable');
    pageError.set(new Error('Resource failed', { cause: unavailable }));
    pageStatus.set('error');
    pageValue.set(undefined);
    const element = render().nativeElement as HTMLElement;
    expect(element.textContent).toContain(unavailable.message);
    expect(element.textContent).not.toContain('No pudimos cargar los datos del seguimiento');
  });

  it('prefers the dictionary text of a specific backend code', () => {
    pageError.set(
      new ApiError(
        {
          type: 'https://tpi.utn.frc/errors/access-denied',
          title: 'Forbidden',
          status: 403,
          detail: 'Refused.',
          instance: '/api/engine-challenge',
          requestId: 'request-1',
          code: 'NOTIFICATIONS_TRIGGER_NOT_FOUND',
        },
        'access-denied',
      ),
    );
    pageStatus.set('error');
    pageValue.set(undefined);
    const element = render().nativeElement as HTMLElement;
    expect(element.textContent).toContain('No encontramos ese disparador de notificaciones');
    expect(element.textContent).not.toContain('No tenés permiso');
    expect(element.textContent).not.toContain('Refused.');
  });

  describe('keyboard navigation (real overlay)', () => {
    let fixture: ComponentFixture<SubmissionTrackingPageComponent>;
    let root: HTMLElement;

    beforeEach(() => {
      mockOverlayLayout();
      fixture = render();
      root = fixture.nativeElement as HTMLElement;
      document.body.appendChild(root);
    });

    afterEach(() => {
      vi.restoreAllMocks();
      root.remove();
    });

    it('opens the annulment modal with Enter, traps Tab, and Esc returns focus to the trigger', async () => {
      const trigger = root.querySelector<HTMLButtonElement>(
        'button[aria-label="Anular intento de Test Student"]',
      )!;
      trigger.focus();
      trigger.click();
      await settle(fixture);

      const panel = root.querySelector('generic-modal [role="dialog"]');
      expect(panel).not.toBeNull();
      expect(panel?.contains(document.activeElement)).toBe(true);

      const anchors = Array.from(document.querySelectorAll<HTMLElement>('.cdk-focus-trap-anchor'));
      expect(anchors.length).toBeGreaterThan(0);
      anchors[anchors.length - 1].dispatchEvent(new FocusEvent('focus'));
      expect(panel?.contains(document.activeElement)).toBe(true);

      press('Escape');
      await settle(fixture);

      expect(root.querySelector('generic-modal [role="dialog"]')).toBeNull();
      expect(document.activeElement).toBe(trigger);
    });

    it('asks the action as a question, states it is irreversible and starts on the safe cancel', async () => {
      const page = fixture.componentInstance;
      page.openAnnulment(page.rows()[0]);
      await settle(fixture);

      const panel = root.querySelector<HTMLElement>('generic-modal [role="dialog"]')!;
      expect(panel.classList).toContain('size-md');
      expect(panel.getAttribute('aria-label')).toBe('¿Anular el intento de Test Student?');
      expect(panel.textContent).toContain('no se puede deshacer');

      const actions = Array.from(panel.querySelectorAll<HTMLButtonElement>('.actions button'));
      expect(actions.map(button => button.textContent?.trim())).toEqual([
        'Cancelar',
        'Anular intento',
      ]);
      expect(document.activeElement).toBe(actions[0]);
    });

    it('blocks cancel, close and Esc while the annulment is being sent', async () => {
      const page = fixture.componentInstance;
      const pending = new Subject<unknown>();
      annul.mockReturnValue(pending);
      page.openAnnulment(page.rows()[0]);
      page.reason.set('Duplicate attempt');
      await settle(fixture);

      page.submitAnnulment(new Event('submit'));
      await settle(fixture);

      const panel = root.querySelector<HTMLElement>('generic-modal [role="dialog"]')!;
      const actions = Array.from(panel.querySelectorAll<HTMLButtonElement>('.actions button'));
      expect(actions.every(button => button.disabled)).toBe(true);
      expect(actions[1].textContent).toContain('Anulando…');
      expect(panel.querySelector('button[aria-label="Cerrar"]')).toBeNull();

      press('Escape');
      await settle(fixture);
      expect(root.querySelector('generic-modal [role="dialog"]')).not.toBeNull();
      expect(page.selected()).not.toBeNull();

      pending.next({});
      pending.complete();
      await settle(fixture);
      expect(root.querySelector('generic-modal [role="dialog"]')).toBeNull();
    });
  });

  describe('breadcrumb hierarchy', () => {
    it('binds course hierarchy with grades crumb when cohortId is present in query', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      render();
      expect(bound).toBeDefined();
      const crumbs = bound?.();
      expect(crumbs).toEqual([
        { label: 'Mis cursos', path: '/courses' },
        { label: 'Course', path: '/courses/cohort-1/general' },
        { label: 'Entregas', path: '/courses/cohort-1/submissions' },
      ]);
      expect(JSON.stringify(crumbs)).not.toContain('/challenges');
    });
  });
});
