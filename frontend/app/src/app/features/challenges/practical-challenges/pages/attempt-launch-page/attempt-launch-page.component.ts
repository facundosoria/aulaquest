import { NgTemplateOutlet } from '@angular/common';
import { HttpResourceRef } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  AccentService,
  AppearanceService,
  GenericButton,
  GenericCallout,
  GenericStatusLabel,
  PaletteService,
  ThemeService,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { readAttemptItems } from '../../../../accounting/data-access/attempt-items';

import {
  AttemptReturnLink,
  attemptReturnLink,
  goToReturnLink,
} from '../../../data-access/attempt-roadmap-link';
import { LanguageCatalogService } from '../../data-access/language-catalog.service';
import { AssessmentSessionStatus, PairingCode } from '../../data-access/assessment-pairing.models';
import {
  PairingFailureView,
  compensationStillPending,
  describeAttemptLifecycle,
  describeCompensation,
  describePairingFailure,
  describeSessionStatus,
  describeWorkspaceStartFailure,
  isKnownWorkspaceStartFailure,
} from '../../data-access/assessment-pairing-messages';
import { AssessmentPairingService } from '../../data-access/assessment-pairing.service';
import { createLaunchEnvironment } from '../../data-access/launch-environment';
import { formatTimeLeft, timeLeftUntil } from '../../data-access/deadline-time-left';
import { DOCKER_DIAGNOSTICS, dockerRunTroubles } from '../../data-access/docker-run-help';
import { deriveLaunchState, isAppConnected, isInstantPassed } from '../../data-access/launch-state';
import {
  AttemptDetail,
  PracticalChallengeDetail,
} from '../../data-access/practical-challenges.models';
import { PracticalChallengesService } from '../../data-access/practical-challenges.service';
import { mandatoryConditionKind } from '../../data-access/mandatory-conditions';
import { launchIntroSummary } from '../../data-access/launch-intro-summary';
import { LaunchWizardProgressService } from '../../data-access/launch-wizard-progress.service';
import { rendersStatementAsMarkdown } from '../../data-access/statement-preview';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import { RunCommandResult, RunCommandShell, buildRunCommand } from '../../data-access/run-command';
import { ViewportService } from '../../data-access/viewport.service';
import {
  WORKSPACE_PROVISIONING_POLL_MS,
  knownWorkspaceStatus,
  sessionPollIntervalMs,
} from '../../data-access/workspace-status';
import { LaunchOs } from '../../ui/launch-short-command/launch-short-command.component';
import { DesktopOnlyNoticeComponent } from '../../ui/desktop-only-notice/desktop-only-notice.component';
import { LaunchShellOption } from '../../data-access/launch-brief';
import { LaunchBriefChip, challengeBriefChips } from '../../data-access/launch-brief';
import { LaunchWizardComponent } from '../../ui/launch-wizard/launch-wizard.component';
import { WorkspaceChipComponent } from '../../ui/workspace-chip/workspace-chip.component';

/** Session status tones mapped to the tones of the kit status label. */
const STATUS_LABEL_TONES = {
  neutral: 'neutral',
  success: 'success',
  gold: 'warning',
  danger: 'danger',
} as const;

/**
 * How often the desktop session status is read while the page is open (SWF-005). While the
 * repository is still being created the page reads it faster (see `sessionPollIntervalMs`).
 */
export const SESSION_STATUS_POLL_MS = 10_000;

/** Shells the page offers (Windows only for now). */
export const SHELL_IDS: readonly RunCommandShell[] = ['powershell', 'cmd'];

/**
 * Launch page of a practical attempt (el equipo del módulo-HU-57, SWF-003 to SWF-008). Coding is done in the
 * desktop assessment app, which the student starts as a Docker image: this page says what to
 * solve (challenge title, facts, deadline and statement), requests a one-time pairing code and
 * shows the `docker pull` and `docker run` that start the app with it, the code itself (to type it
 * in the app when it expired), what to do when the console prints an error, the requirements, what
 * is recorded and the status of the desktop session. It never edits nor submits code.
 *
 * The title and the statement come from the attempt detail and the facts from the challenge; none
 * of them is needed to launch, so a failed read only hides them.
 *
 * Top to bottom: the challenge (hero and statement), the launch panel with the session status in
 * its header, and the help.
 */
/** Runtime a pairing code is issued for: the macOS microVM or the Docker container. */
type PairingRuntime = 'container' | 'vm';

/** A pairing code together with the runtime it was issued for. */
interface IssuedCode {
  readonly code: PairingCode;
  readonly runtime: PairingRuntime;
}

