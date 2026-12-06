import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { rxResource } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, UrlTree } from '@angular/router';
import { Subscription, catchError, of } from 'rxjs';

import { GenericButton, GenericCallout, GenericPageLoading } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';

import {
  EMPTY_ANSWER,
  InlineAnswer,
  InlineAttemptView,
  InlineResult,
  isInlineType,
  toInlineResult,
} from '../../data-access/inline-attempt.models';
import { LaunchWizardProgressService } from '../../data-access/launch-wizard-progress.service';
import { PracticalLaunchHandoff } from '../../data-access/practical-launch-handoff';
import { InlineAttemptService } from '../../data-access/inline-attempt.service';
import { isSqlUnsupported } from '../../data-access/sql-attempt.models';
import { writeHttpFailure } from '../../data-access/write-http-error';
import {
  AttemptDetail,
  ChallengeType,
  ResolutionMode,
} from '../../data-access/practical-challenges.models';
import {
  AttemptReturnLink,
  attemptReturnLink,
  goToReturnLink,
} from '../../../data-access/attempt-roadmap-link';
import { PracticalChallengesService } from '../../data-access/practical-challenges.service';
import { VPCR_ENABLED } from '../../data-access/vpcr.flag';
import { InlineAttemptWorkbenchComponent } from '../../ui/inline-attempt-workbench/inline-attempt-workbench.component';
import { AttemptEntryComponent } from '../attempt-entry/attempt-entry.component';
import { SqlAttemptComponent } from '../sql-attempt/sql-attempt.component';
import { ReviewAttemptPageComponent } from '../review-attempt-page/review-attempt-page.component';
import { GradeReviewNoticeComponent } from '../../retest/ui/grade-review-notice/grade-review-notice.component';
import { AttemptItemsComponent } from '../../../../accounting/pages/attempt-items/attempt-items.component';

/**
 * Debounce of the autosave, in milliseconds: each edit restarts it, so the answer is saved once
 * the student stops changing it for this long.
 */
export const AUTOSAVE_DELAY_MS = 2000;

/** Poll at most thirty seconds for the backend deadline job, then offer a manual retry. */
export const RESULT_POLL_INTERVAL_MS = 2000;
/** Maximum automatic retries after the initial result read. */
export const MAX_RESULT_POLLS = 15;

/**
 * Code Practical answers (409) while the Motor has not activated an attempt it opened
 * asynchronously: the attempt exists, but its clock is not running and it cannot be read yet.
 */
export const ACTIVATION_PENDING_CODE = 'PRACTICAL_ACTIVATION_PENDING';
/** Wait before reading again a pending attempt whose answer gives no `Retry-After`. */
export const ACTIVATION_RETRY_DEFAULT_MS = 3000;
/** Longest wait between two reads of a pending attempt, whatever the server asks. */
export const ACTIVATION_RETRY_MAX_MS = 10000;
/** Automatic reads of a pending attempt (about two minutes) before offering a manual retry. */
export const MAX_ACTIVATION_POLLS = 40;

/** Wait between two reads of a browser attempt that Practical has not registered yet (404). */
export const BROWSER_ATTEMPT_POLL_MS = 2000;
/**
 * Reads of a browser attempt Practical has not registered yet (about one minute) before handing
 * the page to the attempt entry, which reads the Motor and explains a technical end.
 */
export const MAX_BROWSER_ATTEMPT_POLLS = 30;

/** Where the autosave of the answer stands. */
type SaveState = 'idle' | 'pending' | 'saving' | 'saved' | 'error' | 'conflict' | 'closed';

/**
 * Reads the problem type slug of a failed request (the last segment of the
 * Problem Details `type`).
 * @param error the rejection of a request
 * @returns the slug, or undefined when the error carries none
 */
const problemSlug = (error: unknown): string | undefined =>
  writeHttpFailure(error)?.details.type?.split('/').pop();

/**
 * Wait before reading again an attempt that is pending its activation: the `Retry-After` the
 * server asked for, bounded, or the default when it asked for none.
 * @param error the rejection of the read
 * @returns the wait in milliseconds
 */
