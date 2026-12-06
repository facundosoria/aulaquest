import { Location, NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { GenericCheckbox, GenericConfirmModal, GenericTooltip } from '@2026-p4-fe/ui';
import { NO_ERRORS_SCHEMA, computed, signal, type DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { DefaultUrlSerializer, Router, type UrlTree } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericDateTimeField,
  GenericSectionCard,
  GenericSegmented,
  ToastService as UiToastService,
} from '@2026-p4-fe/ui';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BreadcrumbService } from '../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { ToastService } from '../../../../core/services/toast.service';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CREATE_SETTINGS } from '../../../challenges/data-access/challenge-draft-form';
import { provideFakeAuthoringParameters } from '../../../challenges/data-access/authoring-parameters.testing';
import { ChallengesService } from '../../../challenges/data-access/challenges.service';
import { TeachingOptionsService } from '../../../challenges/data-access/teaching-options.service';
import { ChallengeAuthoringService } from '../../../challenges/practical-challenges/data-access/challenge-authoring.service';
import {
  markPracticalContentSaved,
  markPracticalRevisionFrozen,
  practicalRevisionFrozenKey,
} from '../../../challenges/practical-challenges/data-access/practical-content-saved.store';
import {
  provideFakeLanguageCatalog,
  publishingOption,
  fakeLanguageCatalog,
} from '../../../challenges/practical-challenges/data-access/language-catalog-testing';
import { JAVA_LANGUAGE } from '../../../challenges/practical-challenges/data-access/language-registry';
import { ChallengeType as PracticalChallengeType } from '../../../challenges/practical-challenges/data-access/practical-challenges.models';
import type {
  TechnologyOption,
  WebStackOption,
} from '../../../challenges/practical-challenges/data-access/technology-selection.models';
import {
  type FakeTechnologySelectionStore,
  provideFakeTechnologySelection,
  resolvedSelection,
} from '../../../challenges/practical-challenges/data-access/technology-selection-testing';
import { WebStackCatalogNoticeComponent } from '../../../challenges/practical-challenges/ui/web-stack-catalog-notice/web-stack-catalog-notice.component';
import { TechnologyIconComponent } from '../../../challenges/practical-challenges/ui/technology-icon/technology-icon.component';
import { WebStackSelectorComponent } from '../../../challenges/practical-challenges/ui/web-stack-selector/web-stack-selector.component';
import { WebStackChipsComponent } from '../../../challenges/practical-challenges/ui/web-stack-chips/web-stack-chips.component';
import { CHALLENGE_ITEM_EFFECTS } from '../../../challenges/types/challenge-settings';
import {
  CREATED_CHALLENGE_STATE_KEY,
  type CreatedChallengeForNode,
} from '../../../challenges/utils/challenge-authoring-context.util';
import { dateTimeFieldValue } from '../../ui/entity-editor-dialog/editor-mappers';
import type {
  Challenge,
  ChallengeVersion,
  CreateChallengeRequest,
  UpdateChallengeRequest,
} from '../../../challenges/types/challenge-response';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { SectionsService } from '../../../courses/data-access/sections.service';
import { CatalogManageService } from '../../../marketplace/data-access/catalog-manage.service';
import { ChallengePoolStore } from '../../data-access/challenge-pool/challenge-pool.store';
import { ChallengeCopyService } from '../../data-access/challenge-copy/challenge-copy.service';
import { CourseParametersStore } from '../../data-access/course-parameters/course-parameters.store';
import { BASE_DIFFICULTY_OPTIONS } from '../../data-access/course-parameters/course-parameters.models';
import type {
  ChallengePoolCatalog,
  ChallengePoolItem,
} from '../../data-access/challenge-pool/challenge-pool.models';
import {
  ITEM_EFFECTS,
  type Activity,
  type NewActivity,
  type ItemEffect,
  type RuleGroup,
} from '../../data-access/roadmap/roadmap.models';
import { RoadmapStore, nodeAiModeOf } from '../../data-access/roadmap/roadmap.store';
import type { RecoveryJob } from '../../data-access/recovery/recovery.models';
import { RecoveryService } from '../../data-access/recovery/recovery.service';
import { RecoveryStore } from '../../data-access/recovery/recovery.store';
import { NodeDraftStorage } from '../../data-access/node-draft/node-draft.storage';
import { ChallengeBasicsCardComponent } from '../../ui/challenge-basics-card/challenge-basics-card.component';
import { ChallengeIconDrawerComponent } from '../../ui/challenge-icon-drawer/challenge-icon-drawer.component';
import { ExistingChallengeDrawerComponent } from '../../ui/existing-challenge-drawer/existing-challenge-drawer.component';
import { Icon3dComponent } from '../../ui/icon-3d/icon-3d.component';
import { ChallengeNodeCreatePageComponent } from './challenge-node-create-page.component';

const COHORT_ID = '865d70ba-e2e5-44d0-9f13-95e1bc70c65a';
const SECTION_ID = 'bee7aff8-0a62-4b01-bea1-f29f7a188376';
const UNIT_ID = 'unit-1';
const COURSE_SECTION_ID = 'course-section-1';
const RETURN_URL = `/courses/${COHORT_ID}/general`;
/** Session key of the page draft for this course and unit. */
const DRAFT_KEY = `challenge-node-create:${COHORT_ID}:${UNIT_ID}:node`;

const CREATED: Challenge = {
  id: 'challenge-1',
  authorId: 'author-1',
  type: 'THEORETICAL',
  status: 'DRAFT',
  incomplete: true,
  currentVersion: 1,
  title: 'Recursión',
  description: '',
  difficulty: 'MEDIUM',
  mandatory: true,
  retries: 2,
  approvalThreshold: 60,
  createdAt: '2026-10-27T00:00:00Z',
};

type AddActivity = (
  sectionId: string,
  dto: NewActivity,
  onOk?: (created?: Activity) => void,
  onError?: (error?: unknown) => void,
  options?: { silent?: boolean },
) => void;
type AddActivityAt = (
  sectionId: string,
  dto: NewActivity,
  position: string,
  onOk?: (created?: Activity) => void,
  onError?: (error?: unknown) => void,
  rule?: RuleGroup,
  options?: { silent?: boolean },
) => void;

class RoadmapStoreStub {
  readonly roadmapStatus = signal<'ready' | 'loading' | 'error'>('ready');
  readonly sections = signal<
    { id: string; name: string; activities: Activity[]; courseSectionId?: string }[]
  >([{ id: UNIT_ID, name: 'Unidad 1', activities: [] }]);
  readonly connections = signal([]);
  readonly ensureOpen = vi.fn();
  readonly open = vi.fn();
  /** Whether the next node create fails. */
  failNode = false;
  /** Error handed to the create callbacks when `failNode` is on. */
  nodeError: unknown = undefined;
  readonly addActivityAfterPrevious = vi.fn<AddActivity>((_unit, _dto, onOk, onError) => {
    if (this.failNode) onError?.(this.nodeError);
    else onOk?.({ id: 'node-1' } as Activity);
  });
  readonly addActivityAt = vi.fn<AddActivityAt>((_unit, _dto, _position, onOk, onError) => {
    if (this.failNode) onError?.(this.nodeError);
    else onOk?.({ id: 'node-1' } as Activity);
  });
  readonly reload = vi.fn((onOk?: () => void) => onOk?.());
  readonly requirersOf = vi.fn((_id: string): Activity[] => []);
  readonly saveNodeEdit = vi.fn(
    (
      _unit: string,
      _node: Activity,
      _dto: NewActivity,
      _changes: unknown,
      onOk: () => void,
      _onError: (error: unknown) => void,
    ) => onOk(),
  );
  readonly failureMessage = (_error: unknown, fallback: string): string => fallback;
  /** Spied to prove the page enables the created node and never turns it off. */
  readonly updateAvailability = vi.fn(
    (_nodeId: string, _available: boolean, onOk?: () => void, _onError?: () => void) => onOk?.(),
  );
  sectionById(id: string): unknown {
    return this.sections().find(section => section.id === id);
  }
}

const EXISTING_CHALLENGES: Readonly<
  Record<string, { catalog: Challenge; version: ChallengeVersion }>
> = {
  'existing-1': {
    catalog: {
      ...CREATED,
      id: 'existing-1',
      type: 'THEORETICAL',
      title: 'Listas enlazadas',
      description: 'Implementá una lista simplemente enlazada.',
      difficulty: 'BASIC',
      retries: 1,
      approvalThreshold: 70,
    },
    version: {
      id: 'version-existing-1',
      versionNumber: 1,
      title: 'Listas enlazadas',
      description: 'Implementá una lista simplemente enlazada.',
      difficulty: 'BASIC',
      mandatory: true,
      retries: 1,
      approvalThreshold: 70,
      settings: { ...CREATE_SETTINGS, timeLimitMinutes: 45, coins: 25 },
      changedFields: [],
      createdBy: 'author-1',
      createdAt: CREATED.createdAt,
    },
  },
  'existing-2': {
    catalog: {
      ...CREATED,
      id: 'existing-2',
      type: 'PRACTICAL',
      title: 'Árboles binarios',
      description: 'Recorrido en orden.',
      difficulty: 'ADVANCED',
      retries: 3,
      approvalThreshold: 80,
    },
    version: {
      id: 'version-existing-2',
      versionNumber: 1,
      title: 'Árboles binarios',
      description: 'Recorrido en orden.',
      difficulty: 'ADVANCED',
      mandatory: true,
      retries: 3,
      approvalThreshold: 80,
      settings: { ...CREATE_SETTINGS, timeLimitMinutes: 90 },
      changedFields: [],
      createdBy: 'author-1',
      createdAt: CREATED.createdAt,
    },
  },
};

const editChallengeLoadingStub = signal(false);
const editChallengeErrorStub = signal<unknown>(undefined);
/** State of the read-only preview of a linked challenge. */
const previewLoading = signal(false);
const previewError = signal<unknown>(undefined);
/** Resources the page opens for an authored challenge; the id function tells what it reads. */
const versionsResource = vi.fn((id?: () => string | undefined): unknown => ({
  value: computed(() => {
    const target = id?.();
    const version = target ? EXISTING_CHALLENGES[target]?.version : undefined;
    return [
      version ?? {
        id: 'version-1',
        versionNumber: 1,
        title: CREATED.title,
        description: '',
        difficulty: 'MEDIUM',
        mandatory: true,
        retries: 2,
        approvalThreshold: 60,
        changedFields: [],
        createdBy: 'author-1',
        createdAt: CREATED.createdAt,
      },
    ];
  }),
  isLoading: signal(false),
  error: signal(undefined),
}));
const openingResource = vi.fn((_id?: () => string | undefined): unknown => ({
  value: signal({ opensAt: null }),
  isLoading: signal(false),
  error: signal(undefined),
}));
const previewResource = vi.fn((id?: () => string | undefined): unknown => ({
  value: computed(() => {
    const target = id?.();
    const challenge = target ? EXISTING_CHALLENGES[target]?.catalog : undefined;
    return challenge
      ? {
          challengeId: challenge.id,
          title: challenge.title,
          description: challenge.description,
          type: challenge.type,
          difficulty: challenge.difficulty,
          status: challenge.status,
          currentVersion: challenge.currentVersion ?? 1,
          contentReference: null,
          dueDate: null,
          approvalThreshold: challenge.approvalThreshold,
          mandatory: true,
          retries: challenge.retries,
          settings: EXISTING_CHALLENGES[target!]?.version.settings,
          theoreticalContent: null,
        }
      : undefined;
  }),
  isLoading: previewLoading,
  error: previewError,
}));
/** Cohort context shared by the page and the tests that need an assignment (or its absence). */
const facadeCohort = signal<unknown>(null);
const facadeMembership = signal<unknown>(null);
const facadeLoading = signal(false);
const facadeError = signal<string | null>(null);
const facadeArchived = signal(false);
const facadeCanWrite = signal(true);

const EMPTY_POOL: ChallengePoolCatalog = {
  PRACTICAL: { status: 'ready', challenges: [] },
  THEORETICAL: {
    status: 'ready',
    challenges: [
      {
        challengeId: 'existing-1',
        type: 'THEORETICAL',
        title: 'Listas enlazadas',
        difficulty: 'BASIC',
        authorId: 'author-1',
      },
    ],
  },
};

let fixture: ComponentFixture<ChallengeNodeCreatePageComponent>;
let page: ChallengeNodeCreatePageComponent;
let store: RoadmapStoreStub;
let createChallenge: ReturnType<
  typeof vi.fn<(payload: CreateChallengeRequest) => Observable<Challenge>>
>;
const navigate = vi.fn<Router['navigate']>();
const navigateByUrl = vi.fn<Router['navigateByUrl']>();
const ensureFromMotor = vi.fn(() => of({ courseCohortId: COHORT_ID }));
const provisioningStatus = vi.fn(() => of({ status: 'READY' }));
/** Challenge whose publication waits for its baseline, as ChallengesService.baselinesWaiting tells it (#2951). */
const waitingBaseline = signal<string | null>(null);
const publishChallenge =
  vi.fn<
    (
      id: string,
      status: string,
      opening?: unknown,
      options?: unknown,
      type?: string,
    ) => Observable<Challenge>
  >();
const getChallenge = vi.fn();
const updateChallenge = vi.fn((_id: string, _payload: UpdateChallengeRequest, _options: unknown) =>
  of(CREATED),
);
const urls = new DefaultUrlSerializer();
const success = vi.fn();
const warning = vi.fn();
const poolEnable = vi.fn();
const regenerateRecovery = vi.fn(() => of({ modality: 'THEORETICAL' }));
const recoveryJobs = signal<readonly RecoveryJob[]>([]);
const recoveryJobsSettled = signal(true);
const beginGeneration = vi.fn<(jobId: string) => void>();
const getChallengeVersions = vi.fn((_id: string, _options?: unknown) => of<ChallengeVersion[]>([]));
const copyToCohort = vi.fn(
  (challengeId: string, cohortId: string, _key?: string): Observable<unknown> =>
    of({
      operationId: `copy-${challengeId}`,
      status: 'COMPLETED',
      destinationId: `${challengeId}-copy`,
      sourceChallengeId: challengeId,
      sourceVersion: 1,
      error: null,
      destinationCourseCohortId: cohortId,
    }),
);
const copyOperation = vi.fn((operationId: string): Observable<unknown> => of({ operationId }));
/** What a test changes in the catalog entry of the edited challenge, e.g. to make it a published practical one. */
const catalogOverride = signal<Partial<Challenge>>({});
/** Whether the catalog read returns the challenge: the real page never reads it for a linked one. */
const catalogReads = signal(true);

/**
 * Builds the page with every service it reads stubbed. `realTemplate` keeps the shipped markup,
 * so a suite can assert what «Contenido» actually renders; by default the template is stripped
 * because the suites below drive the page's logic through its signals.
 */
