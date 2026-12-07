import {
  afterEveryRender,
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  Injector,
  effect,
  ElementRef,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable, catchError, concatMap, from, map, of, tap, toArray } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericIconButton,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSkeleton,
  GenericSubtitle,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format/regional-format.service';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import {
  CategoryToggle,
  DraftCategoryMenuComponent,
} from '../../ui/draft-category-menu/draft-category-menu.component';
import {
  CATEGORY_READ_ONLY_KEY,
  ItemCategory,
  MAX_CATEGORIES_PER_ITEM,
  isCategoryReadOnly,
} from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';

import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';
import {
  cohortContextAiPermission,
  cohortContextAiUnreadable,
} from '../../../utils/course-ai-permission';
import { TheoryTranslate } from '../../data-access/theory-translate';

import {
  DraftErrorView,
  MAX_REGENERATIONS,
  canApproveDraft,
  canApproveQuestion,
  canRegenerate,
  describeDraftError,
  withQuestion,
} from '../../data-access/draft-review.rules';
import {
  DraftQuestion,
  DraftQuestionReviewStatus,
  DraftView,
  GENERATED_QUESTION_TYPE_LABELS,
} from '../../data-access/question-generator.models';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';
import { bindCourseBankCrumbs } from '../../data-access/course-bank';
import { saveViewMode, savedViewMode } from '../../data-access/saved-view';
import { httpFailureOf } from '../../data-access/question-generator.rules';
import {
  ImportResult,
  QuestionImportService,
  importFailureReason,
  importableQuestions,
  summarizeImport,
  toImportedItem,
} from '../../data-access/question-import';
import { parseBackendError } from '../../data-access/theory-bank.models';
import {
  scrollContainerOf,
  scrollMetrics,
  type ScrollTarget,
} from '../../../../../core/utils/scroll-to-top';
import { errorCodeMessage, skipErrorToast } from '../../../../../core/http';
import { GENERATOR_COURSE_PARAM, bankUrl } from '../../data-access/course-bank';
import {
  DraftQuestionAction,
  DraftQuestionCardComponent,
} from '../../ui/draft-question-card/draft-question-card.component';
import { THEORY_HELP_TOPICS } from '../../help-topics';
import { GeneratorStepsComponent } from '../../ui/generator-steps/generator-steps.component';

/** Filter of the question list. */
export type DraftFilter = 'ALL' | DraftQuestionReviewStatus;

/** A bulk or irreversible action of the draft that asks before it runs. */
export type DraftConfirmation =
  | 'approvePending'
  | 'approveSet'
  | 'forceApprove'
  | 'import'
  | 'discardSelected'
  | 'regenerateOne'
  | 'regenerateSelected'
  | 'regeneratePending';

/** How far down the page goes before the back to top button shows. */
const BACK_TO_TOP_FROM_PX = 600;

/** What is announced once several questions are reviewed, by the status they got. */
/** UI preference: the view of the questions the professor chose last (`list-views` skill). */
export const DRAFT_REVIEW_VIEW_KEY = 'tpi.view.challenges.draftReview';

const REVIEWED_COUNT_KEY: Record<DraftQuestionReviewStatus, string> = {
  APPROVED: 'approvedCount',
  DISCARDED: 'discardedCount',
  PENDING: 'restoredCount',
};

/** What the confirmation of a {@link DraftConfirmation} says. */
interface DraftConfirmationView {
  readonly kind: DraftConfirmation;
  readonly title: string;
  readonly message: string;
  readonly confirmLabel: string;
  readonly destructive: boolean;
}

/**
 * Keeps the questions of a filter.
 * @param questions the questions of the draft
 * @param filter the selected filter
 * @returns the questions to show, in position order
 */
export const filterQuestions = (questions: DraftQuestion[], filter: DraftFilter): DraftQuestion[] =>
  questions
    .filter(question => filter === 'ALL' || question.reviewStatus === filter)
    .sort((a, b) => a.position - b.position);

/**
 * Review of a generated draft (HU86) and import of its approved questions into
 * the bank (HU87). The draft belongs to llm-service: every action goes there,
 * and the bank of Desafíos teóricos only receives the approved questions when the
 * professor imports them.
 */
