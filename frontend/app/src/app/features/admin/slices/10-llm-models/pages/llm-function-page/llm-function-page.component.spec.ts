import { ApiError, type ProblemDetails } from '../../../../../../core/models/problem-details.model';
import { HttpErrorResponse } from '@angular/common/http';
import { ApplicationRef, Component, input, output, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { RouterTestingHarness } from '@angular/router/testing';
import { expect, vi } from 'vitest';

import { GenericCallout, GenericPagination, GenericSelect, GenericTextarea } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../../core/auth/auth.service';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { unsavedChangesGuard } from '../../../../../../core/guards/unsaved-changes.guard';
import { provideFakeI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { LoggerService } from '../../../../../../core/logger/logger.service';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { UserLookupService, type UserLookup } from '../../../../data-access/user-lookup.service';
import { fakeHttpResource } from '../../../09-llm-providers/data-access/fake-resource.testing';
import {
  ANTHROPIC_CARD,
  GROQ_CARD,
} from '../../../09-llm-providers/data-access/llm-provider.fixture';
import { LlmProvidersService } from '../../../09-llm-providers/data-access/llm-providers.service';
import { FunctionModelsService } from '../../data-access/function-models.service';
import { PracticalGraderModelsService } from '../../data-access/practical-grader-models.service';
import { SearchableSelectComponent } from '../../../../../../shared/ui/searchable-select/searchable-select.component';
import { FunctionHistoryTableComponent } from '../../ui/function-history-table/function-history-table.component';
import { GeneralPolicySummaryComponent } from '../../ui/general-policy-summary/general-policy-summary.component';
import { LlmFunctionCardComponent } from '../../ui/llm-function-card/llm-function-card.component';
import { LlmFunctionPolicyComponent } from '../../ui/llm-function-card/llm-function-policy.component';
import { LlmFunctionsPanelComponent } from '../llm-functions-panel/llm-functions-panel.component';
import { LlmFunctionPageComponent } from './llm-function-page.component';
import { NotebookSettingsService } from '../../data-access/notebook-settings.service';
import { NotebookSettingsPanelComponent } from '../notebook-settings-panel/notebook-settings-panel.component';

@Component({ standalone: true, template: '<p>Functions</p>' })
class FunctionsPageStub {}

/** The model editor has its own spec; here it only has to take its place in the settings tab. */
@Component({
  selector: 'app-llm-functions-panel',
  standalone: true,
  template: '',
  providers: [{ provide: LlmFunctionsPanelComponent, useExisting: FunctionsPanelStub }],
})
class FunctionsPanelStub {
  readonly scope = input<unknown>();
  readonly functionFilter = input<unknown>();
  readonly inlineModelEditor = input<boolean>(false);
  readonly modelSummary = input<boolean>(false);
  readonly hostPolicies = input<unknown>();
  readonly modelSaved = output<boolean>();
  readonly principalLabel = signal('llama-3.3-70b');
  readonly modelDirty = signal(false);
  readonly modelInvalid = signal(false);
  readonly modelChanges = signal<{ label: string; before: string; after: string }[]>([]);
  readonly calls: string[] = [];
  readonly discardModel = vi.fn(() => {
    this.modelDirty.set(false);
    this.modelChanges.set([]);
  });
  readonly saveModel = vi.fn((): boolean => {
    this.calls.push('model');
    return true;
  });
}

interface FakeResource<T> {
  value: ReturnType<typeof signal<T>>;
  hasValue: () => boolean;
  isLoading: ReturnType<typeof signal<boolean>>;
  error: ReturnType<typeof signal<unknown>>;
  reload: ReturnType<typeof vi.fn>;
}

interface SettingsContext {
  harness: RouterTestingHarness;
  page: LlmFunctionPageComponent;
  stub: FunctionsPanelStub;
  root: HTMLElement;
}

const resource = <T>(value: T): FakeResource<T> => ({
  value: signal(value),
  hasValue: (): boolean => true,
  isLoading: signal(false),
  error: signal<unknown>(undefined),
  reload: vi.fn(),
});

/** A resource in the error state: like Angular's, reading its value throws. */
const failedResource = (): {
  value: () => never;
  hasValue: () => boolean;
  isLoading: ReturnType<typeof signal<boolean>>;
  error: ReturnType<typeof signal<unknown>>;
  reload: ReturnType<typeof vi.fn>;
} => ({
  value: (): never => {
    throw new Error('Resource is currently in an error state');
  },
  hasValue: (): boolean => false,
  isLoading: signal(false),
  error: signal<unknown>(new Error('404')),
  reload: vi.fn(),
});

/** The editor of the policy drawer (general or course): it exists only while the drawer is open. */
const editorOf = (page: LlmFunctionPageComponent): LlmFunctionPolicyComponent =>
  (page as unknown as { applyEditor(): LlmFunctionPolicyComponent }).applyEditor();

/** Reads the inline impact callout inside the drawer via `By.directive(GenericCallout)`. */
const drawerImpactCallout = (
  harness: RouterTestingHarness,
): { element: HTMLElement; tone: string } => {
  const de = harness
    .routeDebugElement!.queryAll(By.directive(GenericCallout))
    .find(item => (item.nativeElement as HTMLElement).closest('generic-drawer') !== null);
  if (!de) {
    throw new Error('Expected a generic-callout inside generic-drawer');
  }
  return {
    element: de.nativeElement as HTMLElement,
    tone: (de.componentInstance as GenericCallout).tone(),
  };
};

describe('LlmFunctionPageComponent', () => {
  const catalog = {
    ensureLoaded: vi.fn(),
    reload: vi.fn(),
    explainFailuresWhileOnDisplay: vi.fn(),
    state: signal('ready'),
    entries: signal([
      {
        id: 'c1',
        name: 'Algebra',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-12-01',
      },
      {
        id: 'c2',
        name: 'Programming',
        status: 'ACTIVE',
        startDate: '2027-03-01',
        endDate: '2027-12-01',
      },
      {
        id: 'c3',
        name: 'Databases',
        status: 'ACTIVE',
        startDate: '2028-03-01',
        endDate: '2028-12-01',
      },
    ]),
  };
  const models = {
    policiesResource: vi.fn(() => resource([{ function: 'TUTOR', mode: 'OFF', version: 1 }])),
    coursePoliciesResource: vi.fn(() =>
      resource([
        {
          courseId: 'c1',
          courseName: 'Algebra',
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          version: 2,
          fallbackToOrganization: true,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
      ]),
    ),
    policyHistoryResource: vi.fn(() => resource([])),
    bulkCoursePolicyImpact: vi.fn(() =>
      of({ function: 'TUTOR', mode: 'ORGANIZATION', coursesAffected: 2 }),
    ),
    saveCoursePolicies: vi.fn(() => of({ items: [] })),
    removeCoursePolicies: vi.fn(() => of({ items: [] })),
    coursePolicyImpact: vi.fn(() =>
      of({ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', coursesAffected: 1 }),
    ),
    policyImpact: vi.fn(() =>
      of({ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', coursesAffected: 3 }),
    ),
    savePolicy: vi.fn(() =>
      of({ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', version: 2, isDefault: false }),
    ),
    saveCoursePolicy: vi.fn(() => of({})),
    removeCoursePolicy: vi.fn(() => of({})),
  };
  /** The next page starts from a general rule in ORGANIZATION, so picking OFF is a change. */
  const generalInOrganization = (): void => {
    models.policiesResource.mockReturnValueOnce(
      resource([{ function: 'TUTOR', mode: 'ORGANIZATION', version: 1 }]),
    );
  };
  const userLookup = {
    users: signal<ReadonlyMap<string, UserLookup>>(new Map()),
    unknown: signal<ReadonlySet<string>>(new Set()),
    failed: signal<ReadonlySet<string>>(new Set()),
    pending: signal(false),
    request: vi.fn(),
    retryFailed: vi.fn(),
  };

  const notebookValues = {
    notebookEnabled: true,
    studentKeyEnabled: false,
    questions: { period: 'DAILY', limit: 40, resetDay: null, resetHour: 0, resetMinute: 0 },
    files: { maxFiles: 10, maxFileMb: 20, maxLinksAndNotes: 8 },
    teacherLimits: {
      questions: { daily: 200, weekly: 1000, monthly: 3000 },
      maxFiles: 50,
      maxFileMb: 24,
      maxLinksAndNotes: 30,
    },
  } as const;
  const notebook = {
    settings: vi.fn(() =>
      of({
        ...notebookValues,
        serviceDefaults: notebookValues,
        technical: { maxFileMb: 24, maxFiles: 500, maxQuestions: 100000, maxLinksAndNotes: 500 },
        customizedCourses: [],
        updatedAt: null,
        updatedBy: null,
      }),
    ),
    save: vi.fn(),
    pdfSettings: vi.fn(() => of({ pdfEnabled: false, pdfMaxPages: 10 })),
    savePdf: vi.fn(),
  };

  beforeEach(() => {
    catalog.ensureLoaded.mockClear();
    userLookup.users.set(new Map());
    userLookup.unknown.set(new Set());
    userLookup.failed.set(new Set());
    userLookup.pending.set(false);
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      providers: [
        provideSystemSettingsTesting(),
        provideFakeI18n({
          'admin.llm.functionPage.historyTable.reason': 'Motivo: {{ reason }}',
          'admin.llm.functionPage.errors.coursesMissing': 'Courses missing: {{ courses }}',
          'admin.llm.functionPage.errors.modelCannotSave':
            'The model could not be saved right now.',
          'admin.llm.functionPage.errors.noTargets':
            'That course no longer has a customization. List refreshed.',
          'admin.llm.functionPage.selectCourse': 'Select {{ course }}',
          'admin.llm.functionPage.scheduledRemoval': 'baja programada {{ date }}',
          'admin.llm.functionPage.subtitle.oneCustom': '{{ general }} general · 1 custom',
          'admin.llm.functionPage.subtitle.many': '{{ general }} general · {{ custom }} custom',
          'admin.llm.functions.TUTOR.name': 'Tutor',
          'admin.llm.policy.mode.OFF.name': 'Desactivada',
          'admin.llm.policy.mode.ORGANIZATION.name': 'Organización',
          'admin.llm.policy.mode.TEACHER_KEY_ONLY.name': 'Docente',
          'admin.llm.functionPage.historyAllCourses': 'Historial de la organización',
          'admin.llm.functionPage.historyTable.titleCourse': 'Historial de {{ course }}',
          'admin.llm.functionPage.historyTable.system': 'Sistema',
          'admin.llm.functionPage.historyTable.transition': '{{ before }} → {{ after }}',
          'admin.llm.policy.history.effective': 'Rige desde el {{ date }}',
          'admin.llm.policy.impact.body': 'Impact {{ function }} -> {{ mode }}',
          'admin.llm.functionPage.impact.noCoursesOff': 'No courses off for {{ function }}',
          'admin.llm.functionPage.impact.oneCourseOff': '{{ course }} off for {{ function }}',
          'admin.llm.functionPage.impact.singleCourseOff': '1 course off for {{ function }}',
          'admin.llm.functionPage.impact.manyCoursesOff':
            '{{ count }} courses off for {{ function }}',
          'admin.llm.functionPage.impact.summary.coursesOne': '1 course affected',
          'admin.llm.functionPage.impact.summary.coursesMany': '{{ count }} courses affected',
          'admin.llm.functionPage.impact.summary.keysOne': '1 teacher key',
          'admin.llm.functionPage.impact.summary.keysMany': '{{ count }} teacher keys',
          'admin.llm.functionPage.impact.summary.noticesNone': 'Notices: no teacher',
          'admin.llm.functionPage.impact.summary.noticesOne': 'Notices: 1 teacher',
          'admin.llm.functionPage.impact.summary.noticesMany': 'Notices: {{ count }} teachers',
          'admin.llm.functionPage.impact.noticeRule':
            'Only teachers who activated their key for the course and function are notified.',
          'admin.llm.functionPage.impact.acknowledge':
            'Acknowledge {{ function }} in {{ count }} courses',
          'admin.llm.functionPage.impact.acknowledgeUnknown':
            'Acknowledge {{ function }} in all general courses',
          'admin.llm.functionPage.removeDialog.one': 'Remove {{ course }} -> {{ mode }}',
          'admin.llm.functionPage.removeDialog.many': 'Remove {{ count }} courses -> {{ mode }}',
        }),
        provideRouter([
          { path: 'admin/llm/models', component: FunctionsPageStub },
          {
            path: 'admin/llm/models/:function',
            component: LlmFunctionPageComponent,
            canDeactivate: [unsavedChangesGuard],
            runGuardsAndResolvers: 'paramsOrQueryParamsChange',
          },
        ]),
        { provide: AdminCourseCatalogService, useValue: catalog },
        { provide: FunctionModelsService, useValue: models },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
        { provide: NotebookSettingsService, useValue: notebook },
      ],
    });
    TestBed.overrideComponent(LlmFunctionPageComponent, {
      remove: { imports: [LlmFunctionsPanelComponent], providers: [UserLookupService] },
      add: {
        imports: [FunctionsPanelStub],
        providers: [{ provide: UserLookupService, useValue: userLookup }],
      },
    });
  });

  it('rendersTheFunctionScreenWithOnlyTheSettingsAndHistoryTabs', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(page.functionKey()).toBe('TUTOR');
    expect(page.activeTab()).toBe('history');
    expect(
      harness.routeNativeElement?.querySelector('[role="heading"][aria-level="1"]'),
    ).toBeTruthy();
    expect(page.tabItems().map(tab => tab.id)).toEqual(['settings', 'history']);
  });

  it('givesOnlyTheCourseAgentANotebookTabBetweenSettingsAndHistory', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/agent?tab=notebook');
    harness.detectChanges();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(page.tabItems().map(tab => tab.id)).toEqual(['settings', 'notebook', 'history']);
    expect(page.activeTab()).toBe('notebook');
    expect(harness.routeNativeElement?.querySelector('app-notebook-settings-panel')).toBeTruthy();
  });

  it('fallsBackToSettingsWhenTheNotebookTabIsAskedOnAnotherFunction', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=notebook');
    harness.detectChanges();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(page.tabItems().map(tab => tab.id)).toEqual(['settings', 'history']);
    expect(page.activeTab()).toBe('settings');
    expect(harness.routeNativeElement?.querySelector('app-notebook-settings-panel')).toBeNull();
  });

  it('asksBeforeLeavingWithUnsavedNotebookEdits', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/agent?tab=notebook');
    harness.detectChanges();
    await harness.fixture.whenStable();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    const panel = harness.routeDebugElement?.query(
      element => element.componentInstance instanceof NotebookSettingsPanelComponent,
    )?.componentInstance as NotebookSettingsPanelComponent & {
      setFiles: (field: 'maxFiles' | 'maxFileMb', value: string) => void;
    };
    panel.setFiles('maxFiles', '5');
    expect(page.notebookDirty()).toBe(true);

    const leave = page.canLeave('/admin/llm/models') as Promise<boolean>;
    page.answerLeave(false);
    await expect(leave).resolves.toBe(false);
    expect(page.canLeave('/admin/llm/models/agent?tab=history')).toBe(true);
  });

  it('the history tab renders the table with mapped rows', async () => {
    models.policyHistoryResource.mockReturnValueOnce(
      resource([
        {
          action: 'CHANGED',
          mode: 'ORGANIZATION',
          effectiveAt: null,
          fallbackToOrganization: false,
          fallbackCapUsd: null,
          fallbackCapPeriod: null,
          aiHoldHours: 72,
          reason: 'Initial rule',
          changedBy: 'user-1',
          changedAt: '2026-11-15T13:00:00Z',
        },
        {
          action: 'CHANGED',
          mode: 'TEACHER_KEY_ONLY',
          effectiveAt: null,
          fallbackToOrganization: false,
          fallbackCapUsd: null,
          fallbackCapPeriod: null,
          aiHoldHours: 72,
          reason: 'Teacher key policy',
          changedBy: 'user-1',
          changedAt: '2026-11-17T04:29:00Z',
        },
      ]) as never,
    );
    userLookup.users.set(
      new Map([
        ['user-1', { id: 'user-1', firstNames: 'Ada', lastNames: 'Lovelace', email: null }],
      ]),
    );

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    harness.detectChanges();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    const root = harness.routeNativeElement!;

    expect(root.querySelector('.history-list')).toBeNull();
    const historyPanel = root.querySelector(
      'section.tab-panel[aria-label="admin.llm.functionPage.tabs.history"]',
    );
    expect(historyPanel).toBeTruthy();
    const table = historyPanel?.querySelector('app-function-history-table generic-table');
    expect(table).toBeTruthy();
    expect(page.historyCourseOptions().some(option => option.value === '')).toBe(false);
    expect(page.historyCourseOptions().map(option => option.value)).toEqual(['c1', 'c2', 'c3']);
    expect(
      historyPanel
        ?.querySelector('app-function-history-table h2.history-title')
        ?.textContent?.trim(),
    ).toBe('Historial de la organización');

    const rows = Array.from(root.querySelectorAll('app-function-history-table tbody tr'));
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain('17/11/2026 01:29');
    expect(rows[0].textContent).toContain(
      'admin.llm.functionPage.historyTable.action.general.CHANGED',
    );
    expect(rows[0].textContent).toContain('Organización → Docente');
    expect(rows[0].textContent).toContain('Teacher key policy');
    expect(rows[0].textContent).toContain('admin.llm.functionPage.sourceGeneral');
    expect(rows[0].textContent).toContain('Ada Lovelace');
    expect(rows[1].textContent).toContain('15/11/2026 10:00');
    expect(rows[1].textContent).toContain('Organización');
    expect(rows[1].textContent).toContain('Initial rule');
  });

  it("picking a course adds that course's rows", async () => {
    models.policyHistoryResource
      .mockReturnValueOnce(
        resource([
          {
            action: 'CHANGED',
            mode: 'ORGANIZATION',
            effectiveAt: null,
            fallbackToOrganization: false,
            fallbackCapUsd: null,
            fallbackCapPeriod: null,
            aiHoldHours: 72,
            reason: 'Org rule',
            changedBy: 'user-1',
            changedAt: '2026-11-10T13:30:00Z',
          },
        ]) as never,
      )
      .mockReturnValueOnce(
        resource([
          {
            action: 'CHANGED',
            mode: 'TEACHER_KEY_ONLY',
            effectiveAt: null,
            fallbackToOrganization: false,
            fallbackCapUsd: null,
            fallbackCapPeriod: null,
            aiHoldHours: 72,
            reason: 'Course rule',
            changedBy: 'user-2',
            changedAt: '2026-11-12T15:00:00Z',
          },
        ]) as never,
      );

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    harness.detectChanges();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    const root = harness.routeNativeElement!;

    expect(root.querySelectorAll('app-function-history-table tbody tr')).toHaveLength(1);

    const picker = harness.routeDebugElement!.query(By.directive(SearchableSelectComponent))
      .componentInstance as SearchableSelectComponent;
    picker.valueChange.emit('c1');
    harness.detectChanges();

    expect(page.historyCourseId()).toBe('c1');
    expect(
      root.querySelector('app-function-history-table h2.history-title')?.textContent?.trim(),
    ).toContain('Historial de Algebra');
    const rows = Array.from(root.querySelectorAll('app-function-history-table tbody tr'));
    expect(rows).toHaveLength(2);
    expect(rows[0].textContent).toContain(
      'admin.llm.functionPage.historyTable.action.course.CHANGED',
    );
    expect(rows[0].textContent).toContain('Algebra');
    expect(rows[0].textContent).toContain('Course rule');
    expect(rows[0].textContent).toContain('admin.llm.functionPage.course');
    expect(rows[1].textContent).toContain('Org rule');
    expect(rows[1].textContent).toContain('admin.llm.functionPage.sourceGeneral');
  });

  it('a course without an exception shows only the organization rows, with no error', async () => {
    const missing = failedResource();
    // The interceptor turns the 404 into an ApiError, as in the live page.
    missing.error.set(
      new ApiError(
        { status: 404, code: 'LLM_COURSE_COHORT_NOT_FOUND' } as unknown as ProblemDetails,
        null,
      ),
    );
    models.policyHistoryResource
      .mockReturnValueOnce(
        resource([
          {
            action: 'CHANGED',
            mode: 'ORGANIZATION',
            effectiveAt: null,
            fallbackToOrganization: false,
            fallbackCapUsd: null,
            fallbackCapPeriod: null,
            aiHoldHours: 72,
            reason: 'Org rule only',
            changedBy: null,
            changedAt: '2026-11-10T13:30:00Z',
          },
        ]) as never,
      )
      .mockReturnValueOnce(missing as never);

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    page.historyCourseId.set('c1');
    harness.detectChanges();

    const root = harness.routeNativeElement!;
    expect(page.courseHistoryMissing()).toBe(true);
    expect(page.historyError()).toBe(false);
    expect(root.querySelector('app-function-history-table app-error-state')).toBeNull();
    expect(
      root.querySelector('app-function-history-table generic-callout[tone="danger"]'),
    ).toBeNull();
    expect(
      root.querySelector('app-function-history-table generic-callout[tone="info"]')?.textContent,
    ).toContain('admin.llm.functionPage.historyNoException');
    expect(root.textContent).not.toContain('admin.llm.functionPage.historyError');

    const rows = Array.from(root.querySelectorAll('app-function-history-table tbody tr'));
    expect(rows).toHaveLength(1);
    expect(rows[0].textContent).toContain('Org rule only');
  });

  it('passes historyNoException as notice when the selected course has no exception', async () => {
    const missing = failedResource();
    missing.error.set(
      new ApiError(
        { status: 404, code: 'LLM_COURSE_COHORT_NOT_FOUND' } as unknown as ProblemDetails,
        null,
      ),
    );
    models.policyHistoryResource
      .mockReturnValueOnce(resource([]))
      .mockReturnValueOnce(missing as never);

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    const table = harness.routeDebugElement!.query(By.directive(FunctionHistoryTableComponent))
      .componentInstance as FunctionHistoryTableComponent;
    expect(table.notice()).toBe('');

    page.historyCourseId.set('c1');
    harness.detectChanges();

    expect(page.courseHistoryMissing()).toBe(true);
    expect(table.notice()).toBe('admin.llm.functionPage.historyNoException');
    expect(
      harness.routeNativeElement?.querySelector(
        'app-function-history-table generic-callout[tone="info"]',
      )?.textContent,
    ).toContain('admin.llm.functionPage.historyNoException');

    page.historyCourseId.set('');
    harness.detectChanges();
    expect(table.notice()).toBe('');
    expect(
      harness.routeNativeElement?.querySelector(
        'app-function-history-table generic-callout[tone="info"]',
      ),
    ).toBeNull();
  });

  it('an error shows retry, and retry reloads the failed resource', async () => {
    const failedGeneral = failedResource();
    failedGeneral.error.set(new HttpErrorResponse({ status: 500 }));
    const emptyCourse = resource([]);
    models.policyHistoryResource
      .mockReturnValueOnce(failedGeneral as never)
      .mockReturnValueOnce(emptyCourse);

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    harness.detectChanges();
    const root = harness.routeNativeElement!;

    const errorState = root.querySelector('app-function-history-table app-error-state');
    expect(errorState).toBeTruthy();
    expect(errorState?.textContent).toContain('admin.llm.functionPage.historyError');
    errorState?.querySelector<HTMLButtonElement>('button')?.click();
    expect(failedGeneral.reload).toHaveBeenCalledTimes(1);
    expect(emptyCourse.reload).not.toHaveBeenCalled();
  });

  it('reloads only the failed course history when organization rows are visible', async () => {
    const orgHistory = resource([
      {
        action: 'CHANGED',
        mode: 'ORGANIZATION',
        effectiveAt: null,
        fallbackToOrganization: false,
        fallbackCapUsd: null,
        fallbackCapPeriod: null,
        aiHoldHours: 72,
        reason: 'Org rule',
        changedBy: null,
        changedAt: '2026-11-10T13:30:00Z',
      },
    ]);
    const failedCourse = failedResource();
    failedCourse.error.set(new HttpErrorResponse({ status: 500 }));
    models.policyHistoryResource
      .mockReturnValueOnce(orgHistory as never)
      .mockReturnValueOnce(failedCourse as never);

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    page.historyCourseId.set('c1');
    harness.detectChanges();
    const root = harness.routeNativeElement!;

    const callout = root.querySelector('app-function-history-table generic-callout[tone="danger"]');
    expect(callout).toBeTruthy();
    expect(callout?.textContent).toContain('admin.llm.functionPage.historyError');
    expect(root.querySelectorAll('app-function-history-table tbody tr')).toHaveLength(1);

    callout?.querySelector<HTMLButtonElement>('button')?.click();
    expect(failedCourse.reload).toHaveBeenCalledTimes(1);
    expect(orgHistory.reload).not.toHaveBeenCalled();
  });

  it('authors resolve through UserLookupService', async () => {
    models.policyHistoryResource
      .mockReturnValueOnce(
        resource([
          {
            action: 'CHANGED',
            mode: 'ORGANIZATION',
            effectiveAt: null,
            fallbackToOrganization: false,
            fallbackCapUsd: null,
            fallbackCapPeriod: null,
            aiHoldHours: 72,
            reason: 'Org change',
            changedBy: 'user-1',
            changedAt: '2026-11-10T13:30:00Z',
          },
        ]) as never,
      )
      .mockReturnValueOnce(
        resource([
          {
            action: 'CHANGED',
            mode: 'OFF',
            effectiveAt: null,
            fallbackToOrganization: false,
            fallbackCapUsd: null,
            fallbackCapPeriod: null,
            aiHoldHours: 72,
            reason: 'Course change',
            changedBy: 'user-2',
            changedAt: '2026-11-11T13:30:00Z',
          },
        ]) as never,
      );

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    page.historyCourseId.set('c1');
    harness.detectChanges();
    const root = harness.routeNativeElement!;

    expect(userLookup.request).toHaveBeenCalledWith(['user-1', 'user-2']);
    const unresolvedBody =
      root.querySelector('app-function-history-table tbody')?.textContent ?? '';
    expect(unresolvedBody).toContain('admin.llm.functionPage.historyTable.unknownUser');
    expect(unresolvedBody).not.toContain('user-1');

    userLookup.users.set(
      new Map([
        ['user-1', { id: 'user-1', firstNames: 'Ada', lastNames: 'Lovelace', email: null }],
        ['user-2', { id: 'user-2', firstNames: 'Grace', lastNames: 'Hopper', email: null }],
      ]),
    );
    harness.detectChanges();

    const rows = Array.from(root.querySelectorAll('app-function-history-table tbody tr'));
    expect(rows[0].textContent).toContain('Grace Hopper');
    expect(rows[1].textContent).toContain('Ada Lovelace');
  });

  it('a null author shows "Sistema"', async () => {
    models.policyHistoryResource.mockReturnValueOnce(
      resource([
        {
          action: 'APPLIED',
          mode: 'OFF',
          effectiveAt: null,
          fallbackToOrganization: false,
          fallbackCapUsd: null,
          fallbackCapPeriod: null,
          aiHoldHours: 72,
          reason: 'Scheduled activation',
          changedBy: null,
          changedAt: '2026-11-10T13:30:00Z',
        },
      ]) as never,
    );

    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    harness.detectChanges();
    const root = harness.routeNativeElement!;

    expect(userLookup.request).toHaveBeenCalledWith([]);
    expect(root.querySelector('app-function-history-table tbody tr')?.textContent).toContain(
      'Sistema',
    );
  });

  it('landsOnSettingsAndScrollsToTheExceptionsForTheOldCoursesUrl', async () => {
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=courses');
    harness.detectChanges();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(page.activeTab()).toBe('settings');
    await vi.waitFor(() => expect(scroll).toHaveBeenCalled());
  });

  it('listsEveryCourseInOneTableWithTheCustomizedOnesFirst', async () => {
    const { harness, page, root } = await settings();
    const section = root.querySelector('#course-exceptions')!;
    expect(section.textContent).toContain('functionPage.courses.title');
    expect(page.exceptionCount()).toBe(1);
    expect(page.otherCourses()).toBe(2);
    expect(page.courseRows().map(row => row.id)).toEqual(['c1', 'c2', 'c3']);
    expect(section.textContent).toContain('Algebra');
    expect(section.textContent).toContain('Programming');
    const triggers = Array.from(
      section.querySelectorAll<HTMLButtonElement>('.table-actions generic-dropdown button'),
    );
    const labels: string[][] = [];
    for (const trigger of triggers) {
      trigger.click();
      harness.detectChanges();
      labels.push(
        Array.from(document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item')).map(
          button => button.textContent?.trim() ?? '',
        ),
      );
      trigger.click();
      harness.detectChanges();
    }
    expect(labels).toEqual([
      ['admin.llm.functionPage.rowMenu.edit', 'admin.llm.functionPage.rowMenu.remove'],
      ['admin.llm.functionPage.customizeOne'],
      ['admin.llm.functionPage.customizeOne'],
    ]);
    expect(page.courseRows()[1].modeLabel).toBe('admin.llm.policy.segment.OFF');
    expect(page.courseRows()[1].customized).toBe(false);
    expect(section.querySelector('generic-pagination')).toBeNull();
    expect(section.querySelector('generic-search-field')).toBeTruthy();
    expect(harness.routeNativeElement?.querySelector('.bulk-actions')).toBeNull();
  });

  it('readsTheCourseCatalogAgainOnEntering_soCoursesCreatedOrClosedSinceCount', async () => {
    await settings();

    expect(catalog.ensureLoaded).toHaveBeenCalled();
    expect(catalog.reload).toHaveBeenCalledTimes(1);
  });

  it('anExceptionOfACourseTheCatalogDoesNotListCountsNowhere', async () => {
    const own = (
      courseId: string,
    ): {
      courseId: string;
      courseName: string;
      function: string;
      mode: string;
      version: number;
      fallbackToOrganization: boolean;
      aiHoldHours: number;
      updatedAt: null;
      pendingRemoval: boolean;
    } => ({
      courseId,
      courseName: courseId,
      function: 'TUTOR',
      mode: 'TEACHER_KEY_ONLY',
      version: 2,
      fallbackToOrganization: true,
      aiHoldHours: 72,
      updatedAt: null,
      pendingRemoval: false,
    });
    models.coursePoliciesResource.mockReturnValueOnce(resource([own('c1'), own('closed')]));
    const { page } = await settings();

    expect(page.exceptionCount()).toBe(1);
    expect(page.otherCourses()).toBe(2);
  });

  it('offersToCustomizeEveryCourseWhenNoneHasItsOwnRule', async () => {
    models.coursePoliciesResource.mockReturnValueOnce(resource([]));
    const { page, root } = await settings();
    const section = root.querySelector('#course-exceptions')!;
    expect(section.querySelector('generic-table')).toBeTruthy();
    expect(page.courseRows().every(row => !row.customized)).toBe(true);
  });

  it('keepsThePageWorkingWhenTheCourseExceptionsCannotBeRead', async () => {
    models.coursePoliciesResource.mockReturnValueOnce(failedResource() as never);
    const { page, root } = await settings();
    const section = root.querySelector('#course-exceptions')!;
    expect(page.exceptionCount()).toBe(0);
    expect(section.textContent).toContain('exceptions.loadError');
    expect(section.querySelector('generic-table')).toBeNull();
  });

  it('blocksSavingWithoutBreakingThePageWhenThePoliciesCannotBeRead', async () => {
    models.policiesResource.mockReturnValueOnce(failedResource() as never);
    const { harness, page, stub } = await settings();
    stub.modelDirty.set(true);

    const summary = harness.routeDebugElement!.query(By.directive(GeneralPolicySummaryComponent))
      .componentInstance as GeneralPolicySummaryComponent;
    expect(page.policyOfFunction()).toBeNull();
    expect(page.organizationMode()).toBe('ORGANIZATION');
    expect(page.policyUnreadable()).toBe(true);
    expect(summary.unreadable()).toBe(true);
    expect(page.saveBlocked()).toBe(true);
    expect(page.generalEditDisabled()).toBe(true);
    page.openGeneralEdit();
    expect(page.editTarget()).toBeNull();
    page.openReview();
    expect(page.reviewOpen()).toBe(false);
  });
  it('asksForTheCourseCatalogWhenSwitchingToAFunctionWithCourseExceptions', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/generator?tab=settings');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(catalog.ensureLoaded).not.toHaveBeenCalled();

    await harness.navigateByUrl('/admin/llm/models/tutor?tab=settings');

    expect(harness.routeDebugElement?.componentInstance).toBe(page);
    expect(catalog.ensureLoaded).toHaveBeenCalled();
  });

  it('answersTheFirstLeaveAsStayWhenASecondOneArrivesWithTheDialogOpen', async () => {
    const { page, stub } = await settings();
    stub.modelDirty.set(true);

    const first = page.canLeave('/admin/llm/models') as Promise<boolean>;
    const second = page.canLeave('/admin/llm/models') as Promise<boolean>;

    await expect(first).resolves.toBe(false);
    page.answerLeave(true);
    await expect(second).resolves.toBe(true);
  });

  it('filtersByOwnRuleAndSearchesTheCohortPeriod', async () => {
    const { page } = await settings();
    expect(page.filterOptions()).toEqual({ all: 3, own: 1, general: 2 });
    page.setCourseFilter('own');
    expect(page.tableRows().map(row => row.id)).toEqual(['c1']);
    page.setCourseFilter('general');
    expect(page.tableRows().map(row => row.id)).toEqual(['c2', 'c3']);
    page.setCourseFilter('nonsense');
    expect(page.courseFilter()).toBe('general');
    page.clearCourseFilters();
    page.setQuery('2027');
    expect(page.tableRows().map(row => row.id)).toEqual(['c2']);
  });

  it('editAndRemoveOpenTheExistingDialogs', async () => {
    const { harness, page, root } = await settings();
    const triggers = root.querySelectorAll<HTMLButtonElement>(
      '#course-exceptions .table-actions generic-dropdown button',
    );
    triggers[0].click();
    harness.detectChanges();
    document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item')[0].click();
    harness.detectChanges();
    expect(page.applyIds()).toEqual(['c1']);
    expect(page.applyPolicy()?.mode).toBe('TEACHER_KEY_ONLY');
    expect(root.querySelector('generic-drawer app-llm-function-policy')).toBeTruthy();
    page.closeApply();
    harness.detectChanges();
    triggers[0].click();
    harness.detectChanges();
    document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item')[1].click();
    harness.detectChanges();
    expect(page.removeIds()).toEqual(['c1']);
    page.confirmRemoval();
    expect(page.error()).toContain('reasonRequired');
    page.reason.set('Remove reason');
    page.confirmRemoval();
    expect(models.removeCoursePolicy).toHaveBeenCalledWith(
      'TUTOR',
      'c1',
      expect.objectContaining({ version: 2, reason: 'Remove reason' }),
    );
  });

  const customizeSelected = async (
    ids: string[],
  ): Promise<SettingsContext & { editor: LlmFunctionPolicyComponent }> => {
    const ctx = await settings();
    (ctx.page as unknown as { confirmPolicyChange: unknown }).confirmPolicyChange = (): Observable<{
      confirmed: boolean;
      acknowledgeDependents: boolean;
    }> => of({ confirmed: true, acknowledgeDependents: false });
    ctx.page.setSelected(ids);
    ctx.harness.detectChanges();
    ctx.page.customizeSelected();
    ctx.harness.detectChanges();
    const editor = (
      ctx.page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
    ).applyEditor();
    editor.reason.set('Because');
    return { ...ctx, editor };
  };

  it('showsTheSelectionBarOnlyWhileSomeCourseIsTicked', async () => {
    const { harness, page, root } = await settings();
    page.setSelected(['c2']);
    harness.detectChanges();
    expect(root.querySelector('.bulk-actions')?.textContent).toContain('bulkActions.customize');
    page.setSelected([]);
    harness.detectChanges();
    expect(root.querySelector('.bulk-actions')).toBeNull();
  });

  it('customizesSeveralTickedCoursesWithTheBulkCall', async () => {
    const { page, editor, root } = await customizeSelected(['c2', 'c3']);
    expect(root.querySelectorAll('generic-drawer')).toHaveLength(1);
    expect(editor.courseIds()).toEqual(['c2', 'c3']);
    editor.save();
    expect(models.saveCoursePolicies).toHaveBeenCalledWith(
      'TUTOR',
      expect.objectContaining({ courseIds: ['c2', 'c3'] }),
      expect.any(String),
    );
    expect(models.saveCoursePolicy).not.toHaveBeenCalled();
    expect(page.applyIds()).toBeNull();
    expect(page.selected()).toEqual([]);
  });

  it('customizesOneCourseFromItsRowWithTheSingleCall', async () => {
    const { page, root, harness } = await settings();
    (page as unknown as { confirmPolicyChange: unknown }).confirmPolicyChange = (): Observable<{
      confirmed: boolean;
      acknowledgeDependents: boolean;
    }> => of({ confirmed: true, acknowledgeDependents: false });
    root
      .querySelectorAll<HTMLButtonElement>(
        '#course-exceptions .table-actions generic-dropdown button',
      )[1]
      .click();
    harness.detectChanges();
    document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item')[0].click();
    harness.detectChanges();
    expect(page.applyIds()).toEqual(['c2']);
    const editor = (page as unknown as { applyEditor(): LlmFunctionPolicyComponent }).applyEditor();
    editor.reason.set('Because');
    editor.save();
    expect(models.saveCoursePolicy).toHaveBeenCalledWith(
      'TUTOR',
      'c2',
      expect.objectContaining({ reason: 'Because' }),
      expect.any(String),
    );
    expect(models.saveCoursePolicies).not.toHaveBeenCalled();
  });

  it('refusesMoreCoursesThanTheBulkLimit', async () => {
    const { page } = await settings();
    page.setSelected(Array.from({ length: 201 }, (_, index) => `x${index}`));
    page.customizeSelected();
    expect(page.applyIds()).toBeNull();
    expect(page.error()).toContain('selectionLimit');
  });

  it('listsOnlyTheModelChangesInTheBarAndTheReview', async () => {
    const { harness, page, stub, root } = await settings();
    stub.modelDirty.set(true);
    stub.modelChanges.set([{ label: 'Principal', before: 'a', after: 'b' }]);
    harness.detectChanges();
    expect(page.changes()).toHaveLength(1);
    expect(root.querySelector('.save-bar')?.textContent).not.toContain('functionPage.affects');
    page.openReview();
    harness.detectChanges();
    expect(root.querySelector('generic-modal')?.textContent).not.toContain('functionPage.affects');
  });
  it('showsTheGeneralCredentialAsAReadOnlySummaryWithoutTheInlineEditor', async () => {
    const { root } = await settings();
    const card = root.querySelectorAll('.editors > generic-card')[0];
    expect(card.querySelector('app-general-policy-summary')).toBeTruthy();
    expect(card.querySelector('app-llm-function-policy')).toBeNull();
    expect(card.querySelector('.credential-limits')).toBeNull();
    expect(root.querySelector('generic-drawer')).toBeNull();
  });
  it('mergesModelAndUsageRuleIntoOneSettingsTab', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=policy');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(page.tabItems().map(tab => tab.id)).toEqual(['settings', 'history']);
    expect(page.activeTab()).toBe('settings');
  });

  it('showsTheAgentUsageRuleAndCourseExceptions', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/agent');
    harness.detectChanges();
    expect(harness.routeNativeElement?.querySelector('a.settings-link')).toBeNull();
    expect(harness.routeNativeElement?.querySelector('app-general-policy-summary')).toBeTruthy();
    expect(harness.routeNativeElement?.querySelector('#course-exceptions')).toBeTruthy();
  });

  it('redirectsUnknownFunctionNamesToTheModelCatalog', async () => {
    await RouterTestingHarness.create('/admin/llm/models/unknown?tab=history');
    expect(TestBed.inject(Router).url).toBe('/admin/llm/models');
  });

  it('hasNoExceptionsSectionForPlatformOnlyFunctions', async () => {
    const { root } = await settings('/admin/llm/models/generator');
    expect(root.querySelector('#course-exceptions')).toBeNull();
  });

  it('showsConflictMissingCourseAndValidationErrors', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    expect(page.requestErrorText(new HttpErrorResponse({ status: 409 }))).toContain(
      'errors.conflict',
    );
    expect(
      page.requestErrorText(new HttpErrorResponse({ status: 404, error: { course_ids: ['c1'] } })),
    ).toContain('Courses missing: Algebra');
    expect(
      page.requestErrorText(
        new HttpErrorResponse({ status: 422, error: { detail: 'Invalid mode' } }),
      ),
    ).toBe('Invalid mode');
    // The auth interceptor hands a problem+json answer over as an ApiError, not the raw response:
    // a stale version must still read as a conflict, never as "check your connection".
    expect(
      page.requestErrorText(
        new ApiError({ status: 409, code: 'CONFLICT' } as ProblemDetails, null),
      ),
    ).toContain('errors.conflict');
    expect(
      page.requestErrorText(
        new ApiError({ status: 422, detail: 'Invalid reason' } as ProblemDetails, null),
      ),
    ).toBe('Invalid reason');
  });

  it('doesNotAskTwiceWhenTheLeaveIsRedirectedToTheOrganizationPath', async () => {
    const { page, stub } = await settings();
    stub.modelDirty.set(true);
    const first = page.canLeave('/admin/llm/models') as Promise<boolean>;
    page.answerLeave(true);
    await expect(first).resolves.toBe(true);
    expect(page.canLeave('/o/tup/admin/llm/models')).toBe(true);
    expect(page.confirmingLeave()).toBe(false);
  });

  it('routesRowRemovalThroughTheSingleCourseEndpoint', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    page.onRowAction('c1', 'remove');
    page.reason.set('Restore organization rule');
    page.confirmRemoval();
    expect(models.removeCoursePolicy).toHaveBeenCalledWith(
      'TUTOR',
      'c1',
      expect.objectContaining({ version: 2, reason: 'Restore organization rule' }),
    );
  });

  it('editsASingleCourseThroughTheSameDialogWithItsOwnRule', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    page.onRowAction('c1', 'edit');
    expect(page.applyIds()).toEqual(['c1']);
    expect(page.applyPolicy()?.mode).toBe('TEACHER_KEY_ONLY');
  });

  const settings = async (path = '/admin/llm/models/tutor'): Promise<SettingsContext> => {
    const harness = await RouterTestingHarness.create(path);
    harness.detectChanges();
    const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
    const stub = (page as unknown as { modelPanel(): FunctionsPanelStub }).modelPanel();
    return { harness, page, stub, root: harness.routeNativeElement! };
  };

  it('readsThePolicyAndTheExceptionsAgainWhenAScheduledChangePassedWhileTheTabWasHidden', async () => {
    const start = Date.now();
    const soon = new Date(start + 60_000).toISOString();
    const policies = resource([
      {
        function: 'TUTOR',
        mode: 'OFF',
        version: 1,
        pendingMode: 'ORGANIZATION',
        pendingEffectiveAt: soon,
      },
    ]);
    const exceptions = resource([]);
    models.policiesResource.mockReturnValueOnce(policies);
    models.coursePoliciesResource.mockReturnValueOnce(exceptions);
    await settings();
    expect(policies.reload).not.toHaveBeenCalled();

    // The tab was hidden for two minutes: the clock moved past the date, the timer did not fire.
    const clock = vi.spyOn(Date, 'now').mockReturnValue(start + 120_000);
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: () => 'visible',
    });
    document.dispatchEvent(new Event('visibilitychange'));
    clock.mockRestore();

    expect(policies.reload).toHaveBeenCalledTimes(1);
    expect(exceptions.reload).toHaveBeenCalledTimes(1);
  });

  it('readsThePolicyAgainWhenCancellingTheScheduledChangeFails', async () => {
    const policies = resource([{ function: 'TUTOR', mode: 'OFF', version: 1 }]);
    models.policiesResource.mockReturnValueOnce(policies);
    const { page } = await settings();

    page.onPolicyStale();

    expect(policies.reload).toHaveBeenCalledTimes(1);
  });

  it('hasNoSummaryColumnThatRepeatsTheEditors', async () => {
    const { root } = await settings();
    expect(root.querySelector('.summary-col')).toBeNull();
    expect(root.querySelector('.settings-layout > .editors')).toBeTruthy();
  });

  it('rendersASingleGeneralCardWithTheCredentialAndModelSections', async () => {
    const { root } = await settings();
    const cards = root.querySelectorAll('.settings-layout > .editors > generic-card');
    expect(cards).toHaveLength(1);
    expect(cards[0].querySelector('h2')?.textContent?.trim()).toBe(
      'admin.llm.functionPage.sections.general',
    );
    expect(cards[0].querySelectorAll('.general-section')).toHaveLength(1);
    expect(cards[0].querySelector('app-general-policy-summary h3')?.textContent?.trim()).toBe(
      'admin.llm.functionPage.sections.credential',
    );
    expect(cards[0].querySelector('app-llm-function-policy')).toBeNull();
    expect(cards[0].querySelector('.credential-limits')).toBeNull();
    expect(cards[0].querySelector('.general-divider')).toBeTruthy();
    expect(cards[0].querySelector('app-llm-functions-panel')).toBeTruthy();
    expect(root.querySelector('.settings-layout > #course-exceptions')).toBeTruthy();
  });

  it('leavesTheModelHeadingToTheCardOnChainFunctions', async () => {
    const { root } = await settings('/admin/llm/models/tutor');
    expect(root.querySelector('#function-model-heading')).toBeNull();
  });

  it('rendersAModelHeadingOnSingleModelFunctions', async () => {
    const { root } = await settings('/admin/llm/models/agent');
    expect(root.querySelector('h3#function-model-heading')?.textContent?.trim()).toBe(
      'admin.llm.functionPage.sections.model',
    );
  });

  it('dimsOnlyTheModelTextWhenTheFunctionIsOff', async () => {
    const { page, root } = await settings();
    expect(page.policyMode()).toBe('OFF');
    const card = root.querySelector('.general-card');
    expect(card?.classList.contains('is-off')).toBe(true);
    expect(card?.querySelector('.idle-badge')).toBeTruthy();
    expect(card?.querySelector('app-general-policy-summary')?.closest('.is-off')).toBeTruthy();
    expect(getComputedStyle(card!.querySelector('.model-section')!).opacity).toBe('1');
  });

  it('showsTheAgentCredentialEditorAndCourseExceptions', async () => {
    const { root } = await settings('/admin/llm/models/agent');
    expect(root.querySelector('app-general-policy-summary')).toBeTruthy();
    expect(root.querySelector('#course-exceptions')).toBeTruthy();
  });

  it('changingOnlyTheModelShowsTheSaveBar', async () => {
    const { harness, page, stub, root } = await settings();
    expect(root.querySelector('.save-bar')).toBeNull();
    stub.modelDirty.set(true);
    stub.modelChanges.set([{ label: 'Principal', before: 'a', after: 'b' }]);
    harness.detectChanges();
    expect(page.settingsDirty()).toBe(true);
    expect(root.querySelector('.save-bar')).toBeTruthy();
  });
  it('explainsWhyEditarIsDisabledOnlyWhileTheModelIsDirty', async () => {
    const { harness, stub, root } = await settings();
    expect(root.querySelector('#general-edit-blocked')).toBeNull();
    stub.modelDirty.set(true);
    harness.detectChanges();
    const hint = root.querySelector('#general-edit-blocked');
    expect(hint?.textContent?.trim()).toBe('admin.llm.functionPage.generalSummary.editBlocked');
    expect(root.querySelector('app-general-policy-summary button')?.hasAttribute('disabled')).toBe(
      true,
    );
    stub.modelDirty.set(false);
    harness.detectChanges();
    expect(root.querySelector('#general-edit-blocked')).toBeNull();
  });
  it('titlesTheGeneralCardLikeTheCoursesCard', async () => {
    const { root } = await settings();
    const general = root.querySelector('#function-general-heading');
    const courses = root.querySelector('#course-exceptions-heading');
    expect(general?.className).toContain('card-title');
    expect(general?.className).toBe(courses?.className);
  });
  it('keepsTheEditsAndTheBarWhenSwitchingTabsWithoutAskingAndHidesThePanel', async () => {
    const { harness, page, stub, root } = await settings();
    stub.modelDirty.set(true);
    stub.modelChanges.set([{ label: 'Principal', before: 'a', after: 'b' }]);
    harness.detectChanges();
    await harness.navigateByUrl('/admin/llm/models/tutor?tab=history');
    harness.detectChanges();
    expect(page.activeTab()).toBe('history');
    expect(page.confirmingLeave()).toBe(false);
    expect(root.querySelector('.settings-panel')?.hasAttribute('hidden')).toBe(true);
    expect(root.querySelector('.save-bar')).toBeTruthy();
    await harness.navigateByUrl('/admin/llm/models/tutor?tab=settings');
    harness.detectChanges();
    expect(root.querySelector('.save-bar')).toBeTruthy();
    // The review opens from any tab.
    page.openReview();
    harness.detectChanges();
    expect(page.reviewOpen()).toBe(true);
  });

  it('asksOnlyWhenTheTargetLeavesThisFunctionPage', async () => {
    const { page, stub } = await settings();
    stub.modelDirty.set(true);
    expect(page.canLeave('/admin/llm/models/tutor?tab=courses')).toBe(true);
    expect(page.confirmingLeave()).toBe(false);
    const otherFunction = page.canLeave('/admin/llm/models/evaluator') as Promise<boolean>;
    expect(page.confirmingLeave()).toBe(true);
    page.answerLeave(false);
    await expect(otherFunction).resolves.toBe(false);
    const otherPage = page.canLeave('/admin/users') as Promise<boolean>;
    expect(page.confirmingLeave()).toBe(true);
    page.answerLeave(true);
    await expect(otherPage).resolves.toBe(true);
  });

  it('leavingToAnotherRouteStillAsksThroughTheGuard', async () => {
    const { harness, page, stub } = await settings();
    stub.modelDirty.set(true);
    const navigation = harness.navigateByUrl('/admin/llm/models');
    await vi.waitFor(() => expect(page.confirmingLeave()).toBe(true));
    page.answerLeave(false);
    await navigation;
    expect(TestBed.inject(Router).url).toContain('/admin/llm/models/tutor');
  });

  it('showsTheSaveBarOnlyWhenTheModelIsDirtyAndDiscardResetsIt', async () => {
    const { harness, page, stub, root } = await settings();
    expect(root.querySelector('.save-bar')).toBeNull();
    stub.modelChanges.set([{ label: 'Principal', before: 'a', after: 'b' }]);
    stub.modelDirty.set(true);
    harness.detectChanges();
    expect(root.querySelector('.save-bar')).toBeTruthy();
    expect(page.changes().length).toBe(1);
    expect(root.querySelectorAll('.save-bar generic-button')).toHaveLength(2);
    page.discardSettings();
    harness.detectChanges();
    expect(stub.discardModel).toHaveBeenCalled();
    expect(root.querySelector('.save-bar')).toBeNull();
  });
  it('theReviewListsTheModelChangesWithoutCredentialFields', async () => {
    const { harness, page, stub, root } = await settings();
    stub.modelChanges.set([{ label: 'Principal', before: 'a', after: 'b' }]);
    stub.modelDirty.set(true);
    harness.detectChanges();
    page.openReview();
    harness.detectChanges();
    expect(root.querySelectorAll('.review-list li')).toHaveLength(1);
    expect(root.querySelector('generic-modal generic-textarea')).toBeNull();
    expect(root.querySelector('generic-modal generic-segmented')).toBeNull();
    expect(root.querySelector('generic-modal app-function-policy-impact')).toBeNull();
  });
  it('savesTheModelFromTheReviewAndKeepsItOpenWhenItFails', async () => {
    const { harness, page, stub } = await settings();
    stub.modelDirty.set(true);
    stub.modelChanges.set([{ label: 'Principal', before: 'a', after: 'b' }]);
    page.openReview();
    harness.detectChanges();
    page.confirmReview();
    expect(stub.calls).toEqual(['model']);
    expect(page.reviewSaving()).toBe(true);
    page.onModelSaved(false);
    harness.detectChanges();
    expect(page.reviewError()).toContain('modelFailed');
    expect(page.reviewOpen()).toBe(true);
    expect(page.reviewSaving()).toBe(false);
    expect(page.settingsDirty()).toBe(true);
    expect(models.savePolicy).not.toHaveBeenCalled();
  });
  it('closesTheReviewOnceTheModelIsSaved', async () => {
    const { harness, page, stub } = await settings();
    stub.modelDirty.set(true);
    page.openReview();
    harness.detectChanges();
    page.confirmReview();
    page.onModelSaved(true);
    expect(page.reviewOpen()).toBe(false);
    expect(page.reviewSaving()).toBe(false);
    expect(page.notice()).toContain('savedSettings');
  });
  it('leavesSavingAndCanCloseTheReviewWhenTheModelSaveDoesNotStart', async () => {
    const { harness, page, stub } = await settings();
    stub.modelDirty.set(true);
    stub.saveModel.mockReturnValueOnce(false);
    page.openReview();
    harness.detectChanges();
    page.confirmReview();
    expect(page.reviewSaving()).toBe(false);
    page.closeReview();
    expect(page.reviewOpen()).toBe(false);
  });
  it('closesTheReviewWithoutNoticeOrErrorWhenNothingIsDirtyAndSaveModelReturnsFalse', async () => {
    const { harness, page, stub } = await settings();
    stub.modelDirty.set(true);
    page.openReview();
    harness.detectChanges();
    stub.modelDirty.set(false);
    stub.saveModel.mockReturnValueOnce(false);

    page.confirmReview();
    harness.detectChanges();

    expect(page.reviewSaving()).toBe(false);
    expect(page.reviewOpen()).toBe(false);
    expect(page.reviewError()).toBe('');
    expect(page.notice()).toBe('');
  });
  it('setsReviewErrorAndKeepsTheReviewOpenWhenModelSaveCannotStartWhileDirty', async () => {
    const { harness, page, root, stub } = await settings();
    stub.modelDirty.set(true);
    stub.saveModel.mockReturnValueOnce(false);
    page.openReview();
    harness.detectChanges();

    page.confirmReview();
    harness.detectChanges();

    expect(page.reviewSaving()).toBe(false);
    expect(page.reviewOpen()).toBe(true);
    expect(page.reviewError()).toBe('The model could not be saved right now.');
    expect(
      root.querySelector('generic-modal generic-callout[tone="danger"]')?.textContent,
    ).toContain('The model could not be saved right now.');
  });
  it('namesOnlyTheFirstThreeCoursesInTheBulkSubtitleAndCountsTheRest', async () => {
    const { page } = await settings();
    page.openApply(['c1', 'c2', 'c3', 'c4', 'c5']);
    const subtitle = page.applySubtitle();
    expect(subtitle).toContain('Algebra');
    expect(subtitle).toContain('Programming');
    expect(subtitle).toContain('Databases');
    expect(subtitle).toContain('admin.llm.functionPage.applySubtitleMore');
    expect(subtitle).not.toContain('c4');
  });
  it('namesEveryCourseInTheBulkSubtitleWhenThereAreThreeOrFewer', async () => {
    const { page } = await settings();
    page.openApply(['c1', 'c2', 'c3']);
    const subtitle = page.applySubtitle();
    expect(subtitle).toContain('Algebra');
    expect(subtitle).toContain('Databases');
    expect(subtitle).not.toContain('applySubtitleMore');
  });
  it('saysTheDateIsMissingOrInvalidWhenAScheduledRemovalHasNoValidDate', async () => {
    models.policiesResource.mockReturnValueOnce(
      resource([{ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', version: 1 }]),
    );
    const { page } = await settings();
    page.onRowAction('c1', 'remove');
    page.reason.set('Back to org');
    page.setRemovalChoice('scheduled');
    page.confirmRemoval();
    expect(page.error()).toContain('dateRequired');
    page.removalEffectiveAt.set('not-a-date');
    page.confirmRemoval();
    expect(page.error()).toContain('dateRequired');
    expect(models.removeCoursePolicy).not.toHaveBeenCalled();
  });
  it('askedBeforeLeavingWithUnsavedChanges', async () => {
    const { page, stub } = await settings();
    expect(page.canLeave()).toBe(true);
    stub.modelDirty.set(true);
    const answer = page.canLeave() as Promise<boolean>;
    expect(page.confirmingLeave()).toBe(true);
    page.answerLeave(false);
    await expect(answer).resolves.toBe(false);
    expect(page.confirmingLeave()).toBe(false);
    const second = page.canLeave() as Promise<boolean>;
    page.answerLeave(true);
    await expect(second).resolves.toBe(true);
  });

  describe('general credential drawer', () => {
    const openGeneral = async (
      path = '/admin/llm/models/tutor',
    ): Promise<SettingsContext & { editor: LlmFunctionPolicyComponent }> => {
      const context = await settings(path);
      const edit = context.root.querySelector<HTMLButtonElement>(
        'app-general-policy-summary button',
      );
      edit!.click();
      context.harness.detectChanges();
      await context.harness.fixture.whenStable();
      context.harness.detectChanges();
      return { ...context, editor: editorOf(context.page) };
    };
    const applyButton = (root: HTMLElement): HTMLButtonElement =>
      Array.from(root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button')).find(
        btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm',
      )!;

    it('Editar opens the drawer in general mode, with no course', async () => {
      const { page, root, editor } = await openGeneral();
      expect(page.editTarget()).toEqual({ kind: 'general' });
      expect(page.applyIds()).toBeNull();
      const drawer = root.querySelector('generic-drawer')!;
      expect(drawer.textContent).toContain('admin.llm.functionPage.sections.general');
      expect(editor.courseId()).toBeNull();
      expect(editor.courseIds()).toBeNull();
      expect(editor.dialogMode()).toBe(true);
      expect(editor.policy()).toEqual(page.policyOfFunction());
    });

    it('Aplicar saves the general policy with the same body as the inline editor', async () => {
      const { harness, root, editor } = await openGeneral();
      editor.onMode('TEACHER_KEY_ONLY');
      editor.onEffective('scheduled');
      editor.scheduledAt.set('2099-01-01T10:00');
      editor.reason.set('Because');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      applyButton(root).click();
      harness.detectChanges();
      expect(models.savePolicy).toHaveBeenCalledTimes(1);
      expect(models.savePolicy).toHaveBeenCalledWith(
        'TUTOR',
        {
          mode: 'TEACHER_KEY_ONLY',
          effectiveAt: new Date('2099-01-01T10:00').toISOString(),
          fallbackToOrganization: true,
          fallbackCapUsd: null,
          fallbackCapPeriod: null,
          aiHoldHours: 72,
          reason: 'Because',
        },
        expect.any(String),
      );
      expect(models.saveCoursePolicy).not.toHaveBeenCalled();
      expect(models.saveCoursePolicies).not.toHaveBeenCalled();
    });

    it('success closes the drawer, reloads the policy and tells it', async () => {
      const { harness, page, root, editor } = await openGeneral();
      const reload = (page.policy as unknown as FakeResource<unknown>).reload;
      editor.onMode('ORGANIZATION');
      editor.reason.set('Because');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      applyButton(root).click();
      harness.detectChanges();
      expect(page.editTarget()).toBeNull();
      expect(root.querySelector('generic-drawer')).toBeNull();
      expect(reload).toHaveBeenCalled();
      expect(page.notice()).toContain('savedSettings');
    });

    it('failure keeps the drawer open and the editor says why', async () => {
      models.savePolicy.mockReturnValueOnce(throwError(() => new Error('boom')));
      const { harness, page, root, editor } = await openGeneral();
      const reload = (page.policy as unknown as FakeResource<unknown>).reload;
      editor.onMode('ORGANIZATION');
      editor.reason.set('Because');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      applyButton(root).click();
      harness.detectChanges();
      expect(page.editTarget()).toEqual({ kind: 'general' });
      expect(root.querySelector('generic-drawer')).toBeTruthy();
      expect(editor.failure()).toBeTruthy();
      expect(reload).not.toHaveBeenCalled();
      expect(page.notice()).toBe('');
    });

    it('shows the general impact inline without a second dialog', async () => {
      const { harness, root, editor } = await openGeneral();
      editor.onMode('TEACHER_KEY_ONLY');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(models.policyImpact).toHaveBeenCalledWith('TUTOR', 'TEACHER_KEY_ONLY');
      expect(models.coursePolicyImpact).not.toHaveBeenCalled();
      const drawer = root.querySelector('generic-drawer')!;
      const callout = drawer.querySelector('generic-callout')!;
      expect(callout.textContent).toContain('Impact Tutor -> Docente');
      expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
        '3 courses affected',
      );
      expect(callout.querySelector('.impact-note')).toBeNull();
      expect(callout.querySelector('generic-disclosure')).toBeNull();
      expect(drawer.querySelector('generic-checkbox')).toBeNull();
    });

    it('gates Aplicar behind the acknowledgement when OFF reaches more than one course', async () => {
      models.policiesResource.mockReturnValueOnce(
        resource([{ function: 'TUTOR', mode: 'ORGANIZATION', version: 1 }]),
      );
      models.policyImpact.mockReturnValueOnce(
        of({ function: 'TUTOR', mode: 'OFF', coursesAffected: 3, teacherKeysAffected: 1 }),
      );
      const { harness, page, root, editor } = await openGeneral();
      editor.onMode('OFF');
      editor.reason.set('Switch off');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(models.policyImpact).toHaveBeenCalledWith('TUTOR', 'OFF');
      expect(page.needsOffAcknowledge()).toBe(true);
      const callout = root.querySelector('generic-drawer generic-callout')!;
      expect(callout.textContent).toContain('3 courses off for Tutor');
      expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
        '3 courses affected · 1 teacher key · Notices: 1 teacher',
      );
      expect(callout.querySelector('.impact-note')?.textContent?.trim()).toBe(
        'Only teachers who activated their key for the course and function are notified.',
      );
      expect(callout.querySelector('generic-disclosure')).toBeNull();
      const checkboxHost = root.querySelector('generic-drawer generic-checkbox')!;
      expect(checkboxHost.textContent).toContain('Acknowledge Tutor in 3 courses');
      expect(root.querySelector('generic-drawer generic-disclosure')).toBeNull();
      expect(applyButton(root).disabled).toBe(true);
      root
        .querySelector<HTMLInputElement>('generic-drawer generic-checkbox input[type="checkbox"]')!
        .click();
      harness.detectChanges();
      expect(applyButton(root).disabled).toBe(false);
      applyButton(root).click();
      expect(models.savePolicy).toHaveBeenCalledWith(
        'TUTOR',
        expect.objectContaining({ mode: 'OFF', reason: 'Switch off' }),
        expect.any(String),
      );
    });

    it('gates Aplicar behind acknowledgeUnknown when general OFF impact fails to load', async () => {
      generalInOrganization();
      models.policyImpact.mockReturnValueOnce(throwError(() => new Error('boom')));
      const { harness, page, root, editor } = await openGeneral();
      editor.onMode('OFF');
      editor.reason.set('Switch off without impact');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(page.applyImpactError()).toBe(true);
      expect(page.needsOffAcknowledge()).toBe(true);
      expect(root.querySelector('generic-drawer generic-callout')?.textContent).toContain(
        'admin.llm.policy.impact.loadError',
      );
      const checkboxHost = root.querySelector('generic-drawer generic-checkbox')!;
      expect(checkboxHost.textContent).toContain('Acknowledge Tutor in all general courses');
      expect(applyButton(root).disabled).toBe(true);

      root
        .querySelector<HTMLInputElement>('generic-drawer generic-checkbox input[type="checkbox"]')!
        .click();
      harness.detectChanges();
      expect(applyButton(root).disabled).toBe(false);

      applyButton(root).click();
      harness.detectChanges();
      expect(models.savePolicy).toHaveBeenCalledWith(
        'TUTOR',
        expect.objectContaining({ mode: 'OFF', reason: 'Switch off without impact' }),
        expect.any(String),
      );
    });

    it('keeps the MODERATOR dependents dialog through the confirmation', async () => {
      const { harness, root, editor } = await openGeneral('/admin/llm/models/moderator');
      editor.onMode('TEACHER_KEY_ONLY');
      editor.reason.set('Because');
      harness.detectChanges();
      expect(root.querySelector('generic-drawer generic-callout')).toBeNull();
      applyButton(root).click();
      const appRef = TestBed.inject(ApplicationRef);
      appRef.tick();
      const impact = document.body.querySelector('app-function-policy-impact');
      expect(impact).toBeTruthy();
      expect(models.savePolicy).not.toHaveBeenCalled();
      impact!.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click();
      appRef.tick();
      Array.from(document.body.querySelectorAll<HTMLButtonElement>('button'))
        .find(btn => btn.textContent?.trim() === 'admin.llm.policy.impact.confirm')!
        .click();
      appRef.tick();
      expect(models.savePolicy).toHaveBeenCalledWith(
        'MODERATOR',
        expect.objectContaining({ mode: 'TEACHER_KEY_ONLY', acknowledgeDependents: true }),
        expect.any(String),
      );
    });

    it('is disabled while the model has unsaved changes or a save runs', async () => {
      const { harness, page, stub, root } = await settings();
      const edit = root.querySelector<HTMLButtonElement>('app-general-policy-summary button')!;
      expect(edit.disabled).toBe(false);
      stub.modelDirty.set(true);
      harness.detectChanges();
      expect(page.generalEditDisabled()).toBe(true);
      expect(edit.disabled).toBe(true);
      page.openGeneralEdit();
      expect(page.editTarget()).toBeNull();
    });

    it('never has the general and the course drawers open together', async () => {
      const { harness, page, root } = await openGeneral();
      page.openApply(['c1']);
      harness.detectChanges();
      expect(page.editTarget()).toEqual({ kind: 'courses', ids: ['c1'] });
      expect(root.querySelectorAll('generic-drawer')).toHaveLength(1);
      page.openGeneralEdit();
      harness.detectChanges();
      expect(page.editTarget()).toEqual({ kind: 'general' });
      expect(page.applyIds()).toBeNull();
      expect(root.querySelectorAll('generic-drawer')).toHaveLength(1);
    });

    it('disables Aplicar with the no-changes hint on open and enables it after a real change', async () => {
      const { harness, root, editor } = await openGeneral();
      const hint = (): HTMLElement | null => root.querySelector('#apply-no-changes-hint');

      expect(applyButton(root).disabled).toBe(true);
      expect(hint()?.textContent?.trim()).toBe('admin.llm.functionPage.customizeDrawer.noChanges');
      expect(applyButton(root).getAttribute('aria-describedby')).toBe('apply-no-changes-hint');

      editor.reason.set('Only a reason');
      editor.onEffective('now');
      harness.detectChanges();
      expect(applyButton(root).disabled).toBe(true);
      expect(hint()).toBeTruthy();

      editor.onMode('ORGANIZATION');
      harness.detectChanges();
      expect(applyButton(root).disabled).toBe(false);
      expect(hint()).toBeNull();
      expect(applyButton(root).getAttribute('aria-describedby')).toBeNull();
    });
  });

  describe('theAuditOfTheCourseTable', () => {
    it('givenTheCourseTable_whenARowCheckboxIsNamed_thenItSaysTheCourseAndItsPeriod_notItsId', async () => {
      const { root } = await settings();
      const box = root.querySelector<HTMLInputElement>(
        '#course-exceptions tbody input[type="checkbox"]',
      );
      const label = box?.getAttribute('aria-label') ?? '';

      expect(label).toContain('Select Algebra (');
      expect(label).toContain('2026');
      expect(label).not.toContain('c1');
    });

    it('givenNoCourseWithItsOwnRule_whenFilteringThePersonalizedOnes_thenItSaysNoneHasARuleYet', async () => {
      models.coursePoliciesResource.mockReturnValueOnce(resource([]));
      const { harness, page, root } = await settings();

      page.setCourseFilter('own');
      harness.detectChanges();

      const section = root.querySelector('#course-exceptions')!;
      expect(section.textContent).toContain('functionPage.noOwnRulesTitle');
      expect(section.textContent).toContain('functionPage.noOwnRulesDescription');
      expect(section.textContent).toContain('functionPage.showAllCourses');
      expect(section.textContent).not.toContain('functionPage.filteredEmptyTitle');

      section.querySelector<HTMLButtonElement>('generic-empty-state button')!.click();
      harness.detectChanges();

      expect(page.courseFilter()).toBe('all');
      expect(section.querySelector('generic-table')).toBeTruthy();
    });

    it('givenCoursesWithTheirOwnRule_whenASearchFindsNone_thenItStillSaysTheFiltersFoundNothing', async () => {
      const { harness, page, root } = await settings();

      page.setCourseFilter('own');
      page.setQuery('nothing matches this');
      harness.detectChanges();

      const section = root.querySelector('#course-exceptions')!;
      expect(section.textContent).toContain('functionPage.filteredEmptyTitle');
      expect(section.textContent).not.toContain('functionPage.noOwnRulesTitle');
    });

    it('givenTwoCohortsOfTheSameCourse_whenTheHistoryFilterListsThem_thenThePeriodTellsThemApart', async () => {
      const before = catalog.entries();
      catalog.entries.set([
        {
          id: 'a1',
          name: 'Programming',
          status: 'ACTIVE',
          startDate: '2026-03-01',
          endDate: '2026-07-01',
        },
        {
          id: 'a2',
          name: 'Programming',
          status: 'ACTIVE',
          startDate: '2027-03-01',
          endDate: '2027-07-01',
        },
        { id: 'a3', name: 'No dates', status: 'ACTIVE', startDate: '', endDate: '' },
      ]);
      const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
      const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;

      const labels = page.historyCourseOptions().map(option => option.label);

      expect(labels).toHaveLength(3);
      expect(labels[0]).toContain('Programming · ');
      expect(labels[0]).toContain('2026');
      expect(labels[1]).toContain('2027');
      expect(labels[0]).not.toBe(labels[1]);
      expect(labels[2]).toBe('No dates');
      page.historyCourseId.set('a2');
      expect(page.historyCourseName()).toBe(labels[1]);
      catalog.entries.set(before);
    });
  });

  describe('theTabsAndTheUrl', () => {
    it('givenTheHistoryTab_whenGoingBackToSettings_thenTheUrlSaysSettings', async () => {
      const harness = await RouterTestingHarness.create('/admin/llm/models/tutor?tab=history');
      harness.detectChanges();
      const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
      const router = TestBed.inject(Router);
      const links =
        harness.routeNativeElement!.querySelectorAll<HTMLAnchorElement>('generic-nav-tabs a');

      links[0].click();
      await harness.fixture.whenStable();

      expect(router.url).toBe('/admin/llm/models/tutor?tab=settings');
      expect(page.activeTab()).toBe('settings');
    });

    it('givenAnOrganizationUrl_whenTheTabsAreBuilt_thenTheyStayOnThatSamePath', async () => {
      TestBed.inject(Router).resetConfig([
        { path: 'o/:slug/admin/llm/models/:function', component: LlmFunctionPageComponent },
      ]);
      const harness = await RouterTestingHarness.create(
        '/o/tup/admin/llm/models/tutor?tab=history',
      );
      harness.detectChanges();
      const page = harness.routeDebugElement?.componentInstance as LlmFunctionPageComponent;
      const router = TestBed.inject(Router);

      // A link without `/o/<org>` is redirected: the tab must change on the URL being looked at.
      expect(page.tabItems().map(tab => tab.link)).toEqual([
        '/o/tup/admin/llm/models/tutor',
        '/o/tup/admin/llm/models/tutor',
      ]);
      expect(page.tabItems().map(tab => tab.href)).toEqual([
        '/o/tup/admin/llm/models/tutor?tab=settings',
        '/o/tup/admin/llm/models/tutor?tab=history',
      ]);

      harness
        .routeNativeElement!.querySelectorAll<HTMLAnchorElement>('generic-nav-tabs a')[0]
        .click();
      await harness.fixture.whenStable();

      expect(router.url).toBe('/o/tup/admin/llm/models/tutor?tab=settings');
      expect(page.activeTab()).toBe('settings');
    });
  });

  it('givenThePoliciesOfThePage_whenTheModelEditorRenders_thenItReceivesThemInsteadOfReadingAgain', async () => {
    const { page, stub } = await settings();

    expect(stub.hostPolicies()).toBe(page.policyList());
    expect(page.policyList()).toEqual([{ function: 'TUTOR', mode: 'OFF', version: 1 }]);
    expect(models.policiesResource).toHaveBeenCalledTimes(1);
  });

  it('populates subject, period, and modeLabel from the catalog and policy', async () => {
    const previous = catalog.entries();
    catalog.entries.set([
      {
        id: 'c1',
        name: 'Algebra I',
        subject: 'Matemática',
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-12-01',
      } as never,
      {
        id: 'c2',
        name: 'Programación II',
        subject: 'Informática',
        status: 'ACTIVE',
        startDate: '2027-03-01',
        endDate: '2027-12-01',
      } as never,
      {
        id: 'c3',
        name: 'Seminario',
        subject: '',
        status: 'ACTIVE',
        startDate: '',
        endDate: '',
      } as never,
    ]);
    try {
      const { page, root } = await settings();
      expect(page.courseRows()).toEqual([
        expect.objectContaining({
          id: 'c1',
          course: 'Algebra I',
          subject: 'Matemática',
          customized: true,
        }),
        expect.objectContaining({
          id: 'c2',
          course: 'Programación II',
          subject: 'Informática',
          modeLabel: 'admin.llm.policy.segment.OFF',
          customized: false,
        }),
        expect.objectContaining({
          id: 'c3',
          course: 'Seminario',
          subject: '',
          period: '',
          modeLabel: 'admin.llm.policy.segment.OFF',
          customized: false,
        }),
      ]);
      const rows = root.querySelectorAll('#course-exceptions tbody tr');
      const cells0 = Array.from(rows[0].querySelectorAll('td')).map(td => td.textContent?.trim());
      expect(cells0[2]).toBe('Matemática');
      const cells2 = Array.from(rows[2].querySelectorAll('td')).map(td => td.textContent?.trim());
      expect(cells2[2]).toBe('—');
      expect(cells2[3]).toBe('—');
    } finally {
      catalog.entries.set(previous);
    }
  });

  it('changes visible table rows when the filter select changes', async () => {
    const { harness, page, root } = await settings();
    const select = root.querySelector<HTMLSelectElement>(
      '#course-exceptions generic-select select',
    )!;
    expect(root.querySelectorAll('#course-exceptions tbody tr')).toHaveLength(3);

    select.value = 'own';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();
    expect(page.courseFilter()).toBe('own');
    expect(
      Array.from(root.querySelectorAll('#course-exceptions tbody tr')).map(tr => tr.textContent),
    ).toEqual([expect.stringContaining('Algebra')]);

    select.value = 'general';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();
    expect(page.courseFilter()).toBe('general');
    expect(root.querySelectorAll('#course-exceptions tbody tr')).toHaveLength(2);
  });

  it('computes customizedSelectedCount and wires bulk remove to the first customized course', async () => {
    const { harness, page, root } = await settings();
    page.setSelected(['c2']);
    harness.detectChanges();
    expect(page.customizedSelectedCount()).toBe(0);
    expect(root.querySelectorAll('.bulk-actions button')).toHaveLength(2);

    page.setSelected(['c2', 'c1']);
    harness.detectChanges();
    expect(page.customizedSelectedCount()).toBe(1);
    const bulkButtons = Array.from(
      root.querySelectorAll<HTMLButtonElement>('.bulk-actions button'),
    );
    expect(bulkButtons).toHaveLength(3);

    bulkButtons[1].click();
    harness.detectChanges();
    expect(page.removeIds()).toEqual(['c1']);
  });

  it('shows real general and custom counts in the header subtitle and hides while loading', async () => {
    const { harness, root } = await settings();
    expect(root.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
      '2 general · 1 custom',
    );

    catalog.state.set('loading');
    harness.detectChanges();
    expect(root.querySelector('generic-subtitle')).toBeNull();

    catalog.state.set('ready');
    harness.detectChanges();
    expect(root.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
      '2 general · 1 custom',
    );

    await harness.navigateByUrl('/admin/llm/models/generator');
    harness.detectChanges();
    expect(root.querySelector('generic-subtitle')).toBeNull();
  });

  it('uses subtitle.many when more than one course has an exception', async () => {
    models.coursePoliciesResource.mockReturnValueOnce(
      resource([
        {
          courseId: 'c1',
          courseName: 'Algebra',
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          version: 1,
          fallbackToOrganization: true,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
        {
          courseId: 'c2',
          courseName: 'Programming',
          function: 'TUTOR',
          mode: 'ORGANIZATION',
          version: 1,
          fallbackToOrganization: false,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
      ]),
    );
    const { root } = await settings();
    expect(root.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
      '1 general · 2 custom',
    );
  });

  describe('headerSubtitle', () => {
    it('shows the singular form for 1 custom course and the plural form for 0 or many', async () => {
      const exceptions = resource([
        {
          courseId: 'c1',
          courseName: 'Algebra',
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          version: 1,
          fallbackToOrganization: true,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
      ]);
      models.coursePoliciesResource.mockReturnValueOnce(exceptions);
      const { harness, page, root } = await settings();

      expect(page.headerSubtitle()).toBe('2 general · 1 custom');
      expect(root.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
        '2 general · 1 custom',
      );

      exceptions.value.set([]);
      harness.detectChanges();
      expect(page.headerSubtitle()).toBe('3 general · 0 custom');
      expect(root.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
        '3 general · 0 custom',
      );

      exceptions.value.set([
        {
          courseId: 'c1',
          courseName: 'Algebra',
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          version: 1,
          fallbackToOrganization: true,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
        {
          courseId: 'c2',
          courseName: 'Programming',
          function: 'TUTOR',
          mode: 'ORGANIZATION',
          version: 1,
          fallbackToOrganization: false,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
      ]);
      harness.detectChanges();
      expect(page.headerSubtitle()).toBe('1 general · 2 custom');
      expect(root.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
        '1 general · 2 custom',
      );
    });

    it('hides the subtitle while the catalog or exceptions are loading', async () => {
      const exceptions = resource([]);
      models.coursePoliciesResource.mockReturnValueOnce(exceptions);
      const { harness, page, root } = await settings();

      try {
        catalog.state.set('loading');
        harness.detectChanges();
        expect(page.headerSubtitle()).toBe('');
        expect(root.querySelector('generic-subtitle')).toBeNull();

        catalog.state.set('ready');
        exceptions.isLoading.set(true);
        harness.detectChanges();
        expect(page.headerSubtitle()).toBe('');
        expect(root.querySelector('generic-subtitle')).toBeNull();
      } finally {
        catalog.state.set('ready');
        exceptions.isLoading.set(false);
      }
    });

    it('hides the subtitle when the catalog or exceptions fail to load', async () => {
      const exceptions = resource([]);
      models.coursePoliciesResource.mockReturnValueOnce(exceptions);
      const { harness, page, root } = await settings();

      try {
        catalog.state.set('error');
        harness.detectChanges();
        expect(page.headerSubtitle()).toBe('');
        expect(root.querySelector('generic-subtitle')).toBeNull();

        catalog.state.set('ready');
        exceptions.error.set(new Error('load failed'));
        harness.detectChanges();
        expect(page.headerSubtitle()).toBe('');
        expect(root.querySelector('generic-subtitle')).toBeNull();
      } finally {
        catalog.state.set('ready');
      }
    });
  });

  it('updates pageSize and resets page to 0 when the page-size picker changes', async () => {
    const previous = catalog.entries();
    catalog.entries.set(
      Array.from({ length: 15 }, (_, index) => ({
        id: `course-${index + 1}`,
        name: `Course ${index + 1}`,
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-12-01',
      })),
    );
    try {
      const { harness, page } = await settings();
      page.setPage(1);
      harness.detectChanges();
      expect(page.page()).toBe(1);
      expect(page.courseRows()).toHaveLength(5);

      const pager = harness.routeDebugElement!.query(By.directive(GenericPagination))
        .componentInstance as GenericPagination;
      pager.setPageSize('20');
      harness.detectChanges();

      expect(page.pageSize()).toBe(20);
      expect(page.page()).toBe(0);
      expect(page.courseRows()).toHaveLength(15);
    } finally {
      catalog.entries.set(previous);
    }
  });

  it('gives only the practical grader a grading models tab between settings and history', async () => {
    const { root, page } = await settings('/admin/llm/models/practical_grader?tab=grader-models');
    expect(page.tabItems().map(tab => tab.id)).toEqual(['settings', 'grader-models', 'history']);
    expect(page.activeTab()).toBe('grader-models');
    expect(root.querySelector('app-practical-grader-models-section')).not.toBeNull();
  });

  it('falls back to settings when the grading models tab is asked on another function', async () => {
    const other = await settings('/admin/llm/models/tutor?tab=grader-models');
    expect(other.page.tabItems().map(tab => tab.id)).toEqual(['settings', 'history']);
    expect(other.page.activeTab()).toBe('settings');
    expect(other.root.querySelector('app-practical-grader-models-section')).toBeNull();
  });

  it('forwards modelSummary for chain functions and inlineModelEditor for others, the evaluator included', async () => {
    const { harness, stub } = await settings('/admin/llm/models/tutor');
    expect(stub.modelSummary()).toBe(true);
    expect(stub.inlineModelEditor()).toBe(false);

    await harness.navigateByUrl('/admin/llm/models/code_agent');
    harness.detectChanges();
    expect(stub.modelSummary()).toBe(true);
    expect(stub.inlineModelEditor()).toBe(false);

    await harness.navigateByUrl('/admin/llm/models/evaluator');
    harness.detectChanges();
    expect(stub.modelSummary()).toBe(false);
    expect(stub.inlineModelEditor()).toBe(true);

    await harness.navigateByUrl('/admin/llm/models/agent');
    harness.detectChanges();
    expect(stub.modelSummary()).toBe(false);
    expect(stub.inlineModelEditor()).toBe(true);
  });

  it('shows scheduledRemoval in modeLabel and in the rendered row when pendingRemoval is true', async () => {
    models.coursePoliciesResource.mockReturnValueOnce(
      resource([
        {
          courseId: 'c1',
          courseName: 'Algebra',
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          version: 2,
          fallbackToOrganization: true,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: true,
          pendingEffectiveAt: '2026-11-26T15:00:00Z',
        },
      ]),
    );
    const { page, root } = await settings();
    expect(page.courseRows()[0].modeLabel).toContain('baja programada 26/11');
    const firstRow = root.querySelector('#course-exceptions tbody tr');
    expect(firstRow?.textContent).toContain('baja programada 26/11');
  });

  describe('T2.2 customize drawer, inline impact and multi-course removal', () => {
    it('opens the customize drawer with course detail subtitle and closes on cancel or closed event', async () => {
      const previous = catalog.entries();
      catalog.entries.set([
        {
          id: 'c1',
          name: 'Algebra I',
          subject: 'Matemática',
          status: 'ACTIVE',
          startDate: '2026-03-01',
          endDate: '2026-12-01',
        } as never,
        ...previous.slice(1),
      ]);
      try {
        const { harness, page, root } = await settings();
        page.openApply(['c1']);
        harness.detectChanges();

        const drawer = root.querySelector('generic-drawer');
        expect(drawer).toBeTruthy();
        expect(drawer?.querySelector('.tpi-drawer-head h2')?.textContent?.trim()).toBe(
          'admin.llm.functionPage.applyTitleOne',
        );
        expect(drawer?.querySelector('.tpi-drawer-head p')?.textContent?.trim()).toContain(
          'Algebra I · ',
        );
        expect(drawer?.querySelector('.tpi-drawer-head p')?.textContent?.trim()).toContain('2026');
        expect(root.querySelector('generic-modal app-llm-function-policy')).toBeNull();

        const cancelBtn = Array.from(
          drawer!.querySelectorAll<HTMLButtonElement>('[footer] button'),
        ).find(btn => btn.textContent?.trim() === 'common.actions.cancel');
        cancelBtn!.click();
        harness.detectChanges();
        expect(page.applyIds()).toBeNull();
        expect(root.querySelector('generic-drawer')).toBeNull();

        page.openApply(['c2', 'c3']);
        harness.detectChanges();
        expect(root.querySelector('generic-drawer .tpi-drawer-head p')?.textContent?.trim()).toBe(
          'Programming y Databases',
        );
        root.querySelector<HTMLButtonElement>('generic-drawer .tpi-drawer-head button')!.click();
        harness.detectChanges();
        expect(page.applyIds()).toBeNull();
      } finally {
        catalog.entries.set(previous);
      }
    });

    it('calls applyEditor.save() when clicking Aplicar in the drawer footer without opening a second modal for OFF', async () => {
      generalInOrganization();
      const { harness, page, root } = await settings();
      page.openApply(['c2']);
      harness.detectChanges();
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      editor.reason.set('Apply from drawer');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      const saveSpy = vi.spyOn(editor, 'save');

      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm');
      expect(applyBtn?.disabled).toBe(false);
      applyBtn!.click();
      harness.detectChanges();

      expect(saveSpy).toHaveBeenCalledTimes(1);
      expect(document.body.querySelector('app-function-policy-impact')).toBeNull();
      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'TUTOR',
        'c2',
        expect.objectContaining({ mode: 'OFF', reason: 'Apply from drawer' }),
        expect.any(String),
      );
      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'TUTOR',
        'c2',
        expect.not.objectContaining({ acknowledgeDependents: true }),
        expect.any(String),
      );
      expect(page.applyIds()).toBeNull();
    });

    it('uses coursesAffected from the impact response for the ack count even when it is 0', async () => {
      generalInOrganization();
      const { harness, page, root } = await settings();
      page.openApply(['c2', 'c3']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      models.bulkCoursePolicyImpact.mockReturnValueOnce(
        of({
          function: 'TUTOR',
          mode: 'OFF',
          coursesAffected: 0,
          teacherKeysAffected: 0,
        }),
      );
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(root.querySelector('generic-drawer generic-checkbox')?.textContent).toContain(
        'Acknowledge Tutor in 0 courses',
      );
    });

    it('renders inline impact for a TEACHER_KEY_ONLY change in the drawer and saves without opening the impact dialog', async () => {
      const { harness, page, root } = await settings();
      page.openApply(['c2']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      models.coursePolicyImpact.mockReturnValueOnce(
        of({
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          coursesAffected: 1,
          teacherKeysAffected: 2,
        }),
      );
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('TEACHER_KEY_ONLY');
      editor.reason.set('Teacher key');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.coursePolicyImpact).toHaveBeenCalledWith('TUTOR', 'c2', 'TEACHER_KEY_ONLY');
      const drawer = root.querySelector('generic-drawer')!;
      const callout = drawer.querySelector('generic-callout')!;
      expect(callout).toBeTruthy();
      expect(callout.textContent).toContain('admin.llm.policy.impact.title');
      expect(callout.textContent).toContain('Impact Tutor -> Docente');
      expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
        '1 course affected · 2 teacher keys · Notices: 2 teachers',
      );
      expect(callout.querySelector('.impact-note')?.textContent?.trim()).toBe(
        'Only teachers who activated their key for the course and function are notified.',
      );
      expect(callout.querySelector('generic-disclosure')).toBeNull();
      expect(root.querySelector('generic-drawer generic-checkbox')).toBeNull();

      const fallbackSwitch = drawer.querySelector('generic-switch')!;
      const reasonTextarea = drawer.querySelector('generic-textarea')!;
      expect(
        fallbackSwitch.compareDocumentPosition(callout) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(
        callout.compareDocumentPosition(reasonTextarea) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      const textareaCmp = harness.routeDebugElement!.query(By.directive(GenericTextarea))
        .componentInstance as GenericTextarea;
      expect(textareaCmp.rows()).toBe(2);
      expect(reasonTextarea.querySelector('textarea')?.getAttribute('rows')).toBe('2');

      const impactCallsBeforeSave = models.coursePolicyImpact.mock.calls.length;
      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm');
      expect(applyBtn?.disabled).toBe(false);
      applyBtn!.click();
      harness.detectChanges();
      TestBed.inject(ApplicationRef).tick();

      expect(document.body.querySelector('app-function-policy-impact-dialog')).toBeNull();
      expect(document.body.querySelector('app-function-policy-impact')).toBeNull();
      expect(models.coursePolicyImpact).toHaveBeenCalledTimes(impactCallsBeforeSave);
      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'TUTOR',
        'c2',
        expect.objectContaining({ mode: 'TEACHER_KEY_ONLY', reason: 'Teacher key' }),
        expect.any(String),
      );
      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'TUTOR',
        'c2',
        expect.not.objectContaining({ acknowledgeDependents: true }),
        expect.any(String),
      );
      expect(page.applyIds()).toBeNull();
    });

    it('renders inline bulk impact for ORGANIZATION without ack checkbox and saves without opening a dialog', async () => {
      models.bulkCoursePolicyImpact.mockReturnValueOnce(
        of({
          function: 'TUTOR',
          mode: 'ORGANIZATION',
          coursesAffected: 2,
          teacherKeysAffected: 3,
        }),
      );
      const { harness, page, root } = await settings();
      page.openApply(['c2', 'c3']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      (page as unknown as { applyEditor(): LlmFunctionPolicyComponent })
        .applyEditor()
        .onMode('ORGANIZATION');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.bulkCoursePolicyImpact).toHaveBeenCalledWith(
        'TUTOR',
        ['c2', 'c3'],
        'ORGANIZATION',
      );
      const callout = root.querySelector('generic-drawer generic-callout')!;
      expect(callout).toBeTruthy();
      expect(callout.textContent).toContain('admin.llm.policy.impact.title');
      expect(callout.textContent).toContain('Impact Tutor -> Organización');
      expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
        '2 courses affected · 3 teacher keys · Notices: 3 teachers',
      );
      expect(callout.querySelector('.impact-note')?.textContent?.trim()).toBe(
        'Only teachers who activated their key for the course and function are notified.',
      );
      expect(callout.querySelector('generic-disclosure')).toBeNull();
      expect(root.querySelector('generic-drawer generic-checkbox')).toBeNull();

      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.reason.set('Org bulk');
      const impactCallsBeforeSave = models.bulkCoursePolicyImpact.mock.calls.length;
      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm');
      expect(applyBtn?.disabled).toBe(false);
      applyBtn!.click();
      harness.detectChanges();
      TestBed.inject(ApplicationRef).tick();

      expect(document.body.querySelector('app-function-policy-impact-dialog')).toBeNull();
      expect(document.body.querySelector('app-function-policy-impact')).toBeNull();
      expect(models.bulkCoursePolicyImpact).toHaveBeenCalledTimes(impactCallsBeforeSave);
      expect(models.saveCoursePolicies).toHaveBeenCalledWith(
        'TUTOR',
        expect.objectContaining({
          courseIds: ['c2', 'c3'],
          mode: 'ORGANIZATION',
          reason: 'Org bulk',
        }),
        expect.any(String),
      );
      expect(models.saveCoursePolicies).toHaveBeenCalledWith(
        'TUTOR',
        expect.not.objectContaining({ acknowledgeDependents: true }),
        expect.any(String),
      );
      expect(page.applyIds()).toBeNull();
    });

    it('shows no impact on open, refetches it on every mode change and hides it on the current mode', async () => {
      models.coursePolicyImpact
        .mockReturnValueOnce(
          of({
            function: 'TUTOR',
            mode: 'TEACHER_KEY_ONLY',
            coursesAffected: 1,
            teacherKeysAffected: 2,
          }),
        )
        .mockReturnValueOnce(
          of({
            function: 'TUTOR',
            mode: 'OFF',
            coursesAffected: 1,
            teacherKeysAffected: 4,
          }),
        );
      generalInOrganization();
      const { harness, page, root } = await settings();
      page.openApply(['c2']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.coursePolicyImpact).not.toHaveBeenCalled();
      expect(page.showInlineImpact()).toBe(false);
      expect(root.querySelector('generic-drawer generic-callout')).toBeNull();

      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('TEACHER_KEY_ONLY');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.coursePolicyImpact).toHaveBeenCalledWith('TUTOR', 'c2', 'TEACHER_KEY_ONLY');
      expect(root.querySelector('generic-drawer generic-callout')?.textContent).toContain(
        'Impact Tutor -> Docente',
      );
      expect(
        root.querySelector('generic-drawer generic-callout .impact-summary')?.textContent?.trim(),
      ).toBe('1 course affected · 2 teacher keys · Notices: 2 teachers');
      expect(
        root.querySelector('generic-drawer generic-callout .impact-note')?.textContent?.trim(),
      ).toBe('Only teachers who activated their key for the course and function are notified.');
      expect(root.querySelector('generic-drawer generic-disclosure')).toBeNull();

      editor.onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.coursePolicyImpact).toHaveBeenCalledWith('TUTOR', 'c2', 'OFF');
      expect(root.querySelector('generic-drawer generic-callout')?.textContent).toContain(
        'Programming off for Tutor',
      );
      expect(
        root.querySelector('generic-drawer generic-callout .impact-summary')?.textContent?.trim(),
      ).toBe('1 course affected · 4 teacher keys · Notices: 4 teachers');
      expect(
        root.querySelector('generic-drawer generic-callout .impact-note')?.textContent?.trim(),
      ).toBe('Only teachers who activated their key for the course and function are notified.');
      expect(root.querySelector('generic-drawer generic-disclosure')).toBeNull();

      const callsBefore = models.coursePolicyImpact.mock.calls.length;
      editor.onMode('ORGANIZATION');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(page.showInlineImpact()).toBe(false);
      expect(root.querySelector('generic-drawer generic-callout')).toBeNull();
      expect(models.coursePolicyImpact).toHaveBeenCalledTimes(callsBefore);
    });

    it('renders inline warning callout from coursePolicyImpact when turning one course OFF without checkbox', async () => {
      const { harness, page, root } = await settings();
      page.openApply(['c1']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      models.coursePolicyImpact.mockReturnValueOnce(
        of({
          function: 'TUTOR',
          mode: 'OFF',
          coursesAffected: 1,
          teacherKeysAffected: 0,
          dependentFunctions: [{ function: 'AGENT', courses: 1 }],
        }),
      );
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.coursePolicyImpact).toHaveBeenCalledWith('TUTOR', 'c1', 'OFF');
      const { element: callout, tone } = drawerImpactCallout(harness);
      expect(tone).toBe('warning');
      expect(callout.textContent).toContain('Algebra off for Tutor');
      expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
        '1 course affected · 0 teacher keys · Notices: no teacher',
      );
      expect(callout.querySelector('.impact-note')?.textContent?.trim()).toBe(
        'Only teachers who activated their key for the course and function are notified.',
      );
      expect(callout.querySelector('generic-disclosure')).toBeNull();
      expect(root.querySelector('generic-drawer generic-checkbox')).toBeNull();

      editor.reason.set('Disable course');
      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm');
      expect(applyBtn?.disabled).toBe(false);
      applyBtn!.click();
      harness.detectChanges();

      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'TUTOR',
        'c1',
        expect.not.objectContaining({ acknowledgeDependents: true }),
        expect.any(String),
      );
    });

    it('uses coursesAffected from the impact response for the ack count even when it is 0', async () => {
      generalInOrganization();
      const { harness, page, root } = await settings();
      page.openApply(['c2', 'c3']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      models.bulkCoursePolicyImpact.mockReturnValueOnce(
        of({
          function: 'TUTOR',
          mode: 'OFF',
          coursesAffected: 0,
          teacherKeysAffected: 0,
        }),
      );
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(root.querySelector('generic-drawer generic-checkbox')?.textContent).toContain(
        'Acknowledge Tutor in 0 courses',
      );
    });

    it('gates Aplicar with confirmation checkbox when turning OFF more than one course and renders bulk impact', async () => {
      const pendingImpact = new Subject<{
        function: string;
        mode: string;
        coursesAffected: number;
        teacherKeysAffected: number;
      }>();

      generalInOrganization();
      const { harness, page, root } = await settings();
      page.openApply(['c2', 'c3']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      models.bulkCoursePolicyImpact.mockReturnValueOnce(pendingImpact);
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      harness.detectChanges();

      const applyBtn = (): HTMLButtonElement =>
        Array.from(root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button')).find(
          btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm',
        )!;

      expect(root.querySelector('generic-drawer')?.textContent).toContain(
        'admin.llm.policy.impact.loading',
      );
      expect(applyBtn().disabled).toBe(true);

      pendingImpact.next({
        function: 'TUTOR',
        mode: 'OFF',
        coursesAffected: 2,
        teacherKeysAffected: 3,
      });
      pendingImpact.complete();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(models.bulkCoursePolicyImpact).toHaveBeenCalledWith('TUTOR', ['c2', 'c3'], 'OFF');
      const { element: callout, tone } = drawerImpactCallout(harness);
      expect(tone).toBe('warning');
      expect(callout.textContent).toContain('2 courses off for Tutor');
      expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
        '2 courses affected · 3 teacher keys · Notices: 3 teachers',
      );
      expect(callout.querySelector('.impact-note')?.textContent?.trim()).toBe(
        'Only teachers who activated their key for the course and function are notified.',
      );
      expect(callout.querySelector('generic-disclosure')).toBeNull();

      const checkboxHost = root.querySelector('generic-drawer generic-checkbox.off-acknowledge')!;
      const checkbox = checkboxHost.querySelector<HTMLInputElement>('input[type="checkbox"]');
      expect(checkbox).toBeTruthy();
      expect(checkboxHost.closest('.impact-block')).toBeNull();
      expect(root.querySelector('generic-drawer generic-disclosure')).toBeNull();
      expect(checkboxHost.textContent).toContain('Acknowledge Tutor in 2 courses');
      const reasonTextarea = root.querySelector('generic-drawer generic-textarea')!;
      expect(
        callout.compareDocumentPosition(checkboxHost) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(
        reasonTextarea.compareDocumentPosition(checkboxHost) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(applyBtn().disabled).toBe(true);

      checkbox!.click();
      harness.detectChanges();
      expect(applyBtn().disabled).toBe(false);

      editor.reason.set('Bulk disable');
      applyBtn().click();
      harness.detectChanges();

      expect(models.saveCoursePolicies).toHaveBeenCalledWith(
        'TUTOR',
        expect.objectContaining({
          courseIds: ['c2', 'c3'],
          mode: 'OFF',
          reason: 'Bulk disable',
        }),
        expect.any(String),
      );
      expect(models.saveCoursePolicies).toHaveBeenCalledWith(
        'TUTOR',
        expect.not.objectContaining({ acknowledgeDependents: true }),
        expect.any(String),
      );
    });

    it('uses coursesAffected from the impact response for the ack count even when it is 0', async () => {
      generalInOrganization();
      const { harness, page, root } = await settings();
      page.openApply(['c2', 'c3']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      models.bulkCoursePolicyImpact.mockReturnValueOnce(
        of({
          function: 'TUTOR',
          mode: 'OFF',
          coursesAffected: 0,
          teacherKeysAffected: 0,
        }),
      );
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      expect(root.querySelector('generic-drawer generic-checkbox')?.textContent).toContain(
        'Acknowledge Tutor in 0 courses',
      );
    });

    it('uses distinct OFF impact titles for 0, 1, and many affected courses', async () => {
      generalInOrganization();
      models.policyImpact
        .mockReturnValueOnce(
          of({ function: 'TUTOR', mode: 'OFF', coursesAffected: 0, teacherKeysAffected: 0 }),
        )
        .mockReturnValueOnce(
          of({ function: 'TUTOR', mode: 'OFF', coursesAffected: 1, teacherKeysAffected: 0 }),
        )
        .mockReturnValueOnce(
          of({ function: 'TUTOR', mode: 'OFF', coursesAffected: 3, teacherKeysAffected: 1 }),
        );
      const { harness, page } = await settings();

      page.openGeneralEdit();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      editorOf(page).onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(drawerImpactCallout(harness).element.textContent).toContain(
        'No courses off for Tutor',
      );

      page.closeApply();
      harness.detectChanges();
      page.openGeneralEdit();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      editorOf(page).onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(drawerImpactCallout(harness).element.textContent).toContain('1 course off for Tutor');

      page.closeApply();
      harness.detectChanges();
      page.openGeneralEdit();
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      editorOf(page).onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(drawerImpactCallout(harness).element.textContent).toContain('3 courses off for Tutor');
    });

    it('shows loadError warning when inline impact fails without blocking single-course save', async () => {
      const { harness, page, root } = await settings();
      page.openApply(['c1']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      models.coursePolicyImpact.mockReturnValueOnce(throwError(() => new Error('boom')));
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();

      const callout = root.querySelector('generic-drawer generic-callout[tone="warning"]');
      expect(callout?.textContent).toContain('admin.llm.policy.impact.loadError');
      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm')!;
      expect(applyBtn.disabled).toBe(false);
    });

    it('keeps the existing confirm dialog path for MODERATOR dependents', async () => {
      const { harness, page, root } = await settings('/admin/llm/models/moderator');
      page.openApply(['c2']);
      harness.detectChanges();
      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('OFF');
      editor.reason.set('Disable moderator');
      harness.detectChanges();

      expect(page.showInlineImpact()).toBe(false);
      expect(root.querySelector('generic-drawer generic-callout')).toBeNull();
      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm')!;
      applyBtn.click();

      const appRef = TestBed.inject(ApplicationRef);
      appRef.tick();

      const impact = document.body.querySelector('app-function-policy-impact');
      expect(impact).toBeTruthy();
      expect(models.saveCoursePolicy).not.toHaveBeenCalled();

      const ackCheckbox = impact!.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
      ackCheckbox.click();
      appRef.tick();

      const confirmBtn = Array.from(
        document.body.querySelectorAll<HTMLButtonElement>('button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.policy.impact.confirm')!;
      confirmBtn.click();
      appRef.tick();

      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'MODERATOR',
        'c2',
        expect.objectContaining({
          mode: 'OFF',
          reason: 'Disable moderator',
          acknowledgeDependents: true,
        }),
        expect.any(String),
      );
    });

    it('opens the confirm dialog without inline callout for MODERATOR in TEACHER_KEY_ONLY', async () => {
      const { harness, page, root } = await settings('/admin/llm/models/moderator');
      page.openApply(['c2']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(page.showInlineImpact()).toBe(false);
      expect(root.querySelector('generic-drawer generic-callout')).toBeNull();

      const editor = (
        page as unknown as { applyEditor(): LlmFunctionPolicyComponent }
      ).applyEditor();
      editor.onMode('TEACHER_KEY_ONLY');
      editor.reason.set('Moderator teacher key');
      harness.detectChanges();

      expect(page.showInlineImpact()).toBe(false);
      expect(root.querySelector('generic-drawer generic-callout')).toBeNull();
      const applyBtn = Array.from(
        root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm')!;
      applyBtn.click();

      const appRef = TestBed.inject(ApplicationRef);
      appRef.tick();

      const impact = document.body.querySelector('app-function-policy-impact');
      expect(impact).toBeTruthy();
      expect(models.saveCoursePolicy).not.toHaveBeenCalled();

      const ackCheckbox = impact!.querySelector<HTMLInputElement>('input[type="checkbox"]')!;
      ackCheckbox.click();
      appRef.tick();

      const confirmBtn = Array.from(
        document.body.querySelectorAll<HTMLButtonElement>('button'),
      ).find(btn => btn.textContent?.trim() === 'admin.llm.policy.impact.confirm')!;
      confirmBtn.click();
      appRef.tick();

      expect(models.saveCoursePolicy).toHaveBeenCalledWith(
        'MODERATOR',
        'c2',
        expect.objectContaining({
          mode: 'TEACHER_KEY_ONLY',
          reason: 'Moderator teacher key',
          acknowledgeDependents: true,
        }),
        expect.any(String),
      );
    });

    it('single removal keeps using removeCoursePolicy, uses removeDialog/customizeDrawer copy, and clears selection', async () => {
      const { harness, page, root } = await settings();
      page.setSelected(['c1', 'c2']);
      page.onRowAction('c1', 'remove');
      harness.detectChanges();

      const modal = root.querySelector('generic-modal');
      expect(modal?.textContent).toContain('admin.llm.functionPage.removeDialog.title');
      expect(modal?.textContent).toContain('Remove Algebra -> Desactivada');
      expect(modal?.textContent).toContain('admin.llm.functionPage.customizeDrawer.reason');
      expect(modal?.querySelector('textarea')?.getAttribute('placeholder')).toBe(
        'admin.llm.functionPage.customizeDrawer.reasonPlaceholder',
      );

      page.reason.set('Back to org');
      page.confirmRemoval();
      harness.detectChanges();

      expect(models.removeCoursePolicy).toHaveBeenCalledWith(
        'TUTOR',
        'c1',
        expect.objectContaining({ reason: 'Back to org', version: 2 }),
      );
      expect(models.removeCoursePolicies).not.toHaveBeenCalled();
      expect(page.removeIds()).toBeNull();
      expect(page.selected()).toEqual(['c2']);
    });

    it('bulk removal calls removeCoursePolicies with courseIds, versions, reason and effectiveAt, and clears removed selection', async () => {
      models.policiesResource.mockReturnValueOnce(
        resource([{ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', version: 1 }]),
      );
      models.coursePoliciesResource.mockReturnValueOnce(
        resource([
          {
            courseId: 'c1',
            courseName: 'Algebra',
            function: 'TUTOR',
            mode: 'ORGANIZATION',
            version: 2,
            fallbackToOrganization: true,
            aiHoldHours: 72,
            updatedAt: null,
            pendingRemoval: false,
          },
          {
            courseId: 'c3',
            courseName: 'Databases',
            function: 'TUTOR',
            mode: 'OFF',
            version: 5,
            fallbackToOrganization: false,
            aiHoldHours: 72,
            updatedAt: null,
            pendingRemoval: false,
          },
        ]),
      );
      const { harness, page, root } = await settings();
      page.setSelected(['c1', 'c2', 'c3']);
      harness.detectChanges();

      page.onBulkAction('remove');
      harness.detectChanges();

      expect(page.removeIds()).toEqual(['c1', 'c3']);
      const modal = root.querySelector('generic-modal');
      expect(modal?.textContent).toContain('Remove 2 courses -> Docente');

      page.reason.set('Bulk restore');
      page.setRemovalChoice('scheduled');
      page.removalEffectiveAt.set('2027-05-10T14:30');
      page.confirmRemoval();
      harness.detectChanges();

      expect(models.removeCoursePolicies).toHaveBeenCalledWith(
        'TUTOR',
        expect.objectContaining({
          courseIds: ['c1', 'c3'],
          versions: { c1: 2, c3: 5 },
          reason: 'Bulk restore',
          effectiveAt: new Date('2027-05-10T14:30').toISOString(),
        }),
        expect.any(String),
      );
      expect(models.removeCoursePolicy).not.toHaveBeenCalled();
      expect(page.removeIds()).toBeNull();
      expect(page.selected()).toEqual(['c2']);
      expect(page.notice()).toBe('admin.llm.functionPage.removed');
    });

    it('enforces the 200-course selection limit on bulk removal', async () => {
      const { page } = await settings();
      page.openRemoval(Array.from({ length: 201 }, (_, index) => `x${index}`));
      expect(page.removeIds()).toBeNull();
      expect(page.error()).toContain('selectionLimit');
    });

    it('displays requestErrorText when bulk removal fails', async () => {
      models.coursePoliciesResource.mockReturnValueOnce(
        resource([
          {
            courseId: 'c1',
            courseName: 'Algebra',
            function: 'TUTOR',
            mode: 'TEACHER_KEY_ONLY',
            version: 2,
            fallbackToOrganization: true,
            aiHoldHours: 72,
            updatedAt: null,
            pendingRemoval: false,
          },
          {
            courseId: 'c3',
            courseName: 'Databases',
            function: 'TUTOR',
            mode: 'OFF',
            version: 4,
            fallbackToOrganization: false,
            aiHoldHours: 72,
            updatedAt: null,
            pendingRemoval: false,
          },
        ]),
      );
      models.removeCoursePolicies.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 409, error: { course_ids: ['c1'] } })),
      );
      const { harness, page, root } = await settings();
      page.openRemoval(['c1', 'c3']);
      page.reason.set('Try bulk remove');
      page.confirmRemoval();
      harness.detectChanges();

      expect(page.error()).toContain('errors.conflict');
      expect(page.removeIds()).toEqual(['c1', 'c3']);
      expect(
        root.querySelector('generic-modal generic-callout[tone="danger"]')?.textContent,
      ).toContain('errors.conflict');
    });

    it('reuses the removal idempotency key on retry and generates a new key when courseIds, versions, reason, or effectiveAt change', async () => {
      models.policiesResource.mockReturnValueOnce(
        resource([{ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', version: 1 }]),
      );
      const makeException = (
        courseId: string,
        courseName: string,
        version: number,
      ): {
        courseId: string;
        courseName: string;
        function: 'TUTOR';
        mode: 'ORGANIZATION';
        version: number;
        fallbackToOrganization: boolean;
        aiHoldHours: number;
        updatedAt: null;
        pendingRemoval: boolean;
      } => ({
        courseId,
        courseName,
        function: 'TUTOR',
        mode: 'ORGANIZATION',
        version,
        fallbackToOrganization: true,
        aiHoldHours: 72,
        updatedAt: null,
        pendingRemoval: false,
      });
      const exceptions = resource([
        makeException('c1', 'Algebra', 2),
        makeException('c2', 'Programming', 4),
        makeException('c3', 'Databases', 5),
      ]);
      models.coursePoliciesResource.mockReturnValueOnce(exceptions);
      const { page } = await settings();

      page.openRemoval(['c1', 'c2', 'c3']);
      page.reason.set('Bulk restore');
      page.setRemovalChoice('scheduled');
      page.removalEffectiveAt.set('2027-05-10T14:30');

      const fail = (): Observable<never> =>
        throwError(() => new HttpErrorResponse({ status: 500 }));
      models.removeCoursePolicies
        .mockReturnValueOnce(fail())
        .mockReturnValueOnce(fail())
        .mockReturnValueOnce(fail())
        .mockReturnValueOnce(fail())
        .mockReturnValueOnce(fail())
        .mockReturnValueOnce(of({ items: [] }));

      const keyAt = (index: number): string =>
        (models.removeCoursePolicies.mock.calls as unknown as [string, unknown, string][])[
          index
        ][2];

      page.confirmRemoval();
      page.confirmRemoval();
      const firstKey = keyAt(0);
      const retryKey = keyAt(1);
      expect(firstKey).toBeTruthy();
      expect(retryKey).toBe(firstKey);

      page.reason.set('Updated reason');
      page.confirmRemoval();
      const reasonChangedKey = keyAt(2);
      expect(reasonChangedKey).not.toBe(firstKey);

      page.removalEffectiveAt.set('2027-06-15T09:00');
      page.confirmRemoval();
      const effectiveAtChangedKey = keyAt(3);
      expect(effectiveAtChangedKey).not.toBe(reasonChangedKey);

      exceptions.value.set([
        makeException('c1', 'Algebra', 3),
        makeException('c2', 'Programming', 4),
        makeException('c3', 'Databases', 5),
      ]);
      page.confirmRemoval();
      const versionsChangedKey = keyAt(4);
      expect(versionsChangedKey).not.toBe(effectiveAtChangedKey);

      exceptions.value.set([
        makeException('c1', 'Algebra', 3),
        makeException('c3', 'Databases', 5),
      ]);
      page.confirmRemoval();
      const courseIdsChangedKey = keyAt(5);
      expect(courseIdsChangedKey).not.toBe(versionsChangedKey);
      expect(
        new Set([
          firstKey,
          reasonChangedKey,
          effectiveAtChangedKey,
          versionsChangedKey,
          courseIdsChangedKey,
        ]).size,
      ).toBe(5);
      expect(page.removeIds()).toBeNull();
    });

    it('resends the first removal body and key on a retry with "now", and a new key when inputs change', async () => {
      models.policiesResource.mockReturnValueOnce(
        resource([{ function: 'TUTOR', mode: 'TEACHER_KEY_ONLY', version: 1 }]),
      );
      const exception = (
        courseId: string,
        version: number,
      ): {
        courseId: string;
        courseName: string;
        function: string;
        mode: string;
        version: number;
        fallbackToOrganization: boolean;
        aiHoldHours: number;
        updatedAt: null;
        pendingRemoval: boolean;
      } => ({
        courseId,
        courseName: courseId,
        function: 'TUTOR',
        mode: 'ORGANIZATION',
        version,
        fallbackToOrganization: true,
        aiHoldHours: 72,
        updatedAt: null,
        pendingRemoval: false,
      });
      models.coursePoliciesResource.mockReturnValueOnce(
        resource([exception('c1', 2), exception('c3', 5)]),
      );
      const { page } = await settings();
      vi.useFakeTimers({ toFake: ['Date'] });
      try {
        vi.setSystemTime(new Date('2027-01-01T10:00:00Z'));
        page.openRemoval(['c1', 'c3']);
        page.reason.set('Bulk restore');
        page.setRemovalChoice('now');
        const fail = (): Observable<never> =>
          throwError(() => new HttpErrorResponse({ status: 500 }));
        models.removeCoursePolicies
          .mockReturnValueOnce(fail())
          .mockReturnValueOnce(fail())
          .mockReturnValueOnce(fail());
        const call = (index: number): [string, { effectiveAt?: string }, string] =>
          (
            models.removeCoursePolicies.mock.calls as unknown as [
              string,
              { effectiveAt?: string },
              string,
            ][]
          )[index];

        page.confirmRemoval();
        vi.setSystemTime(new Date('2027-01-01T10:05:00Z'));
        page.confirmRemoval();
        expect(call(0)[1].effectiveAt).toBe('2027-01-01T10:00:00.000Z');
        expect(call(1)[1]).toEqual(call(0)[1]);
        expect(call(1)[2]).toBe(call(0)[2]);

        page.reason.set('Other reason');
        page.confirmRemoval();
        expect(call(2)[2]).not.toBe(call(0)[2]);
        expect(call(2)[1].effectiveAt).toBe('2027-01-01T10:05:00.000Z');
      } finally {
        vi.useRealTimers();
      }
    });

    it('moves back to the last existing page when the courses shrink', async () => {
      const original = catalog.entries();
      const courses = Array.from({ length: 11 }, (_, index) => ({
        id: `k${index}`,
        name: `Course ${index}`,
        status: 'ACTIVE',
        startDate: '2026-03-01',
        endDate: '2026-12-01',
      }));
      catalog.entries.set(courses);
      try {
        const { harness, page } = await settings();
        page.setPage(1);
        harness.detectChanges();
        expect(page.courseRows()).toHaveLength(1);

        catalog.entries.set(courses.slice(0, 10));
        harness.detectChanges();
        await harness.fixture.whenStable();
        expect(page.courseRows()).toHaveLength(10);
        expect(page.page()).toBe(0);
      } finally {
        catalog.entries.set(original);
      }
    });

    it('closes the removal modal, reloads exceptions, and shows errors.noTargets when no target course remains', async () => {
      const exceptions = resource([
        {
          courseId: 'c1',
          courseName: 'Algebra',
          function: 'TUTOR',
          mode: 'TEACHER_KEY_ONLY',
          version: 2,
          fallbackToOrganization: true,
          aiHoldHours: 72,
          updatedAt: null,
          pendingRemoval: false,
        },
      ]);
      models.coursePoliciesResource.mockReturnValueOnce(exceptions);
      const { harness, page, root } = await settings();

      page.openRemoval(['c1']);
      harness.detectChanges();
      expect(root.querySelector('generic-modal')).toBeTruthy();

      exceptions.value.set([]);
      harness.detectChanges();
      page.confirmRemoval();
      harness.detectChanges();

      expect(page.removeIds()).toBeNull();
      expect(root.querySelector('generic-modal')).toBeNull();
      expect(exceptions.reload).toHaveBeenCalledTimes(1);
      expect(models.removeCoursePolicy).not.toHaveBeenCalled();
      expect(models.removeCoursePolicies).not.toHaveBeenCalled();
      expect(page.error()).toBe('That course no longer has a customization. List refreshed.');
      expect(page.error()).not.toContain('reasonRequired');
      expect(
        root.querySelector('#course-exceptions generic-callout[tone="danger"]')?.textContent,
      ).toContain('That course no longer has a customization. List refreshed.');
    });

    it('disables Aplicar with hint on open for an existing exception, and enables it on open for a course without exception or bulk', async () => {
      const { harness, page, root } = await settings();
      const applyBtn = (): HTMLButtonElement =>
        Array.from(root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button')).find(
          btn => btn.textContent?.trim() === 'admin.llm.functionPage.applyConfirm',
        )!;
      const hint = (): HTMLElement | null => root.querySelector('#apply-no-changes-hint');

      // 1. Course with an exception (c1: TEACHER_KEY_ONLY)
      page.openApply(['c1']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(applyBtn().disabled).toBe(true);
      expect(hint()?.textContent?.trim()).toBe('admin.llm.functionPage.customizeDrawer.noChanges');
      expect(applyBtn().getAttribute('aria-describedby')).toBe('apply-no-changes-hint');

      const exceptionEditor = editorOf(page);
      exceptionEditor.onEffective('now');
      exceptionEditor.reason.set('Just a reason');
      harness.detectChanges();
      expect(applyBtn().disabled).toBe(true);

      exceptionEditor.onFallback(false);
      harness.detectChanges();
      expect(applyBtn().disabled).toBe(false);
      expect(hint()).toBeNull();
      expect(applyBtn().getAttribute('aria-describedby')).toBeNull();
      page.closeApply();
      harness.detectChanges();

      // 2. Course without an exception (c2: creating the exception is itself a change)
      page.openApply(['c2']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      const plainEditor = editorOf(page);
      expect(plainEditor.baseline()).toEqual(page.policyOfFunction());
      expect(applyBtn().disabled).toBe(false);
      expect(hint()).toBeNull();
      expect(applyBtn().getAttribute('aria-describedby')).toBeNull();
      page.closeApply();
      harness.detectChanges();

      // 3. Bulk selection (c2, c3: creating exceptions is itself a change)
      page.openApply(['c2', 'c3']);
      harness.detectChanges();
      await harness.fixture.whenStable();
      harness.detectChanges();
      const bulkEditor = editorOf(page);
      expect(bulkEditor.baseline()).toEqual(page.policyOfFunction());
      expect(applyBtn().disabled).toBe(false);
      expect(hint()).toBeNull();
      expect(applyBtn().getAttribute('aria-describedby')).toBeNull();
    });
  });
});

describe('LlmFunctionPageComponent with real model panel', () => {
  const createProviders = (): void => {
    const catalog = {
      ensureLoaded: vi.fn(),
      reload: vi.fn(),
      explainFailuresWhileOnDisplay: vi.fn(),
      state: signal('ready'),
      entries: signal([
        {
          id: 'c1',
          name: 'Algebra',
          subject: 'Matemática',
          status: 'ACTIVE',
          startDate: '2026-03-01',
          endDate: '2026-12-01',
        } as never,
      ]),
    };
    const models = {
      policiesResource: vi.fn(() =>
        fakeHttpResource([{ function: 'TUTOR', mode: 'ORGANIZATION', version: 1 }]),
      ),
      coursePoliciesResource: vi.fn(() => fakeHttpResource([])),
      policyHistoryResource: vi.fn(() => fakeHttpResource([])),
      tutorResource: vi.fn(() =>
        fakeHttpResource({
          principalModelDeploymentId: 'd1',
          backups: [{ modelDeploymentId: 'd3', priority: 1 }],
        }),
      ),
      chainResource: vi.fn(() => fakeHttpResource(undefined)),
      singleResource: vi.fn(() => fakeHttpResource({ modelDeploymentId: 'd1' })),
      chatModerationChainResource: vi.fn(() => fakeHttpResource(undefined)),
      activeEvaluatorResource: vi.fn(() => fakeHttpResource(null)),
      evaluatorCandidateResource: vi.fn(() => fakeHttpResource(null)),
      evaluatorPlacesResource: vi.fn(() => fakeHttpResource([])),
      overridesResource: vi.fn(() => fakeHttpResource([])),
      courseAssignmentsResource: vi.fn(() => fakeHttpResource([])),
      courseDeploymentsResource: vi.fn(() => fakeHttpResource([])),
      listEvaluatorCandidates: vi.fn(() => of([])),
      createEvaluatorCandidate: vi.fn(() => of({ id: 'd10', candidateSlot: 1 })),
      dropEvaluatorCandidate: vi.fn(() => of(undefined)),
      saveTutor: vi.fn(() => of({})),
      saveChain: vi.fn(() => of({})),
      saveSingle: vi.fn(() => of({})),
      saveForCourse: vi.fn(() => of({})),
      resetForCourse: vi.fn(() => of({})),
      removeAgentModel: vi.fn(() => of(undefined)),
      policyImpact: vi.fn(() =>
        of({ function: 'TUTOR', mode: 'ORGANIZATION', coursesAffected: 1 }),
      ),
      coursePolicyImpact: vi.fn(() =>
        of({
          function: 'TUTOR',
          mode: 'OFF',
          coursesAffected: 1,
          teacherKeysAffected: 0,
        }),
      ),
    };
    const providers = {
      cardsResource: vi.fn(() => fakeHttpResource([GROQ_CARD, ANTHROPIC_CARD])),
      testExisting: vi.fn(() => of({ latencyMs: 50, models: [] })),
      registerModel: vi.fn(() => of({ id: 'd9', modelId: 'x', kind: 'chat' })),
    };
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        provideRouter([
          { path: 'admin/llm/models', component: FunctionsPageStub },
          { path: 'admin/llm/models/:function', component: LlmFunctionPageComponent },
        ]),
        { provide: AdminCourseCatalogService, useValue: catalog },
        { provide: FunctionModelsService, useValue: models },
        { provide: LlmProvidersService, useValue: providers },
        {
          provide: PracticalGraderModelsService,
          useValue: { resource: vi.fn(() => fakeHttpResource([])), save: vi.fn(() => of([])) },
        },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
        { provide: LoggerService, useValue: { warn: vi.fn(), error: vi.fn() } },
        { provide: AuthService, useValue: { currentUser: signal({ id: 'me' }) } },
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    });
    TestBed.overrideComponent(LlmFunctionPageComponent, {
      remove: { providers: [UserLookupService] },
      add: {
        providers: [
          {
            provide: UserLookupService,
            useValue: {
              users: signal(new Map()),
              unknown: signal(new Set()),
              failed: signal(new Set()),
              pending: signal(false),
              request: vi.fn(),
              retryFailed: vi.fn(),
            },
          },
        ],
      },
    });
  };

  beforeEach(() => {
    createProviders();
  });

  it('TUTOR renders the summary and the drawer, AGENT renders the inline editor', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor');
    harness.detectChanges();
    const root = harness.routeNativeElement!;

    const editButton = root.querySelector<HTMLButtonElement>('.summary-edit-btn button');
    expect(editButton?.textContent?.trim()).toBe('Editar modelos');
    expect(root.querySelector('.summary-backups')?.textContent).toContain('claude-haiku-5-5');
    expect(root.querySelector('.inline-slots')).toBeNull();

    editButton?.click();
    harness.detectChanges();
    const card = harness.routeDebugElement!.query(By.directive(LlmFunctionCardComponent))
      .componentInstance as LlmFunctionCardComponent;
    expect(card.drawerOpen()).toBe(true);
    expect(root.querySelector('generic-drawer')).toBeTruthy();

    card.closeDrawer();
    harness.detectChanges();

    await harness.navigateByUrl('/admin/llm/models/agent');
    harness.detectChanges();

    expect(root.querySelector('.summary-edit-btn')).toBeNull();
    expect(
      root.querySelector('app-llm-function-card .model-field generic-select.model-select'),
    ).toBeTruthy();
    expect(root.querySelector('generic-drawer')).toBeNull();
  });

  it('Aplicar in the models drawer saves the model with no save bar, and the notice shows on success', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor');
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    const page = harness.routeDebugElement!.componentInstance as LlmFunctionPageComponent;
    expect(root.querySelector('.save-bar')).toBeNull();

    root.querySelector<HTMLButtonElement>('.summary-edit-btn button')!.click();
    harness.detectChanges();

    const principalSelect = harness
      .routeDebugElement!.queryAll(By.directive(GenericSelect))
      .find(de => (de.nativeElement as HTMLElement).closest('generic-drawer') !== null)!
      .componentInstance as GenericSelect;
    principalSelect.value.set('p1|meta-llama/llama-guard-4-12b');
    harness.detectChanges();

    const applyButton = Array.from(
      root.querySelectorAll<HTMLButtonElement>('generic-drawer [footer] button'),
    ).find(button => button.textContent?.trim() === 'Aplicar');
    expect(applyButton?.disabled).toBe(false);
    applyButton!.click();
    harness.detectChanges();

    expect(TestBed.inject(FunctionModelsService).saveTutor).toHaveBeenCalledTimes(1);
    expect(root.querySelector('.save-bar')).toBeNull();

    page.onModelSaved(true);
    harness.detectChanges();
    expect(page.notice()).toContain('Se guardaron los cambios.');
    expect(root.querySelector('.save-bar')).toBeNull();
  });

  it('renders the Spanish impact summary and notice rule in the customize drawer without a disclosure', async () => {
    const harness = await RouterTestingHarness.create('/admin/llm/models/tutor');
    harness.detectChanges();
    const page = harness.routeDebugElement!.componentInstance as LlmFunctionPageComponent;

    page.openApply(['c1']);
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const editor = editorOf(page);
    editor.onMode('OFF');
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();

    const { element: callout, tone } = drawerImpactCallout(harness);
    expect(tone).toBe('warning');
    expect(callout.querySelector('.impact-summary')?.textContent?.trim()).toBe(
      '1 curso afectado · 0 keys de docentes · Avisos: ningún docente',
    );
    expect(callout.querySelector('.impact-note')?.textContent?.trim()).toBe(
      'Solo se avisa a los docentes que activaron su key en el curso y la función.',
    );
    expect(callout.querySelector('generic-disclosure')).toBeNull();
  });
});
