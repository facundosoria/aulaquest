import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { map, Subscription } from 'rxjs';
import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericEmptyState,
  GenericPageLoading,
} from '@2026-p4-fe/ui';
import { RegionalFormatService } from '../../../../../core/format';
import { errorBody, errorCode, errorStatus } from '../../../../../core/http';
import { httpStatusOf, ProblemFieldError } from '../../../../../core/models/problem-details.model';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { BreadcrumbService } from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import {
  IntegrityContactHistoryItem,
  IntegrityContactHistoryState,
  IntegrityContactResponse,
} from '../../data-access/integrity-contact.models';
import { IntegrityContactService } from '../../data-access/integrity-contact.service';
import {
  HIDDEN_TIMELINE_EVENTS,
  integrityEventLabelKey,
} from '../../data-access/integrity-event-labels';
import {
  IntegrityFlag,
  IntegrityReviewEvent,
  IntegrityReviewQuestion,
} from '../../data-access/integrity-review.models';
import {
  IntegrityResolutionAction,
  IntegrityResolutionRequest,
  isResolvable,
} from '../../data-access/integrity-resolution.models';
import { IntegrityResolutionService } from '../../data-access/integrity-resolution.service';
import { IntegrityReviewService } from '../../data-access/integrity-review.service';
import { IntegrityContactFormComponent } from '../../ui/integrity-contact-form/integrity-contact-form.component';
import { IntegrityFlagActionsComponent } from '../../ui/integrity-flag-actions/integrity-flag-actions.component';
import { IntegritySnapshotPlayerComponent } from '../../ui/integrity-snapshot-player.component';
import { collapseTimeline, orderTimeline } from './integrity-timeline';

/** HTTP status the back answers when the alert is already dismissed or confirmed (HU117). */
const RESOLVED_CODE = 'THEORY_INTEGRITY_FLAG_RESOLVED';

/** 409 the back answers when the attempt is annulled while one of its open answers is not corrected yet (H-56). */
const ANNUL_NEEDS_CORRECTION_CODE = 'THEORY_INTEGRITY_ANNUL_NEEDS_CORRECTION';

/** What the contact form of one alert shows: the request in flight, its failure and its last acknowledgement. */
interface FlagContactState {
  readonly sending: boolean;
  readonly errorKey: string | null;
  readonly lastResult: IntegrityContactResponse | null;
}

const IDLE_CONTACT: FlagContactState = { sending: false, errorKey: null, lastResult: null };
const NO_HISTORY: IntegrityContactHistoryState = { status: 'idle', items: [], hasSnapshot: false };

/** Badge tone of each alert state: attention, in progress, idle and confirmed (UI standard status map). */
const FLAG_STATUS_TONES: Readonly<Record<IntegrityFlag['status'], FlagStatusTone>> = {
  OPEN: 'gold',
  CONTACTED: 'primary',
  DISMISSED: 'neutral',
  CONFIRMED: 'danger',
};

type FlagStatusTone = 'gold' | 'primary' | 'neutral' | 'danger';

/** Resolution state key of the decision about the whole attempt. */
const ATTEMPT_SCOPE = 'attempt';

/** One alert as the screen shows it: its label, its state and the events that back it. */
interface FlagView {
  readonly flag: IntegrityFlag;
  readonly label: string;
  readonly statusTone: FlagStatusTone;
  readonly resolvable: boolean;
  /** The events behind the alert, already described ("Pegó 420 caracteres de afuera · 03:39:25"). */
  readonly evidence: readonly string[];
}

/** One line of the timeline, with the alerts it is evidence of. */
interface EventView {
  /** Time of the first event of the line (the datetime of the time element). */
  readonly clientTs: string;
  /** The time, or the range of a collapsed run ("03:39:25 – 03:41:02"). */
  readonly time: string;
  /** The description; a collapsed run ends with its count ("· x230"). */
  readonly description: string;
  /** The server sequence of the line, as a reference: "seq 54", or "seq 12–241" for a run. */
  readonly seqLabel: string;
  /** Labels of the alerts that cite any event of the line; empty when it backs none. */
  readonly evidenceOf: readonly string[];
}

/** One question of the attempt, with what the template needs already worked out. */
interface QuestionView {
  readonly question: IntegrityReviewQuestion;
  /** Resolution state key of the question decision, also used for its element ids. */
  readonly scope: string;
  readonly flags: readonly FlagView[];
  readonly events: readonly EventView[];
  /** The first alert still open: the one the question decision and the contact are sent for. */
  readonly target: IntegrityFlag | null;
  /** How many of its alerts are still open (OPEN or CONTACTED). */
  readonly openCount: number;
}

/**
 * Seconds the student was out of the tab: from the leave to the return that follows it in the question's
 * events. 0 when the return is not recorded.
 * @param event the leave event (`VISIBILITY_HIDDEN` or `WINDOW_BLUR`)
 * @param question the question the event belongs to
 * @returns the seconds out, rounded
 */
