import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { Component, input, output, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { EMPTY, Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { ToastService } from '../../../../core/services/toast.service';
import { CourseAiHeaderComponent } from '../../../courses/ui/course-ai-header/course-ai-header.component';
import {
  CALIBRATION_SCOPE,
  CalibrationScope,
  CalibrationState,
} from '../../data-access/authoring-scope';
import { pendingJobStorage, readPendingJob, savePendingJob } from '../../data-access/pending-job';
import { fakeResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CourseCalibrationRunsService } from '../../data-access/course-calibration-api';
import { TeacherRulesPanelComponent } from '../../ui/teacher-rules-panel/teacher-rules-panel.component';
import { BundleLoaderComponent } from '../../ui/bundle-loader/bundle-loader.component';
import { CourseChallengesSectionComponent } from '../../ui/course-challenges-section/course-challenges-section.component';
import { AuthoringStartModalComponent } from '../../ui/authoring-start-modal/authoring-start-modal.component';
import { CalibrationHubPageComponent } from './calibration-hub-page.component';

@Component({ selector: 'app-course-ai-header', template: '' })
class HeaderStub {}

@Component({ selector: 'app-teacher-rules-panel', template: '' })
class RulesStub {
  readonly courseId = input('');
  readonly canWrite = input(false);
  readonly dimensions = input([]);
  readonly changed = output<void>();
}

const resource = <T>(value: T | undefined) => ({
  value: signal(value),
  error: signal<unknown>(undefined),
  isLoading: signal(false),
  reload: vi.fn(),
});

const RUBRICS = [
  { id: 'p1', name: 'Entrega TP1', version: 2, state: 'PUBLISHED' as const, dimensions: [] },
  { id: 'p2', name: 'Parcial', version: 1, state: 'PUBLISHED' as const, dimensions: [] },
  { id: 'p3', name: 'Borrador', version: 1, state: 'DRAFT' as const, dimensions: [] },
];

interface ScopeOptions {
  platform?: boolean;
  state?: CalibrationState;
  canAuthor?: boolean;
  readOnly?: boolean;
  retire?: () => Observable<void>;
  lastRunState?: string;
}

function fakeScope(options: ScopeOptions = {}): CalibrationScope {
  const platform = options.platform ?? false;
  const hub = platform
    ? ['/admin/llm/golden-set']
    : ['/courses', 'c1', 'ai-consumption', 'calibration'];
  return {
    id: signal(platform ? 'platform' : 'c1'),
    platform,
    rubrics: resource({ items: RUBRICS }),
    templates: null,
    hubLink: signal(hub),
    models: {
      options: signal([]),
      defaultId: signal(''),
      loading: signal(false),
      failed: signal(false),
      defaultMissing: signal(false),
      manageLink: signal(null),
      reload: vi.fn(),
    },
    cases: resource({ items: [] }),
    casesFor: () => [],
    runs: {
      groups: signal([]),
      total: signal(0),
      shouldPoll: signal(false),
      setPage: vi.fn(),
      groupFor: () => resource<null>(null),
      isLoading: signal(false),
      error: signal(undefined),
      reload: vi.fn(),
      numbers: vi.fn(),
    },
    start: vi.fn(),
    retireRubric: vi.fn(options.retire ?? (() => of(undefined))),
    publishCorrections: vi.fn(() => EMPTY),
    state: signal(options.state ?? 'inactive'),
    currentName: signal(options.state === 'active' ? 'Entrega TP1 · v2' : ''),
    activeRubricId: signal(options.state === 'active' ? 'p1' : null),
    currentCasesId: signal(null),
    activeRunId: signal(null),
    evaluatorName: platform ? signal('openai · gpt-b') : null,
    canAuthor: signal(options.canAuthor ?? true),
    canLaunch: signal(true),
    canWriteCases: signal(true),
    readOnly: signal(options.readOnly ?? false),
    capabilities: {
      canActivate: !platform,
      canChangeRubric: true,
      showCourseHeader: !platform,
      confirmRelaunch: platform,
    },
    launchLink: signal([...hub, 'launch']),
    createLink: signal([...hub, 'create']),
    reloadState: vi.fn(),
  };
}

describe('CalibrationHubPageComponent', () => {
  let fixture: ComponentFixture<CalibrationHubPageComponent>;
  let scope: CalibrationScope;
  let toast: { success: Mock; error: Mock };
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const create = (options: ScopeOptions = {}, beforeRender?: () => void): void => {
    scope = fakeScope(options);
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      imports: [CalibrationHubPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: CALIBRATION_SCOPE, useValue: scope },
        { provide: ToastService, useValue: toast },
        ...(options.lastRunState
          ? [
              {
                provide: CourseCalibrationRunsService,
                useValue: {
                  activeResource: () => resource(undefined),
                  historyResource: () =>
                    fakeResource({ items: [{ id: 'r9', state: options.lastRunState }], total: 1 }),
                },
              },
            ]
          : []),
      ],
    }).overrideComponent(CalibrationHubPageComponent, {
      remove: {
        imports: [CourseAiHeaderComponent, TeacherRulesPanelComponent],
      },
      add: { imports: [HeaderStub, RulesStub] },
    });
    beforeRender?.();
    fixture = TestBed.createComponent(CalibrationHubPageComponent);
    fixture.detectChanges();
  };

  /** Leaves a request of the organization AI running in this browser, for the scope id. */
  const leavePending = (scopeId: string) => (): void => {
    savePendingJob(
      scopeId,
      {
        kind: 'proposal',
        id: 'p1',
        rubricName: 'Entrega TP1',
        caseCount: 3,
        userPrompt: '',
        criteria: [],
        templateId: '',
        startedAt: 1,
      },
      pendingJobStorage(TestBed.inject(OrganizationScopedStorageService)),
    );
  };
  const pendingKept = (scopeId: string): boolean =>
    !!readPendingJob(scopeId, pendingJobStorage(TestBed.inject(OrganizationScopedStorageService)));

  beforeEach(() => localStorage.clear());
  afterEach(() => localStorage.clear());

  it('shows the active calibration in green with its rubric', () => {
    create({ state: 'active' });
    expect(host().querySelector('h2')?.textContent).toContain('Calibración');
    expect(host().querySelector('generic-badge')?.textContent).toContain('Activa');
    expect(host().querySelector('.status')?.getAttribute('data-status')).toBe('active');
    expect(host().querySelector('.current')?.textContent).toContain('Entrega TP1 · v2');
  });

  it('passes the challenge of the route to the loader, already chosen; without it the course is', () => {
    create({ state: 'active' });
    const loader = (): BundleLoaderComponent =>
      fixture.debugElement.query(By.directive(BundleLoaderComponent))
        .componentInstance as BundleLoaderComponent;
    expect(loader().choice()).toBe('course');

    fixture.componentRef.setInput('challengeId', 'ch-7');
    fixture.detectChanges();

    expect(loader().choice()).toBe('ch-7');
    expect(host().querySelector('.target-current')?.textContent).not.toContain('ch-7');
  });

  describe('last run next to the active calibration', () => {
    const withLastRun = (state: string): void => {
      create({ state: 'active', lastRunState: state });
    };

    it('says that a later run that did not pass does not replace the active one', () => {
      withLastRun('FAILED');
      expect(host().querySelector('.last-run')?.textContent).toContain('no aprobada');
      const card = host().querySelector('.status');
      expect(card?.getAttribute('data-status')).toBe('activeAfterFailed');
      expect(card?.textContent).toContain('La última prueba no aprobó');
      expect(card?.textContent).toContain('La calibración anterior sigue activa');
    });

    it('adds no note when the last run is the one that passed', () => {
      withLastRun('PASSED');
      expect(host().querySelector('.last-run')).not.toBeNull();
      expect(host().querySelector('.status')?.getAttribute('data-status')).toBe('active');
      expect(host().querySelector('.status')?.textContent).not.toContain('no aprobó');
    });

    it('says that a test that did not pass left the course without an active calibration', () => {
      create({ state: 'inactive', lastRunState: 'FAILED' });
      const card = host().querySelector('.status');
      expect(card?.getAttribute('data-status')).toBe('inactiveAfterFailed');
      expect(card?.textContent).toContain('todavía no hay una calibración activa');
    });
  });

  it('tells a failed check apart from "no calibration" and asks again in place', () => {
    create({ state: 'unknown' });
    const card = host().querySelector('.status');
    expect(card?.getAttribute('data-status')).toBe('unknown');
    expect(card?.textContent).toContain('No pudimos consultar el estado');
    expect(card?.textContent).not.toContain('Todavía no hay calibración');
    const retry = card!.querySelector<HTMLElement>('generic-button')!;
    (scope.reloadState as Mock).mockClear();
    retry.click();
    expect(scope.reloadState).toHaveBeenCalledTimes(1);
  });

  it('asks the scope for a fresh state on entering, so an approval elsewhere is not hidden', () => {
    create({ state: 'inactive' });
    expect(scope.reloadState).toHaveBeenCalledTimes(1);
  });

  it('shows a skeleton while the state loads, without offering a retry', () => {
    create({ state: 'loading' });
    expect(host().querySelector('.status generic-skeleton')).not.toBeNull();
    expect(host().querySelector('.status generic-button')).toBeNull();
  });

  it('says in red that there is no calibration', () => {
    create({ state: 'inactive' });
    expect(host().querySelector('generic-badge')?.textContent).toContain('Inactiva');
    expect(host().querySelector('.status')?.textContent).toContain('Todavía no hay calibración');
  });

  it('offers the four ways in, all of them available', () => {
    create();
    const titles = [...host().querySelectorAll('.option-title')].map(item =>
      item.textContent?.trim(),
    );
    expect(titles).toEqual([
      'Armar a mano',
      'Calibrar con el asistente de la plataforma',
      'Con IA externa',
      'Lanzar calibración',
    ]);
    const actions = [...host().querySelectorAll<HTMLButtonElement>('.option-action')];
    expect(actions.map(action => action.disabled)).toEqual([false, false, false, false]);
    expect(host().textContent).not.toContain('Todavía no disponible');
    expect(host().textContent).not.toMatch(/golden set|preset/i);
  });

  it('opens the assistant from its card, without asking where to start', () => {
    create();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    host().querySelectorAll<HTMLButtonElement>('.option-action')[1].click();
    fixture.detectChanges();
    expect(navigate).toHaveBeenCalledWith([
      '/courses',
      'c1',
      'ai-consumption',
      'calibration',
      'assistant',
    ]);
    expect(fixture.componentInstance.startOpen()).toBe(false);
  });

  it('keeps the old AI of the organization off the course hub', () => {
    create();
    expect(host().textContent).not.toContain('Con IA de la organización');
  });

  it('asks where to start and then opens the creation flow of that mode', () => {
    create();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    host().querySelectorAll<HTMLButtonElement>('.option-action')[2].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.startOpen()).toBe(true);
    expect(fixture.componentInstance.startMode()).toBe('external');
    (
      fixture.debugElement.query(
        item => item.componentInstance instanceof AuthoringStartModalComponent,
      ).componentInstance as AuthoringStartModalComponent
    ).started.emit({ source: 'blank', baseId: null });
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'c1', 'ai-consumption', 'calibration', 'create'],
      { queryParams: { mode: 'external', from: undefined } },
    );
  });

  it('shows the teacher rules to the course, and not to the platform', () => {
    create();
    expect(host().querySelector('app-teacher-rules-panel')).not.toBeNull();
    TestBed.resetTestingModule();
    create({ platform: true });
    expect(host().querySelector('app-teacher-rules-panel')).toBeNull();
  });

  it('offers the file loader to the course and to the platform, each in its scope', () => {
    create();
    const course = fixture.debugElement.query(By.directive(BundleLoaderComponent))
      .componentInstance as BundleLoaderComponent;
    expect(course.scope()).toBe('course');
    expect(course.courseId()).toBe('c1');
    TestBed.resetTestingModule();
    create({ platform: true });
    const platform = fixture.debugElement.query(By.directive(BundleLoaderComponent))
      .componentInstance as BundleLoaderComponent;
    expect(platform.scope()).toBe('platform');
    expect(platform.courseId()).toBe('');
  });

  it('keeps the authoring cards off, with the reason, for a read-only teacher', () => {
    create({ canAuthor: false, readOnly: true });
    const actions = [...host().querySelectorAll<HTMLButtonElement>('.option-action')];
    expect(actions.map(action => action.disabled)).toEqual([true, true, true, false]);
    // The reason is said once, above the cards, not on each one of them.
    expect(host().textContent).toContain('Necesitás permiso de escritura en el curso.');
    expect(host().querySelectorAll('.option .unavailable').length).toBe(0);
    expect(host().textContent).toContain('Solo lectura');
  });

  describe('course challenges', () => {
    const section = (): CourseChallengesSectionComponent | undefined =>
      fixture.debugElement.query(By.directive(CourseChallengesSectionComponent))
        ?.componentInstance as CourseChallengesSectionComponent | undefined;

    it('shows the section of the challenges of the course, in the scope of the hub', () => {
      create();
      expect(section()?.courseId()).toBe('c1');
      expect(section()?.hubLink()).toEqual(['/courses', 'c1', 'ai-consumption', 'calibration']);
      expect(section()?.canAuthor()).toBe(true);
      expect(host().textContent).toContain('Desafíos del curso');
    });

    it('tells the section when the teacher cannot author', () => {
      create({ canAuthor: false, readOnly: true });
      expect(section()?.canAuthor()).toBe(false);
    });

    it('is not on the platform hub, which has no challenges', () => {
      create({ platform: true });
      expect(section()).toBeUndefined();
      expect(host().textContent).not.toContain('Desafíos del curso');
    });
  });

  it('remembers the list or cards view', () => {
    create();
    fixture.componentInstance.setView('list');
    fixture.detectChanges();
    expect(host().querySelector('.options-list')).not.toBeNull();
    expect(localStorage.getItem('tpi.view.courseCalibration.hub')).toBe('list');
  });

  describe('published rubrics', () => {
    const confirm = (): GenericConfirmModal =>
      fixture.debugElement.query(By.directive(GenericConfirmModal))
        .componentInstance as GenericConfirmModal;

    it('lists only the published ones', () => {
      create();
      expect(fixture.componentInstance.publishedRubrics().map(item => item.id)).toEqual([
        'p1',
        'p2',
      ]);
      expect(host().querySelectorAll('.published-list > li')).toHaveLength(2);
    });

    it('asks before retiring, destructively, and reloads the rubrics after a 204', () => {
      create();
      fixture.componentInstance.askRetire(fixture.componentInstance.publishedRubrics()[1]);
      fixture.detectChanges();
      expect(confirm().open()).toBe(true);
      expect(confirm().destructive()).toBe(true);
      expect(confirm().title()).toContain('Parcial · v1');

      fixture.componentInstance.retirement.confirm();
      fixture.detectChanges();

      expect(scope.retireRubric).toHaveBeenCalledWith('p2');
      expect(scope.rubrics.reload).toHaveBeenCalled();
      expect(toast.success).toHaveBeenCalled();
      expect(fixture.componentInstance.retirement.open()).toBe(false);
    });

    it('explains a rubric in use (409) next to the list, in its own words', () => {
      create({
        retire: () =>
          throwError(
            () =>
              new HttpErrorResponse({
                status: 409,
                error: { code: 'LLM_RESOURCE_IN_USE', detail: 'Texto del back' },
              }),
          ),
      });
      fixture.componentInstance.askRetire(fixture.componentInstance.publishedRubrics()[0]);
      fixture.componentInstance.retirement.confirm();
      fixture.detectChanges();

      expect(host().querySelector('generic-callout[tone="danger"]')?.textContent).toContain(
        'está en uso',
      );
      expect(host().textContent).not.toContain('Texto del back');
      expect(toast.error).not.toHaveBeenCalled();
      expect(scope.rubrics.reload).not.toHaveBeenCalled();
    });

    it('leaves any other failure to the error toast, once', () => {
      create({ retire: () => throwError(() => new HttpErrorResponse({ status: 500 })) });
      fixture.componentInstance.askRetire(fixture.componentInstance.publishedRubrics()[0]);
      fixture.componentInstance.retirement.confirm();
      fixture.detectChanges();
      expect(toast.error).toHaveBeenCalledTimes(1);
      expect(fixture.componentInstance.retirement.conflict()).toBe('');
    });

    it('offers no retire button to whoever cannot author', () => {
      create({ canAuthor: false });
      expect(host().textContent).not.toContain('Dar de baja');
    });
  });

  describe('a request left by the organization AI', () => {
    it('is no longer offered to resume in a course, and is forgotten', () => {
      create({}, leavePending('c1'));
      expect(host().textContent).not.toContain('Retomar');
      expect(host().textContent).not.toContain('Tenés una propuesta en curso');
      expect(fixture.componentInstance.pending()).toBeNull();
      expect(pendingKept('c1')).toBe(false);
    });

    it('is still offered to resume on the platform, which keeps that flow', () => {
      create({ platform: true }, leavePending('platform'));
      expect(host().textContent).toContain('Tenés una propuesta en curso');
      expect(host().textContent).toContain('Entrega TP1');
      expect(host().textContent).toContain('Retomar');
      expect(pendingKept('platform')).toBe(true);
    });
  });

  describe('for the platform', () => {
    it('shows the same hub without the course header, with the evaluator in use', () => {
      create({ platform: true, state: 'active' });
      expect(host().querySelector('app-course-ai-header')).toBeNull();
      expect(host().querySelector('h1')?.textContent).toContain('Calibración');
      expect(host().textContent).toContain('Evaluador en uso:');
      expect(host().textContent).toContain('openai · gpt-b');
    });

    it('keeps the AI of the organization and has no assistant card', () => {
      create({ platform: true });
      const titles = [...host().querySelectorAll('.option-title')].map(item =>
        item.textContent?.trim(),
      );
      expect(titles).toEqual([
        'Armar a mano',
        'Con IA de la organización',
        'Con IA externa',
        'Lanzar calibración',
      ]);
      expect(host().textContent).not.toContain('asistente de la plataforma');
    });

    it('opens the platform launch screen', () => {
      create({ platform: true });
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      host().querySelectorAll<HTMLButtonElement>('.option-action')[3].click();
      expect(navigate).toHaveBeenCalledWith(['/admin/llm/golden-set', 'launch']);
    });

    it('asks for write access before building, and keeps the launch open for the history', () => {
      create({ platform: true, canAuthor: false });
      const actions = [...host().querySelectorAll<HTMLButtonElement>('.option-action')];
      expect(actions.map(action => action.disabled)).toEqual([true, true, true, false]);
      expect(host().textContent).toContain(
        'Necesitás permiso para editar las plantillas institucionales.',
      );
    });

    it('remembers its view apart from the course one', () => {
      create({ platform: true });
      fixture.componentInstance.setView('list');
      expect(localStorage.getItem('tpi.view.adminCalibration.hub')).toBe('list');
    });
  });
});
