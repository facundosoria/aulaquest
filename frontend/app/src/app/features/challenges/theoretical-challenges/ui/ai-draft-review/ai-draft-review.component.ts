import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Observable, Subscription, concatMap, from, last, of, switchMap, tap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDrawer,
  GenericIcon,
  GenericIconButton,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { skipErrorToast } from '../../../../../core/http';

import {
  AiQuizDraft,
  AiQuizProgress,
  AiQuizResult,
  aiQuizErrorView,
} from '../../data-access/ai-quiz.rules';
import { AiQuizService } from '../../data-access/ai-quiz.service';
import {
  canApproveQuestion,
  describeDraftError,
  withQuestion,
} from '../../data-access/draft-review.rules';
import {
  DraftQuestion,
  DraftQuestionReviewStatus,
  GENERATED_QUESTION_TYPE_LABELS,
} from '../../data-access/question-generator.models';
import { httpFailureOf } from '../../data-access/question-generator.rules';
import { QuestionGeneratorService } from '../../data-access/question-generator.service';
import {
  DraftQuestionAction,
  DraftQuestionCardComponent,
} from '../draft-question-card/draft-question-card.component';
import { QuizQuestionRow } from '../quiz-composer/quiz-composer.models';
import { QuizQuestionRowComponent } from '../quiz-composer/quiz-question-row.component';

/** One generated question as a row of the quiz list. */
interface ReviewLine {
  question: DraftQuestion;
  row: QuizQuestionRow;
  /** Whether it can be approved: a question the model failed to write cannot. */
  approvable: boolean;
}

/**
 * The questions "Crear con IA" generated, reviewed inside the quiz: the professor approves, discards,
 * edits or regenerates each one with the same card as the generator (E5, E6, E7), and only the
 * approved ones are added, through the course bank. Nothing is approved without a person.
 *
 * The draft is a model: the quiz keeps it, so the review survives moving between its steps.
 */
