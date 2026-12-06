import { Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationCancel, NavigationError, Router, RouterLink } from '@angular/router';
import { Observable, concat, filter, of, switchMap, toArray } from 'rxjs';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDisclosure,
  GenericIcon,
  type GenericIconName,
  GenericInput,
  GenericNavTabLink,
  GenericNavTabs,
  type GenericNavTabItem,
  GenericPageLoading,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  ApiError,
  ProblemFieldError,
  fieldErrorMessageKey,
} from '../../../../../core/models/problem-details.model';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../../core/layout/page/page.component';
import { MiniProfileService, sameIds } from '../../../../../core/services/mini-profile.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { AppealQueueService } from '../../data-access/appeal-queue.service';
import { PendingCorrectionBarComponent } from '../../../../courses/ui/pending-correction-bar/pending-correction-bar.component';
import { LeaveConfirmable } from '../../../../../core/guards/unsaved-changes.guard';
import { StatementViewComponent } from '../../ui/statement-view/statement-view.component';
import { CorrectionSuggestionComponent } from '../../ui/correction-suggestion/correction-suggestion.component';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { KeyTermsAdjustment } from '../../data-access/key-terms-adjustment';
import { SUGGESTION_POLL_LIMIT_MS, SUGGESTION_POLL_MS } from '../../data-access/suggestion-poll';
import { KeyTermsPanelComponent } from '../../ui/key-terms-panel/key-terms-panel.component';
import {
  type SuggestionView,
  canAcceptSuggestion,
  isSuspectAnswer,
  suggestionView,
} from '../../data-access/correction-suggestion.rules';
import { isAlreadySettled } from '../../data-access/correction-grading';
import { ManualCorrectionService } from '../../data-access/manual-correction.service';
import {
  KNOWN_RECTIFICATION_ORIGINS,
  TeacherAttemptReview,
  TeacherReviewQuestion,
  buildTeacherReview,
  attemptsOfStudent,
} from '../../data-access/teacher-attempt-review';
import { TeacherAttemptReviewService } from '../../data-access/teacher-attempt-review.service';
import { PreviewQuestion, previewTotalGrade } from '../../data-access/total-grade-preview';
import {
  GradeScale,
  formatCents,
  formatInScale,
  fullScoreCents,
  gradeScaleOf,
  toScaleCents,
  toStoredCents,
} from '../../data-access/grade-scale';
import { hasTooManyDecimals, typedCents } from '../../data-access/grade-input';

/** A field error the page shows next to the field it names (`points`, `grade` or `reason`). */
export interface FieldError {
  readonly field: string;
  readonly message: string;
}

/** Where the typed points of one question stand: the value on 100 when it is valid, or its error. */
interface QuestionEdits {
  /** The points on 100 by question (`itemVersionId`), only for the valid ones. */
  readonly edits: Readonly<Record<string, number>>;
  readonly errors: Readonly<Record<number, FieldError>>;
  /**
   * What the save sends, with the correction: the valid edits that change the points a question
   * has now, and the graded questions whose feedback for the student changed, with their points.
   */
  readonly changes: readonly {
    readonly itemVersionId: number;
    readonly correctionId: string;
    readonly points: number;
  }[];
}

/**
 * The total the professor typed: its value on 100 when valid (what the screen compares), the same
 * value in the scale of the questionnaire (what the back takes), and its error.
 */
interface TotalEdit {
  readonly value: number | null;
  readonly scaleValue: number | null;
  readonly error: string | null;
}

/**
 * The student's name the tracking page passed in the navigation state.
 * @param state the navigation state the browser keeps for the page
 * @returns the name, or null when the state does not carry one
 */
export const studentNameOf = (state: unknown): string | null => {
  const name = (state as { studentName?: unknown } | null)?.studentName;
  return typeof name === 'string' && name.trim() !== '' ? name : null;
};

/** The line the preview shows: from and to in the scale, and the difference. */
interface PreviewLine {
  /** Null on the first correction: there is no grade yet to compare with. */
  readonly from: number | null;
  readonly to: number;
  readonly delta: number;
}

/**
 * Half up to whole cents, the way the backend rounds (CI-69), as an integer.
 * @param value a value on 100 with up to two decimals
 * @returns its value in cents of 100
 */
const centsOn100 = (value: number): number => Math.round(value * 100);

/** Keys of the errors the page reads from the `errors[]` of a failed call, by field. */
const fieldErrorsOf = (error: unknown, i18n: I18nPort): Record<string, FieldError> => {
  // The interceptor turns a problem into an ApiError; a raw HttpErrorResponse carries the same body.
  const body: { readonly errors?: readonly ProblemFieldError[] } | null =
    error instanceof ApiError
      ? error.problem
      : error instanceof HttpErrorResponse && typeof error.error === 'object'
        ? (error.error as { errors?: ProblemFieldError[] } | null)
        : null;
  return Object.fromEntries(
    (body?.errors ?? []).map(entry => {
      // The text comes from the catalogue by code, never from the backend message (FORBIDDEN #12).
      const codeKey = fieldErrorMessageKey(entry.code);
      const params: Record<string, string | number> = {};
      for (const [name, value] of Object.entries(entry.params ?? {})) {
        if (typeof value === 'string' || typeof value === 'number') {
          params[name] = value;
        }
      }
      return [
        entry.field,
        {
          field: entry.field,
          message: i18n.t(i18n.has(codeKey) ? codeKey : 'teacherAttempt.errors.invalid', params),
        },
      ];
    }),
  );
};

/** The icon of each integrity alert the attempt can carry, to tell them apart at a glance. */
const FLAG_ICONS: Readonly<Record<string, GenericIconName>> = {
  ANSWER_AFTER_LEAVING: 'undo',
  LEFT_EXAM: 'logout',
  EXTERNAL_PASTE: 'copy',
  STATEMENT_COPIED: 'copy',
  INSERTION_BURST: 'edit',
  TYPING_TOO_FAST: 'clock',
};

/** #2428: what a question shows of the AI suggestion of its answer. */
interface QuestionSuggestion {
  readonly view: SuggestionView;
  /** The answer seems to carry instructions for a model. */
  readonly suspect: boolean;
  /** The points «Usar» types, in the scale of the questionnaire; null when there is none to use. */
  readonly points: string | null;
  /** The answer already has a grade, so its key terms can no longer change what it was given. */
  readonly settled: boolean;
}

/**
 * The professor's view of a delivered theoretical attempt (`attempts/:attemptId/teacher-review`):
 * the answers and the key, the points per question with editable grades, the integrity alerts,
 * the history of rectifications, and the total grade that can be set by hand (HU36, HU121, HU123).
 * The preview of the grade is only on screen; nothing reaches the backend until "Corregir".
 */
