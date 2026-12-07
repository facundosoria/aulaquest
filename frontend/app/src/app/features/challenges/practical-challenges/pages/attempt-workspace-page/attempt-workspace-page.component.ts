import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';

import { RouterLink } from '@angular/router';

import { Subscription, TimeoutError, timeout } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericChatMessage,
  GenericConfirmModal,
  GenericEmptyState,
  GenericDrawer,
  GenericPageLoading,
} from '@2026-p4-fe/ui';

import {
  PracticalChallengesService,
  WorkspaceWriteError,
} from '../../data-access/practical-challenges.service';
import {
  describeWriteHttpError,
  describeWriteHttpResponseError,
  retryAfterSeconds,
} from '../../data-access/write-http-error';
import {
  httpStatus,
  isWellFormedIdentifier,
  resolveEvaluationState,
  resolveWorkspaceState,
} from '../../data-access/attempt-workspace.state';
import { ViewportService } from '../../data-access/viewport.service';
import {
  AttemptStatus,
  EvaluationVerdict,
  PROGRAMMING_LANGUAGE_MONACO_IDS,
  TutorMaterial,
  TutorMessageResponse,
  WorkspaceFileDto,
  isSupportedModality,
} from '../../data-access/practical-challenges.models';
import {
  DRAFT_STORAGE,
  DRAFT_VERSION,
  WorkspaceDraft,
  clearDraft,
  diffFiles,
  draftStatus,
  readDraft,
  writeDraft,
} from '../../data-access/workspace-draft.store';
import { AttemptContextPanelComponent } from '../../ui/attempt-context-panel/attempt-context-panel.component';
import { AttemptStatusBadgeComponent } from '../../ui/attempt-status-badge/attempt-status-badge.component';
import { DesktopOnlyNoticeComponent } from '../../ui/desktop-only-notice/desktop-only-notice.component';
import { DraftConflictPanelComponent } from '../../ui/draft-conflict-panel/draft-conflict-panel.component';
import { EvaluationResultPanelComponent } from '../../ui/evaluation-result-panel/evaluation-result-panel.component';
import { ResolutionSpaceComponent } from '../../ui/resolution-space/resolution-space.component';
import { AttemptTutorPanelComponent } from '../../ui/attempt-tutor-panel/attempt-tutor-panel.component';
import { AttemptItemsComponent } from '../../../../accounting/pages/attempt-items/attempt-items.component';
import { WorkspaceDiffViewerComponent } from '../../ui/workspace-diff-viewer/workspace-diff-viewer.component';
import { SyncChannelService } from '../../../../roadmap/data-access/roadmap/sync-channel.service';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { STUDENT_POLICY_MESSAGE_KEYS } from '../../../../courses/data-access/ai-policy-student-messages';

/**
 * Delay before a local draft is persisted, so a burst of keystrokes collapses
 * into a single storage write.
 */
const DRAFT_DEBOUNCE_MS = 500;

/**
 * Delay between evaluation-result polls while the runner has not answered yet.
 */
const RESULT_POLL_DELAYS_MS = [3000, 3000, 5000, 5000, 5000, 10000] as const;

/**
 * Maximum number of evaluation-result polls before the workspace gives up and
 * reports the result as unavailable, instead of retrying forever. With the
 * backoff above, the budget covers about fifteen minutes: a practical
 * correction can take three minutes or more.
 */
const RESULT_POLL_MAX_ATTEMPTS = 90;

/**
 * Container page for HU04: opening a valid practical attempt.
 *
 * It validates the opening identifiers (`desafioId`, `alumnoId`, `intentoId`),
 * retrieves the attempt context (created upstream by Motor de desafíos), the challenge
 * resource and the saved version of the attempt Git workspace, and drives the
 * workspace states. It also owns the local working copy: it detects unsaved
 * changes, persists a per-device draft and resolves the conflict between a
 * draft and the saved version before the student keeps working.
 */