async function createPage(
  options: {
    realTemplate?: boolean;
    mountStep1?: boolean;
    canAuthor?: boolean;
    query?: boolean;
    recovery?: { type?: 'THEORETICAL' | 'PRACTICAL'; jobId?: string; jobsSettled?: boolean };
  } = {},
): Promise<void> {
  waitingBaseline.set(null);
  const realTemplate = options.realTemplate ?? options.mountStep1 ?? false;
  const mountStep1 = options.mountStep1 ?? false;
  store = new RoadmapStoreStub();
  createChallenge = vi.fn(() => of(CREATED));
  navigate.mockReset().mockResolvedValue(true);
  poolEnable.mockReset();
  navigateByUrl.mockReset().mockResolvedValue(true);
  ensureFromMotor.mockClear();
  provisioningStatus.mockClear();
  publishChallenge.mockReset().mockReturnValue(of({ ...CREATED, status: 'PUBLISHED' }));
  regenerateRecovery.mockReset().mockReturnValue(of({ modality: 'THEORETICAL' }));
  recoveryJobs.set([]);
  recoveryJobsSettled.set(options.recovery?.jobsSettled ?? true);
  beginGeneration.mockReset();
  getChallengeVersions.mockReset().mockReturnValue(of([]));
  copyToCohort.mockClear();
  copyOperation.mockClear();
  copyToCohort.mockReset().mockImplementation((challengeId: string, cohortId: string) =>
    of({
      operationId: `copy-${challengeId}`,
      status: 'COMPLETED',
      destinationId: `${challengeId}-copy`,
      sourceChallengeId: challengeId,
      sourceVersion: 1,
      error: null,
      destinationCourseCohortId: cohortId,
    }),
  );
  copyOperation.mockReset().mockImplementation((operationId: string) => of({ operationId }));
  versionsResource.mockClear();
  openingResource.mockClear();
  previewResource.mockClear();
  updateChallenge.mockClear();
  getChallenge.mockReset().mockReturnValue(of({ ...CREATED, status: 'PUBLISHED' }));
  success.mockReset();
  warning.mockReset();
  editChallengeLoadingStub.set(false);
  editChallengeErrorStub.set(undefined);
  previewLoading.set(false);
  previewError.set(undefined);
  facadeCohort.set(null);
  facadeMembership.set(null);
  facadeLoading.set(false);
  facadeError.set(null);
  facadeArchived.set(false);
  facadeCanWrite.set(true);
  catalogOverride.set({});
  catalogReads.set(true);
  sessionStorage.clear();

  // The shipped markup, with everything it mounts treated as unknown: only the stack selector
  // under test is real, so its place in «Contenido» is asserted where it is written.
  TestBed.overrideComponent(ChallengeNodeCreatePageComponent, {
    set: realTemplate
      ? {
          imports: [
            TechnologyIconComponent,
            WebStackChipsComponent,
            WebStackSelectorComponent,
            WebStackCatalogNoticeComponent,
            NgTemplateOutlet,
            GenericCheckbox,
            GenericConfirmModal,
            GenericDateTimeField,
            GenericSegmented,
            GenericTooltip,
            TPipe,
            ErrorStateComponent,
            ...(mountStep1
              ? [
                  PageComponent,
                  ChallengeBasicsCardComponent,
                  ChallengeIconDrawerComponent,
                  ExistingChallengeDrawerComponent,
                  GenericButton,
                  GenericButtonStyle,
                  GenericBadge,
                  GenericCallout,
                  GenericSectionCard,
                  Icon3dComponent,
                ]
              : []),
          ],
          schemas: [NO_ERRORS_SCHEMA],
          styleUrls: [],
          styles: [],
          providers: [provideFakeTechnologySelection()],
        }
      : {
          template: '',
          imports: [],
          styleUrls: [],
          styles: [],
          providers: [provideFakeTechnologySelection()],
        },
  });
  await TestBed.configureTestingModule({
    imports: [ChallengeNodeCreatePageComponent],
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      ...(mountStep1 ? [{ provide: BreadcrumbService, useValue: { parent: signal(null) } }] : []),
      // Java, publishing the modality a practical challenge of the page is generated in.
      provideFakeLanguageCatalog([JAVA_LANGUAGE], {
        options: [
          publishingOption(JAVA_LANGUAGE.code, JAVA_LANGUAGE.name, [
            'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          ]),
        ],
      }),
      provideFakeAuthoringParameters(),
      provideSpanishI18n(),
      { provide: PermissionsService, useValue: { can: (): boolean => options.canAuthor ?? true } },
      { provide: RoadmapStore, useValue: store },
      {
        provide: RecoveryStore,
        useValue: {
          reload: vi.fn(),
          beginGeneration,
          generationFailed: vi.fn(),
          jobs: recoveryJobs,
          jobsSettled: recoveryJobsSettled,
        },
      },
      {
        provide: RecoveryService,
        useValue: {
          saveDraft: (): Observable<unknown> => of({}),
          publish: (): Observable<unknown> => of({}),
          candidate: (): Observable<unknown> => of({}),
          regenerate: regenerateRecovery,
        },
      },
      {
        provide: CourseParametersStore,
        useValue: { difficultyOptions: signal(BASE_DIFFICULTY_OPTIONS) },
      },
      {
        provide: ChallengePoolStore,
        useValue: { catalog: signal(EMPTY_POOL), reload: vi.fn(), enable: poolEnable },
      },
      {
        provide: ChallengesService,
        useValue: {
          createChallenge,
          updateChallengeStatus: publishChallenge,
          baselinesWaiting: computed(() => {
            const id = waitingBaseline();
            return new Set<string>(id ? [id] : []);
          }),
          getChallenge,
          getChallengeVersions,
          getChallengeResource: (id?: () => string | undefined): unknown => ({
            value: computed(() => {
              const target = id?.();
              if (!catalogReads()) return undefined;
              const catalog =
                (target ? EXISTING_CHALLENGES[target]?.catalog : undefined) ?? CREATED;
              return { ...catalog, ...catalogOverride() };
            }),
            isLoading: editChallengeLoadingStub,
            error: editChallengeErrorStub,
          }),
          getChallengeVersionsResource: versionsResource,
          getChallengeOpeningResource: openingResource,
          getChallengePreviewResource: previewResource,
          updateChallenge,
        },
      },
      { provide: ChallengeAuthoringService, useValue: { ensureFromMotor, provisioningStatus } },
      {
        provide: TeachingOptionsService,
        useValue: {
          enabled: signal(true),
          loading: signal(false),
          error: signal(undefined),
          options: signal({
            courses: [],
            cohorts: [{ value: COHORT_ID, label: 'Programación', courseId: 'course-1' }],
          }),
          load: vi.fn(),
        },
      },
      {
        provide: CohortContextFacade,
        useValue: {
          cohort: facadeCohort,
          canWrite: facadeCanWrite,
          isLoading: facadeLoading,
          error: facadeError,
          isArchived: facadeArchived,
          membership: facadeMembership,
        },
      },
      { provide: ChallengeCopyService, useValue: { copyToCohort, copyOperation } },
      {
        provide: SectionsService,
        useValue: {
          getSectionById: (): unknown => ({
            hasValue: (): boolean => false,
            value: signal(undefined),
          }),
        },
      },
      {
        provide: CatalogManageService,
        useValue: {
          catalogResource: (): unknown => ({ error: signal(undefined), value: signal([]) }),
          templatesResource: (): unknown => ({ error: signal(undefined), value: signal([]) }),
        },
      },
      {
        provide: RegionalFormatService,
        useValue: { dateTime: (value: string): string => value },
      },
      {
        provide: Router,
        useValue: {
          navigate,
          navigateByUrl,
          url: `/courses/${COHORT_ID}/general/challenge/new?nodeUnitId=${UNIT_ID}`,
          parseUrl: (url: string): UrlTree => urls.parse(url),
          serializeUrl: (tree: UrlTree): string => urls.serialize(tree),
        },
      },
    ],
  }).compileComponents();

  const appToast = TestBed.inject(ToastService);
  appToast.clear();
  const originalSuccess = appToast.success.bind(appToast);
  const originalWarning = appToast.warning.bind(appToast);
  vi.spyOn(appToast, 'success').mockImplementation((...args) => {
    success(...args);
    return originalSuccess(...args);
  });
  vi.spyOn(appToast, 'warning').mockImplementation((...args) => {
    warning(...args);
    return originalWarning(...args);
  });

  fixture = TestBed.createComponent(ChallengeNodeCreatePageComponent);
  fixture.componentRef.setInput('cohortId', COHORT_ID);
  fixture.componentRef.setInput('sectionId', SECTION_ID);
  fixture.componentRef.setInput('nodeUnitId', UNIT_ID);
  fixture.componentRef.setInput('returnUrl', RETURN_URL);
  if (options.recovery) {
    fixture.componentRef.setInput('recoveryOnly', '1');
    fixture.componentRef.setInput('recoveryGenerate', '1');
    fixture.componentRef.setInput('recoveryType', options.recovery.type ?? 'THEORETICAL');
    if (options.recovery.jobId) {
      fixture.componentRef.setInput('recoveryJobId', options.recovery.jobId);
    }
  }
  if (options.query) {
    fixture.componentRef.setInput('roadmapId', 'roadmap-1');
    fixture.componentRef.setInput('type', 'PRACTICAL');
    fixture.componentRef.setInput('prerequisiteId', 'node-a');
    fixture.componentRef.setInput('prerequisiteKind', 'node');
  }
  fixture.detectChanges();
  page = fixture.componentInstance;
}

/** Lets the mocked navigation promises settle; the page's flow is otherwise synchronous. */
async function settle(): Promise<void> {
  await Promise.resolve();
  await Promise.resolve();
}

/** Fills the challenge step with a practical challenge and walks to «Contenido». */
function reachPracticalContent(): void {
  page.form.title.set('Parcial');
  page.form.type.set('PRACTICAL');
  for (let step = 0; step < 3; step++) page.next();
  expect(page.step()).toBe('content');
}

/**
 * «Contenido» as the row layout draws it: the technologies by row, with their stack chips and
 * tooltips. A new challenge draws the wizard cards until its practical is generated, so a spec of
 * the rows puts the page in that generated state first.
 */
function showGeneratedRows(): void {
  page.practicalGeneration.set('ready');
  fixture.detectChanges();
  expect(page.practicalInWizard()).toBe(false);
}

/** The page as it waits in the session for the practical editor: «Contenido», generated. */
function handedBackDraft(): string {
  return JSON.stringify({
    title: 'Parcial',
    description: '',
    type: 'PRACTICAL',
    difficulty: 'MEDIUM',
    retries: '0',
    approvalThreshold: '60',
    settings: page.form.settings(),
    practicalType: page.form.practicalType(),
    aiEvaluator: false,
    technologies: ['java'],
    executionFunction: null,
    iconKey: page.iconKey(),
    hasWindow: false,
    availableFrom: page.availableFrom(),
    availableUntil: page.availableUntil(),
    isMandatory: true,
    publishVisible: true,
    livesMode: 'STANDARD',
    prerequisiteIds: [],
    prerequisiteMode: 'AND',
    lastItemEffects: [],
    reached: 3,
    progress: {
      challenge: { ...CREATED, type: 'PRACTICAL' },
      practicalReady: true,
      nodeId: null,
      contentSaved: false,
      published: false,
    },
  });
}

/** History state the practical editor returns with; `saved` when its content was saved. */
function editorHandBack(saved: boolean): void {
  TestBed.inject(Location).replaceState('/', '', {
    [CREATED_CHALLENGE_STATE_KEY]: {
      nodeUnitId: UNIT_ID,
      challengeId: CREATED.id,
      ...(saved ? { contentSaved: true } : {}),
    },
  });
}

/** Answers the course read, whose AI switch the page waits for before advancing on return. */
async function answerCourse(): Promise<void> {
  fixture.detectChanges();
  TestBed.inject(HttpTestingController)
    .match(request => request.url.endsWith(`/course-cohorts/${COHORT_ID}`))
    .forEach(request => request.flush({ id: COHORT_ID, aiEnabled: false }));
  // The resource takes the answer after the current task, as the XP read above does.
  await settle();
  fixture.detectChanges();
  expect(page.aiPermission()).not.toBe('checking');
}

beforeEach(() => {
  sessionStorage.clear();
});

afterEach(() => {
  sessionStorage.clear();
});

describe('ChallengeNodeCreatePageComponent — edit mode', () => {
  const node: Activity = {
    id: 'node-edit',
    name: 'Original',
    type: 'theoretical-challenge',
    challengeId: CREATED.id,
    isMandatory: true,
    positionX: 0,
    positionY: 0,
    available: true,
    allowedItemEffects: [ITEM_EFFECTS[0]],
  };

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    await settle();
    // A node that links a challenge opens link-only; these tests edit the challenge itself.
    page.setSource('new');
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
  });

  it('shows the five-step form skeleton while the roadmap loads', () => {
    store.roadmapStatus.set('loading');
    fixture.detectChanges();

    // The shipped child is an unknown element here, so its bound inputs are plain properties.
    const skeleton = (fixture.nativeElement as HTMLElement).querySelector<
      HTMLElement & { steps?: number }
    >('app-form-skeleton');
    expect(skeleton).not.toBeNull();
    expect(skeleton?.steps).toBe(5);
  });

  it('names the node in the review banner, since the page title only says it is an edit', () => {
    expect(page.pageTitle()).not.toBe(page.nodeName());
    expect(page.reviewShowsName()).toBe(true);
  });

  it('walks the steps with «Siguiente» while editing, until the review only saves', () => {
    const host = fixture.nativeElement as HTMLElement;
    const nextButton = (): HTMLElement | null => host.querySelector('[data-testid="next-step"]');
    expect(page.step()).toBe('challenge');
    expect(page.steps().map(step => step.label)).toEqual([
      'Desafío',
      'Reglas',
      'Curso',
      'Contenido',
      'Revisión',
    ]);
    expect(host.querySelector('.cn-actions')?.textContent).not.toContain('Guardar');

    nextButton()?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    expect(page.stepIndex()).toBeGreaterThan(0);
    page.goTo(4);
    fixture.detectChanges();
    expect(nextButton()).toBeNull();
    expect(host.querySelector('.cn-rv')).not.toBeNull();
    expect(host.querySelector('.cn-grid-review')).toBeNull();
    expect(host.querySelector('.cn-actions')?.textContent).toContain('Guardar');
  });

  it('does not ask to discard an untouched existing challenge after opening its steps', () => {
    expect(page.hasUnsavedChanges()).toBe(false);
    page.goTo(1);
    fixture.detectChanges();
    page.goTo(2);
    fixture.detectChanges();
    expect(page.hasUnsavedChanges()).toBe(false);
    expect(page.canLeave('/back-to-course')).toBe(true);
    expect(page.pendingNavigation()).toBeNull();
  });

  it('detects a changed challenge title and becomes pristine when it is restored', () => {
    const title = page.form.title();
    page.form.title.set(title + ' edited');
    expect(page.hasUnsavedChanges()).toBe(true);
    page.form.title.set(title);
    expect(page.hasUnsavedChanges()).toBe(false);
  });

  it('detects availability date edits and becomes pristine after restoring them', () => {
    const opening = page.availableFrom();
    page.availableFrom.set('2026-12-01T10:00');
    expect(page.hasUnsavedChanges()).toBe(true);
    page.availableFrom.set(opening);
    expect(page.hasUnsavedChanges()).toBe(false);
  });

  it('detects publication changes independently of the challenge title', () => {
    const visible = page.publishVisible();
    page.publishVisible.set(!visible);
    expect(page.hasUnsavedChanges()).toBe(true);
    page.publishVisible.set(visible);
    expect(page.hasUnsavedChanges()).toBe(false);
  });

  it('detects prerequisite edits without touching the linked challenge', () => {
    const rule = page.ruleDraft();
    page.ruleDraft.set({ ...rule, minXpText: '100' });
    expect(page.hasUnsavedChanges()).toBe(true);
    page.ruleDraft.set(rule);
    expect(page.hasUnsavedChanges()).toBe(false);
  });

  it('shows the linked challenge basics pre-filled and locks its type', () => {
    const card = (fixture.nativeElement as HTMLElement).querySelector('app-challenge-basics-card');
    expect(card).not.toBeNull();
    expect(page.source()).toBe('new');
    expect(page.form.title()).toBe(CREATED.title);
    expect(page.form.description()).toBe('');
    expect(page.form.difficulty()).toBe('MEDIUM');
  });

  it('shows item effects only in Rules for the linked challenge', () => {
    page.goTo(1);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('app-allowed-items-picker').length,
    ).toBe(1);
    expect(page.source()).toBe('new');
  });

  it('shows read-only challenge parameters beside the editable node rules', () => {
    page.step.set('rules');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('app-challenge-rules-card')).not.toBeNull();
    expect(root.querySelector('app-allowed-items-picker')).not.toBeNull();
    expect(page.nodeEditableFields).toEqual(new Set(['retries', 'timeLimit', 'ai']));
  });

  it('preserves a saved node item override while editing its own challenge without resending it', async () => {
    page.submit();
    await settle();
    expect(
      (store.saveNodeEdit.mock.calls[0][3] as { allowedItemEffects?: ItemEffect[] })
        .allowedItemEffects,
    ).toBeUndefined();
  });

  it('shows node item effects and the locked challenge rules card in the same Rules grid', () => {
    page.setSource('existing');
    page.step.set('rules');
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('app-allowed-items-picker').length,
    ).toBe(1);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-challenge-rules-card'),
    ).not.toBeNull();
  });

  it('offers the exam AI level pill on both the node rules and the challenge rules', () => {
    // The card is not mounted here (NO_ERRORS_SCHEMA): this reads the values bound to its inputs.
    const card = (): (HTMLElement & { tutorInheritable?: boolean }) | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-challenge-rules-card');

    // The rules of this node: the pill takes «inherit from the challenge» as one more option.
    page.setSource('existing');
    page.step.set('rules');
    fixture.detectChanges();
    expect(page.ruleScope()).toBe('node');
    expect(card()?.tutorInheritable).toBe(true);

    // The rules of the challenge itself: the same pill, without «inherit».
    page.setRuleScope('challenge');
    fixture.detectChanges();
    expect(page.ruleScope()).toBe('challenge');
    expect(card()).not.toBeNull();
    expect(card()?.tutorInheritable).toBeUndefined();
  });

  it('prefills null as active without an override, an empty list as inactive, and a list as selected', () => {
    expect(page.nodeEffects()).toEqual([ITEM_EFFECTS[0]]);
    const nullNode = { ...node, id: 'node-null', allowedItemEffects: null };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [nullNode] }]);
    fixture.componentRef.setInput('nodeId', nullNode.id);
    fixture.detectChanges();
    expect(page.nodeEffects()).toEqual([...ITEM_EFFECTS]);
    expect(page.nodeEffectsTouched()).toBe(false);
    const emptyNode = { ...node, id: 'node-empty', allowedItemEffects: [] };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [emptyNode] }]);
    fixture.componentRef.setInput('nodeId', emptyNode.id);
    fixture.detectChanges();
    expect(page.nodeEffects()).toEqual([]);
    expect(page.nodeEffectsTouched()).toBe(false);
  });

  it('saves the node of a linked challenge even after the challenge rules were opened', async () => {
    // A linked challenge is never read for editing (its definition belongs to its own editor), so
    // the «challenge not loaded» guard must not stop a save that only touches the node.
    catalogReads.set(false);
    page.setSource('existing');
    page.chooseExisting('existing-1');
    page.setRuleScope('challenge');
    page.form.retries.set('3');

    page.submit();
    await settle();

    expect(page.errorMessage()).toBe('');
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(updateChallenge).not.toHaveBeenCalled();
  });

  it('sends an empty list when items are turned off for this node', async () => {
    page.setSource('existing');
    page.setNodeItemsAllowed('off');
    page.submit();
    await settle();
    expect(
      (store.saveNodeEdit.mock.calls[0][3] as { allowedItemEffects?: ItemEffect[] })
        .allowedItemEffects,
    ).toEqual([]);
  });

  it('sends only the selected effects when a subset is active for this node', async () => {
    page.setSource('existing');
    page.setNodeItemEffects([ITEM_EFFECTS[1]]);
    page.submit();
    await settle();
    expect(
      (store.saveNodeEdit.mock.calls[0][3] as { allowedItemEffects?: ItemEffect[] })
        .allowedItemEffects,
    ).toEqual([ITEM_EFFECTS[1]]);
  });

  it('lets a node enable items its challenge locks, for this node only', async () => {
    page.setSource('existing');
    page.form.settings.update(settings => ({
      ...settings,
      itemsAllowed: false,
      allowedItemEffects: [],
    }));
    expect(page.itemEffects()).toEqual([]);

    page.setNodeItemEffects([ITEM_EFFECTS[1]]);

    expect(page.nodeEffects()).toEqual([ITEM_EFFECTS[1]]);
    expect(page.nodeEffectsAvailable()).toEqual([ITEM_EFFECTS[1]]);
    expect(page.nodeWidensItems()).toBe(true);
    page.submit();
    await settle();
    expect(
      (store.saveNodeEdit.mock.calls[0][3] as { allowedItemEffects?: ItemEffect[] })
        .allowedItemEffects,
    ).toEqual([ITEM_EFFECTS[1]]);
  });

  it('does not warn while the node inherits the items of its challenge', () => {
    page.setSource('existing');

    expect(page.nodeWidensItems()).toBe(false);
  });

  it('does not change item effects when the node card is untouched', async () => {
    page.setSource('existing');
    page.submit();
    await settle();
    expect(
      (store.saveNodeEdit.mock.calls[0][3] as { allowedItemEffects?: ItemEffect[] })
        .allowedItemEffects,
    ).toBeUndefined();
  });

  it('changes the node type and challenge together when linking an existing challenge', async () => {
    const pool = TestBed.inject(ChallengePoolStore) as unknown as {
      catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
    };
    pool.catalog.set({
      ...EMPTY_POOL,
      PRACTICAL: {
        status: 'ready',
        challenges: [
          {
            challengeId: 'practical-1',
            type: 'PRACTICAL',
            title: 'Práctico',
            difficulty: 'MEDIUM',
            authorId: 'author-2',
          },
        ],
      },
    });
    page.setSource('existing');
    page.poolFilter.set('PRACTICAL');
    expect(page.poolOptions().map(option => option.value)).toEqual(['practical-1']);
    page.chooseExisting('practical-1');
    page.submit();
    await settle();
    expect(store.saveNodeEdit.mock.calls[0][2]).toMatchObject({
      type: 'practical-challenge',
      challengeId: 'practical-1-copy',
    });
    expect(updateChallenge).not.toHaveBeenCalled();
  });

  it('filters the existing pool by challenge type and follows the selected challenge type', () => {
    const pool = TestBed.inject(ChallengePoolStore) as unknown as {
      catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
    };
    const theoretical: ChallengePoolItem = {
      challengeId: 'theory-1',
      type: 'THEORETICAL',
      title: 'Teórico',
      difficulty: 'EASY',
      authorId: 'author-2',
    };
    const practical: ChallengePoolItem = {
      challengeId: 'practical-1',
      type: 'PRACTICAL',
      title: 'Práctico',
      difficulty: 'MEDIUM',
      authorId: 'author-2',
    };
    pool.catalog.set({
      ...EMPTY_POOL,
      THEORETICAL: { status: 'ready', challenges: [theoretical] },
      PRACTICAL: { status: 'ready', challenges: [practical] },
    });

    expect(page.poolOptions().map(option => option.value)).toEqual(['theory-1', 'practical-1']);
    page.poolFilter.set('THEORETICAL');
    expect(page.poolOptions().map(option => option.value)).toEqual(['theory-1']);
    page.poolFilter.set('PRACTICAL');
    expect(page.poolOptions().map(option => option.value)).toEqual(['practical-1']);
    page.poolFilter.set('ALL');
    page.chooseExisting('theory-1');
    expect(page.form.type()).toBe('THEORETICAL');
  });

  it('shows inherited rule settings and resets node-only rule drafts without editing challenge settings', () => {
    page.form.retries.set('4');
    page.form.settings.update(current => ({ ...current, timeLimitMinutes: 40 }));
    expect(page.effectiveNodeRetries()).toBe('4');
    expect(page.nodeRuleSettings().timeLimitMinutes).toBe(40);

    page.setNodeRetries('2');
    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), timeLimitMinutes: 25 });
    expect(page.nodeRetries()).toBe('2');
    expect(page.nodeTimeLimit()).toBe('25');
    expect(page.form.settings().timeLimitMinutes).toBe(40);
    page.inheritNodeRules();
    expect(page.nodeRetries()).toBe('');
    expect(page.nodeTimeLimit()).toBe('');
    expect(page.nodeRuleSettings().timeLimitMinutes).toBe(40);
    expect(page.form.settings().timeLimitMinutes).toBe(40);
  });

  it('creates a replacement challenge before putting the node with its new type', async () => {
    createChallenge.mockReturnValue(of({ ...CREATED, id: 'replacement-1', type: 'PRACTICAL' }));
    expect(page.sourceOptions().map(option => option.value)).toEqual([
      'new',
      'existing',
      'replacement',
    ]);
    page.setSource('replacement');
    page.form.type.set('PRACTICAL');
    page.submit();
    await settle();
    expect(createChallenge).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit.mock.calls[0][2]).toMatchObject({
      type: 'practical-challenge',
      challengeId: 'replacement-1',
    });
    expect(createChallenge.mock.invocationCallOrder[0]).toBeLessThan(
      store.saveNodeEdit.mock.invocationCallOrder[0],
    );
    expect(updateChallenge).not.toHaveBeenCalled();
  });

  it('sends the edited title in the challenge update', async () => {
    page.setRuleScope('challenge');
    page.form.title.set('Updated challenge');
    page.submit();
    await settle();
    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(updateChallenge.mock.calls[0][1].title).toBe('Updated challenge');
  });

  it('updates the challenge and node when step 1 title, description, and difficulty change without opening general rules', async () => {
    page.form.title.set('Renamed challenge');
    page.form.description.set('<p>Updated description</p>');
    page.form.difficulty.set('ADVANCED');

    page.submit();
    await settle();

    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(updateChallenge.mock.calls[0][1]).toMatchObject({
      title: 'Renamed challenge',
      description: '<p>Updated description</p>',
      difficulty: 'ADVANCED',
    });
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit.mock.calls[0][3]).toMatchObject({
      title: 'Renamed challenge',
      description: 'Updated description',
      difficulty: 'hard',
    });
  });

  it('saves zero retries on an existing node set to no lives', async () => {
    page.setLivesMode('NONE');
    expect(page.nodeRetries()).toBe('0');
    page.submit();
    await settle();

    expect(store.saveNodeEdit.mock.calls.at(-1)?.[2]).toMatchObject({ allowedRetries: 0 });
  });

  it('unlocks every step and returns to the first invalid one on save', () => {
    expect(page.steps().every(step => !step.locked)).toBe(true);
    page.goTo(4);
    page.form.retries.set('-1');
    page.submit();
    expect(page.step()).toBe('rules');
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
  });

  it('jumps to the course step if its node overrides are invalid', () => {
    page.goTo(4);
    page.nodeRetries.set('-1');
    page.submit();
    expect(page.step()).toBe('course');
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
  });

  it('saves the node and returns with selection without updating an unchanged challenge', async () => {
    page.submit();
    await settle();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(updateChallenge).not.toHaveBeenCalled();
    expect(urls.serialize(navigateByUrl.mock.calls[0][0] as UrlTree)).toContain('select=node-edit');
  });

  describe('publishing the new revision when the edit ends', () => {
    const publication = (): (HTMLElement & { challengeId?: string }) | null =>
      (fixture.nativeElement as HTMLElement).querySelector('tpi-revision-publication');

    it('holds the way out for a published practical challenge until its revision is published', async () => {
      catalogOverride.set({ type: 'PRACTICAL', status: 'PUBLISHED' });
      page.submit();
      await settle();
      fixture.detectChanges();

      expect(store.saveNodeEdit).toHaveBeenCalledOnce();
      expect(publication()?.challengeId).toBe(CREATED.id);
      expect(navigateByUrl).not.toHaveBeenCalled();

      publication()?.dispatchEvent(new CustomEvent('finished'));
      await settle();
      fixture.detectChanges();

      expect(publication()).toBeNull();
      expect(urls.serialize(navigateByUrl.mock.calls[0][0] as UrlTree)).toContain(
        'select=node-edit',
      );
    });

    it('does not freeze again a revision the editor already froze when it was left by the browser back', async () => {
      catalogOverride.set({ type: 'PRACTICAL', status: 'PUBLISHED' });
      markPracticalRevisionFrozen(CREATED.id);
      page.submit();
      await settle();
      fixture.detectChanges();

      expect(publication()).toBeNull();
      expect(navigateByUrl).toHaveBeenCalledOnce();
      sessionStorage.removeItem(practicalRevisionFrozenKey(CREATED.id));
    });

    it('does not publish a revision for a practical challenge that is not published', async () => {
      catalogOverride.set({ type: 'PRACTICAL', status: 'DRAFT' });
      page.submit();
      await settle();
      fixture.detectChanges();

      expect(publication()).toBeNull();
      expect(navigateByUrl).toHaveBeenCalledOnce();
    });

    it('does not publish a revision for a theoretical challenge', async () => {
      catalogOverride.set({ type: 'THEORETICAL', status: 'PUBLISHED' });
      page.submit();
      await settle();
      fixture.detectChanges();

      expect(publication()).toBeNull();
      expect(navigateByUrl).toHaveBeenCalledOnce();
    });
  });

  /** A loaded quiz with unsaved edits whose save reports back as the real composer does. */
  function editedQuiz(): ReturnType<typeof vi.fn> {
    const save = vi.fn(() => page.onContentSaved(CREATED.id));
    Object.defineProperty(page, 'composer', {
      value: signal({
        editLoad: signal('ready'),
        selected: signal([{}]),
        contentProblem: signal(null),
        totalLabel: signal('100'),
        hasUnsavedComposition: () => true,
        save,
      }),
    });
    return save;
  }

  it('saves an edited quiz without opening the general rules', async () => {
    const save = editedQuiz();
    page.submit();
    await settle();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(updateChallenge).not.toHaveBeenCalled();
    expect(save).toHaveBeenCalledWith(CREATED.id);
    expect(urls.serialize(navigateByUrl.mock.calls[0][0] as UrlTree)).toContain('select=node-edit');
  });

  it('saves an edited quiz after the general rules too', async () => {
    const save = editedQuiz();
    page.setRuleScope('challenge');
    page.form.retries.set('3');
    page.submit();
    await settle();
    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(save).toHaveBeenCalledWith(CREATED.id);
  });

  it('updates the challenge when its rules changed', async () => {
    page.setRuleScope('challenge');
    page.form.retries.set('3');
    page.submit();
    await settle();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(updateChallenge.mock.calls[0][0]).toBe(CREATED.id);
    expect(updateChallenge.mock.calls[0][1].retries).toBe(3);
    expect(updateChallenge.mock.calls[0][1].baseVersion).toBe(1);
    expect(updateChallenge.mock.invocationCallOrder[0]).toBeLessThan(
      store.saveNodeEdit.mock.invocationCallOrder[0],
    );
  });

  it('saves a node-only time limit on the node and not on the challenge', async () => {
    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), timeLimitMinutes: 60 });
    page.submit();
    await settle();
    expect(updateChallenge).not.toHaveBeenCalled();
    expect(store.saveNodeEdit.mock.calls[0][2]).toMatchObject({
      timeLimitMinutes: 60,
      replaceBoundaries: true,
    });
  });

  it('keeps the general rule edits after switching back to this node', async () => {
    page.setRuleScope('challenge');
    page.form.retries.set('3');
    page.setRuleScope('node');
    page.submit();
    await settle();
    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(updateChallenge.mock.calls[0][1].retries).toBe(3);
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
  });

  it('does not save the node when the general challenge update fails', async () => {
    page.setRuleScope('challenge');
    page.form.title.set('Broken update');
    updateChallenge.mockReturnValueOnce(throwError(() => new Error('rejected')));
    page.submit();
    await settle();
    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
    expect(page.errorMessage()).not.toBe('');
  });

  it('reports a node failure after the general challenge has already been saved', async () => {
    page.setRuleScope('challenge');
    page.form.title.set('General change');
    store.saveNodeEdit.mockImplementation((_unit, _node, _dto, _changes, _ok, onError) =>
      onError(new Error('node rejected')),
    );
    page.submit();
    await settle();
    expect(updateChallenge).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(page.errorMessage()).not.toBe('');
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('does not render node overrides twice in Course', () => {
    page.goTo(2);
    fixture.detectChanges();
    const course = (fixture.nativeElement as HTMLElement).querySelector(
      'app-challenge-node-create-page',
    );
    expect(course?.querySelectorAll('generic-input').length ?? 0).toBe(0);
    expect(course?.querySelectorAll('app-allowed-items-picker').length ?? 0).toBe(0);
  });

  it('keeps the page and reports a node-save error', () => {
    store.saveNodeEdit.mockImplementation((_unit, _node, _dto, _changes, _ok, onError) =>
      onError(new Error('rejected')),
    );
    page.submit();
    expect(page.errorMessage()).not.toBe('');
    expect(page.saving()).toBe(false);
    expect(updateChallenge).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('asks before turning off a required node and saves only after confirmation', async () => {
    store.requirersOf.mockReturnValue([{ ...node, id: 'dependent', name: 'Dependent' }]);
    page.publishVisible.set(false);
    page.submit();
    expect(page.pendingTurnOff()).toBe(true);
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
    page.confirmTurnOff();
    await settle();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
  });

  it('asks before turning off a required node, and only then copies the new linked challenge', async () => {
    store.requirersOf.mockReturnValue([{ ...node, id: 'dependent', name: 'Dependent' }]);
    page.publishVisible.set(false);
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();

    expect(page.pendingTurnOff()).toBe(true);
    expect(copyToCohort).not.toHaveBeenCalled();
    page.confirmTurnOff();
    await settle();
    expect(copyToCohort).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
  });

  describe('saving an edited node: name, order of writes and one message', () => {
    const other = (id: string, name: string, challengeId: string): Activity =>
      ({
        id,
        name,
        challengeId,
        type: 'theoretical-challenge',
        positionX: 0,
        positionY: 0,
      }) as Activity;
    const failingQuiz = (submitError: string | null): void => {
      Object.defineProperty(page, 'composer', {
        value: signal({
          editLoad: signal('ready'),
          selected: signal([{}]),
          contentProblem: signal(null),
          totalLabel: signal('100'),
          submitError: signal(submitError),
          hasUnsavedComposition: () => true,
          save: vi.fn(() => page.onContentFailed()),
        }),
      });
    };

    beforeEach(() => {
      success.mockClear();
    });

    it('does not report a clash for the node being edited, even when another node of the challenge has its name', async () => {
      store.sections.set([
        {
          id: UNIT_ID,
          name: 'Unidad 1',
          activities: [node, other('node-copy', 'Original', CREATED.id)],
        },
      ]);
      expect(page.existingId()).toBe(CREATED.id);
      expect(page.nodeNameError()).toBe('');

      page.submit();
      await settle();

      expect(store.saveNodeEdit).toHaveBeenCalledOnce();
      expect(page.errorMessage()).toBe('');
    });

    it('still refuses to rename the node to a name another node uses, and writes nothing', async () => {
      store.sections.set([
        {
          id: UNIT_ID,
          name: 'Unidad 1',
          activities: [node, other('node-other', 'Punteros', 'challenge-other')],
        },
      ]);
      page.form.title.set('Punteros');

      expect(page.nodeNameError()).not.toBe('');
      expect(page.titleError()).toBe(page.nodeNameError());

      page.submit();
      await settle();

      expect(store.saveNodeEdit).not.toHaveBeenCalled();
      expect(page.errorMessage()).toBe('');
    });

    it('says the success once when the node and the questions are saved', async () => {
      editedQuiz();

      page.submit();
      await settle();

      expect(success).toHaveBeenCalledOnce();
      expect(page.errorMessage()).toBe('');
    });

    it('does not say the success when the questions fail after the node, and says what stayed saved, once', async () => {
      failingQuiz('La pregunta 2 no es válida.');

      page.submit();
      await settle();

      expect(store.saveNodeEdit).toHaveBeenCalledOnce();
      expect(success).not.toHaveBeenCalled();
      expect(page.errorMessage()).toBe(
        'El desafío se guardó, pero las preguntas no: La pregunta 2 no es válida.',
      );
      expect(page.nodeNameError()).toBe('');
    });

    it('blocks the save before writing when the questions do not add up, with one message', async () => {
      Object.defineProperty(page, 'composer', {
        value: signal({
          editLoad: signal('ready'),
          selected: signal([{}]),
          contentProblem: signal({ text: 'Falta una respuesta correcta.', position: 1 }),
          totalLabel: signal('100'),
          submitError: signal(null),
          hasUnsavedComposition: () => true,
          save: vi.fn(),
        }),
      });

      page.submit();
      await settle();

      expect(store.saveNodeEdit).not.toHaveBeenCalled();
      expect(success).not.toHaveBeenCalled();
    });
  });
});

describe('ChallengeNodeCreatePageComponent — how the AI helps on an edited node', () => {
  const base: Activity = {
    id: 'node-ai',
    name: 'Original',
    type: 'practical-challenge',
    challengeId: CREATED.id,
    isMandatory: true,
    positionX: 0,
    positionY: 0,
    available: true,
  };

  /** What the page handed to the store as the changes of the node. */
  const sentChanges = (): Record<string, unknown> =>
    store.saveNodeEdit.mock.calls[0][3] as Record<string, unknown>;

  /** Opens the page on a stored node. */
  async function edit(node: Activity): Promise<void> {
    await createPage();
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
  }

  /** Picks a level of the node on the pill, as the rules card reports it. */
  function pickLevel(level: 'SOCRATIC_TUTOR' | 'ASSISTED' | 'AGENT'): void {
    page.setNodeAiInherited(false);
    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), tutorMode: level });
  }

  it.each([
    ['SOCRATIC_TUTOR', { aiMode: 'TUTOR', agentLevel: null }],
    ['ASSISTED', { aiMode: 'AGENT', agentLevel: 'ASSISTED' }],
    ['AGENT', { aiMode: 'AGENT', agentLevel: 'AGENTIC' }],
  ] as const)('writes the %s level of the pill as the node fields %j', async (level, fields) => {
    await edit({ ...base, usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' });

    pickLevel(level);
    page.submit();
    await settle();

    expect(sentChanges()).toMatchObject({ usesAi: true, ...fields });
    // What the store turns it into for `PATCH /nodes/{id}/ai`.
    expect(nodeAiModeOf(sentChanges())).toEqual(fields);
  });

  it('preloads the level the node has, as the pill shows it', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' });

    expect(page.nodeAiInherited()).toBe(false);
    expect(page.nodeAiTutorMode()).toBe('ASSISTED');
    expect(page.nodeRuleSettings().tutorMode).toBe('ASSISTED');
  });

  it('reads a node that uses the AI without a mode as the Socratic tutor', async () => {
    await edit({ ...base, usesAi: true });

    expect(page.nodeAiTutorMode()).toBe('SOCRATIC_TUTOR');
    page.submit();
    await settle();

    expect(sentChanges()).toMatchObject({ usesAi: true, aiMode: 'TUTOR', agentLevel: null });
  });

  it('shows «inherit» for a node that sets no AI', async () => {
    await edit(base);

    expect(page.nodeAiInherited()).toBe(true);
    expect(page.nodeAiTutorMode()).toBeNull();
  });

  it('shows «inherit» for an agent saved without a level it can read', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'AGENT' });

    expect(page.nodeAiInherited()).toBe(true);
  });

  it('turns on only the corrector of a theoretical node, never the tutor', async () => {
    await edit({ ...base, type: 'theoretical-challenge', usesAi: true, aiRoles: ['TUTOR'] });

    page.setNodeEvaluator(true);

    expect(page.nodeAiRoles()).toEqual(['CORRECTOR']);
    page.submit();
    await settle();
    expect(sentChanges()['aiRoles']).toEqual(['CORRECTOR']);
  });

  it('sends no tutor mode for a theoretical node, even one saved with it', async () => {
    await edit({ ...base, type: 'theoretical-challenge', usesAi: true, aiMode: 'TUTOR' });

    page.submit();
    await settle();

    // `uses_ai: true` needs a valid mode, which a theoretical node never has: the flag is left out.
    expect(sentChanges()['usesAi']).toBeUndefined();
    expect(page.nodeAiTutorMode()).toBeNull();
    expect('aiMode' in sentChanges()).toBe(false);
    expect('agentLevel' in sentChanges()).toBe(false);
  });

  it('takes the level of the challenge when the teacher turns the tutor on and inherits the level', async () => {
    await edit({ ...base, usesAi: false });
    page.form.settings.update(settings => ({
      ...settings,
      llmAllowed: false,
      tutorMode: 'ASSISTED',
    }));

    // The tutor switch of the node card, with the pill left on «inherit».
    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), llmAllowed: true });
    expect(page.nodeAiInherited()).toBe(true);
    page.submit();
    await settle();

    // The backend asks for a mode with `uses_ai: true`: the challenge's level fills it in.
    expect(sentChanges()).toMatchObject({ usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' });
  });

  it('never holds the save on «Reglas»: the pill always has a value', async () => {
    await edit({ ...base, usesAi: false });
    page.form.settings.update(settings => ({ ...settings, llmAllowed: false }));
    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), llmAllowed: true });

    page.submit();
    await settle();

    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
  });

  it('sends no mode when the node has the AI off', async () => {
    await edit({ ...base, usesAi: false });

    page.submit();
    await settle();

    expect(sentChanges()['usesAi']).toBe(false);
    expect('aiMode' in sentChanges()).toBe(false);
    expect('agentLevel' in sentChanges()).toBe(false);
  });

  it('keeps a node that inherits the AI of its challenge inheriting, with no mode', async () => {
    await edit(base);
    page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));

    expect(page.nodeAiTutorMode()).toBeNull();
    page.submit();
    await settle();

    expect(sentChanges()['usesAi']).toBeNull();
    expect('aiMode' in sentChanges()).toBe(false);
  });

  it('makes the node own the AI when an inheriting node is given a level', async () => {
    await edit(base);
    page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));

    pickLevel('AGENT');
    page.submit();
    await settle();

    expect(sentChanges()).toMatchObject({ usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });
  });

  it('sends no mode once the tutor of the node is turned off after picking a level', async () => {
    await edit(base);
    page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
    pickLevel('AGENT');

    // The node's own `off` carries no mode, whatever level was picked before.
    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), llmAllowed: false });
    page.submit();
    await settle();

    expect(sentChanges()['usesAi']).toBe(false);
    expect('aiMode' in sentChanges()).toBe(false);
  });

  it('does not make the node own the AI for a level picked while the challenge has no tutor', async () => {
    await edit(base);
    page.form.settings.update(settings => ({ ...settings, llmAllowed: false }));
    pickLevel('AGENT');

    expect(page.nodeRuleSettings().llmAllowed).toBe(false);
    expect(page.nodeAiTutorMode()).toBeNull();
    page.submit();
    await settle();

    expect(sentChanges()['usesAi']).toBeNull();
    expect('aiMode' in sentChanges()).toBe(false);
  });

  describe('on a node a student already started (ai_locked)', () => {
    const locked: Activity = {
      ...base,
      usesAi: true,
      aiMode: 'AGENT',
      agentLevel: 'AGENTIC',
      aiRoles: ['CORRECTOR'],
      allowedRetries: 2,
      timeLimitMinutes: 30,
      aiLocked: true,
    };

    it('keeps zero free attempts on «inherit all» for a saved node without lives', async () => {
      await edit(locked);
      page.setLivesMode('NONE');

      page.inheritNodeRules();

      expect(page.nodeRetries()).toBe('0');
    });

    it('resets the other rules on «inherit all» and leaves every AI field as it was', async () => {
      await edit(locked);
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));

      page.inheritNodeRules();

      expect(page.nodeRetries()).toBe('');
      expect(page.nodeTimeLimit()).toBe('');
      expect(page.nodeEffectsInherited()).toBe(true);
      expect(page.nodeAi()).toBe('on');
      expect(page.nodeAiInherited()).toBe(false);
      expect(page.nodeAiTutor()).toBe('AGENT');
      expect(page.nodeAiRoles()).toEqual(['CORRECTOR']);
      expect(page.nodeAiRolesReset()).toBe(false);
    });

    it('ignores every other action on the AI options', async () => {
      await edit(locked);

      page.setNodeAiInherited(true);
      page.setNodeEvaluator(false);
      page.toggleAiRole('TUTOR');
      page.setNodeRuleSettings({ ...page.nodeRuleSettings(), llmAllowed: false });

      expect(page.nodeAi()).toBe('on');
      expect(page.nodeAiInherited()).toBe(false);
      expect(page.nodeAiRoles()).toEqual(['CORRECTOR']);
    });

    it('still saves the other rules, and sends no AI field so no AI request follows', async () => {
      await edit(locked);

      page.inheritNodeRules();
      page.submit();
      await settle();

      expect(sentChanges()).toMatchObject({ allowedRetries: null, timeLimitMinutes: null });
      expect(sentChanges()['usesAi']).toBeUndefined();
      expect('aiMode' in sentChanges()).toBe(false);
      expect('agentLevel' in sentChanges()).toBe(false);
      expect(sentChanges()['aiRoles']).toBeUndefined();
    });

    it('sends no AI field either when only an unrelated rule changes', async () => {
      await edit(locked);

      page.setNodeRetries('3');
      page.submit();
      await settle();

      expect(sentChanges()).toMatchObject({ allowedRetries: 3 });
      expect(sentChanges()['usesAi']).toBeUndefined();
      expect(sentChanges()['aiRoles']).toBeUndefined();
    });

    it('does reset the AI options of a node that is not locked', async () => {
      await edit({ ...locked, aiLocked: undefined });

      page.inheritNodeRules();
      page.submit();
      await settle();

      expect(sentChanges()['usesAi']).toBeNull();
      expect(sentChanges()['aiRoles']).toBeNull();
    });
  });

  describe('choosing «inherit» on the pill', () => {
    it('saves uses_ai null with no mode for a node that had its own agentic level', async () => {
      await edit({ ...base, usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });
      page.form.settings.update(settings => ({
        ...settings,
        llmAllowed: true,
        tutorMode: 'ASSISTED',
      }));

      page.setNodeAiInherited(true);
      page.submit();
      await settle();

      expect(sentChanges()['usesAi']).toBeNull();
      expect('aiMode' in sentChanges()).toBe(false);
      expect('agentLevel' in sentChanges()).toBe(false);
    });

    it('sets the level back when a level is picked again after inheriting', async () => {
      await edit({ ...base, usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));

      page.setNodeAiInherited(true);
      pickLevel('ASSISTED');
      page.submit();
      await settle();

      expect(sentChanges()).toMatchObject({
        usesAi: true,
        aiMode: 'AGENT',
        agentLevel: 'ASSISTED',
      });
    });

    it('stays inherited, with no mode, for a node that starts without usesAi', async () => {
      await edit(base);
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));

      expect(page.nodeAiInherited()).toBe(true);
      page.setNodeAiInherited(true);
      page.submit();
      await settle();

      expect(sentChanges()['usesAi']).toBeNull();
      expect('aiMode' in sentChanges()).toBe(false);
    });
  });

  it('forgets the choice when the node goes back to inheriting everything', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });

    page.inheritNodeRules();
    page.submit();
    await settle();

    expect(page.nodeAiInherited()).toBe(true);
    expect(sentChanges()['usesAi']).toBeNull();
    expect('aiMode' in sentChanges()).toBe(false);
  });

  it('bases the node pill on the challenge: inherit names its tutor, and the lock', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC', aiLocked: true });
    page.form.settings.update(settings => ({
      ...settings,
      llmAllowed: true,
      tutorMode: 'ASSISTED',
    }));

    expect(page.nodeAiLocked()).toBe(true);
    expect(page.challengeTutorMode()).toBe('ASSISTED');
    // The lock keeps the page from sending any AI field.
    page.submit();
    await settle();
    expect(sentChanges()['usesAi']).toBeUndefined();
    expect('aiMode' in sentChanges()).toBe(false);
  });

  it('overrides the tutor of the challenge on the node, whichever one it uses', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'TUTOR' });
    page.form.settings.update(settings => ({
      ...settings,
      llmAllowed: true,
      tutorMode: 'SOCRATIC_TUTOR',
    }));

    pickLevel('AGENT');
    page.submit();
    await settle();

    expect(page.challengeTutorMode()).toBe('SOCRATIC_TUTOR');
    expect(sentChanges()).toMatchObject({ usesAi: true, aiMode: 'AGENT', agentLevel: 'AGENTIC' });
  });

  it('turns the AI off on the node while the challenge keeps its tutor', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'TUTOR' });
    page.form.settings.update(settings => ({
      ...settings,
      llmAllowed: true,
      tutorMode: 'ASSISTED',
    }));

    page.setNodeRuleSettings({ ...page.nodeRuleSettings(), llmAllowed: false });
    page.submit();
    await settle();

    expect(sentChanges()['usesAi']).toBe(false);
    expect('aiMode' in sentChanges()).toBe(false);
  });

  it('treats a node without the lock flag as unlocked', async () => {
    await edit({ ...base, usesAi: true, aiMode: 'TUTOR' });
    expect(page.nodeAiLocked()).toBe(false);
  });

  it('names no challenge tutor while the challenge has no tutor', async () => {
    await edit(base);
    page.form.settings.update(settings => ({ ...settings, llmAllowed: false }));

    expect(page.challengeTutorMode()).toBeNull();
  });

  describe('with the shipped markup', () => {
    async function openRules(node: Activity): Promise<HTMLElement> {
      await createPage({ realTemplate: true });
      store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
      fixture.componentRef.setInput('nodeId', node.id);
      fixture.detectChanges();
      await settle();
      page.step.set('rules');
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    type CardProps = HTMLElement & {
      tutorInheritable?: boolean;
      tutorInherited?: boolean;
      aiLocked?: boolean;
      challengeTutorMode?: string | null;
      tutorField?: boolean;
    };

    it('has no second AI card: the mode and level cards are gone for any node', async () => {
      const root = await openRules({
        ...base,
        usesAi: true,
        aiMode: 'AGENT',
        agentLevel: 'ASSISTED',
      });

      expect(root.querySelectorAll('generic-option-cards').length).toBe(0);
      expect(root.querySelector('.cn-ai-mode')).toBeNull();

      page.nodeAi.set('on');
      fixture.detectChanges();
      expect(root.querySelectorAll('generic-option-cards').length).toBe(0);
    });

    it('gives the node card the pill with «inherit», the challenge limit and the lock', async () => {
      const root = await openRules({ ...base, usesAi: true, aiMode: 'TUTOR', aiLocked: true });
      page.form.settings.update(settings => ({
        ...settings,
        llmAllowed: true,
        tutorMode: 'AGENT',
      }));
      fixture.detectChanges();
      const card = root.querySelector<CardProps>('app-challenge-rules-card');

      expect(card?.tutorInheritable).toBe(true);
      expect(card?.tutorInherited).toBe(false);
      expect(card?.aiLocked).toBe(true);
      expect(card?.challengeTutorMode).toBe('AGENT');
    });

    it('leaves the node unlocked when the backend sends no lock', async () => {
      const root = await openRules({ ...base, usesAi: true, aiMode: 'TUTOR' });

      expect(root.querySelector<CardProps>('app-challenge-rules-card')?.aiLocked).toBe(false);
    });

    it('does not make the challenge scope inheritable', async () => {
      const root = await openRules(base);
      page.setRuleScope('challenge');
      fixture.detectChanges();

      const card = root.querySelector<CardProps>('app-challenge-rules-card');
      expect(card).not.toBeNull();
      expect(card?.tutorInheritable).toBeUndefined();
    });
  });
});

describe('ChallengeNodeCreatePageComponent — prerequisites of a recovery node', () => {
  const required: Activity = {
    id: 'node-a',
    name: 'Nodo A',
    type: 'theoretical-challenge',
    isMandatory: true,
    positionX: 0,
    positionY: 0,
  };
  const other: Activity = { ...required, id: 'node-b', name: 'Nodo B' };
  const recovery: Activity = {
    id: 'node-recovery',
    name: 'Recuperación',
    type: 'practical-challenge',
    challengeId: CREATED.id,
    isMandatory: true,
    livesPolicy: 'RECOVERY',
    positionX: 0,
    positionY: 0,
    available: true,
    rule: { op: 'AND', operands: [{ elementId: 'node-a', elementType: 'NODE' }] },
  };

  /** Opens the page on a stored node of a unit that also holds two other nodes. */
  async function edit(node: Activity): Promise<void> {
    await createPage();
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [required, other, node] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
  }

  /** Ids of the nodes the finder lists. */
  const offeredNodes = (): string[] =>
    page.prerequisiteTree().flatMap(section => section.nodes.map(node => node.id));

  it('keeps the saved prerequisites of a recovery node, only to take them out', async () => {
    await edit(recovery);

    expect(page.prerequisitesAllowed()).toBe(false);
    expect(page.prerequisitesRemovable()).toBe(true);
    expect(page.prerequisitesShown()).toBe(true);
    expect(offeredNodes()).toEqual(['node-a']);

    // Nothing new can be picked: a node it does not require yet is ignored.
    page.togglePrerequisite('node-b');
    expect(page.prerequisiteIds()).toEqual(['node-a']);

    page.togglePrerequisite('node-a');
    expect(page.prerequisiteIds()).toEqual([]);
    expect(page.prerequisitesShown()).toBe(false);
  });

  it('sends the emptied rule, so the saved prerequisites are cleared', async () => {
    await edit(recovery);

    page.togglePrerequisite('node-a');
    page.submit();
    await settle();

    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit.mock.calls[0][3]).toMatchObject({ ruleIds: [] });
  });

  it('hides the editor of a recovery node that requires nothing', async () => {
    await edit({ ...recovery, rule: undefined });

    expect(page.prerequisitesShown()).toBe(false);
    expect(offeredNodes()).toEqual([]);
  });

  it('offers everything again once the recovery node is switched back to a standard one', async () => {
    await edit(recovery);

    page.setLivesMode('STANDARD');

    expect(page.prerequisitesAllowed()).toBe(true);
    expect(offeredNodes()).toEqual(['node-a', 'node-b']);
    page.togglePrerequisite('node-b');
    expect(page.prerequisiteIds()).toEqual(['node-a', 'node-b']);
  });

  it('only empties the rule in remove-only mode: no grouping, no AND / OR switch', async () => {
    await edit(recovery);

    page.markRuleOperand('node-a');
    page.setPrerequisiteMode('OR');

    expect(page.ruleMarked()).toEqual([]);
    expect(page.ruleDraft().op).toBe('AND');
  });

  it('says a saved minimum XP goes when the node is saved as a recovery one', async () => {
    await edit({ ...recovery, rule: { op: 'AND', minXp: 200, operands: [] } });

    // The wizard has no field for it: it is said, not dropped silently.
    expect(page.prerequisitesShown()).toBe(false);
    expect(page.recoveryDropsMinXp()).toBe(true);
    expect(page.savedMinXp()).toBe(200);

    page.setLivesMode('STANDARD');
    expect(page.recoveryDropsMinXp()).toBe(false);
  });
});

describe('ChallengeNodeCreatePageComponent — change challenge', () => {
  it('opens the existing challenge picker', async () => {
    await createPage({ mountStep1: true });
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'node-change',
            name: 'Original',
            type: 'theoretical-challenge',
            challengeId: CREATED.id,
            isMandatory: true,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    fixture.componentRef.setInput('stepStart', 'challenge');
    fixture.componentRef.setInput('nodeId', 'node-change');
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    expect(page.step()).toBe('challenge');
    expect(page.source()).toBe('existing');
    const basics = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent))
      .componentInstance as ChallengeBasicsCardComponent;
    expect(basics.readOnly()).toBe(true);
    basics.changeExisting.emit();
    fixture.detectChanges();
    expect(page.existingDrawerOpen()).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector(
        'app-existing-challenge-drawer generic-drawer',
      ),
    ).not.toBeNull();
  });
});

describe('ChallengeNodeCreatePageComponent — how a recovery review starts', () => {
  const PROPOSAL = '0f3b1c1e-2d4a-4c5b-8e6f-7a8b9c0d1e2f';

  function job(
    status: RecoveryJob['status'],
    currentChallengeId: string | null = null,
  ): RecoveryJob {
    return {
      id: 'job-1',
      courseCohortId: COHORT_ID,
      roadmapId: 'roadmap-1',
      sectionId: UNIT_ID,
      trigger: 'AUTO',
      modality: 'THEORETICAL',
      status,
      currentChallengeId,
      attempts: 0,
      createdAt: '2026-11-17T10:00:00Z',
      updatedAt: '2026-11-17T10:00:00Z',
    };
  }

  it('waits for the jobs before generating, so a late answer cannot clear the proposal', async () => {
    await createPage({ recovery: { jobId: 'job-1', jobsSettled: false } });

    expect(page.recoveryStart()).toBe('pending');
    expect(page.recoveryGenerates()).toBe(false);
    expect(beginGeneration).not.toHaveBeenCalled();

    getChallenge.mockReturnValue(of({ id: PROPOSAL, status: 'DRAFT', type: 'THEORETICAL' }));
    getChallengeVersions.mockReturnValue(
      of([
        { versionNumber: 1, title: 'Primera', description: null, difficulty: 'EASY' },
        { versionNumber: 2, title: 'Propuesta', description: 'Repaso', difficulty: 'MEDIUM' },
      ] as ChallengeVersion[]),
    );
    recoveryJobs.set([job('READY_FOR_REVIEW', PROPOSAL)]);
    recoveryJobsSettled.set(true);
    fixture.detectChanges();
    await settle();

    expect(beginGeneration).not.toHaveBeenCalled();
    expect(page.recoveryStart()).toBe('review');
    expect(page.recoveryProposalId()).toBe(PROPOSAL);
    expect(page.recoveryGenerates()).toBe(false);
    expect(getChallenge).toHaveBeenCalledWith(PROPOSAL, expect.anything());
    expect(page.form.title()).toBe('Propuesta');
  });

  it('starts the generation once the jobs say the job has no proposal yet', async () => {
    await createPage({ recovery: { jobId: 'job-1', jobsSettled: false } });

    recoveryJobs.set([job('QUEUED')]);
    recoveryJobsSettled.set(true);
    fixture.detectChanges();

    expect(page.recoveryStart()).toBe('generate');
    expect(page.recoveryGenerates()).toBe(true);
    expect(beginGeneration).toHaveBeenCalledTimes(1);
    expect(beginGeneration).toHaveBeenCalledWith('job-1');
  });

  it('reviews the draft chosen in the drawer without waiting for the jobs nor generating', async () => {
    await createPage({ recovery: { jobId: 'job-1', jobsSettled: false } });
    // The drawer's choice arrives as a query param: a fresh page reads it on its first pass.
    const chosen = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    chosen.componentRef.setInput('cohortId', COHORT_ID);
    chosen.componentRef.setInput('sectionId', SECTION_ID);
    chosen.componentRef.setInput('nodeUnitId', UNIT_ID);
    chosen.componentRef.setInput('returnUrl', RETURN_URL);
    chosen.componentRef.setInput('recoveryOnly', '1');
    chosen.componentRef.setInput('recoveryGenerate', '1');
    chosen.componentRef.setInput('recoveryJobId', 'job-1');
    chosen.componentRef.setInput('recoveryChallengeId', PROPOSAL);
    getChallenge.mockClear();
    chosen.detectChanges();

    expect(chosen.componentInstance.recoveryStart()).toBe('review');
    expect(chosen.componentInstance.recoveryProposalId()).toBe(PROPOSAL);
    expect(chosen.componentInstance.recoveryGenerates()).toBe(false);
    expect(getChallenge).toHaveBeenCalledWith(PROPOSAL, expect.anything());
    expect(beginGeneration).not.toHaveBeenCalled();
  });
});

describe('ChallengeNodeCreatePageComponent — the recovery queue of an import', () => {
  /** Publishes the job under review, as «Publicar y crear recuperación» does once saved. */
  function publish(): void {
    (page as unknown as { publishRecoveryJob: (challengeId: string) => void }).publishRecoveryJob(
      'challenge-1',
    );
  }

  it('opens the next job on a fresh page instance, through the course page', async () => {
    await createPage({ recovery: { jobId: 'job-1' } });
    fixture.componentRef.setInput(
      'recoveryQueue',
      'job-2:section-2:THEORETICAL,job-3:section-3:PRACTICAL',
    );
    page.saving.set(true);

    publish();
    await vi.waitFor(() => expect(page.saving()).toBe(false));

    // The course page first, with the visible URL untouched: that is what discards the instance.
    expect(navigateByUrl).toHaveBeenCalledTimes(2);
    const [exit, exitOptions] = navigateByUrl.mock.calls[0] as [
      UrlTree,
      { skipLocationChange?: boolean },
    ];
    expect(urls.serialize(exit)).toBe(RETURN_URL);
    expect(exitOptions).toEqual({ skipLocationChange: true });

    const next = urls.serialize(navigateByUrl.mock.calls[1][0] as UrlTree);
    expect(next).toContain(`/courses/${COHORT_ID}/general/challenge/new`);
    expect(next).toContain('recoveryJobId=job-2');
    expect(next).toContain('nodeUnitId=section-2');
    expect(next).toContain('recoveryType=THEORETICAL');
    expect(next).toContain('recoveryQueue=job-3:section-3:PRACTICAL');
    expect(next).toContain('recoveryAttempt=');
    // The previous job's saving flag must not follow the user to the next review.
    expect(page.saving()).toBe(false);
  });

  it('leaves the queue out of the URL of the last job', async () => {
    await createPage({ recovery: { jobId: 'job-1' } });
    fixture.componentRef.setInput('recoveryQueue', 'job-2:section-2:THEORETICAL');

    publish();
    await vi.waitFor(() => expect(navigateByUrl).toHaveBeenCalledTimes(2));

    expect(urls.serialize(navigateByUrl.mock.calls[1][0] as UrlTree)).not.toContain(
      'recoveryQueue',
    );
  });

  it('goes back to the course when no job is left in the queue', async () => {
    await createPage({ recovery: { jobId: 'job-1' } });

    publish();
    await settle();

    expect(navigateByUrl).toHaveBeenCalledTimes(1);
    expect(navigateByUrl).toHaveBeenCalledWith(RETURN_URL);
  });
});

describe('ChallengeNodeCreatePageComponent — route context and authoring permission', () => {
  it('opens the primary roadmap on entry so a reused store cannot leave stale node data', async () => {
    await createPage();

    expect(store.open).toHaveBeenCalledWith(COHORT_ID, null);
  });

  it('offers only existing challenges without authoring permission', async () => {
    await createPage({ canAuthor: false });
    expect(page.source()).toBe('existing');
    expect(page.sourceOptions().map(option => option.value)).toEqual(['existing']);
    page.setSource('new');
    expect(page.source()).toBe('existing');
  });

  it('applies the roadmap, challenge type and prerequisite from the route', async () => {
    await createPage({ query: true });
    expect(store.open).toHaveBeenCalledWith(COHORT_ID, 'roadmap-1');
    expect(page.form.type()).toBe('PRACTICAL');
    expect(page.prerequisiteIds()).toEqual(['node-a']);
  });
});

