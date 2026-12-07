import {
  afterNextRender,
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { Params, Router, RouterLink } from '@angular/router';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericDrawer,
  GenericSearchField,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericSpinner,
} from '@2026-p4-fe/ui';
import { NavigationHistoryService } from '../../../../../core/layout/navigation/navigation-history.service';
import { foldText } from '../../../../../core/utils/fold-text';
import { parseStatementSegments } from '../../data-access/statement-segments';
import {
  StatementTextPipe,
  StatementViewComponent,
} from '../../ui/statement-view/statement-view.component';

import { formatInScale, GradeScale, toStoredCents } from '../../data-access/grade-scale';
import { formatTimeLeft, isCorrectionExpired } from '../../data-access/correction-deadline';
import { pollEvery } from '../../../../../core/utils/poll-every';
import {
  correctionFailure,
  isAlreadySettled,
  reasonError,
} from '../../data-access/correction-grading';
import { gradeError, typedCents } from '../../data-access/grade-input';
import {
  GradedAnswer,
  QueueAnswer,
  QueueGroup,
  groupQueue,
  nextToGrade,
} from '../../data-access/correction-queue';
import {
  CorrectionHistoryEntry,
  PendingCorrection,
  Reanalysis,
  SettledCorrection,
} from '../../data-access/manual-correction.models';
import {
  SuggestionView,
  aiUnavailableNoticeKeys,
  canAcceptSuggestion,
  isSuspectAnswer,
  suggestionView,
} from '../../data-access/correction-suggestion.rules';
import { CorrectionGradeFormComponent } from '../../ui/correction-grade-form/correction-grade-form.component';
import { CorrectionSuggestionComponent } from '../../ui/correction-suggestion/correction-suggestion.component';
import { CorrectionReanalysisComponent } from '../../ui/correction-reanalysis/correction-reanalysis.component';
import { KeyTermsAdjustment } from '../../data-access/key-terms-adjustment';
import { KeyTermsPanelComponent } from '../../ui/key-terms-panel/key-terms-panel.component';
import {
  CORRECTION_HISTORY_AVAILABLE,
  MAX_REANALYSIS_CONTEXT_LENGTH,
  ManualCorrectionService,
} from '../../data-access/manual-correction.service';
import { errorCodeMessage, errorStatus } from '../../../../../core/http';
import { MiniProfileService, sameIds } from '../../../../../core/services/mini-profile.service';
import { IntegrityFlagsBadgeComponent } from '../../ui/integrity-flags-badge.component';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { StickyFitDirective } from '../../../../../core/ui/sticky-fit/sticky-fit.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { OpenAnswerTextPipe } from '../../ui/open-answer-text.pipe';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';

/** HU121: the longest feedback the service keeps. */
export const MAX_FEEDBACK_LENGTH = 2000;

/** HU96: how often the page moves its clock, so the deadlines and the handoff do not go stale. */
const CLOCK_TICK_MS = 60_000;

/** HU96: the service marks the handoff on its sweep, once a minute: read the queue again after it. */
const HANDOFF_SWEEP_LAG_MS = 120_000;

/** HU96: while answers wait for a deadline, how often the queue is read again. */
const HANDOFF_REREAD_MS = 300_000;

/** While a new AI analysis runs, how often the queue is read again to show its result. */
export const REANALYSIS_POLL_MS = 5_000;

/** How long the queue is read that often: past it, the refresh button is left to the professor. */
export const REANALYSIS_POLL_LIMIT_MS = 180_000;

/**
 * Whether a read of the queue says a new analysis of the answer is no longer accepted (another one
 * started, or the limit was reached). An answer the read does not bring is left as it was.
 * @param items the answers the queue read brought
 * @param correctionId the answer
 * @returns true when the answer came and its new analysis is not available
 */
const reanalysisClosed = (items: readonly PendingCorrection[], correctionId: string): boolean => {
  const item = items.find(each => each.correctionId === correctionId);
  return item !== undefined && item.reanalysis?.available !== true;
};

/** The answers to one question of a challenge, with the question's own data shown once. */
/**
 * Whether two answers are to the same question: the statement alone is not enough, two questions
 * of one content can repeat it with a different rubric or worth.
 * @param a one answer
 * @param b another answer
 * @returns true when statement, instructions, rubric and points all match
 */
const sameQuestion = (a: PendingCorrection, b: PendingCorrection): boolean =>
  a.statement === b.statement &&
  a.instructions === b.instructions &&
  a.rubric === b.rubric &&
  a.points === b.points;

interface QuestionBlock {
  readonly statement: string;
  /** The first answer: statement, instructions, rubric and worth are the same for all of them. */
  readonly first: PendingCorrection;
  readonly answers: QueueAnswer[];
}

/** The state of an answer in the rail: graded, still to grade, or pending but worth a second look. */
type RailState = 'done' | 'pending' | 'flagged';

/** What the rail lists: every answer, only the ones to grade, or only the graded ones. */
type RailFilter = 'all' | 'pending' | 'graded';

/** One row of the answer rail, ready to draw. */
interface RailRow {
  readonly id: string;
  /** 1-based place of the answer in its challenge. */
  readonly position: number;
  /** The student's name, or "Respuesta N" when the queue does not say who wrote it. */
  readonly name: string;
  readonly graded: GradedAnswer | null;
  /** The question's maximum in the content's scale, e.g. "50,00": the denominator of the chip. */
  readonly max: string;
  readonly state: RailState;
  readonly current: boolean;
  /** The accessible name: who, and the state in words, since the dot alone says nothing. */
  readonly label: string;
}

/** One thing an answer says about itself in the header of its card. */
interface AnswerStatus {
  readonly key: 'graded' | 'suspect' | 'handoff' | 'dueSoon' | 'integrity' | 'previous';
  readonly tone: 'success' | 'gold' | 'neutral';
  readonly appearance: 'soft' | 'outline';
  readonly text: string;
}

/** Where the way back of the page leads: router commands, their query and the name of the place. */
interface BackTarget {
  readonly commands: readonly string[];
  readonly queryParams?: Params;
  readonly labelKey: string;
}

/** A deadline of a group as the page shows it: the instant, how long is left and the local date. */
interface GroupDeadline {
  readonly dueAt: string;
  readonly timeLeft: string;
  readonly when: string;
}

/**
 * The professor's manual correction queue (HU36): the open answers of their
 * contents, oldest first, one answer at a time. Student names appear only when provided by the service.
 */
