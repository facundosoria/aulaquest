import { errorBody, errorCode, errorStatus } from '../../../../../core/http';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { UrlTree } from '@angular/router';
import { EMPTY, Subscription, catchError, of } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericPageLoading,
  GenericSubtitle,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../core/format';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { StatementViewComponent } from '../../ui/statement-view/statement-view.component';
import { TheoryQuestionAnswerComponent } from '../../ui/theory-question-answer/theory-question-answer.component';
import { marksKey } from '../../ui/theory-question-answer/theory-question-answer.models';
import { QuestionAppealComponent } from '../../ui/question-appeal/question-appeal.component';
import { StudentAppeal } from '../../data-access/appeal.models';
import { StudentAppealService } from '../../data-access/student-appeal.service';
import { buildAttemptReview } from '../../data-access/attempt-review';
import {
  AttemptReview,
  ReviewOutcome,
  ReviewQuestion,
} from '../../data-access/attempt-review.models';
import {
  AttemptReviewService,
  AttemptReviewSource,
} from '../../data-access/attempt-review.service';
import { BackLinkComponent } from '../../../../../shared/ui/back-link/back-link.component';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { RoadmapReturnContext } from '../../../data-access/roadmap-return-context';
import {
  awaitsManualCorrection,
  canRetryLifeOutcome,
  lifeOutcomePendingBodyKey,
  lifeOutcomePendingTitleKey,
  lifeOutcomeRetryLabelKey,
} from '../../../data-access/attempt-life-outcome.models';
import { AttemptLifeOutcomeService } from '../../../data-access/attempt-life-outcome.service';
import { isDevAttempt } from '../../data-access/dev-attempts';
import { formatInScale, gradeScaleOf } from '../../data-access/grade-scale';
import { NodeFeedbackService, shownGradeOf } from '../../../data-access/node-feedback.service';

/** Icon of each outcome, shown next to its text so the state never depends on color alone. */
export const REVIEW_OUTCOME_ICONS: Readonly<Record<ReviewOutcome, string>> = {
  correct: '✓',
  partial: '◐',
  incorrect: '✗',
  penalized: '✗',
  pending: '◷',
};

/** Tone of the badge of each outcome; the text and the icon carry the meaning too. */
const OUTCOME_TONES: Readonly<Record<ReviewOutcome, 'success' | 'gold' | 'danger' | 'primary'>> = {
  correct: 'success',
  partial: 'gold',
  incorrect: 'danger',
  penalized: 'danger',
  pending: 'primary',
};

/** Why the review could not open, as the i18n key of its message. */
export type ReviewLoadError =
  | 'theoretical.attempt.review.notFound'
  | 'theoretical.attempt.review.forbidden'
  | 'theoretical.attempt.review.generic';

/**
 * Maps a failed load to the message the student reads.
 * @param error the failed request
 * @returns the i18n key: 404 unknown attempt, 403 somebody else's attempt, anything else generic
 */
export const reviewErrorKey = (error: unknown): ReviewLoadError => {
  const status = httpStatusOf(error) ?? 0;
  return status === 404
    ? 'theoretical.attempt.review.notFound'
    : status === 403
      ? 'theoretical.attempt.review.forbidden'
      : 'theoretical.attempt.review.generic';
};

/** How a failed appeal reads, and what the screen does next. */
export interface AppealFailure {
  /** The i18n key of the message and its params. */
  readonly key: string;
  readonly params: Record<string, string>;
  /** The attempt cannot be appealed any more (not graded, or the deadline passed). */
  readonly closes: boolean;
  /** The appeal already exists: the screen reloads the appeals to show it. */
  readonly reload: boolean;
}

/**
 * Maps a failed appeal to what the student reads (HU122). It decides by the `code` of the error
 * contract, never by its text, and shows the deadline only when the back sent it.
 * @param error the failed request
 * @param formatDeadline formats the deadline with the active system settings
 * @returns the message and what to do next
 */