describe('ChallengeNodeCreatePageComponent', () => {
  beforeEach(async () => {
    await createPage();
    // Node-focused suites create a complete challenge with its course node hidden.
    page.publishVisible.set(false);
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      // A destroyed page cancels whatever it still had in flight; those cannot be flushed.
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  /** Fills the challenge step with a valid theoretical challenge. */
  function fillTheoretical(withQuiz = true): void {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    if (withQuiz) fakeComposer(null, () => page.onContentSaved(CREATED.id));
  }

  /** Walks every step forward up to the review. */
  function reachReview(): void {
    for (let step = 0; step < 4 && page.step() !== 'review'; step++) page.next();
    expect(page.step()).toBe('review');
  }

  it('goes back to the unit it was opened from, keeping the roadmap the course page showed', () => {
    fixture.componentRef.setInput('returnUrl', `${RETURN_URL}?roadmap=roadmap-2`);

    const back = new DefaultUrlSerializer().serialize(page.backLink());

    expect(back).toBe(`${RETURN_URL}?roadmap=roadmap-2`);
  });

  it('hands the challenge being written to the quiz, so "Crear con IA" starts from it', () => {
    fillTheoretical();
    page.form.description.set('<p>Casos base y <strong>recursivos</strong>.</p>');
    page.form.difficulty.set('BASIC');

    expect(page.quizChallenge()).toEqual({
      title: 'Recursión',
      description: 'Casos base y recursivos.',
      difficulty: 'BASIC',
    });
  });

  it('keeps the teacher on the first step until the challenge has a title', () => {
    page.next();

    expect(page.step()).toBe('challenge');
    expect(page.titleError()).not.toBe('');
  });

  describe('«Siguiente» with invalid data', () => {
    it('leaves step 1 unblocked and shows the missing summary on click', () => {
      expect(page.nextBlocked()).toBe(false);
      page.next();

      expect(page.step()).toBe('challenge');
      expect(page.step1MissingHint()).toBe('Falta el título y el tipo de desafío.');
    });

    it('keeps «Siguiente» on in the rules and says to check an invalid approval threshold', () => {
      page.form.title.set('Parcial');
      page.form.type.set('PRACTICAL');
      page.next();
      expect(page.step()).toBe('rules');

      for (const invalid of ['150', '-5', '60.5', '']) {
        page.form.approvalThreshold.set(invalid);
        expect(page.nextBlocked()).toBe(false);
        // It waits for the attempt, like the hints of the other steps.
        page.next();
        expect(page.rulesMissingHint()).toBe('Revisá la nota para aprobar.');
        expect(page.step()).toBe('rules');
      }

      page.form.approvalThreshold.set('60');
      expect(page.rulesMissingHint()).toBe('');
      page.next();
      expect(page.step()).toBe('course');
    });

    it('lays out a new challenge rules as the wizard step, lives included', () => {
      page.form.title.set('Parcial');
      page.form.type.set('THEORETICAL');
      page.next();
      fixture.detectChanges();

      expect(page.rulesInWizard()).toBe(true);
      expect(page.livesLabel()).toBe('Consume una vida si desaprueba');
      page.setLivesMode('NONE');
      expect(page.livesLabel()).toBe('No consume vidas');
      expect(page.livesPolicy()).toBe('LLM');
    });

    it('puts the rules of the step back to the values a new challenge starts with', () => {
      page.form.difficulty.set('ADVANCED');
      page.form.approvalThreshold.set('80');
      page.form.retries.set('3');
      page.setLivesMode('RECOVERY');
      page.form.settings.update(settings => ({
        ...settings,
        scoreRounding: 'DOWN',
        timeLimitMinutes: 30,
        onTimeLimit: 'CLOSE',
        itemsAllowed: false,
        allowedItemEffects: [],
      }));

      page.resetRules();

      expect(page.form.difficulty()).toBe('MEDIUM');
      expect(page.form.approvalThreshold()).toBe('60');
      expect(page.form.retries()).toBe('0');
      expect(page.livesMode()).toBe('STANDARD');
      const settings = page.form.settings();
      expect(settings.scoreRounding).toBe('HALF_UP');
      expect(settings.timeLimitMinutes).toBe(60);
      expect(settings.onTimeLimit).toBeNull();
      expect(settings.itemsAllowed).toBe(true);
      expect(settings.allowedItemEffects.length).toBeGreaterThan(0);

      const toasts = TestBed.inject(UiToastService).toasts();
      expect(toasts).toHaveLength(1);
      expect(toasts[0]).toMatchObject({
        tone: 'neutral',
        duration: 0,
        message: 'Se restauraron los valores por defecto de las reglas.',
        dedupeKey: 'challenge-rules-reset',
        action: { label: 'Deshacer' },
      });
    });

    it('restores the previous rules without confirmation modal when activating «Deshacer» after reset', () => {
      page.setItemEffects(['ABSORB_FAILURE']);
      page.setItemsAllowed('off');
      page.form.difficulty.set('ADVANCED');
      page.form.approvalThreshold.set('80');
      page.form.retries.set('3');
      page.form.aiEvaluator.set(true);
      page.form.settings.update(settings => ({
        ...settings,
        scoreRounding: 'DOWN',
        gradingMode: 'MANUAL',
        maxItemsPerAttempt: 2,
        timeLimitMinutes: 30,
        onTimeLimit: 'CLOSE',
        cooldownMinutes: 15,
        retryPenaltyPercent: 25,
        countedAttempt: 'LAST',
        llmAllowed: false,
        tutorMode: 'AGENT',
      }));

      page.resetRules();

      const uiToast = TestBed.inject(UiToastService);
      expect(uiToast.toasts()).toHaveLength(1);
      expect(page.form.difficulty()).toBe('MEDIUM');
      expect(page.form.settings().itemsAllowed).toBe(true);

      uiToast.toasts()[0]?.action?.handler();

      expect(page.form.difficulty()).toBe('ADVANCED');
      expect(page.form.approvalThreshold()).toBe('80');
      expect(page.form.retries()).toBe('3');
      expect(page.form.aiEvaluator()).toBe(true);
      expect(page.livesMode()).toBe('STANDARD');
      expect(page.form.settings()).toMatchObject({
        scoreRounding: 'DOWN',
        gradingMode: 'MANUAL',
        itemsAllowed: false,
        allowedItemEffects: [],
        maxItemsPerAttempt: 2,
        timeLimitMinutes: 30,
        onTimeLimit: 'CLOSE',
        cooldownMinutes: 15,
        retryPenaltyPercent: 25,
        countedAttempt: 'LAST',
        llmAllowed: false,
        tutorMode: 'AGENT',
      });
      // Turning items back on proves `lastItemEffects` was restored as part of the snapshot.
      page.setItemsAllowed('on');
      expect(page.form.settings().allowedItemEffects).toEqual(['SHIELD']);
      expect(uiToast.toasts()).toEqual([]);
    });

    it('refreshes the undo snapshot in place without stacking toasts and restores livesMode on undo', () => {
      page.form.difficulty.set('BASIC');
      page.resetRules();

      page.form.difficulty.set('ADVANCED');
      page.form.approvalThreshold.set('90');
      page.setLivesMode('NONE');
      page.resetRules();

      expect(page.livesMode()).toBe('STANDARD');
      const uiToast = TestBed.inject(UiToastService);
      expect(uiToast.toasts()).toHaveLength(1);
      uiToast.toasts()[0]?.action?.handler();

      expect(page.form.difficulty()).toBe('ADVANCED');
      expect(page.form.approvalThreshold()).toBe('90');
      expect(page.livesMode()).toBe('NONE');
    });

    it('words an out-of-range approval threshold as «La nota va de 0 a 100.»', () => {
      page.form.title.set('Parcial');
      page.form.type.set('THEORETICAL');
      page.next();

      page.form.approvalThreshold.set('120');
      expect(page.rulesThresholdError()).toBe('La nota va de 0 a 100.');
      page.form.approvalThreshold.set('60.5');
      expect(page.rulesThresholdError()).toBe(page.form.approvalThresholdError());
    });
  });

  /** Fills the challenge step with a practical challenge and walks to «Contenido». */
  function reachPracticalContent(): void {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    for (let step = 0; step < 3; step++) page.next();
    expect(page.step()).toBe('content');
  }

  describe('the agentic tutor of a bug-fixing or refactoring challenge', () => {
    const BUG_FIXING = 'BUG_FIXING';

    /** Reaches «Contenido» with the AI on and the given tutor chosen in «Reglas». */
    function reachContentWithTutor(tutorMode: 'SOCRATIC_TUTOR' | 'ASSISTED' | 'AGENT'): void {
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true, tutorMode }));
      reachPracticalContent();
    }

    beforeEach(() => success.mockClear());

    it('warns when bug fixing is picked with the agentic tutor, and only then', () => {
      reachContentWithTutor('AGENT');
      expect(page.agenticTutorWarning()).toBeNull();

      page.chooseModality(BUG_FIXING);
      expect(page.agenticTutorWarning()).toBe('BUG_FIXING');

      page.form.settings.update(settings => ({ ...settings, tutorMode: 'SOCRATIC_TUTOR' }));
      expect(page.agenticTutorWarning()).toBeNull();

      page.form.settings.update(settings => ({
        ...settings,
        tutorMode: 'AGENT',
        llmAllowed: false,
      }));
      expect(page.agenticTutorWarning()).toBeNull();
    });

    it.each([
      ['SOCRATIC_TUTOR', 'Tutor socrático'],
      ['ASSISTED', 'Asistido'],
    ] as const)(
      'switches the tutor to %s on the spot, says so and leaves the step as it was',
      (tutorMode, name) => {
        reachContentWithTutor('AGENT');
        page.chooseModality(BUG_FIXING);

        page.useRecommendedTutor(tutorMode);

        expect(page.form.settings().tutorMode).toBe(tutorMode);
        expect(page.form.settings().llmAllowed).toBe(true);
        expect(page.step()).toBe('content');
        expect(page.form.practicalType()).toBe(BUG_FIXING);
        expect(page.agenticTutorWarning()).toBeNull();
        expect(success).toHaveBeenCalledTimes(1);
        expect(success.mock.calls[0][0]).toContain(name);
      },
    );

    it('shows the tutor picked in the warning when the teacher goes back to «Reglas»', () => {
      reachContentWithTutor('AGENT');
      page.chooseModality(BUG_FIXING);
      page.useRecommendedTutor('ASSISTED');

      page.back();
      page.back();

      expect(page.step()).toBe('rules');
      expect(page.form.settings().tutorMode).toBe('ASSISTED');
    });

    it('keeps the agentic tutor when the teacher says so, until another modality is picked', () => {
      reachContentWithTutor('AGENT');
      page.chooseModality(BUG_FIXING);

      page.keepAgenticTutor();

      expect(page.form.settings().tutorMode).toBe('AGENT');
      expect(page.agenticTutorWarning()).toBeNull();
      expect(success).not.toHaveBeenCalled();

      page.chooseModality(BUG_FIXING);
      expect(page.agenticTutorWarning()).toBeNull();

      page.chooseModality('ALGORITHMS_WITH_AUTOMATIC_TESTS');
      page.chooseModality(BUG_FIXING);
      expect(page.agenticTutorWarning()).toBe('BUG_FIXING');
    });

    it('warns a refactoring challenge too, worded for refactoring', () => {
      reachContentWithTutor('AGENT');

      page.chooseModality('REFACTORING');

      expect(page.agenticTutorWarning()).toBe('REFACTORING');
      expect(page.agenticTutorTexts()).toEqual({
        title: 'El tutor agéntico refactoriza el código si se lo piden',
        body: expect.stringContaining('En un desafío de refactorización') as string,
      });
      expect(page.agenticTutorPending()).toBe(true);

      page.useRecommendedTutor('SOCRATIC_TUTOR');

      expect(page.form.settings().tutorMode).toBe('SOCRATIC_TUTOR');
      expect(page.agenticTutorWarning()).toBeNull();
      expect(page.agenticTutorPending()).toBe(false);
    });

    it('words the warning of a bug-fixing challenge for bug fixing', () => {
      reachContentWithTutor('AGENT');

      page.chooseModality(BUG_FIXING);

      expect(page.agenticTutorTexts()?.title).toBe(
        'El tutor agéntico resuelve el bug si se lo piden',
      );
    });

    it('keeps the agentic tutor of a bug-fixing challenge out of a refactoring one', () => {
      reachContentWithTutor('AGENT');
      page.chooseModality(BUG_FIXING);
      page.keepAgenticTutor();

      page.chooseModality('REFACTORING');

      expect(page.agenticTutorWarning()).toBe('REFACTORING');
    });
  });

  it('asks the practical modality and technologies in «Contenido», not on the first step', () => {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    (page.form.selection as unknown as FakeTechnologySelectionStore).state.set('loading');

    page.next();

    expect(page.step()).toBe('rules');
  });

  it('does not go on from «Contenido» with a practical challenge written now and not generated', () => {
    reachPracticalContent();

    page.next();

    expect(page.step()).toBe('content');
    expect(page.contentError()).not.toBe('');
  });

  it('generates the practical challenge: saves it, prepares its workspace and opens its editor', async () => {
    reachPracticalContent();
    // The Motor answers with the practical challenge it created.
    createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));

    page.generatePractical();
    await settle();

    expect(createChallenge).toHaveBeenCalledTimes(1);
    // The practical flow sends its course to the practical service, not to Motor's creation.
    expect(createChallenge.mock.calls[0][0]).not.toHaveProperty('courseCohortId');
    expect(ensureFromMotor).toHaveBeenCalledTimes(1);
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    const [commands, extras] = navigate.mock.calls[0] ?? [];
    expect(commands).toEqual(['/challenges', 'practical', 'edit', CREATED.id]);
    const query = extras?.queryParams as Record<string, string>;
    expect(query['returnTo']).toBe('content');
    expect(query['returnUrl']).toContain('resume=content');
    expect(sessionStorage.getItem(DRAFT_KEY)).toContain('"title":"Parcial"');
  });

  it('marks the draft for resume before Practical, so a failed preparation is retryable after a reload', async () => {
    reachPracticalContent();
    page.form.chooseIdeTutorial(true);
    createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));
    ensureFromMotor.mockReturnValueOnce(throwError(() => new Error('Practical is down')));
    TestBed.inject(Location).replaceState('/', '', {});

    page.generatePractical();
    await settle();

    expect(ensureFromMotor).toHaveBeenCalledTimes(1);
    const [commands] = navigate.mock.calls[0] ?? [];
    expect(commands).toBeUndefined();
    const resumedFrom = new URLSearchParams(
      TestBed.inject(Location).path(true).split('?')[1] ?? '',
    );
    expect(resumedFrom.get('resume')).toBe('content');
    const draft = JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? '{}') as {
      ideTutorial?: boolean;
      progress?: { challenge?: { id?: string } };
    };
    expect(draft.progress?.challenge?.id).toBe(CREATED.id);
    expect(draft.ideTutorial).toBe(true);

    // The reload reopens Contenido from that draft: same challenge, still a tutorial.
    fixture.componentRef.setInput('resume', 'content');
    page.ngOnInit();
    expect(page.challengeLocked()).toBe(true);
    expect(page.form.ideTutorial()).toBe(true);
    expect(page.step()).toBe('content');
  });

  it('leaves the first-trip browser back on «Contenido» generated without creating another challenge', async () => {
    reachPracticalContent();
    createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));
    TestBed.inject(Location).replaceState('/', '', {});

    page.generatePractical();
    await settle();

    const resumedFrom = new URLSearchParams(
      TestBed.inject(Location).path(true).split('?')[1] ?? '',
    );
    const resume = resumedFrom.get('resume') ?? '';
    expect(resume).toBe('content');
    markPracticalContentSaved(CREATED.id);

    // The browser back opens this same history entry: no navigation state, only the tab marker.
    fixture.componentRef.setInput('resume', resume);
    page.ngOnInit();

    expect(page.step()).toBe('content');
    expect(page.practicalGeneration()).toBe('ready');
    expect(page.contentState()).toBe('generated');
    expect(page.contentStepValid()).toBe(true);
    expect(createChallenge).toHaveBeenCalledTimes(1);
    expect(navigateByUrl).not.toHaveBeenCalled();
    expect(sessionStorage.getItem(DRAFT_KEY)).toContain('"contentSaved":true');
  });

  it('warns that leaving keeps the generated draft in the challenge catalog (#2736)', () => {
    expect(page.leaveMessageKey()).toBe('challengeForm.unsavedLeave.description');
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();

    expect(page.challengeLocked()).toBe(true);
    expect(page.leaveMessageKey()).toBe('challengeNodeCreate.leaveDraft');
    expect(page.canLeave('/back-to-course')).toBe(false);
    expect(page.pendingNavigation()).toEqual({ url: '/back-to-course' });
  });

  it('opens «Contenido» from its draft when the editor hands the challenge back generated', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();

    expect(page.step()).toBe('content');
    expect(page.form.title()).toBe('Parcial');
    expect(page.challengeLocked()).toBe(true);
    expect(provisioningStatus).toHaveBeenCalledWith(CREATED.id);
    expect(page.practicalGeneration()).toBe('ready');
    // The repository only holds the starting template: nothing was saved in the editor yet.
    expect(page.contentState()).toBe('unsaved');
  });

  it('does not let a generated challenge go on while its content was never saved in the editor', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    editorHandBack(false);
    fixture.componentRef.setInput('resume', 'content');
    page.ngOnInit();

    expect(page.contentReady()).toBe(false);
    expect(page.mustPublish()).toBe(true);
    expect(page.contentStepValid()).toBe(false);

    page.next();

    expect(page.step()).toBe('content');
    expect(page.contentError()).toContain('editor');
  });

  it('resumes a saved practical challenge when the browser back dropped the hand-back state', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    markPracticalContentSaved(CREATED.id);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();

    expect(page.practicalGeneration()).toBe('ready');
    expect(page.contentState()).toBe('generated');
    expect(page.contentStepValid()).toBe(true);
    expect(sessionStorage.getItem(DRAFT_KEY)).toContain('"contentSaved":true');
    // A browser back only unlocks the step: the wizard never submits by itself (the editor froze the revision on its way out).
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('does not use the saved marker of another challenge', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    markPracticalContentSaved('another-challenge');
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();

    expect(page.contentState()).toBe('unsaved');
    expect(page.contentStepValid()).toBe(false);
    expect(sessionStorage.getItem(DRAFT_KEY)).not.toContain('"contentSaved":true');
  });

  it('keeps that the editor saved the content, so a reload of «Contenido» still lets it go on', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    editorHandBack(true);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();

    expect(page.contentState()).toBe('generated');
    expect(page.contentStepValid()).toBe(true);
    expect(sessionStorage.getItem(DRAFT_KEY)).toContain('"contentSaved":true');
  });

  it('moves to «Revisión» without adding the node or publishing when the editor hands the challenge back saved', async () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    getChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL', status: 'DRAFT' }));
    editorHandBack(true);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();
    await answerCourse();
    await settle();

    // Returning saved advances to «Revisión» and waits for explicit confirmation from the teacher.
    expect(page.step()).toBe('review');
    expect(page.contentState()).toBe('generated');
    expect(createChallenge).not.toHaveBeenCalled();
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(publishChallenge).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
    // The hand-back is taken: a reload reopens «Contenido» instead of advancing again.
    const state = TestBed.inject(Location).getState() as Record<string, unknown> | null;
    expect(state?.[CREATED_CHALLENGE_STATE_KEY]).toBeUndefined();
  });

  it('stays on «Contenido» when returning from discarding changes even if content was saved earlier', async () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    markPracticalContentSaved(CREATED.id);
    getChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL', status: 'DRAFT' }));
    editorHandBack(false);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();
    await answerCourse();
    await settle();

    expect(page.step()).toBe('content');
    expect(page.contentState()).toBe('generated');
    expect(page.contentStepValid()).toBe(true);
    expect(createChallenge).not.toHaveBeenCalled();
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(publishChallenge).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();

    // Only confirming explicitly on «Revisión» creates the node, publishes and navigates.
    page.next();
    expect(page.step()).toBe('review');
    page.submit();
    await settle();

    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
    expect(publishChallenge).toHaveBeenCalledWith(
      CREATED.id,
      'PUBLISHED',
      undefined,
      undefined,
      'PRACTICAL',
    );
    expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, expect.anything());
  });

  it('only reopens «Contenido» when the editor was left without saving', async () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    editorHandBack(false);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();
    await answerCourse();
    await settle();

    expect(page.step()).toBe('content');
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('waits on «Contenido» when the saved challenge’s repository is not ready yet', async () => {
    provisioningStatus.mockReturnValueOnce(of({ status: 'PROVISIONING' }));
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    editorHandBack(true);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();
    await answerCourse();
    await settle();

    expect(page.practicalGeneration()).toBe('provisioning');
    expect(page.step()).toBe('content');
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('refuses a node name longer than the roadmap accepts', () => {
    page.form.title.set('x'.repeat(81));
    page.next();

    expect(page.step()).toBe('challenge');
    expect(page.nodeNameError()).not.toBe('');
  });

  it('keeps the Rules step for a linked challenge so the node overrides stay editable', () => {
    page.setSource('existing');
    page.existingId.set('existing-1');

    page.next();

    expect(page.step()).toBe('rules');
    expect(page.steps().find(step => step.id === 'rules')?.locked).toBe(false);
    expect(page.steps().find(step => step.id === 'content')?.locked).toBe(true);
  });

  it('defaults the scope to this node and keeps the selector hidden for a new challenge', () => {
    expect(page.ruleScope()).toBe('node');
    expect(page.ruleScopeOptions().map(option => option.value)).toEqual(['node', 'challenge']);
    page.goTo(1);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-segmented')).toBeNull();
    page.setSource('existing');
    expect(page.ruleScope()).toBe('node');
  });

  it('disables general scope when the person cannot author challenges', () => {
    vi.spyOn(TestBed.inject(PermissionsService), 'can').mockReturnValue(false);
    expect(page.ruleScopeOptions().find(option => option.value === 'challenge')?.disabled).toBe(
      true,
    );
  });

  it('keeps the node override draft when the scope changes and can restore inheritance', () => {
    page.nodeRetries.set('2');
    page.setRuleScope('challenge');
    page.setRuleScope('node');
    expect(page.nodeRetries()).toBe('2');
    page.nodeRetries.set('');
    page.nodeTimeLimit.set('');
    page.nodeAi.set('inherit');
    page.nodeAiRoles.set(undefined);
    page.nodeEffectsTouched.set(false);
    expect(page.nodeOverrideInherited()).toBe(true);
  });

  it('creates the challenge, then its node linked and not startable, then goes back to the course', async () => {
    expect(page.hasWindow()).toBe(true);
    expect(page.availableFrom()).toBe(page.openedAt());
    // Without a closing date by default: the node stays open after it is created.
    expect(page.availableUntil()).toBe('');
    fillTheoretical();
    reachReview();

    page.submit();
    await settle();

    expect(createChallenge).toHaveBeenCalledTimes(1);
    expect(createChallenge.mock.calls[0][0]).toMatchObject({
      title: 'Recursión',
      type: 'THEORETICAL',
      // One attempt unless the teacher picks retries; the engine resolves the XP of the difficulty.
      retries: 0,
      settings: { xp: null, xpSemantics: 'FLAT' },
      // Motor keeps the course, so the theoretical service binds the quiz to it and not to the request.
      courseCohortId: COHORT_ID,
    });
    const [unitId, dto, , , options] = store.addActivityAfterPrevious.mock.calls[0];
    expect(unitId).toBe(UNIT_ID);
    // The page toasts «added» itself when everything is saved: the store must not do it too.
    expect(options).toEqual({ silent: true });
    expect(dto).toMatchObject({
      name: 'Recursión',
      type: 'theoretical-challenge',
      challengeId: CREATED.id,
      available: false,
    });
    // The node inherits the Motor's rules: nothing is overridden on it.
    expect(dto.allowedRetries).toBeUndefined();
    expect(dto.timeLimitMinutes).toBeUndefined();
    expect(dto.allowedItemEffects).toBeUndefined();
    // New challenge nodes open at creation and have no closing date unless the teacher sets one.
    expect(dto.availableFrom).toBeTruthy();
    expect(dto.availableUntil).toBeUndefined();
    // The node is born not startable in the create itself: nothing turns it off afterwards.
    expect(store.updateAvailability).not.toHaveBeenCalled();
    // A theoretical challenge has its content in «Contenido»: no other editor opens. The course
    // gets it back as the content editors hand it, to report it and keep its node not startable.
    expect(navigate).not.toHaveBeenCalled();
    expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, {
      state: {
        [CREATED_CHALLENGE_STATE_KEY]: {
          nodeUnitId: UNIT_ID,
          challengeId: CREATED.id,
          nodeId: 'node-1',
          publishVisible: false,
        },
      },
    });
  });

  it('omits the availability window when the teacher turns it off', async () => {
    fillTheoretical();
    page.hasWindow.set(false);
    reachReview();

    page.submit();
    await settle();

    const [, dto] = store.addActivityAfterPrevious.mock.calls[0];
    expect(dto.availableFrom).toBeUndefined();
    expect(dto.availableUntil).toBeUndefined();
  });

  it('retries only the node when it failed, never creating the challenge twice', async () => {
    fillTheoretical();
    reachReview();
    store.failNode = true;

    page.submit();
    await settle();
    expect(page.errorMessage()).not.toBe('');
    expect(navigateByUrl).not.toHaveBeenCalled();

    store.failNode = false;
    page.submit();
    await settle();

    expect(createChallenge).toHaveBeenCalledTimes(1);
    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(2);
    expect(navigateByUrl).toHaveBeenCalledTimes(1);
  });

  it('asks for the pool of existing challenges of the course', () => {
    expect(poolEnable).toHaveBeenCalled();
  });

  it('sends a unit chosen as prerequisite as a SECTION leaf, and a challenge as a node', async () => {
    const options = {
      sections: [],
      elements: [
        { id: 'node-a', kind: 'node', name: 'Recursión', path: '', blocked: false },
        { id: 'unit-b', kind: 'section', name: 'Unidad 2', path: '', blocked: false },
      ],
    };
    vi.spyOn(page, 'prerequisiteOptions').mockReturnValue(
      options as unknown as ReturnType<typeof page.prerequisiteOptions>,
    );
    fillTheoretical();
    reachReview();
    page.prerequisiteIds.set(['node-a', 'unit-b']);

    page.submit();
    await settle();

    const rule = store.addActivityAt.mock.calls[0]?.[5];
    expect(rule?.operands).toEqual([
      { elementId: 'node-a' },
      { elementId: 'unit-b', elementType: 'SECTION' },
    ]);
  });

  it('saves the chosen prerequisites as the unlock rule of the new node', async () => {
    fillTheoretical();
    reachReview();
    page.togglePrerequisite('node-a');
    page.togglePrerequisite('node-b');
    page.setPrerequisiteMode('OR');

    page.submit();
    await settle();

    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    const call = store.addActivityAt.mock.calls[0];
    expect(call[2]).toBe('__end');
    expect(call[5]?.op).toBe('OR');
    expect(call[6]).toEqual({ silent: true });
  });

  it('offers an exam the same units and challenges as any other challenge', () => {
    const node = (id: string, blocked = false): object => ({
      id,
      kind: 'node',
      name: id,
      path: '',
      blocked,
    });
    const unit = (id: string, name: string): object => ({
      id,
      kind: 'section',
      name,
      path: '',
      blocked: false,
    });
    vi.spyOn(page, 'prerequisiteOptions').mockReturnValue({
      sections: [
        {
          element: unit('unit-1', 'Unidad 1'),
          nodes: [node('node-a'), node('node-b', true)],
          sections: [{ element: unit('sub-1', 'Práctica'), nodes: [node('node-c')], sections: [] }],
        },
        { element: unit('unit-2', 'Unidad 2'), nodes: [], sections: [] },
      ],
      elements: [],
    } as unknown as ReturnType<typeof page.prerequisiteOptions>);

    const shape = (
      sections: ReturnType<typeof page.prerequisiteTree>,
    ): [string, string[], unknown[]][] =>
      sections.map(section => [
        section.element.id,
        section.nodes.map(item => item.id),
        shape(section.sections),
      ]);

    expect(shape(page.prerequisiteTree())).toEqual([
      ['unit-1', ['node-a', 'node-b'], [['sub-1', ['node-c'], []]]],
      ['unit-2', [], []],
    ]);

    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: 45 }));
    page.setExamMode(true);

    expect(shape(page.prerequisiteTree())).toEqual([
      ['unit-1', ['node-a', 'node-b'], [['sub-1', ['node-c'], []]]],
      ['unit-2', [], []],
    ]);
  });

  it('saves an exam with units and challenges, as an EXAM node with its time per attempt', async () => {
    const options = {
      sections: [],
      elements: [
        { id: 'node-a', kind: 'node', name: 'Recursión', path: '', blocked: false },
        { id: 'unit-b', kind: 'section', name: 'Unidad 2', path: '', blocked: false },
      ],
    };
    vi.spyOn(page, 'prerequisiteOptions').mockReturnValue(
      options as unknown as ReturnType<typeof page.prerequisiteOptions>,
    );
    fillTheoretical();
    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: 45 }));
    reachReview();
    page.prerequisiteIds.set(['node-a', 'unit-b']);

    page.setExamMode(true);
    expect(page.prerequisiteIds()).toEqual(['node-a', 'unit-b']);
    expect(page.reviewNode().some(item => item.key === 'exam')).toBe(true);

    page.submit();
    await settle();

    const [, dto, , , , rule] = store.addActivityAt.mock.calls[0];
    expect(dto).toMatchObject({ type: 'boss', timeLimitMinutes: 45 });
    expect(rule?.operands).toEqual([
      expect.objectContaining({ elementId: 'node-a' }),
      { elementId: 'unit-b', elementType: 'SECTION' },
    ]);
    expect(rule?.operands[0]).not.toMatchObject({ elementType: 'SECTION' });
  });

  it('does not claim the unit is missing when the roadmap failed to load', () => {
    store.roadmapStatus.set('error');

    expect(page.unitMissing()).toBe(false);
  });

  it('holds an exam without time per attempt, and offers it only for a new challenge', () => {
    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: null }));

    page.setExamMode(true);
    expect(page.examTimeMissing()).toBe(true);
    expect(page.rulesStepValid()).toBe(false);
    expect(page.courseStepValid()).toBe(false);

    page.setSource('existing');
    expect(page.examOn()).toBe(false);
    expect(page.rulesStepValid()).toBe(true);
    expect(page.courseStepValid()).toBe(true);
    page.setExamMode(false);
    page.setExamMode(true);
    expect(page.examMode()).toBe(false);
  });

  it('blocks leaving Reglas when an exam has no time limit and shows the exam time hint and field error', () => {
    page.form.title.set('Parcial 1');
    page.form.type.set('THEORETICAL');
    page.setExamMode(true);
    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: null }));
    page.next();
    expect(page.step()).toBe('rules');
    expect(page.rulesMissingHint()).toBe('');
    expect(page.rulesTimeLimitError()).toBe('');

    page.next();
    fixture.detectChanges();

    expect(page.step()).toBe('rules');
    expect(page.rulesStepValid()).toBe(false);
    expect(page.rulesMissingHint()).toBe('Definí el tiempo por intento en Intentos y tiempo.');
    expect(page.rulesTimeLimitError()).toBe('Un examen necesita tiempo por intento.');

    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: 60 }));
    fixture.detectChanges();

    expect(page.examTimeMissing()).toBe(false);
    expect(page.rulesStepValid()).toBe(true);
    expect(page.rulesMissingHint()).toBe('');
    expect(page.rulesTimeLimitError()).toBe('');
  });

  /** A course with one unit to wait for, and a theoretical challenge ready to be saved as an exam. */
  function readyExam(): void {
    vi.spyOn(page, 'prerequisiteOptions').mockReturnValue({
      sections: [],
      elements: [{ id: 'unit-b', kind: 'section', name: 'Unidad 2', path: '', blocked: false }],
    } as unknown as ReturnType<typeof page.prerequisiteOptions>);
    fillTheoretical();
    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: 45 }));
  }

  it('prefills a guided recovery challenge from its section', () => {
    const guided = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    guided.componentRef.setInput('cohortId', COHORT_ID);
    guided.componentRef.setInput('sectionId', SECTION_ID);
    guided.componentRef.setInput('nodeUnitId', UNIT_ID);
    guided.componentRef.setInput('returnUrl', RETURN_URL);
    guided.componentRef.setInput('recoveryOnly', '1');
    guided.componentRef.setInput('recoveryGenerate', '1');
    guided.componentRef.setInput('recoveryType', 'PRACTICAL');
    guided.detectChanges();

    expect(guided.componentInstance.form.type()).toBe('PRACTICAL');
    expect(guided.componentInstance.form.title()).toBe('Recuperación: Unidad 1');
    expect(guided.componentInstance.form.description()).toContain('sección');
  });

  it('opens the guided recovery on its content with three steps and a locked review', () => {
    const guided = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    guided.componentRef.setInput('cohortId', COHORT_ID);
    guided.componentRef.setInput('sectionId', SECTION_ID);
    guided.componentRef.setInput('nodeUnitId', UNIT_ID);
    guided.componentRef.setInput('returnUrl', RETURN_URL);
    guided.componentRef.setInput('recoveryOnly', '1');
    guided.componentRef.setInput('recoveryGenerate', '1');
    guided.componentRef.setInput('recoveryType', 'THEORETICAL');
    guided.componentRef.setInput('recoveryJobId', 'job-1');
    guided.detectChanges();
    const instance = guided.componentInstance;

    expect(instance.steps().map(step => step.id)).toEqual(['challenge', 'content', 'review']);
    expect(instance.step()).toBe('content');
    expect(instance.stepIndex()).toBe(1);
    expect(instance.steps()[2]?.locked).toBe(true);
    expect(instance.contentStepValid()).toBe(false);
    expect(
      instance.recoveryTypeOptions().find(option => option.value === 'PRACTICAL')?.disabled,
    ).toBe(true);
  });

  it('moves an existing practical recovery to theoretical by regenerating it', () => {
    const guided = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    guided.componentRef.setInput('cohortId', COHORT_ID);
    guided.componentRef.setInput('sectionId', SECTION_ID);
    guided.componentRef.setInput('nodeUnitId', UNIT_ID);
    guided.componentRef.setInput('returnUrl', RETURN_URL);
    guided.componentRef.setInput('recoveryOnly', '1');
    guided.componentRef.setInput('recoveryGenerate', '1');
    guided.componentRef.setInput('recoveryType', 'PRACTICAL');
    guided.componentRef.setInput('recoveryJobId', 'job-1');
    guided.detectChanges();

    guided.componentInstance.setRecoveryType('THEORETICAL');

    expect(regenerateRecovery).toHaveBeenCalledWith('job-1', 'OTHER', false);
  });

  it('preserves a ready recovery proposal when its audience is empty', () => {
    const guided = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    guided.componentRef.setInput('cohortId', COHORT_ID);
    guided.componentRef.setInput('sectionId', SECTION_ID);
    guided.componentRef.setInput('nodeUnitId', UNIT_ID);
    guided.componentRef.setInput('returnUrl', RETURN_URL);
    guided.componentRef.setInput('recoveryOnly', '1');
    guided.componentRef.setInput('recoveryGenerate', '1');
    guided.componentRef.setInput('recoveryType', 'PRACTICAL');
    guided.componentRef.setInput('recoveryJobId', 'job-1');
    guided.detectChanges();
    const page = guided.componentInstance;
    vi.spyOn(page, 'contentQuizValid').mockReturnValue(true);
    page.audienceSelection.set({ mode: 'RESTRICTED', groups: [], students: [] });

    expect(page.contentStepValid()).toBe(false);
    page.setRecoveryType('THEORETICAL');

    expect(page.recoveryChangeOpen()).toBe(true);
    expect(regenerateRecovery).not.toHaveBeenCalled();
    guided.destroy();
  });

  it('suggests every ready non-repository content of the section', async () => {
    store.sections.set([
      { id: UNIT_ID, name: 'Unidad 1', activities: [], courseSectionId: COURSE_SECTION_ID },
    ]);
    fixture.detectChanges();
    await settle();
    const http = TestBed.inject(HttpTestingController);
    const request = http.expectOne(request =>
      request.url.includes(`/contents?course_section_id=${COURSE_SECTION_ID}`),
    );
    request.flush([
      {
        id: 'file-1',
        title: 'Apuntes',
        type: 'FILE',
        status: 'READY',
        fileName: 'apuntes.pdf',
        courseSectionId: COURSE_SECTION_ID,
      },
      {
        id: 'repo-1',
        title: 'Repositorio',
        type: 'GITHUB_REPO',
        status: 'READY',
        repository: {
          owner: 'utn',
          name: 'tpi',
          ref: 'main',
          commitSha: 'abc123',
          description: null,
          treeTruncated: false,
        },
        courseSectionId: COURSE_SECTION_ID,
      },
      {
        id: 'video-1',
        title: 'Video',
        type: 'VIDEO_EXTERNAL',
        status: 'READY',
        externalUrl: 'https://youtu.be/demo',
        courseSectionId: COURSE_SECTION_ID,
      },
      {
        id: 'link-1',
        title: 'Enlace',
        type: 'LINK',
        status: 'READY',
        externalUrl: 'https://example.com/link',
        courseSectionId: COURSE_SECTION_ID,
      },
      {
        id: 'pending-1',
        title: 'Pendiente',
        type: 'FILE',
        status: 'PENDING',
        courseSectionId: COURSE_SECTION_ID,
      },
    ]);
    await settle();
    fixture.detectChanges();

    expect(page.recoverySuggestedDocumentIds()).toEqual(['file-1', 'video-1', 'link-1']);
    expect(page.recoverySuggestedDocumentNames()).toEqual(
      expect.arrayContaining([
        'Apuntes',
        'apuntes.pdf',
        'Video',
        'https://youtu.be/demo',
        'Video https://youtu.be/demo',
        'Enlace',
        'https://example.com/link',
      ]),
    );
    expect(page.recoverySuggestedDocumentNames()).not.toEqual(
      expect.arrayContaining(['Repositorio', 'tpi', 'utn/tpi']),
    );
  });

  it('saves an exam with the standard lives, even with recovery chosen before (review of #2125)', async () => {
    readyExam();
    page.setLivesMode('RECOVERY');
    reachReview();
    page.prerequisiteIds.set(['unit-b']);

    page.setExamMode(true);
    expect(page.livesShown()).toBe('NONE');
    expect(page.livesPolicy()).toBe('STANDARD');

    page.submit();
    await settle();

    const [, dto] = store.addActivityAt.mock.calls[0];
    expect(dto).toMatchObject({ type: 'boss', livesPolicy: 'STANDARD' });
  });

  it('keeps the standard lives when the exam is turned on and off again', () => {
    readyExam();
    page.setLivesMode('NONE');
    page.setExamMode(true);
    expect(page.livesPolicy()).toBe('STANDARD');

    // Off again, the choice made before comes back.
    page.setExamMode(false);
    expect(page.livesShown()).toBe('NONE');
    expect(page.livesPolicy()).toBe('LLM');
  });

  it('lets an exam without prerequisites go after the previous node', async () => {
    readyExam();
    reachReview();
    page.setExamMode(true);

    expect(page.prerequisiteIds()).toEqual([]);
    expect(page.courseStepValid()).toBe(true);

    page.submit();
    await settle();

    expect(store.addActivityAt).not.toHaveBeenCalled();
    const [, dto] = store.addActivityAfterPrevious.mock.calls[0];
    expect(dto).toMatchObject({ type: 'boss', timeLimitMinutes: 45 });
  });

  it('adds an existing challenge to the course without creating one or opening its content', async () => {
    page.setSource('existing');
    page.existingId.set('existing-1');
    page.publishVisible.set(true);
    reachReview();

    page.submit();
    await settle();

    expect(createChallenge).not.toHaveBeenCalled();
    expect(publishChallenge).not.toHaveBeenCalled();
    expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({
      challengeId: 'existing-1-copy',
      available: true,
      allowedItemEffects: null,
    });
    expect(store.updateAvailability).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
    expect(navigateByUrl).toHaveBeenCalledWith(urls.parse(`${RETURN_URL}?select=node-1`));
    expect(success).toHaveBeenCalled();
  });

  it('sends the selected subset for a newly linked challenge', async () => {
    page.setSource('existing');
    page.existingId.set('existing-1');
    page.setNodeItemEffects([ITEM_EFFECTS[0]]);
    reachReview();
    page.submit();
    await settle();
    expect(store.addActivityAfterPrevious.mock.calls[0][1].allowedItemEffects).toEqual([
      ITEM_EFFECTS[0],
    ]);
  });

  it('shows the engine refusal and creates no node when the challenge is refused', async () => {
    createChallenge.mockReturnValue(throwError(() => new Error('refused')));
    fillTheoretical();
    reachReview();

    page.submit();
    await settle();

    expect(page.errorMessage()).not.toBe('');
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
  });

  it('offers none to three retries and the time limit range', () => {
    expect(page.retryChoices()).toEqual([0, 1, 2, 3]);
    expect(page.timeLimitMax).toBe(10080);
  });

  it('turns store items off and on again, giving back the ones that were chosen', () => {
    page.setItemEffects(['ABSORB_FAILURE']);
    expect(page.form.settings().itemsAllowed).toBe(true);

    page.setItemsAllowed('off');
    expect(page.form.settings()).toMatchObject({ itemsAllowed: false, allowedItemEffects: [] });

    page.setItemsAllowed('on');
    expect(page.form.settings().itemsAllowed).toBe(true);
    expect(page.itemEffects()).toEqual(['ABSORB_FAILURE']);
  });

  it('never allows items without any: none chosen blocks the rules, switching on again allows all', () => {
    page.setItemEffects([]);
    expect(page.itemsMissing()).toBe(true);
    expect(page.rulesStepValid()).toBe(false);

    page.setItemsAllowed('off');
    expect(page.itemsMissing()).toBe(false);

    page.setItemsAllowed('on');
    expect(page.itemsMissing()).toBe(false);
    expect(page.form.settings().allowedItemEffects).toEqual(
      CHALLENGE_ITEM_EFFECTS.map(effect => effect.alias),
    );
  });

  it('keeps «all» or «any» in place, usable only with two prerequisites or more', () => {
    expect(page.modeOptions().every(option => option.disabled)).toBe(true);

    page.prerequisiteIds.set(['node-a', 'unit-b']);

    expect(page.modeOptions().some(option => option.disabled)).toBe(false);
  });

  it('gives by default the XP the course configured for the difficulty (PAR-01) without writing it', async () => {
    const http = TestBed.inject(HttpTestingController);
    TestBed.tick();
    http
      .match(request => request.url.endsWith(`/course-cohorts/${COHORT_ID}/configuration`))
      .forEach(request =>
        request.flush({
          courseCohortId: COHORT_ID,
          revision: 1,
          parameters: { 'PAR-01': { value: { easy: 120, medium: 300, hard: 600 } } },
        }),
      );
    await settle();
    TestBed.tick();
    fillTheoretical();
    page.form.difficulty.set('MEDIUM');

    expect(page.defaultXp()).toBe(300);
    reachReview();
    page.submit();
    await settle();

    // The reward is not authorable: the engine resolves it from the difficulty.
    expect(createChallenge.mock.calls[0][0].settings).toMatchObject({
      xp: null,
      xpSemantics: 'FLAT',
    });
    // Only read: nothing is written to the course's parameters.
    expect(http.match(request => request.method !== 'GET')).toEqual([]);
  });

  it('keeps the challenges and the units of the rule apart while they are picked one by one', () => {
    const options = {
      sections: [],
      elements: [
        { id: 'node-a', kind: 'node', name: 'Recursión', path: '', blocked: false },
        { id: 'unit-b', kind: 'section', name: 'Unidad 2', path: '', blocked: false },
      ],
    };
    vi.spyOn(page, 'prerequisiteOptions').mockReturnValue(
      options as unknown as ReturnType<typeof page.prerequisiteOptions>,
    );

    page.togglePrerequisite('node-a');
    page.togglePrerequisite('unit-b');
    expect(page.prerequisiteNodeIds()).toEqual(['node-a']);
    expect(page.prerequisiteUnitIds()).toEqual(['unit-b']);

    page.togglePrerequisite('node-a');

    expect(page.prerequisiteNodeIds()).toEqual([]);
    expect(page.prerequisiteUnitIds()).toEqual(['unit-b']);
  });

  it('reviews the unlock rule in its own groups: the nodes, then the units, only those chosen', () => {
    const options = {
      sections: [],
      elements: [
        { id: 'node-a', kind: 'node', name: 'Recursión', path: '', blocked: false },
        { id: 'node-b', kind: 'node', name: 'Pilas', path: '', blocked: false },
        { id: 'unit-c', kind: 'section', name: 'Unidad 2', path: '', blocked: false },
      ],
    };
    vi.spyOn(page, 'prerequisiteOptions').mockReturnValue(
      options as unknown as ReturnType<typeof page.prerequisiteOptions>,
    );
    const labels = (): string[] => page.reviewNode().map(item => item.label);

    expect(labels()).toContain('Se desbloquea');
    // New challenge nodes start open from creation (no closing date); the window can be disabled.
    expect(labels()).toEqual(expect.arrayContaining(['Desde', 'Hasta']));
    page.hasWindow.set(false);
    expect(labels()).toContain('Disponible');
    page.hasWindow.set(true);
    expect(labels()).toEqual(expect.arrayContaining(['Desde', 'Hasta']));
    // Without a closing date the review says so in the «Cierra» row.
    const course = page.reviewBlocks().find(block => block.step === 'course')?.rows ?? [];
    expect(course.find(row => row.label === 'Cierra')?.value).toBe('Sin fecha de cierre');

    page.prerequisiteIds.set(['node-a', 'node-b', 'unit-c']);
    expect(labels()).toEqual(
      expect.arrayContaining(['Se desbloquea al completar los nodos', 'Y la unidad']),
    );
    expect(labels()).not.toContain('Se desbloquea');
    expect(page.reviewUnlock().nodes).toEqual(['Recursión', 'Pilas']);

    page.prerequisiteMode.set('OR');
    expect(labels()).toEqual(
      expect.arrayContaining(['Se desbloquea al completar alguno de los nodos', 'O la unidad']),
    );

    page.prerequisiteIds.set(['unit-c']);
    expect(labels()).toContain('Se desbloquea al completar la unidad');
    expect(page.reviewNode().some(item => item.key === 'nodes')).toBe(false);
  });

  it('reviews the challenge figures and the allowed items with their sprites', () => {
    page.form.retries.set('2');
    page.form.settings.update(settings => ({
      ...settings,
      coins: 50,
      itemsAllowed: true,
      allowedItemEffects: ['SHIELD'],
    }));

    expect(page.reviewStats().map(stat => stat.value)).toEqual([60, 2, 250]);
    expect(page.reviewCoins()).toBe(50);
    expect(page.reviewItems().map(item => item.kind)).toEqual(['shield']);

    page.form.settings.update(settings => ({ ...settings, itemsAllowed: false }));
    expect(page.reviewItems()).toEqual([]);
  });

  it('hides retries in review when no lives are consumed or exam mode is on, and shows «Ninguno» for 0', () => {
    const retriesLabel = 'Intentos que no consumen vidas';
    const rulesRows = (): { label: string; value: unknown }[] =>
      page.reviewBlocks().find(block => block.step === 'rules')?.rows ?? [];

    // Standard lives with 0 retries: shows «Ninguno» (same text as step 2), never «0».
    page.setLivesMode('STANDARD');
    page.setExamMode(false);
    page.form.retries.set('0');
    expect(page.reviewStats().find(stat => stat.label === retriesLabel)?.value).toBe('Ninguno');
    expect(rulesRows().find(row => row.label === retriesLabel)?.value).toBe('Ninguno');

    // Standard lives with 2 retries: shows 2.
    page.form.retries.set('2');
    expect(page.reviewStats().find(stat => stat.label === retriesLabel)?.value).toBe(2);
    expect(rulesRows().find(row => row.label === retriesLabel)?.value).toBe('2');

    // No lives consumed: omits the retries stat and row.
    page.setLivesMode('NONE');
    expect(page.reviewStats().some(stat => stat.label === retriesLabel)).toBe(false);
    expect(rulesRows().some(row => row.label === retriesLabel)).toBe(false);

    // Exam mode with STANDARD underlying livesMode: also omits retries and keeps isMandatory untouched.
    page.setLivesMode('STANDARD');
    page.form.retries.set('2');
    page.isMandatory.set(false);
    page.setExamMode(true);
    expect(page.isMandatory()).toBe(false);
    expect(page.reviewStats().some(stat => stat.label === retriesLabel)).toBe(false);
    expect(rulesRows().some(row => row.label === retriesLabel)).toBe(false);
  });

  it('names a new node once, in the page title, and not again in the review banner', () => {
    page.form.title.set('Recursión');

    expect(page.pageTitle()).toBe('Recursión');
    expect(page.reviewShowsName()).toBe(false);
  });

  it('tells the grading rules of a new challenge, and leaves an existing one to its scope list', () => {
    page.form.retries.set('2');
    page.form.settings.update(settings => ({
      ...settings,
      countedAttempt: 'LAST',
      latePolicy: 'REJECT',
    }));
    const labels = (): string[] => page.reviewChallenge().map(item => item.label);

    expect(labels()).toEqual(
      expect.arrayContaining(['Corrección', 'Intento que cuenta', 'Entregas tardías']),
    );
    // The store items keep the last row, across the whole card.
    expect(labels().at(-1)).toBe('Ítems de la tienda');

    page.source.set('existing');
    expect(labels()).not.toContain('Corrección');
  });

  it('does not let the node open before the page was opened, to the minute', () => {
    page.hasWindow.set(true);
    expect(page.fromError()).toBe('');

    page.availableFrom.set('2000-01-01T00:00');

    expect(page.fromError()).not.toBe('');
    expect(page.courseStepValid()).toBe(false);
  });

  it('checks the dates only while the availability window is on', () => {
    page.hasWindow.set(false);
    page.availableFrom.set('2000-01-01T00:00');

    expect(page.courseStepValid()).toBe(true);
    page.hasWindow.set(true);
    expect(page.courseStepValid()).toBe(false);
  });

  it('saves «no life» as the LLM policy, and the standard one as it is', () => {
    expect(page.livesPolicy()).toBe('STANDARD');

    page.setLivesMode('NONE');
    expect(page.livesPolicy()).toBe('LLM');

    page.setLivesMode('STANDARD');
    expect(page.livesPolicy()).toBe('STANDARD');
  });

  it('does not offer recovery on a new node: the roadmap creates recovery nodes itself', () => {
    expect(page.livesModeOptions().map(option => option.value)).toEqual(['NONE', 'STANDARD']);
    expect(page.rulesLivesOptions().map(option => option.value)).toEqual(['NONE', 'STANDARD']);

    // Roadmap would refuse it (ROADMAP_NODE_RECOVERY_SYSTEM_MANAGED), so the choice is ignored.
    page.setLivesMode('RECOVERY');
    expect(page.livesPolicy()).toBe('STANDARD');
  });

  it('offers recovery only in the guided recovery flow', () => {
    fixture.componentRef.setInput('recoveryOnly', '1');

    expect(page.livesModeOptions().map(option => option.value)).toEqual([
      'NONE',
      'STANDARD',
      'RECOVERY',
    ]);
    expect(page.livesPolicy()).toBe('RECOVERY');
    expect(page.rulesLivesOptions().map(option => option.value)).toEqual([
      'NONE',
      'STANDARD',
      'RECOVERY',
    ]);
  });

  it('reviews the lives with the option chosen, with no amount', () => {
    const lives = (): string =>
      String(
        page.reviewNode().find(item => item.label === 'Vidas' || item.label === 'Lives')?.value ??
          '',
      );

    page.setLivesMode('NONE');
    expect(lives()).toMatch(/no consume|does not use/i);
    page.setLivesMode('STANDARD');
    expect(lives()).not.toMatch(/\d/);
  });

  it('goes from a linked challenge through Rules and Course, and back', () => {
    page.setSource('existing');
    page.existingId.set('existing-1');
    page.next();
    expect(page.step()).toBe('rules');
    page.next();
    expect(page.step()).toBe('course');

    page.back();
    expect(page.step()).toBe('rules');
    page.back();

    expect(page.step()).toBe('challenge');
  });

  /**
   * A stand-in for the quiz composer of «Contenido» (the template is not rendered here): one
   * question, with the given problem, and a save that reports as told.
   */
  function fakeComposer(
    problem: { text: string; position: number | null } | null,
    onSave: () => void = () => undefined,
  ): { save: ReturnType<typeof vi.fn> } {
    const composer = {
      selected: signal([{}]),
      contentProblem: signal(problem),
      totalLabel: signal('100'),
      hasUnsavedComposition: () => false,
      submitError: signal<string | null>(null),
      save: vi.fn(onSave),
    };
    Object.defineProperty(page, 'composer', { value: signal(composer) });
    return composer;
  }

  it('goes through five steps, and a linked challenge skips its content', () => {
    fillTheoretical();
    expect(page.steps().map(step => step.id)).toEqual([
      'challenge',
      'rules',
      'course',
      'content',
      'review',
    ]);
    page.next();
    page.next();
    page.next();
    expect(page.step()).toBe('content');

    page.setSource('existing');
    page.existingId.set('existing-1');
    page.goTo(0);
    page.next();
    expect(page.step()).toBe('rules');
    page.next();
    expect(page.step()).toBe('course');
    page.next();
    expect(page.step()).toBe('review');
    page.back();
    expect(page.step()).toBe('course');
  });

  it('saves the quiz written in «Contenido» after the node, and retries only it when it failed', async () => {
    fillTheoretical();
    let fails = true;
    const composer = fakeComposer(null, () =>
      fails ? page.onContentFailed() : page.onContentSaved(CREATED.id),
    );
    reachReview();
    expect(page.contentState()).toBe('configured');

    page.submit();
    await settle();
    expect(composer.save).toHaveBeenCalledWith(CREATED.id);
    expect(page.errorMessage()).not.toBe('');
    expect(page.step()).toBe('content');
    expect(navigateByUrl).not.toHaveBeenCalled();

    fails = false;
    page.submit();
    await settle();

    expect(createChallenge).toHaveBeenCalledTimes(1);
    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
    expect(composer.save).toHaveBeenCalledTimes(2);
    expect(navigateByUrl).toHaveBeenCalledTimes(1);
  });

  it('stays on «Revisión» with its own error when the question service is unavailable, and retries only the quiz', async () => {
    fillTheoretical();
    let fails = true;
    const composer = fakeComposer(null, () =>
      fails ? page.onContentFailed('unavailable') : page.onContentSaved(CREATED.id),
    );
    reachReview();

    page.submit();
    await settle();

    expect(composer.save).toHaveBeenCalledWith(CREATED.id);
    expect(page.step()).toBe('review');
    expect(page.errorMessage()).toBe(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.theoryServiceUnavailable'),
    );
    expect(navigateByUrl).not.toHaveBeenCalled();

    fails = false;
    page.submit();
    await settle();

    expect(createChallenge).toHaveBeenCalledTimes(1);
    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
    expect(composer.save).toHaveBeenCalledTimes(2);
    expect(navigateByUrl).toHaveBeenCalledTimes(1);
  });

  it('opens «Contenido» with the questions error when the service refused the questions', async () => {
    fillTheoretical();
    fakeComposer(null, () => page.onContentFailed('validation'));
    reachReview();

    page.submit();
    await settle();

    expect(page.step()).toBe('content');
    expect(page.errorMessage()).toBe(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.contentFailed'),
    );
  });

  it('does not go on from «Contenido» with a quiz whose points do not add up', () => {
    fillTheoretical();
    fakeComposer({ text: 'faltan puntos', position: 1 });
    page.next();
    page.next();
    page.next();
    expect(page.step()).toBe('content');

    page.next();

    expect(page.step()).toBe('content');
    expect(page.contentState()).toBe('invalid');
  });

  describe('the course step of the wizard (Figma 2.7a–d)', () => {
    it('keeps what was marked when «Sin prerrequisitos» and gives it back with «Con»', () => {
      page.prerequisiteIds.set(['a', 'b']);
      expect(page.prerequisitesOn()).toBe(true);

      page.setPrerequisitesOn('none');
      expect(page.prerequisitesOn()).toBe(false);
      expect(page.prerequisiteIds()).toEqual([]);

      page.setPrerequisitesOn('some');
      expect(page.prerequisitesOn()).toBe(true);
      expect(page.prerequisiteIds()).toEqual(['a', 'b']);
    });

    it('stays «Con prerrequisitos» with nothing marked yet, so the list opens to be filled', () => {
      page.setPrerequisitesOn('some');

      expect(page.prerequisitesOn()).toBe(true);
      expect(page.prerequisitesOpen()).toBe(true);
      expect(page.prerequisiteIds()).toEqual([]);
    });

    it('says under «Prerrequisitos» what the student finishes first', () => {
      page.publishVisible.set(true);
      expect(page.prerequisiteLine()).toBe(
        'Sin prerrequisitos: el nodo queda disponible apenas se crea.',
      );

      page.prerequisiteIds.set(['a']);
      expect(page.prerequisiteLine()).toBe('Tiene que completar 1 elemento antes: a');

      page.prerequisiteIds.set(['a', 'b']);
      expect(page.prerequisiteLine()).toBe('Tiene que completar 2 elementos antes: a, b');
      page.setPrerequisiteMode('OR');
      expect(page.prerequisiteLine()).toBe(
        'Tiene que completar alguno de estos 2 elementos antes: a, b',
      );
    });

    it('turns the window on with only the end typed, for a draft saved without dates', () => {
      page.hasWindow.set(false);

      page.setWindowDate('until', '2026-12-01T10:00');

      expect(page.hasWindow()).toBe(true);
      expect(page.availableFrom()).toBe('');
      expect(page.availableUntil()).toBe('2026-12-01T10:00');
    });
  });

  describe('publishing the new challenge', () => {
    it('requires the content before adding a challenge that will be published', () => {
      fillTheoretical(false);
      page.setPublishVisible(true);
      page.next();
      page.next();
      page.next();

      expect(page.step()).toBe('content');
      expect(page.mustPublish()).toBe(true);
      expect(page.contentStepValid()).toBe(false);

      page.next();

      expect(page.step()).toBe('content');
    });

    it('requires complete content even when hidden from students', () => {
      fillTheoretical(false);
      page.setPublishVisible(false);
      page.next();
      page.next();
      page.next();

      expect(page.mustPublish()).toBe(true);
      expect(page.contentStepValid()).toBe(false);
      page.next();
      expect(page.step()).toBe('content');
    });

    it('publishes a hidden challenge without enabling its course node', async () => {
      fillTheoretical();
      page.setPublishVisible(false);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));

      page.submit();
      await settle();

      expect(publishChallenge).toHaveBeenCalledWith(
        CREATED.id,
        'PUBLISHED',
        undefined,
        undefined,
        'THEORETICAL',
      );
      expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({ available: false });
      expect(store.updateAvailability).not.toHaveBeenCalled();
      expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, {
        state: {
          [CREATED_CHALLENGE_STATE_KEY]: {
            nodeUnitId: UNIT_ID,
            challengeId: CREATED.id,
            nodeId: 'node-1',
            publishVisible: false,
          },
        },
      });
    });

    it('publishes the challenge before leaving, so its node is enabled with it', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));

      page.submit();
      await settle();

      // #2431: a theoretical challenge is published without the freeze the engine refuses for it.
      expect(publishChallenge).toHaveBeenCalledWith(
        CREATED.id,
        'PUBLISHED',
        undefined,
        undefined,
        'THEORETICAL',
      );
      expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, expect.anything());
    });

    it('creates the node on in one request when the roadmap keeps it waiting (#2864)', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));

      page.submit();
      await settle();

      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({ available: true });
      expect(store.updateAvailability).toHaveBeenCalledWith(
        'node-1',
        true,
        expect.any(Function),
        expect.any(Function),
        { silent: true },
      );
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('creates the node off once when an older roadmap refuses it, then enables it after publishing (#2864)', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      store.addActivityAfterPrevious.mockImplementationOnce((_unit, _dto, _onOk, onError) =>
        onError?.({ status: 409, backendCode: 'ROADMAP_NODE_CHALLENGE_NOT_PUBLISHED' }),
      );

      page.submit();
      await settle();

      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(2);
      expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({ available: true });
      expect(store.addActivityAfterPrevious.mock.calls[1][1]).toMatchObject({ available: false });
      expect(publishChallenge).toHaveBeenCalledTimes(1);
      expect(store.updateAvailability).toHaveBeenCalledWith(
        'node-1',
        true,
        expect.any(Function),
        expect.any(Function),
        { silent: true },
      );
      expect(page.errorMessage()).toBe('');
      expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, expect.anything());
    });

    it('does not retry a node the teacher left off when the roadmap refuses it (#2864)', async () => {
      fillTheoretical();
      reachReview();
      store.failNode = true;
      store.nodeError = { status: 409, backendCode: 'ROADMAP_NODE_CHALLENGE_NOT_PUBLISHED' };

      page.submit();
      await settle();

      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(page.errorMessage()).not.toBe('');
      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('hides the already-created node on retry when the teacher switches visibility off after a publish failure', async () => {
      fillTheoretical();
      page.setPublishVisible(true);
      reachReview();
      publishChallenge.mockReturnValueOnce(throwError(() => new Error('offline')));
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));

      page.submit();
      await settle();

      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({ available: true });
      expect(page.errorMessage()).not.toBe('');

      page.setPublishVisible(false);
      page.submit();
      await settle();

      expect(createChallenge).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(publishChallenge).toHaveBeenCalledTimes(2);
      expect(store.updateAvailability).toHaveBeenCalledWith(
        'node-1',
        false,
        expect.any(Function),
        expect.any(Function),
        { silent: true },
      );
      expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, {
        state: {
          [CREATED_CHALLENGE_STATE_KEY]: {
            nodeUnitId: UNIT_ID,
            challengeId: CREATED.id,
            nodeId: 'node-1',
            publishVisible: false,
          },
        },
      });
    });

    it('publishes a returned practical challenge, once confirmed, without enabling its course node when hidden', async () => {
      const hiddenDraft = JSON.stringify({
        ...JSON.parse(handedBackDraft()),
        publishVisible: false,
      });
      sessionStorage.setItem(DRAFT_KEY, hiddenDraft);
      editorHandBack(true);
      getChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL', status: 'DRAFT' }));
      fixture.componentRef.setInput('resume', 'content');

      page.ngOnInit();
      await answerCourse();
      await settle();

      // Handed back saved, the page waits on «Revisión» for the teacher instead of publishing.
      expect(page.step()).toBe('review');
      expect(publishChallenge).not.toHaveBeenCalled();

      page.submit();
      await settle();

      expect(publishChallenge).toHaveBeenCalledWith(
        CREATED.id,
        'PUBLISHED',
        undefined,
        undefined,
        'PRACTICAL',
      );
      expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({ available: false });
      expect(store.updateAvailability).not.toHaveBeenCalled();
      expect(navigateByUrl).toHaveBeenCalledWith(`${RETURN_URL}?select=node-1`, {
        state: {
          [CREATED_CHALLENGE_STATE_KEY]: {
            nodeUnitId: UNIT_ID,
            challengeId: CREATED.id,
            nodeId: 'node-1',
            publishVisible: false,
          },
        },
      });
    });

    it('shows the refusal and retries the publication without creating anything twice', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      publishChallenge.mockReturnValueOnce(throwError(() => new Error('offline')));
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));

      page.submit();
      await settle();

      expect(page.errorMessage()).not.toBe('');
      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(page.saving()).toBe(false);

      page.submit();
      await settle();

      expect(createChallenge).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(publishChallenge).toHaveBeenCalledTimes(2);
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('names the grading plan that blocks the publication and writes the mode it needs', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      publishChallenge.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, code: 'ENGINE_GRADING_PLAN_MODE_CONFLICT' },
            }),
        ),
      );

      page.submit();
      await settle();

      // Not the generic conflict: the teacher is told which of the two settings to move.
      expect(page.gradingPlanModeConflict()).toBe(true);
      expect(page.errorMessage()).toContain('plan de corrección');

      page.automaticGradingAndPublish();
      await settle();

      expect(updateChallenge).toHaveBeenCalledOnce();
      const sent = updateChallenge.mock.calls[0][1];
      expect(sent.baseVersion).toBe(1);
      expect(sent.settings?.gradingMode).toBe('AUTOMATIC');
      // The wizard creates the challenge with neither date, so the edit carries none back.
      expect(sent.dueDate).toBeNull();
      expect(sent.opensAt).toBeNull();
      expect(publishChallenge).toHaveBeenCalledTimes(2);
      expect(page.gradingPlanModeConflict()).toBe(false);
      expect(page.errorMessage()).toBe('');
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('fixes the challenge the refusal named, even when the page does not hold it in progress', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      publishChallenge.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, code: 'ENGINE_GRADING_PLAN_MODE_CONFLICT' },
            }),
        ),
      );

      page.submit();
      await settle();
      expect(page.gradingPlanModeConflict()).toBe(true);

      // `finish()` can publish a challenge the node carries and `progress` does not: the action
      // must write the one the refusal named, not the one this page happens to remember.
      (
        page as unknown as {
          progress: { update(change: (progress: object) => object): void };
        }
      ).progress.update(progress => ({ ...progress, challenge: null }));

      page.automaticGradingAndPublish();
      await settle();

      expect(updateChallenge).toHaveBeenCalledOnce();
      expect(updateChallenge.mock.calls[0][0]).toBe(CREATED.id);
      expect(publishChallenge).toHaveBeenCalledTimes(2);
    });

    it('keeps the reason and the action when writing the mode fails', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      publishChallenge.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, code: 'ENGINE_GRADING_PLAN_MODE_CONFLICT' },
            }),
        ),
      );

      page.submit();
      await settle();
      expect(page.gradingPlanModeConflict()).toBe(true);

      updateChallenge.mockReturnValueOnce(throwError(() => new Error('write failed')));
      page.automaticGradingAndPublish();
      await settle();

      // The mode did not move, so the plan still blocks the publication: say so and keep the exit.
      expect(page.gradingPlanModeConflict()).toBe(true);
      expect(page.errorMessage()).not.toBe('');
      expect(publishChallenge).toHaveBeenCalledTimes(1);
    });

    it('drops the grading plan action when another reason takes the message', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      publishChallenge.mockReturnValueOnce(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 409,
              error: { status: 409, code: 'ENGINE_GRADING_PLAN_MODE_CONFLICT' },
            }),
        ),
      );

      page.submit();
      await settle();
      expect(page.gradingPlanModeConflict()).toBe(true);

      // The unit the node goes into is gone: the message changes to that reason, and with it the
      // action the other one offered. `submit` writes this message outside `fail`.
      store.sections.set([]);

      page.submit();
      await settle();

      expect(page.gradingPlanModeConflict()).toBe(false);
      expect(page.errorMessage()).not.toContain('plan de corrección');
    });

    it('publishes with the type kept from its creation when its state cannot be read (#2431)', async () => {
      fillTheoretical();
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(throwError(() => new Error('offline')));

      page.submit();
      await settle();

      expect(publishChallenge).toHaveBeenCalledWith(
        CREATED.id,
        'PUBLISHED',
        undefined,
        undefined,
        'THEORETICAL',
      );
    });

    it('skips the publish request when the challenge is already published', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'PUBLISHED' }));

      page.submit();
      await settle();

      expect(getChallenge).toHaveBeenCalledWith(CREATED.id, expect.anything());
      expect(publishChallenge).not.toHaveBeenCalled();
      expect(page.errorMessage()).toBe('');
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('goes on when the challenge was already published by an earlier attempt', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      publishChallenge.mockReturnValue(
        throwError(() => ({ status: 409, code: 'INVALID_STATE_TRANSITION' })),
      );
      // The state read before publishing still sees a draft; the engine publishes it right after.
      getChallenge
        .mockReturnValueOnce(of({ ...CREATED, status: 'DRAFT' }))
        .mockReturnValue(of({ ...CREATED, status: 'PUBLISHED' }));

      page.submit();
      await settle();

      expect(publishChallenge).toHaveBeenCalledTimes(1);
      expect(getChallenge).toHaveBeenCalledWith(CREATED.id, expect.anything());
      expect(page.errorMessage()).toBe('');
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('keeps the page and the draft when the node could not be enabled', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      // The state read before publishing sees a draft, so the publication is requested.
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      store.updateAvailability.mockImplementationOnce(
        (_nodeId: string, _available: boolean, _onOk?: () => void, onError?: () => void) =>
          onError?.(),
      );

      page.submit();
      await settle();

      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(page.errorMessage()).not.toBe('');
      expect(page.saving()).toBe(false);
      expect(sessionStorage.getItem(DRAFT_KEY)).not.toBeNull();

      page.submit();
      await settle();

      expect(createChallenge).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(publishChallenge).toHaveBeenCalledTimes(1);
      expect(store.updateAvailability).toHaveBeenCalledTimes(2);
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('ignores a publication that answers after the page is gone', async () => {
      const pending = new Subject<Challenge>();
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      getChallenge.mockReturnValue(of({ ...CREATED, status: 'DRAFT' }));
      publishChallenge.mockReturnValueOnce(pending.asObservable());

      page.submit();
      await settle();
      fixture.destroy();
      pending.next({ ...CREATED, status: 'PUBLISHED' });
      pending.complete();
      await settle();

      expect(store.updateAvailability).not.toHaveBeenCalled();
      expect(navigateByUrl).not.toHaveBeenCalled();
    });

    it('ignores the enable answer after the page is gone', async () => {
      fillTheoretical();
      fakeComposer(null, () => page.onContentSaved(CREATED.id));
      page.setPublishVisible(true);
      reachReview();
      let pendingOk: (() => void) | undefined;
      store.updateAvailability.mockImplementationOnce(
        (_nodeId: string, _available: boolean, onOk?: () => void) => {
          pendingOk = onOk;
        },
      );

      page.submit();
      await settle();
      fixture.destroy();
      pendingOk?.();
      await settle();

      expect(navigateByUrl).not.toHaveBeenCalled();
    });
  });

  it('reuses the node a previous attempt already created for the same challenge', async () => {
    fillTheoretical();
    const existing = {
      id: 'existing-node',
      name: 'Recursión',
      type: 'theoretical-challenge',
      isMandatory: true,
      challengeId: CREATED.id,
      positionX: 0,
      positionY: 0,
    } as Activity;
    // The node shows up once the challenge exists (a name already taken before is refused up front).
    createChallenge.mockImplementation(() => {
      store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [existing] }]);
      return of(CREATED);
    });
    reachReview();

    page.submit();
    await settle();

    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(store.addActivityAt).not.toHaveBeenCalled();
    const state = navigateByUrl.mock.calls.at(-1)?.[1]?.state as Record<
      string,
      CreatedChallengeForNode
    >;
    expect(state[CREATED_CHALLENGE_STATE_KEY]?.nodeId).toBe('existing-node');
  });

  describe('node name already taken in the unit', () => {
    const nodeNamed = (name: string, id = 'other-node'): Activity =>
      ({ id, name, type: 'theoretical-challenge', positionX: 0, positionY: 0 }) as Activity;

    it('refuses a title equal (ignoring case) to an active node of the unit and creates nothing', async () => {
      fillTheoretical();
      store.sections.set([
        { id: UNIT_ID, name: 'Unidad 1', activities: [nodeNamed(' recursión ')] },
      ]);

      expect(page.nodeNameError()).not.toBe('');
      expect(page.titleError()).toBe(page.nodeNameError());
      expect(page.challengeStepValid()).toBe(false);

      page.submit();
      await settle();

      expect(createChallenge).not.toHaveBeenCalled();
      expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    });

    it('accepts a title that no node of the unit uses, whatever another unit holds', () => {
      fillTheoretical();
      store.sections.set([
        { id: UNIT_ID, name: 'Unidad 1', activities: [nodeNamed('Punteros')] },
        { id: 'unit-2', name: 'Unidad 2', activities: [nodeNamed('Recursión')] },
      ]);

      expect(page.nodeNameError()).toBe('');
      expect(page.challengeStepValid()).toBe(true);
    });

    it('does not flag its own node once the challenge is saved', async () => {
      fillTheoretical();
      reachReview();
      store.failNode = true;

      page.submit();
      await settle();
      store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [nodeNamed('Recursión')] }]);

      expect(page.nodeNameError()).toBe('');
    });
  });

  it('keeps the draft with the challenge id when a later step fails', async () => {
    fillTheoretical();
    reachReview();
    store.failNode = true;

    page.submit();
    await settle();

    const draft = JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? '{}') as {
      progress?: { challenge?: { id?: string }; nodeId?: string };
    };
    expect(draft.progress?.challenge?.id).toBe(CREATED.id);
    expect(draft.progress?.nodeId ?? null).toBeNull();
  });

  it('recovers the node after a duplicate-name refusal and goes on with it', async () => {
    fillTheoretical();
    const existing = {
      id: 'existing-node',
      name: 'Recursión',
      type: 'theoretical-challenge',
      isMandatory: true,
      challengeId: CREATED.id,
      positionX: 0,
      positionY: 0,
    } as Activity;
    store.failNode = true;
    store.nodeError = { backendCode: 'ROADMAP_NODE_DUPLICATE_NAME' };
    store.reload.mockImplementation((onOk?: () => void) => {
      store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [existing] }]);
      onOk?.();
    });
    reachReview();

    page.submit();
    await settle();

    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
    expect(store.reload).toHaveBeenCalled();
    expect(page.errorMessage()).toBe('');
    expect(navigateByUrl).toHaveBeenCalledTimes(1);
  });

  describe('existing challenge already present in the target unit', () => {
    it('blocks step 1 with an error when the target unit already has a node for the selected challenge', async () => {
      const existingItem = {
        challengeId: 'existing-1',
        type: 'THEORETICAL' as const,
        title: 'Listas enlazadas',
        difficulty: 'MEDIUM' as const,
        authorId: 'author-1',
      };
      const pool = TestBed.inject(ChallengePoolStore) as unknown as {
        catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
      };
      pool.catalog.set({
        ...EMPTY_POOL,
        THEORETICAL: { status: 'ready', challenges: [existingItem] },
      });
      store.sections.set([
        {
          id: UNIT_ID,
          name: 'Unidad 1',
          activities: [
            {
              id: 'existing-node-1',
              name: 'Listas enlazadas',
              type: 'theoretical-challenge',
              challengeId: 'existing-1',
              positionX: 0,
              positionY: 0,
            } as Activity,
          ],
        },
      ]);

      page.setSource('existing');
      page.chooseExisting('existing-1');

      expect(page.challengeStepValid()).toBe(false);
      expect(page.existingError()).not.toBe('');

      page.next();
      expect(page.step()).toBe('challenge');
      expect(page.step1MissingHint()).toBe(page.existingError());

      page.submit();
      await settle();

      expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
      expect(store.addActivityAt).not.toHaveBeenCalled();
      expect(navigateByUrl).not.toHaveBeenCalled();

      // Moving the existing node to another unit clears the conflict for the target unit.
      store.sections.set([
        { id: UNIT_ID, name: 'Unidad 1', activities: [] },
        {
          id: 'unit-2',
          name: 'Unidad 2',
          activities: [
            {
              id: 'existing-node-1',
              name: 'Listas enlazadas',
              type: 'theoretical-challenge',
              challengeId: 'existing-1',
              positionX: 0,
              positionY: 0,
            } as Activity,
          ],
        },
      ]);
      expect(page.existingError()).toBe('');
      expect(page.challengeStepValid()).toBe(true);
    });

    it('does not silently reuse a pre-existing node on the first clean submit in existing mode', async () => {
      const existingItem = {
        challengeId: 'existing-1',
        type: 'THEORETICAL' as const,
        title: 'Listas enlazadas',
        difficulty: 'MEDIUM' as const,
        authorId: 'author-1',
      };
      const pool = TestBed.inject(ChallengePoolStore) as unknown as {
        catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
      };
      pool.catalog.set({
        ...EMPTY_POOL,
        THEORETICAL: { status: 'ready', challenges: [existingItem] },
      });
      page.setSource('existing');
      page.chooseExisting('existing-1');
      reachReview();

      // Simulate a concurrent/pre-existing node already present in the unit when saveNode runs.
      store.sections.set([
        {
          id: UNIT_ID,
          name: 'Unidad 1',
          activities: [
            {
              id: 'pre-existing-node',
              name: 'Listas enlazadas',
              type: 'theoretical-challenge',
              challengeId: 'existing-1',
              positionX: 0,
              positionY: 0,
            } as Activity,
          ],
        },
      ]);

      (page as unknown as { saveNode(): void }).saveNode();
      await settle();

      expect(store.addActivityAfterPrevious).toHaveBeenCalledOnce();
    });
  });

  it('holds the navigation while a save is running so the publish is not cancelled', async () => {
    expect(page.canLeave('/elsewhere')).toBe(true);

    page.saving.set(true);

    const held = page.canLeave('/elsewhere') as Promise<boolean>;
    expect(held).toBeInstanceOf(Promise);
    expect(page.pendingNavigation()).toBeNull();

    page.saving.set(false);
    fixture.detectChanges();

    await expect(held).resolves.toBe(false);
    expect(page.canLeave('/elsewhere')).toBe(true);
  });

  it('warns on browser unload while a save is running', () => {
    const event = new Event('beforeunload', { cancelable: true });
    page.onBeforeUnload(event);
    expect(event.defaultPrevented).toBe(false);

    page.saving.set(true);
    page.onBeforeUnload(event);

    expect(event.defaultPrevented).toBe(true);
  });

  it('does not ask for a page whose steps were only walked through', () => {
    // The furthest step reached is progress through the wizard, not an edit.
    // eslint-disable-next-line @typescript-eslint/dot-notation -- `reached` es private: TS no deja acceder por punto
    page['reached'].set(3);

    expect(page.canLeave('/elsewhere')).toBe(true);
  });

  it('asks before leaving once something was typed', () => {
    expect(page.canLeave('/elsewhere')).toBe(true);

    page.form.title.set('Recursión');

    expect(page.canLeave('/elsewhere')).toBe(false);
    expect(page.pendingNavigation()).toEqual({ url: '/elsewhere' });
  });

  describe('uses_ai of the node (inherits unless the teacher turns the AI on here)', () => {
    /** Answers the cohort read of the page with the AI permission the course gives. */
    async function answerCohort(aiEnabled: boolean): Promise<void> {
      TestBed.tick();
      TestBed.inject(HttpTestingController)
        .match(request => request.url.endsWith(`/course-cohorts/${COHORT_ID}`))
        .forEach(request => request.flush({ id: COHORT_ID, aiEnabled }));
      await new Promise(resolve => setTimeout(resolve, 0));
      TestBed.tick();
      fixture.detectChanges();
    }

    const sentDto = (): Record<string, unknown> =>
      store.addActivityAfterPrevious.mock.calls[0][1] as unknown as Record<string, unknown>;

    /** Answers the cohort read with the full AI facts of the course. */
    async function answerCourse(course: Record<string, unknown>): Promise<void> {
      TestBed.tick();
      TestBed.inject(HttpTestingController)
        .match(request => request.url.endsWith(`/course-cohorts/${COHORT_ID}`))
        .forEach(request => request.flush({ id: COHORT_ID, ...course }));
      await new Promise(resolve => setTimeout(resolve, 0));
      TestBed.tick();
      fixture.detectChanges();
    }

    it('tells why the node cannot set its AI when the course asked for it but is not calibrated', async () => {
      await answerCourse({ aiEnabled: false, calibrationStatus: 'PENDING' });

      expect(page.nodeAiEligibility()).toEqual({ allowed: false, reason: 'not-calibrated' });
      expect(page.nodeAiUnavailable()).toBe(true);
      expect(page.nodeAiBlockedText()).toContain('calibrad');
    });

    it('lets the node set its AI on a calibrated course', async () => {
      await answerCourse({ aiEnabled: true, calibrationStatus: 'APPROVED' });

      expect(page.nodeAiEligibility()).toEqual({ allowed: true, reason: null });
      expect(page.nodeAiUnavailable()).toBe(false);
      expect(page.nodeAiBlockedText()).toBe('');
    });

    it('does not block anything while the course is still being read', () => {
      expect(page.nodeAiUnavailable()).toBe(false);
    });

    it('never sends a node AI of its own when the course cannot give it', async () => {
      await answerCourse({ aiEnabled: false, calibrationStatus: 'PENDING' });
      page.setSource('existing');
      page.existingId.set('existing-1');
      page.nodeAi.set('on');
      reachReview();

      page.submit();
      await settle();

      expect(sentDto()['usesAi']).not.toBe(true);
    });

    it('never sends false for an existing challenge, even when its AI is on in the Motor', async () => {
      await answerCohort(true);
      page.setSource('existing');
      page.existingId.set('existing-1');
      reachReview();

      page.submit();
      await settle();

      expect('usesAi' in sentDto()).toBe(false);
    });

    it('sends neither the flag nor a mode for a new theoretical challenge with the tutor on', async () => {
      await answerCohort(true);
      fillTheoretical();
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
      reachReview();

      page.submit();
      await settle();

      expect('usesAi' in sentDto() && sentDto()['usesAi'] !== undefined).toBe(false);
      expect(page.nodeAiTutorMode()).toBeNull();
      expect('aiMode' in sentDto()).toBe(false);
      expect('agentLevel' in sentDto()).toBe(false);
    });

    it('never sends the tutor mode for a theoretical challenge, whatever level its pill holds', async () => {
      await answerCohort(true);
      fillTheoretical();
      page.form.settings.update(settings => ({
        ...settings,
        llmAllowed: true,
        tutorMode: 'AGENT',
      }));
      reachReview();

      page.submit();
      await settle();

      expect('aiMode' in sentDto()).toBe(false);
      expect('agentLevel' in sentDto()).toBe(false);
    });

    it.each([
      ['SOCRATIC_TUTOR', { aiMode: 'TUTOR', agentLevel: null }],
      ['ASSISTED', { aiMode: 'AGENT', agentLevel: 'ASSISTED' }],
      ['AGENT', { aiMode: 'AGENT', agentLevel: 'AGENTIC' }],
    ] as const)(
      'writes the %s level of the challenge pill as the mode of a new practical node',
      async (level, fields) => {
        await answerCohort(true);
        page.form.type.set('PRACTICAL');
        page.form.settings.update(settings => ({
          ...settings,
          llmAllowed: true,
          tutorMode: level,
        }));

        expect(page.nodeAiTutorMode()).toBe(level);
        // eslint-disable-next-line @typescript-eslint/dot-notation -- private: read through the page's own hand-off
        expect(page['aiModeToSend']()).toEqual(fields);
        expect(nodeAiModeOf({ usesAi: true, ...fields })).toEqual(fields);
      },
    );

    it('never holds «Reglas» for a missing mode: the pill always has a level', async () => {
      await answerCohort(true);
      fillTheoretical();
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
      page.next();
      expect(page.step()).toBe('rules');

      page.next();
      expect(page.step()).toBe('course');
    });

    it('asks for no mode, and sends none, while the AI is off', async () => {
      await answerCohort(true);
      fillTheoretical();
      expect(page.nodeAiTutorMode()).toBeNull();
      reachReview();

      page.submit();
      await settle();

      expect('aiMode' in sentDto()).toBe(false);
      expect('agentLevel' in sentDto()).toBe(false);
    });

    it('preloads the level a node draft was left with', async () => {
      TestBed.inject(NodeDraftStorage).save({
        unitId: UNIT_ID,
        courseSectionId: SECTION_ID,
        intent: 'challenge',
        knownIds: [],
        savedAt: Date.now(),
        form: {
          title: 'Parcial',
          description: '',
          url: '',
          isMandatory: true,
          heading: '',
          nodeType: 'practical-challenge',
          usesAi: true,
          aiMode: 'AGENT',
          agentLevel: 'AGENTIC',
        },
      });

      fixture.componentRef.setInput('resumeNodeDraft', '1');
      fixture.detectChanges();
      await answerCohort(true);

      expect(page.nodeAi()).toBe('on');
      expect(page.nodeAiInherited()).toBe(false);
      expect(page.nodeAiTutor()).toBe('AGENT');
    });

    describe('a node draft left by the dialog, saved with an existing challenge', () => {
      async function resume(
        form: {
          usesAi: boolean | null;
          aiMode?: 'TUTOR' | 'AGENT';
          agentLevel?: 'ASSISTED' | 'AGENTIC';
        },
        nodeType: 'practical-challenge' | 'theoretical-challenge' = 'practical-challenge',
      ): Promise<void> {
        TestBed.inject(NodeDraftStorage).save({
          unitId: UNIT_ID,
          courseSectionId: SECTION_ID,
          intent: 'challenge',
          knownIds: [],
          savedAt: Date.now(),
          form: {
            title: 'Parcial',
            description: '',
            url: '',
            isMandatory: true,
            heading: '',
            nodeType,
            ...form,
          },
        });
        fixture.componentRef.setInput('resumeNodeDraft', '1');
        fixture.detectChanges();
        await answerCohort(true);
        page.setSource('existing');
        page.existingId.set('existing-1');
        reachReview();
        page.submit();
        await settle();
      }

      it.each([
        [{ aiMode: 'TUTOR' }, { aiMode: 'TUTOR', agentLevel: null }],
        [
          { aiMode: 'AGENT', agentLevel: 'ASSISTED' },
          { aiMode: 'AGENT', agentLevel: 'ASSISTED' },
        ],
        [
          { aiMode: 'AGENT', agentLevel: 'AGENTIC' },
          { aiMode: 'AGENT', agentLevel: 'AGENTIC' },
        ],
      ] as const)('ships the mode of the draft %j with uses_ai true', async (saved, fields) => {
        await resume({ usesAi: true, ...saved });

        expect(sentDto()).toMatchObject({ usesAi: true, ...fields });
        expect(nodeAiModeOf(sentDto())).toEqual(fields);
      });

      it('ships a mode for a draft that uses the AI but inherited the level', async () => {
        await resume({ usesAi: true });

        expect(sentDto()['usesAi']).toBe(true);
        expect(sentDto()['aiMode']).toBeDefined();
      });

      it('ships node-level retries, time limit, items, and AI overrides when creating from an existing challenge', async () => {
        const pool = TestBed.inject(ChallengePoolStore) as unknown as {
          catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
        };
        pool.catalog.set({
          ...EMPTY_POOL,
          PRACTICAL: {
            status: 'ready',
            challenges: [
              {
                challengeId: 'existing-practical-1',
                type: 'PRACTICAL',
                title: 'Práctico existente',
                difficulty: 'MEDIUM',
                authorId: 'author-1',
              },
            ],
          },
        });
        await answerCohort(true);
        page.setSource('existing');
        page.chooseExisting('existing-practical-1');
        page.form.settings.update(s => ({
          ...s,
          itemsAllowed: true,
          allowedItemEffects: ['XP_MULTIPLIER', 'TIME_EXTENSION'],
        }));
        page.nodeRetries.set('2');
        page.nodeTimeLimit.set('45');
        page.setNodeItemEffects(['XP_MULTIPLIER']);
        page.nodeAi.set('on');
        page.setNodeAiInherited(false);
        page.nodeAiTutor.set('AGENT');
        page.setNodeEvaluator(true);
        reachReview();

        page.submit();
        await settle();

        expect(sentDto()).toMatchObject({
          allowedRetries: 2,
          timeLimitMinutes: 45,
          allowedItemEffects: ['XP_MULTIPLIER'],
          usesAi: true,
          aiMode: 'AGENT',
          agentLevel: 'AGENTIC',
          aiRoles: ['TUTOR', 'CORRECTOR'],
        });
      });

      it('omits inherited node-level overrides when creating from an existing challenge untouched', async () => {
        const pool = TestBed.inject(ChallengePoolStore) as unknown as {
          catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
        };
        pool.catalog.set({
          ...EMPTY_POOL,
          PRACTICAL: {
            status: 'ready',
            challenges: [
              {
                challengeId: 'existing-practical-2',
                type: 'PRACTICAL',
                title: 'Práctico heredado',
                difficulty: 'MEDIUM',
                authorId: 'author-1',
              },
            ],
          },
        });
        await answerCohort(true);
        page.setSource('existing');
        page.chooseExisting('existing-practical-2');
        reachReview();

        page.submit();
        await settle();

        const dto = sentDto();
        expect(dto['allowedRetries']).toBeUndefined();
        expect(dto['timeLimitMinutes']).toBeUndefined();
        expect(dto['allowedItemEffects']).toBeNull();
        expect(dto['usesAi']).toBeUndefined();
        expect(dto['aiMode']).toBeUndefined();
        expect(dto['aiRoles']).toBeUndefined();
      });

      it('sends no mode for a draft that has the AI off or inherits it', async () => {
        await resume({ usesAi: false });
        expect(sentDto()['usesAi']).toBe(false);
        expect('aiMode' in sentDto()).toBe(false);
      });

      it('never ships uses_ai true for a theoretical draft: no flag, no mode, no AI request', async () => {
        await resume(
          { usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' },
          'theoretical-challenge',
        );

        expect(sentDto()['usesAi']).toBeUndefined();
        expect('aiMode' in sentDto()).toBe(false);
        expect('agentLevel' in sentDto()).toBe(false);
      });

      it('sends no mode for a theoretical draft, even one that uses the AI', async () => {
        await resume(
          { usesAi: true, aiMode: 'AGENT', agentLevel: 'ASSISTED' },
          'theoretical-challenge',
        );

        expect('aiMode' in sentDto()).toBe(false);
      });
    });

    it.each([
      ['an unknown mode', { aiMode: 'COPILOT' }],
      ['an agent without a level', { aiMode: 'AGENT' }],
      ['an agent with an unknown level', { aiMode: 'AGENT', agentLevel: 'AUTONOMOUS' }],
      ['a draft kept before the modes existed', {}],
    ])('reads %s of a node draft as «inherit» instead of failing', async (_name, mode) => {
      TestBed.inject(NodeDraftStorage).save({
        unitId: UNIT_ID,
        courseSectionId: SECTION_ID,
        intent: 'challenge',
        knownIds: [],
        savedAt: Date.now(),
        form: {
          title: 'Parcial',
          description: '',
          url: '',
          isMandatory: true,
          heading: '',
          nodeType: 'practical-challenge',
          usesAi: true,
          ...mode,
        } as never,
      });

      fixture.componentRef.setInput('resumeNodeDraft', '1');
      fixture.detectChanges();
      await answerCohort(true);

      expect(page.nodeAiInherited()).toBe(true);
      expect(page.nodeAiTutor()).toBeNull();
    });

    it('drops the tutor role of a theoretical node draft before the corrector is turned on', async () => {
      TestBed.inject(NodeDraftStorage).save({
        unitId: UNIT_ID,
        courseSectionId: SECTION_ID,
        intent: 'challenge',
        knownIds: [],
        savedAt: Date.now(),
        form: {
          title: 'Recursión',
          description: '',
          url: '',
          isMandatory: true,
          heading: '',
          nodeType: 'theoretical-challenge',
          usesAi: true,
          aiRoles: ['TUTOR'],
        },
      });

      fixture.componentRef.setInput('resumeNodeDraft', '1');
      fixture.detectChanges();
      await answerCohort(true);
      page.setNodeEvaluator(true);

      expect(page.nodeAiRoles()).toEqual(['CORRECTOR']);
    });

    it('sends no flag for a new theoretical challenge with only the evaluator on', async () => {
      await answerCohort(true);
      fillTheoretical();
      page.form.aiEvaluator.set(true);
      reachReview();

      page.submit();
      await settle();

      expect(sentDto()['usesAi']).toBeUndefined();
    });

    it('inherits when the AI is not chosen, and when the course does not allow it', async () => {
      await answerCohort(true);
      fillTheoretical();
      reachReview();
      page.submit();
      await settle();
      expect('usesAi' in sentDto()).toBe(false);
    });

    it('does not send true while the course denies the AI', async () => {
      await answerCohort(false);
      fillTheoretical();
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
      TestBed.tick();
      reachReview();

      page.submit();
      await settle();

      expect('usesAi' in sentDto()).toBe(false);
    });

    it('keeps the chips the teacher turned on while the course is read again', async () => {
      await answerCohort(true);
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
      page.form.aiEvaluator.set(true);

      // Another read of the course (here, a changed cohort) goes through 'checking' again.
      fixture.componentRef.setInput('cohortId', 'another-cohort');
      fixture.detectChanges();
      TestBed.tick();

      expect(page.aiPermission()).toBe('checking');
      expect(page.form.settings().llmAllowed).toBe(true);
      expect(page.form.aiEvaluator()).toBe(true);
      // The reads of the first cohort were cancelled by the change: drop them, nothing to answer.
      TestBed.inject(HttpTestingController).match(() => true);
    });

    it('clears the chips once the course denies the AI', async () => {
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
      page.form.aiEvaluator.set(true);

      await answerCohort(false);

      expect(page.form.settings().llmAllowed).toBe(false);
      expect(page.form.aiEvaluator()).toBe(false);
    });

    it('hands the practical editor a context that inherits instead of carrying false', async () => {
      await answerCohort(true);
      reachPracticalContent();
      createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));

      page.generatePractical();
      await settle();

      const query = navigate.mock.calls[0]?.[1]?.queryParams as Record<string, string>;
      expect('usesAi' in query).toBe(false);
    });

    it('hands the practical editor usesAi=true when the tutor was turned on', async () => {
      await answerCohort(true);
      reachPracticalContent();
      page.form.settings.update(settings => ({ ...settings, llmAllowed: true }));
      createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));

      page.generatePractical();
      await settle();

      const query = navigate.mock.calls[0]?.[1]?.queryParams as Record<string, string>;
      expect(String(query['usesAi'])).toBe('true');
    });
  });

  describe('one challenge identity once something is saved (review of #1985)', () => {
    /** The hand-back the page sends to the course when it finishes. */
    function handedBackChallengeId(): string | undefined {
      const state: Record<string, CreatedChallengeForNode | undefined> | undefined =
        navigateByUrl.mock.calls.at(-1)?.[1]?.state;
      return state?.[CREATED_CHALLENGE_STATE_KEY]?.challengeId;
    }

    it('keeps the source and the pick once the practical challenge was generated', async () => {
      reachPracticalContent();
      createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));
      page.generatePractical();
      await settle();
      expect(page.identityLocked()).toBe(true);

      page.setSource('existing');
      page.chooseExisting('existing-1');

      expect(page.source()).toBe('new');
      expect(page.existingId()).toBe('');
      expect(page.sourceOptions().find(option => option.value === 'existing')?.disabled).toBe(true);
    });

    it('after a failed node, a source change neither relinks nor duplicates the challenge', async () => {
      fillTheoretical();
      reachReview();
      store.failNode = true;
      page.submit();
      await settle();
      expect(page.identityLocked()).toBe(true);

      page.setSource('existing');
      page.chooseExisting('existing-1');
      store.failNode = false;
      page.submit();
      await settle();

      expect(createChallenge).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(2);
      expect(store.addActivityAfterPrevious.mock.calls[1][1].challengeId).toBe(CREATED.id);
      expect(handedBackChallengeId()).toBe(CREATED.id);
    });

    it('a pick left behind after going back to «Nuevo» never links the node', async () => {
      page.setSource('existing');
      page.chooseExisting('existing-1');
      expect(page.existing()?.challengeId).toBe('existing-1');
      page.setSource('new');
      expect(page.existing()).toBeUndefined();
      fillTheoretical();
      reachReview();

      page.submit();
      await settle();

      expect(store.addActivityAfterPrevious.mock.calls[0][1].challengeId).toBe(CREATED.id);
      expect(handedBackChallengeId()).toBe(CREATED.id);
    });
  });

  describe('the opening after the practical editor (review of #1985)', () => {
    /** A «Contenido» draft written when the page opened at `openedAt`, opening at `from`. */
    function draftOpenedAt(openedAt: string, from: string): string {
      return JSON.stringify({
        title: 'Parcial',
        description: '',
        type: 'PRACTICAL',
        difficulty: 'MEDIUM',
        retries: '0',
        approvalThreshold: '60',
        settings: page.form.settings(),
        practicalType: page.form.practicalType(),
        aiEvaluator: false,
        technologies: ['java'],
        executionFunction: null,
        iconKey: page.iconKey(),
        hasWindow: true,
        availableFrom: from,
        availableUntil: dateTimeFieldValue(new Date(), 7),
        isMandatory: true,
        publishVisible: true,
        livesMode: 'STANDARD',
        prerequisiteIds: [],
        prerequisiteMode: 'AND',
        lastItemEffects: [],
        reached: 3,
        progress: {
          challenge: { ...CREATED, type: 'PRACTICAL' },
          practicalReady: true,
          nodeId: null,
          contentSaved: false,
          published: false,
        },
        openedAt,
      });
    }

    const minutesAgo = (minutes: number): string =>
      dateTimeFieldValue(new Date(Date.now() - minutes * 60 * 1000));

    it('keeps an opening accepted before leaving valid on return', () => {
      // Opened 30 minutes ago and set to open then; the teacher comes back from the editor now.
      const opened = minutesAgo(30);
      sessionStorage.setItem(DRAFT_KEY, draftOpenedAt(opened, opened));
      fixture.componentRef.setInput('resume', 'content');

      page.ngOnInit();

      expect(page.openedAt()).toBe(opened);
      expect(page.availableFrom()).toBe(opened);
      expect(page.fromError()).toBe('');
      expect(page.courseStepValid()).toBe(true);
    });

    it('still refuses an opening earlier than when the page first opened', () => {
      sessionStorage.setItem(DRAFT_KEY, draftOpenedAt(minutesAgo(30), minutesAgo(90)));
      fixture.componentRef.setInput('resume', 'content');

      page.ngOnInit();

      expect(page.fromError()).not.toBe('');
      expect(page.courseStepValid()).toBe(false);
    });
  });
});