@Component({
  selector: 'app-attempt-launch-page',
  imports: [
    DesktopOnlyNoticeComponent,
    GenericButton,
    GenericCallout,
    GenericStatusLabel,
    LaunchWizardComponent,
    NgTemplateOutlet,
    TPipe,
    WorkspaceChipComponent,
  ],
  template: `
    <section class="page launch">
      @if (!isDesktop()) {
        <app-desktop-only-notice />
      } @else if (!validAttempt() && !starting()) {
        <generic-callout tone="danger" [title]="'attemptLaunch.notOpenTitle' | t">
          <p>{{ 'attemptLaunch.notOpenBody' | t }}</p>
        </generic-callout>
      } @else {
        @if (firstLanguageDownload()) {
          <p class="launch-note" role="status">{{ 'attemptLaunch.firstLanguageDownload' | t }}</p>
        }

        @if (failure(); as fail) {
          <generic-callout tone="danger" [title]="'attemptLaunch.requestFailedTitle' | t">
            <p>{{ fail.message }}</p>
          </generic-callout>
        }

        <!--
          A failed repository, a Motor-confirmed technical end or a link neither service knows is
          final for this attempt: there is nothing to launch, so the panel gives way to the
          callout instead of inviting a code that cannot work. The session status stays visible
          next to it.
        -->
        @if (starting() && launchProgress()?.phase === 'failed') {
          <generic-callout tone="danger" [title]="'attemptPreparing.failedTitle' | t">
            <p data-testid="preparing-failure">{{ launchProgress()?.failure }}</p>
            @if (launchProgress()?.gitLinkRequired) {
              <generic-button action variant="primary" size="sm" (click)="linkGitAccount()">
                {{ 'attemptPreparing.linkGitAccount' | t }}
              </generic-button>
            }
            <generic-button
              #openingRetryButton
              action
              variant="secondary"
              size="sm"
              (click)="retryOpening()"
            >
              {{ 'attemptPreparing.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (terminal()) {
          <generic-callout
            tone="danger"
            [title]="
              technicalTerminal()
                ? ('attemptLaunch.aborted.title' | t)
                : ('workspaceStatus.failedTitle' | t)
            "
          >
            <p data-testid="workspace-failure">{{ terminalReason() }}</p>
            @if (unknownStartFailureCode(); as startFailureCode) {
              <small data-testid="workspace-failure-code">{{ startFailureCode }}</small>
            }
            @if (technicalTerminal()) {
              <p>{{ 'attemptLaunch.aborted.notStarted' | t }}</p>
              @if (cleanupNote(); as cleanup) {
                <p data-testid="workspace-cleanup">{{ cleanup }}</p>
              }
              @if (compensation(); as compensationText) {
                <p data-testid="workspace-compensation">{{ compensationText }}</p>
              } @else if (compensationUnknown()) {
                <p data-testid="workspace-compensation-unknown">
                  {{ 'attemptLaunch.aborted.compensation.UNKNOWN' | t }}
                </p>
              } @else if (compensationChecking()) {
                <p data-testid="workspace-compensation-checking">
                  {{ 'attemptLaunch.aborted.compensation.CHECKING' | t }}
                </p>
              }
            }
            <generic-button
              #startAgainButton
              action
              variant="primary"
              size="sm"
              (click)="startAgain()"
              data-testid="workspace-start-again"
            >
              {{
                (technicalTerminal()
                  ? 'attemptLaunch.aborted.startAgain'
                  : 'workspaceStatus.failedAction'
                ) | t
              }}
            </generic-button>
          </generic-callout>
          <ng-container [ngTemplateOutlet]="sessionStatus" />
        } @else if (attemptUnknown()) {
          <generic-callout tone="danger" [title]="'attemptLaunch.notOpenTitle' | t">
            <p>{{ 'attemptLaunch.notOpenBody' | t }}</p>
            <generic-button
              action
              variant="secondary"
              size="sm"
              (click)="startAgain()"
              data-testid="attempt-not-open-back"
            >
              {{ 'attemptLaunch.aborted.startAgain' | t }}
            </generic-button>
          </generic-callout>
        } @else {
          <app-launch-wizard
            [heading]="title()"
            [titleLoading]="titleLoading()"
            [facts]="summary.facts()"
            [helpers]="summary.helpers()"
            [introStatement]="summary.statement()"
            [statement]="statement()"
            [markdown]="statementIsMarkdown()"
            [statementLoading]="detailLoading()"
            [statementFailed]="detailFailed()"
            [mandatoryKind]="mandatoryKind()"
            [resumeStage]="resumeStage()"
            [deadlineLeft]="deadlineLeft()"
            [deadlineClose]="deadlineClose()"
            [chips]="chips()"
            [repoStatus]="workspaceStatus()"
            [state]="launchState()"
            [waitingForActivation]="waitingForActivation()"
            [selectedOs]="selectedOs()"
            [shell]="shell()"
            [shells]="shells()"
            [macosInstallCommand]="macosInstallCommand()"
            [runCommand]="runCommand()"
            [code]="visibleCode()"
            [canRequest]="canRequest()"
            [codeForOtherSystem]="codeForOtherRuntime()"
            [troubles]="troubles()"
            [diagnostics]="diagnostics"
            [showPairing]="pairingApplies()"
            [pairingCode]="pairingCode()"
            (requestCode)="requestCode()"
            (shellChange)="shell.set($event)"
            (osChange)="pickOs($event)"
            (codeExpired)="timerExpired.set(true)"
            (stageChange)="wizardProgress.save(challengeIdOfAttempt(), $event)"
          >
            <div launchStatus>
              @if (motorUnavailable()) {
                <p role="status">{{ motorCheckNote() }}</p>
              }
              <ng-container [ngTemplateOutlet]="sessionStatus" />
            </div>
          </app-launch-wizard>
        }
      }

      <ng-template #sessionStatus>
        <div class="launch-status">
          <p class="tpi-sr-only">{{ 'attemptLaunch.statusTitle' | t }}</p>
          <!--
            Only the status sentence goes in this live region: the last signal time and the
            deadline change on their own and must never be announced.
          -->
          <div class="status-badges">
            <div
              class="status-pill"
              [attr.aria-live]="technicalTerminal() ? 'off' : 'polite'"
              [attr.data-tone]="statusTone()"
            >
              <generic-status-label
                [label]="statusView().label"
                [tone]="statusTone()"
                data-testid="session-status"
              />
            </div>
            @if (!technicalTerminal() && workspaceStatus(); as workspace) {
              <app-workspace-chip [status]="workspace" />
            }
          </div>
          <!--
            Only the phase sentence goes in its own live region: it changes when the attempt moves
            from preparing to waiting for the app to active (or aborts), never with the clock.
          -->
          @if (lifecycleNote(); as note) {
            <p class="tpi-sr-only" data-testid="academic-timer-note" aria-live="polite">
              {{ note }}
            </p>
          }
          <!-- Outside the live region on purpose: it changes on its own and is never announced. -->
          @if (lastSignalText(); as lastSignal) {
            <p class="launch-signal" data-testid="last-signal">
              {{ 'attemptLaunch.lastSignal' | t: { time: lastSignal } }}
            </p>
          }
          <!-- The poll is quiet: when it fails, this sentence says the status may be old. -->
          @if (statusStale()) {
            <p class="launch-signal" data-testid="status-stale">
              {{ 'attemptLaunch.statusStale' | t }}
            </p>
          }
        </div>
      </ng-template>
    </section>
  `,
  styleUrl: './attempt-launch-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptLaunchPageComponent {
  private readonly theme = inject(ThemeService);
  private readonly appearance = inject(AppearanceService);
  private readonly palette = inject(PaletteService);
  private readonly accent = inject(AccentService);
  private readonly pairing = inject(AssessmentPairingService);
  private readonly handoff = inject(PracticalLaunchHandoff);
  private readonly challenges = inject(PracticalChallengesService);
  private readonly viewport = inject(ViewportService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly regionalFormat = inject(RegionalFormatService);
  protected readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly startAgainButton = viewChild<GenericButton, ElementRef<HTMLElement>>(
    'startAgainButton',
    { read: ElementRef },
  );
  private readonly openingRetryButton = viewChild<GenericButton, ElementRef<HTMLElement>>(
    'openingRetryButton',
    { read: ElementRef },
  );
  private openingPhase: 'preparing' | 'failed' | null = null;
  /** True while the page was showing a non-terminal state, so only that transition moves focus. */
  private terminalWatched = false;
  private workspaceWatched = false;
  /**
   * The selected system and the macOS installer. The pick of this page wins over the one
   * made on the screen that created the attempt; the wizard only displays them.
   */
  private readonly launchEnvironment = createLaunchEnvironment({
    // The preparing screen keeps the pick under the id of the opening navigation, which is not
    // always the practical challenge id (variants): read it from the same place the stage is.
    challengeId: () =>
      this.handoff.launchedChallengeOf(this.attemptId()) ?? this.challengeIdOfAttempt(),
  });
  protected readonly selectedOs = this.launchEnvironment.selectedOs;
  /** The runtime a code is issued for: the VM on macOS, the container anywhere else. */
  private readonly selectedRuntime = computed((): PairingRuntime =>
    this.selectedOs() === 'macos' ? 'vm' : 'container',
  );
  readonly macosInstallCommand = this.launchEnvironment.macosInstallCommand;

  /** Attempt id, bound from the `attempts/:attemptId` route parameter. */
  readonly attemptId = input<string>();
  /**
   * Attempt detail read by the parent page. The launch page only consumes it, so opening an
   * attempt does not read it again here.
   */
  readonly attemptResource = input.required<HttpResourceRef<AttemptDetail | undefined>>();
  /** Challenge detail read by the entry and shared with this page. */
  readonly challengeResource =
    input.required<HttpResourceRef<PracticalChallengeDetail | undefined>>();
  readonly starting = input(false);
  readonly automaticStart = input(false);
  readonly launchProgress = this.handoff.progress;

  /**
   * Unit the attempt was opened from, when the entry point provided it: the page then offers a
   * direct way back to that unit in the roadmap. Null when the course or the unit is unknown.
   */
  /**
   * Where the attempt came from: the course page that opened it, or the unit of the world. Null
   * when the entry point named neither.
   */
  get returnLink(): AttemptReturnLink | null {
    return attemptReturnLink(this.router, this.router.url, this.route.snapshot.queryParamMap);
  }

  /**
   * A failed repository consumed nothing, so the way to retry is a new attempt opened from the
   * challenge itself: this leads to the unit it was opened from, or to the courses when unknown.
   */
  startAgain(): void {
    const target = this.returnLink?.target;
    if (target) goToReturnLink(this.router, target);
    else void this.router.navigate(['/courses']);
  }

  readonly shells = computed((): readonly LaunchShellOption[] => {
    this.i18n.lang();
    return SHELL_IDS.map(id => ({
      id,
      label: id === 'cmd' ? this.i18n.t('attemptLaunch.shells.cmd') : 'PowerShell',
    }));
  });
  readonly troubles = computed(() => {
    this.i18n.lang();
    return dockerRunTroubles(this.i18n);
  });
  readonly diagnostics = DOCKER_DIAGNOSTICS.join('\n');
  readonly isDesktop = this.viewport.isDesktop;
  /*
   * Everything tied to one attempt is a linkedSignal keyed on the attempt id: the router reuses
   * this component instance when only the `:attemptId` parameter changes, and the pairing code,
   * the failure or the wait of attempt A must never show under attempt B.
   */
  private readonly issued = linkedSignal<string | undefined, IssuedCode | null>({
    source: () => this.attemptId(),
    computation: () => null,
  });
  /** The last code issued, whatever runtime it is for. */
  readonly code = computed(() => this.issued()?.code ?? null);
  /** The kit countdown reported zero. A second, independent check lives in `codeExpired`. */
  protected readonly timerExpired = linkedSignal<string | undefined, boolean>({
    source: () => this.attemptId(),
    computation: () => false,
  });
  readonly failure = linkedSignal<string | undefined, PairingFailureView | null>({
    source: () => this.attemptId(),
    computation: () => null,
  });
  readonly requesting = linkedSignal<string | undefined, boolean>({
    source: () => this.attemptId(),
    computation: () => false,
  });
  private readonly automaticRequestAttempted = linkedSignal<string | undefined, boolean>({
    source: () => this.attemptId(),
    computation: () => false,
  });
  readonly validAttempt = computed(() => /^[A-Za-z0-9-]{1,64}$/.test(this.attemptId() ?? ''));
  /** The attempt to read from the backend: only a valid one, on a computer. */
  private readonly activeAttemptId = computed(() =>
    this.validAttempt() && this.isDesktop() ? this.attemptId() : undefined,
  );
  /** Desktop session status, read only for a valid attempt on a computer (SWF-005). */
  private readonly statusResource = this.pairing.sessionStatusResource(() =>
    this.activeAttemptId(),
  );
  /** Last status read for the current attempt; a failed read keeps the previous one. */
  readonly status = linkedSignal<
    { readonly attemptId: string | undefined; readonly status: AssessmentSessionStatus | null },
    AssessmentSessionStatus | null
  >({
    source: () => ({
      attemptId: this.attemptId(),
      status: this.statusResource.hasValue() ? this.statusResource.value() : null,
    }),
    computation: (next, previous) =>
      next.status ??
      (previous !== undefined && previous.source.attemptId === next.attemptId
        ? previous.value
        : null),
  });
  /**
   * Whether the last status read failed, so the status shown is the last one known. It holds
   * while the next read is in flight, and clears with the first read that answers.
   */
  readonly statusStale = linkedSignal<
    {
      readonly attemptId: string | undefined;
      readonly failed: boolean;
      readonly answered: boolean;
    },
    boolean
  >({
    source: () => ({
      attemptId: this.attemptId(),
      failed: this.statusResource.error() !== undefined,
      answered: this.statusResource.hasValue(),
    }),
    computation: (next, previous) => {
      if (next.failed) return true;
      if (next.answered || !previous || previous.source.attemptId !== next.attemptId) return false;
      return previous.value;
    },
  });
  readonly shell = signal<RunCommandShell>('powershell');
  /** Until when the backend asked to wait before another code (rate limit). */
  private readonly waitUntilMs = linkedSignal<string | undefined, number>({
    source: () => this.attemptId(),
    computation: () => 0,
  });
  private waitTimer: ReturnType<typeof setTimeout> | undefined;
  /**
   * Clock of the page: it moves on every status read, when a code arrives and every second while
   * a code is live, so the deadline sentence and the expiry of the code are never stale.
   */
  private readonly nowMs = signal(Date.now());
  /**
   * True once the student asks for another code while the app is connected: the connected
   * confirmation gives way to the new commands until the old connection drops.
   */
  private readonly connectionDismissed = linkedSignal<string | undefined, boolean>({
    source: () => this.attemptId(),
    computation: () => false,
  });

  private readonly attemptDetail = computed(() => {
    const resource = this.attemptResource();
    return resource.hasValue() ? resource.value() : undefined;
  });
  private readonly challengeDetail = computed(() => {
    const resource = this.challengeResource();
    return resource.hasValue() ? resource.value() : undefined;
  });
  /** The attempt detail is on its way and nothing is known yet. */
  readonly detailLoading = computed(
    () =>
      this.starting() ||
      (this.attemptResource().isLoading() && this.attemptDetail() === undefined) ||
      (httpStatusOf(this.attemptResource().error()) === 404 &&
        !this.terminal() &&
        !this.attemptUnknown()),
  );
  /** A missing Practical row is retried while the attempt is being registered. */
  readonly detailFailed = computed(
    () => this.attemptResource().error() !== undefined && !this.detailLoading(),
  );
  /** The challenge facts are on their way (the attempt names the challenge first). */
  readonly chipsLoading = computed(
    () =>
      this.isDesktop() &&
      this.validAttempt() &&
      this.challengeDetail() === undefined &&
      this.challengeResource().error() === undefined &&
      (this.detailLoading() || this.challengeResource().isLoading()),
  );
  /** The challenge title, or a generic one while it is unknown or could not be read. */
  readonly title = computed(() => {
    this.i18n.lang();
    const title = this.attemptDetail()?.challengeTitle?.trim();
    return (title === '' ? undefined : title) ?? this.i18n.t('attemptLaunch.title');
  });
  readonly titleLoading = computed(() => this.isDesktop() && this.detailLoading());
  readonly statement = computed(() => this.attemptDetail()?.statement ?? null);
  /** The challenge type authors its statement as Markdown, so the brief renders it. */
  readonly statementIsMarkdown = computed(() =>
    rendersStatementAsMarkdown(this.challengeDetail()?.type),
  );
  /** The requirement every new attempt of this challenge is pinned to, from its exact type. */
  readonly mandatoryKind = computed(() => mandatoryConditionKind(this.challengeDetail()?.type));
  protected readonly wizardProgress = inject(LaunchWizardProgressService);
  /** The rules of the attempt, as the introduction said them; empty without the course. */
  protected readonly summary = launchIntroSummary(
    () => this.route.snapshot.queryParamMap.get('courseId') ?? undefined,
    // Known at once when the attempt comes from the preparing screen, so the statement and the
    // rules of the introduction are there from the first frame.
    () =>
      this.handoff.launchedChallengeOf(this.attemptId()) ??
      this.attemptDetail()?.practicalChallengeId,
    () => this.handoff.introRulesOf(this.attemptId()),
    () => this.handoff.introStatementOf(this.attemptId()),
  );
  /** Challenge of the attempt, once the attempt is read. */
  readonly challengeIdOfAttempt = computed(
    () => this.attemptDetail()?.practicalChallengeId ?? null,
  );
  /** The level the student was on while the attempt was being created, to go on from there. */
  readonly resumeStage = computed(() => {
    // Known at once when the attempt comes from the preparing screen, so the wizard never shows
    // the statement first and then jumps: the student already read it on the introduction.
    const launchedFrom = this.handoff.launchedChallengeOf(this.attemptId());
    const challengeId = launchedFrom ?? this.challengeIdOfAttempt();
    return this.wizardProgress.stage(challengeId) ?? (launchedFrom ? 1 : null);
  });
  /** Language, difficulty and modality as chips; empty until the challenge is read. */
  readonly languageCatalog = inject(LanguageCatalogService);
  readonly firstLanguageDownload = computed(() => {
    const language = this.challengeDetail()?.language;
    return !!language && language !== 'JAVA';
  });
  readonly chips = computed((): readonly LaunchBriefChip[] => {
    this.i18n.lang();
    const challenge = this.challengeDetail();
    return challenge
      ? challengeBriefChips(
          this.i18n,
          challenge,
          this.languageCatalog.definition(challenge.language).label,
        )
      : [];
  });

  /** State of the repository when the backend reports one; null (no chip) otherwise. */
  readonly workspaceStatus = computed(() => knownWorkspaceStatus(this.status()));
  /**
   * Truthful phase of the async attempt (contract revision 1). It is read from Practical's own
   * status; an older backend without the fields keeps the previous page untouched.
   */
  readonly lifecycle = computed(() => {
    this.i18n.lang();
    return describeAttemptLifecycle(this.i18n, this.status());
  });
  /** The attempt was closed for a technical reason: there is no timer, code nor launch anymore. */
  readonly aborted = computed(() => this.lifecycle().aborted);
  /** Sentence about the academic timer before/after activation, or null when there is none. */
  readonly lifecycleNote = computed(() => this.lifecycle().note);
  readonly waitingForActivation = computed(
    () => this.lifecycle().phase === 'preparing' || this.lifecycle().phase === 'waitingDesktop',
  );
  readonly abortReason = computed(() => this.lifecycle().abortReason ?? '');
  readonly cleanupNote = computed(() => this.lifecycle().cleanup);
  /**
   * Challenge id the Engine/Motor knows for this attempt. It is not `practicalChallengeId` (the
   * Practical identity): the opening navigation carries the Engine id as `desafioId`, and the
   * entry saved for the attempt keeps it too, so a reload or a direct visit can still read the
   * compensation without assuming both ids are equal.
   */
  private readonly motorChallengeId = computed<string | undefined>(() => {
    const attemptId = this.activeAttemptId();
    if (!attemptId) return undefined;
    return (
      this.route.snapshot.queryParamMap.get('desafioId') ??
      readAttemptItems(attemptId)?.challengeId ??
      undefined
    );
  });
  /**
   * Practical has no row for the attempt (404). The Motor already returned the identity before
   * this route, so this is not a connectivity failure and it must never be read as an abort.
   */
  private readonly practicalMissing = computed(
    () => httpStatusOf(this.statusResource.error()) === 404,
  );
  /**
   * Motor's read of the attempt: the identity truth while Practical cannot show the row, and the
   * only compensation truth for a technical end. It never toasts.
   */
  private readonly lifecycleResource = this.challenges.attemptLifecycleResource(
    () => (this.aborted() || this.practicalMissing() ? this.motorChallengeId() : undefined),
    () => (this.aborted() || this.practicalMissing() ? this.activeAttemptId() : undefined),
  );
  /** Motor's own phase for the attempt; null while unknown or not read. */
  private readonly motorPhase = computed<string | null>(() =>
    this.lifecycleResource.hasValue()
      ? (this.lifecycleResource.value()?.provisioningPhase ?? null)
      : null,
  );
  private readonly motorStatus = computed<string | null>(() =>
    this.lifecycleResource.hasValue() ? (this.lifecycleResource.value()?.status ?? null) : null,
  );
  /**
   * Motor says the preparation ended technically. Only its compensation phases carry that meaning;
   * a plain 404 or an HTTP failure never does.
   */
  readonly motorTerminal = computed(() => this.motorPhase()?.startsWith('COMPENSATION_') === true);
  /** Motor does not know this attempt either: the link points to nothing verifiable. */
  private readonly motorMissing = computed(
    () => httpStatusOf(this.lifecycleResource.error()) === 404,
  );
  /** Motor closed the attempt without a compensation phase: no technical claim may be invented. */
  private readonly motorClosedWithoutPhase = computed(
    () =>
      !this.motorTerminal() &&
      (this.motorStatus() === 'FAILED' || this.motorStatus() === 'CANCELLED'),
  );
  private readonly motorKnown = computed(() => this.motorChallengeId() !== undefined);
  /** Motor answered with a value and no error: the only positive projection that proves anything. */
  private readonly motorAnswered = computed(
    () => this.lifecycleResource.hasValue() && this.lifecycleResource.error() === undefined,
  );
  /**
   * Practical has no row and Motor has not answered yet (loading or failed): the page cannot claim
   * either preparation or an unknown attempt, so it stays neutral.
   */
  readonly motorUnsettled = computed(
    () =>
      this.practicalMissing() && this.motorKnown() && !this.motorAnswered() && !this.motorMissing(),
  );
  /** Motor failed for a reason other than "not found": the page stops asking it again. */
  private readonly motorUnavailable = computed(
    () =>
      this.practicalMissing() &&
      this.lifecycleResource.error() !== undefined &&
      !this.motorMissing(),
  );
  /** Neutral sentence while Motor has not answered: checking, or unavailable after a failure. */
  readonly motorCheckNote = computed(() => {
    this.i18n.lang();
    return this.motorUnavailable()
      ? this.i18n.t('attemptLaunch.motorPending.unavailable')
      : this.i18n.t('attemptLaunch.motorPending.checking');
  });
  /**
   * Practical has no row yet but Motor proves the attempt exists: the page waits truthfully,
   * without offering a code Practical cannot issue until the row appears.
   */
  readonly awaitingMotor = computed(
    () =>
      this.practicalMissing() &&
      this.motorKnown() &&
      this.motorAnswered() &&
      !this.motorMissing() &&
      !this.motorClosedWithoutPhase() &&
      !this.motorTerminal(),
  );
  /** Neither service can name this attempt: offer the way back, never a retry that cannot work. */
  readonly attemptUnknown = computed(
    () =>
      this.practicalMissing() &&
      (!this.motorKnown() || this.motorMissing() || this.motorClosedWithoutPhase()),
  );
  /** Technical compensation text from Motor; null when there is nothing proved to say. */
  readonly compensation = computed(() => {
    this.i18n.lang();
    const phase = this.lifecycleResource.hasValue()
      ? this.lifecycleResource.value()?.provisioningPhase
      : null;
    return describeCompensation(this.i18n, phase);
  });
  /** The attempt ended technically (Practical abort or Motor compensation): no launch anymore. */
  readonly technicalTerminal = computed(() => this.aborted() || this.motorTerminal());
  /** No Engine challenge id means this link cannot consult the compensation; never guess one. */
  readonly compensationUnknown = computed(
    () => this.technicalTerminal() && !this.motorChallengeId(),
  );
  /** The Engine id is known but Motor has not answered yet: say it is being checked. */
  readonly compensationChecking = computed(
    () => this.technicalTerminal() && !this.compensationUnknown() && this.compensation() === null,
  );
  /** Motor may still confirm the compensation, so the page keeps reading the lifecycle. */
  private readonly compensationPending = computed(() => {
    if (!this.technicalTerminal() || !this.motorChallengeId()) return false;
    return compensationStillPending(this.motorPhase());
  });
  /**
   * The repository failed for good: this attempt has no workspace, so the page offers no launch and
   * stops reading the status on its own (the student can still re-read it by hand).
   */
  readonly workspaceFailed = computed(() => this.workspaceStatus() === 'FAILED');
  /** Nothing can be launched from this attempt: a failed repository or a technical end. */
  readonly terminal = computed(() => this.technicalTerminal() || this.workspaceFailed());
  /**
   * Why the attempt ended, using each service only for its own truth. Without a Practical reason
   * (its row may not exist) the text stays generic: a 404 never diagnoses Git or refunds.
   */
  readonly terminalReason = computed(() => {
    this.i18n.lang();
    const startFailure = this.technicalTerminal() ? this.workspaceStartFailureText() : null;
    if (startFailure) return startFailure;
    if (this.aborted()) return this.abortReason();
    if (this.workspaceFailed()) return this.i18n.t('workspaceStatus.failedBody');
    return this.i18n.t('attemptLaunch.aborted.reasons.generic');
  });
  /**
   * Motor's stable code for a repository refused at the start, read only once Motor answered.
   * Absent on successful attempts and older Motors, so the page keeps its previous text.
   */
  private readonly workspaceStartFailureCode = computed<string | null>(() => {
    if (!this.lifecycleResource.hasValue()) return null;
    return this.lifecycleResource.value()?.workspacePreparationError ?? null;
  });
  /** Explanation of a known start failure code; null when there is no code or it is unknown. */
  private readonly workspaceStartFailureText = computed(() => {
    this.i18n.lang();
    return describeWorkspaceStartFailure(this.i18n, this.workspaceStartFailureCode());
  });
  /** An unknown start failure code, shown in small print next to the generic text. */
  readonly unknownStartFailureCode = computed<string | null>(() => {
    const code = this.workspaceStartFailureCode();
    if (!this.technicalTerminal() || !code || isKnownWorkspaceStartFailure(code)) return null;
    return code;
  });
  /** Time between status reads: fast while Practical catches up, slow once final. */
  private readonly pollMs = computed(() => {
    if (this.technicalTerminal() || this.workspaceFailed()) return SESSION_STATUS_POLL_MS;
    return this.awaitingMotor()
      ? WORKSPACE_PROVISIONING_POLL_MS
      : sessionPollIntervalMs(this.status(), SESSION_STATUS_POLL_MS);
  });
  /**
   * Whether the page reads the status again on its own (SWF-005). A technical end keeps reading
   * while Practical cleans up or Motor may still confirm compensation; a link neither service
   * knows stops instead of polling a dead identity. While Practical has no row, the page keeps
   * reading both services until the row appears or Motor settles the preparation.
   */
  private readonly pollActive = computed(() => {
    if (!this.validAttempt() || this.attemptId() === undefined || !this.isDesktop()) return false;
    if (this.practicalMissing()) {
      if (!this.motorKnown() || this.motorMissing() || this.motorClosedWithoutPhase()) return false;
      if (this.motorTerminal()) {
        return compensationStillPending(this.motorPhase()) || this.lifecycle().cleanupPending;
      }
      return true;
    }
    if (this.technicalTerminal()) {
      return this.lifecycle().cleanupPending || this.compensationPending();
    }
    return !this.statusView().closed && !this.workspaceFailed();
  });

  readonly statusView = computed(() => {
    this.i18n.lang();
    if (this.technicalTerminal()) {
      return {
        label: this.i18n.t('attemptLaunch.aborted.status'),
        tone: 'danger' as const,
        closed: true,
      };
    }
    return describeSessionStatus(this.i18n, this.status() ?? { session: 'NONE' });
  });
  /** Tone of the session status in the kit status label. */
  protected readonly statusTone = computed(() => STATUS_LABEL_TONES[this.statusView().tone]);
  private readonly effectiveDeadline = computed(() => {
    const lifecycle = this.lifecycle();
    // An activation-required attempt has no academic deadline until Practical applies the
    // activation: a stale or pre-filled deadline must never be shown as if the timer had started.
    if (this.statusView().closed || (lifecycle.activationRequired && !lifecycle.timerStarted)) {
      return null;
    }
    const status = this.status();
    return (
      (lifecycle.timerStarted
        ? (status?.activationDeadline ?? status?.deadline)
        : status?.deadline) ?? null
    );
  });
  /** When the deadline falls and the time left ("30/10, 08:39 · faltan 17 días 4 h"), not a countdown. */
  readonly deadlineText = computed(() => {
    this.i18n.lang();
    const deadline = this.effectiveDeadline();
    const left = timeLeftUntil(deadline, this.nowMs());
    if (!deadline || left === null) {
      return null;
    }
    return this.i18n.t('attemptLaunch.deadlineValue', {
      date: this.regionalFormat.dateTime(deadline),
      left: formatTimeLeft(this.i18n, left),
    });
  });
  /** Time left until the deadline ("17 días 4 h"), for the summary of the wizard. */
  readonly deadlineLeft = computed(() => {
    this.i18n.lang();
    const left = timeLeftUntil(this.effectiveDeadline(), this.nowMs());
    return left === null ? null : formatTimeLeft(this.i18n, left);
  });
  /** When the deadline falls ("30/10, 08:39"), for the summary of the wizard. */
  readonly deadlineClose = computed(() => {
    const deadline = this.effectiveDeadline();
    return deadline ? this.regionalFormat.dateTime(new Date(deadline)) : null;
  });
  /** Time of the last signal of the app (HH:mm:ss), or null when it never sent one. */
  readonly lastSignalText = computed(() => {
    this.i18n.lang();
    const signalAt = this.status()?.lastSignalAt;
    return signalAt ? this.regionalFormat.timeWithSeconds(signalAt) : null;
  });
  /**
   * The code on screen is no longer valid. The kit countdown can be paused by the student (its own
   * "Pausar" button) and then never emits `expired`, so the expiry date of the code is compared with
   * the page clock as well: whichever happens first wins.
   */
  readonly codeExpired = computed(() => {
    const current = this.code();
    return (
      this.timerExpired() || (current !== null && isInstantPassed(current.expiresAt, this.nowMs()))
    );
  });
  /** A code is on screen and still valid, so the clock must keep ticking. */
  private readonly codeLive = computed(() => this.visibleCode() !== null && !this.codeExpired());
  /** The current code, hidden once the attempt ended or Practical cannot issue one yet. */
  readonly visibleCode = computed(() =>
    this.terminal() || this.practicalMissing() || this.statusView().closed
      ? null
      : this.issued()?.runtime === this.selectedRuntime()
        ? this.code()
        : null,
  );
  /** A code that still works exists, but for the other runtime than the selected system's. */
  readonly codeForOtherRuntime = computed(
    () => this.issued() !== null && this.visibleCode() === null && this.hasLiveOtherCode(),
  );
  private hasLiveOtherCode(): boolean {
    const issued = this.issued();
    return (
      issued !== null &&
      issued.runtime !== this.selectedRuntime() &&
      !this.timerExpired() &&
      !isInstantPassed(issued.code.expiresAt, this.nowMs()) &&
      !this.terminal() &&
      !this.statusView().closed
    );
  }
  /** The moment of the student, which decides what the flow shows. */
  readonly launchState = computed(() => {
    const state = deriveLaunchState({
      closed: this.statusView().closed,
      connected: isAppConnected(this.status()) && !this.connectionDismissed(),
      hasCode: this.visibleCode() !== null,
      codeExpired: this.codeExpired(),
    });
    if (state === 'closed' || state === 'connected' || state === 'live' || state === 'expired') {
      return state;
    }
    const waitingForCode =
      this.automaticStart() &&
      !this.failure() &&
      (!this.statusResource.error() || this.practicalMissing()) &&
      (!this.automaticRequestAttempted() || this.requesting());
    return this.starting() || this.motorUnsettled() || this.awaitingMotor() || waitingForCode
      ? 'preparing'
      : state;
  });
  /** Linking an app that is already open only helps while a code is, or can be, requested. */
  readonly pairingApplies = computed(() =>
    (['empty', 'live', 'expired'] as const).some(state => state === this.launchState()),
  );
  /** The code to type in an app that is already open: only a live one. */
  readonly pairingCode = computed(() =>
    this.launchState() === 'live' ? (this.visibleCode()?.code ?? null) : null,
  );
  /**
   * The one-line `docker run` with the current code, the reason it could not be built, or null
   * without a published image.
   */
  readonly runCommand = computed((): RunCommandResult<string> | null => {
    const current = this.visibleCode();
    if (!current?.desktopImageRef) {
      return null;
    }
    const command = buildRunCommand(
      {
        imageRef: current.desktopImageRef,
        pairingCode: current.code,
        appearance: `${this.theme.theme()}:${this.appearance.appearance()}:${this.palette.palette()}:${this.accent.accent()?.slice(1) ?? 'default'}`,
      },
      this.shell(),
    );
    return command.ok ? { ok: true, value: command.value.singleLine } : command;
  });
  /** The `docker pull` of the image, or null for a local image or no image. */
  readonly canRequest = computed(
    () =>
      !this.starting() &&
      !this.requesting() &&
      !this.terminal() &&
      !this.practicalMissing() &&
      !this.statusView().closed &&
      this.failure()?.canRequestCode !== false &&
      Date.now() >= this.waitUntilMs(),
  );

  constructor() {
    // Reads the desktop session status again every few seconds while the page is open, so the
    // student sees the app connect without reloading (SWF-005). The resource reads it the first
    // time, and each reload cancels a read still in flight. A closed attempt and a failed
    // repository stop the clock: nothing the backend says afterwards can change the page.
    effect(onCleanup => {
      if (!this.pollActive()) {
        return;
      }
      const timer = setInterval(() => {
        this.nowMs.set(Date.now());
        this.statusResource.reload();
        if (httpStatusOf(this.attemptResource().error()) === 404) this.attemptResource().reload();
        if (this.aborted() || (this.practicalMissing() && !this.motorUnavailable())) {
          this.lifecycleResource.reload();
        }
      }, this.pollMs());
      onCleanup(() => clearInterval(timer));
    });
    // A live code expires by the clock of the page, whatever the kit countdown does.
    effect(onCleanup => {
      if (!this.codeLive()) {
        return;
      }
      const timer = setInterval(() => this.nowMs.set(Date.now()), 1000);
      onCleanup(() => clearInterval(timer));
    });
    // A status read is a fresh moment to compare the clock against.
    effect(() => {
      this.status();
      untracked(() => this.nowMs.set(Date.now()));
    });
    // A pending rate-limit wait belongs to its attempt and to this page.
    effect(onCleanup => {
      this.attemptId();
      onCleanup(() => this.clearWait());
    });
    // An async attempt awaiting activation needs a code even when its in-memory handoff was lost.
    // Ask once per visit, only after Practical confirms the attempt and no desktop is active.
    effect(() => {
      const attemptId = this.attemptId();
      const armedAttemptId = this.handoff.codeRequestAttemptId();
      const status = this.status();
      const awaitingPairing =
        status?.activationRequired === true &&
        status.activationState === 'PENDING' &&
        status.session !== 'ACTIVE';
      if (
        !this.validAttempt() ||
        attemptId === undefined ||
        !this.isDesktop() ||
        !this.statusResource.hasValue() ||
        !this.canRequest() ||
        this.terminal() ||
        this.automaticRequestAttempted() ||
        (armedAttemptId !== attemptId && !awaitingPairing)
      ) {
        return;
      }
      untracked(() => {
        this.handoff.consumeCodeRequest(attemptId);
        this.automaticRequestAttempted.set(true);
        this.requestCode();
      });
    });
    effect(() => {
      const phase = this.starting() ? (this.launchProgress()?.phase ?? null) : null;
      untracked(() => {
        const failed = this.openingPhase === 'preparing' && phase === 'failed';
        this.openingPhase = phase;
        if (failed) {
          afterNextRender(
            () =>
              this.openingRetryButton()
                ?.nativeElement.querySelector<HTMLButtonElement>('button')
                ?.focus(),
            { injector: this.injector },
          );
        }
      });
    });
    // The failure or the technical abort replaces the launch flow under the student's hands. The
    // callout announces it (it is a live region) and focus moves to its main action, but only on
    // that transition: a page opened already terminal never moves the focus.
    effect(() => {
      const terminal = this.terminal();
      const pending = this.awaitingMotor();
      untracked(() => {
        const swapped = terminal && this.terminalWatched;
        this.terminalWatched =
          !terminal && (this.status() !== null || pending || this.motorUnsettled());
        if (swapped) {
          afterNextRender(
            () =>
              this.startAgainButton()
                ?.nativeElement.querySelector<HTMLButtonElement>('button')
                ?.focus(),
            { injector: this.injector },
          );
        }
      });
    });
    // Once the old connection drops the confirmation may come back for the next one.
    effect(() => {
      if (!isAppConnected(this.status())) {
        this.connectionDismissed.set(false);
      }
    });
  }

  retryOpening(): void {
    this.handoff.retry();
  }

  linkGitAccount(): void {
    void this.router.navigate(['/profile'], { queryParams: { tab: 'account' } });
  }

  /** The student picked a system in the wizard. */
  pickOs(os: LaunchOs): void {
    this.launchEnvironment.pickOs(os);
  }

  /** Requests a new code for the attempt; the previous one stops working. */
  requestCode(): void {
    const attemptId = this.attemptId();
    if (!this.canRequest() || attemptId === undefined) {
      return;
    }
    this.requesting.set(true);
    this.failure.set(null);
    const runtime = this.selectedRuntime();
    const request = this.pairing.requestCode(attemptId, runtime === 'vm' ? 'vm' : undefined);
    request.subscribe({
      next: code => {
        if (this.attemptId() !== attemptId) {
          return;
        }
        this.requesting.set(false);
        this.nowMs.set(Date.now());
        this.issued.set({ code, runtime });
        this.timerExpired.set(false);
        this.connectionDismissed.set(isAppConnected(this.status()));
      },
      error: (error: unknown) => {
        if (this.attemptId() !== attemptId) {
          return;
        }
        this.requesting.set(false);
        const view = describePairingFailure(this.i18n, error);
        this.failure.set(view);
        if (view.retryAfterSeconds !== undefined) {
          this.waitFor(view.retryAfterSeconds);
        }
      },
    });
  }

  private waitFor(seconds: number): void {
    this.clearWait();
    this.waitUntilMs.set(Date.now() + seconds * 1000);
    this.waitTimer = setTimeout(() => {
      this.waitTimer = undefined;
      this.waitUntilMs.set(0);
      this.failure.set(null);
    }, seconds * 1000);
  }

  private clearWait(): void {
    if (this.waitTimer !== undefined) {
      clearTimeout(this.waitTimer);
      this.waitTimer = undefined;
    }
  }
}