export const appealFailureOf = (
  error: unknown,
  formatDeadline: (iso: string) => string,
): AppealFailure => {
  const code = errorCode(error);
  const params = errorBody(error)?.['params'];
  const deadline =
    typeof params === 'object' && params !== null
      ? (params as Record<string, unknown>)['deadline']
      : undefined;
  if (code === 'THEORY_APPEAL_NOT_GRADED') {
    return { key: 'theoretical.appeal.errors.notGraded', params: {}, closes: true, reload: false };
  }
  if (code === 'THEORY_APPEAL_DEADLINE_PASSED') {
    const date = typeof deadline === 'string' ? formatDeadline(deadline) : '';
    return date
      ? {
          key: 'theoretical.appeal.errors.deadlinePassedOn',
          params: { date },
          closes: true,
          reload: false,
        }
      : {
          key: 'theoretical.appeal.errors.deadlinePassed',
          params: {},
          closes: true,
          reload: false,
        };
  }
  if (code === 'THEORY_APPEAL_ALREADY_EXISTS') {
    return {
      key: 'theoretical.appeal.errors.alreadyExists',
      params: {},
      closes: false,
      reload: true,
    };
  }
  return errorStatus(error) === 403
    ? { key: 'theoretical.attempt.review.forbidden', params: {}, closes: true, reload: false }
    : { key: 'theoretical.appeal.errors.generic', params: {}, closes: false, reload: false };
};

/** The notice of a state without a final grade, as the i18n keys of its title and text. */
const STATUS_NOTICES: Readonly<Record<string, { title: string; text: string }>> = {
  UNDER_REVIEW: {
    title: 'theoretical.attempt.result.pendingTitle',
    text: 'theoretical.attempt.result.pendingText',
  },
  NO_ANSWERS: {
    title: 'theoretical.attempt.result.noAnswersTitle',
    text: 'theoretical.attempt.result.noAnswersText',
  },
  CORRECTION_EXPIRED: {
    title: 'theoretical.attempt.result.expiredTitle',
    text: 'theoretical.attempt.result.expiredText',
  },
  // HU102: the review asks for a delivery, so it does not come up today; it says the same if it does.
  CLOSED_BY_ENGINE: {
    title: 'theoretical.attempt.result.closedTitle',
    text: 'theoretical.attempt.result.closedText',
  },
  LATE_REJECTED: {
    title: 'theoretical.attempt.result.rejectedTitle',
    text: 'theoretical.attempt.result.rejectedText',
  },
};

/**
 * "Ver mis respuestas" (HU74): after submitting, what the student answered in each question,
 * how it went and how many points it gave. Classic look in both presentation modes. The backend
 * does not send the correct answer, so the screen tells the state of each answer, not the key.
 */
