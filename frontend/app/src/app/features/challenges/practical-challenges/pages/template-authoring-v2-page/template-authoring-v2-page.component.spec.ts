import { parse } from 'yaml';

import { unsavedChangesGuard } from '../../../../../core/guards/unsaved-changes.guard';
import { GradingPlanService } from '../../data-access/grading-plan.service';
import { GRADING_PLAN_ENABLED } from '../../data-access/grading-plan.flag';
import { HttpContext, provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationRef, Component, input, signal } from '@angular/core';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import {
  ActivatedRoute,
  convertToParamMap,
  ParamMap,
  provideRouter,
  Router,
} from '@angular/router';

import { BehaviorSubject, NEVER, Observable, Subject, of, tap, throwError } from 'rxjs';
import { expect, it as vitestIt, vi, type MockInstance } from 'vitest';
import { type RiskyPathMatch } from '../../data-access/risky-paths';

import { I18nPort } from '../../../../../core/i18n';
import {
  provideSpanishI18n,
  spanishI18n,
  englishI18n,
} from '../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../core/interceptors/case-converter.interceptor';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { AuthService } from '../../../../../core/auth/auth.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { meWithRole } from '../../../../../testing/me-with-role.testing';
import { tooltipOf } from '../../../../../testing/tooltip.testing';

import {
  BugFixPreview,
  ChallengeProvisioningHint,
} from '../../data-access/challenge-authoring.models';
import {
  PracticalAuthoringOperation,
  PracticalAuthoringProposal,
} from '../../data-access/practical-authoring.models';
import {
  PracticalAuthoringError,
  PracticalAuthoringService,
} from '../../data-access/practical-authoring.service';
import { ComponentAddStore } from '../../data-access/component-add.store';
import {
  ScaffoldPreviewWire,
  toScaffoldPreviewRequest,
} from '../../data-access/component-add.wire';
import { WebStackOption } from '../../data-access/technology-selection.models';
import { PracticalAuthoringPoller } from '../../data-access/practical-authoring.poller';
import { ChallengeProvisioningPoller } from '../../data-access/challenge-provisioning.poller';
import { GitLocalCloneComponent } from '../../ui/git-local-clone/git-local-clone.component';
import { sha256Hex } from '../../data-access/sha256-hex';
import { languageDefinition } from '../../data-access/language-registry';
import { refactoringSourceHash } from '../../data-access/refactoring-source-hash';
import {
  BUG_FIX_BASELINE_POLL_MS,
  BUG_FIX_BASELINE_TIMEOUT_MS,
} from '../../data-access/bug-fix-baseline-notice';
import {
  REFACTORING_BASELINE_DELAY_MS,
  REFACTORING_BASELINE_POLL_MS,
  REFACTORING_BASELINE_SLOW_POLL_MS,
  REFACTORING_BASELINE_TIMEOUT_MS,
} from '../../data-access/refactoring-baseline-notice';
import { provideFakeLanguageCatalog } from '../../data-access/language-catalog-testing';
import {
  ChallengeAuthoringService,
  ChallengeAuthoringWriteError,
} from '../../data-access/challenge-authoring.service';
import {
  AUTHORING_DRAFT_VERSION,
  draftFilesSignature,
  readAuthoringDraft,
  writeAuthoringDraft,
} from '../../data-access/authoring-draft.store';
import {
  readPracticalAuthoringTracking,
  writePracticalAuthoringTracking,
} from '../../data-access/practical-authoring-recovery.store';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import {
  buildCsharpBugFixingSample,
  CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH,
} from '../../data-access/sample-csharp-bug-fixing.fixture';
import {
  buildCsharpRefactoringSample,
  CSHARP_REFACTORING_SAMPLE_MAIN_PATH,
  CSHARP_REFACTORING_SAMPLE_REFERENCE_PATH,
} from '../../data-access/sample-refactoring-csharp.fixture';
import {
  BUG_FIXING_SAMPLE_MAIN_PATH,
  buildBugFixingSample,
} from '../../data-access/sample-bug-fixing.fixture';
import {
  replaceSpringBootExercise,
  springBootSampleMainPath,
} from '../../data-access/sample-spring-boot-bug-fixing.fixture';
import {
  replaceSpringBootRefactoringExercise,
  springBootRefactoringMainPath,
} from '../../data-access/sample-spring-boot-refactoring.fixture';
import {
  SAMPLE_CHALLENGE_MAIN_PATH,
  buildSampleChallenge,
} from '../../data-access/sample-challenge.fixture';
import {
  REFACTORING_SAMPLE_MAIN_PATH,
  buildRefactoringSample,
} from '../../data-access/sample-refactoring.fixture';
import {
  TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
  buildTypeScriptBugFixingSample,
} from '../../data-access/sample-typescript-bug-fixing.fixture';
import {
  buildJavaScriptBugFixingSample,
  JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
} from '../../data-access/sample-javascript-bug-fixing.fixture';
import {
  TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH,
  buildTypeScriptRefactoringSample,
} from '../../data-access/sample-typescript-refactoring.fixture';
import {
  RubricAuthoringService,
  RubricWriteError,
} from '../../data-access/rubric-authoring.service';
import { RubricLibraryService } from '../../data-access/rubric-library.service';
import {
  TEST_CATALOG,
  TEST_DOCUMENT,
  TEST_PRESET,
  validationOf,
} from '../../data-access/rubric-document-testing';
import { IDLE_VALIDATION, RubricDocument } from '../../data-access/rubric-document.models';
import { LlmGradingRubricService } from '../../data-access/llm-grading-rubric.service';
import { RubricEditorComponent } from '../../ui/rubric-editor/rubric-editor.component';
import { RubricAuthoringTabComponent } from '../rubric-authoring-tab/rubric-authoring-tab.component';
import { provideChallengeRetestStub } from '../../retest/data-access/challenge-retest.testing';
import { RevisionPublicationComponent } from '../../retest/ui/revision-publication/revision-publication.component';
import { ChallengesService } from '../../../data-access/challenges.service';
import type { ChallengeCatalog } from '../../../types/challenge-response';
import {
  ChallengeCalibrationService,
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
} from '../../../../course-calibration/data-access/course-calibration-api';
import { CohortMembershipService } from '../../../../courses/data-access/cohort-membership.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { DRAFT_STORAGE, MemoryDraftStorage } from '../../data-access/workspace-draft.store';
import {
  isPracticalContentSaved,
  markPracticalContentSaved,
  practicalContentSavedKey,
} from '../../data-access/practical-content-saved.store';
import { handsBackSavedContent } from '../../../utils/challenge-authoring-context.util';
import { ChallengeVariantsService } from '../../data-access/challenge-variants.service';
import { ChallengeVariantRow } from '../../data-access/challenge-variants.models';
import { challengeVariantsStub } from '../../data-access/challenge-variants.testing';
import { MonacoDiffEditorComponent } from '../../ui/monaco/monaco-diff-editor.component';
import { MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';
import { PRACTICAL_CHALLENGES_ROUTES } from '../../practical-challenges.routes';
import { ExecutionTargetStore } from '../../auto-grading/data-access/execution-target/execution-target.store';
import { AutoGradingPageComponent } from '../../auto-grading/pages/auto-grading-page/auto-grading-page.component';
import { AssistantUsageBudgetService } from '../../data-access/assistant-usage-budget.service';
import { AssistantUsageBudgetSectionComponent } from '../../ui/assistant-usage-budget-section/assistant-usage-budget-section.component';
import { TestCardsSectionComponent } from '../../auto-grading/pages/test-cards-section/test-cards-section.component';
import {
  AutoGradingProfilesStatus,
  AutoGradingStore,
} from '../../auto-grading/data-access/auto-grading.store';
import { GradingProfile } from '../../auto-grading/data-access/auto-grading.models';
import { initialGradingValidationState } from '../../auto-grading/data-access/validation/grading-validation.store-slice';
import { TemplateAuthoringV2PageComponent } from './template-authoring-v2-page.component';

/** Stands in for the auto-grading tests section, which has its own spec and needs the real store. */
@Component({ selector: 'app-test-cards-section', template: '' })
class TestCardsSectionStubComponent {
  readonly testFiles = input<readonly WorkspaceFileDto[]>([]);
  readonly language = input<{
    readonly javaTestSelectors: boolean;
    readonly gradingProfile: string | null;
  } | null>(null);
}

/** What the page's own read of the saved grading plan answers; each test sets it before the page exists. */
let gradingPlanOn = false;
let savedPlanState: unknown;

describe('TemplateAuthoringV2PageComponent', () => {
  const COHORT_ID = '550e8400-e29b-41d4-a716-446655440000';
  const SECTION_ID = '6ba7b810-9dad-41d1-80b4-00c04fd430c8';
  const RETURN_URL = '/courses/12/sections/34';
  const TEST_COMMIT_MESSAGE = 'test: commit message';
  const params = new BehaviorSubject<ParamMap>(convertToParamMap({}));
  const toast = {
    info: vi.fn(),
    success: vi.fn(),
    warning: vi.fn(),
    error: vi.fn(),
    show: vi.fn(),
  };
  const canConfigureAutoGrading = signal(true);
  const canAuthorChallenges = signal(true);
  const canManageChallengeGitAuthorizations = signal(true);
  /** The turn budget of the execution tab, read without HTTP so the page settles. */
  const budgetServiceStub = {
    budget: (): object => ({
      isLoading: (): boolean => false,
      error: (): unknown => undefined,
      hasValue: (): boolean => false,
      value: (): undefined => undefined,
      set: vi.fn(),
      reload: vi.fn(),
    }),
    save: vi.fn(),
  };

  const permissionsStub = {
    can: vi.fn((cap: string) => {
      if (cap === 'configureAutoGrading') return canConfigureAutoGrading();
      if (cap === 'authorChallenges') return canAuthorChallenges();
      if (cap === 'manageChallengeGitAuthorizations') return canManageChallengeGitAuthorizations();
      return true;
    }),
  };

  const autoGradingProfilesSignal = signal<GradingProfile[]>([
    {
      id: 'java21-junit',
      displayName: 'Java 21 + JUnit 5',
      desktopToolchainImage: null,
      cardTypes: [],
      limits: {
        defaultTimeoutSec: 120,
        maxTimeoutSec: 120,
        timeoutOptionsSec: [30, 60, 120],
        defaultMemoryMb: 1024,
        maxMemoryMb: 1024,
        memoryOptionsMb: [256, 512, 1024],
      },
    },
    {
      id: 'python3-pytest',
      displayName: 'Python 3 + PyTest',
      desktopToolchainImage: null,
      cardTypes: [],
      limits: {
        defaultTimeoutSec: 30,
        maxTimeoutSec: 60,
        timeoutOptionsSec: [10, 30, 60],
        defaultMemoryMb: 256,
        maxMemoryMb: 512,
        memoryOptionsMb: [256, 512],
      },
    },
  ]);
  const autoGradingStatusSignal = signal<AutoGradingProfilesStatus>('loaded');
  const autoGradingSelectedProfileIdSignal = signal<string | null>('java21-junit');
  const autoGradingTimeoutSecSignal = signal<number | null>(120);
  const autoGradingMemoryMbSignal = signal<number | null>(1024);
  const autoGradingCanSaveSignal = signal(true);
  const autoGradingSaveReasonSignal = signal<string | null>(null);
  const autoGradingAllTouchedSignal = signal(false);

  const autoGradingStoreMock = {
    profiles: autoGradingProfilesSignal,
    profilesStatus: autoGradingStatusSignal,
    selectedProfileId: autoGradingSelectedProfileIdSignal,
    imageOfSelectedProfile: signal('ghcr.io/example/java21-runner@sha256:1234'),
    timeoutSec: autoGradingTimeoutSecSignal,
    memoryMb: autoGradingMemoryMbSignal,
    timeoutOptions: signal([30, 60, 120]),
    memoryOptions: signal([256, 512, 1024]),
    yamlInvalid: signal(false),
    /** The saved limits fit the profile: the page shows no raised-limit notice. */
    limitsRaised: signal(false),
    cards: signal([]),
    cardErrors: signal({}),
    suitesUnsupported: signal(false),
    canSaveGradingConfig: autoGradingCanSaveSignal,
    saveDisabledReason: autoGradingSaveReasonSignal,
    allTouched: autoGradingAllTouchedSignal,
    markAllTouched: vi.fn(() => autoGradingAllTouchedSignal.set(true)),
    setLanguage: vi.fn(),
    compiledYaml: signal('schemaVersion: 1\nprofile: java21-junit\n'),
    retiredIds: signal<string[]>([]),
    loadProfiles: vi.fn(),
    applyGradingYaml: vi.fn((yaml: string | null) => {
      if (yaml?.includes('python3-pytest')) {
        autoGradingSelectedProfileIdSignal.set('python3-pytest');
        autoGradingTimeoutSecSignal.set(30);
        autoGradingMemoryMbSignal.set(256);
      }
    }),
    selectProfile: vi.fn((id: string) => {
      autoGradingSelectedProfileIdSignal.set(id);
      if (id === 'python3-pytest') {
        autoGradingTimeoutSecSignal.set(30);
        autoGradingMemoryMbSignal.set(256);
      }
    }),
    setTimeoutSec: vi.fn((sec: number) => {
      autoGradingTimeoutSecSignal.set(sec);
    }),
    setMemoryMb: vi.fn((mb: number) => {
      autoGradingMemoryMbSignal.set(mb);
    }),
    reset: vi.fn(),
    gradingYamlChanged: vi.fn(),
    validation: signal(initialGradingValidationState),
    clearServerErrors: vi.fn(),
  };

  const resource = (): {
    isLoading: () => boolean;
    error: () => unknown;
    hasValue: () => boolean;
    value: () => unknown;
    reload: ReturnType<typeof vi.fn>;
  } => ({
    isLoading: (): boolean => false,
    error: (): unknown => undefined,
    hasValue: (): boolean => false,
    value: (): unknown => undefined,
    reload: vi.fn(),
  });
  const refactoringPreviewAvailable = signal(true);
  const refactoringPreviewSignature = signal<string | null>(null);
  const api = {
    challenge: resource(),
    templateFiles: resource(),
    contentStatus: resource(),
    bugFixBaseline: resource(),
    bugFixPreview: resource(),
    refactoringBaseline: resource(),
    refactoringPreview: resource(),
    hasRefactoringPreview: (): boolean => refactoringPreviewAvailable(),
    refactoringPreviewSignature: refactoringPreviewSignature.asReadonly(),
    clearRefactoringPreview: vi.fn(() => {
      refactoringPreviewAvailable.set(false);
      refactoringPreviewSignature.set(null);
    }),
    retryStoredBugFixBaseline: vi.fn(() => of({ status: 'PENDING' })),
    rerunBugFixBaseline: vi.fn(
      (_files: readonly { path: string; content: string }[]): Observable<unknown> =>
        of({ status: 'PENDING' }),
    ),
    retryStoredRefactoringBaseline: vi.fn(() => of({ status: 'PENDING' })),
    rerunRefactoringBaseline: vi.fn(
      (
        _files: readonly { path: string; content: string }[],
        signature: string | null,
      ): Observable<unknown> => {
        refactoringPreviewSignature.set(signature);
        return of({ status: 'PENDING' });
      },
    ),
    select: vi.fn(),
    reload: vi.fn(),
    templateSource: (): 'SNAPSHOT' | 'REPOSITORY' => 'REPOSITORY',
    provisioningHint: (): ChallengeProvisioningHint | undefined => undefined,
    provisioningStatus: vi.fn(),
    retryProvisioning: vi.fn(),
    readTemplateBaseline: vi.fn(),
    adoptBaselineRefs: vi.fn(),
    editorBaselineRefs: vi.fn((): readonly { ref: string; sha: string | null }[] => []),
    templateResourceRefs: vi.fn((): readonly { ref: string; sha: string | null }[] => [
      { ref: 'refs/heads/main', sha: 'sha-1' },
      { ref: 'refs/heads/tests', sha: 'tests-sha' },
    ]),
    holdsRepositoryRefs: vi.fn(() => true),
    saveRetrying: signal(false),
    syncTemplate: vi.fn(
      (
        _files: readonly { path: string; content: string }[],
        _deleted: readonly string[] = [],
        _message = '',
      ) => of({ commitSha: 'sha-1', branch: 'main', timestamp: '' }),
    ),
  };
  // The rubric tab container reads its own service; the page spec only checks it mounts.
  /** The rubric library reads nothing here: the tab only mounts its panel. */
  const rubricLibraryApi = {
    profiles: {
      hasValue: (): boolean => true,
      value: (): unknown[] => [],
      error: (): unknown => undefined,
    },
    current: { hasValue: (): boolean => false, value: (): unknown => undefined, reload: vi.fn() },
    select: vi.fn(),
    reload: vi.fn(),
  };
  const rubricApi = {
    document: { ...resource(), set: vi.fn() },
    catalog: resource(),
    presets: resource(),
    // The rubric in force: the tab waits for it before it mounts the editor.
    current: resource(),
    select: vi.fn(),
    reload: vi.fn(),
    validate: vi.fn((document: RubricDocument): Observable<unknown> => of(validationOf(document))),
    saveDocument: vi.fn((_document: RubricDocument): Observable<unknown> => of({})),
    refreshDocument: vi.fn((): Observable<unknown> => of(undefined)),
  };
  // The calibration tab reads its own services; the page spec only checks where it mounts.
  const calibrationApi = {
    governingResource: vi.fn(() => resource()),
    runResource: vi.fn(() => resource()),
    draftResource: vi.fn(() => resource()),
  };
  /** The LLM rubric tab reads the evaluator; the spec only checks the internal rubric flow. */
  const llmRubricApi = {
    templateResource: vi.fn(() => resource()),
    rubric: vi.fn(() => resource()),
    evaluator: vi.fn(() => resource()),
    attemptCriteria: vi.fn(() => resource()),
    readRubric: vi.fn(() => of(null)),
    save: vi.fn((): Observable<unknown> => of(undefined)),
    selectEvaluator: vi.fn((): Observable<unknown> => of(undefined)),
  };
  /** The teacher's membership and the course, read by the calibration tab for its permission. */
  const memberships = {
    getMembership: vi.fn(
      (_cohortId: string, _options?: { context?: HttpContext }): Observable<unknown> =>
        of(undefined),
    ),
  };
  const coursesApi = {
    getCohortById: vi.fn((_cohortId: string): Observable<unknown> => of(undefined)),
  };
  const calibrationRuns = { activeResource: vi.fn(() => resource()) };
  const calibrationGoldenSets = { goldenSetsResource: vi.fn(() => resource()) };
  const copilotOperation = signal<PracticalAuthoringOperation | undefined>(undefined);
  const copilotProposalValue = signal<unknown>(undefined);
  const copilotProposalError = signal<unknown>(undefined);
  const copilotProposalLoading = signal(false);
  const copilotProposalResource = {
    ...resource(),
    isLoading: (): boolean => copilotProposalLoading(),
    error: (): unknown => copilotProposalError(),
    hasValue: (): boolean => copilotProposalValue() !== undefined,
    value: (): unknown => {
      // Angular's ResourceImpl.value throws while the read is in error.
      if (copilotProposalError()) throw new Error('ResourceValueError');
      return copilotProposalValue();
    },
    headers: (): undefined => undefined,
    status: (): string => 'idle',
  };
  // A resolved 204 is the settled absence: null, not undefined.
  const copilotPendingProposalValue = signal<unknown>(null);
  const copilotPendingProposalError = signal<unknown>(undefined);
  const copilotPendingProposalLoading = signal(false);
  const copilotPendingProposalResource = {
    ...resource(),
    isLoading: (): boolean => copilotPendingProposalLoading(),
    error: (): unknown => copilotPendingProposalError(),
    hasValue: (): boolean => copilotPendingProposalValue() !== undefined,
    value: (): unknown => {
      if (copilotPendingProposalError()) throw new Error('ResourceValueError');
      return copilotPendingProposalValue();
    },
    headers: (): undefined => undefined,
    status: (): string => 'idle',
  };
  const copilotTrackedOperationValue = signal<PracticalAuthoringOperation | undefined>(undefined);
  const copilotTrackedOperationError = signal<unknown>(undefined);
  const copilotTrackedOperationLoading = signal(false);
  const copilotTrackedOperationResource = {
    ...resource(),
    isLoading: (): boolean => copilotTrackedOperationLoading(),
    error: (): unknown => copilotTrackedOperationError(),
    hasValue: (): boolean => copilotTrackedOperationValue() !== undefined,
    value: (): unknown => {
      if (copilotTrackedOperationError()) throw new Error('ResourceValueError');
      return copilotTrackedOperationValue();
    },
    headers: (): undefined => undefined,
    status: (): string => 'idle',
  };
  const copilotSnapshotValue = signal<unknown>(undefined);
  const copilotSnapshotError = signal<unknown>(undefined);
  const copilotSnapshotLoading = signal(false);
  const copilotSnapshotResource = {
    ...resource(),
    isLoading: (): boolean => copilotSnapshotLoading(),
    error: (): unknown => copilotSnapshotError(),
    hasValue: (): boolean => copilotSnapshotValue() !== undefined,
    value: (): unknown => {
      if (copilotSnapshotError()) throw new Error('ResourceValueError');
      return copilotSnapshotValue();
    },
    headers: (): undefined => undefined,
    status: (): string => 'idle',
  };
  const copilotPoller = {
    operation: copilotOperation.asReadonly(),
    polling: signal(false),
    lastError: signal<PracticalAuthoringError | undefined>(undefined),
    proposalId: signal<string | undefined>(undefined),
    observe: vi.fn(),
    stop: vi.fn(),
  };
  const copilotApi = {
    proposal: copilotProposalResource,
    pendingProposal: copilotPendingProposalResource,
    operation: copilotTrackedOperationResource,
    snapshot: copilotSnapshotResource,
    selectProposal: vi.fn(),
    clearProposal: vi.fn(),
    reloadProposal: vi.fn(),
    selectPendingProposal: vi.fn(),
    clearPendingProposal: vi.fn(),
    reloadPendingProposal: vi.fn(),
    selectOperation: vi.fn(),
    clearOperation: vi.fn(),
    reloadOperation: vi.fn(),
    selectSnapshot: vi.fn(),
    clearSnapshot: vi.fn(),
    reloadSnapshot: vi.fn(),
    createOperation: vi.fn(),
    decideProposal: vi.fn(),
  };
  let fixture: ComponentFixture<TemplateAuthoringV2PageComponent>;
  let storage: MemoryDraftStorage;
  const render = (
    files: { path: string; content: string }[],
    overrides: Record<string, unknown> = {},
  ): void => {
    api.challenge.hasValue = (): boolean => true;
    api.challenge.value = (): unknown => ({
      ...challenge,
      ...overrides,
      id: 'challenge-1',
      title: 'Suma',
    });
    api.templateFiles.hasValue = (): boolean => true;
    api.templateFiles.value = (): unknown => files;
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.componentInstance.commitMessage.set(TEST_COMMIT_MESSAGE);
    fixture.detectChanges();
  };
  const expectSynced = (
    files: readonly { path: string; content: string }[],
    deleted: readonly string[] = [],
    message = TEST_COMMIT_MESSAGE,
  ): void => {
    expect(api.syncTemplate).toHaveBeenCalledWith(files, deleted, message);
  };
  const saveWithPrompt = (message = TEST_COMMIT_MESSAGE): void => {
    fixture.componentInstance.saveHeader();
    fixture.detectChanges();
    fixture.componentInstance.commitMessage.set(message);
    fixture.componentInstance.confirmSave();
    fixture.detectChanges();
  };
  const challenge = {
    id: 'challenge-1',
    title: 'Suma',
    statement: '',
    difficulty: 'BASIC',
    type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
    language: 'JAVA',
    repositoryUrl: '',
    versionCommitSha: '',
  };
  let originalScrollIntoView: PropertyDescriptor | undefined;
  let originalMatchMedia: PropertyDescriptor | undefined;

  /** Puts a global back exactly as it was so later specs in the same worker see the real one. */
  function restoreProperty(target: object, key: string, original?: PropertyDescriptor): void {
    if (original) {
      Object.defineProperty(target, key, original);
    } else {
      Reflect.deleteProperty(target, key);
    }
  }

  afterEach(() => {
    restoreProperty(HTMLElement.prototype, 'scrollIntoView', originalScrollIntoView);
    restoreProperty(window, 'matchMedia', originalMatchMedia);
  });

  beforeEach(() => {
    params.next(convertToParamMap({}));
    sessionStorage.removeItem(practicalContentSavedKey('challenge-1'));
    toast.info.mockClear();
    api.challenge = resource();
    api.templateFiles = resource();
    api.contentStatus = resource();
    api.bugFixBaseline = resource();
    api.bugFixPreview = resource();
    api.refactoringBaseline = resource();
    api.refactoringPreview = resource();
    refactoringPreviewAvailable.set(true);
    refactoringPreviewSignature.set(null);
    api.clearRefactoringPreview.mockClear();
    api.rerunBugFixBaseline.mockClear();
    api.retryStoredBugFixBaseline.mockClear();
    api.rerunRefactoringBaseline.mockClear();
    api.retryStoredRefactoringBaseline.mockClear();
    api.templateResourceRefs.mockReset();
    api.templateResourceRefs.mockReturnValue([
      { ref: 'refs/heads/main', sha: 'sha-1' },
      { ref: 'refs/heads/tests', sha: 'tests-sha' },
    ]);
    toast.error.mockClear();
    toast.show.mockClear();
    api.syncTemplate.mockReset();
    api.syncTemplate.mockImplementation(
      (
        _files: readonly { path: string; content: string }[],
        _deleted: readonly string[] = [],
        _message = '',
      ) => of({ commitSha: 'sha-1', branch: 'main', timestamp: '' }),
    );
    copilotOperation.set(undefined);
    copilotProposalValue.set(undefined);
    copilotProposalError.set(undefined);
    copilotProposalLoading.set(false);
    copilotProposalResource.reload.mockClear();
    copilotPoller.polling.set(false);
    copilotPoller.lastError.set(undefined);
    copilotPoller.observe.mockClear();
    copilotPoller.stop.mockClear();
    copilotApi.selectProposal.mockClear();
    copilotApi.clearProposal.mockClear();
    copilotApi.reloadProposal.mockClear();
    copilotApi.selectPendingProposal.mockClear();
    copilotApi.clearPendingProposal.mockClear();
    copilotApi.reloadPendingProposal.mockClear();
    copilotApi.selectOperation.mockClear();
    copilotApi.clearOperation.mockClear();
    copilotApi.reloadOperation.mockClear();
    copilotApi.selectSnapshot.mockClear();
    copilotApi.clearSnapshot.mockClear();
    copilotApi.reloadSnapshot.mockClear();
    copilotApi.createOperation.mockClear();
    copilotApi.decideProposal.mockClear();
    copilotSnapshotValue.set(undefined);
    copilotSnapshotError.set(undefined);
    copilotSnapshotLoading.set(false);
    copilotSnapshotResource.reload.mockClear();
    copilotPendingProposalValue.set(null);
    copilotPendingProposalError.set(undefined);
    copilotPendingProposalLoading.set(false);
    copilotPendingProposalResource.reload.mockClear();
    copilotTrackedOperationValue.set(undefined);
    copilotTrackedOperationError.set(undefined);
    copilotTrackedOperationLoading.set(false);
    copilotTrackedOperationResource.reload.mockClear();
    memberships.getMembership.mockReset();
    memberships.getMembership.mockReturnValue(of(undefined));
    coursesApi.getCohortById.mockReset();
    coursesApi.getCohortById.mockReturnValue(of(undefined));
    api.templateSource = (): 'SNAPSHOT' | 'REPOSITORY' => 'REPOSITORY';
    api.provisioningHint = (): ChallengeProvisioningHint | undefined => undefined;
    api.provisioningStatus.mockReset();
    api.retryProvisioning.mockReset();
    api.readTemplateBaseline.mockReset();
    api.readTemplateBaseline.mockReturnValue(NEVER);
    storage = new MemoryDraftStorage();
    originalScrollIntoView = Object.getOwnPropertyDescriptor(
      HTMLElement.prototype,
      'scrollIntoView',
    );
    originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia');
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
      configurable: true,
      writable: true,
      value: vi.fn(),
    });
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      writable: true,
      value: vi.fn(() => ({
        matches: false,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
      })),
    });
    canConfigureAutoGrading.set(true);
    canAuthorChallenges.set(true);
    canManageChallengeGitAuthorizations.set(true);
    autoGradingSelectedProfileIdSignal.set('java21-junit');
    autoGradingTimeoutSecSignal.set(120);
    autoGradingMemoryMbSignal.set(1024);
    autoGradingStatusSignal.set('loaded');

    TestBed.configureTestingModule({
      imports: [TemplateAuthoringV2PageComponent],
      providers: [
        provideFakeLanguageCatalog(),
        { provide: ToastService, useValue: toast },
        { provide: ChallengeAuthoringService, useValue: api },
        { provide: ChallengeVariantsService, useValue: challengeVariantsStub() },
        { provide: GRADING_PLAN_ENABLED, useFactory: (): boolean => gradingPlanOn },
        {
          provide: GradingPlanService,
          useFactory: (): { state: () => unknown } => ({ state: (): unknown => savedPlanState }),
        },
        { provide: PracticalAuthoringService, useValue: copilotApi },
        { provide: RubricAuthoringService, useValue: rubricApi },
        { provide: RubricLibraryService, useValue: rubricLibraryApi },
        { provide: LlmGradingRubricService, useValue: llmRubricApi },
        { provide: ChallengeCalibrationService, useValue: calibrationApi },
        { provide: CohortMembershipService, useValue: memberships },
        { provide: CoursesService, useValue: coursesApi },
        { provide: CourseCalibrationRunsService, useValue: calibrationRuns },
        { provide: CourseGoldenSetsService, useValue: calibrationGoldenSets },
        { provide: DRAFT_STORAGE, useValue: storage },
        { provide: PermissionsService, useValue: permissionsStub },
        { provide: AssistantUsageBudgetService, useValue: budgetServiceStub },
        { provide: AutoGradingStore, useValue: autoGradingStoreMock },
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        provideChallengeRetestStub(),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: params.getValue() },
            queryParamMap: params.asObservable(),
          },
        },
      ],
    });
    TestBed.overrideComponent(TemplateAuthoringV2PageComponent, {
      set: {
        providers: [
          ChallengeProvisioningPoller,
          { provide: PracticalAuthoringPoller, useValue: copilotPoller },
          ExecutionTargetStore,
        ],
      },
    });
    // jsdom cannot run Monaco; the empty templates keep the component inputs available
    // without creating an editor that installs a window-level clipboard listener.
    TestBed.overrideComponent(MonacoEditorComponent, { set: { template: '', imports: [] } });
    TestBed.overrideComponent(MonacoDiffEditorComponent, { set: { template: '', imports: [] } });
    TestBed.overrideComponent(AutoGradingPageComponent, {
      remove: { imports: [TestCardsSectionComponent] },
      add: { imports: [TestCardsSectionStubComponent] },
    });
    TestBed.inject(AuthService).currentUser.set(null);
  });

  it('loads the existing repository directly into the editor', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    api.templateFiles.hasValue = (): boolean => true;
    api.templateFiles.value = (): unknown => [
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
    ];
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(api.select).toHaveBeenCalledWith('challenge-1');
    expect(host.querySelector('form')).toBeNull();
    expect(fixture.componentInstance.selectedPath()).toBe('src/main/java/ar/edu/utn/Main.java');
  });

  describe('page heading (UUID-007)', () => {
    const ID = '7a8b9c0d-1111-4222-8333-444455556666';
    const heading = (): string =>
      (fixture.nativeElement as HTMLElement).querySelector('generic-title')?.textContent?.trim() ??
      '';
    const open = (): void => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      fixture.componentRef.setInput('challengeId', ID);
      fixture.detectChanges();
    };

    it('shows the challenge title', () => {
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, id: ID, title: 'Suma' });
      open();
      expect(heading()).toBe('Suma');
    });

    it('says the challenge is loading instead of showing its id', () => {
      api.challenge.isLoading = (): boolean => true;
      open();
      expect(heading()).toBe('Cargando desafío…');
      expect(heading()).not.toContain(ID);
    });

    it('names an untitled challenge instead of showing its id', () => {
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, id: ID, title: null });
      open();
      expect(heading()).toBe('Desafío sin título');
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(ID);
    });

    it('treats a blank title as untitled', () => {
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, id: ID, title: '   ' });
      open();
      expect(heading()).toBe('Desafío sin título');
    });

    it('never shows the id when the challenge read fails', () => {
      api.challenge.error = (): unknown => new Error('down');
      open();
      expect(heading()).toBe('Desafío sin título');
      expect(heading()).not.toContain(ID);
    });

    it('trims the spaces around a real title', () => {
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, id: ID, title: '  Suma  ' });
      open();
      expect(fixture.componentInstance.challengeTitle()).toBe('Suma');
    });
  });

  it('renders loading and does not invent files before the response arrives', () => {
    api.templateFiles.isLoading = (): boolean => true;
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Cargando archivos');
    expect(host.textContent).not.toContain('Main.java');
  });

  it('guards leaving the edit route with unsaved changes', () => {
    const editRoute = PRACTICAL_CHALLENGES_ROUTES.find(route => route.path === 'edit/:challengeId');

    expect(editRoute?.canDeactivate).toEqual([unsavedChangesGuard]);
  });

  it('owns the guarded edit route and preserves legacy authoring links', () => {
    const editRoute = PRACTICAL_CHALLENGES_ROUTES.find(route => route.path === 'edit/:challengeId');

    expect(editRoute).toBeDefined();
    if (!editRoute) throw new Error('Expected the canonical edit route');
    const editGuards = editRoute.canMatch ?? [];
    expect(editGuards.length).toBe(1);
    const authoringRoute = PRACTICAL_CHALLENGES_ROUTES.find(
      route => route.path === 'authoring/:challengeId',
    );
    expect(authoringRoute?.redirectTo).toBe('edit/:challengeId');
  });

  describe('local clone drawer (B2)', () => {
    const FILES = [{ path: 'src/main/java/Main.java', content: 'class Main {}' }];
    const ENDPOINT = '/api/practical-challenge/challenges/challenge-1/git-local/authorizations';
    const cta = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '[data-testid="open-git-local-clone"] button',
      );

    it('places the clone CTA between the return and the save actions with the short label', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const host = fixture.nativeElement as HTMLElement;
      const group = host.querySelector<HTMLElement>('[data-testid="action-group-save"]')!;
      const exit = group.querySelector<HTMLElement>('[data-testid="exit-without-saving"]')!;
      const clone = group.querySelector<HTMLElement>('[data-testid="open-git-local-clone"]')!;
      const save = group.querySelector<HTMLElement>('button.save-button')!;

      expect(clone.textContent?.trim()).toBe('Clonar');
      expect(exit.compareDocumentPosition(clone) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(clone.compareDocumentPosition(save) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });

    it('offers the clone CTA only when the repository is ready and the exact write code is granted', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      expect(cta()).not.toBeNull();

      canManageChallengeGitAuthorizations.set(false);
      fixture.detectChanges();
      expect(cta()).toBeNull();

      canManageChallengeGitAuthorizations.set(true);
      canAuthorChallenges.set(false);
      fixture.detectChanges();
      expect(cta()).not.toBeNull();

      canAuthorChallenges.set(true);
      fixture.componentInstance.provisioning.markProvisioning('challenge-1');
      fixture.detectChanges();
      expect(cta()).toBeNull();
      expect(fixture.componentInstance.cloneReady()).toBe(false);
      fixture.componentInstance.provisioning.stop();
    });

    it('generates the command with a single POST and never reads the public list', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();

      fixture.componentInstance.generateCloneCommand('  Notebook  ');
      fixture.componentInstance.generateCloneCommand('Notebook');

      const requests = http.match(request => request.url === ENDPOINT);
      expect(requests.length).toBe(1);
      expect(requests[0].request.method).toBe('POST');
      expect(requests[0].request.body).toEqual({ device_label: 'Notebook' });
      expect(http.match(request => request.method === 'GET')).toEqual([]);

      requests[0].flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'short windows',
        short_bash_command: 'short bash',
      });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneLoading()).toBe(false);
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('short windows');
    });

    it('lets the drawer close while generating without starting a second POST', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.generateCloneCommand('Notebook');

      fixture.componentInstance.closeCloneDrawer();
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.generateCloneCommand('Notebook');

      const pending = http.match(request => request.url === ENDPOINT);
      expect(pending.length).toBe(1);
      expect(pending[0].request.method).toBe('POST');

      pending[0].flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'short windows',
        short_bash_command: 'short bash',
      });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneAuthorization()).toBeNull();
      expect(fixture.componentInstance.cloneLoading()).toBe(false);

      fixture.componentInstance.generateCloneCommand('Notebook');
      const replacement = http.expectOne(ENDPOINT);
      expect(replacement.request.method).toBe('POST');
      replacement.flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'short windows',
        short_bash_command: 'short bash',
      });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneAuthorization()).not.toBeNull();
    });

    it('forgets the one-use command when the drawer closes', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.generateCloneCommand('Notebook');
      http.expectOne(ENDPOINT).flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'short windows',
        short_bash_command: 'short bash',
      });
      fixture.detectChanges();
      expect(fixture.componentInstance.cloneAuthorization()).not.toBeNull();

      fixture.componentInstance.closeCloneDrawer();
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneDrawerOpen()).toBe(false);
      expect(fixture.componentInstance.cloneAuthorization()).toBeNull();
    });

    it('keeps the device label to retry after a failure', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.generateCloneCommand('Notebook');

      http
        .expectOne(ENDPOINT)
        .flush(
          { status: 500, code: 'SERVICE_UNAVAILABLE' },
          { status: 500, statusText: 'Server Error' },
        );
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneError()).toBeTruthy();
      expect(fixture.componentInstance.cloneAuthorization()).toBeNull();

      fixture.componentInstance.retryCloneCommand();
      const retry = http.expectOne(ENDPOINT);
      expect(retry.request.body).toEqual({ device_label: 'Notebook' });
      retry.flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'short windows',
        short_bash_command: 'short bash',
      });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneError()).toBeNull();
      expect(fixture.componentInstance.cloneAuthorization()).not.toBeNull();
    });

    it('regenerates an expired authorization with the same device label', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.generateCloneCommand('Notebook');
      http.expectOne(ENDPOINT).flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2000-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'old windows',
        short_bash_command: 'old bash',
      });
      fixture.detectChanges();

      fixture.componentInstance.regenerateCloneCommand();
      const regenerate = http.expectOne(ENDPOINT);
      expect(regenerate.request.body).toEqual({ device_label: 'Notebook' });
      regenerate.flush({
        bootstrap_code: 'new-boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'new windows',
        short_bash_command: 'new bash',
      });
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).textContent).toContain('new windows');
    });

    it('closes the drawer and forgets the one-use command when the challenge changes', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.generateCloneCommand('Notebook');
      http.expectOne(ENDPOINT).flush({
        bootstrap_code: 'boot',
        clone_url: 'https://git.example.test/r.git',
        exchange_url: 'https://api.example.test/exchange',
        expires_at: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bash_command: 'full bash',
        short_command: 'short windows',
        short_bash_command: 'short bash',
      });
      fixture.detectChanges();

      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneDrawerOpen()).toBe(false);
      expect(fixture.componentInstance.cloneAuthorization()).toBeNull();
      expect(fixture.componentInstance.cloneError()).toBeNull();
    });

    it('closes the drawer and forgets the one-use command when the person changes', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.cloneAuthorization.set({
        bootstrapCode: 'boot',
        cloneUrl: 'https://git.example.test/r.git',
        exchangeUrl: 'https://api.example.test/exchange',
        expiresAt: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bashCommand: 'full bash',
        shortCommand: 'short windows',
        shortBashCommand: 'short bash',
      });
      fixture.detectChanges();

      TestBed.inject(AuthService).currentUser.set({
        id: 'user-2',
        email: 'teacher@example.test',
        firstName: 'Ana',
        lastName: 'Perez',
        role: 'PROFESSOR',
      });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneDrawerOpen()).toBe(false);
      expect(fixture.componentInstance.cloneAuthorization()).toBeNull();
    });

    it('closes the drawer and forgets the one-use command when the organization changes', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const tokenStore = TestBed.inject(TokenStoreService);
      tokenStore.setFromMe({ ...meWithRole('PROFESSOR'), organizationId: 'org-a' });
      fixture.detectChanges();

      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.cloneAuthorization.set({
        bootstrapCode: 'boot',
        cloneUrl: 'https://git.example.test/r.git',
        exchangeUrl: 'https://api.example.test/exchange',
        expiresAt: '2099-01-01T00:00:00Z',
        command: 'full windows',
        bashCommand: 'full bash',
        shortCommand: 'short windows',
        shortBashCommand: 'short bash',
      });
      fixture.detectChanges();
      const previousContext = fixture.componentInstance.cloneContextKey();
      expect(previousContext).toContain('org-a');

      tokenStore.setFromMe({ ...meWithRole('PROFESSOR'), organizationId: 'org-b' });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneContextKey()).toContain('org-b');
      expect(fixture.componentInstance.cloneContextKey()).not.toBe(previousContext);
      expect(fixture.componentInstance.cloneDrawerOpen()).toBe(false);
      expect(fixture.componentInstance.cloneAuthorization()).toBeNull();
    });

    const GROUPS_ENDPOINT = '/api/practical-challenge/git-local/credential-groups';
    const groupsPage = {
      data: [
        {
          group_id: 'group-1',
          name: 'Notebook',
          created_at: '2026-11-01T13:00:00Z',
          updated_at: '2026-11-01T13:00:00Z',
          credential_count: 1,
          active_count: 1,
          expired_count: 0,
          revoked_count: 0,
          pending_bootstrap_count: 0,
        },
      ],
      pagination: { page: 0, page_size: 6, total_items: 1, total_pages: 1 },
      success: true,
      timestamp: '2026-11-01T15:00:00Z',
    };

    function flushCloneGroups(http: HttpTestingController, query = '', page = 0): void {
      const request = http.expectOne(
        candidate =>
          candidate.url === GROUPS_ENDPOINT &&
          candidate.method === 'GET' &&
          candidate.params.get('q') === (query || null) &&
          candidate.params.get('page') === String(page),
      );
      request.flush(groupsPage);
    }

    it('opens by requesting the first server page of own groups', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      TestBed.tick();
      flushCloneGroups(http);
      await new Promise(resolve => setTimeout(resolve, 0));
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneGroupList().map(item => item.name)).toEqual([
        'Notebook',
      ]);
      expect(fixture.componentInstance.cloneGroupsTotal()).toBe(1);
    });

    it('creates a group in the clone drawer and sends the returned id with mode and expiration', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      TestBed.tick();
      flushCloneGroups(http);
      fixture.componentInstance.createCloneGroup('Notebook');
      const create = http.expectOne({ url: GROUPS_ENDPOINT, method: 'POST' });
      expect(create.request.body).toEqual({ name: 'Notebook' });
      create.flush({
        data: groupsPage.data[0],
        success: true,
        timestamp: '2026-11-01T15:00:00Z',
      });
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneGroupCreatedId()).toBe('group-1');

      fixture.componentInstance.generateCloneCommand({
        deviceLabel: 'Notebook',
        groupId: 'group-1',
        accessMode: 'READ_ONLY',
        expiration: {
          mode: 'DATE',
          expiresOn: '2099-12-20',
          timeZone: 'America/Argentina/Buenos_Aires',
        },
      });
      const authorization = http.expectOne(ENDPOINT);
      expect(authorization.request.body).toEqual({
        device_label: 'Notebook',
        group_id: 'group-1',
        access_mode: 'READ_ONLY',
        expiration: {
          mode: 'DATE',
          expires_on: '2099-12-20',
          time_zone: 'America/Argentina/Buenos_Aires',
        },
      });
    });

    it('does not issue a bootstrap when creating the group fails, and keeps the entered name', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      const drawer = fixture.debugElement.query(By.directive(GitLocalCloneComponent))
        .componentInstance as GitLocalCloneComponent;
      drawer.setGroupQuery('Notebook');
      drawer.setGroupValue('__create_group');
      http.expectOne({ url: GROUPS_ENDPOINT, method: 'POST' }).flush(
        {
          type: 'https://tpi.utn.frc/errors/conflict',
          title: 'Conflict',
          status: 409,
          code: 'GIT_CREDENTIAL_GROUP_NAME_CONFLICT',
        },
        { status: 409, statusText: 'Conflict' },
      );
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneGroupCreateError()).toBeTruthy();
      expect(drawer.newGroupName()).toBe('Notebook');
      expect(http.match(request => request.url === ENDPOINT && request.method === 'POST')).toEqual(
        [],
      );
      expect(fixture.componentInstance.cloneGroupCreatedId()).toBeNull();

      fixture.componentInstance.generateCloneCommand({ deviceLabel: 'Notebook' });
      expect(http.match(request => request.url === ENDPOINT && request.method === 'POST')).toEqual(
        [],
      );
    });

    it('searches and paginates clone groups on the server', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      TestBed.tick();
      flushCloneGroups(http);

      fixture.componentInstance.changeCloneGroupQuery('note');
      await new Promise(resolve => setTimeout(resolve, 0));
      fixture.detectChanges();
      flushCloneGroups(http, 'note', 0);

      fixture.componentInstance.changeCloneGroupPage(1);
      await new Promise(resolve => setTimeout(resolve, 0));
      fixture.detectChanges();
      flushCloneGroups(http, 'note', 1);
      expect(fixture.componentInstance.cloneGroupPage()).toBe(1);
    });

    it('closes and reopens while a group creation is pending without staying busy', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.createCloneGroup('Notebook');
      expect(fixture.componentInstance.cloneGroupCreating()).toBe(true);
      const create = http.expectOne({ url: GROUPS_ENDPOINT, method: 'POST' });

      fixture.componentInstance.closeCloneDrawer();
      expect(fixture.componentInstance.cloneGroupCreating()).toBe(false);
      fixture.componentInstance.openCloneDrawer();
      expect(fixture.componentInstance.cloneGroupCreating()).toBe(false);

      create.flush({
        data: groupsPage.data[0],
        success: true,
        timestamp: '2026-11-01T15:00:00Z',
      });
      fixture.detectChanges();
      expect(fixture.componentInstance.cloneGroupCreatedId()).toBeNull();
    });

    it('shows a clone-group load error without dropping the current selection', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(FILES);
      const http = TestBed.inject(HttpTestingController);
      fixture.componentInstance.openCloneDrawer();
      fixture.componentInstance.changeCloneGroupQuery('note');
      await new Promise(resolve => setTimeout(resolve, 0));
      fixture.detectChanges();
      http
        .expectOne(request => request.url === GROUPS_ENDPOINT && request.method === 'GET')
        .flush(
          { status: 500, code: 'SERVICE_UNAVAILABLE' },
          { status: 500, statusText: 'Server Error' },
        );
      await new Promise(resolve => setTimeout(resolve, 0));
      fixture.detectChanges();

      expect(fixture.componentInstance.cloneGroupsError()).toBeTruthy();
      expect(fixture.componentInstance.cloneGroupList()).toEqual([]);
    });
  });

  it('re-bases a local draft when the server added files since, keeping the local edits', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-15T00:00:00.000Z',
      files: [{ path: 'Main.java', content: 'local edit' }],
      originalPaths: ['Main.java'],
      originalFiles: [{ path: 'Main.java', content: 'server version' }],
    });
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    const files = [
      { path: 'Main.java', content: 'server version' },
      { path: 'Helper.java', content: 'added remotely' },
    ];

    render(files);

    // Nothing the teacher wrote is lost: the edit stays and the new file is taken.
    expect(fixture.componentInstance.draftFiles()).toEqual([
      { path: 'Main.java', content: 'local edit' },
      { path: 'Helper.java', content: 'added remotely' },
    ]);
    expect(fixture.componentInstance.conflictPaths()).toEqual([]);
    expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual(
      fixture.componentInstance.draftFiles(),
    );
    expect(toast.info).toHaveBeenCalledWith(
      'La plantilla cambió en el servidor desde que empezaste este borrador. Conservamos tus cambios sobre la versión nueva.',
    );
  });

  it('keeps the local edit of a file the server also changed, and marks it as a conflict', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-15T00:00:00.000Z',
      files: [{ path: 'Main.java', content: 'local edit' }],
      originalPaths: ['Main.java'],
      originalFiles: [{ path: 'Main.java', content: 'previous server version' }],
    });
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);

    render([{ path: 'Main.java', content: 'updated remotely' }]);

    expect(fixture.componentInstance.draftFiles()).toEqual([
      { path: 'Main.java', content: 'local edit' },
    ]);
    expect(fixture.componentInstance.conflictPaths()).toEqual(['Main.java']);
    expect(readAuthoringDraft(storage, 'challenge-1')).not.toBeNull();
  });

  it('confirms a save of the files alone with a visible success toast', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    fixture.componentInstance.editContent('class Main { int x; }', 'Main.java');

    saveWithPrompt();

    expect(api.syncTemplate).toHaveBeenCalledTimes(1);
    expect(toast.success).toHaveBeenCalledWith('Cambios guardados');
  });

  it('asks before replacing the conflicting files with the repository version', () => {
    writeAuthoringDraft(storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: 'challenge-1',
      savedAt: '2026-10-15T00:00:00.000Z',
      files: [{ path: 'Main.java', content: 'local edit' }],
      originalPaths: ['Main.java'],
      originalFiles: [{ path: 'Main.java', content: 'previous server version' }],
    });
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'updated remotely' }]);
    const page = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;
    const button = (text: string): HTMLButtonElement | undefined =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
        candidate.textContent?.includes(text),
      );

    button('Usar la versión del repositorio')!.click();
    fixture.detectChanges();

    // Nothing is replaced until the teacher confirms.
    expect(page.useRepositoryConfirmOpen()).toBe(true);
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'local edit' }]);
    const confirm = Array.from(
      host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
    ).find(candidate => candidate.textContent?.includes('Usar la versión del repositorio'));
    confirm!.click();
    fixture.detectChanges();

    expect(page.useRepositoryConfirmOpen()).toBe(false);
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'updated remotely' }]);
    expect(page.conflictPaths()).toEqual([]);
  });

  describe('risky files', () => {
    const COMPOSITION_FILE = '.tpi/composition.json';
    const CRITICAL_RULE = 'Critical rule text.';
    const CAUTION_FILE = 'Dockerfile';
    const open = (): TemplateAuthoringV2PageComponent => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([
        { path: 'Main.java', content: 'class Main {}' },
        { path: COMPOSITION_FILE, content: '{}' },
        { path: CAUTION_FILE, content: 'FROM node' },
      ]);
      const page = fixture.componentInstance;
      page.openPaths.set(['Main.java']);
      page.selectedPath.set('Main.java');
      // The rules live in risky-paths; the page only reacts to the matches it gets.
      vi.spyOn(page, 'pathRisks').mockReturnValue(
        new Map<string, RiskyPathMatch>([
          [
            COMPOSITION_FILE,
            { ruleId: 'compositionJson', level: 'critical', messageKey: 'x.critical' },
          ],
          [CAUTION_FILE, { ruleId: 'docker', level: 'caution', messageKey: 'x.caution' }],
        ]),
      );
      const i18n = TestBed.inject(I18nPort);
      const translate = i18n.t.bind(i18n);
      vi.spyOn(i18n, 't').mockImplementation((key, params) =>
        key === 'x.critical' ? CRITICAL_RULE : translate(key, params),
      );
      fixture.detectChanges();
      return page;
    };
    const modalButton = (text: string): HTMLButtonElement | undefined =>
      Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          'generic-confirm-modal button',
        ),
      ).find(candidate => candidate.textContent?.includes(text));

    it('asks for confirmation before opening a critical file and keeps the selection on cancel', () => {
      const page = open();

      page.onTreeSelection(COMPOSITION_FILE);
      fixture.detectChanges();

      expect(page.riskOpenPending()?.path).toBe(COMPOSITION_FILE);
      // A general warning: what the file configures, never the field names of its rule.
      const modal = (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal');
      expect(modal?.textContent).toContain('Configuración del stack');
      expect(modal?.textContent).toContain('dejar el ejercicio inutilizable');
      expect(modal?.textContent).not.toContain(CRITICAL_RULE);
      expect(page.openPaths()).toEqual(['Main.java']);

      modalButton('Cancelar')!.click();
      fixture.detectChanges();

      expect(page.riskOpenPending()).toBeNull();
      expect(page.selectedPath()).toBe('Main.java');
    });

    it('opens the critical file after the user confirms', () => {
      const page = open();

      page.onTreeSelection(COMPOSITION_FILE);
      fixture.detectChanges();
      modalButton('Abrir igual')!.click();
      fixture.detectChanges();

      expect(page.riskOpenPending()).toBeNull();
      expect(page.selectedPath()).toBe(COMPOSITION_FILE);
    });

    it('opens a caution file without a modal or a banner', () => {
      const page = open();

      page.onTreeSelection(CAUTION_FILE);
      fixture.detectChanges();

      expect(page.riskOpenPending()).toBeNull();
      expect(page.selectedPath()).toBe(CAUTION_FILE);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="risk-banner"]'),
      ).toBeNull();
    });

    it('does not ask for or flag other files', () => {
      const page = open();

      page.onTreeSelection('Main.java');
      fixture.detectChanges();

      expect(page.riskOpenPending()).toBeNull();
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="risk-banner"]'),
      ).toBeNull();
    });

    it('asks before renaming a protected file and aborts on cancel', () => {
      const page = open();
      page.beginRename({ path: COMPOSITION_FILE, isFolder: false });
      page.newName.set('other.json');

      page.renameEntry();
      fixture.detectChanges();

      expect(page.riskMovePending()).toBe(CRITICAL_RULE);
      expect(page.draftFiles().some(file => file.path === COMPOSITION_FILE)).toBe(true);

      modalButton('Cancelar')!.click();
      fixture.detectChanges();

      expect(page.riskMovePending()).toBeNull();
      expect(page.draftFiles().some(file => file.path === COMPOSITION_FILE)).toBe(true);
    });
  });

  it('keeps the workspace panes visible in the empty integration-invalid state', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('plantilla todavía no tiene archivos');
    expect(host.querySelector('.explorer')).not.toBeNull();
    expect(host.querySelector('.editor')).not.toBeNull();
    expect(host.querySelector('.editor app-monaco-editor')).not.toBeNull();
    expect(host.querySelector('app-template-file-editor')).toBeNull();
    expect(host.textContent).not.toContain('Agregá un archivo');
    const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent))
      .componentInstance as MonacoEditorComponent;
    expect(editor.readOnly()).toBe(true);
    expect(editor.value()).toBe('');
  });

  describe('editor layout', () => {
    const openEditor = (): HTMLElement => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      return fixture.nativeElement as HTMLElement;
    };

    it('fills the viewport, puts the tabs below the header row, the status beside the title and the save actions on the right', () => {
      const host = openEditor();
      const header = host.querySelector<HTMLElement>('.challenge-header');
      const top = header?.querySelector<HTMLElement>('.challenge-top');
      const tabs = header?.querySelector<HTMLElement>('generic-tabs') ?? null;

      expect(host.getAttribute('data-shell-fullbleed')).not.toBeNull();
      expect(header).not.toBeNull();
      expect(top).not.toBeNull();
      expect(top!.querySelector('.challenge-heading')).not.toBeNull();
      expect(top!.querySelector('.challenge-actions')).not.toBeNull();
      expect(top!.querySelector('generic-tabs')).toBeNull();
      expect(tabs).not.toBeNull();
      expect(host.querySelectorAll('generic-tabs.authoring-tabs')).toHaveLength(1);
      expect(top!.compareDocumentPosition(tabs!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

      const saveBlock = top!.querySelector<HTMLElement>('.save-block');
      const save = saveBlock?.querySelector('[data-testid="action-group-save"]');
      const heading = top!.querySelector<HTMLElement>('.challenge-heading');
      const title = heading?.querySelector('generic-title');
      const status = heading?.querySelector('[data-testid="action-group-status"]');
      expect(saveBlock).not.toBeNull();
      expect(save).not.toBeNull();
      expect(status).not.toBeNull();
      // The status sits right after the title, and no longer in the block with the buttons.
      expect(
        title!.compareDocumentPosition(status!) & Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
      expect(saveBlock!.querySelector('[data-testid="action-group-status"]')).toBeNull();
      expect(status!.querySelector('.status')?.textContent).toContain('Sin cambios');
    });

    it('toggles the right copilot side panel from the editor toolbar', () => {
      const host = openEditor();
      const toggle = host.querySelector<HTMLButtonElement>('.copilot-toggle');
      const aside = host.querySelector<HTMLElement>('.copilot-panel');

      expect(toggle).not.toBeNull();
      expect(aside).not.toBeNull();
      expect(toggle!.getAttribute('aria-expanded')).toBe('false');
      expect(toggle!.getAttribute('aria-controls')).toBe('authoring-copilot');
      expect(aside!.hidden).toBe(true);
      expect(host.querySelector('[data-testid="copilot-panel"]')).toBeNull();

      toggle!.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.copilotOpen()).toBe(true);
      expect(toggle!.getAttribute('aria-expanded')).toBe('true');
      expect(aside!.hidden).toBe(false);
      expect(host.querySelector('[data-testid="copilot-panel"]')).not.toBeNull();
      expect(host.querySelector('[data-testid="copilot-activator"]')).toBeNull();

      toggle!.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.copilotOpen()).toBe(false);
      expect(aside!.hidden).toBe(true);
      expect(host.querySelector('.editor app-monaco-editor')).not.toBeNull();
    });

    it('resizes the copilot panel with the keyboard separator', () => {
      const host = openEditor();
      const page = fixture.componentInstance;
      const layout = host.querySelector<HTMLElement>('.editor-layout')!;
      Object.defineProperty(layout, 'clientWidth', { configurable: true, value: 1400 });
      page.copilotOpen.set(true);
      fixture.detectChanges();

      const separator = host.querySelector<HTMLElement>('.copilot-resizer')!;
      const maximum = page.copilotMaximumWidth(layout);
      const start = page.copilotWidth();

      separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
      expect(page.copilotWidth()).toBe(start + 16);

      separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
      expect(page.copilotWidth()).toBe(start);

      separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home' }));
      expect(page.copilotWidth()).toBe(page.copilotMinimumWidth());

      separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'End' }));
      fixture.detectChanges();
      expect(page.copilotWidth()).toBe(maximum);
      expect(separator.getAttribute('aria-valuenow')).toBe(String(maximum));
      expect(separator.getAttribute('aria-valuemin')).toBe(String(page.copilotMinimumWidth()));
    });

    it('resizes the copilot panel by dragging its separator', () => {
      const host = openEditor();
      const page = fixture.componentInstance;
      const layout = host.querySelector<HTMLElement>('.editor-layout')!;
      Object.defineProperty(layout, 'clientWidth', { configurable: true, value: 1400 });
      page.copilotOpen.set(true);
      fixture.detectChanges();

      let onMove: ((event: PointerEvent) => void) | undefined;
      let onUp: ((event: PointerEvent) => void) | undefined;
      const separator = {
        setPointerCapture: vi.fn(),
        addEventListener: vi.fn((type: string, handler: (event: PointerEvent) => void) => {
          if (type === 'pointermove') onMove = handler;
          if (type === 'pointerup') onUp = handler;
        }),
        removeEventListener: vi.fn(),
      };
      const start = page.copilotWidth();
      page.startCopilotResize(
        {
          button: 0,
          clientX: 700,
          pointerId: 7,
          preventDefault: vi.fn(),
          currentTarget: separator,
        } as unknown as PointerEvent,
        layout,
      );

      expect(separator.setPointerCapture).toHaveBeenCalledWith(7);
      expect(onMove).toBeDefined();
      onMove!({ clientX: 660 } as PointerEvent);
      expect(page.copilotWidth()).toBe(start + 40);

      expect(onUp).toBeDefined();
      onUp!({} as PointerEvent);
      expect(separator.removeEventListener).toHaveBeenCalledWith('pointermove', onMove);
    });

    it('returns focus to the trigger when the open panel closes while focused', () => {
      memberships.getMembership.mockReturnValue(
        of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
      );
      coursesApi.getCohortById.mockReturnValue(
        of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }], {
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-1',
      });
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const toggle = host.querySelector<HTMLButtonElement>('.copilot-toggle')!;
      toggle.click();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      const instruction = host.querySelector<HTMLTextAreaElement>(
        'app-practical-authoring-panel textarea',
      );
      expect(instruction).not.toBeNull();
      instruction!.focus();
      expect(document.activeElement).toBe(instruction);

      fixture.componentInstance.toggleCopilotPanel();
      fixture.detectChanges();
      TestBed.tick();

      expect(fixture.componentInstance.copilotOpen()).toBe(false);
      expect(document.activeElement).toBe(toggle);
    });

    it('clamps the explorer when the copilot opens so Monaco keeps working space', () => {
      const host = openEditor();
      const page = fixture.componentInstance;
      const layout = host.querySelector<HTMLElement>('.editor-layout')!;
      Object.defineProperty(layout, 'clientWidth', { configurable: true, value: 1000 });
      page.explorerWidth.set(560);

      page.toggleCopilotPanel();
      fixture.detectChanges();

      expect(page.copilotOpen()).toBe(true);
      expect(page.explorerWidth()).toBeLessThan(560);
      expect(page.explorerWidth()).toBeLessThanOrEqual(page.explorerMaximumWidth(layout));
    });
  });

  it('renders a fetch error with a retry action, in the callout alone', () => {
    api.templateFiles.error = (): unknown => new Error('unavailable');
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    TestBed.tick();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'No se pudieron cargar los archivos',
    );
    expect(toast.error).not.toHaveBeenCalled();
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('generic-callout button')
      ?.click();
    expect(api.reload).toHaveBeenCalled();
  });

  it('redirects to setup when the practical challenge has not been materialized', () => {
    api.challenge.error = (): unknown =>
      new ApiError(
        {
          type: '/problems/challenge-not-found',
          title: 'Challenge not found',
          status: 404,
          detail: 'The challenge has not been prepared.',
          instance: '/practical-challenge/challenges/challenge-1',
          requestId: 'request-1',
        },
        'challenge-not-found',
      );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/setup', 'challenge-1']);
    fixture.detectChanges();
    expect(toast.info).toHaveBeenCalledTimes(1);
    expect(toast.info).toHaveBeenCalledWith(
      'Primero debés completar la configuración del desafío.',
    );
  });

  it('does not redirect to setup when loading the practical challenge fails for another reason', () => {
    api.challenge.error = (): unknown => ({ status: 500 });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(navigate).not.toHaveBeenCalled();
    expect(toast.info).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).not.toBeNull();
  });

  it('sends an inline challenge to its answer key editor on the setup page', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    api.challenge.hasValue = (): boolean => true;
    api.challenge.value = (): unknown => ({ ...challenge, type: 'BUG_HUNTING' });
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/setup', 'challenge-1'], {
      replaceUrl: true,
    });
  });

  it('preserves the course context when redirecting an inline challenge', () => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
      }),
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    api.challenge.hasValue = (): boolean => true;
    api.challenge.value = (): unknown => ({ ...challenge, type: 'BUG_HUNTING' });
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/setup', 'challenge-1'], {
      replaceUrl: true,
      queryParams: {
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
      },
    });
  });

  it('keeps a workspace challenge in the editor', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'README.md', content: '# Suma' }]);

    expect(navigate).not.toHaveBeenCalled();
  });

  it('redirects to setup with the authoring context so it is not lost', () => {
    api.challenge.error = (): unknown =>
      new ApiError(
        {
          type: '/problems/challenge-not-found',
          title: 'Challenge not found',
          status: 404,
          detail: 'The challenge has not been prepared.',
          instance: '/practical-challenge/challenges/challenge-1',
          requestId: 'request-1',
        },
        'challenge-not-found',
      );
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
      }),
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/challenges/practical/setup', 'challenge-1'], {
      queryParams: {
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
      },
    });
  });

  it('keeps the discard action in the editor even when the entry carried a return URL', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    params.next(convertToParamMap({ returnUrl: RETURN_URL }));
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    fixture.componentInstance.editContent('class Main { int x; }');
    fixture.componentInstance.cancelChanges();

    expect(navigate).not.toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
    expect(fixture.componentInstance.draftFiles()).toEqual([
      { path: 'Main.java', content: 'class Main {}' },
    ]);
  });

  it('exits a clean standalone editor to the courses without a back link', async () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    await fixture.whenStable();
    const host = fixture.nativeElement as HTMLElement;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const exit = host.querySelector<HTMLButtonElement>(
      '[data-testid="exit-without-saving"] button',
    )!;

    expect(host.querySelector('.challenge-heading a')).toBeNull();
    expect(exit.disabled).toBe(false);
    expect(exit.textContent?.trim()).toBe('Volver al curso');
    expect(fixture.componentInstance.exitHint()).toContain('vuelve al curso');

    exit.click();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledWith(['/courses'], {
      state: undefined,
    });
  });

  it('exits a clean editor opened from a node back to it, with the node hand-back state', async () => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
        nodeUnitId: 'unit-7',
      }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    await fixture.whenStable();
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    const exitButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[data-testid="exit-without-saving"]',
    )!;
    expect(exitButton.textContent?.trim()).toBe('Volver al nodo');
    expect(fixture.componentInstance.exitHint()).toBe(
      'Cierra la edición y vuelve al nodo del roadmap. Si hay cambios sin guardar, te pregunta antes.',
    );
    exitButton.click();
    fixture.detectChanges();

    expect(navigateByUrl).toHaveBeenCalledTimes(1);
    const [target, extras] = navigateByUrl.mock.calls[0];
    expect(target.toString()).toBe(RETURN_URL + '?editedChallenge=challenge-1');
    expect(extras).toEqual({
      state: { createdChallengeForNode: { nodeUnitId: 'unit-7', challengeId: 'challenge-1' } },
    });
  });

  it('hands a saved practical challenge back with the saved-content flag', () => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
        nodeUnitId: 'unit-7',
      }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    fixture.componentInstance.editContent('class Main { int saved; }');

    saveWithPrompt();
    fixture.detectChanges();

    expect(isPracticalContentSaved('challenge-1')).toBe(true);
    expect(fixture.componentInstance.backState()).toEqual({
      createdChallengeForNode: {
        nodeUnitId: 'unit-7',
        challengeId: 'challenge-1',
        contentSaved: true,
      },
    });
  });

  it('does not hand the challenge back as saved when the save fails', () => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
        nodeUnitId: 'unit-7',
      }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    fixture.componentInstance.editContent('class Main { int changed; }');
    api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('down')));

    saveWithPrompt();
    fixture.detectChanges();

    expect(isPracticalContentSaved('challenge-1')).toBe(false);
    expect(fixture.componentInstance.backState()).toEqual({
      createdChallengeForNode: { nodeUnitId: 'unit-7', challengeId: 'challenge-1' },
    });
  });

  it('exits to the node with the saved-content flag after a successful save', async () => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
        nodeUnitId: 'unit-7',
      }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    fixture.componentInstance.editContent('class Main { int saved; }');
    saveWithPrompt();
    fixture.detectChanges();
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

    const exitButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[data-testid="exit-without-saving"]',
    )!;
    exitButton.click();
    await fixture.whenStable();

    expect(navigateByUrl).toHaveBeenCalledTimes(1);
    const [target, extras] = navigateByUrl.mock.calls[0];
    expect(target.toString()).toBe(RETURN_URL + '?editedChallenge=challenge-1');
    expect(extras).toEqual({
      state: {
        createdChallengeForNode: {
          nodeUnitId: 'unit-7',
          challengeId: 'challenge-1',
          contentSaved: true,
        },
      },
    });
  });

  it('keeps the node hand-back saved when this tab already marked the challenge', () => {
    markPracticalContentSaved('challenge-1');
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        sectionId: SECTION_ID,
        returnUrl: RETURN_URL,
        nodeUnitId: 'unit-7',
      }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);

    expect(fixture.componentInstance.backState()).toEqual({
      createdChallengeForNode: {
        nodeUnitId: 'unit-7',
        challengeId: 'challenge-1',
        contentSaved: true,
      },
    });
  });

  it('selects the provided Main.java path or the first sorted file without changing its identity', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    const files = [
      { path: 'z-last.txt', content: 'z' },
      { path: 'src/test/java/ar/edu/utn/visible/Visible.java', content: 'visible' },
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'main' },
      { path: 'tests/src/test/java/ar/edu/utn/hidden/Hidden.java', content: 'hidden' },
    ];
    render(files);
    expect(fixture.componentInstance.selectedPath()).toBe('src/main/java/ar/edu/utn/Main.java');
    expect(
      fixture.componentInstance.treeFiles().map((file: WorkspaceFileDto) => file.path),
    ).toEqual(files.map(file => file.path).sort());
    expect(fixture.componentInstance.publicFiles()[0].path).toBe(
      'src/test/java/ar/edu/utn/visible/Visible.java',
    );
    expect(fixture.componentInstance.privateFiles()[0].path).toBe(
      'tests/src/test/java/ar/edu/utn/hidden/Hidden.java',
    );
    expect(fixture.componentInstance.publicFiles()[0].path).toBe(files[1].path);

    expect(fixture.componentInstance.projectFiles().map(file => file.path)).toContain('z-last.txt');
  });

  it('keeps file drafts independent, cancel restores baseline, and save submits the current working copy', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    const files = [
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'main' },
      { path: 'tests/src/test/java/ar/edu/utn/hidden/Secret.java', content: 'secret' },
    ];
    render(files);
    fixture.componentInstance.editContent('edited main');
    fixture.componentInstance.selectFile(files[1].path);
    fixture.componentInstance.editContent('edited secret');
    expect(fixture.componentInstance.draftFiles().map(file => file.content)).toEqual([
      'edited main',
      'edited secret',
    ]);
    fixture.componentInstance.cancelChanges();
    expect(fixture.componentInstance.draftFiles()).toEqual(files);
    fixture.componentInstance.selectFile(files[0].path);
    fixture.componentInstance.editContent('saved main');
    saveWithPrompt();
    expectSynced(
      [
        { path: files[0].path, content: 'saved main' },
        { path: files[1].path, content: 'secret' },
      ],
      [],
    );
  });

  describe('save asked by the execution tab', () => {
    it('saves the whole draft, as the header does in every tab', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');

      fixture.componentInstance.saveHeader();
      fixture.componentInstance.commitMessage.set('fix: execution');
      fixture.componentInstance.confirmSave();
      fixture.detectChanges();

      expectSynced(
        [{ path: 'Main.java', content: 'class Main { int answer = 42; }' }],
        [],
        'fix: execution',
      );
    });

    it('announces the failure when the sync fails', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('unavailable')));
      fixture.componentInstance.editContent('class Main { int answer = 42; }');

      fixture.componentInstance.saveHeader();
      fixture.componentInstance.commitMessage.set('fix: execution');
      fixture.componentInstance.confirmSave();
      fixture.detectChanges();

      expect(fixture.componentInstance.saveError()).toBeTruthy();
    });

    it('translates the failure announcement again when the language changes', () => {
      const i18n = TestBed.inject(I18nPort);
      const spanish = i18n.t.bind(i18n);
      const english = englishI18n();
      vi.spyOn(i18n, 't').mockImplementation((key, params) =>
        i18n.lang() === 'en' ? english.t(key, params) : spanish(key, params),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('unavailable')));
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      fixture.componentInstance.saveHeader();
      fixture.componentInstance.commitMessage.set('fix: execution');
      fixture.componentInstance.confirmSave();
      fixture.detectChanges();
      const spanishText = fixture.componentInstance.saveMessage();
      expect(spanishText).not.toBe('');

      void i18n.setLang('en');

      expect(fixture.componentInstance.saveMessage()).toBe(
        english.t('practicalAuthoringV2.saveError'),
      );
      expect(fixture.componentInstance.saveMessage()).not.toBe(spanishText);
    });

    it('sends nothing when there is nothing it can save', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);

      fixture.componentInstance.saveHeader();

      expect(api.syncTemplate).not.toHaveBeenCalled();
    });
  });

  describe('a save opened from Contenido', () => {
    const RESUME_URL = '/courses/12/roadmap/challenges/new?unitId=unit-7&resume=content';
    const openFromContent = (returnUrl = RETURN_URL): void => {
      params.next(
        convertToParamMap({
          origin: 'course',
          courseCohortId: COHORT_ID,
          sectionId: SECTION_ID,
          returnUrl,
          nodeUnitId: 'unit-7',
          returnTo: 'content',
        }),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
    };
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const button = (testId: string): HTMLButtonElement | null =>
      host().querySelector<HTMLButtonElement>(`[data-testid="${testId}"]`);

    it('goes back to «Contenido» without saving, so the wizard is never a dead end (#2736)', async () => {
      openFromContent();
      await fixture.whenStable();
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);

      const exit = button('exit-without-saving');
      expect(fixture.componentInstance.opensFromContent()).toBe(true);
      expect(exit?.textContent?.trim()).toBe('Volver a «Contenido»');
      exit?.click();
      fixture.detectChanges();

      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      expect(navigateByUrl.mock.calls[0][0].toString()).toBe(
        RETURN_URL + '?editedChallenge=challenge-1',
      );
    });

    it('asks whether to stay or leave once the commit lands', () => {
      openFromContent();
      fixture.componentInstance.editContent('class Main { int answer = 42; }');

      saveWithPrompt();
      fixture.detectChanges();

      // The commit landed: nothing is dirty, so leaving needs no confirmation; the dialog asks.
      expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
      expect(fixture.componentInstance.postCommitOpen()).toBe(true);
      expect(button('after-commit-stay')).not.toBeNull();
      expect(button('after-commit-leave')).not.toBeNull();
    });

    it('keeps editing, with the editor exactly as it was, when staying', () => {
      const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
      openFromContent();
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();

      button('after-commit-stay')?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.postCommitOpen()).toBe(false);
      expect(navigateByUrl).not.toHaveBeenCalled();
      expect(fixture.componentInstance.draftFiles()).toEqual([
        { path: 'Main.java', content: 'class Main { int answer = 42; }' },
      ]);
    });

    it('closes the dialog on Escape, as staying does', () => {
      openFromContent();
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();

      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();

      expect(fixture.componentInstance.postCommitOpen()).toBe(false);
    });

    it('leaves to Contenido, the destination the removed button had, when leaving', () => {
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);
      openFromContent();
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();

      button('after-commit-leave')?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.postCommitOpen()).toBe(false);
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      expect(navigateByUrl.mock.calls[0][0].toString()).toBe(
        `${RETURN_URL}?editedChallenge=challenge-1`,
      );
    });

    it('keeps contentSaved true when discarding unsaved file edits after a prior save', async () => {
      openFromContent(RESUME_URL);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();
      expect(isPracticalContentSaved('challenge-1')).toBe(true);

      button('after-commit-stay')?.click();
      fixture.detectChanges();
      fixture.componentInstance.editContent('class Main { int discarded = 99; }');
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();
      expect(fixture.componentInstance.discardTarget()).toBe('files');
      fixture.componentInstance.confirmDiscard();
      await fixture.whenStable();

      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      const [target, extras] = navigateByUrl.mock.calls[0];
      expect(target.toString()).toBe(`${RESUME_URL}&editedChallenge=challenge-1`);
      expect(extras).toEqual({
        state: {
          createdChallengeForNode: {
            nodeUnitId: 'unit-7',
            challengeId: 'challenge-1',
            contentSaved: true,
          },
        },
      });
      expect(handsBackSavedContent(extras?.state, 'challenge-1')).toBe(true);
    });

    it('keeps contentSaved true when discarding unsaved rubric edits after a prior save', async () => {
      coursesApi.getCohortById.mockReturnValue(of({ id: COHORT_ID, aiEnabled: false }));
      rubricApi.document.hasValue = (): boolean => true;
      rubricApi.document.value = (): unknown => TEST_DOCUMENT;
      rubricApi.catalog.hasValue = (): boolean => true;
      rubricApi.catalog.value = (): unknown => TEST_CATALOG;
      rubricApi.presets.hasValue = (): boolean => true;
      rubricApi.presets.value = (): unknown => ({ language: 'JAVA', presets: [TEST_PRESET] });
      rubricApi.current.hasValue = (): boolean => true;
      rubricApi.current.value = (): unknown => ({ language: 'JAVA' });
      try {
        openFromContent(RESUME_URL);
        fixture.componentInstance.editContent('class Main { int answer = 42; }');
        saveWithPrompt();
        fixture.detectChanges();
        expect(isPracticalContentSaved('challenge-1')).toBe(true);

        button('after-commit-stay')?.click();
        fixture.componentInstance.selectTab('rubric');
        fixture.detectChanges();
        const rubricEditor = fixture.debugElement.query(By.directive(RubricEditorComponent))
          .componentInstance as RubricEditorComponent;
        rubricEditor.changeArea('performance', 50);
        rubricEditor.changeArea('style', 40);
        fixture.detectChanges();
        const navigateByUrl = vi
          .spyOn(TestBed.inject(Router), 'navigateByUrl')
          .mockResolvedValue(true);

        fixture.componentInstance.cancelHeader();
        fixture.detectChanges();
        expect(fixture.componentInstance.discardTarget()).toBe('rubric');
        fixture.componentInstance.confirmDiscard();
        await fixture.whenStable();

        expect(navigateByUrl).toHaveBeenCalledTimes(1);
        const [target, extras] = navigateByUrl.mock.calls[0];
        expect(target.toString()).toBe(`${RESUME_URL}&editedChallenge=challenge-1`);
        expect(extras).toEqual({
          state: {
            createdChallengeForNode: {
              nodeUnitId: 'unit-7',
              challengeId: 'challenge-1',
              contentSaved: true,
            },
          },
        });
        expect(handsBackSavedContent(extras?.state, 'challenge-1')).toBe(true);
      } finally {
        rubricApi.document.hasValue = (): boolean => false;
        rubricApi.document.value = (): unknown => undefined;
        rubricApi.catalog.hasValue = (): boolean => false;
        rubricApi.catalog.value = (): unknown => undefined;
        rubricApi.current.hasValue = (): boolean => false;
        rubricApi.current.value = (): unknown => undefined;
        rubricApi.presets.hasValue = (): boolean => false;
        rubricApi.presets.value = (): unknown => undefined;
      }
    });

    it('hands back as not saved when discarding unsaved edits with no prior save', async () => {
      openFromContent(RESUME_URL);
      fixture.componentInstance.editContent('class Main { int discarded = 99; }');
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();
      expect(fixture.componentInstance.discardTarget()).toBe('files');
      fixture.componentInstance.confirmDiscard();
      await fixture.whenStable();

      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      const [target, extras] = navigateByUrl.mock.calls[0];
      expect(target.toString()).toBe(`${RESUME_URL}&editedChallenge=challenge-1`);
      expect(extras).toEqual({
        state: { createdChallengeForNode: { nodeUnitId: 'unit-7', challengeId: 'challenge-1' } },
      });
      expect(handsBackSavedContent(extras?.state, 'challenge-1')).toBe(false);
    });

    it('still hands back contentSaved when leaving to returnUrl after saving', async () => {
      openFromContent(RESUME_URL);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);

      button('after-commit-leave')?.click();
      await fixture.whenStable();

      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      const [target, extras] = navigateByUrl.mock.calls[0];
      expect(target.toString()).toBe(`${RESUME_URL}&editedChallenge=challenge-1`);
      expect(extras).toEqual({
        state: {
          createdChallengeForNode: {
            nodeUnitId: 'unit-7',
            challengeId: 'challenge-1',
            contentSaved: true,
          },
        },
      });
      expect(handsBackSavedContent(extras?.state, 'challenge-1')).toBe(true);
    });

    it('still hands back contentSaved when exiting from the header cleanly after staying', async () => {
      openFromContent(RESUME_URL);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();
      button('after-commit-stay')?.click();
      fixture.detectChanges();
      const navigateByUrl = vi
        .spyOn(TestBed.inject(Router), 'navigateByUrl')
        .mockResolvedValue(true);

      button('exit-without-saving')?.click();
      await fixture.whenStable();

      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      const [target, extras] = navigateByUrl.mock.calls[0];
      expect(target.toString()).toBe(`${RESUME_URL}&editedChallenge=challenge-1`);
      expect(extras).toEqual({
        state: {
          createdChallengeForNode: {
            nodeUnitId: 'unit-7',
            challengeId: 'challenge-1',
            contentSaved: true,
          },
        },
      });
      expect(handsBackSavedContent(extras?.state, 'challenge-1')).toBe(true);
    });

    it('shows no dialog when the commit fails, only the error as before', () => {
      api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('down')));
      openFromContent();
      fixture.componentInstance.editContent('class Main { int answer = 42; }');

      saveWithPrompt();
      fixture.detectChanges();

      expect(fixture.componentInstance.postCommitOpen()).toBe(false);
      expect(button('after-commit-leave')).toBeNull();
      expect(fixture.componentInstance.saveError()).toBeTruthy();
    });

    const otherEntries: readonly (readonly [string, Record<string, string>])[] = [
      [
        'the course',
        {
          origin: 'course',
          courseCohortId: COHORT_ID,
          sectionId: SECTION_ID,
          returnUrl: RETURN_URL,
        },
      ],
      ['the catalog', {}],
    ];
    for (const [entry, query] of otherEntries) {
      it(`shows no dialog after a commit when the editor opened from ${entry}`, () => {
        params.next(convertToParamMap(query));
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        fixture.componentInstance.editContent('class Main { int answer = 42; }');

        saveWithPrompt();
        fixture.detectChanges();

        // The header exit is still there, so the commit lands without asking where to go.
        expect(fixture.componentInstance.opensFromContent()).toBe(false);
        expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
        expect(fixture.componentInstance.postCommitOpen()).toBe(false);
        expect(button('after-commit-leave')).toBeNull();
      });
    }
  });

  describe('publishing the new revision when the editor is left', () => {
    const openStandalone = (): void => {
      params.next(convertToParamMap({ origin: 'course', returnUrl: RETURN_URL }));
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
    };
    const openFromWizard = (): void => {
      params.next(
        convertToParamMap({ origin: 'course', returnUrl: RETURN_URL, returnTo: 'content' }),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
    };
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    let freezePublication: MockInstance<ChallengesService['freezePublication']>;
    let getChallenge: MockInstance<ChallengesService['getChallenge']>;
    let navigateByUrl: MockInstance<Router['navigateByUrl']>;

    const commit = (): void => {
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();
    };

    beforeEach(() => {
      const catalog = TestBed.inject(ChallengesService);
      freezePublication = vi.spyOn(catalog, 'freezePublication').mockReturnValue(of(undefined));
      getChallenge = vi
        .spyOn(catalog, 'getChallenge')
        .mockReturnValue(of({ type: 'PRACTICAL', status: 'PUBLISHED' } as ChallengeCatalog));
      navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    });

    it('freezes once, shows the dialog and leaves only when it ends, after a commit', () => {
      openStandalone();
      commit();

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();

      expect(freezePublication).toHaveBeenCalledTimes(1);
      expect(freezePublication).toHaveBeenCalledWith('challenge-1');
      expect(host().querySelector('tpi-revision-publication')).not.toBeNull();
      expect(navigateByUrl).not.toHaveBeenCalled();

      (
        fixture.debugElement.query(By.directive(RevisionPublicationComponent))
          .componentInstance as RevisionPublicationComponent
      ).finished.emit();
      fixture.detectChanges();

      expect(navigateByUrl).toHaveBeenCalledTimes(1);
      expect(host().querySelector('tpi-revision-publication')).toBeNull();
    });

    it('does not freeze twice for the same edit flow', () => {
      openStandalone();
      commit();
      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();

      expect(fixture.componentInstance.canLeave('/elsewhere')).toBe(true);
      expect(freezePublication).toHaveBeenCalledTimes(1);
    });

    it('does not freeze when nothing was committed in the session', () => {
      openStandalone();

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();

      expect(getChallenge).not.toHaveBeenCalled();
      expect(freezePublication).not.toHaveBeenCalled();
      expect(host().querySelector('tpi-revision-publication')).toBeNull();
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('does not freeze when it was opened from the wizard, which freezes with its final save', () => {
      openFromWizard();
      commit();
      fixture.componentInstance.leaveAfterCommit();
      fixture.detectChanges();

      expect(freezePublication).not.toHaveBeenCalled();
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('freezes by itself when the wizard editor is left without the hand-back (browser back)', () => {
      openFromWizard();
      commit();

      expect(fixture.componentInstance.canLeave(RETURN_URL)).toBe(false);
      fixture.detectChanges();

      expect(freezePublication).toHaveBeenCalledTimes(1);
      expect(host().querySelector('tpi-revision-publication')).not.toBeNull();
      // Asked once: the same flow does not freeze again.
      expect(fixture.componentInstance.canLeave(RETURN_URL)).toBe(true);
      expect(freezePublication).toHaveBeenCalledTimes(1);
    });

    it('forgets the commit of the last challenge when the page is reused for another one', () => {
      openStandalone();
      commit();

      fixture.componentRef.setInput('challengeId', 'challenge-variant');
      fixture.detectChanges();

      expect(fixture.componentInstance.canLeave('/elsewhere')).toBe(true);
      expect(freezePublication).not.toHaveBeenCalled();
      expect(host().querySelector('tpi-revision-publication')).toBeNull();
    });

    it('freezes the revision of the base when the page leaves it for a variant', () => {
      openStandalone();
      commit();

      // The router asks the guard before the reused page gets the new param.
      expect(
        fixture.componentInstance.canLeave('/challenges/practical/edit/challenge-variant'),
      ).toBe(false);
      fixture.detectChanges();

      expect(freezePublication).toHaveBeenCalledWith('challenge-1');
    });

    it('does not freeze a challenge that is not published', () => {
      getChallenge.mockReturnValue(of({ type: 'PRACTICAL', status: 'DRAFT' } as ChallengeCatalog));
      openStandalone();
      commit();

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();

      expect(freezePublication).not.toHaveBeenCalled();
      expect(navigateByUrl).toHaveBeenCalledTimes(1);
    });

    it('keeps the editor and offers to try again when the freeze fails', () => {
      freezePublication.mockReturnValueOnce(throwError(() => new Error('boom')));
      openStandalone();
      commit();

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();

      expect(host().textContent).toContain('la versión nueva no se pudo publicar');
      expect(host().textContent).toContain('Reintentar');
      expect(navigateByUrl).not.toHaveBeenCalled();
    });
  });

  describe('commit message before a file save', () => {
    const popoverPanel = (): HTMLElement | null =>
      document.body
        .querySelector<HTMLElement>('.save-prompt')
        ?.closest<HTMLElement>('generic-modal') ?? null;
    const commitField = (): HTMLTextAreaElement | null =>
      popoverPanel()?.querySelector<HTMLTextAreaElement>('generic-textarea textarea') ?? null;
    const popoverButton = (label: string): HTMLButtonElement | undefined =>
      Array.from(popoverPanel()?.querySelectorAll<HTMLButtonElement>('button') ?? []).find(
        button => button.textContent?.trim() === label,
      );
    const saveTrigger = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '.action-group-save button.save-button',
      );
    const openSavePopover = async (): Promise<void> => {
      fixture.detectChanges();
      saveTrigger()?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    };
    const typeMessage = (message: string): void => {
      const field = commitField();
      if (!field) throw new Error('Expected the commit message field');
      field.value = message;
      field.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    };
    const pressPopoverButton = (label: string): void => {
      const button = popoverButton(label);
      if (!button) throw new Error(`Expected the ${label} button`);
      button.click();
      fixture.detectChanges();
    };
    const renderedDraft = (): string => fixture.componentInstance.draftFiles()[0]?.content ?? '';

    it('opens from Guardar cambios and sends nothing until Enviar', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');

      await openSavePopover();

      expect(popoverPanel()).not.toBeNull();
      expect(commitField()).not.toBeNull();
      expect(popoverPanel()?.textContent).toContain('Mensaje del commit');
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('rejects a blank message, marks the field and keeps the draft', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      await openSavePopover();

      typeMessage('   ');
      pressPopoverButton('Enviar');

      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(commitField()?.getAttribute('aria-invalid')).toBe('true');
      expect(popoverPanel()?.textContent).toContain('obligatorio');
      expect(document.activeElement).toBe(commitField());
      expect(renderedDraft()).toBe('class Main { int answer = 42; }');
    });

    it('sends the raw message and the operation snapshot, not later draft edits', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const pending = new Subject<{ commitSha: string; branch: string; timestamp: string }>();
      api.syncTemplate.mockReturnValueOnce(pending);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      await openSavePopover();

      typeMessage('  fix: keep spacing  ');
      pressPopoverButton('Enviar');

      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      const [files, deleted, message] = api.syncTemplate.mock.calls[0] as [
        { path: string; content: string }[],
        string[],
        string,
      ];
      expect(message).toBe('  fix: keep spacing  ');
      expect(files).toEqual([{ path: 'Main.java', content: 'class Main { int answer = 42; }' }]);
      expect(files[0]).not.toBe(fixture.componentInstance.draftFiles()[0]);
      expect(deleted).toEqual([]);

      fixture.componentInstance.editContent('class Main { int later = 7; }');
      expect(files[0].content).toBe('class Main { int answer = 42; }');

      pending.next({ commitSha: 'sha-1', branch: 'main', timestamp: '' });
      pending.complete();
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingChanges()).toBe(1);
      expect(fixture.componentInstance.draftFiles()[0].content).toBe(
        'class Main { int later = 7; }',
      );
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('sends nothing on Cancelar and keeps the draft', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      await openSavePopover();

      typeMessage('fix: not sent');
      pressPopoverButton('Cancelar');

      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(renderedDraft()).toBe('class Main { int answer = 42; }');
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('keeps the typed message and draft after a failure and retries with that message', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('unavailable')));
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      await openSavePopover();

      typeMessage('fix: retry me');
      pressPopoverButton('Enviar');

      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate.mock.calls[0][2]).toBe('fix: retry me');
      expect(fixture.componentInstance.saveError()).toBeTruthy();
      expect(renderedDraft()).toBe('class Main { int answer = 42; }');

      if (!popoverPanel()) await openSavePopover();
      expect(commitField()?.value).toBe('fix: retry me');
      pressPopoverButton('Enviar');

      expect(api.syncTemplate).toHaveBeenCalledTimes(2);
      expect(api.syncTemplate.mock.calls[1][2]).toBe('fix: retry me');
    });

    it('requires the same message when the execution tab asks for a save', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');

      fixture.componentInstance.saveHeader();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(popoverPanel()).not.toBeNull();

      typeMessage('fix: execution');
      pressPopoverButton('Enviar');

      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate.mock.calls[0][2]).toBe('fix: execution');
    });

    it('asks for the commit message from the execution tab', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([
        { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
        { path: 'Main.java', content: 'class Main {}' },
      ]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }', 'Main.java');
      fixture.componentInstance.selectTab('execution');
      fixture.detectChanges();

      fixture.componentInstance.saveHeader();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(popoverPanel()).not.toBeNull();
      expect(commitField()).not.toBeNull();
      expect(fixture.componentInstance.activeTab()).toBe('execution');

      typeMessage('   ');
      pressPopoverButton('Enviar');

      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(commitField()?.getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(commitField());

      pressPopoverButton('Cancelar');

      expect(fixture.componentInstance.activeTab()).toBe('execution');
      expect(
        fixture.componentInstance.draftFiles().find(file => file.path === 'Main.java')?.content,
      ).toBe('class Main { int answer = 42; }');

      fixture.componentInstance.saveHeader();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      typeMessage('fix: execution tab');
      pressPopoverButton('Enviar');

      expectSynced(
        [
          { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
          { path: 'Main.java', content: 'class Main { int answer = 42; }' },
        ],
        [],
        'fix: execution tab',
      );
    });

    it('asks again for each secondary save instead of reusing a previous message', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      fixture.componentInstance.commitMessage.set('previous message');

      fixture.componentInstance.save();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(popoverPanel()).not.toBeNull();
    });

    it('offers the profile Git link and keeps the draft when the save is refused for Git', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.syncTemplate.mockReturnValueOnce(
        throwError(
          () =>
            new ChallengeAuthoringWriteError(422, 'Git not configured', {
              code: 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED',
              type: 'https://tpi.utn.frc/errors/professor-git-not-configured',
              title: 'Git not configured',
              detail: 'raw backend detail',
              retryAfter: undefined,
            }),
        ),
      );
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      saveWithPrompt();
      fixture.detectChanges();

      const link = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
        'generic-callout a[href="/profile"]',
      );
      expect(link).not.toBeNull();
      expect(link?.getAttribute('target')).toBe('_blank');
      expect(link?.getAttribute('rel')).toContain('noopener');
      expect(fixture.componentInstance.saveError()).toContain('GitHub');
      expect(fixture.componentInstance.draftFiles()[0].content).toBe(
        'class Main { int answer = 42; }',
      );
    });
  });

  it('shows save failures in a visible callout as well as the live status', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('unavailable')));

    fixture.componentInstance.editContent('class Main { int answer = 42; }');
    saveWithPrompt();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-callout')?.textContent).toContain(
      'No se pudieron guardar los cambios',
    );
    expect(host.querySelector('.sr-status')?.textContent).toContain(
      'No se pudieron guardar los cambios',
    );
  });

  describe('run of the tests against the original code (bug fixing)', () => {
    const renderBugFixing = (files = [{ path: 'Main.java', content: 'class Main {}' }]): void => {
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, type: 'BUG_FIXING' });
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => files;
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();
    };
    const COMPLETE_DRAFT = [
      { path: 'src/main/java/com/acme/tests/Main.java', content: 'class Main {}' },
      {
        path: 'src/test/java/ar/edu/utn/visible/VisibleTest.java',
        content: 'class VisibleTest {}',
      },
      {
        path: 'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
        content: 'class HiddenTest {}',
      },
      { path: 'tests/grading.yml', content: 'version: 1' },
    ];
    const runOf = (run: Record<string, unknown>): Record<string, unknown> => ({
      baselineId: 'run-1',
      failingTests: [],
      passingTests: [],
      reason: null,
      ...run,
    });
    const givenRun = (run: Record<string, unknown>): void => {
      api.bugFixBaseline.hasValue = (): boolean => true;
      api.bugFixBaseline.value = (): unknown => runOf(run);
    };
    /** A run the test can change, so the page sees it move from one state to the next. */
    const givenChangingRun = (
      run: Record<string, unknown>,
    ): ((next: Record<string, unknown>) => void) => {
      const current = signal<Record<string, unknown>>(runOf(run));
      api.bugFixBaseline.hasValue = (): boolean => true;
      api.bugFixBaseline.value = (): unknown => current();
      return next => {
        current.set(runOf(next));
        fixture.detectChanges();
      };
    };
    const currentPreview = signal<Record<string, unknown> | undefined>(undefined);
    beforeEach(() => {
      currentPreview.set(undefined);
      api.bugFixPreview.hasValue = (): boolean => currentPreview() !== undefined;
      api.bugFixPreview.value = (): unknown => currentPreview();
    });
    const givenPreview = (preview: Record<string, unknown>): void => {
      currentPreview.set({
        previewId: 'preview-1',
        testSource: 'draft',
        failingTests: [],
        passingTests: [],
        reason: null,
        ...preview,
      });
    };
    const page = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const rerunButton = (): HTMLButtonElement | undefined =>
      page().querySelector<HTMLButtonElement>('button.rerun-baseline') ?? undefined;
    const text = (selector: string): string =>
      page().querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

    for (const status of ['INVALID', 'FAILED', 'PENDING', 'READY']) {
      it(`starts a save independently of the previous optional preview (${status})`, () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        renderBugFixing(COMPLETE_DRAFT);
        givenPreview({ status });
        fixture.componentInstance.editContent('class Main { int changed; }');
        saveWithPrompt();
        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
        expect(api.rerunBugFixBaseline).not.toHaveBeenCalled();
      });
    }

    it('starts saving without requesting an optional draft preview first', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderBugFixing(COMPLETE_DRAFT);
      fixture.componentInstance.editContent('class Main { int changed; }');
      saveWithPrompt();
      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      expect(api.rerunBugFixBaseline).not.toHaveBeenCalled();
    });

    it('keeps edits and shows the new save failure even when the optional preview was ready', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderBugFixing(COMPLETE_DRAFT);
      givenPreview({ status: 'READY' });
      api.syncTemplate.mockReturnValueOnce(
        throwError(
          () =>
            new ChallengeAuthoringWriteError(409, 'Failed', {
              code: 'PRACTICAL_BUG_FIX_PREVIEW_FAILED',
              type: undefined,
              title: undefined,
              detail: undefined,
              retryAfter: undefined,
            }),
        ),
      );
      fixture.componentInstance.editContent('class Main { int changed; }');
      saveWithPrompt();
      fixture.detectChanges();
      expect(fixture.componentInstance.isDirty()).toBe(true);
      expect(fixture.componentInstance.saveError()).toContain('No se');
      expect(fixture.componentInstance.saveError()).toContain('compilaci');
      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      fixture.componentInstance.selectTab('execution');
      fixture.detectChanges();
      const alert = page().querySelector<HTMLElement>('generic-callout[role="alert"]');
      expect(alert?.textContent).toContain('No se guardó');
      expect(alert?.closest('.tab-panel')).toBeNull();
    });

    for (const code of [
      'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED',
      'PRACTICAL_TEST_SOURCE_MISPLACED',
    ]) {
      it(`replaces preview and save feedback in both directions for ${code}`, () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        renderBugFixing(COMPLETE_DRAFT);
        const component = fixture.componentInstance;
        component.editContent('class Main { int changed; }');
        const failure = new ChallengeAuthoringWriteError(
          code === 'PRACTICAL_TEST_SOURCE_MISPLACED' ? 400 : 409,
          'Rejected',
          { code, type: undefined, title: undefined, detail: undefined, retryAfter: undefined },
        );
        const previewFailure = (): void => {
          if (code === 'PRACTICAL_TEST_SOURCE_MISPLACED') {
            api.rerunBugFixBaseline.mockReturnValueOnce(throwError(() => failure));
          }
          component.rerunBugFixBaseline();
          if (code !== 'PRACTICAL_TEST_SOURCE_MISPLACED') {
            givenPreview({ status: 'FAILED', errorCode: code });
          }
          fixture.detectChanges();
        };
        previewFailure();
        expect(page().querySelector('[data-testid="bug-fix-preview-error"]')).not.toBeNull();
        api.syncTemplate.mockReturnValueOnce(throwError(() => failure));

        saveWithPrompt();

        expect(component.saveError()).toBeTruthy();
        expect(page().querySelector('[data-testid="bug-fix-preview-error"]')).toBeNull();
        expect(page().querySelectorAll('generic-callout[role="alert"]').length).toBe(1);
        expect(component.isDirty()).toBe(true);

        previewFailure();

        expect(component.saveError()).toBe('');
        expect(component.saveMessage()).toBe('');
        expect(page().querySelector('[data-testid="bug-fix-preview-error"]')).not.toBeNull();
        expect(page().querySelectorAll('generic-callout[role="alert"]').length).toBe(1);
        expect(component.isDirty()).toBe(true);
      });
    }

    it('tells nothing and offers no new run for an algorithms challenge', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);

      expect(fixture.componentInstance.isBugFixing()).toBe(false);
      expect(rerunButton()).toBeUndefined();
      expect(toast.show).not.toHaveBeenCalled();
    });

    it('does not repeat the outcome of the saved run each time the page opens', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'READY', failingTests: ['CalcTest#divides'] });
      renderBugFixing();
      fixture.detectChanges();

      expect(toast.show).not.toHaveBeenCalled();
      expect(text('[data-testid="bug-fix-run-status"]')).toBe('Validación guardada: Válido');
      expect(
        page().querySelector('[data-testid="action-group-tests"] .rerun-baseline'),
      ).not.toBeNull();
      expect(page().querySelector('[data-testid="action-group-save"] .save-button')).not.toBeNull();
      expect(page().querySelector('[data-testid="action-group-status"] .status')).not.toBeNull();
    });

    it('tells in a toast, once, how a run seen pending ended', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const finish = givenChangingRun({ status: 'PENDING' });
      renderBugFixing();
      expect(toast.show).not.toHaveBeenCalled();

      finish({
        status: 'READY',
        failingTests: ['CalcTest#divides', 'CalcTest#averages', 'CalcTest#mins'],
        passingTests: ['CalcTest#adds'],
      });
      finish({
        status: 'READY',
        failingTests: ['CalcTest#divides', 'CalcTest#averages', 'CalcTest#mins'],
        passingTests: ['CalcTest#adds'],
      });

      expect(toast.show).toHaveBeenCalledTimes(1);
      expect(toast.show).toHaveBeenCalledWith(
        'success',
        'Los tests detectan el bug',
        '1 test/s pasan exitosamente (en verde) y 3 deben ser corregidos por el alumno (en rojo).',
        6000,
      );
    });

    it('warns when the run requested by a save finds no test that detects the bug', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const next = givenChangingRun({ status: 'READY', failingTests: ['CalcTest#divides'] });
      renderBugFixing();

      fixture.componentInstance.editContent('class Main { int fixed; }');

      saveWithPrompt();
      next({
        baselineId: 'run-2',
        templateCommitSha: 'sha-1',
        status: 'INVALID',
        passingTests: ['CalcTest#adds'],
      });

      const [kind, title, detail, timeout] = (toast.show.mock.lastCall ?? []) as unknown[];
      expect([kind, title, timeout]).toEqual(['warning', 'Ningún test detecta el bug', 6000]);
      expect(String(detail)).toContain('Los cambios se guardaron.');
      expect(String(detail)).toContain('Todos los tests pasan con el código original');
      expect(String(detail)).toContain('El desafío todavía no habilita intentos.');
    });

    it('tells nothing while the run is pending and reads it again until it ends', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        givenRun({ status: 'PENDING' });
        renderBugFixing();

        expect(toast.show).not.toHaveBeenCalled();
        expect(rerunButton()?.disabled).toBe(true);
        expect(text('[data-testid="bug-fix-run-status"]')).toBe(
          'Validación guardada: En ejecución',
        );
        vi.advanceTimersByTime(4000);
        expect(api.bugFixBaseline.reload).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('allows a complete draft preview before the first saved validation exists', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.bugFixBaseline.error = (): unknown => ({ status: 404 });
      renderBugFixing();

      expect(fixture.componentInstance.bugFixBaselineNotRun()).toBe(true);
      expect(fixture.componentInstance.bugFixBaselineLoadFailed()).toBe(false);
      expect(toast.show).not.toHaveBeenCalled();
      expect(rerunButton()?.disabled).toBe(false);
    });

    it('reports any other read failure in an error toast', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.bugFixBaseline.error = (): unknown => ({ status: 503 });
      renderBugFixing();

      expect(fixture.componentInstance.bugFixBaselineLoadFailed()).toBe(true);
      const [kind, title, , timeout] = (toast.show.mock.lastCall ?? []) as unknown[];
      expect([kind, title, timeout]).toEqual([
        'error',
        'No se pudo leer el estado del código original',
        8000,
      ]);
    });

    it('keeps the saved validation badge apart from a draft preview that passed', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'INVALID', passingTests: ['CalcTest#adds'] });
      givenPreview({ status: 'READY', failingTests: ['CalcTest#adds'] });
      renderBugFixing();

      expect(text('[data-testid="bug-fix-run-status"]')).toBe('Validación guardada: Inválido');
      expect(text('[data-testid="bug-fix-preview-status"]')).toBe('Borrador: Válido');
    });

    it('labels the preview as a draft test that does not open the attempts', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'READY' });
      renderBugFixing();

      expect(rerunButton()?.textContent?.trim()).toBe('Probar el borrador');
      expect(rerunButton()?.getAttribute('aria-describedby')).toBe('bug-fix-preview-hint');
      expect(text('#bug-fix-preview-hint')).toContain('No habilita los intentos');
      expect(page().querySelector('[data-testid="bug-fix-preview-status"]')).toBeNull();
    });

    it('tells, and shows in the badge, that the draft preview could not be read', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'READY' });
      api.bugFixPreview.error = (): unknown => ({ status: 503 });
      renderBugFixing();

      expect(text('[data-testid="bug-fix-preview-status"]')).toBe('Borrador: Estado no disponible');
      expect(toast.error.mock.lastCall?.[0]).toContain(
        'El servicio no pudo completar la solicitud',
      );
      expect(text('[data-testid="bug-fix-preview-error"]')).toContain('Conservamos tu borrador');
      expect(rerunButton()?.disabled).toBe(false);
    });

    it('bounds a pending draft preview and keeps its timeout visible until a new result', async () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        givenRun({ status: 'READY' });
        givenPreview({ status: 'PENDING' });
        renderBugFixing(COMPLETE_DRAFT);

        await vi.advanceTimersByTimeAsync(300_001);
        fixture.detectChanges();

        expect(fixture.componentInstance.bugFixPreviewPending()).toBe(false);
        expect(rerunButton()?.disabled).toBe(false);
        expect(text('[data-testid="bug-fix-preview-error"]')).toContain('tiempo de espera');
        expect(fixture.componentInstance.draftFiles().length).toBe(COMPLETE_DRAFT.length);

        givenPreview({ previewId: 'preview-2', status: 'READY' });
        fixture.detectChanges();
        expect(page().querySelector('[data-testid="bug-fix-preview-error"]')).toBeNull();
      } finally {
        vi.useRealTimers();
      }
    });

    it('shows stable compilation feedback persistently without exposing backend diagnostics', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'READY' });
      givenPreview({
        status: 'FAILED',
        errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_COMPILATION_FAILED',
        reason: 'internal compiler diagnostics',
      });
      renderBugFixing(COMPLETE_DRAFT);

      const message = text('[data-testid="bug-fix-preview-error"]');
      expect(message).toContain('no compilan');
      expect(message).not.toContain('internal compiler diagnostics');
      expect(fixture.componentInstance.draftFiles().length).toBe(COMPLETE_DRAFT.length);
    });

    it('lists the tests of the saved validation outside the editor', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({
        status: 'READY',
        failingTests: ['CalcTest#divides'],
        passingTests: ['CalcTest#adds'],
      });
      renderBugFixing();

      expect(text('[data-testid="bug-fix-tests-failing"]')).toBe('CalcTest#divides');
      expect(text('[data-testid="bug-fix-tests-passing"]')).toBe('CalcTest#adds');
      const host = fixture.nativeElement as HTMLElement;
      const editor = host.querySelector('.editor-layout')!;
      const tests = host.querySelector('[data-testid="bug-fix-tests"]')!;
      expect(editor.compareDocumentPosition(tests) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      expect(host.querySelector('[data-testid="preview-help"] generic-status-icon')).not.toBeNull();
      expect(host.querySelector('#bug-fix-preview-hint')?.classList.contains('preview-hint')).toBe(
        true,
      );
    });

    it('marks in the editor the tests of the open file, with a visible tag', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({
        status: 'READY',
        failingTests: ['ar.edu.utn.hidden.MainTest#maxOfNegativeValues'],
        passingTests: ['ar.edu.utn.hidden.MainTest#sumAddsEveryValue'],
      });
      const testPath = 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java';
      renderBugFixing([
        { path: 'Main.java', content: 'class Main {}' },
        {
          path: testPath,
          content: [
            'class MainTest {',
            '  @Test',
            '  void sumAddsEveryValue() {',
            '  }',
            '  @Test',
            '  void maxOfNegativeValues() {',
            '  }',
            '}',
          ].join('\n'),
        },
      ]);
      expect(fixture.componentInstance.bugFixTestMarks()).toEqual([]);

      fixture.componentInstance.selectedPath.set(testPath);

      expect(fixture.componentInstance.bugFixTestMarks()).toEqual([
        { from: 2, to: 4, label: '✓ Ya pasa con el código original', tone: 'success' },
        { from: 5, to: 7, label: '✗ Detecta el bug', tone: 'danger' },
      ]);
    });

    it('can retry the saved validation after a failed or expired run without saving edits', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'FAILED' });
      renderBugFixing();
      fixture.componentInstance.editContent('class Main { int unsaved; }');
      fixture.componentInstance.retryStoredBugFixBaseline();
      expect(api.retryStoredBugFixBaseline).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.isDirty()).toBe(true);
    });

    it('puts each help button right after the action it explains', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'FAILED' });
      renderBugFixing();
      const host = fixture.nativeElement as HTMLElement;
      const preview = host.querySelector('button.rerun-baseline')!;
      const previewHelp = host.querySelector('[data-testid="preview-help"]')!;
      const retryHelp = host.querySelector('[data-testid="retry-stored-help"]')!;

      expect(preview.nextElementSibling).toBe(previewHelp);
      expect(previewHelp.querySelector('button')?.getAttribute('aria-label')).toContain(
        'Probar el borrador corre los tests',
      );
      expect(retryHelp.previousElementSibling?.textContent?.trim()).toBe(
        'Reintentar validación guardada',
      );
      expect(retryHelp.querySelector('button')?.getAttribute('aria-label')).toContain(
        'Vuelve a correr la validación guardada',
      );
    });

    it('drops the answer of a saved-validation retry once the page is gone', () => {
      const answer = new Subject<{ status: string }>();
      api.retryStoredBugFixBaseline.mockReturnValueOnce(answer);
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'FAILED' });
      renderBugFixing();
      fixture.componentInstance.retryStoredBugFixBaseline();

      fixture.destroy();
      answer.error(new Error('down'));

      // No toast of this page shows up on the next screen.
      expect(toast.error).not.toHaveBeenCalled();
      expect(answer.observed).toBe(false);
    });

    it('clears the previous preview error while retrying the saved validation', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'FAILED' });
      renderBugFixing(COMPLETE_DRAFT);
      const component = fixture.componentInstance;
      api.rerunBugFixBaseline.mockReturnValueOnce(throwError(() => new Error('down')));
      component.rerunBugFixBaseline();
      expect(component.bugFixPreviewFeedback()?.key).toBe(
        'practicalAuthoringV2.bugFixBaseline.previewRequestFailed',
      );
      api.retryStoredBugFixBaseline.mockReturnValueOnce(NEVER);

      component.retryStoredBugFixBaseline();

      expect(component.bugFixPreviewFeedback()).toBeNull();
      expect(component.rerunningBaseline()).toBe(true);
    });

    it('reads the run again after each save', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderBugFixing();

      fixture.componentInstance.editContent('class Main { int fixed; }');

      saveWithPrompt();

      expect(api.bugFixBaseline.reload).toHaveBeenCalled();
    });

    it('waits for the saved commit even when the first refresh still returns an older run', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const next = givenChangingRun({ status: 'READY', templateCommitSha: 'sha-0' });
        renderBugFixing();
        fixture.componentInstance.editContent('class Main { int changed; }');

        saveWithPrompt();
        fixture.detectChanges();

        expect(text('[data-testid="bug-fix-run-status"]')).toContain('En ejecución');
        expect(fixture.componentInstance.bugFixTestMarks()).toEqual([]);
        const reloads = api.bugFixBaseline.reload.mock.calls.length;
        next({ status: 'READY', templateCommitSha: 'sha-0' });
        vi.advanceTimersByTime(BUG_FIX_BASELINE_POLL_MS);
        fixture.detectChanges();
        expect(api.bugFixBaseline.reload.mock.calls.length).toBeGreaterThan(reloads);
        expect(toast.show).not.toHaveBeenCalled();

        next({ baselineId: 'other-run', templateCommitSha: 'sha-0', status: 'READY' });
        expect(toast.show).not.toHaveBeenCalled();
        next({ baselineId: 'run-2', templateCommitSha: 'sha-1', status: 'INVALID' });
        expect(text('[data-testid="bug-fix-run-status"]')).toContain('Inválido');
        expect(toast.show).toHaveBeenCalledTimes(1);
        const finishedReloads = api.bugFixBaseline.reload.mock.calls.length;
        vi.advanceTimersByTime(BUG_FIX_BASELINE_POLL_MS * 2);
        expect(api.bugFixBaseline.reload.mock.calls.length).toBe(finishedReloads);
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('sends the complete draft, keeping production packages named tests', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderBugFixing(COMPLETE_DRAFT);

      fixture.componentInstance.rerunBugFixBaseline();

      expect(api.rerunBugFixBaseline).toHaveBeenCalledWith(COMPLETE_DRAFT);
    });

    it('expires an old saved run, stops polling, and allows retrying the saved validation', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const next = givenChangingRun({ status: 'READY', templateCommitSha: 'sha-0' });
        renderBugFixing();
        fixture.componentInstance.editContent('class Main { int changed; }');

        saveWithPrompt();
        fixture.detectChanges();

        vi.advanceTimersByTime(BUG_FIX_BASELINE_POLL_MS);
        fixture.detectChanges();
        api.syncTemplate.mockReturnValueOnce(
          of({ commitSha: 'sha-2', branch: 'main', timestamp: '' }),
        );
        fixture.componentInstance.editContent('class Main { int changedAgain; }');

        saveWithPrompt();
        fixture.detectChanges();
        vi.advanceTimersByTime(BUG_FIX_BASELINE_TIMEOUT_MS - BUG_FIX_BASELINE_POLL_MS);
        fixture.detectChanges();
        expect(fixture.componentInstance.bugFixBaselinePending()).toBe(true);
        vi.advanceTimersByTime(BUG_FIX_BASELINE_POLL_MS);
        fixture.detectChanges();
        expect(fixture.componentInstance.bugFixBaselinePending()).toBe(false);
        expect(text('[data-testid="bug-fix-run-status"]')).toContain('Estado no disponible');
        const retry = page().querySelector<HTMLButtonElement>(
          '.action-group-tests generic-button button',
        )!;
        expect(retry.textContent).toContain('Reintentar validación guardada');
        const reloads = api.bugFixBaseline.reload.mock.calls.length;
        vi.advanceTimersByTime(BUG_FIX_BASELINE_POLL_MS * 2);
        expect(api.bugFixBaseline.reload.mock.calls.length).toBe(reloads);

        retry.click();
        fixture.detectChanges();
        expect(api.retryStoredBugFixBaseline).toHaveBeenCalledTimes(1);
        expect(fixture.componentInstance.bugFixBaselinePending()).toBe(true);
        expect(text('[data-testid="bug-fix-run-status"]')).toContain('En ejecución');
        next({ baselineId: 'retried-run', templateCommitSha: 'sha-2', status: 'READY' });
        expect(fixture.componentInstance.bugFixBaselinePending()).toBe(false);
        expect(text('[data-testid="bug-fix-run-status"]')).toContain('Válido');
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('polls a missing run without reading its throwing value and stops at the deadline', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const failure = signal<unknown>({ status: 404 });
        api.bugFixBaseline.error = (): unknown => failure();
        api.bugFixBaseline.value = (): never => {
          throw new Error('Resource has no value');
        };
        api.bugFixBaseline.reload.mockImplementation(() => failure.set({ status: 404 }));
        renderBugFixing();
        fixture.componentInstance.editContent('class Main { int changed; }');
        expect(() => saveWithPrompt()).not.toThrow();
        fixture.detectChanges();

        for (let i = 0; i < 2; i++) {
          vi.advanceTimersByTime(BUG_FIX_BASELINE_POLL_MS);
          expect(() => fixture.detectChanges()).not.toThrow();
        }
        expect(api.bugFixBaseline.reload.mock.calls.length).toBeGreaterThan(2);
        vi.advanceTimersByTime(BUG_FIX_BASELINE_TIMEOUT_MS);
        fixture.detectChanges();
        expect(fixture.componentInstance.bugFixBaselinePending()).toBe(false);
        expect(fixture.componentInstance.bugFixBaselineNotRun()).toBe(false);
        expect(text('[data-testid="bug-fix-run-status"]')).toContain('Estado no disponible');
        expect(page().querySelector('.action-group-tests generic-button')).not.toBeNull();
      } finally {
        api.bugFixBaseline.reload.mockReset();
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('tests the draft from the header without the hidden tests', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'READY', failingTests: ['CalcTest#divides'] });
      renderBugFixing(COMPLETE_DRAFT);
      fixture.componentInstance.editContent('class Main { int changed; }');

      rerunButton()?.click();

      expect(api.rerunBugFixBaseline).toHaveBeenCalledTimes(1);
      const sent = api.rerunBugFixBaseline.mock.calls[0][0];
      expect(sent.map(file => file.path)).toEqual(COMPLETE_DRAFT.map(file => file.path));
      expect(sent.find(file => file.path === 'tests/grading.yml')?.content).toBe('version: 1');
      expect(fixture.componentInstance.rerunningBaseline()).toBe(false);
    });

    it('tells what to change instead of sending a draft the backend refuses', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenRun({ status: 'READY' });
      renderBugFixing([{ path: 'README.md', content: '# Calc' }]);

      fixture.componentInstance.rerunBugFixBaseline();

      expect(api.rerunBugFixBaseline).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalledWith(
        'El borrador necesita al menos un archivo .java de producción para probarlo.',
      );
    });

    it('tells the professor when a draft test could not be requested', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.rerunBugFixBaseline.mockReturnValueOnce(throwError(() => new Error('down')));
      renderBugFixing(COMPLETE_DRAFT);

      fixture.componentInstance.rerunBugFixBaseline();

      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo pedir la prueba del borrador. Volvé a intentar.',
      );
      expect(fixture.componentInstance.rerunningBaseline()).toBe(false);
    });

    it('lists private and visible results apart and marks them outdated after an edit', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.bugFixPreview.hasValue = (): boolean => true;
      api.bugFixPreview.value = (): unknown => ({
        previewId: 'preview-1',
        status: 'READY',
        testSource: 'draft',
        failingTests: ['HiddenTest#fails', 'VisibleTest#fails'],
        passingTests: ['HiddenTest#passes'],
        visibleTests: { failing: ['VisibleTest#fails'], passing: [] },
        privateTests: { failing: ['HiddenTest#fails'], passing: ['HiddenTest#passes'] },
        reason: null,
      });
      renderBugFixing(COMPLETE_DRAFT);
      fixture.componentInstance.rerunBugFixBaseline();
      fixture.detectChanges();

      expect(fixture.componentInstance.bugFixPreviewOutdated()).toBe(false);
      expect(text('[data-testid="bug-fix-preview-private-failing"]')).toContain('HiddenTest#fails');
      expect(text('[data-testid="bug-fix-preview-visible-failing"]')).toContain(
        'VisibleTest#fails',
      );
      expect(page().querySelector('[data-testid="bug-fix-preview-outdated"]')).toBeNull();

      fixture.componentInstance.editContent('class Main { int changed; }');
      fixture.detectChanges();

      expect(fixture.componentInstance.bugFixPreviewOutdated()).toBe(true);
      expect(text('[data-testid="bug-fix-preview-status"]')).toContain('Desactualizado');
      expect(page().querySelector('[data-testid="bug-fix-preview-outdated"]')).not.toBeNull();
    });

    it('does not announce an old successful snapshot after the editor changes during execution', () => {
      const result = signal<BugFixPreview>({
        previewId: 'preview-1',
        status: 'PENDING',
        failingTests: [],
        passingTests: [],
        reason: null,
        requestedAt: '',
        completedAt: null,
      });
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.bugFixPreview.hasValue = (): boolean => true;
      api.bugFixPreview.value = (): unknown => result();
      renderBugFixing(COMPLETE_DRAFT);
      fixture.componentInstance.rerunBugFixBaseline();
      fixture.detectChanges();
      fixture.componentInstance.editContent('class Main { int changed; }');
      fixture.detectChanges();
      toast.show.mockClear();

      result.set({ ...result(), status: 'READY', failingTests: ['HiddenTest#fails'] });
      fixture.detectChanges();

      expect(fixture.componentInstance.bugFixPreviewOutdated()).toBe(true);
      expect(toast.show).not.toHaveBeenCalled();
    });

    it('explains a rejected preview instead of suggesting an unchanged retry', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.rerunBugFixBaseline.mockReturnValueOnce(
        throwError(() => new ChallengeAuthoringWriteError(400, 'Invalid source paths')),
      );
      renderBugFixing(COMPLETE_DRAFT);

      fixture.componentInstance.rerunBugFixBaseline();

      expect(toast.error).toHaveBeenCalledWith(
        'El borrador fue rechazado. Revisá que tenga código, un test privado y tests/grading.yml, y las rutas y los límites de los archivos. No se guardó nada.',
      );
      expect(fixture.componentInstance.rerunningBaseline()).toBe(false);
    });

    it('explains invalid grading without saving or changing saved validation', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.rerunBugFixBaseline.mockReturnValueOnce(
        throwError(
          () =>
            new ChallengeAuthoringWriteError(400, 'Invalid grading', {
              code: 'PRACTICAL_BUG_FIX_PREVIEW_GRADING_INVALID',
              type: undefined,
              title: undefined,
              detail: undefined,
              retryAfter: undefined,
            }),
        ),
      );
      renderBugFixing(COMPLETE_DRAFT);
      const baseline = fixture.componentInstance.bugFixBaseline();

      fixture.componentInstance.rerunBugFixBaseline();

      expect(toast.error.mock.calls.at(-1)?.[0]).toContain('sumen 100');
      expect(fixture.componentInstance.bugFixBaseline()).toEqual(baseline);
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(fixture.componentInstance.rerunningBaseline()).toBe(false);
    });

    describe('missing grading.yml selectors on execution incomplete', () => {
      const gradingDraft = (methods: readonly string[]): { path: string; content: string }[] => [
        { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/CalcTest.java',
          content: 'class CalcTest { @Test void adds() {} }',
        },
        {
          path: 'tests/grading.yml',
          content: [
            'schemaVersion: 1',
            'profile: java21-junit',
            'suites:',
            '  - id: core',
            '    points: 100',
            '    scoring: proportional',
            '    select:',
            '      classes:',
            '        - ar.edu.utn.hidden.CalcTest',
            '      methods:',
            ...methods.map(method => `        - ${method}`),
            '',
          ].join('\n'),
        },
      ];

      const executionIncompleteError = (): ChallengeAuthoringWriteError =>
        new ChallengeAuthoringWriteError(409, 'Raw execution incomplete', {
          code: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
          type: undefined,
          title: undefined,
          detail: 'Raw execution incomplete',
          retryAfter: undefined,
        });

      it('names missing grading.yml selectors in saveError() on 409 execution incomplete', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        renderBugFixing(gradingDraft(['adds', 'ghostMethod']));
        fixture.componentInstance.editContent('class Main { int changed; }');
        api.syncTemplate.mockReturnValueOnce(throwError(() => executionIncompleteError()));

        saveWithPrompt();

        expect(fixture.componentInstance.saveError()).toContain(
          'ar.edu.utn.hidden.CalcTest#ghostMethod',
        );
        expect(fixture.componentInstance.saveError()).not.toContain('Raw execution incomplete');
        expect(fixture.componentInstance.saveError()).not.toContain('{{');
        expect(text('generic-callout[role="alert"]')).toContain(
          'ar.edu.utn.hidden.CalcTest#ghostMethod',
        );
      });

      it('keeps generic executionIncomplete in saveError() when grading.yml selectors match', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        renderBugFixing(gradingDraft(['adds']));
        fixture.componentInstance.editContent('class Main { int changed; }');
        api.syncTemplate.mockReturnValueOnce(throwError(() => executionIncompleteError()));

        saveWithPrompt();

        expect(fixture.componentInstance.saveError()).toBe(
          'La ejecución no completó todos los tests o alguna suite. Revisá los límites de tiempo y los resultados antes de volver a validar.',
        );
      });

      it('names missing grading.yml selectors on synchronous preview failure', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        renderBugFixing(gradingDraft(['adds', 'ghostMethod']));
        api.rerunBugFixBaseline.mockReturnValueOnce(throwError(() => executionIncompleteError()));

        fixture.componentInstance.rerunBugFixBaseline();
        fixture.detectChanges();

        expect(text('[data-testid="bug-fix-preview-error"]')).toContain(
          'ar.edu.utn.hidden.CalcTest#ghostMethod',
        );
        expect(toast.error.mock.lastCall?.[0]).toContain('ar.edu.utn.hidden.CalcTest#ghostMethod');
      });

      it('names missing grading.yml selectors when async preview fails with execution incomplete', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        givenPreview({
          status: 'FAILED',
          errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_EXECUTION_INCOMPLETE',
        });
        renderBugFixing(gradingDraft(['adds', 'ghostMethod']));

        expect(text('[data-testid="bug-fix-preview-error"]')).toContain(
          'ar.edu.utn.hidden.CalcTest#ghostMethod',
        );
        expect(String(toast.show.mock.lastCall?.[2])).toContain(
          'ar.edu.utn.hidden.CalcTest#ghostMethod',
        );
      });

      it('names missing grading.yml selectors when retrying stored baseline fails with execution incomplete', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        givenRun({ status: 'FAILED' });
        renderBugFixing(gradingDraft(['adds', 'ghostMethod']));
        api.retryStoredBugFixBaseline.mockReturnValueOnce(
          throwError(() => executionIncompleteError()),
        );

        fixture.componentInstance.retryStoredBugFixBaseline();
        fixture.detectChanges();

        expect(text('[data-testid="bug-fix-preview-error"]')).toContain(
          'ar.edu.utn.hidden.CalcTest#ghostMethod',
        );
        expect(toast.error.mock.lastCall?.[0]).toContain('ar.edu.utn.hidden.CalcTest#ghostMethod');
      });
    });
  });

  describe('refactoring baseline (starter validation)', () => {
    // A Java draft carries its pom.xml: the preview refuses a project without its descriptor.
    const renderRefactoring = (
      files = [
        { path: 'Main.java', content: 'class Main {}' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/PrivateTest.java',
          content: 'class PrivateTest {}',
        },
        { path: 'src/test/java/MainTest.java', content: 'class MainTest {}' },
        { path: 'pom.xml', content: '<project />' },
      ],
    ): void => {
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, type: 'REFACTORING' });
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => files;
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();
    };
    const metrics = {
      complexityScore: 45,
      styleScore: 70,
      cyclomaticComplexity: 12,
      maxNestingDepth: 3,
      complexityIssueCount: 4,
      styleIssueCount: 1,
    };
    const baselineOf = (baseline: Record<string, unknown>): Record<string, unknown> => ({
      baselineId: 'baseline-1',
      templateCommitSha: 'sha-1',
      testsCommitSha: 'tests-sha',
      failingTests: [],
      passingTests: ['MainTest#works'],
      metrics,
      reason: null,
      requestedAt: '2026-01-01T00:00:00Z',
      completedAt: null,
      ...baseline,
    });
    const givenBaseline = (baseline: Record<string, unknown>): void => {
      api.refactoringBaseline.hasValue = (): boolean => true;
      api.refactoringBaseline.value = (): unknown => baselineOf(baseline);
    };
    /** A baseline the test can change, so the page sees it move from one state to the next. */
    const givenChangingBaseline = (
      baseline: Record<string, unknown>,
    ): ((next: Record<string, unknown>) => void) => {
      const current = signal<Record<string, unknown>>(baselineOf(baseline));
      api.refactoringBaseline.hasValue = (): boolean => true;
      api.refactoringBaseline.value = (): unknown => current();
      return next => {
        current.set(baselineOf(next));
        fixture.detectChanges();
      };
    };
    const givenPreview = (preview: Record<string, unknown>): void => {
      refactoringPreviewAvailable.set(true);
      api.refactoringPreview.hasValue = (): boolean => true;
      api.refactoringPreview.value = (): unknown => ({
        previewId: 'preview-1',
        metrics,
        baselineMetrics: metrics,
        complexityImprovementPct: 16.67,
        styleRegressionPct: 0,
        minComplexityImprovementPct: 10,
        maxStyleRegressionPct: 0,
        failingTests: [],
        passingTests: ['MainTest#works'],
        reason: null,
        requestedAt: '2026-01-01T00:00:00Z',
        completedAt: null,
        ...preview,
      });
    };
    const page = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const text = (selector: string): string =>
      page().querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
    const previewButton = (): HTMLButtonElement | undefined =>
      page().querySelector<HTMLButtonElement>('button.preview-draft') ?? undefined;
    const retryRunButton = (): HTMLButtonElement | undefined =>
      page().querySelector<HTMLButtonElement>('[data-testid="refactoring-retry-run"]') ?? undefined;
    const retryReadButton = (): HTMLButtonElement | undefined =>
      page().querySelector<HTMLButtonElement>('[data-testid="refactoring-retry-read"]') ??
      undefined;

    it('shows the starter panel for a refactoring challenge and not the bug-fixing one', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();

      expect(fixture.componentInstance.isRefactoring()).toBe(true);
      expect(page().querySelector('[data-testid="refactoring-baseline"]')).not.toBeNull();
      expect(page().querySelector('[data-testid="action-group-tests"]')).toBeNull();
    });

    it('uses the backend component root of a stack challenge', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({
        ...challenge,
        type: 'REFACTORING',
        stackId: 'spring-boot',
        componentsLayout: true,
      });
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => [
        { path: 'components/api/pom.xml', content: '<project/>' },
      ];
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      expect(fixture.componentInstance.backendRoot()).toBe('components/api');
    });

    // A private test created at the classic path of a stack challenge reached no component and the publication
    // refused the template with HIDDEN_TEST_OUTSIDE_COMPONENT (2026-11-22).
    it('creates the private tests of a stack challenge under its backend component', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({
        ...challenge,
        stackId: 'spring-boot',
        componentsLayout: true,
      });
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => [
        { path: 'components/api/pom.xml', content: '<project/>' },
      ];
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();
      const page = fixture.componentInstance;

      expect(page.privateTestsDirectory()).toBe(
        'tests/components/api/src/test/java/ar/edu/utn/hidden',
      );
      page.beginCreation('template');
      page.chooseTemplate('private-test');
      page.newName.set('ExtraHiddenTest.java');
      page.createEntry();

      const paths = page.draftFiles().map(file => file.path);
      expect(paths).toContain(
        'tests/components/api/src/test/java/ar/edu/utn/hidden/ExtraHiddenTest.java',
      );
      expect(paths.some(path => path.startsWith('tests/src/'))).toBe(false);
    });

    it('keeps the classic private tests folder of a challenge without a stack', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({ ...challenge, stackId: null });
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      expect(fixture.componentInstance.privateTestsDirectory()).toBe(
        'tests/src/test/java/ar/edu/utn/hidden',
      );
    });

    it('detects a legacy stack tree under the backend component root', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({
        ...challenge,
        type: 'REFACTORING',
        stackId: 'spring-boot',
        componentsLayout: false,
      });
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => [
        { path: 'components/api/pom.xml', content: '<project/>' },
      ];
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();

      expect(fixture.componentInstance.backendRoot()).toBe('components/api');
    });

    it('tells the mandatory panel what the starter run is and the thresholds of the draft', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      givenPreview({ status: 'READY', minComplexityImprovementPct: 12, maxStyleRegressionPct: 3 });
      renderRefactoring();

      expect(fixture.componentInstance.mandatoryReferenceRun()).toBe('ready');
      expect(fixture.componentInstance.mandatoryMinComplexityPct()).toBe(12);
      expect(fixture.componentInstance.mandatoryMaxStylePct()).toBe(3);
    });

    it('does not report thresholds before any preview exists', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();

      expect(fixture.componentInstance.mandatoryMinComplexityPct()).toBeNull();
      expect(fixture.componentInstance.mandatoryMaxStylePct()).toBeNull();
    });

    it('keeps an invalid starter run apart from a run that failed', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const change = givenChangingBaseline({ status: 'INVALID' });
      renderRefactoring();
      expect(fixture.componentInstance.mandatoryReferenceRun()).toBe('invalid');

      change({ status: 'FAILED' });
      expect(fixture.componentInstance.mandatoryReferenceRun()).toBe('failed');
    });

    it('opens the existing policy file in the content tab instead of editing thresholds in place', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring([
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'tests/refactoring.yml', content: 'schema_version: 1' },
      ]);
      fixture.componentInstance.selectTab('rubric');
      fixture.detectChanges();

      fixture.componentInstance.openRefactoringPolicy();
      fixture.detectChanges();

      expect(fixture.componentInstance.activeTab()).toBe('content');
      expect(fixture.componentInstance.selectedPath()).toBe('tests/refactoring.yml');
    });

    it('goes to the content tab without inventing a policy file that does not exist', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();
      fixture.componentInstance.selectTab('rubric');
      fixture.detectChanges();

      fixture.componentInstance.openRefactoringPolicy();

      expect(fixture.componentInstance.activeTab()).toBe('content');
      expect(fixture.componentInstance.selectedPath()).not.toBe('tests/refactoring.yml');
    });

    it('keeps the saved validation and its actions in the header outside the content tab', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();
      const actions = page().querySelector('.challenge-actions');

      expect(actions?.hasAttribute('hidden')).toBe(false);
      expect(text('[data-testid="refactoring-run-status"]')).toBe('Validación guardada: Válida');

      fixture.componentInstance.selectTab('rubric');
      fixture.detectChanges();
      expect(actions?.hasAttribute('hidden')).toBe(false);
    });

    it('shows the required files that are still missing', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.contentStatus.hasValue = (): boolean => true;
      api.contentStatus.value = (): unknown => ({
        complete: false,
        missing: ['tests/refactoring.yml'],
      });
      renderRefactoring();

      expect(text('[data-testid="refactoring-missing"]')).toContain('tests/refactoring.yml');
    });

    it('marks the preview stale after an edit and clears it on save', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      givenPreview({ status: 'READY' });
      renderRefactoring();

      fixture.componentInstance.rerunRefactoringBaseline();
      fixture.componentInstance.editContent('class Main { int changed; }');
      fixture.detectChanges();
      expect(fixture.componentInstance.refactoringPreviewStale()).toBe(true);
      expect(
        page().querySelector('[data-testid="refactoring-preview-stale-badge"]'),
      ).not.toBeNull();
      expect(page().querySelector('[data-testid="refactoring-preview-stale"]')).not.toBeNull();

      saveWithPrompt();
      fixture.detectChanges();
      expect(api.clearRefactoringPreview).toHaveBeenCalled();
      expect(fixture.componentInstance.refactoringPreview()).toBeNull();
    });

    it('does not announce a preview that ended after the draft changed', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      const current = signal<Record<string, unknown>>({
        previewId: 'preview-1',
        status: 'PENDING',
        metrics,
        baselineMetrics: metrics,
        complexityImprovementPct: 16.67,
        styleRegressionPct: 0,
        minComplexityImprovementPct: 10,
        maxStyleRegressionPct: 0,
        failingTests: [],
        passingTests: [],
        reason: null,
        requestedAt: '2026-01-01T00:00:00Z',
        completedAt: null,
      });
      api.refactoringPreview.hasValue = (): boolean => true;
      api.refactoringPreview.value = (): unknown => current();
      refactoringPreviewSignature.set('previous-draft');
      renderRefactoring();
      toast.show.mockClear();

      fixture.componentInstance.editContent('class Main { int changed; }');
      current.set({ ...current(), status: 'READY', passingTests: ['MainTest#works'] });
      fixture.detectChanges();

      expect(fixture.componentInstance.refactoringPreviewStale()).toBe(true);
      expect(toast.show).not.toHaveBeenCalled();
    });

    it('keeps a preview stale when the draft changed before re-entering the page', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      givenPreview({ status: 'READY' });
      refactoringPreviewSignature.set('previous-visit-draft');
      renderRefactoring();

      expect(fixture.componentInstance.refactoringPreviewStale()).toBe(true);
      expect(page().querySelector('[data-testid="refactoring-preview-stale"]')).not.toBeNull();
    });

    it('waits for the saved run before offering the draft preview', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      api.refactoringBaseline.isLoading = (): boolean => true;
      renderRefactoring();

      expect(previewButton()?.disabled).toBe(true);
    });

    it('resets the template kind when the challenge changes', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();
      fixture.componentInstance.templateKind.set('refactoringPolicy');

      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();

      expect(fixture.componentInstance.templateKind()).toBe('java');
    });

    it('adds the refactoring policy when the sample is loaded', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderRefactoring();

      await fixture.componentInstance.loadSample();

      expect(
        fixture.componentInstance.draftFiles().some(file => file.path === 'tests/refactoring.yml'),
      ).toBe(true);
    });

    it('offers the refactoring policy template only for a refactoring challenge', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();
      expect(fixture.componentInstance.templateOptions().map(option => option.value)).toContain(
        'refactoringPolicy',
      );

      fixture.destroy();
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([]);
      expect(fixture.componentInstance.templateOptions().map(option => option.value)).not.toContain(
        'refactoringPolicy',
      );
    });

    it('creates the refactoring policy under the tests directory', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring([]);

      fixture.componentInstance.beginCreation('template');
      fixture.componentInstance.chooseTemplate('refactoringPolicy');
      expect(fixture.componentInstance.newName()).toBe('refactoring.yml');
      fixture.componentInstance.submitEntry(new Event('submit'));
      fixture.detectChanges();

      const policy = fixture.componentInstance
        .draftFiles()
        .find(file => file.path === 'tests/refactoring.yml');
      expect(policy?.content).toContain('type: REFACTORING');
    });

    it('does not repeat the outcome of the saved baseline each time the page opens', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();
      fixture.detectChanges();

      expect(toast.show).not.toHaveBeenCalled();
      expect(text('[data-testid="refactoring-run-status"]')).toBe('Validación guardada: Válida');
      expect(previewButton()).not.toBeUndefined();
    });

    it('offers the draft preview before anything was saved', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.refactoringBaseline.error = (): unknown => ({ status: 404 });
      renderRefactoring();

      expect(fixture.componentInstance.refactoringBaselineNotRun()).toBe(true);
      expect(fixture.componentInstance.refactoringBaselineLoadFailed()).toBe(false);
      expect(toast.show).not.toHaveBeenCalled();
      expect(previewButton()?.disabled).toBe(false);
    });

    it('waits for the current starter validation before previewing the draft', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'PENDING' });
      renderRefactoring();

      expect(previewButton()?.disabled).toBe(true);
      expect(text('[data-testid="refactoring-run-status"]')).toBe(
        'Validación guardada: En ejecución',
      );
    });

    it('tells in a toast, once, how a baseline seen pending ended', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const finish = givenChangingBaseline({ status: 'PENDING' });
      renderRefactoring();
      expect(toast.show).not.toHaveBeenCalled();

      finish({ status: 'READY', passingTests: ['MainTest#works'], failingTests: [] });
      finish({ status: 'READY', passingTests: ['MainTest#works'], failingTests: [] });

      expect(toast.show).toHaveBeenCalledTimes(1);
      expect(toast.show).toHaveBeenCalledWith(
        'success',
        'El código inicial es válido',
        '1 test/s de regresión pasan y las métricas quedaron congeladas como línea base. Los intentos ya están habilitados.',
        6000,
      );
    });

    it('warns when the baseline requested by a save is invalid', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const next = givenChangingBaseline({ status: 'READY' });
      renderRefactoring();

      fixture.componentInstance.editContent('class Main { int changed; }');
      saveWithPrompt();
      next({
        baselineId: 'run-2',
        templateCommitSha: 'sha-1',
        status: 'INVALID',
        reason: 'One regression test fails',
      });

      const [kind, title, detail, timeout] = (toast.show.mock.lastCall ?? []) as unknown[];
      expect([kind, title, timeout]).toEqual(['warning', 'El código inicial no es válido', 6000]);
      expect(String(detail)).toContain('El código inicial no pasa todos los tests de regresión');
      expect(String(detail)).toContain('El desafío todavía no habilita intentos.');
    });

    it('tells nothing while the baseline is pending and reads it again until it ends', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        givenBaseline({ status: 'PENDING' });
        renderRefactoring();

        expect(toast.show).not.toHaveBeenCalled();
        expect(text('[data-testid="refactoring-run-status"]')).toBe(
          'Validación guardada: En ejecución',
        );
        vi.advanceTimersByTime(REFACTORING_BASELINE_POLL_MS);
        expect(api.refactoringBaseline.reload).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('keeps polling a pending baseline when the template refs are missing', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const next = givenChangingBaseline({ status: 'PENDING' });
        api.templateResourceRefs.mockReturnValue([]);
        api.refactoringBaseline.reload.mockImplementation(() => next({ status: 'PENDING' }));
        renderRefactoring();

        expect(previewButton()?.disabled).toBe(false);
        vi.advanceTimersByTime(REFACTORING_BASELINE_POLL_MS);
        fixture.detectChanges();
        expect(api.refactoringBaseline.reload).toHaveBeenCalledTimes(1);
        vi.advanceTimersByTime(REFACTORING_BASELINE_POLL_MS);
        fixture.detectChanges();
        expect(api.refactoringBaseline.reload).toHaveBeenCalledTimes(2);
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('reports any other baseline read failure in an error toast', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.refactoringBaseline.error = (): unknown => ({ status: 503 });
      renderRefactoring();

      expect(fixture.componentInstance.refactoringBaselineLoadFailed()).toBe(true);
      const [kind, title, , timeout] = (toast.show.mock.lastCall ?? []) as unknown[];
      expect([kind, title, timeout]).toEqual([
        'error',
        'No se pudo leer el estado de la línea base',
        8000,
      ]);
      expect(text('[data-testid="refactoring-run-status"]')).toBe(
        'Validación guardada: Estado no disponible',
      );
    });

    it('retries a failed read without starting a new run', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.refactoringBaseline.error = (): unknown => ({ status: 503 });
      renderRefactoring();
      const reloads = api.refactoringBaseline.reload.mock.calls.length;

      expect(retryRunButton()).toBeUndefined();
      retryReadButton()?.click();

      expect(api.refactoringBaseline.reload.mock.calls.length).toBe(reloads + 1);
      expect(api.retryStoredRefactoringBaseline).not.toHaveBeenCalled();
    });

    it('does not offer a read retry when the caller is not the creator', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.refactoringBaseline.error = (): unknown => ({ status: 403 });
      renderRefactoring();

      expect(fixture.componentInstance.refactoringBaselineForbidden()).toBe(true);
      expect(text('[data-testid="refactoring-run-status"]')).toBe(
        'Validación guardada: Sin permiso',
      );
      expect(retryReadButton()).toBeUndefined();
      expect(retryRunButton()).toBeUndefined();
      expect(toast.show).toHaveBeenCalledWith(
        'warning',
        'No tenés permiso para ver esta validación',
        'Solo el creador del desafío puede ver y validar la línea base.',
        6000,
      );
    });

    it('marks a saved run for other commits as outdated and keeps the draft preview available', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      api.templateResourceRefs.mockReturnValue([
        { ref: 'refs/heads/main', sha: 'other-sha' },
        { ref: 'refs/heads/tests', sha: 'tests-sha' },
      ]);
      renderRefactoring();

      expect(fixture.componentInstance.refactoringBaselineStale()).toBe(true);
      expect(text('[data-testid="refactoring-run-status"]')).toBe(
        'Validación guardada: Desactualizada',
      );
      expect(previewButton()?.disabled).toBe(false);
    });

    it('marks a saved run as outdated when main matches but the tests commit does not', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      const next = givenChangingBaseline({ status: 'READY' });
      renderRefactoring();

      fixture.componentInstance.editContent('class Main { int changed; }');
      saveWithPrompt();
      next({
        baselineId: 'run-2',
        templateCommitSha: 'sha-1',
        testsCommitSha: 'other-tests',
        status: 'READY',
      });

      await vi.waitFor(() =>
        expect(fixture.componentInstance.refactoringBaselineStale()).toBe(true),
      );
      expect(previewButton()?.disabled).toBe(false);
    });

    it('does not treat a run without hash and unknown commits as current', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      api.templateResourceRefs.mockReturnValue([]);
      renderRefactoring();

      expect(fixture.componentInstance.refactoringBaselineStale()).toBe(true);
      expect(previewButton()?.disabled).toBe(false);
    });

    it('keeps a reused baseline current after a documentation-only save', async () => {
      const sourceHash = await refactoringSourceHash(
        [
          { path: 'Main.java', content: 'class Main {}' },
          { path: 'pom.xml', content: '<project />' },
        ],
        languageDefinition('JAVA'),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({
        status: 'READY',
        templateCommitSha: 'old-sha',
        sourceHash,
      });
      api.templateResourceRefs.mockReturnValue([
        { ref: 'refs/heads/main', sha: 'doc-only-sha' },
        { ref: 'refs/heads/tests', sha: 'tests-sha' },
      ]);
      renderRefactoring();

      await vi.waitFor(() =>
        expect(fixture.componentInstance.refactoringBaselineStale()).toBe(false),
      );
      expect(text('[data-testid="refactoring-run-status"]')).toBe('Validación guardada: Válida');
      fixture.destroy();
    });

    it('keeps the preview enabled after an unsaved source edit', async () => {
      const sourceHash = await refactoringSourceHash(
        [
          { path: 'Main.java', content: 'class Main {}' },
          { path: 'pom.xml', content: '<project />' },
        ],
        languageDefinition('JAVA'),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY', sourceHash });
      renderRefactoring();

      await vi.waitFor(() =>
        expect(fixture.componentInstance.refactoringBaselineStale()).toBe(false),
      );
      expect(previewButton()?.disabled).toBe(false);

      fixture.componentInstance.editContent('class Main { int a; }');
      fixture.detectChanges();

      expect(fixture.componentInstance.refactoringBaselineStale()).toBe(false);
      expect(previewButton()?.disabled).toBe(false);
      fixture.destroy();
    });

    it('tells about the refactoring policy when the save is refused as incomplete', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring();
      api.syncTemplate.mockReturnValueOnce(
        throwError(
          () =>
            new ChallengeAuthoringWriteError(400, 'Incomplete content', {
              code: 'PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE',
              type: undefined,
              title: undefined,
              detail: undefined,
              retryAfter: undefined,
            }),
        ),
      );

      fixture.componentInstance.editContent('class Main { int changed; }');
      saveWithPrompt();
      fixture.detectChanges();

      expect(fixture.componentInstance.saveError()).toContain('tests/refactoring.yml');
      expect(fixture.componentInstance.saveError()).not.toContain('tests/grading.yml');
    });

    it('keeps the saved baseline badge apart from a draft preview that passed', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'INVALID' });
      givenPreview({ status: 'READY' });
      renderRefactoring();

      expect(text('[data-testid="refactoring-run-status"]')).toBe('Validación guardada: Inválida');
      expect(text('[data-testid="refactoring-preview-status"]')).toBe('Borrador: Válido');
    });

    it('tells, and shows in the panel, that the draft preview could not be read', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      api.refactoringPreview.error = (): unknown => ({ status: 503 });
      renderRefactoring();

      expect(text('[data-testid="refactoring-preview-status"]')).toBe(
        'Borrador: Estado no disponible',
      );
      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo leer el resultado de la prueba del borrador. Volvé a probarlo.',
      );
    });

    it('previews the complete editor draft, tests included', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderRefactoring();

      fixture.componentInstance.rerunRefactoringBaseline();

      const [previewFiles, previewSignature] = api.rerunRefactoringBaseline.mock.calls[0] ?? [];
      expect(previewFiles).toEqual([
        { path: 'Main.java', content: 'class Main {}' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/PrivateTest.java',
          content: 'class PrivateTest {}',
        },
        { path: 'src/test/java/MainTest.java', content: 'class MainTest {}' },
        { path: 'pom.xml', content: '<project />' },
      ]);
      expect(typeof previewSignature).toBe('string');
    });

    it('identifies the preview by the tests and the policy too, so editing them makes it outdated', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderRefactoring();

      fixture.componentInstance.rerunRefactoringBaseline();

      const [previewFiles, previewSignature] = api.rerunRefactoringBaseline.mock.calls[0] ?? [];
      expect(previewSignature).toBe(draftFilesSignature(previewFiles));
      expect(previewSignature).not.toBe(
        draftFilesSignature([{ path: 'Main.java', content: 'class Main {}' }]),
      );
    });

    it('does not stale the preview for documentation-only changes', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderRefactoring([
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'README.md', content: '# Starter' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java',
          content: 'class MainTest {}',
        },
        { path: 'pom.xml', content: '<project />' },
      ]);

      fixture.componentInstance.rerunRefactoringBaseline();

      const [previewFiles, previewSignature] = api.rerunRefactoringBaseline.mock.calls[0] ?? [];
      expect(previewFiles).toEqual([
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'README.md', content: '# Starter' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java',
          content: 'class MainTest {}',
        },
        { path: 'pom.xml', content: '<project />' },
      ]);
      expect(previewSignature).toBe(
        draftFilesSignature([
          { path: 'Main.java', content: 'class Main {}' },
          {
            path: 'tests/src/test/java/ar/edu/utn/hidden/MainTest.java',
            content: 'class MainTest {}',
          },
          { path: 'pom.xml', content: '<project />' },
        ]),
      );
    });

    it('retries a failed starter validation', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'FAILED' });
      renderRefactoring();

      fixture.componentInstance.retryStoredRefactoringBaseline();

      expect(api.retryStoredRefactoringBaseline).toHaveBeenCalledTimes(1);
    });

    it('retries an invalid starter validation', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'INVALID' });
      renderRefactoring();

      fixture.componentInstance.retryStoredRefactoringBaseline();

      expect(api.retryStoredRefactoringBaseline).toHaveBeenCalledTimes(1);
    });

    it('asks for a new validation and reloads it after saving', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      renderRefactoring();
      api.refactoringBaseline.reload.mockClear();

      fixture.componentInstance.editContent('class Main { int x; }');
      saveWithPrompt();

      expect(api.syncTemplate).toHaveBeenCalled();
      expect(api.refactoringBaseline.reload).toHaveBeenCalled();
      expect(fixture.componentInstance.awaitingRefactoringBaseline()).toBe(true);
    });

    it('waits for the saved commit even when the first refresh still returns an older baseline', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const next = givenChangingBaseline({ status: 'READY', templateCommitSha: 'sha-0' });
        renderRefactoring();
        fixture.componentInstance.editContent('class Main { int changed; }');
        saveWithPrompt();
        fixture.detectChanges();

        expect(text('[data-testid="refactoring-run-status"]')).toContain('En ejecución');
        const reloads = api.refactoringBaseline.reload.mock.calls.length;
        next({ status: 'READY', templateCommitSha: 'sha-0' });
        vi.advanceTimersByTime(REFACTORING_BASELINE_POLL_MS);
        fixture.detectChanges();
        expect(api.refactoringBaseline.reload.mock.calls.length).toBeGreaterThan(reloads);
        expect(toast.show).not.toHaveBeenCalled();

        next({ baselineId: 'other-run', templateCommitSha: 'sha-0', status: 'READY' });
        expect(toast.show).not.toHaveBeenCalled();
        next({ baselineId: 'run-2', templateCommitSha: 'sha-1', status: 'INVALID' });
        expect(text('[data-testid="refactoring-run-status"]')).toContain('Inválida');
        expect(toast.show).toHaveBeenCalledTimes(1);
        const finishedReloads = api.refactoringBaseline.reload.mock.calls.length;
        vi.advanceTimersByTime(REFACTORING_BASELINE_POLL_MS * 2);
        expect(api.refactoringBaseline.reload.mock.calls.length).toBe(finishedReloads);
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('keeps the run pending and slows down when it takes longer than usual', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        givenChangingBaseline({ status: 'READY', templateCommitSha: 'sha-0' });
        renderRefactoring();
        fixture.componentInstance.editContent('class Main { int changed; }');
        saveWithPrompt();
        fixture.detectChanges();

        vi.advanceTimersByTime(REFACTORING_BASELINE_DELAY_MS);
        fixture.detectChanges();
        expect(text('[data-testid="refactoring-run-status"]')).toContain('En ejecución (demorada)');

        vi.advanceTimersByTime(REFACTORING_BASELINE_TIMEOUT_MS - REFACTORING_BASELINE_DELAY_MS);
        fixture.detectChanges();
        expect(fixture.componentInstance.refactoringBaselinePending()).toBe(true);
        expect(fixture.componentInstance.refactoringBaselineLoadFailed()).toBe(false);

        const reloads = api.refactoringBaseline.reload.mock.calls.length;
        vi.advanceTimersByTime(REFACTORING_BASELINE_SLOW_POLL_MS);
        fixture.detectChanges();
        expect(api.refactoringBaseline.reload.mock.calls.length).toBeGreaterThan(reloads);
        expect(text('[data-testid="refactoring-run-status"]')).toContain('En ejecución (demorada)');
        expect(retryRunButton()).not.toBeUndefined();
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('offers a new run, not a read retry, when the saved run ends FAILED', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const next = givenChangingBaseline({ status: 'READY', templateCommitSha: 'sha-0' });
        renderRefactoring();
        fixture.componentInstance.editContent('class Main { int changed; }');
        saveWithPrompt();
        fixture.detectChanges();

        next({ baselineId: 'failed-run', templateCommitSha: 'sha-1', status: 'FAILED' });
        expect(fixture.componentInstance.refactoringBaselinePending()).toBe(false);
        expect(retryRunButton()).not.toBeUndefined();
        expect(retryReadButton()).toBeUndefined();

        retryRunButton()?.click();
        expect(api.retryStoredRefactoringBaseline).toHaveBeenCalledTimes(1);
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('keeps polling a missing baseline without reading its throwing value', () => {
      vi.useFakeTimers();
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        const failure = signal<unknown>({ status: 404 });
        api.refactoringBaseline.error = (): unknown => failure();
        api.refactoringBaseline.value = (): never => {
          throw new Error('Resource has no value');
        };
        api.refactoringBaseline.reload.mockImplementation(() => failure.set({ status: 404 }));
        renderRefactoring();
        fixture.componentInstance.editContent('class Main { int changed; }');
        expect(() => saveWithPrompt()).not.toThrow();
        fixture.detectChanges();

        for (let i = 0; i < 2; i++) {
          vi.advanceTimersByTime(REFACTORING_BASELINE_POLL_MS);
          expect(() => fixture.detectChanges()).not.toThrow();
        }
        expect(api.refactoringBaseline.reload.mock.calls.length).toBeGreaterThan(2);
        vi.advanceTimersByTime(REFACTORING_BASELINE_TIMEOUT_MS);
        fixture.detectChanges();
        expect(fixture.componentInstance.refactoringBaselinePending()).toBe(true);
        expect(fixture.componentInstance.refactoringBaselineNotRun()).toBe(false);
        expect(fixture.componentInstance.refactoringBaselineLoadFailed()).toBe(false);
        expect(text('[data-testid="refactoring-run-status"]')).toContain('En ejecución (demorada)');
        expect(retryRunButton()).not.toBeUndefined();
        expect(retryReadButton()).toBeUndefined();
      } finally {
        api.refactoringBaseline.reload.mockReset();
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('tells what to change instead of sending a draft without source files', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring([
        { path: 'README.md', content: '# Calc' },
        { path: 'pom.xml', content: '<project />' },
      ]);

      fixture.componentInstance.rerunRefactoringBaseline();

      expect(api.rerunRefactoringBaseline).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalledWith(
        'El borrador necesita al menos un archivo de código del lenguaje del desafío para probarlo.',
      );
    });

    it('refuses a production file under a tests folder, which the backend reserves for tests', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring([
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'src/main/java/app/tests/Helper.java', content: 'class Helper {}' },
        { path: 'pom.xml', content: '<project />' },
      ]);

      fixture.componentInstance.rerunRefactoringBaseline();

      expect(api.rerunRefactoringBaseline).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalledWith(
        'El archivo src/main/java/app/tests/Helper.java está dentro de una carpeta tests, que el backend reserva para los tests. Movelo fuera de tests/ antes de probar el borrador.',
      );
    });

    it('still refuses an unsafe path before sending the draft', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      givenBaseline({ status: 'READY' });
      renderRefactoring([
        { path: 'Main.java', content: 'class Main {}' },
        { path: '../outside.java', content: 'class Outside {}' },
      ]);

      fixture.componentInstance.rerunRefactoringBaseline();

      expect(api.rerunRefactoringBaseline).not.toHaveBeenCalled();
      expect(toast.error).toHaveBeenCalled();
    });

    it('explains when the preview needs the template saved first', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.rerunRefactoringBaseline.mockReturnValueOnce(
        throwError(
          () =>
            new ChallengeAuthoringWriteError(409, 'Save the template first', {
              code: 'PRACTICAL_REFACTORING_BASELINE_NOT_READY',
              type: undefined,
              title: undefined,
              detail: undefined,
              retryAfter: undefined,
            }),
        ),
      );
      givenBaseline({ status: 'READY' });
      renderRefactoring();

      fixture.componentInstance.rerunRefactoringBaseline();

      expect(toast.error).toHaveBeenCalledWith(
        'Primero guardá el contenido del desafío, incluidos los tests privados, para poder probar el borrador.',
      );
    });

    it('tells the professor when a draft preview could not be requested', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.rerunRefactoringBaseline.mockReturnValueOnce(throwError(() => new Error('down')));
      givenBaseline({ status: 'READY' });
      renderRefactoring();

      fixture.componentInstance.rerunRefactoringBaseline();

      expect(toast.error).toHaveBeenCalledWith(
        'No se pudo pedir la prueba del borrador. Volvé a intentar.',
      );
      expect(fixture.componentInstance.rerunningRefactoringBaseline()).toBe(false);
    });

    it('explains a rejected refactoring preview instead of suggesting an unchanged retry', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.rerunRefactoringBaseline.mockReturnValueOnce(
        throwError(() => new ChallengeAuthoringWriteError(400, 'Invalid source paths')),
      );
      givenBaseline({ status: 'READY' });
      renderRefactoring();

      fixture.componentInstance.rerunRefactoringBaseline();

      expect(toast.error).toHaveBeenCalledWith(
        'El borrador fue rechazado. Revisá que tenga código, el test privado, tests/grading.yml y tests/refactoring.yml, y las rutas y los límites de los archivos. No se guardó nada.',
      );
      expect(fixture.componentInstance.rerunningRefactoringBaseline()).toBe(false);
    });
  });

  it('stays in the editor after successive saves when a return URL is present', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    params.next(convertToParamMap({ returnUrl: RETURN_URL }));
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    for (const content of ['class Main { int x; }', 'class Main { int x; int y; }']) {
      fixture.componentInstance.editContent(content);

      saveWithPrompt();

      expectSynced([{ path: 'Main.java', content }], []);
      expect(fixture.componentInstance.isDirty()).toBe(false);
      expect(fixture.componentInstance.saveError()).toBe('');
      expect(navigateByUrl).not.toHaveBeenCalled();
    }
  });

  it('does not return on a failed save', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    params.next(convertToParamMap({ returnUrl: RETURN_URL }));
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('unavailable')));
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    fixture.componentInstance.editContent('class Main { int x; }');

    saveWithPrompt();

    expect(fixture.componentInstance.saveError()).toBeTruthy();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('keeps the editor when the entry was standalone', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const navigateByUrl = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');

    fixture.componentInstance.editContent('class Main { int x; }');
    saveWithPrompt();

    expect(api.syncTemplate).toHaveBeenCalled();
    expect(navigateByUrl).not.toHaveBeenCalled();
  });

  it('provides a named keyboard-operable tree and exposes the creation toolbar', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const host = fixture.nativeElement as HTMLElement;
    const tree = host.querySelector('[role="tree"]')!;
    expect(tree.getAttribute('aria-label')).toBe('Archivos de la plantilla');
    const fileButton = host.querySelector<HTMLElement>('.monaco-tree-row')!;
    expect(fileButton.tabIndex).toBe(0);
    fileButton.focus();
    expect(fixture.componentInstance.selectedPath()).toBe('Main.java');
    expect(host.querySelector('monaco-tree')).not.toBeNull();
    expect(host.querySelectorAll('.monaco-tree-row').length).toBe(1);
    expect(host.querySelector('app-template-file-editor')).toBeNull();
  });
  it('moves keyboard focus and selection together without losing edits when switching files', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'Main.java', content: 'class Main {}' },
      { path: 'pom.xml', content: '<project />' },
    ]);
    const host = fixture.nativeElement as HTMLElement;
    const buttons = host.querySelectorAll<HTMLElement>('.monaco-tree-row');
    buttons[0].focus();
    const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent))
      .componentInstance as MonacoEditorComponent;
    editor.value.set('class Main { int answer = 42; }');
    buttons[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    buttons[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
    expect(document.activeElement).toBe(buttons[1]);
    expect(fixture.componentInstance.selectedPath()).toBe('pom.xml');
    expect(buttons[1].tabIndex).toBe(0);
    expect(buttons[0].tabIndex).toBe(-1);
    expect(editor.value()).toBe('<project />');
    expect(editor.language()).toBe('xml');
    buttons[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
    buttons[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
    expect(editor.value()).toBe('class Main { int answer = 42; }');
    fixture.componentInstance.cancelChanges();
    fixture.detectChanges();
    expect(editor.value()).toBe('class Main {}');
  });
  it('creates a file from the empty state, opens it, saves it and removes the empty message', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);
    const page = fixture.componentInstance;
    page.beginCreation('file');
    page.newName.set('Helper.java');
    page.createEntry();
    fixture.detectChanges();
    expect(page.selectedPath()).toBe('Helper.java');
    expect(page.openPaths()).toEqual(['Helper.java']);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'plantilla todavía no tiene archivos',
    );
    page.editContent('class Helper {}');
    saveWithPrompt();
    expectSynced([{ path: 'Helper.java', content: 'class Helper {}' }], []);
    expect(page.isDirty()).toBe(false);
    expect(api.readTemplateBaseline).toHaveBeenCalledWith('challenge-1');
    expect(api.contentStatus.reload).toHaveBeenCalledTimes(1);
    expect(api.challenge.reload).toHaveBeenCalledTimes(1);
  });

  it('persists an empty folder as a Git placeholder and creates files inside the selected folder', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);
    const page = fixture.componentInstance;
    page.beginCreation('folder');
    page.newName.set('helpers');
    page.createEntry();
    expect(page.folderPaths()).toEqual(['helpers']);
    expect(page.draftFiles()).toEqual([{ path: 'helpers/.gitkeep', content: '' }]);
    expect(page.treeFiles()).toEqual([]);
    page.beginCreation('file', 'helpers');
    expect(page.newName()).toBe('');
    page.newName.set('Helper.java');
    page.createEntry();
    saveWithPrompt();
    expectSynced(
      [
        { path: 'helpers/.gitkeep', content: '' },
        { path: 'helpers/Helper.java', content: '' },
      ],
      [],
    );
  });

  it('creates a file at a nested relative path and derives the missing folders', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);
    const page = fixture.componentInstance;
    page.beginCreation('file');
    page.newName.set('tests/refactoring.yml');
    page.createEntry();
    expect(page.creationError()).toBe('');
    expect(page.draftFiles()).toEqual([{ path: 'tests/refactoring.yml', content: '' }]);
    expect(page.selectedPath()).toBe('tests/refactoring.yml');
    expect(page.worktree()).toEqual([{ name: 'tests', content: [{ name: 'refactoring.yml' }] }]);
    expect(page.folderPaths()).toEqual([]);
  });

  it('uses the filename and package path when creating from a Java template', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);
    const page = fixture.componentInstance;
    page.beginCreation('template', 'src/test/java/ar/edu/utn/visible');
    page.chooseTemplate('public-test');
    page.newName.set('HelperTest.java');
    page.createEntry();
    expect(page.publicFiles()[0].content).toContain('class HelperTest');
    expect(page.publicFiles()[0].content).toContain('package ar.edu.utn.visible;');
    expect(page.publicFiles()[0].content).toContain('org.junit.jupiter.api.Test');
    expect(page.selectedPath()).toBe(page.publicFiles()[0].path);
  });

  it('rejects duplicate and invalid paths without overwriting drafts', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'original' }]);
    const page = fixture.componentInstance;
    for (const path of [
      'Main.java',
      'main.java',
      '../Secret.java',
      '/root.java',
      'Main.java/child.java',
    ]) {
      page.beginCreation('file');
      page.newName.set(path);
      page.createEntry();
      expect(page.creationError()).not.toBe('');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'original' }]);
    }
  });

  it('shows the destination folder and "Usar raíz" button when a folder is selected and resets to root on click', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'tests/grading.yml', content: 'version: 1' }]);
    const page = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    page.selectFile('tests/grading.yml');
    host
      .querySelector<HTMLButtonElement>('.explorer-actions button[aria-label="Crear archivo"]')!
      .click();
    fixture.detectChanges();

    expect(host.querySelector('.creation-form .tpi-hint')?.textContent?.trim()).toBe(
      'Se creará en tests/',
    );
    const useRootButton = host.querySelector<HTMLButtonElement>(
      '[data-testid="creation-use-root"] button',
    );
    expect(useRootButton?.textContent?.trim()).toBe('Usar raíz');

    page.newName.set('helper.ts');
    fixture.detectChanges();
    expect(host.querySelector('.creation-form .tpi-hint')?.textContent?.trim()).toBe(
      'Ruta a crear: tests/helper.ts',
    );

    useRootButton!.click();
    fixture.detectChanges();

    expect(page.creationDirectory()).toBe('');
    expect(host.querySelector('.creation-form .tpi-hint')?.textContent?.trim()).toBe(
      'Ruta a crear: helper.ts',
    );
    expect(host.querySelector('[data-testid="creation-use-root"]')).toBeNull();
    expect(document.activeElement).toBe(host.querySelector('.creation-form input'));
  });

  it('creates a plain filename without a slash inside the selected directory', () => {
    challenge.language = 'TYPESCRIPT';
    try {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'tests/grading.yml', content: 'profile: node22-vitest' }]);
      const page = fixture.componentInstance;
      const host = fixture.nativeElement as HTMLElement;

      page.selectFile('tests/grading.yml');
      page.beginCreation('file', page.selectedFolder());
      page.newName.set('helper.ts');
      fixture.detectChanges();

      expect(page.effectiveCreationDirectory()).toBe('tests');
      expect(page.resolvedCreationPath()).toBe('tests/helper.ts');
      expect(host.querySelector('.creation-form .tpi-hint')?.textContent?.trim()).toBe(
        'Ruta a crear: tests/helper.ts',
      );

      page.createEntry();
      expect(page.selectedPath()).toBe('tests/helper.ts');
      expect(page.draftFiles().some(file => file.path === 'tests/helper.ts')).toBe(true);
    } finally {
      challenge.language = 'JAVA';
    }
  });

  it('treats file and folder names containing a slash as root-relative even when a folder is selected', () => {
    challenge.language = 'TYPESCRIPT';
    try {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'tests/grading.yml', content: 'profile: node22-vitest' }]);
      const page = fixture.componentInstance;
      const host = fixture.nativeElement as HTMLElement;

      page.selectFile('tests/grading.yml');
      page.beginCreation('file', page.selectedFolder());
      page.newName.set('src/index.ts');
      fixture.detectChanges();

      expect(page.effectiveCreationDirectory()).toBe('');
      expect(page.resolvedCreationPath()).toBe('src/index.ts');
      expect(host.querySelector('.creation-form .tpi-hint')?.textContent?.trim()).toBe(
        'Ruta a crear: src/index.ts',
      );
      expect(host.querySelector('[data-testid="creation-use-root"]')).toBeNull();

      page.createEntry();
      expect(page.selectedPath()).toBe('src/index.ts');
      expect(page.draftFiles().some(file => file.path === 'tests/src/index.ts')).toBe(false);

      page.beginCreation('file', 'tests');
      page.newName.set('tests/hidden/leak.test.ts');
      page.createEntry();
      expect(page.selectedPath()).toBe('tests/hidden/leak.test.ts');

      page.beginCreation('folder', 'tests');
      page.newName.set('helpers/');
      fixture.detectChanges();
      expect(page.resolvedCreationPath()).toBe('tests/helpers');
      expect(host.querySelector('[data-testid="creation-use-root"]')).not.toBeNull();
      page.createEntry();
      expect(page.draftFiles().some(file => file.path === 'tests/helpers/.gitkeep')).toBe(true);

      page.beginCreation('folder', 'tests');
      page.newName.set('src/utils/');
      fixture.detectChanges();
      expect(page.resolvedCreationPath()).toBe('src/utils');
      page.createEntry();
      expect(page.draftFiles().some(file => file.path === 'src/utils/.gitkeep')).toBe(true);
    } finally {
      challenge.language = 'JAVA';
    }
  });

  it('keeps rejecting traversal and leading-slash paths when a folder is selected', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'tests/grading.yml', content: 'version: 1' }]);
    const page = fixture.componentInstance;
    page.selectFile('tests/grading.yml');

    for (const invalidPath of ['../../etc/evil.ts', '/root.ts']) {
      page.beginCreation('file', page.selectedFolder());
      page.newName.set(invalidPath);
      page.createEntry();
      expect(page.creationError()).not.toBe('');
      expect(page.draftFiles()).toEqual([{ path: 'tests/grading.yml', content: 'version: 1' }]);
    }
  });

  it('previews fixed template paths without "Usar raíz" and hides creation hints while renaming', () => {
    challenge.language = 'TYPESCRIPT';
    try {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'src/index.ts', content: '' }]);
      const page = fixture.componentInstance;
      const host = fixture.nativeElement as HTMLElement;

      page.beginCreation('template', 'src');
      page.chooseTemplate('private-test');
      fixture.detectChanges();

      expect(host.querySelector('.creation-form .tpi-hint')?.textContent?.trim()).toBe(
        'Ruta a crear: tests/hidden/index.test.ts',
      );
      expect(host.querySelector('[data-testid="creation-use-root"]')).toBeNull();

      page.beginRename({ path: 'src/index.ts', isFolder: false });
      fixture.detectChanges();

      expect(page.creationHint()).toBe('');
      expect(host.querySelector('.creation-form .tpi-hint')).toBeNull();
      expect(host.querySelector('[data-testid="creation-use-root"]')).toBeNull();
    } finally {
      challenge.language = 'JAVA';
    }
  });

  it('retains drafts when closing tabs, chooses an adjacent file and supports reopening', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'Main.java', content: 'main' },
      { path: 'pom.xml', content: 'pom' },
    ]);
    const page = fixture.componentInstance;
    page.editContent('edited main');
    page.selectFile('pom.xml');
    expect(page.openPaths()).toEqual(['Main.java', 'pom.xml']);
    page.closeFile('pom.xml');
    expect(page.selectedPath()).toBe('Main.java');
    page.closeFile('Main.java');
    expect(page.selectedPath()).toBeNull();
    expect(page.draftFiles()[0].content).toBe('edited main');
    page.selectFile('Main.java');
    expect(page.selectedFile()?.content).toBe('edited main');
    expect(page.isDirty()).toBe(true);
  });

  it('recovers unsaved file, creation, rename, and deletion changes after reopening the editor', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'Main.java', content: 'main' },
      { path: 'Remove.java', content: 'remove' },
    ]);
    const page = fixture.componentInstance;
    page.editContent('edited main');
    page.beginCreation('folder');
    page.newName.set('helpers');
    page.createEntry();
    page.beginCreation('file', 'helpers');
    page.newName.set('Helper.java');
    page.createEntry();
    page.beginRename({ path: 'helpers/Helper.java', isFolder: false });
    page.newName.set('Renamed.java');
    page.renameEntry();
    page.beginDeletion({ path: 'Remove.java', isFolder: false });
    page.confirmDeletion();
    fixture.destroy();

    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'Main.java', content: 'main' },
      { path: 'Remove.java', content: 'remove' },
    ]);

    expect(fixture.componentInstance.draftFiles()).toEqual([
      { path: 'Main.java', content: 'edited main' },
      { path: 'helpers/.gitkeep', content: '' },
      { path: 'helpers/Renamed.java', content: '' },
    ]);
    expect(fixture.componentInstance.isDirty()).toBe(true);
  });

  it('clears the delete target without deleting when confirmed while saving', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'Main.java', content: 'main' },
      { path: 'Remove.java', content: 'remove' },
    ]);
    const page = fixture.componentInstance;
    page.beginDeletion({ path: 'Remove.java', isFolder: false });
    page.saving.set(true);
    page.confirmDeletion();

    expect(page.deleteTarget()).toBeNull();
    expect(page.draftFiles().map(file => file.path)).toContain('Remove.java');

    page.saving.set(false);
    page.beginDeletion({ path: 'Remove.java', isFolder: false });
    expect(page.deleteTarget()).toEqual({ path: 'Remove.java', isFolder: false });
  });

  it('cancels new files and folders, preserving only the original open files', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'main' }]);
    const page = fixture.componentInstance;
    page.beginCreation('folder');
    page.newName.set('helpers');
    page.createEntry();
    page.beginCreation('file', 'helpers');
    page.newName.set('Helper.java');
    page.createEntry();
    page.cancelChanges();
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'main' }]);
    expect(page.folderPaths()).toEqual([]);
    expect(page.openPaths()).toEqual(['Main.java']);
    expect(page.selectedPath()).toBe('Main.java');
  });

  it('asks before the header exit discards the file changes and then leaves once', async () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'main' }]);
    const page = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    page.cancelHeader();
    await fixture.whenStable();
    expect(page.discardTarget()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/courses'], {
      state: undefined,
    });
    navigate.mockClear();

    page.editContent('main edited');
    page.cancelHeader();
    fixture.detectChanges();

    expect(page.discardTarget()).toBe('files');
    expect(host.querySelector('generic-confirm-modal')?.textContent).toContain(
      'borrador local de este navegador',
    );
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'main edited' }]);
    expect(readAuthoringDraft(TestBed.inject(DRAFT_STORAGE), 'challenge-1')).not.toBeNull();

    page.cancelDiscard();
    expect(page.discardTarget()).toBeNull();
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'main edited' }]);
    expect(navigate).not.toHaveBeenCalled();

    page.cancelHeader();
    page.confirmDiscard();
    await fixture.whenStable();

    expect(page.discardTarget()).toBeNull();
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'main' }]);
    expect(readAuthoringDraft(TestBed.inject(DRAFT_STORAGE), 'challenge-1')).toBeNull();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate).toHaveBeenCalledWith(['/courses'], {
      state: undefined,
    });
    expect(api.syncTemplate).not.toHaveBeenCalled();
  });

  it('keeps the header exit disabled while a save is in flight', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'main' }]);
    const page = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;
    page.editContent('main edited');
    page.saving.set(true);
    fixture.detectChanges();

    const exit = host.querySelector<HTMLButtonElement>(
      '[data-testid="exit-without-saving"] button',
    )!;
    expect(exit.disabled).toBe(true);

    page.cancelHeader();

    expect(page.discardTarget()).toBeNull();
  });

  it('names the retry wait on the save button while a save repeats itself', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'main' }]);
    const page = fixture.componentInstance;
    page.editContent('main edited');
    page.saving.set(true);
    expect(page.saveLabelKey()).toBe('practicalAuthoringV2.saving');

    api.saveRetrying.set(true);

    expect(page.saveLabelKey()).toBe('practicalAuthoringV2.retryingSave');
    api.saveRetrying.set(false);
  });

  it('does not discard or leave when a save starts while the exit confirmation is open', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'main' }]);
    const page = fixture.componentInstance;
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    page.editContent('main edited');
    page.cancelHeader();
    page.saving.set(true);

    page.confirmDiscard();

    expect(page.discardTarget()).toBe('files');
    expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: 'main edited' }]);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('opens the creation menu on right click and positions it inside the viewport', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);
    const host = fixture.nativeElement as HTMLElement;
    host.querySelector('.tree-wrap')?.dispatchEvent(
      new MouseEvent('contextmenu', {
        bubbles: true,
        cancelable: true,
        clientX: 9999,
        clientY: 9999,
      }),
    );
    fixture.detectChanges();
    expect(host.querySelector('app-authoring-context-menu')).not.toBeNull();
    expect(fixture.componentInstance.contextPoint()!.x).toBeLessThan(window.innerWidth);
    expect(fixture.componentInstance.creationMenuItems().map(item => item.id)).toEqual([
      'file',
      'folder',
      'template',
    ]);
    fixture.componentInstance.onCreationMenuPick('folder');
    fixture.detectChanges();
    expect(host.querySelector('app-authoring-context-menu')).toBeNull();
    expect(fixture.componentInstance.creationMode()).toBe('folder');
    fixture.componentInstance.dismissContextMenu();
    expect(document.activeElement).toBe(host.querySelector('.explorer'));
  });
  it('keeps the content panel mounted but hidden, and keeps the header actions, on the rubric tab', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const host = fixture.nativeElement as HTMLElement;
    const actions = host.querySelector<HTMLElement>('.challenge-actions')!;
    const contentPanel = host.querySelector<HTMLElement>('.tab-panel:not(.rubric-panel)')!;
    const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent));
    expect(actions.hidden).toBe(false);
    expect(contentPanel.hidden).toBe(false);
    expect(host.querySelector('app-rubric-authoring-tab')).toBeNull();

    fixture.componentInstance.selectTab('rubric');
    fixture.detectChanges();

    expect(actions.hidden).toBe(false);
    expect(contentPanel.hidden).toBe(true);
    expect(host.querySelector('app-rubric-authoring-tab')).not.toBeNull();
    expect(fixture.debugElement.query(By.directive(MonacoEditorComponent))).toBe(editor);

    fixture.componentInstance.selectTab('content');
    fixture.detectChanges();

    // The rubric tab stays mounted (hidden) so the header sees its draft from every tab.
    expect(host.querySelector('app-rubric-authoring-tab')).not.toBeNull();
    expect(host.querySelector<HTMLElement>('.rubric-panel')!.hidden).toBe(true);
  });

  it('restores the same workspace, with its edits, when going back to the content tab', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const host = fixture.nativeElement as HTMLElement;
    fixture.componentInstance.editContent('class Main { int answer = 42; }');
    fixture.componentInstance.selectTab('rubric');
    fixture.detectChanges();

    fixture.componentInstance.selectTab('content');
    fixture.detectChanges();

    expect(host.querySelector<HTMLElement>('.challenge-actions')!.hidden).toBe(false);
    expect(host.querySelector<HTMLElement>('.rubric-panel')!.hidden).toBe(true);
    expect(fixture.componentInstance.isDirty()).toBe(true);
    expect(fixture.componentInstance.draftFiles()[0].content).toBe(
      'class Main { int answer = 42; }',
    );
  });

  describe('rubric header and unsaved rubric changes', () => {
    const storedRubric = TEST_DOCUMENT;
    const files = [{ path: 'Main.java', content: 'class Main {}' }];

    beforeEach(() => {
      rubricApi.document.hasValue = (): boolean => true;
      rubricApi.document.value = (): unknown => storedRubric;
      rubricApi.catalog.hasValue = (): boolean => true;
      rubricApi.catalog.value = (): unknown => TEST_CATALOG;
      rubricApi.presets.hasValue = (): boolean => true;
      rubricApi.presets.value = (): unknown => ({ language: 'JAVA', presets: [TEST_PRESET] });
      rubricApi.current.hasValue = (): boolean => true;
      rubricApi.current.value = (): unknown => ({ language: 'JAVA' });
      rubricApi.saveDocument.mockClear();
      rubricApi.saveDocument.mockReturnValue(of({}));
      rubricApi.refreshDocument.mockReturnValue(of(storedRubric));
    });
    afterEach(() => {
      rubricApi.document.hasValue = (): boolean => false;
      rubricApi.document.value = (): unknown => undefined;
      rubricApi.catalog.hasValue = (): boolean => false;
      rubricApi.catalog.value = (): unknown => undefined;
      rubricApi.current.hasValue = (): boolean => false;
      rubricApi.current.value = (): unknown => undefined;
      rubricApi.presets.hasValue = (): boolean => false;
      rubricApi.presets.value = (): unknown => undefined;
    });

    const openRubric = (): HTMLElement => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(files);
      fixture.componentInstance.selectTab('rubric');
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const editor = (): RubricEditorComponent =>
      fixture.debugElement.query(By.directive(RubricEditorComponent))
        .componentInstance as RubricEditorComponent;
    const makeDirty = (): void => {
      editor().changeArea('performance', 50);
      editor().changeArea('style', 40);
      fixture.detectChanges();
    };
    const headerButtons = (host: HTMLElement): HTMLButtonElement[] =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('.challenge-actions button')).filter(
        button => !button.closest('[data-testid="open-git-local-clone"]'),
      );

    const saveFromHeader = (host: HTMLElement): void => {
      headerButtons(host)[1].click();
      fixture.detectChanges();
      fixture.componentInstance.commitMessage.set(TEST_COMMIT_MESSAGE);
      fixture.componentInstance.confirmSave();
      fixture.detectChanges();
    };
    const statusText = (host: HTMLElement): string =>
      host.querySelector('.challenge-heading .status')?.textContent ?? '';
    const editFile = (): void => {
      fixture.componentInstance.editContent('class Main { int a; }');
      fixture.detectChanges();
    };
    const confirmButtons = (host: HTMLElement): HTMLButtonElement[] =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'));

    it('starts unchanged with exit enabled and save disabled on every tab', () => {
      const host = openRubric();

      expect(statusText(host)).toContain('Sin cambios');
      expect(host.querySelector('.status-dirty')).toBeNull();
      expect(headerButtons(host).map(button => button.disabled)).toEqual([false, true]);

      for (const tab of ['content', 'rubric']) {
        fixture.componentInstance.selectTab(tab);
        fixture.detectChanges();
        expect(statusText(host)).toContain('Sin cambios');
        expect(headerButtons(host).map(button => button.disabled)).toEqual([false, true]);
      }
    });

    it('keeps the header save in every tab, without a second save button in execution', () => {
      const host = openRubric();

      fixture.componentInstance.selectTab('execution');
      fixture.detectChanges();

      expect(statusText(host)).toContain('Sin cambios');
      expect(host.querySelector('[data-testid="action-group-save"]')).not.toBeNull();
      // The execution tab brings no save bar of its own: the header owns the save.
      expect(host.querySelector('app-save-bar')).toBeNull();

      fixture.componentInstance.selectTab('rubric');
      fixture.detectChanges();

      expect(host.querySelector('[data-testid="action-group-save"]')).not.toBeNull();
    });

    it('does not save an unchanged rubric from the header, only the edited IDE content', () => {
      const host = openRubric();
      expect(headerButtons(host)[1].disabled).toBe(true);

      fixture.componentInstance.selectTab('content');
      fixture.componentInstance.editContent('class Main { int answer = 42; }');
      fixture.detectChanges();
      saveFromHeader(host);

      expect(rubricApi.saveDocument).not.toHaveBeenCalled();
      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      expectSynced([{ path: 'Main.java', content: 'class Main { int answer = 42; }' }], []);
      expect(fixture.componentInstance.isDirty()).toBe(false);
      expect(fixture.componentInstance.saveError()).toBe('');
    });

    it('reports the rubric changes with the same dirty style as the content', () => {
      const host = openRubric();

      makeDirty();

      expect(host.querySelector('.challenge-heading .status-dirty')).not.toBeNull();
      expect(host.querySelector('.challenge-heading .status')?.textContent).toContain('pendiente');
      expect(headerButtons(host).map(button => button.disabled)).toEqual([false, false]);
    });

    it('saves from the header through the rubric save', () => {
      const host = openRubric();
      makeDirty();

      headerButtons(host)[1].click();
      fixture.detectChanges();

      expect(rubricApi.saveDocument).toHaveBeenCalledTimes(1);
      const saved = (rubricApi.saveDocument.mock.calls[0] as unknown as RubricDocument[])[0];
      expect(saved.base.weights.style).toBeGreaterThan(20);
    });

    it('asks before cancelling from the header and keeps the rubric when the student stays', () => {
      const host = openRubric();
      makeDirty();

      headerButtons(host)[0].click();
      fixture.detectChanges();

      // The rubric library keeps its own (closed) confirmation mounted: take the one that is open.
      const dialog = Array.from(host.querySelectorAll('generic-confirm-modal')).find(candidate =>
        candidate.textContent?.includes('¿Descartar los cambios sin guardar?'),
      );
      expect(fixture.componentInstance.discardTarget()).toBe('rubric');
      expect(dialog?.textContent).toContain('¿Descartar los cambios sin guardar?');
      expect(dialog?.textContent).toContain('La rúbrica vuelve a la última versión guardada');
      expect(editor().pendingChanges() > 0).toBe(true);

      confirmButtons(host)[0].click();
      fixture.detectChanges();

      expect(fixture.componentInstance.discardTarget()).toBeNull();
      expect(editor().pendingChanges() > 0).toBe(true);
    });

    it('cancels from the header and restores the saved rubric once confirmed', () => {
      const host = openRubric();
      makeDirty();
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      headerButtons(host)[0].click();
      fixture.detectChanges();
      confirmButtons(host)[1].click();
      fixture.detectChanges();

      expect(fixture.componentInstance.discardTarget()).toBeNull();
      expect(editor().pendingChanges() > 0).toBe(false);
      expect(host.querySelector('.challenge-heading .status-dirty')).toBeNull();
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledWith(['/courses'], {
        state: undefined,
      });
    });

    it('keeps the content actions on the content tab', () => {
      openRubric();
      fixture.componentInstance.selectTab('content');
      fixture.detectChanges();
      fixture.componentInstance.editContent('class Main { int a; }');
      fixture.detectChanges();

      expect(fixture.componentInstance.headerDirty()).toBe(true);
      expect(fixture.componentInstance.headerPending()).toBe(1);
      expect(fixture.componentInstance.rubricDirty()).toBe(false);
    });

    it('treats loading a ready-made level as an unsaved change', () => {
      const host = openRubric();
      expect(host.querySelector('.challenge-heading .status-dirty')).toBeNull();

      editor().choosePreset('introductory');
      fixture.detectChanges();

      expect(host.querySelector('.challenge-heading .status-dirty')).not.toBeNull();
      expect(headerButtons(host).map(button => button.disabled)).toEqual([false, false]);
      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      fixture.componentInstance.cancelLeave();
    });

    it('lets the navigation go with no rubric changes', () => {
      openRubric();

      expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
    });

    it('holds the navigation back with rubric changes and asks first', () => {
      const host = openRubric();
      makeDirty();

      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingLeave()).toEqual({ url: '/courses' });
      expect(fixture.componentInstance.leaveScope()).toBe('rubric');
      expect(document.body.textContent).toContain('¿Salir sin guardar los cambios?');
      expect(document.body.textContent).toContain('cambios sin guardar en la rúbrica: 2');
      expect(document.body.textContent).not.toContain('borrador local');
      expect(host.querySelector('app-rubric-authoring-tab')).not.toBeNull();
    });

    it('stays on the page, with the edits, when the departure is cancelled', () => {
      openRubric();
      makeDirty();
      fixture.componentInstance.canLeave('/courses');

      fixture.componentInstance.cancelLeave();
      fixture.detectChanges();

      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(editor().pendingChanges() > 0).toBe(true);
    });

    it('navigates to the held URL once the departure is confirmed', async () => {
      openRubric();
      makeDirty();
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
      fixture.componentInstance.canLeave('/courses');

      fixture.componentInstance.confirmLeave();
      await fixture.whenStable();

      expect(navigate).toHaveBeenCalledWith('/courses');
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
    });

    it('switches tabs without asking and keeps the rubric edits, which stay visible to the header', () => {
      const host = openRubric();
      makeDirty();

      fixture.componentInstance.selectTab('content');
      fixture.detectChanges();

      expect(fixture.componentInstance.activeTab()).toBe('content');
      expect(fixture.componentInstance.shownTab()).toBe('content');
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(fixture.componentInstance.rubricDirty()).toBe(true);
      expect(host.querySelector('.challenge-heading .status-dirty')).not.toBeNull();
      expect(statusText(host)).toContain('pendiente');

      fixture.componentInstance.selectTab('rubric');
      fixture.detectChanges();
      expect(editor().pendingChanges() > 0).toBe(true);
    });

    describe('global header save', () => {
      beforeEach(() => {
        toast.success.mockClear();
        toast.error.mockClear();
        toast.warning.mockClear();
        api.syncTemplate.mockReset();
        api.syncTemplate.mockImplementation(
          (
            _files: readonly { path: string; content: string }[],
            _deleted: readonly string[] = [],
            _message = '',
          ) => of({ commitSha: 'sha-1', branch: 'main', timestamp: '' }),
        );
      });
      /** Puts the rubric in the state a 422 of the dry run leaves it in: dirty and unsavable. */
      const blockRubric = (): void => {
        const tab = fixture.debugElement.query(By.directive(RubricAuthoringTabComponent))
          .componentInstance as RubricAuthoringTabComponent;
        tab.validation.set({
          status: 'invalid',
          document: editor().builtDocument()!,
          result: null,
          issues: [{ field: 'criteria.items[0]', code: 'RUBRIC_OUT_OF_RANGE' }],
        });
        fixture.detectChanges();
      };

      it('explains why Save does nothing when only the rubric is dirty and invalid', () => {
        const host = openRubric();
        makeDirty();
        blockRubric();
        const save = headerButtons(host)[1];

        expect(save.getAttribute('aria-disabled')).toBe('true');
        expect(host.querySelector('[data-testid="save-disabled-reason"]')).toBeNull();
        save.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        fixture.detectChanges();
        const tooltip = tooltipOf(save);
        expect(tooltip).not.toBeNull();
        expect(tooltip?.textContent).toContain('Corregí los problemas de la rúbrica');
        expect(save.getAttribute('aria-describedby')).toBe(tooltip!.id);

        save.click();
        fixture.detectChanges();

        expect(rubricApi.saveDocument).not.toHaveBeenCalled();
        expect(api.syncTemplate).not.toHaveBeenCalled();
        expect(host.querySelector('.sr-status')?.textContent).toContain(
          'Corregí los problemas de la rúbrica',
        );
      });

      it('keeps the blocked-save announcement fixed when the hint changes afterwards', () => {
        const host = openRubric();
        makeDirty();
        blockRubric();
        headerButtons(host)[1].click();
        fixture.detectChanges();
        const announced = fixture.componentInstance.saveMessage();
        expect(announced).toContain('Corregí los problemas de la rúbrica');

        const tab = fixture.debugElement.query(By.directive(RubricAuthoringTabComponent))
          .componentInstance as RubricAuthoringTabComponent;
        tab.validation.set(IDLE_VALIDATION);
        fixture.detectChanges();

        expect(fixture.componentInstance.headerHint()).not.toBe(announced);
        expect(fixture.componentInstance.saveMessage()).toBe(announced);
      });

      it('saves the files and says the invalid rubric is still pending', () => {
        const host = openRubric();
        makeDirty();
        blockRubric();
        fixture.componentInstance.selectTab('content');
        editFile();

        saveFromHeader(host);

        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
        expect(rubricApi.saveDocument).not.toHaveBeenCalled();
        expect(toast.warning).toHaveBeenCalledTimes(1);
        expect(toast.warning).toHaveBeenCalledWith(
          'Se guardaron los archivos. La rúbrica sigue con cambios pendientes.',
        );
        expect(fixture.componentInstance.isDirty()).toBe(false);
        expect(fixture.componentInstance.rubricDirty()).toBe(true);
      });

      it('reports the partial save when the rubric stops being savable during the files save', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        api.syncTemplate.mockImplementationOnce(() => {
          blockRubric();
          return of({ commitSha: 'sha-1', branch: 'main', timestamp: '' });
        });

        saveFromHeader(host);

        expect(rubricApi.saveDocument).not.toHaveBeenCalled();
        expect(toast.warning).toHaveBeenCalledTimes(1);
        expect(toast.success).not.toHaveBeenCalled();
      });

      it('keeps the repository hint and saves only the rubric while the repository is provisioning', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        fixture.componentInstance.provisioning.markProvisioning('challenge-1');
        fixture.detectChanges();
        const save = headerButtons(host)[1];

        expect(host.querySelector('[data-testid="save-disabled-reason"]')).toBeNull();
        save.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        fixture.detectChanges();
        const tooltip = tooltipOf(save);
        expect(tooltip).not.toBeNull();
        expect(tooltip?.textContent).toContain(
          'Podés guardar cuando termine de crearse el repositorio.',
        );
        expect(save.getAttribute('aria-describedby')).toBe(tooltip!.id);

        save.click();
        fixture.detectChanges();

        expect(api.syncTemplate).not.toHaveBeenCalled();
        expect(rubricApi.saveDocument).toHaveBeenCalledTimes(1);
      });

      it('disables the header and keeps the hint while provisioning with nothing but files dirty', () => {
        const host = openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();
        fixture.componentInstance.provisioning.markProvisioning('challenge-1');
        fixture.detectChanges();
        const save = headerButtons(host)[1];

        expect(save.getAttribute('aria-disabled')).toBe('true');
        expect(host.querySelector('[data-testid="save-disabled-reason"]')).toBeNull();
        save.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        fixture.detectChanges();
        expect(tooltipOf(save)?.textContent).toContain(
          'Podés guardar cuando termine de crearse el repositorio.',
        );
        save.click();
        expect(api.syncTemplate).not.toHaveBeenCalled();
      });

      it('enables the header on the rubric tab when only the files are dirty', () => {
        const host = openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();
        fixture.componentInstance.selectTab('rubric');
        fixture.detectChanges();

        expect(statusText(host)).toContain('1 cambio pendiente');
        expect(headerButtons(host).map(button => button.disabled)).toEqual([false, false]);
      });

      it('counts files and rubric together on every tab', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();

        const total = fixture.componentInstance.pendingChanges() + editor().pendingChanges();
        expect(fixture.componentInstance.headerPending()).toBe(total);
        expect(statusText(host)).toContain(`${total} cambios pendientes`);
        fixture.componentInstance.selectTab('execution');
        fixture.detectChanges();
        expect(statusText(host)).toContain(`${total} cambios pendientes`);
      });

      it('saves the files and the rubric from the rubric tab with one success toast', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        fixture.componentInstance.selectTab('rubric');
        fixture.detectChanges();

        saveFromHeader(host);

        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
        expect(rubricApi.saveDocument).toHaveBeenCalledTimes(1);
        expect(toast.success).toHaveBeenCalledTimes(1);
        expect(toast.success).toHaveBeenCalledWith('Cambios guardados');
        expect(toast.error).not.toHaveBeenCalled();
        expect(fixture.componentInstance.isDirty()).toBe(false);
      });

      it('saves only the rubric from the content tab when the files are clean', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        fixture.detectChanges();

        headerButtons(host)[1].click();
        fixture.detectChanges();

        expect(rubricApi.saveDocument).toHaveBeenCalledTimes(1);
        expect(api.syncTemplate).not.toHaveBeenCalled();
      });

      it('keeps the files dirty and reports one error when the rubric saved but the sync failed', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        api.syncTemplate.mockReturnValueOnce(throwError(() => new Error('unavailable')));

        saveFromHeader(host);

        expect(rubricApi.saveDocument).toHaveBeenCalledTimes(1);
        expect(fixture.componentInstance.isDirty()).toBe(true);
        expect(toast.success).not.toHaveBeenCalled();
        // The danger callout next to the editor is the one message: no toast repeats it.
        expect(fixture.componentInstance.saveError()).toBe('No se pudieron guardar los cambios');
        expect(toast.error).not.toHaveBeenCalled();
      });

      it('points to the Rubric tab when its refused save is only marked there', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        rubricApi.saveDocument.mockReturnValueOnce(
          throwError(
            () =>
              new RubricWriteError(422, 'invalid', undefined, [
                { field: 'criteria.pending_policy', code: 'RUBRIC_UNKNOWN_VALUE' },
              ]),
          ),
        );

        saveFromHeader(host);

        expect(fixture.componentInstance.rubricDirty()).toBe(true);
        expect(toast.error).not.toHaveBeenCalled();
        expect(toast.warning).toHaveBeenCalledWith(
          'La rúbrica no se guardó: tiene problemas marcados en la pestaña Rúbrica.',
        );
      });

      it('keeps the rubric dirty and the files saved when the rubric save fails', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        rubricApi.saveDocument.mockReturnValueOnce(throwError(() => new Error('unavailable')));

        saveFromHeader(host);

        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
        expect(fixture.componentInstance.isDirty()).toBe(false);
        expect(fixture.componentInstance.rubricDirty()).toBe(true);
        expect(toast.success).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledTimes(1);
      });

      it('discards both from the header exit once confirmed and leaves once', () => {
        const host = openRubric();
        makeDirty();
        fixture.componentInstance.selectTab('content');
        editFile();
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

        headerButtons(host)[0].click();
        fixture.detectChanges();
        expect(fixture.componentInstance.discardTarget()).toBe('both');
        expect(host.textContent).toContain('Los archivos y la rúbrica vuelven');
        expect(fixture.componentInstance.isDirty()).toBe(true);

        confirmButtons(host)[1].click();
        fixture.detectChanges();

        expect(fixture.componentInstance.isDirty()).toBe(false);
        expect(fixture.componentInstance.rubricDirty()).toBe(false);
        expect(statusText(host)).toContain('Sin cambios');
        expect(navigate).toHaveBeenCalledTimes(1);
        expect(navigate).toHaveBeenCalledWith(['/courses'], {
          state: undefined,
        });
      });
    });

    it('switches tabs without asking when the rubric has no changes', () => {
      openRubric();

      fixture.componentInstance.selectTab('content');

      expect(fixture.componentInstance.activeTab()).toBe('content');
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
    });

    it('does not ask for a tab switch when only the content changed', () => {
      openRubric();
      fixture.componentInstance.selectTab('content');
      fixture.detectChanges();
      fixture.componentInstance.editContent('class Main { int a; }');

      expect(fixture.componentInstance.isDirty()).toBe(true);
      fixture.componentInstance.selectTab('rubric');
      expect(fixture.componentInstance.pendingLeave()).toBeNull();
      expect(fixture.componentInstance.activeTab()).toBe('rubric');
    });

    describe('unsaved changes on every tab', () => {
      const editFile = (): void => {
        fixture.componentInstance.editContent('class Main { int a; }');
        fixture.detectChanges();
      };
      const unload = (): Event => {
        const event = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(event);
        return event;
      };

      it('holds the navigation back and asks when only the files changed', () => {
        openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();

        expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
        fixture.detectChanges();

        expect(fixture.componentInstance.pendingLeave()).toEqual({ url: '/courses' });
        expect(fixture.componentInstance.leaveScope()).toBe('files');
        const text = document.body.textContent ?? '';
        expect(text).toContain('¿Salir sin guardar los cambios?');
        // The dialog still asks to confirm leaving without saving; only the header button changed.
        const dialogButtons = Array.from(
          document.body.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
        ).map(button => button.textContent?.trim());
        expect(dialogButtons).toContain('Salir sin guardar');
        expect(text).toContain('cambios sin guardar en el desafío: 1');
        expect(text).toContain(
          'Tus cambios conservan un borrador local en este navegador, pero no están guardados en el desafío.',
        );
        expect(text).not.toContain('La rúbrica no se guarda sola');
      });

      it('tells about both when files and rubric changed', () => {
        openRubric();
        makeDirty();
        editFile();

        expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
        fixture.detectChanges();

        expect(fixture.componentInstance.leaveScope()).toBe('both');
        const text = document.body.textContent ?? '';
        expect(text).toContain('en el desafío (1) y en la rúbrica (2)');
        expect(text).toContain('La rúbrica no se guarda sola');
        expect(text).toContain('borrador local');
      });

      it('lets the navigation go and shows nothing when nothing changed', () => {
        openRubric();

        expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
        expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
        fixture.detectChanges();

        expect(fixture.componentInstance.pendingLeave()).toBeNull();
        expect(document.body.textContent).not.toContain('¿Salir sin guardar los cambios?');
      });

      it('treats a save in flight as pending changes until it ends', () => {
        openRubric();
        fixture.componentInstance.saving.set(true);

        expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
        expect(fixture.componentInstance.leaveScope()).toBe('saving');
        fixture.componentInstance.cancelLeave();

        fixture.componentInstance.saving.set(false);
        expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
      });

      it('registers the browser warning with unsaved files and removes it without changes', () => {
        openRubric();
        fixture.componentInstance.selectTab('content');
        expect(unload().defaultPrevented).toBe(false);

        editFile();
        expect(unload().defaultPrevented).toBe(true);

        fixture.componentInstance.cancelChanges();
        fixture.detectChanges();
        expect(unload().defaultPrevented).toBe(false);
      });

      it('registers the browser warning with unsaved rubric changes and removes it when they go', () => {
        openRubric();
        makeDirty();
        expect(unload().defaultPrevented).toBe(true);

        editor().reset();
        fixture.detectChanges();
        expect(unload().defaultPrevented).toBe(false);
      });

      it('does not ask when switching between content and execution with file changes', () => {
        openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();

        for (const tab of ['execution', 'content', 'execution']) {
          fixture.componentInstance.selectTab(tab);
          expect(fixture.componentInstance.activeTab()).toBe(tab);
          expect(fixture.componentInstance.pendingLeave()).toBeNull();
        }
        expect(fixture.componentInstance.isDirty()).toBe(true);
      });

      it('completes the held navigation when the departure is confirmed', async () => {
        openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
        fixture.componentInstance.canLeave('/courses');

        fixture.componentInstance.confirmLeave();
        await fixture.whenStable();

        expect(navigate).toHaveBeenCalledWith('/courses');
        expect(fixture.componentInstance.pendingLeave()).toBeNull();
        expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      });

      it('cancels the held navigation and keeps the changes when the student keeps editing', () => {
        openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
        fixture.componentInstance.canLeave('/courses');

        fixture.componentInstance.cancelLeave();
        fixture.detectChanges();

        expect(navigate).not.toHaveBeenCalled();
        expect(fixture.componentInstance.pendingLeave()).toBeNull();
        expect(fixture.componentInstance.isDirty()).toBe(true);
        expect(document.body.textContent).not.toContain('¿Salir sin guardar los cambios?');
      });

      it('does not ask for the redirects the page starts itself', async () => {
        openRubric();
        fixture.componentInstance.saving.set(true);
        const seen: boolean[] = [];
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockImplementation(() => {
          seen.push(fixture.componentInstance.canLeave('/challenges/practical/setup/other'));
          return Promise.resolve(true);
        });
        api.challenge.error = (): unknown =>
          new ApiError(
            {
              type: '/problems/challenge-not-found',
              title: 'Challenge not found',
              status: 404,
              detail: 'The challenge has not been prepared.',
              instance: '/practical-challenge/challenges/other',
              requestId: 'request-2',
            },
            'challenge-not-found',
          );

        fixture.componentRef.setInput('challengeId', 'other');
        fixture.detectChanges();
        await Promise.resolve();
        await Promise.resolve();

        expect(navigate).toHaveBeenCalledTimes(1);
        expect(seen).toEqual([true]);
        expect(fixture.componentInstance.pendingLeave()).toBeNull();
        // Once the redirect settles the guard asks again as usual.
        expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      });

      it('leaves nothing unsaved after a successful file save', () => {
        openRubric();
        fixture.componentInstance.selectTab('content');
        editFile();
        expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);

        saveWithPrompt();
        fixture.detectChanges();

        expect(fixture.componentInstance.saving()).toBe(false);
        expect(fixture.componentInstance.isDirty()).toBe(false);
        expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
        expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
      });

      it('leaves nothing unsaved after a successful rubric save', () => {
        openRubric();
        makeDirty();
        // Reading the document again is what makes the editor start over from what was published.
        rubricApi.saveDocument.mockImplementation((document: RubricDocument) => {
          rubricApi.refreshDocument.mockReturnValue(
            of(document).pipe(
              tap(stored => {
                rubricApi.document.value = (): unknown => stored;
              }),
            ),
          );
          return of({});
        });

        headerButtons(fixture.nativeElement as HTMLElement)[1].click();
        fixture.detectChanges();

        expect(fixture.componentInstance.rubricDirty()).toBe(false);
        expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
        expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
      });
    });

    it('warns the browser before closing the tab with rubric changes', () => {
      openRubric();
      makeDirty();
      const event = new Event('beforeunload', { cancelable: true });

      window.dispatchEvent(event);

      expect(event.defaultPrevented).toBe(true);
    });
  });

  it('reads the course once for the breadcrumb, the AI check and the copilot permission', () => {
    memberships.getMembership.mockReturnValue(
      of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
    );
    coursesApi.getCohortById.mockReturnValue(of({ id: COHORT_ID, status: 'ACTIVE' }));
    params.next(convertToParamMap({ origin: 'course', courseCohortId: COHORT_ID }));
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    fixture.componentInstance.copilotOpen.set(true);
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();

    expect(fixture.componentInstance.calibrationCanWrite()).toBe(true);
    expect(coursesApi.getCohortById).toHaveBeenCalledTimes(1);
    expect(coursesApi.getCohortById).toHaveBeenCalledWith(COHORT_ID, { quiet: true });
  });

  it('uses the challenge cohort when the URL carries no course', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    api.challenge.hasValue = (): boolean => true;
    api.challenge.value = (): unknown => ({ ...challenge, courseCohortId: COHORT_ID });
    api.templateFiles.hasValue = (): boolean => true;
    api.templateFiles.value = (): unknown => [{ path: 'Main.java', content: 'class Main {}' }];
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();

    expect(fixture.componentInstance.calibrationCourseId()).toBe(COHORT_ID);
  });

  it('keeps the authoring copilot when the node was configured without AI', () => {
    params.next(
      convertToParamMap({ origin: 'course', courseCohortId: COHORT_ID, usesAi: 'false' }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);

    expect(fixture.componentInstance.copilotOffered()).toBe(true);
    expect(fixture.componentInstance.rubricAiEnabled()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelector('.copilot-toggle')).not.toBeNull();
  });

  it('keeps the AI options when the node was configured with AI', () => {
    params.next(convertToParamMap({ origin: 'course', courseCohortId: COHORT_ID, usesAi: 'true' }));
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);

    expect(fixture.componentInstance.copilotOffered()).toBe(true);
    expect((fixture.nativeElement as HTMLElement).querySelector('.copilot-toggle')).not.toBeNull();
  });

  it('still offers the evaluator control when the Evaluator was left unchecked at creation', () => {
    params.next(
      convertToParamMap({
        origin: 'course',
        courseCohortId: COHORT_ID,
        usesAi: 'true',
        aiEvaluator: 'INTERNAL',
      }),
    );
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);

    // The hint is not persisted, so it must not stop the teacher from enabling the AI evaluator later.
    expect(fixture.componentInstance.rubricAiEnabled()).not.toBe(false);
    // The Tutor and the copilot are separate choices and stay on offer.
    expect(fixture.componentInstance.copilotOffered()).toBe(true);
  });

  describe('exit guard with a saved prompt pending', () => {
    const planState = (
      overrides: Partial<Record<'isLoading' | 'error' | 'hasValue' | 'value', unknown>>,
    ): unknown => ({
      isLoading: () => false,
      error: () => undefined,
      hasValue: () => true,
      value: () => ({ pendingPromptItemIds: [] }),
      ...overrides,
    });
    const open = (state: unknown): TemplateAuthoringV2PageComponent => {
      gradingPlanOn = true;
      savedPlanState = state;
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      return fixture.componentInstance;
    };

    afterEach(() => {
      gradingPlanOn = false;
      savedPlanState = undefined;
    });

    it('blocks leaving from Content when the saved plan has a prompt waiting, without opening Rubric', () => {
      const page = open(planState({ value: () => ({ pendingPromptItemIds: ['design'] }) }));
      expect(page.activeTab()).toBe('content');
      expect(page.exitBlocked()).toBe(true);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      page.cancelHeader();
      expect(navigate).not.toHaveBeenCalled();
      expect(page.canLeave('/challenges')).toBe(false);
    });

    it('offers the prompt action from the blocked exit and opens the rubric tab', async () => {
      const page = open(planState({ value: () => ({ pendingPromptItemIds: ['design'] }) }));
      page.exitHelpOpen.set(true);
      fixture.detectChanges();
      await fixture.whenStable();

      const action =
        document.querySelector<HTMLButtonElement>('[data-testid="exit-go-to-prompt"] button') ??
        document.querySelector<HTMLElement>('[data-testid="exit-go-to-prompt"]');
      expect(action).not.toBeNull();

      const goToPrompt = vi.spyOn(page, 'goToPromptApproval').mockImplementation(() => undefined);
      action?.click();

      expect(goToPrompt).toHaveBeenCalledTimes(1);
    });

    it('holds the exit while the saved plan is still being read', () => {
      expect(open(planState({ isLoading: () => true, hasValue: () => false })).exitBlocked()).toBe(
        true,
      );
    });

    it('does not trap the professor when the saved plan cannot be read', () => {
      const page = open(planState({ error: () => new Error('down'), hasValue: () => false }));
      expect(page.exitBlocked()).toBe(false);
    });

    it('lets the professor leave when nothing is pending', () => {
      expect(open(planState({})).exitBlocked()).toBe(false);
    });
  });

  it('ignores unknown tab ids', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);

    fixture.componentInstance.selectTab('unknown');

    expect(fixture.componentInstance.activeTab()).toBe('content');
  });

  it('creates a file from the toolbar button inside the selected folder', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'tests/.gitkeep', content: '' }]);
    const page = fixture.componentInstance;
    page.selectedFolder.set('tests');
    const newFileButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.explorer-actions button[aria-label="Crear archivo"]',
    )!;
    newFileButton.click();
    page.newName.set('refactoring.yml');
    page.createEntry();
    expect(page.selectedPath()).toBe('tests/refactoring.yml');
  });

  it('infers directories from folder context and creates at root when no folder is given', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'main/java/.gitkeep', content: '' }]);
    const page = fixture.componentInstance;
    page.selectedFolder.set('main/java');
    page.beginCreation('file');
    page.newName.set('Root.java');
    page.createEntry();
    expect(page.selectedPath()).toBe('Root.java');
    page.openTreeContextMenu({
      directory: 'main/java',
      x: 0,
      y: 0,
      origin: fixture.nativeElement as HTMLElement,
    });
    page.onCreationMenuPick('file');
    page.newName.set('Helper.java');
    page.createEntry();
    expect(page.selectedPath()).toBe('main/java/Helper.java');
    expect(page.worktree()).toEqual([
      { name: 'main/java', content: [{ name: 'Helper.java' }] },
      { name: 'Root.java' },
    ]);
  });

  it('includes execution tab only when configureAutoGrading permission is granted', () => {
    canConfigureAutoGrading.set(false);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);

    const tabIdsWithout = fixture.componentInstance.tabItems().map(tab => tab.id);
    expect(tabIdsWithout).toEqual(['content', 'rubric']);

    canConfigureAutoGrading.set(true);
    const tabIdsWith = fixture.componentInstance.tabItems().map(tab => tab.id);
    expect(tabIdsWith).toEqual(['content', 'execution', 'rubric']);
  });

  it('hides the execution and rubric tabs in a variant, which inherits them from its base', () => {
    canConfigureAutoGrading.set(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const variants = TestBed.inject(ChallengeVariantsService) as unknown as ReturnType<
      typeof challengeVariantsStub
    >;
    const page = fixture.componentInstance;

    variants.baseRow.set({ id: 'base-1' } as ChallengeVariantRow);
    variants.isVariantSelected.set(true);

    expect(page.tabItems().map(tab => tab.id)).toEqual(['content']);
    page.selectTab('rubric');
    page.selectTab('execution');
    expect(page.activeTab()).toBe('content');
    expect(page.baseEditorLink()).toEqual(['/challenges/practical/edit', 'base-1']);
  });

  it('keeps the evaluation tabs hidden until the pool says the challenge is not a variant', () => {
    canConfigureAutoGrading.set(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const variants = TestBed.inject(ChallengeVariantsService) as unknown as ReturnType<
      typeof challengeVariantsStub
    >;
    const page = fixture.componentInstance;

    variants.loadState.set('loading');
    expect(page.tabItems().map(tab => tab.id)).toEqual(['content']);

    variants.loadState.set('ready');
    expect(page.tabItems().map(tab => tab.id)).toEqual(['content', 'execution', 'rubric']);
  });

  it('keeps them hidden and offers a retry when the pool cannot be read', () => {
    canConfigureAutoGrading.set(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const variants = TestBed.inject(ChallengeVariantsService) as unknown as ReturnType<
      typeof challengeVariantsStub
    >;
    const page = fixture.componentInstance;

    variants.loadState.set('error');
    fixture.detectChanges();

    expect(page.tabItems().map(tab => tab.id)).toEqual(['content']);
    expect(page.poolUnreadable()).toBe(true);
    page.selectTab('rubric');
    expect(page.activeTab()).toBe('content');
  });

  it('leaves the rubric tab when the pool turns out to say it is a variant', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }]);
    const variants = TestBed.inject(ChallengeVariantsService) as unknown as ReturnType<
      typeof challengeVariantsStub
    >;
    const page = fixture.componentInstance;
    page.selectTab('rubric');
    expect(page.activeTab()).toBe('rubric');

    variants.baseRow.set({ id: 'base-1' } as ChallengeVariantRow);
    variants.isVariantSelected.set(true);
    fixture.detectChanges();

    expect(page.activeTab()).toBe('content');
  });

  it('requests the execution targets once the repository is known, without the grading file', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([{ path: 'Main.java', content: 'class Main {}' }], {
      repositoryUrl: 'https://github.com/utn/suma',
    });
    TestBed.tick();

    const http = TestBed.inject(HttpTestingController);
    const request = http.expectOne(req => req.url.endsWith('/grading/targets/assignment'));
    expect(request.request.params.get('tests_repo')).toBe('utn/suma');
    expect(fixture.componentInstance.gradingFile()).toBeFalsy();
  });

  it('does not request the execution targets again when the challenge reloads the same repository', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    // Like render(), but the challenge value is a signal so a reload can be simulated.
    const loaded = signal({ ...challenge, repositoryUrl: 'https://github.com/utn/suma' });
    api.challenge.hasValue = (): boolean => true;
    api.challenge.value = (): unknown => loaded();
    api.templateFiles.hasValue = (): boolean => true;
    api.templateFiles.value = (): unknown => [{ path: 'Main.java', content: 'class Main {}' }];
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    fixture.detectChanges();
    TestBed.tick();
    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne(req => req.url.endsWith('/grading/targets/assignment'))
      .flush({
        testsRepo: 'utn/suma',
        testsPath: 'tests',
        assignedTargetId: null,
        effectiveTargetId: 1,
        locked: false,
        lockReason: null,
        availableTargets: [],
      });

    // A reload of the challenge resource answers a new object with the same repository.
    loaded.set({ ...challenge, repositoryUrl: 'https://github.com/utn/suma' });
    TestBed.tick();

    http.expectNone(req => req.url.endsWith('/grading/targets/assignment'));
    expect(fixture.debugElement.injector.get(ExecutionTargetStore).status()).toBe('loaded');
  });

  it('mounts the execution tab, keeps save actions visible, and hides content panel', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'version: 1\nprofile: java21-junit' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    const host = fixture.nativeElement as HTMLElement;
    const actions = host.querySelector<HTMLElement>('.challenge-actions')!;
    const contentPanel = host.querySelector<HTMLElement>(
      '.tab-panel:not(.rubric-panel):not(.execution-panel)',
    )!;

    fixture.componentInstance.selectTab('execution');
    fixture.detectChanges();

    expect(actions.hidden).toBe(false);
    expect(contentPanel.hidden).toBe(true);
    expect(host.querySelector('app-auto-grading-page')).not.toBeNull();
    expect(host.querySelector('app-rubric-authoring-tab')).toBeNull();
  });

  it('hands the working copy of the template files to the execution tab', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'version: 1\nprofile: java21-junit' },
      { path: 'tests/src/test/java/a/HiddenTest.java', content: 'class HiddenTest {}' },
    ]);
    fixture.componentInstance.selectTab('execution');
    fixture.detectChanges();

    const page = fixture.debugElement.query(
      element => element.componentInstance instanceof AutoGradingPageComponent,
    ).componentInstance as AutoGradingPageComponent;
    expect(page.testFiles().map(file => file.path)).toContain(
      'tests/src/test/java/a/HiddenTest.java',
    );
  });

  describe('a turn budget left unsaved in the execution tab', () => {
    const openExecution = (): AutoGradingPageComponent => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      render([{ path: 'tests/grading.yml', content: 'version: 1\nprofile: java21-junit' }]);
      fixture.componentInstance.selectTab('execution');
      fixture.detectChanges();
      return fixture.debugElement.query(By.directive(AutoGradingPageComponent))
        .componentInstance as AutoGradingPageComponent;
    };
    /** Types a budget in the form of the execution tab, the way the teacher would. */
    const leaveBudgetDirty = (page: AutoGradingPageComponent): void => {
      const form = fixture.debugElement.query(By.directive(AssistantUsageBudgetSectionComponent))
        .componentInstance as unknown as {
        changeMode(mode: string): void;
        changeValue(value: string): void;
      };
      form.changeMode('custom');
      form.changeValue('7');
      fixture.detectChanges();
      expect(page.budgetDirty()).toBe(true);
    };

    it('counts in the header and names the budget in the leave notice', () => {
      const page = openExecution();
      leaveBudgetDirty(page);

      expect(fixture.componentInstance.headerDirty()).toBe(true);
      expect(fixture.componentInstance.headerPending()).toBe(1);
      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      expect(fixture.componentInstance.leaveScope()).toBe('budget');
      fixture.detectChanges();
      expect(document.body.textContent).toContain(
        'Hay un cambio sin guardar en el presupuesto de turnos del asistente.',
      );
      expect(document.body.textContent).toContain('El presupuesto no se guarda solo');
    });

    it('asks before the header exit drops it, and drops it when confirmed', () => {
      const page = openExecution();
      leaveBudgetDirty(page);
      const dropped = vi.spyOn(page, 'cancelBudgetChange');
      // The exit then navigates to the context's destination, which this test bed has no route for.
      const router = TestBed.inject(Router);
      vi.spyOn(router, 'navigate').mockResolvedValue(true);
      vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

      fixture.componentInstance.cancelHeader();
      expect(fixture.componentInstance.discardTarget()).toBe('budget');

      fixture.componentInstance.confirmDiscard();
      expect(dropped).toHaveBeenCalled();
    });

    it('asks too when leaving after a commit', () => {
      const page = openExecution();
      leaveBudgetDirty(page);

      fixture.componentInstance.leaveAfterCommit();

      expect(fixture.componentInstance.discardTarget()).toBe('budget');
    });

    it('names the budget too when the exit drops it together with the files', () => {
      const page = openExecution();
      fixture.componentInstance.editContent('class Main { int changed; }');
      leaveBudgetDirty(page);

      fixture.componentInstance.cancelHeader();
      fixture.detectChanges();

      expect(fixture.componentInstance.discardTarget()).toBe('files');
      expect(document.body.textContent).toContain(
        'También se descarta el cambio del presupuesto de turnos del asistente.',
      );
    });

    it('words the leave notice without saying "files" when the change is a limit', () => {
      const page = openExecution();
      (page as unknown as { onTimeoutChange(value: number): void }).onTimeoutChange(30);
      fixture.detectChanges();

      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      fixture.detectChanges();

      const dialog = document.body.querySelector('generic-confirm-modal')?.textContent ?? '';
      expect(dialog).toContain('Hay cambios sin guardar en el desafío: 1.');
      expect(dialog).not.toContain('en los archivos');
    });

    it('translates the page status again when the language changes', () => {
      const i18n = TestBed.inject(I18nPort);
      const spanish = i18n.t.bind(i18n);
      const english = englishI18n();
      vi.spyOn(i18n, 't').mockImplementation((key, params) =>
        i18n.lang() === 'en' ? english.t(key, params) : spanish(key, params),
      );
      const page = openExecution();
      const form = fixture.debugElement.query(By.directive(AssistantUsageBudgetSectionComponent))
        .componentInstance as unknown as {
        changeMode(mode: string): void;
        changeValue(value: string): void;
      };
      form.changeMode('custom');
      form.changeValue('0');
      fixture.detectChanges();
      vi.spyOn(page, 'saveBudgetChange');
      fixture.componentInstance.saveHeader();
      expect(fixture.componentInstance.saveMessage()).toContain('presupuesto de turnos');

      void i18n.setLang('en');

      expect(fixture.componentInstance.saveMessage()).toBe(
        "The assistant's turn budget has an invalid value: fix it in the execution tab.",
      );
    });

    it('names the budget too in the leave notice when the files changed as well', () => {
      const page = openExecution();
      fixture.componentInstance.editContent('class Main { int changed; }');
      leaveBudgetDirty(page);

      expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
      fixture.detectChanges();

      expect(fixture.componentInstance.leaveScope()).toBe('files');
      expect(document.body.textContent).toContain(
        'También se pierde el cambio del presupuesto de turnos del asistente.',
      );
    });

    it('says why the header Save does not save an invalid budget', () => {
      const page = openExecution();
      const form = fixture.debugElement.query(By.directive(AssistantUsageBudgetSectionComponent))
        .componentInstance as unknown as {
        changeMode(mode: string): void;
        changeValue(value: string): void;
      };
      form.changeMode('custom');
      form.changeValue('0');
      fixture.detectChanges();
      const saved = vi.spyOn(page, 'saveBudgetChange');

      fixture.componentInstance.saveHeader();

      expect(saved).not.toHaveBeenCalled();
      expect(fixture.componentInstance.saveMessage()).toBe(
        'El presupuesto de turnos del asistente tiene un valor inválido: corregilo en «Ejecución y límites».',
      );
      expect(fixture.componentInstance.activeTab()).toBe('execution');
    });

    it('is saved by the header Save, alone when nothing else changed', () => {
      const page = openExecution();
      leaveBudgetDirty(page);
      const saved = vi.spyOn(page, 'saveBudgetChange').mockImplementation(() => undefined);

      fixture.componentInstance.saveHeader();

      expect(saved).toHaveBeenCalledTimes(1);
    });
  });

  it('holds the navigation back while the turn budget of the execution tab is being saved', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    fixture.componentRef.setInput('challengeId', 'challenge-1');
    render([{ path: 'tests/grading.yml', content: 'version: 1\nprofile: java21-junit' }]);
    fixture.componentInstance.selectTab('execution');
    fixture.detectChanges();
    const page = fixture.debugElement.query(By.directive(AutoGradingPageComponent))
      .componentInstance as AutoGradingPageComponent;
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);

    page.budgetSaving.set(true);

    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);
    expect(fixture.componentInstance.canLeave('/courses')).toBe(false);
    expect(fixture.componentInstance.leaveScope()).toBe('saving');
    fixture.componentInstance.cancelLeave();
    page.budgetSaving.set(false);
    expect(fixture.componentInstance.canLeave('/courses')).toBe(true);
  });

  it('shows a callout in the execution tab when tests/grading.yml does not exist and does not create files', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    const initialFiles = [{ path: 'Main.java', content: 'class Main {}' }];
    render(initialFiles);

    fixture.componentInstance.selectTab('execution');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const executionPanel = host.querySelector<HTMLElement>('.execution-panel')!;
    expect(executionPanel).not.toBeNull();
    expect(executionPanel.querySelector('generic-callout')).not.toBeNull();
    expect(executionPanel.querySelector('app-auto-grading-page')).toBeNull();
    expect(fixture.componentInstance.draftFiles()).toEqual(initialFiles);
  });

  it('keeps Save focusable and explains the grading block in a tooltip without saving', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'Main.java', content: 'class Main {}' },
      { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
    ]);
    autoGradingCanSaveSignal.set(false);
    autoGradingSaveReasonSignal.set(
      'Las pruebas suman 90 puntos. Sumá 10 puntos para poder guardar.',
    );
    try {
      fixture.componentInstance.editContent('class Main { int x; }');
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const save = host.querySelector<HTMLButtonElement>('.save-button')!;
      const tooltipHost = save.closest<HTMLElement>('generic-tooltip');

      expect(tooltipHost).not.toBeNull();
      expect(tooltipHost?.closest('.action-group-save')).not.toBeNull();
      if (!tooltipHost) throw new Error('Expected the Save tooltip');
      expect(save.closest('generic-tooltip')).toBe(tooltipHost);
      expect(save.disabled).toBe(false);
      expect(save.hasAttribute('title')).toBe(false);
      expect(host.querySelector('#save-hint')).toBeNull();
      expect(host.querySelector('[data-testid="save-disabled-reason"]')).toBeNull();
      expect(save.textContent).not.toContain('Sumá 10 puntos');
      expect(tooltipOf(tooltipHost)).toBeNull();

      save.focus();
      fixture.detectChanges();
      expect(document.activeElement).toBe(save);
      const focusedTooltip = tooltipOf(tooltipHost);
      expect(focusedTooltip).not.toBeNull();
      expect(focusedTooltip?.textContent).toContain('Sumá 10 puntos');
      expect(save.getAttribute('aria-describedby')).toBe(focusedTooltip!.id);

      save.blur();
      fixture.detectChanges();
      expect(tooltipOf(tooltipHost)).toBeNull();

      tooltipHost.dispatchEvent(new MouseEvent('mouseenter'));
      fixture.detectChanges();
      expect(tooltipOf(tooltipHost)?.textContent).toContain('Sumá 10 puntos');

      save.click();
      fixture.detectChanges();
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(document.body.querySelector('generic-modal .save-prompt')).toBeNull();
    } finally {
      autoGradingCanSaveSignal.set(true);
      autoGradingSaveReasonSignal.set(null);
    }
  });

  it('editing profile and limits through the execution tab patches tests/grading.yml without losing suites or other yaml contents', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    const initialYaml = [
      'schemaVersion: 1',
      'profile: java21-junit',
      'limits:',
      '  timeoutSec: 120',
      '  memoryMb: 1024',
      'suites:',
      '  - id: suite-1',
      '    name: Public Suites',
    ].join('\n');
    render([
      { path: 'tests/grading.yml', content: initialYaml },
      { path: 'Main.java', content: 'class Main {}' },
    ]);

    fixture.componentInstance.selectTab('execution');
    fixture.detectChanges();

    const autoGrading = fixture.debugElement.query(By.directive(AutoGradingPageComponent))
      .componentInstance as AutoGradingPageComponent;

    autoGrading.onProfileChange('python3-pytest');
    autoGrading.onTimeoutChange(30);
    autoGrading.onMemoryChange(256);
    fixture.detectChanges();

    const gradingDraft = fixture.componentInstance
      .draftFiles()
      .find(file => file.path === 'tests/grading.yml');

    expect(gradingDraft).toBeDefined();
    expect(gradingDraft?.content).toContain('profile: python3-pytest');
    expect(gradingDraft?.content).toContain('timeoutSec: 30');
    expect(gradingDraft?.content).toContain('memoryMb: 256');
    expect(gradingDraft?.content).toContain('suites:');
    expect(gradingDraft?.content).toContain('- id: suite-1');
    expect(gradingDraft?.content).toContain('name: Public Suites');
    expect(fixture.componentInstance.isDirty()).toBe(true);

    saveWithPrompt();
    expectSynced(
      [
        { path: 'tests/grading.yml', content: gradingDraft!.content },
        { path: 'Main.java', content: 'class Main {}' },
      ],
      [],
    );
  });

  it('blocks saving the files while the grading.yml is invalid and shows the reason', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    fixture.componentInstance.editContent('class Main { int x; }', 'Main.java');
    autoGradingCanSaveSignal.set(false);
    autoGradingSaveReasonSignal.set('Hay errores en las pruebas configuradas.');
    try {
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(fixture.componentInstance.canSave()).toBe(false);
      const save = host.querySelector<HTMLButtonElement>('button.save-button')!;
      expect(host.querySelector('[data-testid="save-disabled-reason"]')).toBeNull();
      save.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();
      expect(tooltipOf(save)?.textContent).toContain('Hay errores en las pruebas configuradas.');
      fixture.componentInstance.saveHeader();
      expect(api.syncTemplate).not.toHaveBeenCalled();

      autoGradingCanSaveSignal.set(true);
      autoGradingSaveReasonSignal.set(null);
      fixture.detectChanges();
      expect(fixture.componentInstance.canSave()).toBe(true);
      expect(tooltipOf(save)).toBeNull();
    } finally {
      autoGradingCanSaveSignal.set(true);
      autoGradingSaveReasonSignal.set(null);
    }
  });

  it('does not block saving the files for a teacher who cannot configure the auto-grading', () => {
    canConfigureAutoGrading.set(false);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    fixture.componentInstance.editContent('class Main { int x; }', 'Main.java');
    autoGradingCanSaveSignal.set(false);
    autoGradingSaveReasonSignal.set('Hay errores en las pruebas configuradas.');
    try {
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(fixture.componentInstance.canSave()).toBe(true);
      expect(host.querySelector('[data-testid="save-disabled-reason"]')).toBeNull();
      const save = host.querySelector<HTMLButtonElement>('.action-group-save button.save-button')!;
      save.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
      fixture.detectChanges();
      expect(tooltipOf(save)).toBeNull();
      saveWithPrompt();
      expect(api.syncTemplate).toHaveBeenCalledTimes(1);
    } finally {
      autoGradingCanSaveSignal.set(true);
      autoGradingSaveReasonSignal.set(null);
      canConfigureAutoGrading.set(true);
    }
  });

  it('allows selecting execution tab only when configureAutoGrading permission is granted', () => {
    canConfigureAutoGrading.set(false);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    expect(fixture.componentInstance.activeTab()).toBe('content');

    fixture.componentInstance.selectTab('execution');
    expect(fixture.componentInstance.activeTab()).toBe('content');

    canConfigureAutoGrading.set(true);
    fixture.componentInstance.selectTab('execution');
    expect(fixture.componentInstance.activeTab()).toBe('execution');
  });

  it('does not render execution panel in DOM when configureAutoGrading permission is missing', () => {
    canConfigureAutoGrading.set(false);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.execution-panel')).toBeNull();
    expect(host.querySelector('app-auto-grading-page')).toBeNull();
  });

  it('preserves the execution panel and AutoGradingPageComponent instance across tab switches without destroying it', () => {
    canConfigureAutoGrading.set(true);
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([
      { path: 'tests/grading.yml', content: 'schemaVersion: 1\nprofile: java21-junit\n' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    const host = fixture.nativeElement as HTMLElement;
    const initialInstance = fixture.debugElement.query(By.directive(AutoGradingPageComponent))
      ?.componentInstance as AutoGradingPageComponent | undefined;
    expect(initialInstance).toBeDefined();

    const executionPanel = host.querySelector<HTMLElement>('.execution-panel')!;
    expect(executionPanel.hidden).toBe(true);

    fixture.componentInstance.selectTab('execution');
    fixture.detectChanges();
    expect(executionPanel.hidden).toBe(false);

    fixture.componentInstance.selectTab('content');
    fixture.detectChanges();
    expect(executionPanel.hidden).toBe(true);

    const afterSwitchInstance = fixture.debugElement.query(By.directive(AutoGradingPageComponent))
      ?.componentInstance as AutoGradingPageComponent | undefined;
    expect(afterSwitchInstance).toBe(initialInstance);
  });
  it('opens a JavaScript template with its source selected and uses its test templates', () => {
    challenge.language = 'JAVASCRIPT';
    try {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([
        { path: 'package.json', content: '{}' },
        { path: 'src/index.js', content: 'export const answer = 42;' },
        { path: 'visible/index.test.js', content: 'test' },
        { path: 'tests/hidden/index.spec.js', content: 'test' },
      ]);
      const page = fixture.componentInstance;
      expect(page.selectedPath()).toBe('src/index.js');
      expect(page.languageForPath('src/index.js')).toBe('javascript');
      page.beginCreation('template');
      page.chooseTemplate('private-test');
      page.newName.set('addition.test.js');
      page.createEntry();
      expect(
        page.draftFiles().find(file => file.path === 'tests/hidden/addition.test.js')?.content,
      ).toContain("'../src/index.js'");
    } finally {
      challenge.language = 'JAVA';
    }
  });

  it('renders the explorer toolbar as icon-only buttons with an accessible name and a tooltip', () => {
    fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
    render([]);

    const buttons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.explorer-actions button',
      ),
    );
    expect(buttons.map(button => button.getAttribute('aria-label'))).toEqual([
      'Crear archivo',
      'Crear carpeta',
      'Crear a partir de template',
      'Agregar componente',
      'Deshacer agregar componente (no hay nada para deshacer)',
      'Cargar desafío de ejemplo',
      'Contraer explorador de archivos',
    ]);
    for (const button of buttons) {
      expect(button.textContent?.trim()).toBe('');
      expect(button.title).not.toBe('');
      expect(button.querySelector('i.codicon')).not.toBeNull();
    }
  });

  describe('add component', () => {
    const intent = {
      technologyId: 'angular',
      function: 'FRONTEND' as const,
      name: 'web-2',
      rootPath: 'components/web-2',
    };
    const COMPOSITION = '.tpi/composition.json';
    const preview = (answer: unknown): ComponentAddStore => {
      const store = fixture.componentInstance.componentAdd;
      vi.spyOn(store, 'preview').mockReturnValue(of(answer as ScaffoldPreviewWire));
      vi.spyOn(fixture.componentInstance, 'componentAddUnavailable').mockReturnValue(null);
      vi.spyOn(store, 'refresh').mockImplementation(() => undefined);
      return store;
    };

    it('merges a proposal into the draft without a Git write and keeps the other files', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([
        { path: 'Main.java', content: 'class Main {}' },
        { path: COMPOSITION, content: '{}' },
      ]);
      preview({
        status: 'PROPOSED',
        proposedFiles: [
          { path: COMPOSITION, content: '{"components":2}' },
          { path: 'components/web-2/package.json', content: '{}' },
        ],
        proposedDeletedPaths: [],
      });
      const syncCalls = api.syncTemplate.mock.calls.length;

      fixture.componentInstance.addComponent(intent);

      const files = fixture.componentInstance.draftFiles();
      expect(files.find(file => file.path === COMPOSITION)?.content).toBe('{"components":2}');
      expect(files.map(file => file.path)).toContain('components/web-2/package.json');
      expect(files.find(file => file.path === 'Main.java')?.content).toBe('class Main {}');
      expect(api.syncTemplate.mock.calls.length).toBe(syncCalls);
      expect(fixture.componentInstance.componentAddOpen()).toBe(false);
    });

    describe('moving the original project', () => {
      const move = {
        status: 'PROPOSED',
        proposedFiles: [
          { path: COMPOSITION, content: '{"components":2}' },
          { path: 'components/api/src/Main.java', content: 'edited' },
          { path: 'components/api/tests/hidden/T.java', content: 'private' },
          { path: 'components/web-2/package.json', content: '{}' },
        ],
        proposedDeletedPaths: ['src/Main.java', 'tests/hidden/T.java'],
      };
      const draft = [
        { path: 'src/Main.java', content: 'edited' },
        { path: 'tests/hidden/T.java', content: 'private' },
        { path: 'README.md', content: '# kept' },
        { path: COMPOSITION, content: '{}' },
      ];

      it('removes the moved paths, adds the moved files and saves the old paths as deleted', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(draft);
        const store = preview(move);

        fixture.componentInstance.addComponent(intent);

        const sent = vi.mocked(store.preview).mock.calls[0][2];
        expect(sent.map(file => file.path)).toEqual(draft.map(file => file.path));
        const paths = fixture.componentInstance.draftFiles().map(file => file.path);
        expect(paths).not.toContain('src/Main.java');
        expect(paths).not.toContain('tests/hidden/T.java');
        expect(paths).toEqual(
          expect.arrayContaining([
            'README.md',
            'components/api/src/Main.java',
            'components/api/tests/hidden/T.java',
            'components/web-2/package.json',
          ]),
        );

        saveWithPrompt();
        expectSynced(
          [
            { path: 'README.md', content: '# kept' },
            { path: COMPOSITION, content: '{"components":2}' },
            { path: 'components/api/src/Main.java', content: 'edited' },
            { path: 'components/api/tests/hidden/T.java', content: 'private' },
            { path: 'components/web-2/package.json', content: '{}' },
          ],
          ['src/Main.java', 'tests/hidden/T.java'],
        );
      });

      it('tells the professor, without blocking, that the project moved', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(draft);
        preview(move);

        fixture.componentInstance.addComponent(intent);

        expect(fixture.componentInstance.componentAddOpen()).toBe(false);
        expect(toast.show).toHaveBeenCalledWith(
          'info',
          expect.any(String),
          expect.stringContaining('movió a su propia carpeta'),
          expect.any(Number),
        );
      });

      it('does not announce a move for a proposal that only adds files', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(draft);
        preview({ ...move, proposedDeletedPaths: [] });

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).not.toHaveBeenCalledWith(
          'info',
          expect.any(String),
          expect.stringContaining('movió'),
          expect.any(Number),
        );
      });

      it('discards the proposal when a file it moves was edited while it was pending', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(draft);
        const pending = new Subject<ScaffoldPreviewWire>();
        vi.spyOn(fixture.componentInstance.componentAdd, 'preview').mockReturnValue(pending);
        vi.spyOn(fixture.componentInstance, 'componentAddUnavailable').mockReturnValue(null);
        fixture.componentInstance.openComponentAdd();
        fixture.componentInstance.addComponent(intent);

        fixture.componentInstance.draftFiles.update(files =>
          files.map(file => (file.path === 'src/Main.java' ? { ...file, content: 'newer' } : file)),
        );
        pending.next(move as ScaffoldPreviewWire);

        const files = fixture.componentInstance.draftFiles();
        expect(files.find(file => file.path === 'src/Main.java')?.content).toBe('newer');
        expect(files.map(file => file.path)).not.toContain('components/api/src/Main.java');
        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          expect.stringContaining('borrador cambió'),
          8000,
        );
      });

      const diagnostics: readonly (readonly [string, string])[] = [
        ['ROOT_MOVE_UNSAVED_FILES', 'Guardá tu borrador primero'],
        ['ROOT_PATH_CONFLICT', 'esa carpeta ya existe'],
        ['GRADING_PROFILE_MISMATCH', 'configuración de corrección'],
        ['GRADING_COMPONENT_STACK_REQUIRED', 'no tiene stack'],
        ['GRADING_COMPONENT_STACKS_NOT_DISPATCHED', 'perfiles distintos'],
        ['COMPOSITION_COMPONENT_ROOT_INVALID', 'composición'],
      ];
      for (const [code, text] of diagnostics) {
        it(`explains the ${code} diagnostic and keeps the draft`, () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(draft);
          preview({ status: 'REJECTED', diagnostics: [{ code, repairable: true }] });

          fixture.componentInstance.addComponent(intent);

          expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
            'src/Main.java',
          );
          expect(toast.show).toHaveBeenCalledWith(
            'warning',
            expect.any(String),
            expect.stringContaining(text),
            8000,
          );
        });
      }
    });

    describe('evaluation document', () => {
      const EVALUATION = 'tests/composition-evaluation.json';

      it('replaces the draft evaluation with the proposed one and saves it', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
          { path: EVALUATION, content: '{"selected":["api"]}' },
        ]);
        const store = preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: EVALUATION, content: '{"selected":["api","worker"]}' },
            { path: 'worker/pom.xml', content: '<project/>' },
          ],
        });

        fixture.componentInstance.addComponent({
          ...intent,
          technologyId: 'java',
          function: 'BACKEND',
          name: 'worker',
          rootPath: 'worker',
        });

        const draftSent = vi.mocked(store.preview).mock.calls[0][2];
        expect(draftSent.find(file => file.path === EVALUATION)?.content).toBe(
          '{"selected":["api"]}',
        );
        expect(fixture.componentInstance.componentAddDiagnostics()).toEqual([]);
        const files = fixture.componentInstance.draftFiles();
        expect(files.filter(file => file.path === EVALUATION)).toEqual([
          { path: EVALUATION, content: '{"selected":["api","worker"]}' },
        ]);
        expect(files.map(file => file.path)).toContain('worker/pom.xml');

        saveWithPrompt();
        expectSynced(
          [
            { path: 'Main.java', content: 'class Main {}' },
            { path: COMPOSITION, content: '{"components":2}' },
            { path: EVALUATION, content: '{"selected":["api","worker"]}' },
            { path: 'worker/pom.xml', content: '<project/>' },
          ],
          [],
        );
      });

      it('adds the proposed evaluation when the draft has none yet', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: COMPOSITION, content: '{}' }]);
        preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: EVALUATION, content: '{"selected":["worker"]}' },
          ],
        });

        fixture.componentInstance.addComponent(intent);

        expect(
          fixture.componentInstance.draftFiles().find(file => file.path === EVALUATION)?.content,
        ).toBe('{"selected":["worker"]}');
      });

      it('discards the proposal when the draft evaluation changed while it was pending', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: COMPOSITION, content: '{}' },
          { path: EVALUATION, content: 'sent' },
        ]);
        const pending = new Subject<ScaffoldPreviewWire>();
        vi.spyOn(fixture.componentInstance.componentAdd, 'preview').mockReturnValue(pending);
        vi.spyOn(fixture.componentInstance, 'componentAddUnavailable').mockReturnValue(null);
        fixture.componentInstance.openComponentAdd();
        fixture.componentInstance.addComponent(intent);

        fixture.componentInstance.draftFiles.update(files =>
          files.map(file => (file.path === EVALUATION ? { ...file, content: 'edited' } : file)),
        );
        pending.next({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: EVALUATION, content: 'theirs' },
            { path: 'components/web-2/package.json', content: '{}' },
          ],
        });

        const files = fixture.componentInstance.draftFiles();
        expect(files.find(file => file.path === EVALUATION)?.content).toBe('edited');
        expect(files.find(file => file.path === COMPOSITION)?.content).toBe('{}');
        expect(files.map(file => file.path)).not.toContain('components/web-2/package.json');
        expect(fixture.componentInstance.componentAddOpen()).toBe(true);
        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          expect.stringContaining('borrador cambió'),
          8000,
        );
      });
    });

    describe('warnings of the proposal', () => {
      it('adds the component and says it is not selected for evaluation, without blocking', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: COMPOSITION, content: '{}' }]);
        preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: 'components/web-2/package.json', content: '{}' },
          ],
          warnings: [
            { code: 'COMPONENT_NOT_SELECTED', componentId: 'web-2', message: 'raw backend text' },
          ],
        });

        fixture.componentInstance.addComponent(intent);

        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
          'components/web-2/package.json',
        );
        expect(fixture.componentInstance.componentAddOpen()).toBe(false);
        expect(toast.show).toHaveBeenCalledWith(
          'success',
          expect.any(String),
          expect.any(String),
          6000,
        );
        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          spanishI18n().t('practicalAuthoringV2.componentAdd.warnings.componentNotSelected', {
            component: 'web-2',
          }),
          8000,
        );
        const texts = toast.show.mock.calls.map(call => String(call[2]));
        expect(texts.some(text => text.includes('raw backend text'))).toBe(false);
      });

      it('says the binary files of the moved project stayed in place', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: COMPOSITION, content: '{}' }]);
        preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: 'components/web-2/package.json', content: '{}' },
          ],
          warnings: [{ code: 'ROOT_MOVE_BINARY_FILES_LEFT', componentId: null, message: 'raw' }],
        });

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          expect.stringContaining('archivos binarios'),
          8000,
        );
      });

      it('says a generic warning for a code it has no text for', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: COMPOSITION, content: '{}' }]);
        preview({
          status: 'PROPOSED',
          proposedFiles: [{ path: 'components/web-2/package.json', content: '{}' }],
          warnings: [{ code: 'SOMETHING_NEW', componentId: 'web-2', message: 'raw backend text' }],
        });

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          spanishI18n().t('practicalAuthoringV2.componentAdd.warnings.generic', {
            component: 'web-2',
          }),
          8000,
        );
      });

      it('shows no warning when the proposal has none', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: COMPOSITION, content: '{}' }]);
        preview({
          status: 'PROPOSED',
          proposedFiles: [{ path: 'components/web-2/package.json', content: '{}' }],
        });

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).not.toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          expect.any(String),
          expect.any(Number),
        );
      });
    });

    describe('a component that scores only with its starter test', () => {
      const STARTER = 'tests/components/web-2/hidden/web-2-starter.test.ts';
      const STARTER_CONTENT = "test('starter', () => expect(true).toBe(true));";
      const starterProposal = {
        status: 'PROPOSED',
        proposedFiles: [
          { path: COMPOSITION, content: '{"components":2}' },
          { path: 'components/web-2/package.json', content: '{}' },
          { path: STARTER, content: STARTER_CONTENT },
          { path: 'tests/grading.yml', content: 'suites: [web-2-starter]' },
        ],
        warnings: [
          {
            code: 'COMPONENT_STARTER_ONLY',
            componentId: 'web-2',
            repairable: true,
            message: 'raw backend text',
          },
        ],
      };
      const begin = (): ComponentAddStore => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
        ]);
        const store = preview(starterProposal);
        fixture.componentInstance.addComponent(intent);
        fixture.detectChanges();
        return store;
      };
      const confirmModalText = (): string =>
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="starter-only-confirm"]')
          ?.textContent ?? '';

      it('says, with its own text, that the component scores only with its starter', () => {
        begin();

        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          spanishI18n().t('practicalAuthoringV2.componentAdd.warnings.componentStarterOnly', {
            component: 'web-2',
          }),
          8000,
        );
        const texts = toast.show.mock.calls.map(call => String(call[2]));
        expect(texts.some(text => text.includes('raw backend text'))).toBe(false);
      });

      it('asks before saving while the starter is unchanged, and cancel saves nothing', () => {
        begin();

        fixture.componentInstance.saveHeader();
        fixture.detectChanges();

        expect(fixture.componentInstance.starterOnlyConfirm()).toEqual(['web-2']);
        expect(fixture.componentInstance.savePromptOpen()).toBe(false);
        expect(confirmModalText()).toContain(
          spanishI18n().t('practicalAuthoringV2.componentAdd.starterOnly.messageOne', {
            name: 'web-2',
          }),
        );
        expect(confirmModalText()).toContain('Guardar igual');

        fixture.componentInstance.cancelStarterOnlySave();
        fixture.detectChanges();

        expect(fixture.componentInstance.starterOnlyConfirm()).toBeNull();
        expect(fixture.componentInstance.savePromptOpen()).toBe(false);
        expect(api.syncTemplate).not.toHaveBeenCalled();
      });

      it('saves through the commit message after the confirmation', () => {
        begin();

        fixture.componentInstance.saveHeader();
        fixture.componentInstance.confirmStarterOnlySave();
        fixture.detectChanges();

        expect(fixture.componentInstance.starterOnlyConfirm()).toBeNull();
        expect(fixture.componentInstance.savePromptOpen()).toBe(true);
        expect(api.syncTemplate).not.toHaveBeenCalled();
        fixture.componentInstance.commitMessage.set(TEST_COMMIT_MESSAGE);
        fixture.componentInstance.confirmSave();
        fixture.detectChanges();

        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
        const sentFiles = api.syncTemplate.mock.calls[0][0];
        expect(sentFiles.map(file => file.path)).toContain(STARTER);
        // A saved draft forgets the record: nothing is asked again.
        expect(fixture.componentInstance.starterOnlyComponents()).toEqual([]);
      });

      it('does not ask after the starter was edited', () => {
        begin();
        fixture.componentInstance.draftFiles.update(files =>
          files.map(file =>
            file.path === STARTER ? { ...file, content: "test('real', () => {});" } : file,
          ),
        );

        saveWithPrompt();

        expect(fixture.componentInstance.starterOnlyConfirm()).toBeNull();
        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      });

      it('does not ask after the starter was deleted', () => {
        begin();
        fixture.componentInstance.draftFiles.update(files =>
          files.filter(file => file.path !== STARTER),
        );

        saveWithPrompt();

        expect(fixture.componentInstance.starterOnlyConfirm()).toBeNull();
        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      });

      it('undo removes the record of the starter', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
        ]);
        const store = preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: 'components/api-2/pom.xml', content: '<project/>' },
          ],
        });
        fixture.componentInstance.addComponent({ ...intent, name: 'api-2', rootPath: 'api-2' });
        vi.mocked(store.preview).mockReturnValue(of(starterProposal as ScaffoldPreviewWire));
        fixture.componentInstance.addComponent(intent);
        expect(fixture.componentInstance.starterOnlyComponents()).toEqual(['web-2']);

        fixture.componentInstance.undoComponentAdd();

        expect(fixture.componentInstance.starterOnlyComponents()).toEqual([]);
        saveWithPrompt();
        expect(fixture.componentInstance.starterOnlyConfirm()).toBeNull();
        expect(api.syncTemplate).toHaveBeenCalledTimes(1);
      });

      it('forgets the record when the changes are discarded', () => {
        begin();

        fixture.componentInstance.cancelChanges();

        expect(fixture.componentInstance.starterOnlyComponents()).toEqual([]);
      });
    });

    describe('a dialog that opens again', () => {
      const ASPNET: WebStackOption = {
        id: 'csharp-aspnet-core',
        technologyId: 'csharp',
        technology: 'C#',
        framework: 'aspnet-core',
        persistence: null,
        available: true,
        reasonCode: null,
      };
      const dialogRoot = (): HTMLElement => {
        const found = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
          'app-component-add-dialog',
        );
        if (!found) throw new Error('the add-component dialog is not rendered');
        return found;
      };
      const technologyRadio = (id: string): HTMLInputElement => {
        const found = dialogRoot().querySelector<HTMLInputElement>(
          `input[name="component-add-technology"][value="${id}"]`,
        );
        if (!found) throw new Error(`no technology "${id}"`);
        return found;
      };
      const pickedTechnology = (): string | undefined =>
        dialogRoot().querySelector<HTMLInputElement>(
          'input[name="component-add-technology"]:checked',
        )?.value;
      const addButton = (): HTMLButtonElement => {
        const found = [...dialogRoot().querySelectorAll('button')].find(candidate =>
          candidate.textContent?.includes('Agregar'),
        );
        if (!found) throw new Error('no add button');
        return found;
      };

      it('starts from the defaults after a C# stack was added, and sends the Java pick without a stack', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
        ]);
        const store = preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{}' },
            { path: 'api-2/Program.cs', content: '' },
          ],
        });
        vi.spyOn(store, 'technologies').mockReturnValue([
          { id: 'java', name: 'Java', functions: ['BACKEND'], available: true, reason: null },
          { id: 'csharp', name: 'C#', functions: ['BACKEND'], available: true, reason: null },
        ]);
        vi.spyOn(store, 'stackOptions').mockReturnValue([ASPNET]);

        fixture.componentInstance.openComponentAdd();
        fixture.detectChanges();
        technologyRadio('csharp').click();
        fixture.detectChanges();
        const aspnet = dialogRoot().querySelector<HTMLInputElement>(
          `app-web-stack-chips input[value="${ASPNET.id}"]`,
        );
        aspnet?.click();
        fixture.detectChanges();
        expect(pickedTechnology()).toBe('csharp');
        addButton().click();
        fixture.detectChanges();
        expect(fixture.componentInstance.componentAddOpen()).toBe(false);
        // A closed dialog keeps no state for the next open: it is not there at all.
        expect(
          (fixture.nativeElement as HTMLElement).querySelector('app-component-add-dialog'),
        ).toBeNull();
        expect(vi.mocked(store.preview).mock.calls[0][0]).toMatchObject({
          technologyId: 'csharp',
          stackId: ASPNET.id,
        });
        // A component added with a stack is an HTTP service for the limit, before the save.
        expect(store.addedComponents().map(component => component.httpService)).toEqual([true]);

        fixture.componentInstance.openComponentAdd();
        fixture.detectChanges();

        expect(pickedTechnology()).toBe('java');
        // Java has no stack on offer here, and the C# pick of the first add is not remembered.
        expect(dialogRoot().querySelector('app-web-stack-chips')).toBeNull();

        addButton().click();
        const intent = vi.mocked(store.preview).mock.calls[1][0];
        expect(intent.technologyId).toBe('java');
        expect('stackId' in intent).toBe(false);
        const request = toScaffoldPreviewRequest(intent, [], []);
        expect(request.intent.technologyId).toBe('java');
        expect('stackId' in request).toBe(false);
      });

      it('reads the composition status again on every open', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }], { compositionVersion: 1 });
        const store = fixture.componentInstance.componentAdd;
        const reread = vi.spyOn(store, 'refreshStatus');

        fixture.componentInstance.openComponentAdd();
        fixture.componentInstance.closeComponentAdd();
        fixture.componentInstance.openComponentAdd();

        expect(reread).toHaveBeenCalledTimes(2);
      });
    });

    describe('first composition of a new draft', () => {
      const initial = (answer: unknown): { store: ComponentAddStore; first: MockInstance } => {
        const store = preview({
          status: 'PROPOSED',
          proposedFiles: [{ path: 'components/web-2/package.json', content: '{}' }],
        });
        vi.spyOn(store, 'needsInitial').mockReturnValue(true);
        const first = vi
          .spyOn(store, 'initialPreview')
          .mockReturnValue(of(answer as ScaffoldPreviewWire));
        return { store, first };
      };

      it('proposes the composition first, then previews the component against the updated draft', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        const { store, first } = initial({
          status: 'PROPOSED',
          proposedFiles: [{ path: COMPOSITION, content: '{"components":1}' }],
        });
        const syncCalls = api.syncTemplate.mock.calls.length;

        fixture.componentInstance.addComponent(intent);

        expect(first).toHaveBeenCalledTimes(1);
        const draftSeenByScaffold = vi.mocked(store.preview).mock.calls[0][2];
        expect(draftSeenByScaffold.find(file => file.path === COMPOSITION)?.content).toBe(
          '{"components":1}',
        );
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
          'components/web-2/package.json',
        );
        expect(api.syncTemplate.mock.calls.length).toBe(syncCalls);
      });

      it('never calls the scaffold preview and keeps the draft when the backend refuses a legacy draft', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        const { store } = initial({
          status: 'REJECTED',
          diagnostics: [{ code: 'COMPOSITION_ABSENT_LEGACY', repairable: false }],
        });
        fixture.componentInstance.addComponent(intent);

        expect(store.preview).not.toHaveBeenCalled();
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual([
          'Main.java',
        ]);
        expect(fixture.componentInstance.componentAddBusy()).toBe(false);
        expect(toast.show).toHaveBeenCalledWith(
          'error',
          expect.any(String),
          expect.stringContaining('diseño original'),
          8000,
        );
      });

      it('reads the status again and adds the component when the composition already exists', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        const { store, first } = initial({
          status: 'REJECTED',
          diagnostics: [{ code: 'COMPOSITION_ALREADY_PRESENT', repairable: false }],
        });

        fixture.componentInstance.addComponent(intent);

        expect(first).toHaveBeenCalledTimes(1);
        expect(store.refresh).toHaveBeenCalled();
        expect(store.preview).toHaveBeenCalledTimes(1);
        expect(vi.mocked(store.preview).mock.calls[0][2]).toEqual([
          { path: 'Main.java', content: 'class Main {}' },
        ]);
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
          'components/web-2/package.json',
        );
        expect(toast.show).not.toHaveBeenCalledWith(
          'error',
          expect.any(String),
          expect.any(String),
          8000,
        );
      });

      it('explains a stack the first composition cannot represent and keeps the draft', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        const { store } = initial({
          status: 'REJECTED',
          diagnostics: [{ code: 'STACK_NOT_REPRESENTABLE', repairable: false }],
        });
        fixture.componentInstance.addComponent(intent);

        expect(store.preview).not.toHaveBeenCalled();
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual([
          'Main.java',
        ]);
        expect(toast.show).toHaveBeenCalledWith(
          'error',
          expect.any(String),
          expect.stringContaining('no se puede describir como componentes'),
          8000,
        );
      });

      it('explains a second HTTP service refused before the first composition, and how to repair it', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        const { store } = initial({
          status: 'REJECTED',
          diagnostics: [{ code: 'STACK_MULTI_SERVICE_UNAVAILABLE', repairable: true }],
        });
        fixture.componentInstance.addComponent(intent);

        expect(store.preview).not.toHaveBeenCalled();
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual([
          'Main.java',
        ]);
        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          expect.stringContaining('máximo de servicios HTTP'),
          8000,
        );
      });

      it('rebases on a stale baseline before the first composition and leaves the dialog open', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        fixture.componentInstance.openComponentAdd();
        const { store } = initial({
          status: 'REJECTED',
          diagnostics: [{ code: 'BASELINE_STALE', repairable: true }],
        });
        const verify = vi
          .spyOn(fixture.componentInstance, 'verifyBaseline')
          .mockImplementation(() => undefined);

        fixture.componentInstance.addComponent(intent);

        expect(verify).toHaveBeenCalled();
        expect(store.refresh).toHaveBeenCalled();
        expect(fixture.componentInstance.componentAddOpen()).toBe(true);
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual([
          'Main.java',
        ]);
      });

      it('asks for the first composition once and builds the next add on the unsaved copy', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'Main.java', content: 'class Main {}' }]);
        const { store, first } = initial({
          status: 'PROPOSED',
          proposedFiles: [{ path: COMPOSITION, content: '{"components":1}' }],
        });

        fixture.componentInstance.addComponent(intent);
        vi.mocked(store.preview).mockReturnValue(
          of({
            status: 'PROPOSED',
            proposedFiles: [
              { path: COMPOSITION, content: '{"components":2}' },
              { path: 'components/api-2/pom.xml', content: '<project/>' },
            ],
          } as ScaffoldPreviewWire),
        );
        fixture.componentInstance.addComponent({
          ...intent,
          technologyId: 'java',
          function: 'BACKEND',
          name: 'api-2',
          rootPath: 'components/api-2',
        });

        // The backend still reads ABSENT until the save, but the draft already carries the document.
        expect(store.needsInitial()).toBe(true);
        expect(first).toHaveBeenCalledTimes(1);
        expect(store.preview).toHaveBeenCalledTimes(2);
        const secondDraft = vi.mocked(store.preview).mock.calls[1][2];
        expect(secondDraft.find(file => file.path === COMPOSITION)?.content).toBe(
          '{"components":1}',
        );
        const files = fixture.componentInstance.draftFiles();
        expect(files.find(file => file.path === COMPOSITION)?.content).toBe('{"components":2}');
        expect(files.map(file => file.path)).toContain('components/api-2/pom.xml');
      });

      it('never overwrites a draft file with other content and asks for no component', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: 'tests/composition-evaluation.json', content: 'mine' },
        ]);
        fixture.componentInstance.openComponentAdd();
        const { store } = initial({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":1}' },
            { path: 'tests/composition-evaluation.json', content: 'theirs' },
          ],
        });

        fixture.componentInstance.addComponent(intent);

        expect(store.preview).not.toHaveBeenCalled();
        expect(fixture.componentInstance.draftFiles()).toEqual([
          { path: 'Main.java', content: 'class Main {}' },
          { path: 'tests/composition-evaluation.json', content: 'mine' },
        ]);
        expect(fixture.componentInstance.componentAddOpen()).toBe(true);
        expect(fixture.componentInstance.componentAddBusy()).toBe(false);
        expect(toast.show).toHaveBeenCalledWith(
          'error',
          expect.any(String),
          expect.stringContaining('No se cambió nada'),
          8000,
        );
      });

      it('keeps a draft file the first composition proposes with the same content', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'tests/composition-evaluation.json', content: '{}' }]);
        const { store } = initial({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":1}' },
            { path: 'tests/composition-evaluation.json', content: '{}' },
          ],
        });

        fixture.componentInstance.addComponent(intent);

        expect(store.preview).toHaveBeenCalledTimes(1);
        expect(
          fixture.componentInstance
            .draftFiles()
            .filter(file => file.path === 'tests/composition-evaluation.json'),
        ).toEqual([{ path: 'tests/composition-evaluation.json', content: '{}' }]);
      });

      it('skips the initial preview for a composition that already exists', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: COMPOSITION, content: '{}' }]);
        const store = preview({
          status: 'PROPOSED',
          proposedFiles: [{ path: 'x/y', content: '' }],
        });
        vi.spyOn(store, 'needsInitial').mockReturnValue(false);
        const first = vi.spyOn(store, 'initialPreview');

        fixture.componentInstance.addComponent(intent);

        expect(first).not.toHaveBeenCalled();
      });

      describe('a component refused after the first composition was applied', () => {
        const original = [{ path: 'Main.java', content: 'class Main {}' }];
        const firstComposition = {
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":1}' },
            { path: 'tests/composition-evaluation.json', content: '{}' },
          ],
        };
        const begin = (): { store: ComponentAddStore; first: MockInstance } => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(original);
          fixture.componentInstance.selectFile('Main.java');
          fixture.componentInstance.openComponentAdd();
          return initial(firstComposition);
        };
        const expectUnchanged = (store: ComponentAddStore, openBefore: string[]): void => {
          expect(fixture.componentInstance.draftFiles()).toEqual(original);
          expect(fixture.componentInstance.openPaths()).toEqual(openBefore);
          expect(fixture.componentInstance.selectedPath()).toBe('Main.java');
          expect(store.addedComponents()).toEqual([]);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
          expect(fixture.componentInstance.componentAddOpen()).toBe(true);
        };

        it('a refused add after the first composition leaves the draft exactly as before', () => {
          const { store } = begin();
          const openBefore = fixture.componentInstance.openPaths();
          vi.mocked(store.preview).mockReturnValue(
            of({
              status: 'REJECTED',
              diagnostics: [{ code: 'TEST_SOURCE_MISPLACED', repairable: true }],
            } as ScaffoldPreviewWire),
          );

          fixture.componentInstance.addComponent(intent);

          expectUnchanged(store, openBefore);
          expect(toast.show).toHaveBeenCalledWith(
            'warning',
            expect.any(String),
            spanishI18n().t('practicalAuthoringV2.componentAdd.notice.testSourceMisplaced'),
            8000,
          );
        });

        it('a failed component request after the first composition leaves the draft as before', () => {
          const { store } = begin();
          const openBefore = fixture.componentInstance.openPaths();
          vi.mocked(store.preview).mockReturnValue(throwError(() => new Error('offline')));

          fixture.componentInstance.addComponent(intent);

          expectUnchanged(store, openBefore);
        });

        it('a retry after the refusal asks for the first composition again and undo removes it', () => {
          const { store, first } = begin();
          const openBefore = fixture.componentInstance.openPaths();
          vi.mocked(store.preview).mockReturnValueOnce(
            of({
              status: 'REJECTED',
              diagnostics: [{ code: 'WORKSPACE_PATH_INVALID', repairable: true }],
            } as ScaffoldPreviewWire),
          );
          fixture.componentInstance.addComponent(intent);

          fixture.componentInstance.addComponent(intent);

          expect(first).toHaveBeenCalledTimes(2);
          expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
            'components/web-2/package.json',
          );
          fixture.componentInstance.undoComponentAdd();
          expect(fixture.componentInstance.draftFiles()).toEqual(original);
          expect(fixture.componentInstance.openPaths()).toEqual(openBefore);
          expect(store.addedComponents()).toEqual([]);
        });
      });

      it('undo after a successful first add removes the initial composition too', () => {
        const original = [{ path: 'Main.java', content: 'class Main {}' }];
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(original);
        const { store } = initial({
          status: 'PROPOSED',
          proposedFiles: [{ path: COMPOSITION, content: '{"components":1}' }],
        });
        fixture.componentInstance.addComponent(intent);
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
          COMPOSITION,
        );

        fixture.componentInstance.undoComponentAdd();

        expect(fixture.componentInstance.draftFiles()).toEqual(original);
        expect(store.addedComponents()).toEqual([]);
        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
      });
    });

    it('never overwrites a draft file other than the composition', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'components/web-2/package.json', content: 'mine' },
      ]);
      fixture.componentInstance.openComponentAdd();
      preview({
        status: 'PROPOSED',
        proposedFiles: [{ path: 'components/web-2/package.json', content: 'theirs' }],
      });

      fixture.componentInstance.addComponent(intent);

      expect(
        fixture.componentInstance.draftFiles().find(file => file.path.endsWith('package.json'))
          ?.content,
      ).toBe('mine');
      expect(fixture.componentInstance.componentAddDiagnostics()).toEqual([
        { code: 'PATH_EXISTS', field: 'rootPath' },
      ]);
    });

    describe('a response that arrives late', () => {
      const proposal = {
        status: 'PROPOSED',
        proposedFiles: [
          { path: COMPOSITION, content: '{"components":2}' },
          { path: 'components/web-2/package.json', content: '{}' },
        ],
        proposedDeletedPaths: [],
      } as unknown as ScaffoldPreviewWire;
      const deferred = (): Subject<ScaffoldPreviewWire> => {
        const pending = new Subject<ScaffoldPreviewWire>();
        const store = fixture.componentInstance.componentAdd;
        vi.spyOn(store, 'preview').mockReturnValue(pending);
        vi.spyOn(fixture.componentInstance, 'componentAddUnavailable').mockReturnValue(null);
        return pending;
      };

      it('is ignored after the challenge changes, which also resets the dialog and busy state', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
        ]);
        const pending = deferred();
        fixture.componentInstance.openComponentAdd();
        fixture.componentInstance.addComponent(intent);
        expect(fixture.componentInstance.componentAddBusy()).toBe(true);

        fixture.componentRef.setInput('challengeId', 'challenge-2');
        fixture.detectChanges();

        expect(fixture.componentInstance.componentAddBusy()).toBe(false);
        expect(fixture.componentInstance.componentAddOpen()).toBe(false);
        expect(pending.observed).toBe(false);

        pending.next(proposal);

        const paths = fixture.componentInstance.draftFiles().map(file => file.path);
        expect(paths).not.toContain('components/web-2/package.json');
        expect(
          fixture.componentInstance.draftFiles().find(f => f.path === COMPOSITION)?.content,
        ).toBe('{}');
        expect(toast.show).not.toHaveBeenCalledWith(
          'success',
          expect.any(String),
          expect.any(String),
          expect.any(Number),
        );
      });

      it('is discarded when the draft composition changed after the request', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
        ]);
        const pending = deferred();
        fixture.componentInstance.openComponentAdd();
        fixture.componentInstance.addComponent(intent);

        fixture.componentInstance.draftFiles.update(files =>
          files.map(file =>
            file.path === COMPOSITION ? { ...file, content: '{"newer":1}' } : file,
          ),
        );
        pending.next(proposal);

        const files = fixture.componentInstance.draftFiles();
        expect(files.find(file => file.path === COMPOSITION)?.content).toBe('{"newer":1}');
        expect(files.map(file => file.path)).not.toContain('components/web-2/package.json');
        expect(fixture.componentInstance.componentAddBusy()).toBe(false);
        expect(fixture.componentInstance.componentAddOpen()).toBe(true);
        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          expect.stringContaining('borrador cambió'),
          8000,
        );
      });
    });

    it('keeps the draft and the dialog when the preview is rejected, and rebases on a stale baseline', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      fixture.componentInstance.openComponentAdd();
      const store = preview({
        status: 'REJECTED',
        diagnostics: [{ code: 'BASELINE_STALE', repairable: true }],
      });
      const verify = vi
        .spyOn(fixture.componentInstance, 'verifyBaseline')
        .mockImplementation(() => undefined);

      fixture.componentInstance.addComponent(intent);

      expect(verify).toHaveBeenCalled();
      expect(store.refresh).toHaveBeenCalled();
      expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual(['Main.java']);
      expect(fixture.componentInstance.componentAddOpen()).toBe(true);
      expect(fixture.componentInstance.componentAddBusy()).toBe(false);
    });

    const rejection = (
      code: string,
      repairable: boolean,
    ): { status: 'REJECTED'; diagnostics: unknown[] } => ({
      status: 'REJECTED',
      diagnostics: [{ code, field: 'stack_id', repairable }],
    });

    it('explains an unavailable stack and that it cannot be fixed from the dialog', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      preview(rejection('STACK_UNAVAILABLE', false));

      fixture.componentInstance.addComponent(intent);

      expect(toast.show).toHaveBeenCalledWith(
        'error',
        expect.any(String),
        expect.stringContaining('No se puede corregir desde este diálogo'),
        8000,
      );
    });

    it('tells the author how to repair a second HTTP service, as a warning', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      preview(rejection('STACK_MULTI_SERVICE_UNAVAILABLE', true));

      fixture.componentInstance.addComponent(intent);

      expect(toast.show).toHaveBeenCalledWith(
        'warning',
        expect.any(String),
        expect.stringContaining('máximo de servicios HTTP'),
        8000,
      );
    });

    it('keeps the generic text for an unavailable source it has no message for', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      preview(rejection('TEMPLATE_PIN_MISSING', false));

      fixture.componentInstance.addComponent(intent);

      expect(toast.show).toHaveBeenCalledWith(
        'error',
        expect.any(String),
        expect.stringContaining('Probá con otra o volvé más tarde'),
        8000,
      );
    });

    describe('validation at add time', () => {
      const refusal = (code: string): { status: 'REJECTED'; diagnostics: unknown[] } => ({
        status: 'REJECTED',
        diagnostics: [{ code, message: 'tests/hidden/T.java', repairable: true }],
      });
      const text = (key: string): string =>
        spanishI18n().t(`practicalAuthoringV2.componentAdd.notice.${key}`);
      const files = [
        { path: 'Main.java', content: 'class Main {}' },
        { path: COMPOSITION, content: '{}' },
      ];

      it('keeps the draft and explains when the preview refuses a misplaced test source', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(files);
        preview(refusal('TEST_SOURCE_MISPLACED'));
        fixture.componentInstance.openComponentAdd();

        fixture.componentInstance.addComponent(intent);

        expect(fixture.componentInstance.draftFiles()).toEqual(files);
        expect(fixture.componentInstance.componentAddOpen()).toBe(true);
        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          text('testSourceMisplaced'),
          8000,
        );
        expect(text('testSourceMisplaced')).toContain('no se agregó');
        const shown = toast.show.mock.calls.map(call => String(call[2]));
        expect(shown.some(item => item.includes('tests/hidden/T.java'))).toBe(false);
      });

      it('explains an invalid workspace path', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(files);
        preview(refusal('WORKSPACE_PATH_INVALID'));

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          text('pathInvalid'),
          8000,
        );
      });

      it('shows the incomplete-content text instead of technology unavailable', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(files);
        preview(refusal('TEMPLATE_CONTENT_INCOMPLETE'));

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).toHaveBeenCalledWith(
          'warning',
          expect.any(String),
          text('contentIncomplete'),
          8000,
        );
        expect(toast.show).not.toHaveBeenCalledWith(
          expect.anything(),
          expect.anything(),
          text('unavailable'),
          expect.anything(),
        );
      });

      it('keeps the previous text for a capability that is unavailable', () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(files);
        preview({
          status: 'REJECTED',
          diagnostics: [{ code: 'COMPONENT_CAPABILITY_UNAVAILABLE', repairable: false }],
        });

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).toHaveBeenCalledWith(
          'error',
          expect.any(String),
          text('unavailable'),
          8000,
        );
      });
    });

    describe('the test weights when a proposal brings a starter suite', () => {
      const GRADING = 'tests/grading.yml';
      const gradingOf = (suites: readonly { id: string; points: number }[]): string =>
        `schemaVersion: 1\nprofile: java21-junit\nsuites:\n${suites
          .map(s => `  - id: ${s.id}\n    points: ${s.points}\n    scoring: tests\n`)
          .join('')}`;
      const weights = (): number[] => {
        const text =
          fixture.componentInstance.draftFiles().find(file => file.path === GRADING)?.content ?? '';
        return (parse(text, { version: '1.1' }) as { suites: { points: number }[] }).suites.map(
          s => s.points,
        );
      };
      const begin = (before: readonly { id: string; points: number }[]): void => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([
          { path: 'Main.java', content: 'class Main {}' },
          { path: COMPOSITION, content: '{}' },
          { path: GRADING, content: gradingOf(before) },
        ]);
        preview({
          status: 'PROPOSED',
          proposedFiles: [
            { path: COMPOSITION, content: '{"components":2}' },
            { path: 'components/web-2/package.json', content: '{}' },
            { path: GRADING, content: gradingOf([...before, { id: 'web-2-starter', points: 1 }]) },
          ],
        });
      };

      it('leaves a test of 100 and the starter at 50 each, so the sum stays 100', () => {
        begin([{ id: 'a', points: 100 }]);

        fixture.componentInstance.addComponent(intent);

        expect(weights()).toEqual([50, 50]);
      });

      it('shares the weights equally whatever uneven weights the professor chose', () => {
        begin([
          { id: 'a', points: 50 },
          { id: 'b', points: 30 },
          { id: 'c', points: 20 },
        ]);

        fixture.componentInstance.addComponent(intent);

        expect(weights()).toEqual([25, 25, 25, 25]);
      });

      it('undoes the weights together with the files, in the same step', () => {
        begin([{ id: 'a', points: 100 }]);
        const before = fixture.componentInstance
          .draftFiles()
          .find(file => file.path === GRADING)?.content;
        fixture.componentInstance.addComponent(intent);

        fixture.componentInstance.undoComponentAdd();

        expect(weights()).toEqual([100]);
        expect(
          fixture.componentInstance.draftFiles().find(file => file.path === GRADING)?.content,
        ).toBe(before);
      });

      it('says that the weights were shared, in neutral Spanish', () => {
        begin([{ id: 'a', points: 100 }]);

        fixture.componentInstance.addComponent(intent);

        expect(toast.show).toHaveBeenCalledWith(
          'info',
          spanishI18n().t('practicalAuthoringV2.componentAdd.notice.title'),
          spanishI18n().t('practicalAuthoringV2.componentAdd.notice.weightsShared'),
          8000,
        );
        expect(spanishI18n().t('practicalAuthoringV2.componentAdd.notice.weightsShared')).toBe(
          'Se repartieron los pesos de los tests para que sumen 100 %.',
        );
      });

      it('does not announce or change weights when the proposal brings no new suite', () => {
        begin([{ id: 'a', points: 60 }]);
        vi.mocked(fixture.componentInstance.componentAdd.preview).mockReturnValue(
          of({
            status: 'PROPOSED',
            proposedFiles: [
              { path: COMPOSITION, content: '{"components":2}' },
              { path: 'components/web-2/package.json', content: '{}' },
            ],
          } as ScaffoldPreviewWire),
        );

        fixture.componentInstance.addComponent(intent);

        expect(weights()).toEqual([60]);
        expect(toast.show).not.toHaveBeenCalledWith(
          'info',
          expect.anything(),
          spanishI18n().t('practicalAuthoringV2.componentAdd.notice.weightsShared'),
          expect.anything(),
        );
      });
    });
    describe('undoing an addition', () => {
      const draft = [
        { path: 'src/Main.java', content: 'edited' },
        { path: 'tests/hidden/T.java', content: 'private' },
        { path: COMPOSITION, content: '{}' },
      ];
      const move = {
        status: 'PROPOSED',
        proposedFiles: [
          { path: COMPOSITION, content: '{"components":2}' },
          { path: 'components/api/src/Main.java', content: 'edited' },
          { path: 'components/api/tests/hidden/T.java', content: 'private' },
          { path: 'components/web-2/package.json', content: '{}' },
        ],
        proposedDeletedPaths: ['src/Main.java', 'tests/hidden/T.java'],
      };
      const undoButton = (): HTMLButtonElement => {
        const buttons = Array.from(
          (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
        );
        const found = buttons.find(button => button.title.startsWith('Deshacer'));
        if (!found) throw new Error('undo button not rendered');
        return found;
      };
      const ctrlZ = (target: EventTarget, init: KeyboardEventInit = {}): KeyboardEvent => {
        const event = new KeyboardEvent('keydown', {
          key: 'z',
          ctrlKey: true,
          bubbles: true,
          cancelable: true,
          ...init,
        });
        target.dispatchEvent(event);
        return event;
      };
      const start = (): ComponentAddStore => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(draft);
        fixture.componentInstance.selectFile('src/Main.java');
        return preview(move);
      };

      it('undo restores files, deleted paths and the pending component in one click', () => {
        const store = start();
        const openBefore = fixture.componentInstance.openPaths();
        expect(undoButton().disabled).toBe(true);
        fixture.componentInstance.addComponent(intent);
        fixture.detectChanges();
        expect(store.addedComponents()).toEqual([{ id: 'web-2', rootPath: 'components/web-2' }]);
        expect(undoButton().disabled).toBe(false);
        expect(undoButton().title).toBe('Deshacer: agregar componente “web-2” (Ctrl+Z)');
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).not.toContain(
          'src/Main.java',
        );

        undoButton().click();
        fixture.detectChanges();

        expect(fixture.componentInstance.draftFiles()).toEqual(draft);
        expect(fixture.componentInstance.openPaths()).toEqual(openBefore);
        expect(fixture.componentInstance.selectedPath()).toBe('src/Main.java');
        expect(store.addedComponents()).toEqual([]);
        expect(undoButton().disabled).toBe(true);
        expect(toast.show).toHaveBeenCalledWith(
          'info',
          expect.any(String),
          spanishI18n().t('practicalAuthoringV2.componentAdd.notice.undone', { name: 'web-2' }),
          6000,
        );
        // Back on the saved files: nothing is left to save, and no path is deleted.
        expect(fixture.componentInstance.pendingChanges()).toBe(0);
      });

      it('undoes two additions in reverse order', () => {
        const store = start();
        fixture.componentInstance.addComponent(intent);
        const afterFirst = fixture.componentInstance.draftFiles();
        vi.mocked(store.preview).mockReturnValue(
          of({
            status: 'PROPOSED',
            proposedFiles: [
              { path: COMPOSITION, content: '{"components":3}' },
              { path: 'components/worker/pom.xml', content: '<project/>' },
            ],
          } as ScaffoldPreviewWire),
        );
        fixture.componentInstance.addComponent({
          ...intent,
          name: 'worker',
          rootPath: 'components/worker',
        });

        fixture.componentInstance.undoComponentAdd();
        expect(fixture.componentInstance.draftFiles()).toEqual(afterFirst);
        expect(store.addedComponents().map(item => item.id)).toEqual(['web-2']);
        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

        fixture.componentInstance.undoComponentAdd();
        expect(fixture.componentInstance.draftFiles()).toEqual(draft);
        expect(store.addedComponents()).toEqual([]);
        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
      });

      it('Ctrl+Z is ignored inside Monaco and acts elsewhere', () => {
        start();
        fixture.componentInstance.addComponent(intent);
        const editor = document.createElement('div');
        editor.className = 'monaco-editor';
        const inner = document.createElement('textarea');
        editor.appendChild(inner);
        document.body.appendChild(editor);
        try {
          expect(ctrlZ(inner).defaultPrevented).toBe(false);
          expect(ctrlZ(editor).defaultPrevented).toBe(false);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);
          expect(ctrlZ(document.body, { shiftKey: true }).defaultPrevented).toBe(false);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

          expect(ctrlZ(document.body).defaultPrevented).toBe(true);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
          expect(fixture.componentInstance.draftFiles()).toEqual(draft);
        } finally {
          editor.remove();
        }
      });

      it('clears undo after a save', () => {
        start();
        fixture.componentInstance.addComponent(intent);
        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

        saveWithPrompt();

        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
        fixture.componentInstance.undoComponentAdd();
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
          'components/web-2/package.json',
        );
      });

      it('asks before undoing when the draft changed after the add', () => {
        const store = start();
        fixture.componentInstance.addComponent(intent);
        fixture.componentInstance.draftFiles.update(files =>
          files.map(file =>
            file.path === 'components/web-2/package.json' ? { ...file, content: 'mine' } : file,
          ),
        );
        const edited = fixture.componentInstance.draftFiles();

        fixture.componentInstance.undoComponentAdd();

        expect(fixture.componentInstance.undoConfirmOpen()).toBe(true);
        expect(fixture.componentInstance.draftFiles()).toBe(edited);

        fixture.componentInstance.cancelComponentUndo();
        expect(fixture.componentInstance.undoConfirmOpen()).toBe(false);
        expect(fixture.componentInstance.draftFiles()).toBe(edited);
        expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

        fixture.componentInstance.undoComponentAdd();
        fixture.componentInstance.confirmComponentUndo();
        expect(fixture.componentInstance.undoConfirmOpen()).toBe(false);
        expect(fixture.componentInstance.draftFiles()).toEqual(draft);
        expect(store.addedComponents()).toEqual([]);
      });

      describe('Ctrl+Z inside a text control outside Monaco', () => {
        const controls: [string, () => HTMLElement][] = [
          ['a plain input', (): HTMLElement => document.createElement('input')],
          ['a textarea', (): HTMLElement => document.createElement('textarea')],
          [
            'a contenteditable',
            (): HTMLElement => {
              const editable = document.createElement('div');
              editable.setAttribute('contenteditable', 'true');
              return editable;
            },
          ],
        ];

        for (const [name, create] of controls) {
          it(`does not undo the component add from ${name}`, () => {
            start();
            fixture.componentInstance.addComponent(intent);
            const control = create();
            document.body.appendChild(control);
            try {
              expect(ctrlZ(control).defaultPrevented).toBe(false);
              expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);
              expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
                'components/web-2/package.json',
              );
            } finally {
              control.remove();
            }
          });
        }
      });

      describe('Ctrl+Z while a dialog is open', () => {
        const expectIgnored = (): void => {
          expect(ctrlZ(document.body).defaultPrevented).toBe(false);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);
          expect(fixture.componentInstance.draftFiles().map(file => file.path)).toContain(
            'components/web-2/package.json',
          );
        };

        it('does nothing while the add dialog is open', () => {
          start();
          fixture.componentInstance.addComponent(intent);
          fixture.componentInstance.componentAddOpen.set(true);
          expectIgnored();
        });

        it('does nothing while the undo confirmation is open', () => {
          start();
          fixture.componentInstance.addComponent(intent);
          fixture.componentInstance.undoConfirmOpen.set(true);
          expectIgnored();
        });

        it('does nothing while the leave prompt is open', () => {
          start();
          fixture.componentInstance.addComponent(intent);
          fixture.componentInstance.pendingLeave.set({ url: '/courses' });
          expectIgnored();
        });

        for (const [name, create] of [
          [
            'an open dialog element',
            (): HTMLElement => {
              const dialog = document.createElement('dialog');
              dialog.setAttribute('open', '');
              return dialog;
            },
          ],
          [
            'an aria-modal element',
            (): HTMLElement => {
              const modal = document.createElement('div');
              modal.setAttribute('aria-modal', 'true');
              return modal;
            },
          ],
        ] as [string, () => HTMLElement][]) {
          it(`does nothing while ${name} is in the page`, () => {
            start();
            fixture.componentInstance.addComponent(intent);
            const modal = create();
            document.body.appendChild(modal);
            try {
              expectIgnored();
            } finally {
              modal.remove();
            }
          });
        }
      });

      describe('history cleared when the draft is replaced', () => {
        it('the undo stack is cleared after discarding the changes', () => {
          const store = start();
          fixture.componentInstance.addComponent(intent);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

          fixture.componentInstance.cancelChanges();

          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
          expect(store.addedComponents()).toEqual([]);
        });

        it('the undo stack is cleared after a sample load', async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: COMPOSITION, content: '{}' }]);
          // Outside `components/`, so the draft still accepts the sample.
          preview({
            status: 'PROPOSED',
            proposedFiles: [{ path: 'web-2/package.json', content: '{}' }],
          });
          fixture.componentInstance.addComponent({ ...intent, rootPath: 'web-2' });
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

          await fixture.componentInstance.loadSample();

          expect(fixture.componentInstance.draftFiles().map(file => file.path)).not.toContain(
            'web-2/package.json',
          );
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
        });

        it('the undo stack is cleared when the repository baseline changed', () => {
          const read$ = new Subject<unknown>();
          api.readTemplateBaseline.mockReturnValue(read$);
          start();
          fixture.componentInstance.addComponent(intent);
          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);

          fixture.componentInstance.verifyBaseline();
          read$.next({
            files: [...draft, { path: 'README.md', content: '# moved on' }],
            refs: [
              { ref: 'refs/heads/main', sha: 'main-sha-2' },
              { ref: 'refs/heads/tests', sha: null },
            ],
          });

          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(false);
        });

        it('keeps the undo stack when the repository baseline did not change', () => {
          const read$ = new Subject<unknown>();
          api.readTemplateBaseline.mockReturnValue(read$);
          start();
          fixture.componentInstance.addComponent(intent);

          fixture.componentInstance.verifyBaseline();
          read$.next({
            files: draft,
            refs: [
              { ref: 'refs/heads/main', sha: 'main-sha-1' },
              { ref: 'refs/heads/tests', sha: null },
            ],
          });

          expect(fixture.componentInstance.canUndoComponentAdd()).toBe(true);
        });
      });

      it('names Cmd+Z in the undo label on macOS', () => {
        const agent = vi
          .spyOn(navigator, 'userAgent', 'get')
          .mockReturnValue('Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5)');
        try {
          start();
          fixture.componentInstance.addComponent(intent);
          fixture.detectChanges();

          expect(undoButton().title).toBe('Deshacer: agregar componente “web-2” (Cmd+Z)');
          expect(ctrlZ(document.body, { ctrlKey: false, metaKey: true }).defaultPrevented).toBe(
            true,
          );
          expect(fixture.componentInstance.draftFiles()).toEqual(draft);
        } finally {
          agent.mockRestore();
        }
      });
    });
  });

  describe('publish warnings', () => {
    it('tells which selected component has no grading.yml suite assigned and does not score, without blocking the save', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      vi.spyOn(fixture.componentInstance.componentAdd, 'warnings').mockReturnValue([
        { code: 'COMPONENT_NOT_SCORED', componentId: 'web' },
      ]);
      render([{ path: 'Main.java', content: 'class Main {}' }], { compositionVersion: 1 });

      fixture.detectChanges();

      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="composition-warnings-callout"]',
      );
      expect(callout?.textContent).toContain('web');
      expect(callout?.textContent).toContain('no puntúa');
      expect(callout?.textContent).toContain('ninguna suite de tests/grading.yml');
      expect(callout?.textContent).not.toContain('tests ocultos');
      expect(fixture.componentInstance.saveBlocked()).toBe(false);
    });

    it('tells which component scores only with its starter test', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      vi.spyOn(fixture.componentInstance.componentAdd, 'warnings').mockReturnValue([
        { code: 'COMPONENT_STARTER_ONLY', componentId: 'web' },
      ]);
      render([{ path: 'Main.java', content: 'class Main {}' }], { compositionVersion: 1 });

      fixture.detectChanges();

      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="composition-warnings-callout"]',
      );
      expect(callout?.textContent).toContain(
        spanishI18n().t('practicalAuthoringV2.compositionWarnings.componentStarterOnly', {
          component: 'web',
        }),
      );
      expect(callout?.textContent).toContain('test de inicio');
      expect(fixture.componentInstance.saveBlocked()).toBe(false);
    });
  });

  describe('sample challenge button', () => {
    const SAMPLE_LABEL = 'Cargar desafío de ejemplo';
    const sampleButton = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        `button[aria-label="${SAMPLE_LABEL}"]`,
      );
    const clickSampleButton = (): void => {
      sampleButton()!.click();
      fixture.detectChanges();
    };

    it('is visible and replaces an empty draft without asking', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([]);

      expect(sampleButton()).not.toBeNull();
      clickSampleButton();

      const component = fixture.componentInstance;
      await vi.waitFor(() => expect(component.selectedPath()).toBe(SAMPLE_CHALLENGE_MAIN_PATH), {
        timeout: 20_000,
      });
      expect(component.sampleConfirmOpen()).toBe(false);
      expect(component.draftFiles().map(file => file.path)).toEqual(
        buildSampleChallenge().map(file => file.path),
      );
      expect(component.selectedPath()).toBe(SAMPLE_CHALLENGE_MAIN_PATH);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('is not offered outside Java, whose project the sample is', () => {
      challenge.language = 'JAVASCRIPT';
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'src/index.js', content: 'export const answer = 42;' }]);

        expect(sampleButton()).toBeNull();
        fixture.componentInstance.requestSampleLoad();
        expect(fixture.componentInstance.sampleConfirmOpen()).toBe(false);
        expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual([
          'src/index.js',
        ]);
      } finally {
        challenge.language = 'JAVA';
      }
    });

    it('keeps the sample unavailable and disabled without a reason note', () => {
      challenge.language = 'JAVASCRIPT';
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'src/index.js', content: 'export const answer = 42;' }]);

        expect(sampleButton()).toBeNull();
        expect(
          (fixture.nativeElement as HTMLElement).querySelector(
            '[data-testid="sample-unavailable-reason"]',
          ),
        ).toBeNull();
      } finally {
        challenge.language = 'JAVA';
      }
    });

    it('disables the sample button while the repository template is being prepared', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);
      const component = fixture.componentInstance;
      component.provisioning.markProvisioning('challenge-1');
      fixture.detectChanges();

      expect(sampleButton()?.disabled).toBe(true);
      component.provisioning.stop();
    });

    it('is rendered whenever the editor has files and still asks before overwriting them', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);

      expect(sampleButton()).not.toBeNull();
      clickSampleButton();
      expect(fixture.componentInstance.sampleConfirmOpen()).toBe(true);
      expect(fixture.componentInstance.draftFiles().map(file => file.path)).toEqual(['Main.java']);
    });

    it('asks for confirmation before replacing existing files and keeps them on cancel', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'class Main {}' }]);

      clickSampleButton();

      const component = fixture.componentInstance;
      expect(component.sampleConfirmOpen()).toBe(true);
      expect(component.draftFiles().map(file => file.path)).toEqual(['Main.java']);

      component.cancelSampleLoad();
      expect(component.sampleConfirmOpen()).toBe(false);
      expect(component.draftFiles().map(file => file.path)).toEqual(['Main.java']);
    });

    it('replaces the draft when the confirmation is accepted and leaves saving to the normal flow', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: 'edited' }]);
      fixture.componentInstance.editContent('edited again', 'Main.java');

      clickSampleButton();
      const host = fixture.nativeElement as HTMLElement;
      const confirm = Array.from(
        host.querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
      ).find(button => button.textContent?.includes('Reemplazar archivos'));
      expect(confirm).toBeDefined();
      confirm!.click();

      const component = fixture.componentInstance;
      await vi.waitFor(() => expect(component.selectedPath()).toBe(SAMPLE_CHALLENGE_MAIN_PATH), {
        timeout: 20_000,
      });
      fixture.detectChanges();
      expect(component.sampleConfirmOpen()).toBe(false);
      expect(host.querySelector('generic-confirm-modal')).toBeNull();
      expect(component.draftFiles().some(file => file.path === 'Main.java')).toBe(false);
      expect(component.draftFiles().some(file => file.path === 'tests/grading.yml')).toBe(true);
      expect(component.isDirty()).toBe(true);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });
  });

  describe('typed sample challenges', () => {
    const BUG_FIXING_README = 'practicalAuthoringV2.loadSample.bugFixingReadme';
    const REFACTORING_README = 'practicalAuthoringV2.loadSample.refactoringReadme';
    const SPRING_BUG_FIXING_README = 'practicalAuthoringV2.loadSample.springBugFixingReadme';
    const SPRING_REFACTORING_README = 'practicalAuthoringV2.loadSample.springRefactoringReadme';
    const EXISTING = [{ path: 'Main.java', content: 'class Main {}' }];
    const paths = (files: readonly { path: string }[]): string[] => files.map(file => file.path);

    it('loads the complete bug-fixing sample, with its translated README, for a bug-fixing challenge', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([], { type: 'BUG_FIXING' });
      const readme = TestBed.inject(I18nPort).t(BUG_FIXING_README);

      await fixture.componentInstance.loadSample();

      const component = fixture.componentInstance;
      expect(readme).not.toBe(BUG_FIXING_README);
      expect(component.draftFiles()).toEqual(buildBugFixingSample(readme));
      expect(component.selectedPath()).toBe(BUG_FIXING_SAMPLE_MAIN_PATH);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('loads the complete refactoring sample, with its policy, and clears the stale refactoring preview', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([], { type: 'REFACTORING' });
      const readme = TestBed.inject(I18nPort).t(REFACTORING_README);

      await fixture.componentInstance.loadSample();

      const component = fixture.componentInstance;
      expect(readme).not.toBe(REFACTORING_README);
      expect(component.draftFiles()).toEqual(buildRefactoringSample(readme));
      expect(component.selectedPath()).toBe(REFACTORING_SAMPLE_MAIN_PATH);
      expect(api.clearRefactoringPreview).toHaveBeenCalled();
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('loads the C# refactoring sample for a C# refactoring challenge, and offers none for the other C# types', async () => {
      challenge.language = 'CSHARP';
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([], { type: 'REFACTORING' });
        const readme = TestBed.inject(I18nPort).t(
          'practicalAuthoringV2.loadSample.refactoringReadmeCsharp',
        );

        const component = fixture.componentInstance;
        expect(component.sampleAvailable()).toBe(true);
        await component.loadSample();

        expect(readme).not.toBe('practicalAuthoringV2.loadSample.refactoringReadmeCsharp');
        expect(component.draftFiles()).toEqual(buildCsharpRefactoringSample(readme));
        expect(component.selectedPath()).toBe(CSHARP_REFACTORING_SAMPLE_MAIN_PATH);
        expect(api.clearRefactoringPreview).toHaveBeenCalled();
        fixture.destroy();

        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([], { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });
        expect(fixture.componentInstance.sampleAvailable()).toBe(false);
      } finally {
        challenge.language = 'JAVA';
      }
    });

    describe('C# bug-fixing sample', () => {
      const CSHARP_BUG_FIXING_README = 'practicalAuthoringV2.loadSample.csharpBugFixingReadme';
      const BASE_EXERCISE = [
        {
          path: 'src/Exercise/Solution.cs',
          content: 'public static class Solution { int Add(int a, int b) => a + b; }',
        },
        { path: 'visible/AdditionTests.cs', content: 'class AdditionTests {}' },
        { path: 'tests/hidden/AdditionTests.cs', content: 'class AdditionTests {}' },
      ];
      const withCsharp = async (run: () => void | Promise<void>): Promise<void> => {
        challenge.language = 'CSHARP';
        try {
          await run();
        } finally {
          challenge.language = 'JAVA';
        }
      };

      it('loads the C# bug-fixing sample, with its translated README, and keeps the build files', async () => {
        await withCsharp(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(
            [
              { path: 'global.json', content: '{"sdk":{"version":"10.0.401"}}' },
              { path: 'NuGet.Config', content: '<configuration/>' },
              { path: 'src/Exercise/packages.lock.json', content: '{}' },
              ...BASE_EXERCISE,
            ],
            { type: 'BUG_FIXING' },
          );
          const component = fixture.componentInstance;
          const readme = TestBed.inject(I18nPort).t(CSHARP_BUG_FIXING_README);

          expect(component.sampleAvailable()).toBe(true);
          await component.loadSample();

          const paths = component.draftFiles().map(file => file.path);
          expect(readme).not.toBe(CSHARP_BUG_FIXING_README);
          for (const sample of buildCsharpBugFixingSample(readme)) {
            expect(component.draftFiles()).toContainEqual(sample);
          }
          for (const kept of ['global.json', 'NuGet.Config', 'src/Exercise/packages.lock.json']) {
            expect(paths).toContain(kept);
          }
          for (const dropped of BASE_EXERCISE.map(file => file.path)) {
            expect(paths).not.toContain(dropped);
          }
          expect(component.selectedPath()).toBe(CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH);
          expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
          expect(api.syncTemplate).not.toHaveBeenCalled();
        });
      });

      it('lets a C# bug-fixing challenge preview its draft', async () => {
        await withCsharp(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([], { type: 'BUG_FIXING' });

          expect(fixture.componentInstance.canPreviewBugFix()).toBe(true);
        });
      });

      it('warns that the generic exercise of the C# base template detects no bug, until the sample replaces it', async () => {
        await withCsharp(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(BASE_EXERCISE, { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;

          expect(component.untouchedTemplateMessage()).toBe(
            TestBed.inject(I18nPort).t('practicalAuthoringV2.loadSample.untouchedBugFixing'),
          );

          await component.loadSample();
          expect(component.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('stays silent for a C# challenge of another type or once the exercise was replaced', async () => {
        await withCsharp(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(BASE_EXERCISE, { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });
          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
          fixture.destroy();

          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(
            [{ path: 'src/Exercise/Solution.cs', content: 'public static class Pricing {}' }],
            { type: 'BUG_FIXING' },
          );
          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('does not offer the sample over a composed project', async () => {
        await withCsharp(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: 'components/api/src/Exercise/Solution.cs', content: 'class A {}' }], {
            type: 'BUG_FIXING',
          });

          expect(fixture.componentInstance.sampleAvailable()).toBe(false);
        });
      });
    });

    it('keeps the C# build files when the refactoring sample is loaded', async () => {
      challenge.language = 'CSHARP';
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(
          [
            { path: 'global.json', content: '{"sdk":{"version":"10.0.401"}}' },
            { path: 'NuGet.Config', content: '<configuration/>' },
            { path: 'src/Exercise/packages.lock.json', content: '{}' },
            { path: 'visible/packages.lock.json', content: '{}' },
            { path: 'tests/hidden/packages.lock.json', content: '{}' },
            { path: 'src/Exercise/Solution.cs', content: 'class Solution {}' },
          ],
          { type: 'REFACTORING' },
        );

        const component = fixture.componentInstance;
        await component.loadSample();

        const paths = component.draftFiles().map(file => file.path);
        expect(paths).toContain('global.json');
        expect(paths).toContain('NuGet.Config');
        expect(paths).toContain('src/Exercise/packages.lock.json');
        expect(paths).toContain('visible/packages.lock.json');
        expect(paths).toContain('tests/hidden/packages.lock.json');
        expect(paths).not.toContain('src/Exercise/Solution.cs');
        expect(paths).toContain(CSHARP_REFACTORING_SAMPLE_REFERENCE_PATH);
      } finally {
        challenge.language = 'JAVA';
      }
    });

    describe('TypeScript samples', () => {
      const TS_BUG_FIXING_README = 'practicalAuthoringV2.loadSample.typescriptBugFixingReadme';
      const TS_REFACTORING_README = 'practicalAuthoringV2.loadSample.typescriptRefactoringReadme';
      const withTypeScript = async (run: () => void | Promise<void>): Promise<void> => {
        challenge.language = 'TYPESCRIPT';
        try {
          await run();
        } finally {
          challenge.language = 'JAVA';
        }
      };

      it('loads the TypeScript bug-fixing sample, with its translated README', async () => {
        await withTypeScript(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([], { type: 'BUG_FIXING' });
          const readme = TestBed.inject(I18nPort).t(TS_BUG_FIXING_README);

          await fixture.componentInstance.loadSample();

          const component = fixture.componentInstance;
          expect(readme).not.toBe(TS_BUG_FIXING_README);
          expect(component.draftFiles()).toEqual(buildTypeScriptBugFixingSample(readme));
          expect(component.selectedPath()).toBe(TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH);
          expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
        });
      });

      it('loads the TypeScript refactoring sample and clears the stale refactoring preview', async () => {
        await withTypeScript(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([], { type: 'REFACTORING' });
          const readme = TestBed.inject(I18nPort).t(TS_REFACTORING_README);

          await fixture.componentInstance.loadSample();

          const component = fixture.componentInstance;
          expect(readme).not.toBe(TS_REFACTORING_README);
          expect(component.draftFiles()).toEqual(buildTypeScriptRefactoringSample(readme));
          expect(component.selectedPath()).toBe(TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH);
          expect(api.clearRefactoringPreview).toHaveBeenCalled();
        });
      });

      it('is not offered for a TypeScript challenge of another type, and says why', async () => {
        await withTypeScript(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: 'src/index.ts', content: 'export const a = 1;' }], {
            type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          });
          const component = fixture.componentInstance;

          expect(component.sampleAvailable()).toBe(false);
          await component.loadSample();
          expect(paths(component.draftFiles())).toEqual(['src/index.ts']);
        });
      });

      it('warns a refactoring challenge that the generic TypeScript exercise is not a valid starter, until the sample replaces it', async () => {
        await withTypeScript(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(
            [{ path: 'src/index.ts', content: 'export function add_numbers() { return 0; }' }],
            { type: 'REFACTORING' },
          );
          const component = fixture.componentInstance;

          expect(component.untouchedTemplateMessage()).toBe(
            TestBed.inject(I18nPort).t('practicalAuthoringV2.loadSample.untouchedRefactoring'),
          );

          await component.loadSample();
          expect(component.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('does not warn a bug-fixing challenge: the generic TypeScript exercise is a defect its private tests detect', async () => {
        await withTypeScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(
            [{ path: 'src/index.ts', content: 'export function add_numbers() { return 0; }' }],
            { type: 'BUG_FIXING' },
          );

          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('stays silent for a TypeScript challenge of another type or once the exercise was replaced', async () => {
        await withTypeScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(
            [{ path: 'src/index.ts', content: 'export function add_numbers() { return 0; }' }],
            { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' },
          );
          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
          fixture.destroy();

          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: 'src/index.ts', content: 'export const price = 1;' }], {
            type: 'REFACTORING',
          });
          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('does not offer the TypeScript sample over a composed project', async () => {
        await withTypeScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: 'components/api/src/index.ts', content: 'export const a = 1;' }], {
            type: 'BUG_FIXING',
          });

          expect(fixture.componentInstance.sampleAvailable()).toBe(false);
        });
      });

      it('lets a TypeScript bug-fixing challenge preview its draft', async () => {
        await withTypeScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([], { type: 'BUG_FIXING' });

          expect(fixture.componentInstance.canPreviewBugFix()).toBe(true);
        });
      });
    });

    it('keeps the library sample byte for byte for any other Java challenge, with no policy and no preview reset', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([], { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });

      await fixture.componentInstance.loadSample();

      const component = fixture.componentInstance;
      expect(component.draftFiles()).toEqual(buildSampleChallenge());
      expect(component.selectedPath()).toBe(SAMPLE_CHALLENGE_MAIN_PATH);
      expect(paths(component.draftFiles())).not.toContain('tests/refactoring.yml');
      expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
    });

    it('does not mix the manifests or the code of one type into the other', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([], { type: 'BUG_FIXING' });
      await fixture.componentInstance.loadSample();
      expect(paths(fixture.componentInstance.draftFiles())).not.toContain('tests/refactoring.yml');
      expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
      fixture.destroy();

      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([], { type: 'REFACTORING' });
      await fixture.componentInstance.loadSample();
      expect(paths(fixture.componentInstance.draftFiles()).join()).not.toContain('shipping');
    });

    it('replaces the whole draft and never appends, however many times it is loaded', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'REFACTORING' });
      const component = fixture.componentInstance;

      await component.loadSample();
      const first = paths(component.draftFiles());
      await component.loadSample();

      expect(first).not.toContain('Main.java');
      expect(paths(component.draftFiles())).toEqual(first);
      expect(new Set(first).size).toBe(first.length);
    });

    it('keeps the frontend project of a Java + Angular challenge and replaces only the Java side', async () => {
      const frontend = [
        { path: 'frontend/package.json', content: '{}' },
        { path: 'frontend/src/main.ts', content: 'bootstrap();' },
      ];
      for (const type of ['BUG_FIXING', 'REFACTORING', 'ALGORITHMS_WITH_AUTOMATIC_TESTS']) {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([...EXISTING, ...frontend], { type, frontendKind: 'angular' });
        const component = fixture.componentInstance;

        await component.loadSample();
        await component.loadSample();

        const loaded = paths(component.draftFiles());
        expect(loaded).toEqual(expect.arrayContaining(frontend.map(file => file.path)));
        expect(loaded).not.toContain('Main.java');
        expect(new Set(loaded).size).toBe(loaded.length);
        expect(component.draftFiles().find(file => file.path === 'frontend/src/main.ts')).toEqual(
          frontend[1],
        );
        fixture.destroy();
      }
    });

    it('keeps the composition, its selection and the frontend tests when the evaluation grades only the backend', async () => {
      const composed = [
        {
          path: '.tpi/composition.json',
          content: JSON.stringify({
            composition_version: 2,
            components: [
              { id: 'api', function: 'BACKEND', root: '.' },
              {
                id: 'web',
                function: 'FRONTEND',
                root: 'frontend',
                stack_id: 'typescript-frontend',
              },
            ],
          }),
        },
        {
          path: 'tests/composition-evaluation.json',
          content: JSON.stringify({ selected_components: ['api'] }),
        },
        { path: 'tests/components/web/tests/hidden/bug-fix.test.ts', content: 'web test' },
        { path: 'frontend/src/main.ts', content: 'export {};' },
      ];
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([...EXISTING, ...composed], { type: 'BUG_FIXING', frontendKind: 'typescript' });
      const component = fixture.componentInstance;

      await component.loadSample();

      // Whatever the draft no longer holds is deleted by the next save, so the configuration must still be there.
      for (const kept of composed) {
        expect(component.draftFiles()).toContainEqual(kept);
      }
      const loaded = paths(component.draftFiles());
      expect(loaded).toContain(
        'tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java',
      );
      expect(loaded.some(path => path.startsWith('tests/src/'))).toBe(false);
      expect(
        component.draftFiles().find(file => file.path === 'tests/grading.yml')?.content,
      ).not.toContain('- id: frontend');
    });

    it('offers the Java sample over a graded frontend whose backend lives in components/api', async () => {
      const composed = [
        {
          path: '.tpi/composition.json',
          content: JSON.stringify({
            composition_version: 2,
            components: [
              { id: 'api', function: 'BACKEND', root: 'components/api' },
              {
                id: 'web',
                function: 'FRONTEND',
                root: 'frontend',
                stack_id: 'typescript-frontend',
              },
            ],
          }),
        },
        {
          path: 'tests/composition-evaluation.json',
          content: JSON.stringify({ selected_components: ['api', 'web'] }),
        },
        { path: 'components/api/pom.xml', content: '<project/>' },
        { path: 'tests/components/web/tests/hidden/bug-fix.test.ts', content: 'web test' },
        { path: 'frontend/src/main.ts', content: 'export {};' },
      ];
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(composed, { type: 'BUG_FIXING', frontendKind: 'typescript' });
      const component = fixture.componentInstance;

      expect(component.sampleAvailable()).toBe(true);
      await component.loadSample();

      const loaded = paths(component.draftFiles());
      expect(loaded).toContain('components/api/pom.xml');
      expect(loaded.some(path => path.startsWith('components/api/src/main/java/'))).toBe(true);
      expect(loaded.some(path => path.startsWith('src/'))).toBe(false);
      const grading =
        component.draftFiles().find(file => file.path === 'tests/grading.yml')?.content ?? '';
      expect(grading).toContain('- id: frontend');
      const points = [...grading.matchAll(/^\s*points:\s*(\d+)/gm)].map(match => Number(match[1]));
      expect(points.reduce((sum, value) => sum + value, 0)).toBe(100);
    });

    it('does not offer the Java sample when the evaluation selects only the frontend, and says why', async () => {
      const composed = [
        {
          path: '.tpi/composition.json',
          content: JSON.stringify({
            composition_version: 2,
            components: [
              { id: 'api', function: 'BACKEND', root: '.' },
              {
                id: 'web',
                function: 'FRONTEND',
                root: 'frontend',
                stack_id: 'typescript-frontend',
              },
            ],
          }),
        },
        {
          path: 'tests/composition-evaluation.json',
          content: JSON.stringify({ selected_components: ['web'] }),
        },
        { path: 'frontend/src/main.ts', content: 'export {};' },
      ];
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([...EXISTING, ...composed], { type: 'BUG_FIXING', frontendKind: 'typescript' });
      const component = fixture.componentInstance;
      const before = paths(component.draftFiles());

      expect(component.sampleAvailable()).toBe(false);
      component.requestSampleLoad();
      await component.loadSample();

      // The Java suites would belong to no selected component, which the backend refuses on save.
      expect(paths(component.draftFiles())).toEqual(before);
    });

    it('does not keep a frontend folder when the challenge has no frontend', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([...EXISTING, { path: 'frontend/package.json', content: '{}' }], {
        type: 'BUG_FIXING',
        frontendKind: 'none',
      });

      await fixture.componentInstance.loadSample();

      expect(paths(fixture.componentInstance.draftFiles())).not.toContain('frontend/package.json');
    });

    it('is not offered over a composed project such as Spring Boot, which the plain Java sample would corrupt', async () => {
      const composed = [
        { path: 'components/api/pom.xml', content: '<project/>' },
        { path: 'components/api/src/main/java/App.java', content: 'class App {}' },
      ];
      for (const type of ['BUG_FIXING', 'REFACTORING', 'ALGORITHMS_WITH_AUTOMATIC_TESTS']) {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(composed, { type });
        const component = fixture.componentInstance;

        expect(component.sampleAvailable()).toBe(false);
        expect((fixture.nativeElement as HTMLElement).querySelector('.codicon-beaker')).toBeNull();
        component.requestSampleLoad();
        await component.loadSample();

        expect(component.sampleConfirmOpen()).toBe(false);
        expect(paths(component.draftFiles())).toEqual(paths(composed));
        fixture.destroy();
      }
    });

    describe('Spring Boot bug-fixing sample', () => {
      const composition = (stackId: string): string =>
        JSON.stringify({
          composition_version: 2,
          components: [{ id: 'api', root: 'components/api', stack_id: stackId }],
        });
      const springDraft = (stackId = 'spring-boot'): { path: string; content: string }[] => [
        { path: '.tpi/composition.json', content: composition(stackId) },
        { path: 'components/api/pom.xml', content: '<project/>' },
        { path: 'components/api/src/main/java/ar/edu/utn/Application.java', content: 'class A {}' },
        {
          path: 'components/api/src/main/java/ar/edu/utn/student/StudentService.java',
          content: 'class StudentService {}',
        },
        { path: 'tests/composition-evaluation.json', content: '{}' },
        { path: 'tests/grading.yml', content: 'old' },
        {
          path: 'tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java',
          content: 'class Old {}',
        },
      ];

      it('replaces the exercise inside the component, keeps the project around it and opens the defect', async () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(springDraft(), { type: 'BUG_FIXING' });
        const component = fixture.componentInstance;
        const readme = TestBed.inject(I18nPort).t(SPRING_BUG_FIXING_README);

        expect(component.sampleAvailable()).toBe(true);
        await component.loadSample();

        expect(component.draftFiles()).toEqual(
          replaceSpringBootExercise(springDraft(), 'components/api', readme),
        );
        const loaded = paths(component.draftFiles());
        expect(loaded).toContain('components/api/pom.xml');
        expect(loaded).toContain('.tpi/composition.json');
        expect(loaded).toContain('tests/composition-evaluation.json');
        expect(loaded).not.toContain(
          'components/api/src/main/java/ar/edu/utn/student/StudentService.java',
        );
        expect(
          loaded.filter(path => !path.startsWith('components/') && !path.startsWith('tests/')),
        ).toEqual(['.tpi/composition.json']);
        expect(component.selectedPath()).toBe(springBootSampleMainPath('components/api'));
        expect(api.syncTemplate).not.toHaveBeenCalled();
      });

      it('loads the same files when applied twice, and keeps the confirmation for a non-empty draft', async () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(springDraft(), { type: 'BUG_FIXING' });
        const component = fixture.componentInstance;

        component.requestSampleLoad();
        expect(component.sampleConfirmOpen()).toBe(true);
        await component.loadSample();
        const once = paths(component.draftFiles()).sort();
        await component.loadSample();

        expect(paths(component.draftFiles()).sort()).toEqual(once);
      });

      it('is offered only for the Spring Boot stacks and only for bug fixing or refactoring', async () => {
        for (const [stackId, type] of [
          ['aspnet-core', 'BUG_FIXING'],
          ['aspnet-core-efcore-sqlite', 'BUG_FIXING'],
          ['aspnet-core', 'REFACTORING'],
          ['spring-boot', 'ALGORITHMS_WITH_AUTOMATIC_TESTS'],
          ['spring-boot-jpa-h2', 'ALGORITHMS_WITH_AUTOMATIC_TESTS'],
        ] as const) {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(springDraft(stackId), { type });
          const component = fixture.componentInstance;

          expect(component.sampleAvailable()).toBe(false);
          await component.loadSample();

          expect(paths(component.draftFiles())).toEqual(paths(springDraft(stackId)));
          fixture.destroy();
        }
      });

      it('loads the refactoring sample for a refactoring challenge and clears the stale refactoring preview', async () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(springDraft(), { type: 'REFACTORING' });
        const component = fixture.componentInstance;
        const readme = TestBed.inject(I18nPort).t(SPRING_REFACTORING_README);

        expect(component.sampleAvailable()).toBe(true);
        expect(component.sampleTooltipKey()).toBe(
          'practicalAuthoringV2.loadSample.tooltipRefactoring',
        );
        expect(component.sampleConfirmMessageKey()).toBe(
          'practicalAuthoringV2.loadSample.confirmMessageRefactoring',
        );
        await component.loadSample();

        expect(readme).not.toBe(SPRING_REFACTORING_README);
        expect(component.draftFiles()).toEqual(
          replaceSpringBootRefactoringExercise(springDraft(), 'components/api', readme),
        );
        const loaded = paths(component.draftFiles());
        expect(loaded).toContain('components/api/pom.xml');
        expect(loaded).toContain('tests/refactoring.yml');
        expect(loaded).not.toContain(
          'components/api/src/main/java/ar/edu/utn/student/StudentService.java',
        );
        expect(component.selectedPath()).toBe(springBootRefactoringMainPath('components/api'));
        expect(api.clearRefactoringPreview).toHaveBeenCalled();
        expect(api.syncTemplate).not.toHaveBeenCalled();
      });

      it('never gives a bug-fixing challenge the refactoring sample or the other way round', async () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(springDraft(), { type: 'BUG_FIXING' });
        await fixture.componentInstance.loadSample();

        expect(paths(fixture.componentInstance.draftFiles())).not.toContain(
          'tests/refactoring.yml',
        );
        expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
      });

      it('is not offered when the composition does not declare the component stack', () => {
        const withoutStack = springDraft().map(file =>
          file.path === '.tpi/composition.json'
            ? { ...file, content: '{"components":[{"id":"api","root":"components/api"}]}' }
            : file,
        );
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(withoutStack, { type: 'BUG_FIXING' });

        expect(fixture.componentInstance.sampleAvailable()).toBe(false);
      });

      it('waits for the repository template like every other sample', async () => {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render(springDraft(), { type: 'BUG_FIXING' });
        const component = fixture.componentInstance;
        component.provisioning.markProvisioning('challenge-1');
        fixture.detectChanges();

        expect(component.sampleTemplatePending()).toBe(true);
        await component.loadSample();

        expect(paths(component.draftFiles())).toEqual(paths(springDraft()));
        component.provisioning.stop();
      });

      describe('Spring Boot with JPA and H2', () => {
        const H2 = 'spring-boot-jpa-h2';
        const persistence = [
          'components/api/src/main/java/ar/edu/utn/student/StudentRepository.java',
          'components/api/src/main/resources/schema.sql',
          'components/api/src/main/resources/data.sql',
        ].map(path => ({ path, content: 'template ' + path }));
        const h2Draft = (): { path: string; content: string }[] => [
          ...springDraft(H2),
          ...persistence,
        ];

        it('offers the bug-fixing sample and replaces the exercise inside the component', async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(h2Draft(), { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;
          const readme = TestBed.inject(I18nPort).t(SPRING_BUG_FIXING_README);

          expect(component.sampleAvailable()).toBe(true);
          expect(component.sampleTooltipKey()).toBe(
            'practicalAuthoringV2.loadSample.tooltipBugFixing',
          );
          await component.loadSample();

          expect(component.draftFiles()).toEqual(
            replaceSpringBootExercise(h2Draft(), 'components/api', readme),
          );
          expect(component.selectedPath()).toBe(springBootSampleMainPath('components/api'));
          expect(api.syncTemplate).not.toHaveBeenCalled();
        });

        it('offers the refactoring sample and clears the stale refactoring preview', async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(h2Draft(), { type: 'REFACTORING' });
          const component = fixture.componentInstance;
          const readme = TestBed.inject(I18nPort).t(SPRING_REFACTORING_README);

          expect(component.sampleAvailable()).toBe(true);
          await component.loadSample();

          expect(component.draftFiles()).toEqual(
            replaceSpringBootRefactoringExercise(h2Draft(), 'components/api', readme),
          );
          expect(paths(component.draftFiles())).toContain('tests/refactoring.yml');
          expect(api.clearRefactoringPreview).toHaveBeenCalled();
        });

        it('keeps the database setup of the stack whichever sample is loaded', async () => {
          for (const type of ['BUG_FIXING', 'REFACTORING'] as const) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(h2Draft(), { type });
            await fixture.componentInstance.loadSample();

            const loaded = paths(fixture.componentInstance.draftFiles());
            expect(loaded).toContain('components/api/src/main/resources/schema.sql');
            expect(loaded).toContain('components/api/src/main/resources/data.sql');
            expect(loaded).not.toContain(persistence[0].path);
            fixture.destroy();
          }
        });

        it('warns that the template exercise is still there and stops once a sample replaces it', async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(h2Draft(), { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;

          expect(component.untouchedTemplateMessage()).not.toBeNull();
          await component.loadSample();

          expect(component.untouchedTemplateMessage()).toBeNull();
        });

        it('is still not offered for the ASP.NET stacks, which have their own layout', () => {
          for (const stackId of ['aspnet-core', 'aspnet-core-efcore-sqlite']) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(stackId), { type: 'BUG_FIXING' });

            expect(fixture.componentInstance.sampleAvailable()).toBe(false);
            expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
            fixture.destroy();
          }
        });
      });

      describe('races while a Spring Boot sample loads (A5)', () => {
        const KINDS = ['BUG_FIXING', 'REFACTORING'] as const;
        const readmeKey = (type: string): string =>
          type === 'REFACTORING' ? SPRING_REFACTORING_README : SPRING_BUG_FIXING_README;
        const EXERCISE = 'components/api/src/main/java/ar/edu/utn/student/StudentService.java';

        it('does not apply a sample whose stack was changed by an edit while it loaded', async () => {
          for (const type of KINDS) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(), { type });
            const component = fixture.componentInstance;

            const loading = component.loadSample();
            component.editContent(composition('aspnet-core'), '.tpi/composition.json');
            await loading;

            expect(paths(component.draftFiles())).toEqual(paths(springDraft()));
            expect(component.sampleAvailable()).toBe(false);
            fixture.destroy();
          }
        });

        it('keeps an edit made to the exercise while the sample was loading', async () => {
          for (const type of KINDS) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(), { type });
            const component = fixture.componentInstance;

            const loading = component.loadSample();
            component.editContent('class Edited {}', EXERCISE);
            await loading;

            expect(component.draftFiles().find(file => file.path === EXERCISE)?.content).toBe(
              'class Edited {}',
            );
            expect(paths(component.draftFiles())).toEqual(paths(springDraft()));
            fixture.destroy();
          }
        });

        it('applies a double call once and never saves or commits by itself', async () => {
          for (const type of KINDS) {
            api.syncTemplate.mockClear();
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(), { type });
            const component = fixture.componentInstance;
            const translate = vi.spyOn(TestBed.inject(I18nPort), 't');

            await Promise.all([component.loadSample(), component.loadSample()]);

            expect(translate.mock.calls.filter(([key]) => key === readmeKey(type))).toHaveLength(1);
            expect(paths(component.draftFiles())).not.toContain(EXERCISE);
            expect(api.syncTemplate).not.toHaveBeenCalled();
            expect(component.saving()).toBe(false);
            translate.mockRestore();
            fixture.destroy();
          }
        });

        it('leaves the draft intact and says so when the Spring sample cannot be built', async () => {
          for (const type of KINDS) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(), { type });
            const i18n = TestBed.inject(I18nPort);
            const original = i18n.t.bind(i18n);
            const spy = vi
              .spyOn(i18n, 't')
              .mockImplementation((key: string, params?: Parameters<typeof original>[1]) => {
                if (key === readmeKey(type)) throw new Error('the fixture could not be built');
                return original(key, params);
              });
            const component = fixture.componentInstance;

            await component.loadSample();

            expect(paths(component.draftFiles())).toEqual(paths(springDraft()));
            expect(component.saveError()).toBe(original('practicalAuthoringV2.loadSample.error'));
            spy.mockRestore();
            fixture.destroy();
          }
        });

        it('keeps a frontend component and its files untouched next to the Spring Boot one', async () => {
          const withFrontend = [
            {
              path: '.tpi/composition.json',
              content: JSON.stringify({
                composition_version: 2,
                components: [
                  { id: 'api', root: 'components/api', stack_id: 'spring-boot' },
                  { id: 'web', root: 'frontend' },
                ],
              }),
            },
            ...springDraft().filter(file => file.path !== '.tpi/composition.json'),
            { path: 'frontend/package.json', content: '{"name":"web"}' },
            { path: 'frontend/src/main.ts', content: 'bootstrap();' },
          ];
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(withFrontend, { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;

          expect(component.sampleAvailable()).toBe(true);
          await component.loadSample();

          const loaded = component.draftFiles();
          for (const kept of [
            'frontend/package.json',
            'frontend/src/main.ts',
            '.tpi/composition.json',
          ]) {
            expect(loaded.find(file => file.path === kept)).toEqual(
              withFrontend.find(file => file.path === kept),
            );
          }
          expect(paths(loaded)).toContain(springBootSampleMainPath('components/api'));
        });

        it('does nothing while a save is running or after the confirmation is cancelled', async () => {
          for (const type of KINDS) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(), { type });
            const component = fixture.componentInstance;

            component.requestSampleLoad();
            expect(component.sampleConfirmOpen()).toBe(true);
            component.cancelSampleLoad();
            component.saving.set(true);
            await component.loadSample();

            expect(component.sampleConfirmOpen()).toBe(false);
            expect(paths(component.draftFiles())).toEqual(paths(springDraft()));
            fixture.destroy();
          }
        });
      });

      describe('warning about the untouched base template', () => {
        const callout = (): HTMLElement | null =>
          (fixture.nativeElement as HTMLElement).querySelector(
            '[data-testid="untouched-template-callout"]',
          );

        it('tells a bug-fixing challenge that still holds the generic exercise how to get a valid one', () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(springDraft(), { type: 'BUG_FIXING' });
          fixture.detectChanges();

          expect(fixture.componentInstance.untouchedTemplateMessage()).toBe(
            TestBed.inject(I18nPort).t('practicalAuthoringV2.loadSample.untouchedBugFixing'),
          );
          expect(callout()).not.toBeNull();
        });

        it('says what a refactoring challenge needs instead', () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(springDraft(), { type: 'REFACTORING' });

          expect(fixture.componentInstance.untouchedTemplateMessage()).toBe(
            TestBed.inject(I18nPort).t('practicalAuthoringV2.loadSample.untouchedRefactoring'),
          );
        });

        it('goes away once the sample replaces the exercise', async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(springDraft(), { type: 'BUG_FIXING' });
          fixture.detectChanges();
          expect(callout()).not.toBeNull();

          await fixture.componentInstance.loadSample();
          fixture.detectChanges();

          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
          expect(callout()).toBeNull();
        });

        it('stays silent for other stacks and types, which never get the Spring Boot sample', () => {
          for (const [stackId, type] of [
            ['aspnet-core', 'BUG_FIXING'],
            ['aspnet-core', 'REFACTORING'],
            ['spring-boot', 'ALGORITHMS_WITH_AUTOMATIC_TESTS'],
            ['spring-boot-jpa-h2', 'ALGORITHMS_WITH_AUTOMATIC_TESTS'],
          ] as const) {
            fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
            render(springDraft(stackId), { type });

            expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
            fixture.destroy();
          }
        });

        it('stays silent while the repository template is still arriving', () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(springDraft(), { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;
          component.provisioning.markProvisioning('challenge-1');
          fixture.detectChanges();

          expect(component.sampleTemplatePending()).toBe(true);
          expect(component.untouchedTemplateMessage()).toBeNull();
          component.provisioning.stop();
        });

        it('stays silent when the exercise was replaced by the teacher without the sample', () => {
          const replaced = springDraft().filter(file => !file.path.includes('/student/'));
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(replaced, { type: 'BUG_FIXING' });

          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
        });
      });
    });

    it('waits for the repository template: disabled and ignored while it is being created', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'BUG_FIXING' });
      const component = fixture.componentInstance;
      component.provisioning.markProvisioning('challenge-1');
      fixture.detectChanges();

      const button = (fixture.nativeElement as HTMLElement)
        .querySelector('.codicon-beaker')
        ?.closest('button');
      expect(component.sampleTemplatePending()).toBe(true);
      expect(button?.disabled).toBe(true);
      component.requestSampleLoad();
      await component.loadSample();

      expect(component.sampleConfirmOpen()).toBe(false);
      expect(paths(component.draftFiles())).toEqual(['Main.java']);
      component.provisioning.stop();
    });

    it('does not apply a sample whose import finished after the repository started provisioning', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'BUG_FIXING' });
      const component = fixture.componentInstance;

      const loading = component.loadSample();
      component.provisioning.markProvisioning('challenge-1');
      await loading;

      expect(paths(component.draftFiles())).toEqual(['Main.java']);
      component.provisioning.stop();
    });

    it('asks first for a typed challenge too and keeps everything when it is cancelled', () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'REFACTORING' });
      const component = fixture.componentInstance;

      component.requestSampleLoad();
      expect(component.sampleConfirmOpen()).toBe(true);
      component.cancelSampleLoad();

      expect(component.sampleConfirmOpen()).toBe(false);
      expect(paths(component.draftFiles())).toEqual(['Main.java']);
      expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('does nothing while a save is running', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'BUG_FIXING' });
      const component = fixture.componentInstance;
      component.saving.set(true);

      await component.loadSample();

      expect(paths(component.draftFiles())).toEqual(['Main.java']);
    });

    it('does nothing outside Java even when called directly', async () => {
      challenge.language = 'JAVASCRIPT';
      try {
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        render([{ path: 'src/index.js', content: 'export const answer = 42;' }], {
          type: 'REFACTORING',
        });

        await fixture.componentInstance.loadSample();

        expect(paths(fixture.componentInstance.draftFiles())).toEqual(['src/index.js']);
      } finally {
        challenge.language = 'JAVA';
      }
    });

    describe('JavaScript bug-fixing sample', () => {
      const JAVASCRIPT_README = 'practicalAuthoringV2.loadSample.javascriptBugFixingReadme';
      const TEMPLATE = [
        { path: 'package.json', content: '{"name":"javascript-challenge"}' },
        { path: 'package-lock.json', content: '{"lockfileVersion":3}' },
        { path: 'vitest.config.js', content: 'export default {};' },
        { path: 'index.html', content: '<main id="app"></main>' },
        { path: 'src/index.js', content: 'export function greet(name) { return name; }' },
        { path: 'visible/index.test.js', content: 'test("greets", () => {});' },
        { path: 'tests/hidden/index.spec.js', content: 'test("keeps the name", () => {});' },
      ];
      const withJavaScript = async (run: () => void | Promise<void>): Promise<void> => {
        challenge.language = 'JAVASCRIPT';
        try {
          await run();
        } finally {
          challenge.language = 'JAVA';
        }
      };

      it('loads the sample, with its translated README, and keeps the build setup of the template', async () => {
        await withJavaScript(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(TEMPLATE, { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;
          const readme = TestBed.inject(I18nPort).t(JAVASCRIPT_README);

          expect(component.sampleAvailable()).toBe(true);
          await component.loadSample();

          const loaded = paths(component.draftFiles());
          expect(readme).not.toBe(JAVASCRIPT_README);
          for (const sample of buildJavaScriptBugFixingSample(readme)) {
            expect(component.draftFiles()).toContainEqual(sample);
          }
          for (const kept of [
            'package.json',
            'package-lock.json',
            'vitest.config.js',
            'index.html',
          ]) {
            expect(loaded).toContain(kept);
          }
          expect(loaded).not.toContain('visible/index.test.js');
          expect(loaded).not.toContain('tests/hidden/index.spec.js');
          expect(component.selectedPath()).toBe(JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH);
          expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
          expect(api.syncTemplate).not.toHaveBeenCalled();
        });
      });

      it('lets a JavaScript bug-fixing challenge preview its draft and run the baseline again', async () => {
        await withJavaScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([], { type: 'BUG_FIXING' });

          expect(fixture.componentInstance.canPreviewBugFix()).toBe(true);
        });
      });

      it('does not let another JavaScript type preview a bug-fixing baseline', async () => {
        await withJavaScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([], { type: 'REFACTORING' });

          expect(fixture.componentInstance.canPreviewBugFix()).toBe(false);
        });
      });

      it('is offered for bug fixing only, not for the other JavaScript types', async () => {
        await withJavaScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(TEMPLATE, { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });
          expect(fixture.componentInstance.sampleAvailable()).toBe(false);
          fixture.destroy();

          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(TEMPLATE, { type: 'REFACTORING' });
          expect(fixture.componentInstance.sampleAvailable()).toBe(false);
        });
      });

      it('warns that the generic exercise of the JavaScript base template detects no bug, until the sample replaces it', async () => {
        await withJavaScript(async () => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(TEMPLATE, { type: 'BUG_FIXING' });
          const component = fixture.componentInstance;

          expect(component.untouchedTemplateMessage()).toBe(
            TestBed.inject(I18nPort).t('practicalAuthoringV2.loadSample.untouchedBugFixing'),
          );

          await component.loadSample();
          expect(component.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('stays silent for a JavaScript challenge of another type or once the exercise was replaced', async () => {
        await withJavaScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(TEMPLATE, { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS' });
          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
          fixture.destroy();

          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: 'src/index.js', content: 'export const pricing = 1;' }], {
            type: 'BUG_FIXING',
          });
          expect(fixture.componentInstance.untouchedTemplateMessage()).toBeNull();
        });
      });

      it('does not offer the sample over a composed project', async () => {
        await withJavaScript(() => {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render([{ path: 'components/api/src/index.js', content: 'export const a = 1;' }], {
            type: 'BUG_FIXING',
          });

          expect(fixture.componentInstance.sampleAvailable()).toBe(false);
        });
      });
    });

    it('applies a double call once', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'BUG_FIXING' });
      const translate = vi.spyOn(TestBed.inject(I18nPort), 't');

      await Promise.all([
        fixture.componentInstance.loadSample(),
        fixture.componentInstance.loadSample(),
      ]);

      const readmeReads = translate.mock.calls.filter(([key]) => key === BUG_FIXING_README);
      expect(readmeReads).toHaveLength(1);
      expect(paths(fixture.componentInstance.draftFiles())).toContain(BUG_FIXING_SAMPLE_MAIN_PATH);
    });

    it('keeps an edit made while the sample was loading', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'BUG_FIXING' });
      const component = fixture.componentInstance;

      const loading = component.loadSample();
      component.editContent('edited while loading', 'Main.java');
      await loading;

      expect(paths(component.draftFiles())).toEqual(['Main.java']);
      expect(component.draftFiles()[0].content).toBe('edited while loading');
    });

    it('does not apply the sample to another challenge the page moved to while it loaded', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'BUG_FIXING' });
      const component = fixture.componentInstance;

      const loading = component.loadSample();
      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();
      await loading;

      expect(paths(component.draftFiles())).not.toContain(BUG_FIXING_SAMPLE_MAIN_PATH);
      expect(paths(component.draftFiles())).not.toContain('tests/grading.yml');
    });

    describe('copy of the action', () => {
      const LOAD = 'practicalAuthoringV2.loadSample.';
      const KINDS = [
        { type: 'BUG_FIXING', tooltip: 'tooltipBugFixing', confirm: 'confirmMessageBugFixing' },
        {
          type: 'REFACTORING',
          tooltip: 'tooltipRefactoring',
          confirm: 'confirmMessageRefactoring',
        },
        { type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS', tooltip: 'tooltip', confirm: 'confirmMessage' },
      ];
      const actionButton = (): HTMLButtonElement | null =>
        (fixture.nativeElement as HTMLElement)
          .querySelector('i.codicon-beaker')
          ?.closest('button') ?? null;

      it('explains each kind of sample in the tooltip and keeps the accessible name', () => {
        const i18n = TestBed.inject(I18nPort);
        for (const kind of KINDS) {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(EXISTING, { type: kind.type });

          expect(actionButton()?.title).toBe(i18n.t(LOAD + kind.tooltip));
          expect(actionButton()?.title).not.toBe(LOAD + kind.tooltip);
          expect(actionButton()?.getAttribute('aria-label')).toBe(i18n.t(LOAD + 'label'));
          fixture.destroy();
        }
      });

      it('says in the confirmation which sample replaces the draft, and that nothing is saved yet', () => {
        const i18n = TestBed.inject(I18nPort);
        for (const kind of KINDS) {
          fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
          render(EXISTING, { type: kind.type });

          fixture.componentInstance.requestSampleLoad();
          fixture.detectChanges();

          const modal = (fixture.nativeElement as HTMLElement).querySelector(
            'generic-confirm-modal',
          );
          expect(modal?.textContent).toContain(i18n.t(LOAD + kind.confirm));
          fixture.destroy();
        }
      });

      it('never calls a sample validated: only the backend can say so after the save', () => {
        const i18n = TestBed.inject(I18nPort);
        for (const kind of KINDS) {
          expect(i18n.t(LOAD + kind.tooltip)).not.toMatch(/v[aá]lid/i);
          expect(i18n.t(LOAD + kind.confirm)).not.toMatch(/v[aá]lid/i);
        }
      });
    });

    it('leaves the draft intact and says so when the sample cannot be built', async () => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(EXISTING, { type: 'REFACTORING' });
      const i18n = TestBed.inject(I18nPort);
      const original = i18n.t.bind(i18n);
      vi.spyOn(i18n, 't').mockImplementation(
        (key: string, params?: Parameters<typeof original>[1]) => {
          if (key === REFACTORING_README) throw new Error('the fixture could not be built');
          return original(key, params);
        },
      );
      const component = fixture.componentInstance;

      await component.loadSample();

      expect(paths(component.draftFiles())).toEqual(['Main.java']);
      expect(component.saveError()).toBe(original('practicalAuthoringV2.loadSample.error'));
      expect(component.saveError()).not.toBe('practicalAuthoringV2.loadSample.error');
      expect(api.clearRefactoringPreview).not.toHaveBeenCalled();
    });
  });

  describe('frontend authoring support (Fase 4)', () => {
    const renderWithChallenge = (
      challengeData: Record<string, unknown>,
      files: { path: string; content: string }[],
    ): void => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({
        ...challenge,
        id: 'challenge-1',
        title: 'Java con Angular',
        ...challengeData,
      });
      api.templateFiles.hasValue = (): boolean => true;
      api.templateFiles.value = (): unknown => files;
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();
    };

    it('reads the challenge course once for every consumer of the page (sheet row43)', () => {
      // The copilot AI flag, the rubric evaluator gate, the calibration rule and the top-bar
      // crumb used to each open their own resource: four reads of the same cohort became one.
      // The page renders its own failure states, so the shared read is quiet (develop's cache).
      renderWithChallenge({ courseCohortId: COHORT_ID }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(coursesApi.getCohortById).toHaveBeenCalledTimes(1);
      expect(coursesApi.getCohortById).toHaveBeenCalledWith(COHORT_ID, { quiet: true });
    });

    const bugFixFrontendNotice = (): string | null =>
      (fixture.nativeElement as HTMLElement)
        .querySelector('[data-testid="bug-fix-frontend-callout"]')
        ?.textContent?.trim() ?? null;

    it('tells the author of a bug-fixing challenge with a frontend that only the Java project is tested', () => {
      renderWithChallenge({ type: 'BUG_FIXING', frontendKind: 'angular' }, [
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'frontend/src/main.ts', content: 'bootstrap();' },
      ]);

      expect(bugFixFrontendNotice()).toContain('Solo se corren los tests del proyecto Java');
    });

    it('tells the author that the bug can be in either project when the composition grades the frontend', () => {
      renderWithChallenge({ type: 'BUG_FIXING', frontendKind: 'typescript' }, [
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'frontend/src/main.ts', content: 'export {};' },
        {
          path: '.tpi/composition.json',
          content: JSON.stringify({
            composition_version: 2,
            components: [
              { id: 'api', function: 'BACKEND', root: '.' },
              {
                id: 'web',
                function: 'FRONTEND',
                root: 'frontend',
                stack_id: 'typescript-frontend',
              },
            ],
          }),
        },
        {
          path: 'tests/composition-evaluation.json',
          content: JSON.stringify({ selected_components: ['api', 'web'] }),
        },
      ]);

      expect(bugFixFrontendNotice()).toContain('el bug puede estar en cualquiera de los dos');
    });

    it('tells the author that only the Java project is tested when the evaluation leaves the frontend out', () => {
      renderWithChallenge({ type: 'BUG_FIXING', frontendKind: 'typescript' }, [
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'frontend/src/main.ts', content: 'export {};' },
        {
          path: '.tpi/composition.json',
          content: JSON.stringify({
            composition_version: 2,
            components: [
              { id: 'api', function: 'BACKEND', root: '.' },
              {
                id: 'web',
                function: 'FRONTEND',
                root: 'frontend',
                stack_id: 'typescript-frontend',
              },
            ],
          }),
        },
        {
          path: 'tests/composition-evaluation.json',
          content: JSON.stringify({ selected_components: ['api'] }),
        },
      ]);

      expect(bugFixFrontendNotice()).toContain('Solo se corren los tests del proyecto Java');
    });

    it('shows no bug-fixing frontend notice for another type or without a frontend', () => {
      renderWithChallenge({ type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS', frontendKind: 'angular' }, [
        { path: 'frontend/src/main.ts', content: 'bootstrap();' },
      ]);
      expect(bugFixFrontendNotice()).toBeNull();
      fixture.destroy();

      renderWithChallenge({ type: 'BUG_FIXING', frontendKind: 'none' }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);
      expect(bugFixFrontendNotice()).toBeNull();
    });

    it('shows the badge with "Frontend: Angular" when challenge has frontendKind angular', () => {
      renderWithChallenge({ frontendKind: 'angular' }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);

      const badge = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="frontend-badge"]',
      );
      expect(badge).not.toBeNull();
      expect(badge?.textContent?.trim()).toBe('Frontend: Angular');
    });

    it('does not show the badge when frontendKind is none or omitted', () => {
      renderWithChallenge({ frontendKind: 'none' }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);

      let badge = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="frontend-badge"]',
      );
      expect(badge).toBeNull();

      api.challenge.value = (): unknown => ({
        ...challenge,
        id: 'challenge-1',
        title: 'Java puro',
        frontendKind: undefined,
      });
      fixture.detectChanges();

      badge = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="frontend-badge"]',
      );
      expect(badge).toBeNull();
    });

    it('shows the empty folder callout when frontendKind is angular and no files exist under frontend/', () => {
      renderWithChallenge({ frontendKind: 'angular' }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);

      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="empty-frontend-callout"]',
      );
      expect(callout).not.toBeNull();
      expect(callout?.textContent).toContain(
        'El desafío usa Angular pero todavía no tiene archivos en frontend/.',
      );
    });

    it('does not show the empty folder callout when files exist under frontend/', () => {
      renderWithChallenge({ frontendKind: 'angular' }, [
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'frontend/package.json', content: '{\n  "name": "frontend"\n}' },
      ]);

      const callout = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="empty-frontend-callout"]',
      );
      expect(callout).toBeNull();
    });

    it('keeps the empty frontend warning for placeholders and empty files', () => {
      renderWithChallenge({ frontendKind: 'ANGULAR' }, [
        { path: 'frontend/.gitkeep', content: '' },
        { path: 'frontend/src/main.ts', content: '  ' },
      ]);
      expect(fixture.componentInstance.frontendBadgeText()).toBe('Frontend: Angular');
      expect(fixture.componentInstance.hasFrontendFiles()).toBe(false);
      expect(fixture.componentInstance.emptyFrontendWarning()).not.toBeNull();
    });

    it('normalizes the current NONE response without showing a frontend badge', () => {
      renderWithChallenge({ frontendKind: 'NONE' }, [{ path: 'README.md', content: '# Java' }]);
      expect(fixture.componentInstance.frontendBadgeText()).toBeNull();
      expect(fixture.componentInstance.emptyFrontendWarning()).toBeNull();
    });

    it('creates, edits and resolves the Monaco language for frontend files', () => {
      renderWithChallenge({ frontendKind: 'angular' }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);

      const page = fixture.componentInstance;
      expect(page.languageForPath('frontend/src/main.ts')).toBe('typescript');
      expect(page.languageForPath('frontend/index.html')).toBe('html');
      expect(page.languageForPath('frontend/styles.scss')).toBe('scss');
      expect(page.languageForPath('frontend/styles.css')).toBe('css');
      expect(page.languageForPath('frontend/package.json')).toBe('json');

      // Create folder frontend
      page.beginCreation('folder', '');
      page.newName.set('frontend');
      page.createEntry();
      expect(page.draftFiles().some(f => f.path === 'frontend/.gitkeep')).toBe(true);

      // Create file frontend/src/main.ts
      page.beginCreation('file', 'frontend/src');
      page.newName.set('main.ts');
      page.createEntry();
      expect(page.draftFiles().some(f => f.path === 'frontend/src/main.ts')).toBe(true);

      // Select and edit
      page.selectFile('frontend/src/main.ts');
      expect(page.selectedPath()).toBe('frontend/src/main.ts');
      expect(page.languageForPath(page.selectedPath()!)).toBe('typescript');

      page.editContent('const greeting: string = "hello";', 'frontend/src/main.ts');
      expect(page.draftFiles().find(f => f.path === 'frontend/src/main.ts')?.content).toBe(
        'const greeting: string = "hello";',
      );
    });

    it('keeps the frontend badge when reloading the challenge from persistence', () => {
      renderWithChallenge({ frontendKind: 'angular' }, [
        { path: 'Main.java', content: 'class Main {}' },
      ]);

      let badge = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="frontend-badge"]',
      );
      expect(badge?.textContent?.trim()).toBe('Frontend: Angular');

      // Simulate reload
      api.challenge.value = (): unknown => ({
        ...challenge,
        id: 'challenge-1',
        title: 'Java con Angular (recargado)',
        frontendKind: 'angular',
      });
      fixture.detectChanges();

      badge = (fixture.nativeElement as HTMLElement).querySelector(
        '[data-testid="frontend-badge"]',
      );
      expect(badge?.textContent?.trim()).toBe('Frontend: Angular');
    });
  });

  describe('authoring copilot', () => {
    const MAIN = 'class Main {}';
    const AFTER = 'class Main {\r\n  // árbol\r\n}\r\n';
    const OTHER_COHORT_ID = '7c9e6679-7425-40de-944b-e07fc1f90ae7';
    const operation = (
      overrides: Partial<PracticalAuthoringOperation> = {},
    ): PracticalAuthoringOperation => ({
      operationId: 'operation-1',
      challengeId: 'challenge-1',
      status: 'PENDING_DISPATCH',
      baseRevision: 'rev-1',
      snapshotSha256: 'a'.repeat(64),
      proposalId: null,
      createdAt: '2026-10-23T00:00:00Z',
      updatedAt: '2026-10-23T00:00:00Z',
      expiresAt: '2099-10-23T00:00:00Z',
      errorCode: null,
      ...overrides,
    });
    const proposal = (
      operations: PracticalAuthoringProposal['operations'],
      overrides: Partial<PracticalAuthoringProposal> = {},
    ): PracticalAuthoringProposal => ({
      proposalId: 'proposal-1',
      operationId: 'operation-1',
      challengeId: 'challenge-1',
      status: 'PENDING_REVIEW',
      baseRevision: 'rev-1',
      snapshotSha256: 'a'.repeat(64),
      summary: 'Agrega una validación.',
      operations,
      createdAt: '2026-10-23T00:00:00Z',
      updatedAt: '2026-10-23T00:00:00Z',
      expiresAt: '2099-10-23T00:00:00Z',
      decidedAt: null,
      ...overrides,
    });
    const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();
    const renderCopilot = (
      files: { path: string; content: string }[] = [{ path: 'Main.java', content: MAIN }],
      overrides: Record<string, unknown> = {},
    ): TemplateAuthoringV2PageComponent => {
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render(files, { courseCohortId: COHORT_ID, versionCommitSha: 'rev-1', ...overrides });
      return fixture.componentInstance;
    };
    const openCopilot = (
      files: { path: string; content: string }[] = [{ path: 'Main.java', content: MAIN }],
      cohort: Record<string, unknown> = {
        id: COHORT_ID,
        status: 'ACTIVE',
        aiEnabled: true,
        authoringEnabled: true,
      },
      overrides: Record<string, unknown> = {},
    ): TemplateAuthoringV2PageComponent => {
      memberships.getMembership.mockReturnValue(
        of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
      );
      coursesApi.getCohortById.mockReturnValue(of(cohort));
      const page = renderCopilot(files, overrides);
      page.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();
      return page;
    };
    const readyProposal = async (
      page: TemplateAuthoringV2PageComponent,
      operations: PracticalAuthoringProposal['operations'],
      overrides: Partial<PracticalAuthoringProposal> = {},
    ): Promise<PracticalAuthoringProposal> => {
      const ready = proposal(operations, overrides);
      const operationId = overrides.operationId ?? 'operation-1';
      copilotSnapshotValue.set(await snapshotFor(page.draftFiles(), { operationId }));
      copilotApi.createOperation.mockReturnValue(
        of(
          operation({
            status: 'READY',
            proposalId: ready.proposalId,
            operationId,
          }),
        ),
      );
      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));
      fixture.detectChanges();
      return ready;
    };
    const snapshotFor = async (
      files: readonly { path: string; content: string }[],
      overrides: Record<string, unknown> = {},
    ): Promise<Record<string, unknown>> => ({
      operationId: 'operation-1',
      challengeId: 'challenge-1',
      baseRevision: 'rev-1',
      snapshotSha256: 'a'.repeat(64),
      files: await Promise.all(
        files.map(async file => ({
          path: file.path,
          content: file.content,
          sha256: await sha256Hex(file.content),
        })),
      ),
      ...overrides,
    });
    /** A decision whose response was lost, with the proposal still available for a manual consult. */
    const lostDecision = async (): Promise<{
      page: TemplateAuthoringV2PageComponent;
      ready: PracticalAuthoringProposal;
    }> => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);
      TestBed.tick();
      fixture.detectChanges();
      return { page, ready };
    };

    it('discovers the pending proposal with no local tracking and shows it directly', async () => {
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
      ]);
      copilotPendingProposalValue.set(ready);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(copilotApi.selectPendingProposal).toHaveBeenCalledWith('challenge-1');
      expect(copilotApi.selectOperation).not.toHaveBeenCalled();
      expect(copilotApi.selectProposal).not.toHaveBeenCalled();
      expect(page.copilotRecoveryPending()).toBe(false);
      expect(page.copilotOpen()).toBe(true);
      expect(page.copilotPhase()).toBe('ready');
      expect(page.copilotProposal()).toEqual(ready);
      expect(page.copilotPreviewPath()).toBe('Main.java');
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('[data-testid="copilot-central-diff"]')).not.toBeNull();
      expect(host.textContent).toContain(ready.summary);
      const diff = fixture.debugElement.query(By.directive(MonacoDiffEditorComponent))
        .componentInstance as MonacoDiffEditorComponent;
      expect(diff.original()).toBe(MAIN);
      expect(diff.modified()).toBe(AFTER);
      expect(copilotApi.createOperation).not.toHaveBeenCalled();
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('shows the discovered proposal when its 200 settles before the template files', async () => {
      // The server answers the discovery read before the slower template/files read
      // (see reload-0062b80e-server-requests.log). Use the real service and resource
      // so the HTTP 200, the wire decoding and the seed ordering are genuine.
      TestBed.resetTestingModule();
      const files = signal<readonly { path: string; content: string }[] | undefined>(undefined);
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({
        ...challenge,
        id: 'challenge-1',
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-1',
      });
      api.templateFiles.hasValue = (): boolean => files() !== undefined;
      api.templateFiles.isLoading = (): boolean => files() === undefined;
      api.templateFiles.value = (): unknown => files();
      api.templateFiles.error = (): unknown => undefined;
      TestBed.configureTestingModule({
        imports: [TemplateAuthoringV2PageComponent],
        providers: [
          provideFakeLanguageCatalog(),
          { provide: ToastService, useValue: toast },
          { provide: ChallengeAuthoringService, useValue: api },
          { provide: ChallengeVariantsService, useValue: challengeVariantsStub() },
          { provide: RubricAuthoringService, useValue: rubricApi },
          { provide: LlmGradingRubricService, useValue: llmRubricApi },
          { provide: ChallengeCalibrationService, useValue: calibrationApi },
          { provide: CohortMembershipService, useValue: memberships },
          { provide: CoursesService, useValue: coursesApi },
          { provide: CourseCalibrationRunsService, useValue: calibrationRuns },
          { provide: CourseGoldenSetsService, useValue: calibrationGoldenSets },
          { provide: DRAFT_STORAGE, useValue: storage },
          { provide: PermissionsService, useValue: permissionsStub },
          { provide: AssistantUsageBudgetService, useValue: budgetServiceStub },
          { provide: AutoGradingStore, useValue: autoGradingStoreMock },
          provideHttpClient(withInterceptors([caseConverterInterceptor])),
          provideHttpClientTesting(),
          provideRouter([]),
          provideSpanishI18n(),
          provideChallengeRetestStub(),
          {
            provide: ActivatedRoute,
            useValue: {
              snapshot: { queryParamMap: params.getValue() },
              queryParamMap: params.asObservable(),
            },
          },
        ],
      });
      TestBed.overrideComponent(TemplateAuthoringV2PageComponent, {
        set: {
          providers: [
            ChallengeProvisioningPoller,
            { provide: PracticalAuthoringPoller, useValue: copilotPoller },
            ExecutionTargetStore,
          ],
        },
      });
      TestBed.overrideComponent(MonacoEditorComponent, { set: { template: '', imports: [] } });
      TestBed.overrideComponent(MonacoDiffEditorComponent, { set: { template: '', imports: [] } });
      TestBed.overrideComponent(AutoGradingPageComponent, {
        remove: { imports: [TestCardsSectionComponent] },
        add: { imports: [TestCardsSectionStubComponent] },
      });
      TestBed.inject(AuthService).currentUser.set(null);
      const http = TestBed.inject(HttpTestingController);

      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.detectChanges();
      TestBed.tick();
      http
        .expectOne('/api/practical-challenge/challenges/challenge-1/authoring/proposals/pending')
        .flush({
          proposal_id: 'proposal-1',
          operation_id: 'operation-1',
          challenge_id: 'challenge-1',
          status: 'PENDING_REVIEW',
          base_revision: 'rev-1',
          snapshot_sha256: 'a'.repeat(64),
          summary: 'Agrega una validación.',
          operations: [
            {
              operation: 'MODIFY',
              path: 'Main.java',
              before_sha256: 'a'.repeat(64),
              after_content: AFTER,
            },
          ],
          created_at: '2026-10-23T00:00:00Z',
          updated_at: '2026-10-23T00:00:00Z',
          expires_at: '2099-10-23T00:00:00Z',
          decided_at: null,
        });
      await settled();
      TestBed.tick();
      fixture.detectChanges();

      expect(fixture.componentInstance.copilotRecoveryPending()).toBe(true);
      expect(fixture.componentInstance.copilotPhase()).toBe('idle');

      files.set([{ path: 'Main.java', content: MAIN }]);
      TestBed.tick();
      fixture.detectChanges();

      http
        .expectOne(
          '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-1/snapshot',
        )
        .flush({
          operation_id: 'operation-1',
          challenge_id: 'challenge-1',
          base_revision: 'rev-1',
          snapshot_sha256: 'a'.repeat(64),
          files: [
            {
              path: 'Main.java',
              content: MAIN,
              sha256: await sha256Hex(MAIN),
            },
          ],
        });
      await vi.waitFor(() => expect(fixture.componentInstance.copilotPhase()).toBe('ready'));
      TestBed.tick();
      fixture.detectChanges();

      expect(fixture.componentInstance.copilotRecoveryPending()).toBe(false);
      expect(fixture.componentInstance.copilotOpen()).toBe(true);
      expect(fixture.componentInstance.copilotPreviewPath()).toBe('Main.java');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector(
          '[data-testid="copilot-central-diff"]',
        ),
      ).not.toBeNull();
      http.verify();
    });

    it('leaves the panel closed and the editor usable when discovery finds nothing', () => {
      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.selectPendingProposal).toHaveBeenCalledWith('challenge-1');
      expect(copilotApi.selectOperation).not.toHaveBeenCalled();
      expect(page.copilotRecoveryPending()).toBe(false);
      expect(page.copilotOpen()).toBe(false);
      expect(page.copilotPhase()).toBe('idle');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
    });

    it('settles discovery absence and leaves generation available without reading an operation', () => {
      const page = openCopilot();

      expect(copilotApi.selectPendingProposal).toHaveBeenCalledWith('challenge-1');
      expect(copilotApi.selectOperation).not.toHaveBeenCalled();
      expect(page.copilotRecoveryPending()).toBe(false);
      expect(page.copilotPhase()).toBe('idle');
      expect(page.copilotEnabled()).toBe(true);
      expect(page.copilotOpen()).toBe(true);
    });

    it('recovers an active tracked operation only when discovery finds no proposal', () => {
      const running = operation({ status: 'GENERATING' });
      copilotTrackedOperationValue.set(running);
      writePracticalAuthoringTracking(storage, null, 'challenge-1', running.operationId);

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.selectPendingProposal).toHaveBeenCalledWith('challenge-1');
      expect(copilotApi.selectOperation).toHaveBeenCalledWith('challenge-1', 'operation-1');
      expect(copilotPoller.observe).toHaveBeenCalledWith(running);
      expect(page.copilotOpen()).toBe(true);
      expect(page.copilotPhase()).toBe('active');
      expect(page.copilotRecoveryPending()).toBe(false);
      expect(copilotApi.createOperation).not.toHaveBeenCalled();
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('does not discover a proposal without the authoring permission', () => {
      permissionsStub.can.mockImplementation((cap: string) =>
        cap === 'configureAutoGrading' ? canConfigureAutoGrading() : false,
      );
      try {
        const page = renderCopilot();
        TestBed.tick();
        fixture.detectChanges();
        TestBed.tick();
        fixture.detectChanges();

        expect(copilotApi.selectPendingProposal).not.toHaveBeenCalled();
        expect(page.copilotRecoveryPending()).toBe(false);
        expect(page.copilotPhase()).toBe('idle');
        expect(page.copilotGateReason()).toContain('No tenés permiso');
      } finally {
        permissionsStub.can.mockImplementation((cap: string) =>
          cap === 'configureAutoGrading' ? canConfigureAutoGrading() : true,
        );
      }
    });

    it('never lets stale local tracking override the discovered proposal', async () => {
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
      ]);
      copilotPendingProposalValue.set(ready);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));
      copilotTrackedOperationValue.set(operation({ status: 'GENERATING' }));
      writePracticalAuthoringTracking(storage, null, 'challenge-1', 'operation-1');

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));
      expect(copilotApi.selectOperation).not.toHaveBeenCalled();
      expect(page.copilotProposal()).toEqual(ready);
      expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();
    });

    it('blocks generation and offers a retry when discovery fails transiently', () => {
      copilotPendingProposalError.set(new PracticalAuthoringError(503, 'unavailable'));

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotRecoveryPending()).toBe(true);
      expect(page.copilotRecoveryFailed()).toBe(true);
      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('No pudimos comprobar');
      expect(page.copilotOpen()).toBe(true);
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Volver a comprobar');
      expect(copilotApi.selectOperation).not.toHaveBeenCalled();
      expect(copilotApi.createOperation).not.toHaveBeenCalled();
    });

    it('retries a transient discovery failure until it settles', () => {
      copilotPendingProposalError.set(new PracticalAuthoringError(503, 'unavailable'));

      const page = openCopilot();
      TestBed.tick();
      fixture.detectChanges();
      expect(page.copilotRecoveryFailed()).toBe(true);

      copilotPendingProposalError.set(undefined);
      copilotPendingProposalValue.set(null);
      page.retryCopilotRecovery();
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.reloadPendingProposal).toHaveBeenCalled();
      expect(page.copilotRecoveryPending()).toBe(false);
      expect(page.copilotRecoveryFailed()).toBe(false);
      expect(page.copilotEnabled()).toBe(true);
      expect(copilotApi.createOperation).not.toHaveBeenCalled();
    });

    it('settles discovery when the deployment has no discovery route', () => {
      copilotPendingProposalError.set(new PracticalAuthoringError(404, 'not found'));

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotRecoveryPending()).toBe(false);
      expect(page.copilotRecoveryFailed()).toBe(false);
      expect(page.copilotPhase()).toBe('idle');
      expect(copilotApi.selectOperation).not.toHaveBeenCalled();
    });

    it('ignores a late discovery answer after the editor context changed', () => {
      copilotPendingProposalLoading.set(true);
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
      ]);

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      expect(copilotApi.selectPendingProposal).toHaveBeenCalledWith('challenge-1');

      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      copilotPendingProposalLoading.set(false);
      copilotPendingProposalValue.set({ ...ready, challengeId: 'challenge-1' });
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotPhase()).toBe('idle');
      expect(page.copilotProposal()).toBeNull();
    });

    it('recovers a tracked READY operation when discovery lags behind it', async () => {
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
      ]);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));
      const readyOperation = operation({ status: 'READY', proposalId: ready.proposalId });
      copilotTrackedOperationValue.set(readyOperation);
      writePracticalAuthoringTracking(storage, null, 'challenge-1', readyOperation.operationId);

      const page = renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.selectProposal).toHaveBeenCalledWith('challenge-1', ready.proposalId);
      expect(page.copilotRecoveryPending()).toBe(false);
      copilotProposalValue.set(ready);
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(page.copilotOpen()).toBe(true);
      expect(page.copilotProposal()).toEqual(ready);
      expect(copilotApi.createOperation).not.toHaveBeenCalled();
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('forgets a tracked operation the backend no longer knows', () => {
      copilotTrackedOperationError.set(new PracticalAuthoringError(404, 'not found'));
      writePracticalAuthoringTracking(storage, null, 'challenge-1', 'operation-1');

      renderCopilot();
      TestBed.tick();
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();
    });

    it('remembers the started operation and forgets it after an accepted decision', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')?.operationId).toBe(
        'operation-1',
      );

      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);

      expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).toBeNull();
    });

    it('reviews a proposed file in the central editor, not in the sidebar', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'src/old.txt', content: 'old' },
      ]);
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
        {
          operation: 'DELETE',
          path: 'src/old.txt',
          beforeSha256: 'b'.repeat(64),
          afterContent: null,
        },
      ]);
      fixture.detectChanges();

      const diff = fixture.debugElement.query(By.directive(MonacoDiffEditorComponent))
        .componentInstance as MonacoDiffEditorComponent;
      const host = fixture.nativeElement as HTMLElement;
      expect(diff.original()).toBe(MAIN);
      expect(diff.modified()).toBe(AFTER);
      expect(host.querySelector('[data-testid="copilot-central-diff"]')).not.toBeNull();
      expect(host.querySelector('[data-testid="copilot-panel"] app-monaco-diff-editor')).toBeNull();
      expect(host.textContent).not.toContain('Cambio en');
      expect(host.querySelector('.diff-review-hint')).toBeNull();
      expect(host.querySelector('.diff-review-path')?.textContent).toContain('Versión propuesta');
      expect(host.querySelector('[data-testid="copilot-preview-path"]')?.textContent?.trim()).toBe(
        'Main.java',
      );
      // The file is shown on screen, not only to screen readers.
      expect(host.querySelector('.diff-review-path .sr-status')).toBeNull();
      expect(host.querySelector('.diff-review-path code')?.textContent?.trim()).toBe('Main.java');

      page.copilotPreviewPath.set('src/old.txt');
      fixture.detectChanges();
      expect(diff.original()).toBe('old');
      expect(diff.modified()).toBe('');
    });

    it('opens duplicate basenames from the panel by their full path and not in the explorer', async () => {
      const page = openCopilot([
        { path: 'src/main/Main.java', content: 'class Main {}' },
        { path: 'src/test/Main.java', content: 'class Other {}' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'src/main/Main.java',
          beforeSha256: await sha256Hex('class Main {}'),
          afterContent: 'class Main { int main; }',
        },
        {
          operation: 'MODIFY',
          path: 'src/test/Main.java',
          beforeSha256: await sha256Hex('class Other {}'),
          afterContent: 'class Other { int test; }',
        },
      ]);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('[data-testid="explorer-copilot-selection"]')).toBeNull();
      const rows = host.querySelectorAll<HTMLElement>('#authoring-copilot .proposal-file');
      expect(rows.length).toBe(2);
      expect(rows[0].textContent).toContain('Main.java');
      expect(rows[1].textContent).toContain('Main.java');
      expect(rows[0].textContent).not.toContain('src/main/');
      expect(rows[1].textContent).not.toContain('src/test/');

      rows[1]
        .querySelector<HTMLButtonElement>('[data-testid="copilot-file-preview"] button')!
        .click();
      fixture.detectChanges();

      expect(page.copilotPreviewPath()).toBe('src/test/Main.java');
      const diff = fixture.debugElement.query(By.directive(MonacoDiffEditorComponent))
        .componentInstance as MonacoDiffEditorComponent;
      expect(diff.modified()).toBe('class Other { int test; }');
      expect(host.textContent).toContain(ready.summary);
    });

    it('returns from the proposal diff to the unchanged draft editor', async () => {
      const page = openCopilot();
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
      ]);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const draftBefore = page.draftFiles();
      const selectedBefore = page.selectedPath();

      host.querySelector<HTMLElement>('[data-testid="copilot-back-to-editor"]')!.click();
      fixture.detectChanges();

      expect(host.querySelector('[data-testid="copilot-central-diff"]')).toBeNull();
      const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent))
        .componentInstance as MonacoEditorComponent;
      expect(editor.value()).toBe(MAIN);
      expect(page.draftFiles()).toEqual(draftBefore);
      expect(page.selectedPath()).toBe(selectedBefore);
    });

    it('reports preparing instead of forbidden before the closed panel reads the permission', () => {
      memberships.getMembership.mockReturnValue(
        of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
      );
      coursesApi.getCohortById.mockReturnValue(
        of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
      );
      const page = renderCopilot([{ path: 'Main.java', content: MAIN }]);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotOpen()).toBe(false);
      expect(page.copilotGateReason()).toContain('Esperá');
      expect(page.copilotGateReason()).not.toContain('No tenés permiso');
      expect(page.copilotEnabled()).toBe(false);
      // Only the membership read is the lazy authoring permission; the course is
      // already read eagerly for the page breadcrumb, outside this gate.
      expect(memberships.getMembership).not.toHaveBeenCalled();

      page.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(memberships.getMembership).toHaveBeenCalledWith(COHORT_ID);
      expect(coursesApi.getCohortById).toHaveBeenCalledWith(COHORT_ID, { quiet: true });
      expect(page.copilotGateReason()).toBeNull();
      expect(page.copilotEnabled()).toBe(true);
    });

    it('keeps a settled denial forbidden once the lazy permission is read', () => {
      memberships.getMembership.mockReturnValue(
        of({
          courseCohortId: COHORT_ID,
          role: 'PROFESSOR_READ_ONLY',
          canRead: true,
          canWrite: false,
        }),
      );
      coursesApi.getCohortById.mockReturnValue(
        of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
      );
      const page = renderCopilot([{ path: 'Main.java', content: MAIN }]);
      page.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(memberships.getMembership).toHaveBeenCalledWith(COHORT_ID);
      expect(page.calibrationCanWrite()).toBe(false);
      expect(page.copilotGateReason()).toContain('No tenés permiso');
      expect(page.copilotEnabled()).toBe(false);
    });

    it('without a membership record, follows the teacher role in the course like the course page', () => {
      // The interceptor turns the problem+json 404 into an ApiError.
      memberships.getMembership.mockReturnValue(
        throwError(
          () =>
            new ApiError(
              {
                type: '/problems/resource-not-found',
                title: 'Not found',
                status: 404,
                detail: 'No membership record.',
                instance: `/course/course-cohorts/${COHORT_ID}/membership`,
                requestId: 'request-1',
              },
              'resource-not-found',
            ),
        ),
      );
      coursesApi.getCohortById.mockReturnValue(
        of({
          id: COHORT_ID,
          status: 'ACTIVE',
          professorRole: 'PROFESSOR',
          aiEnabled: true,
          authoringEnabled: true,
        }),
      );
      const page = renderCopilot([{ path: 'Main.java', content: MAIN }]);
      page.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.calibrationCanWrite()).toBe(true);
      expect(page.copilotGateReason()).toBeNull();
    });

    it('keeps the disabled reason when the lazy permission read fails', () => {
      memberships.getMembership.mockReturnValue(throwError(() => new Error('permission down')));
      coursesApi.getCohortById.mockReturnValue(
        of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
      );
      const page = renderCopilot([{ path: 'Main.java', content: MAIN }]);
      page.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      expect(memberships.getMembership).toHaveBeenCalledWith(COHORT_ID);
      expect(page.copilotGateReason()).toContain('no está habilitado');
      expect(page.copilotEnabled()).toBe(false);
    });

    it('fails closed when the cohort does not enable both AI and authoring', () => {
      const page = openCopilot([{ path: 'Main.java', content: MAIN }], {
        id: COHORT_ID,
        status: 'ACTIVE',
        aiEnabled: true,
        authoringEnabled: false,
      });

      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('no está habilitado');
    });

    vitestIt.each([
      { name: 'AI disabled', aiEnabled: false, authoringEnabled: true },
      { name: 'authoring disabled', aiEnabled: true, authoringEnabled: false },
    ])(
      'blocks ACCEPT when the course has $name even with a reviewed proposal',
      async ({ aiEnabled, authoringEnabled }) => {
        const page = openCopilot([{ path: 'Main.java', content: MAIN }], {
          id: COHORT_ID,
          status: 'ACTIVE',
          aiEnabled,
          authoringEnabled,
        });
        const ready = proposal([
          {
            operation: 'MODIFY',
            path: 'Main.java',
            beforeSha256: 'a'.repeat(64),
            afterContent: AFTER,
          },
        ]);
        page.copilotProposal.set(ready);
        page.copilotPhase.set('ready');

        await page.acceptCopilotProposal(['Main.java']);

        expect(copilotApi.decideProposal).not.toHaveBeenCalled();
        expect(page.copilotError()).toContain('no está habilitado');
        expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      },
    );

    it('allows generation and further acceptance while local edits stay unsaved', () => {
      const page = openCopilot();
      page.editContent('class Main { int value; }');

      expect(page.isDirty()).toBe(true);
      expect(page.copilotGateReason()).toBeNull();
      expect(page.copilotEnabled()).toBe(true);
    });

    it('reuses the idempotency key and frozen interface language only when retrying the same ambiguous creation', () => {
      const page = openCopilot();
      copilotApi.createOperation.mockReturnValueOnce(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );

      page.startCopilotGeneration('agregá un test');
      expect(page.copilotPhase()).toBe('failed');
      expect(page.copilotError()).toContain('No pudimos confirmar si la generación se inició');
      const first = copilotApi.createOperation.mock.calls[0][0] as {
        idempotencyKey: string;
        language: string;
      };
      expect(first.language).toBe('es');

      void TestBed.inject(I18nPort).setLang('en');

      copilotApi.createOperation.mockReturnValueOnce(of(operation()));
      page.startCopilotGeneration('agregá un test');
      const second = copilotApi.createOperation.mock.calls[1][0] as {
        idempotencyKey: string;
        language: string;
      };

      expect(second.idempotencyKey).toBe(first.idempotencyKey);
      expect(second.language).toBe('es');
      expect(copilotPoller.observe).toHaveBeenCalledTimes(1);

      copilotApi.createOperation.mockReturnValueOnce(of(operation()));
      page.startCopilotGeneration('otra instrucción');
      const third = copilotApi.createOperation.mock.calls[2][0] as {
        idempotencyKey: string;
        language: string;
      };

      expect(third.idempotencyKey).not.toBe(first.idempotencyKey);
      expect(third.language).toBe('en');
    });

    it('freezes the complete unsaved draft and sends it with the generate request', () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java', content: '' },
      ]);
      page.editContent('class Main { int draft; }', 'Main.java');
      page.draftFiles.set([{ path: 'Main.java', content: 'class Main { int draft; }' }]);
      copilotApi.createOperation.mockReturnValue(of(operation()));

      page.startCopilotGeneration('agregá un test privado');

      const [start] = copilotApi.createOperation.mock.calls[0] as [
        {
          instruction: string;
          baseRevision: string;
          draftFiles: { path: string; content: string }[];
        },
      ];
      expect(start.baseRevision).toBe('rev-1');
      expect(start.draftFiles).toEqual([
        { path: 'Main.java', content: 'class Main { int draft; }' },
      ]);
    });

    it('keeps the original frozen draft and key for an ambiguous retry after the editor changed', () => {
      const page = openCopilot();
      page.editContent('class Main { int first; }', 'Main.java');
      copilotApi.createOperation.mockReturnValueOnce(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );

      page.startCopilotGeneration('agregá un test');
      const first = copilotApi.createOperation.mock.calls[0][0] as {
        idempotencyKey: string;
        draftFiles: { path: string; content: string }[];
      };

      page.editContent('class Main { int second; }', 'Main.java');
      copilotApi.createOperation.mockReturnValueOnce(of(operation()));
      page.startCopilotGeneration('agregá un test');
      const retryAfterEdit = copilotApi.createOperation.mock.calls[1][0] as {
        idempotencyKey: string;
        draftFiles: { path: string; content: string }[];
      };
      expect(retryAfterEdit.idempotencyKey).toBe(first.idempotencyKey);
      expect(retryAfterEdit.draftFiles).toEqual(first.draftFiles);

      copilotApi.createOperation.mockReturnValueOnce(of(operation()));
      page.startCopilotGeneration('otra instrucción');
      const latest = copilotApi.createOperation.mock.calls[2][0] as {
        idempotencyKey: string;
        draftFiles: { path: string; content: string }[];
      };
      expect(latest.idempotencyKey).not.toBe(first.idempotencyKey);
      expect(latest.draftFiles).toEqual([
        { path: 'Main.java', content: 'class Main { int second; }' },
      ]);
    });

    it('proves the live server snapshot against the frozen draft before showing the proposal', async () => {
      const FROZEN = 'class Main { int frozen; }';
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      page.editContent(FROZEN, 'Main.java');
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(FROZEN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );

      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.selectSnapshot).toHaveBeenCalledWith('challenge-1', 'operation-1');
      expect(page.copilotPhase()).not.toBe('ready');
      expect(page.copilotProposal()).toBeNull();

      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: FROZEN }]));
      TestBed.tick();
      fixture.detectChanges();
      // The snapshot proof hashes every file with Web Crypto, so wait for its promise.
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(page.copilotPhase()).toBe('ready');
      expect(page.copilotProposal()).toEqual(ready);
    });

    it('fails closed when the server snapshot is not the complete frozen draft', async () => {
      const FROZEN = 'class Main { int frozen; }';
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      page.editContent(FROZEN, 'Main.java');
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );

      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));
      TestBed.tick();
      fixture.detectChanges();
      // The hash proof is asynchronous: wait for the failure it settles, not the tick.
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('failed'));

      expect(page.copilotPhase()).toBe('failed');
      expect(page.copilotError()).not.toBe('');
      expect(page.copilotProposal()).toBeNull();
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: FROZEN }]);
    });

    it('accepts from the generating draft as merge base after a post-generation local edit', async () => {
      const GENERATION = 'class Main {\n  int accepted = 1;\n  void a() {}\n  void c() {}\n}\n';
      const CURRENT =
        'class Main {\n  int accepted = 1;\n  int local = 2;\n  void a() {}\n  void c() {}\n}\n';
      const PROPOSED =
        'class Main {\n  int accepted = 1;\n  void a() { int remote; }\n  void c() {}\n}\n';
      const MERGED =
        'class Main {\n  int accepted = 1;\n  int local = 2;\n  void a() { int remote; }\n  void c() {}\n}\n';
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      page.editContent(GENERATION, 'Main.java');
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(GENERATION),
          afterContent: PROPOSED,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );
      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: GENERATION }]));
      TestBed.tick();
      fixture.detectChanges();
      // The snapshot proof hashes every file with Web Crypto, so wait for its promise.
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));
      expect(page.copilotPhase()).toBe('ready');

      page.editContent(CURRENT, 'Main.java');
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);

      expect(page.copilotError()).toBe('');
      expect(page.copilotPhase()).toBe('accepted');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MERGED }]);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('keeps a genuine post-generation overlap and applies nothing', async () => {
      const GENERATION = 'class Main {\n  int value = 1;\n}\n';
      const CURRENT = 'class Main {\n  int value = 2;\n}\n';
      const PROPOSED = 'class Main {\n  int value = 3;\n}\n';
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      page.editContent(GENERATION, 'Main.java');
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(GENERATION),
          afterContent: PROPOSED,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );
      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: GENERATION }]));
      TestBed.tick();
      fixture.detectChanges();
      // The snapshot proof hashes every file with Web Crypto, so wait for its promise.
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      page.editContent(CURRENT, 'Main.java');
      await page.acceptCopilotProposal(['Main.java']);

      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
      expect(page.copilotError()).toContain('superponen');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: CURRENT }]);
    });

    it('recovers the pending proposal with the server generating base without overwriting the draft', async () => {
      const GENERATION = 'class Main {\n  int accepted = 1;\n  void a() {}\n}\n';
      const CURRENT = 'class Main {\n  int accepted = 1;\n  int local = 2;\n  void a() {}\n}\n';
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(GENERATION),
          afterContent: 'class Main {\n  int accepted = 1;\n  void a() { int remote; }\n}\n',
        },
      ]);
      copilotPendingProposalValue.set(ready);

      const page = renderCopilot([{ path: 'Main.java', content: CURRENT }], {
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-1',
      });
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.selectSnapshot).toHaveBeenCalledWith('challenge-1', 'operation-1');
      expect(page.copilotPhase()).not.toBe('ready');

      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: GENERATION }]));
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: CURRENT }]);
      expect(page.centralPreview()?.original).toBe(GENERATION);
    });

    it('blocks a recovered proposal when the snapshot cannot be read', async () => {
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: 'a'.repeat(64),
          afterContent: AFTER,
        },
      ]);
      copilotPendingProposalValue.set(ready);
      copilotSnapshotError.set(new PracticalAuthoringError(404, 'not found'));

      const page = renderCopilot([{ path: 'Main.java', content: MAIN }], {
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-1',
      });
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('failed'));

      expect(page.copilotError()).not.toBe('');
      expect(page.copilotProposal()).toBeNull();
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('sends the clean complete draft and always proves its snapshot before ready', async () => {
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );

      page.startCopilotGeneration('agregá una validación');
      const [start] = copilotApi.createOperation.mock.calls[0] as [
        { draftFiles: { path: string; content: string }[] },
      ];
      expect(start.draftFiles).toEqual([{ path: 'Main.java', content: MAIN }]);

      copilotProposalValue.set(ready);
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.selectSnapshot).toHaveBeenCalledWith('challenge-1', 'operation-1');
      expect(page.copilotPhase()).not.toBe('ready');

      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(page.copilotProposal()).toEqual(ready);
    });

    it('fails closed when the settled snapshot belongs to another operation', async () => {
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );
      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      TestBed.tick();
      fixture.detectChanges();

      copilotSnapshotValue.set(
        await snapshotFor([{ path: 'Main.java', content: MAIN }], {
          operationId: 'operation-2',
        }),
      );
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('failed'));

      expect(page.copilotError()).not.toBe('');
      expect(page.copilotProposal()).toBeNull();
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('fails closed when the snapshot shape makes the hash proof impossible', async () => {
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );
      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      copilotSnapshotValue.set({
        operationId: 'operation-1',
        challengeId: 'challenge-1',
        baseRevision: 'rev-1',
        snapshotSha256: 'a'.repeat(64),
        files: null,
      });
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('failed'));

      expect(page.copilotError()).not.toBe('');
      expect(page.copilotProposal()).toBeNull();
      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('keeps the tracked operation and retries the snapshot without generating again', async () => {
      const page = openCopilot([{ path: 'Main.java', content: MAIN }]);
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.createOperation.mockReturnValue(
        of(operation({ status: 'READY', proposalId: ready.proposalId })),
      );
      page.startCopilotGeneration('agregá una validación');
      copilotProposalValue.set(ready);
      TestBed.tick();
      fixture.detectChanges();

      copilotSnapshotError.set(new PracticalAuthoringError(503, 'unavailable'));
      TestBed.tick();
      fixture.detectChanges();
      await settled();

      expect(page.copilotPhase()).toBe('failed');
      expect(page.copilotRecoveryFailed()).toBe(true);
      expect(page.copilotRecoveryPending()).toBe(true);
      expect(page.copilotEnabled()).toBe(false);
      expect(readPracticalAuthoringTracking(storage, null, 'challenge-1')).not.toBeNull();

      copilotSnapshotError.set(undefined);
      page.retryCopilotRecovery();
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));
      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(copilotApi.reloadSnapshot).toHaveBeenCalled();
      expect(copilotApi.createOperation).toHaveBeenCalledTimes(1);
      expect(page.copilotRecoveryFailed()).toBe(false);
      expect(page.copilotPhase()).toBe('ready');
      expect(page.copilotProposal()).toEqual(ready);
    });

    it('settles a polled READY operation without a snapshot request loop', async () => {
      const page = openCopilot();
      const ready = proposal([
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotProposalValue.set(ready);
      copilotSnapshotValue.set(await snapshotFor([{ path: 'Main.java', content: MAIN }]));
      copilotOperation.set(operation({ status: 'READY', proposalId: ready.proposalId }));

      TestBed.tick();
      fixture.detectChanges();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('ready'));

      expect(page.copilotProposal()).toEqual(ready);
      expect(copilotApi.selectSnapshot).toHaveBeenCalledTimes(1);

      for (let tick = 0; tick < 3; tick += 1) {
        TestBed.tick();
        fixture.detectChanges();
        await settled();
      }

      expect(page.copilotPhase()).toBe('ready');
      expect(page.copilotProposal()).toEqual(ready);
      expect(copilotApi.selectSnapshot).toHaveBeenCalledTimes(1);
    });

    vitestIt.each([
      {
        name: 'stale',
        error: new PracticalAuthoringError(409, 'stale', {
          code: 'stale_authoring_proposal',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
        phase: 'stale' as const,
        text: 'La revisión cambió y la propuesta quedó desactualizada.',
      },
      {
        name: 'expired',
        error: new PracticalAuthoringError(410, 'expired'),
        phase: 'expired' as const,
        text: 'La propuesta expiró.',
      },
      {
        name: 'failed',
        error: new PracticalAuthoringError(503, 'unavailable'),
        phase: 'failed' as const,
        text: 'No pudimos completar la operación del copiloto.',
      },
    ])(
      'does not read the proposal value while the resource is in error ($name)',
      ({ error, phase, text }) => {
        const page = openCopilot();
        const value = vi.spyOn(copilotProposalResource, 'value');
        try {
          page.copilotPhase.set('active');
          copilotProposalError.set(error);
          TestBed.tick();

          expect(() => fixture.detectChanges()).not.toThrow();
          expect(value).not.toHaveBeenCalled();
          expect(page.copilotPhase()).toBe(phase);
          if (phase === 'failed') expect(page.copilotError()).toContain(text);
          else expect(page.copilotStatus()).toContain(text);
          expect((fixture.nativeElement as HTMLElement).textContent).toContain(text);
        } finally {
          value.mockRestore();
        }
      },
    );

    it('presents a locally expired operation and lets the professor generate again', () => {
      const page = openCopilot();
      copilotOperation.set(operation({ status: 'EXPIRED' }));
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotPhase()).toBe('expired');
      expect(page.copilotStatus()).toContain('La propuesta expiró');
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('[data-testid="copilot-instruction"]'),
      ).not.toBeNull();

      copilotApi.createOperation.mockReturnValue(of(operation()));
      page.startCopilotGeneration('otra instrucción');

      const [start] = copilotApi.createOperation.mock.calls[0] as [{ instruction: string }];
      expect(start.instruction).toBe('otra instrucción');
      expect(copilotPoller.observe).toHaveBeenCalled();
      expect(page.copilotPhase()).toBe('active');
    });

    it('accepts a reviewed subset into the draft without saving or syncing', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );

      await page.acceptCopilotProposal(['Main.java']);

      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: AFTER }]);
      expect(page.pendingChanges()).toBe(1);
      expect(page.copilotPhase()).toBe('accepted');
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(api.contentStatus.reload).not.toHaveBeenCalled();
      expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual([
        { path: 'Main.java', content: AFTER },
      ]);
    });

    it('only applies the operations returned by ACCEPT, never the whole proposal', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
        {
          operation: 'CREATE',
          path: 'src/main/a_B.java',
          beforeSha256: null,
          afterContent: 'class Nueva {}',
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({
          ...ready,
          status: 'ACCEPTED' as const,
          operations: [ready.operations[1]],
        }),
      );

      await page.acceptCopilotProposal(['Main.java', 'src/main/a_B.java']);

      expect(page.draftFiles()).toEqual([
        { path: 'Main.java', content: MAIN },
        { path: 'src/main/a_B.java', content: 'class Nueva {}' },
      ]);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('composes two generate+accept cycles on the same file without saving', async () => {
      const BASE = 'class Main {\n  void a() {}\n  void c() {}\n}\n';
      const FIRST = 'class Main {\n  void a() { int local; }\n  void c() {}\n}\n';
      // Generated from FIRST: keeps the accepted local edit and only adds b.
      const SECOND = 'class Main {\n  void a() { int local; }\n  void c() {}\n  void b() {}\n}\n';
      const page = openCopilot([{ path: 'Main.java', content: BASE }]);

      const first = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(BASE),
          afterContent: FIRST,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...first, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);

      expect(page.copilotPhase()).toBe('accepted');
      expect(page.isDirty()).toBe(true);
      expect(page.copilotEnabled()).toBe(true);

      const second = await readyProposal(
        page,
        [
          {
            operation: 'MODIFY',
            path: 'Main.java',
            beforeSha256: await sha256Hex(FIRST),
            afterContent: SECOND,
          },
        ],
        { proposalId: 'proposal-2', operationId: 'operation-2' },
      );
      expect(page.copilotGateReason()).toBeNull();
      copilotApi.decideProposal.mockReturnValue(
        of({ ...second, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:02Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);

      const merged = page.draftFiles().find(file => file.path === 'Main.java')?.content ?? '';
      expect(merged).toContain('int local;');
      expect(merged).toContain('void b() {}');
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(page.isDirty()).toBe(true);
      expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual([
        { path: 'Main.java', content: merged },
      ]);
    });

    it('accepts after a rejection when the new proposal repeats an accepted hunk', async () => {
      const BASE = 'class Main {\r\n  void a() {}\r\n  void c() {}\r\n}\r\n';
      const FIRST = 'class Main {\r\n  void a() { int local; } // árbol\r\n  void c() {}\r\n}\r\n';
      const REJECTED = 'class Main {\r\n  void a() { int rejected; }\r\n  void c() {}\r\n}\r\n';
      const SECOND =
        'class Main {\r\n  void a() { int local; } // árbol\r\n  void c() {}\r\n  void b() {}\r\n}\r\n';
      const page = openCopilot([{ path: 'Main.java', content: BASE }]);

      const first = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(BASE),
          afterContent: FIRST,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...first, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: FIRST }]);

      const rejected = await readyProposal(
        page,
        [
          {
            operation: 'MODIFY',
            path: 'Main.java',
            beforeSha256: await sha256Hex(FIRST),
            afterContent: REJECTED,
          },
        ],
        { proposalId: 'proposal-rejected', operationId: 'operation-rejected' },
      );
      copilotApi.decideProposal.mockReturnValue(of({ ...rejected, status: 'REJECTED' }));
      await page.rejectCopilotProposal();
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: FIRST }]);

      const second = await readyProposal(
        page,
        [
          {
            operation: 'MODIFY',
            path: 'Main.java',
            beforeSha256: await sha256Hex(FIRST),
            afterContent: SECOND,
          },
        ],
        { proposalId: 'proposal-2', operationId: 'operation-2' },
      );
      copilotApi.decideProposal.mockReturnValue(
        of({ ...second, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:02Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);

      expect(page.copilotError()).toBe('');
      expect(page.copilotPhase()).toBe('accepted');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: SECOND }]);
      expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual([
        { path: 'Main.java', content: SECOND },
      ]);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('fails closed when a second proposal overlaps the local accepted bytes', async () => {
      const BASE = 'class Main {\n  void a() {}\n  void c() {}\n}\n';
      const FIRST = 'class Main {\n  void a() { int local; }\n  void c() {}\n}\n';
      const SECOND = 'class Main {\n  void a() { int remote; }\n  void c() {}\n}\n';
      const page = openCopilot([{ path: 'Main.java', content: BASE }]);

      const first = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(BASE),
          afterContent: FIRST,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...first, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      await page.acceptCopilotProposal(['Main.java']);

      await readyProposal(
        page,
        [
          {
            operation: 'MODIFY',
            path: 'Main.java',
            beforeSha256: await sha256Hex(FIRST),
            afterContent: SECOND,
          },
        ],
        { proposalId: 'proposal-2', operationId: 'operation-2' },
      );
      const overlapping = FIRST.replace('int local;', 'int local; int later;');
      page.editContent(overlapping, 'Main.java');
      await page.acceptCopilotProposal(['Main.java']);

      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(page.copilotPhase()).toBe('ready');
      expect(page.copilotError()).toContain('se superponen');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: overlapping }]);
    });

    it('shows accepted new, modified and deleted files in the explorer against the saved baseline', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'old.txt', content: 'old' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
        {
          operation: 'DELETE',
          path: 'old.txt',
          beforeSha256: await sha256Hex('old'),
          afterContent: null,
        },
        {
          operation: 'CREATE',
          path: 'src/main/New.java',
          beforeSha256: null,
          afterContent: 'class New {}',
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );

      await page.acceptCopilotProposal(['Main.java', 'old.txt', 'src/main/New.java']);

      const statuses = new Map(page.worktreeStatuses().map(status => [status.path, status.kind]));
      expect(statuses.get('Main.java')).toBe('modified');
      expect(statuses.get('old.txt')).toBe('deleted');
      expect(statuses.get('src/main/New.java')).toBe('new');
      expect(statuses.size).toBe(3);
      expect(page.copilotProposal()).toBeNull();
      expect(page.copilotSelectedList()).toEqual([]);
      expect(page.copilotPreviewPath()).toBeNull();
      expect(api.syncTemplate).not.toHaveBeenCalled();

      page.copilotPreviewPath.set('old.txt');
      fixture.detectChanges();
      expect(page.centralPreview()).toEqual({
        path: 'old.txt',
        operation: 'DELETE',
        original: 'old',
        modified: '',
      });
    });

    it('applies the actual rendered ACCEPT click to the draft, local storage and existing Save', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'old.txt', content: 'old' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
        {
          operation: 'DELETE',
          path: 'old.txt',
          beforeSha256: await sha256Hex('old'),
          afterContent: null,
        },
        {
          operation: 'CREATE',
          path: 'src/main/a_B.java',
          beforeSha256: null,
          afterContent: 'class Nueva {}',
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const accept = host.querySelector<HTMLElement>('[data-testid="copilot-accept"]')!;
      accept.click();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('accepted'));
      fixture.detectChanges();

      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(copilotApi.decideProposal).toHaveBeenCalledWith({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'ACCEPT',
        acceptedPaths: ['Main.java', 'old.txt', 'src/main/a_B.java'],
      });
      expect(page.draftFiles()).toEqual([
        { path: 'Main.java', content: AFTER },
        { path: 'src/main/a_B.java', content: 'class Nueva {}' },
      ]);
      expect(page.isDirty()).toBe(true);
      expect(page.pendingChanges()).toBe(3);
      expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual([
        { path: 'Main.java', content: AFTER },
        { path: 'src/main/a_B.java', content: 'class Nueva {}' },
      ]);
      const editor = fixture.debugElement.query(By.directive(MonacoEditorComponent))
        .componentInstance as MonacoEditorComponent;
      expect(editor.value()).toBe(AFTER);
      expect(host.querySelector('[data-testid="copilot-central-diff"]')).toBeNull();
      expect(api.syncTemplate).not.toHaveBeenCalled();

      saveWithPrompt();
      await vi.waitFor(() => expect(api.syncTemplate).toHaveBeenCalledTimes(1));
      expectSynced(
        [
          { path: 'Main.java', content: AFTER },
          { path: 'src/main/a_B.java', content: 'class Nueva {}' },
        ],
        ['old.txt'],
      );
    });

    it('sends the rendered ACCEPT from an insecure-context browser without Web Crypto', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );
      fixture.detectChanges();

      // http:// on a non-loopback host exposes no Web Crypto at all.
      vi.stubGlobal('crypto', {});
      try {
        const host = fixture.nativeElement as HTMLElement;
        host.querySelector<HTMLElement>('[data-testid="copilot-accept"]')!.click();
        await vi.waitFor(() => expect(page.copilotPhase()).toBe('accepted'));
      } finally {
        vi.unstubAllGlobals();
      }

      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: AFTER }]);
      expect(page.isDirty()).toBe(true);
      expect(readAuthoringDraft(storage, 'challenge-1')?.files).toEqual([
        { path: 'Main.java', content: AFTER },
      ]);
    });

    it('sends only the subset selected in the rendered panel and preserves the rest', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'old.txt', content: 'old' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
        {
          operation: 'DELETE',
          path: 'old.txt',
          beforeSha256: await sha256Hex('old'),
          afterContent: null,
        },
        {
          operation: 'CREATE',
          path: 'src/main/a_B.java',
          beforeSha256: null,
          afterContent: 'class Nueva {}',
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({
          ...ready,
          status: 'ACCEPTED' as const,
          operations: [ready.operations[0], ready.operations[2]],
        }),
      );
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('[data-testid="copilot-changes"]')).toBeNull();
      expect(host.querySelector('[data-testid="explorer-copilot-selection"]')).toBeNull();
      const oldFile = host.querySelector<HTMLInputElement>(
        'li[data-path="old.txt"] input[type="checkbox"]',
      );
      expect(oldFile?.checked).toBe(true);
      oldFile?.click();
      fixture.detectChanges();
      expect(page.copilotSelectedList()).toEqual(['Main.java', 'src/main/a_B.java']);

      host.querySelector<HTMLElement>('[data-testid="copilot-accept"]')!.click();
      await vi.waitFor(() => expect(page.copilotPhase()).toBe('accepted'));

      expect(copilotApi.decideProposal).toHaveBeenCalledWith({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'ACCEPT',
        acceptedPaths: ['Main.java', 'src/main/a_B.java'],
      });
      expect(page.draftFiles()).toEqual([
        { path: 'Main.java', content: AFTER },
        { path: 'old.txt', content: 'old' },
        { path: 'src/main/a_B.java', content: 'class Nueva {}' },
      ]);
      expect(page.isDirty()).toBe(true);
    });

    it('does not overwrite an edit made while the decision is in flight', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const decision = new Subject<PracticalAuthoringProposal>();
      copilotApi.decideProposal.mockReturnValue(decision.asObservable());

      const pending = page.acceptCopilotProposal(['Main.java']);
      await vi.waitFor(() => expect(copilotApi.decideProposal).toHaveBeenCalled());
      const edited = 'class Main { int edited; }';
      page.editContent(edited);
      decision.next({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      decision.complete();
      await pending;

      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: edited }]);
      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.copilotConfirmed()).toBe(true);
      expect(page.copilotStatus()).toContain('El servidor registró la aceptación');
      expect(page.copilotError()).toContain('Tu borrador cambió');
      expect(page.copilotError()).toContain('No repitas la aceptación');
      expect(page.copilotError()).not.toContain('volvé a intentar');
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('drops the confirmed hint when a consult returns the original change set', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const decision = new Subject<PracticalAuthoringProposal>();
      copilotApi.decideProposal.mockReturnValue(decision.asObservable());

      const pending = page.acceptCopilotProposal(['Main.java']);
      await vi.waitFor(() => expect(copilotApi.decideProposal).toHaveBeenCalled());
      page.editContent('class Main { int edited; }');
      decision.next({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      decision.complete();
      await pending;
      expect(page.copilotConfirmed()).toBe(true);

      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();
      expect(page.copilotConfirmed()).toBe(true);
      expect(page.copilotConsulting()).toBe(true);

      copilotProposalValue.set({
        ...ready,
        status: 'ACCEPTED',
        decidedAt: '2026-10-23T00:00:01Z',
      });
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConfirmed()).toBe(false);
      expect(page.copilotStatus()).toContain('no el subconjunto aceptado');
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
    });

    it('does not merge an unselected edit made while the decision is in flight', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'Other.java', content: 'class Other {}' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const decision = new Subject<PracticalAuthoringProposal>();
      copilotApi.decideProposal.mockReturnValue(decision.asObservable());

      const pending = page.acceptCopilotProposal(['Main.java']);
      await vi.waitFor(() => expect(copilotApi.decideProposal).toHaveBeenCalled());
      const other = 'class Other { int changed; }';
      page.editContent(other, 'Other.java');
      decision.next({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      decision.complete();
      await pending;

      expect(page.draftFiles()).toEqual([
        { path: 'Main.java', content: MAIN },
        { path: 'Other.java', content: other },
      ]);
      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.copilotConfirmed()).toBe(true);
      expect(page.copilotStatus()).toContain('El servidor registró la aceptación');
      expect(page.copilotError()).toContain('Tu borrador cambió');
      expect(page.copilotError()).toContain('No repitas la aceptación');
      expect(page.copilotError()).not.toContain('volvé a intentar');
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(api.contentStatus.reload).not.toHaveBeenCalled();
    });

    it('ignores a create response that resolves after the page is destroyed', () => {
      const page = openCopilot();
      const create = new Subject<PracticalAuthoringOperation>();
      copilotApi.createOperation.mockReturnValue(create.asObservable());
      page.startCopilotGeneration('agregá una validación');
      copilotApi.clearProposal.mockClear();
      copilotPoller.observe.mockClear();

      fixture.destroy();
      create.next(operation({ status: 'PENDING_DISPATCH' }));
      create.complete();

      expect(copilotPoller.observe).not.toHaveBeenCalled();
      expect(copilotApi.selectProposal).not.toHaveBeenCalled();
      expect(copilotApi.clearProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('does not apply a decision that resolves after the page is destroyed', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const decision = new Subject<PracticalAuthoringProposal>();
      copilotApi.decideProposal.mockReturnValue(decision.asObservable());

      const pending = page.acceptCopilotProposal(['Main.java']);
      await vi.waitFor(() => expect(copilotApi.decideProposal).toHaveBeenCalled());
      copilotApi.clearProposal.mockClear();
      fixture.destroy();
      decision.next({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      decision.complete();
      await pending;

      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(page.copilotPhase()).toBe('idle');
      expect(copilotApi.clearProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(api.contentStatus.reload).not.toHaveBeenCalled();
    });

    it('rejects a draft change that lands while the pre-POST hashes are pending', async () => {
      const page = openCopilot();
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);

      const pending = page.acceptCopilotProposal(['Main.java']);
      const edited = 'class Main { int edited; }';
      page.editContent(edited);
      await pending;

      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: edited }]);
      expect(page.copilotError()).toContain(
        'Tu borrador cambió mientras se confirmaba la decisión',
      );
      expect(page.copilotError()).toContain('volvé a intentar');
    });

    it('re-checks the editor context after the deferred pre-POST validation', async () => {
      const page = openCopilot();
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...proposal([]), status: 'ACCEPTED' as const }),
      );

      const pending = page.acceptCopilotProposal(['Main.java']);
      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();
      await pending;

      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
    });

    it('ignores an ACCEPT that resolves after the editor context changed', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const decision = new Subject<PracticalAuthoringProposal>();
      copilotApi.decideProposal.mockReturnValue(decision.asObservable());

      const pending = page.acceptCopilotProposal(['Main.java']);
      await vi.waitFor(() => expect(copilotApi.decideProposal).toHaveBeenCalled());
      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();
      decision.next({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      decision.complete();
      await pending;

      expect(page.copilotPhase()).not.toBe('accepted');
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('keeps a lost decision uncertain, never retries it and never applies the GET', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );

      await page.acceptCopilotProposal(['Main.java']);

      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();

      copilotProposalValue.set({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.copilotStatus()).toContain('El servidor registró la aceptación');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('waits for the consulted proposal reload instead of settling on the cached value', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);
      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.copilotConfirmed()).toBe(false);

      // httpResource.reload keeps the previous PENDING_REVIEW value while the GET is in flight.
      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();

      expect(copilotApi.reloadProposal).toHaveBeenCalledTimes(1);
      expect(page.copilotConsulting()).toBe(true);
      expect(page.copilotStatus()).toContain('Consultando');
      expect(page.copilotStatus()).not.toContain('sigue pendiente');
      expect(page.copilotConfirmed()).toBe(false);

      copilotProposalValue.set({
        ...ready,
        status: 'ACCEPTED',
        decidedAt: '2026-10-23T00:00:01Z',
      });
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(false);
      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.copilotStatus()).toContain('El servidor registró la aceptación');
      expect(page.copilotStatus()).toContain('no el subconjunto aceptado');
      expect(page.copilotConfirmed()).toBe(false);
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(page.isDirty()).toBe(false);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('does not settle a manual consult on the cached proposal error', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);

      copilotProposalLoading.set(true);
      copilotProposalError.set(new PracticalAuthoringError(503, 'unavailable'));
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(true);
      expect(page.copilotStatus()).toContain('Consultando');
      expect(page.copilotStatus()).not.toContain('No pudimos consultar el estado');

      copilotProposalError.set(undefined);
      copilotProposalValue.set({ ...ready, status: 'REJECTED' });
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(false);
      expect(page.copilotStatus()).toContain('El servidor registró el rechazo');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
    });

    it('maps an expired proposal found by the consult instead of a generic failure', async () => {
      const page = openCopilot();
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);

      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();
      expect(page.copilotConsulting()).toBe(true);

      copilotProposalValue.set(undefined);
      copilotProposalError.set(
        new PracticalAuthoringError(410, 'expired', {
          code: 'authoring_proposal_expired',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      );
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(false);
      expect(page.copilotPhase()).toBe('expired');
      expect(page.copilotStatus()).toContain('La propuesta expiró');
      expect(page.copilotProposal()).toBeNull();
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('maps a stale proposal found by the consult instead of a generic failure', async () => {
      const page = openCopilot();
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);

      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();

      copilotProposalValue.set(undefined);
      copilotProposalError.set(
        new PracticalAuthoringError(409, 'stale', {
          code: 'stale_authoring_proposal',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      );
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(false);
      expect(page.copilotPhase()).toBe('stale');
      expect(page.copilotStatus()).toContain('desactualizada');
      expect(page.copilotProposal()).toBeNull();
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('reports a transient consult failure and lets the professor retry manually', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);

      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();
      expect(page.copilotConsulting()).toBe(true);

      copilotProposalValue.set(undefined);
      copilotProposalError.set(new PracticalAuthoringError(503, 'unavailable'));
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(false);
      expect(page.copilotPhase()).toBe('uncertain');
      expect(page.copilotStatus()).toContain('No pudimos consultar el estado');
      expect(copilotApi.reloadProposal).toHaveBeenCalledTimes(1);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);

      copilotProposalValue.set(ready);
      copilotProposalError.set(undefined);
      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(true);
      expect(copilotApi.reloadProposal).toHaveBeenCalledTimes(2);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);

      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(false);
      expect(page.copilotStatus()).toContain('sigue pendiente');
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    vitestIt.each([
      {
        status: 'PENDING_REVIEW' as const,
        statusText: 'La propuesta sigue pendiente de decisión.',
      },
      {
        status: 'ACCEPTED' as const,
        statusText:
          'El servidor registró la aceptación, pero esta lectura muestra la propuesta original',
      },
      {
        status: 'REJECTED' as const,
        statusText: 'El servidor registró el rechazo. El borrador no cambió.',
      },
    ])(
      'shows a definitive consulted status ($status) without a contradictory callout',
      async ({ status, statusText }) => {
        const { page, ready } = await lostDecision();

        copilotProposalLoading.set(true);
        page.consultCopilotDecision();
        TestBed.tick();
        fixture.detectChanges();

        copilotProposalValue.set({
          ...ready,
          status,
          decidedAt: status === 'PENDING_REVIEW' ? null : '2026-10-23T00:00:01Z',
        });
        copilotProposalLoading.set(false);
        TestBed.tick();
        fixture.detectChanges();

        const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
        expect(page.copilotPhase()).toBe('uncertain');
        expect(page.copilotStatus()).toContain(statusText);
        expect(text).toContain(statusText);
        expect(text).toContain('Estado de la decisión');
        expect(text).toContain('Sin aplicar');
        expect(text).not.toContain('No pudimos confirmar la decisión');
        expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
        expect(page.pendingChanges()).toBe(0);
        expect(page.isDirty()).toBe(false);
        expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
        expect(copilotApi.reloadProposal).toHaveBeenCalledTimes(1);
        expect(api.syncTemplate).not.toHaveBeenCalled();
        expect(api.contentStatus.reload).not.toHaveBeenCalled();
      },
    );

    it('keeps an initial uncertain decision neutral while remaining read-only', async () => {
      const { page } = await lostDecision();

      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(page.copilotStatus()).toBe('');
      expect(text).toContain('Estado de la decisión');
      expect(text).toContain('Sin aplicar');
      expect(text).not.toContain('No pudimos confirmar la decisión');
      expect(text).toContain('No se aplicó nada al borrador');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(page.pendingChanges()).toBe(0);
      expect(page.isDirty()).toBe(false);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(copilotApi.reloadProposal).not.toHaveBeenCalled();
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(api.contentStatus.reload).not.toHaveBeenCalled();
    });

    it('keeps the confirmed acceptance copy instead of the uncertain title', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const decision = new Subject<PracticalAuthoringProposal>();
      copilotApi.decideProposal.mockReturnValue(decision.asObservable());
      const pending = page.acceptCopilotProposal(['Main.java']);
      await vi.waitFor(() => expect(copilotApi.decideProposal).toHaveBeenCalled());
      const edited = 'class Main { int edited; }';
      page.editContent(edited);
      decision.next({ ...ready, status: 'ACCEPTED', decidedAt: '2026-10-23T00:00:01Z' });
      decision.complete();
      await pending;
      TestBed.tick();
      fixture.detectChanges();

      const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
      expect(page.copilotConfirmed()).toBe(true);
      expect(text).toContain('La aceptación quedó confirmada en el servidor');
      expect(text).toContain('Contenido confirmado por el servidor');
      expect(text).toContain('Sin aplicar');
      expect(text).not.toContain('No pudimos confirmar la decisión');
      expect(text).not.toContain('Estado de la decisión');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: edited }]);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(api.syncTemplate).not.toHaveBeenCalled();
      expect(api.contentStatus.reload).not.toHaveBeenCalled();
    });

    it('ignores a consulted proposal from another proposal or operation', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        throwError(() => new PracticalAuthoringError(0, 'network')),
      );
      await page.acceptCopilotProposal(['Main.java']);

      copilotProposalLoading.set(true);
      page.consultCopilotDecision();
      TestBed.tick();
      fixture.detectChanges();

      copilotProposalValue.set({
        ...ready,
        proposalId: 'proposal-2',
        operationId: 'operation-2',
        status: 'ACCEPTED',
      });
      copilotProposalLoading.set(false);
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotConsulting()).toBe(true);
      expect(page.copilotStatus()).toContain('Consultando');
      expect(page.copilotProposal()?.proposalId).toBe('proposal-1');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
    });

    it('rejects without touching the draft or saving', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(of({ ...ready, status: 'REJECTED' }));

      await page.rejectCopilotProposal();

      expect(page.copilotPhase()).toBe('rejected');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: MAIN }]);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('rejects with a dirty draft because it never applies local content', async () => {
      const page = openCopilot();
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      const edited = 'class Main { int edited; }';
      page.editContent(edited);
      copilotApi.decideProposal.mockReturnValue(of({ ...ready, status: 'REJECTED' }));

      await page.rejectCopilotProposal();

      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(copilotApi.decideProposal).toHaveBeenCalledWith({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'REJECT',
        acceptedPaths: [],
      });
      expect(page.copilotPhase()).toBe('rejected');
      expect(page.draftFiles()).toEqual([{ path: 'Main.java', content: edited }]);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('fails closed when a local edit overlaps the selected proposal change', async () => {
      const page = openCopilot();
      await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      page.editContent('class Main { int edited; }');

      await page.acceptCopilotProposal(['Main.java']);

      expect(copilotApi.decideProposal).not.toHaveBeenCalled();
      expect(page.copilotError()).toContain('se superponen');
      expect(page.copilotPhase()).toBe('ready');
      expect(page.draftFiles()).toEqual([
        { path: 'Main.java', content: 'class Main { int edited; }' },
      ]);
    });

    it('accepts a selected subset while preserving an edit of an unselected file', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'Other.java', content: 'class Other {}' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'MODIFY',
          path: 'Main.java',
          beforeSha256: await sha256Hex(MAIN),
          afterContent: AFTER,
        },
      ]);
      page.editContent('class Other { int edited; }', 'Other.java');
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );

      await page.acceptCopilotProposal(['Main.java']);

      expect(copilotApi.decideProposal).toHaveBeenCalledTimes(1);
      expect(page.draftFiles()).toEqual([
        { path: 'Main.java', content: AFTER },
        { path: 'Other.java', content: 'class Other { int edited; }' },
      ]);
      expect(page.isDirty()).toBe(true);
      expect(api.syncTemplate).not.toHaveBeenCalled();
    });

    it('reports a cancelled operation as cancelled instead of expired', () => {
      const page = openCopilot();
      copilotOperation.set(operation({ status: 'CANCELLED' }));
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotPhase()).toBe('idle');
      expect(page.copilotStatus()).toContain('se canceló');
    });

    it('maps a stale proposal read to the stale phase', () => {
      const page = openCopilot();
      page.copilotPhase.set('active');
      copilotProposalError.set(
        new PracticalAuthoringError(409, 'stale', {
          code: 'stale_authoring_proposal',
          type: undefined,
          title: undefined,
          detail: undefined,
          retryAfter: undefined,
        }),
      );
      TestBed.tick();
      fixture.detectChanges();

      expect(page.copilotPhase()).toBe('stale');
      expect(page.copilotStatus()).toContain('desactualizada');
    });

    it('ignores a late creation response after the editor context changed', () => {
      const page = openCopilot();
      const response = new Subject<PracticalAuthoringOperation>();
      copilotApi.createOperation.mockReturnValue(response.asObservable());

      page.startCopilotGeneration('agregá un test');
      fixture.componentRef.setInput('challengeId', 'challenge-2');
      fixture.detectChanges();
      response.next(operation());
      response.complete();

      expect(copilotPoller.observe).not.toHaveBeenCalled();
    });

    it('blocks without a saved revision', () => {
      const page = openCopilot(
        [{ path: 'Main.java', content: MAIN }],
        { id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true },
        { versionCommitSha: '' },
      );

      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('Todavía no hay una revisión guardada');
    });

    it('refreshes the stale metadata once when provisioning becomes READY and enables generation', () => {
      vi.useFakeTimers();
      try {
        const detail = signal<Record<string, unknown>>({
          ...challenge,
          id: 'challenge-1',
          courseCohortId: COHORT_ID,
          versionCommitSha: '',
          provisioningStatus: 'PROVISIONING',
        });
        api.challenge.hasValue = (): boolean => true;
        api.challenge.value = (): unknown => detail();
        api.challenge.isLoading = (): boolean => false;
        api.challenge.reload = vi.fn(() => {
          detail.set({
            ...challenge,
            id: 'challenge-1',
            courseCohortId: COHORT_ID,
            versionCommitSha: 'rev-1',
            provisioningStatus: 'READY',
          });
        });
        api.templateFiles.hasValue = (): boolean => true;
        api.templateFiles.value = (): unknown => [{ path: 'Main.java', content: MAIN }];
        api.templateSource = (): 'SNAPSHOT' | 'REPOSITORY' => 'REPOSITORY';
        api.readTemplateBaseline.mockReturnValue(
          of({
            files: [{ path: 'Main.java', content: MAIN }],
            refs: [
              { ref: 'refs/heads/main', sha: 'main-sha-1' },
              { ref: 'refs/heads/tests', sha: null },
            ],
          }),
        );
        api.provisioningStatus.mockReturnValue(
          of({
            challengeId: 'challenge-1',
            status: 'READY',
            retryable: true,
            errorCode: null,
            baselineMatches: true,
            updatedAt: '2026-10-24T00:00:00Z',
          }),
        );
        memberships.getMembership.mockReturnValue(
          of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
        );
        coursesApi.getCohortById.mockReturnValue(
          of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
        );
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        fixture.componentRef.setInput('challengeId', 'challenge-1');
        fixture.detectChanges();
        const page = fixture.componentInstance;
        page.copilotOpen.set(true);
        fixture.detectChanges();
        TestBed.tick();
        fixture.detectChanges();

        expect(page.copilotEnabled()).toBe(false);
        expect(api.challenge.reload).not.toHaveBeenCalled();

        vi.advanceTimersByTime(1000);
        fixture.detectChanges();
        TestBed.tick();
        fixture.detectChanges();
        // The refresh effect starts the read; the metadata flag clears on the following pass.
        TestBed.tick();
        fixture.detectChanges();

        expect(api.challenge.reload).toHaveBeenCalledTimes(1);
        expect(page.copilotEnabled()).toBe(true);
        expect(page.copilotGateReason()).toBeNull();
        expect(api.syncTemplate).not.toHaveBeenCalled();

        vi.advanceTimersByTime(30_000);
        TestBed.tick();
        expect(api.challenge.reload).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('keeps the gate closed without a loop when the READY refresh still has no revision', () => {
      vi.useFakeTimers();
      try {
        const detail = signal<Record<string, unknown>>({
          ...challenge,
          id: 'challenge-1',
          courseCohortId: COHORT_ID,
          versionCommitSha: '',
          provisioningStatus: 'PROVISIONING',
        });
        api.challenge.hasValue = (): boolean => true;
        api.challenge.value = (): unknown => detail();
        api.challenge.isLoading = (): boolean => false;
        api.challenge.reload = vi.fn(() => {
          detail.set({
            ...challenge,
            id: 'challenge-1',
            courseCohortId: COHORT_ID,
            versionCommitSha: '',
            provisioningStatus: 'READY',
          });
        });
        api.templateFiles.hasValue = (): boolean => true;
        api.templateFiles.value = (): unknown => [{ path: 'Main.java', content: MAIN }];
        api.templateSource = (): 'SNAPSHOT' | 'REPOSITORY' => 'REPOSITORY';
        api.readTemplateBaseline.mockReturnValue(
          of({
            files: [{ path: 'Main.java', content: MAIN }],
            refs: [
              { ref: 'refs/heads/main', sha: 'main-sha-1' },
              { ref: 'refs/heads/tests', sha: null },
            ],
          }),
        );
        api.provisioningStatus.mockReturnValue(
          of({
            challengeId: 'challenge-1',
            status: 'READY',
            retryable: true,
            errorCode: null,
            baselineMatches: true,
            updatedAt: '2026-10-24T00:00:00Z',
          }),
        );
        memberships.getMembership.mockReturnValue(
          of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
        );
        coursesApi.getCohortById.mockReturnValue(
          of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
        );
        fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
        fixture.componentRef.setInput('challengeId', 'challenge-1');
        fixture.detectChanges();
        const page = fixture.componentInstance;
        page.copilotOpen.set(true);
        fixture.detectChanges();
        TestBed.tick();
        fixture.detectChanges();

        vi.advanceTimersByTime(1000);
        fixture.detectChanges();
        TestBed.tick();
        fixture.detectChanges();
        // The refresh effect starts the read; the metadata flag clears on the following pass.
        TestBed.tick();
        fixture.detectChanges();

        expect(api.challenge.reload).toHaveBeenCalledTimes(1);
        expect(page.copilotEnabled()).toBe(false);
        expect(page.copilotGateReason()).toContain('Todavía no hay una revisión guardada');

        vi.advanceTimersByTime(30_000);
        TestBed.tick();
        expect(api.challenge.reload).toHaveBeenCalledTimes(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('fails closed when the URL cohort is not the challenge own cohort', () => {
      params.next(convertToParamMap({ origin: 'course', courseCohortId: OTHER_COHORT_ID }));
      memberships.getMembership.mockReturnValue(
        of({
          courseCohortId: OTHER_COHORT_ID,
          role: 'PROFESSOR',
          canRead: true,
          canWrite: true,
        }),
      );
      coursesApi.getCohortById.mockImplementation((cohortId: string) =>
        of(
          cohortId === OTHER_COHORT_ID
            ? { id: OTHER_COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }
            : { id: COHORT_ID, status: 'ACTIVE', aiEnabled: false, authoringEnabled: false },
        ),
      );
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      render([{ path: 'Main.java', content: MAIN }], {
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-1',
      });
      fixture.componentInstance.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      const page = fixture.componentInstance;
      expect(page.calibrationCourseId()).toBe(OTHER_COHORT_ID);
      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('no está habilitado');
    });

    it('fails closed when the challenge has no own cohort', () => {
      const page = openCopilot(
        [{ path: 'Main.java', content: MAIN }],
        { id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true },
        { courseCohortId: undefined },
      );

      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('no está habilitado');
    });

    it('blocks while the repository baseline is still a snapshot', () => {
      api.templateSource = (): 'SNAPSHOT' | 'REPOSITORY' => 'SNAPSHOT';
      const page = openCopilot();

      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('Esperá a que el repositorio');
    });

    it('blocks while the draft has unresolved conflicts', () => {
      const page = openCopilot();
      page.conflictPaths.set(['Main.java']);
      TestBed.tick();

      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('Revisá los conflictos');
    });

    it('fails closed until the editor files are ready and seeded for the challenge', () => {
      const filesLoading = signal(true);
      const filesReady = signal(false);
      const filesError = signal<unknown>(undefined);
      const files = [{ path: 'Main.java', content: MAIN }];
      api.templateFiles = {
        isLoading: (): boolean => filesLoading(),
        error: (): unknown => filesError(),
        hasValue: (): boolean => filesReady(),
        value: (): unknown => files,
        reload: vi.fn(),
      };
      memberships.getMembership.mockReturnValue(
        of({ courseCohortId: COHORT_ID, role: 'PROFESSOR', canRead: true, canWrite: true }),
      );
      coursesApi.getCohortById.mockReturnValue(
        of({ id: COHORT_ID, status: 'ACTIVE', aiEnabled: true, authoringEnabled: true }),
      );
      api.challenge.hasValue = (): boolean => true;
      api.challenge.value = (): unknown => ({
        ...challenge,
        id: 'challenge-1',
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-1',
      });
      fixture = TestBed.createComponent(TemplateAuthoringV2PageComponent);
      fixture.componentRef.setInput('challengeId', 'challenge-1');
      fixture.componentInstance.copilotOpen.set(true);
      fixture.detectChanges();
      TestBed.tick();
      fixture.detectChanges();

      const page = fixture.componentInstance;
      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('Esperá a que el repositorio');
      expect(page.draftFiles()).toEqual([]);

      filesLoading.set(false);
      filesReady.set(true);
      expect(page.copilotEnabled()).toBe(false);

      fixture.detectChanges();
      TestBed.tick();

      expect(page.draftFiles()).toEqual(files);
      expect(page.copilotEnabled()).toBe(true);

      filesError.set(new Error('files failed'));
      fixture.detectChanges();
      expect(page.copilotEnabled()).toBe(false);
    });

    it('reloads challenge metadata after Save and uses the new revision once it settles', () => {
      const loading = signal(false);
      api.challenge.isLoading = (): boolean => loading();
      const page = openCopilot();
      page.editContent('class Main { int value; }');
      loading.set(true);

      saveWithPrompt();

      expect(api.challenge.reload).toHaveBeenCalledTimes(1);
      expect(page.copilotMetadataRefreshing()).toBe(true);
      expect(page.copilotEnabled()).toBe(false);
      expect(page.copilotGateReason()).toContain('Esperá a que el repositorio');

      loading.set(false);
      api.challenge.value = (): unknown => ({
        ...challenge,
        courseCohortId: COHORT_ID,
        versionCommitSha: 'rev-2',
      });
      TestBed.tick();
      expect(page.copilotMetadataRefreshing()).toBe(false);
      expect(page.copilotEnabled()).toBe(true);
      copilotApi.createOperation.mockReturnValue(of(operation()));

      page.startCopilotGeneration('usá la revisión nueva');

      const start = copilotApi.createOperation.mock.calls[0][0] as { baseRevision: string };
      expect(start.baseRevision).toBe('rev-2');
    });

    it('keeps deletedPaths for the explicit Save after accepting a deletion', async () => {
      const page = openCopilot([
        { path: 'Main.java', content: MAIN },
        { path: 'Old.java', content: 'class Old {}' },
      ]);
      const ready = await readyProposal(page, [
        {
          operation: 'DELETE',
          path: 'Old.java',
          beforeSha256: await sha256Hex('class Old {}'),
          afterContent: null,
        },
      ]);
      copilotApi.decideProposal.mockReturnValue(
        of({ ...ready, status: 'ACCEPTED' as const, decidedAt: '2026-10-23T00:00:01Z' }),
      );

      await page.acceptCopilotProposal(['Old.java']);
      expect(api.syncTemplate).not.toHaveBeenCalled();

      saveWithPrompt();

      expectSynced([{ path: 'Main.java', content: MAIN }], ['Old.java']);
    });
  });
});