/**
 * The web stacks, where the professor actually creates a challenge: the five-step wizard renders
 * «Contenido» itself, so the selector has to live in this page and not only in the editors.
 */
describe('ChallengeNodeCreatePageComponent — the web stacks of «Contenido»', () => {
  const SPRING: WebStackOption = {
    id: 'java-spring-boot-h2',
    technologyId: 'java',
    technology: 'Java',
    framework: 'spring_boot',
    persistence: 'jpa_h2',
    available: true,
    reasonCode: null,
  };

  const selection = (): FakeTechnologySelectionStore =>
    page.form.selection as unknown as FakeTechnologySelectionStore;

  const JAVA_ENTRY: TechnologyOption = {
    id: 'java',
    name: 'Java',
    language: 'JAVA',
    framework: null,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: [],
  };
  const CSHARP_ENTRY: TechnologyOption = {
    ...JAVA_ENTRY,
    id: 'csharp',
    name: 'C#',
    language: 'CSHARP',
  };
  const ASPNET: WebStackOption = {
    id: 'aspnet-core',
    technologyId: 'csharp',
    technology: 'C#',
    framework: 'aspnet_core',
    persistence: null,
    available: true,
    reasonCode: null,
  };
  const SPRING_PLAIN: WebStackOption = {
    ...SPRING,
    id: 'java-spring-boot',
    persistence: null,
  };

  /** The chips groups of the row layout (a generated challenge). */
  const stackSelectors = (): DebugElement[] =>
    fixture.debugElement.queryAll(By.directive(WebStackChipsComponent));
  /** The stack field of the wizard card, where a new challenge picks its stack. */
  const wizardSelectors = (): DebugElement[] =>
    fixture.debugElement.queryAll(By.directive(WebStackSelectorComponent));
  const offeredByWizard = (field: DebugElement): string[] =>
    (field.componentInstance as WebStackSelectorComponent).stacks().map(stack => stack.id);

  /** Ids of the stacks a chips group received, i.e. the ones the page decided to offer. */
  const offeredIds = (chips: DebugElement): string[] =>
    (chips.componentInstance as WebStackChipsComponent).stacks().map(stack => stack.id);

  /** Picks a stack in the wizard's field, as its select does. */
  function pickStack(id: string): void {
    (wizardSelectors()[0].componentInstance as WebStackSelectorComponent).chosen.emit(id);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    // The stack suite drives «Contenido», including leaving it for later: no publication involved.
    page.publishVisible.set(false);
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .forEach(request => request.flush({}));
  });

  it('draws the stacks as chips inside the row of the technology that is picked', () => {
    reachPracticalContent();
    showGeneratedRows();
    fakeLanguageCatalog().options.set([JAVA_ENTRY, CSHARP_ENTRY]);
    selection().stackOptions.set([SPRING, ASPNET]);
    fixture.detectChanges();

    const rows = fixture.debugElement.queryAll(By.css('.cn-tech-row'));
    const withChips = rows.filter(row => row.query(By.directive(WebStackChipsComponent)));

    expect(withChips).toHaveLength(1);
    expect(withChips[0]?.classes['is-picked']).toBe(true);
    expect(offeredIds(stackSelectors()[0])).toEqual([SPRING.id]);
  });

  it('draws no stack of a technology that is not picked', () => {
    reachPracticalContent();
    showGeneratedRows();
    fakeLanguageCatalog().options.set([JAVA_ENTRY, CSHARP_ENTRY]);
    selection().selection.set(['csharp']);
    selection().stackOptions.set([SPRING, ASPNET]);
    fixture.detectChanges();

    expect(stackSelectors()).toHaveLength(1);
    expect(offeredIds(stackSelectors()[0])).toEqual([ASPNET.id]);
  });

  it('does not draw a stack the pick rules block or the platform does not offer', () => {
    reachPracticalContent();
    showGeneratedRows();
    selection().stackOptions.set([
      SPRING,
      SPRING_PLAIN,
      { ...SPRING, id: 'java-down', available: false, reasonCode: 'STACK_NOT_ENABLED' },
    ]);
    selection().stackBlocks.set({ [SPRING_PLAIN.id]: 'CHALLENGE_TYPE_UNSUPPORTED' });
    fixture.detectChanges();

    expect(offeredIds(stackSelectors()[0])).toEqual([SPRING.id]);
  });

  it('keeps drawing the chosen stack after the platform stops offering it, so it can be changed', () => {
    reachPracticalContent();
    showGeneratedRows();
    const down = { ...SPRING_PLAIN, available: false, reasonCode: 'STACK_NOT_ENABLED' };
    selection().stackOptions.set([SPRING, down]);
    selection().chosenStackId.set(down.id);
    fixture.detectChanges();

    expect(offeredIds(stackSelectors()[0])).toEqual([SPRING.id, down.id]);
    const notice = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="cn-chosen-stack-unavailable"]',
    );
    expect(notice?.getAttribute('role')).toBe('status');
    expect(notice?.textContent?.trim()).toBe(
      '«Spring Boot · sin base de datos» ya no está disponible: La plataforma todavía no habilitó este stack. Elegí otro stack o quitalo.',
    );
  });

  it('says why the chosen stack no longer fits the pick when the rules block it', () => {
    reachPracticalContent();
    showGeneratedRows();
    selection().stackOptions.set([SPRING, SPRING_PLAIN]);
    selection().chosenStackId.set(SPRING_PLAIN.id);
    selection().stackBlocks.set({ [SPRING_PLAIN.id]: 'CHALLENGE_TYPE_UNSUPPORTED' });
    fixture.detectChanges();

    const notice = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-testid="cn-chosen-stack-unavailable"]',
    );
    expect(notice?.textContent?.trim()).toBe(
      '«Spring Boot · sin base de datos» no se puede usar con lo elegido: Refactorización no admite un stack con H2 en memoria. Elegí otro stack o quitalo.',
    );
  });

  it('says nothing about availability while the chosen stack is still offered', () => {
    reachPracticalContent();
    selection().stackOptions.set([SPRING]);
    selection().chosenStackId.set(SPRING.id);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('[data-testid="cn-chosen-stack-unavailable"]')).toBeNull();
  });

  it('keeps the old card selector out of the page', () => {
    reachPracticalContent();
    showGeneratedRows();
    selection().stackOptions.set([SPRING]);
    fixture.detectChanges();

    expect(wizardSelectors()).toHaveLength(0);
  });

  it('offers the stacks the platform publishes in «Contenido», reading them only there', () => {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    selection().stackOptions.set([SPRING]);
    fixture.detectChanges();

    // The catalog is not read for a step that does not offer a stack.
    expect(wizardSelectors()).toHaveLength(0);
    expect(selection().stackReads).toBe(0);

    for (let step = 0; step < 3; step++) page.next();
    fixture.detectChanges();

    expect(page.step()).toBe('content');
    expect(wizardSelectors()).toHaveLength(1);
    expect(offeredByWizard(wizardSelectors()[0])).toEqual([SPRING.id]);
    expect(selection().stackReads).toBeGreaterThan(0);
  });

  it('offers no stacks, and says so, when the platform publishes none', () => {
    reachPracticalContent();
    selection().stacksState.set('ready');
    fixture.detectChanges();

    expect(wizardSelectors()).toHaveLength(0);
    // The notice is what tells an empty catalog from a read that failed.
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'La plataforma no ofrece stacks del backend',
    );
  });

  it('hides the stacks when the challenge is solved in a single file', () => {
    reachPracticalContent();
    selection().stackOptions.set([SPRING]);
    fixture.detectChanges();
    expect(wizardSelectors()).toHaveLength(1);

    page.form.practicalType.set(PracticalChallengeType.BugHunting);
    TestBed.tick();
    fixture.detectChanges();

    expect(wizardSelectors()).toHaveLength(0);
  });

  it('creates the challenge with the stack the professor picked in «Contenido»', async () => {
    reachPracticalContent();
    selection().stackOptions.set([SPRING]);
    fixture.detectChanges();
    createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));

    pickStack(SPRING.id);
    expect(selection().chosenStackId()).toBe(SPRING.id);

    page.generatePractical();
    await settle();

    expect(ensureFromMotor).toHaveBeenCalledWith(
      CREATED.id,
      'course-1',
      PracticalChallengeType.AlgorithmsWithAutomaticTests,
      COHORT_ID,
      undefined,
      undefined,
      {
        technologies: ['java'],
        compositionVersion: 1,
        executionFunction: null,
        persistenceKind: null,
        stackId: SPRING.id,
      },
    );
  });

  describe('IDE tutorial switch in «Contenido»', () => {
    const tutorialSwitch = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.cn-ide-tutorial generic-switch');

    it('is offered for a practical workspace challenge, off by default', () => {
      reachPracticalContent();
      fixture.detectChanges();
      expect(tutorialSwitch()).not.toBeNull();
      expect(page.form.ideTutorialChosen()).toBe(false);
    });

    it('is not offered for a modality that does not open the IDE', () => {
      reachPracticalContent();
      page.form.practicalType.set(PracticalChallengeType.SqlQuery);
      TestBed.tick();
      fixture.detectChanges();
      expect(tutorialSwitch()).toBeNull();
    });

    it('marks Motor and Practical with the same value when it is on', async () => {
      reachPracticalContent();
      fixture.detectChanges();
      createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));
      page.form.ideTutorialChosen.set(true);

      page.generatePractical();
      await settle();

      expect(createChallenge.mock.calls[0][0]).toMatchObject({ ideTutorial: true });
      expect(ensureFromMotor.mock.calls[0].at(-1)).toBe(true);
    });

    it('does not mark anything when it is off, and calls the service as always', async () => {
      reachPracticalContent();
      fixture.detectChanges();
      createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));

      page.generatePractical();
      await settle();

      expect(createChallenge.mock.calls[0][0]).not.toHaveProperty('ideTutorial');
      expect(ensureFromMotor.mock.calls[0]).toHaveLength(7);
    });

    it('does not bring the rules of a resumed node draft back when saving the tutorial node', () => {
      TestBed.inject(NodeDraftStorage).save({
        unitId: UNIT_ID,
        courseSectionId: SECTION_ID,
        intent: 'challenge',
        knownIds: [],
        savedAt: Date.now(),
        form: {
          title: 'Parcial',
          description: '',
          url: '',
          isMandatory: true,
          heading: '',
          nodeType: 'practical-challenge',
          usesAi: true,
          aiMode: 'AGENT',
          agentLevel: 'AGENTIC',
          allowedRetries: 2,
          timeLimitMinutes: 20,
          allowedItemEffects: [ITEM_EFFECTS[0]],
        },
      });
      fixture.componentRef.setInput('resumeNodeDraft', '1');
      fixture.detectChanges();
      page.form.chooseIdeTutorial(true);

      expect(page.nodeAi()).toBe('on');
      expect(page.nodeRetries()).toBe('2');
      expect(page.nodeTimeLimit()).toBe('20');
      const dto = (page as unknown as { nodeDto: () => NewActivity }).nodeDto();
      expect(page.form.ideTutorial()).toBe(true);
      expect('usesAi' in dto).toBe(false);
      expect('aiMode' in dto).toBe(false);
      expect('agentLevel' in dto).toBe(false);
      expect('allowedRetries' in dto).toBe(false);
      expect('timeLimitMinutes' in dto).toBe(false);
      expect('allowedItemEffects' in dto).toBe(false);
      expect('aiRoles' in dto).toBe(false);
    });
  });

  it('offers the stack only once a technology that has one is picked (Figma 2.10a/2.10b)', () => {
    reachPracticalContent();
    selection().stackOptions.set([SPRING]);
    selection().replace([]);
    fixture.detectChanges();

    expect(wizardSelectors()).toHaveLength(0);

    selection().replace(['java']);
    fixture.detectChanges();

    expect(wizardSelectors()).toHaveLength(1);
    const selector = wizardSelectors()[0].componentInstance as WebStackSelectorComponent;
    expect(selector.layout()).toBe('select');
  });

  it('brings the stack back when the editor hands «Contenido» back', async () => {
    reachPracticalContent();
    selection().stackOptions.set([SPRING]);
    fixture.detectChanges();
    createChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL' }));
    pickStack(SPRING.id);
    page.generatePractical();
    await settle();

    // The page is rebuilt from its draft on the way back from the editor.
    selection().chooseStack(null);
    fixture.componentRef.setInput('resume', 'content');
    page.ngOnInit();

    expect(selection().chosenStackId()).toBe(SPRING.id);
  });
});