@Component({
  selector: 'app-attempt-review-page',
  providers: [RoadmapReturnContext],
  imports: [
    BackLinkComponent,
    StatementViewComponent,
    GenericBadge,
    ErrorStateComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericPageLoading,
    GenericSubtitle,
    GenericTitle,
    QuestionAppealComponent,
    TheoryQuestionAnswerComponent,
    TPipe,
  ],
  template: `
    <main
      class="review-page"
      [attr.role]="embedded() ? 'region' : null"
      [attr.aria-label]="embedded() ? ('theoretical.attempt.review.title' | t) : null"
    >
      @if (!embedded()) {
        <app-back-link [to]="backTo()" [queryParams]="backQuery()" [label]="backLabelKey() | t" />
        <header class="header">
          <generic-title [level]="1">{{ 'theoretical.attempt.review.title' | t }}</generic-title>
          <generic-subtitle>{{ 'theoretical.attempt.review.subtitle' | t }}</generic-subtitle>
        </header>
      }

      <generic-page-loading
        [title]="'theoretical.attempt.review.loading' | t"
        [level]="2"
        [loading]="loading()"
      />
      @if (loading()) {
        <!-- The page loading above covers the first load. -->
      } @else if (errorKey(); as key) {
        <app-error-state
          [title]="'theoretical.attempt.review.loadErrorTitle' | t"
          [description]="key | t"
          [retryLabel]="canRetryLoad() ? ('common.actions.retry' | t) : null"
          (retry)="retryLoad()"
        />
      } @else if (review(); as current) {
        @if (!current.submitted) {
          <generic-callout
            tone="warning"
            [title]="'theoretical.attempt.review.notSubmittedTitle' | t"
          >
            <p>{{ 'theoretical.attempt.review.notSubmittedText' | t }}</p>
          </generic-callout>
        } @else if (awaitingCorrection()) {
          <!-- #2433: only the state, without the review, until the professor grades it. -->
          @if (notice(); as shown) {
            <generic-callout tone="info" [title]="shown.title | t">
              <p>{{ shown.text | t }}</p>
            </generic-callout>
          }
        } @else if (!feedbackConfirmed()) {
          <generic-callout tone="info" [title]="lifePendingTitleKey() | t">
            {{
              (lifeOutcome.isLoading()
                ? 'practicalReview.states.lifePending.body'
                : lifeOutcome.value()?.kind === 'pending'
                  ? lifePendingBodyKey()
                  : 'practicalReview.states.lifeUnconfirmed.body'
              ) | t
            }}
            @if (!lifeOutcome.isLoading() && canRetryLife()) {
              <generic-button action variant="secondary" (click)="retryLifeOutcome()">
                {{ lifeRetryLabelKey() | t }}
              </generic-button>
            }
          </generic-callout>
        } @else {
          @if (notice(); as shown) {
            <generic-callout tone="info" [title]="shown.title | t">
              <p>{{ shown.text | t }}</p>
            </generic-callout>
          }
          @if (current.annulled) {
            <generic-callout tone="danger" [title]="'theoretical.attempt.review.annulledTitle' | t">
              <p>{{ 'theoretical.attempt.review.attemptAnnulled' | t }}</p>
            </generic-callout>
          }
          <section class="summary" aria-labelledby="review-summary">
            <h2 id="review-summary" class="visually-hidden">
              {{ 'theoretical.attempt.result.title' | t }}
            </h2>
            @if (current.grade !== null) {
              <p class="grade">
                {{
                  'theoretical.attempt.review.grade'
                    | t: { grade: current.grade, scale: current.scale }
                }}
              </p>
            }
            @if (current.manuallyAdjusted) {
              <p>
                <generic-badge tone="gold" appearance="soft" size="sm">
                  {{ 'theoretical.attempt.review.manuallyAdjusted' | t }}
                </generic-badge>
              </p>
            }
            @if (current.correctionVisible) {
              <p>
                {{
                  'theoretical.attempt.review.summary'
                    | t: { correct: current.correctCount, total: current.questions.length }
                }}
              </p>
              @if (!current.answersRevealed) {
                <p class="muted">{{ 'theoretical.attempt.review.noKeyNote' | t }}</p>
              }
            } @else if (current.submittedAnswersVisible) {
              <p class="muted">{{ withheldNoticeKey(current) | t }}</p>
            } @else {
              <p class="muted">
                {{
                  (current.correctionRelease === 'NEVER'
                    ? 'theoretical.attempt.review.correctionHidden'
                    : 'theoretical.attempt.review.correctionUnavailable'
                  ) | t
                }}
              </p>
            }
          </section>

          @if (appealsFailed()) {
            <generic-callout tone="warning" [title]="'theoretical.appeal.loadFailed.title' | t">
              <p>{{ 'theoretical.appeal.loadFailed.text' | t }}</p>
              <generic-button action variant="secondary" size="sm" (click)="retryAppeals()">
                {{ 'theoretical.appeal.loadFailed.retry' | t }}
              </generic-button>
            </generic-callout>
          }

          @if (appealsClosedNotice(); as closed) {
            <generic-callout tone="warning" [title]="'theoretical.appeal.closedTitle' | t">
              <p>{{ closed }}</p>
            </generic-callout>
          }

          @if (current.submittedAnswersVisible) {
            <ol class="questions" [attr.aria-label]="'theoretical.attempt.review.listLabel' | t">
              @for (question of current.questions; track question.itemVersionId) {
                <li
                  class="question"
                  [attr.data-outcome]="current.correctionVisible ? question.outcome : null"
                >
                  <generic-card padding="md">
                    <article
                      class="question-card"
                      [attr.aria-labelledby]="'review-q-' + question.position"
                    >
                      <header class="question-head">
                        <h2 class="question-title" [id]="'review-q-' + question.position">
                          {{
                            'theoretical.attempt.review.question' | t: { number: question.position }
                          }}
                        </h2>
                        @if (!showsAnswerView(question, current.correctionVisible)) {
                          <app-statement-view class="statement" [statement]="question.statement" />
                        }

                        @if (current.correctionVisible) {
                          <div class="status">
                            @if (question.annulled) {
                              <!-- Annulled is not a wrong answer: the badge says so and the reason follows below. -->
                              <generic-badge tone="neutral" size="sm">
                                {{ 'theoretical.attempt.review.outcome.annulled' | t }}
                              </generic-badge>
                            } @else {
                              <generic-badge [tone]="tone(question.outcome)" size="sm">
                                <span aria-hidden="true">{{ icon(question.outcome) }}</span>
                                {{ 'theoretical.attempt.review.outcome.' + question.outcome | t }}
                              </generic-badge>
                            }
                            <span class="points">
                              @if (question.pointsObtained !== null) {
                                {{
                                  'theoretical.attempt.review.points'
                                    | t
                                      : {
                                          obtained: question.pointsObtained,
                                          possible: question.pointsPossible,
                                        }
                                }}
                              } @else {
                                {{
                                  'theoretical.attempt.review.pointsPending'
                                    | t: { possible: question.pointsPossible }
                                }}
                              }
                            </span>
                          </div>
                        }
                      </header>

                      @if (
                        question.variables.length > 0 &&
                        !showsAnswerView(question, current.correctionVisible)
                      ) {
                        <h3 class="part-title">{{ 'theoretical.attempt.review.variables' | t }}</h3>
                        <ul class="variables">
                          @for (variable of question.variables; track variable.name) {
                            <li>
                              <code>{{ variable.name }} = {{ variable.text }}</code>
                            </li>
                          }
                        </ul>
                      }

                      @if (showsAnswerView(question, current.correctionVisible)) {
                        <!-- The student's own answer, read-only, drawn as the question is: the key marked once
                             revealed, or only the student's pick, neutral, while the correction is withheld. -->
                        @if (!question.answered) {
                          <p class="muted">{{ 'theoretical.attempt.review.noAnswer' | t }}</p>
                        }
                        <app-theory-question-answer
                          [itemVersionId]="question.itemVersionId"
                          [index]="question.position"
                          [statement]="question.statement"
                          [type]="question.type"
                          [payload]="question.payload"
                          [points]="question.points"
                          [gradeScale]="current.scale === 10 ? 10 : 100"
                          [disabled]="true"
                          [toggleSelected]="true"
                          [reveal]="revealOf(question)"
                          [response]="question.response"
                        />
                      } @else {
                        <div class="answer-box">
                          <h3 class="part-title">
                            {{ 'theoretical.attempt.review.yourAnswer' | t }}
                          </h3>
                          @if (question.answered) {
                            <ul class="answer">
                              @for (line of question.lines; track $index) {
                                <li>
                                  @if (line.label !== null) {
                                    <span class="part-label">{{ line.label }}:</span>
                                  }
                                  {{ line.text }}
                                </li>
                              }
                            </ul>
                          } @else {
                            <p class="muted">{{ 'theoretical.attempt.review.noAnswer' | t }}</p>
                          }
                        </div>
                      }
                      @if (current.correctionVisible && question.outcome === 'pending') {
                        <p class="muted">{{ 'theoretical.attempt.review.pendingNote' | t }}</p>
                      }
                      @if (question.aiAssisted) {
                        <p class="ai-assisted">
                          <generic-badge tone="neutral" appearance="outline" size="sm">
                            {{ 'theoretical.attempt.review.aiAssisted' | t }}
                          </generic-badge>
                        </p>
                      }
                      @if (question.teacherFeedback; as feedback) {
                        <h3 class="part-title">{{ 'theoretical.attempt.review.feedback' | t }}</h3>
                        <p class="feedback">{{ feedback }}</p>
                      }
                      @if (isAppealable(question)) {
                        <app-question-appeal
                          class="appeal"
                          [appeal]="appealOf(question)"
                          [canAppeal]="canAppeal(question)"
                          [scale]="current.scale === 10 ? 10 : 100"
                          [busy]="appealing().has(question.itemVersionId)"
                          [errorMessage]="appealErrors()[question.itemVersionId] ?? null"
                          (appealed)="appeal(question, $event)"
                        />
                      }
                    </article>
                  </generic-card>
                </li>
              }
            </ol>
          }
        }
      }
    </main>
  `,
  styleUrls: ['./attempt-review-page.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptReviewPageComponent {
  readonly roadmapReturn = inject(RoadmapReturnContext);
  private readonly reviews = inject(AttemptReviewService);
  private readonly lifeOutcomeService = inject(AttemptLifeOutcomeService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly appealService = inject(StudentAppealService);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly courses = inject(CoursesService);
  private readonly nodeFeedback = inject(NodeFeedbackService);

  /** The course the attempt belongs to, read for its display name in the breadcrumb trail. */
  private readonly crumbCourse = rxResource({
    params: () => this.courseId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  /** Parent breadcrumb trail: connects to the course hierarchy or attempts list, never the catalog. */
  readonly parentCrumb = computed<ParentCrumb>(() => {
    const roadmapParents = this.roadmapReturn.parents();
    if (roadmapParents) return roadmapParents;
    const courseId = this.courseId();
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
      crumbs.push({
        label: this.i18n.t('myAttempts.title'),
        path: `/courses/${encodeURIComponent(courseId)}/progress/attempts`,
      });
      return crumbs;
    }
    return [{ label: this.i18n.t('myAttempts.title'), path: '/attempts' }];
  });

  /** The attempt of the route (`attempts/:attemptId/review`). */
  readonly attemptId = input.required<string>();
  readonly courseId = input<string>();
  readonly challengeId = input<string>();

  /** Inside the result tabs of the attempt: no back link, no title and no breadcrumb of its own. */
  readonly embedded = input(false);
  /**
   * The attempt waits for a professor to grade its open answers (#2433). Motor answers the life
   * outcome `PENDING` on purpose until then, which can take days, so the page does not ask it: it
   * shows only the state notice of an attempt under review («En corrección»), which says the life,
   * if one is at stake, stays reserved. The review itself stays hidden like any unconfirmed one:
   * the back does not mask the points of a challenge whose results show after its close, so the
   * page cannot open them before Motor confirms. Once graded, the wait for the lives comes back.
   */
  readonly awaitingCorrection = computed(() =>
    awaitsManualCorrection(this.source()?.result, this.attemptId()),
  );

  private readonly lifeOutcomeNonce = signal(0);
  readonly lifeOutcome = rxResource({
    params: () =>
      this.source()?.result.submitted &&
      this.source()?.result.attemptId === this.attemptId() &&
      !this.awaitingCorrection() &&
      !isDevAttempt(this.attemptId())
        ? { attemptId: this.attemptId(), nonce: this.lifeOutcomeNonce() }
        : undefined,
    stream: ({ params }) => this.lifeOutcomeService.resolve(params.attemptId),
  });
  readonly feedbackConfirmed = computed(
    () =>
      isDevAttempt(this.attemptId()) ||
      (!this.lifeOutcome.isLoading() &&
        this.lifeOutcome.hasValue() &&
        this.lifeOutcome.value()?.kind === 'confirmed'),
  );
  /** A failed read can be retried; a settled-but-unusable state (e.g. forbidden) cannot change. */
  readonly canRetryLife = computed(() =>
    this.lifeOutcome.hasValue() ? canRetryLifeOutcome(this.lifeOutcome.value()) : true,
  );
  readonly lifeRetryLabelKey = computed(() =>
    lifeOutcomeRetryLabelKey(this.lifeOutcome.hasValue() ? this.lifeOutcome.value() : null),
  );
  readonly lifePendingTitleKey = computed(() =>
    this.lifeOutcome.isLoading()
      ? 'practicalReview.states.lifePending.title'
      : lifeOutcomePendingTitleKey(this.lifeOutcome.hasValue() ? this.lifeOutcome.value() : null),
  );
  readonly lifePendingBodyKey = computed(() =>
    lifeOutcomePendingBodyKey(this.lifeOutcome.hasValue() ? this.lifeOutcome.value() : null),
  );
  retryLifeOutcome(): void {
    this.lifeOutcomeNonce.update(value => value + 1);
  }

  /** True while the data is on its way. */
  readonly loading = signal(true);

  /** Why it could not open, if it could not. */
  readonly errorKey = signal<ReviewLoadError | null>(null);

  private readonly source = signal<AttemptReviewSource | null>(null);

  /** HU122: the appeals the student made in this attempt, by question. */
  private readonly appeals = signal<Record<number, StudentAppeal>>({});

  /** The review and the appeals list on their way; a new load of the attempt cancels them. */
  private loadRequest: Subscription | null = null;
  private appealsRequest: Subscription | null = null;

  /** HU122: the questions whose appeal is being sent; several can be on their way at once. */
  readonly appealing = signal<ReadonlySet<number>>(new Set());

  /** HU122: the appeals could not be read, so the page cannot tell which questions were appealed. */
  readonly appealsFailed = signal(false);

  /** HU122: why the last appeal of each question failed, already translated. */
  readonly appealErrors = signal<Record<number, string>>({});

  /**
   * HU122: the back said the attempt cannot be appealed any more (not graded, or the deadline
   * passed). It is the message the whole page shows, already translated; null while appealing is open.
   */
  protected readonly appealsClosedNotice = signal<string | null>(null);

  /**
   * N-05: the official grade Motor keeps for a graded attempt, rounded as the challenge says. The
   * sum of the points can carry decimals the rounding took away (83,34 against 83).
   */
  readonly officialScore = rxResource({
    params: () => {
      const result = this.source()?.result;
      return result?.status === 'GRADED' &&
        result.attemptId === this.attemptId() &&
        !isDevAttempt(this.attemptId())
        ? result.attemptId
        : undefined;
    },
    stream: ({ params }) => this.nodeFeedback.officialScore(params),
  });

  /** The review in the language of the interface; it is built again when the language changes. */
  readonly review = computed(() => {
    const source = this.source();
    if (!source) {
      return null;
    }
    this.i18n.lang();
    const review = buildAttemptReview(source.view, source.result, this.i18n, source.feedback);
    const official = this.officialScore.hasValue() ? this.officialScore.value() : null;
    // The header shows the grade that counts; the points of each question keep their decimals.
    // Motor's grade only while it is the rounding of ours: after a rectification it may be stale.
    const own = source.result.grade;
    const shown = shownGradeOf(official, own);
    return review.grade !== null && shown !== null && shown !== own
      ? {
          ...review,
          grade: formatInScale(shown, gradeScaleOf(review.scale), this.i18n.locale()),
        }
      : review;
  });

  /**
   * Where the back link goes: the attempts of the course when the review was opened from it, else
   * the attempt page. Router commands, so a query is a real query and not part of the path.
   */
  readonly backTo = computed<UrlTree | readonly string[]>(() => {
    const target = this.roadmapReturn.target();
    if (target) return target.tree;
    const courseId = this.courseId();
    return courseId
      ? ['/courses', courseId, 'progress', 'attempts']
      : ['/challenges/theoretical/attempts', this.attemptId()];
  });

  /** The challenge the course attempts were filtered by, kept on the way back. */
  readonly backQuery = computed(() => {
    if (this.roadmapReturn.target()) return null;
    const challengeId = this.challengeId();
    return this.courseId() && challengeId ? { challengeId } : null;
  });

  /** The name of the destination of the back link: whichever view opened the review. */
  readonly backLabelKey = computed(() => {
    switch (this.roadmapReturn.target()?.kind) {
      case 'world':
        return 'challengePreview.backToRoadmap';
      case 'course':
        return 'challengePreview.backToCourse';
      default:
        return this.courseId() ? 'myAttempts.title' : 'theoretical.attempt.review.backToAttempts';
    }
  });

  /** The notice of a state without a final grade, or null. */
  readonly notice = computed(() => STATUS_NOTICES[this.review()?.status ?? ''] ?? null);

  /**
   * Why the student sees their answers without the correction. The mode is only named when the back
   * said which one applies: without it the text stays neutral, so it never promises the correction
   * for a pass that may not be the reason. An attempt still under review never gets here: it shows
   * only its state until the professor grades it (#2433).
   */
  withheldNoticeKey(review: AttemptReview): string {
    switch (review.correctionRelease) {
      case 'ON_PASS':
        return 'theoretical.attempt.review.correctionWithheld';
      case 'AFTER_NODE_CLOSE':
        return 'theoretical.attempt.review.correctionWithheldUntilClose';
      default:
        return 'theoretical.attempt.review.correctionNotShown';
    }
  }

  constructor() {
    this.breadcrumbs.bindParentCrumb(() => (this.embedded() ? null : this.parentCrumb()));
    effect(() => {
      const attemptId = this.attemptId();
      untracked(() => this.load(attemptId));
    });
    // The first read can arrive before Motor settles the verdict, and the back withholds the
    // correction until it does. Once Motor confirms, the review is read again, once per load.
    effect(() => {
      if (!this.feedbackConfirmed() || isDevAttempt(this.attemptId())) return;
      const review = this.review();
      if (review?.status !== 'GRADED' || review.correctionVisible) return;
      untracked(() => this.refreshWithheldCorrection());
    });
  }

  /** Whether the withheld correction of the current load was already read again. */
  private correctionRefreshed = false;

  /** Reads the review again in place, keeping the current one if the read fails. */
  private refreshWithheldCorrection(): void {
    if (this.correctionRefreshed) return;
    this.correctionRefreshed = true;
    const attemptId = this.attemptId();
    this.loadRequest?.unsubscribe();
    this.loadRequest = this.reviews
      .load(attemptId)
      .pipe(
        // The review on screen stays as it is: a failed refresh only means no correction yet.
        catchError(() => EMPTY), // error-toast-exempt: background refresh of a review already shown
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(source => {
        if (this.attemptId() !== attemptId) return;
        this.source.set(source);
        if (this.hasAppealableQuestion()) {
          this.loadAppeals(attemptId);
        }
      });
  }

  /**
   * Whether the answer is drawn with the answer component instead of as text: every answerable type
   * but an open answer (its payload is null), once the student answered it. An unanswered question is
   * drawn only for a choice type (the ones whose key the component marks), and only when its key is
   * marked or the correction is withheld: the options then show under "Sin responder", while an
   * unanswered ordering or matching never shows a starting layout as if it were an answer.
   * @param question the question of the review
   * @param correctionVisible whether the correction of the attempt travels
   * @returns true when the drawn answer replaces the "Tu respuesta" block
   */
  showsAnswerView(question: ReviewQuestion, correctionVisible: boolean): boolean {
    if (question.payload === null) return false;
    if (question.answered) return true;
    return marksKey(question.type) && (this.revealOf(question) !== undefined || !correctionVisible);
  }

  /**
   * The key the answer component marks: only for the types it marks, and only once the review
   * reveals it. Any other question gets no key, so nothing else is marked.
   * @param question the question of the review
   * @returns the key, or undefined
   */
  revealOf(question: ReviewQuestion): unknown {
    return marksKey(question.type) ? question.answerKey : undefined;
  }

  /**
   * Badge tone of an outcome.
   * @param outcome how the question went
   * @returns the tone
   */
  tone(outcome: ReviewOutcome): 'success' | 'gold' | 'danger' | 'primary' {
    return OUTCOME_TONES[outcome];
  }

  /**
   * Icon of an outcome.
   * @param outcome how the question went
   * @returns the icon
   */
  icon(outcome: ReviewOutcome): string {
    return REVIEW_OUTCOME_ICONS[outcome];
  }

  /**
   * Whether the question can be appealed: only an open answer that a professor already graded.
   * @param question the question of the review
   * @returns true to show the appeal area (the form or the state of the appeal)
   */
  isAppealable(question: ReviewQuestion): boolean {
    return question.type === 'OPEN_ANSWER' && question.pointsObtained !== null;
  }

  /**
   * The appeal the student made on a question.
   * @param question the question of the review
   * @returns the appeal, or null when there is none
   */
  appealOf(question: ReviewQuestion): StudentAppeal | null {
    return this.appeals()[question.itemVersionId] ?? null;
  }

  /**
   * Whether "Appeal" is offered. The back refuses it unless the whole attempt is graded, and once
   * the deadline passes (it only tells the date in that error) or it is not graded it stops.
   * @param question the question of the review
   * @returns true when the student can still appeal it
   */
  canAppeal(question: ReviewQuestion): boolean {
    return (
      this.review()?.status === 'GRADED' &&
      this.appealsClosedNotice() === null &&
      !this.appealsFailed() &&
      this.appealOf(question) === null
    );
  }

  /**
   * Sends the appeal of one question and reads how it ended.
   * @param question the question being appealed
   * @param reason why the student disagrees
   */
  appeal(question: ReviewQuestion, reason: string): void {
    const id = question.itemVersionId;
    const attemptId = this.attemptId();
    this.setAppealing(id, true);
    this.setAppealError(id, null);
    this.appealService
      .appeal(attemptId, id, reason)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: appeal => {
          if (this.attemptId() !== attemptId) {
            return;
          }
          this.setAppealing(id, false);
          this.appeals.update(all => ({ ...all, [id]: appeal }));
        },
        error: (error: unknown) => {
          if (this.attemptId() !== attemptId) {
            return;
          }
          this.setAppealing(id, false);
          const failure = appealFailureOf(error, iso => this.formatDeadline(iso));
          const message = this.i18n.t(failure.key, failure.params);
          if (failure.closes) {
            // It applies to every question, so the page says it once instead of one question only.
            this.appealsClosedNotice.set(message);
          } else {
            this.setAppealError(id, message);
          }
          if (failure.reload) {
            this.loadAppeals(this.attemptId());
          }
        },
      });
  }

  /**
   * Writes a calendar day in UTC or an instant with the active system date-time settings.
   */
  private formatDeadline(iso: string): string {
    const date = new Date(iso);
    const calendarDay = /^\d{4}-\d{2}-\d{2}$/.test(iso);
    return Number.isNaN(date.getTime())
      ? ''
      : calendarDay
        ? this.regionalFormat.date(iso, 'UTC')
        : this.regionalFormat.dateTime(iso);
  }

  private setAppealing(itemVersionId: number, sending: boolean): void {
    this.appealing.update(current => {
      const next = new Set(current);
      if (sending) {
        next.add(itemVersionId);
      } else {
        next.delete(itemVersionId);
      }
      return next;
    });
  }

  private setAppealError(itemVersionId: number, message: string | null): void {
    this.appealErrors.update(({ [itemVersionId]: _old, ...rest }) =>
      message ? { ...rest, [itemVersionId]: message } : rest,
    );
  }

  /** The attempt is graded and has an open answer a professor already graded. */
  private hasAppealableQuestion(): boolean {
    const review = this.review();
    return (
      review !== null &&
      review.status === 'GRADED' &&
      review.questions.some(question => this.isAppealable(question))
    );
  }

  /** Whether reading the review again can help: a forbidden or missing attempt will not change. */
  protected readonly canRetryLoad = computed(
    () => this.errorKey() === 'theoretical.attempt.review.generic',
  );

  /** Reads the review again after a failed read. */
  protected retryLoad(): void {
    this.load(this.attemptId());
  }

  /** Reads the appeals again after a failed read. */
  protected retryAppeals(): void {
    this.loadAppeals(this.attemptId());
  }

  /**
   * Reads the appeals of the attempt; the review opens without them if this fails, but then it
   * offers no new appeal (it cannot tell which questions were appealed) until a retry works. A
   * failed read leaves the appeals already known as they were, and an answer is merged into them
   * instead of replacing them, so a late list never erases an appeal that was just sent.
   */
  private loadAppeals(attemptId: string): void {
    this.appealsRequest?.unsubscribe();
    this.appealsFailed.set(false);
    this.appealsRequest = this.appealService
      .list(attemptId)
      .pipe(
        catchError(() => {
          this.appealsFailed.set(true);
          return EMPTY;
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(appeals =>
        this.appeals.update(all => ({
          ...all,
          ...Object.fromEntries(appeals.map(each => [each.itemVersionId, each])),
        })),
      );
  }

  private load(attemptId: string): void {
    this.loadRequest?.unsubscribe();
    this.appealsRequest?.unsubscribe();
    this.correctionRefreshed = false;
    this.loading.set(true);
    this.errorKey.set(null);
    this.source.set(null);
    this.appeals.set({});
    this.appealErrors.set({});
    this.appealing.set(new Set());
    this.appealsFailed.set(false);
    this.appealsClosedNotice.set(null);
    this.loadRequest = this.reviews
      .load(attemptId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: source => {
          this.source.set(source);
          this.loading.set(false);
          // Without a graded open answer there is nothing to appeal, so the list is not needed.
          if (this.hasAppealableQuestion()) {
            this.loadAppeals(attemptId);
          }
        },
        error: (error: unknown) => {
          this.errorKey.set(reviewErrorKey(error));
          this.loading.set(false);
        },
      });
  }
}