@Component({
  selector: 'app-ai-draft-review',
  imports: [
    DraftQuestionCardComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDrawer,
    GenericIcon,
    GenericIconButton,
    NgTemplateOutlet,
    OverlayFocusDirective,
    QuizQuestionRowComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './ai-draft-review.component.css',
  template: `
    @if (layout() === 'picker') {
      <!-- Figma 2.11f: the drafts inside the «Agregar preguntas» panel, ticked to be added. -->
      <section class="ai-picker" aria-labelledby="ai-picker-title">
        <header class="ai-picker-head">
          <h3 id="ai-picker-title">
            {{ 'myQuiz.wizard.panel.drafts' | t: { count: lines().length } }}
          </h3>
          <p class="hint">{{ 'myQuiz.wizard.panel.draftsHint' | t }}</p>
        </header>
        @if (actionError(); as message) {
          <generic-callout
            tone="danger"
            role="alert"
            [title]="'theoretical.aiReview.actionFailed' | t"
          >
            <p>{{ message }}</p>
          </generic-callout>
        }
        <ul class="ai-picker-list">
          @for (line of lines(); track line.question.id) {
            <li class="ai-picker-row" [class.is-picked]="picked().has(line.question.id)">
              <generic-checkbox
                [label]="'myQuiz.composer.selectQuestion' | t: { statement: line.row.statement }"
                [checked]="picked().has(line.question.id)"
                [disabled]="!line.approvable || adding()"
                (checkedChange)="setPicked(line.question.id, $event)"
              />
              <span class="ai-picker-text">
                <span class="ai-picker-statement">{{ line.row.statement }}</span>
                <span class="hint">{{ line.row.typeLabel }}</span>
              </span>
              <generic-badge tone="gold" size="sm">
                {{ 'myQuiz.wizard.panel.draftBadge' | t }}
              </generic-badge>
              <button
                genericIconButton
                type="button"
                size="sm"
                [attr.aria-haspopup]="'dialog'"
                [attr.aria-label]="'myQuiz.aiReview.viewAria' | t: { position: line.row.position }"
                (click)="openId.set(line.question.id)"
              >
                <generic-icon name="edit" [size]="16" />
              </button>
            </li>
          }
        </ul>
        @if (addError(); as message) {
          <generic-callout
            tone="danger"
            role="alert"
            [title]="'theoretical.aiReview.addFailed' | t"
          >
            <p>{{ message }}</p>
          </generic-callout>
        }
        <p class="hint" role="status">
          @if (adding()) {
            {{ progressLabel() }}
          }
        </p>
        <ng-container [ngTemplateOutlet]="cardDrawer" />
      </section>
    } @else {
      <section class="ai-review" aria-labelledby="ai-review-title">
        <header class="ai-review-head">
          <h3 id="ai-review-title" tabindex="-1">{{ 'theoretical.aiReview.title' | t }}</h3>
          <p class="summary">
            {{ 'theoretical.aiReview.summary' | t: { pending: pending(), approved: approved() } }}
          </p>
          <p class="hint">{{ 'theoretical.aiReview.hint' | t }}</p>
        </header>

        @if (actionError(); as message) {
          <generic-callout
            tone="danger"
            role="alert"
            [title]="'theoretical.aiReview.actionFailed' | t"
          >
            <p>{{ message }}</p>
          </generic-callout>
        }

        <!-- The same rows as the quiz, numbered after its questions; the card opens beside them. -->
        <ol class="ai-review-list" [class.is-grid]="view() === 'cards'">
          @for (line of lines(); track line.question.id) {
            <li app-quiz-question-row [class.is-compact]="view() === 'cards'" [row]="line.row">
              <!-- Not in the quiz yet, so not draggable: a spacer keeps the columns aligned. -->
              <span class="drag-handle" aria-hidden="true"></span>
              <span aiActions class="ai-actions">
                <generic-button
                  variant="ghost"
                  size="sm"
                  [attr.aria-haspopup]="'dialog'"
                  [attr.aria-label]="
                    'myQuiz.aiReview.viewAria' | t: { position: line.row.position }
                  "
                  (click)="openId.set(line.question.id)"
                >
                  {{ 'myQuiz.aiReview.view' | t }}
                </generic-button>
                @if (line.question.reviewStatus === 'PENDING' && line.approvable) {
                  <generic-button
                    variant="ghost"
                    size="sm"
                    [disabled]="busyIds().has(line.question.id) || adding()"
                    [attr.aria-label]="
                      'myQuiz.aiReview.approveAria' | t: { position: line.row.position }
                    "
                    (click)="act(line.question, { kind: 'review', status: 'APPROVED' })"
                  >
                    {{ 'myQuiz.aiReview.approve' | t }}
                  </generic-button>
                }
                <generic-button
                  variant="ghost"
                  size="sm"
                  [destructive]="true"
                  [disabled]="busyIds().has(line.question.id) || adding()"
                  [attr.aria-label]="
                    'myQuiz.aiReview.discardAria' | t: { position: line.row.position }
                  "
                  (click)="act(line.question, { kind: 'review', status: 'DISCARDED' })"
                >
                  {{ 'myQuiz.aiReview.discard' | t }}
                </generic-button>
              </span>
            </li>
          }
        </ol>

        <ng-container [ngTemplateOutlet]="cardDrawer" />

        @if (addError(); as message) {
          <generic-callout
            tone="danger"
            role="alert"
            [title]="'theoretical.aiReview.addFailed' | t"
          >
            <p>{{ message }}</p>
          </generic-callout>
        }

        <footer class="ai-review-actions">
          <p class="progress" role="status">
            @if (adding()) {
              {{ progressLabel() }}
            }
          </p>
          <generic-button variant="ghost" [disabled]="adding()" (click)="dismissed.emit()">
            {{ 'theoretical.aiReview.dismiss' | t }}
          </generic-button>
          <generic-button
            variant="primary"
            [disabled]="approved() === 0 || adding()"
            (click)="add()"
          >
            {{ 'theoretical.aiReview.add' | t: { count: approved() } }}
          </generic-button>
        </footer>
      </section>
    }
    <ng-template #cardDrawer>
      <!--
        One generated question at a time, in a side panel as the question editor: the list keeps its
        place and its scroll. Its foot walks through the generated questions, so the review goes on
        without coming back to the list; a discarded one leaves it and the panel shows the next.
      -->
      <generic-drawer
        side="right"
        size="lg"
        [open]="openLine() !== null"
        [title]="
          openLine()
            ? ('myQuiz.aiReview.drawerTitle' | t: { position: openLine()!.row.position })
            : ''
        "
        [closeLabel]="'myQuiz.aiReview.close' | t"
        (closed)="openId.set(null)"
      >
        @if (openLine(); as line) {
          <app-draft-question-card
            [question]="line.question"
            [editable]="editable()"
            [busy]="busyIds().has(line.question.id) || adding()"
            [highlighted]="line.question.reviewStatus === 'PENDING'"
            (action)="act(line.question, $event)"
          />
        }
        <nav footer class="ai-nav" [attr.aria-label]="'myQuiz.aiReview.navLabel' | t">
          <generic-button
            variant="ghost"
            size="sm"
            [disabled]="openIndex() <= 0"
            (click)="step(-1)"
          >
            ← {{ 'myQuiz.aiReview.previous' | t }}
          </generic-button>
          <span class="ai-nav-count" aria-live="polite">
            {{ 'myQuiz.aiReview.counter' | t: { current: openIndex() + 1, total: lines().length } }}
          </span>
          <generic-button
            variant="ghost"
            size="sm"
            [disabled]="openIndex() >= lines().length - 1"
            (click)="step(1)"
          >
            {{ 'myQuiz.aiReview.next' | t }} →
          </generic-button>
        </nav>
      </generic-drawer>
    </ng-template>
  `,
})
export class AiDraftReviewComponent {
  private readonly generator = inject(QuestionGeneratorService);
  private readonly aiQuiz = inject(AiQuizService);
  private readonly i18n = inject(I18nPort);

  /** The course of the request, where the approved questions land in the bank. */
  readonly cohortId = input.required<string>();

  /** The generated draft, kept by the quiz and updated after every action. */
  readonly draft = model.required<AiQuizDraft>();

  /** The view of the quiz list, so the generated questions read as part of it: rows or cards. */
  readonly view = input<'list' | 'cards'>('list');

  /** How many questions the quiz already has: the generated ones are numbered after them. */
  readonly startAt = input(0);

  /**
   * `picker` lists the drafts with a check, inside the «Agregar preguntas» panel of the wizard
   * (Figma 2.11f): nothing is sent until the panel adds them with {@link addPicked}.
   */
  readonly layout = input<'list' | 'picker'>('list');

  /** The drafts ticked in the picker, by id. */
  readonly picked = model<ReadonlySet<string>>(new Set());

  /** The approved questions are in the bank, ready to join the quiz. */
  readonly added = output<AiQuizResult>();

  /** The professor closed the review without adding anything; the request stays in the generator. */
  readonly dismissed = output<void>();

  protected readonly questions = computed(() => this.draft().draft.questions);
  protected readonly editable = computed(() => this.draft().draft.status === 'IN_REVIEW');
  protected readonly pending = computed(
    () => this.questions().filter(question => question.reviewStatus === 'PENDING').length,
  );
  protected readonly approved = computed(
    () => this.questions().filter(question => question.reviewStatus === 'APPROVED').length,
  );

  /** The question whose card is open in the side panel, or null. */
  protected readonly openId = signal<string | null>(null);

  /** The questions still in play, as rows: a discarded one leaves the list. */
  protected readonly lines = computed((): ReviewLine[] => {
    this.i18n.lang();
    return this.questions()
      .filter(question => question.reviewStatus !== 'DISCARDED')
      .map((question, index) => ({
        question,
        approvable: canApproveQuestion(question),
        row: {
          key: `ai-${question.id}`,
          position: this.startAt() + index + 1,
          statement: question.statement,
          typeLabel: this.t(GENERATED_QUESTION_TYPE_LABELS[question.type]),
          pointsInput: '',
          pointsError: '',
          pointsHidden: true,
          pendingBankWrite: false,
          aiReview: question.reviewStatus === 'APPROVED' ? 'APPROVED' : 'PENDING',
        },
      }));
  });

  protected readonly busyIds = signal<ReadonlySet<string>>(new Set());
  protected readonly actionError = signal<string | null>(null);
  private readonly addingState = signal(false);
  /** Whether the approved questions are being added; the parent only reads it. */
  readonly adding = this.addingState.asReadonly();
  protected readonly addError = signal<string | null>(null);
  private readonly progress = signal<AiQuizProgress | null>(null);

  protected readonly progressLabel = computed(() => {
    this.i18n.lang();
    const current = this.progress();
    return current?.stage === 'importing' && current.total > 0
      ? this.t('theoretical.aiQuiz.steps.importingCount', {
          done: current.done,
          total: current.total,
        })
      : this.t('theoretical.aiReview.adding');
  });

  /** Where the open question sits among the ones still in play; -1 when none is open. */
  protected readonly openIndex = computed(() =>
    this.lines().findIndex(line => line.question.id === this.openId()),
  );

  /** The open question as a line of the list; null once it is closed or has left the list. */
  protected readonly openLine = computed(() => this.lines()[this.openIndex()] ?? null);

  private subscription: Subscription | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.subscription?.unsubscribe());
  }

  /** Shows the previous (-1) or the next (1) generated question in the drawer. */
  protected step(by: -1 | 1): void {
    const target = this.lines()[this.openIndex() + by];
    if (target) this.openId.set(target.question.id);
  }

  /** Runs what the professor asked on one question (E5, E6, E7), as the draft review page does. */
  protected act(question: DraftQuestion, action: DraftQuestionAction): void {
    const { requestId } = this.draft();
    const cohortId = this.cohortId();
    let call: Observable<DraftQuestion>;
    switch (action.kind) {
      case 'review':
        call = this.generator.reviewQuestion(cohortId, requestId, question.id, action.status, {
          context: skipErrorToast(),
        });
        break;
      case 'edit':
        call = this.generator.editQuestion(cohortId, requestId, question.id, action.edit);
        break;
      case 'regenerate':
        call = this.generator.regenerateQuestion(cohortId, requestId, question.id);
        break;
    }
    this.setBusy(question.id, true);
    this.actionError.set(null);
    call.subscribe({
      next: updated => {
        this.setBusy(question.id, false);
        // Discarded while open: the drawer goes on with the question after it (or before, at the end).
        if (updated.reviewStatus === 'DISCARDED' && this.openId() === question.id) {
          const lines = this.lines();
          const index = lines.findIndex(line => line.question.id === question.id);
          const neighbour = lines[index + 1] ?? lines[index - 1];
          this.openId.set(neighbour?.question.id ?? null);
        }
        this.draft.update(current => ({ ...current, draft: withQuestion(current.draft, updated) }));
      },
      error: (error: unknown) => {
        this.setBusy(question.id, false);
        // A regeneration cut by the gateway (504) may still have finished: read the draft again.
        if (httpFailureOf(error)?.status === 504) {
          // error-toast-exempt: the 504 is already told below; a draft not read again stays as it was.
          this.generator.fetchDraft(cohortId, requestId).subscribe({
            next: fresh => this.draft.update(current => ({ ...current, draft: fresh })),
            error: () => undefined,
          });
        }
        this.actionError.set(describeDraftError(error, this.t).message);
      },
    });
  }

  /** Adds the approved questions: the rest is left out of the set and never reaches the bank. */
  protected add(): void {
    if (this.adding() || this.approved() === 0) return;
    this.addingState.set(true);
    this.addError.set(null);
    this.progress.set(null);
    this.subscription = this.aiQuiz
      .addApproved(this.cohortId(), this.draft().requestId, step => this.progress.set(step))
      .subscribe({
        next: result => {
          this.addingState.set(false);
          this.added.emit(result);
        },
        error: (error: unknown) => {
          this.addingState.set(false);
          this.addError.set(aiQuizErrorView(error, this.t).message);
        },
      });
  }

  protected setPicked(id: string, checked: boolean): void {
    this.picked.update(current => {
      const next = new Set(current);
      if (checked) next.add(id);
      else next.delete(id);
      return next;
    });
  }

  /**
   * The picker's add: each draft still in play is marked approved when ticked and pending when
   * not, with the same review call as the list, and then the approved ones are added as {@link add}
   * does. Emits `added` once they are in the bank.
   */
  addPicked(): void {
    // ponytail: one review call per changed question, in series (only those whose status differs;
    // an unticked one goes back to PENDING so `addApproved` leaves it out). A batch review endpoint
    // would make this a single round trip.
    if (this.adding()) return;
    const { requestId } = this.draft();
    const cohortId = this.cohortId();
    const changes = this.lines().flatMap(line => {
      const status: DraftQuestionReviewStatus =
        this.picked().has(line.question.id) && line.approvable ? 'APPROVED' : 'PENDING';
      return line.question.reviewStatus === status ? [] : [{ id: line.question.id, status }];
    });
    this.addingState.set(true);
    this.addError.set(null);
    this.progress.set(null);
    const reviews$: Observable<unknown> = changes.length
      ? from(changes).pipe(
          concatMap(change =>
            this.generator
              .reviewQuestion(cohortId, requestId, change.id, change.status, {
                context: skipErrorToast(),
              })
              .pipe(
                tap(updated =>
                  this.draft.update(current => ({
                    ...current,
                    draft: withQuestion(current.draft, updated),
                  })),
                ),
              ),
          ),
          last(),
        )
      : of(null);
    this.subscription = reviews$
      .pipe(
        switchMap(() =>
          this.aiQuiz.addApproved(cohortId, requestId, step => this.progress.set(step)),
        ),
      )
      .subscribe({
        next: result => {
          this.addingState.set(false);
          this.added.emit(result);
        },
        error: (error: unknown) => {
          this.addingState.set(false);
          this.addError.set(aiQuizErrorView(error, this.t).message);
        },
      });
  }

  private setBusy(id: string, busy: boolean): void {
    this.busyIds.update(current => {
      const next = new Set(current);
      if (busy) next.add(id);
      else next.delete(id);
      return next;
    });
  }

  private readonly t = (key: string, params?: Record<string, string | number>): string =>
    this.i18n.t(key, params);
}
