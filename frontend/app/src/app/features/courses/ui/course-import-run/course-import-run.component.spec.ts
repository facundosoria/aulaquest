import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { FakeI18nPort, provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../core/i18n';
import type { CourseContent } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import { CourseImportStepsClient } from '../../data-access/course-import/course-import.steps.client';
import type { CourseImportResponse } from '../../data-access/course-import/course-import.api.models';
import { buildCourseImportRequest } from '../../data-access/course-import/course-import.mapper';
import type { CourseImportSubmission } from '../../data-access/course-import/course-import-submission';
import type { CourseImportDocument } from '../../data-access/course-import/course-import.schema';
import type { CreateCourseCohortRequest } from '../../data-access/course-cohort.models';
import { SectionsService } from '../../data-access/sections.service';
import {
  CourseImportElementState,
  CourseImportOrchestrator,
  CourseImportRunState,
} from '../../data-access/course-import/course-import.orchestrator';

import { CourseImportRunComponent } from './course-import-run.component';

/** Orchestrator stand-in: each start or resume opens its own run, driven by the test. */
class OrchestratorStub {
  readonly runs: Subject<CourseImportRunState>[] = [];
  readonly start = vi.fn((_request: unknown) => this.openRun());
  readonly resume = vi.fn((_importId: string, _options?: unknown) => this.openRun());

  /** The run the component is following now. */
  get current(): Subject<CourseImportRunState> {
    const run = this.runs[this.runs.length - 1];
    if (!run) throw new Error('no run was started');
    return run;
  }

  private openRun(): Observable<CourseImportRunState> {
    const run = new Subject<CourseImportRunState>();
    this.runs.push(run);
    return run.asObservable();
  }
}

const DOCUMENT: CourseImportDocument = {
  format: 'tpi.course-create/v1',
  subject: { name: 'Programación IV' },
  cohort: {
    displayName: 'Cohorte 2026',
    startDate: '2026-03-01',
    endDate: '2026-07-15',
    modality: 'VIRTUAL',
    tags: [],
    visibility: 'PRIVATE',
    aiEnabled: false,
    professors: [],
  },
  units: [
    {
      ref: 'u1',
      name: 'Unidad 1',
      isVisible: true,
      materials: [],
      pendingFiles: [],
      challenges: [
        {
          ref: 'p1',
          type: 'PRACTICAL',
          title: 'Práctico 1',
          difficulty: 'BASIC',
          retries: 1,
          approvalThreshold: 60,
          statement: 'Implementá una lista.',
          language: 'python',
          technologies: [],
        },
      ],
      sections: [
        {
          ref: 's1',
          name: 'Sección 1',
          isVisible: true,
          materials: [],
          quizzes: [],
          pendingFiles: [{ name: 'diagrama-clases.png', description: 'Diagrama de clases' }],
        },
      ],
    },
  ],
};

/** The payload Courses stores for the import: what the run reads back when it resumes. */
const STORED_PAYLOAD = buildCourseImportRequest(DOCUMENT, {
  importId: 'imp-9',
  subject: { id: 'base-1' },
  cohort: {
    courseBaseId: 'base-1',
    displayName: 'Cohorte 2026',
  } as unknown as CreateCourseCohortRequest,
}).payload;

const SUBMISSION: CourseImportSubmission = {
  document: DOCUMENT,
  subject: { id: 'base-1' },
  cohort: {
    courseBaseId: 'base-1',
    displayName: 'Cohorte 2026',
  } as unknown as CreateCourseCohortRequest,
};

const ELEMENTS_RUNNING: readonly CourseImportElementState[] = [
  { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
  { stepKey: 'challenge:p1', ref: 'p1', kind: 'challenge', status: 'running' },
  { stepKey: 'roadmap-sync', ref: '', kind: 'roadmap-sync', status: 'waiting' },
];

const ELEMENTS_WITH_PENDING: readonly CourseImportElementState[] = [
  { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
  { stepKey: 'challenge:p1', ref: 'p1', kind: 'challenge', status: 'done', resourceId: '11' },
  {
    stepKey: 'practical:p1',
    ref: 'p1',
    kind: 'practical',
    status: 'pending',
    errorCode: 'COURSE_IMPORT_PRACTICAL_PROVISIONING',
  },
  { stepKey: 'roadmap-node:p1', ref: 'p1', kind: 'roadmap-node', status: 'blocked' },
];

/** The import in its practical publication phase: one practical is waiting for its repository. */
const ELEMENTS_WAITING_PRACTICAL: readonly CourseImportElementState[] = [
  { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
  { stepKey: 'challenge:p1', ref: 'p1', kind: 'challenge', status: 'done', resourceId: '11' },
  { stepKey: 'practical:p1', ref: 'p1', kind: 'practical', status: 'done', resourceId: '11' },
  { stepKey: 'roadmap-node:p1', ref: 'p1', kind: 'roadmap-node', status: 'done' },
  { stepKey: 'publish:p1', ref: 'p1', kind: 'publish', status: 'running' },
];

const ALL_DONE: readonly CourseImportElementState[] = [
  { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
  { stepKey: 'challenge:p1', ref: 'p1', kind: 'challenge', status: 'done', resourceId: '11' },
];

describe('CourseImportRunComponent', () => {
  let fixture: ComponentFixture<CourseImportRunComponent>;
  let orchestrator: OrchestratorStub;
  let api: { get: ReturnType<typeof vi.fn> };
  let sections: { readSection: ReturnType<typeof vi.fn>; updateSection: ReturnType<typeof vi.fn> };
  let contents: { publish: Mock; readContentsBySection: Mock; updateContent: Mock };
  let steps: { readRoadmap: Mock; createContentNode: Mock; linkNodeContent: Mock };

  const textOf = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  function render(inputs: {
    submission?: CourseImportSubmission;
    resumeImportId?: string;
    resumePublish?: boolean;
  }): void {
    fixture = TestBed.createComponent(CourseImportRunComponent);
    if (inputs.submission) fixture.componentRef.setInput('submission', inputs.submission);
    if (inputs.resumeImportId) {
      fixture.componentRef.setInput('resumeImportId', inputs.resumeImportId);
    }
    if (inputs.resumePublish !== undefined) {
      fixture.componentRef.setInput('resumePublish', inputs.resumePublish);
    }
    fixture.detectChanges();
  }

  function stateOf(
    phase: CourseImportRunState['phase'],
    elements: readonly CourseImportElementState[],
    extra: Partial<CourseImportRunState> = {},
  ): CourseImportRunState {
    return { importId: 'imp-1', cohortId: 'cohort-1', phase, elements, ...extra };
  }

  beforeEach(() => {
    orchestrator = new OrchestratorStub();
    api = {
      get: vi.fn(() =>
        of({
          importId: 'imp-9',
          cohortId: 'cohort-9',
          status: 'IN_PROGRESS',
          sectionIds: {},
          materialIds: {},
          steps: [],
          payload: STORED_PAYLOAD,
        } satisfies CourseImportResponse),
      ),
    };
    sections = {
      readSection: vi.fn((id: string) =>
        of({ id, title: 'Título', description: '', isVisible: false }),
      ),
      updateSection: vi.fn(() => of({})),
    };
    contents = {
      publish: vi.fn(() => of({ id: 'content-1' } as unknown as CourseContent)),
      readContentsBySection: vi.fn(() => of({})),
      updateContent: vi.fn(() => of({} as CourseContent)),
    };
    steps = {
      readRoadmap: vi.fn(() =>
        of({ id: 'r', courseId: 'cohort-1', archived: false, sections: [] }),
      ),
      createContentNode: vi.fn(() => of({ data: { id: 'node-1' } })),
      linkNodeContent: vi.fn(() => of({})),
    };
    TestBed.configureTestingModule({
      imports: [CourseImportRunComponent],
      providers: [
        { provide: CourseImportOrchestrator, useValue: orchestrator },
        { provide: CourseImportApi, useValue: api },
        { provide: SectionsService, useValue: sections },
        { provide: CourseContentService, useValue: contents },
        { provide: CourseImportStepsClient, useValue: steps },
        provideFakeI18n(),
        provideRouter([]),
      ],
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('starts the import from the submission and shows progress and the warning while it runs', () => {
    const add = vi.spyOn(window, 'addEventListener');
    render({ submission: SUBMISSION });

    expect(orchestrator.start).toHaveBeenCalledTimes(1);
    const request = orchestrator.start.mock.calls[0]?.[0] as { importId: string };
    expect(request.importId).toMatch(/^[0-9a-f-]{36}$/);

    orchestrator.current.next(stateOf('running', ELEMENTS_RUNNING));
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-progress')).not.toBeNull();
    expect(textOf()).toContain('courses.import.run.working');
    expect(textOf()).toContain('p1');
    expect(textOf()).toContain('Práctico 1');
    expect(textOf()).toContain('courses.import.run.status.running');
    expect(add).toHaveBeenCalledWith('beforeunload', expect.any(Function));
  });

  it('removes the beforeunload warning once the run stops', () => {
    const remove = vi.spyOn(window, 'removeEventListener');
    render({ submission: SUBMISSION });

    orchestrator.current.next(stateOf('running', ELEMENTS_RUNNING));
    fixture.detectChanges();
    orchestrator.current.next(stateOf('completed', ALL_DONE));
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(remove).toHaveBeenCalledWith('beforeunload', expect.any(Function));
  });

  it('lists the pending files and the practicals that need tests when the run finished', () => {
    render({ submission: SUBMISSION });
    const finished = vi.fn();
    fixture.componentInstance.finished.subscribe(finished);

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(finished).toHaveBeenCalledWith(expect.objectContaining({ phase: 'incomplete' }));
    expect(textOf()).toContain('diagrama-clases.png');
    expect(textOf()).toContain('courses.import.run.pending.files');
    expect(textOf()).toContain('courses.import.run.pending.practicals');
    expect(textOf()).toContain('courses.import.run.pending.practicalRepoMissing');
  });

  it('does not list a practical whose document carries its template as needing tests', () => {
    const withTemplate: CourseImportSubmission = {
      ...SUBMISSION,
      document: {
        ...DOCUMENT,
        units: DOCUMENT.units.map(unit => ({
          ...unit,
          challenges: unit.challenges.map(challenge => ({
            ...challenge,
            template: {
              starterFiles: [{ path: 'src/main/java/ar/edu/utn/A.java', content: 'x' }],
              visibleTests: [],
              hiddenTests: [
                { path: 'tests/src/test/java/ar/edu/utn/hidden/ATest.java', content: 'x' },
              ],
            },
          })),
        })),
      },
    };
    render({ submission: withTemplate });

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).not.toContain('courses.import.run.pending.practicals');
  });

  it('never calls the course complete while anything is pending', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next(stateOf('completed', ALL_DONE));
    orchestrator.current.complete();
    fixture.detectChanges();

    // The practical still needs its tests and starter, so nothing is complete.
    expect(textOf()).toContain('courses.import.run.pendingTitle');
    expect(textOf()).not.toContain('courses.import.run.completeTitle');
  });

  it('reports an incomplete import with its pending work and no complete title', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('courses.import.run.incompleteTitle');
    expect(textOf()).not.toContain('courses.import.run.completeTitle');
    expect(textOf()).not.toContain('courses.import.run.pendingTitle');
  });

  it('reports the recovery the reconcile left and what each section still misses', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next({
      ...stateOf('completed', ALL_DONE),
      recovery: {
        ok: true,
        created: 2,
        jobs: 1,
        skipped: [
          { sectionId: 'a', reason: 'has-recovery' },
          { sectionId: 'b', reason: 'no-published-challenge' },
          { sectionId: 'c', reason: 'courses-unavailable' },
        ],
      },
    });
    orchestrator.current.complete();
    fixture.detectChanges();

    const text = textOf();
    expect(text).toContain('courses.import.run.recovery.summary');
    expect(text).toContain('courses.import.run.recovery.reasons.no-published-challenge');
    expect(text).toContain('courses.import.run.recovery.reasons.courses-unavailable');
    expect(text).not.toContain('reasons.has-recovery');
  });

  it('warns, without failing, when the recovery reconcile could not be done', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next({
      ...stateOf('completed', ALL_DONE),
      recovery: { ok: false, warningCode: 'COURSE_IMPORT_RECOVERY_RECONCILE_FAILED' },
    });
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('courses.import.run.recovery.failed');
  });

  it('shows the fatal error with Reintentar, and Reintentar resumes the same import when the answer was lost', () => {
    render({ submission: SUBMISSION });
    const importId = (orchestrator.start.mock.calls[0]?.[0] as { importId: string }).importId;

    orchestrator.current.next(
      stateOf('interrupted', ELEMENTS_RUNNING, {
        fatalError: { code: 'COURSE_IMPORT_UNREACHABLE', status: 0 },
      }),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('courses.import.run.interruptedTitle');
    expect(textOf()).toContain('courses.import.run.interruptedHint');
    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
    ).find(button => button.textContent?.includes('courses.import.run.retry'));
    expect(retry).toBeDefined();

    retry?.click();

    expect(orchestrator.resume).toHaveBeenCalledWith(importId);
  });

  it('starts a new import when Courses refused the creation, so the retry does not replay it', () => {
    render({ submission: SUBMISSION });
    const importId = (orchestrator.start.mock.calls[0]?.[0] as { importId: string }).importId;

    orchestrator.current.next(
      stateOf('interrupted', ELEMENTS_RUNNING, {
        fatalError: { code: 'COURSE_IMPORT_VALIDATION_FAILED', status: 422 },
      }),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    // The refused creation left no import to resume.
    api.get.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));

    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
    ).find(button => button.textContent?.includes('courses.import.run.retry'));
    retry?.click();

    expect(orchestrator.resume).not.toHaveBeenCalled();
    expect(orchestrator.start).toHaveBeenCalledTimes(2);
    const secondId = (orchestrator.start.mock.calls[1]?.[0] as { importId: string }).importId;
    expect(secondId).not.toBe(importId);
  });

  it('resumes the same import when a step failed after the course was created', () => {
    render({ submission: SUBMISSION });
    const importId = (orchestrator.start.mock.calls[0]?.[0] as { importId: string }).importId;

    orchestrator.current.next(
      stateOf('interrupted', ELEMENTS_RUNNING, {
        fatalError: { code: 'COURSE_IMPORT_STEP_RECORD_FAILED', status: 503 },
      }),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button'),
    ).find(button => button.textContent?.includes('courses.import.run.retry'));
    retry?.click();

    expect(orchestrator.start).toHaveBeenCalledTimes(1);
    expect(orchestrator.resume).toHaveBeenCalledWith(importId);
  });

  it('resumes an open import by its id and reads its stored document for the pending files', () => {
    render({ resumeImportId: 'imp-9' });

    expect(orchestrator.resume).toHaveBeenCalledWith('imp-9');
    expect(api.get).toHaveBeenCalledWith('imp-9');

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('diagrama-clases.png');
  });

  it('asks before closing while the run goes on, and closing stops it', () => {
    render({ submission: SUBMISSION });
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);

    orchestrator.current.next(stateOf('running', ELEMENTS_RUNNING));
    fixture.detectChanges();
    fixture.componentInstance.requestClose();
    fixture.detectChanges();

    expect(fixture.componentInstance.leaveConfirmOpen()).toBe(true);
    expect(closed).not.toHaveBeenCalled();

    fixture.componentInstance.confirmClose();

    expect(closed).toHaveBeenCalledTimes(1);
    expect(orchestrator.current.observed).toBe(false);
  });

  describe('while practical publications wait for their repository', () => {
    const notice = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.practical-wait');

    it('shows the notice only while a practical publish is running', () => {
      render({ submission: SUBMISSION });

      orchestrator.current.next(stateOf('running', ELEMENTS_RUNNING));
      fixture.detectChanges();
      expect(notice()).toBeNull();

      orchestrator.current.next(stateOf('running', ELEMENTS_WAITING_PRACTICAL));
      fixture.detectChanges();
      expect(notice()).not.toBeNull();
      expect(textOf()).toContain('courses.import.run.practicalWait.title');
      expect(fixture.componentInstance.waitingPracticals()).toBe(1);

      orchestrator.current.next(
        stateOf(
          'running',
          ELEMENTS_WAITING_PRACTICAL.map(element =>
            element.kind === 'publish' ? { ...element, status: 'done' as const } : element,
          ),
        ),
      );
      fixture.detectChanges();
      expect(notice()).toBeNull();
    });

    it('counts a practical as ready once its repository is READY, before its publication outcome', () => {
      render({ submission: SUBMISSION });

      orchestrator.current.next(
        stateOf(
          'running',
          ELEMENTS_WAITING_PRACTICAL.map(element =>
            element.kind === 'publish' ? { ...element, provisioned: true } : element,
          ),
        ),
      );
      fixture.detectChanges();

      expect(fixture.componentInstance.waitingPracticals()).toBe(1);
      expect(fixture.componentInstance.practicalsReady()).toBe(1);
    });

    it('computes the percent from the resolved steps and never reaches 100 while it runs', () => {
      render({ submission: SUBMISSION });

      orchestrator.current.next(stateOf('running', ELEMENTS_WAITING_PRACTICAL));
      // 4 of 5 steps are resolved.
      expect(fixture.componentInstance.progressPercent()).toBe(80);
      expect(fixture.componentInstance.practicalsTotal()).toBe(1);
      expect(fixture.componentInstance.practicalsReady()).toBe(0);

      orchestrator.current.next(
        stateOf(
          'running',
          ELEMENTS_WAITING_PRACTICAL.map(element =>
            element.kind === 'publish' ? { ...element, status: 'done' as const } : element,
          ),
        ),
      );
      expect(fixture.componentInstance.progressPercent()).toBe(99);
      expect(fixture.componentInstance.practicalsReady()).toBe(1);

      orchestrator.current.next(
        stateOf(
          'completed',
          ELEMENTS_WAITING_PRACTICAL.map(element =>
            element.kind === 'publish' ? { ...element, status: 'done' as const } : element,
          ),
        ),
      );
      expect(fixture.componentInstance.progressPercent()).toBe(100);
    });

    it('warns that leaving leaves the practicals pending, and keeps the usual warning otherwise', () => {
      render({ submission: SUBMISSION });

      orchestrator.current.next(stateOf('running', ELEMENTS_RUNNING));
      expect(fixture.componentInstance.leaveMessage()).toBe('courses.import.run.leaveMessage');

      orchestrator.current.next(stateOf('running', ELEMENTS_WAITING_PRACTICAL));
      fixture.detectChanges();
      expect(fixture.componentInstance.leaveMessage()).toContain(
        'courses.import.run.leavePracticalsMessage',
      );
      fixture.componentInstance.requestClose();
      expect(fixture.componentInstance.leaveConfirmOpen()).toBe(true);
    });
  });

  describe('an import an agent prepared', () => {
    /** The import as Courses holds it once the run stopped, with the given steps and origin. */
    const stoppedImport = (extra: Record<string, unknown> = {}): Record<string, unknown> => ({
      importId: 'imp-9',
      cohortId: 'cohort-9',
      status: 'COMPLETED',
      sectionIds: { u1: 'unit-course-id', s1: 'section-course-id' },
      materialIds: {},
      steps: [],
      payload: STORED_PAYLOAD,
      ...extra,
    });

    it('resumes with the publication switch the banner chose, and does not change the default resume', () => {
      render({ resumeImportId: 'imp-9', resumePublish: false });

      expect(orchestrator.resume).toHaveBeenCalledWith('imp-9', { publish: false });
    });

    it('applies the visibility of its document to the units and sections once the run completed', () => {
      api.get.mockReturnValue(of(stoppedImport({ createdByAgent: true })));
      const finished = vi.fn();
      render({ resumeImportId: 'imp-9', resumePublish: true });
      fixture.componentInstance.finished.subscribe(finished);

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();

      expect(sections.readSection).toHaveBeenCalledWith('unit-course-id');
      expect(sections.readSection).toHaveBeenCalledWith('section-course-id');
      expect(sections.updateSection).toHaveBeenCalledWith('unit-course-id', {
        title: 'Título',
        description: '',
        isVisible: true,
      });
      expect(sections.updateSection).toHaveBeenCalledWith('section-course-id', {
        title: 'Título',
        description: '',
        isVisible: true,
      });
      expect(finished).toHaveBeenCalledTimes(1);
    });

    it('leaves a section already in the document state alone, so the step is idempotent', () => {
      sections.readSection.mockReturnValue(
        of({ id: 'unit-course-id', title: 'Título', description: '', isVisible: true }),
      );
      api.get.mockReturnValue(of(stoppedImport({ createdByAgent: true })));
      render({ resumeImportId: 'imp-9', resumePublish: true });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();

      expect(sections.readSection).toHaveBeenCalled();
      expect(sections.updateSection).not.toHaveBeenCalled();
    });

    it('says how many units and sections the visibility could not be applied to', () => {
      sections.readSection.mockReturnValue(throwError(() => new Error('down')));
      api.get.mockReturnValue(of(stoppedImport({ createdByAgent: true })));
      render({ resumeImportId: 'imp-9', resumePublish: true });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(textOf()).toContain('courses.import.run.visibilityFailed');
    });

    it('keeps an agent import hidden when the run stopped incomplete', () => {
      api.get.mockReturnValue(of(stoppedImport({ createdByAgent: true })));
      const finished = vi.fn();
      render({ resumeImportId: 'imp-9', resumePublish: true });
      fixture.componentInstance.finished.subscribe(finished);

      orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
      orchestrator.current.complete();

      expect(sections.readSection).not.toHaveBeenCalled();
      expect(sections.updateSection).not.toHaveBeenCalled();
      expect(finished).toHaveBeenCalledTimes(1);
    });

    it('skips the units and sections that were never created instead of counting them as failures', () => {
      api.get.mockReturnValue(of(stoppedImport({ createdByAgent: true, sectionIds: {} })));
      render({ resumeImportId: 'imp-9', resumePublish: true });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(sections.readSection).not.toHaveBeenCalled();
      expect(textOf()).not.toContain('courses.import.run.visibilityFailed');
    });

    it('never touches the visibility of an import a teacher created', () => {
      api.get.mockReturnValue(of(stoppedImport()));
      render({ submission: SUBMISSION });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();

      expect(sections.readSection).not.toHaveBeenCalled();
      expect(sections.updateSection).not.toHaveBeenCalled();
    });

    it('shows in the summary the steps Courses left SKIPPED, when there are some', () => {
      api.get.mockReturnValue(
        of(
          stoppedImport({
            steps: [
              { stepKey: 'publish:p1', service: 'engine', status: 'SKIPPED' },
              { stepKey: 'challenge:p1', service: 'engine', status: 'COMPLETED' },
            ],
          }),
        ),
      );
      render({ submission: SUBMISSION });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(textOf()).toContain('courses.import.run.skipped');
    });

    it('shows no SKIPPED line when no step was left out', () => {
      api.get.mockReturnValue(of(stoppedImport()));
      render({ submission: SUBMISSION });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(textOf()).not.toContain('courses.import.run.skipped');
    });
  });

  it('closes right away once the run has stopped', () => {
    render({ submission: SUBMISSION });
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.componentInstance.requestClose();

    expect(fixture.componentInstance.leaveConfirmOpen()).toBe(false);
    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('closes the drawer when "Go to the course" is used after the run stopped', () => {
    render({ submission: SUBMISSION });
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.componentInstance.closeWhenStopped();

    expect(closed).toHaveBeenCalledTimes(1);
  });

  it('keeps the drawer open on "Go to the course" while the run goes on', () => {
    render({ submission: SUBMISSION });
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);

    orchestrator.current.next(stateOf('running', ELEMENTS_RUNNING));
    fixture.detectChanges();
    fixture.componentInstance.closeWhenStopped();

    expect(closed).not.toHaveBeenCalled();
  });

  it('shows the dictionary text of a failed element code, and the raw code next to it', () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [CourseImportRunComponent],
      providers: [
        { provide: CourseImportOrchestrator, useValue: orchestrator },
        { provide: CourseImportApi, useValue: api },
        { provide: CourseContentService, useValue: contents },
        { provide: CourseImportStepsClient, useValue: steps },
        provideRouter([]),
        {
          provide: I18nPort,
          useValue: new FakeI18nPort({
            'errors.byCode.COURSE_IMPORT_PRACTICAL_PROVISIONING': 'Escribí los tests del práctico',
          }),
        },
      ],
    });
    render({ submission: SUBMISSION });

    orchestrator.current.next(stateOf('incomplete', ELEMENTS_WITH_PENDING));
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('Escribí los tests del práctico');
    expect(textOf()).toContain('COURSE_IMPORT_PRACTICAL_PROVISIONING');
  });

  it('shows the backend detail of an invalid practical as plain text, with its action', () => {
    render({ submission: SUBMISSION });
    const detail = '<b>stack</b> differs';

    orchestrator.current.next(
      stateOf('incomplete', [
        { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
        {
          stepKey: 'practical:p1',
          ref: 'p1',
          kind: 'practical',
          status: 'failed',
          errorCode: 'COURSE_IMPORT_PRACTICAL_INVALID',
          errorDetail: detail,
        },
      ]),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    const line = (fixture.nativeElement as HTMLElement).querySelector('.element-detail');
    expect(line?.textContent).toContain(detail);
    expect(line?.querySelector('b')).toBeNull();
    expect(textOf()).toContain('courses.import.run.detailLabel');
    expect(textOf()).toContain('courses.import.run.actions.practicalInvalid');
  });

  it('links a pending practical the teacher has to finish to its editor', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next(
      stateOf('incomplete', [
        { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
        {
          stepKey: 'challenge:p1',
          ref: 'p1',
          kind: 'challenge',
          status: 'done',
          resourceId: 'ch-p1',
        },
        {
          stepKey: 'publish:p1',
          ref: 'p1',
          kind: 'publish',
          status: 'pending',
          errorCode: 'COURSE_IMPORT_PUBLISH_CONTENT_INCOMPLETE',
        },
        {
          stepKey: 'challenge:p2',
          ref: 'p2',
          kind: 'challenge',
          status: 'done',
          resourceId: 'ch-p2',
        },
        {
          stepKey: 'publish:p2',
          ref: 'p2',
          kind: 'publish',
          status: 'pending',
          errorCode: 'COURSE_IMPORT_STEP_FAILED',
        },
        {
          stepKey: 'challenge:p3',
          ref: 'p3',
          kind: 'challenge',
          status: 'done',
          resourceId: 'ch-p3',
        },
        {
          stepKey: 'publish:p3',
          ref: 'p3',
          kind: 'publish',
          status: 'failed',
          errorCode: 'COURSE_IMPORT_PUBLISH_CONTENT_INCOMPLETE',
        },
      ]),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    const hrefs = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).map(
      link => link.getAttribute('href') ?? '',
    );
    expect(hrefs.some(href => href.endsWith('/challenges/practical/edit/ch-p1'))).toBe(true);
    expect(hrefs.some(href => href.endsWith('/challenges/practical/edit/ch-p3'))).toBe(true);
    expect(textOf()).toContain('courses.import.run.links.practicalEditor');
    // A code the editor cannot fix gets no editor link.
    expect(hrefs.some(href => href.endsWith('/challenges/practical/edit/ch-p2'))).toBe(false);
  });

  it('lists a practical waiting for its course GitHub in its own group, with a link to the course settings', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next(
      stateOf('incomplete', [
        { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
        {
          stepKey: 'challenge:p1',
          ref: 'p1',
          kind: 'challenge',
          status: 'pending',
          errorCode: 'COURSE_IMPORT_COURSE_GIT_MISSING',
        },
        {
          stepKey: 'practical:p1',
          ref: 'p1',
          kind: 'practical',
          status: 'blocked',
          errorCode: 'COURSE_IMPORT_BLOCKED',
        },
      ]),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('courses.import.run.pending.git');
    const hrefs = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('a')).map(
      link => link.getAttribute('href') ?? '',
    );
    // The link opens the settings with the integrations section expanded.
    expect(hrefs.some(href => href.endsWith('/courses/cohort-1/settings#integrations'))).toBe(true);
    // The course link asks the course to review the recoveries the roadmap queued for it.
    expect(hrefs.some(href => href.endsWith('/courses/cohort-1?recoveryReview=1'))).toBe(true);
    // Its practical waits for GitHub too: it is not reported as a repository that failed.
    expect(textOf()).toContain('courses.import.run.pending.practicalWaitingGit');
    expect(textOf()).not.toContain('courses.import.run.pending.practicalRepoMissing');
  });

  it('tells a rate limited GitHub material to retry in a few minutes', () => {
    render({ submission: SUBMISSION });

    orchestrator.current.next(
      stateOf('completed', [
        { stepKey: 'course', ref: '', kind: 'course', status: 'done', resourceId: 'cohort-1' },
        {
          stepKey: 'github:g1',
          ref: 'g1',
          kind: 'github',
          status: 'pending',
          errorCode: 'COURSE_IMPORT_GITHUB_RATE_LIMITED',
        },
      ]),
    );
    orchestrator.current.complete();
    fixture.detectChanges();

    expect(textOf()).toContain('courses.import.run.githubRateLimited');
    expect(textOf()).toContain('courses.import.run.actions.githubRateLimited');
    expect(textOf()).not.toContain('retryAfterSeconds');
  });

  describe('the pause for GitHub', () => {
    const interrupted = (code: string): CourseImportRunState =>
      stateOf('interrupted', ELEMENTS_RUNNING, { fatalError: { code } });

    it('asks, in a confirmation, to link GitHub or to go on without the practicals', () => {
      render({ submission: SUBMISSION });
      orchestrator.current.next(interrupted('COURSE_IMPORT_GIT_LINK_COURSE'));
      fixture.detectChanges();

      expect(fixture.componentInstance.gitPauseOpen()).toBe(true);
      expect(fixture.componentInstance.gitPauseMessage()).toBe(
        'courses.import.run.gitPause.course',
      );
      orchestrator.current.next(interrupted('COURSE_IMPORT_GIT_LINK_PROFESSOR'));
      expect(fixture.componentInstance.gitPauseMessage()).toBe(
        'courses.import.run.gitPause.professor',
      );
    });

    it('does not ask for any other interruption', () => {
      render({ submission: SUBMISSION });
      orchestrator.current.next(interrupted('COURSE_IMPORT_UNREACHABLE'));
      orchestrator.current.complete();
      fixture.detectChanges();
      expect(fixture.componentInstance.gitPauseOpen()).toBe(false);
    });

    it('goes on without the practicals on the second choice', () => {
      render({ submission: SUBMISSION });
      orchestrator.current.next(interrupted('COURSE_IMPORT_GIT_LINK_COURSE'));
      fixture.detectChanges();

      fixture.componentInstance.continueWithoutPracticals();

      expect(orchestrator.resume).toHaveBeenLastCalledWith(expect.any(String), {
        continueWithoutPracticals: true,
      });
      expect(fixture.componentInstance.gitPauseOpen()).toBe(false);
    });

    it('sends the teacher to the course settings to link the organization, and closes the report', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      render({ submission: SUBMISSION });
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);
      orchestrator.current.next(interrupted('COURSE_IMPORT_GIT_LINK_COURSE'));
      fixture.detectChanges();

      fixture.componentInstance.linkGit();

      expect(navigate).toHaveBeenCalledWith(['/courses', 'cohort-1', 'settings'], {
        fragment: 'integrations',
      });
      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('sends the teacher to the account tab of the profile to link the account', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      render({ submission: SUBMISSION });
      orchestrator.current.next(interrupted('COURSE_IMPORT_GIT_LINK_PROFESSOR'));
      fixture.detectChanges();

      fixture.componentInstance.linkGit();

      expect(navigate).toHaveBeenCalledWith(['/profile'], { queryParams: { tab: 'account' } });
    });
  });

  describe('delivered files', () => {
    const PNG = new File(['png'], 'diagrama-clases.png', { type: 'image/png' });

    const TWO_FILES_DOCUMENT: CourseImportDocument = {
      ...DOCUMENT,
      units: [
        {
          ...DOCUMENT.units[0],
          sections: [
            {
              ...DOCUMENT.units[0].sections[0],
              pendingFiles: [{ name: 'a.png' }, { name: 'b.png' }],
            },
          ],
        },
      ],
    };

    const sectionsResponse = {
      importId: 'imp-1',
      cohortId: 'cohort-1',
      status: 'COMPLETED',
      sectionIds: { s1: 'sec-1' },
      materialIds: {},
      steps: [],
    } as unknown as CourseImportResponse;

    beforeEach(() => {
      api.get.mockReturnValue(of(sectionsResponse));
    });

    it('uploads nothing when no file was delivered', () => {
      render({ submission: SUBMISSION });
      const finished = vi.fn();
      fixture.componentInstance.finished.subscribe(finished);

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(contents.publish).not.toHaveBeenCalled();
      // Nothing to place either: no roadmap node is created for an empty import.
      expect(steps.createContentNode).not.toHaveBeenCalled();
      expect(finished).toHaveBeenCalledTimes(1);
      expect(textOf()).toContain('courses.import.run.pending.files');
    });

    it('uploads the matched file into its section when the import stopped, and drops it from the pending list', () => {
      render({ submission: { ...SUBMISSION, files: [PNG] } });
      const finished = vi.fn();
      fixture.componentInstance.finished.subscribe(finished);

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(contents.publish).toHaveBeenCalledWith(
        'cohort-1',
        { type: 'FILE', title: 'diagrama-clases', file: PNG },
        'sec-1',
      );
      expect(finished).toHaveBeenCalledWith(expect.objectContaining({ phase: 'completed' }));
      expect(textOf()).not.toContain('courses.import.run.pending.files');
      expect(textOf()).toContain('courses.import.run.files.summary');
    });

    it('uploads a file of the unit itself into the unit section, and drops it from the pending list', () => {
      const unitDocument: CourseImportDocument = {
        ...DOCUMENT,
        units: [{ ...DOCUMENT.units[0], pendingFiles: [{ name: 'programa.pdf' }] }],
      };
      const PDF = new File(['pdf'], 'programa.pdf', { type: 'application/pdf' });
      api.get.mockReturnValue(of({ ...sectionsResponse, sectionIds: { u1: 'sec-u1' } }));
      render({ submission: { ...SUBMISSION, document: unitDocument, files: [PDF] } });

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(contents.publish).toHaveBeenCalledWith(
        'cohort-1',
        { type: 'FILE', title: 'programa', file: PDF },
        'sec-u1',
      );
      expect(textOf()).not.toContain('programa.pdf');
    });

    it('shows the file being sent while the upload runs', () => {
      const pending = new Subject<CourseContent>();
      contents.publish.mockReturnValue(pending.asObservable());
      render({ submission: { ...SUBMISSION, files: [PNG] } });
      const finished = vi.fn();
      fixture.componentInstance.finished.subscribe(finished);

      orchestrator.current.next(stateOf('completed', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(textOf()).toContain('courses.import.run.files.uploading');
      expect(finished).not.toHaveBeenCalled();

      pending.next({ id: 'content-1' } as unknown as CourseContent);
      pending.complete();
      fixture.detectChanges();

      expect(finished).toHaveBeenCalledTimes(1);
    });

    it('keeps uploading the other files after one fails and lists the failed one', () => {
      contents.publish.mockImplementation((_cohortId: string, draft: { title: string }) =>
        draft.title === 'a'
          ? throwError(() => new Error('boom'))
          : of({ id: 'content-b' } as unknown as CourseContent),
      );
      const second = new File(['b'], 'b.png', { type: 'image/png' });
      const first = new File(['a'], 'a.png', { type: 'image/png' });
      render({
        submission: { ...SUBMISSION, document: TWO_FILES_DOCUMENT, files: [first, second] },
      });

      orchestrator.current.next(stateOf('incomplete', ALL_DONE));
      orchestrator.current.complete();
      fixture.detectChanges();

      expect(contents.publish).toHaveBeenCalledTimes(2);
      expect(textOf()).toContain(
        'a.png · courses.import.run.files.place.section · courses.import.run.files.errors.upload',
      );
      expect(textOf()).toContain('courses.import.run.files.summary');
      expect(textOf()).toContain('courses.import.run.files.failedHint');
    });

    it('uploads nothing when the import is interrupted, and the files wait for the resume', () => {
      render({ submission: { ...SUBMISSION, files: [PNG] } });

      orchestrator.current.next(
        stateOf('interrupted', ELEMENTS_RUNNING, {
          fatalError: { code: 'COURSE_IMPORT_UNEXPECTED' },
        }),
      );
      orchestrator.current.complete();

      expect(contents.publish).not.toHaveBeenCalled();
    });
  });
});
