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
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { RouterLink, UrlTree } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCountdownTimer,
  GenericIcon,
  GenericModal,
  GenericStep,
  GenericStepper,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { StatusFamily, statusView } from '../../../../../core/ui/status/status-tone';

import {
  BUGS_ITEM,
  InlineAnswer,
  InlineBlank,
  InlineResult,
  LineRange,
  linesOf,
  rangeLabel,
} from '../../data-access/inline-attempt.models';
import {
  guessCodeLanguage,
  linesInRanges,
  unmarkLineSpan,
} from '../../data-access/inline-workbench';
import { ChallengeType } from '../../data-access/practical-challenges.models';
import {
  BlankAnswerChange,
  BlankAnswerViewComponent,
  BlankVerdict,
} from '../blank-answer-view/blank-answer-view.component';
import { BugLineMarkerComponent } from '../bug-line-marker/bug-line-marker.component';
import { CodeWorkbenchComponent } from '../code-workbench/code-workbench.component';
import { InlineStatementPanelComponent } from '../inline-statement-panel/inline-statement-panel.component';

let nextAttemptId = 0;

/** Panel of the side column. */
type SideTab = 'statement' | 'answer';

/**
 * The student's workbench of an inline challenge, in three steps: read the statement, answer on
 * the code and submit. Bug hunting marks lines; code completion answers each blank in its place.
 * The statement and the answer so far share a side column with tabs, the statement opens in a
 * comfortable reading mode and the code in a focus mode. Submitting first shows the answer to
 * review it. Once graded it shows the grade and, for each blank, whether it was right. The page
 * keeps the answer, saves it and submits it.
 */
