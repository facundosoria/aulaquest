import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  EffectCleanupRegisterFn,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { DOCUMENT } from '@angular/common';
import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink, UrlTree } from '@angular/router';

import {
  Observable,
  catchError,
  EMPTY,
  firstValueFrom,
  of,
  shareReplay,
  type Subscription,
  switchMap,
  throwError,
} from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericBadge,
  GenericDisclosure,
  GenericIcon,
  GenericPageLoading,
  GenericInput,
  GenericMenuItem,
  GenericConfirmModal,
  GenericModal,
  GenericPopover,
  GenericSelect,
  GenericSelectOption,
  GenericTabItem,
  GenericTabs,
  GenericTextarea,
  GenericTitle,
  GenericTooltip,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../core/auth/auth.service';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { valueOr } from '../../../../../core/http/safe-resource';
import { userErrorMessage } from '../../../../../core/http/user-error-message';
import { I18nPort, LangCode, TPipe } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { PermissionsService } from '../../../../../core/services/permissions.service';

import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { LeaveConfirmable } from '../../../../../core/guards/unsaved-changes.guard';
import { ChallengesService } from '../../../data-access/challenges.service';
import { RevisionPublicationComponent } from '../../retest/ui/revision-publication/revision-publication.component';
import { LanguageCatalogService } from '../../data-access/language-catalog.service';
import { supportsStatementPreview } from '../../data-access/statement-preview';
import { MarkdownViewerComponent } from '../../ui/markdown-viewer/markdown-viewer.component';
import {
  BACKEND_COMPONENT_ROOT,
  monacoLanguageForPath,
  validLanguageTestPath,
} from '../../data-access/language-registry';
import { httpStatus } from '../../data-access/attempt-workspace.state';
import {
  authoringTemplatePaths,
  AuthoringTemplate,
  buildAuthoringTemplate,
  isValidAuthoringPath,
  REFACTORING_POLICY_PATH,
} from '../../data-access/authoring-file-templates';
import {
  AUTHORING_DRAFT_VERSION,
  clearAuthoringDraft,
  draftFilesSignature,
  readAuthoringDraft,
  writeAuthoringDraft,
} from '../../data-access/authoring-draft.store';
import {
  isPracticalContentSaved,
  markPracticalContentSaved,
  markPracticalRevisionFrozen,
} from '../../data-access/practical-content-saved.store';
import {
  BaselineReconciliation,
  reconcileBaseline,
} from '../../data-access/authoring-baseline-reconcile';
import { buildAuthoringTree } from '../../data-access/authoring-worktree';
import {
  isMoveGuarded,
  matchRiskyPath,
  riskyComponents,
  riskyLineMatches,
  RiskyPathMatch,
} from '../../data-access/risky-paths';
import {
  AuthoringWorktreeComponent,
  AuthoringWorktreeStatus,
  WorktreeContext,
} from '../../ui/authoring-worktree/authoring-worktree.component';
import { ComponentAddStore } from '../../data-access/component-add.store';
import {
  COMPONENT_STARTER_ONLY,
  ComponentAddUndoSnapshot,
  ComponentAddUndoStack,
  StarterTestRecord,
  changedSince,
  starterOnlyComponents,
  starterTestsOf,
} from '../../data-access/component-add-undo';
import {
  COMPOSITION_EVALUATION_PATH,
  COMPOSITION_PATH,
  InitialCompositionClash,
  InitialCompositionRejected,
  ScaffoldPreviewWire,
  ScaffoldRejection,
  ScaffoldOutcome,
  toScaffoldOutcome,
} from '../../data-access/component-add.wire';
import {
  ComponentAddDiagnostic,
  ComponentAddIntent,
  toPendingComponent,
} from '../../data-access/component-add.models';
import {
  declaredStackComponent,
  hasSpringBootSample,
  springBootStarterExercisePrefix,
} from '../../data-access/composed-stack';
import { AuthoringContextMenuComponent } from '../../ui/authoring-context-menu/authoring-context-menu.component';
import { ComponentAddDialogComponent } from '../../ui/component-add-dialog/component-add-dialog.component';
import { AuthoringOpenFilesComponent } from '../../ui/authoring-open-files/authoring-open-files.component';
import { ChallengeType, WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { DRAFT_STORAGE } from '../../data-access/workspace-draft.store';
import {
  CHALLENGE_PROVISIONING_PROBLEM,
  ChallengeProvisioningStatus,
  BugFixPreview,
  TEMPLATE_REPOSITORY_CONFLICT_CODE,
  TEMPLATE_REPOSITORY_CONFLICT_PROBLEM,
  TemplateBaselineRead,
  TemplateSource,
} from '../../data-access/challenge-authoring.models';
import {
  ChallengeAuthoringService,
  ChallengeAuthoringWriteError,
} from '../../data-access/challenge-authoring.service';
import { ChallengeProvisioningPoller } from '../../data-access/challenge-provisioning.poller';
import { isKeyAuthoredType } from '../../data-access/inline-attempt.models';
import { PracticalAuthoringPoller } from '../../data-access/practical-authoring.poller';
import {
  TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH,
  TeacherGitAuthorization,
  TeacherGitAuthorizationRequest,
} from '../../data-access/teacher-git-authorization.models';
import { TeacherGitAuthorizationService } from '../../data-access/teacher-git-authorization.service';
import { GitCredentialsService } from '../../../../profile/data-access/git-credentials.service';
import {
  PracticalAuthoringError,
  PracticalAuthoringService,
  newPracticalAuthoringIdempotencyKey,
  toPracticalAuthoringError,
} from '../../data-access/practical-authoring.service';
import {
  PRACTICAL_AUTHORING_ERROR_CODES,
  PracticalAuthoringDraftFile,
  PracticalAuthoringOperation,
  PracticalAuthoringProposal,
  isPracticalAuthoringOperationActive,
} from '../../data-access/practical-authoring.models';
import { verifyAuthoringSnapshot } from '../../data-access/practical-authoring-snapshot';
import {
  clearPracticalAuthoringTracking,
  readPracticalAuthoringTracking,
  writePracticalAuthoringTracking,
} from '../../data-access/practical-authoring-recovery.store';
import {
  BUG_FIX_BASELINE_POLL_MS,
  BUG_FIX_BASELINE_TIMEOUT_MS,
  BugFixBaselineNotice,
  BugFixRequestProblemParams,
  bugFixBaselineNotice,
  bugFixPreviewNotice,
  bugFixPreviewProblem,
  bugFixPreviewRequestProblem,
  bugFixRequestProblemParams,
  bugFixSnapshotKey,
  bugFixPreviewStatus,
  bugFixRunStatus,
  bugFixSaveRequestProblem,
  bugFixAuthoringReadProblem,
  bugFixAuthoringRequestProblem,
} from '../../data-access/bug-fix-baseline-notice';
import {
  bugFixFrontendScope,
  evaluationExcludesBackend,
  gradedFrontend,
} from '../../data-access/bug-fix-frontend-scope';
import { fitSampleToComposition } from '../../data-access/bug-fix-graded-frontend-sample';
import { mergeSampleGitignores } from '../../data-access/sample-gitignore-merge';
import { bugFixTestMarks } from '../../data-access/bug-fix-test-marks';
import {
  REFACTORING_BASELINE_DELAY_MS,
  REFACTORING_BASELINE_POLL_MS,
  REFACTORING_BASELINE_SLOW_POLL_MS,
  REFACTORING_BASELINE_TIMEOUT_MS,
  RefactoringBaselineNotice,
  refactoringBaselineMatchesCommits,
  refactoringBaselineNotice,
  refactoringPreviewNotice,
  refactoringDraftPreviewProblem,
  refactoringPreviewRequestProblem,
  refactoringPreviewStatus,
  refactoringRunRequestProblem,
  refactoringRunStatus,
  refactoringSaveRequestProblem,
} from '../../data-access/refactoring-baseline-notice';
import { referenceRunState, ReferenceRunState } from '../../data-access/mandatory-conditions';
import {
  isRefactoringDocumentation,
  refactoringSourceHash,
} from '../../data-access/refactoring-source-hash';
import {
  authoringParentCrumbs,
  nodeHandBackState,
  returnsToNode,
  readChallengeAuthoringContext,
} from '../../../utils/challenge-authoring-context.util';
import { LineMark, MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';
import { RefactoringBaselinePanelComponent } from '../../ui/refactoring-baseline-panel/refactoring-baseline-panel.component';
import { MonacoDiffEditorComponent } from '../../ui/monaco/monaco-diff-editor.component';
import { ProvisioningBannersComponent } from '../../ui/provisioning-banners/provisioning-banners.component';
import { GitLocalCloneComponent } from '../../ui/git-local-clone/git-local-clone.component';
import {
  AuthoringCopilotPhase,
  PracticalAuthoringPanelComponent,
} from '../../ui/authoring-copilot/practical-authoring-panel.component';
import {
  AcceptDecisionExpectation,
  AuthoringAcceptanceFailure,
  AuthoringContextSnapshot,
  AuthoringDraftFile,
  AuthoringFileChangeKind,
  applyAcceptedDecision,
  validateAuthoringAcceptance,
} from '../../ui/authoring-copilot/practical-authoring-acceptance';
import { RubricAuthoringTabComponent } from '../rubric-authoring-tab/rubric-authoring-tab.component';
import { EDITED_CHALLENGE_PARAM } from '../../../../courses/ui/edited-challenge-notice/edited-challenge-notice.component';
import { ExecutionTargetStore } from '../../auto-grading/data-access/execution-target/execution-target.store';
import {
  buildTestsScope,
  sameTestsScope,
} from '../../auto-grading/data-access/execution-target/execution-target.models';
import { AutoGradingPageComponent } from '../../auto-grading/pages/auto-grading-page/auto-grading-page.component';
import { AutoGradingStore } from '../../auto-grading/data-access/auto-grading.store';
import { rebalanceProposedWeights } from '../../auto-grading/data-access/grading-yaml.util';
import { CohortMembershipService } from '../../../../courses/data-access/cohort-membership.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { CourseCohortDetail } from '../../../../courses/data-access/cohort-detail.models';
import { canWriteCohort } from '../../../../courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { BreadcrumbService } from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { GRADING_PLAN_ENABLED } from '../../data-access/grading-plan.flag';
import { CHALLENGE_VARIANTS_ENABLED } from '../../data-access/challenge-variants.flag';
import { addVariantBlock } from '../../data-access/challenge-variants.rules';
import { ChallengeVariantsService } from '../../data-access/challenge-variants.service';
import { ChallengeVariantsPanelComponent } from '../../ui/challenge-variants-panel/challenge-variants-panel.component';
import { GradingPlanService } from '../../data-access/grading-plan.service';
import { isCohortAuthoringAvailable } from '../../../../courses/data-access/course-cohort.models';

type AuthoringTab = 'content' | 'preview' | 'rubric' | 'execution' | 'variants';

/** The prepared samples the load action can apply; the Spring Boot one belongs to a composed draft. */
type SampleKind =
  | 'bugFixing'
  | 'refactoring'
  | 'library'
  | 'springBugFixing'
  | 'springRefactoring'
  | 'typescriptBugFixing'
  | 'typescriptRefactoring'
  | 'csharpBugFixing'
  | 'javascriptBugFixing';

/** Languages whose bug-fixing drafts the backend can preview: the ones with a draft layout and a Sandbox profile. */
const PREVIEWABLE_BUG_FIXING_LANGUAGES: ReadonlySet<string> = new Set([
  'JAVA',
  'TYPESCRIPT',
  'CSHARP',
  'JAVASCRIPT',
]);

/** Whether the sample is one of a bug-fixing challenge, whatever its language. */
function isBugFixingSample(kind: SampleKind): boolean {
  return (
    kind === 'bugFixing' ||
    kind === 'springBugFixing' ||
    kind === 'typescriptBugFixing' ||
    kind === 'csharpBugFixing' ||
    kind === 'javascriptBugFixing'
  );
}

/** Whether the sample is one of a refactoring challenge, whatever its language. */
function isRefactoringSample(kind: SampleKind): boolean {
  return kind === 'refactoring' || kind === 'springRefactoring' || kind === 'typescriptRefactoring';
}

/** One confirmed save: its frozen commit message and the challenge/token it was started for. */
interface SaveRequest {
  readonly commitMessage: string;
  readonly challengeId: string;
  readonly token: number;
}

const STATEMENT_FILE_NAME = 'consigna.md';
const README_FILE_NAME = 'readme.md';
const PREVIEW_DEBOUNCE_MS = 400;

interface CopilotDecisionContext {
  readonly challengeId: string;
  readonly operationId: string;
  readonly proposalId: string;
  readonly userId: string | null;
  readonly editorGeneration: number;
  readonly selectedPaths: readonly string[];
  /** Immutable draft captured immediately before the decision POST. */
  readonly draftFiles: readonly AuthoringDraftFile[];
  /** Exact effective snapshot the proposal was generated from; merge base. */
  readonly generationFiles: readonly AuthoringDraftFile[];
  /** Saved baseline captured for the dirty/concurrent-save guard. */
  readonly savedBaselineFiles: readonly AuthoringDraftFile[];
}

/** Identity and optional frozen draft of one snapshot proof in flight. */
interface CopilotSnapshotProof {
  readonly challengeId: string;
  readonly operationId: string;
  readonly baseRevision: string;
  readonly snapshotSha256: string;
  readonly frozenFiles?: readonly PracticalAuthoringDraftFile[];
}

/** Verified snapshot bound to one operation. */
interface CopilotVerifiedSnapshot {
  readonly challengeId: string;
  readonly operationId: string;
  readonly baseRevision: string;
  readonly snapshotSha256: string;
  readonly files: readonly AuthoringDraftFile[];
}

const GRADING_YAML_PATH = 'tests/grading.yml';

/** Draft documents a component proposal rebuilds from the draft's own copy and so may replace. */
const REPLACEABLE_PATHS: ReadonlySet<string> = new Set([
  COMPOSITION_PATH,
  COMPOSITION_EVALUATION_PATH,
  GRADING_YAML_PATH,
]);

/** The initial preview found a composition the status read did not know about yet. */
const COMPOSITION_ALREADY_PRESENT = 'COMPOSITION_ALREADY_PRESENT';

/** Dictionary entry of each composition warning the backend publishes; unknown codes are not shown. */
const COMPOSITION_WARNING_KEYS: Readonly<Record<string, string>> = {
  COMPONENT_NOT_SCORED: 'componentNotScored',
  [COMPONENT_STARTER_ONLY]: 'componentStarterOnly',
};

/** Dictionary entry of each warning a component proposal carries; unknown codes use the generic one. */
const COMPONENT_ADD_WARNING_KEYS: Readonly<Record<string, string>> = {
  COMPONENT_NOT_SELECTED: 'componentNotSelected',
  ROOT_MOVE_BINARY_FILES_LEFT: 'rootMoveBinaryLeft',
  [COMPONENT_STARTER_ONLY]: 'componentStarterOnly',
};

/**
 * Shares the test weights of the `grading.yml` a proposal brings, so the new suites do not leave them
 * away from 100.
 * @param files files of the proposal
 * @param currentGrading `grading.yml` of the draft before the proposal, or null when it has none
 * @returns the files with the balanced `grading.yml`, and whether any weight changed
 */
function shareProposedWeights(
  files: readonly { path: string; content: string }[],
  currentGrading: string | null,
): { files: { path: string; content: string }[]; weightsShared: boolean } {
  let weightsShared = false;
  const shared = files.map(file => {
    if (file.path !== GRADING_YAML_PATH) return file;
    const content = rebalanceProposedWeights(currentGrading, file.content);
    weightsShared = content !== file.content;
    return { ...file, content };
  });
  return { files: shared, weightsShared };
}

/** Keys that undo an addition, as the undo button names them on this platform. */
function undoShortcut(): string {
  return typeof navigator !== 'undefined' && /Mac|iPhone|iPad/.test(navigator.userAgent)
    ? 'Cmd+Z'
    : 'Ctrl+Z';
}

/** What an undo puts back: the snapshot without what only the merge knows. */
type UndoState = Omit<ComponentAddUndoSnapshot, 'componentName' | 'afterSignature'>;

/**
 * A status text that is a function of the language: `set` takes `''` (clear) or how to build the
 * sentence, never an already translated string, so a language switch always rewrites it.
 */
function liveMessage(): (() => string) & { set(value: '' | (() => string)): void } {
  const source = signal<'' | (() => string)>('');
  const text = computed(() => {
    const value = source();
    return typeof value === 'string' ? value : value();
  });
  return Object.assign(() => text(), {
    set: (value: '' | (() => string)) => source.set(value),
  });
}

/** Isolated v2 authoring screen. Repository paths remain the identity for every edit and save. */
@Component({
  selector: 'app-template-authoring-v2-page',
  host: {
    // The authoring editor owns the viewport instead of the shell's reading column.
    '[attr.data-shell-mode]': "'fullbleed'",
    '[attr.data-shell-fullbleed]': "''",
    '(document:keydown)': 'onDocumentKeydown($event)',
  },
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    RevisionPublicationComponent,
    RouterLink,
    GenericBadge,
    GenericDisclosure,
    GenericIcon,
    GenericPageLoading,
    GenericTitle,
    GenericTooltip,
    GenericStatusIcon,
    GenericInput,
    GenericConfirmModal,
    GenericModal,
    OverlayFocusDirective,
    GenericPopover,
    GenericSelect,
    GenericTextarea,
    GenericTabs,
    RubricAuthoringTabComponent,
    AutoGradingPageComponent,
    AuthoringContextMenuComponent,
    ComponentAddDialogComponent,
    AuthoringOpenFilesComponent,
    AuthoringWorktreeComponent,
    TPipe,
    MonacoEditorComponent,
    RefactoringBaselinePanelComponent,
    MarkdownViewerComponent,
    MonacoDiffEditorComponent,
    ProvisioningBannersComponent,
    PracticalAuthoringPanelComponent,
    GitLocalCloneComponent,
    ChallengeVariantsPanelComponent,
  ],
  template: `
    <div class="ide-shell template-authoring-v2-screen">
      <section
        id="workspace"
        class="workspace"
        [attr.aria-busy]="service.challenge.isLoading() || filesResource.isLoading()"
      >
        <header class="challenge-header">
          <div class="challenge-top">
            <div class="challenge-heading">
              <div class="title-line">
                @if (exitBlocked()) {
                  <!-- The exit is held by the pending prompt: explain it and offer the way out. -->
                  <div
                    class="exit-blocked"
                    data-testid="exit-without-saving"
                    (mouseenter)="exitHelpOpen.set(true)"
                    (focusin)="exitHelpOpen.set(true)"
                  >
                    <generic-popover
                      [triggerLabel]="
                        exitLabel() + ' · ' + ('practicalAuthoringV2.exitBlockedPrompt' | t)
                      "
                      [panelLabel]="'practicalAuthoringV2.exitBlockedTitle' | t"
                      placement="bottom"
                      alignment="start"
                      [width]="360"
                      [(open)]="exitHelpOpen"
                    >
                      <span popoverTrigger class="exit-trigger exit-trigger-blocked">
                        <generic-icon name="arrow-left" [size]="16" />
                        {{ exitLabel() }}
                      </span>
                      <div class="exit-help">
                        <p>{{ 'practicalAuthoringV2.exitBlockedPrompt' | t }}</p>
                        @if (evaluationEditable()) {
                          <generic-button
                            variant="primary"
                            size="sm"
                            data-testid="exit-go-to-prompt"
                            (click)="goToPromptApproval()"
                          >
                            {{ 'practicalAuthoringV2.exitBlockedAction' | t }}
                          </generic-button>
                        } @else if (baseEditorLink(); as link) {
                          <a genericButton variant="secondary" size="sm" [routerLink]="link">
                            {{ 'practicalAuthoringV2.exitBlockedOpenBase' | t }}
                          </a>
                        }
                      </div>
                    </generic-popover>
                  </div>
                } @else {
                  <!-- Also opened from «Contenido»: without it, a teacher who does not save
                       has no way back to the wizard (#2736). A landed commit still asks. -->
                  <generic-tooltip position="bottom" [text]="exitHint()">
                    <generic-button
                      data-testid="exit-without-saving"
                      variant="ghost"
                      size="md"
                      [disabled]="headerSaving()"
                      (click)="cancelHeader()"
                    >
                      <generic-icon name="arrow-left" [size]="16" />
                      {{ exitLabel() }}
                    </generic-button>
                  </generic-tooltip>
                }
                <generic-title [level]="1">{{ challengeTitle() }}</generic-title>
                <div class="action-group action-group-status" data-testid="action-group-status">
                  @if (frontendBadgeText(); as badge) {
                    <generic-badge
                      class="frontend-badge"
                      tone="neutral"
                      appearance="outline"
                      data-testid="frontend-badge"
                    >
                      {{ badge }}
                    </generic-badge>
                  }
                  <span class="status" [class.status-dirty]="headerDirty()">
                    <span class="status-dot" aria-hidden="true"></span>
                    {{
                      (headerDirty()
                        ? headerPending() === 1
                          ? 'practicalAuthoringV2.pendingChange'
                          : 'practicalAuthoringV2.pendingChanges'
                        : 'practicalAuthoringV2.unchanged'
                      ) | t: { count: headerPending() }
                    }}
                  </span>
                  @if (statementPendingPublish()) {
                    <generic-badge
                      tone="gold"
                      appearance="outline"
                      data-testid="statement-missing-badge"
                    >
                      {{ 'practicalAuthoringV2.statementNotPublished' | t }}
                    </generic-badge>
                  }
                </div>
              </div>
            </div>
            <div class="challenge-actions">
              @if (isBugFixing()) {
                <div class="action-group action-group-tests" data-testid="action-group-tests">
                  <generic-badge
                    [tone]="bugFixRunStatus().tone"
                    [appearance]="bugFixRunStatus().appearance"
                    data-testid="bug-fix-run-status"
                  >
                    {{
                      'practicalAuthoringV2.bugFixBaseline.savedStatus'
                        | t: { status: (bugFixRunStatus().labelKey | t) }
                    }}
                  </generic-badge>
                  <button
                    genericButton
                    type="button"
                    class="rerun-baseline"
                    variant="ghost"
                    size="md"
                    aria-describedby="bug-fix-preview-hint"
                    [disabled]="
                      !canPreviewBugFix() ||
                      rerunningBaseline() ||
                      bugFixPreviewPending() ||
                      bugFixBaselinePending()
                    "
                    (click)="rerunBugFixBaseline()"
                  >
                    {{
                      (rerunningBaseline() || bugFixPreviewPending()
                        ? 'practicalAuthoringV2.bugFixBaseline.previewRunning'
                        : 'practicalAuthoringV2.bugFixBaseline.preview'
                      ) | t
                    }}
                  </button>
                  <!-- Each action carries its own explanation, right after it. -->
                  <generic-tooltip
                    [text]="'practicalAuthoringV2.bugFixBaseline.previewHint' | t"
                    position="bottom"
                    data-testid="preview-help"
                  >
                    <button
                      genericButton
                      type="button"
                      variant="ghost"
                      size="sm"
                      [iconOnly]="true"
                      [attr.aria-label]="'practicalAuthoringV2.bugFixBaseline.previewHint' | t"
                    >
                      <generic-status-icon tone="info" [size]="16" />
                    </button>
                  </generic-tooltip>
                  @if (bugFixPreviewStatus(); as previewStatus) {
                    <generic-badge
                      [tone]="previewStatus.tone"
                      [appearance]="previewStatus.appearance"
                      data-testid="bug-fix-preview-status"
                    >
                      {{
                        'practicalAuthoringV2.bugFixBaseline.previewStatus'
                          | t: { status: (previewStatus.labelKey | t) }
                      }}
                    </generic-badge>
                  }
                  @if (bugFixBaseline()?.status === 'FAILED' || bugFixBaselineLoadFailed()) {
                    <generic-button
                      variant="ghost"
                      size="md"
                      [disabled]="
                        !canPreviewBugFix() || rerunningBaseline() || bugFixPreviewPending()
                      "
                      (click)="retryStoredBugFixBaseline()"
                    >
                      {{ 'practicalAuthoringV2.bugFixBaseline.retryStored' | t }}
                    </generic-button>
                    <generic-tooltip
                      [text]="'practicalAuthoringV2.bugFixBaseline.retryStoredHint' | t"
                      position="bottom"
                      data-testid="retry-stored-help"
                    >
                      <button
                        genericButton
                        type="button"
                        variant="ghost"
                        size="sm"
                        [iconOnly]="true"
                        [attr.aria-label]="
                          'practicalAuthoringV2.bugFixBaseline.retryStoredHint' | t
                        "
                      >
                        <generic-status-icon tone="info" [size]="16" />
                      </button>
                    </generic-tooltip>
                  }
                  <span id="bug-fix-preview-hint" class="preview-hint">
                    {{ 'practicalAuthoringV2.bugFixBaseline.previewHint' | t }}
                  </span>
                </div>
              }
              @if (isRefactoring()) {
                <div class="action-group action-group-tests" data-testid="refactoring-action-group">
                  <generic-badge
                    [tone]="refactoringRunStatus().tone"
                    [appearance]="refactoringRunStatus().appearance"
                    data-testid="refactoring-run-status"
                  >
                    {{
                      'practicalAuthoringV2.refactoringBaseline.savedStatus'
                        | t: { status: (refactoringRunStatus().labelKey | t) }
                    }}
                  </generic-badge>
                  <button
                    genericButton
                    type="button"
                    class="preview-draft"
                    variant="ghost"
                    size="md"
                    [disabled]="
                      !canPreviewRefactoring() ||
                      rerunningRefactoringBaseline() ||
                      refactoringPreviewPending() ||
                      refactoringBaselinePending() ||
                      refactoringBaselineLoading() ||
                      refactoringBaselineForbidden()
                    "
                    (click)="rerunRefactoringBaseline()"
                  >
                    {{
                      (rerunningRefactoringBaseline() || refactoringPreviewPending()
                        ? 'practicalAuthoringV2.refactoringBaseline.previewRunning'
                        : 'practicalAuthoringV2.refactoringBaseline.preview'
                      ) | t
                    }}
                  </button>
                  <!-- Each action carries its own explanation, right after it. -->
                  <generic-tooltip
                    [text]="'practicalAuthoringV2.refactoringBaseline.previewHint' | t"
                    position="bottom"
                    data-testid="refactoring-preview-help"
                  >
                    <button
                      genericButton
                      type="button"
                      variant="ghost"
                      size="sm"
                      [iconOnly]="true"
                      [attr.aria-label]="'practicalAuthoringV2.refactoringBaseline.previewHint' | t"
                    >
                      <generic-status-icon tone="info" [size]="16" />
                    </button>
                  </generic-tooltip>
                  @if (refactoringPreviewStatus(); as previewStatus) {
                    <generic-badge
                      [tone]="previewStatus.tone"
                      [appearance]="previewStatus.appearance"
                      data-testid="refactoring-preview-status"
                    >
                      {{
                        'practicalAuthoringV2.refactoringBaseline.previewStatus'
                          | t: { status: (previewStatus.labelKey | t) }
                      }}
                    </generic-badge>
                  }
                  @if (refactoringPreviewStale()) {
                    <generic-badge
                      tone="gold"
                      appearance="soft"
                      data-testid="refactoring-preview-stale-badge"
                    >
                      {{ 'practicalAuthoringV2.refactoringBaseline.staleBadge' | t }}
                    </generic-badge>
                  }
                  @if (refactoringCanRetryRead()) {
                    <generic-button
                      variant="ghost"
                      size="md"
                      [disabled]="
                        !permissions.can('readRefactoringBaseline') ||
                        refactoringBaselineLoading() ||
                        refactoringPreviewPending()
                      "
                      (click)="retryRefactoringBaselineRead()"
                      data-testid="refactoring-retry-read"
                    >
                      {{ 'practicalAuthoringV2.refactoringBaseline.retryRead' | t }}
                    </generic-button>
                  }
                  @if (refactoringCanRetryRun()) {
                    <generic-button
                      variant="ghost"
                      size="md"
                      [disabled]="
                        !canPreviewRefactoring() ||
                        rerunningRefactoringBaseline() ||
                        refactoringPreviewPending()
                      "
                      (click)="retryStoredRefactoringBaseline()"
                      data-testid="refactoring-retry-run"
                    >
                      {{ 'practicalAuthoringV2.refactoringBaseline.retryStored' | t }}
                    </generic-button>
                    <generic-tooltip
                      [text]="'practicalAuthoringV2.refactoringBaseline.retryStoredHint' | t"
                      position="bottom"
                      data-testid="refactoring-retry-run-help"
                    >
                      <button
                        genericButton
                        type="button"
                        variant="ghost"
                        size="sm"
                        [iconOnly]="true"
                        [attr.aria-label]="
                          'practicalAuthoringV2.refactoringBaseline.retryStoredHint' | t
                        "
                      >
                        <generic-status-icon tone="info" [size]="16" />
                      </button>
                    </generic-tooltip>
                  }
                </div>
              }
              <div class="save-block">
                <div class="action-group action-group-save" data-testid="action-group-save">
                  @if (canOpenCloneDrawer()) {
                    <generic-button
                      data-testid="open-git-local-clone"
                      variant="secondary"
                      size="md"
                      (click)="openCloneDrawer()"
                    >
                      {{ 'gitLocalClone.open' | t }}
                    </generic-button>
                  }
                  <generic-tooltip
                    position="left"
                    [text]="headerHint() ?? ''"
                    [disabled]="!headerHint()"
                  >
                    <button
                      genericButton
                      type="button"
                      variant="primary"
                      size="md"
                      class="save-button"
                      data-testid="save-challenge"
                      [attr.aria-disabled]="!headerCanSave() ? 'true' : null"
                      [disabled]="saveNativeDisabled()"
                      (click)="saveHeader()"
                    >
                      {{ saveLabelKey() | t }}
                    </button>
                  </generic-tooltip>
                </div>
              </div>
            </div>
          </div>
          <generic-tabs
            #authoringTabs
            class="authoring-tabs header-tabs"
            idPrefix="template-authoring-tabs"
            [tabs]="tabItems()"
            [(activeId)]="shownTab"
            align="center"
            [attr.aria-label]="'rubricAuthoring.tabs.label' | t"
            (tabChange)="selectTab($event.id)"
          />
        </header>
        @if (inheritsEvaluation()) {
          <generic-callout tone="info" [title]="'challengeVariants.inherited.title' | t">
            <p>{{ 'challengeVariants.inherited.body' | t }}</p>
            @if (baseEditorLink(); as link) {
              <a genericButton variant="link" size="sm" [routerLink]="link">
                {{ 'challengeVariants.inherited.openBase' | t }}
              </a>
            }
          </generic-callout>
        }
        @if (poolUnreadable()) {
          <generic-callout tone="warning" [title]="'challengeVariants.unreadable.title' | t">
            <p>{{ 'challengeVariants.unreadable.body' | t }}</p>
            <generic-button variant="secondary" size="sm" type="button" (click)="variants.reload()">
              {{ 'challengeVariants.unreadable.retry' | t }}
            </generic-button>
          </generic-callout>
        }
        @if (saveError(); as error) {
          <generic-callout
            role="alert"
            tone="danger"
            [title]="'practicalAuthoringV2.saveErrorTitle' | t"
          >
            <p>{{ error }}</p>
            @if (gitAuthoringError()) {
              <a
                genericButton
                variant="secondary"
                size="sm"
                href="/profile"
                target="_blank"
                rel="noopener"
              >
                {{ 'practicalAuthoringV2.linkGit' | t }}
              </a>
            }
          </generic-callout>
        }
        @if (isBugFixing() && bugFixPreviewFeedback(); as feedback) {
          <generic-callout
            role="alert"
            [tone]="feedback.tone"
            [title]="'practicalAuthoringV2.bugFixBaseline.previewFailedTitle' | t"
            data-testid="bug-fix-preview-error"
          >
            <p>{{ feedback.key | t: feedback.params }}</p>
          </generic-callout>
        }
        @if (previewTabEnabled()) {
          <section
            class="tab-panel statement-preview"
            role="tabpanel"
            data-testid="statement-preview"
            [hidden]="activeTab() !== 'preview'"
            [id]="authoringTabs.panelId('preview')"
            [attr.aria-labelledby]="authoringTabs.tabId('preview')"
          >
            @if (activeTab() === 'preview') {
              @if (previewSource().trim()) {
                <app-markdown-viewer [source]="previewSource()" />
              } @else {
                <p class="statement-preview-hint">
                  {{ 'practicalAuthoringV2.statementPreviewEmpty' | t }}
                </p>
              }
            }
          </section>
        }
        <div
          class="tab-panel"
          role="tabpanel"
          [hidden]="activeTab() !== 'content'"
          [id]="authoringTabs.panelId('content')"
          [attr.aria-labelledby]="authoringTabs.tabId('content')"
        >
          <app-provisioning-banners
            [status]="provisioning.status()"
            [retryable]="provisioning.retryable()"
            [errorCode]="provisioning.errorCode()"
            [retrying]="provisioning.retrying()"
            [retryFailed]="provisioning.retryFailed()"
            [verifying]="verifyingBaseline()"
            [verifyFailed]="verifyFailed()"
            [conflictPaths]="conflictPaths()"
            (retry)="provisioning.retry()"
            (verifyRetry)="verifyBaseline()"
            (keepMine)="keepConflictingChanges()"
            (useRepository)="useRepositoryConfirmOpen.set(true)"
          />
          @if (untouchedTemplateMessage(); as untouched) {
            <generic-callout
              class="untouched-template-callout"
              tone="warning"
              data-testid="untouched-template-callout"
              [title]="'practicalAuthoringV2.loadSample.untouchedTitle' | t"
            >
              <p>{{ untouched }}</p>
            </generic-callout>
          }
          @if (bugFixFrontendNotice(); as notice) {
            <generic-callout
              class="bug-fix-frontend-callout"
              tone="info"
              data-testid="bug-fix-frontend-callout"
            >
              <p>{{ notice | t }}</p>
            </generic-callout>
          }
          @if (emptyFrontendWarning(); as warning) {
            <generic-callout
              class="empty-frontend-callout"
              tone="warning"
              data-testid="empty-frontend-callout"
            >
              <p>{{ warning }}</p>
            </generic-callout>
          }
          @if (compositionWarnings().length > 0) {
            <generic-callout
              class="composition-warnings"
              tone="warning"
              data-testid="composition-warnings-callout"
              [title]="'practicalAuthoringV2.compositionWarnings.title' | t"
            >
              <ul>
                @for (warning of compositionWarnings(); track $index) {
                  <li>{{ warning }}</li>
                }
              </ul>
            </generic-callout>
          }
          <generic-page-loading
            [title]="'practicalAuthoringV2.loading' | t"
            [level]="2"
            [loading]="filesPending()"
          />
          @if (filesResource.isLoading()) {
            <!-- The page loading above covers the load, and the wait for the files below. -->
          } @else if (service.challenge.error() || filesResource.error()) {
            <generic-callout
              class="state"
              tone="danger"
              [title]="'practicalAuthoringV2.loadError' | t"
            >
              <p>{{ filesLoadDetailKey() | t }}</p>
              <generic-button variant="secondary" size="sm" (click)="service.reload()">
                {{ 'practicalAuthoringV2.retry' | t }}
              </generic-button>
            </generic-callout>
          } @else if (filesResource.hasValue()) {
            <section
              class="editor-layout"
              #editorLayout
              [class.explorer-collapsed]="explorerHidden()"
              [class.copilot-open]="copilotOpen()"
              [style.--explorer-width.px]="explorerWidth()"
              [style.--copilot-width.px]="copilotWidth()"
              [attr.aria-label]="'practicalAuthoringV2.workspace' | t"
            >
              <aside
                id="authoring-explorer"
                class="explorer"
                #explorer
                [style.display]="explorerHidden() ? 'none' : null"
                tabindex="0"
                (contextmenu)="openContextMenu($event)"
                (keydown)="onExplorerKeydown($event)"
                [attr.aria-label]="'practicalAuthoringV2.explorer' | t"
              >
                <div class="panel-heading">
                  <h2>{{ 'practicalAuthoringV2.explorerTitle' | t }}</h2>
                  <div class="explorer-actions">
                    <button
                      genericIconButton
                      size="sm"
                      type="button"
                      [disabled]="saving()"
                      [attr.aria-label]="'practicalAuthoringV2.newFile' | t"
                      [title]="'practicalAuthoringV2.newFile' | t"
                      (click)="beginCreation('file', selectedFolder())"
                    >
                      <i class="codicon codicon-new-file" aria-hidden="true"></i>
                    </button>
                    <button
                      genericIconButton
                      size="sm"
                      type="button"
                      [disabled]="saving()"
                      [attr.aria-label]="'practicalAuthoringV2.newFolder' | t"
                      [title]="'practicalAuthoringV2.newFolder' | t"
                      (click)="beginCreation('folder', selectedFolder())"
                    >
                      <i class="codicon codicon-new-folder" aria-hidden="true"></i>
                    </button>
                    <button
                      genericIconButton
                      size="sm"
                      type="button"
                      [disabled]="saving()"
                      [attr.aria-label]="'practicalAuthoringV2.fromTemplate' | t"
                      [title]="'practicalAuthoringV2.fromTemplate' | t"
                      (click)="beginCreation('template', selectedFolder())"
                    >
                      <i class="codicon codicon-symbol-snippet" aria-hidden="true"></i>
                    </button>
                    <button
                      genericIconButton
                      size="sm"
                      type="button"
                      [disabled]="saving() || componentAddBusy()"
                      [attr.aria-label]="'practicalAuthoringV2.componentAdd.open' | t"
                      [title]="'practicalAuthoringV2.componentAdd.open' | t"
                      (click)="openComponentAdd()"
                    >
                      <i class="codicon codicon-package" aria-hidden="true"></i>
                    </button>
                    <button
                      genericIconButton
                      size="sm"
                      type="button"
                      [disabled]="saving() || componentAddBusy() || !canUndoComponentAdd()"
                      [attr.aria-label]="undoComponentLabel()"
                      [title]="undoComponentLabel()"
                      (click)="undoComponentAdd()"
                    >
                      <i class="codicon codicon-arrow-left" aria-hidden="true"></i>
                    </button>
                    <!-- The sample is a Java/Maven project: it is offered only for Java; otherwise a note says why. -->
                    @if (sampleAvailable()) {
                      <button
                        genericIconButton
                        size="sm"
                        type="button"
                        [disabled]="saving() || sampleTemplatePending()"
                        [attr.aria-label]="'practicalAuthoringV2.loadSample.label' | t"
                        [title]="sampleTooltipKey() | t"
                        (click)="requestSampleLoad()"
                      >
                        <i class="codicon codicon-beaker" aria-hidden="true"></i>
                      </button>
                    }
                    <button
                      genericIconButton
                      size="sm"
                      type="button"
                      [attr.aria-label]="'practicalAuthoringV2.collapseExplorer' | t"
                      [title]="'practicalAuthoringV2.collapseExplorer' | t"
                      aria-controls="authoring-explorer"
                      aria-expanded="true"
                      (click)="toggleExplorer()"
                    >
                      <i class="codicon codicon-layout-sidebar-left-off" aria-hidden="true"></i>
                    </button>
                  </div>
                </div>
                @if (draftFiles().length === 0) {
                  <p class="group-note" role="status">{{ 'practicalAuthoringV2.noFiles' | t }}</p>
                }
                <div class="tree-wrap">
                  @if (creationMode() || renameTarget()) {
                    @let mode = creationMode();
                    @let target = renameTarget();
                    <form
                      class="creation-form"
                      #creationForm
                      (submit)="submitEntry($event)"
                      (keydown.escape)="cancelEntryForm()"
                    >
                      @if (mode === 'template') {
                        <generic-select
                          [label]="'practicalAuthoringV2.templateLabel' | t"
                          [options]="templateOptions()"
                          [value]="templateKind()"
                          (valueChange)="chooseTemplate($event)"
                        />
                      }
                      <generic-input
                        [label]="
                          (target
                            ? target.isFolder
                              ? 'practicalAuthoringV2.renameFolderName'
                              : 'practicalAuthoringV2.renameFileName'
                            : mode === 'folder'
                              ? 'practicalAuthoringV2.folderName'
                              : 'practicalAuthoringV2.fileName'
                          ) | t
                        "
                        [hint]="creationHint()"
                        [required]="true"
                        [value]="newName()"
                        [error]="creationError()"
                        (valueChange)="newName.set($event); creationError.set('')"
                      />
                      @if (canUseRootDirectory()) {
                        <div class="creation-directory-actions">
                          <generic-button
                            variant="quiet"
                            size="sm"
                            data-testid="creation-use-root"
                            (click)="useRootCreationDirectory()"
                          >
                            {{ 'practicalAuthoringV2.creationUseRoot' | t }}
                          </generic-button>
                        </div>
                      }
                      <div class="creation-actions">
                        <generic-button type="submit" variant="secondary" size="sm" [block]="true">
                          {{
                            (target ? 'practicalAuthoringV2.rename' : 'practicalAuthoringV2.create')
                              | t
                          }}
                        </generic-button>
                        <generic-button
                          variant="ghost"
                          size="sm"
                          [block]="true"
                          (click)="cancelEntryForm()"
                        >
                          {{ 'practicalAuthoringV2.cancel' | t }}
                        </generic-button>
                      </div>
                    </form>
                  }
                  <app-authoring-worktree
                    [tree]="worktree()"
                    [selectedPath]="selectedPath()"
                    [theme]="treeTheme()"
                    [statuses]="worktreeStatuses()"
                    [risks]="pathRisks()"
                    (selected)="onTreeSelection($event)"
                    (contextRequested)="openTreeContextMenu($event)"
                  />
                </div>
              </aside>
              <div
                class="explorer-resizer"
                role="separator"
                tabindex="0"
                aria-orientation="vertical"
                aria-controls="authoring-explorer"
                [attr.aria-label]="'practicalAuthoringV2.resizeExplorer' | t"
                [attr.aria-valuemin]="224"
                [attr.aria-valuemax]="explorerMaximumWidth()"
                [attr.aria-valuenow]="explorerWidth()"
                [style.display]="explorerHidden() ? 'none' : null"
                (pointerdown)="startExplorerResize($event, editorLayout)"
                (keydown)="resizeExplorerWithKeyboard($event)"
              ></div>
              <section class="editor" [attr.aria-label]="'practicalAuthoringV2.codeEditor' | t">
                <div class="editor-toolbar">
                  <app-authoring-open-files
                    [files]="openFiles()"
                    [selectedPath]="selectedPath()"
                    [modifiedPaths]="dirtyPaths()"
                    [explorerCollapsed]="explorerCollapsed() && !editorWait()"
                    (selected)="selectFile($event)"
                    (closed)="closeFile($event)"
                    (explorerToggled)="toggleExplorer()"
                  />
                  @if (copilotOffered()) {
                    <button
                      genericButton
                      type="button"
                      class="copilot-toggle"
                      variant="ghost"
                      size="sm"
                      [attr.aria-expanded]="copilotOpen()"
                      aria-controls="authoring-copilot"
                      (click)="toggleCopilotPanel()"
                    >
                      <i class="codicon codicon-hubot" aria-hidden="true"></i>
                      {{ 'practicalAuthoringCopilot.activator' | t }}
                    </button>
                  }
                </div>
                @if (editorWait(); as wait) {
                  <!-- Monaco opens only on the real repository content, never on the snapshot. -->
                  <!-- Level 2: the explorer heading is hidden too, so this follows the page h1. -->
                  <div
                    class="code-editor editor-wait"
                    data-testid="editor-repository-wait"
                    [attr.aria-busy]="wait === 'loading' ? 'true' : null"
                  >
                    @if (wait === 'loading') {
                      <generic-page-loading
                        [title]="'practicalAuthoringV2.editorWait.loadingTitle' | t"
                        [description]="'practicalAuthoringV2.editorWait.loadingBody' | t"
                        [level]="2"
                      />
                    } @else {
                      <p role="status">{{ 'practicalAuthoringV2.editorWait.unavailable' | t }}</p>
                    }
                  </div>
                } @else if (centralPreview(); as preview) {
                  <div class="diff-review" data-testid="copilot-central-diff">
                    <div class="diff-review-header">
                      <div class="diff-review-title">
                        <generic-badge
                          size="sm"
                          appearance="soft"
                          [tone]="copilotKindTone(preview.operation)"
                        >
                          {{ copilotKindKey(preview.operation) | t }}
                        </generic-badge>
                        <!-- The file under review is visible, not only read to screen readers. -->
                        <span class="diff-review-path">
                          {{ 'practicalAuthoringCopilot.previewTitle' | t }}:
                          <code class="diff-review-file" data-testid="copilot-preview-path">
                            {{ preview.path }}
                          </code>
                        </span>
                      </div>
                      <button
                        genericButton
                        type="button"
                        variant="ghost"
                        size="sm"
                        data-testid="copilot-back-to-editor"
                        (click)="closeCopilotPreview()"
                      >
                        <i class="codicon codicon-arrow-left" aria-hidden="true"></i>
                        {{ 'practicalAuthoringCopilot.backToEditor' | t }}
                      </button>
                    </div>
                    <app-monaco-diff-editor
                      class="code-editor diff-review-editor"
                      [original]="preview.original"
                      [modified]="preview.modified"
                      [language]="languageForPath(preview.path)"
                    />
                  </div>
                } @else {
                  @if (selectedRisk(); as risk) {
                    <generic-callout
                      class="risk-banner"
                      data-testid="risk-banner"
                      density="compact"
                      tone="danger"
                      [title]="'practicalAuthoringV2.risk.banner.critical' | t"
                    >
                      {{ risk.messageKey | t }}
                    </generic-callout>
                  }
                  <app-monaco-editor
                    class="code-editor"
                    [value]="selectedFile()?.content ?? ''"
                    [language]="languageForPath(selectedPath() ?? '')"
                    [readOnly]="!selectedFile() || saving()"
                    [lineMarks]="editorLineMarks()"
                    [tabFocusHint]="'practicalAuthoringV2.tabFocusHint' | t"
                    (valueChange)="editContent($event)"
                  />
                }
              </section>
              <div
                class="copilot-resizer"
                role="separator"
                tabindex="0"
                aria-orientation="vertical"
                aria-controls="authoring-copilot"
                [attr.aria-label]="'practicalAuthoringV2.resizeCopilot' | t"
                [attr.aria-valuemin]="copilotMinimumWidth()"
                [attr.aria-valuemax]="copilotMaximumWidth()"
                [attr.aria-valuenow]="copilotWidth()"
                [style.display]="copilotOpen() ? null : 'none'"
                (pointerdown)="startCopilotResize($event, editorLayout)"
                (keydown)="resizeCopilotWithKeyboard($event)"
              ></div>
              <aside
                id="authoring-copilot"
                class="copilot-panel"
                [hidden]="!copilotOpen()"
                [attr.aria-label]="'practicalAuthoringCopilot.panelTitle' | t"
              >
                <app-practical-authoring-panel
                  [showActivator]="false"
                  [(open)]="copilotOpen"
                  [initialInstruction]="copilotInitialInstruction()"
                  [enabled]="copilotEnabled()"
                  [disabledReason]="copilotGateReason() ?? ''"
                  [phase]="copilotPhase()"
                  [proposal]="copilotProposal()"
                  [selectedPaths]="copilotSelectedList()"
                  [statusMessage]="copilotStatus()"
                  [errorMessage]="copilotError()"
                  [confirmed]="copilotConfirmed()"
                  [recoveryFailed]="copilotRecoveryFailed()"
                  (generate)="startCopilotGeneration($event)"
                  (retryRecovery)="retryCopilotRecovery()"
                  (accept)="acceptCopilotProposal($event)"
                  (reject)="rejectCopilotProposal()"
                  (selectAll)="selectAllCopilotChanges()"
                  (clearSelection)="clearCopilotChanges()"
                  (fileIncludedChange)="setCopilotChange($event.path, $event.included)"
                  (previewFile)="showCopilotPreview($event)"
                  (consultStatus)="consultCopilotDecision()"
                />
              </aside>
            </section>
          }
          @if (bugFixPreviewResults(); as results) {
            <generic-disclosure
              class="bug-fix-tests"
              data-testid="bug-fix-preview-results"
              [title]="'practicalAuthoringV2.bugFixBaseline.previewResultsTitle' | t"
              [count]="
                results.visible.failing.length +
                results.visible.passing.length +
                results.private.failing.length +
                results.private.passing.length
              "
            >
              @if (bugFixPreviewOutdated()) {
                <p role="status" data-testid="bug-fix-preview-outdated">
                  {{ 'practicalAuthoringV2.bugFixBaseline.previewOutdated' | t }}
                </p>
              }
              <h3>{{ 'practicalAuthoringV2.bugFixBaseline.previewPrivateTitle' | t }}</h3>
              <p data-testid="bug-fix-preview-private-summary">
                {{
                  'practicalAuthoringV2.bugFixBaseline.previewSummary'
                    | t
                      : {
                          passing: results.private.passing.length,
                          failing: results.private.failing.length,
                        }
                }}
              </p>
              @if (results.private.failing.length) {
                <ul data-testid="bug-fix-preview-private-failing">
                  @for (test of results.private.failing; track test) {
                    <li>
                      <code>{{ test }}</code>
                    </li>
                  }
                </ul>
              }
              <h3>{{ 'practicalAuthoringV2.bugFixBaseline.previewVisibleTitle' | t }}</h3>
              <p data-testid="bug-fix-preview-visible-summary">
                {{
                  'practicalAuthoringV2.bugFixBaseline.previewSummary'
                    | t
                      : {
                          passing: results.visible.passing.length,
                          failing: results.visible.failing.length,
                        }
                }}
              </p>
              @if (results.visible.failing.length) {
                <ul data-testid="bug-fix-preview-visible-failing">
                  @for (test of results.visible.failing; track test) {
                    <li>
                      <code>{{ test }}</code>
                    </li>
                  }
                </ul>
              }
            </generic-disclosure>
          }
          @if (bugFixTestOutcomes(); as outcomes) {
            <generic-disclosure
              class="bug-fix-tests"
              data-testid="bug-fix-tests"
              [title]="'practicalAuthoringV2.bugFixBaseline.testsTitle' | t"
              [count]="outcomes.failing.length + outcomes.passing.length"
            >
              <h3>{{ 'practicalAuthoringV2.bugFixBaseline.markFailing' | t }}</h3>
              @if (outcomes.failing.length) {
                <ul data-testid="bug-fix-tests-failing">
                  @for (test of outcomes.failing; track test) {
                    <li>
                      <code>{{ test }}</code>
                    </li>
                  }
                </ul>
              } @else {
                <p>{{ 'practicalAuthoringV2.bugFixBaseline.testsNone' | t }}</p>
              }
              <h3>{{ 'practicalAuthoringV2.bugFixBaseline.markPassing' | t }}</h3>
              @if (outcomes.passing.length) {
                <ul data-testid="bug-fix-tests-passing">
                  @for (test of outcomes.passing; track test) {
                    <li>
                      <code>{{ test }}</code>
                    </li>
                  }
                </ul>
              } @else {
                <p>{{ 'practicalAuthoringV2.bugFixBaseline.testsNone' | t }}</p>
              }
            </generic-disclosure>
          }
          @if (isRefactoring()) {
            <generic-disclosure
              class="refactoring-validation"
              data-testid="refactoring-validation"
              [title]="'practicalAuthoringV2.refactoringBaseline.panelTitle' | t"
            >
              <div
                class="refactoring-validation-body"
                tabindex="0"
                role="region"
                [attr.aria-label]="'practicalAuthoringV2.refactoringBaseline.panelTitle' | t"
              >
                <app-refactoring-baseline-panel
                  [baseline]="refactoringBaseline()"
                  [preview]="refactoringPreview()"
                  [missingFiles]="refactoringMissingFiles()"
                  [stale]="refactoringPreviewStale()"
                />
              </div>
            </generic-disclosure>
          }
        </div>
        @if (executionTabVisible()) {
          <section
            class="tab-panel execution-panel"
            role="tabpanel"
            [hidden]="activeTab() !== 'execution'"
            [id]="authoringTabs.panelId('execution')"
            [attr.aria-labelledby]="authoringTabs.tabId('execution')"
          >
            @if (gradingFile(); as file) {
              <app-auto-grading-page
                [languageCode]="language().code"
                [challengeId]="challengeId()"
                [gradingYaml]="file.content"
                [testFiles]="draftFiles()"
                [publishedGradingYaml]="publishedGradingYamlPreview()"
                [testsScope]="testsScope()"
                (gradingYamlChange)="editContent($event, file.path)"
                [showSaveBar]="false"
              />
            } @else {
              <generic-callout tone="warning" [title]="'autoGrading.missingFileTitle' | t">
                <p>{{ 'autoGrading.missingFileDescription' | t }}</p>
              </generic-callout>
            }
          </section>
        }
        @if (variantsTabVisible()) {
          <section
            class="tab-panel variants-panel"
            role="tabpanel"
            [hidden]="activeTab() !== 'variants'"
            [id]="authoringTabs.panelId('variants')"
            [attr.aria-labelledby]="authoringTabs.tabId('variants')"
          >
            <app-challenge-variants-panel
              [rows]="variants.rows()"
              [loadState]="variants.loadState()"
              [addBlock]="variantsAddBlock()"
              [creating]="variants.creating()"
              [retryingId]="variants.retryingId()"
              [removingId]="variants.removingId()"
              [actionError]="variants.actionError()"
              [focusRowId]="variants.focusRowId()"
              (addRequested)="variants.createVariant($event)"
              (retryRequested)="variants.retryVariant($event)"
              (removeRequested)="variants.removeVariant($event)"
              (reloadRequested)="variants.reload()"
            />
          </section>
        }
        @if (rubricVisited() && evaluationEditable()) {
          <section
            class="tab-panel rubric-panel"
            role="tabpanel"
            [hidden]="activeTab() !== 'rubric'"
            [id]="authoringTabs.panelId('rubric')"
            [attr.aria-labelledby]="authoringTabs.tabId('rubric')"
          >
            <app-rubric-authoring-tab
              [challengeId]="challengeId()"
              [aiEnabled]="rubricAiEnabled()"
              [language]="language().code"
              [challengeType]="challengeType()"
              [courseId]="calibrationCourseId()"
              [courseEditable]="calibrationCanWrite()"
              [evaluatorIntention]="evaluatorIntention()"
              [referenceRun]="mandatoryReferenceRun()"
              [minComplexityImprovementPct]="mandatoryMinComplexityPct()"
              [maxStyleRegressionPct]="mandatoryMaxStylePct()"
              (editPolicy)="openRefactoringPolicy()"
            />
          </section>
        }
        @if (contextPoint(); as point) {
          <app-authoring-context-menu
            class="context-menu"
            [style.left.px]="point.x"
            [style.top.px]="point.y"
            [items]="creationMenuItems()"
            (picked)="onCreationMenuPick($event)"
            (dismissed)="dismissContextMenu()"
          />
        }
        @if (deleteTarget(); as target) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.deleteTitle' | t"
            [message]="
              (target.isFolder
                ? 'practicalAuthoringV2.deleteFolderConfirmation'
                : 'practicalAuthoringV2.deleteFileConfirmation'
              ) | t: { path: target.path }
            "
            [confirmLabel]="'practicalAuthoringV2.delete' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="confirmDeletion()"
            (cancelled)="cancelDeletion()"
          >
            <p>{{ 'practicalAuthoringV2.deleteWarning' | t }}</p>
          </generic-confirm-modal>
        }
        @if (discardTarget(); as target) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.discardConfirm.title' | t"
            [message]="
              'practicalAuthoringV2.discardConfirm.message.' + target
                | t: { count: headerPending() }
            "
            [confirmLabel]="'practicalAuthoringV2.discardConfirm.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.discardConfirm.cancel' | t"
            (confirmed)="confirmDiscard()"
            (cancelled)="cancelDiscard()"
          >
            @if (target !== 'budget' && budgetDirty()) {
              <p data-testid="discard-also-budget">
                {{ 'practicalAuthoringV2.discardConfirm.alsoBudget' | t }}
              </p>
            }
            <p>{{ 'practicalAuthoringV2.discardConfirm.irreversible' | t }}</p>
          </generic-confirm-modal>
        }
        @if (useRepositoryConfirmOpen()) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.useRepositoryConfirm.title' | t"
            [message]="
              'practicalAuthoringV2.useRepositoryConfirm.message'
                | t: { count: conflictPaths().length }
            "
            [confirmLabel]="'practicalAuthoringV2.useRepositoryConfirm.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="useRepositoryVersions()"
            (cancelled)="useRepositoryConfirmOpen.set(false)"
          />
        }
        @if (riskOpenPending(); as pending) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="pending.title"
            [message]="'practicalAuthoringV2.risk.confirm.message' | t: { rule: pending.rule }"
            [confirmLabel]="'practicalAuthoringV2.risk.confirm.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="confirmRiskyFileOpen()"
            (cancelled)="riskOpenPending.set(null)"
          />
        }
        @if (riskMovePending(); as pending) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.risk.move.title' | t"
            [message]="'practicalAuthoringV2.risk.move.message' | t: { rule: pending }"
            [confirmLabel]="'practicalAuthoringV2.risk.move.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="confirmRiskyMove()"
            (cancelled)="riskMovePending.set(null)"
          />
        }
        <!-- Destroyed on close: every open starts from the defaults, never from the last add. -->
        @if (componentAddOpen()) {
          <app-component-add-dialog
            [open]="true"
            [technologies]="componentAdd.technologies()"
            [existingComponents]="componentAdd.existing()"
            [maxComponents]="componentAdd.maxComponents()"
            [maxHttpServices]="componentAdd.maxHttpServices()"
            [diagnostics]="componentAddDiagnostics()"
            [unavailableReason]="componentAddUnavailable()"
            [busy]="componentAddBusy()"
            (add)="addComponent($event)"
            (closed)="closeComponentAdd()"
            (edited)="componentAddDiagnostics.set([])"
          />
        }
        @if (undoConfirmOpen()) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.componentAdd.undo.confirmTitle' | t"
            [message]="
              'practicalAuthoringV2.componentAdd.undo.confirmBody'
                | t: { name: undoComponentName() }
            "
            [confirmLabel]="'practicalAuthoringV2.componentAdd.undo.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="confirmComponentUndo()"
            (cancelled)="cancelComponentUndo()"
          />
        }
        @if (starterOnlyConfirm()) {
          <generic-confirm-modal
            data-testid="starter-only-confirm"
            [open]="true"
            [title]="'practicalAuthoringV2.componentAdd.starterOnly.title' | t"
            [message]="starterOnlyMessage()"
            [confirmLabel]="'practicalAuthoringV2.componentAdd.starterOnly.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="confirmStarterOnlySave()"
            (cancelled)="cancelStarterOnlySave()"
          />
        }
        @if (sampleConfirmOpen()) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.loadSample.confirmTitle' | t"
            [message]="sampleConfirmMessageKey() | t"
            [confirmLabel]="'practicalAuthoringV2.loadSample.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.cancel' | t"
            (confirmed)="loadSample()"
            (cancelled)="cancelSampleLoad()"
          />
        }
        @if (pendingLeave()) {
          <generic-confirm-modal
            destructive
            [open]="true"
            [title]="'practicalAuthoringV2.unsavedLeave.title' | t"
            [message]="
              'practicalAuthoringV2.unsavedLeave.message.' + leaveScope()
                | t: { files: pendingChanges(), rubric: rubricPending() }
            "
            [confirmLabel]="'practicalAuthoringV2.unsavedLeave.confirm' | t"
            [cancelLabel]="'practicalAuthoringV2.unsavedLeave.stay' | t"
            (confirmed)="confirmLeave()"
            (cancelled)="cancelLeave()"
          >
            <p>{{ 'practicalAuthoringV2.unsavedLeave.warning.' + leaveScope() | t }}</p>
            @if (leaveScope() !== 'budget' && budgetDirty()) {
              <p data-testid="leave-also-budget">
                {{ 'practicalAuthoringV2.unsavedLeave.alsoBudget' | t }}
              </p>
            }
          </generic-confirm-modal>
        }
        @if (savePromptOpen()) {
          <!-- Centered dialog: the commit message is asked in the middle of the screen. -->
          <generic-modal
            size="sm"
            [open]="true"
            [title]="'practicalAuthoringV2.commitMessageLabel' | t"
            [closeLabel]="'common.actions.cancel' | t"
            [dismissable]="!saving()"
            (closed)="cancelSavePrompt()"
          >
            <form class="save-prompt" novalidate (submit)="confirmSave($event)">
              <div #commitMessageField>
                <generic-textarea
                  [label]="'practicalAuthoringV2.commitMessageLabel' | t"
                  [required]="true"
                  [error]="commitMessageError() ?? ''"
                  [value]="commitMessage()"
                  (valueChange)="onCommitMessageChange($event)"
                  [rows]="3"
                />
              </div>
              <div class="save-prompt-actions">
                <generic-button
                  variant="ghost"
                  size="md"
                  type="button"
                  (click)="cancelSavePrompt()"
                >
                  {{ 'common.actions.cancel' | t }}
                </generic-button>
                <!-- ui-review: UI-035; the only primary of the save modal, its own region. -->
                <generic-button variant="primary" size="md" type="submit" [disabled]="saving()">
                  {{ (saving() ? 'practicalAuthoringV2.saving' : 'practicalAuthoringV2.send') | t }}
                </generic-button>
              </div>
            </form>
          </generic-modal>
        }
        @if (postCommitOpen()) {
          <!-- A landed commit asks where to go next; staying is the safe default (initial focus
               and Escape), and leaving is the same destination the removed button had. -->
          <generic-modal
            size="sm"
            [open]="true"
            [title]="'practicalAuthoringV2.afterCommit.title' | t"
            [subtitle]="'practicalAuthoringV2.afterCommit.subtitle' | t"
            [closeLabel]="'practicalAuthoringV2.afterCommit.stay' | t"
            (closed)="keepEditing()"
          >
            <p>{{ 'practicalAuthoringV2.afterCommit.body' | t }}</p>
            <div footer class="after-commit-actions">
              <button
                genericButton
                cdkFocusInitial
                data-testid="after-commit-stay"
                variant="secondary"
                size="md"
                type="button"
                (click)="keepEditing()"
              >
                {{ 'practicalAuthoringV2.afterCommit.stay' | t }}
              </button>
              <button
                genericButton
                data-testid="after-commit-leave"
                variant="primary"
                size="md"
                type="button"
                (click)="leaveAfterCommit()"
              >
                {{ 'practicalAuthoringV2.afterCommit.leave' | t }}
              </button>
            </div>
          </generic-modal>
        }
        @if (publishingRevision()) {
          <tpi-revision-publication
            [challengeId]="challengeId()"
            (frozen)="markRevisionFrozen()"
            (finished)="finishRevisionExit()"
          />
        }
        <p class="sr-status" aria-live="polite">{{ saveMessage() }}</p>
        <app-git-local-clone
          [open]="cloneDrawerOpen()"
          [ready]="cloneReady()"
          [canWrite]="cloneCanWrite()"
          [authorization]="cloneAuthorization()"
          [loading]="cloneBusy()"
          [error]="cloneError()"
          [contextKey]="cloneContextKey()"
          [groups]="cloneGroupList()"
          [groupsTotal]="cloneGroupsTotal()"
          [groupsPage]="cloneGroupPage()"
          [groupsPageSize]="cloneGroupPageSize"
          [groupsLoading]="cloneGroups.isLoading()"
          [groupsLoadedQuery]="cloneGroupQuery()"
          [groupsError]="cloneGroupsError()"
          [createdGroupId]="cloneGroupCreatedId()"
          [groupCreating]="cloneGroupCreating()"
          [groupCreateError]="cloneGroupCreateError()"
          (generate)="generateCloneCommand($event)"
          (closed)="closeCloneDrawer()"
          (retry)="retryCloneCommand()"
          (regenerate)="regenerateCloneCommand()"
          (groupQueryChange)="changeCloneGroupQuery($event)"
          (groupPageChange)="changeCloneGroupPage($event)"
          (createGroup)="createCloneGroup($event)"
          (retryGroups)="retryCloneGroups()"
          (groupChoiceMade)="clearCloneGroupError()"
        />
      </section>
    </div>
  `,
  styleUrl: './template-authoring-v2-page.component.css',
  providers: [ChallengeProvisioningPoller, PracticalAuthoringPoller, ExecutionTargetStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TemplateAuthoringV2PageComponent implements LeaveConfirmable {
  readonly languageCatalog = inject(LanguageCatalogService);
  readonly language = computed(() =>
    this.languageCatalog.definition(
      this.service.challenge.hasValue()
        ? (this.service.challenge.value()?.language ?? 'JAVA')
        : 'JAVA',
    ),
  );
  readonly templatePaths = computed(() => authoringTemplatePaths(this.language()));
  /**
   * What the mandatory-conditions panel says about the reference run of the starter code. A permission refusal
   * is not a service failure, so it stays unknown instead of blaming the service.
   */
  readonly mandatoryReferenceRun = computed<ReferenceRunState>(() => {
    if (this.isBugFixing()) {
      return referenceRunState({
        status: this.bugFixBaseline()?.status ?? null,
        loading: this.awaitingBaseline(),
        notRun: this.bugFixBaselineNotRun(),
        loadFailed: this.bugFixBaselineLoadFailed(),
        stale: false,
      });
    }
    if (this.isRefactoring()) {
      return referenceRunState({
        status: this.refactoringBaseline()?.status ?? null,
        loading: this.awaitingRefactoringBaseline() || this.refactoringBaselineLoading(),
        notRun: this.refactoringBaselineNotRun(),
        loadFailed: this.refactoringBaselineLoadFailed() && !this.refactoringBaselineForbidden(),
        stale: this.refactoringBaselineStale(),
      });
    }
    return 'unknown';
  });
  /** Thresholds the backend last reported for a refactoring draft, which is where the policy is applied. */
  readonly mandatoryMinComplexityPct = computed(
    () => this.refactoringPreview()?.minComplexityImprovementPct ?? null,
  );
  readonly mandatoryMaxStylePct = computed(
    () => this.refactoringPreview()?.maxStyleRegressionPct ?? null,
  );
  readonly challengeType = computed(() => {
    const challenge = this.service.challenge.hasValue() ? this.service.challenge.value() : null;
    return challenge?.type ? String(challenge.type) : undefined;
  });
  readonly challengeId = input.required<string>();
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly challengesCatalog = inject(ChallengesService);
  private readonly route = inject(ActivatedRoute);
  private readonly toast = inject(ToastService);
  private readonly injector = inject(Injector);
  private readonly executionTarget = inject(ExecutionTargetStore);
  private readonly storage = inject(DRAFT_STORAGE);
  readonly permissions = inject(PermissionsService);
  private readonly teacherGitAuthorizations = inject(TeacherGitAuthorizationService);
  private readonly gitCredentials = inject(GitCredentialsService);
  private readonly document = inject(DOCUMENT);
  readonly autoGrading = inject(AutoGradingStore);

  /** Query parameters of the entry URL, kept so context survives back and recovery. */
  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  /** Evaluator intention carried from the creation flow (`aiEvaluator=LLM`); only `LLM` preselects the evaluator. */
  readonly evaluatorIntention = computed<string | undefined>(() => {
    const value = this.queryParams()?.get('aiEvaluator')?.trim();
    return value ? value.toUpperCase() : undefined;
  });

  /**
   * Whether the node this challenge was made for lets it use the AI. `false` takes every AI option
   * away (the copilot and the AI criteria). Without an answer (opened from the list) the course's
   * own AI setting decides, as before.
   */
  private readonly nodeAllowsAi = computed(() => this.authoringContext().usesAi !== false);
  /**
   * The challenge's course: read once and shared by every place that needs it (copilot AI flag,
   * rubric evaluator gate, calibration rule and the top-bar crumb), so the page pays a single
   * `GET /course-cohorts/{id}` instead of one per consumer (sheet row43).
   */
  private readonly course = rxResource({
    params: () => this.calibrationCourseId() ?? undefined,
    stream: ({ params }) => this.readCohort(params),
  });
  /** Authoring is controlled by the cohort; the node flag only gates student-facing AI features. */
  readonly copilotOffered = computed(
    () => !(this.course.hasValue() && this.course.value().aiEnabled === false),
  );

  /** Course context carried by the entry link (`origin=course`). */
  private readonly authoringContext = computed(() =>
    readChallengeAuthoringContext(this.queryParams()),
  );

  /** Hands the challenge back to the roadmap node editor that opened the flow, if any. */
  readonly backState = computed(() =>
    nodeHandBackState(this.authoringContext(), this.challengeId(), this.savedContent()),
  );

  /**
   * Back destination: the safe return URL (the roadmap wizard or the course page that opened the
   * editor), else the section of the course the challenge belongs to, else the course list.
   */
  readonly backTarget = computed<readonly string[] | UrlTree>(() => {
    const context = this.authoringContext();
    if (context.returnUrl) return this.router.parseUrl(context.returnUrl);
    const cohortId = this.calibrationCourseId();
    if (!cohortId) return ['/courses'];
    const tree = this.router.createUrlTree(['/courses', cohortId, 'general']);
    if (context.sectionId) tree.fragment = `section-${context.sectionId}`;
    return tree;
  });

  /**
   * Whether the challenge was opened from «Contenido»: besides the exit button, a landed commit asks
   * whether to go back to the wizard.
   */
  readonly opensFromContent = computed(() => this.authoringContext().returnTo === 'content');

  /**
   * What the exit button says and promises, from where it leaves to: the course that opened the
   * editor (the safe return URL) or, opened on its own, the course of the challenge. The button closes
   * the editor, and with unsaved changes the confirmation is asked first.
   */
  readonly exitLabel = computed(() => {
    this.i18n.lang();
    const context = this.authoringContext();
    return this.i18n.t(
      context.returnTo === 'content'
        ? 'practicalAuthoringV2.exitContent'
        : returnsToNode(context)
          ? 'practicalAuthoringV2.exitNode'
          : 'practicalAuthoringV2.exitCourse',
    );
  });
  /**
   * A saved prompt waits for the teacher's approval: the editor cannot be left until it is
   * approved, so the plan is never abandoned half-activated.
   */
  readonly exitBlocked = computed(() => {
    const tab = this.rubricTab();
    // The tab mounts only once opened: until it has read the plan, the page's own read answers.
    return tab?.promptKnown() ? tab.promptPending() : this.savedPromptPending();
  });
  /**
   * The saved plan's pending prompts, read here because the rubric tab may never mount (leaving
   * straight from Content must not skip the guard). While it is being read the exit is held; if it
   * cannot be read the professor is not trapped in the editor. Only the hybrid plan has this state.
   */
  private readonly savedPromptPending = computed(() => {
    if (!this.gradingPlanEnabled || !this.challengeId()) return false;
    if (this.planState.error()) return false;
    if (this.planState.isLoading()) return true;
    return (this.planState.value()?.pendingPromptItemIds.length ?? 0) > 0;
  });
  /** The blocked exit explains itself in a small panel with the action that unblocks it. */
  readonly exitHelpOpen = signal(false);
  readonly exitHint = computed(() => {
    this.i18n.lang();
    const context = this.authoringContext();
    return this.i18n.t(
      context.returnTo === 'content'
        ? 'practicalAuthoringV2.exitContentHint'
        : returnsToNode(context)
          ? 'practicalAuthoringV2.exitNodeHint'
          : 'practicalAuthoringV2.exitCourseHint',
    );
  });
  private readonly creationForm = viewChild<ElementRef<HTMLElement>>('creationForm');
  private readonly explorer = viewChild<ElementRef<HTMLElement>>('explorer');
  private readonly editorLayout = viewChild<ElementRef<HTMLElement>>('editorLayout');
  readonly service = inject(ChallengeAuthoringService);
  readonly provisioning = inject(ChallengeProvisioningPoller);
  private readonly destroyRef = inject(DestroyRef);
  readonly filesResource = this.service.templateFiles;
  /** The files are on their way, or not asked for yet while nothing failed. */
  readonly filesPending = computed(
    () =>
      this.filesResource.isLoading() ||
      (!this.service.challenge.error() &&
        !this.filesResource.error() &&
        !this.filesResource.hasValue()),
  );
  readonly activeTab = signal<AuthoringTab>('content');
  /**
   * The tab the tab bar shows. It follows the clicks and the active tab.
   */
  readonly shownTab = signal<string>('content');
  private readonly rubricTab = viewChild(RubricAuthoringTabComponent);
  private readonly autoGradingPage = viewChild(AutoGradingPageComponent);
  /**
   * Whether the rubric has edits that were not saved. The rubric tab mounts the first time it
   * opens and then stays mounted (hidden), so the header sees its draft from every tab.
   */
  readonly rubricDirty = computed(() => this.rubricTab()?.isDirty() ?? false);
  /** The URL a held-back departure was heading to. */
  readonly pendingLeave = signal<{ url: string } | null>(null);
  /** The dialog a landed commit shows, asking whether to keep editing or leave. */
  readonly postCommitOpen = signal(false);
  /** Set when a header commit opened from Contenido, so only that save asks afterwards. */
  private askExitAfterCommit = false;
  /** What the header exit is about to discard while its confirmation is open. */
  readonly discardTarget = signal<'files' | 'rubric' | 'both' | 'budget' | null>(null);
  /** Drawer that generates the one-use local clone command. */
  readonly cloneDrawerOpen = signal(false);
  readonly cloneGroupPageSize = 6;
  readonly cloneGroupQuery = signal('');
  readonly cloneGroupPage = signal(0);
  readonly cloneGroupCreatedId = signal<string | null>(null);
  readonly cloneGroupCreating = signal(false);
  readonly cloneGroupCreateError = signal<string | null>(null);
  readonly cloneAuthorization = signal<TeacherGitAuthorization | null>(null);
  readonly cloneLoading = signal(false);
  readonly cloneError = signal<string | null>(null);
  /** Set while the POST is in flight, even after the drawer was dismissed, so no second POST starts. */
  private readonly clonePostPending = signal(false);
  readonly cloneBusy = computed(() => this.cloneLoading() || this.clonePostPending());
  readonly cloneReady = computed(() => this.provisioning.status() === 'READY');
  /** The clone endpoint asks for its own `practical-challenge.git-authorization.write` code. */
  readonly cloneCanWrite = computed(() => this.permissions.can('manageChallengeGitAuthorizations'));
  /**
   * Opening the drawer needs a ready repository and the exact Git authorization write code:
   * authoring the challenge is not enough, and nothing can be generated before READY.
   */
  readonly canOpenCloneDrawer = computed(() => this.cloneReady() && this.cloneCanWrite());
  /** Changes when the organization, the challenge or the signed-in person changes. */
  readonly cloneContextKey = computed(
    () =>
      `${this.tokenStore.organizationId() ?? 'organization'}:${this.challengeId()}:${this.auth.currentUser()?.id ?? ''}`,
  );
  /** Own groups of the clone drawer, searched and paginated on the server. */
  readonly cloneGroups = this.gitCredentials.groupsResource(() =>
    this.cloneDrawerOpen() && this.cloneCanWrite()
      ? {
          q: this.cloneGroupQuery().trim() || undefined,
          page: this.cloneGroupPage(),
          pageSize: this.cloneGroupPageSize,
        }
      : undefined,
  );
  private readonly cloneGroupsValue = computed(() => valueOr(this.cloneGroups, undefined));
  readonly cloneGroupList = computed(() => this.cloneGroupsValue()?.data ?? []);
  readonly cloneGroupsTotal = computed(() => this.cloneGroupsValue()?.pagination.totalItems ?? 0);
  readonly cloneGroupsError = computed(() =>
    this.cloneGroups.error() ? this.i18n.t('profile.gitCredentials.feedback.unavailable') : null,
  );
  private cloneRequest = 0;
  private cloneGroupRequest = 0;
  private lastCloneDeviceLabel = '';
  private lastCloneRequestPayload: TeacherGitAuthorizationRequest | null = null;
  private cloneContext = '';
  /**
   * Set while the page itself moves on (a confirmed departure or one of its own redirects), so
   * the leave guard lets that navigation through.
   */
  private leaveConfirmed = false;

  /** The editor landed at least one commit in this session: the only case where leaving can publish a revision. */
  private readonly committedInSession = signal(false);
  /** Whether the challenge is a published practical one, read once when the first commit lands. */
  private readonly publishedPractical = signal(false);
  private publishedRead = false;
  /** The new revision is being published before the editor is left. */
  protected readonly publishingRevision = signal(false);
  /** Where the editor goes once the revision dialog ends, when the exit came from a navigation. */
  private exitUrlAfterRevision: string | null = null;

  /**
   * Whether leaving now must publish the new revision: a commit landed in this session on a published practical
   * challenge. Whoever opened the editor from «Contenido» and leaves through its own hand-back button is excused
   * (see `startRevisionExit`): the wizard freezes it with its final save.
   */
  private readonly freezesOnExit = computed(
    () => this.committedInSession() && this.publishedPractical(),
  );
  /** The rubric tab was opened once: its course is read once and kept for the next visits. */
  protected readonly rubricVisited = signal(false);
  /** The live statement preview tab exists only for the challenge types that support it. */
  readonly previewTabEnabled = computed(() =>
    supportsStatementPreview(this.service.challenge.value()?.type),
  );
  /** Working copy of the statement (`consigna.md`, any folder), unsaved edits included. */
  private readonly statementDraft = computed(() =>
    this.draftFiles().find(
      file => (file.path.split('/').pop() ?? '').toLowerCase() === STATEMENT_FILE_NAME,
    ),
  );
  /** The backend derives the statement from this file when the template has no consigna of its own. */
  private readonly statementSource = computed(() =>
    this.draftFiles().find(file =>
      [STATEMENT_FILE_NAME, README_FILE_NAME].includes(
        (file.path.split('/').pop() ?? '').toLowerCase(),
      ),
    ),
  );
  /**
   * The challenge still has no statement. An empty statement is allowed end to end, so it is only
   * the base of {@link #statementPendingPublish}: it never warns on its own.
   */
  private readonly statementMissing = computed(
    () =>
      this.service.challenge.hasValue() &&
      !(this.service.challenge.value()?.statement ?? '').trim(),
  );
  /**
   * The stored statement is empty and the working copy already carries the text it is derived
   * from (`consigna.md` or, as the flow works today, the template README that came with it):
   * saving the content is what publishes the statement, even when the README did not change, so
   * the header offers that one action and explains it until it lands.
   */
  readonly statementPendingPublish = computed(
    () => this.statementMissing() && !!this.statementSource()?.content.trim(),
  );
  /** Debounced copy of the statement working copy that feeds the preview tab. */
  readonly previewSource = signal('');
  private seededStatementPath: string | undefined;
  readonly tabItems = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const tabs: GenericTabItem[] = [
      { id: 'content', label: this.i18n.t('rubricAuthoring.tabs.content') },
    ];
    if (this.variantsTabVisible()) {
      tabs.push({ id: 'variants', label: this.i18n.t('challengeVariants.tab') });
    }
    if (this.previewTabEnabled()) {
      tabs.push({ id: 'preview', label: this.i18n.t('practicalAuthoringV2.statementPreviewTab') });
    }
    if (this.executionTabVisible()) {
      tabs.push({ id: 'execution', label: this.i18n.t('autoGrading.tab') });
    }
    if (this.evaluationEditable()) {
      tabs.push({ id: 'rubric', label: this.i18n.t('rubricAuthoring.tabs.rubric') });
    }
    return tabs;
  });

  /**
   * A variant only changes the content: its evaluation (rubric) and its limits are the base's, so
   * the editor of a variant hides those tabs.
   */
  readonly inheritsEvaluation = computed(() => this.variants.isVariantSelected());
  /**
   * Whether the pool already said if this challenge is a variant. The backend does not stop a variant
   * from being edited, so the evaluation tabs wait for that answer instead of showing while the pool
   * loads or when its read fails. Without the variants feature or the read capability there is no pool
   * to ask, and a challenge missing from it (404) is not a variant.
   */
  readonly poolAnswered = computed(() => {
    if (!this.variantsFlag || !this.permissions.can('readChallengeVariants')) return true;
    const state = this.variants.loadState();
    return state === 'ready' || state === 'not-found';
  });
  /** Whether the pool read failed, so the page cannot tell if this is a variant and keeps the tabs hidden. */
  readonly poolUnreadable = computed(
    () =>
      this.variantsFlag &&
      this.permissions.can('readChallengeVariants') &&
      this.variants.loadState() === 'error',
  );
  /** The rubric and the limits can be edited here: the pool confirmed it is not a variant. */
  readonly evaluationEditable = computed(() => this.poolAnswered() && !this.inheritsEvaluation());
  /** Leaves an evaluation tab that stops being available (a variant, or a pool that cannot be read). */
  private readonly keepActiveTabAvailable = effect(() => {
    if (this.evaluationEditable()) return;
    untracked(() => {
      if (this.activeTab() === 'rubric' || this.activeTab() === 'execution') {
        this.activeTab.set('content');
        this.shownTab.set('content');
      }
    });
  });
  /** Where the evaluation of a variant is configured: the editor of its base. */
  readonly baseEditorLink = computed(() => {
    const base = this.variants.baseRow();
    return base ? ['/challenges/practical/edit', base.id] : null;
  });
  readonly executionTabVisible = computed(
    () => this.permissions.can('configureAutoGrading') && this.evaluationEditable(),
  );

  /** Variant pool flag: the variants tab exists only when it is on. */
  private readonly variantsFlag = inject(CHALLENGE_VARIANTS_ENABLED);
  /** The variant pool of the selected challenge, read and written through its own service. */
  readonly variants = inject(ChallengeVariantsService);
  /**
   * The variants tab shows for a base challenge only: the flag, the read capability, and a pool whose
   * base row is the selected challenge. A variant's own editor reads the same pool, but it is not the base.
   */
  readonly variantsTabVisible = computed(
    () =>
      this.variantsFlag &&
      this.permissions.can('readChallengeVariants') &&
      this.variants.isBaseSelected(),
  );
  /**
   * Why a variant cannot be added now. Adding needs the manage capability and the cohort write role
   * ({@link calibrationCanWrite}, which is the same cohort rule), so a read-only teacher only reads.
   */
  readonly variantsAddBlock = computed(() =>
    addVariantBlock({
      baseStatus: this.variants.baseRow()?.provisioningStatus,
      canManage: this.permissions.can('manageChallengeVariants') && this.calibrationCanWrite(),
      supportsVariants: this.challengeType() !== ChallengeType.SokobanCodeGates,
    }),
  );
  /** Course of the challenge's calibration: the course it was opened from, else its own cohort. */
  readonly calibrationCourseId = computed(() => {
    const fromUrl = this.authoringContext().courseCohortId;
    if (fromUrl) return fromUrl;
    const challenge = this.service.challenge.hasValue()
      ? this.service.challenge.value()
      : undefined;
    return challenge?.courseCohortId ?? null;
  });
  private readonly memberships = inject(CohortMembershipService);
  private readonly courses = inject(CoursesService);
  private readonly gradingPlanEnabled = inject(GRADING_PLAN_ENABLED);
  private readonly planState = inject(GradingPlanService).state(() =>
    this.gradingPlanEnabled ? this.challengeId() || undefined : undefined,
  );
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly practicalAuthoring = inject(PracticalAuthoringService);
  private readonly practicalAuthoringPoller = inject(PracticalAuthoringPoller);
  readonly copilotOpen = signal(false);
  /** Instruction the flow already knows, e.g. the recovery unit contents; it only prefills the panel. */
  readonly copilotInitialInstruction = computed(
    () => this.authoringContext().copilotInstruction ?? '',
  );
  private copilotAutoOpened = false;
  private readonly openCopilotFromContext = effect(() => {
    if (this.copilotAutoOpened || !this.copilotInitialInstruction() || !this.copilotOffered())
      return;
    this.copilotAutoOpened = true;
    untracked(() => this.copilotOpen.set(true));
  });
  readonly copilotPhase = signal<AuthoringCopilotPhase>('idle');
  readonly copilotProposal = signal<PracticalAuthoringProposal | null>(null);
  readonly copilotStatus = signal('');
  readonly copilotError = signal('');
  readonly copilotConsulting = signal(false);
  readonly copilotConfirmed = signal(false);
  readonly copilotMetadataRefreshing = signal(false);
  /** Proposal path shown in the central diff instead of the normal editor. */
  readonly copilotPreviewPath = signal<string | null>(null);
  /** Proposal paths included in the ACCEPT subset, selected from the explorer. */
  readonly copilotSelectedPaths = signal<ReadonlySet<string>>(new Set());
  private lastSelectionProposalId: string | null = null;
  /** Whether the panel is reviewing a live proposal whose files can be included. */
  readonly copilotReviewActive = computed(() => {
    const phase = this.copilotPhase();
    return (
      !!this.copilotProposal() &&
      (phase === 'ready' ||
        phase === 'deciding' ||
        (phase === 'uncertain' && this.copilotConfirmed()))
    );
  });
  readonly copilotSelectedList = computed(() => [...this.copilotSelectedPaths()]);
  /** Only a live, undecided proposal lets the professor change the ACCEPT subset. */
  readonly copilotSelectable = computed(() => {
    const phase = this.copilotPhase();
    return !!this.copilotProposal() && (phase === 'ready' || phase === 'deciding');
  });
  readonly copilotChangePaths = computed(() =>
    this.copilotSelectable()
      ? (this.copilotProposal()?.operations.map(change => change.path) ?? [])
      : [],
  );
  /**
   * What the central diff shows: a proposed change against the snapshot that
   * generated it, or a file the draft deleted against the saved baseline. It
   * never replaces the draft editor by itself.
   */
  readonly centralPreview = computed<{
    readonly path: string;
    readonly operation: AuthoringFileChangeKind;
    readonly original: string;
    readonly modified: string;
  } | null>(() => {
    const path = this.copilotPreviewPath();
    if (!path) return null;
    const phase = this.copilotPhase();
    const change =
      phase === 'ready' || phase === 'deciding' || phase === 'uncertain'
        ? this.copilotProposal()?.operations.find(operation => operation.path === path)
        : undefined;
    if (change) {
      return {
        path,
        operation: change.operation,
        original:
          change.operation === 'CREATE'
            ? ''
            : (this.copilotGenerationBaseFiles?.find(file => file.path === path)?.content ??
              this.draftFiles().find(file => file.path === path)?.content ??
              ''),
        modified: change.afterContent ?? '',
      };
    }
    const saved = this.baseline().find(file => file.path === path);
    if (saved && !this.draftFiles().some(file => file.path === path)) {
      return { path, operation: 'DELETE', original: saved.content, modified: '' };
    }
    return null;
  });
  /** File statuses the explorer shows against the saved baseline or the proposal. */
  readonly worktreeStatuses = computed<AuthoringWorktreeStatus[]>(() => {
    const draft = new Map(this.draftFiles().map(file => [file.path, file.content]));
    const baseline = new Map(this.baseline().map(file => [file.path, file.content]));
    const statuses = new Map<string, AuthoringWorktreeStatus>();
    for (const path of new Set([...draft.keys(), ...baseline.keys()])) {
      if (!draft.has(path)) statuses.set(path, { path, kind: 'deleted' });
      else if (!baseline.has(path)) statuses.set(path, { path, kind: 'new' });
      else if (draft.get(path) !== baseline.get(path))
        statuses.set(path, { path, kind: 'modified' });
    }
    if (this.copilotReviewActive()) {
      for (const change of this.copilotProposal()?.operations ?? []) {
        statuses.set(change.path, {
          path: change.path,
          kind:
            change.operation === 'CREATE'
              ? 'new'
              : change.operation === 'DELETE'
                ? 'deleted'
                : 'modified',
          proposed: true,
        });
      }
    }
    return [...statuses.values()].sort((left, right) => left.path.localeCompare(right.path));
  });
  /** Explorer entries: draft, baseline (deleted locally) and pending proposal paths. */
  private readonly worktreeFiles = computed(() => {
    const files = new Map(this.draftFiles().map(file => [file.path, file]));
    for (const file of this.baseline()) if (!files.has(file.path)) files.set(file.path, file);
    if (this.copilotReviewActive()) {
      for (const change of this.copilotProposal()?.operations ?? []) {
        if (!files.has(change.path)) files.set(change.path, { path: change.path, content: '' });
      }
    }
    return [...files.values()];
  });
  private readonly syncCopilotSelection = effect(() => {
    const proposal = this.copilotProposal();
    if (!proposal) {
      if (this.lastSelectionProposalId) {
        this.lastSelectionProposalId = null;
        this.copilotSelectedPaths.set(new Set());
      }
      return;
    }
    if (proposal.proposalId === this.lastSelectionProposalId) return;
    this.lastSelectionProposalId = proposal.proposalId;
    const paths = proposal.operations.map(change => change.path);
    this.copilotSelectedPaths.set(new Set(paths));
    this.copilotPreviewPath.set(paths[0] ?? null);
  });
  /**
   * Challenge whose provisioning was seen in progress. When it turns READY the detail read before
   * that transition still carries no revision, so its metadata is refreshed once for that challenge.
   */
  private copilotRevisionRefreshChallenge: string | undefined;
  private copilotAttempt = 0;
  private copilotUserId: string | null = null;
  /**
   * Challenge whose editor state was already cleared before its files were seeded.
   * The clear must not repeat on every read while the files are still loading: it
   * would cancel a pending-proposal discovery that answered first, as the server
   * does on reload.
   */
  private preSeedResetFor: string | undefined;
  private copilotRecoveryStarted = false;
  /** True while a pending proposal must be discovered or a tracked operation revalidated. */
  readonly copilotRecoveryPending = signal(false);
  /** True when the last recovery read failed transiently and can be retried. */
  readonly copilotRecoveryFailed = signal(false);
  /** Step of the reload recovery that is still unresolved. */
  private readonly copilotRecoveryStep = signal<'discovery' | 'operation' | 'snapshot' | null>(
    null,
  );
  /** Context of the authoritative pending-proposal discovery. */
  private readonly copilotDiscoveryTarget = signal<{
    readonly challengeId: string;
    readonly attempt: number;
    readonly userId: string | null;
  } | null>(null);
  /** Ids of the tracked operation the fallback recovery resource is reading. */
  private readonly copilotRecoveryTarget = signal<{
    readonly challengeId: string;
    readonly operationId: string;
    readonly attempt: number;
    readonly userId: string | null;
  } | null>(null);
  private copilotPendingStart: {
    readonly key: string;
    readonly instruction: string;
    readonly baseRevision: string;
    readonly uiLang: LangCode;
    readonly draftFiles: readonly PracticalAuthoringDraftFile[];
  } | null = null;
  /** Exact draft frozen when this browser started the current operation. */
  private copilotGenerationBaseFiles: readonly AuthoringDraftFile[] | null = null;
  private copilotGenerationOperationId: string | null = null;
  private readonly copilotSnapshotProof = signal<CopilotSnapshotProof | null>(null);
  private readonly copilotSnapshotVerified = signal<CopilotVerifiedSnapshot | null>(null);
  private readonly copilotSnapshotCandidate = signal<PracticalAuthoringProposal | null>(null);
  private copilotSnapshotRequestKey: string | null = null;
  private copilotSnapshotRequestId = 0;
  private copilotDecisionContext: CopilotDecisionContext | null = null;
  /**
   * One read of each course, shared by the breadcrumb, the AI check, the copilot permission and
   * the rubric gate. Each of them absorbs a failure (generic crumb, closed gates), so the course
   * is read once, not once per consumer. A failed read is forgotten: a later read tries again.
   */
  private readonly cohortReads = new Map<string, Observable<CourseCohortDetail>>();
  private readCohort(id: string): Observable<CourseCohortDetail> {
    const cached = this.cohortReads.get(id);
    if (cached) return cached;
    const read = this.courses.getCohortById(id, { quiet: true }).pipe(
      catchError((failure: unknown) => {
        this.cohortReads.delete(id);
        return throwError(() => failure);
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.cohortReads.set(id, read);
    return read;
  }

  /** The course whose permission the copilot or the variants tab needs, once either is in use. */
  private readonly calibrationPermissionCourse = computed(() =>
    this.copilotOpen() || this.variantsTabVisible()
      ? (this.calibrationCourseId() ?? undefined)
      : undefined,
  );
  /**
   * The teacher's own membership in that course, read for it. The shared course context is not
   * used: it can still hold the membership of another course the teacher opened before. A 404 means
   * no membership record, and the course rule then falls back to the teacher's role in the course.
   * The page absorbs any failure (the copilot stays disabled), so it raises no toast.
   */
  private readonly calibrationMembership = rxResource({
    params: () => this.calibrationPermissionCourse(),
    stream: ({ params }) =>
      this.memberships
        .getMembership(params)
        .pipe(
          catchError((failure: unknown) =>
            httpStatusOf(failure) === 404 ? of(null) : throwError(() => failure),
          ),
        ),
  });
  /** The course itself, for the teacher's role in it and whether it is archived. */
  private readonly calibrationCohort = rxResource({
    params: () => this.calibrationPermissionCourse(),
    stream: ({ params }) => this.readCohort(params),
  });
  /**
   * Whether the teacher may change the calibration, by the same rule as the course's own
   * calibration page ({@link canWriteCohort}), applied to that very course. Until both reads
   * answer, or if either fails, it only reads.
   */
  readonly calibrationCanWrite = computed(() => {
    const courseId = this.calibrationCourseId();
    if (!courseId || !this.calibrationMembership.hasValue() || !this.course.hasValue()) {
      return false;
    }
    const membership = this.calibrationMembership.value();
    const cohort = this.course.value();
    if (cohort.id !== courseId || (membership && membership.courseCohortId !== courseId)) {
      return false;
    }
    return canWriteCohort(membership, cohort, this.auth.currentUser()?.role);
  });
  /**
   * The authoring preference of the course cohort, read structurally so the gate
   * compiles before C1 is integrated. A missing or failed flag never enables.
   */
  private readonly copilotAuthoringAvailable = computed<boolean>(() => {
    const cohort = this.course;
    return cohort.hasValue() && !cohort.error()
      ? isCohortAuthoringAvailable(cohort.value())
      : false;
  });
  /**
   * Why the copilot cannot generate right now, or null when it can. It is the
   * visual, fail-closed gate: the backend stays the authority on permission.
   */
  readonly copilotGateReason = computed<string | null>(() => {
    this.i18n.lang();
    if (!this.permissions.can('authorChallenges')) {
      return this.i18n.t('practicalAuthoringCopilot.gate.forbidden');
    }
    // A pending tracked operation must be resolved before a new generation can
    // start; a transient failure keeps the gate closed until the retry answers.
    if (this.copilotRecoveryPending()) {
      return this.i18n.t(
        this.copilotRecoveryFailed()
          ? 'practicalAuthoringCopilot.recovery.failedGate'
          : 'practicalAuthoringCopilot.recovery.checking',
      );
    }
    const challenge = this.service.challenge;
    if (this.copilotMetadataRefreshing() || challenge.isLoading() || !challenge.hasValue()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    const detail = challenge.value();
    if (challenge.error() || detail?.id !== this.challengeId()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (
      this.provisioning.status() !== 'READY' ||
      this.seededSource() !== 'REPOSITORY' ||
      this.verifyingBaseline() ||
      this.verifyFailed()
    ) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    // Generating against an empty editor is not possible: the files read must have settled
    // for this challenge and the seeding effect must have built the draft.
    if (
      !this.filesResource.hasValue() ||
      this.filesResource.isLoading() ||
      this.filesResource.error() ||
      this.seededFor() !== this.challengeId()
    ) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    const cohortId = this.calibrationCourseId();
    if (!detail.courseCohortId || !cohortId || detail.courseCohortId !== cohortId) {
      return this.i18n.t('practicalAuthoringCopilot.gate.authoringDisabled');
    }
    if (this.calibrationMembership.isLoading() || this.course.isLoading()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (this.calibrationMembership.error() || this.course.error()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.authoringDisabled');
    }
    // The permission reads are lazy: while the panel has never been open they are idle and have
    // no value yet. That is preparing, not a settled denial, so it must not say "forbidden".
    if (!this.calibrationMembership.hasValue() || !this.course.hasValue()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (!this.calibrationCanWrite()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.forbidden');
    }
    if (!this.copilotAuthoringAvailable()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.authoringDisabled');
    }
    if (this.conflictPaths().length) {
      return this.i18n.t('practicalAuthoringCopilot.gate.conflicts');
    }
    // Accepted changes and unrelated local edits are allowed to stay unsaved: the
    // proposal is generated from the saved revision and its acceptance merges
    // onto the draft. Only an in-flight save or an unresolved baseline conflict
    // closes the gate.
    if (this.saving() || (this.rubricTab()?.saving() ?? false)) {
      return this.i18n.t('practicalAuthoringCopilot.gate.saving');
    }
    if (!detail.versionCommitSha) {
      return this.i18n.t('practicalAuthoringCopilot.gate.noRevision');
    }
    return null;
  });
  readonly copilotEnabled = computed(() => this.copilotGateReason() === null);

  /**
   * The course of the challenge whose AI permission gates the LLM evaluator. It is read only while
   * the rubric tab is open: any other tab never pays for it, and a course without AI never sends an
   * LLM-related request. It is read the first time the tab opens, not on every visit.
   */
  private readonly rubricCourse = rxResource({
    params: () =>
      this.rubricVisited() || this.activeTab() === 'rubric'
        ? (this.calibrationCourseId() ?? undefined)
        : undefined,
    stream: ({ params }) => this.readCohort(params),
  });

  /**
   * Whether the rubric tab may offer the LLM evaluator, or `undefined` while that is still not
   * known: the tab then shows neither editor, because edits made in the institutional one would be
   * lost when the answer swaps it. Only an explicit `true` offers the LLM; a failed read, a missing
   * field or a stored `false` keep the institutional editor exactly as before.
   */
  readonly rubricAiEnabled = computed<boolean | undefined>(() => {
    // `aiEvaluator=INTERNAL` is only a hint of the creation flow and is never persisted: it must not
    // hide the evaluator control, or a challenge made without the AI evaluator could never get it.
    // The persisted evaluator (read by the rubric tab) and the node/course AI setting decide.
    if (!this.nodeAllowsAi()) return false;
    const courseId = this.calibrationCourseId();
    if (!courseId) {
      // The course comes with the challenge: until it answers there is no way to know.
      const challenge = this.service.challenge;
      return !challenge.hasValue() && !challenge.error() ? undefined : false;
    }
    if (this.course.hasValue()) {
      const cohort = this.course.value();
      return cohort.id === courseId && cohort.aiEnabled === true;
    }
    return this.course.error() ? false : undefined;
  });
  readonly selectedPath = signal<string | null>(null);
  readonly openPaths = signal<string[]>([]);
  readonly selectedFolder = signal('');
  readonly creationDirectory = signal('');
  readonly explorerWidth = signal(288);
  readonly explorerCollapsed = signal(false);
  /**
   * Whether the file explorer is off screen: collapsed by the professor, or held back with the
   * code editor while the repository is not ready. The professor's choice is kept for later.
   */
  readonly explorerHidden = computed(() => this.explorerCollapsed() || this.editorWait() !== null);
  readonly copilotWidth = signal(416);
  readonly worktree = computed(() => buildAuthoringTree(this.worktreeFiles()));
  readonly treeTheme = signal<'vs-dark' | 'vs-light'>(
    document.documentElement.dataset['theme'] === 'dark' ? 'vs-dark' : 'vs-light',
  );
  readonly creationMode = signal<'file' | 'folder' | 'template' | null>(null);
  readonly renameTarget = signal<WorktreeContext['target'] | null>(null);
  readonly deleteTarget = signal<WorktreeContext['target'] | null>(null);
  readonly newName = signal('');
  readonly templateKind = signal<AuthoringTemplate>('java');
  readonly creationError = signal('');
  private readonly cleanedCreationName = computed(() => {
    const trimmed = this.newName().trim();
    return this.creationMode() === 'folder' ? trimmed.replace(/\/+$/, '') : trimmed;
  });
  private readonly usesFixedTemplateDirectory = computed(() => {
    if (this.creationMode() !== 'template') return false;
    const kind = this.templateKind();
    return kind === 'public-test' || kind === 'private-test' || kind === 'refactoringPolicy';
  });
  /** Destination directory resolved for the pending creation (root when a file/folder name contains `/`). */
  readonly effectiveCreationDirectory = computed(() => {
    const mode = this.creationMode();
    if (!mode) return '';
    if (mode === 'template') {
      const kind = this.templateKind();
      if (kind === 'public-test') return this.language().publicTests;
      if (kind === 'private-test') return this.privateTestsDirectory();
      if (kind === 'refactoringPolicy') return 'tests';
      return this.creationDirectory();
    }
    return this.cleanedCreationName().includes('/') ? '' : this.creationDirectory();
  });
  /** Full repository path that `createEntry` will create for the current form inputs. */
  readonly resolvedCreationPath = computed(() => {
    const name = this.cleanedCreationName();
    if (!name) return '';
    const directory = this.effectiveCreationDirectory();
    return directory ? `${directory}/${name}` : name;
  });
  readonly canUseRootDirectory = computed(
    () =>
      !this.renameTarget() &&
      !!this.creationMode() &&
      this.creationDirectory() !== '' &&
      !this.usesFixedTemplateDirectory() &&
      (this.creationMode() === 'template' || !this.cleanedCreationName().includes('/')),
  );
  readonly creationHint = computed(() => {
    this.i18n.lang();
    if (this.renameTarget() || !this.creationMode()) return '';
    const path = this.resolvedCreationPath();
    if (path) return this.i18n.t('practicalAuthoringV2.creationPathPreview', { path });
    const dir = this.effectiveCreationDirectory();
    return dir
      ? this.i18n.t('practicalAuthoringV2.creationInDirectory', { dir })
      : this.i18n.t('practicalAuthoringV2.creationInRoot');
  });
  readonly contextPoint = signal<{ x: number; y: number } | null>(null);
  private contextOrigin: HTMLElement | null = null;
  readonly contextTarget = signal<WorktreeContext['target']>(undefined);
  readonly creationMenuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const items: GenericMenuItem[] = [
      { id: 'file', label: this.i18n.t('practicalAuthoringV2.newFile'), disabled: this.saving() },
      {
        id: 'folder',
        label: this.i18n.t('practicalAuthoringV2.newFolder'),
        disabled: this.saving(),
      },
      ...(this.contextTarget()
        ? [
            {
              id: 'rename',
              label: this.i18n.t('practicalAuthoringV2.rename'),
              disabled: this.saving(),
            },
            {
              id: 'delete',
              label: this.i18n.t('practicalAuthoringV2.delete'),
              danger: true,
              disabled: this.saving(),
            },
          ]
        : []),
      {
        id: 'template',
        label: this.i18n.t('practicalAuthoringV2.fromTemplate'),
        disabled: this.saving(),
      },
    ];
    return items;
  });
  readonly templateOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return Object.keys(this.templatePaths())
      .filter(value => value !== 'refactoringPolicy' || this.isRefactoring())
      .map(value => ({
        value,
        label:
          value === 'java' && this.language().code !== 'JAVA'
            ? this.language().label
            : this.i18n.t(`practicalAuthoringV2.templates.${value}`),
      }));
  });
  readonly openFiles = computed(() =>
    this.openPaths()
      .map(path => this.draftFiles().find(file => file.path === path))
      .filter((file): file is WorkspaceFileDto => !!file),
  );
  readonly folderPaths = computed(() =>
    this.draftFiles()
      .filter(file => file.path.endsWith('/.gitkeep'))
      .map(file => file.path.slice(0, -9))
      .sort(),
  );
  readonly draftFiles = signal<WorkspaceFileDto[]>([]);
  readonly sampleConfirmOpen = signal(false);
  /** Why the page could not load, told once by its error state: the reads raise no toast. */
  readonly filesLoadDetailKey = computed(() =>
    bugFixAuthoringReadProblem(
      this.filesResource.error(),
      'practicalAuthoringV2.loadErrorDescription',
    ),
  );
  /**
   * Folder of the Spring Boot component of a bug-fixing or refactoring draft whose composition declares a Spring
   * Boot stack (with or without the H2 database), the only composed layouts a prepared sample exists for; null for
   * any other draft, so a challenge of another type or stack never gets one.
   */
  private readonly springSampleRoot = computed(() => {
    if (!this.isBugFixing() && !this.isRefactoring()) return null;
    const stack = declaredStackComponent(this.draftFiles());
    return stack && hasSpringBootSample(stack.stackId) ? stack.root : null;
  });
  /**
   * Java has every sample; TypeScript and C# have the bug-fixing and refactoring ones; JavaScript only the
   * bug-fixing one.
   */
  private readonly sampleLanguageSupported = computed(() => {
    const code = this.language().code;
    const typed = this.isBugFixing() || this.isRefactoring();
    return (
      code === 'JAVA' ||
      ((code === 'TYPESCRIPT' || code === 'CSHARP') && typed) ||
      (code === 'JAVASCRIPT' && this.isBugFixing())
    );
  });
  /**
   * The plain sample is a project at the repository root: it is not offered over a composed project
   * (`components/...`), which it would leave with two incompatible trees. The one composed layout with its own
   * sample is Spring Boot, which replaces the exercise inside its component.
   */
  readonly sampleAvailable = computed(() => {
    if (!this.sampleLanguageSupported() || this.sampleBackendExcluded()) return false;
    const composed = this.draftFiles().some(file => file.path.startsWith('components/'));
    // A bug-fixing draft with a graded frontend keeps its Java project under its component root
    // (`components/api`), and the sample is fitted there by `fitSampleToComposition`.
    const gradedFrontendLayout =
      this.isBugFixing() && !!this.frontendKind() && !!gradedFrontend(this.draftFiles());
    return this.language().code === 'JAVA'
      ? this.springSampleRoot() !== null || !composed || gradedFrontendLayout
      : !composed;
  });
  /**
   * Whether the Java bug-fixing sample would fill a project the evaluation does not grade: the draft of a challenge
   * with a frontend selects components and the backend at the root is not one of them. The sample's suites would
   * belong to no selected component, which the backend refuses on save, so the sample is not offered.
   */
  readonly sampleBackendExcluded = computed(
    () =>
      this.isBugFixing() &&
      this.language().code === 'JAVA' &&
      !!this.frontendKind() &&
      evaluationExcludesBackend(this.draftFiles()),
  );
  /**
   * Whether the template of the repository is still on its way: the repository is being created, the editor shows
   * the provisional snapshot, or its content is being compared with the real one. A sample applied now would be
   * replaced or mixed with the template that arrives next.
   */
  readonly sampleTemplatePending = computed(() => {
    const status = this.provisioning.status();
    return (
      (status !== null && status !== 'READY') ||
      this.seededSource() === 'SNAPSHOT' ||
      this.verifyingBaseline()
    );
  });
  /**
   * Which sample the loaded challenge gets: the persisted type decides, never a title or a file name. A bug-fixing or
   * refactoring challenge has its own complete file set; any other Java challenge keeps the library sample.
   */
  private readonly sampleKind = computed<SampleKind>(() => {
    if (this.springSampleRoot() !== null) {
      return this.isRefactoring() ? 'springRefactoring' : 'springBugFixing';
    }
    if (this.language().code === 'TYPESCRIPT') {
      return this.isRefactoring() ? 'typescriptRefactoring' : 'typescriptBugFixing';
    }
    if (this.language().code === 'CSHARP' && this.isBugFixing()) return 'csharpBugFixing';
    if (this.language().code === 'JAVASCRIPT') return 'javascriptBugFixing';
    if (this.isBugFixing()) return 'bugFixing';
    return this.isRefactoring() ? 'refactoring' : 'library';
  });
  /**
   * Message that tells the author the challenge still holds the generic exercise of the Spring Boot base template,
   * which is not a valid exercise for bug fixing or refactoring; null when it does not apply. It only speaks once the
   * repository content is the real one (never over the provisional snapshot) and while a file of the template's
   * exercise is still in the draft: loading a prepared sample, or replacing that exercise, removes it.
   */
  readonly untouchedTemplateMessage = computed<string | null>(() => {
    this.i18n.lang();
    const root = this.springSampleRoot();
    if (this.sampleTemplatePending()) return null;
    const holdsGenericExercise =
      root === null
        ? this.holdsTypeScriptBaseExercise() ||
          this.holdsCsharpBaseExercise() ||
          this.holdsJavaScriptBaseExercise()
        : this.draftFiles().some(file =>
            file.path.startsWith(springBootStarterExercisePrefix(root)),
          );
    if (!holdsGenericExercise) return null;
    return this.i18n.t(
      this.isRefactoring()
        ? 'practicalAuthoringV2.loadSample.untouchedRefactoring'
        : 'practicalAuthoringV2.loadSample.untouchedBugFixing',
    );
  });
  /**
   * Whether a TypeScript refactoring challenge still holds the generic exercise of the TypeScript base template
   * (`add_numbers` in `src/index.ts`), whose private tests fail on its own code, so it is not a valid refactoring
   * starter. The same exercise is a valid bug-fixing one (a defect that two private tests detect, which the draft
   * preview confirms), so a bug-fixing challenge never speaks. Another language or type never speaks either.
   */
  private holdsTypeScriptBaseExercise(): boolean {
    if (this.language().code !== 'TYPESCRIPT' || !this.isRefactoring()) {
      return false;
    }
    return this.draftFiles().some(
      file => file.path === 'src/index.ts' && file.content.includes('add_numbers'),
    );
  }
  /**
   * Whether a C# bug-fixing challenge still holds the generic exercise of the C# base template (`Solution.Add`),
   * whose private test passes on the starter, so it detects no bug. Another language, or another type, never speaks.
   */
  private holdsCsharpBaseExercise(): boolean {
    if (this.language().code !== 'CSHARP' || !this.isBugFixing()) return false;
    return this.draftFiles().some(
      file =>
        file.path === 'src/Exercise/Solution.cs' &&
        file.content.includes('class Solution') &&
        file.content.includes('Add('),
    );
  }
  /**
   * Whether a JavaScript bug-fixing challenge still holds the generic exercise of the JavaScript base template (the
   * `greet` starter in `src/index.js`). Its private test passes on its own code, so no test detects a defect and the
   * original code would not fail anything: it is not a valid bug-fixing starter. Another language or type never speaks.
   */
  private holdsJavaScriptBaseExercise(): boolean {
    if (this.language().code !== 'JAVASCRIPT' || !this.isBugFixing()) {
      return false;
    }
    return this.draftFiles().some(
      file => file.path === 'src/index.js' && file.content.includes('greet'),
    );
  }
  /** Tooltip of the action: it says what the typed sample is, and never calls it validated. */
  readonly sampleTooltipKey = computed(() => {
    const kind = this.sampleKind();
    if (isBugFixingSample(kind)) {
      return 'practicalAuthoringV2.loadSample.tooltipBugFixing';
    }
    return isRefactoringSample(kind)
      ? 'practicalAuthoringV2.loadSample.tooltipRefactoring'
      : 'practicalAuthoringV2.loadSample.tooltip';
  });
  /** Message of the replacement confirmation, by sample kind. */
  readonly sampleConfirmMessageKey = computed(() => {
    const kind = this.sampleKind();
    if (isBugFixingSample(kind)) {
      return 'practicalAuthoringV2.loadSample.confirmMessageBugFixing';
    }
    return isRefactoringSample(kind)
      ? 'practicalAuthoringV2.loadSample.confirmMessageRefactoring'
      : 'practicalAuthoringV2.loadSample.confirmMessage';
  });
  /** Whether a sample is being imported, so a second click or call cannot start another load. */
  private sampleLoading = false;
  /** Whether the confirmation to replace the conflicting files with the repository is open. */
  readonly useRepositoryConfirmOpen = signal(false);
  /**
   * Critical file the professor asked to open and has not yet confirmed, with the general title and
   * description of what it configures (no file or field names: the details are in its marked lines).
   */
  readonly riskOpenPending = signal<{ path: string; title: string; rule: string } | null>(null);
  /** Rule text of the protected file a pending rename would move, until it is confirmed. */
  readonly riskMovePending = signal<string | null>(null);
  /** Components the draft declares, which decide what counts as a risky file. */
  readonly riskyComponentsOfDraft = computed(() => riskyComponents(this.draftFiles()));
  /** Risky files of the draft by path, for the tree icons and the confirmations. */
  readonly pathRisks = computed(() => {
    const components = this.riskyComponentsOfDraft();
    const risks = new Map<string, RiskyPathMatch>();
    for (const file of this.draftFiles()) {
      const match = matchRiskyPath(file.path, components);
      if (match) risks.set(file.path, match);
    }
    return risks;
  });
  /**
   * The risk of the open file when it is critical, shown as a banner above its editor. A caution
   * file says it through its tree icon and its marked lines only.
   */
  readonly selectedRisk = computed(() => {
    const path = this.selectedPath();
    const risk = path ? this.pathRisks().get(path) : undefined;
    return risk?.level === 'critical' ? risk : null;
  });
  /** Bug-fix test marks plus the sensitive lines of the open risky file, following its edits. */
  readonly editorLineMarks = computed<readonly LineMark[]>(() => {
    this.i18n.lang();
    const path = this.selectedPath();
    const risky = path
      ? riskyLineMatches(
          path,
          this.selectedFile()?.content ?? '',
          this.riskyComponentsOfDraft(),
        ).map((line): LineMark => ({
          from: line.from,
          to: line.to,
          label: this.i18n.t(`practicalAuthoringV2.risk.tag.${line.level}`),
          detail: this.i18n.t(line.messageKey),
          tone: line.level === 'critical' ? 'danger' : 'warning',
        }))
      : [];
    return [...this.bugFixTestMarks(), ...risky];
  });
  readonly componentAdd = inject(ComponentAddStore);
  readonly componentAddOpen = signal(false);
  readonly componentAddBusy = signal(false);
  /** The pending add-component request, dropped when the page switches to another challenge. */
  private componentAddRequest: Subscription | null = null;
  private componentAddGeneration = 0;
  readonly componentAddDiagnostics = signal<readonly ComponentAddDiagnostic[]>([]);
  /** Components added to the draft and not saved yet, newest last; in memory only. */
  private readonly undoStack = new ComponentAddUndoStack();
  readonly canUndoComponentAdd = computed(() => this.undoStack.size() > 0);
  /** Name of the component the next undo takes out of the draft; empty when there is none. */
  readonly undoComponentName = computed(() => this.undoStack.latest()?.componentName ?? '');
  /** Whether the confirmation to undo over edits made after the addition is open. */
  readonly undoConfirmOpen = signal(false);
  /** Text of the undo button, which names the component it would remove. */
  readonly undoComponentLabel = computed(() => {
    this.i18n.lang();
    const name = this.undoComponentName();
    return name
      ? this.i18n.t('practicalAuthoringV2.componentAdd.undo.label', {
          name,
          shortcut: this.undoShortcut,
        })
      : this.i18n.t('practicalAuthoringV2.componentAdd.undo.none');
  });
  /** Read once: the platform does not change while the page is open. */
  private readonly undoShortcut = undoShortcut();
  /** Starter tests of unsaved additions whose component scores only with them; part of the undo. */
  private readonly starterTests = signal<readonly StarterTestRecord[]>([]);
  /** Components whose starter test is still in the draft as proposed: saving asks first. */
  readonly starterOnlyComponents = computed<readonly string[]>(() =>
    starterOnlyComponents(this.starterTests(), this.draftFiles()),
  );
  /** Components the confirmation before saving names; null while it is closed. */
  readonly starterOnlyConfirm = signal<readonly string[] | null>(null);
  /** Text of that confirmation, for one component or for several. */
  readonly starterOnlyMessage = computed(() => {
    this.i18n.lang();
    const names = this.starterOnlyConfirm() ?? [];
    return names.length === 1
      ? this.i18n.t('practicalAuthoringV2.componentAdd.starterOnly.messageOne', {
          name: names[0],
        })
      : this.i18n.t('practicalAuthoringV2.componentAdd.starterOnly.messageMany', {
          names: names.map(name => `“${name}”`).join(', '),
        });
  });
  /** The save the confirmation holds, run again once the author confirms. */
  private starterOnlyProceed: (() => void) | null = null;
  /** True only while a confirmed save runs, so it is not asked twice. */
  private starterOnlyAccepted = false;
  /**
   * Why no component can be added now, in the author's language; null when one can. It reads the live
   * readiness of the repository, not the template headers of the first load: a repository that becomes
   * ready while the dialog is open unblocks it once its baseline was verified, without reloading the page.
   */
  readonly componentAddUnavailable = computed<string | null>(() => {
    this.i18n.lang();
    const prefix = 'practicalAuthoringV2.componentAdd.unavailable.';
    if (this.verifyFailed()) return this.i18n.t(`${prefix}verificationFailed`);
    // The poller status is the only source that leaves PROVISIONING on its own: nothing reloads the
    // challenge detail when the repository becomes ready, so `isRepositoryPending` would stay true
    // there forever. It is the same signal the copilot gate reads.
    if (
      this.provisioning.status() !== 'READY' ||
      this.seededSource() !== 'REPOSITORY' ||
      this.verifyingBaseline()
    ) {
      return this.i18n.t(`${prefix}provisioning`);
    }
    const block = this.componentAdd.block();
    return block ? this.i18n.t(`${prefix}${block}`) : null;
  });
  readonly saving = signal(false);
  /** The editor saved this challenge at least once in this tab. */
  private readonly savedContent = signal(false);
  /**
   * The polite status read by screen readers. It keeps what to say, not the sentence, so a
   * language switch translates it again.
   */
  readonly saveMessage = liveMessage();
  readonly saveError = signal('');
  private readonly feedbackAction = signal<'preview' | 'save'>('preview');
  /** The header save prompt: the professor types the commit message for this save. */
  readonly savePromptOpen = signal(false);
  readonly commitMessage = signal('');
  readonly commitMessageError = signal<string | null>(null);
  /** Whether the last save failed because the professor still has to link GitHub. */
  readonly gitAuthoringError = signal(false);
  private pendingSaveOnSettled: ((saved: boolean) => void) | undefined;
  private pendingSaveOnCancelled: (() => void) | undefined;
  /** Identifies the current save so a late result from an old challenge cannot clear a new one. */
  private saveToken = 0;
  private readonly commitMessageField = viewChild<ElementRef<HTMLElement>>('commitMessageField');
  /**
   * Where the tests of this challenge live, which the execution target is assigned to. A reload
   * of the challenge rebuilds the scope, so it only changes when the repository or path do.
   */
  readonly testsScope = computed(
    () => buildTestsScope(this.service.challenge.value()?.repositoryUrl),
    { equal: sameTestsScope },
  );
  private readonly baseline = signal<WorkspaceFileDto[]>([]);
  /** Where the current baseline came from; SNAPSHOT until the repository content is verified. */
  private readonly seededSource = signal<TemplateSource>('REPOSITORY');
  readonly verifyingBaseline = signal(false);
  readonly verifyFailed = signal(false);
  /**
   * Why the code editor is not shown yet, or null when it is. Monaco only opens on the real
   * repository content: while the repository is being created (on the first visit or because a
   * save found it provisioning), failed, or its content is still compared with the snapshot,
   * the editor area holds a loading notice and the rest of the page stays usable.
   */
  readonly editorWait = computed<'loading' | 'unavailable' | null>(() => {
    const status = this.provisioning.status();
    if (status === 'FAILED' || this.verifyFailed()) return 'unavailable';
    return status !== 'READY' || this.seededSource() === 'SNAPSHOT' || this.verifyingBaseline()
      ? 'loading'
      : null;
  });
  /** Paths where the repository and the local draft differ and the professor must review. */
  readonly conflictPaths = signal<string[]>([]);
  private announceReady = false;
  private previousProvisioningStatus: ChallengeProvisioningStatus | null | undefined;
  private readonly seededFor = signal<string | undefined>(undefined);
  private redirectedChallengeId: string | undefined;

  /** Whether the challenge is a bug-fixing one, whose tests also run against the original code. */
  readonly isBugFixing = computed(
    () =>
      this.service.challenge.hasValue() &&
      this.service.challenge.value()?.type === ChallengeType.BugFixing,
  );
  readonly canPreviewBugFix = computed(
    () =>
      this.isBugFixing() &&
      PREVIEWABLE_BUG_FIXING_LANGUAGES.has(this.language().code) &&
      this.permissions.can('readBugFixBaseline') &&
      this.permissions.can('runBugFixBaseline'),
  );
  /** Last run against the original code, read only when the resource holds one. */
  readonly bugFixBaseline = computed(() =>
    !this.baselineTimedOut() &&
    this.service.bugFixBaseline.hasValue() &&
    this.matchesRequestedBaseline()
      ? this.service.bugFixBaseline.value()
      : null,
  );
  /** A `404` means the template was never saved, so the original code was never run. */
  readonly bugFixBaselineNotRun = computed(
    () =>
      !this.awaitingBaseline() &&
      !this.baselineTimedOut() &&
      httpStatus(this.service.bugFixBaseline.error()) === 404,
  );
  readonly bugFixBaselineLoadFailed = computed(
    () =>
      this.baselineTimedOut() ||
      (!!this.service.bugFixBaseline.error() &&
        httpStatus(this.service.bugFixBaseline.error()) !== 404),
  );
  readonly rerunningBaseline = signal(false);
  private readonly previewTimedOut = signal(false);
  private readonly previewRequestError = signal<string | null>(null);
  /** Text parameters of the preview refusal that names a component or missing selectors; stale values are harmless without a placeholder. */
  private readonly previewRequestParams = signal<BugFixRequestProblemParams | undefined>(undefined);
  private readonly previewIdentity = computed(() =>
    this.service.bugFixPreview.hasValue() ? this.service.bugFixPreview.value()?.previewId : null,
  );
  readonly bugFixPreview = computed<BugFixPreview | null>(() => {
    const preview = this.service.bugFixPreview.hasValue()
      ? this.service.bugFixPreview.value()
      : null;
    return preview?.status === 'PENDING' && this.previewTimedOut()
      ? { ...preview, status: 'FAILED', errorCode: 'PRACTICAL_BUG_FIX_PREVIEW_TIMEOUT' }
      : (preview ?? null);
  });
  readonly bugFixPreviewPending = computed(() => this.bugFixPreview()?.status === 'PENDING');
  /** Reading the draft preview failed, so its polling stopped. */
  readonly bugFixPreviewLoadFailed = computed(() => !!this.service.bugFixPreview.error());
  /** Badge of the saved validation, the only run that opens the attempts. */
  readonly bugFixRunStatus = computed(() =>
    bugFixRunStatus(
      this.bugFixBaseline(),
      this.bugFixBaselineNotRun(),
      this.bugFixBaselineLoadFailed(),
      this.awaitingBaseline(),
    ),
  );
  /** Files the last draft preview was requested with, as a fingerprint. */
  private readonly previewedSnapshot = signal<string | null>(null);
  /** Whether the editor changed after the last draft preview, so its result is not about these files. */
  readonly bugFixPreviewOutdated = computed(() => {
    const requested = this.previewedSnapshot();
    return (
      requested !== null &&
      this.bugFixPreview() !== null &&
      requested !== bugFixSnapshotKey(this.draftFiles())
    );
  });
  readonly bugFixPreviewFeedback = computed(() => {
    if (this.feedbackAction() !== 'preview') return null;
    const requestError = this.previewRequestError();
    const readError = this.service.bugFixPreview.error();
    if (requestError || readError) {
      return {
        tone: 'danger' as const,
        params: requestError ? this.previewRequestParams() : undefined,
        key:
          requestError ??
          bugFixAuthoringRequestProblem(
            readError,
            'practicalAuthoringV2.bugFixBaseline.previewLoadFailed',
          ),
      };
    }
    if (this.bugFixPreviewOutdated()) return null;
    const notice = bugFixPreviewNotice(this.bugFixPreview(), this.draftFiles());
    return notice && notice.kind !== 'success'
      ? {
          tone: notice.kind === 'warning' ? ('warning' as const) : ('danger' as const),
          params: notice.params,
          key: notice.detailKey,
        }
      : null;
  });
  /** Badge of the last draft preview, apart from the saved validation; null when none was run. */
  readonly bugFixPreviewStatus = computed(() =>
    this.bugFixPreviewOutdated()
      ? {
          labelKey: 'practicalAuthoringV2.bugFixBaseline.status.OUTDATED',
          tone: 'neutral' as const,
          appearance: 'outline' as const,
        }
      : bugFixPreviewStatus(this.bugFixPreview(), this.bugFixPreviewLoadFailed()),
  );
  /** The finished draft preview whose tests are listed apart, visible and private. */
  readonly bugFixPreviewResults = computed(() => {
    const preview = this.bugFixPreview();
    return preview && preview.status !== 'PENDING' && preview.privateTests && preview.visibleTests
      ? { visible: preview.visibleTests, private: preview.privateTests }
      : null;
  });
  private announcedPreview: string | null = null;
  private reportedPreviewError: unknown;
  /** Whether the last run against the original code is still running. */
  readonly bugFixBaselinePending = computed(
    () =>
      !this.baselineTimedOut() &&
      (this.awaitingBaseline() || this.bugFixBaseline()?.status === 'PENDING'),
  );
  /** The run and outcome last told in a toast, so each one is told once. */
  private announcedBaseline: string | null = null;
  /** The saved run seen pending here: only its end is told, not the state found on opening. */
  private watchedBaseline: string | null = null;
  /** Set by a save or a retry, whose new run is told when it ends even if never seen pending. */
  private readonly awaitingBaseline = signal(false);
  private readonly baselineTimedOut = signal(false);
  private previousBaselineId: string | null = null;
  private readonly expectedTemplateCommit = signal<string | undefined>(undefined);
  /**
   * The tests of the saved validation, failing (they detect the bug) and passing, listed outside
   * the editor so the outcome is never conveyed by the line colors alone.
   */
  readonly bugFixTestOutcomes = computed(() => {
    const baseline = this.isBugFixing() ? this.bugFixBaseline() : null;
    if (baseline?.status !== 'READY' && baseline?.status !== 'INVALID') return null;
    return { failing: baseline.failingTests, passing: baseline.passingTests };
  });
  /**
   * The test methods of the open file, red when they fail with the original code (they detect the
   * bug) and green when they already pass. They follow the edits of the file.
   */
  readonly bugFixTestMarks = computed(() => {
    this.i18n.lang();
    if (!this.isBugFixing()) return [];
    return bugFixTestMarks(
      this.selectedPath(),
      this.selectedFile()?.content ?? '',
      this.bugFixBaseline(),
      {
        failing: this.i18n.t('practicalAuthoringV2.bugFixBaseline.markFailing'),
        passing: this.i18n.t('practicalAuthoringV2.bugFixBaseline.markPassing'),
      },
    );
  });

  /** Whether the challenge is a refactoring one, whose starter is validated before any attempt. */
  readonly isRefactoring = computed(
    () =>
      this.service.challenge.hasValue() &&
      this.service.challenge.value()?.type === ChallengeType.Refactoring,
  );
  readonly canPreviewRefactoring = computed(
    () =>
      this.isRefactoring() &&
      this.permissions.can('readRefactoringBaseline') &&
      this.permissions.can('runRefactoringBaseline'),
  );
  /** The saved run is still being read: its status is unknown, so the preview must wait. */
  readonly refactoringBaselineLoading = computed(() =>
    this.service.refactoringBaseline.isLoading(),
  );
  /** Current refs of the template the editor is showing, when the read reported them. */
  private readonly templateMainSha = computed(
    () => this.service.templateResourceRefs().find(ref => ref.ref.endsWith('/main'))?.sha ?? null,
  );
  private readonly templateTestsSha = computed(
    () => this.service.templateResourceRefs().find(ref => ref.ref.endsWith('/tests'))?.sha ?? null,
  );
  /** The run has been pending longer than usual; the last value stays visible. */
  private readonly refactoringBaselineDelayed = signal(false);
  /** Polling is slower because the backend may still answer near its own deadline. */
  private readonly refactoringBaselineSlow = signal(false);
  /** Last run against the starter, read only when the resource holds one. */
  readonly refactoringBaseline = computed(() =>
    this.service.refactoringBaseline.hasValue() && this.matchesRequestedRefactoringBaseline()
      ? this.service.refactoringBaseline.value()
      : null,
  );
  /** A `404` means the template was never saved, so the starter was never validated. */
  readonly refactoringBaselineNotRun = computed(
    () =>
      !this.awaitingRefactoringBaseline() &&
      httpStatus(this.service.refactoringBaseline.error()) === 404,
  );
  readonly refactoringBaselineLoadFailed = computed(
    () =>
      !!this.service.refactoringBaseline.error() &&
      httpStatus(this.service.refactoringBaseline.error()) !== 404,
  );
  /** Only the creator may read the run; retrying cannot fix that. */
  readonly refactoringBaselineForbidden = computed(
    () => httpStatus(this.service.refactoringBaseline.error()) === 403,
  );
  /** Whether the saved run was computed for another saved starter than the one on screen. */
  readonly refactoringBaselineStale = computed(() => {
    if (this.awaitingRefactoringBaseline()) return false;
    const baseline = this.service.refactoringBaseline.hasValue()
      ? this.service.refactoringBaseline.value()
      : null;
    if (!baseline) return false;
    // The run requested by the last save is current even while the files header catches up,
    // as long as its tests are still the ones the editor is showing.
    const expectedCommit = this.expectedRefactoringTemplateCommit();
    const testsCommit = this.templateTestsSha();
    if (
      expectedCommit &&
      baseline.templateCommitSha === expectedCommit &&
      testsCommit &&
      baseline.testsCommitSha === testsCommit
    ) {
      return false;
    }
    return !refactoringBaselineMatchesCommits(
      baseline,
      this.templateMainSha(),
      this.templateTestsSha(),
      this.savedRefactoringSourceHash(),
    );
  });
  readonly rerunningRefactoringBaseline = signal(false);
  readonly refactoringRunStatus = computed(() =>
    refactoringRunStatus(
      this.refactoringBaseline(),
      this.refactoringBaselineNotRun(),
      this.refactoringBaselineLoadFailed(),
      this.awaitingRefactoringBaseline(),
      this.refactoringBaselineDelayed(),
      this.refactoringBaselineStale(),
      this.refactoringBaselineForbidden(),
    ),
  );
  readonly refactoringCanRetryRun = computed(
    () =>
      this.refactoringBaseline()?.status === 'FAILED' ||
      this.refactoringBaseline()?.status === 'INVALID' ||
      (this.refactoringBaselineSlow() && this.refactoringBaselinePending()),
  );
  readonly refactoringCanRetryRead = computed(
    () => this.refactoringBaselineLoadFailed() && !this.refactoringBaselineForbidden(),
  );
  readonly refactoringMissingFiles = computed(() => {
    const status = this.service.contentStatus;
    return this.isRefactoring() && status.hasValue() ? status.value().missing : [];
  });
  readonly refactoringPreview = computed(() =>
    this.service.hasRefactoringPreview() && this.service.refactoringPreview.hasValue()
      ? this.service.refactoringPreview.value()
      : null,
  );
  readonly refactoringPreviewPending = computed(
    () => this.refactoringPreview()?.status === 'PENDING',
  );
  /** Whether the shown preview was computed from a draft the editor no longer holds. */
  readonly refactoringPreviewStale = computed(() => {
    const preview = this.refactoringPreview();
    if (!preview) return false;
    const signature = this.service.refactoringPreviewSignature();
    return signature !== null && signature !== this.refactoringDraftSignature();
  });
  /** Reading the refactoring draft preview failed, so its polling stopped. */
  readonly refactoringPreviewLoadFailed = computed(() => !!this.service.refactoringPreview.error());
  readonly refactoringPreviewStatus = computed(() =>
    this.service.hasRefactoringPreview()
      ? refactoringPreviewStatus(this.refactoringPreview(), this.refactoringPreviewLoadFailed())
      : null,
  );
  private announcedRefactoringPreview: string | null = null;
  private reportedRefactoringPreviewError: unknown;
  /** Whether the last run against the starter is still running and belongs to these commits. */
  readonly refactoringBaselinePending = computed(
    () =>
      this.awaitingRefactoringBaseline() ||
      (!this.refactoringBaselineStale() && this.refactoringBaseline()?.status === 'PENDING'),
  );
  /** Whether a run is still in flight, even when its freshness cannot be checked yet. */
  private readonly refactoringBaselinePolling = computed(
    () => this.awaitingRefactoringBaseline() || this.refactoringBaseline()?.status === 'PENDING',
  );
  /** The run and outcome last told in a toast, so each one is told once. */
  private announcedRefactoringBaseline: string | null = null;
  /** The saved run seen pending here: only its end is told, not the state found on opening. */
  private watchedRefactoringBaseline: string | null = null;
  /** Set by a save or a retry, whose new run is told when it ends even if never seen pending. */
  readonly awaitingRefactoringBaseline = signal(false);
  private previousRefactoringBaselineId: string | null = null;
  private readonly expectedRefactoringTemplateCommit = signal<string | undefined>(undefined);
  /** Source hash of the saved template, computed from the same files the backend identities. */
  private readonly expectedRefactoringSourceHash = signal<string | null>(null);
  /** Identity hash of the saved template, kept current so a reused baseline is not marked stale. */
  private readonly savedRefactoringSourceHash = signal<string | null>(null);
  private savedRefactoringHashToken = 0;

  /** The heading never shows the challenge id: a localized text stands in until there is a title. */
  readonly challengeTitle = computed(() => {
    this.i18n.lang();
    const challenge = this.service.challenge.hasValue()
      ? this.service.challenge.value()
      : undefined;
    const title = challenge?.title?.trim();
    if (title) return title;
    return this.i18n.t(
      this.service.challenge.isLoading()
        ? 'practicalAuthoringV2.loadingTitle'
        : 'practicalAuthoringV2.untitledChallenge',
    );
  });

  readonly frontendKind = computed<string | null>(() => {
    const challenge = this.service.challenge.hasValue()
      ? this.service.challenge.value()
      : undefined;
    const raw = challenge?.frontendKind?.trim();
    if (!raw) return null;
    const lower = raw.toLowerCase();
    return lower === 'none' ? null : lower;
  });

  /**
   * Folder of the project inside the editor snapshot. The backend exposes the same facts; the
   * `components/api/` fallback keeps rows provisioned before `components_layout` was recorded.
   */
  readonly backendRoot = computed<string>(() => {
    const challenge = this.service.challenge.hasValue()
      ? this.service.challenge.value()
      : undefined;
    if (!challenge?.stackId?.trim()) return '';
    const underComponents =
      challenge.componentsLayout === true ||
      this.draftFiles().some(file => file.path.startsWith(`${BACKEND_COMPONENT_ROOT}/`));
    return underComponents ? BACKEND_COMPONENT_ROOT : '';
  });

  /**
   * Folder a new private test goes to. A stack challenge grades its hidden tests per component, so they live under
   * the backend component (`tests/components/api/...`): at the classic path no component receives them and the
   * publication refuses the template (`HIDDEN_TEST_OUTSIDE_COMPONENT`).
   */
  readonly privateTestsDirectory = computed<string>(() => {
    const classic = this.language().privateTests;
    const root = this.backendRoot();
    return root && classic.startsWith('tests/')
      ? `tests/${root}/${classic.slice('tests/'.length)}`
      : classic;
  });

  readonly frontendKindLabel = computed<string | null>(() => {
    this.i18n.lang();
    const kind = this.frontendKind();
    if (!kind) return null;
    const optionKey = `practicalFrontend.options.${kind}`;
    const translated = this.i18n.has(optionKey) ? this.i18n.t(optionKey) : null;
    return translated && translated !== optionKey ? translated : kind;
  });

  readonly frontendBadgeText = computed<string | null>(() => {
    this.i18n.lang();
    const label = this.frontendKindLabel();
    if (!label) return null;
    return this.i18n.t('practicalFrontend.badge', { kind: label });
  });

  readonly hasFrontendFiles = computed<boolean>(() =>
    this.draftFiles().some(
      file =>
        file.path.startsWith('frontend/') &&
        !file.path.endsWith('/.gitkeep') &&
        file.content.trim().length > 0,
    ),
  );

  /**
   * Where the bug of a bug-fixing challenge with a frontend can be planted: in the Java project alone, or in either
   * project when the composition grades the frontend too. Null for any other challenge.
   */
  readonly bugFixFrontendNotice = computed<string | null>(() => {
    if (!this.isBugFixing()) return null;
    const scope = bugFixFrontendScope(this.frontendKind(), this.draftFiles());
    return scope ? `practicalAuthoringV2.bugFixFrontend.${scope}` : null;
  });

  readonly emptyFrontendWarning = computed<string | null>(() => {
    this.i18n.lang();
    const kind = this.frontendKind();
    if (!kind) return null;
    if (this.hasFrontendFiles()) return null;
    const kindLabel = this.frontendKindLabel() ?? kind;
    return this.i18n.t('practicalFrontend.emptyFolder', { kind: kindLabel });
  });
  /**
   * What the composition warns about before the save that publishes it, one translated line per
   * warning. A warning never blocks saving: it says what the published challenge will not do.
   */
  readonly compositionWarnings = computed<readonly string[]>(() => {
    this.i18n.lang();
    return this.componentAdd.warnings().flatMap(warning => {
      const entry = COMPOSITION_WARNING_KEYS[warning.code];
      if (!entry) return [];
      return [
        this.i18n.t(`practicalAuthoringV2.compositionWarnings.${entry}`, {
          component:
            warning.componentId ??
            this.i18n.t('practicalAuthoringV2.compositionWarnings.unknownComponent'),
        }),
      ];
    });
  });
  readonly treeFiles = computed(() =>
    this.draftFiles()
      .filter(file => !file.path.endsWith('/.gitkeep'))
      .sort((a, b) => a.path.localeCompare(b.path)),
  );
  readonly projectFiles = computed(() =>
    this.treeFiles().filter(file => this.groupForPath(file.path) === 'project'),
  );
  readonly publicFiles = computed(() =>
    this.treeFiles().filter(file => this.groupForPath(file.path) === 'public-tests'),
  );
  readonly privateFiles = computed(() =>
    this.treeFiles().filter(file => this.groupForPath(file.path) === 'private-tests'),
  );
  readonly selectedFile = computed(() =>
    this.draftFiles().find(file => file.path === this.selectedPath()),
  );
  readonly gradingFile = computed(() =>
    this.draftFiles().find(file => file.path === GRADING_YAML_PATH),
  );
  /**
   * `tests/grading.yml` of this version, as the branch already has it committed: the
   * baseline the diff compares the working copy against (HU-9.3-T3, CA1). Null while the
   * file does not exist yet, which is when the panel explains that there is nothing to
   * compare against.
   */
  readonly publishedGradingYamlPreview = computed(
    () => this.baseline().find(file => file.path === GRADING_YAML_PATH)?.content ?? null,
  );
  isDirty(path?: string): boolean {
    const baseline = this.baseline();
    const draft = this.draftFiles();
    if (path)
      return (
        baseline.find(file => file.path === path)?.content !==
        draft.find(file => file.path === path)?.content
      );
    return (
      baseline.some(
        file => file.content !== draft.find(item => item.path === file.path)?.content,
      ) || baseline.length !== draft.length
    );
  }
  /** Why saving is not possible yet, as an i18n key, or null when it is allowed. */
  private readonly saveBlockedKey = computed<string | null>(() => {
    const status = this.provisioning.status();
    if (status === 'PROVISIONING') return 'challengeProvisioning.saveBlockedProvisioning';
    if (status === 'FAILED') {
      const errorCode = this.provisioning.errorCode();
      if (errorCode === 'not-found') return 'challengeProvisioning.saveBlockedNotFound';
      if (errorCode === 'access-denied') return 'challengeProvisioning.saveBlockedAccessDenied';
      return 'challengeProvisioning.saveBlockedFailed';
    }
    return status === null || this.seededSource() === 'SNAPSHOT'
      ? 'challengeProvisioning.saveBlockedVerifying'
      : null;
  });
  readonly saveHint = computed(() => {
    this.i18n.lang();
    const key = this.saveBlockedKey();
    return key ? this.i18n.t(key) : null;
  });
  /** An invalid grading.yml blocks saving the files (HU-8.3-T9); the reason is `autoGradingSaveReason`. */
  // Only a teacher who can configure the auto-grading mounts the grading form that fills the store;
  // for anyone else the store stays empty and must not block saving the other files.
  private readonly gradingBlocksSave = computed(
    () =>
      !!this.gradingFile() &&
      this.permissions.can('configureAutoGrading') &&
      !this.autoGrading.canSaveGradingConfig(),
  );
  readonly canSave = computed(
    () =>
      (this.isDirty() || this.statementPendingPublish()) &&
      !this.saving() &&
      !this.saveBlockedKey() &&
      !this.gradingBlocksSave(),
  );
  readonly dirtyPaths = computed(() =>
    this.draftFiles()
      .filter(
        file => this.baseline().find(saved => saved.path === file.path)?.content !== file.content,
      )
      .map(file => file.path),
  );
  /** Edits of the rubric not saved yet, as the rubric tab counts them. */
  readonly rubricPending = computed(() => this.rubricTab()?.pendingChanges() ?? 0);
  /**
   * The one condition behind every leave notice: unsaved files, unsaved rubric edits, or a save
   * still in flight, which is not over until the backend answers.
   */
  readonly hasUnsavedChanges = computed(
    () =>
      this.rubricDirty() ||
      this.isDirty() ||
      this.saving() ||
      !!this.rubricTab()?.isSaving() ||
      !!this.autoGradingPage()?.budgetPending(),
  );
  /** What the confirmation tells the student is at stake when leaving the page. */
  readonly leaveScope = computed<'files' | 'rubric' | 'both' | 'budget' | 'saving'>(() => {
    const files = this.isDirty();
    const rubric = this.rubricDirty();
    if (files && rubric) return 'both';
    if (rubric) return 'rubric';
    if (files) return 'files';
    // The turn budget of the execution tab has its own Save: an unsaved value is named apart.
    return this.autoGradingPage()?.budgetDirty() ? 'budget' : 'saving';
  });
  /** The execution tab holds a turn budget of the assistant that is not saved yet. */
  readonly budgetDirty = computed(() => !!this.autoGradingPage()?.budgetDirty());
  // The header is global: one state for the files (which include the grading.yml edited in the
  // execution tab), the rubric and the turn budget, identical on every tab.
  readonly headerDirty = computed(() => this.isDirty() || this.rubricDirty() || this.budgetDirty());
  readonly headerPending = computed(
    () => this.pendingChanges() + this.rubricPending() + (this.budgetDirty() ? 1 : 0),
  );
  readonly headerSaving = computed(
    () =>
      this.saving() || !!this.rubricTab()?.isSaving() || !!this.autoGradingPage()?.budgetSaving(),
  );

  /** Label of the save button: the retry wait is named so a long save does not look frozen. */
  readonly saveLabelKey = computed(() => {
    if (!this.headerSaving()) return 'practicalAuthoringV2.save';
    if (this.service.saveRetrying()) return 'practicalAuthoringV2.retryingSave';
    return this.isBugFixing()
      ? 'practicalAuthoringV2.validatingSave'
      : 'practicalAuthoringV2.saving';
  });
  readonly autoGradingSaveReason = computed(() =>
    this.gradingBlocksSave() ? this.autoGrading.saveDisabledReason() : null,
  );

  /** Whether at least one dirty part can be saved right now. */
  readonly headerCanSave = computed(() => this.canSave() || this.rubricSavable());
  private readonly rubricSavable = computed(
    () => this.rubricDirty() && (this.rubricTab()?.canSaveChanges() ?? false),
  );
  /** Why the rubric edits cannot be saved right now, or null when they can (or there are none). */
  readonly rubricSaveReason = computed(() => {
    this.i18n.lang();
    const tab = this.rubricTab();
    return this.rubricDirty() && tab && !tab.isSaving() && !tab.canSaveChanges()
      ? this.i18n.t('practicalAuthoringV2.rubricSaveBlocked')
      : null;
  });
  /** The one reason the Save tooltip shows: the repository state, the grading.yml or the rubric. */
  readonly headerHint = computed(
    () => this.saveHint() ?? this.autoGradingSaveReason() ?? this.rubricSaveReason(),
  );
  /** Whether the repository state itself blocks saving, so Save must stay focusable. */
  readonly saveBlocked = computed(() => this.saveBlockedKey() !== null);
  /**
   * Native disabled for the header Save. A blocked Save is never natively disabled: it stays in
   * the tab order with `aria-disabled` and its tooltip explains why it cannot save.
   */
  readonly saveNativeDisabled = computed(
    () =>
      this.headerSaving() ||
      (!this.headerDirty() && !this.statementPendingPublish() && !this.saveBlocked()),
  );

  readonly pendingChanges = computed(() => {
    const baselineByPath = new Map(this.baseline().map(file => [file.path, file.content]));
    const draftByPath = new Map(this.draftFiles().map(file => [file.path, file.content]));
    const paths = new Set([...baselineByPath.keys(), ...draftByPath.keys()]);
    return [...paths].filter(path => baselineByPath.get(path) !== draftByPath.get(path)).length;
  });

  private groupForPath(path: string): 'project' | 'public-tests' | 'private-tests' {
    if (path.startsWith(this.language().privateTests + '/')) return 'private-tests';
    if (path.startsWith(this.language().publicTests + '/')) return 'public-tests';
    return 'project';
  }

  /** The challenge's course, read for its name and the way back shown in the top bar. */
  private readonly crumbCourse = rxResource({
    params: () => this.calibrationCourseId() ?? undefined,
    stream: ({ params }) => this.readCohort(params),
  });

  constructor() {
    // The targets load as soon as the repository is known, so the Execution tab opens with them.
    effect(() => {
      const scope = this.testsScope();
      untracked(() =>
        scope === null ? this.executionTarget.reset() : this.executionTarget.load(scope),
      );
    });
    // `?tab=rubric` opens the rubric directly: the roadmap node editor links here when the AI
    // corrector it asks for still has no rubric to grade with.
    if (this.route.snapshot.queryParamMap.get('tab') === 'rubric') {
      this.selectTab('rubric');
    }
    // The way back is the course the challenge belongs to, not the catalog: the entry link's own
    // return URL when it carried one, else the course home. Until the course answers (or when the
    // challenge has none) the route's "Desafíos" crumb stays.
    inject(BreadcrumbService).bindParentCrumb(() => {
      const courseId = this.calibrationCourseId();
      const course = this.course.hasValue() ? this.course.value() : undefined;
      if (!courseId || course?.id !== courseId) return null;
      return authoringParentCrumbs(
        courseId,
        cohortDisplayName(course),
        this.authoringContext().returnUrl,
        this.i18n,
      );
    });

    effect(onCleanup => {
      const id = this.previewIdentity();
      this.previewTimedOut.set(false);
      if (!id) return;
      const timer = setTimeout(() => {
        if (this.bugFixPreviewPending()) this.previewTimedOut.set(true);
      }, BUG_FIX_BASELINE_TIMEOUT_MS);
      onCleanup(() => clearTimeout(timer));
    });

    // Follows the statement working copy: the first value of a file shows at once, later edits
    // wait for a short pause in typing so a Mermaid diagram is not redrawn on every keystroke.
    effect(onCleanup => {
      const file = this.statementDraft();
      const content = file?.content ?? '';
      if (!this.previewTabEnabled() || !file) {
        this.seededStatementPath = undefined;
        this.previewSource.set('');
        return;
      }
      if (this.seededStatementPath !== file.path) {
        this.seededStatementPath = file.path;
        this.previewSource.set(content);
        return;
      }
      if (content === untracked(this.previewSource)) return;
      const timer = setTimeout(() => this.previewSource.set(content), PREVIEW_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });
    // The browser asks before the tab is closed or reloaded with unsaved changes. In-app
    // navigation is covered by the leave guard; switching tabs loses nothing, because the rubric
    // tab stays mounted.
    effect(onCleanup => {
      if (!this.hasUnsavedChanges() || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
    effect(onCleanup => {
      const preview = this.bugFixPreview();
      if (!preview?.status || preview.status !== 'PENDING') return;
      this.pollBugFixRun(this.service.bugFixPreview, onCleanup);
    });
    // A failed read of the draft preview ends its polling: tell it, and the badge says so too.
    effect(() => {
      const error = this.service.bugFixPreview.error();
      if (!error || error === this.reportedPreviewError) return;
      this.reportedPreviewError = error;
      untracked(() =>
        this.toast.error(
          this.i18n.t(
            bugFixAuthoringRequestProblem(
              error,
              'practicalAuthoringV2.bugFixBaseline.previewLoadFailed',
            ),
          ),
        ),
      );
    });
    effect(() => {
      const preview = this.bugFixPreview();
      const files =
        this.seededFor() === this.challengeId()
          ? this.draftFiles()
          : this.filesResource.hasValue()
            ? (this.filesResource.value() ?? [])
            : [];
      const notice = bugFixPreviewNotice(preview, files);
      if (!notice || notice.key === this.announcedPreview) return;
      this.announcedPreview = notice.key;
      if (this.bugFixPreviewOutdated()) return;
      this.showBugFixNotice(notice);
    });
    const themeObserver = new MutationObserver(() =>
      this.treeTheme.set(
        document.documentElement.dataset['theme'] === 'dark' ? 'vs-dark' : 'vs-light',
      ),
    );
    themeObserver.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ['data-theme'],
    });
    inject(DestroyRef).onDestroy(() => themeObserver.disconnect());
    // A pending create/decision must not touch the shared root proposal or the draft
    // after this page is gone; the backend operation is not cancelled (no endpoint).
    inject(DestroyRef).onDestroy(() => this.resetCopilot());
    inject(DestroyRef).onDestroy(() => this.variants.select(undefined));
    // Reads the composition of a component-based challenge on arrival, so the page can tell what
    // will not score before the save that publishes it. The add-component dialog reuses this read.
    effect(() => {
      const id = this.challengeId();
      const version = this.service.challenge.hasValue()
        ? this.service.challenge.value()?.compositionVersion
        : undefined;
      if (version != null) this.componentAdd.open(id, version);
    });
    effect(() => {
      const id = this.challengeId();
      this.service.select(id);
      this.variants.select(this.variantsFlag ? id : undefined);
      if (this.preSeedResetFor !== id) {
        this.preSeedResetFor = id;
        // The component is reused between challenges (base to variant): nothing of the last edit flow may leak.
        this.committedInSession.set(false);
        this.publishedPractical.set(false);
        this.publishedRead = false;
        this.publishingRevision.set(false);
        this.exitUrlAfterRevision = null;
        this.savePromptOpen.set(false);
        this.commitMessage.set('');
        this.commitMessageError.set(null);
        this.gitAuthoringError.set(false);
        this.saveMessage.set('');
        this.saveError.set('');
        this.clearPendingSave();
        this.seededFor.set(undefined);
        this.selectedPath.set(null);
        this.openPaths.set([]);
        this.selectedFolder.set('');
        this.creationMode.set(null);
        this.templateKind.set('java');
        this.renameTarget.set(null);
        this.contextTarget.set(undefined);
        this.contextPoint.set(null);
        this.baseline.set([]);
        this.draftFiles.set([]);
        this.seededSource.set('REPOSITORY');
        this.conflictPaths.set([]);
        this.verifyingBaseline.set(false);
        this.verifyFailed.set(false);
        this.watchedBaseline = null;
        this.awaitingBaseline.set(false);
        this.baselineTimedOut.set(false);
        this.previewRequestError.set(null);
        this.previewRequestParams.set(undefined);
        this.saveError.set('');
        this.feedbackAction.set('preview');
        this.previousBaselineId = null;
        this.expectedTemplateCommit.set(undefined);
        this.watchedRefactoringBaseline = null;
        this.awaitingRefactoringBaseline.set(false);
        this.refactoringBaselineDelayed.set(false);
        this.refactoringBaselineSlow.set(false);
        this.announcedRefactoringBaseline = null;
        this.announcedRefactoringPreview = null;
        this.reportedRefactoringPreviewError = undefined;
        this.previousRefactoringBaselineId = null;
        this.expectedRefactoringTemplateCommit.set(undefined);
        this.rerunningRefactoringBaseline.set(false);
        this.savedContent.set(id ? isPracticalContentSaved(id) : false);
        this.resetComponentAdd();
        this.resetCopilot();
      }
      if (
        !this.filesResource.hasValue() ||
        this.filesResource.isLoading() ||
        this.seededFor() === id
      )
        return;
      const files = [...(this.filesResource.value() ?? [])];
      const source = this.service.templateSource();
      // Whatever tells that the repository was not ready when the files were read (the template
      // header, the challenge detail, the create hint or the poller) means the editor was seeded
      // from the snapshot. The header alone is never trusted: a proxy can strip it.
      const seededFromSnapshot = untracked(
        () => source === 'SNAPSHOT' || this.isRepositoryPending(id),
      );
      const localDraft = readAuthoringDraft(this.storage, id);
      let draftFiles = files;
      let conflicts: string[] = [];
      let rebased = false;
      if (localDraft) {
        if (this.matchesServerSnapshot(localDraft.originalPaths, localDraft.originalFiles, files)) {
          draftFiles = [...localDraft.files];
          conflicts = this.reviewableConflicts(localDraft.conflictPaths ?? [], draftFiles, files);
        } else {
          // The server serves different files than the ones the draft was written against: the
          // repository became ready (a snapshot draft), or someone saved the template since (another
          // teacher, or this one in another tab). Re-base the draft, never discard it: a file both
          // changed differently keeps the local edit and is listed as a conflict to review.
          const merged = reconcileBaseline(localDraft.originalFiles, files, localDraft.files);
          draftFiles = merged.files;
          conflicts = merged.conflictingPaths;
          rebased = true;
          this.toast.info(
            this.i18n.t(
              localDraft.originalSource === 'SNAPSHOT'
                ? 'challengeProvisioning.baselineUpdated'
                : 'practicalAuthoringV2.draftRebased',
            ),
          );
        }
      }
      this.seededFor.set(id);
      this.seededSource.set(seededFromSnapshot ? 'SNAPSHOT' : 'REPOSITORY');
      this.conflictPaths.set(conflicts);
      this.baseline.set(files.map(file => ({ ...file })));
      // The refs travel with the files they were served with: both are the editor baseline.
      this.service.adoptBaselineRefs(this.service.templateResourceRefs());
      this.draftFiles.set(draftFiles.map(file => ({ ...file })));
      if (source === 'SNAPSHOT') {
        this.provisioning.observe(id, 'PROVISIONING');
      }
      if (rebased) this.persistDraft();
      const first =
        draftFiles.find(file => file.path === this.language().mainSource) ??
        draftFiles
          .filter(file => !file.path.endsWith('/.gitkeep'))
          .sort((a, b) => a.path.localeCompare(b.path))[0];
      if (first) this.selectFile(first.path);
    });
    effect(() => {
      const files = this.filesResource.hasValue() ? this.filesResource.value() : [];
      const language = this.language();
      const refactoring = this.isRefactoring();
      const token = ++this.savedRefactoringHashToken;
      if (!refactoring || !files || files.length === 0) {
        this.savedRefactoringSourceHash.set(null);
        return;
      }
      void refactoringSourceHash(files, language).then(hash => {
        if (token === this.savedRefactoringHashToken) this.savedRefactoringSourceHash.set(hash);
      });
    });
    effect(() => {
      const id = this.challengeId();
      if (httpStatus(this.service.challenge.error()) !== 404 || this.redirectedChallengeId === id) {
        return;
      }
      this.redirectedChallengeId = id;
      this.toast.info(this.i18n.t('practicalAuthoringV2.setupRequired'));
      const context = this.authoringContext();
      const navigation = Object.keys(context).length
        ? this.runUnguarded(() =>
            this.router.navigate(['/challenges/practical/setup', id], {
              queryParams: { ...context },
            }),
          )
        : this.runUnguarded(() => this.router.navigate(['/challenges/practical/setup', id]));
      void navigation.catch(() => undefined);
    });
    effect(onCleanup => {
      // A new save restarts the deadline; repeated reads of an old run do not.
      this.expectedTemplateCommit();
      if (!this.challengeId() || !this.isBugFixing() || !this.bugFixBaselinePending()) return;
      const timer = setTimeout(() => this.baselineTimedOut.set(true), BUG_FIX_BASELINE_TIMEOUT_MS);
      onCleanup(() => clearTimeout(timer));
    });
    // Read pending validation until it ends or the wait expires.
    effect(onCleanup => {
      if (!this.isBugFixing() || !this.bugFixBaselinePending()) return;
      // Each read brings a new run object, so a run still pending schedules the next read too.
      this.pollBugFixRun(this.service.bugFixBaseline, onCleanup);
    });
    // How the run ended is told once per run and outcome, in a toast, and only when it ends here:
    // a run seen pending, or the one a save or a retry requested. A failed read is always told.
    effect(() => {
      if (!this.isBugFixing()) return;
      const baseline = this.bugFixBaseline();
      if (baseline?.status === 'PENDING') {
        this.watchedBaseline = baseline.baselineId;
        return;
      }
      const loadFailed = this.bugFixBaselineLoadFailed();
      const notice = bugFixBaselineNotice(baseline, loadFailed, this.draftFiles());
      if (!notice || notice.key === this.announcedBaseline) return;
      this.announcedBaseline = notice.key;
      const ended =
        loadFailed || this.awaitingBaseline() || baseline?.baselineId === this.watchedBaseline;
      if (!ended) return;
      this.awaitingBaseline.set(false);
      this.showBugFixNotice(notice);
    });
    effect(onCleanup => {
      const preview = this.refactoringPreview();
      if (!preview?.status || preview.status !== 'PENDING') return;
      this.pollRefactoringRun(this.service.refactoringPreview, onCleanup);
    });
    // A failed read of the refactoring draft preview ends its polling: tell it, and the badge says so too.
    effect(() => {
      const error = this.service.refactoringPreview.error();
      if (!error || error === this.reportedRefactoringPreviewError) return;
      this.reportedRefactoringPreviewError = error;
      untracked(() =>
        this.toast.error(this.i18n.t('practicalAuthoringV2.refactoringBaseline.previewLoadFailed')),
      );
    });
    effect(() => {
      const preview = this.refactoringPreview();
      if (!preview || preview.status === 'PENDING') return;
      if (this.refactoringPreviewStale()) return;
      const notice = refactoringPreviewNotice(preview);
      if (!notice || notice.key === this.announcedRefactoringPreview) return;
      this.announcedRefactoringPreview = notice.key;
      this.showRefactoringNotice(notice);
    });
    effect(onCleanup => {
      // A new save restarts the deadline; repeated reads of an old run do not.
      this.expectedRefactoringTemplateCommit();
      if (!this.challengeId() || !this.isRefactoring() || !this.refactoringBaselinePolling())
        return;
      const delayed = setTimeout(
        () => this.refactoringBaselineDelayed.set(true),
        REFACTORING_BASELINE_DELAY_MS,
      );
      const slow = setTimeout(
        () => this.refactoringBaselineSlow.set(true),
        REFACTORING_BASELINE_TIMEOUT_MS,
      );
      onCleanup(() => {
        clearTimeout(delayed);
        clearTimeout(slow);
      });
    });
    // The save commit is only a bridge until the header reports the same main commit.
    effect(() => {
      const expected = this.expectedRefactoringTemplateCommit();
      if (!this.awaitingRefactoringBaseline() && expected && this.templateMainSha() === expected) {
        this.expectedRefactoringTemplateCommit.set(undefined);
      }
    });
    // Read pending validation until it ends, slower once the backend may still be working.
    effect(onCleanup => {
      if (!this.isRefactoring() || !this.refactoringBaselinePolling()) return;
      this.pollRefactoringRun(
        this.service.refactoringBaseline,
        onCleanup,
        this.refactoringBaselineSlow(),
      );
    });
    // How the run ended is told once per run and outcome, in a toast, and only when it ends here:
    // a run seen pending, or the one a save or a retry requested. A failed read is always told.
    effect(() => {
      if (!this.isRefactoring()) return;
      const baseline = this.refactoringBaseline();
      if (baseline?.status === 'PENDING') {
        this.watchedRefactoringBaseline = baseline.baselineId;
        return;
      }
      const loadFailed = this.refactoringBaselineLoadFailed();
      const notice = refactoringBaselineNotice(
        baseline,
        loadFailed,
        this.refactoringBaselineStale(),
        this.refactoringBaselineForbidden(),
      );
      if (!notice || notice.key === this.announcedRefactoringBaseline) return;
      this.announcedRefactoringBaseline = notice.key;
      const ended =
        loadFailed ||
        this.awaitingRefactoringBaseline() ||
        baseline?.baselineId === this.watchedRefactoringBaseline;
      if (!ended) return;
      this.awaitingRefactoringBaseline.set(false);
      this.refactoringBaselineDelayed.set(false);
      this.refactoringBaselineSlow.set(false);
      this.showRefactoringNotice(notice);
    });
    // An inline challenge (bug hunting, code completion) or an SQL query is authored with its
    // answer key editor, which lives on the setup page, not as loose files.
    effect(() => {
      const id = this.challengeId();
      const challenge = this.service.challenge.hasValue()
        ? this.service.challenge.value()
        : undefined;
      if (
        challenge?.id !== id ||
        !isKeyAuthoredType(challenge.type) ||
        this.redirectedChallengeId === id
      ) {
        return;
      }
      this.redirectedChallengeId = id;
      void this.runUnguarded(() =>
        this.router.navigate(['/challenges/practical/setup', id], {
          replaceUrl: true,
          ...(Object.keys(this.authoringContext()).length
            ? { queryParams: { ...this.authoringContext() } }
            : {}),
        }),
      ).catch(() => undefined);
    });
    // Learns the repository state from the create response, the challenge detail or the
    // template headers. A legacy challenge detail without provisioning fields is READY.
    effect(() => {
      const id = this.challengeId();
      const detail = this.service.challenge.hasValue() ? this.service.challenge.value() : undefined;
      const hint = this.service.provisioningHint();
      if (detail?.id === id && detail.type === ChallengeType.SqlQuery) return;
      untracked(() => {
        if (detail?.id === id) {
          this.provisioning.observe(
            id,
            detail.provisioningStatus ?? 'READY',
            detail.provisioningErrorCode,
          );
        } else if (detail?.id !== id && hint?.challengeId === id) {
          this.provisioning.observe(id, hint.status, hint.errorCode);
        }
        // The files can be read before this state is known (both reads run in parallel): a
        // repository that turns out not to be ready makes what was seeded a snapshot too.
        const provisioningStatus = this.provisioning.status();
        if (
          this.seededFor() === id &&
          provisioningStatus !== null &&
          provisioningStatus !== 'READY' &&
          this.seededSource() !== 'SNAPSHOT'
        ) {
          this.seededSource.set('SNAPSHOT');
          // The origin travels with the stored draft: it is what lets a reload after the
          // repository is ready re-base the edits instead of discarding them as outdated.
          this.persistDraft();
        }
      });
    });
    // Once the repository is ready, compare its real content with the snapshot the editor
    // was seeded from. The backend baseline_matches flag is only a hint.
    effect(() => {
      const ready = this.provisioning.status() === 'READY';
      const fromSnapshot = this.seededSource() === 'SNAPSHOT';
      untracked(() => {
        if (ready && fromSnapshot && this.seededFor() === this.challengeId()) this.verifyBaseline();
      });
    });
    effect(() => {
      const status = this.provisioning.status();
      untracked(() => {
        if (status !== 'READY') {
          this.announceReady = true;
        } else if (this.announceReady && this.seededSource() !== 'SNAPSHOT') {
          this.announceReady = false;
          this.saveMessage.set(() => this.i18n.t('challengeProvisioning.ready'));
        }
      });
    });
    // The banners live region sits inside the content tab, which is hidden while another tab is
    // open. A failure that arrives then is announced through the page's own status instead.
    effect(() => {
      const status = this.provisioning.status();
      untracked(() => {
        const previous = this.previousProvisioningStatus;
        this.previousProvisioningStatus = status;
        if (
          status === 'FAILED' &&
          previous !== undefined &&
          previous !== 'FAILED' &&
          this.activeTab() !== 'content'
        ) {
          const errorCode = this.provisioning.errorCode();
          const key =
            errorCode === 'not-found'
              ? 'challengeProvisioning.notFound'
              : errorCode === 'access-denied'
                ? 'challengeProvisioning.accessDenied'
                : 'challengeProvisioning.failedAnnouncement';
          this.saveMessage.set(() => this.i18n.t(key));
        }
      });
    });
    effect(() => {
      const operation = this.practicalAuthoringPoller.operation();
      // The proof signals settle to null after the snapshot is verified: reading them
      // here would rerun this effect with the same READY operation and restart the proof.
      if (operation) untracked(() => this.applyCopilotOperation(operation));
    });
    effect(() => {
      const proof = this.copilotSnapshotProof();
      if (!proof) return;
      const resource = this.practicalAuthoring.snapshot;
      const failure = resource.error();
      if (failure) {
        if (resource.isLoading()) return;
        untracked(() => this.failCopilotSnapshot('snapshotUnavailable'));
        return;
      }
      if (!resource.hasValue()) return;
      // A reload keeps the previous value: only the settled answer may prove this operation.
      if (resource.isLoading()) return;
      const snapshot = resource.value();
      if (
        snapshot?.challengeId !== proof.challengeId ||
        snapshot.operationId !== proof.operationId
      ) {
        untracked(() => this.failCopilotSnapshot('snapshotMismatch'));
        return;
      }
      const verified = this.copilotSnapshotVerified();
      if (verified && this.snapshotVerifies(verified, proof)) {
        untracked(() => this.settleCopilotSnapshot());
        return;
      }
      const key = `${proof.operationId}:${proof.baseRevision}:${proof.snapshotSha256}:${
        proof.frozenFiles?.length ?? 'server'
      }`;
      if (this.copilotSnapshotRequestKey === key) return;
      this.copilotSnapshotRequestKey = key;
      const requestId = ++this.copilotSnapshotRequestId;
      void verifyAuthoringSnapshot(snapshot, {
        challengeId: proof.challengeId,
        operationId: proof.operationId,
        baseRevision: proof.baseRevision,
        snapshotSha256: proof.snapshotSha256,
        frozenFiles: proof.frozenFiles,
      })
        .then(result => {
          if (
            this.destroyRef.destroyed ||
            this.copilotSnapshotProof() !== proof ||
            this.copilotSnapshotRequestId !== requestId
          ) {
            return;
          }
          if (!result.ok) {
            this.failCopilotSnapshot('snapshotMismatch');
            return;
          }
          this.copilotSnapshotVerified.set({
            challengeId: proof.challengeId,
            operationId: proof.operationId,
            baseRevision: proof.baseRevision,
            snapshotSha256: proof.snapshotSha256,
            files: result.files,
          });
          this.settleCopilotSnapshot();
        })
        .catch(() => {
          if (
            this.destroyRef.destroyed ||
            this.copilotSnapshotProof() !== proof ||
            this.copilotSnapshotRequestId !== requestId
          ) {
            return;
          }
          this.failCopilotSnapshot('snapshotMismatch');
        });
    });
    effect(() => {
      const resource = this.practicalAuthoring.proposal;
      const consulting = this.copilotConsulting();
      const phase = this.copilotPhase();
      if (consulting && phase === 'uncertain') {
        // Angular keeps the previous value and error while a reload is in flight: only the
        // settled response of this consult may answer it, never the cached PENDING_REVIEW.
        if (resource.isLoading() || resource.error() || !resource.hasValue()) return;
        const proposal = resource.value();
        if (proposal && this.isCurrentConsultation(proposal)) this.applyConsultedProposal(proposal);
        return;
      }
      if (resource.error() || !resource.hasValue()) return;
      const proposal = resource.value();
      if (proposal?.challengeId !== this.challengeId()) return;
      if (phase !== 'active') return;
      if (proposal.status === 'PENDING_REVIEW') {
        if (this.requireSnapshotProof(proposal)) return;
        this.showCopilotProposal(proposal);
        return;
      }
      if (proposal.status === 'ACCEPTED') {
        this.copilotProposal.set(proposal);
        this.copilotConfirmed.set(false);
        this.copilotPhase.set('uncertain');
        this.copilotStatus.set(
          this.i18n.t('practicalAuthoringCopilot.uncertain.consultedAcceptedReadOnly'),
        );
        return;
      }
      if (proposal.status === 'REJECTED') {
        this.copilotPhase.set('rejected');
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.rejected'));
        this.clearCopilotTracking(proposal.challengeId, this.auth.currentUser()?.id ?? null);
        return;
      }
      if (proposal.status === 'STALE') {
        this.copilotPhase.set('stale');
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.stale'));
        this.clearCopilotTracking(proposal.challengeId, this.auth.currentUser()?.id ?? null);
        return;
      }
      this.copilotPhase.set('expired');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
      this.clearCopilotTracking(proposal.challengeId, this.auth.currentUser()?.id ?? null);
    });
    effect(() => {
      const resource = this.practicalAuthoring.proposal;
      const failure = resource.error();
      if (!failure) return;
      // While the consult reload is in flight the resource still exposes the previous error.
      if (resource.isLoading()) return;
      const error = toPracticalAuthoringError(failure, 'GET practical authoring proposal');
      if (this.copilotConsulting() && this.copilotPhase() === 'uncertain') {
        this.copilotConsulting.set(false);
        if (error.code === 'authoring_proposal_expired' || error.status === 410) {
          this.copilotPhase.set('expired');
          this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
          this.copilotProposal.set(null);
          this.copilotDecisionContext = null;
          this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
          return;
        }
        if (error.code === 'stale_authoring_proposal') {
          this.copilotPhase.set('stale');
          this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.stale'));
          this.copilotProposal.set(null);
          this.copilotDecisionContext = null;
          this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
          return;
        }
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.uncertain.consultFailed'));
        return;
      }
      if (this.copilotPhase() !== 'active') return;
      if (error.code === 'authoring_proposal_expired' || error.status === 410) {
        this.copilotPhase.set('expired');
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
        this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
        return;
      }
      if (error.code === 'stale_authoring_proposal') {
        this.copilotPhase.set('stale');
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.stale'));
        this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
        return;
      }
      if (error.status === 403 || error.status === 404) {
        this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
      }
      this.copilotPhase.set('failed');
      this.copilotError.set(this.copilotErrorKey(error));
    });
    effect(() => {
      const error = this.practicalAuthoringPoller.lastError();
      if (!error) return;
      if (error.status === 410) {
        this.copilotPhase.set('expired');
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
        this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
        return;
      }
      if (error.status === 403 || error.status === 404) {
        this.copilotPhase.set('failed');
        this.copilotError.set(this.copilotErrorKey(error));
        this.clearCopilotTracking(this.challengeId(), this.auth.currentUser()?.id ?? null);
        return;
      }
      if (this.copilotPhase() === 'active') {
        this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.pollingRetry'));
      }
    });
    effect(() => {
      if (!this.copilotMetadataRefreshing()) return;
      if (this.service.challenge.isLoading()) return;
      untracked(() => this.copilotMetadataRefreshing.set(false));
    });
    // The provisioning update that turns the repository READY also persists the revision, but the
    // challenge detail read before that transition keeps answering no revision. Refresh it once
    // for that challenge so the copilot can use the saved revision without an edit or a save. A
    // refresh that still answers no revision leaves the gate closed; it is never retried.
    effect(() => {
      const id = this.challengeId();
      const status = this.provisioning.status();
      if (!id) return;
      if (status !== 'READY') {
        this.copilotRevisionRefreshChallenge = id;
        return;
      }
      if (this.copilotRevisionRefreshChallenge !== id) return;
      if (this.copilotMetadataRefreshing()) return;
      const challenge = this.service.challenge;
      if (challenge.isLoading() || !challenge.hasValue()) return;
      const detail = challenge.value();
      if (detail?.id !== id) return;
      this.copilotRevisionRefreshChallenge = undefined;
      if (detail.versionCommitSha) return;
      untracked(() => {
        this.copilotMetadataRefreshing.set(true);
        this.service.challenge.reload();
      });
    });
    effect(() => {
      const userId = this.auth.currentUser()?.id ?? null;
      if (this.copilotUserId === userId) return;
      this.copilotUserId = userId;
      untracked(() => this.resetCopilot());
    });
    // A one-use command belongs to one organization, challenge and person: any change starts
    // the drawer clean instead of leaving the previous authorization or device label behind.
    effect(() => {
      const context = this.cloneContextKey();
      if (this.cloneContext === context) return;
      this.cloneContext = context;
      untracked(() => {
        this.closeCloneDrawer();
        this.lastCloneDeviceLabel = '';
        this.lastCloneRequestPayload = null;
        this.cloneGroupQuery.set('');
        this.cloneGroupPage.set(0);
        this.cloneGroupCreating.set(false);
      });
    });
    effect(() => {
      if (!this.copilotOpen()) this.copilotPreviewPath.set(null);
    });
    // Authoritative discovery: entering or reloading the challenge shows the
    // current pending proposal even when this browser kept no tracking. The gate
    // stays closed while it resolves, so no generation can race the discovery.
    effect(() => {
      const challengeId = this.challengeId();
      const userId = this.auth.currentUser()?.id ?? null;
      if (!challengeId || this.copilotRecoveryStarted) return;
      if (!this.permissions.can('authorChallenges')) return;
      this.copilotRecoveryStarted = true;
      this.copilotRecoveryStep.set('discovery');
      this.copilotRecoveryPending.set(true);
      this.copilotRecoveryFailed.set(false);
      this.copilotDiscoveryTarget.set({ challengeId, attempt: this.copilotAttempt, userId });
      this.practicalAuthoring.selectPendingProposal(challengeId);
    });
    effect(() => {
      const target = this.copilotDiscoveryTarget();
      if (!target || this.copilotRecoveryStep() !== 'discovery') return;
      if (!this.isCopilotContextCurrent(target.challengeId, target.attempt, target.userId)) return;
      const resource = this.practicalAuthoring.pendingProposal;
      if (resource.isLoading()) return;
      const failure = resource.error();
      if (failure) {
        const error = toPracticalAuthoringError(
          failure,
          'GET practical authoring pending proposal',
        );
        // A deployment without the discovery route answers 404 and an unknown
        // challenge answers the same: fall back to this browser's tracking.
        if (error.status === 404) {
          this.beginTrackedOperationRecovery(target);
          return;
        }
        // No access or no challenge to recover: settle the check instead of
        // keeping the gate closed forever.
        if (error.status === 403 || error.status === 410) {
          this.finishCopilotRecovery();
          this.clearCopilotTracking(target.challengeId, target.userId);
          return;
        }
        // Transient: keep the gate closed until the retry answers. The panel
        // offers the retry action, so no generation can slip in between.
        this.copilotRecoveryFailed.set(true);
        this.copilotRecoveryPending.set(true);
        this.copilotOpen.set(true);
        return;
      }
      if (!resource.hasValue()) return;
      const proposal = resource.value();
      if (!proposal) {
        this.beginTrackedOperationRecovery(target);
        return;
      }
      if (proposal.challengeId !== target.challengeId) return;
      // The central comparison needs the seeded draft as its saved side.
      if (this.seededFor() !== target.challengeId) return;
      this.finishCopilotRecovery();
      this.presentRecoveredProposal(proposal, target.userId);
    });
    effect(() => {
      const target = this.copilotRecoveryTarget();
      if (!target || this.copilotRecoveryStep() !== 'operation') return;
      if (!this.isCopilotContextCurrent(target.challengeId, target.attempt, target.userId)) return;
      const resource = this.practicalAuthoring.operation;
      if (resource.isLoading()) return;
      const failure = resource.error();
      if (failure) {
        const error = toPracticalAuthoringError(failure, 'GET practical authoring operation');
        if (error.status === 403 || error.status === 404 || error.status === 410) {
          this.finishCopilotRecovery();
          this.clearCopilotTracking(target.challengeId, target.userId);
          return;
        }
        // Transient: keep the id and keep generation blocked until the retry
        // answers. The panel offers the retry action.
        this.copilotRecoveryFailed.set(true);
        this.copilotRecoveryPending.set(true);
        this.copilotOpen.set(true);
        return;
      }
      if (!resource.hasValue()) return;
      const operation = resource.value();
      if (
        operation?.challengeId !== target.challengeId ||
        operation?.operationId !== target.operationId
      ) {
        return;
      }
      this.finishCopilotRecovery();
      if (isPracticalAuthoringOperationActive(operation.status)) {
        this.copilotOpen.set(true);
        this.observeCopilotOperation(operation);
        return;
      }
      if (operation.status === 'READY' && operation.proposalId) {
        this.copilotOpen.set(true);
        this.applyCopilotOperation(operation);
        return;
      }
      this.clearCopilotTracking(target.challengeId, target.userId);
      this.applyCopilotOperation(operation);
    });
  }

  /** Reads the tracked operation only when discovery found no pending proposal. */
  private beginTrackedOperationRecovery(target: {
    readonly challengeId: string;
    readonly attempt: number;
    readonly userId: string | null;
  }): void {
    this.practicalAuthoring.clearPendingProposal();
    const tracking = readPracticalAuthoringTracking(
      this.storage,
      target.userId,
      target.challengeId,
    );
    if (!tracking) {
      this.finishCopilotRecovery();
      return;
    }
    this.copilotRecoveryStep.set('operation');
    this.copilotRecoveryTarget.set({
      challengeId: target.challengeId,
      operationId: tracking.operationId,
      attempt: target.attempt,
      userId: target.userId,
    });
    this.copilotRecoveryPending.set(true);
    this.practicalAuthoring.selectOperation(target.challengeId, tracking.operationId);
  }

  /**
   * Binds the snapshot read to one operation. The proof includes the exact
   * draft this browser froze only for its own generation; recovery has no local
   * copy and still binds the server snapshot to the proposal identity.
   * @param proof expected operation, challenge, revision and snapshot hash
   * @param candidate proposal waiting for the proof, when it is already known
   */
  private startCopilotSnapshotProof(
    proof: CopilotSnapshotProof,
    candidate: PracticalAuthoringProposal | null = null,
  ): void {
    const current = this.copilotSnapshotProof();
    if (
      current?.challengeId === proof.challengeId &&
      current.operationId === proof.operationId &&
      current.baseRevision === proof.baseRevision &&
      current.snapshotSha256 === proof.snapshotSha256 &&
      current.frozenFiles === proof.frozenFiles
    ) {
      if (candidate && !this.copilotSnapshotCandidate()) {
        this.copilotSnapshotCandidate.set(candidate);
      }
      return;
    }
    this.copilotSnapshotProof.set(proof);
    this.copilotSnapshotVerified.set(null);
    this.copilotSnapshotCandidate.set(candidate);
    this.copilotSnapshotRequestKey = null;
    this.copilotSnapshotRequestId += 1;
    this.practicalAuthoring.selectSnapshot(proof.challengeId, proof.operationId);
  }

  /**
   * Requires the proven snapshot before a proposal becomes reviewable. A
   * proposal without a proof starts one from its own generation identity and
   * never becomes ready until the server files and hashes match.
   * @param proposal pending proposal about to be shown
   * @returns true, because every pending proposal waits for its snapshot proof
   */
  private requireSnapshotProof(proposal: PracticalAuthoringProposal): boolean {
    let proof = this.copilotSnapshotProof();
    if (!proof) {
      this.startCopilotSnapshotProof(
        {
          challengeId: proposal.challengeId,
          operationId: proposal.operationId,
          baseRevision: proposal.baseRevision,
          snapshotSha256: proposal.snapshotSha256,
        },
        proposal,
      );
      proof = this.copilotSnapshotProof();
    }
    if (!proof) {
      this.failCopilotSnapshot('snapshotMismatch');
      return true;
    }
    if (!this.snapshotMatchesProposal(proof, proposal)) {
      this.failCopilotSnapshot('snapshotMismatch');
      return true;
    }
    this.copilotSnapshotCandidate.set(proposal);
    const verified = this.copilotSnapshotVerified();
    if (verified && this.snapshotVerifies(verified, proof)) this.settleCopilotSnapshot();
    return true;
  }

  /** Shows a pending proposal once its generation base is proven. */
  private showCopilotProposal(proposal: PracticalAuthoringProposal): void {
    this.copilotProposal.set(proposal);
    this.copilotPhase.set('ready');
    this.copilotStatus.set('');
    this.copilotError.set('');
  }

  /** Applies a verified snapshot to the candidate proposal and enables review. */
  private settleCopilotSnapshot(): void {
    const proof = this.copilotSnapshotProof();
    const verified = this.copilotSnapshotVerified();
    const candidate = this.copilotSnapshotCandidate();
    if (!proof || !verified || !this.snapshotVerifies(verified, proof)) return;
    this.copilotGenerationBaseFiles = verified.files.map(file => ({
      path: file.path,
      content: file.content,
    }));
    if (!candidate) return;
    if (
      !this.snapshotMatchesProposal(proof, candidate) ||
      candidate.baseRevision !== verified.baseRevision ||
      candidate.snapshotSha256 !== verified.snapshotSha256
    ) {
      this.failCopilotSnapshot('snapshotMismatch');
      return;
    }
    this.finishCopilotRecovery();
    this.showCopilotProposal(candidate);
    this.copilotSnapshotProof.set(null);
    this.copilotSnapshotVerified.set(null);
    this.copilotSnapshotCandidate.set(null);
    this.copilotSnapshotRequestKey = null;
    this.copilotSnapshotRequestId += 1;
    this.practicalAuthoring.clearSnapshot();
  }

  /** @returns whether the server proof still matches the waited operation identity. */
  private snapshotVerifies(
    verified: CopilotVerifiedSnapshot,
    proof: CopilotSnapshotProof,
  ): boolean {
    return (
      verified.challengeId === proof.challengeId &&
      verified.operationId === proof.operationId &&
      verified.baseRevision === proof.baseRevision &&
      verified.snapshotSha256 === proof.snapshotSha256
    );
  }

  /** @returns whether the proposal carries the exact generation identity being proven. */
  private snapshotMatchesProposal(
    proof: CopilotSnapshotProof,
    proposal: PracticalAuthoringProposal,
  ): boolean {
    return (
      proposal.challengeId === proof.challengeId &&
      proposal.operationId === proof.operationId &&
      proposal.baseRevision === proof.baseRevision &&
      proposal.snapshotSha256 === proof.snapshotSha256
    );
  }

  /** Forgets every proof and the frozen generation base. */
  private clearCopilotSnapshotState(): void {
    this.copilotSnapshotProof.set(null);
    this.copilotSnapshotVerified.set(null);
    this.copilotSnapshotCandidate.set(null);
    this.copilotSnapshotRequestKey = null;
    this.copilotSnapshotRequestId += 1;
    this.copilotGenerationBaseFiles = null;
    this.copilotGenerationOperationId = null;
    this.practicalAuthoring.clearSnapshot();
  }

  /**
   * Blocks review when the backend cannot prove the generation base. The local
   * draft is never overwritten, and the tracked operation plus pending proposal
   * stay available to the retry recovery instead of starting a new generation.
   * @param reason translated failure key under the copilot failure namespace
   */
  private failCopilotSnapshot(reason: 'snapshotUnavailable' | 'snapshotMismatch'): void {
    if (!this.copilotSnapshotProof()) return;
    // Keep the operation and pending proposal tracked: the existing recovery retry
    // re-reads this same snapshot instead of starting another generation.
    this.copilotSnapshotVerified.set(null);
    this.copilotSnapshotRequestKey = null;
    this.copilotSnapshotRequestId += 1;
    this.copilotRecoveryStep.set('snapshot');
    this.copilotRecoveryPending.set(true);
    this.copilotRecoveryFailed.set(true);
    this.copilotProposal.set(null);
    this.copilotPreviewPath.set(null);
    this.copilotStatus.set('');
    this.copilotConfirmed.set(false);
    this.copilotConsulting.set(false);
    this.copilotPhase.set('failed');
    this.copilotError.set(this.i18n.t(`practicalAuthoringCopilot.failure.${reason}`));
    this.copilotDecisionContext = null;
  }

  /**
   * Recovers the pending proposal found without a local id. It reads the frozen
   * server snapshot before showing it, so the diff and the later merge use the
   * exact generation base, and the local tracking of an older attempt is forgotten.
   * @param proposal discovered pending proposal
   * @param userId user that owns the recovered session
   */
  private presentRecoveredProposal(
    proposal: PracticalAuthoringProposal,
    userId: string | null,
  ): void {
    if (proposal.challengeId !== this.challengeId()) return;
    this.clearCopilotTracking(proposal.challengeId, userId);
    if (proposal.status !== 'PENDING_REVIEW') return;
    this.practicalAuthoringPoller.stop();
    this.practicalAuthoring.clearProposal();
    this.clearCopilotSnapshotState();
    this.copilotAttempt += 1;
    this.copilotConfirmed.set(false);
    this.copilotConsulting.set(false);
    this.copilotError.set('');
    this.copilotStatus.set('');
    this.copilotDecisionContext = null;
    this.startCopilotSnapshotProof(
      {
        challengeId: proposal.challengeId,
        operationId: proposal.operationId,
        baseRevision: proposal.baseRevision,
        snapshotSha256: proposal.snapshotSha256,
      },
      proposal,
    );
    const verified = this.copilotSnapshotVerified();
    if (verified && this.copilotSnapshotProof()) this.settleCopilotSnapshot();
    this.copilotPreviewPath.set(null);
    this.copilotPhase.set('active');
    this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.loadingProposal'));
    this.copilotOpen.set(true);
  }

  /** Stops the recovery reads once they resolved or their context is gone. */
  private finishCopilotRecovery(): void {
    this.copilotDiscoveryTarget.set(null);
    this.copilotRecoveryTarget.set(null);
    this.copilotRecoveryStep.set(null);
    this.copilotRecoveryPending.set(false);
    this.copilotRecoveryFailed.set(false);
    this.practicalAuthoring.clearPendingProposal();
    this.practicalAuthoring.clearOperation();
  }

  /** Cancels an unresolved recovery before an explicit generation starts. */
  private cancelCopilotRecovery(): void {
    if (!this.copilotRecoveryStep()) return;
    this.finishCopilotRecovery();
  }

  /**
   * Retries the recovery read that failed transiently. The gate stays closed
   * until it resolves, so no generation can be started in between.
   */
  retryCopilotRecovery(): void {
    const step = this.copilotRecoveryStep();
    this.copilotRecoveryFailed.set(false);
    this.copilotRecoveryPending.set(true);
    if (step === 'snapshot') {
      const proof = this.copilotSnapshotProof();
      if (!proof) {
        this.finishCopilotRecovery();
        this.copilotPhase.set('failed');
        this.copilotError.set(this.i18n.t('practicalAuthoringCopilot.failure.snapshotUnavailable'));
        return;
      }
      this.copilotPhase.set('active');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.loadingProposal'));
      this.copilotError.set('');
      this.copilotSnapshotVerified.set(null);
      this.copilotSnapshotRequestKey = null;
      this.practicalAuthoring.selectSnapshot(proof.challengeId, proof.operationId);
      this.practicalAuthoring.reloadSnapshot();
      return;
    }
    if (step === 'discovery') {
      const target = this.copilotDiscoveryTarget();
      if (!target) return;
      this.practicalAuthoring.selectPendingProposal(target.challengeId);
      this.practicalAuthoring.reloadPendingProposal();
      return;
    }
    const target = this.copilotRecoveryTarget();
    if (!target) return;
    this.practicalAuthoring.selectOperation(target.challengeId, target.operationId);
    this.practicalAuthoring.reloadOperation();
  }

  /**
   * Remembers the operation started by this user on this challenge.
   * @param operation operation returned by the create call
   */
  private trackCopilotOperation(operation: PracticalAuthoringOperation): void {
    writePracticalAuthoringTracking(
      this.storage,
      this.auth.currentUser()?.id ?? null,
      operation.challengeId,
      operation.operationId,
    );
  }

  /**
   * Forgets the tracked operation once it is decided or terminal.
   * @param challengeId challenge of the operation
   * @param userId user that owns it
   */
  private clearCopilotTracking(challengeId: string, userId: string | null): void {
    clearPracticalAuthoringTracking(this.storage, userId, challengeId);
  }

  /** Whether the challenge repository was reported as not ready by any source but the header. */
  private isRepositoryPending(id: string): boolean {
    const detail = this.service.challenge.hasValue() ? this.service.challenge.value() : undefined;
    const hint = this.service.provisioningHint();
    const reported =
      detail?.id === id
        ? (detail.provisioningStatus ?? 'READY')
        : hint?.challengeId === id
          ? hint.status
          : undefined;
    if (reported !== undefined) return reported !== 'READY';
    const status = this.provisioning.status();
    return status !== null && status !== 'READY';
  }

  /**
   * Reads the repository content once it is ready and re-bases the working copy on it,
   * keeping the professor edits. Paths changed on both sides are kept as the draft and listed
   * for review.
   */
  verifyBaseline(): void {
    const id = this.challengeId();
    if (this.verifyingBaseline()) return;
    this.verifyingBaseline.set(true);
    this.verifyFailed.set(false);
    this.service
      .readTemplateBaseline(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: read => {
          if (id !== this.challengeId()) return;
          this.applyRepositoryBaseline(read);
        },
        error: () => {
          this.verifyingBaseline.set(false);
          this.verifyFailed.set(true);
        },
      });
  }
  private applyRepositoryBaseline(read: TemplateBaselineRead): void {
    const result = this.incorporateBaseline(read);
    this.conflictPaths.set(result.conflictingPaths);
    this.seededSource.set('REPOSITORY');
    this.verifyingBaseline.set(false);
    this.announceReady = false;
    this.saveMessage.set(() =>
      this.i18n.t(
        result.baselineChanged
          ? 'challengeProvisioning.baselineUpdated'
          : 'challengeProvisioning.ready',
      ),
    );
    this.persistDraft();
  }
  /** Accepts the local version of every conflicting path. */
  keepConflictingChanges(): void {
    this.conflictPaths.set([]);
    // The resolution must survive a reload: the draft keeps the kept content, so the
    // stored conflict list has to be cleared with it.
    this.persistDraft();
  }
  /**
   * Replaces every conflicting path with the repository version, once the teacher confirmed it:
   * the local edits of those files are lost.
   */
  useRepositoryVersions(): void {
    this.useRepositoryConfirmOpen.set(false);
    const conflicts = new Set(this.conflictPaths());
    const repository = new Map(this.baseline().map(file => [file.path, file.content]));
    const kept = this.draftFiles().filter(file => !conflicts.has(file.path));
    const restored = [...conflicts]
      .filter(path => repository.has(path))
      .map(path => ({ path, content: repository.get(path) ?? '' }));
    const files = [...kept, ...restored];
    const paths = new Set(files.map(file => file.path));
    this.draftFiles.set(files);
    this.openPaths.update(open => open.filter(path => paths.has(path)));
    const selected = this.selectedPath();
    if (selected && !paths.has(selected)) this.selectedPath.set(this.openPaths()[0] ?? null);
    this.conflictPaths.set([]);
    this.persistDraft();
  }

  /** Opens the existing editor on the refactoring policy file, so the thresholds are edited in one place. */
  openRefactoringPolicy(): void {
    this.selectTab('content');
    this.selectFile(REFACTORING_POLICY_PATH);
  }

  selectTab(id: string): void {
    if (id === 'content' || (id === 'rubric' && this.evaluationEditable())) {
      this.activeTab.set(id);
    } else if (id === 'preview' && this.previewTabEnabled()) {
      this.activeTab.set(id);
    } else if (id === 'execution' && this.executionTabVisible()) {
      this.activeTab.set(id);
    } else if (id === 'variants' && this.variantsTabVisible()) {
      this.activeTab.set(id);
    }
    if (id === 'rubric') this.rubricVisited.set(true);
    this.shownTab.set(this.activeTab());
  }

  /** Opens the local clone drawer from a clean state: a one-use command is never reused. */
  openCloneDrawer(): void {
    if (!this.canOpenCloneDrawer()) return;
    this.cloneAuthorization.set(null);
    this.cloneError.set(null);
    this.cloneGroupQuery.set('');
    this.cloneGroupPage.set(0);
    this.cloneGroupCreatedId.set(null);
    this.cloneGroupCreateError.set(null);
    this.cloneGroupCreating.set(false);
    this.cloneDrawerOpen.set(true);
  }

  /** Closes the drawer and invalidates any answer still in flight. */
  closeCloneDrawer(): void {
    this.cloneRequest++;
    this.cloneGroupRequest++;
    this.cloneDrawerOpen.set(false);
    this.cloneAuthorization.set(null);
    this.cloneError.set(null);
    this.cloneLoading.set(false);
    this.cloneGroupCreatedId.set(null);
    this.cloneGroupCreateError.set(null);
    this.cloneGroupCreating.set(false);
    this.cloneGroupQuery.set('');
    this.cloneGroupPage.set(0);
  }

  /** An explicit group choice or a cancelled create form lifts the failure block. */
  clearCloneGroupError(): void {
    this.cloneGroupCreateError.set(null);
  }

  /** Server search of the clone drawer groups; a new query starts again at page 0. */
  changeCloneGroupQuery(query: string): void {
    this.cloneGroupQuery.set(query);
    this.cloneGroupPage.set(0);
  }

  changeCloneGroupPage(page: number): void {
    this.cloneGroupPage.set(page);
  }

  retryCloneGroups(): void {
    this.cloneGroups.reload();
  }

  /**
   * Creates the group explicitly from the drawer and selects the returned id. It never issues a
   * bootstrap: the generate action stays a separate, explicit submit.
   */
  createCloneGroup(name: string): void {
    if (!this.cloneCanWrite() || this.cloneGroupCreating()) return;
    const trimmed = name.trim();
    if (!trimmed || trimmed.length > 80) return;
    this.cloneGroupCreating.set(true);
    this.cloneGroupCreateError.set(null);
    const requestId = ++this.cloneGroupRequest;
    const context = this.cloneContextKey();
    this.gitCredentials
      .createGroup(trimmed)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          if (requestId !== this.cloneGroupRequest || context !== this.cloneContextKey()) return;
          this.cloneGroupCreating.set(false);
          this.cloneGroupQuery.set('');
          this.cloneGroupPage.set(0);
          this.cloneGroupCreatedId.set(response.data.groupId);
          this.cloneGroups.reload();
        },
        error: (failure: unknown) => {
          if (requestId !== this.cloneGroupRequest || context !== this.cloneContextKey()) return;
          this.cloneGroupCreating.set(false);
          this.cloneGroupCreateError.set(
            userErrorMessage(
              failure,
              this.i18n,
              this.i18n.t('profile.gitCredentials.feedback.error'),
            ),
          );
        },
      });
  }

  /**
   * Asks the server for one authorization. Repeated submits while the request is in flight are
   * ignored, so a single submit produces a single POST.
   * @param request device label, group, access mode and expiration chosen in the drawer
   */
  generateCloneCommand(request: TeacherGitAuthorizationRequest | string): void {
    if (this.cloneBusy() || !this.cloneReady() || !this.cloneCanWrite()) return;
    if (this.cloneGroupCreating() || this.cloneGroupCreateError()) return;
    const payload: TeacherGitAuthorizationRequest =
      typeof request === 'string' ? { deviceLabel: request } : request;
    const label = payload.deviceLabel.trim();
    if (!label || label.length > TEACHER_GIT_DEVICE_LABEL_MAX_LENGTH) return;
    const challengeId = this.challengeId();
    if (!challengeId) return;
    this.lastCloneDeviceLabel = label;
    this.lastCloneRequestPayload = { ...payload, deviceLabel: label };
    this.cloneError.set(null);
    this.cloneLoading.set(true);
    this.clonePostPending.set(true);
    const requestId = ++this.cloneRequest;
    this.teacherGitAuthorizations
      .create(challengeId, this.lastCloneRequestPayload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: authorization => {
          this.clonePostPending.set(false);
          if (requestId !== this.cloneRequest) return;
          this.cloneLoading.set(false);
          this.cloneAuthorization.set(authorization);
        },
        error: (failure: unknown) => {
          this.clonePostPending.set(false);
          if (requestId !== this.cloneRequest) return;
          this.cloneLoading.set(false);
          this.cloneError.set(
            userErrorMessage(failure, this.i18n, this.i18n.t('gitLocalClone.errorBody')),
          );
        },
      });
  }

  /** Repeats the last generation with the same selection after a failure. */
  retryCloneCommand(): void {
    if (this.cloneBusy() || !this.lastCloneRequestPayload) return;
    this.generateCloneCommand(this.lastCloneRequestPayload);
  }

  /** Replaces an expired authorization with a fresh one for the same selection. */
  regenerateCloneCommand(): void {
    if (this.cloneBusy() || !this.cloneReady() || !this.cloneCanWrite()) return;
    if (!this.lastCloneRequestPayload) return;
    this.cloneAuthorization.set(null);
    this.cloneError.set(null);
    this.generateCloneCommand(this.lastCloneRequestPayload);
  }

  /**
   * Leaves the editor: a clean page goes straight to the context's destination; unsaved files or
   * rubric changes ask first, and nothing is discarded until the confirmation is accepted.
   */
  cancelHeader(): void {
    if (this.headerSaving()) return;
    if (this.exitBlocked()) {
      // Held by the pending prompt: the button explains why instead of leaving.
      this.exitHelpOpen.set(true);
      return;
    }
    if (!this.headerDirty()) {
      this.leaveToBackTarget();
      return;
    }
    const files = this.isDirty();
    const rubric = this.rubricDirty();
    this.discardTarget.set(
      files && rubric ? 'both' : rubric ? 'rubric' : files ? 'files' : 'budget',
    );
  }

  /**
   * Sends the teacher straight to the single plan prompt and reveals it: opens the rubric tab when
   * it is not mounted yet, then focuses the prompt row and its panel.
   */
  goToPromptApproval(): void {
    this.exitHelpOpen.set(false);
    if (!this.evaluationEditable()) return;
    this.selectTab('rubric');
    afterNextRender(() => this.rubricTab()?.focusPromptReview(), { injector: this.injector });
  }

  /** Discards what the confirmation named and then leaves through the contextual destination. */
  confirmDiscard(): void {
    const target = this.discardTarget();
    if (!target || this.headerSaving()) return;
    this.discardTarget.set(null);
    if (target === 'rubric' || target === 'both') this.rubricTab()?.discardChanges();
    if (target === 'files' || target === 'both') this.cancelChanges();
    // An unsaved turn budget is dropped with whatever else the confirmation named.
    this.autoGradingPage()?.cancelBudgetChange();
    this.leaveToBackTarget();
  }

  /** Keeps every unsaved change; focus goes back to the exit button. */
  cancelDiscard(): void {
    this.discardTarget.set(null);
  }

  /** Closes the post-commit dialog and stays in the editor, exactly as it was. */
  keepEditing(): void {
    this.postCommitOpen.set(false);
  }

  /**
   * Leaves through the same destination as «Volver a «Contenido»», after a landed commit. A pending
   * prompt keeps holding the exit, as it does everywhere else.
   */
  leaveAfterCommit(): void {
    this.postCommitOpen.set(false);
    // The same exit as the header button: a turn budget left unsaved still asks before leaving.
    this.cancelHeader();
  }

  /**
   * Leaves with the same destination and history state the header back link used, without the
   * leave guard asking again after the page already confirmed the departure.
   */
  private leaveToBackTarget(): void {
    if (this.startRevisionExit(null)) return;
    this.navigateToBackTarget();
  }

  /**
   * Opens the publication of the new revision before an exit, once per edit flow.
   * @param url the address a guarded navigation was heading to, or null for the exit button
   * @returns true when the dialog took over and the exit waits for it
   */
  private startRevisionExit(url: string | null): boolean {
    if (!this.freezesOnExit() || this.publishingRevision()) return false;
    // The explicit hand-back (no navigation url) returns to the wizard, which freezes once with its final save.
    // Any other departure (browser back, a sidebar link) never reaches the wizard's hand-back: freeze here.
    if (url === null && this.opensFromContent()) return false;
    this.exitUrlAfterRevision = url;
    // Asked once: the navigation the dialog may start (the retest) must not ask again.
    this.committedInSession.set(false);
    this.publishingRevision.set(true);
    return true;
  }

  /** The revision was frozen: whoever finishes the edit later must not freeze it again. */
  protected markRevisionFrozen(): void {
    const id = this.challengeId();
    if (id) markPracticalRevisionFrozen(id);
  }

  /** The revision dialog ended: the editor goes where the professor was heading. */
  protected finishRevisionExit(): void {
    this.publishingRevision.set(false);
    const url = this.exitUrlAfterRevision;
    this.exitUrlAfterRevision = null;
    if (url) {
      void this.runUnguarded(() => this.router.navigateByUrl(url));
      return;
    }
    this.navigateToBackTarget();
  }

  private navigateToBackTarget(): void {
    const target = this.backTarget();
    const state = this.backState();
    void this.runUnguarded(() =>
      target instanceof UrlTree
        ? this.router.navigateByUrl(this.markEdited(target), { state })
        : this.router.navigate(target, { state }),
    );
  }

  /**
   * The course address the editor leaves to, with this challenge marked as the one just edited: the course then
   * tells the teacher, if some attempts were graded with an older version, that they can recalculate them.
   */
  private markEdited(target: UrlTree): UrlTree {
    const id = this.challengeId();
    if (!id) return target;
    const marked = this.router.parseUrl(this.router.serializeUrl(target));
    marked.queryParams = { ...marked.queryParams, [EDITED_CHALLENGE_PARAM]: id };
    return marked;
  }

  /**
   * Saves everything dirty, the files first and then the rubric. Each part is saved on its own, so
   * when one fails it stays dirty and the other stays saved. When both are saved together the
   * page reports a single outcome: one success toast, or one error.
   */
  saveHeader(): void {
    if (this.headerSaving()) return;
    if (this.holdForStarterOnly(() => this.saveHeader())) return;
    // The execution tab holds its CI choice outside the draft files, so the save carries it first.
    const grading = this.autoGradingPage();
    // The turn budget has its own endpoint: it is saved beside the files, and alone when only it changed.
    if (grading?.budgetDirty()) {
      if (grading.budgetSaveDisabled()) {
        this.selectTab('execution');
        this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.budgetInvalid'));
      } else {
        grading.saveBudgetChange();
      }
      if (!this.isDirty() && !this.rubricDirty() && !this.statementPendingPublish()) return;
    }
    if (!grading) {
      this.persistHeaderSave();
      return;
    }
    grading.applyPendingTarget(settled => {
      if (settled) {
        this.persistHeaderSave();
      } else {
        this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.saveError'));
      }
    });
  }

  /**
   * Opens the save prompt (or saves the rubric) for every part that is ready, and says why when
   * nothing can be saved. The CI of the execution tab is settled before this runs.
   */
  private persistHeaderSave(): void {
    // Save stays focusable while blocked (aria-disabled), so a blocked part stops here.
    const files = this.canSave();
    const rubric = this.rubricSavable();
    if (files && rubric) {
      this.openSavePrompt(filesSaved => {
        // The rubric may have stopped being savable while the files were going out.
        if (!this.rubricSavable()) {
          this.reportPartialSave(filesSaved);
          return;
        }
        this.rubricTab()?.saveChanges({
          quietSuccess: true,
          onSettled: rubricSaved => this.reportCombinedSave(filesSaved, rubricSaved),
        });
      });
    } else if (files) {
      // A rubric that is dirty but cannot be saved stays pending: say so instead of staying silent.
      this.openSavePrompt(filesSaved => {
        if (!filesSaved) return;
        if (this.rubricDirty()) this.reportPartialSave(true);
        else this.toast.success(this.i18n.t('practicalAuthoringV2.saved'));
      });
    } else if (rubric) {
      this.rubricTab()?.saveChanges({
        onSettled: rubricSaved => {
          if (!rubricSaved) this.reportRubricNotSaved();
        },
      });
    } else if (this.headerHint()) {
      // Nothing can be saved: announce why, since the button stays focusable. The reason is fixed
      // now, so later changes of the hint do not announce anything the teacher did not ask for.
      const hint = this.headerHint() ?? '';
      const key = this.saveBlockedKey()
        ? this.saveBlockedKey()
        : this.autoGradingSaveReason()
          ? null
          : 'practicalAuthoringV2.rubricSaveBlocked';
      this.saveMessage.set(() => (key ? this.i18n.t(key) : hint));
    }
  }

  /**
   * Opens the header commit-message prompt and keeps the intent of the save that asked for it.
   * @param onSettled called once with whether the file save succeeded
   * @param onCancelled called when the prompt is dismissed without saving
   */
  openSavePrompt(onSettled?: (saved: boolean) => void, onCancelled?: () => void): void {
    if (this.headerSaving()) {
      onCancelled?.();
      return;
    }
    this.pendingSaveOnSettled = onSettled;
    this.pendingSaveOnCancelled = onCancelled;
    this.commitMessageError.set(null);
    this.savePromptOpen.set(true);
    afterNextRender(() => this.focusCommitMessage(), { injector: this.injector });
  }

  /** Keeps the typed message and clears its error as soon as it becomes valid. */
  onCommitMessageChange(value: string): void {
    this.commitMessage.set(value);
    if (value.trim()) this.commitMessageError.set(null);
  }

  /** Moves focus to the commit message, the first invalid field when the prompt is submitted. */
  focusCommitMessage(): void {
    const field =
      this.commitMessageField()?.nativeElement.querySelector('textarea') ??
      this.document.querySelector<HTMLTextAreaElement>('.save-prompt textarea');
    field?.focus();
  }

  /** Closes the prompt without saving and keeps the working copy and typed message. */
  cancelSavePrompt(): void {
    this.savePromptOpen.set(false);
    this.commitMessageError.set(null);
    const cancelled = this.pendingSaveOnCancelled;
    this.clearPendingSave();
    cancelled?.();
  }

  /** Sends the save with the message typed in the prompt, after rejecting a blank one. */
  confirmSave(event?: Event): void {
    event?.preventDefault();
    if (this.saving() || this.headerSaving()) return;
    const message = this.commitMessage();
    if (!message.trim()) {
      this.commitMessageError.set(this.i18n.t('practicalAuthoringV2.commitMessageRequired'));
      this.focusCommitMessage();
      return;
    }
    const onSettled = this.pendingSaveOnSettled;
    this.clearPendingSave();
    this.commitMessageError.set(null);
    this.savePromptOpen.set(false);
    // Only the Contenido step asks after the commit: the wizard is waiting for it. Elsewhere asking
    // would interrupt the save and name a destination it is not.
    this.askExitAfterCommit = this.opensFromContent();
    this.saveWithMessage(message, onSettled);
  }

  /** Drops the intent captured when the prompt opened, without running it. */
  private clearPendingSave(): void {
    this.pendingSaveOnSettled = undefined;
    this.pendingSaveOnCancelled = undefined;
  }

  /** The rubric could not be saved with the files: tell what was saved and what is pending. */
  private reportPartialSave(filesSaved: boolean): void {
    if (filesSaved) {
      this.toast.warning(this.i18n.t('practicalAuthoringV2.savedFilesRubricPending'));
    } else {
      this.reportFilesNotSaved();
    }
  }

  /** The rubric reports its own failure, so only a file failure needs a message of its own. */
  private reportCombinedSave(filesSaved: boolean, rubricSaved: boolean): void {
    if (filesSaved && rubricSaved) this.toast.success(this.i18n.t('practicalAuthoringV2.saved'));
    else if (!filesSaved && rubricSaved) this.reportFilesNotSaved();
    if (!rubricSaved) this.reportRubricNotSaved();
  }

  /**
   * The rubric explains a refused save on its own form only. Seen from another tab that form is
   * hidden, so one warning points to it.
   */
  private reportRubricNotSaved(): void {
    if (this.activeTab() !== 'rubric' && this.rubricTab()?.saveFailureInline()) {
      this.toast.warning(this.i18n.t('practicalAuthoringV2.rubricNotSaved'));
    }
  }

  /**
   * A failed file save is already explained by the danger callout next to the editor; only a
   * refusal with no callout (the repository is still being created) needs the toast.
   */
  private reportFilesNotSaved(): void {
    if (!this.saveError()) this.toast.error(this.saveMessage());
  }

  /**
   * Asked by the route guard before any navigation leaves the page. Any unsaved change (files or
   * rubric) holds it back and opens the confirmation. The page's own redirects pass through.
   * @param targetUrl the URL the router was heading to
   */
  canLeave(targetUrl: string): boolean {
    if (this.leaveConfirmed) return true;
    if (this.exitBlocked()) return false;
    if (!this.hasUnsavedChanges()) return !this.startRevisionExit(targetUrl);
    if (!this.pendingLeave()) this.pendingLeave.set({ url: targetUrl });
    return false;
  }

  /** Leaves through the held-back navigation, dropping what was not saved. */
  confirmLeave(): void {
    const pending = this.pendingLeave();
    this.pendingLeave.set(null);
    if (!pending) return;
    if (this.startRevisionExit(pending.url)) return;
    void this.runUnguarded(() => this.router.navigateByUrl(pending.url));
  }

  /** Stays on the page; nothing that was edited is touched. */
  cancelLeave(): void {
    this.pendingLeave.set(null);
  }

  /**
   * Runs a navigation the page starts itself (a confirmed departure or a redirect) without the
   * leave guard asking. The flag clears once it settles, so a second guard run inside the same
   * navigation still sees it.
   */
  private runUnguarded(navigate: () => Promise<boolean>): Promise<boolean> {
    this.leaveConfirmed = true;
    return navigate().finally(() => {
      this.leaveConfirmed = false;
    });
  }
  selectFile(path: string): void {
    if (!this.draftFiles().some(file => file.path === path)) return;
    this.selectedPath.set(path);
    this.selectedFolder.set(path.includes('/') ? path.slice(0, path.lastIndexOf('/')) : '');
    this.openPaths.update(paths => (paths.includes(path) ? paths : [...paths, path]));
    this.copilotPreviewPath.set(null);
  }

  /**
   * Shows one proposed file in the central diff from the copilot file list.
   * @param path full proposal path, kept as the internal identity
   */
  showCopilotPreview(path: string): void {
    this.copilotPreviewPath.set(path);
  }

  /** Returns the central workspace from the proposal diff to the draft editor. */
  closeCopilotPreview(): void {
    this.copilotPreviewPath.set(null);
  }

  /**
   * Translation key of a proposed file change kind.
   * @param kind CREATE, MODIFY or DELETE
   * @returns the i18n key
   */
  copilotKindKey(kind: AuthoringFileChangeKind): string {
    return `practicalAuthoringCopilot.kind.${kind.toLowerCase()}`;
  }

  /**
   * Badge tone of a proposed file change kind.
   * @param kind CREATE, MODIFY or DELETE
   * @returns the kit tone
   */
  copilotKindTone(kind: AuthoringFileChangeKind): 'success' | 'primary' | 'danger' {
    if (kind === 'CREATE') return 'success';
    if (kind === 'DELETE') return 'danger';
    return 'primary';
  }
  editContent(content: string, path = this.selectedPath()): void {
    if (!path) return;
    this.draftFiles.update(files =>
      files.map(file => (file.path === path ? { ...file, content } : file)),
    );
    this.saveMessage.set('');
    this.saveError.set('');
    this.persistDraft();
  }
  /** Asks before replacing a non-empty or modified draft with the sample challenge. */
  requestSampleLoad(): void {
    if (this.saving() || !this.sampleAvailable() || this.sampleTemplatePending()) return;
    if (this.draftFiles().length > 0 || this.isDirty()) this.sampleConfirmOpen.set(true);
    else void this.loadSample();
  }
  cancelSampleLoad(): void {
    this.sampleConfirmOpen.set(false);
  }
  /**
   * Replaces the draft with the sample of the challenge's type. It is not saved automatically. The fixture is loaded
   * on demand so it stays out of the main bundle.
   *
   * The load applies only if, once the import returns, it is still the same challenge of the same type with the
   * same draft: edits made while it was loading, or a switch to another challenge, leave the draft as it is. A
   * failed import leaves the draft intact and says so.
   */
  async loadSample(): Promise<void> {
    this.sampleConfirmOpen.set(false);
    if (
      this.saving() ||
      !this.sampleAvailable() ||
      this.sampleTemplatePending() ||
      this.sampleLoading
    )
      return;
    this.sampleLoading = true;
    const challengeId = this.challengeId();
    const kind = this.sampleKind();
    const draftAtRequest = this.draftFiles();
    try {
      const sample = await this.importSample(kind, draftAtRequest);
      const unchanged =
        !this.saving() &&
        this.sampleAvailable() &&
        !this.sampleTemplatePending() &&
        challengeId === this.challengeId() &&
        kind === this.sampleKind() &&
        draftAtRequest === this.draftFiles();
      if (unchanged) this.applySample(kind, sample.files, sample.mainPath);
    } catch {
      this.saveError.set(this.i18n.t('practicalAuthoringV2.loadSample.error'));
    } finally {
      this.sampleLoading = false;
    }
  }

  /** Imports the fixture of the kind and builds a fresh copy of its files; the README comes translated. */
  private async importSample(
    kind: SampleKind,
    draft: readonly WorkspaceFileDto[],
  ): Promise<{ files: WorkspaceFileDto[]; mainPath: string }> {
    if (kind === 'springBugFixing') {
      // The files of a composed draft are replaced inside their component, so the result is the whole new draft.
      const root = declaredStackComponent(draft)?.root;
      if (!root) throw new Error('The draft declares no stack component');
      const sample = await import('../../data-access/sample-spring-boot-bug-fixing.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.springBugFixingReadme');
      return {
        files: sample.replaceSpringBootExercise(draft, root, readme).map(file => ({ ...file })),
        mainPath: sample.springBootSampleMainPath(root),
      };
    }
    if (kind === 'springRefactoring') {
      const root = declaredStackComponent(draft)?.root;
      if (!root) throw new Error('The draft declares no stack component');
      const sample = await import('../../data-access/sample-spring-boot-refactoring.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.springRefactoringReadme');
      return {
        files: sample
          .replaceSpringBootRefactoringExercise(draft, root, readme)
          .map(file => ({ ...file })),
        mainPath: sample.springBootRefactoringMainPath(root),
      };
    }
    if (kind === 'typescriptBugFixing') {
      const sample = await import('../../data-access/sample-typescript-bug-fixing.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.typescriptBugFixingReadme');
      return {
        files: sample.buildTypeScriptBugFixingSample(readme).map(file => ({ ...file })),
        mainPath: sample.TYPESCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
      };
    }
    if (kind === 'javascriptBugFixing') {
      // The exercise is replaced inside the draft, so the descriptor, lock file and configuration of the template stay.
      const sample = await import('../../data-access/sample-javascript-bug-fixing.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.javascriptBugFixingReadme');
      return {
        files: sample.replaceJavaScriptBugFixingExercise(draft, readme).map(file => ({ ...file })),
        mainPath: sample.JAVASCRIPT_BUG_FIXING_SAMPLE_MAIN_PATH,
      };
    }
    if (kind === 'typescriptRefactoring') {
      const sample = await import('../../data-access/sample-typescript-refactoring.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.typescriptRefactoringReadme');
      return {
        files: sample.buildTypeScriptRefactoringSample(readme).map(file => ({ ...file })),
        mainPath: sample.TYPESCRIPT_REFACTORING_SAMPLE_MAIN_PATH,
      };
    }
    if (kind === 'csharpBugFixing') {
      const sample = await import('../../data-access/sample-csharp-bug-fixing.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.csharpBugFixingReadme');
      return {
        files: sample.replaceCsharpBugFixingExercise(draft, readme).map(file => ({ ...file })),
        mainPath: sample.CSHARP_BUG_FIXING_SAMPLE_MAIN_PATH,
      };
    }
    if (kind === 'bugFixing') {
      const sample = await import('../../data-access/sample-bug-fixing.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.bugFixingReadme');
      return {
        files: sample.buildBugFixingSample(readme).map(file => ({ ...file })),
        mainPath: sample.BUG_FIXING_SAMPLE_MAIN_PATH,
      };
    }
    if (kind === 'refactoring') {
      if (this.language().code === 'CSHARP') {
        const csharp = await import('../../data-access/sample-refactoring-csharp.fixture');
        const readme = this.i18n.t('practicalAuthoringV2.loadSample.refactoringReadmeCsharp');
        return {
          files: csharp.replaceCsharpExercise(draft, readme).map(file => ({ ...file })),
          mainPath: csharp.CSHARP_REFACTORING_SAMPLE_MAIN_PATH,
        };
      }
      const sample = await import('../../data-access/sample-refactoring.fixture');
      const readme = this.i18n.t('practicalAuthoringV2.loadSample.refactoringReadme');
      return {
        files: sample.buildRefactoringSample(readme).map(file => ({ ...file })),
        mainPath: sample.REFACTORING_SAMPLE_MAIN_PATH,
      };
    }
    const sample = await import('../../data-access/sample-challenge.fixture');
    return {
      files: sample.buildSampleChallenge().map(file => ({ ...file })),
      mainPath: sample.SAMPLE_CHALLENGE_MAIN_PATH,
    };
  }

  /** Replaces the whole draft, as the editor does for any other whole-draft change, and opens the main file. */
  private applySample(kind: SampleKind, files: WorkspaceFileDto[], mainPath: string): void {
    this.creationMode.set(null);
    this.creationError.set('');
    this.renameTarget.set(null);
    this.contextPoint.set(null);
    this.contextTarget.set(undefined);
    this.selectedFolder.set('');
    this.clearComponentUndo();
    // The refactoring preview belongs to the files it ran on; the bug-fixing one is already marked outdated by
    // its snapshot fingerprint as soon as the draft changes.
    if (isRefactoringSample(kind)) {
      this.service.clearRefactoringPreview();
    }
    // A challenge with a frontend keeps the project under `frontend/`: the sample is the Java side only, and
    // dropping that folder leaves a composition that cannot be saved. A draft with a composition also keeps it,
    // with its evaluation and the private tests of the other components, because the next save removes whatever
    // the draft no longer holds; the frontend gets a suite only when the evaluation grades it.
    if (kind === 'bugFixing' && this.frontendKind()) {
      files = fitSampleToComposition(this.draftFiles(), files);
    }
    // The sample ignore rules join the draft ones instead of replacing them (node_modules/ next to Java).
    files = mergeSampleGitignores(this.draftFiles(), files);
    const samplePaths = new Set(files.map(file => file.path));
    const frontendFiles = this.frontendKind()
      ? this.draftFiles().filter(
          file => file.path.startsWith('frontend/') && !samplePaths.has(file.path),
        )
      : [];
    this.draftFiles.set([...files, ...frontendFiles]);
    this.openPaths.set([]);
    this.selectedPath.set(null);
    this.saveMessage.set('');
    this.saveError.set('');
    this.persistDraft();
    this.selectFile(mainPath);
  }

  /** Opens "add component"; the capability model and the composition are read the first time. */
  openComponentAdd(): void {
    if (this.saving() || this.componentAddBusy()) return;
    this.componentAdd.open(this.challengeId(), this.service.challenge.value()?.compositionVersion);
    // The status was read on arrival; a save or another tab may have written the composition since.
    this.componentAdd.refreshStatus();
    this.componentAddDiagnostics.set([]);
    this.componentAddOpen.set(true);
  }

  closeComponentAdd(): void {
    if (this.componentAddBusy()) return;
    this.componentAddOpen.set(false);
    this.componentAddDiagnostics.set([]);
  }

  /**
   * Asks the backend for the scaffold of the component and merges the proposal into the draft.
   * Nothing is written to Git: the draft is saved by the usual save, with its refs check. A
   * rejection or a failed request leaves the draft and the dialog values as they were, so the
   * author can retry.
   */
  addComponent(intent: ComponentAddIntent): void {
    if (this.componentAddBusy() || this.componentAddUnavailable() !== null) return;
    this.componentAddBusy.set(true);
    this.componentAddDiagnostics.set([]);
    // What an undo puts back if this call adds the first composition before the component itself.
    const stateBefore = this.captureUndoState();
    let initialApplied = false;
    // The draft right after the first composition, so a refusal can take exactly that back.
    let afterInitial: readonly WorkspaceFileDto[] | null = null;
    const generation = this.componentAddGeneration;
    const challengeId = this.challengeId();
    // A response that arrives after the page moved to another challenge must not reach its draft.
    const isCurrent = (): boolean =>
      generation === this.componentAddGeneration && challengeId === this.challengeId();
    // The composition the backend builds the scaffold from; the merge only applies it while the
    // draft still holds that same copy.
    let sentDraft: ReadonlyMap<string, string> = new Map();
    // Once the draft holds a composition document (the first add proposed it and it is not saved
    // yet), the next component builds on that copy instead of asking for a first one again.
    const draftHasComposition = this.draftFiles().some(file => file.path === COMPOSITION_PATH);
    const initial$ =
      this.componentAdd.needsInitial() && !draftHasComposition
        ? this.componentAdd.initialPreview(this.service.editorBaselineRefs(), this.draftFiles())
        : of<ScaffoldPreviewWire | null>(null);
    this.componentAddRequest?.unsubscribe();
    this.componentAddRequest = initial$
      .pipe(
        switchMap(first => {
          if (!isCurrent()) return EMPTY;
          if (first) {
            const outcome = toScaffoldOutcome(first);
            if (
              outcome.kind === 'rejected' &&
              outcome.codes.includes(COMPOSITION_ALREADY_PRESENT)
            ) {
              // The status this page read is older than the repository: read it again and add the
              // component to the composition that exists, as if no first one had been asked for.
              this.componentAdd.refresh();
            } else if (outcome.kind === 'rejected') {
              throw new InitialCompositionRejected(outcome.codes, outcome.repairable);
            } else if (!this.applyInitialComposition(outcome.files, outcome.deletedPaths)) {
              throw new InitialCompositionClash();
            } else {
              initialApplied = true;
              afterInitial = this.draftFiles();
            }
          }
          const sent = this.draftFiles();
          sentDraft = new Map(sent.map(file => [file.path, file.content]));
          return this.componentAdd.preview(intent, this.service.editorBaselineRefs(), sent);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: wire => {
          if (!isCurrent()) return;
          this.componentAddBusy.set(false);
          const outcome = toScaffoldOutcome(wire);
          if (outcome.kind === 'proposed') {
            const merged = this.mergeComponentScaffold(
              intent,
              outcome,
              sentDraft,
              initialApplied ? stateBefore : null,
            );
            if (!merged) this.rollbackInitialComposition(stateBefore, afterInitial);
            return;
          }
          // The component was not added, so neither is the first composition asked for it.
          this.rollbackInitialComposition(stateBefore, afterInitial);
          this.componentAddDiagnostics.set(outcome.diagnostics);
          const stale = outcome.codes.some(
            code => code === 'BASELINE_STALE' || code === 'EXPECTED_REFS_REQUIRED',
          );
          if (stale) {
            // Re-base on the repository keeping every edit; the dialog values stay for a retry.
            this.verifyBaseline();
            this.componentAdd.refresh();
          }
          if (outcome.codes.length > 0 || outcome.diagnostics.length === 0) {
            this.toast.show(
              stale || outcome.repairable ? 'warning' : 'error',
              this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
              this.i18n.t(this.componentAddRejectionKey(outcome, stale)),
              8000,
            );
          }
        },
        error: (error: unknown) => {
          if (!isCurrent()) return;
          this.componentAddBusy.set(false);
          this.rollbackInitialComposition(stateBefore, afterInitial);
          if (error instanceof InitialCompositionRejected) {
            this.rejectInitialComposition(error);
            return;
          }
          if (error instanceof InitialCompositionClash) {
            this.toast.show(
              'error',
              this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
              this.i18n.t('practicalAuthoringV2.componentAdd.notice.initialPathExists'),
              8000,
            );
            return;
          }
          this.toast.show(
            'error',
            this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
            this.i18n.t('practicalAuthoringV2.componentAdd.notice.requestFailed'),
            8000,
          );
        },
      });
  }

  /**
   * Takes back the first composition an add applied when the component itself was not added, so a
   * refusal really leaves the draft as it was and a retry asks for the first composition again.
   * A draft that changed since then is left alone.
   * @param before what the screen held before the add
   * @param afterInitial the draft right after the first composition, or null when none was applied
   */
  private rollbackInitialComposition(
    before: UndoState,
    afterInitial: readonly WorkspaceFileDto[] | null,
  ): void {
    if (afterInitial === null || this.draftFiles() !== afterInitial) return;
    this.restoreUndoState(before);
    this.persistDraft();
  }

  /** Drops the pending add-component request and its dialog state when the challenge changes. */
  private resetComponentAdd(): void {
    this.componentAddGeneration++;
    this.componentAddRequest?.unsubscribe();
    this.componentAddRequest = null;
    this.componentAddBusy.set(false);
    this.componentAddOpen.set(false);
    this.componentAddDiagnostics.set([]);
    this.clearComponentUndo();
  }

  /**
   * Adds the first composition to the draft. Like the component merge, it never replaces what the
   * author has: a proposed path the draft already holds with other content stops the merge before
   * anything changes (the same content is kept as it is).
   * @returns whether the proposal was merged
   */
  private applyInitialComposition(
    proposed: readonly { path: string; content: string }[],
    deletedPaths: readonly string[] = [],
  ): boolean {
    const removed = new Set(deletedPaths);
    const kept = this.draftFiles().filter(file => !removed.has(file.path));
    const current = new Map(kept.map(file => [file.path, file.content]));
    if (proposed.some(file => current.has(file.path) && current.get(file.path) !== file.content)) {
      return false;
    }
    this.draftFiles.set([
      ...kept,
      ...proposed.filter(file => !current.has(file.path)).map(file => ({ ...file })),
    ]);
    this.forgetRemovedPaths(removed);
    this.persistDraft();
    return true;
  }

  /** The backend refused the first composition: keep the draft, refresh what is stale, explain. */
  private rejectInitialComposition(rejection: ScaffoldRejection): void {
    const stale = rejection.codes.some(
      code => code === 'BASELINE_STALE' || code === 'EXPECTED_REFS_REQUIRED',
    );
    if (stale) this.verifyBaseline();
    if (stale || rejection.codes.includes('COMPOSITION_ALREADY_PRESENT'))
      this.componentAdd.refresh();
    this.toast.show(
      stale || rejection.repairable ? 'warning' : 'error',
      this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
      this.i18n.t(this.componentAddRejectionKey(rejection, stale)),
      8000,
    );
  }

  private componentAddRejectionKey(rejection: ScaffoldRejection, stale: boolean): string {
    const prefix = 'practicalAuthoringV2.componentAdd.notice.';
    const { codes } = rejection;
    if (stale) return `${prefix}stale`;
    if (codes.includes('COMPOSITION_ABSENT_LEGACY')) return `${prefix}legacy`;
    if (codes.includes('STACK_NOT_REPRESENTABLE')) return `${prefix}notRepresentable`;
    if (codes.includes('STACK_UNAVAILABLE')) return `${prefix}stackUnavailable`;
    if (codes.includes('STACK_MULTI_SERVICE_UNAVAILABLE'))
      return `${prefix}multiServiceUnavailable`;
    if (codes.includes('ROOT_MOVE_UNSAVED_FILES')) return `${prefix}rootMoveUnsaved`;
    if (codes.includes('ROOT_PATH_CONFLICT')) return `${prefix}rootPathConflict`;
    if (codes.includes('GRADING_COMPONENT_STACK_REQUIRED')) return `${prefix}gradingStackRequired`;
    if (codes.includes('GRADING_COMPONENT_STACKS_NOT_DISPATCHED'))
      return `${prefix}gradingStacksNotDispatched`;
    if (codes.some(code => code.startsWith('GRADING_'))) return `${prefix}gradingRejected`;
    // The preview runs the save's own checks: these refusals say the component was not added.
    if (codes.includes('TEST_SOURCE_MISPLACED')) return `${prefix}testSourceMisplaced`;
    if (codes.includes('WORKSPACE_PATH_INVALID')) return `${prefix}pathInvalid`;
    if (codes.includes('TEMPLATE_CONTENT_INCOMPLETE')) return `${prefix}contentIncomplete`;
    if (codes.some(code => code.startsWith('TEMPLATE_') || code.endsWith('_UNAVAILABLE'))) {
      return `${prefix}unavailable`;
    }
    if (codes.some(code => code.startsWith('COMPOSITION_') || code.startsWith('COMPONENT_'))) {
      return `${prefix}compositionRejected`;
    }
    return `${prefix}generic`;
  }

  /**
   * Adds the proposed files to the draft. Only `.tpi/composition.json` and
   * `tests/composition-evaluation.json` may replace a draft file (the backend built them from the
   * draft's own copies); any other path already in the draft stops the merge before anything
   * changes. The proposal was built from the two documents sent with the request: if the draft's
   * copy of either changed while it was pending, the proposal is discarded so it cannot overwrite
   * the newer content.
   */
  private mergeComponentScaffold(
    intent: ComponentAddIntent,
    outcome: Extract<ScaffoldOutcome, { kind: 'proposed' }>,
    sentDraft: ReadonlyMap<string, string>,
    stateBeforeInitial: UndoState | null,
  ): boolean {
    const removed = new Set(outcome.deletedPaths);
    const current = new Map(this.draftFiles().map(file => [file.path, file.content]));
    // The new starter suite must not leave the test weights away from 100: they are shared here, in
    // the file the draft, the undo snapshot and the save all read.
    const { files: proposed, weightsShared } = shareProposedWeights(
      outcome.files,
      current.get(GRADING_YAML_PATH) ?? null,
    );
    // The proposal was built from the copies sent with the request: every document it rebuilds,
    // replaces or moves must still be that same copy, or an edit made meanwhile would be lost.
    const touched = [
      COMPOSITION_PATH,
      COMPOSITION_EVALUATION_PATH,
      ...removed,
      ...proposed.filter(file => REPLACEABLE_PATHS.has(file.path)).map(file => file.path),
    ];
    if (touched.some(path => current.get(path) !== sentDraft.get(path))) {
      this.toast.show(
        'warning',
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.draftChanged'),
        8000,
      );
      return false;
    }
    const taken = new Set(
      this.draftFiles()
        .map(file => file.path)
        .filter(path => !removed.has(path)),
    );
    const clash = proposed.some(file => !REPLACEABLE_PATHS.has(file.path) && taken.has(file.path));
    if (clash) {
      this.componentAddDiagnostics.set([{ code: 'PATH_EXISTS', field: 'rootPath' }]);
      return false;
    }
    // The first composition this call added is part of the addition, so an undo takes it out too.
    const undoBase = stateBeforeInitial ?? this.captureUndoState();
    const replaced = new Map(proposed.map(file => [file.path, file.content]));
    const files = [
      ...this.draftFiles()
        .filter(file => !removed.has(file.path))
        .map(file =>
          replaced.has(file.path)
            ? { path: file.path, content: replaced.get(file.path) ?? '' }
            : file,
        ),
      ...proposed.filter(file => !taken.has(file.path)).map(file => ({ ...file })),
    ];
    this.draftFiles.set(files);
    this.forgetRemovedPaths(removed);
    // Before the save, the next intents see it with its readable name and, for a backend with a
    // stack, as an HTTP service that counts against the composition limit.
    this.componentAdd.markAdded(toPendingComponent(intent));
    this.undoStack.push({
      ...undoBase,
      componentName: intent.name,
      afterSignature: draftFilesSignature(this.draftFiles()),
    });
    this.rememberStarterTests(intent, outcome);
    this.persistDraft();
    this.componentAddOpen.set(false);
    this.saveMessage.set('');
    this.saveError.set('');
    const first = proposed.find(file => !REPLACEABLE_PATHS.has(file.path));
    if (first) this.selectFile(first.path);
    this.toast.show(
      'success',
      this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
      this.i18n.t('practicalAuthoringV2.componentAdd.notice.added', { name: intent.name }),
      6000,
    );
    if (weightsShared) {
      this.toast.show(
        'info',
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.weightsShared'),
        8000,
      );
    }
    if (removed.size > 0) {
      // The original project now lives in its own folder; the save sends the old paths as deleted.
      this.toast.show(
        'info',
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.rootMoved'),
        10000,
      );
    }
    for (const warning of outcome.warnings) {
      const key = COMPONENT_ADD_WARNING_KEYS[warning.code] ?? 'generic';
      this.toast.show(
        'warning',
        this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
        this.i18n.t(`practicalAuthoringV2.componentAdd.warnings.${key}`, {
          component: warning.componentId ?? intent.name,
        }),
        8000,
      );
    }
    return true;
  }

  /**
   * Remembers the starter tests of each component the proposal warns scores only with them, with
   * the content they were proposed with, so the save can ask while they are still untouched.
   */
  private rememberStarterTests(
    intent: ComponentAddIntent,
    outcome: Extract<ScaffoldOutcome, { kind: 'proposed' }>,
  ): void {
    const records = outcome.warnings
      .filter(warning => warning.code === COMPONENT_STARTER_ONLY)
      .map(warning => {
        const componentId = warning.componentId ?? intent.name;
        return { componentId, files: starterTestsOf(componentId, outcome.files) };
      })
      .filter(record => record.files.length > 0);
    if (records.length === 0) return;
    const ids = new Set(records.map(record => record.componentId));
    this.starterTests.update(list => [
      ...list.filter(record => !ids.has(record.componentId)),
      ...records,
    ]);
  }

  /** Closes the tabs of files a proposal moved away, so no editor keeps a path the draft lost. */
  private forgetRemovedPaths(removed: ReadonlySet<string>): void {
    if (removed.size === 0) return;
    this.openPaths.update(paths => paths.filter(path => !removed.has(path)));
    const selected = this.selectedPath();
    if (selected !== null && removed.has(selected)) {
      this.selectedPath.set(this.openPaths()[0] ?? null);
    }
  }

  /** Forgets the unsaved components and every addition that could be undone. */
  private clearComponentUndo(): void {
    this.componentAdd.clearAdded();
    this.undoStack.clear();
    this.undoConfirmOpen.set(false);
    this.starterTests.set([]);
    this.cancelStarterOnlySave();
  }

  /** What the screen holds now, as an undo puts it back. */
  private captureUndoState(): UndoState {
    return {
      files: this.draftFiles(),
      openPaths: this.openPaths(),
      selectedPath: this.selectedPath(),
      pending: this.componentAdd.addedComponents(),
      starters: this.starterTests(),
    };
  }

  /** Puts the screen back as an undo state describes it. */
  private restoreUndoState(state: UndoState): void {
    // The editor model follows the selected file's content, so the restored text reaches an open tab.
    this.draftFiles.set(state.files.map(file => ({ ...file })));
    const paths = new Set(state.files.map(file => file.path));
    this.openPaths.set(state.openPaths.filter(path => paths.has(path)));
    const selected = state.selectedPath;
    this.selectedPath.set(
      selected !== null && paths.has(selected) ? selected : (this.openPaths()[0] ?? null),
    );
    this.componentAdd.restoreAdded(state.pending);
    this.starterTests.set(state.starters);
  }

  /**
   * Takes the latest unsaved component out of the draft. When the draft changed after the
   * addition, the author is asked first because the restore also discards those edits.
   */
  undoComponentAdd(): void {
    if (this.saving() || this.componentAddBusy()) return;
    const latest = this.undoStack.latest();
    if (!latest) return;
    if (changedSince(latest, this.draftFiles())) {
      this.undoConfirmOpen.set(true);
      return;
    }
    this.applyComponentUndo();
  }

  confirmComponentUndo(): void {
    this.undoConfirmOpen.set(false);
    if (this.saving() || this.componentAddBusy()) return;
    this.applyComponentUndo();
  }

  cancelComponentUndo(): void {
    this.undoConfirmOpen.set(false);
  }

  private applyComponentUndo(): void {
    const snapshot = this.undoStack.pop();
    if (!snapshot) return;
    this.restoreUndoState(snapshot);
    this.saveMessage.set('');
    this.saveError.set('');
    this.persistDraft();
    this.toast.show(
      'info',
      this.i18n.t('practicalAuthoringV2.componentAdd.notice.title'),
      this.i18n.t('practicalAuthoringV2.componentAdd.notice.undone', {
        name: snapshot.componentName,
      }),
      6000,
    );
  }

  /**
   * Ctrl/Cmd+Z outside any text control undoes the latest unsaved component. Inside Monaco, an
   * input or a dialog it does nothing, so those keep their own undo.
   */
  onDocumentKeydown(event: KeyboardEvent): void {
    if (event.defaultPrevented || event.shiftKey || event.altKey) return;
    if (!(event.ctrlKey || event.metaKey) || event.key.toLowerCase() !== 'z') return;
    if (!this.canUndoComponentAdd() || this.saving() || this.componentAddBusy()) return;
    const target = event.target;
    if (
      target instanceof Element &&
      target.closest(
        '.monaco-editor, input, textarea, select, [contenteditable]:not([contenteditable="false"])',
      )
    ) {
      return;
    }
    if (this.anyDialogOpen()) return;
    event.preventDefault();
    this.undoComponentAdd();
  }

  private anyDialogOpen(): boolean {
    return (
      this.componentAddOpen() ||
      this.undoConfirmOpen() ||
      this.starterOnlyConfirm() !== null ||
      this.sampleConfirmOpen() ||
      this.useRepositoryConfirmOpen() ||
      this.postCommitOpen() ||
      this.pendingLeave() !== null ||
      this.discardTarget() !== null ||
      this.deleteTarget() !== null ||
      document.querySelector('dialog[open], [aria-modal="true"]') !== null
    );
  }

  cancelChanges(): void {
    this.clearComponentUndo();
    this.draftFiles.set(this.baseline().map(file => ({ ...file })));
    this.openPaths.update(paths =>
      paths.filter(path => this.baseline().some(file => file.path === path)),
    );
    if (!this.openPaths().includes(this.selectedPath() ?? ''))
      this.selectedPath.set(this.openPaths()[0] ?? null);
    this.selectedFolder.set('');
    this.cancelCreation();
    this.conflictPaths.set([]);
    // Discarding deletes the whole draft, so no stored conflict list can survive it.
    this.clearDraft();
    this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.discarded'));
    this.saveError.set('');
  }
  /**
   * Runs the hidden tests against the original code of a bug-fixing challenge again, and reads
   * the new run so the panel follows it until it ends.
   */
  retryStoredBugFixBaseline(): void {
    if (!this.canPreviewBugFix()) return;
    if (
      this.rerunningBaseline() ||
      (this.bugFixBaseline()?.status !== 'FAILED' && !this.bugFixBaselineLoadFailed())
    )
      return;
    const id = this.challengeId();
    this.feedbackAction.set('preview');
    this.saveError.set('');
    this.saveMessage.set('');
    this.previewRequestError.set(null);
    this.previewRequestParams.set(undefined);
    this.rerunningBaseline.set(true);
    // Like the refactoring retries: a page left meanwhile, or another challenge opened, neither
    // follows the run nor shows its failure.
    this.service
      .retryStoredBugFixBaseline()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (id !== this.challengeId()) return;
          this.awaitNewBaseline();
          this.rerunningBaseline.set(false);
        },
        error: (failure: unknown) => {
          if (id !== this.challengeId()) return;
          this.rerunningBaseline.set(false);
          const files = this.draftFiles();
          const key = bugFixAuthoringRequestProblem(
            failure,
            'practicalAuthoringV2.bugFixBaseline.rerunFailed',
            files,
          );
          const params = bugFixRequestProblemParams(failure, files);
          this.previewRequestParams.set(params);
          this.previewRequestError.set(key);
          this.toast.error(this.i18n.t(key, params));
        },
      });
  }

  /**
   * Runs the tests against the complete draft in the editor (sources, visible tests, private tests
   * and grading configuration), saved or not, as a draft preview. It never changes the saved
   * validation, so it does not open the attempts: only a save or a retry of the saved validation
   * does. The files it was requested with are remembered, so the result is marked as outdated as
   * soon as the editor differs from them.
   */
  rerunBugFixBaseline(): void {
    if (!this.canPreviewBugFix()) return;
    if (this.rerunningBaseline()) return;
    this.feedbackAction.set('preview');
    this.saveError.set('');
    this.saveMessage.set('');
    this.previewRequestError.set(null);
    this.previewRequestParams.set(undefined);
    const files = this.draftFiles().map(file => ({ path: file.path, content: file.content }));
    const problem = bugFixPreviewProblem(files, this.language().code);
    if (problem) {
      this.previewRequestError.set(problem);
      this.toast.error(this.i18n.t(problem));
      return;
    }
    const id = this.challengeId();
    this.rerunningBaseline.set(true);
    this.service
      .rerunBugFixBaseline(files)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (id !== this.challengeId()) return;
          this.previewedSnapshot.set(bugFixSnapshotKey(files));
          this.rerunningBaseline.set(false);
        },
        error: (failure: unknown) => {
          if (id !== this.challengeId()) return;
          this.previewedSnapshot.set(null);
          this.rerunningBaseline.set(false);
          const key = bugFixPreviewRequestProblem(failure, files);
          const params = bugFixRequestProblemParams(failure, files);
          this.previewRequestParams.set(params);
          this.previewRequestError.set(key);
          this.toast.error(this.i18n.t(key, params));
        },
      });
  }
  /**
   * Reads the saved baseline again without starting a new run. It is the only retry for a
   * transient read failure; a new run would add load to the sandbox for nothing.
   */
  retryRefactoringBaselineRead(): void {
    if (!this.permissions.can('readRefactoringBaseline')) return;
    if (!this.refactoringCanRetryRead()) return;
    this.announcedRefactoringBaseline = null;
    this.service.refactoringBaseline.reload();
  }

  /**
   * Runs the hidden regression suite against the starter of a refactoring challenge again, and
   * reads the new run so the panel follows it until it ends. This is the way out of a FAILED run.
   */
  retryStoredRefactoringBaseline(): void {
    if (!this.canPreviewRefactoring()) return;
    const status = this.refactoringBaseline()?.status;
    if (
      this.rerunningRefactoringBaseline() ||
      (status !== 'FAILED' && status !== 'INVALID' && !this.refactoringBaselineSlow())
    ) {
      return;
    }
    const id = this.challengeId();
    this.rerunningRefactoringBaseline.set(true);
    this.service
      .retryStoredRefactoringBaseline()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (id !== this.challengeId()) return;
          this.awaitNewRefactoringBaseline();
          this.rerunningRefactoringBaseline.set(false);
        },
        error: (failure: unknown) => {
          if (id !== this.challengeId()) return;
          this.rerunningRefactoringBaseline.set(false);
          this.toast.error(this.i18n.t(refactoringRunRequestProblem(failure)));
        },
      });
  }

  /**
   * Runs the hidden regression suite and computes the metrics against the code in the editor,
   * saved or not. It never changes the saved baseline, so it does not open the attempts.
   */
  rerunRefactoringBaseline(): void {
    if (!this.canPreviewRefactoring()) return;
    if (this.rerunningRefactoringBaseline()) return;
    const files = this.refactoringPreviewFiles();
    const signature = draftFilesSignature(this.refactoringPreviewSignatureFiles());
    const problem = refactoringDraftPreviewProblem(files, this.language(), this.backendRoot());
    if (problem) {
      this.toast.error(this.i18n.t(problem.key, problem.params));
      return;
    }
    const id = this.challengeId();
    this.rerunningRefactoringBaseline.set(true);
    this.service
      .rerunRefactoringBaseline(files, signature, 'draft')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (id !== this.challengeId()) return;
          this.rerunningRefactoringBaseline.set(false);
        },
        error: (failure: unknown) => {
          if (id !== this.challengeId()) return;
          this.rerunningRefactoringBaseline.set(false);
          this.toast.error(this.i18n.t(refactoringPreviewRequestProblem(failure)));
        },
      });
  }

  /**
   * Files the draft preview evaluates: the complete editor snapshot (sources, visible tests,
   * private tests, grading configuration and refactoring policy), saved or not.
   */
  private refactoringPreviewFiles(): readonly WorkspaceFileDto[] {
    return this.draftFiles().map(file => ({ path: file.path, content: file.content }));
  }

  /** Files that identify the preview: documentation never changes what the analyzer measures. */
  private refactoringPreviewSignatureFiles(): readonly WorkspaceFileDto[] {
    return this.refactoringPreviewFiles().filter(file => !isRefactoringDocumentation(file.path));
  }

  /** Signature of the files the preview would evaluate now, used to detect a stale result. */
  private refactoringDraftSignature(): string {
    return draftFilesSignature(this.refactoringPreviewSignatureFiles());
  }

  /**
   * Starts one copilot generation from the exact current draft. A retry of an
   * ambiguous creation with the same instruction and revision reuses the key,
   * frozen body and language; any other intent gets the latest draft and a new key.
   * @param instruction change requested by the professor
   */
  startCopilotGeneration(instruction: string): void {
    if (!this.copilotEnabled()) return;
    // An explicit generation replaces any unresolved reload recovery.
    this.cancelCopilotRecovery();
    const challengeId = this.challengeId();
    const baseRevision = this.service.challenge.value()?.versionCommitSha;
    if (!baseRevision) {
      this.copilotPhase.set('failed');
      this.copilotError.set(this.i18n.t('practicalAuthoringCopilot.gate.noRevision'));
      return;
    }
    const latestDraft = this.draftFiles().map(file => ({
      path: file.path,
      content: file.content,
    }));
    const pending = this.copilotPendingStart;
    // A retry of an ambiguous intent must keep the original bytes and key even if
    // the editor changed since; a new instruction is a new intent with the latest draft.
    const reuse = pending?.instruction === instruction && pending.baseRevision === baseRevision;
    const frozenDraft = reuse ? pending.draftFiles : latestDraft;
    const idempotencyKey = reuse ? pending.key : newPracticalAuthoringIdempotencyKey();
    const uiLang = reuse ? pending.uiLang : this.i18n.lang();
    this.copilotPendingStart = {
      key: idempotencyKey,
      instruction,
      baseRevision,
      uiLang,
      draftFiles: frozenDraft,
    };
    const attempt = ++this.copilotAttempt;
    const userId = this.auth.currentUser()?.id ?? null;
    this.copilotPhase.set('starting');
    this.copilotProposal.set(null);
    this.copilotConfirmed.set(false);
    this.copilotConsulting.set(false);
    this.copilotError.set('');
    this.copilotStatus.set('');
    this.copilotDecisionContext = null;
    this.copilotPreviewPath.set(null);
    this.copilotSnapshotProof.set(null);
    this.copilotSnapshotVerified.set(null);
    this.copilotSnapshotCandidate.set(null);
    this.copilotSnapshotRequestKey = null;
    this.copilotGenerationBaseFiles = frozenDraft;
    this.copilotGenerationOperationId = null;
    this.practicalAuthoring.clearSnapshot();
    this.practicalAuthoringPoller.stop();
    this.practicalAuthoring.clearProposal();
    this.practicalAuthoring
      .createOperation({
        challengeId,
        instruction,
        baseRevision,
        idempotencyKey,
        language: uiLang,
        draftFiles: frozenDraft,
      })
      .subscribe({
        next: operation => {
          if (!this.isCopilotContextCurrent(challengeId, attempt, userId)) return;
          this.copilotPendingStart = null;
          this.copilotGenerationOperationId = operation.operationId;
          this.trackCopilotOperation(operation);
          this.observeCopilotOperation(operation);
        },
        error: (failure: unknown) => {
          if (!this.isCopilotContextCurrent(challengeId, attempt, userId)) return;
          const error = toPracticalAuthoringError(failure, 'POST practical authoring operation');
          this.copilotPhase.set('failed');
          if (this.isAmbiguous(error)) {
            this.copilotError.set(
              this.i18n.t('practicalAuthoringCopilot.outcome.creationUncertain'),
            );
            return;
          }
          this.copilotPendingStart = null;
          this.copilotError.set(this.copilotErrorKey(error));
        },
      });
  }

  /** Includes or excludes one proposed file from the ACCEPT subset. */
  toggleCopilotChange(path: string): void {
    this.setCopilotChange(path, !this.copilotSelectedPaths().has(path));
  }

  /** Sets whether one proposed file is included in the ACCEPT subset. */
  setCopilotChange(path: string, included: boolean): void {
    if (!this.copilotSelectable()) return;
    this.copilotSelectedPaths.update(selected => {
      const next = new Set(selected);
      if (included) next.add(path);
      else next.delete(path);
      return next;
    });
  }

  /** Includes every proposed file in the ACCEPT subset. */
  selectAllCopilotChanges(): void {
    if (!this.copilotSelectable()) return;
    this.copilotSelectedPaths.set(
      new Set((this.copilotProposal()?.operations ?? []).map(change => change.path)),
    );
  }

  /** Clears the ACCEPT subset without touching the draft. */
  clearCopilotChanges(): void {
    this.copilotSelectedPaths.set(new Set());
  }

  /**
   * Validates the selected subset against the generating snapshot and the
   * current draft, sends the ACCEPT decision and applies the confirmed
   * operations locally. It never saves.
   * @param paths proposal paths chosen by the professor
   */
  async acceptCopilotProposal(paths: readonly string[]): Promise<void> {
    const proposal = this.copilotProposal();
    if (!proposal || this.copilotPhase() !== 'ready') return;
    // Reviewing a recovered proposal must not depend on the generation gate: a
    // cohort that stops authoring or a metadata refresh does not cancel a
    // decision the backend already holds. The pre-POST validation below is the
    // authority on whether the selected bytes can be applied.
    const blocked = this.copilotDecisionBlockedReason();
    if (blocked) {
      this.copilotError.set(blocked);
      return;
    }
    const challengeId = this.challengeId();
    const userId = this.auth.currentUser()?.id ?? null;
    const attempt = this.copilotAttempt;
    const draftBefore = this.draftFiles();
    let validation;
    try {
      validation = await validateAuthoringAcceptance(
        proposal.operations,
        paths,
        draftBefore,
        this.copilotGenerationBaseFiles ?? this.baseline(),
      );
    } catch {
      // Hashing must never leave the click without an answer. The safe SHA-256
      // fallback covers insecure contexts; anything else is reported here.
      this.copilotError.set(this.i18n.t('practicalAuthoringCopilot.failure.validationUnavailable'));
      return;
    }
    if (!this.isCopilotContextCurrent(challengeId, attempt, userId)) return;
    if (this.draftFiles() !== draftBefore || this.copilotProposal() !== proposal) {
      if (this.copilotProposal() === proposal) {
        this.copilotError.set(this.i18n.t('practicalAuthoringCopilot.failure.draftChanged'));
      }
      return;
    }
    if (!validation.ok) {
      this.copilotError.set(this.failureText(validation.failures));
      return;
    }
    if (this.copilotPhase() !== 'ready') return;
    const stillBlocked = this.copilotDecisionBlockedReason();
    if (stillBlocked) {
      this.copilotError.set(stillBlocked);
      return;
    }
    const context = this.captureDecisionContext(proposal, paths);
    this.copilotPhase.set('deciding');
    this.copilotError.set('');
    this.copilotStatus.set('');
    try {
      const response = await firstValueFrom(
        this.practicalAuthoring.decideProposal({
          challengeId: context.challengeId,
          proposalId: context.proposalId,
          decision: 'ACCEPT',
          acceptedPaths: paths,
        }),
      );
      await this.applyCopilotAcceptance(response, proposal, context);
    } catch (failure) {
      this.handleDecisionFailure(failure, context);
    }
  }

  /**
   * Explains why recording a decision is not possible right now. It keeps the
   * permission, both explicit course flags, repository source, conflicts and
   * in-flight save guards binding for the mutation. The dirty-draft condition is
   * deliberately excluded: it is a generation prerequisite, while acceptance
   * protects the user's bytes by revalidating every selected path and by
   * preserving the unselected files of the current draft.
   * @returns the translated reason shown in the panel, or null when it may proceed
   */
  private copilotDecisionBlockedReason(): string | null {
    this.i18n.lang();
    if (!this.permissions.can('authorChallenges')) {
      return this.i18n.t('practicalAuthoringCopilot.gate.forbidden');
    }
    const challenge = this.service.challenge;
    if (challenge.isLoading() || !challenge.hasValue()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    const detail = challenge.value();
    if (challenge.error() || detail?.id !== this.challengeId()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (
      this.provisioning.status() !== 'READY' ||
      this.seededSource() !== 'REPOSITORY' ||
      this.verifyingBaseline() ||
      this.verifyFailed()
    ) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (
      !this.filesResource.hasValue() ||
      this.filesResource.isLoading() ||
      this.filesResource.error() ||
      this.seededFor() !== this.challengeId()
    ) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    const cohortId = this.calibrationCourseId();
    if (!detail.courseCohortId || !cohortId || detail.courseCohortId !== cohortId) {
      return this.i18n.t('practicalAuthoringCopilot.gate.authoringDisabled');
    }
    if (this.calibrationMembership.isLoading() || this.course.isLoading()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (this.calibrationMembership.error() || this.course.error()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.authoringDisabled');
    }
    if (!this.calibrationMembership.hasValue() || !this.course.hasValue()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.preparing');
    }
    if (!this.calibrationCanWrite()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.forbidden');
    }
    // Both `aiEnabled` and `authoringEnabled` must be the literal true.
    if (!this.copilotAuthoringAvailable()) {
      return this.i18n.t('practicalAuthoringCopilot.gate.authoringDisabled');
    }
    if (this.conflictPaths().length) {
      return this.i18n.t('practicalAuthoringCopilot.gate.conflicts');
    }
    if (this.saving() || (this.rubricTab()?.saving() ?? false)) {
      return this.i18n.t('practicalAuthoringCopilot.gate.draftDirty');
    }
    return null;
  }

  /** Records a REJECT decision without touching the draft. */
  async rejectCopilotProposal(): Promise<void> {
    const proposal = this.copilotProposal();
    if (!proposal || this.copilotPhase() !== 'ready') return;
    const context = this.captureDecisionContext(proposal, []);
    this.copilotPhase.set('deciding');
    this.copilotError.set('');
    this.copilotStatus.set('');
    try {
      const response = await firstValueFrom(
        this.practicalAuthoring.decideProposal({
          challengeId: context.challengeId,
          proposalId: context.proposalId,
          decision: 'REJECT',
          acceptedPaths: [],
        }),
      );
      if (
        !this.isCopilotContextCurrent(context.challengeId, context.editorGeneration, context.userId)
      ) {
        return;
      }
      if (
        response.challengeId !== context.challengeId ||
        response.proposalId !== context.proposalId ||
        response.status !== 'REJECTED'
      ) {
        this.copilotPhase.set('uncertain');
        return;
      }
      this.copilotProposal.set(null);
      this.copilotPhase.set('rejected');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.rejected'));
      this.copilotDecisionContext = null;
      this.copilotPreviewPath.set(null);
      this.practicalAuthoring.clearProposal();
      this.clearCopilotSnapshotState();
      this.clearCopilotTracking(context.challengeId, context.userId);
    } catch (failure) {
      this.handleDecisionFailure(failure, context);
    }
  }

  /** Reads the decided proposal again after a lost response, only to inform; it never applies. */
  consultCopilotDecision(): void {
    const context = this.copilotDecisionContext;
    if (
      !context ||
      this.copilotPhase() !== 'uncertain' ||
      this.copilotConsulting() ||
      !this.isCopilotContextCurrent(context.challengeId, context.editorGeneration, context.userId)
    ) {
      return;
    }
    this.copilotConsulting.set(true);
    this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.uncertain.consulting'));
    this.practicalAuthoring.selectProposal(context.challengeId, context.proposalId);
    this.practicalAuthoring.reloadProposal();
  }

  /** Clears every copilot state and invalidates responses from the previous editor context. */
  private resetCopilot(): void {
    this.practicalAuthoringPoller.stop();
    this.practicalAuthoring.clearProposal();
    this.copilotAttempt += 1;
    this.copilotPhase.set('idle');
    this.copilotProposal.set(null);
    this.copilotStatus.set('');
    this.copilotError.set('');
    this.copilotConsulting.set(false);
    this.copilotConfirmed.set(false);
    this.copilotPendingStart = null;
    this.copilotDecisionContext = null;
    this.copilotPreviewPath.set(null);
    this.copilotSelectedPaths.set(new Set());
    this.lastSelectionProposalId = null;
    this.copilotRecoveryStarted = false;
    this.copilotDiscoveryTarget.set(null);
    this.copilotRecoveryTarget.set(null);
    this.copilotRecoveryStep.set(null);
    this.copilotRecoveryPending.set(false);
    this.copilotRecoveryFailed.set(false);
    this.clearCopilotSnapshotState();
    this.practicalAuthoring.clearPendingProposal();
    this.practicalAuthoring.clearOperation();
  }

  private observeCopilotOperation(operation: PracticalAuthoringOperation): void {
    this.practicalAuthoringPoller.observe(operation);
    this.applyCopilotOperation(operation);
  }

  private applyCopilotOperation(operation: PracticalAuthoringOperation): void {
    if (operation.challengeId !== this.challengeId()) return;
    if (isPracticalAuthoringOperationActive(operation.status)) {
      this.copilotPhase.set('active');
      this.copilotStatus.set('');
      return;
    }
    if (operation.status === 'READY' && operation.proposalId) {
      this.copilotPhase.set('active');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.loadingProposal'));
      const ownGeneration = this.copilotGenerationOperationId === operation.operationId;
      this.startCopilotSnapshotProof({
        challengeId: operation.challengeId,
        operationId: operation.operationId,
        baseRevision: operation.baseRevision,
        snapshotSha256: operation.snapshotSha256,
        frozenFiles: ownGeneration ? (this.copilotGenerationBaseFiles ?? undefined) : undefined,
      });
      this.practicalAuthoring.selectProposal(operation.challengeId, operation.proposalId);
      return;
    }
    this.clearCopilotSnapshotState();
    this.clearCopilotTracking(operation.challengeId, this.auth.currentUser()?.id ?? null);
    if (operation.status === 'FAILED') {
      this.copilotPhase.set('failed');
      this.copilotError.set(this.copilotErrorTextForCode(operation.errorCode));
      return;
    }
    if (operation.status === 'CANCELLED') {
      this.copilotPhase.set('idle');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.cancelled'));
      return;
    }
    this.copilotPhase.set('expired');
    this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
  }

  private async applyCopilotAcceptance(
    response: PracticalAuthoringProposal,
    proposal: PracticalAuthoringProposal,
    context: CopilotDecisionContext,
  ): Promise<void> {
    if (
      !this.isCopilotContextCurrent(context.challengeId, context.editorGeneration, context.userId)
    ) {
      return;
    }
    // Compare against the draft captured immediately before the decision POST: any
    // edit during the request (selected or not) is a confirmed read-only recovery.
    if (
      this.draftFiles() !== context.draftFiles ||
      this.baseline() !== context.savedBaselineFiles
    ) {
      this.showConfirmedAcceptance(
        response,
        this.i18n.t('practicalAuthoringCopilot.failure.confirmedDraftChanged'),
      );
      return;
    }
    const draftAtDecision = context.draftFiles;
    const requestedContext: AuthoringContextSnapshot = {
      challengeId: context.challengeId,
      operationId: context.operationId,
      proposalId: context.proposalId,
      userId: context.userId,
      editorGeneration: context.editorGeneration,
    };
    const currentContext: AuthoringContextSnapshot = {
      challengeId: this.challengeId(),
      operationId: context.operationId,
      proposalId: context.proposalId,
      userId: this.auth.currentUser()?.id ?? null,
      editorGeneration: this.copilotAttempt,
    };
    const expectation: AcceptDecisionExpectation = {
      challengeId: context.challengeId,
      operationId: context.operationId,
      proposalId: context.proposalId,
      selectedPaths: context.selectedPaths,
      proposalChanges: proposal.operations,
      draftFiles: draftAtDecision,
      baselineFiles: context.generationFiles,
      requestedContext,
      currentContext,
    };
    const result = await applyAcceptedDecision(response, expectation);
    if (
      !this.isCopilotContextCurrent(context.challengeId, context.editorGeneration, context.userId)
    ) {
      return;
    }
    if (this.draftFiles() !== draftAtDecision || this.baseline() !== context.savedBaselineFiles) {
      this.showConfirmedAcceptance(
        response,
        this.i18n.t('practicalAuthoringCopilot.failure.confirmedDraftChanged'),
      );
      return;
    }
    if (result.kind === 'context-changed') return;
    if (result.kind === 'invalid') {
      this.showConfirmedAcceptance(response, this.failureText(result.failures));
      return;
    }
    this.draftFiles.set(result.files.map(file => ({ path: file.path, content: file.content })));
    this.openPaths.update(paths =>
      paths.filter(path => result.files.some(file => file.path === path)),
    );
    if (!this.openPaths().includes(this.selectedPath() ?? '')) {
      this.selectedPath.set(this.openPaths()[0] ?? null);
    }
    this.saveError.set('');
    this.persistDraft();
    this.copilotProposal.set(null);
    this.copilotPhase.set('accepted');
    this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.accepted'));
    this.copilotError.set('');
    this.copilotDecisionContext = null;
    this.copilotPreviewPath.set(null);
    this.copilotSelectedPaths.set(new Set());
    this.practicalAuthoring.clearProposal();
    this.clearCopilotSnapshotState();
    this.clearCopilotTracking(context.challengeId, context.userId);
  }

  /**
   * The server confirmed the ACCEPT but the local draft no longer matches, so the
   * change is shown read-only: a second decision would be rejected and applying
   * it would overwrite the current buffer.
   */
  private showConfirmedAcceptance(response: PracticalAuthoringProposal, error: string): void {
    this.copilotProposal.set(response.challengeId === this.challengeId() ? response : null);
    this.copilotConfirmed.set(true);
    this.copilotPhase.set('uncertain');
    this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.uncertain.consultedAccepted'));
    this.copilotError.set(error);
    this.copilotConsulting.set(false);
  }

  private handleDecisionFailure(failure: unknown, context: CopilotDecisionContext): void {
    if (
      !this.isCopilotContextCurrent(context.challengeId, context.editorGeneration, context.userId)
    ) {
      return;
    }
    const error = toPracticalAuthoringError(failure, 'POST practical authoring decision');
    if (this.isAmbiguous(error) || error.code === 'authoring_proposal_decided') {
      this.copilotPhase.set('uncertain');
      this.copilotError.set('');
      this.copilotStatus.set('');
      return;
    }
    if (error.code === 'authoring_proposal_expired' || error.status === 410) {
      this.copilotPhase.set('expired');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
      this.copilotProposal.set(null);
      this.copilotDecisionContext = null;
      this.clearCopilotTracking(context.challengeId, context.userId);
      return;
    }
    if (error.code === 'stale_authoring_proposal') {
      this.copilotPhase.set('stale');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.stale'));
      this.copilotProposal.set(null);
      this.copilotDecisionContext = null;
      this.clearCopilotTracking(context.challengeId, context.userId);
      return;
    }
    this.copilotPhase.set('ready');
    this.copilotError.set(this.copilotErrorKey(error));
  }

  private applyConsultedProposal(proposal: PracticalAuthoringProposal): void {
    const context = this.copilotDecisionContext;
    if (!context) return;
    if (
      proposal.challengeId !== context.challengeId ||
      proposal.proposalId !== context.proposalId ||
      proposal.operationId !== context.operationId ||
      !this.isCopilotContextCurrent(context.challengeId, context.editorGeneration, context.userId)
    ) {
      return;
    }
    this.copilotConsulting.set(false);
    // A consulted GET returns the original change set even after an ACCEPT: it is never the
    // confirmed response, so the read-only hint must not claim server-confirmed content.
    this.copilotConfirmed.set(false);
    this.copilotProposal.set(proposal);
    if (proposal.status === 'PENDING_REVIEW') {
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.uncertain.consultedPending'));
      return;
    }
    if (proposal.status === 'ACCEPTED') {
      // The GET returns the original change set, never the accepted subset: it is only
      // informational and must not be presented as confirmed content.
      this.copilotStatus.set(
        this.i18n.t('practicalAuthoringCopilot.uncertain.consultedAcceptedReadOnly'),
      );
      return;
    }
    if (proposal.status === 'REJECTED') {
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.uncertain.consultedRejected'));
      this.clearCopilotTracking(context.challengeId, context.userId);
      return;
    }
    if (proposal.status === 'STALE') {
      this.copilotPhase.set('stale');
      this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.stale'));
      this.clearCopilotTracking(context.challengeId, context.userId);
      return;
    }
    this.copilotPhase.set('expired');
    this.copilotStatus.set(this.i18n.t('practicalAuthoringCopilot.outcome.expired'));
    this.clearCopilotTracking(context.challengeId, context.userId);
  }

  private captureDecisionContext(
    proposal: PracticalAuthoringProposal,
    selectedPaths: readonly string[],
  ): CopilotDecisionContext {
    const context = {
      challengeId: this.challengeId(),
      operationId: proposal.operationId,
      proposalId: proposal.proposalId,
      userId: this.auth.currentUser()?.id ?? null,
      editorGeneration: this.copilotAttempt,
      selectedPaths: [...selectedPaths],
      draftFiles: this.draftFiles(),
      generationFiles: this.copilotGenerationBaseFiles ?? this.baseline(),
      savedBaselineFiles: this.baseline(),
    };
    this.copilotDecisionContext = context;
    return context;
  }

  private isCopilotContextCurrent(
    challengeId: string,
    attempt: number,
    userId: string | null,
  ): boolean {
    return (
      !this.destroyRef.destroyed &&
      this.challengeId() === challengeId &&
      this.copilotAttempt === attempt &&
      (this.auth.currentUser()?.id ?? null) === userId
    );
  }

  /**
   * Tells whether a consulted proposal belongs to the decision being consulted, so a late
   * reply from another proposal or operation never updates the current panel.
   * @param proposal proposal read by the manual consult
   * @returns true when its ids match the captured decision context
   */
  private isCurrentConsultation(proposal: PracticalAuthoringProposal): boolean {
    const context = this.copilotDecisionContext;
    return (
      !!context &&
      proposal.challengeId === context.challengeId &&
      proposal.proposalId === context.proposalId &&
      proposal.operationId === context.operationId
    );
  }

  private isAmbiguous(error: PracticalAuthoringError): boolean {
    return error.status === 0 || error.status >= 500;
  }

  private copilotErrorKey(error: PracticalAuthoringError): string {
    return this.copilotErrorTextForCode(error.code);
  }

  private copilotErrorTextForCode(code: string | null | undefined): string {
    return code && (PRACTICAL_AUTHORING_ERROR_CODES as readonly string[]).includes(code)
      ? this.i18n.t(`practicalAuthoringCopilot.error.${code}`)
      : this.i18n.t('practicalAuthoringCopilot.error.generic');
  }

  private failureText(failures: readonly AuthoringAcceptanceFailure[]): string {
    const first = failures[0];
    if (!first) return this.i18n.t('practicalAuthoringCopilot.failure.emptySelection');
    const camel = first.code.replace(/-([a-z])/g, (_, letter: string) => letter.toUpperCase());
    return this.i18n.t(`practicalAuthoringCopilot.failure.${camel}`, {
      path: first.path ?? '',
    });
  }

  /**
   * Commits the working copy to the challenge branch and syncs the template.
   * @param onSettled called once with whether the sync succeeded; not called when nothing is sent
   */
  save(onSettled?: (saved: boolean) => void): void {
    if (!this.canSave()) {
      onSettled?.(false);
      return;
    }
    if (this.holdForStarterOnly(() => this.save(onSettled))) return;
    this.openSavePrompt(onSettled);
  }

  /**
   * Holds a file save while a component added to the draft still scores only with its starter test,
   * which always passes, and asks the author first. Confirming runs the same save again.
   * @param proceed the save to run once the author confirms
   * @returns whether the save was held
   */
  private holdForStarterOnly(proceed: () => void): boolean {
    if (this.starterOnlyAccepted || !this.canSave()) return false;
    const names = this.starterOnlyComponents();
    if (names.length === 0) return false;
    this.savePromptOpen.set(false);
    this.starterOnlyProceed = proceed;
    this.starterOnlyConfirm.set(names);
    return true;
  }

  /** Saves anyway: the held save runs through its usual steps, commit message included. */
  confirmStarterOnlySave(): void {
    const proceed = this.starterOnlyProceed;
    this.starterOnlyProceed = null;
    this.starterOnlyConfirm.set(null);
    if (!proceed) return;
    this.starterOnlyAccepted = true;
    try {
      proceed();
    } finally {
      this.starterOnlyAccepted = false;
    }
  }

  /** Drops the held save: nothing is saved. */
  cancelStarterOnlySave(): void {
    this.starterOnlyProceed = null;
    this.starterOnlyConfirm.set(null);
  }

  /**
   * Commits one captured save. The message, files and deletions are frozen before the request, so
   * editing the draft while a 202 validation runs cannot change what the continuation sends.
   * @param commitMessage message captured when the save was confirmed
   * @param onSettled called once with whether the sync succeeded
   */
  private saveWithMessage(commitMessage: string, onSettled?: (saved: boolean) => void): void {
    if (!this.canSave()) return;
    this.feedbackAction.set('save');
    const request: SaveRequest = {
      commitMessage,
      challengeId: this.challengeId(),
      token: ++this.saveToken,
    };
    this.saving.set(true);
    this.saveError.set('');
    this.gitAuthoringError.set(false);
    if (!this.service.holdsRepositoryRefs()) {
      // The repository is ready but the editor never read its refs (a snapshot baseline whose
      // verification failed, or a read without ref headers): a save with them is always
      // rejected, so read the current template first.
      this.saveOnCurrentBaseline(request, onSettled);
      return;
    }
    this.sendTemplateSync(request, onSettled);
  }

  /**
   * Reads the current template, incorporates it and only then saves. When the read changes the
   * baseline the professor reviews the merged copy (or its conflicts) before saving again.
   */
  private saveOnCurrentBaseline(request: SaveRequest, onSettled?: (saved: boolean) => void): void {
    const id = this.challengeId();
    this.service
      .readTemplateBaseline(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: read => {
          if (id !== this.challengeId()) return this.settleSave(false, onSettled);
          const result = this.incorporateBaseline(read);
          if (!this.service.holdsRepositoryRefs()) {
            this.failSave('practicalAuthoringV2.saveRefsUnavailable', onSettled);
          } else if (result.baselineChanged) {
            this.saveMessage.set(() => this.i18n.t(this.baselineChangedKey(result)));
            this.settleSave(false, onSettled);
          } else {
            this.sendTemplateSync(request, onSettled);
          }
        },
        error: () => {
          this.verifyFailed.set(true);
          this.failSave('practicalAuthoringV2.saveError', onSettled);
        },
      });
  }

  /**
   * Sends the working copy with the adopted refs.
   * @param retryStaleRefs whether a stale-refs rejection over an unchanged template is sent again
   */
  private sendTemplateSync(
    request: SaveRequest,
    onSettled?: (saved: boolean) => void,
    retryStaleRefs = true,
  ): void {
    if (this.isBugFixing())
      this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.validatingSave'));
    const savedFiles = this.draftFiles().map(file => ({ ...file }));
    const deletedPaths = this.baseline()
      .filter(file => !savedFiles.some(draft => draft.path === file.path))
      .map(file => file.path);
    this.service
      .syncTemplate(
        savedFiles.map(file => ({ path: file.path, content: file.content })),
        deletedPaths,
        request.commitMessage,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => {
          if (request.challengeId !== this.challengeId()) {
            if (this.saveToken === request.token) this.saving.set(false);
            return;
          }
          this.baseline.set(savedFiles);
          this.conflictPaths.set([]);
          this.clearDraft();
          this.refreshBaselineAfterSave(this.challengeId());
          this.completeSave(result.commitSha, onSettled);
        },
        error: (failure: unknown) => {
          if (request.challengeId !== this.challengeId()) {
            if (this.saveToken === request.token) this.saving.set(false);
            return;
          }
          if (this.isProvisioningRefusal(failure)) {
            // The repository is still being created: not a failure, the draft stays local.
            this.provisioning.markProvisioning(
              this.challengeId(),
              this.retryAfterSeconds(failure.retryAfter),
            );
            this.saveMessage.set(() => this.i18n.t('challengeProvisioning.saveRefused'));
            this.saving.set(false);
            onSettled?.(false);
            return;
          }
          if (this.isRepositoryConflict(failure)) {
            // Someone (or an earlier save whose answer was lost) moved the template: catch up.
            this.recoverFailedSave(
              request,
              'practicalAuthoringV2.saveConflict',
              onSettled,
              retryStaleRefs,
            );
            return;
          }
          if (this.mayHaveCommitted(failure)) {
            // The gateway gave up but the backend may still have committed: the refs the editor
            // holds would then be stale, so read the template again before anything else.
            this.recoverFailedSave(request, 'practicalAuthoringV2.saveError', onSettled);
            return;
          }
          const gitFailure = this.isGitAuthoringFailure(failure);
          this.gitAuthoringError.set(gitFailure);
          const problem = gitFailure
            ? null
            : this.isRefactoring()
              ? (refactoringSaveRequestProblem(failure) ??
                bugFixSaveRequestProblem(failure, savedFiles))
              : bugFixSaveRequestProblem(failure, savedFiles);
          this.failSave(
            problem ??
              (gitFailure
                ? 'challengeForm.errors.gitNotConfigured'
                : 'practicalAuthoringV2.saveError'),
            onSettled,
            bugFixRequestProblemParams(failure, savedFiles),
          );
        },
      });
  }

  /**
   * Remembers that a commit landed in this session and, once, reads whether the challenge is a published practical
   * one, so leaving can publish its new revision. The read is quiet: without its answer nothing is published.
   */
  private noteCommit(): void {
    this.committedInSession.set(true);
    const id = this.challengeId();
    if (this.publishedRead || !id) return;
    this.publishedRead = true;
    // error-toast-exempt: only decides whether leaving publishes the revision; without it nothing is published.
    this.challengesCatalog
      .getChallenge(id, { context: new HttpContext().set(SKIP_ERROR_TOAST, true) })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: challenge =>
          this.publishedPractical.set(
            challenge.type === 'PRACTICAL' && challenge.status === 'PUBLISHED',
          ),
        error: () => this.publishedPractical.set(false),
      });
  }

  /** Refreshes what a landed save affects and reports it. */
  private completeSave(commitSha: string | undefined, onSettled?: (saved: boolean) => void): void {
    this.savedContent.set(true);
    this.noteCommit();
    const savedChallengeId = this.challengeId();
    if (savedChallengeId) markPracticalContentSaved(savedChallengeId);
    // The resource is shared by every page instance: keep it fresh so a later visit does not
    // seed from the pre-save files. The editor refs come from the baseline read, never from it.
    this.filesResource.reload();
    this.service.contentStatus.reload();
    // The published revision only advances with the save; refresh it before offering the copilot
    // a base revision for its next suggestion.
    this.copilotMetadataRefreshing.set(true);
    this.service.challenge.reload();
    // Each save of a bug-fixing template runs its tests against the original code again.
    if (this.isBugFixing()) this.awaitNewBaseline(commitSha);
    this.service.bugFixBaseline.reload();
    // Each save of a refactoring template validates the starter again and freezes its metrics.
    if (this.isRefactoring()) {
      this.awaitNewRefactoringBaseline(commitSha);
      this.service.clearRefactoringPreview();
    }
    this.service.refactoringBaseline.reload();
    this.clearComponentUndo();
    this.componentAdd.refresh();
    this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.saved'));
    this.settleSave(true, onSettled);
  }

  /**
   * Re-reads the template after a save that was rejected as stale or whose answer was lost, and
   * re-bases the working copy on it without discarding any edit. When the repository already
   * holds the whole working copy the save did land; otherwise the professor reviews the merged
   * copy (paths changed on both sides go to the conflict panel) and saves again.
   * @param request the captured save being recovered
   * @param failureKey message shown when the working copy is still unsaved
   * @param resend whether to send the save again, once, when only the refs were stale
   */
  private recoverFailedSave(
    request: SaveRequest,
    failureKey: string,
    onSettled?: (saved: boolean) => void,
    resend = false,
  ): void {
    const id = this.challengeId();
    this.service
      .readTemplateBaseline(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: read => {
          if (id !== this.challengeId()) return this.settleSave(false, onSettled);
          const result = this.incorporateBaseline(read);
          if (!this.isDirty()) {
            this.clearDraft();
            this.completeSave(undefined, onSettled);
            return;
          }
          if (resend && !result.baselineChanged && this.service.holdsRepositoryRefs()) {
            // Same content, current refs: the rejection was only about the refs the editor held.
            this.sendTemplateSync(request, onSettled, false);
            return;
          }
          this.persistDraft();
          this.failSave(
            result.conflictingPaths.length ? 'practicalAuthoringV2.saveConflict' : failureKey,
            onSettled,
          );
        },
        error: () => {
          this.verifyFailed.set(true);
          this.failSave(failureKey, onSettled);
        },
      });
  }

  /**
   * Installs a template read as the editor baseline together with its refs, re-basing the
   * working copy on it. Paths changed on both sides keep the local version and are listed for
   * review.
   * @param read template files and the refs they were served at
   * @returns the reconciliation applied
   */
  private incorporateBaseline(read: TemplateBaselineRead): BaselineReconciliation {
    const result = reconcileBaseline(this.baseline(), read.files, this.draftFiles());
    const paths = new Set(result.files.map(file => file.path));
    this.baseline.set(read.files.map(file => ({ ...file })));
    // The refs are adopted with the files they were read with, which are now incorporated.
    this.service.adoptBaselineRefs(read.refs);
    this.draftFiles.set(result.files);
    this.openPaths.update(open => open.filter(path => paths.has(path)));
    const selected = this.selectedPath();
    if (selected && !paths.has(selected)) this.selectedPath.set(this.openPaths()[0] ?? null);
    this.verifyFailed.set(false);
    if (result.baselineChanged) {
      this.conflictPaths.set(result.conflictingPaths);
      // The repository moved under the draft: a snapshot of the old files no longer describes it.
      this.clearComponentUndo();
    }
    return result;
  }

  private baselineChangedKey(result: BaselineReconciliation): string {
    return result.conflictingPaths.length
      ? 'practicalAuthoringV2.saveConflict'
      : 'challengeProvisioning.baselineUpdated';
  }

  private failSave(
    key: string,
    onSettled?: (saved: boolean) => void,
    params?: BugFixRequestProblemParams,
  ): void {
    this.saveMessage.set(() => this.i18n.t(key, params));
    this.saveError.set(this.i18n.t(key, params));
    this.settleSave(false, onSettled);
  }

  private settleSave(saved: boolean, onSettled?: (saved: boolean) => void): void {
    this.saving.set(false);
    const asked = this.askExitAfterCommit;
    this.askExitAfterCommit = false;
    onSettled?.(saved);
    // Only a landed commit opened from Contenido asks; a failure keeps its own error and never
    // shows the dialog.
    if (saved && asked && this.opensFromContent()) this.postCommitOpen.set(true);
  }

  /** Whether the failure is the stable Git-authoring refusal the professor can fix from the profile. */
  private isGitAuthoringFailure(failure: unknown): boolean {
    return (
      failure instanceof ChallengeAuthoringWriteError &&
      (failure.code === 'PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED' ||
        failure.type?.endsWith('professor-git-not-configured') === true)
    );
  }

  /**
   * Reads what the repository serves after a save and incorporates it into the editor, so the
   * refs of the next save never get ahead of the files the editor holds. If another writer
   * committed in between, their changes are merged into the baseline and the working copy. When
   * the read fails the previous refs stay: the next save is rejected as stale instead of
   * overwriting content the editor never saw.
   */
  private refreshBaselineAfterSave(id: string): void {
    this.service
      .readTemplateBaseline(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: read => {
          if (id !== this.challengeId()) return;
          const result = this.incorporateBaseline(read);
          if (result.baselineChanged) {
            this.saveMessage.set(() => this.i18n.t('challengeProvisioning.baselineUpdated'));
            this.persistDraft();
          }
        },
        error: () => this.verifyFailed.set(true),
      });
  }

  private awaitNewBaseline(templateCommit?: string): void {
    this.previousBaselineId = this.service.bugFixBaseline.hasValue()
      ? (this.service.bugFixBaseline.value()?.baselineId ?? null)
      : null;
    this.expectedTemplateCommit.set(templateCommit);
    this.baselineTimedOut.set(false);
    this.awaitingBaseline.set(true);
  }

  private showBugFixNotice(notice: BugFixBaselineNotice): void {
    untracked(() =>
      this.toast.show(
        notice.kind,
        this.i18n.t(notice.titleKey),
        this.i18n.t(notice.detailKey, notice.params),
        notice.kind === 'error' ? 8000 : 6000,
      ),
    );
  }

  private pollBugFixRun<T>(resource: HttpResourceRef<T>, onCleanup: EffectCleanupRegisterFn): void {
    resource.isLoading();
    resource.error();
    if (resource.hasValue()) resource.value();
    const timer = setTimeout(() => resource.reload(), BUG_FIX_BASELINE_POLL_MS);
    onCleanup(() => clearTimeout(timer));
  }

  private matchesRequestedBaseline(): boolean {
    if (!this.awaitingBaseline()) return true;
    const baseline = this.service.bugFixBaseline.value();
    return (
      !!baseline &&
      baseline.baselineId !== this.previousBaselineId &&
      (!this.expectedTemplateCommit() ||
        baseline.templateCommitSha === this.expectedTemplateCommit())
    );
  }

  private awaitNewRefactoringBaseline(templateCommit?: string): void {
    this.previousRefactoringBaselineId = this.service.refactoringBaseline.hasValue()
      ? (this.service.refactoringBaseline.value()?.baselineId ?? null)
      : null;
    this.expectedRefactoringTemplateCommit.set(templateCommit);
    this.expectedRefactoringSourceHash.set(null);
    this.refactoringBaselineDelayed.set(false);
    this.refactoringBaselineSlow.set(false);
    this.announcedRefactoringBaseline = null;
    this.awaitingRefactoringBaseline.set(true);
    void refactoringSourceHash(this.draftFiles(), this.language()).then(hash => {
      if (!this.awaitingRefactoringBaseline()) return;
      if (this.expectedRefactoringTemplateCommit() !== templateCommit) return;
      this.expectedRefactoringSourceHash.set(hash);
    });
  }

  private showRefactoringNotice(notice: RefactoringBaselineNotice): void {
    untracked(() =>
      this.toast.show(
        notice.kind,
        this.i18n.t(notice.titleKey),
        this.i18n.t(notice.detailKey, notice.params),
        notice.kind === 'error' ? 8000 : 6000,
      ),
    );
  }

  private pollRefactoringRun<T>(
    resource: HttpResourceRef<T>,
    onCleanup: EffectCleanupRegisterFn,
    slow = false,
  ): void {
    resource.isLoading();
    resource.error();
    if (resource.hasValue()) resource.value();
    const timer = setTimeout(
      () => resource.reload(),
      slow ? REFACTORING_BASELINE_SLOW_POLL_MS : REFACTORING_BASELINE_POLL_MS,
    );
    onCleanup(() => clearTimeout(timer));
  }

  private matchesRequestedRefactoringBaseline(): boolean {
    if (!this.awaitingRefactoringBaseline()) return true;
    const baseline = this.service.refactoringBaseline.value();
    if (!baseline) return false;
    const expectedHash = this.expectedRefactoringSourceHash();
    if (expectedHash && baseline.sourceHash) {
      const testsCommit = this.templateTestsSha();
      const headerCaughtUp = !this.expectedRefactoringTemplateCommit();
      return (
        baseline.sourceHash === expectedHash &&
        (!headerCaughtUp ||
          !testsCommit ||
          !baseline.testsCommitSha ||
          baseline.testsCommitSha === testsCommit)
      );
    }
    // Without the identity hash, the run is current only when it is a new run of the saved
    // template; an old run with the same id can still belong to the previous save.
    if (baseline.baselineId === this.previousRefactoringBaselineId) return false;
    const expectedCommit = this.expectedRefactoringTemplateCommit();
    return !expectedCommit || baseline.templateCommitSha === expectedCommit;
  }

  private isProvisioningRefusal(error: unknown): error is ChallengeAuthoringWriteError {
    return (
      error instanceof ChallengeAuthoringWriteError &&
      error.status === 409 &&
      !!error.type?.endsWith(CHALLENGE_PROVISIONING_PROBLEM)
    );
  }
  private isRepositoryConflict(error: unknown): boolean {
    return (
      error instanceof ChallengeAuthoringWriteError &&
      error.status === 409 &&
      (error.code === TEMPLATE_REPOSITORY_CONFLICT_CODE ||
        !!error.type?.endsWith(TEMPLATE_REPOSITORY_CONFLICT_PROBLEM))
    );
  }
  /** A gateway timeout or a lost connection says nothing about whether the commit landed. */
  private mayHaveCommitted(error: unknown): boolean {
    return (
      error instanceof ChallengeAuthoringWriteError && (error.status === 0 || error.status >= 500)
    );
  }
  private retryAfterSeconds(header: string | undefined): number | undefined {
    const seconds = Number(header);
    return header && Number.isFinite(seconds) ? seconds : undefined;
  }
  private matchesServerSnapshot(
    draftPaths: readonly string[],
    originalFiles: readonly WorkspaceFileDto[],
    serverFiles: readonly WorkspaceFileDto[],
  ): boolean {
    const serverPaths = new Set(serverFiles.map(file => file.path));
    const pathsMatch =
      draftPaths.length === serverPaths.size &&
      new Set(draftPaths).size === draftPaths.length &&
      draftPaths.every(path => serverPaths.has(path));
    const serverContentByPath = new Map(serverFiles.map(file => [file.path, file.content]));
    return (
      pathsMatch &&
      originalFiles.length === serverContentByPath.size &&
      new Set(originalFiles.map(file => file.path)).size === originalFiles.length &&
      originalFiles.every(file => serverContentByPath.get(file.path) === file.content)
    );
  }
  /**
   * Filters the conflict paths persisted with a draft to the ones still worth a
   * review: the path must still exist in the draft and still differ from the
   * restored baseline. A resolution (or a local deletion) drops it without ever
   * hiding a live conflict.
   * @param persisted conflict paths stored with the draft
   * @param draft files restored from the draft
   * @param baseline files the repository serves now
   * @returns the conflict paths to re-surface, sorted
   */
  private reviewableConflicts(
    persisted: readonly string[],
    draft: readonly WorkspaceFileDto[],
    baseline: readonly WorkspaceFileDto[],
  ): string[] {
    const baselineByPath = new Map(baseline.map(file => [file.path, file.content]));
    const draftByPath = new Map(draft.map(file => [file.path, file.content]));
    return [...new Set(persisted)]
      .filter(path => draftByPath.has(path) && draftByPath.get(path) !== baselineByPath.get(path))
      .sort();
  }
  closeFile(path: string): void {
    const index = this.openPaths().indexOf(path);
    if (index < 0) return;
    this.openPaths.update(paths => paths.filter(item => item !== path));
    if (this.selectedPath() === path) {
      this.selectedPath.set(this.openPaths()[Math.min(index, this.openPaths().length - 1)] ?? null);
    }
    afterNextRender(
      () => {
        const root = this.explorer()?.nativeElement.closest('.editor-layout');
        root
          ?.querySelector<HTMLButtonElement>('app-authoring-open-files button[aria-pressed="true"]')
          ?.focus();
        if (!this.openPaths().length) this.explorer()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  beginCreation(mode: 'file' | 'folder' | 'template', directory = ''): void {
    if (this.saving()) return;
    this.contextPoint.set(null);
    this.creationMode.set(mode);
    this.renameTarget.set(null);
    this.creationError.set('');
    this.creationDirectory.set(directory);
    this.newName.set(
      mode === 'template' ? this.fileName(this.templatePaths()[this.templateKind()]) : '',
    );
    this.focusCreationInput();
  }
  useRootCreationDirectory(): void {
    this.creationDirectory.set('');
    this.creationError.set('');
    this.focusCreationInput();
  }
  chooseTemplate(value: string): void {
    if (!(value in this.templatePaths())) return;
    const kind = value as AuthoringTemplate;
    this.templateKind.set(kind);
    this.newName.set(this.fileName(this.templatePaths()[kind]));
    this.creationError.set('');
  }
  cancelCreation(): void {
    this.creationMode.set(null);
    this.creationError.set('');
    this.explorer()?.nativeElement.focus();
  }
  beginRename(target: NonNullable<WorktreeContext['target']>): void {
    if (this.saving()) return;
    this.contextPoint.set(null);
    this.creationMode.set(null);
    this.renameTarget.set(target);
    this.creationError.set('');
    this.newName.set(this.fileName(target.path));
    this.focusCreationInput();
  }
  private focusCreationInput(): void {
    afterNextRender(
      () => this.creationForm()?.nativeElement.querySelector<HTMLInputElement>('input')?.focus(),
      { injector: this.injector },
    );
  }
  cancelEntryForm(): void {
    if (this.renameTarget()) {
      this.renameTarget.set(null);
      this.creationError.set('');
      this.explorer()?.nativeElement.focus();
      return;
    }
    this.cancelCreation();
  }
  submitEntry(event: Event): void {
    if (this.renameTarget()) this.renameEntry(event);
    else this.createEntry(event);
  }
  renameEntry(event?: Event): void {
    event?.preventDefault();
    const target = this.renameTarget();
    if (!target || this.saving()) return;
    const name = this.newName().trim();
    const parent = target.path.includes('/')
      ? target.path.slice(0, target.path.lastIndexOf('/'))
      : '';
    const path = parent ? `${parent}/${name}` : name;
    if (!isValidAuthoringPath(name) || !isValidAuthoringPath(path)) {
      this.creationError.set(this.i18n.t('practicalAuthoringV2.invalidPath'));
      return;
    }
    const replaces = (candidate: string): boolean =>
      candidate === target.path || (target.isFolder && candidate.startsWith(`${target.path}/`));
    if (
      path !== target.path &&
      this.draftFiles().some(
        file =>
          !replaces(file.path) &&
          (file.path.toLowerCase() === path.toLowerCase() ||
            file.path.toLowerCase().startsWith(`${path.toLowerCase()}/`) ||
            path.toLowerCase().startsWith(`${file.path.toLowerCase()}/`)),
      )
    ) {
      this.creationError.set(this.i18n.t('practicalAuthoringV2.pathExists'));
      return;
    }
    const renamed = this.draftFiles().map(file => ({
      ...file,
      path: replaces(file.path) ? `${path}${file.path.slice(target.path.length)}` : file.path,
    }));
    if (renamed.some(file => !validLanguageTestPath(file.path, this.language()))) {
      this.creationError.set(this.i18n.t('practicalAuthoringV2.invalidLanguageTestPath'));
      return;
    }
    if (path !== target.path && !this.riskMoveConfirmed) {
      const components = this.riskyComponentsOfDraft();
      const guarded = this.draftFiles().find(
        file => replaces(file.path) && isMoveGuarded(file.path, components),
      );
      const rule = guarded ? this.pathRisks().get(guarded.path) : undefined;
      if (guarded && rule) {
        this.riskMovePending.set(this.i18n.t(rule.messageKey));
        return;
      }
    }
    this.riskMoveConfirmed = false;
    this.draftFiles.set(renamed);
    this.openPaths.update(paths =>
      paths.map(openPath =>
        replaces(openPath) ? `${path}${openPath.slice(target.path.length)}` : openPath,
      ),
    );
    const selected = this.selectedPath();
    if (selected && replaces(selected))
      this.selectedPath.set(`${path}${selected.slice(target.path.length)}`);
    if (this.selectedFolder() && replaces(this.selectedFolder()))
      this.selectedFolder.set(`${path}${this.selectedFolder().slice(target.path.length)}`);
    this.renameTarget.set(null);
    this.creationError.set('');
    this.persistDraft();
    this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.renamed', { path }));
  }
  /** Runs the pending rename the professor confirmed on a protected file. */
  confirmRiskyMove(): void {
    this.riskMovePending.set(null);
    this.riskMoveConfirmed = true;
    this.renameEntry();
    this.riskMoveConfirmed = false;
  }
  private riskMoveConfirmed = false;
  beginDeletion(target: NonNullable<WorktreeContext['target']>): void {
    if (this.saving()) return;
    this.deleteTarget.set(target);
  }
  cancelDeletion(): void {
    this.deleteTarget.set(null);
  }
  confirmDeletion(): void {
    const target = this.deleteTarget();
    // The kit dialog closes itself before emitting `confirmed`; clear the target so a click that
    // lands while saving does not leave a closed dialog that `[open]="true"` can never reopen.
    if (!target || this.saving()) {
      this.deleteTarget.set(null);
      return;
    }
    const removes = (path: string): boolean =>
      path === target.path || (target.isFolder && path.startsWith(`${target.path}/`));
    const remainingFiles = this.draftFiles().filter(file => !removes(file.path));
    this.draftFiles.set(remainingFiles);
    this.openPaths.update(paths => paths.filter(path => !removes(path)));
    if (this.selectedPath() && removes(this.selectedPath()!))
      this.selectedPath.set(this.openPaths()[0] ?? null);
    if (this.selectedFolder() && removes(this.selectedFolder())) this.selectedFolder.set('');
    this.deleteTarget.set(null);
    this.contextTarget.set(undefined);
    this.persistDraft();
    this.saveMessage.set(() => this.i18n.t('practicalAuthoringV2.deleted', { path: target.path }));
    afterNextRender(() => this.explorer()?.nativeElement.focus(), { injector: this.injector });
  }
  startExplorerResize(event: PointerEvent, layout: HTMLElement): void {
    if (event.button !== 0) return;
    event.preventDefault();
    const resizer = event.currentTarget as HTMLElement;
    const startX = event.clientX;
    const startWidth = this.explorerWidth();
    const move = (pointerEvent: PointerEvent): void =>
      this.setExplorerWidth(startWidth + pointerEvent.clientX - startX, layout);
    const finish = (): void => {
      resizer.removeEventListener('pointermove', move);
      resizer.removeEventListener('pointerup', finish);
      resizer.removeEventListener('pointercancel', finish);
    };
    resizer.setPointerCapture(event.pointerId);
    resizer.addEventListener('pointermove', move);
    resizer.addEventListener('pointerup', finish);
    resizer.addEventListener('pointercancel', finish);
  }
  resizeExplorerWithKeyboard(event: KeyboardEvent): void {
    const step = 16;
    const layout = this.editorLayout()?.nativeElement;
    if (event.key === 'ArrowLeft') this.setExplorerWidth(this.explorerWidth() - step, layout);
    else if (event.key === 'ArrowRight') this.setExplorerWidth(this.explorerWidth() + step, layout);
    else if (event.key === 'Home') this.setExplorerWidth(224, layout);
    else if (event.key === 'End') this.setExplorerWidth(this.explorerMaximumWidth(layout), layout);
    else return;
    event.preventDefault();
  }
  private setExplorerWidth(candidate: number, layout?: HTMLElement): void {
    const maximum = this.explorerMaximumWidth(layout);
    this.explorerWidth.set(Math.min(Math.max(candidate, 224), maximum));
  }
  explorerMaximumWidth(layout = this.editorLayout()?.nativeElement): number {
    const rootFontSize = Number.parseFloat(getComputedStyle(document.documentElement).fontSize);
    const minimum = 14 * rootFontSize;
    const availableWidth = layout
      ? this.copilotOpen()
        ? layout.clientWidth - 20 * rootFontSize - this.copilotWidth() - 24
        : layout.clientWidth - 20 * rootFontSize
      : Infinity;
    return Math.min(35 * rootFontSize, Math.max(minimum, availableWidth));
  }
  toggleExplorer(): void {
    const collapsed = !this.explorerCollapsed();
    this.explorerCollapsed.set(collapsed);
    afterNextRender(
      () =>
        (collapsed
          ? this.editorLayout()?.nativeElement.querySelector<HTMLButtonElement>(
              'app-authoring-open-files button.explorer-toggle',
            )
          : this.explorer()?.nativeElement
        )?.focus(),
      { injector: this.injector },
    );
  }
  toggleCopilotPanel(): void {
    if (this.copilotOpen()) {
      const panel = this.editorLayout()?.nativeElement.querySelector('#authoring-copilot');
      const focusInside = !!panel && panel.contains(this.document.activeElement);
      this.copilotOpen.set(false);
      if (focusInside) {
        afterNextRender(() => this.focusCopilotToggle(), { injector: this.injector });
      }
      return;
    }
    this.copilotOpen.set(true);
    // Both side panels share the width: keep the explorer from squeezing Monaco.
    this.setExplorerWidth(this.explorerWidth());
  }
  private focusCopilotToggle(): void {
    this.editorLayout()?.nativeElement.querySelector<HTMLButtonElement>('.copilot-toggle')?.focus();
  }
  startCopilotResize(event: PointerEvent, layout: HTMLElement): void {
    if (event.button !== 0) return;
    event.preventDefault();
    const resizer = event.currentTarget as HTMLElement;
    const startX = event.clientX;
    const startWidth = this.copilotWidth();
    const move = (pointerEvent: PointerEvent): void =>
      this.setCopilotWidth(startWidth - (pointerEvent.clientX - startX), layout);
    const finish = (): void => {
      resizer.removeEventListener('pointermove', move);
      resizer.removeEventListener('pointerup', finish);
      resizer.removeEventListener('pointercancel', finish);
    };
    resizer.setPointerCapture(event.pointerId);
    resizer.addEventListener('pointermove', move);
    resizer.addEventListener('pointerup', finish);
    resizer.addEventListener('pointercancel', finish);
  }
  resizeCopilotWithKeyboard(event: KeyboardEvent): void {
    const step = 16;
    const layout = this.editorLayout()?.nativeElement;
    let candidate: number;
    switch (event.key) {
      case 'ArrowLeft':
        candidate = this.copilotWidth() + step;
        break;
      case 'ArrowRight':
        candidate = this.copilotWidth() - step;
        break;
      case 'Home':
        candidate = this.copilotMinimumWidth();
        break;
      case 'End':
        candidate = this.copilotMaximumWidth(layout);
        break;
      default:
        return;
    }
    event.preventDefault();
    this.setCopilotWidth(candidate, layout);
  }
  copilotMinimumWidth(): number {
    return Math.round(18 * this.rootFontSizePx());
  }
  copilotMaximumWidth(layout = this.editorLayout()?.nativeElement): number {
    const rootFontSize = this.rootFontSizePx();
    const minimum = 18 * rootFontSize;
    const editorMinimum = 20 * rootFontSize;
    const explorer = this.explorerHidden() ? 0 : this.explorerWidth() + 12;
    const available = layout
      ? layout.clientWidth - explorer - editorMinimum - 12
      : Number.POSITIVE_INFINITY;
    return Math.round(Math.min(40 * rootFontSize, Math.max(minimum, available)));
  }
  private setCopilotWidth(candidate: number, layout?: HTMLElement): void {
    const maximum = this.copilotMaximumWidth(layout);
    this.copilotWidth.set(
      Math.round(Math.min(Math.max(candidate, this.copilotMinimumWidth()), maximum)),
    );
  }
  private rootFontSizePx(): number {
    const size = Number.parseFloat(getComputedStyle(document.documentElement).fontSize);
    return Number.isFinite(size) && size > 0 ? size : 16;
  }
  createEntry(event?: Event): void {
    event?.preventDefault();
    const mode = this.creationMode();
    if (!mode || this.saving()) return;
    const name = this.cleanedCreationName();
    const path = this.resolvedCreationPath();
    if (!isValidAuthoringPath(name) || !isValidAuthoringPath(path)) {
      this.creationError.set(
        this.i18n.t(
          mode === 'folder'
            ? 'practicalAuthoringV2.invalidFolderPath'
            : 'practicalAuthoringV2.invalidPath',
        ),
      );
      return;
    }
    if (mode !== 'folder' && !validLanguageTestPath(path, this.language())) {
      this.creationError.set(this.i18n.t('practicalAuthoringV2.invalidLanguageTestPath'));
      return;
    }
    const files = this.draftFiles();
    if (
      files.some(
        file =>
          file.path.toLowerCase() === path.toLowerCase() ||
          file.path.toLowerCase().startsWith(`${path.toLowerCase()}/`) ||
          path.toLowerCase().startsWith(`${file.path.toLowerCase()}/`),
      )
    ) {
      this.creationError.set(this.i18n.t('practicalAuthoringV2.pathExists'));
      return;
    }
    const content =
      mode === 'template' ? buildAuthoringTemplate(this.templateKind(), path, this.language()) : '';
    if (content === null) {
      this.creationError.set(this.i18n.t('practicalAuthoringV2.invalidTemplatePath'));
      return;
    }
    const file = { path: mode === 'folder' ? `${path}/.gitkeep` : path, content };
    this.draftFiles.update(current => [...current, file]);
    this.creationMode.set(null);
    this.creationError.set('');
    this.persistDraft();
    this.saveMessage.set(() =>
      this.i18n.t(
        mode === 'folder'
          ? 'practicalAuthoringV2.folderCreated'
          : 'practicalAuthoringV2.fileCreated',
        { path },
      ),
    );
    if (mode === 'folder') this.selectedFolder.set(path);
    else this.selectFile(path);
  }
  /** Opens the critical file the professor confirmed, then closes the warning. */
  confirmRiskyFileOpen(): void {
    const pending = this.riskOpenPending();
    this.riskOpenPending.set(null);
    if (pending) this.selectFile(pending.path);
  }
  onTreeSelection(path: string): void {
    const risk = this.pathRisks().get(path);
    if (risk?.level === 'critical' && !this.openPaths().includes(path)) {
      const confirm = `practicalAuthoringV2.risk.confirm.rules.${risk.ruleId}`;
      this.riskOpenPending.set({
        path,
        title: this.i18n.t(`${confirm}.title`),
        rule: this.i18n.t(`${confirm}.description`),
      });
      return;
    }
    if (this.copilotChangePaths().includes(path)) {
      this.copilotPreviewPath.set(path);
      return;
    }
    if (
      this.baseline().some(file => file.path === path) &&
      !this.draftFiles().some(file => file.path === path)
    ) {
      this.copilotPreviewPath.set(path);
      return;
    }
    if (this.draftFiles().some(file => file.path === path)) this.selectFile(path);
    else this.selectedFolder.set(path);
  }
  openTreeContextMenu(context: WorktreeContext): void {
    this.contextOrigin = context.origin;
    this.contextTarget.set(context.target);
    this.selectedFolder.set(context.directory);
    this.contextPoint.set({
      x: Math.max(8, Math.min(context.x, window.innerWidth - 272)),
      y: Math.max(8, Math.min(context.y, window.innerHeight - 200)),
    });
  }
  openContextMenu(event: MouseEvent): void {
    event.preventDefault();
    this.openTreeContextMenu({
      directory: '',
      x: event.clientX,
      y: event.clientY,
      origin: event.target instanceof HTMLElement ? event.target : this.explorer()!.nativeElement,
    });
  }
  onExplorerKeydown(event: KeyboardEvent): void {
    if (event.key !== 'ContextMenu' && !(event.shiftKey && event.key === 'F10')) return;
    event.preventDefault();
    const target = event.target as HTMLElement;
    const rect = target.getBoundingClientRect();
    target.dispatchEvent(
      new MouseEvent('contextmenu', {
        bubbles: true,
        cancelable: true,
        clientX: rect.left + 16,
        clientY: rect.top + 16,
      }),
    );
  }
  onCreationMenuPick(id: string): void {
    if (id === 'rename' && this.contextTarget() && !this.saving()) {
      this.beginRename(this.contextTarget()!);
      this.dismissContextMenu();
      return;
    }
    if (id === 'delete' && this.contextTarget() && !this.saving()) {
      this.beginDeletion(this.contextTarget()!);
      this.dismissContextMenu();
      return;
    }
    if (id === 'file' || id === 'folder' || id === 'template')
      this.beginCreation(id, this.selectedFolder());
  }
  dismissContextMenu(): void {
    this.contextPoint.set(null);
    const origin = this.contextOrigin?.closest<HTMLElement>('button, a, input, select, [tabindex]');
    if (origin?.isConnected) origin.focus();
    else this.explorer()?.nativeElement.focus();
  }
  fileName(path: string): string {
    return path.split('/').pop() ?? path;
  }
  languageForPath(path: string): string {
    return monacoLanguageForPath(path);
  }
  private persistDraft(): void {
    const id = this.challengeId();
    if (this.seededFor() !== id) return;
    if (!this.isDirty()) {
      this.clearDraft();
      return;
    }
    writeAuthoringDraft(this.storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: id,
      savedAt: new Date().toISOString(),
      files: this.draftFiles(),
      originalPaths: this.baseline().map(file => file.path),
      originalFiles: this.baseline().map(file => ({ ...file })),
      originalSource: this.seededSource(),
      conflictPaths: this.conflictPaths(),
    });
  }
  private clearDraft(): void {
    const id = this.challengeId();
    if (this.seededFor() === id) clearAuthoringDraft(this.storage, id);
  }
}
