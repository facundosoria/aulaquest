import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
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
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink, UrlTree } from '@angular/router';
import {
  Observable,
  Subject,
  Subscription,
  catchError,
  defer,
  finalize,
  forkJoin,
  from,
  map,
  of,
  shareReplay,
  switchMap,
  takeUntil,
  tap,
  throwError,
} from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericIcon,
  GenericModal,
  GenericPageLoading,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSubtitle,
  GenericTabs,
  type GenericTabItem,
  GenericTitle,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { NavigationHistoryService } from '../../../../../core/layout/navigation/navigation-history.service';
import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { errorCodeMessage, userErrorMessage } from '../../../../../core/http/user-error-message';
import { httpStatusOf } from '../../../../../core/models/problem-details.model';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { DEFAULT_LANG, I18nPort, LangCode, TPipe } from '../../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import { StudentTourState } from '../../../../student-tour/student-tour.state';
import { AttemptReturnLink, attemptReturnLink } from '../../../data-access/attempt-roadmap-link';
import { challengeErrorStatus } from '../../../data-access/challenge-error-message';
import {
  AttemptLifeOutcomeState,
  awaitsManualCorrection,
  canRetryLifeOutcome,
  lifeOutcomePendingBodyKey,
  lifeOutcomePendingTitleKey,
  lifeOutcomeRetryLabelKey,
} from '../../../data-access/attempt-life-outcome.models';
import { spentBreakdownItems } from '../../../data-access/attempt-economic-breakdown.models';
import { AttemptLifeOutcomeService } from '../../../data-access/attempt-life-outcome.service';
import { isQuestionAnswered, unansweredCount } from '../../data-access/answer-completeness';
import { reviewOutcomeOf } from '../../data-access/attempt-review';
import { formatInScale, gradeScaleOf } from '../../data-access/grade-scale';
import {
  DevAttemptsData,
  isDevAttempt,
  loadDevAttempts,
  loadedDevAttempts,
} from '../../data-access/dev-attempts';
import {
  PracticeAttemptData,
  isPracticeAttempt,
  loadPractice,
  loadedPractice,
} from '../../data-access/practice-attempt';
import {
  FORWARD_ONLY_KEY,
  hasBackendProblem,
  parseBackendError,
} from '../../data-access/theory-bank.models';
import {
  AttemptResult,
  DraftSaved,
  StudentAnswer,
  StudentContent,
  engineClosesAtTimeUp,
  isDeadlinePassed,
} from '../../data-access/student-attempt.models';
import { readPreferredMode, storePreferredMode } from '../../data-access/preferred-mode';
import {
  ChallengeAttemptRef,
  ChallengeProgress,
  StudentAttemptService,
} from '../../data-access/student-attempt.service';
import {
  AttemptSettlementService,
  AttemptSettlementStep,
} from '../../data-access/attempt-settlement.service';
import { AttemptItemsView } from '../../data-access/attempt-summary';
import { noGainOf } from '../../data-access/item-rows';
import { itemArt } from '../../../../accounting/data-access/item-art';
import { IntegrityTelemetryService } from '../../data-access/integrity-telemetry.service';
import { isClosedByEngine } from '../../data-access/engine-closure';
import { SyncChannelService } from '../../../../roadmap/data-access/roadmap/sync-channel.service';
import {
  ChallengeWorldService,
  DEFAULT_WORLD,
  isRoadmapWorld,
} from '../../data-access/roadmap-world';
import { devPetFrom, StudentPetService } from '../../data-access/student-pet';
import { ArcadeWalkwayComponent } from '../../ui/arcade-walkway/arcade-walkway.component';
import { PresentationMode } from '../../data-access/content-catalog.models';
import { ARCADE_ENABLED } from '../../data-access/presentation-features';
import { QuestionOutcome } from '../../ui/arcade-walkway/question-outcome';
import { sceneArt } from '../../ui/arcade-walkway/arcade-scenes';
import { PET_ART } from '../../ui/arcade-walkway/pet-art';
import { preloadImages, sceneArtUrls } from '../../ui/arcade-walkway/scene-preload';
import { AttemptResultComponent } from '../../ui/attempt-result/attempt-result.component';
import { AttemptItemsComponent } from '../../../../accounting/pages/attempt-items/attempt-items.component';
import { AttemptSummaryComponent } from '../../ui/attempt-summary/attempt-summary.component';
import { AttemptReviewPageComponent } from '../attempt-review-page/attempt-review-page.component';
import { AttemptRewardComponent } from '../../ui/attempt-reward/attempt-reward.component';
import { PresentationModePickerComponent } from '../../ui/presentation-mode-picker/presentation-mode-picker.component';
import { SentCheckComponent } from '../../ui/sent-check/sent-check.component';
import {
  AttemptNavItem,
  AttemptQuestionNavComponent,
} from '../../ui/attempt-question-nav/attempt-question-nav.component';
import { AttemptStepperComponent } from '../../ui/attempt-stepper/attempt-stepper.component';
import { AttemptTimerComponent } from '../../ui/attempt-timer/attempt-timer.component';
import {
  AttemptDeadlineClosureComponent,
  type DeadlineClosurePhase,
} from '../../ui/attempt-deadline-closure/attempt-deadline-closure.component';
import { AttemptItemRecapComponent } from '../../../ui/attempt-item-recap/attempt-item-recap.component';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { PRACTICAL_REVIEW_HELP_TOPICS } from '../../../practical-review/help-topics';
import {
  ITEM_RECAP_KINDS,
  shownGradeOf,
  type AttemptItemRecapItem,
} from '../../../data-access/node-feedback.service';

/** How long the page waits after the last change before autosaving (HU61). */
export const AUTOSAVE_DELAY_MS = 1000;

/** How long the "on its way" animation stays at least, so it can be seen even when the request is fast. */
export const MIN_SENDING_MS = 700;

/** How long the green tick stays before the result comes up by itself. */
export const SENT_MS = 1600;

/**
 * HU102: how long before the deadline the last autosave has to leave, for the time the request
 * takes. The backend takes no draft after the deadline, so a change in the last second does not
 * wait the whole {@link AUTOSAVE_DELAY_MS}.
 */
export const DEADLINE_SAVE_MARGIN_MS = 300;

/**
 * How long a failed autosave waits before each new try, in ms. Only failures that can pass by
 * themselves are retried (no connection, a timeout, too many requests, a server error); after the
 * last try the student keeps the «Reintentar» button.
 */
export const SAVE_RETRY_DELAYS_MS = [2000, 5000, 10000, 20000, 30000] as const;

/**
 * Whether a failed draft write can succeed if sent again unchanged: no connection (0), a timeout
 * (408), too many requests (429) or a server error (5xx). A refusal (permission, a closed attempt,
 * the deadline, a validation) answers the same every time, so it is not retried.
 * @param error the failed call
 * @returns true when trying again makes sense
 */
export function isTransientSaveFailure(error: unknown): boolean {
  if (isDeadlinePassed(error)) return false;
  const status = httpStatusOf(error);
  return status === 0 || status === 408 || status === 429 || (status ?? 0) >= 500;
}

/**
 * Where the delivery stands: nothing going on, asking, on its way, or done. Once done, the result
 * shows in the page itself (the classic detail, or the arcade's tour back and its sign).
 */
export type DeliveryStep = 'idle' | 'confirm' | 'sending' | 'sent';

/** Where the draft stands, for the status badge. */
type SaveState = 'idle' | 'pending' | 'saving' | 'saved' | 'error';

/** The longest the arcade waits for roadmap's world and pet before it draws the defaults, in ms. */
const SCENE_WAIT_MS = 3000;

/** The longest the arcade waits for the scene's images to download before it draws the walkway, in ms. */
const ART_WAIT_MS = 4000;

/** How often an attempt under manual review is asked again: a teacher grades minutes later. */
const MANUAL_REVIEW_POLL_MS = 15_000;

/** The view the student picked for this attempt, or null while they have not (HU97). */
type ChosenMode = PresentationMode | null;

/** The session key where the student's mode for one attempt is kept. */
const modeKey = (attemptId: string): string => `tc.attempt-mode.${attemptId}`;

/**
 * Reads the view the student picked in this attempt. Without storage (private window, blocked
 * site data) it is null and the student is asked again.
 * @param attemptId the attempt
 * @returns the picked view, or null when there is none
 */
const storedMode = (attemptId: string): ChosenMode => {
  try {
    const stored = sessionStorage.getItem(modeKey(attemptId));
    return stored === 'CLASSIC' || stored === 'ARCADE' ? stored : null;
  } catch {
    // Sin storage la elección queda solo en memoria: al recargar se vuelve a preguntar.
    return null;
  }
};

/** Motor's reason for a life the shield kept (`/attempts/{id}/life-outcome`). */
const SHIELD_APPLIED_REASON = 'SHIELD_APPLIED';

/**
 * Lives shown on the reward: only `unknown` (UNVERIFIED) claims nothing about them. A life Motor
 * confirms the shield kept is `shielded`: only that explicit reason credits the shield.
 */
const rewardLifeOutcome = (
  outcome: 'no-loss' | 'loss' | 'unknown',
  reason: string | null,
): 'lost' | 'unchanged' | 'unknown' | 'shielded' =>
  outcome === 'loss'
    ? 'lost'
    : outcome === 'unknown'
      ? 'unknown'
      : reason === SHIELD_APPLIED_REASON
        ? 'shielded'
        : 'unchanged';

/** Storage key of an attempt whose items recap the student already saw (not sensitive data). */
const recapSeenKey = (attemptId: string): string => `theory-item-recap-seen:${attemptId}`;

/**
 * Whether the student already saw the items recap of an attempt graded by hand; without storage
 * it says yes, so the recap never comes back on every visit.
 * @param attemptId the attempt
 */
const recapAlreadySeen = (attemptId: string): boolean => {
  try {
    return localStorage.getItem(recapSeenKey(attemptId)) !== null;
  } catch {
    return true;
  }
};

/**
 * Remembers that the student saw the items recap of an attempt.
 * @param attemptId the attempt
 */
const rememberRecapSeen = (attemptId: string): void => {
  try {
    localStorage.setItem(recapSeenKey(attemptId), '1');
  } catch {
    // Without storage the recap is simply not offered again (see recapAlreadySeen).
  }
};

/**
 * Keeps the view the student picked in this attempt, so a reload stays on it. Without storage
 * the choice only lasts while the page is open.
 * @param attemptId the attempt
 * @param mode      the picked view, or null to forget it
 */
const storeMode = (attemptId: string, mode: ChosenMode): void => {
  try {
    if (mode) {
      sessionStorage.setItem(modeKey(attemptId), mode);
    } else {
      sessionStorage.removeItem(modeKey(attemptId));
    }
  } catch {
    // Sin storage no se guarda nada: ver storedMode.
  }
};

/**
 * The student solves a theoretical challenge (HU61) and sees the result (HU62).
 *
 * The engine opens the attempt and redirects here with its `attemptId`; the
 * attempt itself authorizes every call. Answers autosave shortly after each
 * change, and submitting first flushes the pending save. The student only
 * answers while the attempt is `OPEN`; once the deadline passed it can still be
 * submitted, with what was saved before the deadline.
 */