@Component({
  selector: 'app-teacher-attempt-detail-page',
  imports: [
    PageComponent,
    PendingCorrectionBarComponent,
    RouterLink,
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDisclosure,
    GenericIcon,
    GenericInput,
    GenericNavTabLink,
    GenericNavTabs,
    GenericPageLoading,
    GenericTextarea,
    CorrectionSuggestionComponent,
    KeyTermsPanelComponent,
    StatementViewComponent,
    TPipe,
  ],
  template: `
    <app-page
      focusTitle
      [title]="'teacherAttempt.title' | t"
      [backLink]="backHref()"
      [backLabel]="backLabel() | t"
    >
      <div class="teacher-page">
        <app-pending-correction-bar [attemptId]="attemptId()" />
        <generic-page-loading
          [title]="'teacherAttempt.loading' | t"
          [level]="2"
          [loading]="firstLoad()"
        />
        <!-- Outside the review branch: when an attempt fails to open, the other ones stay reachable. -->
        @if (attemptTabs().length > 1) {
          <!-- Each attempt is its own page, so the tabs are real links (they open in another tab too). -->
          <generic-nav-tabs
            [items]="attemptTabItems()"
            [activeId]="attemptId()"
            [navLabel]="'teacherAttempt.attemptsNav' | t"
          >
            <ng-template genericNavTabLink let-item let-active="active">
              <a
                class="tpi-tab"
                [routerLink]="['/challenges/theoretical/teacher/attempts', item.id]"
                [queryParams]="attemptQuery()"
                [state]="{ studentName: displayName() }"
                [attr.aria-current]="active ? 'page' : null"
              >
                {{ item.label }}
              </a>
            </ng-template>
          </generic-nav-tabs>
        }
        @if (firstLoad()) {
          <!-- The page loading above covers the first load; a reload keeps the review on screen (and the scroll). -->
        } @else if (review.error()) {
          <generic-callout tone="danger" [title]="'teacherAttempt.loadErrorTitle' | t">
            <p>{{ 'teacherAttempt.loadError' | t }}</p>
            <generic-button variant="ghost" (click)="review.reload()">
              {{ 'teacherAttempt.retry' | t }}
            </generic-button>
          </generic-callout>
        } @else if (current(); as data) {
          @switch (editNotice()) {
            @case ('readOnly') {
              <generic-callout
                tone="info"
                [live]="false"
                [title]="'teacherAttempt.readOnlyTitle' | t"
              >
                <p>{{ 'teacherAttempt.readOnly' | t }}</p>
              </generic-callout>
            }
            @case ('failed') {
              <generic-callout tone="danger" [title]="'teacherAttempt.permissionsErrorTitle' | t">
                <p>{{ 'teacherAttempt.permissionsError' | t }}</p>
                <generic-button variant="ghost" (click)="retryCohort()">
                  {{ 'teacherAttempt.retry' | t }}
                </generic-button>
              </generic-callout>
            }
          }
          <!-- Who and where it stands, in one card: what the professor is grading, at a glance. -->
          <generic-card padding="md">
            <section class="summary" aria-labelledby="teacher-summary">
              <div class="summary-top">
                <h2 id="teacher-summary" class="summary-title">
                  {{ 'teacherAttempt.summary' | t }}
                </h2>
                <div class="summary-badges">
                  @if (data.status; as status) {
                    <generic-badge
                      [tone]="status === 'UNDER_REVIEW' ? 'primary' : 'neutral'"
                      appearance="soft"
                      size="sm"
                    >
                      {{ 'teacherAttempt.status.' + status | t }}
                    </generic-badge>
                  }
                  @if (attemptNumber(); as number) {
                    <generic-badge tone="neutral" appearance="outline" size="sm">
                      {{ 'teacherAttempt.attemptN' | t: { number } }}
                    </generic-badge>
                  }
                </div>
              </div>
              <div class="student">
                <generic-avatar size="md" [name]="studentLabel()" />
                <div class="student-text">
                  <p class="student-name">{{ studentLabel() }}</p>
                  <p class="muted">
                    {{
                      (pendingQuestions() > 0
                        ? 'teacherAttempt.header.pending'
                        : 'teacherAttempt.header.graded'
                      ) | t
                    }}
                  </p>
                </div>
              </div>
              <dl class="summary-stats">
                <div class="grade">
                  <dt>{{ 'teacherAttempt.effectiveGrade' | t }}</dt>
                  <dd>
                    <strong>{{ scaleLabel(effectiveShown()) }}</strong>
                    <span class="scale">/ {{ scale() }}</span>
                  </dd>
                </div>
                <div>
                  <dt>{{ 'teacherAttempt.header.questions' | t }}</dt>
                  <dd>
                    <strong>{{ data.questions.length }}</strong>
                  </dd>
                </div>
                <div>
                  <dt>{{ 'teacherAttempt.header.toGrade' | t }}</dt>
                  <dd>
                    <strong>{{ pendingQuestions() }}</strong>
                  </dd>
                </div>
              </dl>
              @if (data.manuallyAdjusted) {
                <p>
                  <generic-badge tone="gold" appearance="soft">
                    {{ 'teacherAttempt.manuallyAdjusted' | t }}
                  </generic-badge>
                </p>
              }
            </section>
          </generic-card>

          <!--
            The signals the attempt left, closed until asked for: they are not a verdict, so they do
            not compete with the grading. The count says there are some without opening it.
          -->
          @if (data.integrityFlags.length) {
            <generic-card padding="none">
              <generic-disclosure
                class="indicators"
                density="compact"
                [title]="'teacherAttempt.indicators.title' | t"
                [count]="data.integrityFlags.length"
              >
                <p class="muted">{{ 'teacherAttempt.indicators.hint' | t }}</p>
                <ul class="flags" [attr.aria-label]="'teacherAttempt.indicators.title' | t">
                  @for (flag of data.integrityFlags; track $index) {
                    <li class="flag">
                      <generic-icon [name]="flagIcon(flag.code)" [size]="18" label="" />
                      <span class="flag-label">{{ flagLabel(flag.code) }}</span>
                      <generic-badge tone="gold" appearance="soft" size="sm">
                        {{ 'teacherAttempt.indicators.detected' | t }}
                      </generic-badge>
                    </li>
                  }
                </ul>
              </generic-disclosure>
            </generic-card>
          }

          <!-- O-2: an answer of this attempt waits for the professor in the appeals list. -->
          @if (appealedQuestions() > 0) {
            <generic-callout
              tone="warning"
              [live]="false"
              [title]="'teacherAttempt.appeals.title' | t"
            >
              <p>
                {{
                  (appealedQuestions() === 1
                    ? 'teacherAttempt.appeals.one'
                    : 'teacherAttempt.appeals.many'
                  ) | t: { count: appealedQuestions() }
                }}
              </p>
              @if (appealsLink(); as link) {
                <a [routerLink]="link">{{ 'teacherAttempt.appeals.link' | t }}</a>
              }
            </generic-callout>
          }

          @if (data.annulled) {
            <generic-callout tone="danger" [title]="'teacherAttempt.annulled.attemptTitle' | t">
              <p>{{ 'teacherAttempt.annulled.attempt' | t }}</p>
            </generic-callout>
          }

          @if (savedNotice()) {
            <generic-callout tone="success" [title]="'teacherAttempt.savedTitle' | t">
              <p>{{ 'teacherAttempt.saved' | t }}</p>
            </generic-callout>
          }

          @if (saveError(); as message) {
            <generic-callout tone="danger" [title]="'teacherAttempt.errors.title' | t">
              <p>{{ message }}</p>
            </generic-callout>
          }

          <section aria-labelledby="teacher-questions">
            <h2 id="teacher-questions" class="section-title">
              {{ 'teacherAttempt.questionsTitle' | t }}
            </h2>
            @if (!data.answersRevealed) {
              <p class="muted">{{ 'teacherAttempt.answerHidden' | t }}</p>
            }
            @if (canEdit() && acceptableSuggestions() > 1) {
              <div class="use-all">
                <generic-button
                  variant="secondary"
                  size="sm"
                  [disabled]="saving()"
                  (click)="useAllSuggestions()"
                >
                  {{ 'teacherAttempt.suggestion.useAll' | t: { count: acceptableSuggestions() } }}
                </generic-button>
                <p class="muted">{{ 'teacherAttempt.suggestion.useAllHint' | t }}</p>
              </div>
            }
            <ol class="questions" [attr.aria-label]="'teacherAttempt.questionsTitle' | t">
              @for (question of data.questions; track question.itemVersionId) {
                <li>
                  <generic-card padding="md">
                    <article
                      class="question-card"
                      [attr.aria-labelledby]="'tq-' + question.itemVersionId"
                    >
                      <header class="question-head">
                        <h3 class="question-title" [id]="'tq-' + question.itemVersionId">
                          {{ 'teacherAttempt.question' | t: { number: question.position } }}
                        </h3>
                        <app-statement-view class="statement" [statement]="question.statement" />
                        <div class="status">
                          @if (question.annulled) {
                            <generic-badge tone="danger" appearance="soft" size="sm">
                              {{ 'teacherAttempt.annulled.badge' | t }}
                            </generic-badge>
                          } @else {
                            <generic-badge tone="neutral" appearance="outline" size="sm">
                              {{ 'theoretical.attempt.review.outcome.' + question.outcome | t }}
                            </generic-badge>
                          }
                          <span class="points">
                            @if (question.pointsObtained !== null) {
                              {{
                                'teacherAttempt.points'
                                  | t
                                    : {
                                        obtained: scaleLabel(scaled(question.pointsObtained)),
                                        possible: scaleLabel(scaled(question.pointsPossible)),
                                      }
                              }}
                            } @else {
                              {{
                                'teacherAttempt.pointsPending'
                                  | t: { possible: scaleLabel(scaled(question.pointsPossible)) }
                              }}
                            }
                          </span>
                        </div>
                      </header>

                      @if (question.annulled) {
                        <p class="annulled-reason">
                          <strong>{{ 'teacherAttempt.annulled.reasonLabel' | t }}:</strong>
                          {{
                            question.annulmentReason ??
                              ('teacherAttempt.rectifications.noReason' | t)
                          }}
                        </p>
                      }

                      <div class="answer-box">
                        <h4 class="part-title">
                          <generic-icon name="user" [size]="16" label="" />
                          {{ 'teacherAttempt.studentAnswer' | t }}
                        </h4>
                        @if (question.answered) {
                          <ul class="lines">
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

                      @if (question.answerKey.length) {
                        <div class="key-box">
                          <h4 class="part-title">
                            <generic-icon name="book" [size]="16" label="" />
                            {{ 'teacherAttempt.answerKey' | t }}
                          </h4>
                          <ul class="lines">
                            @for (line of question.answerKey; track $index) {
                              <li>
                                @if (line.label !== null) {
                                  <span class="part-label">{{ line.label }}:</span>
                                }
                                {{ line.text }}
                              </li>
                            }
                          </ul>
                        </div>
                      }

                      <!-- #2428: the AI suggestion of the answer, the same the correction queue shows. -->
                      @if (suggestions().get(question.itemVersionId); as suggestion) {
                        <section
                          class="ai-suggestion"
                          [attr.aria-labelledby]="'tai-' + question.itemVersionId"
                        >
                          <h4 class="part-title ai-title" [id]="'tai-' + question.itemVersionId">
                            <generic-icon name="bot" [size]="16" label="" />
                            {{ 'manualCorrection.suggestion.title' | t }}
                          </h4>
                          <app-correction-suggestion
                            [view]="suggestion.view"
                            [max]="scaleLabel(scaled(question.pointsPossible))"
                            [suspect]="suggestion.suspect"
                          />
                          <!-- The key terms of the question, for every answer of it (llm 4.109.0). -->
                          @let correctionId = question.correctionId;
                          @if (correctionId && canEdit() && !suggestion.settled) {
                            <app-key-terms-panel
                              [view]="suggestion.view"
                              [waitEnded]="suggestionWaitEnded()"
                              [open]="keyTerms.openFor() === correctionId"
                              [loading]="keyTerms.loading()"
                              [terms]="keyTerms.editorTerms()"
                              [own]="keyTerms.own()"
                              [saving]="keyTerms.saving()"
                              [error]="keyTerms.error()"
                              [confirmation]="keyTerms.confirmationOf(correctionId)"
                              [disabled]="saving()"
                              (opened)="keyTerms.open(correctionId, suggestion.view)"
                              (closed)="keyTerms.close()"
                              (saved)="keyTerms.save(correctionId, $event)"
                            />
                          }
                        </section>
                      }

                      @if (question.correctionId && canEdit()) {
                        <!-- The points of this question; the attempt's grade is set at the end. -->
                        <section
                          class="question-grade"
                          [attr.aria-labelledby]="'tg-' + question.itemVersionId"
                        >
                          <h4 class="part-title" [id]="'tg-' + question.itemVersionId">
                            {{ 'teacherAttempt.questionGrade' | t }}
                          </h4>
                          <div class="points-row">
                            <generic-input
                              class="points-input"
                              inputmode="decimal"
                              [label]="
                                'teacherAttempt.pointsLabel'
                                  | t: { max: scaleLabel(scaled(question.pointsPossible)) }
                              "
                              [value]="pointsValue(question)"
                              (valueChange)="typePoints(question.itemVersionId, $event)"
                              [error]="pointsError(question)"
                            />
                            <span class="points-of">
                              / {{ scaleLabel(scaled(question.pointsPossible)) }}
                            </span>
                          </div>
                          @if (suggestions().get(question.itemVersionId)?.points; as points) {
                            <p class="muted suggestion-hint">
                              {{ 'teacherAttempt.suggestion.recommends' | t: { points } }}
                              @if (canEdit()) {
                                <generic-button
                                  variant="secondary"
                                  size="sm"
                                  [disabled]="saving()"
                                  (click)="useSuggestion(question.itemVersionId, points)"
                                >
                                  {{ 'teacherAttempt.suggestion.use' | t: { points } }}
                                </generic-button>
                              }
                            </p>
                          }
                          <generic-textarea
                            class="feedback-input"
                            [label]="'teacherAttempt.feedback' | t"
                            [hint]="'teacherAttempt.feedbackHint' | t"
                            [value]="feedbackValue(question)"
                            (valueChange)="typeFeedback(question.itemVersionId, $event)"
                            [maxLength]="reasonMaxLength"
                            [showCount]="true"
                            [rows]="3"
                          />
                          @if (justificationOf(question.itemVersionId)) {
                            <generic-button
                              class="use-justification"
                              variant="secondary"
                              size="sm"
                              [disabled]="saving()"
                              (click)="useAiJustification(question.itemVersionId)"
                            >
                              {{ 'teacherAttempt.useAiJustification' | t }}
                            </generic-button>
                          }
                          <p class="save-hint">
                            {{ 'teacherAttempt.saveHint' | t }}
                            <generic-button variant="ghost" size="sm" (click)="goToCorrect()">
                              {{ 'teacherAttempt.saveHintAction' | t }}
                            </generic-button>
                          </p>
                        </section>
                      } @else if (!question.correctionId) {
                        <p class="muted">{{ 'teacherAttempt.noCorrection' | t }}</p>
                      }
                      <!-- Who can edit reads and changes it in the field above. -->
                      @if (
                        !(question.correctionId && canEdit()) && question.teacherFeedback;
                        as feedback
                      ) {
                        <h4 class="part-title">{{ 'teacherAttempt.feedback' | t }}</h4>
                        <p class="feedback">{{ feedback }}</p>
                      }
                    </article>
                  </generic-card>
                </li>
              }
            </ol>
          </section>

          @if (canEdit() && (hasChanges() || previewLine())) {
            <section class="preview" aria-labelledby="teacher-preview">
              <generic-card padding="md">
                <h2 id="teacher-preview" class="section-title">
                  {{ 'teacherAttempt.preview.title' | t }}
                </h2>
                @if (hasChanges()) {
                  <p class="pending" role="status">{{ 'teacherAttempt.preview.pending' | t }}</p>
                  <p class="apply-hint">{{ 'teacherAttempt.preview.applyHint' | t }}</p>
                }
                @if (previewLine(); as line) {
                  <p class="preview-line" aria-live="polite">
                    @if (line.from === null) {
                      {{ 'teacherAttempt.preview.firstGrade' | t: { to: scaleLabel(line.to) } }}
                    } @else {
                      {{
                        'teacherAttempt.preview.change'
                          | t
                            : {
                                from: scaleLabel(line.from),
                                to: scaleLabel(line.to),
                                delta: signed(line.delta),
                              }
                      }}
                    }
                  </p>
                  @if (current()?.manuallyAdjusted && hasQuestionEdits()) {
                    <generic-callout
                      tone="warning"
                      [title]="'teacherAttempt.preview.manualTitle' | t"
                    >
                      <p>{{ 'teacherAttempt.preview.manualNote' | t }}</p>
                    </generic-callout>
                  }
                } @else {
                  <p class="muted">{{ 'teacherAttempt.preview.noChanges' | t }}</p>
                }
              </generic-card>
            </section>
          }

          <!-- Without the edit there is only the history: a first correction has none to show yet. -->
          @if (canEdit() || showsRectifications()) {
            <section class="rectify" aria-labelledby="teacher-rectify">
              <h2 id="teacher-rectify" class="section-title">
                {{ editTitleKey() | t }}
              </h2>
              <generic-card padding="md">
                @if (canEdit()) {
                  <!-- The attempt's grade, apart from each question's points: what the student gets. -->
                  <p class="attempt-total">
                    <span class="muted">{{ 'teacherAttempt.attemptTotal' | t }}</span>
                    <span class="attempt-total-value">
                      <strong>{{ scaleLabel(previewLine()?.to ?? effectiveShown()) }}</strong>
                      <span class="scale">/ {{ scale() }}</span>
                    </span>
                  </p>
                  <div class="total-row">
                    <generic-input
                      class="total-input"
                      inputmode="decimal"
                      [label]="'teacherAttempt.totalLabel' | t: { max: scale() }"
                      [value]="totalDisplay()"
                      (valueChange)="typeTotal($event)"
                      [error]="totalFieldError()"
                    />
                  </div>
                  <generic-textarea
                    [label]="'teacherAttempt.reasonLabel' | t"
                    [hint]="
                      (firstCorrection()
                        ? 'teacherAttempt.firstCorrection.reasonHint'
                        : 'teacherAttempt.reasonHint'
                      ) | t
                    "
                    [value]="reason()"
                    (valueChange)="reason.set($event)"
                    [maxLength]="reasonMaxLength"
                    [showCount]="true"
                    [rows]="3"
                    [error]="reasonFieldError()"
                  />
                  <div class="actions" #correctActions>
                    <generic-button
                      variant="ghost"
                      [disabled]="!isDirty() || saving()"
                      (click)="discard()"
                    >
                      {{ 'teacherAttempt.actions.discard' | t }}
                    </generic-button>
                    <generic-button variant="primary" [disabled]="!canSave()" (click)="correct()">
                      {{
                        (saving()
                          ? 'teacherAttempt.actions.saving'
                          : 'teacherAttempt.actions.correct'
                        ) | t
                      }}
                    </generic-button>
                  </div>
                }
                <!-- Secondary: closed until asked for, and the same for who can edit and who can only read.
                   A first correction has no grade to rectify yet: the history shows once it has one. -->
                @if (showsRectifications()) {
                  <generic-disclosure
                    flush
                    [title]="'teacherAttempt.rectifications.title' | t"
                    [count]="rectificationList().length"
                    [(open)]="historyOpen"
                  >
                    @if (rectificationList().length === 0) {
                      <p class="muted">{{ 'teacherAttempt.rectifications.empty' | t }}</p>
                    } @else {
                      <ol
                        class="history"
                        [attr.aria-label]="'teacherAttempt.rectifications.title' | t"
                      >
                        @for (entry of rectificationList(); track entry.auditId) {
                          <li>
                            <generic-card padding="sm">
                              <p>
                                <strong>
                                  {{
                                    'teacherAttempt.rectifications.change'
                                      | t
                                        : {
                                            previous:
                                              entry.previousGrade === null
                                                ? '—'
                                                : scaleLabel(scaled(entry.previousGrade)),
                                            next: scaleLabel(scaled(entry.newGrade)),
                                          }
                                  }}
                                </strong>
                              </p>
                              <p class="muted">
                                {{
                                  'teacherAttempt.rectifications.origin.' + originKey(entry.origin)
                                    | t
                                }}
                                ·
                                {{ entry.reason ?? ('teacherAttempt.rectifications.noReason' | t) }}
                              </p>
                              <p class="muted">
                                {{ 'teacherAttempt.rectifications.author' | t }}:
                                {{ actorLabel(entry) }}
                                @if (entry.rectifiedAt; as date) {
                                  ·
                                  <time [attr.datetime]="date">{{ formatDate(date) }}</time>
                                }
                              </p>
                            </generic-card>
                          </li>
                        }
                      </ol>
                    }
                  </generic-disclosure>
                }
              </generic-card>
            </section>
          }
        }
      </div>
    </app-page>

    @if (leavingUrl() !== null) {
      <generic-confirm-modal
        destructive
        [open]="true"
        [title]="'teacherAttempt.leave.title' | t"
        [message]="'teacherAttempt.leave.message' | t"
        [confirmLabel]="'teacherAttempt.leave.confirm' | t"
        [cancelLabel]="'teacherAttempt.leave.cancel' | t"
        (confirmed)="confirmLeave()"
        (cancelled)="cancelLeave()"
      />
    }

    @if (annulmentConfirmOpen()) {
      <generic-confirm-modal
        [open]="true"
        [title]="'teacherAttempt.annulled.rectifyTitle' | t"
        [message]="'teacherAttempt.annulled.rectifyMessage' | t"
        [confirmLabel]="'teacherAttempt.annulled.rectifyConfirm' | t"
        [cancelLabel]="'teacherAttempt.annulled.rectifyCancel' | t"
        (confirmed)="confirmAnnulmentCorrect()"
        (cancelled)="cancelAnnulmentCorrect()"
      />
    }
  `,
  styles: [
    `
      :host {
        /* A long review: the title scrolls away with the page instead of keeping a fifth of the window. */
        --page-head-position: static;

        display: block;
      }

      .teacher-page {
        display: grid;
        gap: var(--space-4);
      }

      .visually-hidden {
        position: absolute;
        width: 1px;
        height: 1px;
        overflow: hidden;
        clip-path: inset(50%);
        white-space: nowrap;
      }

      .preview p {
        margin: 0 0 var(--space-2);
      }

      /* 1. The header: what is being graded, its state and its numbers in one card. */
      .summary {
        display: grid;
        gap: var(--space-4);
      }

      .summary p {
        margin: 0;
      }

      .summary-top,
      .student {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-3);
      }

      .summary-top {
        justify-content: space-between;
        padding-bottom: var(--space-3);
        border-bottom: 1px solid var(--tpi-border);
      }

      .summary-title {
        margin: 0;
        font-size: var(--fs-h3);
      }

      .summary-badges {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
      }

      .student-text {
        display: grid;
        gap: var(--space-1);
        min-width: 0;
      }

      .student-name {
        font-size: var(--fs-lead);
        font-weight: 600;
        overflow-wrap: anywhere;
      }

      .summary-stats {
        display: grid;
        grid-template-columns: repeat(auto-fit, minmax(9rem, 1fr));
        gap: var(--space-3);
        margin: 0;
      }

      .summary-stats dt {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }

      .summary-stats dd {
        display: flex;
        align-items: baseline;
        gap: var(--space-1);
        margin: var(--space-1) 0 0;
        font-size: var(--fs-h3);
        font-variant-numeric: tabular-nums;
      }

      .scale,
      .muted {
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }

      /* 2. The activity signals: one row each, its icon, its name and that it was detected. */
      .indicators .muted {
        margin: 0 0 var(--space-3);
      }

      .flags {
        display: grid;
        margin: 0;
        padding: 0;
        list-style: none;
      }

      .flag {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        padding: var(--space-2) 0;
        border-top: 1px solid var(--tpi-border);
      }

      .flag-label {
        flex: 1;
        min-width: 0;
      }

      .section-title {
        margin: 0 0 var(--space-2);
        font-size: var(--fs-h3);
      }

      .questions,
      .history,
      .lines {
        display: grid;
        gap: var(--space-3);
        margin: 0;
        padding: 0;
        list-style: none;
      }

      .lines {
        padding-left: var(--space-4);
        list-style: disc;
      }

      .question-card {
        container-type: inline-size;
      }

      /* Title and statement share the wide column; the outcome and the points sit top right. */
      .question-head {
        display: grid;
        grid-template-columns: minmax(0, 1fr) auto;
        grid-template-areas:
          'title status'
          'statement status';
        gap: var(--space-2) var(--space-3);
        align-items: start;
      }

      .question-title {
        grid-area: title;
        margin: 0;
        font-size: var(--fs-body);
      }

      /* 3. The statement is the card's title: what the answer is about. */
      .statement {
        grid-area: statement;
        min-width: 0;
        font-size: var(--fs-lead);
        font-weight: 600;
      }

      .status {
        grid-area: status;
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-self: end;
        gap: var(--space-3);
      }

      /* Narrow cards: the outcome and the points drop under the statement. */
      @container (max-width: 36rem) {
        .question-head {
          grid-template-columns: minmax(0, 1fr);
          grid-template-areas:
            'title'
            'statement'
            'status';
        }

        .status {
          justify-self: start;
        }
      }

      /*
        The answer and the key read as text under their titles; the AI evaluation and the points
        follow, each apart by a rule, so the three parts keep their order of importance.
      */
      .answer-box,
      .key-box {
        margin-top: var(--space-4);
      }

      .answer-box .lines,
      .key-box .lines {
        padding-left: var(--space-6);
      }

      .part-title {
        display: flex;
        align-items: center;
        gap: var(--space-2);
        margin: 0 0 var(--space-2);
        font-size: var(--fs-body);
      }

      .part-label {
        font-weight: 600;
      }

      .points {
        font-variant-numeric: tabular-nums;
      }

      .feedback {
        margin: 0;
        white-space: pre-wrap;
      }

      .points-input,
      .total-input {
        display: block;
        max-width: 16rem;
      }

      /* The total grade and its actions in one row; the history is a disclosure below. */
      .total-row {
        display: flex;
        flex-wrap: wrap;
        align-items: flex-start;
        justify-content: space-between;
        gap: var(--space-3);
      }

      .pending {
        color: var(--tpi-text);
        font-weight: 600;
      }

      .apply-hint,
      .save-hint {
        margin: 0;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }

      .save-hint {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
      }

      /* #2428: the AI evaluation under the answer and the key, apart by a rule. */
      .ai-suggestion,
      .question-grade {
        display: grid;
        gap: var(--space-2);
        margin-top: var(--space-4);
        padding-top: var(--space-4);
        border-top: 1px solid var(--tpi-border);
      }

      /* 5. The points of this question: the field, its maximum and what the AI recommends. */
      .points-row {
        display: flex;
        align-items: flex-end;
        gap: var(--space-2);
      }

      .points-of {
        padding-bottom: var(--space-2);
        color: var(--tpi-text-secondary);
        font-variant-numeric: tabular-nums;
      }

      .suggestion-hint {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
        margin: 0;
      }

      /* The attempt's grade, apart from the points of each question. */
      .attempt-total {
        display: grid;
        gap: var(--space-1);
        margin: 0 0 var(--space-3);
        font-size: var(--fs-h2);
        font-variant-numeric: tabular-nums;
      }

      .attempt-total .muted {
        font-size: var(--fs-small);
      }

      .attempt-total-value {
        display: flex;
        align-items: baseline;
        gap: var(--space-1);
      }

      .use-all {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2);
        margin-bottom: var(--space-3);
      }

      .use-all .muted {
        margin: 0;
      }

      .annulled-reason {
        margin: 0;
        font-size: var(--fs-small);
      }

      .use-justification {
        display: inline-block;
        margin-top: var(--space-2);
      }

      .actions {
        display: flex;
        flex-wrap: wrap;
        justify-content: flex-end;
        gap: var(--space-3);
        margin-top: var(--space-3);
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TeacherAttemptDetailPageComponent implements LeaveConfirmable {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly reviews = inject(TeacherAttemptReviewService);
  private readonly manualCorrection = inject(ManualCorrectionService);
  private readonly studentNames = inject(MiniProfileService);
  private readonly cohortContext = inject(CohortContextFacade);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly appealQueue = inject(AppealQueueService);

  /** The attempt of the route (`attempts/:attemptId/teacher-review`). */
  readonly attemptId = input.required<string>();

  /** The cohort the tracking was opened for, so the page can go back to its course. */
  readonly cohortId = input<string>();

  /**
   * #2428: the answers of the course with their AI suggestion, from the same queue the correction
   * page reads (graded answers included). Only with the course in the link, as the tracking opens
   * it; a failed read only leaves the suggestions out.
   */
  private readonly courseQueue = this.manualCorrection.courseQueue(() => this.cohortId());

  /** The key terms of the question being adjusted (llm 4.109.0); a save reads that queue again. */
  protected readonly keyTerms = new KeyTermsAdjustment(() => {
    // A new save starts the wait again, also after the limit of a previous one.
    this.suggestionPollRound.update(round => round + 1);
    this.courseQueue.reload();
  });

  private readonly injector = inject(Injector);

  /**
   * Whether the suggestion of some question is on its way, e.g. after the key terms were adjusted
   * and the pending answers are corrected again: the queue is read until it arrives.
   */
  private readonly suggestionRunning = computed(() =>
    [...this.suggestions().values()].some(each => each.view.kind === 'requested'),
  );

  /** The wait for a suggestion on its way reached its limit: the key terms button opens again. */
  protected readonly suggestionWaitEnded = signal(false);

  /** Bumped when key terms are saved, to wait for the new suggestion from zero. */
  private readonly suggestionPollRound = signal(0);

  /** The challenge and the student the tracking page came from, to offer the student's other attempts. */
  readonly challengeId = input<string>();
  readonly studentId = input<string>();

  /**
   * O-2: the pending appeals of the challenge, to tell which answers of this attempt wait in the
   * appeals list. A failed read only leaves the notice out.
   */
  private readonly pendingAppeals = this.appealQueue.pending(() => this.challengeId());

  /** O-2: how many answers of this attempt have an appeal the professor has not resolved. */
  protected readonly appealedQuestions = computed(() => {
    const appeals = this.pendingAppeals.hasValue() ? (this.pendingAppeals.value() ?? []) : [];
    if (appeals.length === 0) return 0;
    const appealed = new Set(appeals.map(appeal => appeal.correctionId));
    return (this.current()?.questions ?? []).filter(
      question => question.correctionId !== null && appealed.has(question.correctionId),
    ).length;
  });

  /** O-2: the appeals list of the course, where the professor resolves them. */
  protected readonly appealsLink = computed(() => {
    const cohortId = this.cohortId();
    return cohortId ? ['/courses', cohortId, 'grades', 'appeals'] : null;
  });

  /** Where the professor came from (`tracking`); without it, from the course grades. */
  readonly from = input<string>();

  /** Whether the history of rectifications is open. */
  protected readonly historyOpen = signal(false);

  /** Maximum length of the reason, as the back accepts it. */
  readonly reasonMaxLength = 2000;

  /** The review of the attempt as the back sends it, reloaded when the attempt changes. */
  protected readonly review = this.reviews.review(() => this.attemptId());

  /**
   * The review the screen reads: the readable answers and keys, the corrections to change and the
   * history of grade changes. Undefined while the review is not loaded.
   */
  /** Only the first read of an attempt hides the page: a reload after saving keeps it, so the scroll stays put. */
  protected readonly firstLoad = computed(() => this.review.isLoading() && !this.review.hasValue());

  protected readonly current = computed<TeacherAttemptReview | undefined>(() => {
    this.i18n.lang();
    const wire = this.review.value();
    return wire ? buildTeacherReview(wire, this.i18n) : undefined;
  });

  /** The student's name, as the tracking page passed it in the navigation state (null if it did not). */
  protected readonly studentName = studentNameOf(inject(Location).getState());

  /** Without a name in the navigation state (a link opened from elsewhere), the account is asked for it. */
  private readonly accountName = rxResource({
    params: () => {
      const id = this.studentId();
      return this.studentName || !id ? undefined : [id];
    },
    stream: ({ params }) => this.studentNames.names(params),
  });

  protected readonly displayName = computed(() => {
    const id = this.studentId();
    return this.studentName ?? (id ? this.accountName.value()?.get(id) : null) ?? null;
  });

  /** The student's name for the header and its avatar, or the text that says it is not known. */
  protected readonly studentLabel = computed(() => {
    this.i18n.lang();
    return this.displayName() ?? this.i18n.t('teacherAttempt.studentUnknown');
  });

  /** The questions still without points: what is left to grade in this attempt. */
  protected readonly pendingQuestions = computed(
    () =>
      this.current()?.questions.filter(
        question => !question.annulled && question.pointsObtained === null,
      ).length ?? 0,
  );

  /** The number of this attempt among the student's, when the page knows them. */
  protected readonly attemptNumber = computed(
    () => this.attemptTabs().find(item => item.attemptId === this.attemptId())?.number ?? null,
  );

  private readonly courseAttempts = this.reviews.courseAttempts(() => ({
    cohortId: this.cohortId(),
    challengeId: this.challengeId(),
  }));

  /** The student's attempts, first to last, for the switcher; empty when the page does not know the student. */
  protected readonly attemptTabs = computed(() => {
    const id = this.studentId();
    // A failed read only hides the switcher: `value()` throws while the resource is in error.
    const items = this.courseAttempts.hasValue() ? this.courseAttempts.value() : undefined;
    // shortcut: a paginated envelope would read as no list, so the switcher hides; the tracking assumes the same plain list.
    if (!id || !Array.isArray(items)) return [];
    return attemptsOfStudent(items, id).map((item, index) => ({
      attemptId: item.attemptId,
      number: item.attemptNumber ?? index + 1,
    }));
  });

  /** Authors the back could not name: asked for by account, in one batch read. */
  private readonly actorNames = rxResource({
    params: computed(
      () => {
        if (!this.historyOpen()) return undefined;
        const ids = [
          ...new Set(
            (this.current()?.rectifications ?? [])
              .filter(entry => entry.actorId && !entry.actorName)
              .map(entry => entry.actorId!),
          ),
        ].sort();
        return ids.length ? ids : undefined;
      },
      { equal: sameIds },
    ),
    stream: ({ params }) => this.studentNames.names(params),
  });

  /** The author of a change: the name the back gave, else the account's, else a generic one. */
  protected actorLabel(entry: { actorId: string | null; actorName: string | null }): string {
    return (
      entry.actorName ??
      (entry.actorId ? this.actorNames.value()?.get(entry.actorId) : undefined) ??
      this.i18n.t('teacherAttempt.rectifications.actor')
    );
  }

  /** The tabs of the attempts of the student, one link each. */
  protected readonly attemptTabItems = computed<GenericNavTabItem[]>(() =>
    this.attemptTabs().map(item => ({
      id: item.attemptId,
      label: this.i18n.t('teacherAttempt.attemptN', { number: item.number }),
      href: `/challenges/theoretical/teacher/attempts/${encodeURIComponent(item.attemptId)}`,
    })),
  );

  /** What every tab keeps of this page: the course, the challenge, the student and the origin. */
  protected readonly attemptQuery = computed(() => ({
    cohortId: this.cohortId(),
    challengeId: this.challengeId(),
    studentId: this.studentId(),
    from: this.from(),
  }));

  /**
   * Whether the professor may change grades here. A professor with read-only access to the course sees
   * the delivery and its history but cannot edit; without a course in the link the route and the back decide.
   */
  protected readonly canEdit = computed(() => {
    const cohortId = this.cohortId();
    if (!cohortId) return true;
    return this.cohortContext.cohort()?.id === cohortId && this.cohortContext.canWrite();
  });

  /**
   * The notice about the edit permission. It waits for the course: until it is known there is no
   * "read only" claim (the fields just stay hidden), and a failed load says so, with a retry.
   */
  protected readonly editNotice = computed((): 'readOnly' | 'failed' | null => {
    const cohortId = this.cohortId();
    if (!cohortId || this.canEdit()) return null;
    if (this.cohortContext.cohort()?.id === cohortId) return 'readOnly';
    return this.cohortContext.error() ? 'failed' : null;
  });

  /** Asks for the course again after a failed load. */
  protected retryCohort(): void {
    const cohortId = this.cohortId();
    if (cohortId) this.cohortContext.loadCohort(cohortId);
  }

  /** The tracking of the challenge in the course, when the page was opened from it. */
  private readonly trackingTree = computed(() => {
    const challengeId = this.challengeId();
    const cohortId = this.cohortId();
    return this.from() === 'tracking' && challengeId && cohortId
      ? this.router.createUrlTree(['/challenges', challengeId, 'tracking'], {
          queryParams: { cohortId },
        })
      : null;
  });

  /** The way back: the tracking it was opened from, else the grades of the course, else the catalog. */
  protected readonly backHref = computed(() => {
    const tracking = this.trackingTree();
    if (tracking) return tracking;
    const cohortId = this.cohortId();
    return cohortId ? `/courses/${encodeURIComponent(cohortId)}/grades` : '/challenges';
  });

  protected readonly backLabel = computed(() =>
    this.trackingTree() ? 'teacherAttempt.backToTracking' : 'teacherAttempt.back',
  );

  /** The crumbs above the page: the course, its section (Entregas or Calificaciones) and tracking when opened from there. */
  private readonly parentCrumb = computed<ParentCrumb>(() => {
    const cohortId = this.cohortId();
    if (!cohortId) return null;
    const cohort = this.cohortContext.cohort();
    const crumbs: PageCrumb[] = [{ label: this.i18n.t('navbar.items.courses'), path: '/courses' }];
    if (cohort?.id === cohortId) {
      crumbs.push({
        label: cohortDisplayName(cohort),
        path: `/courses/${encodeURIComponent(cohortId)}/general`,
      });
    }
    const tracking = this.trackingTree();
    if (tracking) {
      crumbs.push(
        {
          label: this.i18n.t('courses.routes.gradesSubmissions.title'),
          path: `/courses/${encodeURIComponent(cohortId)}/submissions`,
        },
        {
          label: this.i18n.t('submissionTracking.title'),
          path: this.router.serializeUrl(tracking),
        },
      );
    } else {
      crumbs.push({
        label: this.i18n.t('courses.routes.grades.title'),
        path: `/courses/${encodeURIComponent(cohortId)}/grades`,
      });
    }
    return crumbs;
  });

  /** The scale the professor reads and enters grades in (HU71). */
  protected readonly scale = computed<GradeScale>(() => gradeScaleOf(this.current()?.gradeScale));

  /** The points typed per question, by `itemVersionId`, exactly as the professor typed them. */
  private readonly typed = signal<Readonly<Record<number, string>>>({});

  /** The feedback typed per question, by `itemVersionId`, while it differs from what it starts on. */
  private readonly typedFeedback = signal<Readonly<Record<number, string>>>({});

  /** The total typed, or null while the professor did not touch it. */
  private readonly typedTotal = signal<string | null>(null);

  /** The optional reason of the change. */
  protected readonly reason = signal('');

  /** Set while a save is on its way; the buttons wait for it. */
  protected readonly saving = signal(false);

  /** A failed save, shown as a callout; the field errors sit next to their fields. */
  protected readonly saveError = signal<string | null>(null);

  /** The field errors of the last failed save, by field name (`grade`, `reason`). */
  private readonly serverErrors = signal<Readonly<Record<string, FieldError>>>({});

  /** True after a save went through, until the professor changes something again. */
  protected readonly savedNotice = signal(false);

  /** The URL the router wanted while there were unsaved changes; null when none is waiting. */
  protected readonly leavingUrl = signal<string | null>(null);

  /** Set once the professor agreed to leave; the guard then lets the navigation through. */
  private leaveConfirmed = false;

  /** Open while the professor is asked to confirm a rectification that lifts an integrity annulment. */
  protected readonly annulmentConfirmOpen = signal(false);

  constructor() {
    this.breadcrumbs.bindParentCrumb(() => this.parentCrumb());
    // A suggestion on its way arrives later: read the queue until it does, up to a limit. A failed
    // read stops it, and the professor can still reload the page.
    effect(onCleanup => {
      this.suggestionPollRound();
      this.suggestionWaitEnded.set(false);
      if (!this.suggestionRunning() || this.courseQueue.error()) return;
      const startedAt = Date.now();
      const stop = pollEvery(
        () => {
          if (Date.now() - startedAt >= SUGGESTION_POLL_LIMIT_MS) {
            stop();
            this.suggestionWaitEnded.set(true);
            return;
          }
          this.courseQueue.reload();
        },
        {
          intervalMs: SUGGESTION_POLL_MS,
          isBusy: () => this.courseQueue.isLoading(),
          injector: this.injector,
        },
      );
      onCleanup(stop);
    });
    // The same page serves every attempt of the student: what was typed for one is not for the next.
    effect(() => {
      this.attemptId();
      untracked(() => {
        this.discard();
        this.annulmentConfirmOpen.set(false);
        this.savedNotice.set(false);
        this.leaveConfirmed = false;
        this.historyOpen.set(false);
      });
    });
    effect(() => {
      const cohortId = this.cohortId();
      if (cohortId) untracked(() => this.cohortContext.loadCohort(cohortId));
    });
    // A navigation the professor agreed to can still be cancelled by another guard or fail: then the page
    // is not left, and the next attempt to leave must ask again.
    this.router.events
      .pipe(
        filter(event => event instanceof NavigationCancel || event instanceof NavigationError),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => {
        this.leaveConfirmed = false;
      });
  }

  /** The questions as the preview reads them, keyed by `itemVersionId`. */
  private readonly previewQuestions = computed<readonly PreviewQuestion[]>(() =>
    (this.current()?.questions ?? []).map(question => ({
      key: String(question.itemVersionId),
      pointsPossible: question.pointsPossible,
      pointsObtained: question.pointsObtained,
    })),
  );

  /** The valid edits of the points, and their errors. An empty box is not an edit. */
  private readonly questionEdits = computed<QuestionEdits>(() => {
    const scale = this.scale();
    const typed = this.typed();
    const typedFeedback = this.typedFeedback();
    const edits: Record<string, number> = {};
    const errors: Record<number, FieldError> = {};
    const changes: { itemVersionId: number; correctionId: string; points: number }[] = [];
    for (const question of this.current()?.questions ?? []) {
      const text = typed[question.itemVersionId]?.trim() ?? '';
      if (!text) {
        // HU121: only the feedback changed. It goes with the points the question already has.
        const feedback = typedFeedback[question.itemVersionId];
        if (
          feedback !== undefined &&
          question.correctionId &&
          question.pointsObtained !== null &&
          feedback.trim() !== (question.teacherFeedback ?? '').trim()
        ) {
          changes.push({
            itemVersionId: question.itemVersionId,
            correctionId: question.correctionId,
            points: question.pointsObtained,
          });
        }
        continue;
      }
      const cents = typedCents(text);
      const maxCents = toScaleCents(question.pointsPossible, scale);
      // The back rejects a score below zero (POST /corrections/{id}), so it is stopped here as well.
      if (!Number.isFinite(cents) || cents > maxCents || cents < 0) {
        errors[question.itemVersionId] = {
          field: 'points',
          message: this.i18n.t('teacherAttempt.errors.pointsRange', {
            max: formatCents(maxCents, this.i18n.locale()),
          }),
        };
        continue;
      }
      if (hasTooManyDecimals(text)) {
        errors[question.itemVersionId] = {
          field: 'points',
          message: this.i18n.t('manualCorrection.validation.gradeDecimals'),
        };
        continue;
      }
      const points = toStoredCents(cents, scale) / 100;
      edits[String(question.itemVersionId)] = points;
      const before = question.pointsObtained === null ? null : centsOn100(question.pointsObtained);
      const feedback = typedFeedback[question.itemVersionId];
      const feedbackChanged =
        feedback !== undefined && feedback.trim() !== (question.teacherFeedback ?? '').trim();
      if (question.correctionId && (centsOn100(points) !== before || feedbackChanged)) {
        changes.push({
          itemVersionId: question.itemVersionId,
          correctionId: question.correctionId,
          points,
        });
      }
    }
    return { edits, errors, changes };
  });

  /** The total the professor typed, validated against the full score of the scale. */
  private readonly totalEdit = computed<TotalEdit>(() => {
    const text = this.typedTotal();
    if (text === null) {
      return { value: null, scaleValue: null, error: null };
    }
    const scale = this.scale();
    const cents = typedCents(text.trim());
    const maxCents = fullScoreCents(scale);
    if (!Number.isFinite(cents) || cents < 0 || cents > maxCents) {
      return {
        value: null,
        scaleValue: null,
        error: this.i18n.t('teacherAttempt.errors.totalRange', {
          max: formatCents(maxCents, this.i18n.locale()),
        }),
      };
    }
    if (hasTooManyDecimals(text)) {
      return {
        value: null,
        scaleValue: null,
        error: this.i18n.t('manualCorrection.validation.gradeDecimals'),
      };
    }
    return {
      value: toStoredCents(cents, scale) / 100,
      // The back takes the total in the scale of the questionnaire, not on 100.
      scaleValue: cents / 100,
      error: null,
    };
  });

  /**
   * The total the professor sets: the one typed that differs from the grade in force, or any valid one typed
   * next to question edits. The edits can move the grade, so a total equal to the grade now is still a
   * decision to keep it, and it is sent after them.
   */
  protected readonly totalChanged = computed(() => {
    const value = this.totalEdit().value;
    const effective = this.current()?.effectiveGrade;
    if (value === null) {
      return false;
    }
    if (this.questionEdits().changes.length > 0) {
      return true;
    }
    return (
      effective === null || effective === undefined || centsOn100(value) !== centsOn100(effective)
    );
  });

  /** The actions of the save, where the reminder of each points field sends the professor (H-31). */
  private readonly correctActions = viewChild<ElementRef<HTMLElement>>('correctActions');

  /**
   * Scrolls to the "Corregir" button of the page, the one that saves the points typed above.
   * `nearest`, not `center`: the actions are the last thing on the page, so they cannot be centered
   * inside the scrolling area, and the browser would go on scrolling the shell (html and body are
   * `overflow: hidden`), leaving half of the screen empty.
   */
  protected goToCorrect(): void {
    this.correctActions()?.nativeElement.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }

  /** Whether the professor typed anything at all: the guard asks before leaving then. */
  protected readonly isDirty = computed(
    () =>
      Object.keys(this.typed()).length > 0 ||
      Object.keys(this.typedFeedback()).length > 0 ||
      this.typedTotal() !== null ||
      this.reason().trim() !== '',
  );

  /** Whether there is a change the save would send. */
  protected readonly hasChanges = computed(
    () => this.questionEdits().changes.length > 0 || this.totalChanged(),
  );

  /** Whether a question has a typed edit, valid or not. */
  protected readonly hasQuestionEdits = computed(
    () =>
      Object.keys(this.questionEdits().edits).length > 0 ||
      Object.keys(this.questionEdits().errors).length > 0,
  );

  /** Whether anything blocks the save: an invalid field, or a save on its way. */
  protected readonly canSave = computed(
    () =>
      this.hasChanges() &&
      !this.saving() &&
      this.totalEdit().error === null &&
      Object.keys(this.questionEdits().errors).length === 0,
  );

  /** The grade in force, in the scale (what the summary shows), or null while there is none. */
  protected readonly effectiveShown = computed<number | null>(() => {
    const effective = this.current()?.effectiveGrade;
    return effective === null || effective === undefined ? null : this.scaled(effective);
  });

  /** The grade preview: the total before and after the edits, in the scale. */
  private readonly preview = computed(() =>
    previewTotalGrade(this.previewQuestions(), this.questionEdits().edits, this.scale()),
  );

  /**
   * The line the preview shows, or null when there is nothing to preview. A manually adjusted
   * grade does not move when a question changes (the back keeps it), so the line stays on it.
   */
  protected readonly previewLine = computed<PreviewLine | null>(() => {
    if (!this.hasQuestionEdits()) {
      return null;
    }
    const current = this.current();
    if (current?.manuallyAdjusted) {
      const shown = this.effectiveShown();
      return shown === null ? null : { from: shown, to: shown, delta: 0 };
    }
    const { before, after, delta } = this.preview();
    // First correction: nothing graded yet, so show where the total would land instead of a change.
    if (before === null && after !== null) {
      return { from: null, to: after, delta: 0 };
    }
    return before === null || after === null || delta === null
      ? null
      : { from: before, to: after, delta };
  });

  /** The total as the field shows it: the typed text, or the grade in force. */
  protected readonly totalDisplay = computed(() => {
    const typed = this.typedTotal();
    if (typed !== null) {
      return typed;
    }
    const effective = this.current()?.effectiveGrade;
    return effective === null || effective === undefined
      ? ''
      : formatInScale(effective, this.scale(), this.i18n.locale());
  });

  /** The rectifications in the order the back sends them, or none while the review is loading. */
  protected readonly rectificationList = computed(() => this.current()?.rectifications ?? []);

  /**
   * Whether this is the first correction: the attempt still waits for the professor and none of the
   * answers the professor grades has a grade yet (#2430). Once one has it, changing it is a
   * rectification, even while the others still wait.
   */
  protected readonly firstCorrection = computed(() => {
    const current = this.current();
    return (
      current?.status === 'UNDER_REVIEW' &&
      current.questions.every(
        question => !question.correctionId || question.pointsObtained === null,
      )
    );
  });

  /** The history of rectifications shows once there is a grade, or as soon as it has an entry. */
  protected readonly showsRectifications = computed(
    () => !this.firstCorrection() || this.rectificationList().length > 0,
  );

  /** Title of the grade section: a first correction, a rectification, or only its history. */
  protected readonly editTitleKey = computed(() => {
    if (!this.canEdit()) return 'teacherAttempt.rectifications.title';
    return this.firstCorrection()
      ? 'teacherAttempt.firstCorrection.title'
      : 'teacherAttempt.rectify.title';
  });

  /**
   * #2428: what each question shows of its AI suggestion, by `itemVersionId`: the suggestion as the
   * correction queue words it, and the points «Usar» types, only for an answer without a grade yet
   * and a suggestion graded with the rubric, as the queue accepts it (HU123). A question with no
   * suggestion and nothing suspect is left out. The key terms of a suggestion come from the answer
   * key, so they are left out when the delivery does not reveal it.
   */
  protected readonly suggestions = computed(() => {
    const keyRevealed = this.current()?.answersRevealed ?? false;
    const queue = this.courseQueue.hasValue() ? (this.courseQueue.value() ?? []) : [];
    const answers = new Map(queue.map(item => [item.correctionId, item]));
    const scale = this.scale();
    const locale = this.i18n.locale();
    const byQuestion = new Map<number, QuestionSuggestion>();
    for (const question of this.current()?.questions ?? []) {
      const answer = question.correctionId ? answers.get(question.correctionId) : undefined;
      if (!answer) continue;
      const suggested = suggestionView(answer.suggestion, scale, locale, answer.points);
      const view: SuggestionView =
        suggested.kind === 'terms' && !keyRevealed
          ? { ...suggested, matchedTerms: [], missingTerms: [] }
          : suggested;
      const suspect = isSuspectAnswer(answer.suggestion);
      if (view.kind === 'none' && !suspect) continue;
      const points =
        view.kind === 'rubric' && canAcceptSuggestion(view) && !isAlreadySettled(answer)
          ? view.points
          : null;
      byQuestion.set(question.itemVersionId, {
        view,
        suspect,
        points,
        settled: isAlreadySettled(answer),
      });
    }
    return byQuestion;
  });

  /**
   * The questions «Usar las N sugerencias» fills: the ones with suggested points whose field the
   * professor has not typed in. A value typed by hand is never replaced.
   */
  private readonly fillableSuggestions = computed(() => {
    const typed = this.typed();
    return [...this.suggestions()].filter(
      ([itemVersionId, suggestion]) => suggestion.points && typed[itemVersionId] === undefined,
    );
  });

  /** How many questions «Usar las N sugerencias» would fill. */
  protected readonly acceptableSuggestions = computed(() => this.fillableSuggestions().length);

  /**
   * The questions whose field still holds the suggestion «Usar» typed, untouched: they are saved by
   * accepting the suggestion (`accept-suggestion`), as the queue does, so the grade is the exact one
   * suggested and the audit says it was accepted (HU123). One changed by hand is a manual grade.
   */
  private readonly usedSuggestions = signal<ReadonlySet<number>>(new Set());

  /**
   * Types the suggested points in the question's field: the professor checks them, may change them,
   * and saves them with the rest («Guardar cambios»). Nothing is sent here.
   * @param itemVersionId the question
   * @param points the suggested points, in the scale of the questionnaire
   */
  protected useSuggestion(itemVersionId: number, points: string): void {
    this.setTyped(itemVersionId, points);
    this.usedSuggestions.update(used => new Set(used).add(itemVersionId));
  }

  /** The AI's justification of one question's suggestion graded with the rubric, or null. */
  protected justificationOf(itemVersionId: number): string | null {
    const view = this.suggestions().get(itemVersionId)?.view;
    const text = view?.kind === 'rubric' ? (view.justification?.trim() ?? '') : '';
    return text.length > 0 ? text : null;
  }

  /**
   * HU121: the feedback the student reads, as the field shows it: what the professor typed, else the
   * one the answer has. The AI's justification goes in only when the professor asks for it, and it
   * reaches the student with the question's grade as the professor's text, never shown as the AI's.
   */
  protected feedbackValue(question: TeacherReviewQuestion): string {
    return this.typedFeedback()[question.itemVersionId] ?? question.teacherFeedback ?? '';
  }

  /** Stores the feedback the professor typed for a question. */
  protected typeFeedback(itemVersionId: number, text: string): void {
    this.savedNotice.set(false);
    this.typedFeedback.update(current => ({ ...current, [itemVersionId]: text }));
  }

  /** Puts the AI's justification of a question in its field for the student, still editable. */
  protected useAiJustification(itemVersionId: number): void {
    const text = this.justificationOf(itemVersionId);
    if (text) this.typeFeedback(itemVersionId, text.slice(0, this.reasonMaxLength));
  }

  /** Types the suggested points of every question the professor has not typed in yet. */
  protected useAllSuggestions(): void {
    for (const [itemVersionId, suggestion] of this.fillableSuggestions()) {
      if (suggestion.points) this.useSuggestion(itemVersionId, suggestion.points);
    }
  }

  /** The answers saved by accepting their suggestion, by `correctionId`. */
  private readonly acceptedCorrections = computed(() => {
    const used = this.usedSuggestions();
    const typed = this.typed();
    const suggestions = this.suggestions();
    return new Set(
      (this.current()?.questions ?? []).flatMap(question =>
        question.correctionId &&
        used.has(question.itemVersionId) &&
        typed[question.itemVersionId] === suggestions.get(question.itemVersionId)?.points
          ? [question.correctionId]
          : [],
      ),
    );
  });

  /** Error of the total field: the local range check, or the back's `grade` error. */
  protected readonly totalFieldError = computed(
    () => this.totalEdit().error ?? this.serverErrors()['grade']?.message ?? '',
  );

  /** Error of the reason field: only the back's `reason` error. */
  protected readonly reasonFieldError = computed(
    () => this.serverErrors()['reason']?.message ?? '',
  );

  /** The label of an integrity alert code, in the language of the interface. */
  protected flagLabel(code: string): string {
    return this.i18n.t(`integrity.codes.${code}`);
  }

  /** The icon of an integrity alert code; one this front does not know reads as an alert. */
  protected flagIcon(code: string): GenericIconName {
    return FLAG_ICONS[code] ?? 'alert';
  }

  /** Converts a value on 100 to the scale of the content. */
  protected scaled(valueOn100: number): number {
    return toScaleCents(valueOn100, this.scale()) / 100;
  }

  /** Formats a value already in the scale, e.g. "72,50". */
  protected scaleLabel(value: number | null): string {
    return value === null ? '—' : formatCents(Math.round(value * 100), this.i18n.locale());
  }

  /** Writes a value in the scale with its sign, e.g. "+8,75" or "-1,00". */
  protected signed(value: number): string {
    const label = this.scaleLabel(Math.abs(value));
    return value > 0 ? `+${label}` : value < 0 ? `-${label}` : label;
  }

  /** The point of the question as the input shows it: what was typed, else the points it has now. */
  protected pointsValue(question: TeacherReviewQuestion): string {
    const typed = this.typed()[question.itemVersionId];
    if (typed !== undefined) {
      return typed;
    }
    return question.pointsObtained === null
      ? ''
      : formatInScale(question.pointsObtained, this.scale(), this.i18n.locale());
  }

  /** The error of a question's points field, or an empty text when it has none. */
  protected pointsError(question: TeacherReviewQuestion): string {
    return this.questionEdits().errors[question.itemVersionId]?.message ?? '';
  }

  /** Stores what the professor typed for a question's points: a manual grade, not the suggestion. */
  protected typePoints(itemVersionId: number, text: string): void {
    this.setTyped(itemVersionId, text);
    this.usedSuggestions.update(used => {
      if (!used.has(itemVersionId)) return used;
      const next = new Set(used);
      next.delete(itemVersionId);
      return next;
    });
  }

  private setTyped(itemVersionId: number, text: string): void {
    this.savedNotice.set(false);
    this.typed.update(current => ({ ...current, [itemVersionId]: text }));
  }

  /** Stores what the professor typed for the total grade. */
  protected typeTotal(text: string): void {
    this.savedNotice.set(false);
    this.typedTotal.set(text);
  }

  /**
   * Sends the changes: each question whose points changed, then the total if it was set. Nothing
   * is sent when the fields are not valid. The reason is shared and optional.
   */
  protected correct(): void {
    const current = this.current();
    if (!current || !this.canSave()) {
      return;
    }
    // Rectifying an annulled attempt (or one with an annulled question) lifts the annulment: ask first.
    if (current.annulled || current.questions.some(question => question.annulled)) {
      this.annulmentConfirmOpen.set(true);
      return;
    }
    this.sendCorrections();
  }

  /** The professor confirmed the rectification of an annulled attempt: it goes on as any other save. */
  protected confirmAnnulmentCorrect(): void {
    this.annulmentConfirmOpen.set(false);
    this.sendCorrections();
  }

  /** The professor backed out: nothing is sent and the changes stay on the page. */
  protected cancelAnnulmentCorrect(): void {
    this.annulmentConfirmOpen.set(false);
  }

  private sendCorrections(): void {
    const current = this.current();
    if (!current || !this.canSave()) {
      return;
    }
    // The save belongs to the attempt it started on, whatever the page shows by the time it ends.
    const attemptId = this.attemptId();
    const totalValue = this.totalChanged() ? this.totalEdit().scaleValue : null;
    const reasonText = this.reason().trim();
    const accepted = this.acceptedCorrections();
    const byId = new Map(current.questions.map(question => [question.itemVersionId, question]));
    const questionCalls: Observable<unknown>[] = this.questionEdits().changes.map(change => {
      const question = byId.get(change.itemVersionId);
      // What the student reads with the grade (HU121); blank sends none.
      const feedback = (question ? this.feedbackValue(question) : '').trim() || null;
      return accepted.has(change.correctionId)
        ? this.manualCorrection.acceptSuggestion(change.correctionId, feedback)
        : this.manualCorrection.settle(
            change.correctionId,
            change.points,
            reasonText || null,
            feedback,
          );
    });
    this.saving.set(true);
    this.saveError.set(null);
    this.serverErrors.set({});
    // One after the other: each one is a rectification of its own that reaches the engine, and a failure stops
    // the rest instead of leaving the others saved with a grade in between.
    const questions$ = questionCalls.length > 0 ? concat(...questionCalls).pipe(toArray()) : of([]);
    questions$
      .pipe(
        switchMap(() =>
          totalValue !== null
            ? this.reviews.setTotalGrade(attemptId, totalValue, reasonText)
            : of(null),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.typed.set({});
          this.typedFeedback.set({});
          this.usedSuggestions.set(new Set());
          this.typedTotal.set(null);
          this.reason.set('');
          this.savedNotice.set(true);
          this.refresh();
          // An answer graded now has nothing left to accept.
          this.courseQueue.reload();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.saveError.set(this.i18n.t('teacherAttempt.errors.saveFailed'));
          this.serverErrors.set(fieldErrorsOf(error, this.i18n));
          // Some changes may have gone through: read the attempt and the queue again so they show
          // what is saved, and an answer graded meanwhile has nothing left to accept.
          this.refresh();
          this.courseQueue.reload();
        },
      });
  }

  /** Throws away the changes that were not sent. */
  protected discard(): void {
    this.typed.set({});
    this.typedFeedback.set({});
    this.usedSuggestions.set(new Set());
    this.typedTotal.set(null);
    this.reason.set('');
    this.serverErrors.set({});
    this.saveError.set(null);
  }

  /** The origin key of a rectification, with the unknown ones read as a generic change. */
  protected originKey(origin: string): string {
    return (KNOWN_RECTIFICATION_ORIGINS as readonly string[]).includes(origin) ? origin : 'OTHER';
  }

  /** Writes a date with the system settings pattern and zone; an unreadable one is left out. */
  protected formatDate(iso: string): string {
    return Number.isNaN(new Date(iso).getTime()) ? '' : this.regionalFormat.dateTime(iso);
  }

  /**
   * Asked by the route guard before any navigation leaves the page. With unsaved changes it holds
   * the navigation back and asks; confirming resumes it.
   * @param targetUrl the URL the router was heading to
   * @returns true when the page can be left right away
   */
  canLeave(targetUrl: string): boolean {
    // A save in flight keeps the page: leaving would show its result over another attempt.
    if (this.saving()) {
      return false;
    }
    if (this.leaveConfirmed || !this.isDirty()) {
      return true;
    }
    this.leavingUrl.set(targetUrl);
    return false;
  }

  /** The professor agreed to leave: the held navigation goes on. */
  protected confirmLeave(): void {
    const url = this.leavingUrl();
    this.leavingUrl.set(null);
    if (url === null) {
      return;
    }
    this.leaveConfirmed = true;
    void this.router.navigateByUrl(url);
  }

  /** The professor stays and keeps the changes. */
  protected cancelLeave(): void {
    this.leavingUrl.set(null);
  }

  /** Reads the review again, so the page shows what the back holds now (history included). */
  private refresh(): void {
    this.review.reload();
  }
}