@Component({
  selector: 'app-manual-correction-page',
  imports: [
    OpenAnswerTextPipe,
    StatementTextPipe,
    StatementViewComponent,
    OverlayFocusDirective,
    StickyFitDirective,
    RouterLink,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericDrawer,
    GenericSearchField,
    GenericSegmented,
    GenericSkeleton,
    GenericSpinner,
    IntegrityFlagsBadgeComponent,
    CorrectionGradeFormComponent,
    CorrectionSuggestionComponent,
    CorrectionReanalysisComponent,
    KeyTermsPanelComponent,
    TPipe,
  ],
  template: `
    <!-- The correction of one challenge uses the page scroll. -->
    <section class="correction-page">
      <!-- Without a challenge on screen (loading, error, nothing to grade) the way out is still here. -->
      @if (!selectedGroup()) {
        <div class="focus-back">
          <a
            genericButton
            variant="ghost"
            size="sm"
            data-own-back
            [routerLink]="navigationOrigin()?.tree ?? back().commands"
            [queryParams]="navigationOrigin() ? null : back().queryParams"
          >
            <generic-icon name="arrow-left" [size]="14" label="" />
            {{ navigationOrigin()?.label ?? (back().labelKey | t) }}
          </a>
        </div>
      }

      <!-- The settled grade shows as a mark in its row; screen readers hear it here. -->
      <p class="visually-hidden" role="status">{{ notice() }}</p>
      @if (expired()) {
        <div class="expired-notice" tabindex="-1" #expiredNotice>
          <generic-callout tone="danger" [title]="'manualCorrection.expiredTitle' | t">
            <p>{{ 'manualCorrection.expiredBody' | t }}</p>
          </generic-callout>
        </div>
      }

      <p class="tpi-sr-only" role="status">
        @if (pending.isLoading() && !pending.value()) {
          {{ 'manualCorrection.searching' | t }}
        }
      </p>
      @if (pending.isLoading() && !pending.value()) {
        <div class="queue-loading" aria-busy="true">
          @for (placeholder of [0, 1, 2]; track placeholder) {
            <generic-skeleton variant="card" />
          }
        </div>
      } @else if (pending.error()) {
        <generic-empty-state
          role="status"
          [title]="'manualCorrection.loadErrorTitle' | t"
          [description]="'manualCorrection.loadErrorDescription' | t"
        >
          <generic-button action variant="ghost" (click)="service.reload()">
            {{ 'manualCorrection.retry' | t }}
          </generic-button>
        </generic-empty-state>
      } @else if (items().length === 0 && !selectedGroup()) {
        <!-- Nothing to grade, unless an open challenge just ran out: that one keeps its done notice. -->
        <generic-empty-state
          [title]="'manualCorrection.emptyTitle' | t"
          [description]="'manualCorrection.emptyDescription' | t"
        />
      } @else if (selectedGroup(); as group) {
        <section class="focus" aria-labelledby="focus-title" [style.--bar-height.px]="barHeight()">
          <!-- One sticky bar: where the professor is (the question, the answer and the progress), how to
               step through the answers, and the rubric at hand. Above it, the way back and the deadlines. -->
          <header class="focus-bar">
            <div class="bar-context">
              <div class="focus-back">
                <a
                  genericButton
                  variant="quiet"
                  size="sm"
                  data-own-back
                  [routerLink]="navigationOrigin()?.tree ?? back().commands"
                  [queryParams]="navigationOrigin() ? null : back().queryParams"
                >
                  <generic-icon name="arrow-left" [size]="14" label="" />
                  {{ navigationOrigin()?.label ?? (back().labelKey | t) }}
                </a>
              </div>
              <h2 id="focus-title" class="bar-title">
                {{ 'manualCorrection.focus.barTitle' | t: { title: titleOf(group) } }}
              </h2>
              @if (dueOf(group)) {
                <p class="bar-meta">
                  <!-- Only how much time is left; the exact date lives in the badge's tooltip. -->
                  @if (dueOf(group); as due) {
                    <generic-badge
                      tone="neutral"
                      appearance="outline"
                      size="sm"
                      [explanation]="
                        'manualCorrection.focus.closesExplanation' | t: { when: due.when }
                      "
                    >
                      {{ 'manualCorrection.focus.closesBadge' | t: { timeLeft: due.timeLeft } }}
                    </generic-badge>
                  }
                </p>
              }
              <generic-button
                class="bar-refresh"
                variant="ghost"
                size="sm"
                [disabled]="pending.isLoading()"
                (click)="service.reload()"
              >
                {{
                  (pending.isLoading()
                    ? 'manualCorrection.refreshingState'
                    : 'manualCorrection.refreshState'
                  ) | t
                }}
              </generic-button>
            </div>

            <!-- The question being graded, with its number, and its statement and model answer at
                 hand; the answers are picked in the rail. -->
            <div class="bar-main">
              @if (questions()[0]; as question) {
                <div class="bar-question">
                  <p
                    class="statement-text is-clamped"
                    [id]="'statement-' + question.first.correctionId"
                  >
                    <span class="bar-number" data-question-number>
                      {{
                        'manualCorrection.focus.questionNumber'
                          | t: { position: activeQuestionPosition() || 1 }
                      }}
                    </span>
                    {{ question.first.statement | statementText }}
                  </p>
                </div>
              }
              @if (questions()[0]) {
                <button
                  genericButton
                  type="button"
                  size="sm"
                  class="rubric-toggle"
                  data-rubric-toggle
                  [variant]="rubricShown() ? 'primary' : 'secondary'"
                  [attr.aria-expanded]="rubricShown()"
                  aria-controls="rubric-panel"
                  (click)="rubricShown.set(!rubricShown())"
                >
                  <generic-icon name="book" [size]="14" label="" />
                  {{ 'manualCorrection.focus.statementTitle' | t }}
                </button>
              }
            </div>
          </header>

          <div class="focus-layout">
            <!-- Every answer of the challenge, with its state: jump to one, or step with Previous / Next. -->
            <nav class="answer-rail" [attr.aria-label]="'manualCorrection.focus.stripLabel' | t">
              <generic-segmented
                class="rail-filter"
                size="sm"
                [label]="'manualCorrection.focus.filterLabel' | t"
                [options]="railFilterOptions()"
                [value]="railFilter()"
                (valueChange)="setRailFilter($event)"
              />
              <generic-search-field
                class="rail-search"
                size="sm"
                [label]="'manualCorrection.focus.searchLabel' | t"
                [placeholder]="'manualCorrection.focus.searchPlaceholder' | t"
                [clearLabel]="'manualCorrection.focus.searchClear' | t"
                [(value)]="railQuery"
              />
              <p class="rail-count">
                {{ 'manualCorrection.focus.studentsCount' | t: { count: railRows().length } }}
              </p>
              @if (railQuery().trim() && railRows().length === 0) {
                <p class="rail-empty">{{ 'manualCorrection.focus.searchEmpty' | t }}</p>
              }
              <ol class="rail-list">
                @for (row of railRows(); track row.id) {
                  <li>
                    <button
                      genericButton
                      type="button"
                      variant="ghost"
                      size="sm"
                      data-answer-row
                      class="rail-row"
                      [attr.data-state]="row.state"
                      [attr.aria-current]="row.current ? 'true' : null"
                      [attr.aria-label]="row.label"
                      (click)="select(row.id)"
                    >
                      <span aria-hidden="true">
                        <generic-avatar [name]="row.name" size="sm" />
                      </span>
                      <span class="rail-name">{{ row.name }}</span>
                      @if (row.graded; as done) {
                        <span class="rail-pill rail-score">{{ done.points }}</span>
                      } @else if (row.state === 'flagged') {
                        <span class="rail-pill rail-review">
                          {{ 'manualCorrection.focus.legendReview' | t }}
                        </span>
                      } @else {
                        <span class="rail-dot"></span>
                      }
                    </button>
                  </li>
                }
              </ol>
              <ul class="rail-legend">
                <li>
                  <span class="rail-dot is-done"></span>
                  {{ 'manualCorrection.focus.legendDone' | t }}
                </li>
                <li>
                  <span class="rail-dot"></span>
                  {{ 'manualCorrection.focus.legendPending' | t }}
                </li>
                <li>
                  <span class="rail-dot is-review"></span>
                  {{ 'manualCorrection.focus.legendReview' | t }}
                </li>
              </ul>
            </nav>

            <div class="focus-main">
              <!-- Polite confirmation of the last save; the region stays in the page so it is announced. -->
              <div class="save-confirmation" role="status">
                @if (confirmation(); as message) {
                  <generic-icon name="check" [size]="16" label="" />
                  <span>{{ message }}</span>
                }
              </div>

              @for (question of questions(); track question.first.correctionId) {
                <!-- The whole statement, its instructions and the rubric, at hand from the bar. -->
                @if (rubricShown()) {
                  <generic-card class="rubric-panel" padding="md" id="rubric-panel">
                    <section class="rubric-body" aria-labelledby="rubric-panel-title">
                      <h3 id="rubric-panel-title" class="panel-title">
                        {{ 'manualCorrection.focus.statementTitle' | t }}
                      </h3>
                      <p class="statement-full">{{ question.first.statement | statementText }}</p>
                      @if (hasStatementBlocks(question.first.statement)) {
                        <app-statement-view
                          [statement]="question.first.statement"
                          [showText]="false"
                        />
                      }
                      @if (hasOwnInstructions(question.first)) {
                        <p class="instructions">
                          {{ 'manualCorrection.instructions' | t }}
                          {{ question.first.instructions }}
                        </p>
                      }
                      @if (hasCriteria(question.first)) {
                        <h3 class="panel-title">{{ 'manualCorrection.focus.modelAnswer' | t }}</h3>
                        <p class="rubric-text">{{ question.first.rubric }}</p>
                      }
                    </section>
                  </generic-card>
                }
                <section
                  class="question"
                  [attr.aria-label]="question.first.statement | statementText"
                >
                  @for (answer of question.answers; track answer.item.correctionId) {
                    <article
                      class="correction-workspace"
                      [attr.data-correction]="answer.item.correctionId"
                    >
                      <div class="correction-content" data-correction-content>
                        <!-- What the student wrote: the hero of the page, with who wrote it and its alerts. -->
                        <generic-card class="answer-box" padding="md">
                          <div class="answer-card-body">
                            <header class="answer-head">
                              @if (studentOf(answer.item); as student) {
                                <span class="answer-identity">
                                  <span aria-hidden="true">
                                    <generic-avatar [name]="student" size="md" />
                                  </span>
                                  <span class="student">{{ student }}</span>
                                </span>
                              }
                              @let statuses = statusesOf(answer);
                              <!-- Every status in sight: they decide the grade, so none hides in a tooltip. -->
                              @if (statuses.length) {
                                <span class="answer-status">
                                  @for (status of statuses; track status.key) {
                                    @if (status.key === 'integrity') {
                                      <app-integrity-flags-badge
                                        [count]="answer.item.integrityFlags ?? 0"
                                      />
                                    } @else {
                                      <generic-badge
                                        [tone]="status.tone"
                                        [appearance]="status.appearance"
                                        size="sm"
                                      >
                                        {{ status.text }}
                                      </generic-badge>
                                    }
                                  }
                                </span>
                              }
                            </header>
                            <h3 class="visually-hidden">
                              {{ 'manualCorrection.focus.studentAnswer' | t }}
                            </h3>
                            @if (answer.item.answer | openAnswerText; as answerText) {
                              <p class="answer-text">{{ answerText }}</p>
                            } @else {
                              <p class="answer-empty">{{ 'manualCorrection.noAnswer' | t }}</p>
                            }
                          </div>
                        </generic-card>

                        <!-- HU96: the AI suggestion right under the answer, with what can be done with it. -->
                        @if (aiNoteOf(answer); as note) {
                          <p class="ai-note" data-ai-note>
                            <generic-icon name="bot" [size]="16" label="" />
                            <span>
                              @for (key of note; track key; let first = $first) {
                                @if (!first) {
                                  &ngsp;
                                }
                                {{ key | t }}
                              }
                            </span>
                          </p>
                          <!-- The wait for the suggestion reached its limit: a way to read it again. -->
                          @if (suggestionStalled(answer)) {
                            <div class="ai-note-actions">
                              <generic-button
                                variant="secondary"
                                size="sm"
                                data-suggestion-refresh
                                [disabled]="service.pending.isLoading()"
                                (click)="refreshSuggestion()"
                              >
                                {{ 'manualCorrection.suggestion.refresh' | t }}
                              </generic-button>
                            </div>
                          }
                        } @else if (hasAiBlock(answer)) {
                          @let view = viewOf(answer.item);
                          <generic-card class="ai-card" padding="md">
                            <section
                              class="ai-block"
                              [attr.aria-labelledby]="'ai-title-' + answer.item.correctionId"
                            >
                              <header class="ai-head">
                                <!-- Who suggested it: the AI, or the key terms (no AI involved). -->
                                <h3
                                  class="ai-title"
                                  data-ai-title
                                  [id]="'ai-title-' + answer.item.correctionId"
                                >
                                  <span class="ai-mark" aria-hidden="true">
                                    <generic-icon
                                      [name]="view.kind === 'terms' ? 'key' : 'bot'"
                                      [size]="16"
                                      label=""
                                    />
                                  </span>
                                  {{
                                    (view.kind === 'terms'
                                      ? 'manualCorrection.suggestion.queueTitleTerms'
                                      : 'manualCorrection.suggestion.queueTitle'
                                    ) | t
                                  }}
                                </h3>
                                @if (view.kind === 'rubric') {
                                  <generic-badge
                                    [tone]="view.met ? 'success' : 'danger'"
                                    appearance="soft"
                                    size="sm"
                                  >
                                    {{
                                      (view.met
                                        ? 'manualCorrection.suggestion.rubricMet'
                                        : 'manualCorrection.suggestion.rubricNotMet'
                                      ) | t
                                    }}
                                  </generic-badge>
                                }
                                <span class="ai-head-end">
                                  <span class="ai-private">
                                    <generic-icon name="eye" [size]="14" label="" />
                                    {{ 'manualCorrection.suggestion.privateShort' | t }}
                                  </span>
                                  @if (canRequestReanalysis(answer)) {
                                    <generic-button
                                      variant="secondary"
                                      size="sm"
                                      data-reanalysis-request
                                      [disabled]="busy()"
                                      (click)="startReanalysis(answer.item.correctionId)"
                                    >
                                      <generic-icon name="redo" [size]="14" label="" />
                                      {{ 'manualCorrection.reanalysis.requestShort' | t }}
                                    </generic-button>
                                  }
                                </span>
                              </header>
                              <ng-template #aiActions>
                                @if (!answer.graded) {
                                  @let points = acceptablePoints(answer.item);
                                  @if (points && canCorrect()) {
                                    <!-- While a new analysis runs, the suggestion on screen is the old one. -->
                                    <generic-button
                                      variant="primary"
                                      [disabled]="busy() || isReanalyzing(answer.item)"
                                      (click)="accept(answer.item)"
                                    >
                                      {{
                                        submitting() === answer.item.correctionId
                                          ? ('manualCorrection.saving' | t)
                                          : ('manualCorrection.feedback.acceptShort'
                                            | t: { points })
                                      }}
                                    </generic-button>
                                  }
                                  <!-- By key terms there is no grade to settle: it fills the grade field to save. -->
                                  @let termsPoints = termsPointsOf(answer.item);
                                  @if (termsPoints && canCorrect()) {
                                    <!-- ui-review: never next to "Aceptar N" above, shown only for an AI (rubric) suggestion -->
                                    <generic-button
                                      variant="primary"
                                      data-accept-terms
                                      [disabled]="busy()"
                                      (click)="
                                        useTermsPoints(answer.item.correctionId, termsPoints)
                                      "
                                    >
                                      {{ 'manualCorrection.feedback.acceptSuggestion' | t }}
                                    </generic-button>
                                  }
                                  @if (justificationOf(answer.item)) {
                                    <generic-button
                                      variant="secondary"
                                      (click)="useAsBase(answer.item)"
                                    >
                                      {{ 'manualCorrection.feedback.copyToFeedback' | t }}
                                    </generic-button>
                                  }
                                }
                              </ng-template>
                              <app-correction-suggestion
                                layout="panels"
                                [view]="view"
                                [max]="maxOf(answer.item)"
                                [suspect]="isSuspect(answer.item)"
                                [actions]="aiActions"
                              />
                              <!-- HU96: no date per answer (HU56); the bar has it. -->
                              @if (answer.item.handedToAi && !answer.graded) {
                                @if (answer.item.suggestionSettleable) {
                                  <generic-callout
                                    tone="info"
                                    density="compact"
                                    [live]="false"
                                    [title]="'manualCorrection.handoff.settleableTitle' | t"
                                  >
                                    <p>{{ 'manualCorrection.handoff.settleableBody' | t }}</p>
                                  </generic-callout>
                                } @else {
                                  <generic-callout
                                    tone="warning"
                                    density="compact"
                                    [live]="false"
                                    [title]="'manualCorrection.handoff.manualTitle' | t"
                                  >
                                    <p>{{ handoffBodyOf(answer.item) | t }}</p>
                                  </generic-callout>
                                }
                              }
                              @if (showsReanalysis(answer)) {
                                <app-correction-reanalysis
                                  [reanalysis]="reanalysisOf(answer.item)"
                                  [canAct]="canReanalyze(answer)"
                                  [showRequest]="false"
                                  [open]="reanalysisOpen() === answer.item.correctionId"
                                  [context]="reanalysisContexts()[answer.item.correctionId] ?? ''"
                                  [maxContextLength]="maxReanalysisContextLength"
                                  [error]="reanalysisErrors()[answer.item.correctionId] ?? ''"
                                  [sending]="reanalysisSending() === answer.item.correctionId"
                                  [busy]="busy()"
                                  [stalled]="reanalysisPollEnded()"
                                  (refreshed)="refreshReanalysis()"
                                  (openChange)="toggleReanalysis(answer.item.correctionId, $event)"
                                  (contextChange)="
                                    typeReanalysisContext(answer.item.correctionId, $event)
                                  "
                                  (submitted)="reanalyze(answer.item)"
                                />
                              }
                            </section>
                          </generic-card>
                        }
                        <!-- The key terms of the question (llm 4.109.0), also under the "no material" note. -->
                        @if (canCorrect() && !answer.graded) {
                          <app-key-terms-panel
                            [view]="viewOf(answer.item)"
                            [waitEnded]="suggestionWaitEnded()"
                            [open]="keyTerms.openFor() === answer.item.correctionId"
                            [loading]="keyTerms.loading()"
                            [terms]="keyTerms.editorTerms()"
                            [own]="keyTerms.own()"
                            [saving]="keyTerms.saving()"
                            [error]="keyTerms.error()"
                            [confirmation]="keyTerms.confirmationOf(answer.item.correctionId)"
                            [disabled]="busy()"
                            (opened)="keyTerms.open(answer.item.correctionId, viewOf(answer.item))"
                            (closed)="keyTerms.close()"
                            (saved)="keyTerms.save(answer.item.correctionId, $event)"
                          />
                        }
                      </div>

                      <!-- The grade card: the grade, the feedback and the save. -->
                      <div class="correction-editor" data-grading-panel appStickyFit>
                        <generic-card padding="md">
                          <div class="grade-card-body">
                            @if (answer.graded?.challengeGraded) {
                              <p class="graded-note">
                                {{ 'manualCorrection.row.challengeGraded' | t }}
                              </p>
                            }
                            <!-- A graded answer opens in the same form, with what was saved; changing it needs a reason (HU34). -->
                            <app-correction-grade-form
                              [submitLabel]="submitLabelOf(group, answer)"
                              [max]="maxOf(answer.item)"
                              [settled]="isSettled(answer.item) || !!answer.graded"
                              [grade]="gradeOf(answer)"
                              [gradeError]="errors()[answer.item.correctionId] ?? ''"
                              [feedback]="feedbackOf(answer)"
                              [maxFeedbackLength]="maxFeedbackLength"
                              [reason]="reasons()[answer.item.correctionId] ?? ''"
                              [reasonError]="reasonErrors()[answer.item.correctionId] ?? ''"
                              [saving]="submitting() === answer.item.correctionId"
                              [busy]="busy()"
                              [historyAvailable]="historyAvailable"
                              [canSettle]="canCorrect()"
                              (gradeChange)="type(answer.item.correctionId, $event)"
                              (feedbackChange)="typeFeedback(answer.item.correctionId, $event)"
                              (reasonChange)="typeReason(answer.item.correctionId, $event)"
                              (settle)="settle(answer.item)"
                              (historyRequested)="openHistory(answer.item)"
                            />
                          </div>
                        </generic-card>
                      </div>
                    </article>
                  }
                </section>
              }

              @if (group.pending.length === 0 && !selectedCorrectionId()) {
                <generic-empty-state
                  #doneNotice
                  tabindex="-1"
                  [title]="'manualCorrection.focus.doneTitle' | t"
                >
                  <!-- The next challenge with answers waiting, so the professor does not go back to the list. -->
                  <div action class="done-actions">
                    <a
                      genericButton
                      [variant]="nextGroup() ? 'secondary' : 'primary'"
                      [routerLink]="navigationOrigin()?.tree ?? back().commands"
                      [queryParams]="navigationOrigin() ? null : back().queryParams"
                    >
                      {{ navigationOrigin()?.label ?? (back().labelKey | t) }}
                    </a>
                    @if (nextGroup(); as next) {
                      <a
                        genericButton
                        variant="primary"
                        [routerLink]="[]"
                        [queryParams]="{ content: next.contentId }"
                      >
                        {{ 'manualCorrection.focus.nextChallenge' | t: { title: titleOf(next) } }}
                      </a>
                    }
                  </div>
                </generic-empty-state>
              }
            </div>
          </div>
        </section>
      }

      @if (baseTarget(); as target) {
        <generic-confirm-modal
          destructive
          [open]="true"
          [title]="'manualCorrection.feedback.replaceTitle' | t"
          [message]="'manualCorrection.feedback.replaceMessage' | t"
          [confirmLabel]="'manualCorrection.feedback.replaceConfirm' | t"
          [cancelLabel]="'manualCorrection.feedback.replaceCancel' | t"
          (confirmed)="replaceWithBase(target)"
          (cancelled)="baseTarget.set(null)"
        />
      }

      @if (leaveOpen()) {
        <generic-confirm-modal
          destructive
          [open]="leaveOpen()"
          [title]="'manualCorrection.leave.title' | t"
          [message]="'manualCorrection.leave.message' | t"
          [confirmLabel]="'manualCorrection.leave.confirm' | t"
          [cancelLabel]="'manualCorrection.leave.cancel' | t"
          (confirmed)="confirmLeave()"
          (cancelled)="cancelLeave()"
        />
      }

      <!-- HU96: accepting settles the AI grade, so it asks first. -->
      @if (acceptTarget(); as target) {
        <generic-confirm-modal
          [open]="true"
          [title]="'manualCorrection.feedback.acceptConfirmTitle' | t"
          [message]="
            'manualCorrection.feedback.acceptConfirmMessage'
              | t: { points: acceptablePoints(target) ?? '', scale: maxOf(target) }
          "
          [confirmLabel]="'manualCorrection.feedback.acceptConfirm' | t"
          [cancelLabel]="'manualCorrection.feedback.acceptCancel' | t"
          (confirmed)="confirmAccept(target)"
          (cancelled)="acceptTarget.set(null)"
        />
      }

      @if (selectedHistoryItem(); as selectedItem) {
        <generic-drawer
          [closeLabel]="'common.actions.close' | t"
          [open]="true"
          [title]="'manualCorrection.historyTitle' | t"
          [subtitle]="selectedItem.statement | statementText"
          size="lg"
          (closed)="closeHistory()"
        >
          @if (historyLoading()) {
            <generic-spinner size="sm" [label]="'manualCorrection.historyLoading' | t" />
          } @else if (historyError()) {
            <generic-callout tone="danger" [title]="'manualCorrection.historyErrorTitle' | t">
              <p>{{ 'manualCorrection.historyLoadError' | t }}</p>
            </generic-callout>
            <generic-button variant="secondary" (click)="openHistory(selectedItem)">
              {{ 'manualCorrection.retry' | t }}
            </generic-button>
          } @else if (historyEntries().length === 0) {
            <generic-empty-state
              [title]="'manualCorrection.historyEmptyTitle' | t"
              [description]="'manualCorrection.historyEmptyDescription' | t"
            />
          } @else {
            <ol class="history-list">
              @for (entry of historyEntries(); track $index) {
                <li class="history-entry">
                  <header class="history-entry-header">
                    <span class="history-entry-date">
                      {{ formatHistoryDate(entry.createdAt ?? entry.registeredAt) }}
                    </span>
                    @if (entry.previousScore === null) {
                      <generic-badge tone="primary" appearance="outline" size="sm">
                        {{ 'manualCorrection.firstCorrection' | t }}
                      </generic-badge>
                    }
                  </header>

                  <div class="history-entry-scores">
                    <span class="history-score-label">
                      {{ 'manualCorrection.historyScore' | t }}
                    </span>
                    @if (entry.previousScore !== null) {
                      <span class="history-score-prev">
                        {{ formatHistoryScore(entry.previousScore, selectedItem.gradeScale) }}
                      </span>
                      <span class="history-score-arrow" aria-hidden="true">→</span>
                    }
                    <span class="history-score-new">
                      {{ formatHistoryScore(entry.newScore, selectedItem.gradeScale) }}
                    </span>
                    <span class="history-score-scale">/ {{ maxOf(selectedItem) }}</span>
                  </div>

                  @if (entry.reason) {
                    <div class="history-entry-reason">
                      <strong>{{ 'manualCorrection.historyReason' | t }}</strong>
                      {{ entry.reason }}
                    </div>
                  }
                </li>
              }
            </ol>
          }

          <generic-button footer variant="ghost" (click)="closeHistory()">
            {{ 'manualCorrection.close' | t }}
          </generic-button>
        </generic-drawer>
      }
    </section>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .queue-loading {
        display: grid;
        gap: var(--space-3);
      }

      /* Grading one challenge: no fixed height and no inner scroll, the page scroll does it. */
      .correction-page {
        display: flex;
        flex-direction: column;
        gap: var(--page-gap);
        min-height: 0;
      }

      /* The empty state lays its actions inline with no spacing: keep the two links apart. */
      .done-actions {
        display: flex;
        flex-wrap: wrap;
        justify-content: flex-end;
        width: 100%;
        gap: var(--space-3);
      }

      .expired-notice:focus {
        outline: none;
      }

      .visually-hidden {
        position: absolute;
        width: 1px;
        height: 1px;
        overflow: hidden;
        clip-path: inset(50%);
        white-space: nowrap;
      }

      /*
       * The bar, the rail and the grade card stay in view under the shell header; the bar height is
       * measured (4.5rem until then), so the rail and the card start below it. Under 70rem nothing
       * sticks but the card.
       */
      .focus {
        --bar-top: var(--page-sticky-top, var(--shell-header-height));
        --bar-height: 7rem;
        --rail-top: calc(var(--bar-top) + var(--bar-height) + var(--space-4));

        display: grid;
        gap: var(--space-3);
        min-width: 0;
      }

      /* The sticky bar: a slim line with the way back and the deadline, then the question and the
         rubric. The answers are picked in the rail. */
      .focus-bar {
        position: sticky;
        top: var(--bar-top);
        z-index: var(--z-sticky);
        display: grid;
        gap: var(--space-2);
        padding-block: var(--space-2) var(--space-3);
        /* Not a card: page background so the sticky bar still hides what scrolls under it,
           and one divider below it. */
        background: var(--tpi-bg);
        border-block-end: 1px solid var(--tpi-border);
      }

      .bar-context {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-1) var(--space-3);
      }

      .bar-context .focus-back,
      .bar-refresh {
        flex: none;
      }

      .bar-refresh {
        margin-inline-start: auto;
      }

      /* A long title wraps instead of being cut, so it can be read at 320px or 200% zoom. */
      .bar-title {
        margin: 0;
        font-size: var(--fs-body);
        line-height: 1.2;
        color: var(--tpi-text-secondary);
        overflow-wrap: anywhere;
      }

      .bar-meta {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-1) var(--space-2);
        margin: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      /* Inline room so the question and the button do not touch the edges of the bar. */
      .bar-main {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-4);
        padding-inline: var(--space-4);
      }

      .bar-number {
        color: var(--tpi-text-secondary);
        font-variant-numeric: tabular-nums;
      }

      /* The question on one line, its statement cut with an ellipsis. */
      .bar-question {
        display: flex;
        flex: 1 1 18rem;
        align-items: center;
        gap: var(--space-3);
        min-width: 0;
      }

      .bar-question .statement-text {
        min-width: 0;
        margin: 0;
        font-size: var(--fs-h3);
        font-weight: 700;
        line-height: 1.3;
        white-space: normal;
      }

      .bar-question .statement-text.is-clamped {
        -webkit-line-clamp: 1;
        line-clamp: 1;
      }

      /* 20rem: the filter (Todas · Pendientes · Corregidas, with three-digit counts) fits the rail
         without a sideways scroll; 15rem cut it. */
      .focus-layout {
        display: grid;
        grid-template-columns: 20rem minmax(0, 1fr);
        align-items: start;
        gap: var(--space-4);
        min-width: 0;
      }

      /* The rail: every answer of the challenge with its state, in its own scroll. */
      .answer-rail {
        position: sticky;
        top: var(--rail-top);
        display: grid;
        gap: var(--space-2);
        max-height: calc(100dvh - var(--rail-top) - var(--space-4));
        /* Not a card: a column with a divider, like the bar above it. */
        padding-inline-end: var(--space-3);
        overflow-y: auto;
        border-inline-end: 1px solid var(--tpi-border);
      }

      /* The filter sits centred over the rail. */
      .rail-filter {
        justify-self: center;
      }

      .rail-count {
        margin: 0;
        font-size: var(--fs-small);
        font-variant-numeric: tabular-nums;
        color: var(--tpi-text-secondary);
      }

      .rail-list {
        display: grid;
        gap: var(--space-2);
        margin: 0;
        padding: 0;
        list-style: none;
      }

      /* Avatar, name and the grade or what it needs, in a bordered row; the current one is tinted. */
      .rail-row {
        display: grid;
        grid-template-columns: auto minmax(0, 1fr) auto;
        align-items: center;
        gap: var(--space-2);
        justify-content: stretch;
        width: 100%;
        min-height: 3rem;
        padding: var(--space-2) var(--space-3);
        border: 1px solid var(--tpi-border);
        border-radius: var(--radius-control);
        font-weight: 400;
        text-align: start;
      }

      .rail-row[aria-current='true'] {
        font-weight: 600;
        background: var(--tpi-surface-subtle);
        border-color: var(--tpi-primary);
      }

      .rail-name {
        overflow: hidden;
        text-align: start;
        text-overflow: ellipsis;
        white-space: nowrap;
      }

      .rail-pill {
        padding: 0.1rem var(--space-2);
        border-radius: 999px;
        font-size: var(--fs-small);
        font-weight: 600;
        font-variant-numeric: tabular-nums;
      }

      .rail-score {
        background: var(--tpi-surface-alt);
        color: var(--tpi-success);
      }

      .rail-review {
        background: var(--tpi-warning-soft);
        color: var(--tpi-warning);
      }

      /* Graded is a filled dot, pending an outline, to review a warm square. */
      .rail-dot {
        display: inline-block;
        flex: none;
        width: 0.6rem;
        height: 0.6rem;
        border: 2px solid var(--tpi-text-secondary);
        border-radius: 50%;
      }

      .rail-dot.is-done {
        background: var(--tpi-success);
        border-color: var(--tpi-success);
      }

      .rail-dot.is-review {
        background: var(--tpi-warning);
        border-color: var(--tpi-warning);
        border-radius: 2px;
      }

      .rail-empty {
        margin: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      .rail-legend {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-1) var(--space-3);
        margin: 0;
        padding: var(--space-2) 0 0;
        font-size: var(--fs-micro);
        color: var(--tpi-text-secondary);
        list-style: none;
        border-top: 1px solid var(--tpi-border);
      }

      .rail-legend li {
        display: inline-flex;
        align-items: center;
        gap: var(--space-1);
      }

      .focus-main {
        display: grid;
        align-content: start;
        gap: var(--space-4);
        min-width: 0;
      }

      .save-confirmation {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        color: var(--tpi-success);
        font-size: var(--fs-small);
        font-weight: 600;
      }

      .save-confirmation:empty {
        display: none;
      }

      /* The question once: its statement and worth, then the answers to grade below it. */
      .question {
        display: grid;
        gap: var(--space-4);
        min-width: 0;
        width: 100%;
      }

      /* One active answer: the evidence in the centre, the grading decision beside it. */
      .correction-workspace {
        display: grid;
        grid-template-columns: minmax(0, 1fr) minmax(20rem, 26rem);
        align-items: start;
        gap: var(--space-4);
        min-width: 0;
      }

      .correction-content {
        display: grid;
        align-content: start;
        gap: var(--space-4);
        min-width: 0;
      }

      .statement-text {
        max-width: 75ch;
        margin: 0;
        font-size: var(--fs-ui);
        line-height: 1.55;
        overflow-wrap: anywhere;
        white-space: pre-line;
      }

      .statement-text.is-clamped {
        display: -webkit-box;
        overflow: hidden;
        -webkit-box-orient: vertical;
        -webkit-line-clamp: 3;
        line-clamp: 3;
      }

      /* The whole statement and the rubric, opened from the bar. */
      .rubric-panel {
        display: block;
        min-width: 0;
      }

      .rubric-body {
        display: grid;
        gap: var(--space-2);
      }

      .panel-title {
        margin: 0;
        font-size: var(--fs-body);
      }

      .statement-full {
        margin: 0;
        overflow-wrap: anywhere;
        white-space: pre-line;
      }

      .instructions {
        margin: 0;
        color: var(--tpi-text-secondary);
      }

      .answer-box {
        display: block;
        min-width: 0;
      }

      .answer-card-body {
        display: grid;
        gap: var(--space-3);
        min-width: 0;
      }

      .answer-head {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-3);
      }

      .answer-identity {
        display: inline-flex;
        align-items: center;
        gap: var(--space-2);
        min-width: 0;
      }

      .student {
        font-weight: 600;
        overflow-wrap: anywhere;
      }

      .answer-status {
        display: inline-flex;
        flex-wrap: wrap;
        justify-content: flex-end;
        align-items: center;
        gap: var(--space-2);
        margin-inline-start: auto;
      }

      /* The answer is the hero: the largest text of the column, in its own darker box. */
      .answer-text {
        margin: 0;
        padding: var(--space-4) var(--space-5);
        border-radius: var(--radius-control);
        background: var(--tpi-surface-alt);
        font-size: var(--fs-lead);
        line-height: 1.7;
        overflow-wrap: anywhere;
        white-space: pre-wrap;
      }

      .answer-empty {
        margin: 0;
        font-style: italic;
        color: var(--tpi-text-secondary);
      }

      /* HU96: a suggestion with nothing to act on takes one quiet line, not a whole box. */
      .ai-note {
        display: flex;
        align-items: flex-start;
        gap: var(--space-2);
        margin: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      .ai-note generic-icon {
        flex: none;
      }

      /* The refresh of a suggestion that is taking long, aligned with the text of its note. */
      .ai-note-actions {
        margin-top: var(--space-2);
        padding-left: calc(16px + var(--space-2));
      }

      /* HU96: the AI suggestion: its header, the points with the actions, then why and by criterion. */
      .ai-card {
        display: block;
        min-width: 0;
      }

      .ai-block {
        display: grid;
        gap: var(--space-4);
        min-width: 0;
      }

      .ai-head {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-3);
      }

      .ai-title {
        display: flex;
        align-items: center;
        gap: var(--space-3);
        margin: 0;
        font-size: var(--fs-h3);
      }

      .ai-mark {
        display: inline-grid;
        place-items: center;
        width: 2rem;
        height: 2rem;
        border-radius: var(--radius-control);
        background: var(--tpi-surface-alt);
        color: var(--tpi-primary);
      }

      .ai-head-end {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-3);
        margin-inline-start: auto;
      }

      .ai-private {
        display: inline-flex;
        align-items: center;
        gap: var(--space-1);
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      /*
       * The grade stays in view while a long answer scrolls. No inner scroll: a card taller than the
       * screen scrolls with the page until its end (the save button) shows, and sticks there.
       */
      .correction-editor {
        position: sticky;
        top: min(var(--rail-top), calc(100dvh - var(--sticky-height, 0px) - var(--space-4)));
        min-width: 0;
        padding: var(--space-1);
      }

      .grade-card-body {
        display: grid;
        gap: var(--space-4);
        min-width: 0;
      }

      .graded-note {
        margin: 0;
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      @media (max-width: 70rem) {
        .focus {
          --rail-top: calc(var(--bar-top) + var(--space-4));
        }

        .focus-bar {
          position: static;
        }

        .focus-layout {
          grid-template-columns: minmax(0, 1fr);
        }

        /* The rail becomes a strip above the content: the same rows, scrolled sideways. */
        .answer-rail {
          position: static;
          max-height: none;
          padding-inline-end: 0;
          overflow-y: visible;
          border-inline-end: 0;
        }

        .rail-list {
          display: flex;
          padding-block-end: var(--space-1);
          overflow-x: auto;
        }

        .rail-list li {
          flex: none;
        }

        .rail-row {
          display: inline-grid;
          width: auto;
        }
      }

      @media (max-width: 52rem) {
        .correction-workspace {
          grid-template-columns: minmax(0, 1fr);
        }

        /* Stacked under the answer: fixing it would cover the text. */
        .correction-editor {
          position: static;
        }
      }

      .history-list {
        display: grid;
        gap: var(--space-3);
        margin: 0;
        padding: 0;
        list-style: none;
      }

      .history-entry {
        display: grid;
        gap: var(--space-2);
        padding: var(--space-3);
        background: var(--tpi-surface-subtle);
        border: 1px solid var(--tpi-border);
        border-radius: var(--radius-control);
      }

      .history-entry-header {
        display: flex;
        justify-content: space-between;
        align-items: center;
        gap: var(--space-2);
      }

      .history-entry-date {
        font-size: var(--fs-small);
        color: var(--tpi-text-secondary);
      }

      .history-entry-scores {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        font-size: var(--fs-ui);
      }

      .history-score-label {
        font-weight: 500;
      }

      .history-score-prev {
        text-decoration: line-through;
        color: var(--tpi-text-secondary);
      }

      .history-score-arrow {
        color: var(--tpi-text-secondary);
      }

      .history-score-new {
        font-weight: 600;
        color: var(--tpi-primary);
      }

      .history-score-scale {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }

      .history-entry-reason {
        padding: var(--space-2);
        font-size: var(--fs-small);
        color: var(--tpi-text);
        background: var(--tpi-surface);
        border-radius: var(--radius-control);
      }
    `,
  ],
  host: {
    '(window:beforeunload)': 'onBeforeUnload($event)',
    // Grading is a focused task: the course layout hides its header and tabs (the page has its own way back).
    'data-focus-task': '',
  },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManualCorrectionPageComponent {
  readonly navigationOrigin = inject(NavigationHistoryService).challengeOrigin;

  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private historyRequest: Subscription | null = null;
  private historyRequestId = 0;
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly cohortContext = inject(CohortContextFacade);
  protected readonly canCorrect = computed(
    () =>
      this.permissions.can('correctTheoreticalAnswers') &&
      (!this.cohortContext.cohort() || this.cohortContext.canWrite()),
  );

  protected readonly service = inject(ManualCorrectionService);

  /** HU96: the clock the deadlines read, moved every minute so they never go stale on screen. */
  protected readonly now = signal(Date.now());

  /** HU96: when the clock last read the queue again. */
  private lastRead = Date.now();

  constructor() {
    pollEvery(() => this.tick(), { intervalMs: CLOCK_TICK_MS });
    // A new AI analysis is registered and run later by a sweep: read the queue until it ends. The
    // drafts live in this page, by answer, so a read never loses what is being typed.
    // Past the limit the polling stops and the card says so, with a way to read it again.
    effect(onCleanup => {
      this.reanalysisPollRound();
      this.suggestionPollRound();
      this.reanalysisPollEnded.set(false);
      this.suggestionWaitEnded.set(false);
      if (!this.reanalysisRunning() && !this.suggestionRunning()) return;
      const startedAt = Date.now();
      const stop = pollEvery(
        () => {
          if (Date.now() - startedAt >= REANALYSIS_POLL_LIMIT_MS) {
            stop();
            // Each wait says it ended on its own: a suggestion that never comes must not make the
            // card of an analysis say it is taking long, nor the other way round.
            this.reanalysisPollEnded.set(this.reanalysisRunning());
            this.suggestionWaitEnded.set(this.suggestionRunning());
            return;
          }
          this.service.reload();
        },
        {
          intervalMs: REANALYSIS_POLL_MS,
          isBusy: () => this.service.pending.isLoading(),
          injector: this.injector,
        },
      );
      onCleanup(stop);
    });
    this.destroyRef.onDestroy(() => this.cancelLeave());
    // There is no list of challenges: without `?content=` the way in is the tracking screen or the gradebook.
    effect(() => {
      if (!this.content()) {
        void this.router.navigate(this.gradesCommands(), { replaceUrl: true });
      }
    });
    // Measure the clamped statement when it renders and whenever its width changes (a resize can
    // make it fit or overflow): the toggle only shows when there is more. ui-kit#363
    afterRenderEffect(onCleanup => {
      this.activeAnswer();
      this.statementOpen();
      const text = this.host.nativeElement.querySelector<HTMLElement>('.statement-text.is-clamped');
      const measure = (): void =>
        this.statementOverflows.set(!!text && text.scrollHeight > text.clientHeight + 1);
      measure();
      if (!text || typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(measure);
      observer.observe(text);
      onCleanup(() => observer.disconnect());
    });
    // The rail and the grade card stick below the bar: follow its real height when it wraps.
    afterRenderEffect(onCleanup => {
      this.selectedGroup();
      const bar = this.host.nativeElement.querySelector<HTMLElement>('.focus-bar');
      if (!bar || typeof ResizeObserver === 'undefined') return;
      const observer = new ResizeObserver(() => this.barHeight.set(bar.offsetHeight));
      observer.observe(bar);
      onCleanup(() => observer.disconnect());
    });
  }

  /** The measured height of the bar in px; null until measured, so the CSS estimate applies. */
  protected readonly barHeight = signal<number | null>(null);

  /** Whether the clamped statement hides lines: measured, since it depends on the width. */
  protected readonly statementOverflows = signal(false);

  /**
   * Whether the statement holds code or a text to read, which only show with the whole statement.
   * @param statement the statement as the backend stores it
   * @returns true when it has a block beyond its prose
   */
  protected hasStatementBlocks(statement: string): boolean {
    return parseStatementSegments(statement).some(segment => segment.kind !== 'text');
  }

  /** Whether the "Historial" action is shown: hidden until the back ships it (HU34). */
  protected readonly historyAvailable = inject(CORRECTION_HISTORY_AVAILABLE);

  /** The pending answers, as the service returns them. */
  protected readonly pending = this.service.pending;

  /** The pending answers to render, oldest first as the service orders them. */
  protected readonly items = computed(() => this.pending.value() ?? []);

  /** How many answers wait in all the professor's contents. */
  protected readonly total = computed(() =>
    (this.service.pendingByContent.value() ?? []).reduce((sum, count) => sum + count.pending, 0),
  );

  /** The badge text, with how many contents the answers are spread across. */
  protected readonly totalLabel = computed(() => {
    this.i18n.lang();
    const contents = (this.service.pendingByContent.value() ?? []).length;
    const answers =
      this.total() === 1
        ? this.i18n.t('manualCorrection.answersOne')
        : this.i18n.t('manualCorrection.answersMany', { count: this.total() });
    return contents > 1
      ? this.i18n.t('manualCorrection.inContents', { answers, contents })
      : answers;
  });

  /** HU123: the answers graded in this visit, kept to mark them done until a reload. */
  protected readonly graded = signal<GradedAnswer[]>([]);

  /**
   * HU123: the content being graded, from `?content=`: its answers one at a time. Without it the
   * page sends the professor to the gradebook.
   */
  readonly content = input<string | undefined>();

  /**
   * HU123: every answer in the order the queue first showed it. A graded answer
   * leaves the queue, so this keeps its number instead of moving it to the end.
   */
  private readonly order = linkedSignal<readonly PendingCorrection[], readonly string[]>({
    source: () => this.items(),
    computation: (items, previous) => {
      const seen = [...(previous?.value ?? [])];
      for (const item of items) {
        if (!seen.includes(item.correctionId)) {
          seen.push(item.correctionId);
        }
      }
      return seen;
    },
  });

  /**
   * HU123: the queue by content, each answer in its fixed place. The graded
   * answers come from the service with their score; one graded in this visit
   * also says whether it was the last of its submission, so it wins.
   */
  protected readonly groups = computed(() => {
    const thisVisit = new Set(this.graded().map(answer => answer.item.correctionId));
    const fromService: GradedAnswer[] = this.items()
      .filter(item => item.currentScore != null && !thisVisit.has(item.correctionId))
      .map(item => ({
        item,
        points: formatInScale(item.currentScore ?? 0, item.gradeScale, this.i18n.locale()),
        feedback: item.teacherFeedback ?? null,
        challengeGraded: false,
      }));
    return groupQueue(
      this.items(),
      this.service.pendingByContent.value() ?? [],
      [...fromService, ...this.graded()],
      this.order(),
    );
  });

  /** HU123: the group being graded, if `?content=` names one of the queue. */
  protected readonly selectedGroup = computed(
    () => this.groups().find(group => group.contentId === this.content()) ?? null,
  );

  /** The first other challenge that still has answers to grade, to go on with; null when none. */
  protected readonly nextGroup = computed(
    () =>
      this.groups().find(group => group.contentId !== this.content() && group.pending.length > 0) ??
      null,
  );

  /**
   * The answers of the group on screen, question by question: the statement, the instructions and
   * the rubric come once per question, and each answer below is graded with them. The queue already
   * keeps the answers of one question together, so the order of the group is kept.
   */
  protected readonly allQuestions = computed((): QuestionBlock[] => {
    const blocks: QuestionBlock[] = [];
    for (const answer of this.selectedGroup()?.answers ?? []) {
      const block = blocks.find(candidate => sameQuestion(candidate.first, answer.item));
      if (block) block.answers.push(answer);
      else
        blocks.push({
          statement: answer.item.statement,
          first: answer.item,
          answers: [answer],
        });
    }
    return blocks;
  });

  /**
   * The answer the professor picked from the strip; null follows the first one still to grade,
   * which is where a save moves on to. A new challenge starts again from null.
   */
  protected readonly selectedCorrectionId = linkedSignal<string | undefined, string | null>({
    source: () => this.content(),
    computation: () => null,
  });

  /** Keep one answer visible; a refreshed or saved answer must not leave stale controls behind. */
  protected readonly activeAnswer = computed(() => {
    const group = this.selectedGroup();
    if (!group) return null;
    const picked = this.selectedCorrectionId();
    const id = group.answers.some(answer => answer.item.correctionId === picked)
      ? picked
      : group.pending[0]?.correctionId;
    return group.answers.find(answer => answer.item.correctionId === id) ?? null;
  });

  /** The whole statement and the rubric, opened from the bar's "Rúbrica"; closed to start. */
  protected readonly rubricShown = signal(false);

  /** The short confirmation of the last save, read out politely; null when there is none. */
  protected readonly confirmation = signal<string | null>(null);

  /** The statement shows three lines until the professor asks for the whole of it. */
  protected readonly statementOpen = signal(false);

  /** The view of the rail: every answer (`all`) or only the ones still to grade (`pending`). */
  protected readonly railFilter = signal<RailFilter>('all');

  /**
   * Changes the view of the rail.
   * @param value the option picked: every answer, the pending ones or the graded ones
   */
  protected setRailFilter(value: string): void {
    this.railFilter.set(value === 'pending' || value === 'graded' ? value : 'all');
  }

  /** Free text that narrows the rail to the answers whose student name (or fallback label) matches. */
  protected readonly railQuery = signal('');

  protected readonly railFilterOptions = computed((): GenericSegmentedOption[] => {
    this.i18n.lang();
    const group = this.selectedGroup();
    const total = group?.answers.length ?? 0;
    const pending = group?.pending.length ?? 0;
    return [
      {
        value: 'all',
        label: this.i18n.t('manualCorrection.focus.filterAllCount', { count: total }),
      },
      {
        value: 'pending',
        label: this.i18n.t('manualCorrection.focus.filterPendingCount', { count: pending }),
      },
      {
        value: 'graded',
        label: this.i18n.t('manualCorrection.focus.filterGradedCount', {
          count: group?.gradedCount ?? 0,
        }),
      },
    ];
  });

  /**
   * The rows of the rail: every answer of the challenge in its fixed place, with who wrote it and its
   * state. With the pending view on, graded answers drop out, except the one on screen.
   */
  protected readonly railRows = computed((): RailRow[] => {
    this.i18n.lang();
    const group = this.selectedGroup();
    if (!group) return [];
    const currentId = this.activeAnswer()?.item.correctionId;
    const filter = this.railFilter();
    const query = foldText(this.railQuery().trim());
    return group.answers.flatMap((entry, index): RailRow[] => {
      const id = entry.item.correctionId;
      const current = id === currentId;
      if (filter === 'pending' && entry.graded && !current) return [];
      if (filter === 'graded' && !entry.graded && !current) return [];
      const position = index + 1;
      const name =
        this.studentOf(entry.item) ??
        this.i18n.t('manualCorrection.focus.rowFallback', { position });
      if (query && !foldText(name).includes(query)) return [];
      const state: RailState = entry.graded
        ? 'done'
        : this.isFlagged(entry.item)
          ? 'flagged'
          : 'pending';
      const label = entry.graded
        ? this.i18n.t('manualCorrection.focus.rowGradedLabel', {
            name,
            points: entry.graded.points,
            scale: this.maxOf(entry.item),
          })
        : this.i18n.t(
            state === 'flagged'
              ? 'manualCorrection.focus.rowReviewLabel'
              : 'manualCorrection.focus.rowPendingLabel',
            { name },
          );
      return [
        {
          id,
          position,
          name,
          graded: entry.graded,
          max: this.maxOf(entry.item),
          state,
          current,
          label,
        },
      ];
    });
  });

  /**
   * Shows another answer of the challenge in the workspace.
   * @param correctionId the answer to show, or null when there is none to move to
   */
  protected select(correctionId: string | null): void {
    if (!correctionId) return;
    this.confirmation.set(null);
    this.selectedCorrectionId.set(correctionId);
  }

  /**
   * The button text: a graded answer is edited, the last pending one finishes the challenge.
   * @param group the challenge on screen
   * @param answer the answer the form is for
   * @returns the translation key of the button
   */
  protected submitLabelOf(group: QueueGroup, answer: QueueAnswer): string {
    if (answer.graded) return 'manualCorrection.saveChange';
    return group.pending.length === 1
      ? 'manualCorrection.saveAndFinish'
      : 'manualCorrection.saveAndContinue';
  }

  /**
   * The grade the form shows: what is typed, or what was saved for a graded answer.
   * @param answer the answer on screen
   * @returns the text of the grade field
   */
  protected gradeOf(answer: QueueAnswer): string {
    const typed: string | undefined = this.typed()[answer.item.correctionId];
    return typed ?? answer.graded?.points ?? '';
  }

  /**
   * The feedback the form shows: what is typed, or what was saved for a graded answer.
   * @param answer the answer on screen
   * @returns the text of the feedback field
   */
  protected feedbackOf(answer: QueueAnswer): string {
    const typed: string | undefined = this.feedbacks()[answer.item.correctionId];
    return typed ?? answer.graded?.feedback ?? '';
  }

  /**
   * What was saved for an answer of the challenge on screen.
   * @param correctionId the answer
   * @returns its saved grade, or null while it is still to grade
   */
  private gradedOf(correctionId: string): GradedAnswer | null {
    return (
      this.selectedGroup()?.answers.find(answer => answer.item.correctionId === correctionId)
        ?.graded ?? null
    );
  }

  /** The active question retains its original rubric even when statements repeat. */
  protected readonly questions = computed((): QuestionBlock[] => {
    const active = this.activeAnswer();
    if (!active) return [];
    const question = this.allQuestions().find(block =>
      block.answers.some(answer => answer.item.correctionId === active.item.correctionId),
    );
    return question ? [{ ...question, answers: [active] }] : [];
  });

  /** Number of the question on screen in the challenge, 1-based; 0 when none is on screen. */
  protected readonly activeQuestionPosition = computed(() => {
    const active = this.activeAnswer();
    return (
      this.allQuestions().findIndex(block =>
        block.answers.some(answer => answer.item.correctionId === active?.item.correctionId),
      ) + 1
    );
  });

  /**
   * Whether the instructions say something the statement does not: an open question often repeats
   * its statement as its instructions, and saying it twice only pushes the answers down.
   * @param item the first answer of the question
   * @returns true when there are instructions and they differ from the statement
   */
  protected hasOwnInstructions(item: PendingCorrection): boolean {
    const instructions = item.instructions?.trim();
    return !!instructions && instructions !== item.statement.trim();
  }

  private readonly studentNamesService = inject(MiniProfileService);

  /** The names of the students of the answers on screen, in one batch read. */
  private readonly studentNames = rxResource({
    params: computed(
      () => {
        const ids = [
          ...new Set(
            (this.selectedGroup()?.answers ?? [])
              .map(answer => answer.item.studentId)
              .filter((id): id is string => !!id),
          ),
        ].sort();
        return ids.length ? ids : undefined;
      },
      { equal: sameIds },
    ),
    stream: ({ params }) => this.studentNamesService.names(params),
  });

  /**
   * Who wrote an answer. The queue names the student now; an answer without the field (or whose
   * account cannot be named) shows nothing, never an id.
   * @param item the answer
   * @returns the student's full name, or null
   */
  protected studentOf(item: PendingCorrection): string | null {
    return item.studentId ? (this.studentNames.value()?.get(item.studentId) ?? null) : null;
  }

  private readonly router = inject(Router);

  /**
   * The course the queue is opened in, read from its route.
   * @returns the cohort id of `/courses/<cohortId>/grades/corrections`, also under `/o/<slug>`, or ''
   */
  protected courseId(): string {
    return (
      /\/courses\/([^/]+)\/grades\/corrections$/.exec(this.router.url.split('?')[0])?.[1] ?? ''
    );
  }

  /**
   * The gradebook of the course, the way out when the challenge is not known; `/courses` without a course.
   * @returns the router commands of the destination
   */
  private gradesCommands(): string[] {
    const cohortId = this.courseId();
    return cohortId ? ['/courses', cohortId, 'grades'] : ['/courses'];
  }

  /**
   * Where the professor goes back to: the tracking screen of the challenge on screen, where grading
   * starts. Without the challenge or the course there is nothing to track, so it is the gradebook.
   */
  protected readonly back = computed((): BackTarget => {
    const cohortId = this.courseId();
    const challengeId = this.selectedGroup()?.challengeId;
    return cohortId && challengeId
      ? {
          commands: ['/challenges', challengeId, 'tracking'],
          queryParams: { cohortId },
          labelKey: 'manualCorrection.focus.backToTracking',
        }
      : { commands: this.gradesCommands(), labelKey: 'manualCorrection.focus.backToGrades' };
  });

  /**
   * Whether the answer has a "how to grade it" column beside it: the rubric (HU123).
   * The AI suggestion goes under both columns (HU96).
   * @param item the answer
   * @returns false when the question has no rubric
   */
  protected hasCriteria(item: PendingCorrection): boolean {
    return !!item.rubric;
  }

  /**
   * HU96: whether the answer has an AI card under the columns: a suggestion, a notice
   * about it, or the handoff of a pending answer.
   * @param answer the answer, graded in this visit or not
   * @returns false when there is nothing of the AI to show
   */
  protected hasAiBlock(answer: QueueAnswer): boolean {
    return (
      this.viewOf(answer.item).kind !== 'none' ||
      this.isSuspect(answer.item) ||
      (!!answer.item.handedToAi && !answer.graded) ||
      this.showsReanalysis(answer)
    );
  }

  /**
   * HU96: what the warning of a handed answer the system will not settle says, by
   * what the professor can do with its suggestion.
   * @param item the handed answer
   * @returns the text key: accept the AI grade, grade one suggested by terms, or grade it by hand
   */
  protected handoffBodyOf(item: PendingCorrection): string {
    if (this.acceptablePoints(item)) {
      return 'manualCorrection.handoff.confirmBody';
    }
    return this.viewOf(item).kind === 'terms'
      ? 'manualCorrection.handoff.termsBody'
      : 'manualCorrection.handoff.manualBody';
  }

  /**
   * The fixed place of an answer in its group (HU123).
   * @param group the group
   * @param answer the answer
   * @returns 0-based
   */
  protected indexOf(group: QueueGroup, answer: QueueAnswer): number {
    return this.indexOfId(group, answer.item.correctionId);
  }

  private indexOfId(group: QueueGroup, correctionId: string): number {
    return group.answers.findIndex(other => other.item.correctionId === correctionId);
  }

  /**
   * The name of a group: the challenge title from the engine, or its place in the queue (HU123).
   * @param group the group
   * @returns e.g. "Parcial 1" or "Desafío 2"
   */
  protected titleOf(group: QueueGroup): string {
    const title = group.challengeId
      ? this.service.challengesById().get(group.challengeId)?.title
      : null;
    return title ?? this.i18n.t('manualCorrection.group.untitled', { position: group.position });
  }

  /**
   * HU82 / HU96: the last moment to grade the closest answer of a group. Each
   * answer only says whether it is due soon (HU56), so the instant comes from the counts.
   * @param group the group
   * @returns the cutoff, how long is left and the local date, or null
   */
  protected dueOf(group: QueueGroup): GroupDeadline | null {
    return group.dueAt ? this.deadlineAt(group.dueAt) : null;
  }

  /**
   * HU96: moves the clock and, when a professor deadline was crossed since the last tick, reads
   * the queue again, so the handed answers show it without a reload. It reads again once the
   * service's sweep has surely marked them, since the mark is not instant.
   */
  private tick(): void {
    const previous = this.now();
    const current = Date.now();
    this.now.set(current);
    // A failed read makes `value()` throw: retry it on the same schedule instead of reading the groups.
    const failed = !!this.service.pending.error() || !!this.service.pendingByContent.error();
    const groups = failed ? [] : this.groups();
    const crossed = groups.some(group => {
      const instants: number[] = [];
      if (group.teacherDueAt) {
        const teacherDueAt = new Date(group.teacherDueAt).getTime();
        instants.push(teacherDueAt, teacherDueAt + HANDOFF_SWEEP_LAG_MS);
      }
      // The real cutoff: from then on the service takes those answers out of the queue.
      if (group.dueAt) {
        instants.push(new Date(group.dueAt).getTime());
      }
      return instants.some(at => previous < at && at <= current);
    });
    // The count brings only the closest deadlines of a content: a later submission of the same
    // content is caught by reading again now and then while anything is pending.
    const waiting = groups.some(
      group => (group.teacherDueAt !== null || group.dueAt !== null) && group.pending.length > 0,
    );
    const stale = (failed || waiting) && current - this.lastRead >= HANDOFF_REREAD_MS;
    if ((crossed || stale) && !this.service.pending.isLoading()) {
      this.lastRead = current;
      this.service.reload();
    }
  }

  private deadlineAt(dueAt: string): GroupDeadline {
    return {
      dueAt,
      timeLeft: formatTimeLeft(this.i18n, dueAt, new Date(this.now())),
      when: this.regionalFormat.dateTime(dueAt),
    };
  }

  /** HU82: the last grade arrived after the correction deadline. */
  protected readonly expired = signal(false);

  /** The deadline notice, focused when it shows up so it is not missed (HU82). */
  private readonly expiredNotice = viewChild<ElementRef<HTMLElement>>('expiredNotice');
  /** The heading of the answer on screen: the focus lands on it after settling the previous one. */
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly doneNotice = viewChild<unknown, ElementRef<HTMLElement>>('doneNotice', {
    read: ElementRef,
  });

  private readonly injector = inject(Injector);

  /** What the professor typed for each answer, in the content's scale. */
  protected readonly typed = signal<Record<string, string>>({});

  /** The error shown under each answer's grade. */
  protected readonly errors = signal<Record<string, string>>({});

  /** What the professor typed as reason for modifying each answer (HU34). */
  protected readonly reasons = signal<Record<string, string>>({});

  /** The error shown under each answer's reason (HU34). */
  protected readonly reasonErrors = signal<Record<string, string>>({});

  /** The answer whose grade is being sent, if any. */
  protected readonly submitting = signal<string | null>(null);

  /** The confirmation of the last settled grade. */
  protected readonly notice = signal<string | null>(null);

  /**
   * Why the last answer could not be graded when it left the queue meanwhile
   * (already graded, deleted or not this professor's): its card disappears on
   * reload, so the message is shown on the page.
   */

  /** The item currently selected to inspect its history, or null if modal is closed. */
  protected readonly selectedHistoryItem = signal<PendingCorrection | null>(null);

  /** History entries of the selected correction. */
  protected readonly historyEntries = signal<CorrectionHistoryEntry[]>([]);

  /** Loading state while fetching history. */
  protected readonly historyLoading = signal<boolean>(false);

  /** Error message when history fetch fails. */
  protected readonly historyError = signal<string | null>(null);

  /** HU123: what the professor wrote for the student of each answer. */
  protected readonly feedbacks = signal<Record<string, string>>({});

  /** Drafts stay in memory when returning to the queue; leaving this route needs a decision. */
  protected readonly dirty = computed(() =>
    [this.typed(), this.feedbacks(), this.reasons(), this.reanalysisContexts()].some(values =>
      Object.values(values).some(value => value.trim().length > 0),
    ),
  );
  protected readonly leaveOpen = signal(false);
  private pendingLeave: Promise<boolean> | null = null;
  private resolveLeave: ((allow: boolean) => void) | null = null;

  /** The answer whose new AI analysis is being asked for, if any. */
  protected readonly reanalysisSending = signal<string | null>(null);

  /** Some grade or request is on its way: nothing else is sent meanwhile. */
  protected readonly busy = computed(
    () => this.submitting() !== null || this.reanalysisSending() !== null,
  );

  /** The key terms of the answer being adjusted (llm 4.109.0); a save reads the queue again. */
  protected readonly keyTerms = new KeyTermsAdjustment(() => {
    // A new save starts the wait again, also after the limit of a previous one.
    this.suggestionPollRound.update(round => round + 1);
    this.service.reload();
  });

  /**
   * The answer whose context for the AI is open, if any: one at a time. Closed when a read of the
   * queue says that answer no longer takes a new analysis, so it never comes back by itself.
   */
  protected readonly reanalysisOpen = linkedSignal<readonly PendingCorrection[], string | null>({
    source: () => this.items(),
    computation: (items, previous) => {
      const open = previous?.value ?? null;
      return open !== null && reanalysisClosed(items, open) ? null : open;
    },
  });

  /**
   * What the professor wrote for the AI, by answer; kept while the queue is read again, and dropped
   * when the read says that answer no longer takes a new analysis.
   */
  protected readonly reanalysisContexts = linkedSignal<
    readonly PendingCorrection[],
    Readonly<Record<string, string>>
  >({
    source: () => this.items(),
    computation: (items, previous) =>
      Object.fromEntries(
        Object.entries(previous?.value ?? {}).filter(([id]) => !reanalysisClosed(items, id)),
      ),
  });

  /** Why the last request for a new analysis of each answer failed. */
  protected readonly reanalysisErrors = signal<Record<string, string>>({});

  /** The longest context for the AI the service keeps. */
  protected readonly maxReanalysisContextLength = MAX_REANALYSIS_CONTEXT_LENGTH;

  /**
   * The new analyses the service just registered, until the queue is read again: so the page
   * shows them running at once instead of after the read.
   */
  private readonly reanalysisOverrides = linkedSignal<
    readonly PendingCorrection[],
    Readonly<Record<string, Reanalysis>>
  >({
    source: () => this.items(),
    computation: () => ({}),
  });

  /**
   * The polling of a running analysis reached its limit: the card says it is taking long. The
   * backend keeps retrying it for a while (up to an hour), and grading by hand is still open.
   */
  protected readonly reanalysisPollEnded = signal(false);

  /** The wait for a suggestion on its way reached its limit: the key terms button opens again. */
  protected readonly suggestionWaitEnded = signal(false);

  /** Bumped when key terms are saved, to wait for the new suggestion from zero. */
  private readonly suggestionPollRound = signal(0);

  /** Bumped to start the polling again from zero. */
  private readonly reanalysisPollRound = signal(0);

  /** Reads the queue now and polls again while a new analysis is still running. */
  protected refreshReanalysis(): void {
    this.reanalysisPollEnded.set(false);
    this.reanalysisPollRound.update(round => round + 1);
    this.service.reload();
  }

  /** Whether some answer of the queue waits for a new analysis; a failed read stops the polling. */
  private readonly reanalysisRunning = computed(
    () =>
      !this.service.pending.error() &&
      this.items().some(item => this.reanalysisOf(item)?.status === 'REQUESTED'),
  );

  /**
   * Whether the suggestion of some answer is on its way, e.g. after the key terms were adjusted and
   * the pending answers are corrected again: the queue is read until it arrives.
   */
  private readonly suggestionRunning = computed(
    () =>
      !this.service.pending.error() &&
      this.items().some(item => this.viewOf(item).kind === 'requested'),
  );

  /**
   * The new AI analyses of an answer, the one just registered first.
   * @param item the answer
   * @returns the analyses, or null from a service that does not send them
   */
  protected reanalysisOf(item: PendingCorrection): Reanalysis | null {
    return this.reanalysisOverrides()[item.correctionId] ?? item.reanalysis ?? null;
  }

  /**
   * Whether a new analysis of the answer is running: its suggestion on screen is the old one.
   * @param item the answer
   * @returns true while it is `REQUESTED`
   */
  protected isReanalyzing(item: PendingCorrection): boolean {
    return this.reanalysisOf(item)?.status === 'REQUESTED';
  }

  /**
   * Whether the person may ask for a new analysis of the answer, when the service offers one: may
   * correct, and the answer still waits for its grade and was not handed to the AI.
   * @param answer the answer, graded in this visit or not
   * @returns false for a read-only person or an answer that no longer waits
   */
  protected canReanalyze(answer: QueueAnswer): boolean {
    return (
      this.canCorrect() &&
      !answer.graded &&
      !answer.item.handedToAi &&
      !isAlreadySettled(answer.item)
    );
  }

  /**
   * Whether the AI card has something about the new analyses to show: a state, the action or the
   * limit. Nothing from a service that does not send them.
   * @param answer the answer, graded in this visit or not
   * @returns true when the card shows the new-analysis block
   */
  protected showsReanalysis(answer: QueueAnswer): boolean {
    const reanalysis = this.reanalysisOf(answer.item);
    if (!reanalysis || answer.graded) return false;
    return (
      reanalysis.status !== null ||
      (this.canReanalyze(answer) &&
        (reanalysis.available || reanalysis.unavailableReason === 'LIMIT_REACHED'))
    );
  }

  /**
   * Opens or closes the context for the AI of an answer; opening closes any other one. Closing it
   * (Cancel) drops what was written: the professor gave up on that request.
   * @param correctionId the answer
   * @param open whether to open it
   */
  protected toggleReanalysis(correctionId: string, open: boolean): void {
    this.setReanalysisError(correctionId, null);
    this.reanalysisOpen.set(open ? correctionId : null);
    if (!open) {
      this.reanalysisContexts.update(({ [correctionId]: _dropped, ...rest }) => rest);
    }
  }

  /**
   * Keeps what the professor writes for the AI.
   * @param correctionId the answer
   * @param value the typed context
   */
  protected typeReanalysisContext(correctionId: string, value: string): void {
    this.reanalysisContexts.update(all => ({ ...all, [correctionId]: value }));
  }

  /**
   * Asks the AI for a new analysis of the answer's suggestion, with the context written, if any.
   * The service registers it and a sweep runs it; the queue is read until it ends.
   * @param item the answer
   */
  protected reanalyze(item: PendingCorrection): void {
    if (!this.canCorrect() || this.busy()) return;
    const id = item.correctionId;
    this.setReanalysisError(id, null);
    this.reanalysisSending.set(id);
    this.service.reanalyze(id, this.reanalysisContexts()[id]).subscribe({
      next: reanalysis => {
        this.reanalysisSending.set(null);
        if (reanalysis?.status) {
          this.reanalysisOverrides.update(all => ({ ...all, [id]: reanalysis }));
        }
        this.reanalysisContexts.update(({ [id]: _sent, ...rest }) => rest);
        this.reanalysisOpen.set(null);
        this.notice.set(this.i18n.t('manualCorrection.reanalysis.sent'));
        // The panel that held the focus is gone: put it on the state of the new analysis.
        afterNextRender(
          () =>
            this.host.nativeElement
              .querySelector<HTMLElement>(
                `[data-correction="${CSS.escape(id)}"] [data-reanalysis-status]`,
              )
              ?.focus(),
          { injector: this.injector },
        );
        this.service.reload();
      },
      error: (error: unknown) => {
        this.reanalysisSending.set(null);
        const status = httpStatusOf(error);
        // Refused or unconfirmed: read the queue again, so the action shows what is possible now.
        if (status !== null && [0, 403, 404, 409].includes(status)) this.service.reload();
        this.setReanalysisError(id, this.reanalysisFailure(error));
      },
    });
  }

  /**
   * Why a new analysis could not be asked for: the text of the service's code when there is one
   * (in progress, limit, not available, deadline), else one by status. Never the backend text.
   * @param error the failed response
   * @returns the message to show next to the action
   */
  private reanalysisFailure(error: unknown): string {
    const status = errorStatus(error);
    if (status === 400) {
      return this.i18n.t('manualCorrection.reanalysis.errors.tooLong', {
        max: MAX_REANALYSIS_CONTEXT_LENGTH,
      });
    }
    const byStatus: Readonly<Record<number, string>> = {
      403: 'manualCorrection.errors.forbidden',
      404: 'manualCorrection.errors.notAvailable',
      409: 'manualCorrection.reanalysis.errors.conflict',
    };
    return (
      errorCodeMessage(error, this.i18n) ??
      this.i18n.t(byStatus[status] ?? 'manualCorrection.reanalysis.errors.failed')
    );
  }

  private setReanalysisError(correctionId: string, message: string | null): void {
    this.reanalysisErrors.update(({ [correctionId]: _old, ...rest }) =>
      message ? { ...rest, [correctionId]: message } : rest,
    );
  }

  /** The shared guard waits for the decision instead of replaying browser history. */
  canLeave(): boolean | Promise<boolean> {
    if (this.busy()) return false;
    if (!this.dirty()) return true;
    if (this.pendingLeave) return this.pendingLeave;
    this.leaveOpen.set(true);
    this.pendingLeave = new Promise<boolean>(resolve => {
      this.resolveLeave = resolve;
    });
    return this.pendingLeave;
  }

  confirmLeave(): void {
    this.finishLeave(true);
  }

  cancelLeave(): void {
    this.finishLeave(false);
  }

  protected onBeforeUnload(event: BeforeUnloadEvent): void {
    if (this.dirty() || this.busy()) event.preventDefault();
  }

  private finishLeave(allow: boolean): void {
    const resolve = this.resolveLeave;
    this.resolveLeave = null;
    this.pendingLeave = null;
    this.leaveOpen.set(false);
    resolve?.(allow);
  }

  /** HU123: the answer whose written feedback "Usar como base" would replace, while it asks. */
  protected readonly baseTarget = signal<PendingCorrection | null>(null);

  /** HU121: the longest feedback the service keeps. */
  protected readonly maxFeedbackLength = MAX_FEEDBACK_LENGTH;

  /** HU123: what the professor sees of each answer's suggestion, by correctionId. */
  private readonly suggestionViews = computed(
    () =>
      new Map(
        this.items().map(item => [
          item.correctionId,
          suggestionView(item.suggestion, item.gradeScale, this.i18n.locale(), item.points),
        ]),
      ),
  );

  /**
   * What the professor sees of the answer's suggestion (HU123).
   * @param item the answer
   * @returns the case to show
   */
  protected viewOf(item: PendingCorrection): SuggestionView {
    return this.suggestionViews().get(item.correctionId) ?? { kind: 'none' };
  }

  /**
   * Whether the answer seems to carry instructions for a model (HU123).
   * @param item the answer
   * @returns true when Servicio de LLM / Inteligencia Artificial marked it
   */
  protected isSuspect(item: PendingCorrection): boolean {
    return isSuspectAnswer(item.suggestion);
  }

  /**
   * Whether the answer deserves a second look: it seems to carry instructions for a model, or it has
   * open integrity alerts.
   * @param item the answer
   * @returns true when the rail and the bar should mark it
   */
  protected isFlagged(item: PendingCorrection): boolean {
    return this.isSuspect(item) || (item.integrityFlags ?? 0) > 0;
  }

  /**
   * What the answer says about itself, most urgent first: a graded answer says only that.
   * @param answer the answer, graded in this visit or not
   * @returns the statuses; the header shows the first one and folds the rest into a +N badge
   */
  protected statusesOf(answer: QueueAnswer): AnswerStatus[] {
    const text = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(key, params);
    if (answer.graded) {
      return [
        {
          key: 'graded',
          tone: 'success',
          appearance: 'soft',
          text: text('manualCorrection.focus.gradedBadge'),
        },
      ];
    }
    const item = answer.item;
    const statuses: AnswerStatus[] = [];
    if (this.isSuspect(item)) {
      statuses.push({
        key: 'suspect',
        tone: 'gold',
        appearance: 'soft',
        text: text('manualCorrection.row.suspect'),
      });
    }
    // HU96: once handed to the AI, that says more than "due soon".
    if (item.handedToAi) {
      statuses.push({
        key: 'handoff',
        tone: 'gold',
        appearance: 'soft',
        text: text('manualCorrection.handoff.badge'),
      });
    } else if (item.dueSoon) {
      statuses.push({
        key: 'dueSoon',
        tone: 'gold',
        appearance: 'soft',
        text: text('manualCorrection.dueSoon'),
      });
    }
    const flags = item.integrityFlags ?? 0;
    if (flags > 0) {
      statuses.push({
        key: 'integrity',
        tone: 'gold',
        appearance: 'soft',
        text: text(flags === 1 ? 'integrity.flagCount.one' : 'integrity.flagCount.many', {
          count: flags,
        }),
      });
    }
    if (this.isSettled(item)) {
      statuses.push({
        key: 'previous',
        tone: 'neutral',
        appearance: 'outline',
        text: text('manualCorrection.previousScore', { score: this.previousScoreOf(item) }),
      });
    }
    return statuses;
  }

  /**
   * The points "Aceptar" would settle, on the content's scale (HU123). Only for
   * an answer without a grade: the service answers 409 to an accepted re-grade.
   * @param item the answer
   * @returns the suggested points, or null when there is nothing to accept
   */
  protected acceptablePoints(item: PendingCorrection): string | null {
    const view = this.viewOf(item);
    if (isAlreadySettled(item) || !canAcceptSuggestion(view)) {
      return null;
    }
    return view.kind === 'rubric' ? view.points : null;
  }

  /**
   * The points of a suggestion by key terms, which "Aceptar sugerencia" puts in the grade field. Only
   * for an answer without a grade; the professor still saves it.
   * @param item the answer
   * @returns the suggested points on the content's scale, or null when it is not by key terms
   */
  protected termsPointsOf(item: PendingCorrection): string | null {
    const view = this.viewOf(item);
    return !isAlreadySettled(item) && view.kind === 'terms' ? view.points : null;
  }

  /**
   * Fills the grade field with the points suggested by key terms and moves the focus to it, so the
   * professor checks them and saves.
   * @param correctionId the answer
   * @param points the suggested points, as the grade field takes them
   */
  protected useTermsPoints(correctionId: string, points: string): void {
    if (!this.canCorrect()) return;
    this.type(correctionId, points);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(
            `[data-correction="${CSS.escape(correctionId)}"] app-correction-grade-form input`,
          )
          ?.focus(),
      { injector: this.injector },
    );
  }

  /**
   * The AI justification "Usar como base" copies, only with a rubric suggestion (HU123).
   * @param item the answer
   * @returns the justification, or null
   */
  protected justificationOf(item: PendingCorrection): string | null {
    const view = this.viewOf(item);
    return view.kind === 'rubric' && view.justification ? view.justification : null;
  }

  /**
   * Whether the header of the AI card offers a new analysis: the service would take one and the
   * panel for it is not open yet.
   * @param answer the answer on screen
   */
  protected canRequestReanalysis(answer: QueueAnswer): boolean {
    return (
      this.canReanalyze(answer) &&
      this.reanalysisOf(answer.item)?.available === true &&
      this.reanalysisOpen() !== answer.item.correctionId
    );
  }

  /**
   * Opens the context for a new analysis from the header of the AI card, and puts the focus in it.
   * @param correctionId the answer
   */
  protected startReanalysis(correctionId: string): void {
    this.toggleReanalysis(correctionId, true);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(
            `[data-correction="${correctionId}"] .reanalysis-panel textarea`,
          )
          ?.focus(),
      { injector: this.injector },
    );
  }

  /**
   * Keeps what the professor writes for the student (HU123).
   * @param correctionId the answer
   * @param value the typed feedback
   */
  protected typeFeedback(correctionId: string, value: string): void {
    this.feedbacks.update(all => ({ ...all, [correctionId]: value }));
  }

  /**
   * Copies the AI justification into the feedback to edit it (HU123). If the
   * professor already wrote something, it asks first: that text would be lost.
   * @param item the answer
   */
  protected useAsBase(item: PendingCorrection): void {
    if ((this.feedbacks()[item.correctionId] ?? '').trim()) {
      this.baseTarget.set(item);
      return;
    }
    this.replaceWithBase(item);
  }

  /**
   * Writes the AI justification as the feedback, cut to what the service keeps (HU123).
   * @param item the answer
   */
  protected replaceWithBase(item: PendingCorrection): void {
    if (!this.canCorrect()) return;
    this.baseTarget.set(null);
    const justification = this.justificationOf(item);
    if (justification) {
      this.typeFeedback(item.correctionId, justification.slice(0, MAX_FEEDBACK_LENGTH));
    }
  }

  /** HU96: the answer whose AI grade is being confirmed, while the confirmation is open. */
  protected readonly acceptTarget = signal<PendingCorrection | null>(null);

  /**
   * HU96: asks before settling the AI grade, which the student then sees.
   * @param item the answer to grade
   */
  protected accept(item: PendingCorrection): void {
    if (!this.canCorrect()) return;
    this.acceptTarget.set(item);
  }

  /**
   * Settles the grade Servicio de LLM / Inteligencia Artificial suggests, with the feedback if any (HU123), once confirmed (HU96).
   * @param item the answer to grade
   */
  protected confirmAccept(item: PendingCorrection): void {
    if (!this.canCorrect()) return;
    this.acceptTarget.set(null);
    this.startSaving(item);
    this.service
      .acceptSuggestion(item.correctionId, this.feedbacks()[item.correctionId])
      .subscribe({
        next: res => this.saved(item, res),
        error: (error: unknown) => this.saveFailed(item, error),
      });
  }

  /**
   * HU96: the one-line note shown instead of the AI card when the suggestion leaves nothing to act on:
   * no suggestion to accept or read, no suspect answer and no handoff to warn about.
   * @param answer the answer, graded in this visit or not
   * Without a suggestion, it says why the AI could not grade it and what to do.
   * @param answer the answer, graded in this visit or not
   * @returns the text keys of the note in order, or null when the full card is needed
   */
  protected aiNoteOf(answer: QueueAnswer): readonly string[] | null {
    if (
      this.isSuspect(answer.item) ||
      (answer.item.handedToAi && !answer.graded) ||
      this.showsReanalysis(answer)
    ) {
      return null;
    }
    const view = this.viewOf(answer.item);
    if (view.kind === 'unavailable') {
      return aiUnavailableNoticeKeys(view);
    }
    if (this.suggestionStalled(answer)) {
      return ['manualCorrection.suggestion.requested', 'manualCorrection.suggestion.stalled'];
    }
    return view.kind === 'requested' || view.kind === 'noMaterial'
      ? [`manualCorrection.suggestion.${view.kind}`]
      : null;
  }

  /**
   * Whether the page stopped waiting for this answer's suggestion: it is still on its way, but past
   * the limit of the polling. The service keeps retrying the AI for a while.
   * @param answer the answer, graded in this visit or not
   * @returns true for an ungraded answer whose suggestion is still being prepared
   */
  protected suggestionStalled(answer: QueueAnswer): boolean {
    return (
      !answer.graded && this.suggestionWaitEnded() && this.viewOf(answer.item).kind === 'requested'
    );
  }

  /** Reads the queue now and waits again for the suggestions still on their way. */
  protected refreshSuggestion(): void {
    this.suggestionWaitEnded.set(false);
    this.suggestionPollRound.update(round => round + 1);
    this.service.reload();
  }

  /**
   * The answer's maximum grade in the content's scale.
   * @param item the answer
   * @returns the maximum, e.g. "2,50" for a 25-point question with scale 10
   */
  protected maxOf(item: PendingCorrection): string {
    return formatInScale(item.points, item.gradeScale, this.i18n.locale());
  }

  /**
   * Formats the currently settled score in the content's scale (HU34).
   * @param item the answer
   * @returns the formatted score, or empty string if not settled
   */
  protected previousScoreOf(item: PendingCorrection): string {
    return item.currentScore != null
      ? formatInScale(item.currentScore, item.gradeScale, this.i18n.locale())
      : '';
  }

  /** Checks whether an answer already has a settled score (HU34). */
  protected isSettled(item: PendingCorrection): boolean {
    return isAlreadySettled(item);
  }

  /**
   * Keeps what the professor types and clears that answer's error.
   * @param correctionId the answer
   * @param value the typed grade
   */
  protected type(correctionId: string, value: string): void {
    this.typed.update(all => ({ ...all, [correctionId]: value }));
    this.setError(correctionId, null);
  }

  /**
   * Keeps what the professor types for reason and clears that answer's reason error (HU34).
   * @param correctionId the answer
   * @param value the typed reason
   */
  protected typeReason(correctionId: string, value: string): void {
    this.reasons.update(all => ({ ...all, [correctionId]: value }));
    this.setReasonError(correctionId, null);
  }

  /**
   * Validates and sends the grade of one answer, converted to 0-100 (HU71).
   * If the grade was already settled, validates the mandatory reason (HU34).
   * @param item the answer to grade
   */
  protected settle(item: PendingCorrection): void {
    if (!this.canCorrect()) return;
    // A graded answer opens with what was saved: untouched fields are sent as they are.
    const graded = this.gradedOf(item.correctionId);
    const typed = this.typed()[item.correctionId] ?? graded?.points ?? '';
    const invalid = gradeError(this.i18n, typed, item);
    if (invalid) {
      this.setError(item.correctionId, invalid);
      return;
    }

    // Changing a saved grade is the HU34 re-settle: it needs the reason, also for one graded in this visit.
    const settled = isAlreadySettled(item) || !!graded;
    const reason = this.reasons()[item.correctionId] ?? '';
    const invalidReason = reasonError(this.i18n, reason, settled);
    if (invalidReason) {
      this.setReasonError(item.correctionId, invalidReason);
      return;
    }

    const points = toStoredCents(typedCents(typed), item.gradeScale) / 100;
    this.startSaving(item);
    this.service
      .settle(
        item.correctionId,
        points,
        settled ? reason.trim() : null,
        this.feedbacks()[item.correctionId] ?? graded?.feedback ?? undefined,
      )
      .subscribe({
        next: res => this.saved(item, res),
        error: (error: unknown) => this.saveFailed(item, error),
      });
  }

  /**
   * Marks the answer as being saved and clears the notices of the last grade.
   * @param item the answer being graded
   */
  private startSaving(item: PendingCorrection): void {
    this.submitting.set(item.correctionId);
    this.notice.set(null);
    this.confirmation.set(null);
    this.expired.set(false);
  }

  /**
   * Clears what was typed for a graded answer and confirms the grade.
   * @param item the graded answer
   * @param res the settled grade
   */
  private saved(item: PendingCorrection, res: SettledCorrection): void {
    this.submitting.set(null);
    const group = this.selectedGroup();
    const wasGraded = !!this.gradedOf(item.correctionId);
    const feedback =
      (
        this.feedbacks()[item.correctionId] ??
        this.gradedOf(item.correctionId)?.feedback ??
        ''
      ).trim() || null;
    this.typed.update(({ [item.correctionId]: _sent, ...rest }) => rest);
    this.reasons.update(({ [item.correctionId]: _sent, ...rest }) => rest);
    this.feedbacks.update(({ [item.correctionId]: _sent, ...rest }) => rest);
    this.graded.update(all => [
      ...all,
      {
        item,
        points: formatInScale(res.pointsObtained, item.gradeScale, this.i18n.locale()),
        feedback,
        challengeGraded: res.challengeGraded,
      },
    ]);
    const points = formatInScale(res.pointsObtained, item.gradeScale, this.i18n.locale());
    const max = this.maxOf(item);
    // A changed grade stays on screen; a new one moves on to the next answer still to grade, or to the end.
    const next = group && !wasGraded ? nextToGrade(group, item.correctionId) : null;
    const nextPosition = group && next ? this.indexOfId(group, next) + 1 : 0;
    this.selectedCorrectionId.set(wasGraded ? item.correctionId : next);
    this.confirmation.set(
      wasGraded
        ? this.i18n.t('manualCorrection.focus.savedChange', { points, max })
        : next && group
          ? this.i18n.t('manualCorrection.focus.savedNext', {
              points,
              max,
              position: nextPosition,
              total: group.answers.length,
            })
          : this.i18n.t('manualCorrection.focus.savedLast', { points, max }),
    );
    // The form that held the focus is replaced: put it back on the grade of the answer on screen.
    if (group && !next && !wasGraded) {
      afterNextRender(() => this.doneNotice()?.nativeElement.focus(), { injector: this.injector });
    } else {
      const target = wasGraded ? item.correctionId : next;
      afterNextRender(
        () =>
          this.host.nativeElement
            .querySelector<HTMLElement>(
              `[data-correction="${CSS.escape(target ?? '')}"] app-correction-grade-form input`,
            )
            ?.focus(),
        { injector: this.injector },
      );
    }
    this.notice.set(
      this.i18n.t(res.challengeGraded ? 'manualCorrection.lastOpen' : 'manualCorrection.moreOpen'),
    );
    this.service.reload();
  }

  /**
   * Shows why a grade or an accepted suggestion could not be saved.
   * @param item the answer being graded
   * @param error the failed response
   */
  private saveFailed(item: PendingCorrection, error: unknown): void {
    this.submitting.set(null);
    if (isCorrectionExpired(error)) {
      this.expired.set(true);
      this.service.reload();
      afterNextRender(() => this.expiredNotice()?.nativeElement.focus(), {
        injector: this.injector,
      });
      return;
    }
    // Reconcile refused or unconfirmed writes with the current queue; keep typed drafts.
    const status = httpStatusOf(error);
    if (status !== null && [0, 403, 404, 409].includes(status)) this.service.reload();
    const failure = correctionFailure(this.i18n, error);
    if (failure.reason) this.setReasonError(item.correctionId, failure.reason);
    this.setError(item.correctionId, failure.points ?? (failure.reason ? null : failure.message));
  }

  /**
   * Opens the audited history modal for an answer and fetches its log (HU34).
   * @param item the correction item
   */
  protected openHistory(item: PendingCorrection): void {
    const requestId = ++this.historyRequestId;
    this.historyRequest?.unsubscribe();
    this.selectedHistoryItem.set(item);
    this.historyEntries.set([]);
    this.historyLoading.set(true);
    this.historyError.set(null);

    this.historyRequest = this.service
      .history(item.correctionId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: entries => {
          if (
            requestId !== this.historyRequestId ||
            this.selectedHistoryItem()?.correctionId !== item.correctionId
          )
            return;
          this.historyLoading.set(false);
          this.historyEntries.set(entries);
        },
        error: () => {
          if (
            requestId !== this.historyRequestId ||
            this.selectedHistoryItem()?.correctionId !== item.correctionId
          )
            return;
          this.historyLoading.set(false);
          this.historyError.set(this.i18n.t('manualCorrection.historyLoadError'));
        },
      });
  }

  /** Closes the history modal (HU34). */
  protected closeHistory(): void {
    this.historyRequestId++;
    this.historyRequest?.unsubscribe();
    this.selectedHistoryItem.set(null);
    this.historyEntries.set([]);
    this.historyError.set(null);
  }

  /**
   * Formats a score in the content's scale (HU34).
   * @param score score on 100
   * @param scale grade scale
   */
  protected formatHistoryScore(score: number | null | undefined, scale: GradeScale): string {
    return score != null ? formatInScale(score, scale, this.i18n.locale()) : '';
  }

  /**
   * Formats a date string for the history view (HU34).
   * @param dateStr ISO date string
   */
  protected formatHistoryDate(dateStr: string | null | undefined): string {
    if (!dateStr) {
      return '';
    }
    const date = new Date(dateStr);
    if (isNaN(date.getTime())) {
      return dateStr;
    }
    return this.regionalFormat.dateTime(dateStr);
  }

  private setError(correctionId: string, message: string | null): void {
    this.errors.update(({ [correctionId]: _old, ...rest }) =>
      message ? { ...rest, [correctionId]: message } : rest,
    );
  }

  private setReasonError(correctionId: string, message: string | null): void {
    this.reasonErrors.update(({ [correctionId]: _old, ...rest }) =>
      message ? { ...rest, [correctionId]: message } : rest,
    );
  }
}