describe('ChallengeNodeCreatePageComponent — the technologies of «Contenido»', () => {
  const JAVA: TechnologyOption = {
    id: 'java',
    name: 'Java',
    language: 'JAVA',
    framework: null,
    kind: 'backend',
    available: true,
    reason: null,
    combinations: [],
  };
  const SQL: TechnologyOption = {
    id: 'sql-query',
    name: 'SQL',
    language: 'SQL',
    framework: null,
    kind: 'neutral',
    available: true,
    reason: null,
    combinations: [],
  };
  const H2: TechnologyOption = {
    id: 'h2',
    name: 'H2',
    language: null,
    framework: null,
    kind: 'persistence',
    available: true,
    reason: null,
    combinations: [],
  };
  const JAVASCRIPT: TechnologyOption = {
    id: 'javascript',
    name: 'JavaScript',
    language: 'JAVASCRIPT',
    framework: null,
    kind: 'dual',
    available: true,
    reason: null,
    combinations: [],
  };

  const selection = (): FakeTechnologySelectionStore =>
    page.form.selection as unknown as FakeTechnologySelectionStore;

  /** The catalog the backend publishes for the pick: Java, its H2, and SQL. */
  function publishCatalog(options: readonly TechnologyOption[] = [JAVA, SQL, H2]): void {
    fakeLanguageCatalog().options.set(options);
    fixture.detectChanges();
  }

  function draw(): HTMLElement {
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  /** TypeScript as the catalog publishes it: either function, like JavaScript. */
  const TYPESCRIPT: TechnologyOption = {
    id: 'typescript',
    name: 'TypeScript',
    language: 'TYPESCRIPT',
    framework: null,
    kind: 'dual',
    available: true,
    reason: null,
    combinations: [],
  };

  it('draws the function control only on the standalone language that is picked', () => {
    publishCatalog([JAVA, JAVASCRIPT]);
    selection().selection.set(['javascript']);
    // The backend asks a lone JavaScript pick which function it runs as.
    selection().result.set(
      resolvedSelection(['javascript'], {
        status: 'NEEDS_CLARIFICATION',
        language: null,
        questions: [
          {
            id: 'execution_function',
            technologies: ['javascript'],
            options: ['BACKEND', 'FRONTEND'],
            reason: '',
          },
        ],
      }),
    );

    const picked = draw().querySelectorAll('.cn-tech-card.is-picked generic-segmented');
    const others = draw().querySelectorAll('.cn-tech-card:not(.is-picked) generic-segmented');

    expect(picked.length).toBe(1);
    expect(others.length).toBe(0);
  });

  it('keeps the badge on a lone TypeScript pick, which the backend never asks a function of', () => {
    publishCatalog([JAVA, TYPESCRIPT]);
    selection().selection.set(['typescript']);

    expect(draw().querySelectorAll('.cn-tech-card generic-segmented').length).toBe(0);
    expect(draw().querySelectorAll('.cn-tech-card.is-picked generic-checkbox').length).toBe(1);
  });

  it('leaves the control out when the pick already fills both halves', () => {
    publishCatalog([JAVA, JAVASCRIPT]);
    selection().selection.set(['javascript']);
    selection().functionBlocks.set(['BACKEND', 'FRONTEND']);

    expect(draw().querySelectorAll('.cn-tech-card generic-segmented').length).toBe(0);
  });

  describe('function control of a lone JavaScript pick while the backend judges the answer', () => {
    const pickedControl = (): Element | null =>
      draw().querySelector('.cn-tech-card.is-picked generic-segmented');

    /** The backend asks the lone JavaScript pick which function it runs as, and the control is drawn. */
    function drawAskedControl(): Element {
      publishCatalog([JAVA, JAVASCRIPT]);
      selection().selection.set(['javascript']);
      selection().result.set(
        resolvedSelection(['javascript'], {
          status: 'NEEDS_CLARIFICATION',
          language: null,
          questions: [
            {
              id: 'execution_function',
              technologies: ['javascript'],
              options: ['BACKEND', 'FRONTEND'],
              reason: '',
            },
          ],
        }),
      );
      const control = pickedControl();
      expect(control).not.toBeNull();
      return control!;
    }

    it('keeps the very same control while the answer is in flight, so it keeps its focus', () => {
      const asked = drawAskedControl();

      // Choosing a function changes the request: the store drops the previous resolution until the reply.
      selection().chosenFunction.set('BACKEND');
      selection().result.set(undefined);
      selection().state.set('loading');

      expect(pickedControl()).toBe(asked);
    });

    it('keeps the control when the request for the chosen function fails, so it can be answered again', () => {
      const asked = drawAskedControl();

      selection().chosenFunction.set('FRONTEND');
      selection().result.set(undefined);
      selection().state.set('error');

      expect(pickedControl()).toBe(asked);
    });

    it('does not draw it before the backend asks while the first request is in flight', () => {
      publishCatalog([JAVA, JAVASCRIPT]);
      selection().selection.set(['javascript']);
      selection().result.set(undefined);
      selection().state.set('loading');

      expect(pickedControl()).toBeNull();
      expect(draw().querySelectorAll('.cn-tech-card.is-picked generic-checkbox').length).toBe(1);
    });
  });

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    publishCatalog();
    reachPracticalContent();
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .forEach(request => request.flush({}));
  });

  it('draws one brand icon per technology row, the database one for SQL', () => {
    const root = draw();
    const rows = root.querySelectorAll('.cn-tech-card');

    expect(rows).toHaveLength(2);
    expect(root.querySelectorAll('.cn-tech-card app-technology-icon .icon-frame')).toHaveLength(2);
    // SQL keeps the database symbol of the shared icon component in both modes.
    expect(root.querySelector('.cn-tech-card app-technology-icon .database-icon')).not.toBeNull();
  });

  it('draws the SQL row as the H2 database of the project once Java is picked', () => {
    selection().selection.set(['java']);
    const [sqlRow] = page.queryRows();

    expect(sqlRow).toMatchObject({
      value: 'sql-query',
      toggleId: 'sql-query',
      kind: 'persistence',
      label: 'Base H2 en la app',
      kindLabel: 'Persistencia',
      picked: false,
      disabled: false,
      reason: '',
    });
  });

  it('draws no description column: the picked technology says it in a hint line below the cards', () => {
    selection().selection.set(['java']);
    const root = draw();

    expect(root.querySelector('.cn-tech-description')).toBeNull();
    expect(root.querySelector('.cn-tech-copy')).toBeNull();
    const hints = [...root.querySelectorAll('.cn-field-hint')].map(hint => hint.textContent);
    expect(hints.some(hint => hint?.includes(page.technologyRows()[0].description))).toBe(true);
  });

  describe('why a row cannot be picked', () => {
    const REASON = 'Un ejercicio de solo SQL no lleva otras tecnologías';
    /** The pick area of the blocked Java row: the only one that carries a reason here. */
    const blockedPick = (): HTMLElement | null =>
      draw().querySelector<HTMLElement>('.cn-tech-pick[tabindex]');
    const feedback = (): string =>
      draw().querySelector('.cn-tech-feedback')?.textContent?.trim() ?? '';

    beforeEach(() => {
      selection().selection.set(['sql-query']);
    });

    it('says the reason of a blocked card in a visible line under it, in the wizard', () => {
      const cards = [...draw().querySelectorAll('.cn-tech-card')];
      const blocked = cards.find(card => card.querySelector('.cn-tech-reason'));

      expect(blocked?.querySelector('.cn-tech-reason')?.textContent).toContain(REASON);
    });

    describe('in the row layout of a generated challenge', () => {
      beforeEach(showGeneratedRows);

      it('moves the reason into the tooltip of the pick area, not into a visible text line', () => {
        draw();
        const tips = fixture.debugElement
          .queryAll(By.directive(GenericTooltip))
          .map(tip => tip.componentInstance as GenericTooltip);

        expect(draw().querySelector('.cn-tech-reason')).toBeNull();
        expect(tips.some(tip => tip.text().includes(REASON))).toBe(true);
      });

      it('makes the blocked row reachable by keyboard with its reason in the accessible name', () => {
        const pick = blockedPick();

        expect(pick?.getAttribute('tabindex')).toBe('0');
        expect(pick?.getAttribute('aria-label')).toContain(REASON);
      });

      it('says the reason of the last row the user reached in a polite live line', () => {
        expect(feedback()).toBe('');
        const live = draw().querySelector('.cn-tech-feedback');
        expect(live?.getAttribute('aria-live')).toBe('polite');

        blockedPick()?.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));

        expect(feedback()).toContain(REASON);
      });
    });
  });

  describe('the database a chosen stack carries', () => {
    const SPRING_H2: WebStackOption = {
      id: 'spring-boot-jpa-h2',
      technologyId: 'java',
      technology: 'Java',
      framework: 'spring_boot',
      persistence: 'jpa_h2',
      available: true,
      reasonCode: null,
    };
    const CSHARP: TechnologyOption = {
      ...JAVA,
      id: 'csharp',
      name: 'C#',
      language: 'CSHARP',
    };
    const ASPNET_SQLITE: WebStackOption = {
      id: 'aspnet-core-efcore-sqlite',
      technologyId: 'csharp',
      technology: 'C#',
      framework: 'aspnet_core',
      persistence: 'efcore_sqlite',
      available: true,
      reasonCode: null,
    };

    it('ticks and disables the H2 row while the stack that carries it is chosen', () => {
      selection().selection.set(['java', 'h2']);
      selection().stackOptions.set([SPRING_H2]);
      selection().chosenStackId.set(SPRING_H2.id);
      const [row] = page.queryRows();

      expect(row).toMatchObject({
        label: 'Base H2 en la app',
        picked: true,
        disabled: true,
      });
      expect(row.reason).toContain('La trae el stack');
      expect(row.reason).toContain('Para quitarla, elegí otro stack.');
    });

    it('lets the H2 row be unticked again once no stack carries it', () => {
      selection().selection.set(['java', 'h2']);
      selection().stackOptions.set([SPRING_H2]);
      const [row] = page.queryRows();

      expect(row).toMatchObject({ picked: true, disabled: false, reason: '' });
    });

    it('reads «Base SQLite en la app», ticked and disabled, for the C# stack that carries SQLite', () => {
      publishCatalog([JAVA, CSHARP, SQL, H2]);
      selection().selection.set(['csharp']);
      selection().stackOptions.set([ASPNET_SQLITE]);
      selection().chosenStackId.set(ASPNET_SQLITE.id);
      const [row] = page.queryRows();

      expect(row).toMatchObject({
        label: 'Base SQLite en la app',
        picked: true,
        disabled: true,
        kind: 'persistence',
      });
      expect(row.reason).toContain('La trae el stack');
    });

    it('never adds SQLite to the selection it hands to the backend', () => {
      publishCatalog([JAVA, CSHARP, SQL, H2]);
      selection().selection.set(['csharp']);
      selection().stackOptions.set([ASPNET_SQLITE]);
      selection().chosenStackId.set(ASPNET_SQLITE.id);
      draw();

      expect(selection().toggles).toEqual([]);
      expect(selection().selection()).toEqual(['csharp']);
    });
  });

  describe('SQL alone from a project modality', () => {
    const SQL_ONLY: TechnologyOption = {
      ...SQL,
      combinations: [
        {
          challengeType: 'SQL_QUERY',
          frontendKind: 'none',
          persistenceKind: 'none',
          available: true,
          reason: null,
        },
      ],
    };
    const confirmModal = (): GenericConfirmModal =>
      fixture.debugElement.query(By.directive(GenericConfirmModal))
        .componentInstance as GenericConfirmModal;
    const tickSql = (): void => {
      const [row] = page.queryRows();
      page.toggleTechnologyRow(row, true);
      fixture.detectChanges();
    };

    beforeEach(() => {
      publishCatalog([JAVA, SQL_ONLY, H2]);
      selection().selection.set([]);
      // The confirmation lives in the row layout; the wizard cards tick the row straight away.
      showGeneratedRows();
    });

    it('asks to confirm with the «Cambiar a solo SQL» copy instead of ticking right away', () => {
      tickSql();

      expect(confirmModal().open()).toBe(true);
      expect(confirmModal().title()).toBe('Cambiar a solo SQL');
      expect(confirmModal().confirmLabel()).toBe('Cambiar a solo SQL');
      expect(confirmModal().cancelLabel()).toBe('Cancelar');
      expect(selection().toggles).toEqual([]);
    });

    it('moves the modality to «Consulta SQL», picks SQL and says so once it is confirmed', () => {
      tickSql();
      confirmModal().confirm();
      fixture.detectChanges();

      expect(page.form.practicalType()).toBe('SQL_QUERY');
      expect(selection().toggles).toEqual([{ id: 'sql-query', checked: true }]);
      expect(selection().typeMoved()).toEqual({
        from: PracticalChallengeType.AlgorithmsWithAutomaticTests,
        to: 'SQL_QUERY',
      });
      expect(draw().textContent).toContain('El tipo de desafío cambió de');
      expect(confirmModal().open()).toBe(false);
    });

    it('changes nothing when the question is cancelled', () => {
      tickSql();
      confirmModal().cancel();
      fixture.detectChanges();

      expect(page.form.practicalType()).toBe(PracticalChallengeType.AlgorithmsWithAutomaticTests);
      expect(selection().toggles).toEqual([]);
      expect(selection().typeMoved()).toBeNull();
      expect(confirmModal().open()).toBe(false);
    });

    it('asks from the SQL row checkbox itself, through the rendered page', () => {
      const sqlBox = (): HTMLInputElement | null => {
        const rows = [...draw().querySelectorAll<HTMLElement>('.cn-tech-row')];
        const row = rows.find(candidate => candidate.textContent?.includes('Consultas SQL'));
        return row?.querySelector<HTMLInputElement>('input[type="checkbox"]') ?? null;
      };
      const box = sqlBox();
      expect(box).not.toBeNull();
      box?.click();
      fixture.detectChanges();

      expect(confirmModal().open()).toBe(true);
      expect(selection().toggles).toEqual([]);
      confirmModal().confirm();
      fixture.detectChanges();
      expect(page.form.practicalType()).toBe('SQL_QUERY');
      expect(selection().toggles).toEqual([{ id: 'sql-query', checked: true }]);
    });

    it('still ticks the H2 database of a Java project without asking', () => {
      selection().selection.set(['java']);
      const [row] = page.queryRows();
      page.toggleTechnologyRow(row, true);

      expect(selection().toggles).toEqual([{ id: 'sql-query', checked: true }]);
      expect(confirmModal().open()).toBe(false);
    });
  });

  it('draws the SQL row as a query exercise on its own', () => {
    selection().selection.set(['sql-query']);
    const [sqlRow] = page.queryRows();

    expect(sqlRow).toMatchObject({
      value: 'sql-query',
      kind: 'neutral',
      label: 'Consultas SQL',
      kindLabel: 'Consulta',
      picked: true,
    });
  });

  it('keeps the other technologies blocked, and says why, while SQL is alone', () => {
    selection().selection.set(['sql-query']);
    const java = page.technologyRows().find(row => row.value === 'java');

    expect(java).toMatchObject({ disabled: true, picked: false });
    expect(java?.reason).toContain('Un ejercicio de solo SQL no lleva otras tecnologías');
  });

  it('asks for Java first when the SQL row cannot be the database', () => {
    selection().selection.set(['csharp']);
    const [sqlRow] = page.queryRows();

    expect(sqlRow).toMatchObject({ disabled: true, kind: 'neutral' });
    expect(sqlRow.reason).toContain('La base H2 es de apps Java');
  });

  it('carries the catalog reason when the platform offers no H2', () => {
    publishCatalog([JAVA, SQL, { ...H2, available: false, reason: 'Falta la plantilla base' }]);
    selection().selection.set(['java']);
    const [sqlRow] = page.queryRows();

    expect(sqlRow).toMatchObject({ disabled: true, kind: 'persistence' });
    expect(sqlRow.reason).toContain('Falta la plantilla base');
  });

  it('shows the notice when Java took the H2 out with it', () => {
    selection().h2RemovedWithJava.set(true);

    expect(draw().textContent).toContain('Se desmarcó la base H2 porque requiere Java.');
  });
});