const secondsOutOfTab = (
  event: IntegrityReviewEvent,
  question: IntegrityReviewQuestion,
): number => {
  const resume = question.events.find(
    next =>
      next.seq > event.seq && (next.type === 'VISIBILITY_VISIBLE' || next.type === 'WINDOW_FOCUS'),
  );
  return resume
    ? Math.max(0, Math.round((Date.parse(resume.clientTs) - Date.parse(event.clientTs)) / 1000))
    : 0;
};

/**
 * Whether an event says nothing to the professor (H-37): an input that changed no text, or a tab switch of
 * no time. They stay in the evidence of the alerts that cite them.
 * @param event the timeline event
 * @param question the question the event belongs to
 * @returns true when the line would read "0 caracteres" or "0 s"
 */
const isEmptyActivity = (
  event: IntegrityReviewEvent,
  question: IntegrityReviewQuestion,
): boolean => {
  if (event.type === 'INPUT_DELTA') {
    return ['inserted', 'deleted', 'keystrokes'].every(
      field => Number(event.data[field] ?? 0) === 0,
    );
  }
  if (event.type === 'VISIBILITY_HIDDEN' || event.type === 'WINDOW_BLUR') {
    return secondsOutOfTab(event, question) === 0;
  }
  return false;
};

/** Whether a question has nothing for the professor to look at: no alert, no activity, no snapshots. */
const isQuiet = (view: QuestionView): boolean =>
  view.flags.length === 0 && view.events.length === 0 && view.question.snapshots.length === 0;