@Component({
  selector: 'app-attempt-page',
  imports: [
    OverlayFocusDirective,
    ArcadeWalkwayComponent,
    AttemptResultComponent,
    AttemptSummaryComponent,
    AttemptRewardComponent,
    AttemptItemRecapComponent,
    HelpHintComponent,
    AttemptQuestionNavComponent,
    AttemptStepperComponent,
    AttemptTimerComponent,
    AttemptDeadlineClosureComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    RouterLink,
    GenericCallout,
    GenericConfirmModal,
    GenericIcon,
    GenericModal,
    GenericSegmented,
    GenericSubtitle,
    GenericTitle,
    GenericPageLoading,
    GenericTabs,
    GenericTooltip,
    AttemptReviewPageComponent,
    OverlayFocusDirective,
    PresentationModePickerComponent,
    SentCheckComponent,
    TPipe,
    NgTemplateOutlet,
    AttemptItemsComponent,
  ],
  host: {
    '[class.arcade]': 'shownArcade()',
    '(document:keydown.enter)': 'onPracticeEnter($event)',
  },
  template: `
    <!-- Behind the view picker the page is only a picture of what the student will get: inert and
         hidden from readers, so nothing in it can be pressed, typed in or announced. -->
    <section
      class="attempt-page"
      [class.wide]="shownArcade()"
      [attr.inert]="needsModeChoice() ? '' : null"
      [attr.aria-hidden]="needsModeChoice() ? 'true' : null"
    >
      @if (shownArcade()) {
        <!-- The arcade has no title bar, but the page keeps its heading for the outline and for readers. -->
        <h1 class="visually-hidden">{{ title() }}</h1>
      }
      <!-- The time and the save status: in the header, or over the scene in the arcade. -->
      <ng-template #status>
        @if (view() && !submitted()) {
          <div class="header-status">
            <!-- The practice quiz has no time to show: it has no limit and nothing counts. -->
            @if (!practice()) {
              <!-- The slots keep their place in the classic header whatever they hold. -->
              <span class="slot-time">
                <!-- The eye shows or hides the time; hidden, it keeps counting and still ends the attempt. -->
                <button
                  genericButton
                  variant="quiet"
                  size="sm"
                  type="button"
                  class="eye-toggle"
                  [class.is-off]="!timerShown()"
                  [attr.aria-pressed]="timerShown()"
                  [title]="'theoretical.attempt.timer.toggle' | t"
                  [attr.aria-label]="'theoretical.attempt.timer.toggle' | t"
                  (click)="timerShown.set(!timerShown())"
                >
                  <span class="eye-icon"><generic-icon name="eye" [size]="18" /></span>
                  <!-- Over the scene the eye needs no words: it sits next to the clock. -->
                  @if (!shownArcade()) {
                    {{ 'theoretical.attempt.timer.show' | t }}
                  }
                </button>
                <!-- Counts against the backend's deadline: a reload does not start it over. In the
                   classic header and over the scene it only fades, so it keeps its place; over the scene it
                   wears the colors of the world. -->
                <app-attempt-timer
                  [class.timer-off]="!timerShown()"
                  [themed]="shownArcade()"
                  [closesAt]="view()?.closesAt ?? null"
                  [serverTime]="view()?.serverTime ?? null"
                  [receivedAt]="viewReceivedAt()"
                  [stopped]="submitting()"
                  (expired)="timeUp()"
                />
              </span>
            }
            <!-- The arcade shows no save status: the answers are kept as they are given. -->
            @if (!shownArcade()) {
              <span class="slot-save">
                @if (showSaveBadge()) {
                  <generic-badge [tone]="saveTone()" appearance="outline">
                    {{ saveLabel() }}
                  </generic-badge>
                }
              </span>
            }
          </div>
        }
      </ng-template>
      <!-- HU97: Clásico or Arcade while answering, the same control in the header and over the scene.
           The pressed option moves at once, so the click is seen before the view changes. -->
      <ng-template #modeControl>
        @if (canSwitchMode()) {
          <span class="mode-tool">
            <!-- The same small "?" as "Repartir equitativamente" in the composer, left of the control: what
                 each view is. -->
            <generic-tooltip
              [text]="'theoretical.attempt.modeSwitch.helpText' | t"
              position="bottom"
            >
              <button
                genericButton
                variant="quiet"
                size="sm"
                iconOnly
                type="button"
                class="help-dot"
                [attr.aria-label]="'theoretical.attempt.modeSwitch.help' | t"
              >
                ?
              </button>
            </generic-tooltip>
            <generic-segmented
              class="mode-switch"
              size="sm"
              [label]="'theoretical.attempt.modeSwitch.label' | t"
              [options]="modeOptions()"
              [value]="chosenMode() ?? 'CLASSIC'"
              (valueChange)="pickMode($event)"
            />
          </span>
        }
      </ng-template>
      <!-- What a finished attempt shows before its result: the recap of its items, from which
           "Ver resumen" goes on to the result. -->
      <ng-template #itemsStage>
        <app-attempt-item-recap [items]="itemRecapItems()" />
        <div class="item-recap-actions">
          <generic-button variant="primary" (click)="openSummary()">
            {{ 'theoretical.attempt.result.viewSummary' | t }}
          </generic-button>
        </div>
      </ng-template>
      <!-- How a closed attempt went, the same under the walkway and in the classic view: without a
           grade, the rewards on their own and the notice of its state; with one, the summary card
           (the attempt, what it earned or cost, the items it consumed) and "Ver mis respuestas". -->
      <ng-template #attemptOutcome>
        @if (result(); as attempt) {
          @if (attempt.status !== 'GRADED' && confirmedReward(); as step) {
            <app-attempt-reward
              [step]="step"
              [items]="attemptItems()"
              [itemsLoading]="itemsLoading()"
              [standalone]="true"
            />
          }
          @if (practice() && attempt.submitted) {
            <generic-callout tone="info" class="practice-result-note">
              {{ 'theoretical.attempt.practice.resultNote' | t }}
            </generic-callout>
          }
          <app-attempt-result [result]="attempt" [onTimeLimit]="view()?.onTimeLimit ?? null" />
          @if (attempt.submitted && attempt.status === 'GRADED' && !practice()) {
            <!-- Same shape as the practical result: the reward on one tab, the review (with the
                 answers to each question) on the other. The practice quiz has no review: its result
                 is the summary alone. -->
            <generic-tabs
              idPrefix="theory-result"
              [tabs]="outcomeTabs()"
              [activeId]="outcomeTab()"
              (activeIdChange)="selectOutcomeTab($event)"
            />
            <!-- Both panels stay once the review was opened, hidden when it is not the tab shown, so
                 coming back to a tab keeps what was read, scrolled or expanded there. -->
            <section
              class="outcome-panel"
              role="tabpanel"
              id="theory-result-panel-reward"
              aria-labelledby="theory-result-tab-reward"
              tabindex="0"
              [hidden]="outcomeTab() !== 'reward'"
            >
              <app-attempt-summary
                [result]="attempt"
                [reward]="confirmedReward()"
                [items]="attemptItems()"
                [itemsLoading]="itemsLoading()"
                [questionCount]="view()?.questions?.length ?? 0"
                [answersVisible]="submittedAnswersVisible() !== false"
                [knownAttemptNumber]="listedAttemptNumber()"
                [progress]="challengeProgress()"
                (viewAnswers)="selectOutcomeTab('review')"
              >
                @if (local()) {
                  <generic-button variant="ghost" (click)="restart()">
                    {{ restartLabel() | t }}
                  </generic-button>
                }
              </app-attempt-summary>
            </section>
            @if (reviewOpened()) {
              <section
                class="outcome-panel"
                role="tabpanel"
                id="theory-result-panel-review"
                aria-labelledby="theory-result-tab-review"
                tabindex="0"
                [hidden]="outcomeTab() !== 'review'"
              >
                <app-attempt-review-page [attemptId]="attemptId()" [embedded]="true" />
              </section>
            }
          } @else if (attempt.submitted) {
            <app-attempt-summary
              [result]="attempt"
              [reward]="confirmedReward()"
              [items]="attemptItems()"
              [itemsLoading]="itemsLoading()"
              [canViewAnswers]="!practice()"
              [questionCount]="view()?.questions?.length ?? 0"
              [knownAttemptNumber]="listedAttemptNumber()"
              [progress]="challengeProgress()"
              (viewAnswers)="openReview()"
            >
              @if (local()) {
                <generic-button variant="ghost" (click)="restart()">
                  {{ restartLabel() | t }}
                </generic-button>
              }
            </app-attempt-summary>
          }
        }
      </ng-template>
      <!-- The delivery on its way and done, in the middle of the page: a spinner until the delivery
           and its items are in, then the green tick, and then what comes next on its own. A status
           the screen reader announces. Once the delivery is in, the wait for the items can be
           skipped: the result shows without their recap. In the arcade it sits over the scene. -->
      <ng-template #lifeOutcomeWait>
        <generic-callout tone="info" [title]="lifePendingTitleKey() | t">
          {{
            (lifeGateLoading()
              ? 'practicalReview.states.lifePending.body'
              : resolvedLifeOutcome()?.kind === 'pending'
                ? lifePendingBodyKey()
                : 'practicalReview.states.lifeUnconfirmed.body'
            ) | t
          }}
          @if (!lifeGateLoading() && canRetryLife()) {
            <generic-button action variant="secondary" (click)="retryLifeOutcome()">
              {{ lifeRetryLabelKey() | t }}
            </generic-button>
          }
        </generic-callout>
      </ng-template>
      <ng-template #deliveryStatus>
        <!-- Always mounted, so its live regions exist before the delivery starts and its text is
             announced. While nothing is on its way it leaves the page grid: an empty item there would
             take the row of the stage. -->
        <div class="delivery-status" [class.delivery-status-idle]="!delivering()">
          <generic-page-loading
            [title]="'theoretical.attempt.sent.sending' | t"
            [level]="2"
            [loading]="delivery() === 'sending'"
          />
          <div class="delivery-status-message" role="status">
            @if (delivery() === 'sent') {
              <app-sent-check size="4rem" />
              <p>{{ 'theoretical.attempt.sent.title' | t }}</p>
            }
          </div>
        </div>
      </ng-template>

      @if (deadlineClosure(); as phase) {
        <!-- HU102: the time is up and the engine closes the attempt. One screen outside the game and the
             questions, the same in both views: what happens, the way out, and what the result brings (the
             reward, the notice of no answers, the summary when the student asks for it). -->
        <app-attempt-deadline-closure
          [phase]="phase"
          [courseLink]="courseLink()"
          [attemptsLink]="attemptsLink()"
          [attemptsQuery]="attemptsQuery()"
          [canViewResult]="phase === 'graded' && !deadlineSummaryOpen()"
          (retry)="retryEngineWait()"
          (viewResult)="deadlineSummaryOpen.set(true)"
        >
          @if (result(); as attempt) {
            @if (attempt.submitted && attempt.status !== 'GRADED' && confirmedReward(); as step) {
              <app-attempt-reward
                [step]="step"
                [items]="attemptItems()"
                [itemsLoading]="itemsLoading()"
                [standalone]="true"
              />
            }
            @if (attempt.status === 'NO_ANSWERS') {
              <app-attempt-result [result]="attempt" [onTimeLimit]="view()?.onTimeLimit ?? null" />
            }
            @if (deadlineSummaryOpen()) {
              @if (feedbackConfirmed()) {
                <ng-container [ngTemplateOutlet]="attemptOutcome" />
              } @else {
                <ng-container [ngTemplateOutlet]="lifeOutcomeWait" />
              }
            }
          }
        </app-attempt-deadline-closure>
      } @else {
        @if (!shownArcade()) {
          @if (attemptClosed() && !preparing()) {
            <!-- The same header as the practical review: the way back as an arrow, the title with
               its help and the challenge beside it, and the attempt's place among the others. -->
            <header class="head">
              <div class="head-bar">
                <a
                  class="back-button"
                  genericButton
                  variant="quiet"
                  iconOnly
                  [routerLink]="navigationOrigin()?.tree ?? returnLink?.target ?? attemptsLink()"
                  [queryParams]="navigationOrigin() || returnLink ? null : attemptsQuery()"
                  [attr.aria-label]="
                    navigationOrigin()
                      ? ('common.actions.backTo' | t: { name: navigationOrigin()?.label ?? '' })
                      : ((returnLink ? backLabelKey : attemptsBackKey()) | t)
                  "
                  data-testid="review-back"
                >
                  <generic-icon name="arrow-left" [size]="20" label="" />
                </a>
                <div class="head-id">
                  <div class="title-row">
                    <generic-title [level]="1" tabindex="-1">
                      {{ 'practicalReview.title' | t }}
                    </generic-title>
                    <app-help-hint placement="bottom" alignment="start" [topic]="reviewHelp" />
                  </div>
                  <div class="head-subtitle">
                    <generic-subtitle>{{ title() }}</generic-subtitle>
                  </div>
                </div>
                @if (attemptNavigation(); as navigation) {
                  <div class="head-meta">
                    <div class="attempt-navigation" data-testid="attempt-navigation">
                      @if (navigation.linked) {
                        <a
                          genericButton
                          variant="quiet"
                          size="sm"
                          iconOnly
                          role="link"
                          tabindex="0"
                          [routerLink]="navigation.previous"
                          queryParamsHandling="preserve"
                          [attr.aria-disabled]="navigation.previous ? null : 'true'"
                          [attr.aria-label]="'practicalReview.previousAttempt' | t"
                        >
                          <generic-icon
                            class="attempt-previous-icon"
                            name="chevron"
                            [size]="16"
                            label=""
                          />
                        </a>
                      }
                      <span class="attempt-pill">
                        {{ 'practicalReview.header.attempt' | t: { number: navigation.number } }}
                      </span>
                      @if (navigation.linked) {
                        <a
                          genericButton
                          variant="quiet"
                          size="sm"
                          iconOnly
                          role="link"
                          tabindex="0"
                          [routerLink]="navigation.next"
                          queryParamsHandling="preserve"
                          [attr.aria-disabled]="navigation.next ? null : 'true'"
                          [attr.aria-label]="'practicalReview.nextAttempt' | t"
                        >
                          <generic-icon name="chevron" [size]="16" label="" />
                        </a>
                      }
                    </div>
                  </div>
                }
              </div>
            </header>
          } @else {
            <!-- No panel: one row under the navbar with the way back on the left, the challenge's title in
             the middle and the time, the save status and the view on the right. -->
            <header class="attempt-header" [class.practice]="practice()">
              <div class="header-back">
                @if (attemptClosed() && courseLink() && !preparing()) {
                  <!-- A finished attempt goes back to its course, not to the unit it was opened from. -->
                  <a genericButton variant="ghost" size="sm" [routerLink]="courseLink()">
                    {{ 'theoretical.attempt.header.backToCourse' | t }}
                  </a>
                } @else if (returnLink && !preparing()) {
                  <generic-button variant="ghost" size="sm" (click)="backToRoadmap()">
                    {{ backLabelKey | t }}
                  </generic-button>
                } @else if (attemptClosed() && !preparing()) {
                  <!-- A closed attempt (its items, its summary): the way out is the list of attempts, as in
                   "Mis respuestas". -->
                  <a
                    genericButton
                    variant="ghost"
                    size="sm"
                    [routerLink]="attemptsLink()"
                    [queryParams]="attemptsQuery()"
                  >
                    {{ attemptsBackKey() | t }}
                  </a>
                }
              </div>
              <div class="titles">
                <h1 class="challenge-title" [attr.title]="title()">{{ title() }}</h1>
              </div>
              <div class="header-side">
                @if (!preparing()) {
                  <ng-container [ngTemplateOutlet]="status" />
                  <ng-container [ngTemplateOutlet]="modeControl" />
                }
              </div>
              <!-- With which equipped items the student entered, and once submitted which were spent:
               a row of its own under the header, its detail floating under it. -->
              @if (!preparing()) {
                <app-attempt-items
                  class="entry-items"
                  [courseId]="entryCourseId()"
                  [challengeId]="view()?.challengeId ?? null"
                  [attemptId]="attemptId()"
                  [settled]="submitted()"
                />
              }
            </header>
          }
        }

        @if (loading()) {
          <generic-page-loading
            [title]="'theoretical.attempt.loading' | t"
            [level]="2"
            [loading]="true"
          />
        } @else if (loadError(); as message) {
          <generic-callout tone="danger" [title]="'theoretical.attempt.loadErrorTitle' | t">
            <p>{{ message }}</p>
            <!-- An attempt the Motor says does not exist (a deleted or annulled one) cannot be
               retried: the way out is the view that opened it, not another wait. -->
            @if (returnLink) {
              <generic-button variant="secondary" (click)="backToRoadmap()">
                {{ backLabelKey | t }}
              </generic-button>
            }
          </generic-callout>
        } @else {
          <!-- The arcade has no detail under the scene: a grade whose lives could not be confirmed
             says so here, with the retry, instead of leaving the player still at the end. -->
          @if (arcadeLifeWait()) {
            <ng-container [ngTemplateOutlet]="lifeOutcomeWait" />
          }
          @if (shownArcade()) {
            <!-- HU74: the walkway's door asks to confirm itself, so "Entregar" submits right away.
               Tracking the run makes "Jugar de nuevo" start a fresh walkway. -->
            <!-- The scene waits for roadmap's world and pet, so the student never sees the meadow and
               the drone first and the real ones swap in under their feet. -->
            @if (!sceneReady()) {
              <generic-page-loading
                [title]="'theoretical.attempt.loading' | t"
                [level]="2"
                [loading]="true"
              />
            }
            @for (run of sceneReady() ? [run()] : []; track run) {
              <!-- HU74: levelKind (TOWER) has no layout yet: pass [levelLayout] here when the tower exists. -->
              <app-arcade-walkway
                [questions]="view()?.questions ?? []"
                [world]="worlds.world()"
                [answers]="answers()"
                [pet]="pets.pet()"
                [interactive]="!needsModeChoice()"
                [autopilot]="true"
                [disabled]="!canAnswer() || needsModeChoice()"
                [deliveryClosed]="deadlineLocked()"
                [submitted]="submitted()"
                [outcomes]="walkwayOutcomes()"
                [keys]="feedbackConfirmed() ? answerKeys() : null"
                [awaitingReview]="result()?.status === 'UNDER_REVIEW'"
                [hasCourse]="courseLink() !== null"
                [gradeLabel]="gradeLabel()"
                [correctionVisible]="correctionVisible() === true"
                [submittedAnswersVisible]="submittedAnswersVisible() === true"
                [reward]="confirmedReward()"
                [items]="attemptItems()"
                [itemsLoading]="itemsLoading()"
                [navigation]="view()?.navigation ?? 'FREE'"
                [lockedQuestions]="lockedQuestions()"
                [startIndex]="currentIndex()"
                (current)="arcadeIndex.set($event)"
                (answer)="answer($event.itemVersionId, $event.response)"
                (committed)="fixAt($event)"
                [delivery]="delivery()"
                (exit)="submit()"
                (seeResult)="showResultNow()"
                (summary)="openDetail()"
                (leave)="leaveDelivered()"
              >
                <!-- HU97: the controls of the page are over the scene itself, not in a bar above it. -->
                <!-- Over the bare scene, with no plate: the way back and the clock (with its eye) on
                   the left, the view on the right. -->
                <div sceneCorner class="scene-controls">
                  @if (returnLink) {
                    <generic-button
                      class="scene-back"
                      variant="ghost"
                      size="sm"
                      (click)="backToRoadmap()"
                    >
                      {{ backLabelKey | t }}
                    </generic-button>
                  }
                  <ng-container [ngTemplateOutlet]="status" />
                  <!-- Over the scene too the entry items are a button: the detail floats under it. -->
                  <app-attempt-items
                    [courseId]="entryCourseId()"
                    [challengeId]="view()?.challengeId ?? null"
                    [attemptId]="attemptId()"
                    [settled]="submitted()"
                  />
                </div>
                <div sceneCornerEnd class="scene-controls">
                  <ng-container [ngTemplateOutlet]="modeControl" />
                </div>
              </app-arcade-walkway>
            }
            <!-- The detail comes below the walkway once the student asks for it, or at once when there is no grade. -->
            @if (arcadeDetail(); as attempt) {
              <div
                #detail
                class="attempt-detail"
                [class.item-recap-open]="showItemRecap()"
                tabindex="-1"
              >
                @if (!feedbackConfirmed()) {
                  <ng-container [ngTemplateOutlet]="lifeOutcomeWait" />
                } @else if (showItemRecap()) {
                  <ng-container [ngTemplateOutlet]="itemsStage" />
                } @else {
                  <ng-container [ngTemplateOutlet]="attemptOutcome" />
                }
              </div>
            }
          } @else {
            @if (delivery() === 'idle') {
              @if (result(); as attempt) {
                @if (attempt.status !== 'OPEN') {
                  <div
                    #detail
                    class="attempt-detail"
                    [class.item-recap-open]="showItemRecap()"
                    tabindex="-1"
                  >
                    @if (!feedbackConfirmed()) {
                      <ng-container [ngTemplateOutlet]="lifeOutcomeWait" />
                    } @else if (showItemRecap()) {
                      <ng-container [ngTemplateOutlet]="itemsStage" />
                    } @else {
                      <ng-container [ngTemplateOutlet]="attemptOutcome" />
                    }
                  </div>
                }
              }
            }
            <ng-container [ngTemplateOutlet]="deliveryStatus" />
            @if (stageShown() && currentQuestion(); as question) {
              <!-- HU102: while the engine closes the attempt, and once it closed it, its notice replaces
                 the questions. On its way, the delivery status above takes their place. -->
              <!-- One question at a time: the questions' rail on the left and the question beside it. -->
              <div class="stage">
                <app-attempt-question-nav
                  class="stage-nav"
                  [items]="navItems()"
                  [current]="currentIndex()"
                  [free]="!forward()"
                  (go)="goTo($event)"
                />
                <app-attempt-stepper
                  class="stage-question"
                  [question]="question"
                  [position]="currentIndex() + 1"
                  [total]="view()?.questions?.length ?? 1"
                  [response]="answers()[question.itemVersionId]"
                  [gradeScale]="gradeScale()"
                  [disabled]="!canAnswer() || isFixed(question.itemVersionId) || needsModeChoice()"
                  [canGoBack]="canGoBack()"
                  [canDeliver]="canDeliver()"
                  [submitTone]="practice() ? 'primary' : 'success'"
                  [notice]="stageNotice()"
                  [noticeRetryable]="!submitError() && saveRetryable()"
                  [noticeRetrying]="saveState() === 'saving'"
                  (retry)="retrySave()"
                  (responseChange)="answer(question.itemVersionId, $event)"
                  (back)="back()"
                  (next)="next()"
                  (deliver)="askToSubmit()"
                />
              </div>
            }
          }

          <!-- Where the stage is on screen its errors sit in the bar of the question, out of the layout. -->
          @if (!stageShown()) {
            <footer class="attempt-footer">
              @if (saveError(); as message) {
                <generic-callout tone="danger" [title]="'theoretical.attempt.saveErrorTitle' | t">
                  <p>{{ message }}</p>
                  @if (saveRetryable()) {
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="saveState() === 'saving'"
                      (click)="retrySave()"
                    >
                      {{ 'common.actions.retry' | t }}
                    </generic-button>
                  }
                </generic-callout>
              }
              @if (submitError(); as message) {
                <generic-callout tone="danger" [title]="'theoretical.attempt.submitErrorTitle' | t">
                  <p>{{ message }}</p>
                </generic-callout>
              }
            </footer>
          }
        }

        <!-- Delivery: the kit's confirmation, irreversible, so the focus starts on "Seguir respondiendo".
           The practice quiz is not: nothing is saved, so its confirm button is the primary one.
           It closes before the delivery runs; the arcade asks at its own door instead. -->
        <generic-confirm-modal
          [destructive]="!practice()"
          [open]="delivery() === 'confirm'"
          [title]="'theoretical.attempt.confirm.title' | t"
          [message]="
            noneAnswered()
              ? ('theoretical.attempt.confirm.noneAnswered' | t)
              : (lateNote() ?? ('theoretical.attempt.confirm.note' | t))
          "
          [confirmLabel]="
            (noneAnswered()
              ? 'theoretical.attempt.confirm.confirmAnyway'
              : 'theoretical.attempt.confirm.confirm'
            ) | t
          "
          [cancelLabel]="'theoretical.attempt.confirm.keep' | t"
          (confirmed)="submit()"
          (cancelled)="cancelSubmit()"
        >
          @if (unanswered() > 0 && !noneAnswered()) {
            <p class="unanswered">
              @if (unanswered() === 1) {
                {{ 'theoretical.attempt.confirm.unansweredOne' | t }}
              } @else {
                {{ 'theoretical.attempt.confirm.unansweredMany' | t: { count: unanswered() } }}
              }
            </p>
          }
        </generic-confirm-modal>

        <!-- FORWARD_ONLY: moving on past an unanswered question fixes it with no answer, so ask first. -->
        <generic-confirm-modal
          [open]="forwardSkipPending()"
          [title]="'theoretical.attempt.forwardSkip.title' | t"
          [message]="'theoretical.attempt.forwardSkip.note' | t"
          [confirmLabel]="'theoretical.attempt.forwardSkip.confirm' | t"
          [cancelLabel]="'theoretical.attempt.forwardSkip.keep' | t"
          (confirmed)="confirmForwardSkip()"
          (cancelled)="cancelForwardSkip()"
        />
      }
    </section>

    @if (needsModeChoice()) {
      <!-- HU97: the student picks the view in a modal over the page, which shows behind it what they
           get with the option that is marked. It does not close by itself: the pick is the way on. -->
      <generic-modal
        [closeLabel]="'common.actions.close' | t"
        class="mode-modal"
        size="xl"
        [open]="true"
        [dismissable]="false"
        [title]="'theoretical.attempt.modeChoice.title' | t"
        (keydown.enter)="startWithEnter($event)"
      >
        <p class="mode-choice-hint">{{ 'theoretical.attempt.modeChoice.hint' | t }}</p>
        <app-presentation-mode-picker
          [(value)]="pendingMode"
          [world]="worlds.world()"
          [pet]="pets.pet()"
        />
        @if (returnLink) {
          <generic-button footer variant="ghost" (click)="backToRoadmap()">
            {{ backLabelKey | t }}
          </generic-button>
        }
        <generic-button footer variant="primary" (click)="chooseMode(pendingMode())">
          {{ 'theoretical.attempt.modeChoice.start' | t }}
        </generic-button>
      </generic-modal>
    }
  `,
  styles: [
    `
      :host {
        /* The page's own top and bottom margin: the classic height below takes it off too. */
        --page-pad-block: 1.5rem;
        display: block;
        padding: var(--page-pad-block) 1rem;
      }

      /*
       * HU74: the arcade scene takes the whole width: its edges are the sidebar and the top bar, so
       * the page cancels the padding of the shell's content area and the scene loses its own frame.
       */
      :host(.arcade) {
        /*
         * The content area of the shell is centered and capped at 1600px: on a wide screen the page
         * reaches both edges anyway, from the rail to the right edge, by taking the difference
         * between its box and the space right of the rail (the padding is already inside that
         * difference: taking it off again left the scene 32px under the rail and past the right
         * edge). The rail and the padding are the shell's own variables, so the page follows them
         * if the shell changes.
         */
        margin: calc(-1 * var(--shell-pad-top, 22px))
          calc((100% - 100vw + var(--shell-rail-width, 64px)) / 2)
          calc(-1 * var(--shell-pad-bottom, 32px));
        padding: 0;
        /* The scene fills the window below the top bar, whose height the shell measures. */
        --walk-height: calc(100dvh - var(--shell-header-height, 3.5rem));
        --walk-frame: 0px;
        --walk-chrome: 0px;
        --walk-ratio: auto;
      }

      /* The controls over the scene: no plate, each one reads on its own. */
      .scene-controls {
        display: flex;
        align-items: center;
        gap: 0.75rem;
        color: var(--tpi-text);
      }

      /* The clock first and its eye after it: the eye sits at the right of the clock. */
      .scene-controls .slot-time {
        flex-direction: row-reverse;
        gap: 0.15rem;
      }

      /* The eye has no surface of its own: a pixel-dark outline lets it read over any sky. */
      .scene-controls .eye-toggle {
        color: var(--sign-paper-ink, var(--tpi-text));
        filter: drop-shadow(0 1px 0 var(--sign-edge, var(--tpi-bg)))
          drop-shadow(0 0 2px var(--tpi-overlay));
      }

      /* The way back wears the kit's hover look at rest: a bare outline does not read over the sky. */
      .scene-controls .scene-back ::ng-deep button.tpi-btn {
        background: var(--bg-surface-alt);
        border-color: var(--border-highlight);
      }

      /* The small buttons have their own surface, since the scene behind them is a picture. */
      .scene-controls .help-dot,
      .scene-controls .mode-switch {
        background: var(--tpi-bg);
      }

      @media (width <= 820px) {
        :host(.arcade) {
          margin: calc(-1 * var(--shell-pad-top, 18px)) calc(-1 * var(--shell-pad-inline, 16px)) 0;
        }
      }

      /*
       * The classic attempt takes exactly the window under the navbar and does not scroll as a page:
       * the header row and the stage below it share the height, and only the answers scroll inside
       * the stage. The shell's padding and the page's own come off the height, or the whole page
       * would scroll a little.
       */
      .attempt-page {
        position: relative;
        display: grid;
        grid-template-rows: auto minmax(0, 1fr);
        gap: 1rem;
        /* The room the shell leaves the page; the classic summary takes it as its least height. */
        --attempt-page-height: calc(
          100dvh - var(--shell-header-height, 3.5rem) - var(--shell-pad-top, 22px) - var(
              --shell-pad-bottom,
              32px
            ) -
            2 * var(--page-pad-block)
        );
        height: var(--attempt-page-height);
        overflow-y: auto;
        /* Reaching its end does not hand the wheel over to the window. */
        overscroll-behavior: contain;
      }

      .attempt-page.wide {
        grid-template-rows: none;
        gap: 0;
        height: auto;
        overflow: visible;
      }

      /*
       * With the summary of a delivered attempt the page has no scroll of its own: it grows with
       * its content and the window scrolls, instead of a second scrollbar inside the page. Its
       * height follows the content, consistently with the practical review.
       */
      .attempt-page:not(.wide):has(> .attempt-detail) {
        grid-template-rows: auto auto;
        /* A little more room between the header's line and the summary card. */
        gap: var(--space-5);
        height: auto;
        min-height: 0;
        overflow: visible;
      }

      /*
       * The classic header, without a panel, on one row of a fixed height: the way back on the left,
       * the title in the middle (one line, cut with an ellipsis) and the time, the save status and
       * the view on the right. At 200% zoom it wraps instead of cutting anything off the right edge.
       */
      .attempt-header {
        display: grid;
        grid-template-columns: minmax(0, auto) minmax(0, 1fr) auto;
        align-items: center;
        gap: 0.75rem 1.5rem;
        min-height: 3rem;
        /* Always in sight: it stays under the navbar while a long result scrolls. */
        position: sticky;
        top: 0;
        z-index: 2;
        padding-block: 0.25rem 0.75rem;
        border-block-end: 1px solid var(--tpi-border);
        /* The background of the panel it sits in (the kit publishes it for sticky page headers),
           so it does not read as a darker band over the screen. */
        background: var(--tpi-page-header-bg, var(--bg-surface));
      }

      /* The header of a finished attempt, the same as the practical review's. */
      .head {
        display: grid;
        justify-items: start;
        gap: var(--space-2);
        min-width: 0;
      }

      .head-bar {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-4);
        width: 100%;
        min-width: 0;
      }

      .back-button {
        flex: none;
        width: 2.75rem;
        height: 2.75rem;
        padding: 0;
      }

      .head-id {
        display: flex;
        flex-wrap: wrap;
        align-items: baseline;
        flex: 1 1 16rem;
        gap: var(--space-1) var(--space-3);
        min-width: 0;
      }

      .head-id generic-title {
        --fs-h1: var(--fs-h2);
      }

      .head-subtitle {
        display: flex;
        flex-wrap: wrap;
        align-items: baseline;
        gap: var(--space-1) var(--space-3);
      }

      .attempt-navigation {
        display: inline-flex;
        align-items: center;
        gap: var(--space-1);
      }

      .attempt-pill {
        padding: 0 var(--space-2);
        font-size: var(--fs-small);
        font-weight: 600;
        white-space: nowrap;
      }

      .attempt-previous-icon {
        transform: rotate(180deg);
      }

      /* At the ends the arrows stay focusable (a disabled control would drop the keyboard focus) but look inert. */
      .attempt-navigation a[aria-disabled='true'] {
        opacity: 0.5;
        cursor: not-allowed;
      }

      .head-meta {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: var(--space-2) var(--space-4);
        margin-inline-start: auto;
      }

      /* Under 768px the title and the challenge stack, and the attempt navigation takes its own line. */
      @media (width <= 48rem) {
        .head-id {
          flex-basis: 0;
          flex-grow: 1;
          flex-direction: column;
          align-items: flex-start;
        }

        .head-meta {
          flex: 1 1 100%;
          justify-content: flex-end;
          margin-inline-start: 0;
        }
      }

      .head-subtitle generic-subtitle {
        min-width: 0;
        overflow-wrap: anywhere;
      }

      .title-row {
        display: flex;
        align-items: center;
        gap: var(--space-1);
        min-width: 0;
        flex-shrink: 0;
        max-width: 100%;
      }

      .title-row generic-title {
        min-width: 0;
        overflow-wrap: anywhere;
      }

      .title-row app-help-hint {
        flex-shrink: 0;
      }

      .head generic-title:focus-visible {
        outline: 3px solid var(--tpi-primary);
        outline-offset: 4px;
      }

      .header-back {
        justify-self: start;
      }

      .entry-items {
        grid-column: 1 / -1;
      }

      .titles {
        min-width: 0;
        text-align: center;
      }

      .challenge-title {
        margin: 0;
        overflow: hidden;
        font-size: var(--fs-h3);
        text-overflow: ellipsis;
        white-space: nowrap;
      }

      /* The practice quiz names itself on the left and a size up: the title of the challenge is
         what the student is doing, so it reads before the question under it. */
      .attempt-header.practice .titles {
        text-align: start;
      }

      .attempt-header.practice .challenge-title {
        font-size: var(--fs-h2);
      }

      /*
       * Over the summary of a delivered attempt the title is bigger and the two sides take the same
       * room, so it stays in the middle of the page whatever each side holds. While the student
       * answers, the header keeps its compact layout, so a long title is not cut sooner.
       */
      .attempt-page:has(> .attempt-detail) .challenge-title {
        /* One point under the h1 size: no token between fs-h2 and fs-h1. */
        font-size: calc(var(--fs-h1) - 1px);
      }

      @media (width > 900px) {
        .attempt-page:has(> .attempt-detail) .attempt-header {
          grid-template-columns: minmax(auto, 1fr) minmax(0, 2fr) minmax(auto, 1fr);
        }
      }

      .practice-result-note {
        margin-block-end: var(--space-2);
      }

      .header-status {
        display: flex;
        flex-wrap: wrap;
        gap: 0.6rem;
        align-items: center;
      }

      /*
       * In the classic header and over the arcade scene each slot keeps its place: the save status
       * goes from "Guardando..." to "Guardado ..." or to nothing, and the time can be hidden,
       * without moving anything else, so nothing jumps when the view changes.
       */
      .slot-time {
        display: flex;
        gap: 0.6rem;
        align-items: center;
        /* The digits are as wide as each other, so the countdown does not breathe. */
        font-variant-numeric: tabular-nums;
      }

      .slot-save {
        display: flex;
        align-items: center;
        justify-content: flex-end;
        width: 12.5rem;
        min-height: 1.75rem;
        overflow: hidden;
      }

      /* Hidden time in the classic header: it fades but keeps its place and its text for readers. */
      .timer-off {
        opacity: 0;
        pointer-events: none;
      }

      @media (width <= 900px) {
        .attempt-header {
          grid-template-columns: minmax(0, 1fr);
          justify-items: start;
        }

        .titles {
          text-align: start;
        }

        .header-side {
          justify-self: stretch;
        }
      }

      /* Classic / Arcade with its small "?", as "Repartir equitativamente" in the composer. */
      .mode-tool {
        display: inline-flex;
        gap: 0.35rem;
        align-items: center;
      }

      .help-dot {
        display: grid;
        place-items: center;
        width: 1.15rem;
        height: 1.15rem;
        padding: 0;
        border: 1px solid var(--tpi-border);
        border-radius: 50%;
        background: transparent;
        color: var(--tpi-text-secondary);
        cursor: help;
        font: inherit;
        font-size: var(--fs-micro);
        font-weight: 700;
        line-height: 1;
      }

      .help-dot:hover,
      .help-dot:focus-visible {
        border-color: var(--tpi-primary);
        color: var(--tpi-text);
      }

      .help-dot:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }

      /* The right of the header: the time, the save status and the view. */
      .header-side {
        display: flex;
        flex-wrap: wrap;
        gap: 0.75rem 1rem;
        align-items: center;
        justify-content: flex-end;
      }

      .visually-hidden {
        position: absolute;
        width: 1px;
        height: 1px;
        overflow: hidden;
        clip-path: inset(50%);
        white-space: nowrap;
      }

      /* The eye of the time, crossed out while the time is hidden. */
      .eye-icon {
        position: relative;
        display: inline-flex;
      }

      .eye-toggle.is-off .eye-icon::after {
        position: absolute;
        inset: 50% 15%;
        height: 2px;
        border-radius: 1px;
        background: currentcolor;
        transform: rotate(-35deg);
        content: '';
      }

      /*
       * The classic attempt: the questions' rail on the left, always open and of a fixed width, and
       * the question beside it. It fills the height of the page; nothing in it changes its size.
       */
      .stage {
        display: grid;
        grid-row: 2;
        grid-template-columns: 13rem minmax(0, 1fr);
        gap: 1.5rem;
        min-height: 0;
      }

      /* The rail scrolls on its own when there are many questions. */
      .stage-nav {
        min-height: 0;
        overflow-y: auto;
        overscroll-behavior: contain;
        padding-inline-end: 1rem;
        border-inline-end: 1px solid var(--tpi-border);
        scrollbar-gutter: stable;
      }

      .stage-question {
        min-width: 0;
        min-height: 0;
      }

      /* Narrow screens: the numbers go in a strip above the question. */
      @media (width < 768px) {
        .stage {
          grid-template-columns: minmax(0, 1fr);
          grid-template-rows: auto minmax(0, 1fr);
          gap: 0.75rem;
        }

        .stage-nav {
          overflow: visible;
          padding-inline-end: 0;
          border-inline-end: 0;
          scrollbar-gutter: auto;
        }
      }

      .attempt-footer {
        display: grid;
        gap: 0.75rem;
        justify-items: start;
      }

      .attempt-footer:empty {
        display: none;
      }

      /*
       * The summary of the challenge starts right under the header and fills what is left of the
       * page: it takes the second row of the page grid whatever empty element comes before it (the
       * kept-mounted page loading would otherwise push it down to a third row, leaving a gap), and
       * the summary inside grows to the bottom, where its actions follow. The room at the end keeps
       * the pressed button (the kit nudges it down) inside the page: at the bottom edge it would
       * overflow the page and flash its scrollbar on every click.
       */
      .attempt-detail {
        display: flex;
        flex-direction: column;
        grid-row: 2;
        gap: 1rem;
        min-height: 0;
        padding-block-end: 0.25rem;
      }

      .attempt-detail > app-attempt-summary {
        flex: 1 1 auto;
      }

      /* The item recap fills the height left, so its action sits on the bottom edge. */
      .attempt-detail.item-recap-open {
        display: grid;
        grid-template-rows: 1fr auto;
        align-content: start;
      }

      .attempt-detail:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 0.25rem;
      }

      .attempt-page.wide .attempt-detail {
        padding: 1.5rem;
      }

      .item-recap-actions {
        display: flex;
        justify-content: flex-end;
      }

      /*
       * HU97: the view picker, in a modal. Its backdrop is a dark veil at 45% (the kit's blur stays)
       * so the page behind, which shows what each option gives, can be seen through it.
       */
      .mode-modal {
        --tpi-overlay: color-mix(in srgb, black 45%, transparent);
        /*
         * The arcade behind the picker sizes its scene to the window with these variables, which
         * the modal inherits: the picker's own previews keep the walkway's default size instead.
         */
        --walk-height: initial;
        --walk-frame: initial;
        --walk-chrome: initial;
        --walk-ratio: initial;
      }

      .mode-choice-hint {
        margin: 0;
        color: var(--tpi-text-secondary);
      }

      /* What is missing, under the delivery confirmation's warning. */
      .unanswered {
        margin: 0.75rem 0 0;
        font-weight: 600;
      }

      /* The delivery on its way and done: a spinner, then the green tick, in the middle of the page. */
      .delivery-status {
        display: grid;
        min-height: 60vh;
        place-content: center;
        justify-items: center;
        gap: 1rem;
        text-align: center;
      }

      /* Nothing on its way: out of the page grid and with no size, so it takes no row and covers nothing. */
      .delivery-status-idle {
        position: absolute;
        min-height: 0;
        gap: 0;
      }

      .delivery-status-message {
        display: grid;
        justify-items: center;
        gap: 1rem;
      }

      .delivery-status p {
        margin: 0;
        color: var(--tpi-text);
        font-weight: 600;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptPageComponent {
  readonly navigationOrigin = inject(NavigationHistoryService).challengeOrigin;

  protected readonly reviewHelp = PRACTICAL_REVIEW_HELP_TOPICS.review;
  private readonly attempts = inject(StudentAttemptService);
  private readonly integrity = inject(IntegrityTelemetryService);
  private readonly lifeOutcomeService = inject(AttemptLifeOutcomeService);

  /** Broadcasts a roadmap progress refresh once the attempt is delivered. */
  private readonly syncChannel = inject(SyncChannelService);

  /** The student's pet, which plays them in the arcade modes (roadmap, spike). */
  protected readonly pets = inject(StudentPetService);

  /** The challenge's roadmap world, which gives the arcade scene (roadmap, spike). */
  protected readonly worlds = inject(ChallengeWorldService);

  /** The attempt the engine opened, bound from `/attempts/:attemptId`. */
  readonly attemptId = input.required<string>();

  /** The questions and the saved draft. */
  readonly view = signal<StudentContent | null>(null);

  /**
   * HU102: the computer's clock when the view arrived, so the timer pairs it with the view's
   * `serverTime`. The timer is created again when the mode changes (it moves into the scene) and
   * without this it would take the server's time as current and start the count over.
   */
  readonly viewReceivedAt = signal<number | null>(null);

  /** The title of the challenge, from the engine; null until it arrives or when it does not. */
  readonly challengeTitle = signal<string | null>(null);

  /** The student's attempts of this challenge in this course, in order; empty until the engine lists them. */
  private readonly listedAttempts = signal<readonly ChallengeAttemptRef[]>([]);

  /** How many attempts of the challenge the student used and has left; null while it is unknown. */
  readonly challengeProgress = signal<ChallengeProgress | null>(null);

  /** The number of this attempt in the engine's list, for when Motor does not say it. */
  readonly listedAttemptNumber = computed(
    () =>
      this.listedAttempts().find(item => item.attemptId === this.attemptId())?.attemptNumber ??
      null,
  );

  /**
   * The attempt navigation of the header of a finished attempt: this attempt's number and, when
   * the engine lists the attempts of the challenge, the links to the one before and the one after
   * (null at the ends). Null when the number is unknown, so the header shows no pill at all.
   */
  protected readonly attemptNavigation = computed(() => {
    const step = this.reward();
    const motorNumber =
      step?.kind === 'settled' || step?.kind === 'nothing' || step?.kind === 'timeout'
        ? (step.facts?.attemptNumber ?? null)
        : null;
    const number = motorNumber ?? this.listedAttemptNumber();
    if (number === null) return null;
    const attempts = this.listedAttempts();
    const index = attempts.findIndex(item => item.attemptId === this.attemptId());
    const url = this.router.url.split('?')[0];
    const link = (id: string | undefined): string | null =>
      id ? url.replace(encodeURIComponent(this.attemptId()), encodeURIComponent(id)) : null;
    return {
      number,
      linked: index >= 0,
      previous: index > 0 ? link(attempts[index - 1]?.attemptId) : null,
      next: index >= 0 ? link(attempts[index + 1]?.attemptId) : null,
    };
  });

  /** The heading of the page: the challenge's own title, or a generic one while there is none. */
  readonly title = computed(() =>
    this.practice()
      ? this.i18n.t('theoretical.attempt.practice.title')
      : (this.challengeTitle() ?? this.i18n.t('theoretical.attempt.header.title')),
  );

  /** Whether and how the attempt was submitted. */
  readonly result = signal<AttemptResult | null>(null);

  private readonly lifeOutcomeNonce = signal(0);
  // Rollout fallback while Motor economic-breakdown flag is off; remove once flag is on everywhere.
  private resolveLegacyLifeOutcomeFallback(): { attemptId: string; nonce: number } | undefined {
    const result = this.result();
    const reward = this.reward();
    if (!result || this.local()) {
      return undefined;
    }
    if (result.attemptId !== this.attemptId() || result.status === 'OPEN') {
      return undefined;
    }
    if (awaitsManualCorrection(result, this.attemptId())) {
      return undefined;
    }
    if (!reward || !('legacyFallback' in reward) || !reward.legacyFallback) {
      return undefined;
    }
    return { attemptId: this.attemptId(), nonce: this.lifeOutcomeNonce() };
  }
  readonly lifeOutcome = rxResource({
    params: () => this.resolveLegacyLifeOutcomeFallback(),
    stream: ({ params }) => this.lifeOutcomeService.resolve(params.attemptId),
  });
  readonly lifeGateLoading = computed(() => {
    const result = this.result();
    if (
      this.local() ||
      !result ||
      (result.attemptId === this.attemptId() && result.status === 'OPEN') ||
      !result.submitted ||
      (result.status !== 'GRADED' && result.status !== 'UNDER_REVIEW') ||
      awaitsManualCorrection(result, this.attemptId())
    ) {
      return false;
    }
    const reward = this.reward();
    if (!reward || reward.kind === 'correcting' || reward.kind === 'settling') {
      return true;
    }
    if ('legacyFallback' in reward && reward.legacyFallback) {
      return this.lifeOutcome.isLoading();
    }
    return false;
  });
  readonly resolvedLifeOutcome = computed<AttemptLifeOutcomeState | null>(() => {
    const reward = this.reward();
    if (reward && 'lifeOutcomeState' in reward && reward.lifeOutcomeState) {
      return reward.lifeOutcomeState;
    }
    if (reward && 'legacyFallback' in reward && reward.legacyFallback) {
      return this.lifeOutcome.hasValue() ? (this.lifeOutcome.value() ?? null) : null;
    }
    return null;
  });
  readonly feedbackConfirmed = computed(
    () =>
      this.local() ||
      !this.result() ||
      (this.result()?.attemptId === this.attemptId() && this.result()?.status === 'OPEN') ||
      !this.result()?.submitted ||
      (this.result()?.status !== 'GRADED' && this.result()?.status !== 'UNDER_REVIEW') ||
      // Motor decides the lives only once the professor grades, so it answers PENDING all along the
      // review: waiting for it would hide the "under review" state (and stall the arcade's ending)
      // until then. The gate applies again when the attempt turns GRADED.
      awaitsManualCorrection(this.result(), this.attemptId()) ||
      this.reward()?.kind === 'pending-manual' ||
      (!this.lifeGateLoading() && this.resolvedLifeOutcome()?.kind === 'confirmed'),
  );
  readonly confirmedReward = computed<AttemptSettlementStep | null>(() => {
    const reward = this.reward();
    if (!reward || !this.feedbackConfirmed() || this.local()) return this.local() ? reward : null;
    const outcome = this.resolvedLifeOutcome();
    if (outcome?.kind !== 'confirmed') return null;
    if (
      reward.kind === 'settled' &&
      (reward.breakdownSource === 'ACCOUNTING' || reward.breakdownSource === 'PENDING_CLOSURE')
    ) {
      return reward;
    }
    if (reward.kind === 'settled' && outcome.lifeDelta === null) {
      return {
        kind: 'timeout',
        // `unknown` is only UNVERIFIED: a final result with no lives data, nothing left to wait for.
        reason: outcome.outcome === 'unknown' ? 'unverified' : undefined,
        facts: reward.facts,
        verdict: reward.verdict,
        lifeOutcome: rewardLifeOutcome(outcome.outcome, outcome.reason),
        livesNow: reward.livesNow,
        maxLives: reward.maxLives,
        coins: reward.coins ?? undefined,
        xp: reward.xp,
      };
    }
    if (reward.kind === 'settled' && outcome.lifeDelta !== null) {
      return {
        ...reward,
        lives: outcome.lifeDelta,
        lifeOutcome: rewardLifeOutcome(outcome.outcome, outcome.reason),
      };
    }
    if (reward.kind === 'nothing' || reward.kind === 'timeout') {
      return { ...reward, lifeOutcome: rewardLifeOutcome(outcome.outcome, outcome.reason) };
    }
    return reward;
  });
  /** A failed read can be retried; a settled-but-unusable state (e.g. forbidden) cannot change. */
  readonly canRetryLife = computed(() => {
    const outcome = this.resolvedLifeOutcome();
    return outcome ? canRetryLifeOutcome(outcome) : true;
  });
  readonly lifeRetryLabelKey = computed(() => lifeOutcomeRetryLabelKey(this.resolvedLifeOutcome()));
  readonly lifePendingTitleKey = computed(() =>
    this.lifeGateLoading() || this.reward()?.kind === 'pending-manual'
      ? 'practicalReview.states.lifePending.title'
      : lifeOutcomePendingTitleKey(this.resolvedLifeOutcome()),
  );
  readonly lifePendingBodyKey = computed(() =>
    this.reward()?.kind === 'pending-manual'
      ? 'attemptResult.reward.pendingManual'
      : lifeOutcomePendingBodyKey(this.resolvedLifeOutcome()),
  );
  retryLifeOutcome(): void {
    const reward = this.reward();
    if (reward && 'legacyFallback' in reward && reward.legacyFallback) {
      this.lifeOutcomeNonce.update(value => value + 1);
      return;
    }
    this.startReward(this.attemptId(), { deliveredAt: this.result()?.submittedAt ?? null });
    // A local attempt belongs to no course of the backend: its items never come from accounting.
    if (this.local()) return undefined;
  }

  private readonly settlement = inject(AttemptSettlementService);

  /**
   * What the delivery changed in the student's account, as the settlement reports it. Null until
   * the attempt was delivered in this page, and when the challenge has no course to read it from.
   */
  readonly reward = signal<AttemptSettlementStep | null>(null);

  /** Course passed by the roadmap when it opened this attempt. */
  readonly courseId = signal<string | undefined>(undefined);
  /**
   * The items column of the summary: derived from the shared economic breakdown when enabled, or
   * from Motor's `reservedItems` / `consumedItemIds` on the legacy rollout fallback.
   */
  readonly attemptItems = computed<AttemptItemsView | null>(() => {
    // Under review nothing is spent yet: the items stay reserved until the professor grades.
    if (this.result()?.status === 'UNDER_REVIEW') {
      return { consumed: [], pending: true, awaitingReview: true };
    }
    // The correction ran out with no grade: the reservation is released, nothing was spent.
    if (this.result()?.status === 'CORRECTION_EXPIRED') {
      return { consumed: [], pending: false };
    }
    const step = this.reward();
    if (
      step &&
      (step.kind === 'settled' || step.kind === 'nothing' || step.kind === 'timeout') &&
      step.itemsStatus
    ) {
      if (step.itemsStatus === 'PENDING') {
        return { consumed: [], pending: true };
      }
      if (step.itemsStatus === 'UNKNOWN') {
        // No list to draw: the views say "not verifiable" from the status, never "unavailable".
        return null;
      }
      return {
        pending: false,
        consumed: spentBreakdownItems(step.breakdownItems).map(item => ({
          id: item.itemInstanceId,
          effect: item.itemEffect ?? '',
          name: item.itemName,
          art: itemArt(item.itemType ?? undefined, item.maxCharges ?? undefined, {
            shape: item.iconShape ?? undefined,
            variant: item.iconVariant ?? undefined,
          }),
          remainingUses: item.remainingUsesAfter,
          maxCharges: item.maxCharges,
        })),
      };
    }
    if (step && 'legacyItems' in step && step.legacyItems) {
      return step.legacyItems;
    }
    return null;
  });
  /**
   * The items are still being read: the correction or the movements run, or a delivered attempt has
   * no final answer yet. A local attempt has no accounting to wait for.
   */
  readonly itemsLoading = computed(() => {
    const kind = this.reward()?.kind;
    if (kind === 'correcting' || kind === 'settling') return true;
    const final = kind === 'settled' || kind === 'nothing' || kind === 'timeout';
    return !this.local() && this.result()?.submitted === true && !final;
  });
  /** The attempt was finished on this visit (handed in, or closed by the engine at the deadline). */
  private readonly finishedHere = signal(false);
  /** Fresh-submission item recap derived directly from the shared settlement without extra reads. */
  readonly itemRecapItems = computed<AttemptItemRecapItem[]>(() => {
    const step = this.reward();
    if (!step) return [];
    const bonusXp =
      'experienceBreakdown' in step
        ? (step.experienceBreakdown?.modifiers?.find(m => m.type === 'ITEM_XP_BOOST')?.bonusXp ??
          null)
        : null;
    const noGain = noGainOf(step);
    if (
      (step.kind === 'settled' || step.kind === 'nothing' || step.kind === 'timeout') &&
      step.itemsStatus
    ) {
      if (step.itemsStatus === 'UNKNOWN') return [];
      return (step.breakdownItems ?? []).map(item => ({
        id: item.itemInstanceId,
        effect: item.itemEffect ?? '',
        kind: ITEM_RECAP_KINDS[item.itemEffect ?? ''] ?? 'chest',
        used: item.netChargesSpent > 0,
        pending: step.itemsStatus === 'PENDING' && item.netChargesSpent <= 0,
        remainingUses: item.remainingUsesAfter,
        maxCharges: item.maxCharges,
        bonusXp: item.itemEffect === 'BOOST_XP' ? bonusXp : null,
        name: item.itemName,
        noGain: item.netChargesSpent > 0 && noGain(item.itemEffect ?? ''),
      }));
    }
    if ('legacyItems' in step && step.legacyItems) {
      const { consumed, kept = [] } = step.legacyItems;
      // The items it entered with: the ones it spent, then the ones it kept (a shield that did not
      // have to absorb a failure), as the recap of the economic breakdown lists them.
      return [
        ...consumed.map(item => ({ item, used: true })),
        ...kept.map(item => ({ item, used: false })),
      ].map(({ item, used }) => ({
        id: item.id,
        effect: item.effect,
        kind: ITEM_RECAP_KINDS[item.effect] ?? 'chest',
        used,
        pending: false,
        remainingUses: item.remainingUses,
        maxCharges: item.maxCharges,
        bonusXp: item.effect === 'BOOST_XP' && used ? bonusXp : null,
        name: item.name,
        noGain: used && noGain(item.effect),
      }));
    }
    return [];
  });
  /**
   * While the attempt loads or the delivery is on its way, the page shows only its title and the
   * spinner: nothing else to press.
   */
  readonly preparing = computed(() => this.loading() || this.delivering());
  /** The delivery is in and the spinner ran its least. */
  private readonly deliveryArrived = signal(false);
  /** The student left the items recap for the summary of the attempt. */
  private readonly recapSeen = signal(false);
  /**
   * A professor graded the attempt after it was delivered and the student has not seen what its
   * items did: the recap is owed, here or the next time the attempt opens, until it is seen.
   */
  private readonly recapOwed = signal(false);
  /** With items, the attempt's page first is their recap; "Ver resumen" goes on from it. */
  readonly showItemRecap = computed(
    () =>
      (this.finishedHere() || this.recapOwed()) &&
      !this.recapSeen() &&
      this.itemRecapItems().length > 0,
  );

  readonly attemptClosed = computed(() => (this.result()?.status ?? 'OPEN') !== 'OPEN');

  /** Current answers, by question version. */
  readonly answers = signal<Record<number, unknown>>({});

  readonly loading = signal(true);
  readonly loadError = signal<string | null>(null);
  readonly saveState = signal<SaveState>('idle');
  readonly savedAt = signal<string | null>(null);
  /** Where the delivery stands (confirmation, animation, result); the arcade shares it. */
  readonly delivery = signal<DeliveryStep>('idle');
  /** A sequential student moved on past a question with no answer: waiting for the confirmation. */
  readonly forwardSkipPending = signal(false);

  /** The tab of a graded attempt's result: what it earned ("reward") or its answers ("review"). */
  readonly outcomeTab = signal<string>('reward');

  /** Whether the review tab was opened: it mounts the first time and stays, hidden, after that. */
  readonly reviewOpened = signal(false);

  /**
   * Shows a tab of the result.
   * @param id `reward` or `review`
   */
  selectOutcomeTab(id: string): void {
    this.outcomeTab.set(id);
    if (id === 'review') this.reviewOpened.set(true);
  }

  /** The two tabs of the result, in the language of the interface. */
  readonly outcomeTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'reward', label: this.i18n.t('practicalReview.tabs.summary.title') },
      { id: 'review', label: this.i18n.t('theoretical.attempt.resultTabs.review') },
    ];
  });
  readonly submitting = signal(false);
  readonly submitError = signal<string | null>(null);
  readonly saveError = signal<string | null>(null);
  /** Whether the save failure can pass by itself, so trying again makes sense («Reintentar»). */
  readonly saveRetryable = signal(false);

  /**
   * Questions whose answer is fixed, by question version. Only used in `FORWARD_ONLY`: the draft
   * sends these answers and no others, and the back refuses to change them. A saved answer was
   * fixed already, so a reload rebuilds this from the draft.
   */
  readonly committed = signal<ReadonlySet<number>>(new Set());

  /** The question the player reached on the walkway, from 0: the classic view opens on it (HU97). */
  readonly arcadeIndex = signal(0);

  /** The view the student picked when the attempt opened; null until they do (HU97). */
  readonly chosenMode = signal<ChosenMode>(null);

  /**
   * The card selected in the picker, before the student starts: it begins on the last view the
   * student used in any attempt, and on the classic one the first time (HU97).
   */
  readonly pendingMode = signal<PresentationMode>('CLASSIC');

  /** Whether this is a local test attempt, graded in the front. */
  readonly dev = computed(() => isDevAttempt(this.attemptId()));

  /** Whether this is the practice quiz: shipped to production, graded in the front, counts for nothing. */
  readonly practice = computed(() => isPracticeAttempt(this.attemptId()));

  /** Whether the attempt is local (a test attempt or the practice): it never calls the backend. */
  readonly local = computed(() => this.dev() || this.practice());

  /** The key of the restart button: the practice's own wording, or the test attempts' one. */
  readonly restartLabel = computed(() =>
    this.practice() ? 'theoretical.attempt.practice.restart' : 'theoretical.attempt.dev.restart',
  );

  /** The language the practice quiz was loaded in: its key follows it, so a change in the middle does not break grading. */
  private practiceLang: LangCode = DEFAULT_LANG;

  /** The question the student is on in the classic view of a free navigation, from 0. */
  readonly freeStep = signal(0);

  /** Whether the time shows; the student can hide it with the eye and it keeps counting. */
  readonly timerShown = signal(true);

  /**
   * Whether the classic stage (the questions' rail and the question) is on screen. While the
   * student picks the view it is on screen too, behind the picker, where it is inert.
   */
  readonly stageShown = computed(
    () =>
      !this.shownArcade() &&
      !this.loading() &&
      !!this.currentQuestion() &&
      !this.submitted() &&
      !this.waitingForEngine() &&
      !this.closedByEngine() &&
      !this.delivering(),
  );

  /**
   * The failed save or delivery that the stage shows in the bar of the question, where it takes no
   * room from the layout. A failed delivery is the one that matters most, so it goes first.
   */
  readonly stageNotice = computed(() => this.submitError() ?? this.saveError());

  /** Whether the delivery is on its way or just done, with its status on screen. */
  readonly delivering = computed(() => {
    const step = this.delivery();
    return step === 'sending' || step === 'sent';
  });

  /** Bumped by "Jugar de nuevo", to start the walkway over. */
  readonly run = signal(0);

  /** Whether roadmap answered (or the wait ran out) for the world and the pet the walkway draws. */
  readonly sceneReady = signal(true);

  /** Counts the scene loads, so a load that a newer one has overtaken does not show the scene. */
  private sceneLoad = 0;
  /** The art lists this page has downloaded (joined), so showing them again does not wait. */
  private readonly artLoaded = new Set<string>();
  /** The downloads still running, by their art list, so one list is downloaded once. */
  private readonly artLoading = new Map<string, Promise<void>>();

  /**
   * Whether the detail per question shows: when the student asked for it ("Ver mis respuestas"),
   * and from the start in an attempt that was already submitted when the page opened.
   */
  readonly showDetail = signal(false);

  private readonly detailBox = viewChild<ElementRef<HTMLElement>>('detail');

  /** The closing screen of the deadline (HU102), focused once it shows. */
  private readonly deadlineClosureBox = viewChild(AttemptDeadlineClosureComponent);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  private readonly destroyRef = inject(DestroyRef);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly breadcrumbs = inject(BreadcrumbService);
  private readonly courses = inject(CoursesService);

  /**
   * The cohort this attempt belongs to: from the route (`?courseId=`), or from Motor's attempt
   * summary once settlement answers. Drives course breadcrumbs and navigation independently of
   * Accounting inventory reads (which are suppressed on result paths).
   */
  readonly courseCohortId = computed(() => {
    const fromRoute = this.courseId();
    if (fromRoute) return fromRoute;
    const step = this.reward();
    if (step && (step.kind === 'settled' || step.kind === 'nothing' || step.kind === 'timeout')) {
      return step.facts?.courseId ?? undefined;
    }
    return undefined;
  });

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
      crumbs.push({
        label: this.i18n.t('myAttempts.title'),
        path: `/courses/${encodeURIComponent(courseId)}/progress/attempts`,
      });
      return crumbs;
    }
    return [{ label: this.i18n.t('myAttempts.title'), path: '/attempts' }];
  });
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  /**
   * Where the attempt offers to go back, from what its entry point provided: the course page that
   * opened it, or the world of the roadmap. Null when the origin is unknown.
   */
  get returnLink(): AttemptReturnLink | null {
    // The practice quiz has no world to go back to, even when it is opened from a course
    // (`?courseId=`): its way back is the course page itself (see `attemptsLink`).
    if (this.practice()) return null;
    return attemptReturnLink(this.router, this.router.url, this.route.snapshot.queryParamMap);
  }

  /**
   * Name of that place. The student reads «Volver al roadmap» when the world opened the attempt and
   * «Volver al curso» when the list did: the same button never sends them to the other view.
   */
  get backLabelKey(): string {
    return this.returnLink?.kind === 'course'
      ? 'theoretical.attempt.header.backToCourse'
      : 'theoretical.attempt.header.backToRoadmap';
  }

  /**
   * Course the attempt was opened from, when the entry point provided it. Read from the route as it
   * changes: moving to another attempt keeps this page and may change its query.
   */
  protected readonly entryCourseId = toSignal(
    this.route.queryParamMap.pipe(map(query => query.get('courseId'))),
    { requireSync: true },
  );

  /** The onboarding tour opened this quiz (`?tour=1`): it announces the end and leads back. */
  private readonly fromTour = toSignal(
    this.route.queryParamMap.pipe(map(query => query.get('tour') === '1')),
    { requireSync: true },
  );
  private tourAnnounced = false;
  private readonly tourState = inject(StudentTourState);

  /** The course the attempt belongs to: where a finished attempt goes back to. */
  protected readonly courseLink = computed(() => {
    const courseId = this.entryCourseId();
    return courseId ? `/courses/${encodeURIComponent(courseId)}/general` : null;
  });

  /** "Mis intentos": the course's list when the attempt came from a course, or else the student's own. */
  protected readonly attemptsLink = computed(() => {
    // The practice quiz has no list of attempts behind it: it goes back to the course it was
    // opened from (the onboarding tour does), or else home.
    if (this.practice()) return this.courseLink() ?? '/dashboard';
    const courseId = this.courseCohortId();
    return courseId ? `/courses/${encodeURIComponent(courseId)}/progress/attempts` : '/attempts';
  });

  /** The label of the way back from a closed attempt: the course or home for the practice quiz. */
  protected readonly attemptsBackKey = computed(() => {
    if (!this.practice()) return 'theoretical.attempt.review.backToAttempts';
    return this.courseLink()
      ? 'theoretical.attempt.practice.backCourse'
      : 'theoretical.attempt.practice.backHome';
  });

  /** The course's list opens filtered on this challenge. */
  protected readonly attemptsQuery = computed(() => {
    const challengeId = this.view()?.challengeId;
    return this.entryCourseId() && challengeId ? { challengeId } : null;
  });

  /**
   * Only here is the tour (and driver.js) loaded, by the state: a quiz that no tour opened never
   * pays for it.
   */
  private announceTourDone(): void {
    const course = this.entryCourseId();
    if (this.tourAnnounced || !course) return;
    this.tourAnnounced = true;
    this.tourState.announce('theoryDone', course);
  }

  /** Returns to the place the attempt came from, whichever view opened it. */
  backToRoadmap(): void {
    const target = this.returnLink?.target;
    if (target instanceof UrlTree) void this.router.navigateByUrl(target);
    else if (target) void this.router.navigate(target);
  }

  /** Leaves a delivered arcade attempt: to its course, or home when it is unknown. */
  leaveDelivered(): void {
    const courseLink = this.courseLink();
    if (courseLink) {
      void this.router.navigateByUrl(courseLink);
    } else {
      void this.router.navigate(['/dashboard']);
    }
  }

  /**
   * How each question went, once graded: the marks of the walkway's characters. An attempt under
   * review gets them too, so the arcade's ending starts (#2519), but every one waits with `…`, the
   * questions already corrected included: whether the challenge shows its results before it
   * closes is Motor's rule, and Motor answers nothing until the professor grades. The walkway must
   * not tell what the classic view and the review keep hidden (#2547).
   */
  readonly outcomes = computed<Record<number, QuestionOutcome> | null>(() => {
    const result = this.result();
    if (
      !this.feedbackConfirmed() ||
      (result?.status !== 'GRADED' && result?.status !== 'UNDER_REVIEW')
    ) {
      return null;
    }
    const underReview = result.status === 'UNDER_REVIEW';
    const outcomes: Record<number, QuestionOutcome> = {};
    for (const item of result.items) {
      outcomes[item.itemVersionId] = underReview ? 'pending' : reviewOutcomeOf(item);
    }
    return outcomes;
  });

  /**
   * The outcomes the walkway gets: none while the delivery status is up. They start its tour
   * back, and the tour must wait until the status goes away by itself or with "Ver resultado".
   */
  readonly walkwayOutcomes = computed(() => (this.delivery() === 'idle' ? this.outcomes() : null));

  /**
   * The key of each question by its version, once the attempt is graded in full: the arcade review
   * marks the right options with it. Null until the review answers with the keys revealed.
   */
  readonly answerKeys = signal<Record<number, unknown> | null>(null);

  /**
   * Whether the professor shows the correction, as the review says it. Null until the review
   * answers: the arcade then shows no mark, no score and no way to the answers, so a hidden
   * correction never shows for a moment.
   */
  readonly correctionVisible = signal<boolean | null>(null);

  /**
   * Whether the student can read the submitted answers, as the review says it: true too for an
   * attempt that did not pass, whose correction is withheld. Null until the review answers.
   */
  readonly submittedAnswersVisible = signal<boolean | null>(null);

  /** The verdict state of the last review read, so a confirmation reads a withheld review again. */
  private answerKeysReadConfirmed: boolean | null = null;

  /** The review read in flight, so a newer verdict state replaces it instead of racing it. */
  private answerKeysRequest: Subscription | null = null;

  /**
   * Reads what the review allows: whether the correction and the submitted answers show, and the
   * keys the back reveals when the correction ends (the arcade marks the options with them). A read
   * already made for the same verdict state is not repeated; a failed one may be tried again.
   * @param confirmed whether Motor already confirmed the verdict of the attempt
   */
  private loadAnswerKeys(confirmed: boolean): void {
    // A local attempt has no review to read from the back.
    if (this.answerKeys() !== null || this.local()) return;
    if (this.answerKeysReadConfirmed === confirmed) return;
    this.answerKeysReadConfirmed = confirmed;
    this.answerKeysRequest?.unsubscribe();
    this.answerKeysRequest = this.attempts
      .review(this.attemptId())
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: review => {
          this.correctionVisible.set(review.correctionVisible !== false);
          this.submittedAnswersVisible.set(
            review.submittedAnswersVisible ?? review.correctionVisible !== false,
          );
          // A withheld or hidden correction gets no keys here either, even when revealed.
          if (!review.answersRevealed || review.correctionVisible === false) return;
          this.reloadWithheldItems();
          const keys: Record<number, unknown> = {};
          for (const question of review.questions) {
            if (question.correctAnswer != null)
              keys[question.itemVersionId] = question.correctAnswer;
          }
          this.answerKeys.set(keys);
        },
        // Without the keys the review still opens, just without the marks; the next verdict state
        // reads it again.
        error: () => {
          this.answerKeysReadConfirmed = null;
        },
      });
  }

  /**
   * The result read before Motor confirmed a pass came without its points per question; once the
   * review sends the correction, the result is read again so the walkway gets its outcomes.
   */
  private reloadWithheldItems(): void {
    const current = this.result();
    if (!current || current.items.length > 0 || (this.view()?.questions.length ?? 0) === 0) return;
    const attemptId = this.attemptId();
    // error-toast-exempt: background refresh; the grade already shown stays.
    this.attempts
      .result(attemptId)
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => {
          if (attemptId === this.attemptId()) this.result.set(result);
        },
        error: () => undefined,
      });
  }

  /** Whether the arcade view is offered at all (HU97). */
  private readonly arcadeEnabled = inject(ARCADE_ENABLED);

  /**
   * Whether the student still has to pick how to play: the view is the student's to choose, so
   * the attempt opens on the picker, once, and the questions come after (HU97).
   */
  readonly needsModeChoice = computed(
    () =>
      this.arcadeEnabled &&
      !this.loading() &&
      this.view() !== null &&
      !this.submitted() &&
      this.chosenMode() === null &&
      !this.deadlineLocked(),
  );

  /**
   * Whether the student can switch views: while answering, after the first pick (HU97), and also
   * once the attempt is delivered, to review it in the arcade or in the list whichever view it
   * was played in. Not while the delivery plays (the plane, the tick, the walkway's run): the view
   * would be torn down in the middle of it.
   */
  readonly canSwitchMode = computed(
    () =>
      this.arcadeEnabled &&
      (this.chosenMode() !== null || this.submitted()) &&
      (!this.submitted() || this.delivery() === 'idle'),
  );

  /** The two views of the mode control, in the language of the page (HU97). */
  readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'CLASSIC', label: this.i18n.t('theoretical.attempt.modeSwitch.classic') },
      {
        value: 'ARCADE',
        label: this.i18n.t('theoretical.attempt.modeSwitch.arcade'),
      },
    ];
  });

  /** Whether the walkway is shown: the student picked the arcade view (HU97). */
  readonly arcade = computed(() => this.arcadeEnabled && this.chosenMode() === 'ARCADE');

  /**
   * Whether the page is drawn as the arcade: when the student plays it and, while they still choose,
   * when the option marked in the picker is the arcade, so the page behind the picker is a live
   * picture of that option (HU97). Everything that is about the pick itself reads {@link arcade}.
   */
  readonly shownArcade = computed(
    () => this.arcade() || (this.needsModeChoice() && this.pendingMode() === 'ARCADE'),
  );

  /** Whether the answers are fixed once the student moves past them (HU74). */
  readonly forward = computed(() => this.view()?.navigation === 'FORWARD_ONLY');

  /**
   * The index of the question the student is on in the classic `FORWARD_ONLY` list: the first one
   * not fixed yet, or the last one when all are.
   */
  readonly forwardStep = computed(() => {
    const questions = this.view()?.questions ?? [];
    const first = questions.findIndex(question => !this.committed().has(question.itemVersionId));
    return first === -1 ? Math.max(questions.length - 1, 0) : first;
  });

  /**
   * The indexes, on the walkway, of the questions already fixed. The walkway is created again when
   * the student comes back from the list or reloads, so it gets them to keep those characters locked.
   */
  readonly lockedQuestions = computed<ReadonlySet<number>>(() => {
    const questions = this.view()?.questions ?? [];
    return new Set(
      questions.flatMap((question, index) =>
        this.committed().has(question.itemVersionId) ? [index] : [],
      ),
    );
  });

  /**
   * The question on screen in the classic view, from 0. Always one: in `FORWARD_ONLY` the first one
   * not fixed yet, otherwise the one the student moved to with "Continuar" and "Volver".
   */
  readonly currentIndex = computed(() => {
    const last = Math.max((this.view()?.questions.length ?? 1) - 1, 0);
    const index = this.forward() ? this.forwardStep() : this.freeStep();
    return Math.min(Math.max(index, 0), last);
  });

  /** The question on screen in the classic view, or undefined while nothing is loaded. */
  readonly currentQuestion = computed(() => this.view()?.questions[this.currentIndex()]);

  /** Whether "Volver" shows: free navigation only, and not on the first question (HU74). */
  readonly canGoBack = computed(() => !this.forward() && this.currentIndex() > 0);

  /**
   * Whether "Entregar" is enabled in the classic view. A sequential (`FORWARD_ONLY`) attempt only
   * once the student went through every question, that is, reached the last one; a free one always.
   */
  readonly canDeliver = computed(
    () =>
      !this.forward() ||
      this.currentIndex() >= Math.max((this.view()?.questions.length ?? 1) - 1, 0),
  );

  /** The side grid: whether each question has its whole answer and whether it is fixed. */
  readonly navItems = computed<AttemptNavItem[]>(() =>
    (this.view()?.questions ?? []).map(question => ({
      answered: isQuestionAnswered(question, this.answers()[question.itemVersionId]),
      fixed: this.isFixed(question.itemVersionId),
    })),
  );

  /** How many questions have no whole answer, for the warning before delivering. */
  readonly unanswered = computed(() =>
    unansweredCount(this.view()?.questions ?? [], this.answers()),
  );

  /** H-59: no question has an answer, so the delivery warns that the attempt would go out empty. */
  readonly noneAnswered = computed(() => {
    const total = this.view()?.questions.length ?? 0;
    return total > 0 && this.unanswered() === total;
  });

  /** The grade as the walkway's sign shows it, such as `60,00 / 100`; null until it is graded. */
  readonly gradeLabel = computed(() => {
    const result = this.result();
    if (!this.feedbackConfirmed() || result?.status !== 'GRADED') {
      return null;
    }
    const scale = gradeScaleOf(result.gradeScale);
    // N-05: the grade Motor kept (rounded as the challenge says) once the settlement brings it,
    // only while it is the rounding of ours: after a rectification it may be stale.
    const step = this.reward();
    const official =
      step && 'facts' in step && step.facts ? (step.facts.officialScore ?? null) : null;
    const shown = shownGradeOf(official, result.grade) ?? 0;
    return `${formatInScale(shown, scale, this.i18n.locale())} / ${scale}`;
  });

  /**
   * Whether the arcade shows the wait for the lives over its scene: a delivered grade whose life
   * outcome ended unconfirmed (timeout, error, unavailable). Until then the walkway gets no outcomes
   * and its ending does not start, and the arcade has no detail under the scene to say why.
   */
  readonly arcadeLifeWait = computed(
    () =>
      this.shownArcade() &&
      this.delivery() === 'idle' &&
      this.result()?.status === 'GRADED' &&
      !this.feedbackConfirmed() &&
      !this.lifeGateLoading(),
  );

  /**
   * The result to show under the arcade walkway once submitted: the same as the classic view, the
   * recap of the items first and then the summary. While the student plays, only after "Ver
   * resumen" on the final sign, whose "Mostrar corrección" opens the answers over the scene; behind
   * the view picker, at once when there is no grade to wait for. An attempt opened again with no
   * grade and no review (its correction ran out, it closed with no answers) has no final sign to
   * lead there, so its detail shows at once. Null otherwise.
   */
  readonly arcadeDetail = computed(() => {
    const result = this.result();
    if (!result?.submitted || this.delivery() !== 'idle') {
      return null;
    }
    if (this.arcade()) {
      const signless =
        !this.finishedHere() && result.status !== 'GRADED' && result.status !== 'UNDER_REVIEW';
      return this.showDetail() || signless ? result : null;
    }
    return this.showDetail() || result.status !== 'GRADED' ? result : null;
  });

  /** The scale the student reads the points in (HU71); 100 until the view arrives. */
  readonly gradeScale = computed(() => gradeScaleOf(this.view()?.gradeScale));

  /** True once the attempt is frozen. */
  readonly submitted = computed(() => this.result()?.submitted ?? false);

  /**
   * Whether the student can still answer: only while the attempt is open. Once
   * the deadline passed the backend rejects new saves, although it still takes
   * the submission.
   */
  readonly canAnswer = computed(
    () => !this.loading() && !this.submitting() && this.result()?.status === 'OPEN',
  );

  /**
   * What the confirmation says when the deadline passed, instead of its usual note: what counts
   * is what was saved before it. Null while the student can still answer.
   */
  readonly lateNote = computed(() =>
    this.canAnswer() ? null : this.i18n.t('theoretical.attempt.confirm.noteLate'),
  );

  /**
   * Whether the save status shows: only once there is something to say (saving, saved, failed).
   * There is no "Sin cambios" badge.
   */
  readonly showSaveBadge = computed(
    // The practice quiz keeps its answers only in the page: "saved" would be a lie.
    () => this.canAnswer() && !!this.view() && this.saveState() !== 'idle' && !this.practice(),
  );

  /** Status badge text. */
  readonly saveLabel = computed(() => {
    this.i18n.lang();
    const savedAt = this.savedAt();
    switch (this.saveState()) {
      case 'pending':
      case 'saving':
        return this.i18n.t('theoretical.attempt.save.saving');
      case 'saved':
        return this.i18n.t('theoretical.attempt.save.saved', {
          time: savedAt ? this.regionalFormat.timeWithSeconds(savedAt) : '',
        });
      case 'error':
        return this.i18n.t('theoretical.attempt.save.failed');
      default:
        return this.i18n.t('theoretical.attempt.save.idle');
    }
  });

  /** Status badge tone. */
  readonly saveTone = computed(() => {
    const state = this.saveState();
    if (state === 'error') {
      return 'danger';
    }
    return state === 'saved' ? 'success' : 'gold';
  });

  private timer: ReturnType<typeof setTimeout> | undefined;
  /** The next automatic try of a failed autosave, and how many were made since the last success. */
  private retryTimer: ReturnType<typeof setTimeout> | undefined;
  private saveRetries = 0;

  /** The timer that moves the delivery from the plane to the tick and to the result. */
  private phaseTimer: ReturnType<typeof setTimeout> | undefined;

  /** When the delivery started, for the minimum time of the plane. */
  private sendingSince = 0;

  /** Bumped on every change, so a save that finishes late never hides a newer one. */
  private changes = 0;

  /** Cancels work belonging to the previous attempt, including a restart of a dev attempt. */
  private readonly attemptChanged = new Subject<void>();

  /** Whether the integrity capture runs for the attempt on screen (it waits for the view pick). */
  private integrityOn = false;
  private attemptEpoch = 0;

  /** One draft write at a time; delivery waits for it before sending the latest answers. */
  private draftSave: Observable<DraftSaved> | null = null;

  constructor() {
    this.breadcrumbs.bindParentCrumb(() => this.parentCrumb());
    this.destroyRef.onDestroy(() => {
      clearTimeout(this.timer);
      clearTimeout(this.retryTimer);
      clearTimeout(this.phaseTimer);
      this.integrity.stop();
    });
    effect(() => {
      const attemptId = this.attemptId();
      untracked(() => this.load(attemptId));
    });
    // The practice quiz the tour sent the student to is done: a card says so and takes them back.
    effect(() => {
      if (!this.practice() || !this.fromTour() || !this.submitted()) return;
      if (this.delivery() === 'sending') return;
      untracked(() => this.announceTourDone());
    });
    // The green tick comes once the delivery is in and the minimum spinner time has elapsed.
    effect(() => {
      if (!this.deliveryArrived() || this.delivery() !== 'sending') return;
      untracked(() => this.tickWhenReady());
    });
    // Under review the arcade already shows what was corrected, so it needs the review's visibility
    // too; without it the score and the detail stay hidden even when the professor shows them.
    // The back withholds the correction until Motor confirms a pass, so a read made before that
    // is repeated once the verdict is confirmed (`feedbackConfirmed`).
    // The classic summary needs it as well: it offers "Ver mis respuestas" only when the answers
    // show, and reads the result again once the correction is released.
    effect(() => {
      const status = this.result()?.status;
      const confirmed = this.feedbackConfirmed();
      if (status === 'GRADED' || status === 'UNDER_REVIEW') {
        untracked(() => this.loadAnswerKeys(confirmed));
      }
    });
    // The picker opens with the focus on its marked option; the kit's modal puts it on the dialog
    // first, so this waits one tick for the kit to finish.
    effect(() => {
      if (!this.needsModeChoice()) return;
      untracked(() =>
        afterNextRender(() => queueMicrotask(() => this.focusMarkedMode()), {
          injector: this.injector,
        }),
      );
    });
  }

  /**
   * Records an answer and schedules the autosave.
   * @param itemVersionId the question
   * @param response      the answer, or undefined to clear it
   */
  answer(itemVersionId: number, response: unknown): void {
    if (!this.canAnswer() || this.isFixed(itemVersionId)) {
      return;
    }
    this.answers.update(current => ({ ...current, [itemVersionId]: response }));
    this.scheduleSave();
  }

  /**
   * Whether an answer is fixed for good: only in `FORWARD_ONLY`, once the student moved past it.
   * @param itemVersionId the question
   * @returns true when the answer can no longer change
   */
  isFixed(itemVersionId: number): boolean {
    return this.forward() && this.committed().has(itemVersionId);
  }

  /**
   * The walkway fixed a question's answer (`FORWARD_ONLY`, by its index on the walkway).
   * @param index the question, from 0
   */
  fixAt(index: number): void {
    const question = this.view()?.questions[index];
    if (question) {
      this.fix(question.itemVersionId);
    }
  }

  /**
   * "Continuar" in the classic view. In `FORWARD_ONLY` it fixes the current question, which shows
   * the next one; in a free navigation it only moves to the next question.
   */
  next(): void {
    if (this.forward()) {
      const question = this.view()?.questions[this.forwardStep()];
      if (question && !isQuestionAnswered(question, this.answers()[question.itemVersionId])) {
        this.forwardSkipPending.set(true);
        return;
      }
      if (question) {
        this.fix(question.itemVersionId);
      }
      return;
    }
    const last = Math.max((this.view()?.questions.length ?? 1) - 1, 0);
    this.freeStep.set(Math.min(this.currentIndex() + 1, last));
  }

  /** "Avanzar igual" of the skip warning: fixes the unanswered question and moves on. */
  confirmForwardSkip(): void {
    this.forwardSkipPending.set(false);
    const question = this.view()?.questions[this.forwardStep()];
    if (question) {
      this.fix(question.itemVersionId);
    }
  }

  /** "Seguir respondiendo" of the skip warning: stays on the question. */
  cancelForwardSkip(): void {
    this.forwardSkipPending.set(false);
  }

  /**
   * A square of the side grid: jumps to that question. Only a free navigation moves this way; a
   * sequential one keeps going with "Continuar".
   * @param index the question, from 0
   */
  goTo(index: number): void {
    const last = Math.max((this.view()?.questions.length ?? 1) - 1, 0);
    if (!this.forward() && index >= 0 && index <= last) {
      this.freeStep.set(index);
    }
  }

  /** "Volver" in the classic view: only a free navigation has it (HU74). */
  back(): void {
    if (this.canGoBack()) {
      this.freeStep.set(this.currentIndex() - 1);
    }
  }

  /** "Entregar" on the last question: asks first, and tells how many are left unanswered. */
  askToSubmit(): void {
    if (this.deadlineLocked()) return;
    this.delivery.set('confirm');
  }

  /**
   * Enter goes on in the practice quiz, as «Siguiente» (or «Entregar», on the last question) does.
   * Only there: a real attempt can fix an answer when it moves on, so a key must not do it. And only
   * from where Enter has no other use: the page itself or an option, not a button, a field or an
   * ordering item, which keep their own Enter.
   * @param event the key press
   */
  protected onPracticeEnter(event: Event): void {
    const key = event as KeyboardEvent;
    if (!this.practice() || key.repeat || key.isComposing || key.defaultPrevented) return;
    if (!this.stageShown() || this.needsModeChoice() || this.submitted() || this.submitting())
      return;
    if (this.delivery() !== 'idle' || !this.canAnswer()) return;
    const target = key.target;
    // The page itself, or an option of the question: nothing else has Enter to itself here.
    const free =
      !(target instanceof HTMLElement) ||
      target === document.body ||
      (target instanceof HTMLInputElement &&
        (target.type === 'radio' || target.type === 'checkbox') &&
        target.closest('app-attempt-stepper') !== null);
    if (!free) return;
    key.preventDefault();
    const last = Math.max((this.view()?.questions.length ?? 1) - 1, 0);
    if (this.currentIndex() < last) this.next();
    else if (this.canDeliver()) this.askToSubmit();
  }

  /** "Seguir respondiendo": the student does not deliver yet. */
  cancelSubmit(): void {
    this.delivery.set('idle');
  }

  /**
   * The time is up: what is pending is saved and the attempt is submitted without asking. The
   * confirmation, if it was open, gives way to the delivery.
   *
   * HU102: when the engine closes the attempt itself (SUBMIT or CLOSE), the page does not submit
   * (the backend would reject it): it stops answering and waits for the engine's closure.
   */
  timeUp(): void {
    if (this.submitted()) return;
    // HU102: SUBMIT or CLOSE closes the attempt itself: the page locks first and then asks for the
    // closure, even when a delivery is on its way (that one finishes and is reconciled with it).
    if (engineClosesAtTimeUp(this.view()?.onTimeLimit)) {
      this.awaitEngineClosure();
      return;
    }
    if (this.submitting()) return;
    this.submit();
  }

  /**
   * HU102: the time is up and the engine closes the attempt (SUBMIT or CLOSE). The questions give
   * way to a notice of what happens, until the result says the attempt was closed.
   */
  readonly waitingForEngine = computed(
    () =>
      engineClosesAtTimeUp(this.view()?.onTimeLimit) &&
      (this.result()?.status === 'DEADLINE_PASSED' || this.engineClosing()),
  );

  /** HU102: set at zero, before the result comes back as DEADLINE_PASSED. */
  private readonly engineClosing = signal(false);

  /** HU102: the engine closed the attempt without a submission (CLOSE): the questions stay hidden. */
  readonly closedByEngine = computed(() => this.result()?.status === 'CLOSED_BY_ENGINE');

  /**
   * HU102: the page asked for the result for the whole wait and the engine has not closed the
   * attempt yet. The student is told so and can ask again.
   */
  readonly engineWaitTimedOut = signal(false);

  /**
   * HU102 (plazo): the time is up and the engine closes the attempt (SUBMIT or CLOSE, the policy it
   * closes with). From then on the page is the closing screen alone: no game, no questions, no clock,
   * no "Entregar", whatever the view and whatever the result says until the closure is known.
   */
  private readonly deadlineMode = signal<'SUBMIT' | 'CLOSE' | null>(null);

  /** Whether the time is up under SUBMIT or CLOSE: the page stops answering and waits for the closure. */
  readonly deadlineLocked = computed(() => this.deadlineMode() !== null);

  /** Whether the student asked for the summary of an attempt the engine closed at the deadline. */
  readonly deadlineSummaryOpen = signal(false);

  /** Which screen of the closure shows, or null while the attempt is not locked by the deadline. */
  readonly deadlineClosure = computed<DeadlineClosurePhase | null>(() => {
    const mode = this.deadlineMode();
    if (!mode) return null;
    const result = this.result();
    if (!result || result.status === 'OPEN' || result.status === 'DEADLINE_PASSED') {
      if (this.engineWaitTimedOut()) return 'confirming';
      return mode === 'CLOSE' ? 'closingClose' : 'closingSubmit';
    }
    if (!result.submitted) return 'closed';
    if (result.status === 'UNDER_REVIEW') return 'underReview';
    if (result.status === 'GRADED') return 'graded';
    if (result.status === 'NO_ANSWERS') return 'noAnswers';
    return 'delivered';
  });

  /** The one wait for the engine's closure of this attempt: a second one is not started. */
  private engineClosure: Subscription | undefined;

  /** The attempt whose settlement (what its delivery changed in the account) was started. */
  private settledAttempt: string | null = null;

  /** HU102: asks again for the engine's closure after the wait ran out. */
  retryEngineWait(): void {
    this.awaitEngineClosure();
  }

  /** Whether a read of the manual review watch is running. */
  private readonly manualReviewRead = signal(false);

  /**
   * A delivered attempt waiting for a teacher keeps its result open-ended: the correction can land
   * minutes later, on another screen. While the result says it is under review, the page reads it
   * again, so the grade appears without a reload, in either view. Once graded, what the attempt
   * changed in the account is read again and the recap of its items is owed, the same one a fresh
   * delivery shows. A tick does nothing once the status changes; a read still running skips it.
   */
  private readonly manualReviewWatch = pollEvery(
    () => {
      if (this.result()?.status !== 'UNDER_REVIEW' || this.deadlineLocked()) return;
      const attemptId = this.attemptId();
      this.manualReviewRead.set(true);
      // error-toast-exempt: a background read nobody asked for; the next tick asks again.
      this.attempts
        .result(attemptId)
        .pipe(
          takeUntilDestroyed(this.destroyRef),
          finalize(() => this.manualReviewRead.set(false)),
        )
        .subscribe({
          next: result => {
            if (attemptId === this.attemptId() && result.status !== this.result()?.status) {
              this.result.set(result);
              if (result.status === 'GRADED' && !this.local()) this.gradeArrived(attemptId);
            }
          },
          error: () => undefined,
        });
    },
    { intervalMs: MANUAL_REVIEW_POLL_MS, isBusy: () => this.manualReviewRead() },
  );

  /**
   * The professor graded the attempt while the page was open: the settlement runs again, now with
   * the grade (the first one ended waiting for the professor), and the recap of the items is owed
   * unless the student already saw it.
   * @param attemptId the attempt just graded
   */
  private gradeArrived(attemptId: string): void {
    this.recapSeen.set(false);
    this.recapOwed.set(!recapAlreadySeen(attemptId));
    this.startReward(attemptId);
  }

  /**
   * HU102: asks for the result every few seconds until the engine closes the attempt: with
   * SUBMIT it arrives graded (or under review) and the result shows in the page; with CLOSE it arrives
   * as CLOSED_BY_ENGINE. A failed request is skipped, the next one tries again. When the asking
   * runs out with the attempt still open, the page says so instead of waiting forever.
   */
  private awaitEngineClosure(): void {
    this.lockForDeadline(this.view()?.onTimeLimit === 'CLOSE' ? 'CLOSE' : 'SUBMIT');
    // One wait at a time: a wait still running answers the page; retrying starts it once it ran out.
    if (this.engineClosure && !this.engineClosure.closed) return;
    this.finishedHere.set(true);
    const attemptId = this.attemptId();
    this.integrity.flushOnExit();
    const epoch = this.attemptEpoch;
    this.engineClosing.set(true);
    this.engineWaitTimedOut.set(false);
    this.engineClosure = this.attempts
      .awaitEngineClosure(attemptId)
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => {
          this.applyResult(result);
          if (isClosedByEngine(result)) {
            this.closedAtTimeUp(attemptId, result);
          }
        },
        complete: () => {
          // A wait cut by a change of attempt, a restart included, is not a timeout.
          const current = this.result();
          if (epoch !== this.attemptEpoch || (current && isClosedByEngine(current))) return;
          this.engineWaitTimedOut.set(true);
        },
      });
  }

  /**
   * HU102: the engine closed the attempt at time up. It ends like a delivery of the student: the
   * roadmap refreshes, FORWARD_ONLY fixes every answer and, when it was handed in, the result comes
   * up (in the arcade with a grade, after the walkway's tour back).
   * @param attemptId the attempt
   * @param result    the closing result
   */
  private closedAtTimeUp(attemptId: string, result: AttemptResult): void {
    this.engineClosing.set(false);
    if (!this.local()) {
      this.syncChannel.broadcast({ type: 'roadmap_updated' });
    }
    if (!result.submitted) return;
    this.integrity.stop();
    if (this.forward()) {
      this.committed.set(new Set((this.view()?.questions ?? []).map(q => q.itemVersionId)));
    }
    clearTimeout(this.phaseTimer);
    this.deliveryArrived.set(false);
    this.delivery.set('idle');
    if (!this.local()) this.startSettlementOnce(attemptId);
  }

  /**
   * Fixes a question's answer, so the draft sends it from now on and it cannot change.
   * @param itemVersionId the question
   */
  private fix(itemVersionId: number): void {
    if (!this.canAnswer() || this.committed().has(itemVersionId)) {
      return;
    }
    this.committed.update(current => new Set(current).add(itemVersionId));
    this.scheduleSave();
  }

  /** Marks a change and schedules the autosave after the last one. */
  private scheduleSave(): void {
    // HU102: once the deadline locked the page, nothing more is saved: the closure reads what was saved.
    if (this.deadlineLocked()) return;
    this.changes++;
    this.saveState.set('pending');
    clearTimeout(this.timer);
    // The autosave and the mode switch are not cancelled on destroy: aborting a draft that is
    // already on its way could drop the student's last answers.
    this.timer = setTimeout(
      () => this.flush().subscribe({ error: (error: unknown) => this.failSave(error) }),
      this.autosaveDelay(),
    );
  }

  /**
   * HU102: how long the autosave waits. Close to the deadline it leaves earlier, so an answer given
   * within the time is saved before the backend stops taking the draft.
   * @returns the wait in ms
   */
  private autosaveDelay(): number {
    const view = this.view();
    const received = this.viewReceivedAt();
    const deadline = view?.closesAt ? Date.parse(view.closesAt) : Number.NaN;
    const server = view?.serverTime ? Date.parse(view.serverTime) : Number.NaN;
    if (Number.isNaN(deadline) || Number.isNaN(server) || received === null) {
      return AUTOSAVE_DELAY_MS;
    }
    const left = deadline - (server + Date.now() - received);
    return Math.max(0, Math.min(AUTOSAVE_DELAY_MS, left - DEADLINE_SAVE_MARGIN_MS));
  }

  /**
   * The text of a failed call. The 409 of `FORWARD_ONLY` (HU74) and the one of the deadline
   * (HU102) are translated by their key; other errors prefer their known code, then the
   * operation's permission, availability, conflict or failure text, never backend diagnostics.
   * @param error the failed call
   * @param operation the write being attempted
   * @returns the message
   */
  private errorText(error: unknown, operation: 'save' | 'submit'): string {
    if (hasBackendProblem(error, 'answers', FORWARD_ONLY_KEY)) {
      return this.i18n.t('theoretical.attempt.errors.forwardOnly');
    }
    // The backend's text for the deadline is for logs ("el plazo del intento ya paso"): the
    // student reads ours, which also says what counts (HU102).
    if (isDeadlinePassed(error)) return this.i18n.t('theoretical.attempt.errors.deadlinePassed');
    const known = errorCodeMessage(error, this.i18n);
    if (known) return known;
    const status = httpStatusOf(error);
    const key =
      status === 0
        ? operation
        : status === 403
          ? 'writeForbidden'
          : status === 404
            ? 'writeNotAvailable'
            : status === 409
              ? 'writeConflict'
              : `${operation}Failed`;
    const message = this.i18n.t(`theoretical.attempt.errors.${key}`);
    if (status !== 400 && status !== 422) return message;
    const fields = Object.values(parseBackendError(this.i18n, error).fieldErrors);
    return [message, ...new Set(fields)].join(' ');
  }

  private failSave(error: unknown): void {
    this.saveState.set('error');
    this.saveError.set(this.errorText(error, 'save'));
    const retryable = isTransientSaveFailure(error);
    this.saveRetryable.set(retryable);
    clearTimeout(this.retryTimer);
    if (!retryable || this.saveRetries >= SAVE_RETRY_DELAYS_MS.length) return;
    const epoch = this.attemptEpoch;
    this.retryTimer = setTimeout(() => {
      // A new change already rescheduled the save, or another attempt is open: nothing to retry.
      if (epoch !== this.attemptEpoch || this.saveState() !== 'error') return;
      this.saveRetries++;
      this.flush().subscribe({ error: (next: unknown) => this.failSave(next) });
    }, SAVE_RETRY_DELAYS_MS[this.saveRetries]);
  }

  /** «Reintentar» of the save error: sends the pending answers now. */
  retrySave(): void {
    if (this.saveState() !== 'error') return;
    clearTimeout(this.retryTimer);
    this.saveRetries = 0;
    this.flush().subscribe({ error: (error: unknown) => this.failSave(error) });
  }

  /**
   * Moves between the arcade and the list inside the attempt (HU97). The pending answers are
   * saved first; the answers stay the same in both modes.
   * @param mode the presentation to show
   */
  switchMode(mode: 'ARCADE' | 'CLASSIC'): void {
    if (this.submitted()) {
      // Reviewing a delivered attempt: nothing to save, the view just changes.
      this.setMode(mode);
      return;
    }
    if (!this.canAnswer()) return;
    // The classic view opens on the question the player reached (the free navigation can go there).
    if (mode === 'CLASSIC' && this.arcade()) {
      this.goTo(this.arcadeIndex());
    }
    const epoch = this.attemptEpoch;
    clearTimeout(this.timer);
    this.flush()
      .pipe(
        takeUntil(this.attemptChanged),
        finalize(() => {
          if (epoch === this.attemptEpoch) this.setMode(mode);
        }),
      )
      .subscribe({ error: (error: unknown) => this.failSave(error) });
  }

  /**
   * The student pressed a view in the mode control (HU97). Pressing the one already shown does nothing.
   * @param value the pressed option, `CLASSIC` or `ARCADE`
   */
  pickMode(value: string): void {
    if ((value === 'CLASSIC' || value === 'ARCADE') && value !== this.chosenMode()) {
      this.switchMode(value);
    }
  }

  /**
   * The student picked a view in the picker that opens the attempt.
   * @param mode the picked view
   */
  chooseMode(mode: PresentationMode): void {
    this.setMode(mode);
  }

  /**
   * Enter on an option of the picker starts with it, as «Empezar» does: the focus is on the marked
   * option when the picker opens, and a radio has no use for the key. On a button Enter keeps doing
   * what the button does.
   * @param event the key press, from inside the picker
   */
  protected startWithEnter(event: Event): void {
    const target = event.target;
    if (!(target instanceof HTMLInputElement) || target.type !== 'radio') return;
    event.preventDefault();
    this.chooseMode(this.pendingMode());
  }

  private setMode(mode: ChosenMode): void {
    const entersArcade = mode === 'ARCADE' && this.chosenMode() !== 'ARCADE';
    this.chosenMode.set(mode);
    storeMode(this.attemptId(), mode);
    if (mode) storePreferredMode(mode);
    // The first pick opens the attempt to the student: only now the capture starts (HU113).
    if (mode && this.view() && this.result()?.submitted === false) {
      this.startIntegrity(this.attemptId());
    }
    if (entersArcade) this.showArcadeScene();
  }

  /** The student moved to the arcade: its walkway is drawn once the scene's art is in, as on load. */
  private showArcadeScene(): void {
    const load = ++this.sceneLoad;
    this.sceneReady.set(false);
    this.revealScene(load);
  }

  /**
   * Starts the integrity capture (HU113) once the student has the attempt in hand. While the view
   * picker is up the page behind it is only a picture: nothing is answered, watched or sent.
   * @param attemptId the attempt
   */
  private startIntegrity(attemptId: string): void {
    // A local attempt (a test attempt or the practice) has no delivery to watch: nothing is sent.
    if (this.local()) return;
    if (this.integrityOn || (this.arcadeEnabled && this.chosenMode() === null)) return;
    this.integrityOn = true;
    this.integrity.start(attemptId, () => {
      const index = this.arcade() ? this.arcadeIndex() : this.currentIndex();
      return this.view()?.questions[index]?.itemVersionId ?? null;
    });
  }

  /** Puts the focus on the option marked in the picker, the one the arrow keys would move. */
  private focusMarkedMode(): void {
    this.host.nativeElement
      .querySelector<HTMLInputElement>('.mode-modal input[type="radio"]:checked')
      ?.focus({ preventScroll: true });
  }

  /** Starts a test attempt over, with no answers. */
  restart(): void {
    if (this.dev()) loadedDevAttempts()?.resetDevDeadline(this.attemptId());
    this.showDetail.set(false);
    this.delivery.set('idle');
    this.freeStep.set(0);
    this.run.update(run => run + 1);
    this.load(this.attemptId());
  }

  /**
   * "Ver mis respuestas": goes to the review screen of this attempt
   * (`.../attempts/:attemptId/review`), which is its own page.
   */
  openReview(): void {
    this.delivery.set('idle');
    // The review's way back returns here, with the attempt's own origin.
    const query = this.route.snapshot.queryParamMap;
    void this.router.navigate(['review'], {
      relativeTo: this.route,
      queryParams: {
        courseId: query.get('courseId'),
        sectionId: query.get('sectionId'),
      },
    });
  }

  /**
   * Opens the inline detail, from the result actions or the arcade's sign, and moves focus to it
   * (HU74).
   */
  openDetail(): void {
    this.showDetail.set(true);
    this.delivery.set('idle');
    this.revealDetail();
  }

  /** Leaves the items recap for the summary of the attempt: the grade and its detail. */
  openSummary(): void {
    this.recapSeen.set(true);
    this.recapOwed.set(false);
    rememberRecapSeen(this.attemptId());
    this.openDetail();
  }

  /** Scrolls the result in the page into view and moves the focus to it, once it is rendered. */
  private revealDetail(): void {
    afterNextRender(
      () => {
        const element = this.detailBox()?.nativeElement;
        element?.scrollIntoView?.({
          behavior: this.prefersReducedMotion() ? 'auto' : 'smooth',
          block: 'start',
        });
        element?.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  }

  /** Whether the student asked the system for less motion. */
  private prefersReducedMotion(): boolean {
    return (
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches
    );
  }

  /**
   * Saves what is pending, if anything, and then submits (HU65 CA3). Past the
   * deadline nothing is saved: the backend freezes what was saved before it.
   */
  submit(): void {
    const blocked =
      this.submitting() ||
      this.submitted() ||
      this.loading() ||
      !this.view() ||
      this.deadlineLocked() ||
      // HU102: the engine hands in or closes this attempt itself; a submission would get a 409.
      this.waitingForEngine() ||
      this.closedByEngine();
    if (blocked) {
      // The kit already closed the confirmation: leaving 'confirm' would hide the questions and
      // keep the next "Entregar" from opening it again.
      if (this.delivery() === 'confirm') this.delivery.set('idle');
      return;
    }
    // HU102: the deadline passed while the student was about to hand in: the engine closes the attempt,
    // nothing is sent (the engine would refuse it).
    if (engineClosesAtTimeUp(this.view()?.onTimeLimit) && this.deadlineReached()) {
      this.awaitEngineClosure();
      return;
    }
    const canSave = this.canAnswer();
    const attemptId = this.attemptId();
    this.submitting.set(true);
    this.submitError.set(null);
    this.finishedHere.set(true);
    clearTimeout(this.timer);
    this.delivery.set('sending');
    this.sendingSince = Date.now();
    // Include the final answer without freezing it locally before the backend confirms the save.
    if (canSave && this.forward()) {
      this.saveState.set('pending');
    }
    // The local attempts grade in the front, once the pending answers are in: the practice quiz
    // with the key it was loaded with, the test attempts with theirs. Only a real one is sent.
    const local = this.local();
    const devData = isDevAttempt(attemptId) ? loadedDevAttempts() : null;
    const submit$ = defer(() => {
      if (this.practice()) {
        const quiz = loadedPractice();
        return quiz
          ? of(quiz.gradePracticeAttempt(this.practiceLang, this.answers()))
          : throwError(() => new Error('The practice quiz is not loaded'));
      }
      return devData
        ? of(devData.gradeDevAttempt(attemptId, this.answers()))
        : this.attempts.submit(attemptId);
    });
    // HU102: a save that arrives after the deadline is rejected, but the delivery still goes:
    // what was saved before the deadline is what counts.
    const saved$ = canSave
      ? this.flush(true).pipe(
          catchError((error: unknown) => {
            if (!isDeadlinePassed(error)) return throwError(() => error);
            this.saveState.set('idle');
            return of(null);
          }),
        )
      : of(null);

    // Not cancelled when the page is destroyed: aborting the request could lose the student's
    // delivery, and the callbacks only write signals of a component that is gone.
    saved$
      .pipe(
        // The last events are confirmed before the delivery closes the attempt to telemetry.
        switchMap(() => this.integrity.drain()),
        switchMap(() => submit$),
        takeUntil(this.attemptChanged),
      )
      .subscribe({
        next: result => {
          this.submitting.set(false);
          this.applyResult(result);
          if (result.submitted) this.integrity.stop();
          if (this.forward() && result.submitted) {
            this.committed.set(new Set((this.view()?.questions ?? []).map(q => q.itemVersionId)));
          }
          // A real delivery may complete its roadmap node: let the roadmap refresh its progress
          // without a manual reload. A local test attempt grades in the front and completes nothing.
          if (!local) {
            this.syncChannel.broadcast({ type: 'roadmap_updated' });
          }
          this.finishSending();
          // A real delivery shows what it changed in the account (a local attempt has no account).
          if (!local && result.submitted) this.startSettlementOnce(attemptId);
        },
        error: (error: unknown) => {
          this.submitting.set(false);
          if (this.closesAtDeadlineAfter(error)) {
            this.delivery.set('idle');
            this.awaitEngineClosure();
            return;
          }
          this.delivery.set('idle');
          if (this.saveState() === 'saving') {
            this.saveState.set('error');
          }
          this.submitError.set(this.errorText(error, 'submit'));
        },
      });
  }

  /**
   * HU102 (plazo): locks the page for the closing screen. It runs before the result is asked for, so
   * nothing is answered, saved or sent once the time is up. A delivery already on its way finishes and
   * is reconciled with the result.
   * @param mode the policy the engine closes the attempt with
   */
  private lockForDeadline(mode: 'SUBMIT' | 'CLOSE'): void {
    clearTimeout(this.timer);
    clearTimeout(this.retryTimer);
    if (this.delivery() === 'confirm') this.delivery.set('idle');
    const first = this.deadlineMode() === null;
    this.deadlineMode.set(mode);
    if (first) {
      afterNextRender(() => this.deadlineClosureBox()?.focus(), { injector: this.injector });
    }
  }

  /**
   * HU102: whether the deadline has passed by the backend's clock: the clock of the view plus the time
   * since it arrived. False when the view does not say.
   */
  private deadlineReached(): boolean {
    const view = this.view();
    const received = this.viewReceivedAt();
    const deadline = view?.closesAt ? Date.parse(view.closesAt) : Number.NaN;
    const server = view?.serverTime ? Date.parse(view.serverTime) : Number.NaN;
    if (Number.isNaN(deadline) || Number.isNaN(server) || received === null) return false;
    return server + Date.now() - received >= deadline;
  }

  /**
   * HU102: whether a failed delivery under SUBMIT or CLOSE is read from the engine's closure instead of
   * shown: the deadline refused it, or it went unanswered once the deadline passed. It is never sent again.
   * @param error the failed delivery
   */
  private closesAtDeadlineAfter(error: unknown): boolean {
    if (!engineClosesAtTimeUp(this.view()?.onTimeLimit)) return false;
    const status = httpStatusOf(error);
    const unanswered = status === null || status === 0 || status >= 500;
    return isDeadlinePassed(error) || (unanswered && this.deadlineReached());
  }

  /**
   * A late answer never rebases a final state: once the engine closed the attempt without a submission, it stays so.
   * @param result the answer that came
   */
  private applyResult(result: AttemptResult): void {
    const current = this.result();
    if (current && isClosedByEngine(current) && !isClosedByEngine(result)) return;
    this.result.set(result);
  }

  /**
   * Starts the settlement of an attempt's delivery once: a delivery the page sent and the closure it
   * then reads do not both start it.
   * @param attemptId the delivered attempt
   */
  private startSettlementOnce(attemptId: string): void {
    if (this.settledAttempt === attemptId) return;
    this.settledAttempt = attemptId;
    this.startReward(attemptId);
  }

  /**
   * Starts the settlement of a delivery: what the attempt changed in the student's account, read
   * from Motor and Accounting. It runs in the background, so the grade shows whatever it answers.
   * @param attemptId the delivered attempt
   * @param reopened  set when the page opened on it after it was delivered (an old one is read
   *                  once), with the delivery time that tells whether it is recent
   */
  private startReward(
    attemptId: string,
    reopened: { deliveredAt: string | null } | null = null,
  ): void {
    const challengeId = this.view()?.challengeId;
    if (!challengeId) {
      this.reward.set({
        kind: 'timeout',
        lifeOutcomeState: { kind: 'error', statusCode: null, retryable: false },
      });
      return;
    }
    // Accounting keeps one account per cohort: the one the roadmap opened the attempt with
    // (`?courseId=`), or else the one Motor names for the attempt. The course of roadmap's world is
    // another id, for which Accounting answers 404, so it is never used here.
    this.settlement
      .settle(
        this.entryCourseId(),
        challengeId,
        attemptId,
        reopened ? { reopened: true, deliveredAt: reopened.deliveredAt } : { reopened: false },
      )
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe(step => {
        this.reward.set(step);
      });
  }

  /**
   * The delivery arrived: the spinner keeps turning a moment if it was too fast to see, then the
   * green tick shows, and then what comes next on its own. Under reduced motion there is no wait
   * before the tick.
   */
  private finishSending(): void {
    const wait = this.prefersReducedMotion()
      ? 0
      : Math.max(0, MIN_SENDING_MS - (Date.now() - this.sendingSince));
    clearTimeout(this.phaseTimer);
    this.phaseTimer = setTimeout(() => {
      this.deliveryArrived.set(true);
      this.tickWhenReady();
    }, wait);
  }

  /** Shows the green tick once the delivery is in, then moves on. */
  private tickWhenReady(): void {
    if (!this.deliveryArrived() || this.delivery() !== 'sending') return;
    this.deliveryArrived.set(false);
    this.delivery.set('sent');
    clearTimeout(this.phaseTimer);
    this.phaseTimer = setTimeout(() => this.showResultNow(), SENT_MS);
  }

  /**
   * Leaves the green tick for what comes next: the result in the page, which gets the focus, or,
   * in the arcade with a grade, the walkway's own tour back, which ends in its sign.
   */
  showResultNow(): void {
    clearTimeout(this.phaseTimer);
    this.deliveryArrived.set(false);
    const tourNext = this.arcadeTourNext();
    this.delivery.set('idle');
    // The arcade's final sign always takes over after the delivery (an attempt with no answers has
    // its own sign too): the detail under the scene waits for its "Ver resumen".
    if (!tourNext && !this.arcade()) {
      // Classic: the grade and the detail per question come at once, with no extra click.
      this.showDetail.set(true);
      this.revealDetail();
    }
  }

  /**
   * Whether the walkway's tour back comes after the green tick: the arcade, with a grade or with
   * what was corrected so far (under review). The walkway takes the student to the detail itself.
   */
  private arcadeTourNext(): boolean {
    const status = this.result()?.status;
    return this.arcade() && (status === 'GRADED' || status === 'UNDER_REVIEW');
  }

  private load(attemptId: string): void {
    this.attemptEpoch++;
    this.attemptChanged.next();
    this.reward.set(null);
    if (this.integrityOn) {
      this.integrityOn = false;
      this.integrity.stop();
    }
    this.engineClosing.set(false);
    this.engineWaitTimedOut.set(false);
    this.engineClosure?.unsubscribe();
    this.engineClosure = undefined;
    this.deadlineMode.set(null);
    this.deadlineSummaryOpen.set(false);
    this.settledAttempt = null;
    this.draftSave = null;
    clearTimeout(this.timer);
    clearTimeout(this.phaseTimer);
    this.changes = 0;
    this.sendingSince = 0;
    this.view.set(null);
    this.result.set(null);
    this.courseId.set(this.route.snapshot.queryParamMap.get('courseId') ?? undefined);
    this.finishedHere.set(false);
    this.recapOwed.set(false);
    this.deliveryArrived.set(false);
    this.recapSeen.set(false);
    this.answerKeys.set(null);
    this.answerKeysReadConfirmed = null;
    this.answerKeysRequest?.unsubscribe();
    this.answerKeysRequest = null;
    this.correctionVisible.set(null);
    this.submittedAnswersVisible.set(null);
    this.answers.set({});
    this.committed.set(new Set());
    this.showDetail.set(false);
    this.saveState.set('idle');
    this.savedAt.set(null);
    this.submitting.set(false);
    this.submitError.set(null);
    this.loading.set(true);
    this.delivery.set('idle');
    this.freeStep.set(0);
    this.loadError.set(null);
    this.saveError.set(null);
    this.outcomeTab.set('reward');
    this.reviewOpened.set(false);
    this.saveRetryable.set(false);
    this.saveRetries = 0;
    clearTimeout(this.retryTimer);
    this.chosenMode.set(storedMode(attemptId));
    this.pendingMode.set(readPreferredMode() ?? 'CLASSIC');
    this.challengeTitle.set(null);
    this.listedAttempts.set([]);
    this.challengeProgress.set(null);
    if (isDevAttempt(attemptId)) {
      this.loadDevAttempt(attemptId);
      return;
    }
    // The practice quiz is local too: no title, no draft, no engine.
    if (isPracticeAttempt(attemptId)) {
      this.loadPracticeAttempt(attemptId);
      return;
    }
    // The title and the arrows of the header are only a convenience: when the engine cannot say
    // them, the generic title stays and the header shows no way to the other attempts.
    this.attempts
      .challengeAttempts(attemptId)
      .pipe(
        catchError(() => of(null)),
        tap(info => {
          this.challengeTitle.set(info?.title ?? null);
          this.listedAttempts.set(info?.attempts ?? []);
        }),
        switchMap(info =>
          info
            ? this.attempts
                .challengeProgress(info.courseId, info.challengeId)
                .pipe(catchError(() => of(null)))
            : of(null),
        ),
        takeUntil(this.attemptChanged),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(progress => this.challengeProgress.set(progress));
    forkJoin({
      view: this.attempts.view(attemptId),
      result: this.attempts.result(attemptId),
    })
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ view, result }) => {
          const saved: Record<number, unknown> = {};
          for (const answer of view.draft?.answers ?? []) {
            saved[answer.itemVersionId] = answer.response;
          }
          this.answers.set(saved);
          // Whatever the draft already holds was fixed when it was saved (FORWARD_ONLY).
          this.committed.set(new Set(Object.keys(saved).map(Number)));
          this.savedAt.set(view.draft?.savedAt ?? null);
          this.saveState.set(view.draft ? 'saved' : 'idle');
          this.viewReceivedAt.set(Date.now());
          this.view.set(view);
          // A delivered attempt only opens on its detail: the back rejects its events, so none are sent.
          if (result.submitted) {
            this.integrity.stop();
          } else {
            this.startIntegrity(attemptId);
          }
          // A delivered attempt the student comes back to shows its rewards again, and its items
          // for the summary. Neither waits for roadmap: the settlement takes the cohort of the
          // route or Motor's. The delivery of this page reads them itself instead, never both.
          // Other closings (no answers, late, expired) have none.
          if (
            result.submitted &&
            (result.status === 'GRADED' || result.status === 'UNDER_REVIEW')
          ) {
            this.startReward(attemptId, { deliveredAt: result.submittedAt });
          }
          // Graded by hand after the student left: the recap of its items was never shown, so it
          // comes first this time, once.
          this.recapOwed.set(
            result.status === 'GRADED' &&
              result.correction === 'DEFERRED' &&
              !recapAlreadySeen(attemptId),
          );
          this.loadWorldAndPet(view.challengeId);
          this.result.set(result);
          // An attempt that was already submitted opens on its detail; the arcade has its sign.
          this.showDetail.set(result.submitted && !this.arcade());
          this.loading.set(false);
          // HU102: opened in the seconds between the deadline and the engine's closure, the closing
          // screen waits for it. An attempt the engine closed without a submission has no review to
          // show, so it keeps the closing screen. One that was delivered (even late) opens on its
          // detail and its navigation between attempts, as always.
          if (engineClosesAtTimeUp(view.onTimeLimit)) {
            if (result.status === 'DEADLINE_PASSED') {
              this.awaitEngineClosure();
            } else if (result.status === 'CLOSED_BY_ENGINE') {
              this.lockForDeadline(view.onTimeLimit === 'CLOSE' ? 'CLOSE' : 'SUBMIT');
            }
          }
        },
        error: (error: unknown) => {
          this.loading.set(false);
          this.loadError.set(
            errorCodeMessage(error, this.i18n) ??
              (challengeErrorStatus(error) === 404
                ? this.i18n.t('theoretical.attempt.errors.notFound')
                : challengeErrorStatus(error) === 403
                  ? this.i18n.t('theoretical.attempt.errors.forbidden')
                  : userErrorMessage(
                      error,
                      this.i18n,
                      this.i18n.t('theoretical.attempt.errors.generic'),
                    )),
          );
        },
      });
  }

  /**
   * Opens a local test attempt. The quizzes are loaded on demand, in development mode only,
   * so the answer key never reaches a production bundle.
   * @param attemptId the test attempt from the route
   */
  private loadDevAttempt(attemptId: string): void {
    const ready = loadedDevAttempts();
    if (ready) {
      this.showDevAttempt(ready, attemptId);
      return;
    }
    from(loadDevAttempts())
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        // A slower load must not paint over the attempt the route moved to meanwhile.
        next: data => {
          if (this.attemptId() === attemptId) {
            this.showDevAttempt(data, attemptId);
          }
        },
        error: () => {
          this.loading.set(false);
          this.loadError.set(this.i18n.t('theoretical.attempt.errors.notFound'));
        },
      });
  }

  /**
   * Opens the practice quiz. It is shipped to production, so it is loaded on demand like the test
   * attempts, but it never calls the backend: no title, no draft, no delivery.
   * @param attemptId the practice quiz id from the route
   */
  private loadPracticeAttempt(attemptId: string): void {
    const ready = loadedPractice();
    if (ready) {
      this.showPracticeAttempt(ready);
      return;
    }
    from(loadPractice())
      .pipe(takeUntil(this.attemptChanged), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        // A slower load must not paint over the attempt the route moved to meanwhile.
        next: data => {
          if (this.attemptId() === attemptId) {
            this.showPracticeAttempt(data);
          }
        },
        error: () => {
          this.loading.set(false);
          this.loadError.set(this.i18n.t('theoretical.attempt.errors.notFound'));
        },
      });
  }

  /**
   * Shows the practice quiz with no answers. Its language is kept now, so the grade uses the key
   * of the texts the student answers, even if the language changes meanwhile.
   * @param data the practice quiz module
   */
  private showPracticeAttempt(data: PracticeAttemptData): void {
    this.practiceLang = this.i18n.lang();
    this.answers.set({});
    this.committed.set(new Set());
    this.viewReceivedAt.set(Date.now());
    this.view.set(data.practiceContent(this.practiceLang));
    this.worlds.use(data.practiceWorld());
    this.pets.use(devPetFrom(null));
    this.sceneReady.set(true);
    this.result.set(data.practiceOpenResult());
    this.saveState.set('idle');
    this.loading.set(false);
  }

  /**
   * Asks roadmap for the world of the challenge and then for the student's pet in its course
   * (HU74). Both are decoration: when roadmap does not answer, the meadow and the drone stay.
   */
  private loadWorldAndPet(challengeId: string | null | undefined): void {
    this.sceneReady.set(false);
    // Each load has its own number: a load that a newer one has overtaken must not reveal the scene.
    const load = ++this.sceneLoad;
    let revealed = false;
    const reveal = (): void => {
      if (revealed) return;
      revealed = true;
      this.revealScene(load);
    };
    // Decoration must never hold the attempt: past this wait the walkway opens with what it has.
    const giveUp = setTimeout(reveal, SCENE_WAIT_MS);
    this.worlds
      .resolve(challengeId)
      .pipe(
        switchMap(courseId => this.pets.load(courseId)),
        takeUntil(this.attemptChanged),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          clearTimeout(giveUp);
          reveal();
        }),
      )
      .subscribe();
  }

  /**
   * Shows the scene once roadmap answered. In the arcade it first downloads the art the walkway draws
   * on its first frame, so the scene does not fill in piece by piece; the loader stays until then.
   * Classic has no scene and shows at once.
   */
  private revealScene(load: number): void {
    const urls = this.sceneArtToDraw();
    if (!this.shownArcade()) {
      this.sceneReady.set(true);
      // The student can pick the arcade next: its art downloads behind the classic view, unawaited.
      if (this.arcadeEnabled) void this.loadArt(urls);
      return;
    }
    // Shown before: at once, with no wait.
    if (this.artLoaded.has(urls.join('\n'))) {
      if (load === this.sceneLoad) this.sceneReady.set(true);
      return;
    }
    void this.loadArt(urls).then(() => {
      if (load === this.sceneLoad) this.sceneReady.set(true);
    });
  }

  /** The images the walkway draws for the scene and the pet of the student. */
  private sceneArtToDraw(): string[] {
    const art = sceneArt(this.worlds.world());
    const kind = this.pets.pet()?.kind;
    const pet = kind ? PET_ART[kind] : undefined;
    return [...sceneArtUrls(art), ...(pet ? [pet.idle.image, pet.walk.image] : [])];
  }

  /**
   * Downloads the art once: a list already downloaded resolves at once, and one still downloading
   * is waited for by everyone who asks. It resolves when done or at the wait (ART_WAIT_MS).
   */
  private loadArt(urls: readonly string[]): Promise<void> {
    const key = urls.join('\n');
    if (this.artLoaded.has(key)) return Promise.resolve();
    let loading = this.artLoading.get(key);
    if (!loading) {
      loading = preloadImages(urls, ART_WAIT_MS).then(() => {
        this.artLoading.delete(key);
        this.artLoaded.add(key);
      });
      this.artLoading.set(key, loading);
    }
    return loading;
  }

  private showDevAttempt(data: DevAttemptsData, attemptId: string): void {
    this.answers.set({});
    this.committed.set(new Set());
    const content = data.devContent(attemptId);
    this.viewReceivedAt.set(Date.now());
    this.view.set(content);
    // The test attempts of the arcade open with the arcade card selected, to save a click.
    if (content.presentationMode === 'ARCADE') this.pendingMode.set('ARCADE');
    // A test attempt can try any scene: `?devWorld=SNOW&devPet=PENGUIN` (or `CHICKEN:B`, or
    // `NONE` for the scene's character). Without them it plays the quiz's world and the default
    // pet, and never keeps the pet of an earlier attempt: the pet service outlives the page.
    const query = this.route.snapshot.queryParamMap;
    const devWorld = query.get('devWorld')?.trim().toUpperCase();
    this.worlds.use(
      isRoadmapWorld(devWorld) ? devWorld : (data.devWorld(attemptId) ?? DEFAULT_WORLD),
    );
    this.pets.use(devPetFrom(query.get('devPet')));
    this.sceneReady.set(true);
    this.result.set(data.devOpenResult(attemptId));
    this.saveState.set('idle');
    this.loading.set(false);
  }

  /** Sends the latest draft after an earlier write finishes; delivery also includes the final answer. */
  private flush(includeUncommitted = false): Observable<DraftSaved | null> {
    return defer(() => {
      if (this.draftSave) {
        return this.draftSave.pipe(switchMap(() => this.flush(includeUncommitted)));
      }
      const finalAnswer =
        includeUncommitted &&
        this.forward() &&
        Object.entries(this.answers()).some(
          ([id, response]) => response !== undefined && !this.committed().has(Number(id)),
        );
      if (this.saveState() !== 'pending' && this.saveState() !== 'error' && !finalAnswer) {
        return of(null);
      }
      const answers: StudentAnswer[] = Object.entries(this.answers())
        .filter(
          ([id, response]) =>
            response !== undefined &&
            (includeUncommitted || !this.forward() || this.committed().has(Number(id))),
        )
        .map(([id, response]) => ({ itemVersionId: Number(id), response }));
      const sent = this.changes;
      const attemptId = this.attemptId();
      this.saveState.set('saving');
      // A local attempt keeps its draft in the page only: nothing is sent.
      const write$ = this.local()
        ? of({ savedAt: new Date().toISOString() })
        : this.attempts.saveDraft(attemptId, answers);
      const request: Observable<DraftSaved> = write$.pipe(
        takeUntil(this.attemptChanged),
        tap(saved => {
          this.draftSave = null;
          // FORWARD_ONLY fixes a persisted answer in the backend, even if delivery then fails.
          if (includeUncommitted && this.forward()) {
            this.committed.update(
              current => new Set([...current, ...answers.map(answer => answer.itemVersionId)]),
            );
          }
          this.savedAt.set(saved.savedAt);
          this.saveError.set(null);
          this.saveRetryable.set(false);
          this.saveRetries = 0;
          clearTimeout(this.retryTimer);
          this.saveState.set(sent === this.changes ? 'saved' : 'pending');
        }),
        finalize(() => {
          if (this.draftSave === request) this.draftSave = null;
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
      this.draftSave = request;
      return request;
    });
  }
}