@Component({
  selector: 'app-attempt-workspace-page',
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericDrawer,
    GenericPageLoading,
    AttemptContextPanelComponent,
    AttemptItemsComponent,
    AttemptStatusBadgeComponent,
    AttemptTutorPanelComponent,
    DesktopOnlyNoticeComponent,
    DraftConflictPanelComponent,
    EvaluationResultPanelComponent,
    ResolutionSpaceComponent,
    RouterLink,
    TPipe,
    WorkspaceDiffViewerComponent,
  ],
  template: `
    <generic-page-loading
      [title]="'attemptWorkspace.loading' | t"
      [loading]="state() === 'loading'"
    />
    @switch (state()) {
      @case ('invalid-notice') {
        <generic-callout tone="danger" [title]="'attemptWorkspace.invalidNoticeTitle' | t">
          <p>{{ 'attemptWorkspace.invalidNoticeBody' | t }}</p>
        </generic-callout>
      }

      @case ('mobile') {
        <app-desktop-only-notice />
      }

      @case ('loading') {
        <!-- The page loading above covers the first load. -->
      }

      @case ('attempt-not-found') {
        <generic-empty-state
          [title]="'attemptWorkspace.attemptNotFoundTitle' | t"
          [description]="'attemptWorkspace.attemptNotFoundDescription' | t"
        />
      }

      @case ('challenge-not-found') {
        <generic-empty-state
          [title]="'attemptWorkspace.challengeNotFoundTitle' | t"
          [description]="'attemptWorkspace.challengeNotFoundDescription' | t"
        />
      }

      @case ('incomplete') {
        <generic-callout tone="danger" [title]="'attemptWorkspace.incompleteTitle' | t">
          <p>{{ 'attemptWorkspace.incompleteBody' | t }}</p>
        </generic-callout>
      }

      @case ('unsupported-modality') {
        <generic-callout tone="warning" [title]="'attemptWorkspace.unsupportedTitle' | t">
          <p>{{ 'attemptWorkspace.unsupportedBody' | t }}</p>
        </generic-callout>
      }

      @case ('error') {
        <generic-callout tone="danger" [title]="'attemptWorkspace.errorTitle' | t">
          <p>{{ 'attemptWorkspace.errorBody' | t }}</p>
          <generic-button variant="ghost" size="sm" (click)="retry()">
            {{ 'attemptWorkspace.retry' | t }}
          </generic-button>
        </generic-callout>
      }

      @case ('ready') {
        @if (attemptDetail(); as attemptData) {
          @if (challengeDetail(); as challengeData) {
            @if (draftConflict(); as conflict) {
              <!-- Blocking decision shown inline: the editor stays out until it is taken. -->
              <section class="workspace workspace--conflict">
                <header class="workspace-header">
                  <h1 class="workspace-title">{{ attemptData.challengeTitle }}</h1>
                  <div class="workspace-header-actions">
                    <app-attempt-status-badge [status]="attemptData.status" />
                  </div>
                </header>
                <app-draft-conflict-panel
                  [original]="serverFiles()"
                  [modified]="conflict.files"
                  [language]="monacoLanguageIds[challengeData.language]"
                  (keep)="onKeepDraft()"
                  (discard)="requestDiscardDraft()"
                />
              </section>
            } @else {
              <section class="workspace">
                <header class="workspace-header">
                  <h1 class="workspace-title">{{ attemptData.challengeTitle }}</h1>
                  <div class="workspace-header-actions">
                    <app-attempt-status-badge [status]="attemptData.status" />
                  </div>
                </header>

                <app-attempt-context-panel
                  [statement]="attemptData.statement"
                  [modality]="challengeData.type"
                  [language]="challengeData.language"
                  [difficulty]="challengeData.difficulty"
                  [resources]="resourcePaths()"
                  [mandatoryCondition]="attemptData.mandatoryCondition ?? null"
                />

                <app-attempt-items
                  [courseId]="challengeData.courseCohortId ?? null"
                  [challengeId]="attemptData.practicalChallengeId"
                  [attemptId]="attemptData.id"
                  [settled]="evaluationState() === 'evaluated'"
                />

                @if (isSubmitted() && !evaluationError()) {
                  <section class="submission-card" aria-labelledby="submission-card-title">
                    <header class="submission-card-header">
                      <h2 id="submission-card-title">
                        {{ 'attemptWorkspace.receiptTitle' | t }}
                      </h2>
                      <p>{{ 'attemptWorkspace.receiptBody' | t }}</p>
                    </header>
                    <app-evaluation-result-panel
                      [state]="evaluationState()"
                      [status]="evaluationStatus()"
                      [verdict]="evaluationVerdict()"
                      [quality]="evaluationQuality()"
                      [feedback]="evaluationFeedback()"
                    />
                    @if (evaluationState() === 'evaluated') {
                      <a
                        genericButton
                        variant="secondary"
                        size="sm"
                        [routerLink]="[
                          '/challenges',
                          'practical',
                          'attempts',
                          attemptData.id,
                          'review',
                        ]"
                      >
                        {{ 'attemptWorkspace.reviewDetail' | t }}
                      </a>
                    }
                  </section>
                }

                @if (evaluationError(); as message) {
                  <generic-callout
                    tone="warning"
                    [title]="'attemptWorkspace.evaluationRegisteredTitle' | t"
                  >
                    <p>{{ message }}</p>
                    <generic-button variant="ghost" size="sm" (click)="retryEvaluation()">
                      {{ 'attemptWorkspace.retryEvaluation' | t }}
                    </generic-button>
                  </generic-callout>
                }

                @if (saveError(); as message) {
                  <generic-callout tone="danger" [title]="'attemptWorkspace.saveFailedTitle' | t">
                    <p>{{ message }}</p>
                  </generic-callout>
                }
                @if (submitError(); as message) {
                  <generic-callout tone="danger" [title]="'attemptWorkspace.submitFailedTitle' | t">
                    <p>{{ message }}</p>
                  </generic-callout>
                }
                @if (resetError(); as message) {
                  <generic-callout tone="danger" [title]="'attemptWorkspace.resetFailedTitle' | t">
                    <p>{{ message }}</p>
                  </generic-callout>
                }
                @if (lastSavedAt(); as savedAt) {
                  <generic-callout tone="success" [title]="'attemptWorkspace.savedTitle' | t">
                    <p>
                      {{
                        'attemptWorkspace.lastSaved'
                          | t
                            : {
                                time: regionalFormat.timeWithSeconds(savedAt),
                              }
                      }}
                    </p>
                  </generic-callout>
                }
                @if (hasUnsavedChanges() && attemptData.status !== AttemptStatus.Submitted) {
                  <div class="workspace-dirty">
                    <generic-callout tone="warning" [title]="'attemptWorkspace.unsavedTitle' | t">
                      <p>{{ 'attemptWorkspace.unsavedBody' | t }}</p>
                    </generic-callout>
                    <generic-button variant="ghost" size="sm" (click)="openChanges()">
                      {{ 'attemptWorkspace.viewUnsaved' | t }}
                    </generic-button>
                  </div>
                }

                <div class="workspace-main" [class.workspace-main-tutor-open]="tutorOpen()">
                  <app-resolution-space
                    [files]="workingFiles()"
                    [language]="monacoLanguageIds[challengeData.language]"
                    [readOnly]="attemptData.status === AttemptStatus.Submitted"
                    [saving]="saving()"
                    [submitting]="submitting()"
                    [resetting]="resetting()"
                    [dirtyPaths]="dirtyPaths()"
                    (filesChanged)="onFilesChanged($event)"
                    (saveRequested)="onSave($event)"
                    (submitRequested)="onSubmit($event)"
                    (discardRequested)="requestDiscard()"
                    (resetRequested)="requestReset()"
                  />

                  <app-attempt-tutor-panel
                    [class.workspace-tutor-panel-hidden]="!tutorOpen()"
                    [messages]="tutorMessages()"
                    [error]="tutorError()"
                    [disabled]="attemptData.status === AttemptStatus.Submitted"
                    [sending]="tutorSending()"
                    [usageLimitReached]="tutorUsageLimitReached()"
                    [materials]="tutorMaterials()"
                    [(selectedMaterialIds)]="tutorSelectedMaterialIds"
                    [rejectedQuestion]="tutorRejectedQuestion()"
                    (closed)="tutorOpen.set(false)"
                    (questionSubmitted)="onTutorQuestionSubmitted($event)"
                  />

                  @if (!tutorOpen()) {
                    <div class="workspace-tutor-launcher">
                      <generic-button variant="secondary" size="sm" (click)="tutorOpen.set(true)">
                        {{ 'attemptWorkspace.openTutor' | t }}
                      </generic-button>
                    </div>
                  }
                </div>
              </section>
            }
          }
        }
      }
    }

    <generic-drawer
      [closeLabel]="'common.actions.close' | t"
      [open]="showChanges()"
      (openChange)="showChanges.set($event)"
      [title]="'attemptWorkspace.unsavedTitle' | t"
      [subtitle]="'attemptWorkspace.diffSubtitle' | t"
      size="lg"
    >
      <app-workspace-diff-viewer
        [original]="serverFiles()"
        [modified]="workingFiles()"
        [language]="workspaceLanguage()"
      />
    </generic-drawer>

    <!--
      The kit confirmation closes on confirm, so the reset runs after it is gone: its progress
      shows on the disabled reset actions and a failure in the inline reset error callout.
    -->
    @if (pendingAction()) {
      <generic-confirm-modal
        destructive
        [open]="true"
        [title]="pendingTitle()"
        [message]="pendingMessage()"
        [confirmLabel]="pendingConfirmLabel()"
        [cancelLabel]="'attemptWorkspace.cancel' | t"
        (confirmed)="confirmPendingAction()"
        (cancelled)="pendingAction.set(null)"
      />
    }

    @if (discardDraftConfirmOpen()) {
      <generic-confirm-modal
        destructive
        [open]="true"
        [title]="'practicalUi.draftConflict.discardConfirm.title' | t"
        [message]="'practicalUi.draftConflict.discardConfirm.message' | t"
        [confirmLabel]="'practicalUi.draftConflict.discardConfirm.confirm' | t"
        [cancelLabel]="'practicalUi.draftConflict.discardConfirm.cancel' | t"
        (confirmed)="confirmDiscardDraft()"
        (cancelled)="discardDraftConfirmOpen.set(false)"
      />
    }
  `,
  styleUrls: ['./attempt-workspace-page.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptWorkspacePageComponent {
  private readonly service = inject(PracticalChallengesService);
  private readonly viewport = inject(ViewportService);
  private readonly draftStorage = inject(DRAFT_STORAGE);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly regionalFormat = inject(RegionalFormatService);
  /** Broadcasts a roadmap progress refresh when the delivery freezes or its evaluation passes. */
  private readonly syncChannel = inject(SyncChannelService);
  protected readonly i18n = inject(I18nPort);

  /**
   * Attempt identifier carried by the opening notice.
   */
  readonly intentoId = input<string>();

  /**
   * Challenge identifier carried by the opening notice.
   */
  readonly desafioId = input<string>();

  /**
   * Student identifier carried by the opening notice.
   */
  readonly alumnoId = input<string>();

  /**
   * Attempt context resource, exposed for the template.
   */
  readonly attempt = this.service.attempt;

  /**
   * Challenge resource, exposed for the template.
   */
  readonly challenge = this.service.challenge;

  /**
   * Editor files of the attempt Git workspace, exposed for the template.
   */
  readonly files = this.service.files;

  /**
   * Attempt status enum, exposed for the template.
   */
  readonly AttemptStatus = AttemptStatus;

  /**
   * Monaco language identifiers, exposed for the template.
   */
  readonly monacoLanguageIds = PROGRAMMING_LANGUAGE_MONACO_IDS;

  /**
   * Whether all three opening identifiers are present and well-formed.
   */
  readonly hasValidNotice = computed(
    () =>
      isWellFormedIdentifier(this.intentoId()) &&
      isWellFormedIdentifier(this.desafioId()) &&
      isWellFormedIdentifier(this.alumnoId()),
  );

  /**
   * Attempt detail, or undefined while the attempt resource has no value. It
   * never reads a resource in an error state, because `resource.value()` throws
   * when the resource is in error.
   */
  protected readonly attemptDetail = computed(() =>
    this.attempt.hasValue() ? this.attempt.value() : undefined,
  );

  /**
   * Challenge detail, or undefined while the challenge resource has no value.
   */
  protected readonly challengeDetail = computed(() =>
    this.challenge.hasValue() ? this.challenge.value() : undefined,
  );

  /**
   * Saved version of the workspace files, empty while the files resource has no
   * value. It is the reference the local draft is compared against.
   */
  readonly serverFiles = computed(() => (this.files.hasValue() ? (this.files.value() ?? []) : []));

  /**
   * Local working copy the editor edits. It is seeded from the saved version or
   * from the kept draft, and it is the content a save or a submit sends.
   */
  readonly workingFiles = signal<WorkspaceFileDto[]>([]);

  /**
   * Pending draft conflict, or null when there is none. While it is set, the
   * student must decide whether to keep or discard the draft.
   */
  readonly draftConflict = signal<WorkspaceDraft | null>(null);

  /** Whether the confirmation before discarding the conflicting local draft is open. */
  readonly discardDraftConfirmOpen = signal(false);

  /**
   * Whether the "changes" comparison modal is open.
   */
  readonly showChanges = signal(false);

  /**
   * Paths with changes not yet saved.
   */
  readonly dirtyPaths = computed(() =>
    diffFiles(this.serverFiles(), this.workingFiles()).map(change => change.path),
  );

  /**
   * Whether the working copy has changes not yet saved.
   */
  readonly hasUnsavedChanges = computed(() => this.dirtyPaths().length > 0);

  /**
   * Whether the attempt was already submitted, so the space is read-only.
   */
  readonly isSubmitted = computed(() => this.attemptDetail()?.status === AttemptStatus.Submitted);

  /**
   * Evaluation result resource of the submitted attempt, exposed for the
   * template and the polling effects.
   */
  readonly result = this.service.result;

  /**
   * Whether the result polling gave up after the maximum number of attempts.
   */
  readonly evaluationExhausted = signal(false);

  /**
   * Presentation state of the evaluation, resolved from the current result
   * inputs. It is `idle` until the result polling starts, and only becomes
   * `unavailable` once the retries are exhausted.
   */
  readonly evaluationState = computed(() => {
    const errorStatus = httpStatus(this.result.error());
    return resolveEvaluationState({
      hasResult: this.result.hasValue(),
      status: this.result.hasValue() ? this.result.value()?.status : undefined,
      errored: errorStatus !== undefined && errorStatus !== 404,
      notFound: errorStatus === 404,
      exhausted: this.evaluationExhausted(),
    });
  });

  /**
   * Status of the evaluation, or null while no result has loaded yet.
   */
  readonly evaluationStatus = computed(() =>
    this.result.hasValue() ? (this.result.value()?.status ?? null) : null,
  );

  /**
   * Verdict of the evaluation, or null while it is still pending.
   */
  readonly evaluationVerdict = computed(() =>
    this.result.hasValue() ? (this.result.value()?.verdict ?? null) : null,
  );

  /**
   * Overall quality (grade, 0-100) of the evaluation, or null while it is still
   * pending or when the correction closed without a grade.
   */
  readonly evaluationQuality = computed(() =>
    this.result.hasValue() ? (this.result.value()?.quality ?? null) : null,
  );

  /**
   * Student-facing feedback of the evaluation, or null while it is still
   * pending or when the correction has none.
   */
  readonly evaluationFeedback = computed(() =>
    this.result.hasValue() ? (this.result.value()?.feedback ?? null) : null,
  );

  /**
   * Whether the tutor panel is visible next to the editor.
   */
  readonly tutorOpen = signal(true);

  /**
   * Conversation rendered in the tutor panel, keeping the student's questions
   * and the received tutor responses in sequence.
   */
  private readonly tutorExchange = signal<GenericChatMessage[]>([]);

  /**
   * Conversation rendered in the tutor panel: the welcome message in the active
   * language followed by the exchange.
   */
  readonly tutorMessages = computed((): GenericChatMessage[] => {
    this.i18n.lang();
    return [
      { id: 'tutor-welcome', text: this.i18n.t('attemptWorkspace.tutorWelcome'), from: 'them' },
      ...this.tutorExchange(),
    ];
  });

  /**
   * Whether a tutor question is currently in flight to the backend.
   */
  readonly tutorSending = signal(false);

  /**
   * Message shown when the backend rejects or cannot receive a tutor question.
   */
  readonly tutorError = signal<string | undefined>(undefined);

  /**
   * Whether the tutor provider exhausted the allowance for this conversation.
   * It disables only new tutor questions, never the challenge workspace.
   */
  readonly tutorUsageLimitReached = signal(false);

  /** Timer that opens the composer again once the Retry-After of a 429 has passed. */
  private tutorReopenTimer: ReturnType<typeof setTimeout> | undefined;

  /**
   * Opens the tutor composer again once Practice's Retry-After has passed. Only the composer: the
   * question is never resent, the student asks again if they still want to.
   * @param seconds wait Practice asked for, or null to keep the limit until the page reloads
   */
  private scheduleTutorReopen(seconds: number | null): void {
    clearTimeout(this.tutorReopenTimer);
    if (seconds === null) return;
    this.tutorReopenTimer = setTimeout(() => {
      this.tutorUsageLimitReached.set(false);
      this.tutorError.set(undefined);
    }, seconds * 1000);
  }

  /**
   * Course material the student can restrict the tutor to. It stays empty
   * while loading or when the list cannot be read, so the chat never waits
   * for it and the tutor keeps using all the allowed material.
   */
  readonly tutorMaterials = signal<readonly TutorMaterial[]>([]);

  /**
   * Material chosen by the student. It is kept for the whole attempt and sent
   * with every message because the backend does not store it.
   */
  readonly tutorSelectedMaterialIds = signal<readonly string[]>([]);

  /**
   * Question the tutor rejected for an invalid material selection (422), given
   * back to the composer so the student does not retype it.
   */
  readonly tutorRejectedQuestion = signal<{ readonly text: string } | undefined>(undefined);

  /**
   * Whether the challenge modality is one the workspace can currently host.
   *
   * `ready` requires this to be true (see {@link resolveWorkspaceState}), so a
   * workspace that renders always belongs to a supported coding attempt with
   * captured data; no extra gate is needed downstream.
   */
  readonly modalitySupported = computed(() => isSupportedModality(this.challengeDetail()?.type));

  /**
   * Paths of the workspace files enabled for the student, listed by the context
   * panel. The challenge repository references are never passed to the panel.
   */
  readonly resourcePaths = computed(() => this.workingFiles().map(file => file.path));

  /**
   * Monaco language identifier of the workspace, used by the diff viewer.
   */
  readonly workspaceLanguage = computed(() => {
    const language = this.challengeDetail()?.language;
    return language ? this.monacoLanguageIds[language] : 'plaintext';
  });

  /**
   * State the workspace must present, resolved from the current inputs.
   */
  readonly state = computed(() =>
    resolveWorkspaceState({
      hasValidNotice: this.hasValidNotice(),
      isDesktop: this.viewport.isDesktop(),
      attemptLoading: this.attempt.isLoading(),
      challengeLoading: this.challenge.isLoading(),
      filesLoading: this.files.isLoading(),
      attemptStatus: httpStatus(this.attempt.error()),
      challengeStatus: httpStatus(this.challenge.error()),
      filesStatus: httpStatus(this.files.error()),
      attemptPresent: this.attempt.hasValue(),
      challengePresent: this.challenge.hasValue(),
      filesPresent: this.files.hasValue(),
      statement: this.attemptDetail()?.statement,
      modalityDefined: Boolean(this.challengeDetail()?.type),
      modalitySupported: this.modalitySupported(),
      languageDefined: Boolean(this.challengeDetail()?.language),
      challengeMatches: this.attemptDetail()?.practicalChallengeId === this.desafioId(),
    }),
  );

  /**
   * Whether a save is currently in flight.
   */
  readonly saving = signal(false);

  /**
   * Message of the last save failure, or undefined once a save succeeds.
   */
  readonly saveError = signal<string | undefined>(undefined);

  /**
   * Instant of the last successful save, shown as a transient confirmation.
   */
  readonly lastSavedAt = signal<Date | undefined>(undefined);

  /**
   * Whether a submit is currently in flight.
   */
  readonly submitting = signal(false);

  /**
   * Message of the last submit failure, or undefined once it succeeds.
   */
  readonly submitError = signal<string | undefined>(undefined);

  /**
   * Message shown when the delivery was persisted but the evaluation could not
   * be triggered, or undefined while there is no such failure.
   */
  readonly evaluationError = signal<string | undefined>(undefined);

  /**
   * Whether the original files are being fetched.
   */
  readonly resetting = signal(false);

  /**
   * Message of the last reset-to-original failure, or undefined once it succeeds.
   */
  readonly resetError = signal<string | undefined>(undefined);

  /**
   * Destructive reset action waiting for the student's confirmation, or null
   * when no confirmation is open.
   */
  readonly pendingAction = signal<'discard' | 'reset' | null>(null);

  /**
   * Title of the pending confirmation dialog.
   */
  readonly pendingTitle = computed(() => this.pendingText('title'));

  /**
   * Message of the pending confirmation dialog.
   */
  readonly pendingMessage = computed(() => this.pendingText('message'));

  /**
   * Label of the confirm action of the pending dialog.
   */
  readonly pendingConfirmLabel = computed(() => this.pendingText('confirm'));

  /**
   * Text of the pending confirmation dialog in the active language.
   * @param part which text of the dialog to read
   * @returns the translated text for the pending action
   */
  private pendingText(part: 'title' | 'message' | 'confirm'): string {
    this.i18n.lang();
    const action = this.pendingAction() === 'reset' ? 'reset' : 'discard';
    return this.i18n.t(`attemptWorkspace.pending.${action}.${part}`);
  }

  /**
   * Attempt id whose working copy was already seeded, so a resource refresh
   * never clobbers local edits.
   */
  private seededAttemptId: string | undefined;

  /**
   * Pending debounced draft write.
   */
  private draftTimer: ReturnType<typeof setTimeout> | undefined;

  /**
   * Number of evaluation-result polls issued for the current submission, used
   * to bound the retry loop.
   */
  private resultPollAttempts = 0;

  /**
   * Monotonic local id used to track optimistic student questions.
   */
  private tutorMessageSequence = 0;

  /**
   * Attempt id whose tutor material list has already been requested.
   */
  private loadedTutorMaterialsAttemptId: string | undefined;
  private tutorMaterialsSubscription: Subscription | undefined;

  /**
   * Attempt id whose tutor session has already been requested, so a re-render
   * does not trigger redundant session creations.
   */
  private initializedTutorAttemptId: string | undefined;

  constructor() {
    // STUB PARCIAL: el corte definitivo va en el front del Motor de desafíos, donde no se
    // ofrece el botón de resolver desde móvil. Acá gateamos con isDesktop() como red
    // de seguridad: desde un dispositivo móvil no se consulta nada y solo se
    // renderiza el aviso. Cuando el Motor de desafíos bloquee el inicio, se puede revisar
    // si este gate sigue siendo necesario.
    effect(() => {
      const intentoId = this.intentoId();
      const desafioId = this.desafioId();
      if (
        isWellFormedIdentifier(intentoId) &&
        isWellFormedIdentifier(desafioId) &&
        this.viewport.isDesktop()
      ) {
        this.service.select({ intentoId, desafioId, alumnoId: this.alumnoId() ?? '' });
      }
    });

    // Ensures the AI tutor conversation session exists for the active attempt as
    // soon as the workspace files become ready, keeping subsequent questions
    // scoped to the same session.
    effect(() => {
      const attemptId = this.intentoId();
      if (!isWellFormedIdentifier(attemptId) || !this.files.hasValue()) {
        return;
      }
      if (this.initializedTutorAttemptId === attemptId) {
        return;
      }
      this.initializedTutorAttemptId = attemptId;
      // error-toast-exempt: a background step the student did not ask for; the next question retries it.
      this.service.ensureTutorSession().subscribe({
        error: () => {
          // A transient failure will be retried when the student submits a question.
        },
      });
    });

    effect(onCleanup => {
      this.intentoId();
      this.tutorMaterials.set([]);
      this.tutorSelectedMaterialIds.set([]);
      this.loadedTutorMaterialsAttemptId = undefined;
      onCleanup(() => this.tutorMaterialsSubscription?.unsubscribe());
    });

    // Loads the material the student can restrict the tutor to. Any failure
    // (403, 404, 502, 503) leaves the list empty: the chat works without it.
    effect(() => {
      const attemptId = this.intentoId();
      if (!isWellFormedIdentifier(attemptId) || !this.files.hasValue()) {
        return;
      }
      if (this.loadedTutorMaterialsAttemptId === attemptId) {
        return;
      }
      this.loadedTutorMaterialsAttemptId = attemptId;
      this.tutorMaterialsSubscription = this.service.getTutorMaterials().subscribe({
        next: response => this.tutorMaterials.set(response.items ?? []),
        error: () => this.tutorMaterials.set([]),
      });
    });

    // Seeds the working copy once the saved version is available, resolving a
    // local draft first: a draft that differs opens the conflict dialog, a
    // stale one is dropped.
    effect(() => {
      const attemptId = this.intentoId();
      if (!isWellFormedIdentifier(attemptId) || !this.files.hasValue()) {
        return;
      }
      if (this.seededAttemptId === attemptId) {
        return;
      }
      this.seededAttemptId = attemptId;
      const serverFiles = this.serverFiles();
      const draft = readDraft(this.draftStorage, attemptId);
      this.draftConflict.set(null);
      if (draft && draftStatus(draft, serverFiles) === 'different') {
        this.draftConflict.set(draft);
        return;
      }
      if (draft) {
        clearDraft(this.draftStorage, attemptId);
      }
      this.workingFiles.set(serverFiles);
    });

    // Persists the draft while the working copy differs from the saved version,
    // and clears it as soon as they match again.
    effect(() => {
      const attemptId = this.intentoId();
      const working = this.workingFiles();
      const server = this.serverFiles();
      if (
        !isWellFormedIdentifier(attemptId) ||
        this.seededAttemptId !== attemptId ||
        this.draftConflict()
      ) {
        return;
      }
      if (diffFiles(server, working).length === 0) {
        clearDraft(this.draftStorage, attemptId);
        return;
      }
      this.scheduleDraftWrite(attemptId, working);
    });

    // Starts polling the evaluation result once the attempt is submitted, and
    // stops it when the workspace is left or the attempt stops being submitted.
    // Each new submission resets the retry budget.
    effect(onCleanup => {
      if (!this.isSubmitted()) {
        return;
      }
      this.resultPollAttempts = 0;
      this.evaluationExhausted.set(false);
      this.service.startResultPolling();
      onCleanup(() => this.service.stopResultPolling());
    });

    // Re-fetches the result while the evaluation is still pending (or a read
    // failed), so the panel reflects the verdict as soon as the runner answers.
    // It gives up after a bounded number of attempts instead of polling
    // forever, and the interval is cleared once a final state is reached.
    effect(onCleanup => {
      if (this.evaluationState() !== 'evaluating') {
        return;
      }
      let timer: ReturnType<typeof setTimeout> | undefined;
      const poll = (): void => {
        const delay =
          RESULT_POLL_DELAYS_MS[
            Math.min(this.resultPollAttempts, RESULT_POLL_DELAYS_MS.length - 1)
          ];
        timer = setTimeout(() => {
          if (this.evaluationState() !== 'evaluating') {
            return;
          }
          this.resultPollAttempts += 1;
          if (this.resultPollAttempts >= RESULT_POLL_MAX_ATTEMPTS) {
            this.evaluationExhausted.set(true);
            return;
          }
          this.service.reloadResult();
          poll();
        }, delay);
      };
      poll();
      onCleanup(() => clearTimeout(timer));
    });

    // A passed practical challenge completes its roadmap node in the backend: tell the roadmap to
    // refresh its progress so the completed node shows without a manual reload.
    effect(() => {
      if (this.evaluationVerdict() === EvaluationVerdict.Passed) {
        this.syncChannel.broadcast({ type: 'roadmap_updated' });
      }
    });

    // Warns before the tab is closed or reloaded while there are unsaved
    // changes. The draft is already persisted, so the warning only protects the
    // student from leaving by accident.
    effect(onCleanup => {
      if (
        !this.hasUnsavedChanges() ||
        this.isSubmitted() ||
        this.draftConflict() ||
        typeof window === 'undefined'
      ) {
        return;
      }
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });

    this.destroyRef.onDestroy(() => {
      if (this.draftTimer !== undefined) {
        clearTimeout(this.draftTimer);
      }
      clearTimeout(this.tutorReopenTimer);
    });
  }

  /**
   * Retries the retrieval after a transient failure.
   */
  retry(): void {
    this.service.reload();
  }

  /**
   * Replaces the working copy with the files the resolution space emitted.
   * @param files working copy after an edit
   */
  onFilesChanged(files: WorkspaceFileDto[]): void {
    this.workingFiles.set(files);
  }

  /**
   * Adds the student's question to the local conversation and delegates the
   * HTTP mutation to the feature data-access service, appending the tutor's
   * response once received.
   * @param question normalized question emitted by the tutor panel
   */
  onTutorQuestionSubmitted(question: string): void {
    if (this.tutorUsageLimitReached() || this.tutorSending()) {
      return;
    }
    this.tutorMessageSequence += 1;
    this.tutorExchange.update(messages => [
      ...messages,
      { id: `local-question-${this.tutorMessageSequence}`, text: question, from: 'me' },
    ]);
    this.tutorError.set(undefined);
    this.tutorRejectedQuestion.set(undefined);
    this.tutorSending.set(true);
    this.service
      .sendTutorMessage(question, this.buildTutorCodeContext(), this.tutorSelectedMaterialIds())
      // Past this wait the answer is lost, not the question: it may still be processed and
      // charged, so the student is told to check before asking again (see tutorFailureKey).
      .pipe(timeout(TUTOR_ANSWER_TIMEOUT_MS))
      .subscribe({
        next: (response: TutorMessageResponse) => {
          this.tutorSending.set(false);
          this.tutorMessageSequence += 1;
          if (response.state === 'unavailable') {
            this.tutorError.set(this.i18n.t('attemptWorkspace.tutorUnavailable'));
            return;
          }
          const answerText = response.message ?? response.content ?? '';
          this.tutorExchange.update(messages => [
            ...messages,
            {
              id: response.messageId ?? `tutor-answer-${this.tutorMessageSequence}`,
              text: answerText,
              from: 'them',
            },
          ]);
          if (response.state === 'blocked') {
            this.tutorError.set(this.i18n.t('attemptWorkspace.tutorBlocked'));
          }
        },
        error: (error: unknown) => {
          this.tutorSending.set(false);
          // The policy codes go before the status rules: a 409 is not "session not ready" and a
          // 429 is not "usage limit reached". The message is neutral, with no teacher or key data.
          const policyKey =
            error instanceof WorkspaceWriteError && error.code
              ? STUDENT_POLICY_MESSAGE_KEYS[error.code]
              : undefined;
          if (policyKey) {
            this.tutorError.set(this.i18n.t(policyKey));
            return;
          }
          if (error instanceof WorkspaceWriteError && error.status === 429) {
            // Practice answers 429 both for the tutor allowance and for AI credits the course
            // or the student no longer has (llm-service LLM_AI_BUDGET_EXHAUSTED): the banner says
            // both. With a Retry-After the composer opens again by itself; nothing is resent.
            this.tutorUsageLimitReached.set(true);
            const seconds =
              retryAfterSeconds(error.retryAfter, MAX_TUTOR_RETRY_AFTER_SECONDS) ?? null;
            this.tutorError.set(
              seconds === null
                ? undefined
                : this.i18n.t('attemptWorkspace.tutorRetryAfter', { seconds }),
            );
            this.scheduleTutorReopen(seconds);
            return;
          }
          if (error instanceof WorkspaceWriteError && error.status === 422) {
            // Invalid material selection: drop the unanswered bubble and give the
            // question back to the composer so the student can fix the selection.
            this.tutorExchange.update(messages => messages.slice(0, -1));
            this.tutorRejectedQuestion.set({ text: question });
            this.tutorError.set(this.i18n.t('attemptWorkspace.tutorInvalidMaterial'));
            return;
          }
          this.tutorError.set(this.i18n.t(tutorFailureKey(error)));
        },
      });
  }

  /**
   * Serializes the current working copy without exposing repository metadata.
   * File markers preserve enough structure for a future real tutor provider.
   * @returns the current code context, or undefined when the workspace is empty
   */
  private buildTutorCodeContext(): string | undefined {
    const context = this.workingFiles()
      .map(file => `--- ${file.path} ---\n${file.content}`)
      .join('\n\n');
    return context || undefined;
  }

  /**
   * Keeps the local draft: the working copy continues from the draft content.
   */
  onKeepDraft(): void {
    const draft = this.draftConflict();
    if (!draft) {
      return;
    }
    this.workingFiles.set([...draft.files]);
    this.draftConflict.set(null);
  }

  /**
   * Discards the local draft: the draft is removed and the editor falls back to
   * the saved version.
   */
  onDiscardDraft(): void {
    const attemptId = this.intentoId();
    if (isWellFormedIdentifier(attemptId)) {
      clearDraft(this.draftStorage, attemptId);
    }
    this.workingFiles.set(this.serverFiles());
    this.draftConflict.set(null);
  }

  /**
   * Asks before discarding the conflicting local draft: its changes are lost for good.
   */
  requestDiscardDraft(): void {
    if (this.draftConflict()) this.discardDraftConfirmOpen.set(true);
  }

  /**
   * Discards the local draft once the student confirmed it.
   */
  confirmDiscardDraft(): void {
    this.discardDraftConfirmOpen.set(false);
    this.onDiscardDraft();
  }

  /**
   * Opens the comparison between the working copy and the saved version.
   */
  openChanges(): void {
    this.showChanges.set(true);
  }

  /**
   * Asks for confirmation before discarding the unsaved changes.
   */
  requestDiscard(): void {
    if (this.resetting()) return;
    this.pendingAction.set('discard');
  }

  /**
   * Asks for confirmation before resetting the workspace to the original files. The
   * confirmation never opens while a reset is already running, since it cannot be disabled.
   */
  requestReset(): void {
    if (this.resetting()) return;
    this.pendingAction.set('reset');
  }

  /**
   * Runs the destructive action the student confirmed. The confirmation is already closed.
   */
  confirmPendingAction(): void {
    const action = this.pendingAction();
    this.pendingAction.set(null);
    if (action === 'discard') {
      this.discardChanges();
    } else if (action === 'reset') {
      this.resetToOriginal();
    }
  }

  /**
   * Discards the unsaved changes: the working copy goes back to the saved
   * version and the local draft is removed.
   */
  private discardChanges(): void {
    this.workingFiles.set([...this.serverFiles()]);
    this.clearDraft();
  }

  /**
   * Fetches the original files of the challenge and replaces the working copy
   * with them, discarding the unsaved changes.
   */
  private resetToOriginal(): void {
    this.resetting.set(true);
    this.resetError.set(undefined);
    this.service.originalFiles().subscribe({
      next: files => {
        this.resetting.set(false);
        this.workingFiles.set([...files]);
        this.clearDraft();
      },
      error: () => {
        this.resetting.set(false);
        this.resetError.set(this.i18n.t('attemptWorkspace.resetFailed'));
      },
    });
  }

  /**
   * Persists a manual save of the files the resolution space emitted.
   * @param files current content of every file in the resolution space
   */
  onSave(files: WorkspaceFileDto[]): void {
    this.saving.set(true);
    this.saveError.set(undefined);
    this.service.sync(files).subscribe({
      next: () => {
        this.saving.set(false);
        this.lastSavedAt.set(new Date());
        this.clearDraft();
        this.workingFiles.set([...files]);
        this.files.reload();
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.saveError.set(
          (error instanceof WorkspaceWriteError &&
          error.status === 409 &&
          !error.title &&
          !error.detail &&
          !error.type &&
          !error.retryAfter
            ? this.i18n.t('attemptWorkspace.saveBusy')
            : (describeWriteHttpError(
                this.i18n,
                error,
                this.i18n.t('attemptWorkspace.saveFailedAction'),
              ) ??
              describeWriteHttpResponseError(
                this.i18n,
                error,
                this.i18n.t('attemptWorkspace.actionSave'),
              ))) ?? this.i18n.t('attemptWorkspace.saveFailedFallback'),
        );
      },
    });
  }

  /**
   * Persists the entrega of the files the resolution space emitted after the
   * student confirmed it in the modal. The submit endpoint commits, freezes and
   * dispatches the evaluation of the same snapshot in one call, so no separate
   * evaluation request is made here: the polling effect picks the result up
   * once the reloaded attempt reads as submitted.
   * @param files final content of every file in the resolution space
   */
  onSubmit(files: WorkspaceFileDto[]): void {
    if (this.hasUnsavedChanges() || diffFiles(this.serverFiles(), files).length > 0) {
      this.submitError.set(this.i18n.t('attemptWorkspace.submitBeforeSave'));
      return;
    }

    this.submitting.set(true);
    this.submitError.set(undefined);
    this.evaluationError.set(undefined);
    this.service.submit(files).subscribe({
      next: () => {
        this.clearDraft();
        this.attempt.reload();
        this.files.reload();
        this.submitting.set(false);
        // The delivery freezes the attempt; its roadmap node may now be complete. Ask the roadmap
        // to refresh its progress so the map shows it without a manual reload.
        this.syncChannel.broadcast({ type: 'roadmap_updated' });
      },
      error: (error: unknown) => {
        this.submitting.set(false);
        this.submitError.set(
          (error instanceof WorkspaceWriteError &&
          error.status === 409 &&
          !error.title &&
          !error.detail &&
          !error.type &&
          !error.retryAfter
            ? this.i18n.t('attemptWorkspace.submitAlready')
            : (describeWriteHttpError(
                this.i18n,
                error,
                this.i18n.t('attemptWorkspace.submitFailedAction'),
              ) ??
              describeWriteHttpResponseError(
                this.i18n,
                error,
                this.i18n.t('attemptWorkspace.actionSubmit'),
              ))) ?? this.i18n.t('attemptWorkspace.submitFailedFallback'),
        );
      },
    });
  }

  /**
   * Re-triggers the evaluation of the delivered snapshot after a previous
   * attempt to start it failed. The attempt is already frozen, so the engine
   * accepts the evaluation again.
   */
  retryEvaluation(): void {
    this.evaluationError.set(undefined);
    this.evaluationExhausted.set(false);
    this.resultPollAttempts = 0;
    this.service.reloadResult();
    this.triggerEvaluation(this.workingFiles());
  }

  /**
   * Asks the engine to evaluate the delivered snapshot, reporting a failure
   * without affecting the delivery already recorded.
   * @param files final content of every file in the resolution space
   */
  private triggerEvaluation(files: readonly WorkspaceFileDto[]): void {
    this.service.evaluate(files).subscribe({
      next: () => {
        this.submitting.set(false);
      },
      error: () => {
        this.submitting.set(false);
        this.evaluationError.set(this.i18n.t('attemptWorkspace.evaluationStartFailed'));
      },
    });
  }

  /**
   * Schedules a debounced draft write for the current attempt.
   * @param attemptId attempt identifier
   * @param files working copy to persist
   */
  private scheduleDraftWrite(attemptId: string, files: readonly WorkspaceFileDto[]): void {
    if (this.draftTimer !== undefined) {
      clearTimeout(this.draftTimer);
    }
    this.draftTimer = setTimeout(() => {
      this.draftTimer = undefined;
      writeDraft(this.draftStorage, {
        version: DRAFT_VERSION,
        attemptId,
        baseCommitSha: null,
        savedAt: new Date().toISOString(),
        files,
      });
    }, DRAFT_DEBOUNCE_MS);
  }

  /**
   * Clears the draft of the current attempt, if any.
   */
  private clearDraft(): void {
    const attemptId = this.intentoId();
    if (isWellFormedIdentifier(attemptId)) {
      clearDraft(this.draftStorage, attemptId);
    }
  }
}

/**
 * Longest wait for a tutor answer. Practice keeps no client request id for a student question
 * (each send is a new operation), so a lost answer is never resent: the student is told it may
 * have been processed and charged, and asks again only if they choose to.
 */
export const TUTOR_ANSWER_TIMEOUT_MS = 90_000;

/** Longest Retry-After honored before the composer opens again on its own. */
export const MAX_TUTOR_RETRY_AFTER_SECONDS = 3600;

/**
 * The message of a failed tutor question, from the codes Practice exposes
 * (`TutorExceptionHandler`): an uncertain result (409 `PRACTICAL_TUTOR_RESULT_UNCERTAIN`, a lost
 * answer or a timeout) may have been processed and charged, so it is never presented as a
 * connection problem to retry blindly.
 * @param error failure of the tutor request
 * @returns translation key of the message
 */
export function tutorFailureKey(error: unknown): string {
  if (error instanceof TimeoutError) return 'attemptWorkspace.tutorUncertain';
  if (!(error instanceof WorkspaceWriteError)) return 'attemptWorkspace.tutorConnection';
  switch (error.code) {
    case 'PRACTICAL_TUTOR_RESULT_UNCERTAIN':
      return 'attemptWorkspace.tutorUncertain';
    case 'PRACTICAL_TUTOR_INTERACTION_NOT_ALLOWED':
      return 'attemptWorkspace.tutorClosed';
    case 'TUTOR_DISABLED':
      return 'attemptWorkspace.tutorDisabled';
    case 'PRACTICAL_TUTOR_SESSION_NOT_INITIALIZED':
      return 'attemptWorkspace.tutorSessionNotReady';
  }
  if (error.status === 0) return 'attemptWorkspace.tutorUncertain';
  if (error.status === 403) return 'attemptWorkspace.tutorDisabled';
  if (error.status === 409) return 'attemptWorkspace.tutorSessionNotReady';
  if (error.status >= 500) return 'attemptWorkspace.tutorUnavailable';
  return 'attemptWorkspace.tutorConnection';
}
