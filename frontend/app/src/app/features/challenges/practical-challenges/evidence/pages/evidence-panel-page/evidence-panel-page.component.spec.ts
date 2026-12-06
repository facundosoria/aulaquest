import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../../core/services/toast.service';
import { CreateReviewMark, ReviewMark } from '../../data-access/review-marks.models';
import { ReviewMarksService } from '../../data-access/review-marks.service';
import { TimelineItem } from '../../evidence-panel.models';
import { EvidencePanelService } from '../../evidence-panel.service';
import { EvidenceProcessExplorerComponent } from '../../ui/evidence-process-explorer/evidence-process-explorer.component';
import { EvidenceReviewMarksComponent } from '../evidence-review-marks/evidence-review-marks.component';
import { EvidenceTimelineSnapshot } from '../../data-access/evidence-timeline-snapshot';
import { EvidenceAttemptInfoService } from '../../data-access/evidence-attempt-info.service';
import { EvidenceTimelineSnapshotStub } from '../../data-access/evidence-timeline-snapshot.testing';
import { EVIDENCE_TELEMETRY_CONFIG } from '../../data-access/evidence-telemetry-query';
import { EvidencePanelPageComponent } from './evidence-panel-page.component';
import { CohortGradesService } from '../../../../../courses/data-access/cohort-grades.service';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../../core/layout/breadcrumb/breadcrumb.service';
import {
  CourseGradeBreakdown,
  CourseGradeAttempt,
  GradeBreakdownContext,
} from '../../../../../courses/data-access/cohort-grades.models';

/**
 * The page component's real wiring: the state must reach `ready` from the summary
 * alone (never from the timeline items, which load only once the state is ready),
 * and the first timeline page must be requested exactly once.
 */