@Component({
  selector: 'app-integrity-review-detail-page',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericEmptyState,
    GenericPageLoading,
    IntegrityContactFormComponent,
    IntegrityFlagActionsComponent,
    IntegritySnapshotPlayerComponent,
    PageComponent,
    RouterLink,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page
      focusTitle
      [title]="pageTitle()"
      [subtitle]="pageSubtitle()"
      backLink="/challenges/theoretical/integrity"
      [backQueryParams]="backQueryParams()"
      [backLabel]="'integrity.title' | t"
    >
      <!-- Every action of the attempt in one row of the header: the utility first, the decision last. -->
      <div actions class="header-actions">
        <generic-button
          variant="ghost"
          size="sm"
          [disabled]="detail.isLoading()"
          (click)="detail.reload()"
        >
          {{ (detail.isLoading() ? 'integrity.refreshingState' : 'integrity.refreshState') | t }}
        </generic-button>
        @if (canResolve() ? attemptTarget() : null; as target) {
          <app-integrity-flag-actions
            [flag]="target"
            [decisions]="annulAttempt"
            [groupLabel]="'integrityResolution.attemptActionsLabel' | t"
            [busy]="stateOf(attemptScope).busy"
            [errorKey]="stateOf(attemptScope).errorKey"
            (resolveRequested)="resolve(target.flagId, $event, attemptScope)"
          />
        } @else if (allReviewed()) {
          <!-- Nothing left to decide: the header says so where the actions were, adding no height. -->
          <div class="all-reviewed" role="status">
            <generic-badge tone="success" appearance="soft" size="sm">
              {{ 'integrity.allReviewed.title' | t }}
            </generic-badge>
            <a
              genericButton
              variant="secondary"
              size="sm"
              routerLink="/challenges/theoretical/integrity"
              [queryParams]="backQueryParams()"
            >
              {{ 'integrity.allReviewed.back' | t }}
            </a>
          </div>
        }
      </div>
      <div class="detail-page" [attr.aria-busy]="detail.isLoading()">
        <generic-page-loading
          [title]="'integrity.loading' | t"
          [level]="2"
          [loading]="detail.isLoading() && !detail.value()"
        />
        <!-- A retry keeps the old error until it settles: it waits under the page loading. -->
        @if (detail.error() && !detail.isLoading()) {
          <generic-empty-state
            [title]="'integrity.errorTitle' | t"
            [description]="'integrity.detailErrorDescription' | t"
          >
            <generic-button action variant="ghost" size="sm" (click)="detail.reload()">
              {{ 'integrity.retry' | t }}
            </generic-button>
          </generic-empty-state>
        } @else if (detail.value(); as attempt) {
          <ol class="questions">
            @for (view of reviewedViews(); track view.question.itemVersionId) {
              <li>
                <generic-card padding="md">
                  <article class="question" [attr.aria-labelledby]="'title-' + view.scope">
                    <header class="question-head">
                      <div class="question-title">
                        <h2 [id]="'title-' + view.scope">
                          {{ 'integrity.question' | t: { order: view.question.order } }}
                        </h2>
                        <!-- Only the alerts still open make a question suspicious; once all are resolved it reads as reviewed. -->
                        @if (view.openCount) {
                          <generic-badge tone="gold" appearance="soft" size="sm">
                            {{ 'integrity.suspicious' | t }} ·
                            {{ flagCountLabel(view.openCount) }}
                          </generic-badge>
                        } @else if (view.flags.length) {
                          <generic-badge tone="neutral" appearance="outline" size="sm">
                            {{ 'integrity.reviewed' | t }}
                          </generic-badge>
                        }
                      </div>
                      @if (canResolve() ? view.target : null; as target) {
                        <app-integrity-flag-actions
                          [flag]="target"
                          [decisions]="annulItem"
                          [groupLabel]="
                            'integrityResolution.questionActionsLabel'
                              | t: { order: view.question.order }
                          "
                          [subject]="'integrity.question' | t: { order: view.question.order }"
                          [busy]="stateOf(view.scope).busy"
                          [errorKey]="stateOf(view.scope).errorKey"
                          (resolveRequested)="resolve(target.flagId, $event, view.scope)"
                        />
                      }
                    </header>
                    <p class="statement">{{ view.question.statement }}</p>

                    @if (view.flags.length) {
                      <section class="block" [attr.aria-labelledby]="'flags-' + view.scope">
                        <h3 [id]="'flags-' + view.scope">{{ 'integrity.alertsTitle' | t }}</h3>
                        <ul class="flags">
                          @for (item of view.flags; track item.flag.flagId) {
                            <li class="flag" [attr.aria-label]="item.label">
                              <div class="flag-info">
                                <div class="flag-title">
                                  <span class="flag-name">{{ item.label }}</span>
                                  <generic-badge
                                    [tone]="item.statusTone"
                                    [appearance]="
                                      item.statusTone === 'neutral' ? 'outline' : 'soft'
                                    "
                                    size="sm"
                                  >
                                    {{ 'integrity.flagStatus.' + item.flag.status | t }}
                                  </generic-badge>
                                </div>
                                @if (item.evidence.length) {
                                  <ul class="flag-evidence">
                                    @for (line of item.evidence; track $index) {
                                      <li>{{ line }}</li>
                                    }
                                  </ul>
                                } @else {
                                  <p class="flag-evidence">{{ 'integrity.noEvidence' | t }}</p>
                                }
                              </div>
                              <!-- An alert the contact said is already resolved no longer offers its decision. -->
                              @if (
                                item.resolvable &&
                                canResolve() &&
                                contactStateOf(item.flag.flagId).errorKey !==
                                  'integrityContactUi.resolved'
                              ) {
                                <app-integrity-flag-actions
                                  class="flag-actions"
                                  [flag]="item.flag"
                                  [decisions]="dismissOnly"
                                  [subject]="item.label"
                                  [busy]="stateOf(item.flag.flagId).busy"
                                  [errorKey]="stateOf(item.flag.flagId).errorKey"
                                  (resolveRequested)="resolve(item.flag.flagId, $event)"
                                />
                              }
                            </li>
                          }
                        </ul>
                      </section>
                    }

                    <!-- A resolved question keeps its form: the history stays readable and the form says why it cannot send. -->
                    @if (view.target ?? view.flags[0]?.flag; as target) {
                      <div class="block">
                        <app-integrity-contact-form
                          class="contact-form"
                          [flag]="target"
                          [canContact]="canResolve()"
                          [sending]="contactStateOf(target.flagId).sending"
                          [errorKey]="contactStateOf(target.flagId).errorKey"
                          [lastResult]="contactStateOf(target.flagId).lastResult"
                          [history]="questionHistory(view.question)"
                          [historyStatus]="questionHistoryStatus(view.question)"
                          [historyHasSnapshot]="questionHistoryHasSnapshot(view.question)"
                          (historyRefreshRequested)="loadQuestionHistory(view.question)"
                          (contactRequested)="contact(target.flagId, $event)"
                        />
                      </div>
                    }

                    @if (view.events.length) {
                      <section class="block" [attr.aria-labelledby]="'events-' + view.scope">
                        <h3 [id]="'events-' + view.scope">{{ 'integrity.timeline' | t }}</h3>
                        <ol class="events">
                          @for (line of view.events; track $index) {
                            <li [class.is-evidence]="line.evidenceOf.length > 0">
                              <time [attr.datetime]="line.clientTs">{{ line.time }}</time>
                              <span>{{ line.description }}</span>
                              <span class="seq">{{ line.seqLabel }}</span>
                              @if (line.evidenceOf.length) {
                                <generic-badge tone="gold" appearance="outline" size="sm">
                                  {{
                                    'integrity.evidenceOf'
                                      | t: { alerts: line.evidenceOf.join(', ') }
                                  }}
                                </generic-badge>
                              }
                            </li>
                          }
                        </ol>
                      </section>
                    }
                    @if (view.question.snapshots.length) {
                      <section class="block" [attr.aria-labelledby]="'playback-' + view.scope">
                        <h3 [id]="'playback-' + view.scope">{{ 'integrity.answer.title' | t }}</h3>
                        <app-integrity-snapshot-player
                          [snapshots]="view.question.snapshots"
                          [events]="view.question.events"
                        />
                      </section>
                    } @else if (attempt.snapshotsPurgedAt) {
                      <p class="block snapshots-purged" role="status">
                        {{
                          'integrity.player.purged'
                            | t: { date: formatDate(attempt.snapshotsPurgedAt) }
                        }}
                      </p>
                    }
                  </article>
                </generic-card>
              </li>
            }
          </ol>
          <!-- A question with nothing recorded gets one line, not a card: the page fits without scrolling. -->
          @if (quietQuestions(); as quiet) {
            <p class="quiet-questions">
              {{ 'integrity.quietQuestions' | t: { questions: quiet } }}
            </p>
          }
        }
      </div>
    </app-page>
  `,
  styles: [
    `
      :host {
        display: block;
        /* A long timeline and text: the title scrolls away instead of floating over them. */
        --page-head-position: static;
      }
      .detail-page {
        display: grid;
        gap: var(--space-4);
      }
      .questions,
      .flags,
      .events,
      ul.flag-evidence {
        display: grid;
        list-style: none;
        margin: 0;
        padding: 0;
      }
      .questions {
        gap: var(--space-4);
      }
      .question {
        display: grid;
        gap: var(--space-3);
      }
      .question-head {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: var(--space-2) var(--space-4);
        flex-wrap: wrap;
      }
      .question-title,
      .flag-title {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        flex-wrap: wrap;
      }
      h2,
      h3 {
        margin: 0;
      }
      h2 {
        font-size: var(--fs-h3);
      }
      h3 {
        font-size: var(--fs-body);
        margin-bottom: var(--space-2);
      }
      p {
        margin: 0;
      }
      .statement {
        white-space: pre-wrap;
      }
      .all-reviewed {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-content: flex-end;
        gap: var(--space-2);
      }
      .header-actions {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-content: flex-end;
        gap: var(--space-2);
      }
      /* The decision of each alert sits on the right, centred on its row, the same size everywhere. */
      .flag-actions {
        flex: 0 0 auto;
        align-self: center;
      }
      .quiet-questions {
        margin: 0;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }
      .block {
        border-top: 1px solid var(--tpi-border);
        padding-top: var(--space-3);
      }
      .flags {
        gap: var(--space-2);
      }
      .flag {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: var(--space-2) var(--space-4);
        flex-wrap: wrap;
        padding: var(--space-2) var(--space-3);
        border: 1px solid var(--tpi-border);
        border-radius: var(--radius-control);
      }
      .flag-info {
        display: grid;
        gap: var(--space-1);
        min-width: 0;
        flex: 1 1 18rem;
      }
      .flag-name {
        font-weight: 600;
      }
      .flag-evidence {
        gap: var(--space-1);
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }
      .events {
        gap: var(--space-2);
      }
      .events li {
        display: flex;
        align-items: baseline;
        gap: var(--space-1) var(--space-3);
        flex-wrap: wrap;
        padding-inline-start: var(--space-3);
        border-inline-start: 3px solid transparent;
      }
      .events li.is-evidence {
        border-inline-start-color: var(--tpi-warning);
      }
      .events time {
        color: var(--tpi-text-secondary);
        font-variant-numeric: tabular-nums;
      }
      .events .seq {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
        font-variant-numeric: tabular-nums;
      }
      .contact-form {
        display: block;
        width: 100%;
      }
    `,
  ],
})
export class IntegrityReviewDetailPageComponent {
  private readonly destroyRef = inject(DestroyRef);
  private contextEpoch = 0;
  private historySequence = 0;
  private readonly historyRequests = new Map<string, Subscription>();
  private readonly historyRequestIds = new Map<string, number>();
  private readonly route = inject(ActivatedRoute);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly evaluationId = toSignal(
    this.route.paramMap.pipe(map(params => params.get('evaluationId') ?? '')),
    { initialValue: this.route.snapshot.paramMap.get('evaluationId') ?? '' },
  );
  private readonly contacts = inject(IntegrityContactService);
  protected readonly review = inject(IntegrityReviewService);
  protected readonly detail = this.review.detail(this.evaluationId);
  private readonly resolutions = inject(IntegrityResolutionService);
  private readonly permissions = inject(PermissionsService);
  private readonly cohortContext = inject(CohortContextFacade);
  /** The course the review was opened from (`?cohortId=`): inside it, the way back is to the review of that course. */
  protected readonly cohortId = toSignal(
    this.route.queryParamMap.pipe(map(params => params.get('cohortId') ?? '')),
    { initialValue: this.route.snapshot.queryParamMap.get('cohortId') ?? '' },
  );
  /** The query the way back keeps: the course and the challenge filter the review was opened with. */
  protected readonly backQueryParams = computed(() => {
    const cohortId = this.cohortId();
    if (!cohortId) return null;
    const challengeId = this.route.snapshot.queryParamMap.get('challengeId');
    return challengeId ? { cohortId, challengeId } : { cohortId };
  });
  /** Read-only readers (GESTOR, ADMIN, read-only professors) see the detail and the history, not the actions. */
  protected readonly canResolve = computed(() => {
    if (!this.permissions.can('resolveTheoreticalIntegrity')) return false;
    // Writing is the professor's of the course with write access, in the course of the link: the context
    // singleton may hold another one.
    const cohortId = this.cohortId();
    // Without a course in the link the context singleton says nothing about this alert: the back decides.
    if (!cohortId) return true;
    return this.cohortContext.cohort()?.id === cohortId && this.cohortContext.canWrite();
  });
  /**
   * The detail once it loaded, or `undefined`. A failed read makes `value()` throw, and the title and
   * the history read it on every render: read through this, the error state renders instead.
   */
  private readonly attempt = computed(() =>
    this.detail.error() ? undefined : this.detail.value(),
  );
  protected readonly orderedQuestions = computed(() =>
    [...(this.attempt()?.questions ?? [])].sort((a, b) => a.order - b.order),
  );
  /** The state of each decision, by alert id or by scope (a question, the attempt). */
  private readonly resolutionByFlag = signal<Readonly<Record<string, FlagResolutionState>>>({});

  protected readonly attemptScope = ATTEMPT_SCOPE;
  protected readonly dismissOnly: readonly IntegrityResolutionAction[] = ['DISMISS'];
  protected readonly annulItem: readonly IntegrityResolutionAction[] = ['ANNUL_ITEM'];
  protected readonly annulAttempt: readonly IntegrityResolutionAction[] = ['ANNUL_ATTEMPT'];

  protected readonly pageTitle = computed(() => {
    const attempt = this.attempt();
    return attempt
      ? this.i18n.t('integrity.detailTitle', { attempt: attempt.attemptLabel })
      : this.i18n.t('integrity.detailTitleShort');
  });
  protected readonly pageSubtitle = computed(() => {
    const attempt = this.attempt();
    // The student shares the subtitle line so the review fits the screen without scrolling.
    return attempt
      ? [
          this.challengeTitle(attempt.challengeId),
          this.formatDate(attempt.submittedAt),
          `${this.i18n.t('integrity.studentNameLabel')} ${
            this.studentName(attempt.studentName) ?? this.i18n.t('integrity.studentUnavailable')
          }`,
        ].join(' · ')
      : undefined;
  });

  /**
   * Each question with its alerts, their evidence and the timeline it shows. Annulling a question or the
   * whole attempt confirms every open alert of that scope in the back (HU116), so those two decisions are
   * offered once per scope and sent for its first open alert; each alert keeps only Discard.
   */
  protected readonly questionViews = computed<readonly QuestionView[]>(() => {
    this.i18n.lang();
    return this.orderedQuestions().map(question => {
      const labels = new Map(question.flags.map(flag => [flag.flagId, this.flagLabel(flag.code)]));
      const events = new Map(question.events.map(event => [event.seq, event]));
      const flags = question.flags.map<FlagView>(flag => ({
        flag,
        label: labels.get(flag.flagId) ?? '',
        statusTone: FLAG_STATUS_TONES[flag.status] ?? 'neutral',
        resolvable: isResolvable(flag.status),
        evidence: flag.evidenceSeqs
          .map(seq => events.get(seq))
          .filter((event): event is IntegrityReviewEvent => event !== undefined)
          .map(
            event =>
              `${this.eventDescription(event, question)} · ${this.formatTime(event.clientTs)}`,
          ),
      }));
      return {
        question,
        scope: `question-${question.itemVersionId}`,
        flags,
        target: question.flags.find(flag => isResolvable(flag.status)) ?? null,
        openCount: question.flags.filter(flag => isResolvable(flag.status)).length,
        // Time order (the server's seq can differ after a resent batch); bursts of focus changes
        // are one line with their count, and every event still backs its alerts' evidence.
        events: collapseTimeline(
          orderTimeline(
            question.events
              .filter(event => !HIDDEN_TIMELINE_EVENTS.has(event.type))
              .filter(event => !isEmptyActivity(event, question)),
          ),
        ).map<EventView>(row => {
          const { first, last, count } = row;
          const seqs = row.events.map(event => event.seq);
          const description = this.eventDescription(first, question);
          return {
            clientTs: first.clientTs,
            time:
              count > 1
                ? `${this.formatTime(first.clientTs)} – ${this.formatTime(last.clientTs)}`
                : this.formatTime(first.clientTs),
            description: count > 1 ? `${description} · x${count}` : description,
            seqLabel:
              count > 1 ? `seq ${Math.min(...seqs)}–${Math.max(...seqs)}` : `seq ${first.seq}`,
            evidenceOf: question.flags
              .filter(flag => flag.evidenceSeqs.some(seq => seqs.includes(seq)))
              .map(flag => labels.get(flag.flagId) ?? ''),
          };
        }),
      };
    });
  });

  /** The questions with something to review: an alert, recorded activity or text snapshots. */
  protected readonly reviewedViews = computed(() =>
    this.questionViews().filter(view => !isQuiet(view)),
  );

  /** The questions with nothing recorded, named in one line; empty when there is none. */
  protected readonly quietQuestions = computed(() =>
    this.questionViews()
      .filter(isQuiet)
      .map(view => this.i18n.t('integrity.question', { order: view.question.order }))
      .join(', '),
  );

  /** The first open alert of the attempt, which the attempt annulment is sent for; `null` when none is left. */
  protected readonly attemptTarget = computed(
    () => this.questionViews().find(view => view.target !== null)?.target ?? null,
  );

  /** Whether the attempt had alerts and every one is already resolved: nothing is left to do here. */
  protected readonly allReviewed = computed(
    () => this.attemptTarget() === null && this.questionViews().some(view => view.flags.length > 0),
  );

  /**
   * The state of one decision. A decision nobody has sent yet has no entry.
   * @param key the alert id, or the scope of a question or attempt decision
   * @returns whether a call for it is in flight and the message key of its last failure
   */
  protected stateOf(key: string): FlagResolutionState {
    return this.resolutionByFlag()[key] ?? IDLE;
  }

  /**
   * Sends the professor's decision (HU116). A success reloads the review, so the resolved alerts leave the
   * actions; a failure keeps the page and shows its message where the decision was taken.
   * @param flagId the alert the decision is sent for
   * @param decision the decision and, to annul, its reason
   * @param scope where the busy state and the failure are shown; the alert itself by default
   */
  protected resolve(
    flagId: string,
    decision: { action: IntegrityResolutionAction; reason: string | null },
    scope: string = flagId,
  ): void {
    if (!this.canResolve()) return;
    const evaluationId = this.evaluationId();
    const epoch = this.contextEpoch;
    const request: IntegrityResolutionRequest =
      decision.reason === null
        ? { action: decision.action }
        : { action: decision.action, reason: decision.reason };
    this.setState(scope, { busy: true, errorKey: null });
    this.resolutions
      .resolve(evaluationId, flagId, request)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          if (evaluationId !== this.evaluationId() || epoch !== this.contextEpoch) return;
          this.setState(scope, IDLE);
          // The alert changed state: a contact acknowledged before it (`Contacto registrado`) no longer
          // describes it, so the contact forms start again from the back's state.
          this.contactStates.set({});
          this.detail.reload();
          // The queue is shared with the list page: refresh it so the way back shows what is left.
          this.review.list.reload();
        },
        error: (error: unknown) => {
          if (evaluationId !== this.evaluationId() || epoch !== this.contextEpoch) return;
          this.setState(scope, { busy: false, errorKey: resolutionErrorKey(error) });
          if (httpStatusOf(error) === 0) this.detail.reload();
        },
      });
  }

  private setState(flagId: string, state: FlagResolutionState): void {
    this.resolutionByFlag.update(current => ({ ...current, [flagId]: state }));
  }

  /** Contact state per alert, so each form keeps its own request, failure and acknowledgement. */
  private readonly contactStates = signal<Readonly<Record<string, FlagContactState>>>({});
  /** The contact history of each alert, read from the back (HU117). */
  private readonly historyStates = signal<Readonly<Record<string, IntegrityContactHistoryState>>>(
    {},
  );
  /** The alerts whose history is displayed, as one string: the history is read again only when that set changes. */
  private readonly contactableFlagIds = computed(() =>
    (this.attempt()?.evaluationId === this.evaluationId() ? (this.attempt()?.questions ?? []) : [])
      .flatMap(question => question.flags)
      .map(flag => flag.flagId)
      .join(','),
  );

  constructor() {
    effect(() => {
      const cohortId = this.cohortId();
      // The titles of the course's quizzes (a co-teacher's too) are read for the course of the link.
      untracked(() => this.review.cohortId.set(cohortId));
      if (cohortId) untracked(() => this.cohortContext.loadCohort(cohortId));
    });
    // Inside a course the crumb above the page is that course's review, with the filter it was opened with.
    inject(BreadcrumbService).bindParentCrumb(() => {
      const cohortId = this.cohortId();
      if (!cohortId) return null;
      const query = new URLSearchParams({ cohortId });
      const challengeId = this.route.snapshot.queryParamMap.get('challengeId');
      if (challengeId) query.set('challengeId', challengeId);
      return {
        label: this.i18n.t('integrity.title'),
        path: `/challenges/theoretical/integrity?${query.toString()}`,
      };
    });
    effect(() => {
      this.evaluationId();
      untracked(() => {
        this.contextEpoch++;
        this.historyRequests.forEach(request => request.unsubscribe());
        this.historyRequests.clear();
        this.historyRequestIds.clear();
        this.historyStates.set({});
        this.contactStates.set({});
        this.resolutionByFlag.set({});
      });
    });
    effect(() => {
      this.evaluationId();
      const ids = this.contactableFlagIds();
      if (!ids) return;
      untracked(() => ids.split(',').forEach(flagId => this.loadHistory(flagId)));
    });
  }
  protected contactStateOf(flagId: string): FlagContactState {
    return this.contactStates()[flagId] ?? IDLE_CONTACT;
  }
  protected historyOf(flagId: string): IntegrityContactHistoryState {
    return this.historyStates()[flagId] ?? NO_HISTORY;
  }
  /** Every contact recorded on the alerts of one question, oldest first: the form is shown once per question. */
  protected questionHistory(
    question: IntegrityReviewQuestion,
  ): readonly IntegrityContactHistoryItem[] {
    const items = question.flags.flatMap(flag => this.historyOf(flag.flagId).items);
    return items.length < 2
      ? items
      : [...items].sort((a, b) => Date.parse(a.contactedAt) - Date.parse(b.contactedAt));
  }
  /** The question's history state: a failure or a read in flight on any of its alerts shows for the whole form. */
  protected questionHistoryStatus(
    question: IntegrityReviewQuestion,
  ): IntegrityContactHistoryState['status'] {
    const statuses = question.flags.map(flag => this.historyOf(flag.flagId).status);
    for (const status of ['error', 'loading', 'loaded'] as const) {
      if (statuses.includes(status)) return status;
    }
    return 'idle';
  }
  /** Whether every alert of the question has a history read from the back. */
  protected questionHistoryHasSnapshot(question: IntegrityReviewQuestion): boolean {
    return (
      question.flags.length > 0 && question.flags.every(f => this.historyOf(f.flagId).hasSnapshot)
    );
  }
  /** Reads again the history of every alert of the question. */
  protected loadQuestionHistory(question: IntegrityReviewQuestion): void {
    question.flags.forEach(flag => this.loadHistory(flag.flagId));
  }
  /** Refreshes one snapshot; a failure keeps older data visibly pending, never an empty success. */
  protected loadHistory(flagId: string): void {
    const evaluationId = this.evaluationId();
    const epoch = this.contextEpoch;
    const requestId = ++this.historySequence;
    this.historyRequests.get(flagId)?.unsubscribe();
    this.historyRequestIds.set(flagId, requestId);
    const previous = this.historyOf(flagId);
    this.historyStates.update(states => ({
      ...states,
      [flagId]: { ...previous, status: 'loading' },
    }));
    const current = (): boolean =>
      evaluationId === this.evaluationId() &&
      epoch === this.contextEpoch &&
      this.historyRequestIds.get(flagId) === requestId;
    const request = this.contacts
      .contacts(evaluationId, flagId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: items => {
          if (!current()) return;
          this.historyStates.update(states => ({
            ...states,
            [flagId]: { status: 'loaded', items, hasSnapshot: true },
          }));
        },
        error: () => {
          if (!current()) return;
          this.historyStates.update(states => ({
            ...states,
            [flagId]: { ...previous, status: 'error' },
          }));
        },
      });
    this.historyRequests.set(flagId, request);
  }
  /** Sends the professor's message to the student behind one alert, then reloads the detail so its state is the back's. */
  protected contact(flagId: string, message: string): void {
    if (!this.canResolve() || this.contactStateOf(flagId).sending) return;
    this.setContactState(flagId, { sending: true, errorKey: null, lastResult: null });
    const evaluationId = this.evaluationId();
    const epoch = this.contextEpoch;
    this.contacts
      .contact(evaluationId, flagId, message)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => {
          if (evaluationId !== this.evaluationId() || epoch !== this.contextEpoch) return;
          this.setContactState(flagId, { sending: false, errorKey: null, lastResult: response });
          this.detail.reload();
          this.loadHistory(flagId);
        },
        error: (error: unknown) => {
          if (evaluationId !== this.evaluationId() || epoch !== this.contextEpoch) return;
          this.setContactState(flagId, {
            sending: false,
            errorKey: this.contactErrorKey(error),
            lastResult: null,
          });
          if (integrityContactErrorKey(error) === 'integrityContactUi.uncertain')
            this.loadHistory(flagId);
        },
      });
  }
  private contactErrorKey(error: unknown): string {
    return integrityContactErrorKey(error);
  }
  private setContactState(flagId: string, state: FlagContactState): void {
    this.contactStates.update(states => ({ ...states, [flagId]: state }));
  }
  protected formatDate(value: string): string {
    return this.regionalFormat.dateTime(value);
  }
  /** The student's name, or `null` when the back could not resolve it. */
  protected studentName(value: string | null): string | null {
    const name = value?.trim();
    return name && name.length > 0 ? name : null;
  }
  protected formatTime(value: string): string {
    return this.regionalFormat.timeWithSeconds(value);
  }
  protected challengeTitle(challengeId: string | null): string {
    return this.review.titleOf(challengeId) ?? this.i18n.t('integrity.untitledChallenge');
  }
  protected flagCountLabel(count: number): string {
    return this.i18n.t(`integrity.flagCount.${count === 1 ? 'one' : 'many'}`, { count });
  }
  protected flagLabel(code: string): string {
    return this.i18n.t(`integrity.codes.${code}`);
  }
  protected eventDescription(
    event: IntegrityReviewEvent,
    question: IntegrityReviewQuestion,
  ): string {
    const length = Number(event.data['length'] ?? 0);
    if (event.type === 'VISIBILITY_HIDDEN' || event.type === 'WINDOW_BLUR') {
      return this.i18n.t('integrity.events.leftTab', {
        seconds: secondsOutOfTab(event, question),
      });
    }
    if (event.type === 'PASTE')
      return this.i18n.t(
        event.data['internal'] === true
          ? 'integrity.events.internalPaste'
          : 'integrity.events.paste',
        { count: length },
      );
    if (event.type === 'COPY')
      return this.i18n.t(
        event.data['fromStatement'] === true
          ? 'integrity.events.copyStatement'
          : 'integrity.events.copyText',
        { count: length },
      );
    if (event.type === 'INPUT_DELTA')
      return this.i18n.t('integrity.events.input', {
        count: Math.max(
          0,
          Number(event.data['inserted'] ?? 0) - Number(event.data['keystrokes'] ?? 0),
        ),
      });
    return this.i18n.t(integrityEventLabelKey(event.type));
  }
}

/** What the page knows about one alert's decision while it is being sent. */
interface FlagResolutionState {
  /** A call for this alert is on its way. */
  readonly busy: boolean;
  /** The i18n key of the message for the last failed call, or `null`. */
  readonly errorKey: string | null;
}

const IDLE: FlagResolutionState = { busy: false, errorKey: null };

/** HTTP status to message key under `integrityResolution.errors` (HU116). */
const RESOLUTION_ERRORS: Readonly<Record<number, string>> = {
  400: 'integrityResolution.errors.invalid',
  403: 'integrityResolution.errors.forbidden',
  404: 'integrityResolution.errors.notFound',
  409: 'integrityResolution.errors.conflict',
};

/**
 * Turns a failed decision into the message the professor reads.
 * @param error what HttpClient raised
 * @returns the i18n key; the generic one when the status is not one the screen explains
 */
export function resolutionErrorKey(error: unknown): string {
  if (errorCode(error) === RESOLVED_CODE) return 'errors.byCode.THEORY_INTEGRITY_FLAG_RESOLVED';
  if (httpStatusOf(error) === 0) return 'integrityResolution.errors.generic';
  if (errorCode(error) === ANNUL_NEEDS_CORRECTION_CODE)
    return 'integrityResolution.annulNeedsCorrection';
  if (errorStatus(error) === 400 && !hasIntegrityField(error, 'reason')) {
    return 'integrityResolution.errors.operationFailed';
  }
  return RESOLUTION_ERRORS[errorStatus(error)] ?? 'integrityResolution.errors.operationFailed';
}

/** Contact refusals are interpreted identically before and after the auth interceptor. */
export function integrityContactErrorKey(error: unknown): string {
  if (httpStatusOf(error) === null) return 'integrityContactUi.operationFailed';
  if (errorCode(error) === RESOLVED_CODE) return 'integrityContactUi.resolved';
  if (
    errorStatus(error) === 400 &&
    hasIntegrityField(error, 'message', [
      'integrity.message.required',
      'integrity.message.too_long',
    ])
  )
    return 'integrityContactUi.invalid';
  return (
    (
      {
        0: 'integrityContactUi.uncertain',
        403: 'integrityContactUi.forbidden',
        404: 'integrityContactUi.notAvailable',
        409: 'integrityContactUi.conflict',
      } as Readonly<Record<number, string>>
    )[errorStatus(error)] ?? 'integrityContactUi.operationFailed'
  );
}

/** A structured field is evidence of validation; a word in a free sentence is not. */
function hasIntegrityField(error: unknown, field: string, rules?: readonly string[]): boolean {
  const errors = errorBody(error)?.['errors'];
  return (
    Array.isArray(errors) &&
    (errors as readonly Partial<ProblemFieldError>[]).some(entry => {
      const rule = entry?.params?.['rule'];
      return (
        entry?.field === field && (!rules || (typeof rule === 'string' && rules.includes(rule)))
      );
    })
  );
}