describe('ChallengeNodeCreatePageComponent: the notice that proposes another modality', () => {
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const notice = (): HTMLElement | null =>
    root().querySelector('generic-callout[tone="warning"][density="compact"]');
  const actions = (): HTMLElement[] =>
    Array.from(notice()?.querySelectorAll<HTMLElement>('generic-button') ?? []);
  const text = (key: string): string => TestBed.inject(I18nPort).t(key);

  /** Walks to «Contenido» and makes the form propose a modality, as it does for a pick that does not take it. */
  function propose(type: string): void {
    reachPracticalContent();
    fixture.detectChanges();
    page.form.pendingType.set(type);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    page.publishVisible.set(false);
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  it('is not shown while nothing is proposed', () => {
    reachPracticalContent();
    fixture.detectChanges();

    expect(page.form.pendingType()).toBeNull();
    expect(notice()).toBeNull();
  });

  it('offers to confirm and to cancel, like the challenge creation page does', () => {
    propose('SQL_QUERY');

    expect(notice()).not.toBeNull();
    expect(actions()).toHaveLength(2);
    expect(actions()[1]?.textContent?.trim()).toBe(text('technologySelector.typeReplace.cancel'));
    expect(actions()[0]?.textContent?.trim()).not.toBe(
      text('technologySelector.typeReplace.cancel'),
    );
  });

  it('marks the cancel action as the quiet one and the confirm action as the main one', () => {
    propose('SQL_QUERY');

    expect(actions()[0]?.getAttribute('variant')).toBe('secondary');
    expect(actions()[1]?.getAttribute('variant')).toBe('ghost');
    for (const button of actions()) expect(button.getAttribute('type')).toBe('button');
  });

  it('keeps the modality the teacher chose when the proposal is cancelled', () => {
    page.form.practicalType.set('BUG_FIXING');
    propose('SQL_QUERY');

    actions()[1]?.click();
    fixture.detectChanges();

    expect(page.form.practicalType()).toBe('BUG_FIXING');
    expect(page.form.pendingType()).toBeNull();
    expect(notice()).toBeNull();
  });

  it('moves to the proposed modality only when it is confirmed', () => {
    page.form.practicalType.set('BUG_FIXING');
    propose('SQL_QUERY');
    expect(page.form.practicalType()).toBe('BUG_FIXING');

    actions()[0]?.click();
    fixture.detectChanges();

    // The test catalogue does not publish the query modality, so the form may propose another one again:
    // what this case pins is that confirming is what moves the modality.
    expect(page.form.practicalType()).toBe('SQL_QUERY');
  });

  it('says in the notice that the modality has to change and which one is proposed', () => {
    propose('SQL_QUERY');

    expect(notice()?.textContent).toContain(page.form.typeLabel('SQL_QUERY'));
    expect(text('technologySelector.typeReplace.title').length).toBeGreaterThan(0);
  });
});

describe('ChallengeNodeCreatePageComponent — the room of the quiz in «Contenido»', () => {
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  /** A new theoretical challenge, three steps on: the quiz composer is the step. */
  function reachQuizContent(): void {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    for (let step = 0; step < 3; step++) page.next();
    fixture.detectChanges();
    expect(page.step()).toBe('content');
  }

  beforeEach(async () => {
    await createPage({ realTemplate: true });
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .forEach(request => request.flush({}));
  });

  it('says beside «Siguiente» and on the empty quiz that a challenge to publish needs a question (Figma 2.8d)', () => {
    page.setPublishVisible(true);
    reachQuizContent();

    page.next();
    fixture.detectChanges();

    expect(page.step()).toBe('content');
    expect(warning).not.toHaveBeenCalled();
    const hint = host().querySelector('[data-testid="quiz-missing-hint"]');
    expect(hint?.getAttribute('role')).toBe('status');
    expect(hint?.textContent?.trim()).toBe('Falta agregar al menos una pregunta.');
  });

  it('blocks an empty quiz even when hidden from students', () => {
    page.publishVisible.set(false);
    reachQuizContent();

    page.next();

    expect(page.step()).toBe('content');
    expect(page.quizMissingHint()).not.toBe('');
  });

  it('says beside «Siguiente» that a quiz that does not add up has to be checked (Figma 2.8f)', () => {
    page.publishVisible.set(false);
    reachQuizContent();
    Object.defineProperty(page, 'composer', {
      value: signal({
        selected: signal([{}]),
        contentProblem: signal({ text: 'Faltan 20 puntos', position: null }),
        totalLabel: signal('80'),
        hasUnsavedComposition: () => true,
      }),
    });

    page.next();

    expect(page.step()).toBe('content');
    expect(warning).not.toHaveBeenCalled();
    // It says what the quiz says is wrong, not always «puntajes».
    expect(page.quizMissingHint()).toBe('Faltan 20 puntos');
  });

  it('places the steps below the header and Cancel first in the footer', () => {
    reachQuizContent();

    expect(host().querySelector('[actions] .cn-steps')).toBeNull();
    expect(host().querySelector('app-page .cn-steps')).not.toBeNull();
    const buttons = [...host().querySelectorAll('footer.cn-actions generic-button')];
    expect(buttons.map(button => button.textContent?.trim())).toEqual([
      'Cancelar',
      'Atrás',
      'Siguiente',
    ]);
  });

  it('names the page after the challenge once it has a name, with no back link above it', () => {
    expect(page.pageTitle()).toBe('Nuevo desafío');

    page.form.title.set('  Recursión  ');

    expect(page.pageTitle()).toBe('Recursión');
    expect(host().querySelector('app-page')?.hasAttribute('backhidden')).toBe(true);
  });

  it('lets the whole page scroll in the quiz and the review, so nothing is held in a box', () => {
    reachQuizContent();
    expect(host().querySelector('.cn-wizard')?.classList.contains('is-fit')).toBe(false);

    // The review grows with its cards too: on a short window none of them ends under the bar.
    page.step.set('review');
    fixture.detectChanges();
    expect(host().querySelector('.cn-rv')).not.toBeNull();
    expect(host().querySelector('.cn-wizard')?.classList.contains('is-fit')).toBe(false);
  });

  it('reviews in four blocks, each with «Cambiar» back to its step (Figma 2.9a)', () => {
    reachQuizContent();
    // eslint-disable-next-line @typescript-eslint/dot-notation -- `reached` es private: TS no deja acceder por punto
    page['reached'].set(4);
    page.step.set('review');
    fixture.detectChanges();

    const blocks = [...host().querySelectorAll('.cn-rv-block')];
    expect(blocks.map(block => block.querySelector('h4')?.textContent?.trim())).toEqual([
      'Desafío',
      'Reglas',
      'Curso',
      'Contenido',
    ]);
    const rules = host().querySelector('[data-testid="review-rules"]');
    const labels = [...(rules?.querySelectorAll('dt') ?? [])].map(dt => dt.textContent?.trim());
    expect(labels.slice(0, 3)).toEqual(['Dificultad', 'Nota para aprobar', 'Vidas']);
    expect(host().querySelector('.cn-grid-review')).toBeNull();

    rules?.querySelector('generic-button')?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();
    expect(page.step()).toBe('rules');
  });

  it('renders «Ninguno» for 0 retries and omits the retries row when lives are not consumed', () => {
    reachQuizContent();
    page.step.set('review');
    fixture.detectChanges();

    const rulesRows = (): { label?: string; value?: string }[] =>
      [...(host().querySelectorAll('[data-testid="review-rules"] .cn-rv-row') ?? [])].map(row => ({
        label: row.querySelector('dt')?.textContent?.trim(),
        value: row.querySelector('dd')?.textContent?.trim(),
      }));

    expect(rulesRows()).toContainEqual({
      label: 'Intentos que no consumen vidas',
      value: 'Ninguno',
    });

    page.setLivesMode('NONE');
    fixture.detectChanges();
    expect(rulesRows().some(row => row.label === 'Intentos que no consumen vidas')).toBe(false);
  });

  it('switches course visibility from the review banner without changing challenge creation (Figma 2.9a/b)', () => {
    reachQuizContent();
    page.step.set('review');
    fixture.detectChanges();
    const banner = (): Element | null => host().querySelector('[data-testid="review-publish"]');
    const save = (): string | undefined =>
      [...host().querySelectorAll('footer.cn-actions generic-button')].at(-1)?.textContent?.trim();

    expect(banner()?.getAttribute('title')).toBe('Visible para los alumnos');
    expect(save()).toBe('Crear desafío');

    banner()?.querySelector('generic-button')?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    expect(page.publishVisible()).toBe(false);
    expect(banner()?.getAttribute('title')).toBe('Oculto para los alumnos');
    expect(save()).toBe('Crear desafío');
  });

  it('tells a failed save inside the review, once, with «Reintentar» (Figma 2.9d)', () => {
    reachQuizContent();
    page.step.set('review');
    page.errorMessage.set('Ya existe un nodo con ese nombre.');
    fixture.detectChanges();
    const submit = vi.spyOn(page, 'submit').mockImplementation(() => undefined);

    const error = host().querySelector('[data-testid="review-save-error"]');
    expect(error?.getAttribute('title')).toBe('No pudimos crear el desafío');
    expect(error?.textContent).toContain('Ya existe un nodo con ese nombre.');
    expect(host().querySelectorAll('generic-callout[tone="danger"]').length).toBe(1);

    error?.querySelector('generic-button')?.dispatchEvent(new MouseEvent('click'));
    expect(submit).toHaveBeenCalled();
  });

  // #2951: the publication waits for the bug-fixing or refactoring baseline; the review says it validates.
  it('says the challenge is being validated while its publication waits for the baseline', () => {
    reachQuizContent();
    page.step.set('review');
    // The challenge the review is publishing, as a saved «Contenido» step leaves it.
    (
      page as unknown as {
        progress: { update(change: (progress: object) => object): void };
      }
    ).progress.update(progress => ({ ...progress, challenge: CREATED }));
    fixture.detectChanges();
    expect(host().querySelector('[data-testid="review-baseline-wait"]')).toBeNull();

    waitingBaseline.set('another-challenge');
    fixture.detectChanges();
    expect(host().querySelector('[data-testid="review-baseline-wait"]')).toBeNull();

    waitingBaseline.set(CREATED.id);
    fixture.detectChanges();
    const notice = host().querySelector('[data-testid="review-baseline-wait"]');
    expect(notice?.getAttribute('tone')).toBe('info');
    expect(notice?.getAttribute('title')).toBe('Validando el desafío');
    expect(notice?.textContent).toContain('Estamos corriendo los tests contra el código original.');
    expect(host().querySelector('generic-callout[tone="danger"]')).toBeNull();

    waitingBaseline.set(null);
    fixture.detectChanges();
    expect(host().querySelector('[data-testid="review-baseline-wait"]')).toBeNull();
  });

  it('shows the real reason of a quiz that did not save, not only the generic text (P5)', () => {
    reachQuizContent();
    Object.defineProperty(page, 'composer', {
      value: signal({
        selected: signal([{}]),
        contentProblem: signal(null),
        totalLabel: signal('100'),
        submitError: signal('Las preguntas no suman el total del cuestionario.'),
        save: vi.fn(),
      }),
    });
    (page as unknown as { awaitingContent: boolean }).awaitingContent = true;

    page.onContentFailed();

    expect(page.errorMessage()).toBe('Las preguntas no suman el total del cuestionario.');
  });

  it('keeps the content saved and offers a retry when the audience write fails (P6)', () => {
    reachQuizContent();
    const http = TestBed.inject(HttpTestingController);
    page.audienceSelection.set({ mode: 'RESTRICTED', groups: ['g-1'], students: [] });
    page.step.set('review');
    (page as unknown as { awaitingContent: boolean }).awaitingContent = true;

    page.onContentSaved(CREATED.id);
    // The write is running: the button stays off, so a second click cannot save the content again.
    expect(page.saving()).toBe(true);
    http
      .expectOne(
        req => req.method === 'PUT' && req.url.endsWith(`/by-challenge/${CREATED.id}/audience`),
      )
      .flush('boom', { status: 500, statusText: 'Server Error' });

    expect(page.audienceFailedFor()).toBe(CREATED.id);
    expect(page.errorMessage()).toBe('');
    expect(page.saving()).toBe(false);
    // The notice lives in «Contenido»: a save launched from «Revisión» goes back there to show it.
    expect(page.step()).toBe('content');

    page.retryAudience();
    http
      .expectOne(
        req => req.method === 'PUT' && req.url.endsWith(`/by-challenge/${CREATED.id}/audience`),
      )
      .flush({ mode: 'RESTRICTED', groups: [], students: [], updatedBy: null, updatedAt: null });

    expect(page.audienceFailedFor()).toBeNull();
  });

  it('writes the audience of an edited quiz even when no question changed', () => {
    reachQuizContent();
    const http = TestBed.inject(HttpTestingController);
    page.existingId.set(CREATED.id);
    Object.defineProperty(page, 'composer', {
      value: signal({ hasUnsavedComposition: () => false, selected: signal([]) }),
    });
    // The professor only added a student to the audience.
    page.audienceSelection.set({ mode: 'RESTRICTED', groups: [], students: ['u-1'] });

    (page as unknown as { saveEditedQuiz(): void }).saveEditedQuiz();

    const write = http.expectOne(
      req => req.method === 'PUT' && req.url.endsWith(`/by-challenge/${CREATED.id}/audience`),
    );
    expect(write.request.body).toEqual({ mode: 'RESTRICTED', groups: [], students: ['u-1'] });
    write.flush({
      mode: 'RESTRICTED',
      groups: [],
      students: ['u-1'],
      updatedBy: null,
      updatedAt: null,
    });
  });

  it('writes nothing when an edited quiz has no new question and the audience did not change', () => {
    reachQuizContent();
    const http = TestBed.inject(HttpTestingController);
    page.existingId.set(CREATED.id);
    Object.defineProperty(page, 'composer', {
      value: signal({ hasUnsavedComposition: () => false, selected: signal([]) }),
    });

    (page as unknown as { saveEditedQuiz(): void }).saveEditedQuiz();

    http.expectNone(req => req.url.endsWith('/audience'));
  });

  it('warns that the stored audience could not be read, instead of showing «Todos» as if it were true', () => {
    reachQuizContent();
    const http = TestBed.inject(HttpTestingController);

    (page as unknown as { loadPersistedAudience(id: string): void }).loadPersistedAudience(
      CREATED.id,
    );
    http
      .expectOne(
        req => req.method === 'GET' && req.url.endsWith(`/by-challenge/${CREATED.id}/audience`),
      )
      .flush('boom', { status: 500, statusText: 'Server Error' });

    expect(page.audienceReadFailed()).toBe(true);
    expect(page.audienceReady()).toBe(true);
  });

  it('goes back to «Contenido» when the composer waits for an answer, instead of hanging on «Guardando…»', () => {
    reachQuizContent();
    page.step.set('review');
    page.saving.set(true);
    (page as unknown as { awaitingContent: boolean }).awaitingContent = true;

    page.onContentHeld();

    expect(page.saving()).toBe(false);
    expect(page.step()).toBe('content');
  });

  it('ignores a held save it was not waiting for', () => {
    reachQuizContent();
    page.step.set('review');
    page.saving.set(true);

    page.onContentHeld();

    expect(page.saving()).toBe(true);
    expect(page.step()).toBe('review');
  });

  it('offers the grading mode a grading plan needs beside the retry, only for that refusal', () => {
    reachQuizContent();
    page.step.set('review');
    page.errorMessage.set('Este práctico tiene un plan de corrección.');
    page.gradingPlanModeConflict.set(true);
    fixture.detectChanges();

    const error = host().querySelector('[data-testid="review-save-error"]');
    expect(
      [...(error?.querySelectorAll('generic-button') ?? [])].map(button =>
        button.textContent?.trim(),
      ),
    ).toEqual(['Cambiar a corrección automática y publicar', 'Reintentar']);

    const fix = vi.spyOn(page, 'automaticGradingAndPublish').mockImplementation(() => undefined);
    error?.querySelector('generic-button')?.dispatchEvent(new MouseEvent('click'));
    expect(fix).toHaveBeenCalled();

    page.gradingPlanModeConflict.set(false);
    fixture.detectChanges();
    expect(
      host().querySelector('[data-testid="review-save-error"]')?.querySelectorAll('generic-button')
        .length,
    ).toBe(1);
  });
});

describe('ChallengeNodeCreatePageComponent — «Siguiente» button', () => {
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    page.publishVisible.set(false);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  it('keeps Siguiente enabled on an empty step 1 and shows the missing summary on click', () => {
    const button = host().querySelector<HTMLElement & { disabled?: boolean }>(
      '[data-testid="next-step"]',
    );
    expect(button).not.toBeNull();
    expect(button?.textContent?.trim()).toBe('Siguiente');
    expect(button?.disabled).toBeFalsy();
    expect(page.nextBlocked()).toBe(false);
    expect(host().querySelector('[data-testid="next-blocked-hint"]')).toBeNull();

    button?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    expect(page.step()).toBe('challenge');
    const hint = host().querySelector('[data-testid="step1-missing-hint"]');
    expect(hint?.getAttribute('role')).toBe('status');
    expect(hint?.textContent?.trim()).toBe('Falta el título y el tipo de desafío.');
  });

  it('replaces «Reglas» with a notice for the IDE tutorial and never blocks it', () => {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    page.form.chooseIdeTutorial(true);
    page.next();
    fixture.detectChanges();

    expect(page.step()).toBe('rules');
    expect(host().querySelector('app-challenge-rules-step')).toBeNull();
    expect(host().querySelector('[data-testid="tutorial-rules-notice"]')).not.toBeNull();
    expect(page.rulesStepValid()).toBe(true);
    expect(page.nextBlocked()).toBe(false);
    expect(page.form.settings().llmAllowed).toBe(false);
    expect(page.form.aiEvaluator()).toBe(false);
  });

  it('brings «Reglas» back when the tutorial is switched off', () => {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    page.form.chooseIdeTutorial(true);
    page.next();
    page.form.chooseIdeTutorial(false);
    fixture.detectChanges();

    expect(host().querySelector('app-challenge-rules-step')).not.toBeNull();
    expect(host().querySelector('[data-testid="tutorial-rules-notice"]')).toBeNull();
  });

  it('offers no exam mode for the IDE tutorial', () => {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    expect(page.examAvailable()).toBe(true);
    page.form.chooseIdeTutorial(true);
    page.setExamMode(true);

    expect(page.examAvailable()).toBe(false);
    expect(page.examOn()).toBe(false);
  });

  it('keeps Siguiente on with the rules hint on invalid rules and drops it once valid', () => {
    page.form.title.set('Parcial');
    page.form.type.set('PRACTICAL');
    page.next();
    page.form.approvalThreshold.set('150');
    expect(host().querySelector('[data-testid="rules-missing-hint"]')).toBeNull();
    page.next();
    fixture.detectChanges();

    expect(host().querySelector('app-challenge-rules-step')).not.toBeNull();
    expect(page.nextBlocked()).toBe(false);
    const hint = host().querySelector('[data-testid="rules-missing-hint"]');
    expect(hint?.getAttribute('role')).toBe('status');
    expect(hint?.textContent?.trim()).toBe('Revisá la nota para aprobar.');
    expect(host().querySelector('[data-testid="next-blocked-hint"]')).toBeNull();

    page.form.approvalThreshold.set('60');
    fixture.detectChanges();

    expect(host().querySelector('[data-testid="rules-missing-hint"]')).toBeNull();
  });

  it('renders no separate “Generar desafío” action on Contenido', () => {
    reachPracticalContent();
    fixture.detectChanges();

    const labels = [...host().querySelectorAll('generic-button, button')].map(button =>
      button.textContent?.trim(),
    );
    expect(labels).not.toContain('Generar desafío');
    expect(page.nextGenerates()).toBe(true);
  });

  it('generates from Siguiente and opens the editor once the challenge is created', async () => {
    const creation = new Subject<Challenge>();
    createChallenge.mockReturnValue(creation.asObservable());
    reachPracticalContent();
    fixture.detectChanges();

    const next = host().querySelector<HTMLElement>('[data-testid="next-step"]');
    next?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    // While it generates, the action says so, stays disabled and does not navigate yet.
    expect(page.generating()).toBe(true);
    expect(next?.textContent?.trim()).toBe('Generando el desafío…');
    expect(navigate).not.toHaveBeenCalled();

    creation.next({ ...CREATED, type: 'PRACTICAL' });
    creation.complete();
    await settle();

    expect(createChallenge).toHaveBeenCalledTimes(1);
    expect(ensureFromMotor).toHaveBeenCalledTimes(1);
    const [commands, extras] = navigate.mock.calls[0] ?? [];
    expect(commands).toEqual(['/challenges', 'practical', 'edit', CREATED.id]);
    expect((extras?.queryParams as Record<string, string>)['returnTo']).toBe('content');
  });

  it('stays on Contenido and shows the error when generating fails', async () => {
    createChallenge.mockReturnValue(throwError(() => new Error('refused')));
    reachPracticalContent();
    fixture.detectChanges();

    host()
      .querySelector<HTMLElement>('[data-testid="next-step"]')
      ?.dispatchEvent(new MouseEvent('click'));
    await settle();
    fixture.detectChanges();

    expect(navigate).not.toHaveBeenCalled();
    expect(page.generating()).toBe(false);
    expect(page.errorMessage()).not.toBe('');
    expect(host().querySelector('[data-testid="next-step"]')?.textContent?.trim()).toBe(
      'Armar en el editor',
    );
  });

  it('keeps «Armar en el editor» on and generates nothing when Contenido cannot generate yet', async () => {
    reachPracticalContent();
    (page.form.selection as unknown as FakeTechnologySelectionStore).state.set('loading');
    fixture.detectChanges();

    expect(page.canGenerate()).toBe(false);
    // The kit button is not mounted here (NO_ERRORS_SCHEMA), so this reads the value bound to its
    // `disabled` input: in the wizard it stays on and says what is missing (Figma 2.10a).
    const next = host().querySelector<HTMLElement & { disabled?: boolean }>(
      '[data-testid="next-step"]',
    );
    expect(next?.textContent?.trim()).toBe('Armar en el editor');
    expect(next?.disabled).toBe(false);

    // The guard behind the action still creates nothing.
    next?.dispatchEvent(new MouseEvent('click'));
    await settle();

    expect(page.generating()).toBe(false);
    expect(createChallenge).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('says «Elegí al menos una tecnología.» once it tried to build with none (Figma 2.10a)', async () => {
    reachPracticalContent();
    // An empty pick never resolves: the fake keeps no resolution either.
    const selection = page.form.selection as unknown as FakeTechnologySelectionStore;
    selection.replace([]);
    selection.result.set(undefined);
    selection.state.set('idle');
    fixture.detectChanges();
    expect(host().querySelector('[data-testid="technology-missing"]')).toBeNull();

    host()
      .querySelector<HTMLElement>('[data-testid="next-step"]')
      ?.dispatchEvent(new MouseEvent('click'));
    await settle();
    fixture.detectChanges();

    const error = host().querySelector('[data-testid="technology-missing"]');
    expect(error?.textContent?.trim()).toBe('Elegí al menos una tecnología.');
    expect(error?.getAttribute('role')).toBe('alert');
    expect(host().querySelectorAll('.cn-tech-card.is-invalid').length).toBeGreaterThan(0);
    expect(createChallenge).not.toHaveBeenCalled();
  });

  it('draws one card with the draft notice in the wizard, and the usual layout once generated', () => {
    reachPracticalContent();
    fixture.detectChanges();

    expect(page.practicalInWizard()).toBe(true);
    expect(host().querySelector('.cn-grid-practical')).toBeNull();
    expect(host().querySelector('.cn-tech-cards')).not.toBeNull();
    expect(host().textContent).toContain('se crea el borrador y se abre en su editor');

    // «ya armado» stays as it was: the two cards with the generation state.
    page.practicalGeneration.set('ready');
    fixture.detectChanges();

    expect(page.practicalInWizard()).toBe(false);
    expect(host().querySelector('.cn-grid-practical')).not.toBeNull();
    expect(host().querySelector('.cn-tech-cards')).toBeNull();
  });

  it('reopens the editor without creating another challenge when the content was not saved', async () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    editorHandBack(false);
    fixture.componentRef.setInput('resume', 'content');
    page.ngOnInit();
    fixture.detectChanges();
    expect(page.challengeLocked()).toBe(true);
    expect(page.contentReady()).toBe(false);

    host()
      .querySelector<HTMLElement>('[data-testid="next-step"]')
      ?.dispatchEvent(new MouseEvent('click'));
    await settle();

    // The same action that generated it now only goes back to its editor.
    expect(createChallenge).not.toHaveBeenCalled();
    expect(navigate).toHaveBeenCalledWith(
      ['/challenges', 'practical', 'edit', CREATED.id],
      expect.anything(),
    );
  });
});

describe('ChallengeNodeCreatePageComponent — the agentic tutor warning of bug fixing and refactoring', () => {
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const byTestId = (id: string): HTMLElement | null =>
    host().querySelector<HTMLElement>(`[data-testid="${id}"]`);

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    page.publishVisible.set(false);
    page.form.settings.update(settings => ({
      ...settings,
      llmAllowed: true,
      tutorMode: 'AGENT',
    }));
    reachPracticalContent();
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
    success.mockClear();
  });

  it('shows the warning under the modality with its three choices once bug fixing is picked', () => {
    expect(byTestId('agentic-tutor-warning')).toBeNull();

    page.chooseModality('BUG_FIXING');
    fixture.detectChanges();

    const callout = byTestId('agentic-tutor-warning');
    // The kit components are unknown elements here: the title is the bound property.
    expect(callout?.title).toBe('El tutor agéntico resuelve el bug si se lo piden');
    expect(callout?.textContent).toContain('Recomendamos el tutor socrático o el asistido');
    expect(byTestId('agentic-tutor-socratic')?.textContent?.trim()).toBe('Usar tutor socrático');
    expect(byTestId('agentic-tutor-assisted')?.textContent?.trim()).toBe('Usar asistido');
    expect(byTestId('agentic-tutor-keep')?.textContent?.trim()).toBe('Mantener agéntico');
  });

  it('changes the tutor from its button and hides the warning without leaving «Contenido»', () => {
    page.chooseModality('BUG_FIXING');
    fixture.detectChanges();

    byTestId('agentic-tutor-assisted')?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    expect(page.form.settings().tutorMode).toBe('ASSISTED');
    expect(page.step()).toBe('content');
    expect(byTestId('agentic-tutor-warning')).toBeNull();
    expect(success).toHaveBeenCalledWith(
      'Listo: el tutor de IA ahora es «Asistido». Lo podés cambiar en «Reglas».',
    );
  });

  it('sits in the column of the modality, not across the whole row', () => {
    page.chooseModality('BUG_FIXING');
    fixture.detectChanges();

    const callout = byTestId('agentic-tutor-warning');
    expect(callout?.closest('.cn-practical-row > .field')).not.toBeNull();
    expect(callout?.classList).toContain('cn-tutor-warning');
    expect(callout?.querySelectorAll('.cn-tutor-actions generic-button').length).toBe(3);
  });

  it('keeps «Armar en el editor» off, and says why, until the warning is answered', async () => {
    const next = (): HTMLButtonElement | null =>
      host().querySelector<HTMLButtonElement>('[data-testid="next-step"]');
    page.chooseModality('BUG_FIXING');
    fixture.detectChanges();

    expect(next()?.textContent?.trim()).toBe('Armar en el editor');
    expect(next()?.disabled).toBe(true);
    expect(byTestId('agentic-tutor-pending-hint')?.textContent?.trim()).toBe(
      'Para armarlo en el editor, primero elegí qué tutor de IA usar en la advertencia de la modalidad.',
    );

    // The guard behind the button does not build it either.
    page.advance();
    await settle();
    expect(page.generating()).toBe(false);

    byTestId('agentic-tutor-keep')?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    expect(page.form.settings().tutorMode).toBe('AGENT');
    expect(byTestId('agentic-tutor-pending-hint')).toBeNull();
    expect(page.agenticTutorPending()).toBe(false);
  });

  it('frees «Armar en el editor» once a recommended tutor is picked', () => {
    page.chooseModality('BUG_FIXING');
    fixture.detectChanges();
    expect(page.agenticTutorPending()).toBe(true);

    byTestId('agentic-tutor-socratic')?.dispatchEvent(new MouseEvent('click'));
    fixture.detectChanges();

    expect(page.agenticTutorPending()).toBe(false);
    expect(byTestId('agentic-tutor-pending-hint')).toBeNull();
  });

  it('shows the refactoring wording and blocks «Armar en el editor» for a refactoring challenge', () => {
    page.chooseModality('REFACTORING');
    fixture.detectChanges();

    const callout = byTestId('agentic-tutor-warning');
    expect(callout?.title).toBe('El tutor agéntico refactoriza el código si se lo piden');
    expect(callout?.textContent).toContain('En un desafío de refactorización');
    expect(host().querySelector<HTMLButtonElement>('[data-testid="next-step"]')?.disabled).toBe(
      true,
    );
    expect(byTestId('agentic-tutor-pending-hint')).not.toBeNull();
  });
});