describe('EvidencePanelPageComponent', () => {
  const summary = {
    attemptId: 'intento-1',
    sessions: [
      {
        sessionId: 's-1',
        state: 'ENDED',
        startedAt: '2026-01-01T00:00:00Z',
        endedAt: null,
        chainVerdict: 'OK',
      },
    ],
    chainVerdict: 'OK',
    gaps: [],
    flags: [],
    capturers: [],
    confidenceCounts: { ATTESTED: 2, CORROBORATED: 0, CLIENT_REPORTED: 1 },
    anchors: [],
  };

  const serviceStub = {
    summaryValue: undefined as unknown,
    summaryError: undefined as unknown,
    select: vi.fn(),
    reload: vi.fn(),
    setTimelineQuery: vi.fn(),
    clearTimelineQuery: vi.fn(),
    timelinePageValue: undefined as unknown,
    timelinePageError: undefined as unknown,
    payloadValue: undefined as unknown,
    payloadError: undefined as unknown,
    auditValue: undefined as unknown,
    auditError: undefined as unknown,
    selectDetailEvent: vi.fn(),
    clearDetailEvent: vi.fn(),
    reloadDetail: vi.fn(),
  };

  const attempt = (attemptId: string, attemptNumber: number): CourseGradeAttempt => ({
    attemptId,
    attemptNumber,
    category: 'NORMAL',
    status: 'COMPLETED',
    score: null,
    verdict: null,
    late: false,
    closureReason: null,
    startedAt: null,
    submittedAt: null,
    completedAt: null,
    evaluatedAt: null,
    durationMinutes: null,
    resolutionDurationSeconds: null,
  });
  let breakdown: CourseGradeBreakdown | undefined;
  let breakdownContext: (() => GradeBreakdownContext | undefined) | undefined;
  const gradesStub = {
    breakdown: (
      context: () => GradeBreakdownContext | undefined,
    ): { hasValue: () => boolean; value: () => CourseGradeBreakdown | undefined } => {
      breakdownContext = context;
      return { hasValue: () => breakdown !== undefined, value: () => breakdown };
    },
  };

  let fixture: ComponentFixture<EvidencePanelPageComponent>;
  let snapshot: EvidenceTimelineSnapshotStub;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const hostElement = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    vi.clearAllMocks();
    serviceStub.summaryValue = undefined;
    serviceStub.summaryError = undefined;
    breakdown = undefined;
    breakdownContext = undefined;
    snapshot = new EvidenceTimelineSnapshotStub();
    TestBed.overrideComponent(EvidencePanelPageComponent, {
      set: {
        providers: [
          { provide: EvidenceTimelineSnapshot, useValue: snapshot },
          EvidenceAttemptInfoService,
        ],
      },
    });
    TestBed.configureTestingModule({
      imports: [EvidencePanelPageComponent],
      providers: [
        { provide: EvidencePanelService, useValue: serviceStub },
        { provide: CohortGradesService, useValue: gradesStub },
        provideSpanishI18n(),
        provideRouter(
          [
            {
              path: 'challenges/practical/attempts/:intentoId/evidence',
              component: EvidencePanelPageComponent,
            },
          ],
          withComponentInputBinding(),
        ),
        { provide: EVIDENCE_TELEMETRY_CONFIG, useValue: { enabled: false } },
      ],
    });
    fixture = TestBed.createComponent(EvidencePanelPageComponent);
    fixture.componentRef.setInput('intentoId', 'intento-1');
  });

  it('opens the selected attempt outside the course layout and restores the same student on return', async () => {
    const harness = await RouterTestingHarness.create();
    const page = await harness.navigateByUrl(
      '/challenges/practical/attempts/intento-2/evidence?cohortId=course-1&studentId=student-1&challengeId=challenge-1',
      EvidencePanelPageComponent,
    );
    expect(page.intentoId()).toBe('intento-2');
    expect(serviceStub.select).toHaveBeenCalledWith('intento-2');
    expect(harness.routeNativeElement?.querySelector('a')?.getAttribute('href')).toBe(
      '/courses/course-1/grades?studentId=student-1&challengeId=challenge-1',
    );
    const back = harness.routeNativeElement?.querySelector('app-back-link a');
    expect(back?.textContent?.trim()).toBe('Volver al desglose del alumno');
    expect(back?.querySelector('generic-icon')).not.toBeNull();
  });

  it('keeps its header and back link when it stands alone', () => {
    serviceStub.summaryValue = summary;
    fixture.componentRef.setInput('cohortId', 'course-1');
    fixture.componentRef.setInput('studentId', 'student-1');
    fixture.componentRef.setInput('challengeId', 'challenge-1');

    fixture.detectChanges();

    expect(hostElement().querySelector('app-back-link')).not.toBeNull();
    expect(nativeText()).toContain('Proceso de resolución');
  });

  it('offers the challenge tab only when it stands alone, since the review already shows it', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    expect(hostElement().querySelector('#professor-review-tab-challenge')).not.toBeNull();

    fixture.componentRef.setInput('embedded', true);
    fixture.detectChanges();
    expect(hostElement().querySelector('#professor-review-tab-challenge')).toBeNull();
    expect(hostElement().querySelector('#professor-review-panel-challenge')).toBeNull();
  });

  it('hides its back link and its page header when it is embedded in the teacher review', () => {
    serviceStub.summaryValue = summary;
    fixture.componentRef.setInput('embedded', true);
    fixture.componentRef.setInput('cohortId', 'course-1');
    fixture.componentRef.setInput('studentId', 'student-1');
    fixture.componentRef.setInput('challengeId', 'challenge-1');

    fixture.detectChanges();

    expect(hostElement().querySelector('app-back-link')).toBeNull();
    expect(hostElement().querySelector('app-evidence-summary-header h1')).toBeNull();
    expect(nativeText()).not.toContain('Proceso de resolución');
    // The panel itself still loads for the attempt it was given.
    expect(snapshot.select).toHaveBeenCalledWith('intento-1');
  });

  it('links every attempt of the student at the challenge, keeping the course context', async () => {
    breakdown = {
      studentId: 'student-1',
      finalScore: null,
      status: 'IN_PROGRESS',
      rule: 'AVERAGE_MANDATORY',
      approvalThreshold: 60,
      calculatedAt: null,
      challenges: [
        {
          challengeId: 'challenge-1',
          title: 'Loops TP',
          contentType: 'PRACTICAL',
          mandatory: true,
          weight: 1,
          approvalThreshold: 60,
          bestScore: 80,
          countedScore: 80,
          countedAttemptId: 'intento-1',
          verdict: 'PASSED',
          status: 'COMPLETED',
          attemptsUsed: 2,
          attemptsLeft: 0,
          pendingCorrection: false,
          attempts: [attempt('intento-2', 2), attempt('intento-1', 1)],
        },
      ],
    };
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(
      '/challenges/practical/attempts/intento-2/evidence?cohortId=course-1&studentId=student-1&challengeId=challenge-1',
      EvidencePanelPageComponent,
    );

    const context = breakdownContext?.();
    expect(context?.cohortId).toBe('course-1');
    expect(context?.studentId).toBe('student-1');
    expect(context?.columns.map(column => column.challengeId)).toEqual(['challenge-1']);
    const nav = harness.routeNativeElement?.querySelector('app-evidence-attempt-tabs nav');
    expect(nav?.getAttribute('aria-label')).toBe('Intentos del alumno en este desafío');
    const links = Array.from(
      harness.routeNativeElement?.querySelectorAll<HTMLAnchorElement>(
        'app-evidence-attempt-tabs a',
      ) ?? [],
    );
    expect(links.map(link => link.textContent?.trim())).toEqual([
      'Intento 1 · Cuenta para la nota',
      'Intento 2',
    ]);
    expect(links.map(link => link.getAttribute('href'))).toEqual([
      '/challenges/practical/attempts/intento-1/evidence?cohortId=course-1&studentId=student-1&challengeId=challenge-1',
      '/challenges/practical/attempts/intento-2/evidence?cohortId=course-1&studentId=student-1&challengeId=challenge-1',
    ]);
    expect(links.map(link => link.getAttribute('aria-current'))).toEqual([null, 'page']);
  });

  it('tells attempts apart by when they started when they all carry the same number', async () => {
    const started = (id: string, startedAt: string): CourseGradeAttempt => ({
      ...attempt(id, 1),
      startedAt,
    });
    breakdown = {
      studentId: 'student-1',
      finalScore: null,
      status: 'IN_PROGRESS',
      rule: 'AVERAGE_MANDATORY',
      approvalThreshold: 60,
      calculatedAt: null,
      challenges: [
        {
          challengeId: 'challenge-1',
          title: 'Loops TP',
          contentType: 'PRACTICAL',
          mandatory: true,
          weight: 1,
          approvalThreshold: 60,
          bestScore: 80,
          countedScore: 80,
          countedAttemptId: 'tarde',
          verdict: 'PASSED',
          status: 'COMPLETED',
          attemptsUsed: 3,
          attemptsLeft: 0,
          pendingCorrection: false,
          attempts: [
            started('tarde', '2026-10-24T22:30:00Z'),
            started('temprano', '2026-10-24T10:00:00Z'),
            started('medio', '2026-10-24T15:00:00Z'),
          ],
        },
      ],
    };
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(
      '/challenges/practical/attempts/medio/evidence?cohortId=course-1&studentId=student-1&challengeId=challenge-1',
      EvidencePanelPageComponent,
    );

    const links = Array.from(
      harness.routeNativeElement?.querySelectorAll<HTMLAnchorElement>(
        'app-evidence-attempt-tabs a',
      ) ?? [],
    );
    expect(links.map(link => link.getAttribute('href')?.split('/')[4])).toEqual([
      'temprano',
      'medio',
      'tarde',
    ]);
    const labels = links.map(link => link.textContent?.trim() ?? '');
    expect(labels[0]).toMatch(/^Intento 1 · /);
    expect(labels[1]).toMatch(/^Intento 2 · /);
    expect(labels[2]).toMatch(/^Intento 3 · .*Cuenta para la nota$/);
    expect(new Set(labels).size).toBe(3);
  });

  it('asks for no other attempts without the course context', () => {
    fixture.detectChanges();
    expect(breakdownContext?.()).toBeUndefined();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-evidence-attempt-tabs')).toBeNull();
  });

  it('reaches ready and loads the timeline from the summary alone', () => {
    serviceStub.summaryValue = summary;

    fixture.detectChanges();

    // Regression for the deadlock: the state is ready and a page was requested
    // without any timeline item existing beforehand.
    expect(snapshot.select).toHaveBeenCalledWith('intento-1');
    expect(serviceStub.setTimelineQuery).not.toHaveBeenCalled();
    expect(nativeText()).toContain('Proceso de resolución');
    expect(nativeText()).not.toContain('Cadena continua');
  });

  it('does not loop when the attempt is ready but has no events', () => {
    serviceStub.summaryValue = summary;

    fixture.detectChanges();

    // A ready attempt whose first page is empty must request exactly one page.
    const calls = snapshot.select.mock.calls.length;
    fixture.detectChanges();
    expect(snapshot.select).toHaveBeenCalledTimes(calls);
    expect(serviceStub.setTimelineQuery).not.toHaveBeenCalled();
  });

  it('shows the forbidden state for an ApiError carrying access-denied', () => {
    // The real rejection is an ApiError: the status lives under `problem.status`,
    // not on the error itself. Reading `error.status` would leave the panel
    // stuck in `loading`.
    serviceStub.summaryError = {
      slug: 'access-denied',
      problem: { status: 403, type: 'https://tpi.utn.frc/errors/access-denied' },
    };

    fixture.detectChanges();

    expect(nativeText()).toContain('No tenés acceso');
    expect(serviceStub.setTimelineQuery).not.toHaveBeenCalled();
  });

  it('shows the disabled state for a retryable assessment-disabled ApiError', () => {
    serviceStub.summaryError = {
      slug: 'assessment-disabled',
      problem: { status: 503, type: 'https://tpi.utn.frc/errors/assessment-disabled' },
    };

    fixture.detectChanges();

    expect(nativeText()).toContain('deshabilitado');
    expect(nativeText()).toContain('Reintentar');
  });

  it('shows the not-found state for an attempt-not-found ApiError', () => {
    serviceStub.summaryError = {
      slug: 'attempt-not-found',
      problem: { status: 404, type: 'https://tpi.utn.frc/errors/attempt-not-found' },
    };

    fixture.detectChanges();

    expect(nativeText()).toContain('Intento no encontrado');
  });

  it('shows the empty state when the attempt has no sessions', () => {
    serviceStub.summaryValue = { ...summary, sessions: [] };

    fixture.detectChanges();

    expect(nativeText()).toContain('Sin evidencia');
  });

  it('offers recovery for an unexpected summary error and reloads without stale timeline items', () => {
    serviceStub.summaryError = { status: 500 };
    fixture.detectChanges();
    expect(nativeText()).toContain('Reintentar');
    const retry = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-button button',
    );
    expect(retry).not.toBeNull();
    retry!.click();
    expect(serviceStub.reload).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.items()).toEqual([]);
  });

  it('does not request pages or detail when the route has no attempt', () => {
    fixture.componentRef.setInput('intentoId', undefined);
    fixture.detectChanges();
    fixture.componentInstance.loadNextPage();
    fixture.componentInstance.onDetailRequested({
      eventId: 'evt-1',
    } as import('../../evidence-panel.models').TimelineItem);
    expect(serviceStub.setTimelineQuery).not.toHaveBeenCalled();
    expect(serviceStub.selectDetailEvent).not.toHaveBeenCalled();
  });

  /** One recorded file change, enough for the explorer to build a moment from it. */
  const fileChange = (eventId: string, serverTs: string): TimelineItem => ({
    eventId,
    sessionId: 's-1',
    type: 'FILE_CHANGED',
    serverTs,
    clientTs: null,
    confidence: 'ATTESTED',
    confidenceExplanation: 'observed',
    confidenceReferences: [],
    source: 'SERVER',
    summary: `event ${eventId}`,
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: [],
  });
  const explorer = (): EvidenceProcessExplorerComponent | null =>
    (fixture.debugElement.query(By.directive(EvidenceProcessExplorerComponent))
      ?.componentInstance as EvidenceProcessExplorerComponent | undefined) ?? null;
  const REFERENCE_ID = '11111111-1111-4111-8111-111111111111';

  it('mounts the process explorer with the whole snapshot, not the slice of the legacy list', () => {
    serviceStub.summaryValue = summary;
    const many = Array.from({ length: 130 }, (_, index) =>
      fileChange(`evt-${index}`, new Date(Date.UTC(2026, 0, 1, 0, 0, index)).toISOString()),
    );
    // The first pass selects the attempt, which empties the snapshot stub: load it afterwards.
    fixture.detectChanges();
    snapshot.items.set(many);
    snapshot.complete.set(true);
    fixture.detectChanges();

    const mounted = explorer();
    expect(mounted).not.toBeNull();
    expect(mounted?.items().length).toBe(130);
    expect(mounted?.complete()).toBe(true);
    expect(mounted?.sessions()).toEqual(summary.sessions);
    expect(hostElement().querySelector('app-evidence-timeline')).toBeNull();
    expect(hostElement().querySelector('app-evidence-flag-notice')).toBeNull();
    expect(hostElement().querySelector('.stat-band')).toBeNull();
    expect(fixture.componentInstance.legacyTrail()).toBe(false);
  });

  it('shows an event the explorer holds in the explorer, reading no content', () => {
    serviceStub.summaryValue = summary;
    // The first pass selects the attempt, which empties the snapshot stub: load it afterwards.
    fixture.detectChanges();
    snapshot.items.set([fileChange(REFERENCE_ID, '2026-01-01T00:00:10Z')]);
    snapshot.complete.set(true);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    component.onTelemetryReference('../invalid');
    expect(component.explorerReveal()).toBeNull();

    component.onTelemetryReference(REFERENCE_ID);
    expect(component.activeTab()).toBe('summary');
    expect(component.explorerReveal()).toBe(REFERENCE_ID);
    fixture.detectChanges();

    // The explorer answered: the request is spent and the legacy chronology never took over.
    expect(component.explorerReveal()).toBeNull();
    expect(component.legacyTrail()).toBe(false);
    expect(
      explorer()
        ?.selected()
        ?.events.some(event => event.eventId === REFERENCE_ID),
    ).toBe(true);
    expect(serviceStub.selectDetailEvent).not.toHaveBeenCalled();
  });

  it('falls back to the legacy chronology when no moment stands for the event', () => {
    serviceStub.summaryValue = summary;
    // The first pass selects the attempt, which empties the snapshot stub: load it afterwards.
    fixture.detectChanges();
    snapshot.items.set([fileChange('evt-1', '2026-01-01T00:00:10Z')]);
    snapshot.complete.set(true);
    fixture.detectChanges();
    const component = fixture.componentInstance;

    component.onTelemetryReference(REFERENCE_ID);
    fixture.detectChanges();

    expect(component.chartSelection()).toEqual({ type: null, eventId: REFERENCE_ID });
    expect(component.legacyTrail()).toBe(true);
    expect(component.highlightEventId()).toBe(REFERENCE_ID);
    expect(component.selectionLabel()).toContain('Evento vinculado');
    expect(hostElement().querySelector('app-evidence-timeline')).not.toBeNull();
    expect(explorer()).toBeNull();
    expect(serviceStub.selectDetailEvent).not.toHaveBeenCalled();
  });

  it('comes back to the explorer when the legacy selection is cleared', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const component = fixture.componentInstance;

    component.onChartSelection({ type: 'FILE_CHANGED' });
    fixture.detectChanges();
    expect(hostElement().querySelector('app-evidence-timeline')).not.toBeNull();
    expect(explorer()).toBeNull();

    component.clearChartSelection();
    fixture.detectChanges();
    expect(explorer()).not.toBeNull();
    expect(hostElement().querySelector('app-evidence-timeline')).toBeNull();
  });

  it('keeps the full capture and mark components mounted while switching accessible panels', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const component = fixture.componentInstance;
    const mounted = root.querySelector('app-evidence-process-explorer');
    const marks = root.querySelector('app-evidence-review-marks');
    expect(mounted).not.toBeNull();
    expect(root.querySelectorAll('[role="tab"]').length).toBe(5);
    expect(root.querySelectorAll('[role="tabpanel"]:not([hidden])').length).toBe(1);
    const summaryPanel = root.querySelector('#professor-review-panel-summary');
    expect(summaryPanel?.querySelector('app-evidence-challenge-info')).toBeNull();
    expect(summaryPanel?.querySelector('generic-disclosure')).toBeNull();
    // The step-by-step view drops the summary chart: the explorer and Origen y proceso already tell it.
    expect(summaryPanel?.querySelector('app-evidence-telemetry')).toBeNull();
    // The explorer lives with the overview, so the professor reads the process in one place.
    expect(summaryPanel?.querySelector('app-evidence-process-explorer')).toBe(mounted);
    expect(
      Array.from(root.querySelectorAll('[role="tab"]')).map(tab => tab.textContent?.trim()),
    ).toEqual([
      'Explorar proceso',
      'Desafío y entrega',
      'Comparación',
      'Origen y proceso',
      'Mis marcas 0',
    ]);
    expect(root.querySelector('#review-mark-form-title')).not.toBeNull();
    expect(root.querySelector('.marks__form')?.closest('generic-disclosure')).toBeNull();
    expect(root.querySelector<HTMLElement>('#professor-review-panel-marks')?.hidden).toBe(true);
    component.openTab('marks');
    fixture.detectChanges();
    expect(root.querySelector('app-evidence-process-explorer')).toBe(mounted);
    expect(root.querySelector('app-evidence-review-marks')).toBe(marks);
    for (const tab of root.querySelectorAll('[role="tab"]')) {
      const panel = root.querySelector('#' + tab.getAttribute('aria-controls'));
      expect(panel?.getAttribute('aria-labelledby')).toBe(tab.id);
    }
    component.openTab('summary');
    fixture.detectChanges();
    expect(root.querySelector('app-evidence-process-explorer')).toBe(mounted);
    expect(root.querySelector('app-evidence-review-marks')).toBe(marks);
    fixture.componentRef.setInput('intentoId', 'intento-2');
    fixture.detectChanges();
    expect(component.activeTab()).toBe('summary');
  });

  it('reads the integrity panels only when their tab is opened', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const component = fixture.componentInstance;
    for (const selector of ['app-evidence-similarity', 'app-evidence-origin-overview']) {
      expect(root.querySelector(selector)).toBeNull();
    }

    component.openTab('similarity');
    fixture.detectChanges();
    expect(
      root.querySelector('#professor-review-panel-similarity app-evidence-similarity'),
    ).not.toBeNull();
    expect(root.querySelector('app-evidence-origin-overview')).toBeNull();

    component.openTab('origin');
    fixture.detectChanges();
    expect(
      root.querySelector('#professor-review-panel-origin app-evidence-origin-overview'),
    ).not.toBeNull();
  });

  it('stores "Agregar marca" as an open observation citing the fact, without leaving the trail', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const component = fixture.componentInstance;
    // The quick mark of a row belongs to the legacy chronology.
    component.onChartSelection({ type: null });
    fixture.detectChanges();
    const marks = fixture.debugElement.query(By.directive(EvidenceReviewMarksComponent))
      .componentInstance as EvidenceReviewMarksComponent;
    const reload = vi.spyOn(marks, 'reload').mockImplementation(() => undefined);
    const create = vi
      .spyOn(TestBed.inject(ReviewMarksService), 'create')
      .mockReturnValue(of({} as ReviewMark));
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');
    const fact = {
      eventId: 'evt-1',
      type: 'FILE_CHANGED',
      serverTs: '2026-01-01T00:21:08Z',
      preview: { subject: 'ProductoService.java' },
    } as TimelineItem;

    component.onMarkRequested(fact);
    fixture.detectChanges();
    expect(component.markContext()).toContain('ProductoService.java · ');
    expect(document.body.textContent).toContain('Agregar marca de revisión');

    component.saveQuickMark('Pegó la respuesta del tutor sin adaptarla.');

    expect(create).toHaveBeenCalledWith(
      'intento-1',
      {
        motive: 'OTHER',
        severity: 'OBSERVATION',
        rationale: 'Pegó la respuesta del tutor sin adaptarla.',
        evidenceEventIds: ['evt-1'],
        confirm: false,
      },
      true,
    );
    expect(component.markFact()).toBeNull();
    expect(reload).toHaveBeenCalled();
    expect(success).toHaveBeenCalledWith('Marca guardada', 'La encontrás en Mis marcas.');
    expect(component.activeTab()).toBe('summary');
  });

  it('keeps the observation open with its failure when the mark cannot be stored', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const component = fixture.componentInstance;
    vi.spyOn(TestBed.inject(ReviewMarksService), 'create').mockReturnValue(
      throwError(() => new Error('offline')),
    );
    const fact = { eventId: 'evt-1', type: 'FILE_CHANGED' } as TimelineItem;

    component.onMarkRequested(fact);
    component.saveQuickMark('Pegó la respuesta del tutor sin adaptarla.');

    expect(component.markFact()).toBe(fact);
    expect(component.markFailed()).toBe(true);
    expect(component.markSaving()).toBe(false);
    component.closeQuickMark();
    expect(component.markFact()).toBeNull();
  });

  it('gives the observation back when the same fact is marked again, and drops it once saved', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const component = fixture.componentInstance;
    vi.spyOn(TestBed.inject(ReviewMarksService), 'create').mockReturnValue(of({} as ReviewMark));
    const fact = { eventId: 'evt-1', type: 'FILE_CHANGED' } as TimelineItem;
    const other = { eventId: 'evt-2', type: 'FILE_CHANGED' } as TimelineItem;

    component.onMarkRequested(fact);
    component.closeQuickMark('Pegó la respuesta del tutor sin adaptarla.');
    component.onMarkRequested(other);
    expect(component.markDraft()).toBe('');
    component.closeQuickMark('');
    component.onMarkRequested(fact);
    expect(component.markDraft()).toBe('Pegó la respuesta del tutor sin adaptarla.');

    component.saveQuickMark('Pegó la respuesta del tutor sin adaptarla.');
    component.onMarkRequested(fact);
    expect(component.markDraft()).toBe('');
  });

  it('stores the mark composed in the explorer as it came, reloads the marks and tells the explorer', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const component = fixture.componentInstance;
    const marks = fixture.debugElement.query(By.directive(EvidenceReviewMarksComponent))
      .componentInstance as EvidenceReviewMarksComponent;
    const reload = vi.spyOn(marks, 'reload').mockImplementation(() => undefined);
    const create = vi
      .spyOn(TestBed.inject(ReviewMarksService), 'create')
      .mockReturnValue(of({} as ReviewMark));
    const success = vi.spyOn(TestBed.inject(ToastService), 'success');
    const mark: CreateReviewMark = {
      motive: 'EXTERNAL_COPY',
      severity: 'SUSPICION',
      rationale: 'Pegó un bloque entero que no escribió él ni salió del tutor.',
      evidenceEventIds: ['evt-1', 'evt-2'],
      confirm: false,
    };

    explorer()?.markSubmitted.emit(mark);

    expect(create).toHaveBeenCalledWith('intento-1', mark, true);
    expect(reload).toHaveBeenCalled();
    expect(success).toHaveBeenCalledWith('Marca guardada', 'La encontrás en Mis marcas.');
    expect(component.markSavedTick()).toBe(1);
    expect(component.markSaving()).toBe(false);
  });

  it('keeps the explorer form open with its failure when the mark cannot be stored', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    const component = fixture.componentInstance;
    vi.spyOn(TestBed.inject(ReviewMarksService), 'create').mockReturnValue(
      throwError(() => new Error('offline')),
    );

    component.saveMark({
      motive: 'OTHER',
      severity: 'OBSERVATION',
      rationale: 'Una observación de más de veinte caracteres.',
      evidenceEventIds: ['evt-1'],
      confirm: false,
    });

    expect(component.markFailed()).toBe(true);
    expect(component.markSaving()).toBe(false);
    expect(component.markSavedTick()).toBe(0);
  });

  it('counts the marks on the "Mis marcas" tab', () => {
    serviceStub.summaryValue = summary;
    fixture.detectChanges();
    fixture.componentInstance.markCount.set(2);
    expect(fixture.componentInstance.tabs().find(tab => tab.id === 'marks')?.count).toBe(2);
  });

  describe('breadcrumb hierarchy', () => {
    it('binds breadcrumbs when standalone with cohortId', () => {
      let bound: (() => ParentCrumb) | undefined;
      vi.spyOn(BreadcrumbService.prototype, 'bindParentCrumb').mockImplementation(factory => {
        bound = factory;
      });

      const fixture = TestBed.createComponent(EvidencePanelPageComponent);
      fixture.componentRef.setInput('intentoId', 'intento-1');
      fixture.componentRef.setInput('embedded', false);
      fixture.componentRef.setInput('cohortId', 'cohort-1');
      fixture.detectChanges();

      expect(bound).toBeDefined();
    });
  });
});