const activationRetryMs = (error: unknown): number => {
  const seconds = Number(writeHttpFailure(error)?.details.retryAfter);
  if (!Number.isFinite(seconds) || seconds <= 0) return ACTIVATION_RETRY_DEFAULT_MS;
  return Math.min(seconds * 1000, ACTIVATION_RETRY_MAX_MS);
};

/**
 * Entry page of a practical attempt (`/challenges/practical/attempts/:attemptId`).
 * It first reads the attempt to learn how it is solved. An inline attempt (bug
 * hunting or code completion) is solved right here, in the browser, in the inline
 * workbench: the answer autosaves and, once it is submitted (or the deadline freezes
 * it), the workbench shows the grade, with a way back to the unit of the course. A
 * workspace attempt goes through the attempt entry: it pairs the attempt with the
 * desktop app, except the Sokoban minigame, which it sends to its browser screen.
 */
@Component({
  selector: 'app-practical-attempt-page',
  imports: [
    AttemptEntryComponent,
    GradeReviewNoticeComponent,
    GenericButton,
    GenericCallout,
    GenericPageLoading,
    InlineAttemptWorkbenchComponent,
    SqlAttemptComponent,
    ReviewAttemptPageComponent,
    TPipe,
    AttemptItemsComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-page-loading
      [title]="
        (activating() || openingInBrowser() ? 'inlineAttempt.activating' : 'inlineAttempt.loading')
          | t
      "
      [loading]="
        !launchJourney() &&
        ((!attemptDetail() && !attemptResource.error()) ||
          (!notInline() && viewResource.isLoading() && !view()) ||
          activationWaiting() ||
          browserWaiting())
      "
    />
    <tpi-grade-review-notice [attemptId]="realAttemptId()" />
    <!-- While the attempt is being solved, the way back to the roadmap it was opened from. A graded
       inline attempt offers it in its own actions instead. -->
    @if (showBackToRoadmap()) {
      <div class="back-bar">
        <generic-button variant="ghost" size="sm" (click)="backToOrigin()">
          {{ backToOriginKey() | t }}
        </generic-button>
      </div>
    }
    <!-- With which equipped items the student entered, and once graded which were spent. -->
    @if (realAttemptId(); as id) {
      <app-attempt-items
        class="entry-items"
        [courseId]="entryCourseId"
        [challengeId]="entryChallengeId"
        [attemptId]="id"
        [settled]="settled()"
      />
    }
    @if (attemptResource.error() && !attemptMissing()) {
      <generic-callout tone="danger" [title]="'inlineAttempt.loadFailedTitle' | t">
        <p>{{ 'inlineAttempt.loadFailedBody' | t }}</p>
        <generic-button variant="ghost" size="sm" (click)="reload()">
          {{ 'inlineAttempt.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (isVirtualPeerReview()) {
      <app-review-attempt-page [attemptId]="attemptId()!" />
    } @else if (
      launchJourney() ||
      (attemptMissing() && !browserWaiting()) ||
      notInline() ||
      (attemptDetail() && !inlineMode() && !modeUnknown())
    ) {
      <app-attempt-entry
        [attemptId]="realAttemptId()"
        [attemptResource]="attemptResource"
        [challengeResource]="challengeResource"
        [starting]="starting()"
        [keepLaunch]="launchJourney()"
      />
    } @else if (sqlUnsupported()) {
      <generic-callout tone="info" [title]="'sqlAttempt.unsupportedTitle' | t">
        <p>{{ 'sqlAttempt.unsupportedBody' | t }}</p>
      </generic-callout>
    } @else if (activationSlow()) {
      <generic-callout tone="warning" [title]="'inlineAttempt.activationSlowTitle' | t">
        <p>{{ 'inlineAttempt.activationSlowBody' | t }}</p>
        <generic-button variant="ghost" size="sm" (click)="reload()">
          {{ 'inlineAttempt.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (viewResource.error() && !activationWaiting()) {
      <!-- Never while the Motor activates the attempt: the loading above stays meanwhile. -->
      <generic-callout tone="danger" [title]="'inlineAttempt.loadFailedTitle' | t">
        <p>{{ 'inlineAttempt.loadFailedBody' | t }}</p>
        <generic-button variant="ghost" size="sm" (click)="reload()">
          {{ 'inlineAttempt.retry' | t }}
        </generic-button>
      </generic-callout>
    } @else if (isSql()) {
      <!-- An SQL attempt reads its statement, schema and script from /sql, not from /inline. -->
      <app-sql-attempt #sql [attemptId]="attemptId()" [summaryLink]="summaryLink()" />
    } @else if (view(); as attempt) {
      <app-inline-attempt-workbench
        [type]="attempt.challengeType"
        [challengeTitle]="attempt.title"
        [statement]="attempt.statement"
        [source]="attempt.source"
        [blanks]="attempt.blanks"
        [answer]="answer()"
        [locked]="locked()"
        [submitted]="frozen()"
        [submitting]="submitting()"
        [saveStatus]="saveStatus()"
        [result]="result()"
        [deadline]="attempt.deadline"
        [backLink]="backLink"
        [summaryLink]="summaryLink()"
        (answerChange)="updateAnswer($event)"
        (submitRequest)="submit()"
        (timeUp)="onTimeUp()"
      >
        <div attemptAlerts class="alerts">
          @if ((frozen() || timeUp()) && !result() && !resultUnavailable()) {
            <generic-page-loading
              [title]="'inlineAttempt.result.loading' | t"
              [level]="2"
              [loading]="true"
            />
          }
          @if (resultUnavailable()) {
            <generic-callout tone="warning" [title]="'inlineAttempt.result.failed' | t">
              <generic-button variant="secondary" size="sm" (click)="retryResult()">
                {{ 'inlineAttempt.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          @if (saveState() === 'conflict') {
            <generic-callout tone="warning" [title]="'inlineAttempt.conflictTitle' | t">
              <p>{{ 'inlineAttempt.conflictBody' | t }}</p>
              <generic-button variant="ghost" size="sm" (click)="reloadView()">
                {{ 'inlineAttempt.reload' | t }}
              </generic-button>
            </generic-callout>
          }
          @if (timeUp()) {
            <generic-callout tone="warning" [title]="'inlineAttempt.timeUpTitle' | t">
              <p>{{ 'inlineAttempt.timeUpBody' | t }}</p>
            </generic-callout>
          }
          @if (submitError(); as message) {
            <generic-callout tone="danger" [title]="'inlineAttempt.submit.failedTitle' | t">
              <p>{{ message }}</p>
            </generic-callout>
          }
        </div>
      </app-inline-attempt-workbench>
    }
  `,
  styleUrl: './practical-attempt-page.component.css',
})
export class PracticalAttemptPageComponent {
  /** Attempt id from the route. */
  readonly attemptId = input<string>();
  private readonly handoff = inject(PracticalLaunchHandoff);
  readonly placeholder = computed(() => this.attemptId() === 'pending');
  readonly starting = computed(() => this.placeholder() && this.handoff.progress() !== null);
  readonly realAttemptId = computed(() => (this.placeholder() ? undefined : this.attemptId()));
  private readonly beganPending = signal(false);
  /**
   * Whether the opening keeps the desktop launch view. A challenge solved in the browser never
   * shows it while it opens: the page shows its own loading instead, and the launch view only
   * comes back for a failed opening, which it knows how to explain and retry.
   */
  readonly launchJourney = computed(
    () =>
      (this.placeholder() || this.beganPending() || this.launchedHere()) &&
      !this.inlineMode() &&
      !this.view() &&
      !this.sqlUnsupported() &&
      !this.isVirtualPeerReview() &&
      !this.openingInBrowser(),
  );

  private readonly api = inject(InlineAttemptService);
  private readonly challenges = inject(PracticalChallengesService);
  private readonly i18n = inject(I18nPort);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly courses = inject(CoursesService);
  private readonly vpcrFlag = inject(VPCR_ENABLED);

  readonly courseCohortId = computed(() => this.route.snapshot.queryParamMap.get('courseId'));

  private readonly crumbCourse = rxResource({
    params: () => this.courseCohortId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  readonly parentCrumb = computed<ParentCrumb>(() => {
    const courseId = this.courseCohortId();
    if (courseId) {
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = (course ? cohortDisplayName(course) : '') || null;
      const crumbs: PageCrumb[] = [
        { label: this.i18n.t('navbar.items.courses'), path: '/courses' },
      ];
      if (courseLabel) {
        crumbs.push({
          label: courseLabel,
          path: `/courses/${encodeURIComponent(courseId)}/general`,
        });
      }
      return crumbs;
    }
    return null;
  });

  /**
   * Detail of the attempt, which says how it is solved. It replaces the old
   * probe of the inline endpoint: asking it for a workspace attempt answered
   * 409 not-inline-attempt, an expected conflict that still showed up as a
   * failed request in the browser.
   */
  readonly attemptResource = this.challenges.attemptContextResource(() => this.realAttemptId());

  /**
   * Practical does not expose the attempt yet (or at all). The Motor already returned the
   * identity before this route, so a 404 is not a connectivity failure: the launch entry reads
   * Motor's projection and keeps the screen truthful while the row appears or the preparation
   * ends technically. Any other failure (401, 403, 5xx, network) keeps the existing callout.
   */
  readonly attemptMissing = computed(() => httpStatusOf(this.attemptResource.error()) === 404);

  /** Detail of the attempt, once the read matches the id on the screen. */
  readonly attemptDetail = computed<AttemptDetail | undefined>(() => {
    const value = this.attemptResource.hasValue() ? this.attemptResource.value() : undefined;
    return value?.id === this.attemptId() ? value : undefined;
  });

  private readonly wizardProgress = inject(LaunchWizardProgressService);
  /**
   * The attempt comes from the preparing screen, and its challenge is not known to be solved
   * elsewhere: the wizard is shown at once, without waiting to read how the attempt is solved, so
   * the student goes from the preparing screen to the attempt without a loading screen in between.
   * The reads still run, and an attempt that turns out to be solved in the browser takes over.
   */
  readonly launchedHere = computed(() =>
    this.wizardProgress.showsWizardAtOnce(this.handoff.launchedChallengeOf(this.attemptId())),
  );
  /**
   * Challenge being opened, as the opening names it: the one the preparing screen follows, or
   * the `desafioId` of the route (the Engine id, which is also the id of the base challenge row).
   */
  private readonly openingChallengeId = computed(
    () =>
      this.handoff.progress()?.challengeId ??
      this.route.snapshot.queryParamMap.get('desafioId') ??
      undefined,
  );

  /**
   * The challenge read only while the attempt does not say yet how it is solved: its type tells
   * a browser challenge apart before the Motor answers or Practical registers the attempt.
   */
  readonly openingChallengeResource = this.challenges.challengeContextResource(() =>
    this.attemptDetail()?.resolutionMode ? undefined : this.openingChallengeId(),
  );

  /**
   * The challenge of an attempt that Practical already registered. Read once here and handed
   * to the attempt entry, which used to ask for the same challenge on its own.
   */
  readonly challengeResource = this.challenges.challengeContextResource(
    () => this.attemptDetail()?.practicalChallengeId,
  );

  /** A VPCR attempt opens the review screen, never the desktop launch or the inline workbench. */
  readonly isVirtualPeerReview = computed(() => {
    // With the feature flag off the review screens stay unreachable: the attempt falls back
    // to the launch view until the VPCR visuals are validated.
    if (!this.vpcrFlag) return false;
    // value() throws while the resource is in an error state: a failed challenge read
    // must fall back to the launch view, not crash the page.
    const challenge = this.challengeResource.hasValue()
      ? this.challengeResource.value()
      : undefined;
    const opening = this.openingChallengeResource.hasValue()
      ? this.openingChallengeResource.value()
      : undefined;
    return (
      challenge?.type === ChallengeType.VirtualPeerCodeReview ||
      opening?.type === ChallengeType.VirtualPeerCodeReview
    );
  });

  /**
   * Whether the challenge being opened is solved in the browser (bug hunting, code completion)
   * and its opening has not failed. An SQL query can be answered in the browser or in the desktop
   * app, so it keeps the launch view until the attempt says which.
   */
  readonly openingInBrowser = computed(() => {
    const resource = this.openingChallengeResource;
    const challenge = resource.hasValue() ? resource.value() : undefined;
    return isInlineType(challenge?.type) && this.handoff.progress()?.phase !== 'failed';
  });

  /** Reads of a browser attempt Practical has not registered yet. */
  private readonly browserAttemptPolls = linkedSignal(() => {
    this.attemptId();
    return 0;
  });

  /**
   * Whether the page keeps its loading while Practical registers a browser attempt the Motor
   * already created (404). Once the reads run out, the attempt entry takes over: it reads the
   * Motor and explains a technical end.
   */
  readonly browserWaiting = computed(
    () =>
      this.openingInBrowser() &&
      this.attemptMissing() &&
      this.browserAttemptPolls() < MAX_BROWSER_ATTEMPT_POLLS,
  );

  /** Whether the attempt is solved in the browser. */
  readonly inlineMode = computed(
    () => this.attemptDetail()?.resolutionMode === ResolutionMode.Inline,
  );

  /**
   * Whether the attempt detail does not say how it is solved: practical does not send
   * `resolution_mode` yet. Then the inline endpoint decides, as before the field existed: it
   * answers the inline attempt, or `409 not-inline-attempt` for one solved in the desktop app.
   */
  readonly modeUnknown = computed(() => {
    const detail = this.attemptDetail();
    return !!detail && detail.resolutionMode == null;
  });

  /** The inline attempt, read when the attempt says it is solved here or does not say how. */
  readonly viewResource = this.api.viewResource(() =>
    !this.isVirtualPeerReview() && (this.inlineMode() || this.modeUnknown())
      ? this.attemptId()
      : undefined,
  );

  /** Whether the backend answered that the attempt is solved in the desktop app. */
  readonly notInline = computed(() => {
    const error = this.viewResource.error();
    return error !== undefined && problemSlug(error) === 'not-inline-attempt';
  });

  /** The inline attempt. */
  readonly view = computed<InlineAttemptView | undefined>(() => {
    const wire = this.viewResource.hasValue() ? this.viewResource.value() : undefined;
    return wire && wire.attempt_id === this.attemptId() ? this.api.toView(wire) : undefined;
  });

  /** Whether the attempt is an SQL one, which has its own workspace. */
  readonly isSql = computed(() => this.view()?.challengeType === ChallengeType.SqlQuery);

  /** Whether the inline read failed because SQL challenges are switched off. */
  readonly sqlUnsupported = computed(() => {
    const error = this.viewResource.error();
    return error !== undefined && isSqlUnsupported(error);
  });

  /**
   * Whether Practical answered that the attempt waits for its activation: the Motor opened it
   * asynchronously and has not started its clock yet, so it cannot be read for a few seconds.
   */
  readonly activationPending = computed(() => {
    const error = this.viewResource.error();
    return error !== undefined && writeHttpFailure(error)?.details.code === ACTIVATION_PENDING_CODE;
  });

  /** Automatic reads made while the attempt waits for its activation. */
  private readonly activationPolls = linkedSignal(() => {
    this.attemptId();
    return 0;
  });

  /** Whether the page keeps reading the pending attempt on its own, showing the loading. */
  readonly activationWaiting = computed(
    () => this.activationPending() && this.activationPolls() < MAX_ACTIVATION_POLLS,
  );

  /** Whether the activation took longer than the automatic reads: the student retries by hand. */
  readonly activationSlow = computed(
    () => this.activationPending() && this.activationPolls() >= MAX_ACTIVATION_POLLS,
  );

  /** Whether the loading belongs to the activation, also while one of its reads is running. */
  readonly activating = computed(
    () => this.activationPending() || (this.activationPolls() > 0 && !this.view()),
  );

  /** The answer being edited; reset when the attempt is read again. */
  readonly answer = linkedSignal<InlineAnswer>(() => this.view()?.answer ?? EMPTY_ANSWER);

  /** Revision of the stored answer. */
  readonly revision = linkedSignal(() => this.view()?.revision ?? 0);

  /** Where the autosave stands. */
  readonly saveState = linkedSignal<SaveState>(() => (this.view()?.savedAt ? 'saved' : 'idle'));

  /** Whether the submit request is running. */
  readonly submitting = signal(false);

  /** Message of a failed submit. */
  readonly submitError = signal<string | undefined>(undefined);

  /** Whether the deadline passed while the page was open. */
  readonly timeUp = signal(false);

  private readonly submittedResult = linkedSignal<InlineResult | undefined>(() => {
    this.attemptId();
    return undefined;
  });
  private readonly resultPolls = signal(0);

  /**
   * A result read follows the current attempt and is cancelled when its id changes. Quiet: its
   * failure is the "result failed" callout with Retry.
   */
  readonly resultResource = this.api.resultResource(() => {
    const id = this.attemptId();
    const attempt = this.view();
    if (
      !id ||
      attempt?.attemptId !== id ||
      this.isSql() ||
      this.submittedResult() ||
      this.submitting()
    )
      return undefined;
    return attempt.status === 'SUBMITTED' || this.timeUp() || this.saveState() === 'closed'
      ? id
      : undefined;
  }, true);

  /** Grade belonging to this attempt, from submission or the authoritative result resource. */
  readonly result = computed(() => {
    const submitted = this.submittedResult();
    const wire = this.resultResource.hasValue() ? this.resultResource.value() : undefined;
    return (
      submitted ??
      (wire && wire.attempt_id === this.attemptId() && wire.status === 'GRADED'
        ? toInlineResult(wire)
        : undefined)
    );
  });

  /** The SQL attempt, which reads its own result: the page leaves it to it. */
  private readonly sqlAttempt = viewChild<Pick<SqlAttemptComponent, 'result' | 'saveThen'>>('sql');

  /** Whether the attempt has its grade, read by the page or, for an SQL attempt, by its screen. */
  readonly settled = computed(
    () => this.result() !== undefined || this.sqlAttempt()?.result() !== undefined,
  );

  readonly resultUnavailable = computed(
    () =>
      !this.result() &&
      (!!this.resultResource.error() ||
        (!this.resultResource.isLoading() && this.resultPolls() >= MAX_RESULT_POLLS)),
  );

  /** Whether the attempt is frozen. */
  readonly frozen = computed(
    () => this.view()?.status === 'SUBMITTED' || this.result() !== undefined,
  );

  /** Whether the answer can no longer change. */
  readonly locked = computed(
    () =>
      this.frozen() ||
      this.timeUp() ||
      this.submitting() ||
      this.saveState() === 'closed' ||
      this.saveState() === 'conflict',
  );

  /** Sentence of the autosave state, announced politely. */
  readonly saveStatus = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`inlineAttempt.save.${this.saveState()}`);
  });

  private saveTimer: ReturnType<typeof setTimeout> | undefined;
  private saveInFlight = false;
  private dirtyDuringSave = false;
  private afterSave: (() => void) | undefined;
  /** Leaving for the roadmap, once the pending autosave lands; a failed save keeps the student here. */
  private leaveAfterSave: (() => void) | undefined;

  private attemptRequests = new Subscription();

  constructor() {
    effect(() => {
      if (this.placeholder()) this.beganPending.set(true);
    });
    this.breadcrumbs.bindParentCrumb(() => this.parentCrumb());
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.saveTimer);
      this.attemptRequests.unsubscribe();
    });
    effect(onCleanup => {
      this.attemptId();
      // Undefined resource params leave the previous HTTP read running in Angular 22.
      onCleanup(() => this.resultResource.set(undefined));
      untracked(() => {
        this.attemptRequests.unsubscribe();
        this.attemptRequests = new Subscription();
        clearTimeout(this.saveTimer);
        this.saveTimer = undefined;
        this.saveInFlight = false;
        this.dirtyDuringSave = false;
        this.afterSave = undefined;
        this.submitting.set(false);
        this.submitError.set(undefined);
        this.timeUp.set(false);
        this.resultPolls.set(0);
      });
    });
    effect(onCleanup => {
      if (this.resultResource.isLoading() || this.resultUnavailable() || this.result()) return;
      const wire = this.resultResource.hasValue() ? this.resultResource.value() : undefined;
      const id = this.attemptId();
      if (wire?.attempt_id !== id || wire?.status !== 'IN_PROGRESS') return;
      const timer = setTimeout(() => {
        if (this.attemptId() !== id) return;
        this.resultPolls.update(count => count + 1);
        this.resultResource.reload();
      }, RESULT_POLL_INTERVAL_MS);
      onCleanup(() => clearTimeout(timer));
    });
    // The Motor activates an asynchronous opening a few seconds after answering it: read the
    // attempt again after the wait Practical asked for, until it can be read or the reads run out.
    effect(onCleanup => {
      if (!this.activationWaiting() || this.viewResource.isLoading()) return;
      const id = this.attemptId();
      const wait = activationRetryMs(untracked(() => this.viewResource.error()));
      const timer = setTimeout(() => {
        if (this.attemptId() !== id) return;
        this.activationPolls.update(count => count + 1);
        this.viewResource.reload();
      }, wait);
      onCleanup(() => clearTimeout(timer));
    });
    // With the asynchronous opening, Practical registers the attempt a few seconds after the
    // Motor answers: read it again until it appears, as the launch view does for the desktop.
    effect(onCleanup => {
      if (!this.browserWaiting() || this.attemptResource.isLoading()) return;
      const id = this.attemptId();
      const timer = setTimeout(() => {
        if (this.attemptId() !== id) return;
        this.browserAttemptPolls.update(count => count + 1);
        this.attemptResource.reload();
      }, BROWSER_ATTEMPT_POLL_MS);
      onCleanup(() => clearTimeout(timer));
    });
  }

  /**
   * Where the attempt was opened from: the course page that lists it, or the unit of the world.
   * Null when the entry point named neither.
   */
  get returnLink(): AttemptReturnLink | null {
    return attemptReturnLink(this.router, this.router.url, this.route.snapshot.queryParamMap);
  }

  /**
   * Where the student goes back once the attempt is graded: its origin, or the courses. A `UrlTree`
   * travels as it is: serialized into a command, its query and fragment would be escaped.
   */
  get backLink(): UrlTree | readonly string[] {
    return this.returnLink?.target ?? ['/courses'];
  }

  /** The practical review of the graded attempt: its summary, with the recap of its items first. */
  protected readonly summaryLink = computed<UrlTree | null>(() => {
    const id = this.realAttemptId();
    return id
      ? this.router.createUrlTree(['/attempts', id, 'review'], {
          queryParams: this.entryCourseId ? { courseId: this.entryCourseId } : {},
        })
      : null;
  });

  /**
   * Whether the page offers the way back to its origin: while an inline attempt is solved (once
   * graded, its workbench offers it) and on an SQL attempt, whose screen has no way out of its own.
   */
  protected showBackToRoadmap(): boolean {
    if (!this.returnLink) return false;
    if (this.isSql()) return true;
    return !!this.view() && !this.frozen();
  }

  /** Label of the way back: the world of the roadmap, or the course page that listed the attempt. */
  protected backToOriginKey(): string {
    return this.returnLink?.kind === 'course'
      ? 'practicalAttempt.backToCourse'
      : 'practicalAttempt.backToRoadmap';
  }

  /**
   * Goes back to where the attempt was opened from, after saving what is still pending: the
   * debounced edits, a save in flight, or an autosave that failed and would be lost.
   */
  backToOrigin(): void {
    const target = this.returnLink?.target;
    if (!target || this.leaveAfterSave) return;
    const go = (): void => goToReturnLink(this.router, target);
    const sql = this.sqlAttempt();
    if (this.isSql() && sql) {
      sql.saveThen(go);
    } else if (this.saveTimer !== undefined || this.saveInFlight || this.saveState() === 'error') {
      this.leaveAfterSave = go;
      this.flushSave();
    } else {
      go();
    }
  }

  /** Course the attempt was opened from, when the entry point provided it. */
  protected readonly entryCourseId = this.route.snapshot.queryParamMap.get('courseId');
  /** Challenge of the attempt, as the roadmap opens it. */
  protected readonly entryChallengeId = this.route.snapshot.queryParamMap.get('desafioId');

  /** Submits the attempt, flushing a pending autosave first. */
  submit(): void {
    const id = this.attemptId();
    if (!id || this.submitting() || this.frozen() || this.saveState() === 'conflict') {
      return;
    }
    this.submitting.set(true);
    this.submitError.set(undefined);
    const send = (): void => {
      this.attemptRequests.add(
        this.api.submit(id, true).subscribe({
          next: graded => {
            if (id !== this.attemptId()) return;
            this.submitting.set(false);
            this.submittedResult.set(graded);
          },
          error: (error: unknown) => {
            if (id !== this.attemptId()) return;
            this.submitting.set(false);
            this.submitError.set(
              this.i18n.t(
                problemSlug(error) === 'attempt-conflict'
                  ? 'inlineAttempt.submit.alreadySubmitted'
                  : 'inlineAttempt.submit.failedBody',
              ),
            );
            this.viewResource.reload();
          },
        }),
      );
    };
    if (this.saveTimer !== undefined || this.saveInFlight || this.saveState() === 'error') {
      this.afterSave = send;
      this.flushSave();
    } else {
      send();
    }
  }

  onTimeUp(): void {
    // Let the server deadline decide whether the last debounced edits are accepted.
    if (this.saveTimer !== undefined) this.flushSave();
    this.timeUp.set(true);
  }

  retryResult(): void {
    this.resultPolls.set(0);
    this.resultResource.reload();
  }

  /** Retries the attempt and inline reads after a failure. */
  reload(): void {
    this.activationPolls.set(0);
    this.browserAttemptPolls.set(0);
    this.attemptResource.reload();
    this.viewResource.reload();
  }

  reloadView(): void {
    this.viewResource.reload();
  }

  /**
   * Takes the answer the workbench edited and schedules its autosave.
   * @param answer the whole answer
   */
  updateAnswer(answer: InlineAnswer): void {
    if (this.locked()) {
      return;
    }
    this.answer.set(answer);
    this.saveState.set('pending');
    clearTimeout(this.saveTimer);
    const id = this.attemptId();
    this.saveTimer = setTimeout(() => {
      if (id === this.attemptId()) this.flushSave();
    }, AUTOSAVE_DELAY_MS);
  }

  private flushSave(): void {
    clearTimeout(this.saveTimer);
    this.saveTimer = undefined;
    const id = this.attemptId();
    if (!id) {
      return;
    }
    if (this.saveInFlight) {
      this.dirtyDuringSave = true;
      return;
    }
    this.saveInFlight = true;
    this.saveState.set('saving');
    this.attemptRequests.add(
      this.api.saveAnswer(id, this.revision(), this.answer(), true).subscribe({
        next: saved => {
          if (id !== this.attemptId()) return;
          this.saveInFlight = false;
          this.revision.set(saved.revision);
          this.saveState.set('saved');
          if (this.dirtyDuringSave) {
            this.dirtyDuringSave = false;
            this.flushSave();
            return;
          }
          const next = this.afterSave;
          this.afterSave = undefined;
          next?.();
          const leave = this.leaveAfterSave;
          this.leaveAfterSave = undefined;
          leave?.();
        },
        error: (error: unknown) => {
          if (id !== this.attemptId()) return;
          this.saveInFlight = false;
          this.dirtyDuringSave = false;
          const slug = problemSlug(error);
          this.saveState.set(
            slug === 'stale-answer'
              ? 'conflict'
              : slug === 'attempt-frozen' || slug === 'deadline-passed'
                ? 'closed'
                : 'error',
          );
          const leave = this.leaveAfterSave;
          this.leaveAfterSave = undefined;
          // A closed attempt has nothing left to save; any other failure keeps the student here.
          if (leave && this.saveState() === 'closed') leave();
          const next = this.afterSave;
          this.afterSave = undefined;
          if (next && this.saveState() === 'closed') {
            next();
          } else {
            this.submitting.set(false);
            if (next) {
              this.submitError.set(this.i18n.t('inlineAttempt.submit.saveFailed'));
            }
          }
        },
      }),
    );
  }
}