@Component({
  selector: 'app-draft-review-page',
  imports: [
    TPipe,
    RouterLink,
    DraftQuestionCardComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericIconButton,
    GenericSegmented,
    GenericViewToggle,
    GenericSkeleton,
    GenericSubtitle,
    GenericTitle,
    DraftCategoryMenuComponent,
    GeneratorStepsComponent,
    HelpHintComponent,
  ],
  template: `
    <section class="review-page">
      <header #pageHeader class="header" tabindex="-1">
        <div class="header-text">
          <generic-title [level]="1">
            {{
              (draft()?.status === 'APPROVED'
                ? 'theoretical.draftReview.addPageTitle'
                : 'theoretical.draftReview.title'
              ) | t
            }}
          </generic-title>
          <generic-subtitle>
            {{
              (draft()?.status === 'APPROVED'
                ? 'theoretical.draftReview.addPageLead'
                : 'theoretical.draftReview.subtitle'
              ) | t
            }}
          </generic-subtitle>
        </div>
        @if (draft(); as current) {
          @if (current.status === 'IN_REVIEW') {
            <div class="heading-with-help">
              <generic-badge tone="primary" appearance="soft" size="sm">
                {{ versionText() }}
              </generic-badge>
              <app-help-hint [topic]="help.draftVersion" />
            </div>
          }
        }
      </header>
      @if (draft(); as current) {
        <app-generator-steps [current]="current.status === 'APPROVED' ? 2 : 1" />
      }

      <p class="visually-hidden" aria-live="polite">{{ announcement() }}</p>

      @if (draftResource.isLoading() && !draft()) {
        <div aria-busy="true">
          <generic-skeleton variant="card" />
          <p class="visually-hidden" role="status">{{ 'theoretical.draftReview.loading' | t }}</p>
        </div>
      } @else if (loadError(); as failure) {
        <generic-empty-state
          role="status"
          [title]="'theoretical.draftReview.loadErrorTitle' | t"
          [description]="failure.message"
        >
          <generic-button action variant="secondary" (click)="draftResource.reload()">
            {{ 'theoretical.draftReview.retry' | t }}
          </generic-button>
        </generic-empty-state>
      } @else if (draft(); as current) {
        @if (actionError(); as failure) {
          <generic-callout
            tone="danger"
            [title]="'theoretical.draftReview.actionError' | t"
            [live]="true"
          >
            <p>{{ failure.message }}</p>
            @if (failure.conflict === 'retired_sources') {
              <generic-button
                action
                variant="danger"
                [disabled]="locked()"
                (click)="confirming.set('forceApprove')"
              >
                {{ 'theoretical.draftReview.approveAnyway' | t }}
              </generic-button>
            }
          </generic-callout>
        }

        @if (current.status === 'APPROVED' && (importing() || importSummary())) {
          <section class="import" [attr.aria-label]="'theoretical.draftReview.importTitle' | t">
            @if (importing()) {
              <p role="status">
                {{
                  'theoretical.draftReview.importProgress'
                    | t: { current: importedCount(), total: importable().length }
                }}
              </p>
            }
            @if (importSummary(); as summary) {
              <generic-callout
                [tone]="summary.failed.length > 0 ? 'warning' : 'success'"
                [title]="importTitle()"
                [live]="true"
              >
                @if (summary.failed.length === 0) {
                  <p class="summary-line">{{ summaryLine() }}</p>
                } @else {
                  <ul class="summary">
                    <li>{{ countText('createdCount', summary.created) }}</li>
                    <li>{{ countText('existingCount', summary.existing) }}</li>
                    @if (summary.outsideCourse > 0) {
                      <li>{{ countText('outsideCourseCount', summary.outsideCourse) }}</li>
                    }
                    @if (summary.categoriesNotApplied > 0) {
                      <li>{{ countText('categoriesNotApplied', summary.categoriesNotApplied) }}</li>
                    }
                    @for (failure of summary.failed; track failure.position) {
                      <li>
                        {{
                          'theoretical.draftReview.importFailure'
                            | t: { position: failure.position, reason: failure.reason ?? '' }
                        }}
                      </li>
                    }
                  </ul>
                }
                <!-- One cell of the callout grid: each [action] takes its own, so apart they wrap. -->
                <div action class="notice-actions">
                  <a
                    genericButton
                    variant="ghost"
                    [routerLink]="generatorLink"
                    [queryParams]="generatorParams()"
                  >
                    {{ 'theoretical.draftReview.newRequest' | t }}
                  </a>
                  <!-- The way back to the bank, also when every question was already there. -->
                  <a genericButton variant="primary" [routerLink]="bankLink()">
                    {{ 'theoretical.draftReview.goToBank' | t }}
                  </a>
                  <!-- HU120: only an import with failures closes its summary, back to the card that
                       retries them. After a clean one that card would offer to add them again. -->
                  @if (summary.failed.length > 0) {
                    <button
                      genericIconButton
                      type="button"
                      [attr.aria-label]="'theoretical.draftReview.dismissImport' | t"
                      (click)="dismissImport()"
                    >
                      <generic-icon name="close" />
                    </button>
                  }
                </div>
              </generic-callout>
            }
          </section>
        }

        @if (current.status === 'APPROVED' && !importedCleanly()) {
          <!-- HU92: the last step, one card that says what is added and what the bank does not keep. -->
          <!-- TODO(ui-kit#348): GenericSectionCard has no slot at the right of its header. -->
          <generic-card padding="md">
            <div class="add-to-bank">
              <header class="add-head">
                <h2 class="add-title">{{ addTitle() }}</h2>
                <span class="hint">{{ versionApproved() }}</span>
              </header>
              <div class="by-type">
                <span id="by-type" class="hint">{{ 'theoretical.draftReview.byType' | t }}</span>
                <ul class="type-chips" aria-labelledby="by-type">
                  @for (chip of typeChips(); track chip.label) {
                    <li>
                      <generic-badge tone="neutral" appearance="outline">
                        <strong>{{ chip.count }}</strong>
                        {{ chip.label }}
                      </generic-badge>
                    </li>
                  }
                </ul>
              </div>
              <div class="categories-head">
                <app-draft-category-menu
                  emptyKey="theoretical.draftReview.categories.forAll"
                  [categories]="categories()"
                  [selected]="categoriesForAll()"
                  [label]="'theoretical.draftReview.categories.forAllLabel' | t"
                  [failed]="!!categoryService.categories.error()"
                  [busy]="categoryBusy()"
                  [createError]="categoryError()"
                  [(newName)]="newCategoryName"
                  (toggled)="toggleForAll($event)"
                  (create)="createCategory($event)"
                  (retry)="categoryService.reload()"
                />
              </div>
              <ul class="preview">
                @for (question of importable(); track question.id; let index = $index) {
                  <li class="preview-row">
                    <span class="preview-type">{{ typeLabels[question.type] | t }}</span>
                    <span class="preview-statement">
                      <strong>{{ index + 1 }}.</strong>
                      {{ question.statement }}
                    </span>
                    <app-draft-category-menu
                      class="preview-categories"
                      [categories]="categories()"
                      [selected]="categoriesOf(question.id)"
                      [label]="
                        'theoretical.draftReview.categories.questionLabel'
                          | t: { number: index + 1 }
                      "
                      [failed]="!!categoryService.categories.error()"
                      [busy]="categoryBusy()"
                      [createError]="categoryError()"
                      [(newName)]="newCategoryName"
                      (toggled)="toggleCategory(question.id, $event)"
                      (create)="createCategory($event, question.id)"
                      (retry)="categoryService.reload()"
                    />
                  </li>
                }
                <li class="preview-row">
                  <span class="preview-more"></span>
                  <generic-button
                    variant="link"
                    size="sm"
                    [ariaExpanded]="reviewOpen()"
                    (click)="reviewOpen.set(!reviewOpen())"
                  >
                    {{
                      (reviewOpen()
                        ? 'theoretical.draftReview.hideAll'
                        : 'theoretical.draftReview.seeAll'
                      ) | t
                    }}
                  </generic-button>
                </li>
              </ul>
              @if (courseAiUnconfirmedForOpen()) {
                <!-- The course could not be read: its open questions go by key terms only. -->
                <generic-callout
                  tone="warning"
                  density="compact"
                  data-course-ai-unconfirmed
                  [title]="'theoryForm.courseAiUnconfirmedTitle' | t"
                >
                  <p>{{ 'theoretical.draftReview.courseAiUnconfirmed' | t }}</p>
                  <generic-button variant="secondary" size="sm" (click)="retryCourseAi()">
                    {{ 'theoryForm.courseAiRetry' | t }}
                  </generic-button>
                </generic-callout>
              }
              <div class="add-actions">
                <generic-button variant="ghost" [disabled]="locked()" (click)="openVersion()">
                  {{ 'theoretical.draftReview.openVersion' | t }}
                </generic-button>
                <div class="button-with-help">
                  <generic-button
                    variant="primary"
                    [disabled]="importing() || courseLoading() || importable().length === 0"
                    (click)="confirming.set('import')"
                  >
                    {{
                      importing()
                        ? ('theoretical.draftReview.importing' | t)
                        : countText('importButton', importable().length)
                    }}
                  </generic-button>
                  <app-help-hint [topic]="help.draftImport" />
                </div>
              </div>
            </div>
          </generic-card>
        }

        @if (current.status === 'IN_REVIEW' || reviewOpen()) {
          <section class="questions" [attr.aria-label]="'theoretical.draftReview.questions' | t">
            <!--
            With counts, as the mockup asks: the standard goes without them, and the kit keeps the
            input for compatibility. TODO(ui-kit#K9) once the standard settles this.
          -->
            <div class="filter-row">
              <generic-segmented
                [label]="'theoretical.draftReview.filterLabel' | t"
                [options]="filterOptions()"
                [value]="filter()"
                (valueChange)="setFilter($event)"
              />
              <div class="filter-actions">
                @if (current.status === 'IN_REVIEW') {
                  @if (approvablePending().length > 0) {
                    <generic-button
                      variant="ghost"
                      size="sm"
                      [disabled]="locked()"
                      (click)="confirming.set('approvePending')"
                    >
                      {{ 'theoretical.draftReview.approvePending' | t }}
                    </generic-button>
                  }
                  @if (!selecting() && regenerablePending().length > 0) {
                    <generic-button
                      variant="ghost"
                      size="sm"
                      [disabled]="locked()"
                      (click)="confirming.set('regeneratePending')"
                    >
                      {{
                        'theoretical.draftReview.regeneratePending'
                          | t: { count: regenerablePending().length }
                      }}
                    </generic-button>
                  }
                  <generic-button
                    variant="ghost"
                    size="sm"
                    [disabled]="locked()"
                    (click)="toggleSelecting()"
                  >
                    {{
                      (selecting()
                        ? 'theoretical.draftReview.stopSelecting'
                        : 'theoretical.draftReview.startSelecting'
                      ) | t
                    }}
                  </generic-button>
                }
                <generic-view-toggle
                  [mode]="viewMode()"
                  [groupLabel]="'theoretical.generator.view.label' | t"
                  [cardsLabel]="'theoretical.generator.view.cards' | t"
                  [cardsTitle]="'theoretical.generator.view.cardsTitle' | t"
                  [listLabel]="'theoretical.generator.view.list' | t"
                  [listTitle]="'theoretical.generator.view.listTitle' | t"
                  (modeChange)="setViewMode($event)"
                />
              </div>
            </div>
            <div class="filter-panel">
              @if (shown().length === 0) {
                <generic-empty-state
                  [title]="'theoretical.draftReview.filterEmpty' | t"
                  [description]="'theoretical.draftReview.filterHint' | t"
                />
              } @else {
                @if (current.status === 'IN_REVIEW' && selecting()) {
                  <!-- HU120: review several questions at once; a review can be undone, so no confirmation. -->
                  <div class="selection-bar">
                    <generic-button
                      variant="ghost"
                      size="sm"
                      [disabled]="locked()"
                      (click)="toggleAll()"
                    >
                      {{
                        (allSelected()
                          ? 'theoretical.draftReview.clearSelection'
                          : 'theoretical.draftReview.selectAll'
                        ) | t
                      }}
                    </generic-button>
                    <span class="selection-count" aria-live="polite">
                      {{ countText('selectedCount', selected().length) }}
                    </span>
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="locked() || selectedToApprove().length === 0"
                      (click)="reviewSelected('APPROVED')"
                    >
                      {{
                        'theoretical.draftReview.approveSelected'
                          | t: { count: selectedToApprove().length }
                      }}
                    </generic-button>
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="locked() || selectedToDiscard().length === 0"
                      (click)="confirming.set('discardSelected')"
                    >
                      {{
                        'theoretical.draftReview.discardSelected'
                          | t: { count: selectedToDiscard().length }
                      }}
                    </generic-button>
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="locked() || selectedToRegenerate().length === 0"
                      (click)="confirming.set('regenerateSelected')"
                    >
                      {{
                        'theoretical.draftReview.regenerateSelected'
                          | t: { count: selectedToRegenerate().length }
                      }}
                    </generic-button>
                    <generic-button
                      variant="ghost"
                      size="sm"
                      [disabled]="locked() || selectedToRestore().length === 0"
                      (click)="reviewSelected('PENDING')"
                    >
                      {{
                        'theoretical.draftReview.restoreSelected'
                          | t: { count: selectedToRestore().length }
                      }}
                    </generic-button>
                  </div>
                }
                <ul class="question-list" [class.cards]="viewMode() === 'cards'">
                  @for (question of shown(); track question.id) {
                    <li>
                      <app-draft-question-card
                        [question]="question"
                        [contained]="viewMode() === 'cards'"
                        [editable]="current.status === 'IN_REVIEW'"
                        [selectable]="current.status === 'IN_REVIEW' && selecting()"
                        [selected]="selectedIds().has(question.id)"
                        [busy]="busyIds().has(question.id) || working() || importing()"
                        [highlighted]="highlightedIds().has(question.id)"
                        (selectedChange)="select(question.id, $event)"
                        (action)="act(question, $event)"
                      />
                    </li>
                  }
                </ul>
              }
            </div>
            @if (shown().length > 0) {
              <p class="showing" role="status">{{ showingText() }}</p>
            }
            @if (current.status === 'IN_REVIEW') {
              <!-- HU92: the last step of the review, after the questions it closes. -->
              <div #approveSetBox class="approve-set">
                @if (!draftApprovable()) {
                  <p id="approve-set-hint" class="hint">
                    {{ 'theoretical.draftReview.approveSetHint' | t }}
                  </p>
                }
                <!-- ui-review: the only primary of a version in review; the others show once approved. -->
                <generic-button
                  block
                  variant="primary"
                  [ariaDescribedBy]="draftApprovable() ? '' : 'approve-set-hint'"
                  [disabled]="locked() || !draftApprovable()"
                  (click)="confirming.set('approveSet')"
                >
                  {{ 'theoretical.draftReview.approveSet' | t }}
                  <generic-icon name="arrow-right" [size]="16" />
                </generic-button>
              </div>
            }
          </section>
        }
      }

      @if (scrolledFar() || canGoToEnd()) {
        <!-- HU120: a long review goes to its other end in one step; going up, the focus goes with it. -->
        <button
          genericIconButton
          type="button"
          class="back-to-top"
          [attr.aria-label]="
            (scrolledFar() ? 'theoretical.draftReview.backToTop' : 'theoretical.draftReview.toEnd')
              | t
          "
          (click)="scrolledFar() ? backToTop() : goToEnd()"
        >
          <generic-icon [name]="scrolledFar() ? 'arrow-up' : 'arrow-down'" />
        </button>
      }

      <!-- Bulk and irreversible actions ask first; a single review stays one click (it can be undone). -->
      @if (confirmation(); as view) {
        <generic-confirm-modal
          [open]="true"
          [destructive]="view.destructive"
          [title]="view.title"
          [message]="view.message"
          [confirmLabel]="view.confirmLabel"
          [cancelLabel]="'theoretical.draftReview.confirm.cancel' | t"
          (confirmed)="runConfirmed(view.kind)"
          (cancelled)="confirming.set(null)"
        />
      }
    </section>
  `,
  styleUrls: ['./draft-review-page.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DraftReviewPageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly t: TheoryTranslate = (key, params) => {
    this.i18n.lang();
    return this.i18n.t(key, params);
  };

  /** The key of a text of this page that says a count: one thing has a singular of its own. */
  private countKey(key: string, count: number): string {
    return `theoretical.draftReview.${key}${count === 1 ? 'One' : ''}`;
  }

  /** A text of this page that says a count, in singular or plural. */
  protected countText(key: string, count: number): string {
    return this.t(this.countKey(key, count), { count });
  }

  private readonly regional = inject(RegionalFormatService);
  private readonly generator = inject(QuestionGeneratorService);
  private readonly importer = inject(QuestionImportService);
  protected readonly categoryService = inject(ItemCategoryService);
  private readonly course = inject(CohortContextFacade);

  /** The cohort of the request, from the route. */
  readonly cohortId = input.required<string>();

  /** HU110: the categories are those of the course of the request. */
  private readonly followCategoryCourse = effect(() =>
    this.categoryService.useCourse(this.cohortId()),
  );
  /** The generation request, from the route. */
  readonly requestId = input.required<string>();

  /**
   * HU123: whether the request's course has AI, which an open question needs to ask the AI
   * correction. The route's `cohortProfessorGuard` puts the course in context; it is not read again
   * here, like the other pages of a course.
   */
  private readonly courseAi = computed(() =>
    cohortContextAiPermission(this.cohortId(), this.course),
  );

  protected readonly courseHasAi = computed(() => this.courseAi() === 'allowed');

  /**
   * Whether the course is still being read: the import waits for it, so an open question never goes
   * to the bank before the page knows whether to ask its AI correction.
   */
  protected readonly courseLoading = computed(() => this.courseAi() === 'checking');

  /**
   * Whether the course was read but it is not known if it has AI (the read failed, or came back
   * without saying it) while open questions wait to be imported. The import is never blocked: they go
   * with the AI correction off and are corrected by key terms. The page says so and offers to read
   * the course again. Without open questions nothing depends on it.
   */
  protected readonly courseAiUnconfirmedForOpen = computed(
    () =>
      cohortContextAiUnreadable(this.cohortId(), this.course) &&
      this.importable().some(question => question.type === 'OPEN_ANSWER'),
  );

  /** Reads the course again, to know whether its open questions ask the AI correction. */
  protected retryCourseAi(): void {
    this.course.reload();
  }

  /** The latest version of the draft (E4). */
  protected readonly draftResource = this.generator.draftResource(
    () => this.cohortId(),
    () => this.requestId(),
  );

  /** The draft shown: the last one read, updated with each answer of llm-service. */
  protected readonly draft = linkedSignal<DraftView | undefined>(() =>
    this.draftResource.hasValue() ? this.draftResource.value() : undefined,
  );

  protected readonly loadError = computed<DraftErrorView | null>(() =>
    this.draftResource.error() ? describeDraftError(this.draftResource.error(), this.t) : null,
  );

  /** Questions of the draft, whatever their review status. */
  protected readonly questionTotal = computed(() => {
    const counts = this.draft()?.counts;
    return counts ? counts.pending + counts.approved + counts.discarded : 0;
  });

  protected readonly filter = signal<DraftFilter>('ALL');

  /** HU120: the version and the import explain their rules here, not in paragraphs. */
  protected readonly help = THEORY_HELP_TOPICS;

  protected readonly filterOptions = computed<GenericSegmentedOption[]>(() => {
    const counts = this.draft()?.counts;
    return [
      {
        value: 'ALL',
        label: this.t('theoretical.draftReview.filters.all'),
        count: this.questionTotal(),
      },
      {
        value: 'PENDING',
        label: this.t('theoretical.draftReview.filters.pending'),
        count: counts?.pending ?? 0,
      },
      {
        value: 'APPROVED',
        label: this.t('theoretical.draftReview.filters.approved'),
        count: counts?.approved ?? 0,
      },
      {
        value: 'DISCARDED',
        label: this.t('theoretical.draftReview.filters.discarded'),
        count: counts?.discarded ?? 0,
      },
    ];
  });

  /** List or grid; the list is the default, since each question is long to read. */
  protected readonly viewMode = signal<ViewMode>(savedViewMode(DRAFT_REVIEW_VIEW_KEY));

  protected setViewMode(mode: ViewMode): void {
    this.viewMode.set(mode);
    saveViewMode(DRAFT_REVIEW_VIEW_KEY, mode);
  }

  protected readonly typeLabels = GENERATED_QUESTION_TYPE_LABELS;

  /** On the last step the list stays folded behind "Ver todas en la revisión". */
  protected readonly reviewOpen = signal(false);

  /** A sample of what goes to the bank. */
  /** The version in review, as its badge says it. */
  protected readonly versionText = computed(() => {
    const current = this.draft();
    return current
      ? this.t('theoretical.draftReview.versionHeading', {
          version: current.version,
          status: this.t(`theoretical.draftReview.versionStatus.${current.status}`),
        })
      : '';
  });

  /** The approved version and, when llm-service says it, when it was approved. */
  protected readonly versionApproved = computed(() => {
    const current = this.draft();
    if (!current) {
      return '';
    }
    const date = current.approvedAt ? this.regional.dateTime(current.approvedAt) : '';
    return date
      ? this.t('theoretical.draftReview.versionApprovedAt', { version: current.version, date })
      : this.versionText();
  });

  /** How many of the questions of the version the filter leaves on screen. */
  protected readonly showingText = computed(() =>
    this.t(
      this.questionTotal() === 1
        ? 'theoretical.draftReview.showingOne'
        : 'theoretical.draftReview.showing',
      { shown: this.shown().length, total: this.questionTotal() },
    ),
  );

  /** What a clean import did, on one line. */
  protected readonly summaryLine = computed(() => {
    const summary = this.importSummary();
    return summary
      ? [
          this.countText('newCount', summary.created),
          ...(summary.existing > 0 ? [this.countText('existingShort', summary.existing)] : []),
          ...(summary.outsideCourse > 0
            ? [this.countText('outsideCourseCount', summary.outsideCourse)]
            : []),
          ...(summary.categoriesNotApplied > 0
            ? [this.countText('categoriesNotApplied', summary.categoriesNotApplied)]
            : []),
        ].join(' · ')
      : '';
  });

  protected readonly shown = computed(() =>
    filterQuestions(this.draft()?.questions ?? [], this.filter()),
  );

  private readonly pageHeader = viewChild<ElementRef<HTMLElement>>('pageHeader');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  /** What the page scrolls with: the shell panel, not the window. Found once it is in the document. */
  private scrollTarget: ScrollTarget | null = null;
  private readonly destroyed = inject(DestroyRef);
  private readonly listenToScroll = afterNextRender(() => {
    const target = this.scroller();
    const onScroll = (): void => this.onScroll();
    target.addEventListener('scroll', onScroll, { passive: true });
    this.destroyed.onDestroy(() => target.removeEventListener('scroll', onScroll));
  });

  /** HU120: whether the page went down far enough to offer the way back to the top. */
  protected readonly scrolledFar = signal(false);

  /** Whether the page has more below and is still near its start: the way down is offered. */
  protected readonly canGoToEnd = signal(false);

  /** The questions load and fold without a scroll: what the button offers is measured again. */
  private readonly measureScroll = afterEveryRender(() => this.onScroll());

  constructor() {
    bindCourseBankCrumbs(
      () => this.cohortId(),
      () => {
        const cohort = this.course.cohort();
        return cohort?.id === this.cohortId() ? cohortDisplayName(cohort) : undefined;
      },
    );
  }

  private scroller(): ScrollTarget {
    return (this.scrollTarget ??= scrollContainerOf(this.host.nativeElement));
  }

  protected onScroll(): void {
    const { top, height, viewport } = scrollMetrics(this.scroller());
    const scrollable = height > viewport;
    const atEnd = scrollable && top + viewport >= height - 1;
    const goesUp = top > BACK_TO_TOP_FROM_PX || atEnd;
    this.scrolledFar.set(goesUp);
    this.canGoToEnd.set(scrollable && !goesUp);
  }

  /** Closes the summary of the import; the focus goes to the top of the page, just above it. */
  protected dismissImport(): void {
    this.importResults.set(null);
    this.pageHeader()?.nativeElement.focus({ preventScroll: true });
  }

  /** Back to the top, without motion when the professor asked for less of it. */
  protected backToTop(): void {
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    this.scroller().scrollTo({ top: 0, behavior: reduced ? 'auto' : 'smooth' });
    this.pageHeader()?.nativeElement.focus({ preventScroll: true });
  }

  /** To the end of the page, without motion when the professor asked for less of it. */
  protected goToEnd(): void {
    const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const scroller = this.scroller();
    scroller.scrollTo({
      top: scrollMetrics(scroller).height,
      behavior: reduced ? 'auto' : 'smooth',
    });
  }

  /** HU120: the questions picked for an action on several at once. */
  protected readonly selectedIds = signal<ReadonlySet<string>>(new Set());

  /** HU92: the checkboxes and the bar show only on request; each version starts without them. */
  protected readonly selecting = linkedSignal<number | undefined, boolean>({
    source: () => this.draft()?.version,
    computation: (version, previous) =>
      previous?.source === version ? (previous?.value ?? false) : false,
  });

  /** The picked questions the professor sees, in the order of the list. */
  protected readonly selected = computed(() =>
    this.shown().filter(question => this.selectedIds().has(question.id)),
  );

  protected readonly allSelected = computed(
    () => this.shown().length > 0 && this.selected().length === this.shown().length,
  );

  /** The picked ones that approving changes: not approved yet, and approvable (CA of HU86). */
  protected readonly selectedToApprove = computed(() =>
    this.selected().filter(
      question => question.reviewStatus !== 'APPROVED' && canApproveQuestion(question),
    ),
  );

  /** The picked ones that discarding changes. */
  protected readonly selectedToDiscard = computed(() =>
    this.selected().filter(question => question.reviewStatus !== 'DISCARDED'),
  );

  /** The picked ones that can get a new text: an approved one has to go back to pending first. */
  protected readonly selectedToRegenerate = computed(() =>
    this.selected().filter(
      question => question.reviewStatus !== 'APPROVED' && canRegenerate(question),
    ),
  );

  /** The picked ones already reviewed, which can go back to pending (E6 records it as restored). */
  protected readonly selectedToRestore = computed(() =>
    this.selected().filter(question => question.reviewStatus !== 'PENDING'),
  );

  /** Questions with an action in flight. */
  protected readonly busyIds = signal<ReadonlySet<string>>(new Set());

  /** Questions the professor has to look at after a rejected approval. */
  protected readonly highlightedIds = signal<ReadonlySet<string>>(new Set());

  /** Whether an action on the whole draft is in flight. */
  protected readonly working = signal(false);

  /** Whether a batch of regenerations runs: only the questions it replaces are busy (H-55). */
  protected readonly regenerating = signal(false);

  /** What the bulk actions wait for: a whole-draft action or a batch of regenerations. */
  protected readonly locked = computed(() => this.working() || this.regenerating());

  protected readonly actionError = signal<DraftErrorView | null>(null);

  /** Result of the last action, for screen readers. */
  protected readonly announcement = signal('');

  protected readonly draftApprovable = computed(() => {
    const current = this.draft();
    return current !== undefined && canApproveDraft(current);
  });

  private readonly approveSetBox = viewChild<ElementRef<HTMLElement>>('approveSetBox');
  private wasApprovable: boolean | null = null;

  /**
   * When the last question gets approved, the page goes down to «Aprobar el conjunto y continuar»
   * and puts the focus on it: the next step is in front of the professor, with no scrolling. It
   * only reacts to the change, so opening a review that is already complete does not move the page.
   */
  private readonly goToApproveSet = effect(() => {
    const approvable = this.draftApprovable();
    const changed = this.wasApprovable === false && approvable;
    this.wasApprovable = approvable;
    if (!changed) return;
    afterNextRender(
      () => {
        const box = this.approveSetBox()?.nativeElement;
        if (!box) return;
        const reduced =
          typeof window.matchMedia === 'function' &&
          window.matchMedia('(prefers-reduced-motion: reduce)').matches;
        box.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'center' });
        box.querySelector<HTMLElement>('button')?.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  });

  protected readonly approvablePending = computed(() =>
    (this.draft()?.questions ?? []).filter(
      question => question.reviewStatus === 'PENDING' && canApproveQuestion(question),
    ),
  );

  /** Every pending question with attempts left, whatever the tab shows. */
  protected readonly regenerablePending = computed(() =>
    (this.draft()?.questions ?? []).filter(
      question => question.reviewStatus === 'PENDING' && canRegenerate(question),
    ),
  );

  protected readonly importable = computed(() => {
    const current = this.draft();
    return current ? importableQuestions(current) : [];
  });

  /** HU110: the professor's categories to choose from. */
  protected readonly categories = computed((): readonly ItemCategory[] =>
    this.categoryService.categories.hasValue() ? this.categoryService.categories.value() : [],
  );

  /**
   * The categories of each question, by question id. Like the AI correction, the draft does not
   * store them: a reload or another version of the draft starts over.
   */
  private readonly categoriesByQuestion = linkedSignal<
    number | undefined,
    ReadonlyMap<string, readonly number[]>
  >({
    source: () => this.draft()?.version,
    computation: () => new Map(),
  });

  /** The categories every question to import has: the ones the menu for all shows as checked. */
  protected readonly categoriesForAll = computed((): readonly number[] => {
    const questions = this.importable();
    return this.categories()
      .map(category => category.id)
      .filter(
        id =>
          questions.length > 0 &&
          questions.every(question => this.categoriesOf(question.id).includes(id)),
      );
  });

  protected readonly newCategoryName = signal('');
  protected readonly categoryBusy = signal(false);
  protected readonly categoryError = signal('');

  protected categoriesOf(questionId: string): readonly number[] {
    return this.categoriesByQuestion().get(questionId) ?? [];
  }

  /**
   * Checks or unchecks a category in the rows given, which never go past what a question can hold.
   * @param questionIds the rows
   * @param change the category and whether it is checked
   */
  private applyCategory(questionIds: readonly string[], { id, checked }: CategoryToggle): void {
    this.categoriesByQuestion.update(current => {
      const next = new Map(current);
      for (const questionId of questionIds) {
        const own = next.get(questionId) ?? [];
        if (!checked) {
          next.set(
            questionId,
            own.filter(category => category !== id),
          );
        } else if (!own.includes(id) && own.length < MAX_CATEGORIES_PER_ITEM) {
          next.set(questionId, [...own, id]);
        }
      }
      return next;
    });
  }

  protected toggleCategory(questionId: string, change: CategoryToggle): void {
    this.applyCategory([questionId], change);
  }

  protected toggleForAll(change: CategoryToggle): void {
    this.applyCategory(
      this.importable().map(question => question.id),
      change,
    );
  }

  /**
   * HU110: creates a category without leaving the page, already chosen where it was asked for.
   * @param name the name of the category
   * @param questionId the row it was created from; none is the menu for all
   */
  protected createCategory(name: string, questionId?: string): void {
    this.categoryError.set('');
    this.categoryBusy.set(true);
    this.categoryService.create(name).subscribe({
      next: created => {
        this.categoryBusy.set(false);
        this.newCategoryName.set('');
        const change = { id: created.id, checked: true };
        if (questionId) {
          this.toggleCategory(questionId, change);
        } else {
          this.toggleForAll(change);
        }
        this.announcement.set(this.t('theoryBankUi.categories.created', { name: created.name }));
      },
      error: (error: unknown) => {
        this.categoryBusy.set(false);
        this.categoryError.set(
          (isCategoryReadOnly(error) ? this.i18n.t(CATEGORY_READ_ONLY_KEY) : undefined) ??
            parseBackendError(this.i18n, error).fieldErrors['name'] ??
            errorCodeMessage(error, this.i18n) ??
            this.t('theoryBankUi.categories.saveFailed'),
        );
      },
    });
  }

  /** HU111: the bank of the course of the request, where the questions land. */
  protected readonly bankLink = computed(() => bankUrl(this.cohortId()));

  protected readonly generatorLink = ['/challenges/theoretical/generator'];
  protected readonly generatorParams = computed(() => ({
    [GENERATOR_COURSE_PARAM]: this.cohortId(),
  }));

  /** How many of the questions to add are of each type, in the order they first appear. */
  protected readonly typeChips = computed(() => {
    const counts = new Map<DraftQuestion['type'], number>();
    for (const question of this.importable()) {
      counts.set(question.type, (counts.get(question.type) ?? 0) + 1);
    }
    return [...counts].map(([type, count]) => ({
      count,
      label: this.t(GENERATED_QUESTION_TYPE_LABELS[type]),
    }));
  });

  /** Says the course by its name once the context of the page has it. */
  protected readonly addTitle = computed(() => {
    const cohort = this.course.cohort();
    const name = cohort?.id === this.cohortId() ? cohort.courseBaseName : undefined;
    const count = this.importable().length;
    return name
      ? this.t(this.countKey('addTitleNamed', count), { count, course: name })
      : this.countText('addTitle', count);
  });

  protected readonly importing = signal(false);
  protected readonly importedCount = signal(0);
  private readonly importResults = signal<ImportResult[] | null>(null);
  protected readonly importSummary = computed(() => {
    const results = this.importResults();
    return results ? summarizeImport(results) : null;
  });

  /** Everything went in: the success takes the place of the card that offers to add them. */
  protected readonly importedCleanly = computed(() => this.importSummary()?.failed.length === 0);

  protected readonly importTitle = computed(() => {
    const summary = this.importSummary();
    return summary?.failed.length === 0
      ? this.countText('importedCount', summary.created + summary.existing)
      : this.t('theoretical.draftReview.importDone');
  });

  /** The action waiting for the professor's confirmation, if any. */
  protected readonly confirming = signal<DraftConfirmation | null>(null);

  /** The question whose regeneration waits for the professor's confirmation (H-54). */
  private readonly pendingRegeneration = signal<DraftQuestion | null>(null);

  /** What the pending confirmation says, with the counts it affects. */
  protected readonly confirmation = computed((): DraftConfirmationView | null => {
    const kind = this.confirming();
    const current = this.draft();
    const pending = this.pendingRegeneration();
    if (!kind || !current || (kind === 'regenerateOne' && !pending)) {
      return null;
    }
    const prefix = 'theoretical.draftReview.confirm.' + kind;
    const left = pending?.regenerationsLeft ?? 0;
    const params = {
      position: pending?.position ?? 0,
      left,
      after: Math.max(left - 1, 0),
      max: MAX_REGENERATIONS,
      count:
        kind === 'approvePending'
          ? this.approvablePending().length
          : kind === 'import'
            ? this.importable().length
            : kind === 'discardSelected'
              ? this.selectedToDiscard().length
              : kind === 'regenerateSelected'
                ? this.selectedToRegenerate().length
                : kind === 'regeneratePending'
                  ? this.regenerablePending().length
                  : current.counts.approved,
      version: current.version,
      approved: this.countText('countApproved', current.counts.approved),
      discarded: this.countText('countDiscarded', current.counts.discarded),
    };
    const counted =
      kind === 'approvePending' ||
      kind === 'import' ||
      kind === 'discardSelected' ||
      kind === 'regenerateSelected' ||
      kind === 'regeneratePending';
    return {
      kind,
      title: this.t(prefix + (counted && params.count === 1 ? '.titleOne' : '.title'), params),
      message: this.t(prefix + '.message', params),
      confirmLabel: this.t(prefix + '.confirm', params),
      destructive: kind === 'forceApprove',
    };
  });

  /**
   * Runs the action the professor confirmed. The dialog is already closed, so a slow request
   * never leaves it open without a way to tell it is running.
   * @param kind the confirmed action
   */
  protected runConfirmed(kind: DraftConfirmation): void {
    this.confirming.set(null);
    switch (kind) {
      case 'approvePending':
        this.approveAllPending();
        break;
      case 'approveSet':
        this.approveDraft(false);
        break;
      case 'forceApprove':
        this.approveDraft(true);
        break;
      case 'import':
        this.importApproved();
        break;
      case 'discardSelected':
        this.reviewSelected('DISCARDED');
        break;
      case 'regenerateOne':
        this.regenerateConfirmed();
        break;
      case 'regenerateSelected':
        this.regenerateSelected();
        break;
      case 'regeneratePending':
        this.regenerateMany(this.regenerablePending());
        break;
    }
  }

  /** Another filter shows other questions: what was picked in the previous one is let go. */
  protected setFilter(value: string): void {
    this.filter.set(value as DraftFilter);
    this.selectedIds.set(new Set());
  }

  /** Leaving the selection lets go of what was picked, so nothing stays picked out of sight. */
  protected toggleSelecting(): void {
    this.selecting.update(selecting => !selecting);
    this.selectedIds.set(new Set());
  }

  protected select(questionId: string, picked: boolean): void {
    this.selectedIds.update(current => {
      const next = new Set(current);
      if (picked) {
        next.add(questionId);
      } else {
        next.delete(questionId);
      }
      return next;
    });
  }

  /** Picks every question of the tab, or lets them all go when they already are. */
  protected toggleAll(): void {
    this.selectedIds.set(
      this.allSelected() ? new Set() : new Set(this.shown().map(question => question.id)),
    );
  }

  /** Approves, discards or restores the picked questions that change, one by one, and lets them go. */
  protected reviewSelected(status: DraftQuestionReviewStatus): void {
    const questions = {
      APPROVED: this.selectedToApprove,
      DISCARDED: this.selectedToDiscard,
      PENDING: this.selectedToRestore,
    }[status]();
    this.reviewMany(questions, status, () => this.selectedIds.set(new Set()));
  }

  /** Regenerates the picked questions: only the ones that failed stay picked. */
  protected regenerateSelected(): void {
    this.regenerateMany(this.selectedToRegenerate(), failedIds =>
      this.selectedIds.set(new Set(failedIds)),
    );
  }

  /**
   * Regenerates some questions one by one (E7). Each call asks the model on its own, so a failure
   * does not cost the rest.
   * @param questions the questions to regenerate
   * @param done what to do at the end, with the ids of the ones that failed
   */
  private regenerateMany(
    questions: readonly DraftQuestion[],
    done: (failedIds: string[]) => void = () => undefined,
  ): void {
    if (questions.length === 0) {
      return;
    }
    const failed: { id: string; error: unknown }[] = [];
    this.regenerating.set(true);
    this.actionError.set(null);
    // The whole batch is reserved now: a question waiting for its turn cannot be regenerated, edited
    // or approved on its own, and each one is released as its own call ends.
    this.setBusyMany(
      questions.map(question => question.id),
      true,
    );
    // The notice of the last regeneration is not the one of this batch: it goes until the batch ends.
    this.announcement.set('');
    from(questions)
      .pipe(
        concatMap(question => {
          return this.generator
            .regenerateQuestion(this.cohortId(), this.requestId(), question.id)
            .pipe(
              tap(updated => {
                this.draft.update(current => (current ? withQuestion(current, updated) : current));
                this.unhighlight(question.id);
              }),
              catchError((error: unknown) => {
                failed.push({ id: question.id, error });
                return of(null);
              }),
              tap(() => this.setBusy(question.id, false)),
            );
        }),
        toArray(),
      )
      .subscribe(() => {
        this.regenerating.set(false);
        done(failed.map(({ id }) => id));
        const regeneratedCount = questions.length - failed.length;
        if (regeneratedCount > 0) {
          this.announcement.set(this.countText('announcements.regeneratedCount', regeneratedCount));
        }
        if (failed.length > 0) {
          // A regeneration cut by the gateway (504) may still have finished: read the draft again.
          if (failed.some(({ error }) => httpFailureOf(error)?.status === 504)) {
            this.draftResource.reload();
          }
          const failure = describeDraftError(failed[0].error, this.t);
          this.actionError.set({
            ...failure,
            message: `${this.countText('regenerateFailedCount', failed.length)} ${failure.message}`,
          });
        }
      });
  }

  /**
   * Runs what the professor asked on one question. A regeneration uses one of its attempts, so it
   * waits for the confirmation first (H-54).
   */
  protected act(question: DraftQuestion, action: DraftQuestionAction): void {
    if (action.kind === 'regenerate') {
      this.pendingRegeneration.set(question);
      this.confirming.set('regenerateOne');
      return;
    }
    this.sendAction(question, action);
  }

  /** Runs the regeneration of one question the professor confirmed. */
  private regenerateConfirmed(): void {
    const question = this.pendingRegeneration();
    this.pendingRegeneration.set(null);
    if (question) {
      this.sendAction(question, { kind: 'regenerate' });
    }
  }

  /** Sends one action on a question to llm-service (E5, E6, E7). */
  private sendAction(question: DraftQuestion, action: DraftQuestionAction): void {
    const cohortId = this.cohortId();
    const requestId = this.requestId();
    let call: Observable<DraftQuestion>;
    let done: string;
    switch (action.kind) {
      case 'review':
        // Every action of this page says its failure in actionError.
        call = this.generator.reviewQuestion(cohortId, requestId, question.id, action.status, {
          context: skipErrorToast(),
        });
        done = this.t('theoretical.draftReview.announcements.reviewed', {
          position: question.position,
          status: this.t('theoretical.draftReview.status.' + action.status),
        });
        break;
      case 'edit':
        call = this.generator.editQuestion(cohortId, requestId, question.id, action.edit);
        done = this.t('theoretical.draftReview.announcements.saved', {
          position: question.position,
        });
        break;
      case 'regenerate':
        call = this.generator.regenerateQuestion(cohortId, requestId, question.id);
        done = this.t('theoretical.draftReview.announcements.regenerated', {
          position: question.position,
        });
        break;
    }
    this.setBusy(question.id, true);
    this.actionError.set(null);
    call.subscribe({
      next: updated => {
        this.setBusy(question.id, false);
        this.draft.update(current => (current ? withQuestion(current, updated) : current));
        this.unhighlight(question.id);
        this.announcement.set(done);
      },
      error: (error: unknown) => {
        this.setBusy(question.id, false);
        // A regeneration cut by the gateway (504) may still have finished: read the draft again.
        if (httpFailureOf(error)?.status === 504) {
          this.draftResource.reload();
        }
        this.actionError.set(describeDraftError(error, this.t));
      },
    });
  }

  /** Approves every pending question that can be approved, one by one. */
  protected approveAllPending(): void {
    this.reviewMany(this.approvablePending(), 'APPROVED');
  }

  /**
   * Reviews some questions one by one (E6), in order, so a failure stops at the question it hit.
   * @param questions the questions to review
   * @param status what they become
   * @param done what to do once all of them are reviewed
   */
  private reviewMany(
    questions: readonly DraftQuestion[],
    status: DraftQuestionReviewStatus,
    done: () => void = () => undefined,
  ): void {
    if (questions.length === 0) {
      return;
    }
    this.working.set(true);
    this.actionError.set(null);
    from(questions)
      .pipe(
        concatMap(question =>
          this.generator.reviewQuestion(this.cohortId(), this.requestId(), question.id, status, {
            context: skipErrorToast(),
          }),
        ),
      )
      .subscribe({
        next: updated =>
          this.draft.update(current => (current ? withQuestion(current, updated) : current)),
        error: (error: unknown) => {
          this.working.set(false);
          this.actionError.set(describeDraftError(error, this.t));
        },
        complete: () => {
          this.working.set(false);
          done();
          this.announcement.set(
            this.countText(`announcements.${REVIEWED_COUNT_KEY[status]}`, questions.length),
          );
        },
      });
  }

  /**
   * Approves the whole set (E8).
   * @param acknowledgeRetiredSources whether the professor accepts questions from retired material
   */
  protected approveDraft(acknowledgeRetiredSources: boolean): void {
    this.working.set(true);
    this.actionError.set(null);
    this.generator
      .approveDraft(
        this.cohortId(),
        this.requestId(),
        acknowledgeRetiredSources ? { acknowledgeRetiredSources: true } : {},
        { context: skipErrorToast() },
      )
      .subscribe({
        next: approved => {
          this.working.set(false);
          this.draft.set(approved);
          this.highlightedIds.set(new Set());
          this.announcement.set(this.t('theoretical.draftReview.announcements.approvedSet'));
        },
        error: (error: unknown) => {
          this.working.set(false);
          const failure = describeDraftError(error, this.t);
          this.actionError.set(failure);
          this.highlightedIds.set(new Set(failure.questionIds));
        },
      });
  }

  /** Opens a new version in review from the approved one (E9). */
  protected openVersion(): void {
    this.working.set(true);
    this.actionError.set(null);
    this.generator.openDraftVersion(this.cohortId(), this.requestId()).subscribe({
      next: opened => {
        this.working.set(false);
        this.draft.set(opened);
        this.importResults.set(null);
        this.announcement.set(
          this.t('theoretical.draftReview.announcements.version', { version: opened.version }),
        );
      },
      error: (error: unknown) => {
        this.working.set(false);
        const failure = describeDraftError(error, this.t);
        // version_in_review_exists: there is already one, so load it.
        if (failure.conflict === 'version_in_review_exists') {
          this.draftResource.reload();
          this.announcement.set(failure.message);
          return;
        }
        this.actionError.set(failure);
      },
    });
  }

  /** Imports the approved questions into the bank, one by one (HU87). */
  protected importApproved(): void {
    const questions = this.importable();
    const generationRequestId = this.requestId();
    const courseCohortId = this.cohortId();
    // HU123: only a course known to have AI asks the AI correction. Otherwise the field says `false`
    // outright: left out, the backend would turn it on for generated questions, even without AI.
    const courseHasAi = this.courseHasAi();
    if (questions.length === 0 || this.importing() || this.courseLoading()) {
      return;
    }
    this.importing.set(true);
    this.importedCount.set(0);
    this.importResults.set(null);
    from(questions)
      .pipe(
        concatMap(question => {
          const request = toImportedItem(question, generationRequestId, {
            courseCohortId,
            categoryIds: this.categoriesOf(question.id),
            aiCorrection: courseHasAi,
          });
          const result: Observable<ImportResult> = request
            ? this.importer.importItem(request, courseCohortId, { context: skipErrorToast() }).pipe(
                map(({ created, outsideCourse, categoriesApplied }): ImportResult => ({
                  position: question.position,
                  outcome: created ? 'created' : 'existing',
                  outsideCourse,
                  categoriesNotApplied: categoriesApplied === false,
                })),
                catchError((error: unknown) =>
                  of<ImportResult>({
                    position: question.position,
                    outcome: 'failed',
                    reason: importFailureReason(error, this.t),
                  }),
                ),
              )
            : of<ImportResult>({
                position: question.position,
                outcome: 'unsupported',
                reason: this.t('theoretical.draftReview.importErrors.unsupported'),
              });
          return result.pipe(tap(() => this.importedCount.update(count => count + 1)));
        }),
        toArray(),
      )
      .subscribe(results => {
        this.importing.set(false);
        this.importResults.set(results);
        const summary = summarizeImport(results);
        this.announcement.set(
          this.t('theoretical.draftReview.announcements.imported', {
            created: summary.created,
            existing: summary.existing,
            failed: summary.failed.length,
          }),
        );
      });
  }

  private setBusyMany(questionIds: readonly string[], busy: boolean): void {
    this.busyIds.update(current => {
      const next = new Set(current);
      for (const id of questionIds) {
        if (busy) {
          next.add(id);
        } else {
          next.delete(id);
        }
      }
      return next;
    });
  }

  private setBusy(questionId: string, busy: boolean): void {
    this.busyIds.update(current => {
      const next = new Set(current);
      if (busy) {
        next.add(questionId);
      } else {
        next.delete(questionId);
      }
      return next;
    });
  }

  private unhighlight(questionId: string): void {
    this.highlightedIds.update(current => {
      const next = new Set(current);
      next.delete(questionId);
      return next;
    });
  }
}