@Component({
  selector: 'app-inline-attempt-workbench',
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCountdownTimer,
    GenericIcon,
    GenericModal,
    GenericStepper,
    GenericTabs,
    GenericTitle,
    OverlayFocusDirective,
    BlankAnswerViewComponent,
    BugLineMarkerComponent,
    CodeWorkbenchComponent,
    InlineStatementPanelComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="attempt" [attr.aria-labelledby]="titleId">
      <header class="head">
        <div class="titles">
          <p class="eyebrow">
            {{ 'inlineWorkbench.attempt.eyebrow' | t: { kind: kindLabel() } }}
          </p>
          <generic-title [level]="1" [attr.id]="titleId">{{ challengeTitle() }}</generic-title>
        </div>
        <div class="head-side">
          @if (showCountdown()) {
            <div class="deadline">
              <span>{{ 'inlineAttempt.timeLeft' | t }}</span>
              <generic-countdown-timer
                [label]="'kit.countdown.label' | t"
                [minuteUnit]="'kit.countdown.minuteUnit' | t"
                [expiredLabel]="'kit.countdown.expired' | t"
                [pauseLabel]="'kit.countdown.pause' | t"
                [resumeLabel]="'kit.countdown.resume' | t"
                [endsAt]="deadline()"
                (expired)="timeUp.emit()"
              />
            </div>
          }
          <generic-badge [tone]="status().tone" [appearance]="status().appearance" size="md">
            @if (status().icon; as icon) {
              <generic-icon [name]="icon" [size]="14" />
            }
            {{ statusLabel() }}
          </generic-badge>
        </div>
      </header>

      <ng-content select="[attemptNotice]" />

      @if (!focusMode()) {
        <nav
          class="flow"
          [class.flow-reading]="reading()"
          [attr.aria-label]="'inlineWorkbench.attempt.stepsLabel' | t"
        >
          <generic-stepper
            [steps]="steps()"
            [currentIndex]="stepIndex()"
            (stepClick)="onStep($event.index)"
          />
          <p class="flow-hint">{{ 'inlineWorkbench.attempt.stepHint' | t }}</p>
        </nav>
      }

      <div class="layout" [class.layout-reading]="reading()" [class.layout-focus]="focusMode()">
        <div class="editor">
          <app-code-workbench
            [fileName]="fileLabel()"
            [instruction]="instruction()"
            [status]="editorStatus()"
            [meta]="'inlineWorkbench.lineCount' | t: { count: lines().length }"
          >
            <div workbenchTools class="tools">
              @if (isBugHunting() && !locked() && markedLines() > 0) {
                <generic-button variant="ghost" size="sm" (click)="clearMarks()">
                  {{ 'inlineWorkbench.tools.clearMarks' | t }}
                </generic-button>
              }
              <generic-button variant="ghost" size="sm" (click)="focusMode.set(!focusMode())">
                {{
                  (focusMode() ? 'inlineWorkbench.tools.exitFocus' : 'inlineWorkbench.tools.focus')
                    | t
                }}
              </generic-button>
            </div>
            @if (isBugHunting()) {
              <app-bug-line-marker
                class="code-view"
                [lines]="lines()"
                [language]="codeLanguage()"
                [ranges]="answer().bugRanges"
                [readonly]="locked()"
                [label]="'inlineWorkbench.attempt.codeLabel' | t"
                [tag]="'inlineWorkbench.marker.studentTag' | t"
                (rangesChange)="setRanges($event)"
              />
            } @else {
              <app-blank-answer-view
                class="code-view"
                [source]="source()"
                [language]="codeLanguage()"
                [blanks]="blanks()"
                [answers]="answer().blanks"
                [verdicts]="verdicts()"
                [readonly]="locked()"
                [label]="'inlineWorkbench.attempt.codeLabel' | t"
                (answerChange)="setBlank($event)"
              />
            }
          </app-code-workbench>
          @if (undoMarks()) {
            <div class="undo" role="status">
              <span>{{ 'inlineWorkbench.marksCleared' | t }}</span>
              <generic-button variant="ghost" size="sm" (click)="undoClear()">
                {{ 'inlineWorkbench.undo' | t }}
              </generic-button>
            </div>
          }
        </div>

        @if (!focusMode()) {
          <aside class="side" [attr.aria-label]="'inlineWorkbench.attempt.sideLabel' | t">
            <generic-tabs
              #tabsRef
              [tabs]="tabs()"
              [activeId]="tab()"
              (tabChange)="selectTab($event.id)"
            />
            <div
              class="panel"
              role="tabpanel"
              [id]="tabsRef.panelId(tab())"
              [attr.aria-labelledby]="tabsRef.tabId(tab())"
            >
              @if (tab() === 'statement') {
                <app-inline-statement-panel
                  [statement]="statement()"
                  [reading]="reading()"
                  (readingChange)="reading.set($event)"
                />
              } @else if (isBugHunting()) {
                <div class="list-head">
                  <generic-title [level]="2">
                    {{ 'inlineWorkbench.attempt.marksTitle' | t }}
                  </generic-title>
                  <generic-badge tone="gold" appearance="soft" size="sm">
                    {{ 'inlineWorkbench.markedCount' | t: { count: markedLines() } }}
                  </generic-badge>
                </div>
                @if (answer().bugRanges.length === 0) {
                  <p class="hint">{{ 'inlineWorkbench.attempt.marksEmpty' | t }}</p>
                } @else {
                  <ul class="items">
                    @for (block of answer().bugRanges; track block.from) {
                      <li class="item">
                        <generic-button variant="link" size="sm" (click)="jumpTo(block)">
                          {{ blockLabel(block) }}
                        </generic-button>
                        @if (!locked()) {
                          <generic-button
                            variant="ghost"
                            size="sm"
                            iconOnly
                            [ariaLabel]="
                              'inlineWorkbench.removeBlock' | t: { lines: blockLabel(block) }
                            "
                            (click)="removeBlock(block)"
                          >
                            <generic-icon name="close" [size]="16" />
                          </generic-button>
                        }
                      </li>
                    }
                  </ul>
                }
              } @else {
                <div class="list-head">
                  <generic-title [level]="2">
                    {{ 'inlineWorkbench.attempt.progressTitle' | t }}
                  </generic-title>
                  <generic-badge tone="primary" appearance="soft" size="sm">
                    {{
                      'inlineWorkbench.attempt.progressCount'
                        | t: { done: answeredCount(), total: blanks().length }
                    }}
                  </generic-badge>
                </div>
                <ul class="items">
                  @for (blank of blanks(); track blank.blankId) {
                    <li class="item">
                      <generic-button variant="link" size="sm" (click)="focusBlank(blank.blankId)">
                        {{ 'inlineAttempt.blanks.label' | t: { n: blank.number } }}
                      </generic-button>
                      <!-- ui-review: @let declares template variables, it is not copy -->
                      @let done = isAnswered(blank);
                      @let view = blankStatus(done);
                      <generic-badge [tone]="view.tone" [appearance]="view.appearance" size="sm">
                        @if (view.icon; as icon) {
                          <generic-icon [name]="icon" [size]="12" />
                        }
                        {{
                          (done
                            ? 'inlineWorkbench.attempt.blankDone'
                            : 'inlineWorkbench.attempt.blankPending'
                          ) | t
                        }}
                      </generic-badge>
                    </li>
                  }
                </ul>
              }
            </div>
            <p class="tip">{{ tip() }}</p>
          </aside>
        }
      </div>

      <ng-content select="[attemptAlerts]" />

      @if (result(); as graded) {
        <generic-callout
          #resultCallout
          class="result"
          [tone]="resultTone()"
          [title]="resultTitle()"
          [live]="true"
        >
          @if (isBugHunting()) {
            <p>
              {{
                (bugsLocated()
                  ? 'inlineAttempt.result.bugsFound'
                  : 'inlineAttempt.result.bugsMissed'
                ) | t
              }}
            </p>
          } @else {
            <p>
              {{
                'inlineWorkbench.attempt.blanksScore'
                  | t: { correct: rightBlanks(), total: graded.items.length }
              }}
            </p>
          }
        </generic-callout>
      } @else if (incomplete(); as message) {
        <generic-callout tone="warning" density="compact" [live]="true">
          <p>{{ message }}</p>
        </generic-callout>
      }

      <div class="actions-bar">
        <p class="save-state" role="status">{{ saveStatus() }}</p>
        <div class="actions">
          @if (!submitted() && !result()) {
            <generic-button variant="primary" [disabled]="locked()" (click)="openReview()">
              {{ 'inlineWorkbench.attempt.review' | t }}
            </generic-button>
          } @else {
            <!-- Once graded, the way on is the summary (its item recap first), as a theoretical attempt. -->
            @if (backLink(); as link) {
              <a
                genericButton
                [variant]="result() && summaryLink() ? 'secondary' : 'primary'"
                [routerLink]="link"
              >
                {{ 'inlineWorkbench.attempt.back' | t }}
              </a>
            }
            @if (result() && summaryLink(); as link) {
              <a genericButton variant="primary" [routerLink]="link">
                {{ 'theoretical.attempt.result.viewSummary' | t }}
              </a>
            }
          }
        </div>
      </div>

      <generic-modal
        size="sm"
        [open]="reviewing()"
        [title]="'inlineWorkbench.submitModal.title' | t"
        [closeLabel]="'common.actions.close' | t"
        [dismissable]="!submitting()"
        (closed)="reviewing.set(false)"
      >
        <div class="summary">
          @if (isBugHunting()) {
            <p>
              {{
                'inlineWorkbench.submitModal.bugs'
                  | t: { count: markedLines(), lines: marksSummary() }
              }}
            </p>
          } @else {
            <ul class="summary-list">
              @for (blank of blanks(); track blank.blankId) {
                <li>
                  {{
                    'inlineWorkbench.submitModal.blank'
                      | t: { n: blank.number, answer: answer().blanks[blank.blankId] ?? '' }
                  }}
                </li>
              }
            </ul>
          }
          <p class="summary-warning">
            {{ 'inlineWorkbench.submitModal.warning' | t }}
          </p>
        </div>
        <div footer class="modal-actions">
          <generic-button variant="ghost" [disabled]="submitting()" (click)="reviewing.set(false)">
            {{ 'inlineWorkbench.submitModal.keepEditing' | t }}
          </generic-button>
          <!-- ui-review: confirm of the submit dialog, a zone of its own -->
          <generic-button
            variant="primary"
            [disabled]="submitting()"
            (click)="submitRequest.emit()"
          >
            {{ submitLabel() | t }}
          </generic-button>
        </div>
      </generic-modal>
    </section>
  `,
  styleUrl: './inline-attempt-workbench.component.css',
})
export class InlineAttemptWorkbenchComponent {
  /** Bug hunting or code completion. */
  readonly type = input.required<ChallengeType>();
  /** Name of the challenge, heading the workbench (not a native `title` tooltip). */
  readonly challengeTitle = input.required<string>();
  /** The statement, in Markdown. */
  readonly statement = input('');
  /** Code the student reads, with a `[[n]]` placeholder for each blank. */
  readonly source = input.required<string>();
  /** Blanks to answer, for code completion. */
  readonly blanks = input<readonly InlineBlank[]>([]);
  /** Language of the code; guessed from the code when unknown. */
  readonly language = input<string | null>(null);
  /** Name of the file the code comes from; a generic name when unknown. */
  readonly fileName = input('');
  /** The answer so far. */
  readonly answer = input.required<InlineAnswer>();
  /** Whether the answer can no longer change. */
  readonly locked = input(false);
  /** Whether the attempt was submitted. */
  readonly submitted = input(false);
  /** Whether the submission is being sent. */
  readonly submitting = input(false);
  /** Where the autosave stands, said politely. */
  readonly saveStatus = input('');
  /** The grade, once the attempt has it. */
  readonly result = input<InlineResult | undefined>(undefined);
  /** When the attempt closes; null when it has no deadline. */
  readonly deadline = input<string | null>(null);
  /** Where the student goes back once graded; null hides the link. */
  readonly backLink = input<string | readonly unknown[] | UrlTree | null>(null);
  /** The summary of the graded attempt (the practical review); null hides the link. */
  readonly summaryLink = input<string | readonly unknown[] | UrlTree | null>(null);
  /** Emits the answer after each change. */
  readonly answerChange = output<InlineAnswer>();
  /** Emits when the student confirmed the submission. */
  readonly submitRequest = output<void>();
  /** Emits when the countdown reaches zero. */
  readonly timeUp = output<void>();

  readonly titleId = `inline-attempt-title-${nextAttemptId++}`;
  readonly tab = signal<SideTab>('statement');
  readonly reading = signal(false);
  readonly focusMode = signal(false);
  readonly reviewing = signal(false);
  /** Marks removed by «Limpiar marcas», kept to undo it. */
  readonly undoMarks = signal<readonly LineRange[] | null>(null);
  /** Why the submission cannot be reviewed yet. */
  readonly incomplete = signal('');

  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly marker = viewChild(BugLineMarkerComponent);
  private readonly answerView = viewChild(BlankAnswerViewComponent);
  private readonly resultCallout = viewChild('resultCallout', { read: ElementRef });
  private wasSubmitting = false;
  /** Whether the attempt was seen without a grade, so a grade that arrives later is brought in. */
  private sawUngraded = false;

  readonly isBugHunting = computed(() => this.type() === ChallengeType.BugHunting);
  readonly lines = computed(() => linesOf(this.source()));
  readonly codeLanguage = computed(() => this.language() ?? guessCodeLanguage(this.source()));
  readonly markedLines = computed(() => linesInRanges(this.answer().bugRanges).length);
  readonly answeredCount = computed(
    () => this.blanks().filter(blank => this.isAnswered(blank)).length,
  );
  readonly showCountdown = computed(() => !!this.deadline() && !this.submitted() && !this.result());

  readonly kindLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`inlineAttempt.kind.${this.type()}`);
  });

  readonly fileLabel = computed(() => {
    this.i18n.lang();
    return this.fileName() || this.i18n.t('inlineWorkbench.attempt.fileLabel');
  });

  readonly status = computed(() => statusView(this.statusFamily()));

  readonly statusLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.submitted() || this.result()
        ? 'inlineWorkbench.attempt.statusSubmitted'
        : 'inlineWorkbench.attempt.statusInProgress',
    );
  });

  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return [
      { id: 'read', label: this.i18n.t('inlineWorkbench.attempt.steps.read') },
      { id: 'answer', label: this.i18n.t('inlineWorkbench.attempt.steps.answer') },
      { id: 'submit', label: this.i18n.t('inlineWorkbench.attempt.steps.submit') },
    ];
  });

  readonly stepIndex = computed(() =>
    this.submitted() || this.result() ? 2 : this.reading() ? 0 : 1,
  );

  readonly tabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'statement', label: this.i18n.t('inlineWorkbench.tabs.statement') },
      {
        id: 'answer',
        label: this.i18n.t(
          this.isBugHunting() ? 'inlineWorkbench.tabs.marks' : 'inlineWorkbench.tabs.progress',
        ),
      },
    ];
  });

  readonly instruction = computed(() => {
    this.i18n.lang();
    if (this.isBugHunting()) return this.i18n.t('inlineWorkbench.attempt.instructionBugs');
    return this.i18n.t(
      this.blanks().some(blank => blank.kind === 'FREE_TEXT')
        ? 'inlineWorkbench.attempt.instructionWritten'
        : 'inlineWorkbench.attempt.instructionOptions',
    );
  });

  readonly tip = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.isBugHunting() ? 'inlineWorkbench.attempt.tipBugs' : 'inlineWorkbench.attempt.tipBlanks',
    );
  });

  readonly editorStatus = computed(() => {
    this.i18n.lang();
    return this.isBugHunting()
      ? this.i18n.t('inlineWorkbench.markedCount', { count: this.markedLines() })
      : this.i18n.t('inlineWorkbench.attempt.progressCount', {
          done: this.answeredCount(),
          total: this.blanks().length,
        });
  });

  /** Marked blocks, as «11, 15–17». */
  readonly marksSummary = computed(() => this.answer().bugRanges.map(rangeLabel).join(', '));

  /** How each blank was graded, by blank id. */
  readonly verdicts = computed<Record<string, BlankVerdict>>(() => {
    const result = this.result();
    return result
      ? Object.fromEntries(
          result.items
            .filter(item => item.itemId !== BUGS_ITEM)
            .map(item => [item.itemId, item.correct ? 'right' : 'wrong']),
        )
      : {};
  });

  readonly bugsLocated = computed(
    () => this.result()?.items.find(item => item.itemId === BUGS_ITEM)?.correct ?? false,
  );

  readonly rightBlanks = computed(
    () => this.result()?.items.filter(item => item.correct).length ?? 0,
  );

  readonly resultTone = computed(() => {
    const quality = this.result()?.quality ?? 0;
    return quality >= 100 ? 'success' : quality > 0 ? 'warning' : 'danger';
  });

  readonly resultTitle = computed(() => {
    this.i18n.lang();
    const quality = new Intl.NumberFormat(this.i18n.lang(), { maximumFractionDigits: 2 }).format(
      this.result()?.quality ?? 0,
    );
    return this.i18n.t('inlineWorkbench.attempt.result', { quality });
  });

  readonly submitLabel = computed(() =>
    this.submitting() ? 'inlineAttempt.submit.submitting' : 'inlineWorkbench.submitModal.confirm',
  );

  constructor() {
    // The review closes once the submission ends, well or badly, or the grade arrives.
    effect(() => {
      const submitting = this.submitting();
      const graded = !!this.result() || this.submitted();
      untracked(() => {
        if ((this.wasSubmitting && !submitting) || graded) this.reviewing.set(false);
        this.wasSubmitting = submitting;
      });
    });
    // A grade that arrives while the student is on the page is brought into view: it sits under
    // the code, behind the actions bar. An attempt opened already graded is left where it opens.
    effect(() => {
      const graded = !!this.result();
      untracked(() => {
        if (!graded) {
          this.sawUngraded = true;
          return;
        }
        if (!this.sawUngraded) return;
        this.sawUngraded = false;
        afterNextRender(
          () =>
            (this.resultCallout()?.nativeElement as HTMLElement | undefined)?.scrollIntoView?.({
              block: 'center',
            }),
          { injector: this.injector },
        );
      });
    });
  }

  /**
   * Whether a blank has an answer.
   * @param blank the blank
   * @returns true when it was picked or written
   */
  isAnswered(blank: InlineBlank): boolean {
    return (this.answer().blanks[blank.blankId] ?? '').trim() !== '';
  }

  /**
   * Badge of a blank in the progress list.
   * @param done whether the blank has an answer
   * @returns its status view
   */
  blankStatus(done: boolean): ReturnType<typeof statusView> {
    return statusView(done ? 'done' : 'idle');
  }

  /**
   * Readable lines of a block.
   * @param block the block
   * @returns «Línea 5» or «Líneas 5–7»
   */
  blockLabel(block: LineRange): string {
    return block.from === block.to
      ? this.i18n.t('inlineWorkbench.lineLabel', { line: block.from })
      : this.i18n.t('inlineWorkbench.blockLabel', { from: block.from, to: block.to });
  }

  /**
   * A step of the flow: reading opens the statement, answering goes to the code and submitting
   * opens the review.
   * @param index the step clicked
   */
  onStep(index: number): void {
    if (index === 0) {
      this.tab.set('statement');
      this.reading.set(true);
    } else if (index === 1) {
      this.reading.set(false);
      this.tab.set('answer');
    } else if (!this.submitted() && !this.result()) {
      this.openReview();
    }
  }

  /**
   * Shows a panel of the side column; the answer panel leaves the reading mode.
   * @param id the tab
   */
  selectTab(id: string): void {
    const tab: SideTab = id === 'answer' ? 'answer' : 'statement';
    if (tab === 'answer') this.reading.set(false);
    this.tab.set(tab);
  }

  /**
   * Replaces the marked lines.
   * @param ranges the blocks marked
   */
  setRanges(ranges: LineRange[]): void {
    this.undoMarks.set(null);
    this.incomplete.set('');
    this.answerChange.emit({ ...this.answer(), bugRanges: ranges });
  }

  /**
   * Answers a blank; an empty answer leaves it unanswered.
   * @param change the blank and its answer
   */
  setBlank(change: BlankAnswerChange): void {
    const blanks = { ...this.answer().blanks };
    if (change.value) {
      blanks[change.blankId] = change.value;
    } else {
      delete blanks[change.blankId];
    }
    this.incomplete.set('');
    this.answerChange.emit({ ...this.answer(), blanks });
  }

  /**
   * Unmarks a block of the list.
   * @param block the block
   */
  removeBlock(block: LineRange): void {
    this.setRanges(unmarkLineSpan(this.answer().bugRanges, block.from, block.to));
  }

  /** Unmarks every line, keeping them to undo it. */
  clearMarks(): void {
    const marks = this.answer().bugRanges;
    this.setRanges([]);
    this.undoMarks.set(marks);
  }

  /** Brings back the marks «Limpiar marcas» removed. */
  undoClear(): void {
    const marks = this.undoMarks();
    if (!marks) return;
    this.setRanges([...marks]);
  }

  /**
   * Goes to the first line of a block in the code.
   * @param block the block
   */
  jumpTo(block: LineRange): void {
    this.marker()?.focusLine(block.from);
  }

  /**
   * Goes to the control of a blank in the code.
   * @param blankId the blank
   */
  focusBlank(blankId: string): void {
    this.answerView()?.focusBlank(blankId);
  }

  /**
   * Opens the review of the answer, or says what is missing and goes there: a bug hunting answer
   * needs a marked line and a code completion one every blank.
   */
  openReview(): void {
    if (this.locked()) return;
    if (this.isBugHunting() && this.markedLines() === 0) {
      this.incomplete.set(this.i18n.t('inlineWorkbench.attempt.needsMarks'));
      this.marker()?.focusLine(1);
      return;
    }
    const missing = this.blanks().filter(blank => !this.isAnswered(blank));
    if (!this.isBugHunting() && missing.length > 0) {
      this.incomplete.set(
        this.i18n.t('inlineWorkbench.attempt.needsBlanks', { count: missing.length }),
      );
      this.focusBlank(missing[0].blankId);
      return;
    }
    this.incomplete.set('');
    this.reviewing.set(true);
  }

  private statusFamily(): StatusFamily {
    return this.submitted() || this.result() ? 'done' : 'running';
  }
}