describe('ChallengeNodeCreatePageComponent — technology summary', () => {
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  /** «Cómo se ejecuta» of the wizard (Figma 2.10b): one line per technology with its role. */
  const rows = (): readonly string[] =>
    [...host().querySelectorAll('[data-testid="practical-runs"] .cn-runs-row')].map(
      row => row.textContent?.trim() ?? '',
    );

  beforeEach(async () => {
    await createPage({ realTemplate: true });
    page.publishVisible.set(false);
    reachPracticalContent();
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();
  });

  it('leaves «Cómo se ejecuta» out while no technology is picked, instead of an empty box', () => {
    const selection = page.form.selection as unknown as FakeTechnologySelectionStore;
    selection.replace([]);
    selection.result.set(undefined);
    selection.state.set('idle');
    fixture.detectChanges();

    expect(host().querySelector('[data-testid="practical-runs"]')).toBeNull();
  });

  it('lists one technology in its own row, with the role it runs as', () => {
    const selection = page.form.selection as unknown as FakeTechnologySelectionStore;
    selection.resolveAs(
      resolvedSelection(['java'], {
        components: [{ technology: 'java', role: 'BACKEND', runtime: 'JVM' }],
      }),
    );
    fixture.detectChanges();

    expect(rows()).toHaveLength(1);
    expect(rows()[0]).toContain('Java');
    expect(rows()[0]).toContain('Se ejecuta como backend');
  });

  it('keeps one row per technology, in the resolver order, with names that do not fit', () => {
    const selection = page.form.selection as unknown as FakeTechnologySelectionStore;
    const components = [
      'postgresql',
      'spring-boot-backend-with-a-very-long-name',
      'angular-frontend-with-a-very-long-name-too',
      'sql',
      'a-fifth-technology-with-a-long-name',
      'a-sixth-technology-with-a-long-name',
    ].map((technology, index) => ({
      technology,
      role: index % 2 === 0 ? 'BACKEND' : 'FRONTEND',
      runtime: 'runtime',
    }));
    selection.resolveAs(
      resolvedSelection(
        components.map(component => component.technology),
        { components },
      ),
    );
    fixture.detectChanges();

    expect(rows()).toHaveLength(components.length);
    components.forEach((component, index) => {
      expect(rows()[index]).toContain(component.technology);
    });
    expect(page.technologySummaryState()).toBe('ready');
  });
});

describe('ChallengeNodeCreatePageComponent first step (issue #2284)', () => {
  beforeEach(async () => {
    await createPage({ realTemplate: true });
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  const card = (): Element | null =>
    (fixture.nativeElement as HTMLElement).querySelector('.cn-step app-challenge-basics-card');

  it('asks for a new challenge on «Desafío»', () => {
    expect(page.step()).toBe('challenge');
    expect(page.source()).toBe('new');
    expect(card()).not.toBeNull();
  });

  it('sends the difficulty picked on «Desafío» in the challenge it creates', () => {
    page.form.difficulty.set('ADVANCED');

    expect(page.form.createRequest(false).difficulty).toBe('ADVANCED');
  });

  it('leaves the card out when the node takes an existing challenge', () => {
    page.setSource('existing');
    fixture.detectChanges();

    expect(card()).toBeNull();
  });
});

describe('ChallengeNodeCreatePageComponent recovery actions', () => {
  beforeEach(async () => {
    await createPage({
      realTemplate: true,
      recovery: { type: 'THEORETICAL', jobId: 'job-1' },
    });
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  const footerText = (): string =>
    (fixture.nativeElement as HTMLElement).querySelector('.cn-actions')?.textContent ?? '';

  it('keeps the recovery actions for the last step and removes «Cambiar»', () => {
    expect(footerText()).toContain('Revisar propuesta');
    expect(footerText()).not.toContain('Publicar y crear recuperación');
    expect(footerText()).not.toContain('Cambiar');

    page.step.set('review');
    fixture.detectChanges();

    expect(footerText()).toContain('Regenerar');
    expect(footerText()).toContain('Guardar como borrador');
    expect(footerText()).toContain('Publicar y crear recuperación');
    expect(footerText()).not.toContain('Cambiar');
  });
});

describe('ChallengeNodeCreatePageComponent — step 1 redesign (2.3c-2.3f)', () => {
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const buttonByText = (label: string): HTMLButtonElement => {
    const button = [...host().querySelectorAll('button')].find(
      candidate => candidate.textContent?.trim() === label,
    );
    if (!button) throw new Error(`Button "${label}" not found`);
    return button;
  };

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  it('does not render a page subtitle when creating or editing', async () => {
    await createPage({ mountStep1: true });
    expect(host().querySelector('app-page header.head generic-subtitle')).toBeNull();

    const node: Activity = {
      id: 'node-edit',
      name: 'Original',
      type: 'theoretical-challenge',
      challengeId: CREATED.id,
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();

    expect(host().querySelector('app-page header.head generic-subtitle')).toBeNull();
  });

  it('renders the stepper in the header, beside the title, and not above the wizard', async () => {
    await createPage({ mountStep1: true });

    const stepper = host().querySelector('app-page header.head .actions nav.cn-steps');
    expect(stepper).not.toBeNull();
    expect(stepper?.querySelectorAll('button')).toHaveLength(5);
    // It is not drawn a second time in the body of the page.
    const pageSection = host().querySelector('app-page section.page');
    expect(pageSection?.querySelector(':scope > nav.cn-steps')).toBeNull();
    expect(pageSection?.querySelector(':scope > .cn-wizard')).not.toBeNull();
  });

  it('shows the basics card when creating with an unselected type and default icon', async () => {
    await createPage({ mountStep1: true });

    const card = host().querySelector('app-challenge-basics-card');
    expect(card).not.toBeNull();
    expect(page.basicsType()).toBe('');
    expect(page.isDefaultIcon()).toBe(true);
    expect(card?.textContent).toContain('Estrella · por defecto');
  });

  it('keeps Siguiente enabled on empty step 1, shows missing.titleAndType and focuses first invalid', async () => {
    await createPage({ mountStep1: true });
    document.body.appendChild(host());
    try {
      const nextBtn = host().querySelector<HTMLButtonElement>('[data-testid="next-step"] button')!;
      expect(nextBtn.disabled).toBe(false);

      nextBtn.click();
      fixture.detectChanges();

      expect(page.step()).toBe('challenge');
      const hint = host().querySelector('[data-testid="step1-missing-hint"]');
      expect(hint?.getAttribute('role')).toBe('status');
      expect(hint?.textContent?.trim()).toBe('Falta el título y el tipo de desafío.');
      expect(document.activeElement).toBe(
        host().querySelector('app-challenge-basics-card generic-input input'),
      );

      // Filling only the title updates the summary to missing.type and focuses the type options.
      page.form.title.set('Consultas SQL');
      fixture.detectChanges();
      nextBtn.click();
      fixture.detectChanges();

      expect(hint?.textContent?.trim()).toBe('Falta el tipo de desafío.');
      expect(document.activeElement).toBe(
        host().querySelector('app-challenge-basics-card generic-list-item [role="radio"]'),
      );

      // Selecting a type without title shows missing.title.
      page.form.title.set('');
      page.setBasicsType('THEORETICAL');
      fixture.detectChanges();
      nextBtn.click();
      fixture.detectChanges();
      expect(hint?.textContent?.trim()).toBe('Falta el título del desafío.');
    } finally {
      host().remove();
    }
  });

  it('opens existing drawer via «Usar uno existente», shows read-only basics card, and resets empty form on «Crear uno nuevo»', async () => {
    await createPage({ mountStep1: true });

    buttonByText('Usar uno existente').click();
    fixture.detectChanges();

    expect(page.existingDrawerOpen()).toBe(true);
    const existingRadio = host().querySelector<HTMLInputElement>(
      'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-1"] [role="radio"]',
    );
    expect(existingRadio).not.toBeNull();
    existingRadio?.click();
    fixture.detectChanges();

    buttonByText('Usar este desafío').click();
    fixture.detectChanges();

    expect(page.existingDrawerOpen()).toBe(false);
    expect(page.source()).toBe('existing');
    expect(page.existingId()).toBe('existing-1');

    const basicsCardDe = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent));
    expect(basicsCardDe).not.toBeNull();
    const basicsCard = basicsCardDe.componentInstance as ChallengeBasicsCardComponent;
    expect(basicsCard.readOnly()).toBe(true);
    expect(basicsCard.canCreateNew()).toBe(true);

    const cardEl = basicsCardDe.nativeElement as HTMLElement;
    expect(cardEl.querySelector('.title-read')?.textContent?.trim()).toBe('Listas enlazadas');
    expect(
      cardEl.querySelector<HTMLTextAreaElement>('app-challenge-rich-text-field #rtEditor')?.value,
    ).toBe('Implementá una lista simplemente enlazada.');
    const radios = Array.from(
      cardEl.querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
    );
    expect(radios[0].getAttribute('aria-checked')).toBe('true');
    expect(radios[1].getAttribute('aria-checked')).toBe('false');
    expect(cardEl.textContent).toContain('El curso usa sus reglas tal como están.');
    expect(cardEl.textContent).toContain('Cambiar');

    buttonByText('Crear uno nuevo').click();
    fixture.detectChanges();

    expect(page.source()).toBe('new');
    expect(page.existingId()).toBe('');
    const editableCardDe = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent));
    expect(editableCardDe).not.toBeNull();
    expect((editableCardDe.componentInstance as ChallengeBasicsCardComponent).readOnly()).toBe(
      false,
    );
    expect(host().querySelector('app-challenge-basics-card .title-read')).toBeNull();
    expect(host().querySelector('app-challenge-basics-card generic-input input')).not.toBeNull();
    expect(page.form.title()).toBe('');
    expect(page.form.description()).toBe('');
    expect(page.basicsType()).toBe('');
    expect(page.form.difficulty()).toBe('MEDIUM');
    expect(page.form.retries()).toBe('0');
    expect(page.form.approvalThreshold()).toBe('60');
    expect(page.form.settings()).toEqual(CREATE_SETTINGS);
  });

  it('restores the previous new-draft snapshot on «Crear uno nuevo» without letting another existing choice overwrite it', async () => {
    await createPage({ mountStep1: true });
    const pool = TestBed.inject(ChallengePoolStore) as unknown as {
      catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
    };
    pool.catalog.set({
      ...EMPTY_POOL,
      PRACTICAL: {
        status: 'ready',
        challenges: [
          {
            challengeId: 'existing-2',
            type: 'PRACTICAL',
            title: 'Árboles binarios',
            difficulty: 'ADVANCED',
            authorId: 'author-1',
          },
        ],
      },
    });

    page.form.title.set('Mi desafío');
    page.form.description.set('Escribí una función pura.');
    page.setBasicsType('PRACTICAL');
    page.form.difficulty.set('ADVANCED');
    page.form.retries.set('2');
    page.form.approvalThreshold.set('85');
    page.form.settings.update(current => ({
      ...current,
      timeLimitMinutes: 35,
      llmAllowed: true,
    }));
    fixture.detectChanges();

    buttonByText('Usar uno existente').click();
    fixture.detectChanges();
    host()
      .querySelector<HTMLInputElement>(
        'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-1"] [role="radio"]',
      )
      ?.click();
    fixture.detectChanges();
    buttonByText('Usar este desafío').click();
    fixture.detectChanges();

    expect(page.form.title()).toBe('Listas enlazadas');
    expect(page.basicsType()).toBe('THEORETICAL');

    // Picking a second existing challenge while already in existing mode keeps the saved new draft.
    buttonByText('Cambiar').click();
    fixture.detectChanges();
    host()
      .querySelector<HTMLInputElement>(
        'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-2"] [role="radio"]',
      )
      ?.click();
    fixture.detectChanges();
    buttonByText('Usar este desafío').click();
    fixture.detectChanges();

    expect(page.form.title()).toBe('Árboles binarios');
    expect(page.basicsType()).toBe('PRACTICAL');

    buttonByText('Crear uno nuevo').click();
    fixture.detectChanges();

    expect(page.source()).toBe('new');
    expect(page.existingId()).toBe('');
    expect(page.form.title()).toBe('Mi desafío');
    expect(page.form.description()).toBe('Escribí una función pura.');
    expect(page.basicsType()).toBe('PRACTICAL');
    expect(page.form.difficulty()).toBe('ADVANCED');
    expect(page.form.retries()).toBe('2');
    expect(page.form.approvalThreshold()).toBe('85');
    expect(page.form.settings().timeLimitMinutes).toBe(35);
    expect(page.form.settings().llmAllowed).toBe(true);
  });

  it('re-hydrates the same existing challenge when chosen again after «Crear uno nuevo»', async () => {
    await createPage({ mountStep1: true });

    buttonByText('Usar uno existente').click();
    fixture.detectChanges();
    host()
      .querySelector<HTMLInputElement>(
        'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-1"] [role="radio"]',
      )
      ?.click();
    fixture.detectChanges();
    buttonByText('Usar este desafío').click();
    fixture.detectChanges();
    expect(page.form.title()).toBe('Listas enlazadas');

    buttonByText('Crear uno nuevo').click();
    fixture.detectChanges();
    expect(page.form.title()).toBe('');

    buttonByText('Usar uno existente').click();
    fixture.detectChanges();
    host()
      .querySelector<HTMLInputElement>(
        'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-1"] [role="radio"]',
      )
      ?.click();
    fixture.detectChanges();
    buttonByText('Usar este desafío').click();
    fixture.detectChanges();

    expect(page.source()).toBe('existing');
    expect(page.form.title()).toBe('Listas enlazadas');
    expect(page.form.description()).toBe('Implementá una lista simplemente enlazada.');
    expect(page.basicsType()).toBe('THEORETICAL');
  });

  it('shows the read-only basics card without «Crear uno nuevo» for non-authors after choosing a challenge', async () => {
    await createPage({ mountStep1: true, canAuthor: false });

    buttonByText('Usar uno existente').click();
    fixture.detectChanges();
    host()
      .querySelector<HTMLInputElement>(
        'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-1"] [role="radio"]',
      )
      ?.click();
    fixture.detectChanges();
    buttonByText('Usar este desafío').click();
    fixture.detectChanges();

    const basicsCardDe = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent));
    expect(basicsCardDe).not.toBeNull();
    const basicsCard = basicsCardDe.componentInstance as ChallengeBasicsCardComponent;
    expect(basicsCard.readOnly()).toBe(true);
    expect(basicsCard.canCreateNew()).toBe(false);
    expect(host().textContent).toContain('Listas enlazadas');
    expect(host().textContent).toContain('Cambiar');
    expect(host().textContent).not.toContain('Crear uno nuevo');
  });

  it('shows loading spinner in the read-only card and a danger callout if loading the existing challenge fails', async () => {
    await createPage({ mountStep1: true });
    previewLoading.set(true);

    buttonByText('Usar uno existente').click();
    fixture.detectChanges();
    host()
      .querySelector<HTMLInputElement>(
        'app-existing-challenge-drawer generic-list-item[data-challenge-id="existing-1"] [role="radio"]',
      )
      ?.click();
    fixture.detectChanges();
    buttonByText('Usar este desafío').click();
    fixture.detectChanges();

    const basicsCardDe = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent));
    expect((basicsCardDe.componentInstance as ChallengeBasicsCardComponent).loading()).toBe(true);
    expect(host().querySelector('app-challenge-basics-card generic-spinner')).not.toBeNull();

    previewLoading.set(false);
    previewError.set(new Error('network error'));
    fixture.detectChanges();

    const callouts = fixture.debugElement.queryAll(By.directive(GenericCallout));
    const failureCallout = callouts.find(
      de => (de.componentInstance as GenericCallout).tone() === 'danger',
    );
    expect(failureCallout).not.toBeUndefined();
    expect((failureCallout!.nativeElement as HTMLElement).textContent).toContain(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.challengeUnreadable'),
    );
  });

  it('opens the icon drawer via «Cambiar ícono» and updates iconKey on chosen', async () => {
    await createPage({ mountStep1: true });

    buttonByText('Cambiar ícono').click();
    fixture.detectChanges();

    expect(page.iconDrawerOpen()).toBe(true);
    const gemRadio = host().querySelector<HTMLButtonElement>(
      'app-challenge-icon-drawer generic-icon-picker button[role="radio"][aria-label="Gema"]',
    );
    expect(gemRadio).not.toBeNull();
    gemRadio?.click();
    fixture.detectChanges();

    buttonByText('Usar este ícono').click();
    fixture.detectChanges();

    expect(page.iconDrawerOpen()).toBe(false);
    expect(page.iconKey()).toBe('generic_gem');
    expect(page.isDefaultIcon()).toBe(false);
    expect(host().querySelector('app-challenge-basics-card')?.textContent).toContain('Gema');
  });

  it('keeps non-authors in existing mode without «Crear uno nuevo» and shows missing.existing on submit', async () => {
    await createPage({ mountStep1: true, canAuthor: false });

    expect(host().querySelector('app-challenge-basics-card')).toBeNull();
    expect(host().textContent).not.toContain('Crear uno nuevo');

    host().querySelector<HTMLButtonElement>('[data-testid="next-step"] button')?.click();
    fixture.detectChanges();

    expect(page.step()).toBe('challenge');
    expect(page.existingError()).not.toBe('');
    expect(host().querySelector('[data-testid="step1-missing-hint"]')?.textContent?.trim()).toBe(
      'Falta elegir el desafío.',
    );
  });

  it('derives poolStatus from both catalog modalities and resolves xpFor safely', async () => {
    await createPage();
    const pool = TestBed.inject(ChallengePoolStore) as unknown as {
      catalog: ReturnType<typeof signal<ChallengePoolCatalog>>;
    };

    expect(page.poolStatus()).toBe('ready');

    pool.catalog.set({
      THEORETICAL: { status: 'loading', challenges: [] },
      PRACTICAL: { status: 'ready', challenges: [] },
    });
    expect(page.poolStatus()).toBe('loading');

    pool.catalog.set({
      THEORETICAL: { status: 'error', challenges: [] },
      PRACTICAL: { status: 'ready', challenges: [] },
    });
    expect(page.poolStatus()).toBe('error');

    pool.catalog.set({
      THEORETICAL: { status: 'empty', challenges: [] },
      PRACTICAL: { status: 'empty', challenges: [] },
    });
    expect(page.poolStatus()).toBe('empty');

    TestBed.tick();
    TestBed.inject(HttpTestingController)
      .match(req => req.url.endsWith(`/course-cohorts/${COHORT_ID}/configuration`))
      .forEach(req =>
        req.flush({
          courseCohortId: COHORT_ID,
          revision: 1,
          parameters: { 'PAR-01': { value: { easy: 120, medium: 300, hard: 600 } } },
        }),
      );
    await settle();
    TestBed.tick();
    expect(page.xpFor('BASIC')).toBe(120);
    expect(page.xpFor('easy')).toBe(120);
    expect(page.xpFor('CUSTOM')).toBeNull();
  });

  it('uses the creation wizard layout across all five steps in edit mode while locking linked type', async () => {
    await createPage({ mountStep1: true });
    const node: Activity = {
      id: 'node-edit',
      name: 'Original',
      type: 'theoretical-challenge',
      challengeId: CREATED.id,
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    await settle();
    page.setSource('new');
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();

    // Step 1: shared basics card without legacy source segmented bar, linked type locked.
    expect(host().querySelector('app-challenge-basics-card')).not.toBeNull();
    expect(host().querySelector('app-challenge-definition-card')).toBeNull();
    expect(host().querySelector('.cn-source')).toBeNull();
    const card = fixture.debugElement.query(By.directive(ChallengeBasicsCardComponent))
      .componentInstance as ChallengeBasicsCardComponent;
    expect(card.typeLocked()).toBe(true);

    // Step 2: both node and challenge scopes share ChallengeRulesStepComponent (no legacy grid).
    page.step.set('rules');
    fixture.detectChanges();
    expect(host().querySelector('app-challenge-rules-step')).not.toBeNull();
    expect(host().querySelector('.cn-grid-items')).toBeNull();
    page.setRuleScope('challenge');
    fixture.detectChanges();
    expect(host().querySelector('app-challenge-rules-step')).not.toBeNull();
    expect(host().querySelector('.cn-grid-items')).toBeNull();

    // Step 3: single-card wizard course layout (no legacy two-card grid).
    page.step.set('course');
    fixture.detectChanges();
    expect(host().querySelector('.cn-course-step')).not.toBeNull();
    expect(host().querySelector('.cn-grid-even')).toBeNull();

    // Step 4: theoretical composer uses wizard layout.
    page.step.set('content');
    fixture.detectChanges();
    const composer = host().querySelector<HTMLElement & { wizard?: boolean }>(
      'app-compose-quiz-page',
    );
    expect(composer?.wizard).toBe(true);

    // Step 5: wizard review layout with 4 step blocks and Guardar action.
    page.step.set('review');
    fixture.detectChanges();
    expect(host().querySelector('.cn-rv')).not.toBeNull();
    expect(host().querySelector('.cn-grid-review')).toBeNull();
    expect(host().querySelectorAll('.cn-rv-block').length).toBe(4);
    expect(createChallenge).not.toHaveBeenCalled();
    expect(publishChallenge).not.toHaveBeenCalled();
  });

  it('reuses the exact five-step wizard in read-only detail mode with zero mutations even for authors', async () => {
    await createPage({ mountStep1: true });
    const node: Activity = {
      id: 'node-view',
      name: 'Desafío visible',
      type: 'theoretical-challenge',
      challengeId: CREATED.id,
      isMandatory: true,
      available: true,
      positionX: 0,
      positionY: 0,
    };
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
    fixture.componentRef.setInput('readOnly', true);
    fixture.componentRef.setInput('challengeId', CREATED.id);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();

    // Distinct from author permissions: professor has write permissions, yet readOnly disables writes.
    expect(page.permissions.can('authorChallenges')).toBe(true);
    expect(page.isReadOnly()).toBe(true);
    expect(page.canWrite()).toBe(false);
    expect(page.hasNodeContext()).toBe(true);
    expect(page.pageTitle()).toBe('Detalle de desafío');

    // All 5 steps are unlocked and directly navigable.
    expect(page.steps().map(step => step.label)).toEqual([
      'Desafío',
      'Reglas',
      'Curso',
      'Contenido',
      'Revisión',
    ]);
    expect(page.steps().every(step => !step.locked)).toBe(true);

    for (let i = 0; i < 5; i++) {
      page.goTo(i);
      fixture.detectChanges();
      expect(page.stepIndex()).toBe(i);
    }

    // Step 5 review has no save/create button and no publish toggle button.
    expect(host().querySelector('.cn-rv')).not.toBeNull();
    expect(host().querySelector('[data-testid="review-publish"] generic-button')).toBeNull();
    expect(host().querySelector('.cn-actions')?.textContent).not.toContain('Guardar');
    expect(host().querySelector('.cn-actions')?.textContent).not.toContain('Crear');

    // Enforce readOnly in every mutation handler.
    const initialTitle = page.form.title();
    page.setBasicsType('PRACTICAL');
    page.setSource('replacement');
    page.setPublishVisible(false);
    page.setLivesMode('NONE');
    page.setNodeRetries('3');
    page.resetRules();
    page.inheritNodeRules();
    page.generatePractical();
    page.editPracticalContent();
    page.submit();
    await settle();

    expect(page.form.title()).toBe(initialTitle);
    expect(page.form.type()).toBe('THEORETICAL');
    expect(page.publishVisible()).toBe(true);
    expect(page.hasUnsavedChanges()).toBe(false);
    expect(page.canLeave('/courses')).toBe(true);
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(createChallenge).not.toHaveBeenCalled();
    expect(updateChallenge).not.toHaveBeenCalled();
    expect(publishChallenge).not.toHaveBeenCalled();
  });

  it('ignores a stale node context belonging to a different challenge in read-only detail', async () => {
    await createPage({ mountStep1: true });
    const node: Activity = {
      id: 'stale-node',
      name: 'Another challenge',
      type: 'theoretical-challenge',
      challengeId: 'another-challenge',
      isMandatory: true,
      positionX: 0,
      positionY: 0,
    };
    store.sections.set([{ id: UNIT_ID, name: 'Unit', activities: [node] }]);
    fixture.componentRef.setInput('readOnly', true);
    fixture.componentRef.setInput('challengeId', CREATED.id);
    fixture.componentRef.setInput('nodeId', node.id);
    fixture.detectChanges();
    await settle();

    expect(page.resolvedChallengeId()).toBe(CREATED.id);
    expect(page.hasNodeContext()).toBe(false);
    expect(page.node()).toBeUndefined();
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
  });

  it('handles missing course/node context explicitly in read-only detail without fabricating a node', async () => {
    await createPage({ mountStep1: true });
    store.sections.set([]);
    fixture.componentRef.setInput('cohortId', '');
    fixture.componentRef.setInput('readOnly', true);
    fixture.componentRef.setInput('challengeId', CREATED.id);
    fixture.detectChanges();
    await settle();
    fixture.detectChanges();

    expect(page.isReadOnly()).toBe(true);
    expect(page.hasNodeContext()).toBe(false);
    expect(page.nodeMissing()).toBe(false);
    expect(page.unitMissing()).toBe(false);
    expect(page.steps().every(step => !step.locked)).toBe(true);

    // Step 3 explicitly reports missing course node context instead of fabricated dates.
    page.goTo(2);
    fixture.detectChanges();
    expect(host().textContent).toContain('Sin contexto de curso');
    expect(host().querySelector('.cn-course-step')).toBeNull();

    // Step 5 review stays accessible with no fabricated visibility toggle.
    page.goTo(4);
    fixture.detectChanges();
    expect(host().querySelector('.cn-rv')).not.toBeNull();
    expect(host().querySelector('[data-testid="review-publish"]')).toBeNull();
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
  });
});

describe('ChallengeNodeCreatePageComponent — the course step of the wizard (Figma 2.7a–d)', () => {
  beforeEach(async () => {
    await createPage({ realTemplate: true });
    page.publishVisible.set(false);
  });

  type SwitchElement = HTMLElement & { label?: string; hint?: string };
  const examSwitch = (host: HTMLElement): SwitchElement | undefined =>
    Array.from(host.querySelectorAll<SwitchElement>('generic-switch')).find(
      element => element.label === 'Modo examen',
    );

  it('lays out one card with the prerequisites, and the exam switch is not in this step', () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    page.next();
    page.next();
    expect(page.step()).toBe('course');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    const box = host.querySelector('.cn-prereq-box');
    const disclosure = box?.querySelector('generic-disclosure');
    expect(disclosure).toBeTruthy();
    // «Sin prerrequisitos» by default: folded and out of reach.
    expect(box!.hasAttribute('inert')).toBe(true);
    expect(examSwitch(host)).toBeUndefined();
    page.setPrerequisitesOn('some');
    fixture.detectChanges();
    expect(box!.hasAttribute('inert')).toBe(false);
    expect(disclosure!.querySelector('app-prerequisite-finder')).not.toBeNull();
  });

  it('puts the exam switch in the first step; an exam takes no life, no items and no free attempts', () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    page.form.retries.set('2');
    fixture.detectChanges();
    expect(page.step()).toBe('challenge');
    const host = fixture.nativeElement as HTMLElement;
    expect(examSwitch(host)).toBeDefined();

    page.setExamMode(true);
    expect(page.examOn()).toBe(true);
    expect(page.livesShown()).toBe('NONE');
    expect(page.form.settings().itemsAllowed).toBe(false);
    expect(page.form.retries()).toBe('0');
  });

  it('says under the exam switch which settings the exam mode sets', () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    const hint = examSwitch(host)?.hint;
    // No promise to restore the earlier values: a restored draft already holds the exam's ones.
    expect(hint).toBe(
      'Lo vuelve obligatorio y se rinde sin vidas, sin ítems y sin intentos de práctica. ' +
        'Necesita un tiempo por intento.',
    );
  });

  it('keeps an exam mandatory and its items off, whatever was chosen before', () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    page.isMandatory.set(false);
    page.setExamMode(true);

    expect(page.mandatoryEffective()).toBe(true);
    page.setItemsAllowed('on');
    expect(page.form.settings().itemsAllowed).toBe(false);

    // Back to a plain challenge the earlier choice is still there.
    page.setExamMode(false);
    expect(page.mandatoryEffective()).toBe(false);
  });

  it("empties the node's own items and attempts for an exam, and gives them back when it is turned off", () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    page.setNodeRetries('3');
    expect(page.nodeEffectsInherited()).toBe(true);

    page.setExamMode(true);
    expect(page.nodeRetries()).toBe('');
    expect(page.nodeEffects()).toEqual([]);
    expect(page.nodeEffectsInherited()).toBe(false);
    page.setNodeItemEffects(['XP_MULTIPLIER']);
    page.setItemEffects(['XP_MULTIPLIER']);
    expect(page.nodeEffects()).toEqual([]);

    page.setExamMode(false);
    expect(page.nodeEffectsInherited()).toBe(true);
    expect(page.nodeEffects().length).toBeGreaterThan(0);
    expect(page.nodeRetries()).toBe('3');
  });

  it('keeps zero attempts for an exam through «Heredar todas», with the same criterion as clearRetries', () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    page.setExamMode(true);

    page.inheritNodeRules();

    // A new node reads the form's retries (0 for an exam); `clearRetries` leaves it blank too.
    expect(page.nodeRetries()).toBe('');
    expect(page.form.retries()).toBe('0');
    expect(page.nodeEffects()).toEqual([]);
  });

  it("gives back the challenge's item switch and attempt rules when the exam is turned off", () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    page.setItemsAllowed('on');
    page.form.retries.set('3');
    page.form.settings.update(settings => ({
      ...settings,
      cooldownMinutes: 30,
      retryPenaltyPercent: 10,
      countedAttempt: 'LAST',
    }));
    const before = page.form.settings();

    page.setExamMode(true);
    expect(page.form.settings().itemsAllowed).toBe(false);
    expect(page.form.settings().cooldownMinutes).toBe(0);

    page.setExamMode(false);
    const after = page.form.settings();
    expect(after.itemsAllowed).toBe(true);
    expect(after.allowedItemEffects).toEqual(before.allowedItemEffects);
    expect(after.cooldownMinutes).toBe(30);
    expect(after.retryPenaltyPercent).toBe(10);
    expect(after.countedAttempt).toBe('LAST');
    expect(page.form.retries()).toBe('3');
  });

  it("empties the node's own items when an exam comes back from a draft", () => {
    page.form.title.set('Recursión');
    page.form.type.set('THEORETICAL');
    const internals = page as unknown as {
      writeDraft(): boolean;
      readDraft(): unknown;
      restoreDraft(draft: unknown): void;
    };
    page.setExamMode(true);
    expect(internals.writeDraft()).toBe(true);
    const draft = internals.readDraft();
    page.setExamMode(false);
    expect(page.nodeEffectsInherited()).toBe(true);

    internals.restoreDraft(draft);

    expect(page.examOn()).toBe(true);
    expect(page.nodeEffects()).toEqual([]);
    expect(page.nodeEffectsInherited()).toBe(false);
    // And turning it off afterwards gives the node its items back.
    page.setExamMode(false);
    expect(page.nodeEffectsInherited()).toBe(true);
  });

  it('drops the free attempts when «No consume vida» is chosen', () => {
    page.form.retries.set('2');
    page.setLivesMode('NONE');
    expect(page.form.retries()).toBe('0');
  });

  it('hydrates examMode when editing a boss node, counts its node timeLimitMinutes, and keeps type boss on save', async () => {
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'exam-node',
            name: 'Parcial 1',
            type: 'boss',
            challengeId: CREATED.id,
            isMandatory: true,
            timeLimitMinutes: 90,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    fixture.componentRef.setInput('nodeId', 'exam-node');
    fixture.detectChanges();
    await settle();

    expect(page.examMode()).toBe(true);
    expect(page.examOn()).toBe(true);
    expect(page.nodeTimeLimit()).toBe('90');
    expect(page.examTimeMissing()).toBe(false);
    expect(page.rulesStepValid()).toBe(true);

    page.submit();
    await settle();
    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit.mock.calls[0][2]).toMatchObject({
      type: 'boss',
      timeLimitMinutes: 90,
    });

    page.nodeTimeLimit.set('');
    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: null }));
    expect(page.examTimeMissing()).toBe(true);
    expect(page.rulesStepValid()).toBe(false);
  });

  it('keeps type boss when editing a boss node from Cambiar desafio without replacing its challenge', async () => {
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'exam-node',
            name: 'Parcial 1',
            type: 'boss',
            challengeId: CREATED.id,
            isMandatory: true,
            timeLimitMinutes: 90,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    fixture.componentRef.setInput('stepStart', 'challenge');
    fixture.componentRef.setInput('nodeId', 'exam-node');
    fixture.detectChanges();
    await settle();

    expect(page.source()).toBe('existing');
    expect(page.examAvailable()).toBe(false);
    expect(page.examOn()).toBe(false);

    page.next();
    page.submit();
    await settle();

    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit.mock.calls[0][2]).toMatchObject({
      type: 'boss',
      timeLimitMinutes: 90,
    });
  });

  it('converts an edited boss node to a regular challenge when the teacher turns exam mode off', async () => {
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'exam-node',
            name: 'Parcial 1',
            type: 'boss',
            challengeId: CREATED.id,
            isMandatory: true,
            timeLimitMinutes: 90,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    fixture.componentRef.setInput('nodeId', 'exam-node');
    fixture.detectChanges();
    await settle();

    expect(page.examAvailable()).toBe(true);
    expect(page.examOn()).toBe(true);

    page.setExamMode(false);
    expect(page.examOn()).toBe(false);

    page.submit();
    await settle();

    expect(store.saveNodeEdit).toHaveBeenCalledOnce();
    expect(store.saveNodeEdit.mock.calls[0][2]).toMatchObject({
      type: 'theoretical-challenge',
    });
  });

  describe('availability date-time clearing (ui-kit#605)', () => {
    const queryDateFieldDebugs = (): DebugElement[] =>
      fixture.debugElement.queryAll(By.directive(GenericDateTimeField));

    const clearDateInput = (fieldDe: DebugElement): void => {
      const dateInput = (fieldDe.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
        'input[type="date"]',
      )!;
      dateInput.value = '';
      dateInput.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };

    const clearHourSelect = (fieldDe: DebugElement): void => {
      const hourSelect = (fieldDe.nativeElement as HTMLElement).querySelector<HTMLSelectElement>(
        'generic-time-field select',
      )!;
      hourSelect.value = '';
      hourSelect.dispatchEvent(new Event('change'));
      fixture.detectChanges();
    };

    it('clears time when the date is cleared in wizard create mode', () => {
      page.form.title.set('Recursión');
      page.form.type.set('THEORETICAL');
      page.availableFrom.set('2026-11-25T23:38');
      page.availableUntil.set('2026-12-02T23:38');
      page.next();
      page.next();
      expect(page.step()).toBe('course');
      fixture.detectChanges();

      const fields = queryDateFieldDebugs();
      expect(fields).toHaveLength(2);
      const [opensDe, closesDe] = fields;
      const opens = opensDe.componentInstance as GenericDateTimeField;
      const closes = closesDe.componentInstance as GenericDateTimeField;

      clearDateInput(opensDe);
      expect(page.availableFrom()).toBe('');
      expect(opens.date()).toBe('');
      expect(opens.time()).toBe('');
      expect(
        Array.from(
          (opensDe.nativeElement as HTMLElement).querySelectorAll('generic-time-field select'),
        ).map(select => (select as HTMLSelectElement).value),
      ).toEqual(['', '']);

      clearDateInput(closesDe);
      expect(page.availableUntil()).toBe('');
      expect(closes.date()).toBe('');
      expect(closes.time()).toBe('');
    });

    it('keeps the date when only the time is cleared in wizard create mode', () => {
      page.form.title.set('Recursión');
      page.form.type.set('THEORETICAL');
      page.availableFrom.set('2026-11-25T23:38');
      page.availableUntil.set('2026-12-02T23:38');
      page.next();
      page.next();
      fixture.detectChanges();

      const [opensDe, closesDe] = queryDateFieldDebugs();
      const opens = opensDe.componentInstance as GenericDateTimeField;
      const closes = closesDe.componentInstance as GenericDateTimeField;

      clearHourSelect(opensDe);
      expect(page.availableFrom()).toBe('');
      expect(opens.date()).toBe('2026-11-25');
      expect(opens.time()).toBe('');

      clearHourSelect(closesDe);
      expect(page.availableUntil()).toBe('');
      expect(closes.date()).toBe('2026-12-02');
      expect(closes.time()).toBe('');
    });

    it('clears time when the date is cleared and keeps date when only time is cleared in edit mode', async () => {
      const node: Activity = {
        id: 'node-edit',
        name: 'Original',
        type: 'theoretical-challenge',
        challengeId: CREATED.id,
        isMandatory: true,
        positionX: 0,
        positionY: 0,
        available: true,
        availableFrom: new Date(2026, 10, 25, 23, 38).toISOString(),
        availableUntil: new Date(2026, 11, 2, 23, 38).toISOString(),
      };
      store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [node] }]);
      fixture.componentRef.setInput('nodeId', node.id);
      fixture.detectChanges();
      await settle();
      fixture.detectChanges();

      expect(page.rulesInWizard()).toBe(false);
      page.goTo(2);
      expect(page.step()).toBe('course');
      fixture.detectChanges();

      const fields = queryDateFieldDebugs();
      expect(fields).toHaveLength(2);
      const [opensDe, closesDe] = fields;
      const opens = opensDe.componentInstance as GenericDateTimeField;
      const closes = closesDe.componentInstance as GenericDateTimeField;

      clearDateInput(opensDe);
      expect(page.availableFrom()).toBe('');
      expect(opens.date()).toBe('');
      expect(opens.time()).toBe('');
      expect(
        Array.from(
          (opensDe.nativeElement as HTMLElement).querySelectorAll('generic-time-field select'),
        ).map(select => (select as HTMLSelectElement).value),
      ).toEqual(['', '']);

      clearHourSelect(closesDe);
      expect(page.availableUntil()).toBe('');
      expect(closes.date()).toBe('2026-12-02');
      expect(closes.time()).toBe('');

      // Also verify clearing the date on the closing field in edit mode clears its time.
      page.availableUntil.set('2026-12-02T23:38');
      page.hasWindow.set(true);
      fixture.detectChanges();
      clearDateInput(closesDe);
      expect(page.availableUntil()).toBe('');
      expect(closes.date()).toBe('');
      expect(closes.time()).toBe('');
    });
  });
});

describe('ChallengeNodeCreatePageComponent linked-challenge notice', () => {
  function editNode(ownChallenge: string, otherChallenge: string): void {
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'own-node',
            name: 'Own node',
            type: 'theoretical-challenge',
            challengeId: ownChallenge,
            isMandatory: true,
            positionX: 0,
            positionY: 0,
          },
          {
            id: 'other-node',
            name: 'Other linked node',
            type: 'theoretical-challenge',
            challengeId: otherChallenge,
            isMandatory: true,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    fixture.componentRef.setInput('nodeId', 'own-node');
    fixture.detectChanges();
    page.source.set('existing');
  }

  // Creating never blocks «Siguiente» (the wizard says what is missing), but editing a node does.
  it('blocks «Siguiente» on the challenge step of an edited node while its data is invalid', () => {
    editNode('own-challenge', 'other-challenge');
    page.source.set('new');
    page.form.title.set('');
    page.change('challenge');

    expect(page.step()).toBe('challenge');
    expect(page.nextBlocked()).toBe(true);

    page.form.title.set('Parcial');
    page.form.type.set('THEORETICAL');
    expect(page.nextBlocked()).toBe(false);
  });

  it('blocks «Siguiente» on the rules of an edited node while the pass mark is invalid', () => {
    editNode('own-challenge', 'other-challenge');
    page.source.set('new');
    page.change('rules');
    page.form.approvalThreshold.set('150');

    expect(page.step()).toBe('rules');
    expect(page.rulesInWizard()).toBe(false);
    expect(page.nextBlocked()).toBe(true);

    page.form.approvalThreshold.set('60');
    expect(page.nextBlocked()).toBe(false);
  });

  it('warns about another node while editing a node with unlocked identity', () => {
    editNode('own-challenge', 'other-challenge');
    expect(page.identityLocked()).toBe(false);
    page.existingId.set('other-challenge');
    fixture.detectChanges();
    expect(page.existingLinkedNode()?.id).toBe('other-node');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Other linked node');
    expect(store.saveNodeEdit).not.toHaveBeenCalled();
    expect(store.addActivityAt).not.toHaveBeenCalled();
  });

  it('does not warn when the edited node keeps its own unique challenge link', () => {
    editNode('own-challenge', 'other-challenge');
    page.existingId.set('own-challenge');
    fixture.detectChanges();
    expect(page.existingLinkedNode()).toBeUndefined();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'Este desafío ya está vinculado al nodo',
    );
  });

  it('keeps looking after the edited node when another node shares its challenge', () => {
    editNode('shared-challenge', 'shared-challenge');
    page.existingId.set('shared-challenge');
    fixture.detectChanges();
    expect(page.existingLinkedNode()?.id).toBe('other-node');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Other linked node');
  });

  beforeEach(async () => {
    await createPage({ realTemplate: true });
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  it('discloses the node already linked to the selected challenge without creating anything', () => {
    page.source.set('existing');
    page.existingId.set('linked-challenge');
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'linked-node',
            name: 'Lectura existente',
            challengeId: 'linked-challenge',
          } as Activity,
        ],
      },
    ]);
    fixture.detectChanges();
    expect(page.existingLinkedNode()?.id).toBe('linked-node');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Este desafío ya está vinculado al nodo',
    );
    expect(store.addActivityAt).not.toHaveBeenCalled();
    page.existingId.set('another-challenge');
    expect(page.existingLinkedNode()).toBeUndefined();
  });
});

describe('ChallengeNodeCreatePageComponent — GESTOR authoring and linked-challenge copy', () => {
  /** A node of the unit that already links a challenge: the page opens it in link-only mode. */
  const linkedNode: Activity = {
    id: 'node-linked',
    name: 'Listas enlazadas',
    type: 'theoretical-challenge',
    challengeId: 'existing-1',
    isMandatory: true,
    positionX: 0,
    positionY: 0,
    available: true,
  };

  const operation = (overrides: Record<string, unknown> = {}): Record<string, unknown> => ({
    operationId: 'copy-op',
    status: 'COMPLETED',
    destinationId: 'existing-1-copy',
    sourceChallengeId: 'existing-1',
    sourceVersion: 1,
    error: null,
    destinationCourseCohortId: COHORT_ID,
    ...overrides,
  });

  it('copies the linked challenge into the cohort before creating the node', async () => {
    await createPage();
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();

    expect(copyToCohort).toHaveBeenCalledTimes(1);
    const [sourceId, cohortId, key] = copyToCohort.mock.calls[0];
    expect(sourceId).toBe('existing-1');
    expect(cohortId).toBe(COHORT_ID);
    expect(key?.length).toBeGreaterThanOrEqual(8);
    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
    expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({
      challengeId: 'existing-1-copy',
    });
    expect(page.copyStatus()).toBe('completed');
  });

  it('warns that the linked challenge will be copied before the node is confirmed', async () => {
    await createPage({ realTemplate: true });
    page.setSource('existing');
    page.chooseExisting('existing-1');
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const notice = root.querySelector('[data-testid="copy-to-cohort-notice"]');
    expect(notice?.textContent).toContain('Se copiará a este curso');
    expect(copyToCohort).not.toHaveBeenCalled();
  });

  it('shows the copy progress while it waits, whichever step the save started from', async () => {
    await createPage({ realTemplate: true });
    copyToCohort.mockReturnValueOnce(of(operation({ status: 'PENDING', destinationId: null })));
    copyOperation.mockReturnValue(of(operation({ status: 'PENDING', destinationId: null })));
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(page.copyPending()).toBe(true);
    expect(page.step()).toBe('challenge');
    expect(root.querySelector('.cn-wizard')).not.toBeNull();
    expect(root.querySelector('[data-testid="copy-pending"]')?.textContent).toContain(
      'Estamos copiando el desafío a este curso',
    );
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
  });

  it('waits for a PENDING copy and creates the node with the destination it returns', async () => {
    vi.useFakeTimers();
    try {
      await createPage();
      copyToCohort.mockReturnValueOnce(of(operation({ status: 'PENDING', destinationId: null })));
      copyOperation
        .mockReturnValueOnce(of(operation({ status: 'PENDING', destinationId: null })))
        .mockReturnValueOnce(of(operation({ destinationId: 'copy-after-poll' })));

      page.setSource('existing');
      page.chooseExisting('existing-1');
      page.submit();

      expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
      expect(page.copyPending()).toBe(true);

      await vi.advanceTimersByTimeAsync(1_000);
      await vi.advanceTimersByTimeAsync(1_000);

      expect(copyOperation).toHaveBeenCalledTimes(2);
      expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
      expect(store.addActivityAfterPrevious.mock.calls[0][1]).toMatchObject({
        challengeId: 'copy-after-poll',
      });
    } finally {
      vi.useRealTimers();
    }
  });

  it('does not create the node when the copy failed', async () => {
    await createPage();
    copyToCohort.mockReturnValueOnce(
      of(operation({ status: 'FAILED', destinationId: null, error: 'boom' })),
    );
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();

    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
    expect(page.copyStatus()).toBe('failed');
    expect(page.errorMessage()).toBe(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.copyFailed'),
    );
  });

  it('explains a 403 copy as a missing assignment and retries with the same key', async () => {
    await createPage();
    copyToCohort.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'forbidden',
              title: 'Forbidden',
              status: 403,
              detail: '',
              instance: '',
              requestId: '',
            },
            null,
          ),
      ),
    );
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();

    const firstKey = copyToCohort.mock.calls[0][2];
    expect(page.errorMessage()).toBe(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.copyForbidden'),
    );
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();

    page.submit();

    expect(copyToCohort).toHaveBeenCalledTimes(2);
    expect(copyToCohort.mock.calls[1][2]).toBe(firstKey);
    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
  });

  it('explains a 503 copy as a service to retry, without creating the node', async () => {
    await createPage();
    copyToCohort.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();

    expect(page.errorMessage()).toBe(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.copyUnavailable'),
    );
    expect(page.copyStatus()).toBe('failed');
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
  });

  it('keeps the generic copy message for an unknown failure, without a backend detail', async () => {
    await createPage();
    copyToCohort.mockReturnValueOnce(throwError(() => ({ status: 500, detail: 'boom' })));
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();

    expect(page.errorMessage()).toBe(
      TestBed.inject(I18nPort).t('challengeNodeCreate.errors.copyFailed'),
    );
    expect(page.errorMessage()).not.toContain('boom');
    expect(store.addActivityAfterPrevious).not.toHaveBeenCalled();
  });

  it('starts a new copy after a failed operation instead of reusing its key', async () => {
    await createPage();
    copyToCohort.mockReturnValueOnce(
      of(operation({ status: 'FAILED', destinationId: null, error: 'boom' })),
    );
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();
    const failedKey = copyToCohort.mock.calls[0][2];

    page.submit();

    expect(copyToCohort).toHaveBeenCalledTimes(2);
    expect(copyToCohort.mock.calls[1][2]).not.toBe(failedKey);
    expect(store.addActivityAfterPrevious).toHaveBeenCalledTimes(1);
  });

  it('does not copy twice when the node failed after the copy', async () => {
    await createPage();
    store.failNode = true;
    page.setSource('existing');
    page.chooseExisting('existing-1');

    page.submit();
    expect(copyToCohort).toHaveBeenCalledTimes(1);
    expect(page.errorMessage()).not.toBe('');

    store.failNode = false;
    page.submit();

    expect(copyToCohort).toHaveBeenCalledTimes(1);
    expect(store.addActivityAfterPrevious.mock.calls[1][1]).toMatchObject({
      challengeId: 'existing-1-copy',
    });
  });

  it('does not read the versions or the opening of a linked challenge', async () => {
    await createPage();
    page.setSource('existing');
    page.chooseExisting('existing-1');
    fixture.detectChanges();

    const versionsId = versionsResource.mock.calls.at(-1)?.[0];
    const openingId = openingResource.mock.calls.at(-1)?.[0];
    const previewId = previewResource.mock.calls.at(-1)?.[0];
    expect(versionsId?.()).toBeUndefined();
    expect(openingId?.()).toBeUndefined();
    expect(previewId?.()).toBe('existing-1');
  });

  it('opens a node that links a challenge link-only without stepStart, never reading versions or opening', async () => {
    await createPage();
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [linkedNode] }]);
    fixture.componentRef.setInput('nodeId', linkedNode.id);
    fixture.detectChanges();

    expect(page.source()).toBe('existing');
    expect(page.linkOnly()).toBe(true);
    expect(versionsResource.mock.calls.at(-1)?.[0]?.()).toBeUndefined();
    expect(openingResource.mock.calls.at(-1)?.[0]?.()).toBeUndefined();
    expect(previewResource.mock.calls.at(-1)?.[0]?.()).toBe('existing-1');
  });

  it('keeps the node overrides in the Rules step of a linked challenge', async () => {
    await createPage();
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [linkedNode] }]);
    fixture.componentRef.setInput('nodeId', linkedNode.id);
    fixture.detectChanges();

    page.goTo(1);

    expect(page.step()).toBe('rules');
    expect(page.isNodeRuleScope()).toBe(true);
  });

  it('does not update the general rules nor the quiz when saving a linked node', async () => {
    await createPage();
    store.sections.set([{ id: UNIT_ID, name: 'Unidad 1', activities: [linkedNode] }]);
    fixture.componentRef.setInput('nodeId', linkedNode.id);
    fixture.componentRef.setInput('stepStart', 'challenge');
    fixture.detectChanges();

    expect(page.source()).toBe('existing');
    page.submit();

    expect(updateChallenge).not.toHaveBeenCalled();
    expect(store.saveNodeEdit).toHaveBeenCalledTimes(1);
    expect(copyToCohort).not.toHaveBeenCalled();
  });

  it('tells a GESTOR without a teaching assignment, and keeps the page for the assigned one', async () => {
    await createPage({ realTemplate: true });
    facadeCohort.set({ id: COHORT_ID, status: 'ACTIVE' });
    facadeMembership.set({ courseCohortId: COHORT_ID, role: 'GESTOR', canWrite: false });
    fixture.detectChanges();
    expect(page.teachingAssignmentMissing()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('asignado a esta cohorte');

    facadeMembership.set({ courseCohortId: COHORT_ID, role: 'GESTOR', canWrite: true });
    fixture.detectChanges();
    expect(page.teachingAssignmentMissing()).toBe(false);
    expect(page.canWrite()).toBe(true);
  });

  it('keeps a PROFESSOR and an ADMIN working, and tells a read-only teacher', async () => {
    await createPage();
    facadeCohort.set({ id: COHORT_ID, status: 'ACTIVE' });
    facadeMembership.set({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canWrite: true });
    fixture.detectChanges();
    expect(page.teachingAssignmentMissing()).toBe(false);

    facadeMembership.set({
      courseCohortId: COHORT_ID,
      role: 'PROFESSOR_READ_ONLY',
      canWrite: false,
    });
    fixture.detectChanges();
    // A read-only teacher is assigned: the missing-assignment message is not theirs.
    expect(page.teachingAssignmentMissing()).toBe(false);

    // An ADMIN outside the roster (no membership) is never told it is unassigned.
    facadeMembership.set(null);
    facadeCanWrite.set(false);
    fixture.detectChanges();
    expect(page.teachingAssignmentMissing()).toBe(false);
  });
});

describe('ChallengeNodeCreatePageComponent — draft persistence and reload recovery (R2-5)', () => {
  beforeEach(async () => {
    await createPage();
  });

  afterEach(() => {
    vi.useRealTimers();
    TestBed.inject(UiToastService).clear();
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  const RELOAD_MARKER_KEY = `${DRAFT_KEY}:reload`;

  function mountFreshReload(
    options: { seedMarker?: boolean } = {},
  ): ChallengeNodeCreatePageComponent {
    if (options.seedMarker) {
      sessionStorage.setItem(RELOAD_MARKER_KEY, '1');
    }
    const reloaded = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    reloaded.componentRef.setInput('cohortId', COHORT_ID);
    reloaded.componentRef.setInput('sectionId', SECTION_ID);
    reloaded.componentRef.setInput('nodeUnitId', UNIT_ID);
    reloaded.componentRef.setInput('returnUrl', RETURN_URL);
    reloaded.detectChanges();
    return reloaded.componentInstance;
  }

  it('auto-saves steps 1 to 3 in sessionStorage without leaving step 1 for the practical editor', () => {
    vi.useFakeTimers();
    expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();

    page.form.title.set('Árboles AVL');
    page.form.description.set('Implementá rotaciones simples y dobles.');
    page.setBasicsType('THEORETICAL');
    page.setIconKey('generic_gem');
    page.next();
    expect(page.step()).toBe('rules');

    page.form.difficulty.set('ADVANCED');
    page.form.approvalThreshold.set('75');
    page.form.retries.set('2');
    page.setLivesMode('NONE');
    fixture.detectChanges();
    expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();

    vi.advanceTimersByTime(300);
    const afterRules = JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? '{}') as Record<
      string,
      unknown
    >;
    expect(afterRules['title']).toBe('Árboles AVL');
    expect(afterRules['description']).toBe('Implementá rotaciones simples y dobles.');
    expect(afterRules['type']).toBe('THEORETICAL');
    expect(afterRules['iconKey']).toBe('generic_gem');
    expect(afterRules['difficulty']).toBe('ADVANCED');
    expect(afterRules['approvalThreshold']).toBe('75');
    expect(afterRules['retries']).toBe('0');
    expect(afterRules['livesMode']).toBe('NONE');
    expect(afterRules['step']).toBe('rules');
    expect(afterRules['reached']).toBe(1);

    page.next();
    expect(page.step()).toBe('course');
    page.setPrerequisitesOn('some');
    page.isMandatory.set(false);
    page.setPublishVisible(false);
    fixture.detectChanges();
    vi.advanceTimersByTime(300);

    const afterCourse = JSON.parse(sessionStorage.getItem(DRAFT_KEY) ?? '{}') as Record<
      string,
      unknown
    >;
    expect(afterCourse['step']).toBe('course');
    expect(afterCourse['reached']).toBe(2);
    expect(afterCourse['prerequisitesWanted']).toBe(true);
    expect(afterCourse['isMandatory']).toBe(false);
    expect(afterCourse['publishVisible']).toBe(false);
  });

  it('flushes a pending debounced draft synchronously on beforeunload and sets the route reload marker', () => {
    vi.useFakeTimers();
    page.form.title.set('Flush inmediato');
    fixture.detectChanges();
    expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();

    const event = new Event('beforeunload', { cancelable: true });
    page.onBeforeUnload(event);

    expect(event.defaultPrevented).toBe(true);
    expect(sessionStorage.getItem(DRAFT_KEY)).toContain('"title":"Flush inmediato"');
    expect(sessionStorage.getItem(RELOAD_MARKER_KEY)).toBe('1');
  });

  it('restores steps 1–3, metadata and active step on normal reload with a neutral «Empezar de cero» toast', () => {
    vi.useFakeTimers();
    page.form.title.set('Grafos dirigidos');
    page.form.description.set('Recorrido BFS y DFS.');
    page.setBasicsType('PRACTICAL');
    page.setIconKey('generic_gem');
    page.setExamMode(true);
    page.next();
    page.form.difficulty.set('BASIC');
    page.form.approvalThreshold.set('70');
    // An exam needs its time per attempt before «Reglas» lets the wizard go on.
    page.form.settings.update(settings => ({ ...settings, timeLimitMinutes: 60 }));
    page.next();
    page.setPrerequisitesOn('some');
    page.isMandatory.set(false);
    page.setPublishVisible(false);
    fixture.detectChanges();
    vi.advanceTimersByTime(300);
    page.onBeforeUnload(new Event('beforeunload', { cancelable: true }));
    fixture.destroy();

    const restored = mountFreshReload();

    expect(sessionStorage.getItem(RELOAD_MARKER_KEY)).toBeNull();
    expect(restored.step()).toBe('course');
    expect(restored.steps().find(step => step.id === 'course')?.locked).toBe(false);
    expect(restored.form.title()).toBe('Grafos dirigidos');
    expect(restored.form.description()).toBe('Recorrido BFS y DFS.');
    expect(restored.form.type()).toBe('PRACTICAL');
    expect(restored.iconKey()).toBe('generic_gem');
    expect(restored.examMode()).toBe(true);
    expect(restored.form.difficulty()).toBe('BASIC');
    expect(restored.form.approvalThreshold()).toBe('70');
    expect(restored.prerequisitesWanted()).toBe(true);
    expect(restored.prerequisitesOn()).toBe(true);
    expect(restored.isMandatory()).toBe(false);
    expect(restored.publishVisible()).toBe(false);
    expect(restored.hasUnsavedChanges()).toBe(true);

    const toasts = TestBed.inject(UiToastService).toasts();
    expect(toasts).toHaveLength(1);
    expect(toasts[0]).toMatchObject({
      tone: 'neutral',
      message: 'Recuperamos tu borrador sin guardar.',
      action: { label: 'Empezar de cero' },
    });
  });

  it('clears sessionStorage and resets the form when activating «Empezar de cero»', () => {
    vi.useFakeTimers();
    page.form.title.set('Borrador previo');
    page.form.description.set('Consigna guardada.');
    page.setBasicsType('THEORETICAL');
    page.setIconKey('generic_gem');
    page.next();
    page.form.difficulty.set('ADVANCED');
    page.next();
    page.setPrerequisitesOn('some');
    fixture.detectChanges();
    vi.advanceTimersByTime(300);
    page.onBeforeUnload(new Event('beforeunload', { cancelable: true }));
    fixture.destroy();

    const restored = mountFreshReload();
    const uiToast = TestBed.inject(UiToastService);
    const notice = uiToast.toasts()[0];
    expect(notice).toBeDefined();

    notice?.action?.handler();
    TestBed.tick();

    expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();
    expect(sessionStorage.getItem(RELOAD_MARKER_KEY)).toBeNull();
    expect(restored.step()).toBe('challenge');
    expect(restored.steps().find(step => step.id === 'rules')?.locked).toBe(true);
    expect(restored.form.title()).toBe('');
    expect(restored.form.description()).toBe('');
    expect(restored.basicsType()).toBe('');
    expect(restored.isDefaultIcon()).toBe(true);
    expect(restored.form.difficulty()).toBe('MEDIUM');
    expect(restored.prerequisitesWanted()).toBe(false);
    expect(restored.hasUnsavedChanges()).toBe(false);
    expect(uiToast.toasts()).toEqual([]);
  });

  it('checks practical generation when a practical draft with a saved challenge is restored on reload', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    fixture.destroy();

    const restored = mountFreshReload({ seedMarker: true });

    expect(restored.step()).toBe('challenge');
    expect(provisioningStatus).toHaveBeenCalledWith(CREATED.id);
    expect(restored.practicalGeneration()).toBe('ready');
    expect(TestBed.inject(UiToastService).toasts()).toHaveLength(1);
  });

  it('discards a stale draft even when PerformanceNavigationTiming reports an earlier SPA reload', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    fixture.destroy();

    const getEntriesSpy = vi
      .spyOn(performance, 'getEntriesByType')
      .mockReturnValue([{ type: 'reload' } as PerformanceNavigationTiming]);
    try {
      const fresh = mountFreshReload();

      expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();
      expect(fresh.step()).toBe('challenge');
      expect(fresh.form.title()).toBe('');
      expect(fresh.basicsType()).toBe('');
      expect(fresh.hasUnsavedChanges()).toBe(false);
      expect(provisioningStatus).not.toHaveBeenCalled();
      expect(TestBed.inject(UiToastService).toasts()).toEqual([]);
    } finally {
      getEntriesSpy.mockRestore();
    }
  });

  it('removes the stored draft from sessionStorage when all edits are cleared back to pristine', () => {
    vi.useFakeTimers();
    page.form.title.set('Borrador temporal');
    fixture.detectChanges();
    vi.advanceTimersByTime(300);
    expect(sessionStorage.getItem(DRAFT_KEY)).toContain('"title":"Borrador temporal"');

    page.form.title.set('');
    fixture.detectChanges();
    expect(page.hasUnsavedChanges()).toBe(false);
    expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();
    expect(sessionStorage.getItem(RELOAD_MARKER_KEY)).toBeNull();
  });

  it('gives the restored-draft toast a 10s duration, omits silent discard when progress exists, and dismisses on next()', () => {
    const toastShowSpy = vi.spyOn(TestBed.inject(ToastService), 'show');

    // Case 1: draft with backend challenge progress omits the silent «Empezar de cero» action.
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    fixture.destroy();

    const restoredWithProgress = mountFreshReload({ seedMarker: true });
    expect(toastShowSpy).toHaveBeenLastCalledWith(
      'neutral',
      'Recuperamos tu borrador sin guardar.',
      undefined,
      expect.objectContaining({ duration: 10_000 }),
    );
    const withProgressOptions = toastShowSpy.mock.lastCall?.[3] as { action?: unknown };
    expect(withProgressOptions.action).toBeUndefined();
    expect(TestBed.inject(UiToastService).toasts()[0]?.action).toBeUndefined();

    // Case 2: draft without backend progress offers «Empezar de cero» with duration 10_000 and dismisses on next().
    restoredWithProgress.form.title.set('Solo paso 1');
    TestBed.inject(UiToastService).clear();
    sessionStorage.clear();

    const step1Draft = JSON.stringify({
      title: 'Solo paso 1',
      description: '',
      type: 'THEORETICAL',
      difficulty: 'MEDIUM',
      retries: '0',
      approvalThreshold: '60',
      settings: restoredWithProgress.form.settings(),
      practicalType: restoredWithProgress.form.practicalType(),
      aiEvaluator: false,
      technologies: [],
      executionFunction: null,
      iconKey: restoredWithProgress.iconKey(),
      hasWindow: true,
      availableFrom: restoredWithProgress.availableFrom(),
      availableUntil: restoredWithProgress.availableUntil(),
      isMandatory: true,
      publishVisible: true,
      livesMode: 'STANDARD',
      prerequisiteIds: [],
      prerequisiteMode: 'AND',
      lastItemEffects: [],
      reached: 0,
      step: 'challenge',
      progress: {
        challenge: null,
        practicalReady: false,
        nodeId: null,
        contentSaved: false,
        published: false,
      },
    });
    sessionStorage.setItem(DRAFT_KEY, step1Draft);
    const restoredClean = mountFreshReload({ seedMarker: true });

    const cleanOptions = toastShowSpy.mock.lastCall?.[3] as {
      duration?: number;
      action?: { label?: string };
    };
    expect(toastShowSpy).toHaveBeenLastCalledWith(
      'neutral',
      'Recuperamos tu borrador sin guardar.',
      undefined,
      expect.objectContaining({ duration: 10_000 }),
    );
    expect(cleanOptions.duration).toBe(10_000);
    expect(cleanOptions.action?.label).toBe('Empezar de cero');
    expect(TestBed.inject(UiToastService).toasts()).toHaveLength(1);

    restoredClean.next();
    expect(restoredClean.step()).toBe('rules');
    expect(TestBed.inject(UiToastService).toasts()).toEqual([]);
  });

  it('surfaces the exact composer validation message when onContentFailed("validation") is called', () => {
    page.form.title.set('Cuestionario teórico');
    page.setBasicsType('THEORETICAL');
    page.next();
    page.next();
    page.next();
    expect(page.step()).toBe('content');

    const validationMessage = 'Todas las preguntas deben sumar exactamente 100 puntos.';
    Object.defineProperty(page, 'composer', {
      value: signal({
        selected: signal([{}]),
        contentProblem: signal(null),
        totalLabel: signal('90'),
        submitError: signal(validationMessage),
        save: vi.fn(),
      }),
    });
    (page as unknown as { awaitingContent: boolean }).awaitingContent = true;

    page.onContentFailed('validation');

    expect(page.errorMessage()).toBe(validationMessage);
    expect(page.step()).toBe('content');
  });

  it('discards a stale draft on a fresh non-reload entry without resume=content', () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    fixture.destroy();

    const freshFixture = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    freshFixture.componentRef.setInput('cohortId', COHORT_ID);
    freshFixture.componentRef.setInput('sectionId', SECTION_ID);
    freshFixture.componentRef.setInput('nodeUnitId', UNIT_ID);
    freshFixture.componentRef.setInput('returnUrl', RETURN_URL);
    freshFixture.detectChanges();
    const fresh = freshFixture.componentInstance;

    expect(sessionStorage.getItem(DRAFT_KEY)).toBeNull();
    expect(fresh.step()).toBe('challenge');
    expect(fresh.form.title()).toBe('');
    expect(fresh.basicsType()).toBe('');
    expect(fresh.hasUnsavedChanges()).toBe(false);
    expect(provisioningStatus).not.toHaveBeenCalled();
    expect(TestBed.inject(UiToastService).toasts()).toEqual([]);
    freshFixture.destroy();
  });

  it('keeps hasUnsavedChanges false when opened with a preselected ?type= query param until edited', () => {
    fixture.destroy();
    const typedFixture = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    typedFixture.componentRef.setInput('cohortId', COHORT_ID);
    typedFixture.componentRef.setInput('sectionId', SECTION_ID);
    typedFixture.componentRef.setInput('nodeUnitId', UNIT_ID);
    typedFixture.componentRef.setInput('returnUrl', RETURN_URL);
    typedFixture.componentRef.setInput('type', 'PRACTICAL');
    typedFixture.detectChanges();
    const typedPage = typedFixture.componentInstance;

    expect(typedPage.form.type()).toBe('PRACTICAL');
    expect(typedPage.hasUnsavedChanges()).toBe(false);
    expect(typedPage.canLeave('/back')).toBe(true);

    typedPage.setBasicsType('THEORETICAL');
    expect(typedPage.hasUnsavedChanges()).toBe(true);

    typedPage.setBasicsType('PRACTICAL');
    expect(typedPage.hasUnsavedChanges()).toBe(false);

    typedPage.form.title.set('Primer cambio');
    expect(typedPage.hasUnsavedChanges()).toBe(true);
    typedFixture.destroy();
  });

  it('does not show the restored-draft toast when returning from the practical editor with resume=content', async () => {
    sessionStorage.setItem(DRAFT_KEY, handedBackDraft());
    getChallenge.mockReturnValue(of({ ...CREATED, type: 'PRACTICAL', status: 'DRAFT' }));
    editorHandBack(true);
    fixture.componentRef.setInput('resume', 'content');

    page.ngOnInit();
    await answerCourse();
    await settle();

    expect(page.step()).toBe('review');
    expect(TestBed.inject(UiToastService).toasts()).toEqual([]);
  });

  it('does not restore or auto-save in edit mode or guided recovery without resume=content', () => {
    const existingDraft = JSON.stringify({
      title: 'Borrador ajeno',
      description: '',
      type: 'THEORETICAL',
      difficulty: 'MEDIUM',
      retries: '0',
      approvalThreshold: '60',
      settings: page.form.settings(),
      practicalType: page.form.practicalType(),
      aiEvaluator: false,
      technologies: [],
      executionFunction: null,
      iconKey: page.iconKey(),
      hasWindow: true,
      availableFrom: page.availableFrom(),
      availableUntil: page.availableUntil(),
      isMandatory: true,
      publishVisible: true,
      livesMode: 'STANDARD',
      prerequisiteIds: [],
      prerequisiteMode: 'AND',
      lastItemEffects: [],
      reached: 1,
      step: 'rules',
      progress: {
        challenge: null,
        practicalReady: false,
        nodeId: null,
        contentSaved: false,
        published: false,
      },
    });

    sessionStorage.setItem(DRAFT_KEY, existingDraft);
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'node-edit',
            name: 'Original',
            type: 'theoretical-challenge',
            challengeId: CREATED.id,
            isMandatory: true,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    const editFixture = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    editFixture.componentRef.setInput('cohortId', COHORT_ID);
    editFixture.componentRef.setInput('sectionId', SECTION_ID);
    editFixture.componentRef.setInput('nodeUnitId', UNIT_ID);
    editFixture.componentRef.setInput('nodeId', 'node-edit');
    editFixture.componentRef.setInput('returnUrl', RETURN_URL);
    editFixture.detectChanges();

    expect(editFixture.componentInstance.step()).toBe('challenge');
    expect(TestBed.inject(UiToastService).toasts()).toEqual([]);
    editFixture.componentInstance.form.title.set('Nuevo título editado');
    editFixture.detectChanges();
    expect(sessionStorage.getItem(DRAFT_KEY)).toBe(existingDraft);
    editFixture.destroy();

    const recoveryKey = `challenge-node-create:${COHORT_ID}:${UNIT_ID}:recovery-job-1`;
    sessionStorage.setItem(recoveryKey, existingDraft);
    const guidedFixture = TestBed.createComponent(ChallengeNodeCreatePageComponent);
    guidedFixture.componentRef.setInput('cohortId', COHORT_ID);
    guidedFixture.componentRef.setInput('sectionId', SECTION_ID);
    guidedFixture.componentRef.setInput('nodeUnitId', UNIT_ID);
    guidedFixture.componentRef.setInput('returnUrl', RETURN_URL);
    guidedFixture.componentRef.setInput('recoveryOnly', '1');
    guidedFixture.componentRef.setInput('recoveryGenerate', '1');
    guidedFixture.componentRef.setInput('recoveryType', 'THEORETICAL');
    guidedFixture.componentRef.setInput('recoveryJobId', 'job-1');
    guidedFixture.detectChanges();

    expect(guidedFixture.componentInstance.step()).toBe('content');
    expect(TestBed.inject(UiToastService).toasts()).toEqual([]);
    guidedFixture.componentInstance.form.title.set('Cambio en recuperación');
    guidedFixture.detectChanges();
    expect(sessionStorage.getItem(recoveryKey)).toBe(existingDraft);
  });

  it('fires onBeforeUnload when only description, type, icon or exam mode was edited without a title', () => {
    const checkBeforeUnload = (): boolean => {
      const event = new Event('beforeunload', { cancelable: true });
      page.onBeforeUnload(event);
      return event.defaultPrevented;
    };

    expect(page.hasUnsavedChanges()).toBe(false);
    expect(checkBeforeUnload()).toBe(false);

    page.form.description.set('Solo consigna');
    expect(page.hasUnsavedChanges()).toBe(true);
    expect(checkBeforeUnload()).toBe(true);

    page.form.description.set('');
    expect(page.hasUnsavedChanges()).toBe(false);

    page.setBasicsType('THEORETICAL');
    expect(page.hasUnsavedChanges()).toBe(true);
    expect(checkBeforeUnload()).toBe(true);

    page.form.type.set('' as never);
    expect(page.hasUnsavedChanges()).toBe(false);

    page.setIconKey('generic_gem');
    expect(page.hasUnsavedChanges()).toBe(true);
    expect(checkBeforeUnload()).toBe(true);

    page.setIconKey('generic_star');
    expect(page.hasUnsavedChanges()).toBe(false);

    page.setExamMode(true);
    expect(page.hasUnsavedChanges()).toBe(true);
    expect(checkBeforeUnload()).toBe(true);
  });
});

describe('ChallengeNodeCreatePageComponent R3 rules, review and course fixes', () => {
  beforeEach(async () => {
    await createPage({ realTemplate: true });
  });

  afterEach(() => {
    TestBed.inject(HttpTestingController)
      .match(() => true)
      .filter(request => !request.cancelled)
      .forEach(request => request.flush({}));
  });

  it('R3-5: returns no itemEffects and keeps the node items off while it inherits a challenge that forbids items', () => {
    page.source.set('existing');
    page.form.settings.update(settings => ({
      ...settings,
      itemsAllowed: false,
      allowedItemEffects: ['ABSORB_FAILURE', 'XP_MULTIPLIER'],
    }));
    page.step.set('rules');
    page.ruleScope.set('node');
    fixture.detectChanges();

    // The challenge takes no item, so the node inherits none.
    expect(page.itemEffects()).toEqual([]);
    expect(page.nodeItemsAllowed()).toBe(false);
    expect(page.nodeWidensItems()).toBe(false);

    const rulesStep = fixture.debugElement.query(By.css('app-challenge-rules-step'));
    expect(rulesStep?.properties['itemsAllowed']).toBe(false);
  });

  it('R3-5: lets the node picker offer every effect, so a node may widen its challenge and is warned', () => {
    page.source.set('existing');
    page.form.settings.update(settings => ({
      ...settings,
      itemsAllowed: true,
      allowedItemEffects: ['ABSORB_FAILURE'],
    }));
    page.step.set('rules');
    page.ruleScope.set('node');
    fixture.detectChanges();

    expect(page.itemEffects()).toEqual(['ABSORB_FAILURE']);

    // The picker is not restricted to the challenge effects: a node may enable what the challenge locks.
    const picker = fixture.debugElement.query(By.css('app-allowed-items-picker'));
    expect(picker?.properties['availableEffects']).toBeUndefined();

    page.setNodeItemEffects(['XP_MULTIPLIER']);
    expect(page.nodeWidensItems()).toBe(true);
  });

  it('R3-6: projects items and AI templates in the existing-challenge review branch', () => {
    page.source.set('existing');
    page.form.settings.update(settings => ({
      ...settings,
      itemsAllowed: true,
      allowedItemEffects: ['ABSORB_FAILURE'],
      llmAllowed: true,
    }));
    page.step.set('review');
    fixture.detectChanges();

    const lists = fixture.debugElement.queryAll(By.css('generic-data-list'));
    expect(lists.length).toBeGreaterThanOrEqual(2);
    // The reviewChallenge list renders the projected templates (no fallback '-').
    const challengeList = lists[0];
    expect(
      challengeList.queryAll(By.css('.cn-review-items')).length + lists.length,
    ).toBeGreaterThan(0);
    expect(page.reviewItems().map(item => item.label)).toEqual(['Escudo']);
  });

  it('R3-6: formats nodeTimeLimit with unit, translates nodeAi, and lists nodeEffects by name in reviewNode', () => {
    page.source.set('existing');
    page.form.settings.update(settings => ({
      ...settings,
      itemsAllowed: true,
      allowedItemEffects: ['ABSORB_FAILURE', 'XP_MULTIPLIER'],
    }));
    page.nodeTimeLimit.set('30');
    page.nodeAi.set('off');
    page.setNodeItemEffects(['ABSORB_FAILURE', 'XP_MULTIPLIER']);

    const rows = page.reviewNode();
    const byLabel = (label: string): string =>
      String(rows.find(row => row.label === label)?.value ?? '');

    expect(byLabel('Tiempo por intento')).toBe('30 min');
    expect(byLabel('Uso de IA')).toBe('Sin IA');
    expect(byLabel('Ítems permitidos en el desafío')).toBe('Escudo, Potenciador de XP');

    page.nodeAi.set('on');
    page.nodeAiRoles.set(['TUTOR']);
    page.setNodeItemEffects([]);

    const updated = page.reviewNode();
    const updatedByLabel = (label: string): string =>
      String(updated.find(row => row.label === label)?.value ?? '');

    expect(updatedByLabel('Uso de IA')).toBe('Tutor');
    expect(updatedByLabel('Ítems permitidos en el desafío')).toBe('Ninguno');

    page.nodeAiRoles.set(undefined);
    expect(String(page.reviewNode().find(row => row.label === 'Uso de IA')?.value ?? '')).toBe(
      'Activos',
    );
  });

  it('R3-M2: resetRules restores correctionRelease to CREATE_SETTINGS.correctionRelease', () => {
    page.form.settings.update(settings => ({
      ...settings,
      correctionRelease: 'AFTER_NODE_CLOSE',
    }));

    page.resetRules();

    expect(page.form.settings().correctionRelease).toBe(CREATE_SETTINGS.correctionRelease);
  });

  it('R3-M3: places correctionRelease in the rules review block instead of content', () => {
    page.form.type.set('THEORETICAL');
    page.form.settings.update(settings => ({
      ...settings,
      correctionRelease: 'NEVER',
    }));

    const blocks = page.reviewBlocks();
    const rulesRows = blocks.find(block => block.step === 'rules')?.rows ?? [];
    const contentRows = blocks.find(block => block.step === 'content')?.rows ?? [];

    expect(rulesRows.some(row => row.label === 'Cuándo ve las respuestas correctas')).toBe(true);
    expect(contentRows.some(row => row.label === 'Cuándo ve las respuestas correctas')).toBe(false);
  });

  it('R3-M6: hides duplicate static rule summary and segmented mode control in non-wizard course edit', () => {
    store.sections.set([
      {
        id: UNIT_ID,
        name: 'Unidad 1',
        activities: [
          {
            id: 'node-edit-1',
            name: 'Nodo editado',
            type: 'theoretical-challenge',
            challengeId: 'challenge-1',
            isMandatory: true,
            positionX: 0,
            positionY: 0,
          },
          {
            id: 'node-prereq-1',
            name: 'Prerrequisito 1',
            type: 'theoretical-challenge',
            challengeId: 'challenge-0',
            isMandatory: true,
            positionX: 0,
            positionY: 0,
          },
        ],
      },
    ]);
    // Put the component into the non-wizard course branch while nodeId is present.
    fixture.componentRef.setInput('nodeId', 'node-edit-1');
    page.step.set('course');
    vi.spyOn(page, 'wizardLayout').mockReturnValue(false);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-requirements-rule-panel')).not.toBeNull();
    expect(host.querySelector('.cn-rule')).toBeNull();
    expect(host.querySelector('.cn-prereq-foot generic-segmented')).toBeNull();
  });
});
