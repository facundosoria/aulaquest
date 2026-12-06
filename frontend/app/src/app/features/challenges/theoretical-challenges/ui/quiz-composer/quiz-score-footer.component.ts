import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  output,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericProgress,
  GenericSegmented,
  GenericSelect,
  GenericSelectOption,
  GenericSwitch,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { THEORY_HELP_TOPICS } from '../../help-topics';

export type ScoreTone = 'success' | 'danger' | 'gold';

/**
 * Colour of the score bar for a total against the full score, both in cents. A total within the
 * tolerance the composer accepts for rounding (99,99 of 100) is green too; the save normalizes
 * that shortfall to an exact total.
 */
export function scoreTone(
  totalCents: number,
  fullScoreCents: number,
  withinTolerance = false,
): ScoreTone {
  if (withinTolerance || totalCents === fullScoreCents) return 'success';
  if (totalCents > fullScoreCents || totalCents * 2 < fullScoreCents) return 'danger';
  return 'gold';
}

/**
 * The footer of the composer's question step: one row, in this order: how the student moves
 * through the quiz, whether each student gets only some of the questions, whether they come in a
 * random order, the score bar and "Revisar y guardar". Presentational: the page owns the points,
 * the settings and the steps.
 */
@Component({
  selector: 'app-quiz-score-footer',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericProgress,
    GenericSegmented,
    GenericSelect,
    GenericSwitch,
    GenericTooltip,
    TPipe,
    HelpHintComponent,
  ],
  templateUrl: './quiz-score-footer.component.html',
  styleUrl: './quiz-score-footer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizScoreFooterComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly helpTopics = THEORY_HELP_TOPICS;
  /**
   * The new challenge wizard's layout (Figma 2.8b–f): the score bar on a line of its own with what is
   * missing under it, then «Cómo se responde» as four selects with their hints. The draw line is
   * projected under them. Same inputs and outputs as the bar; nothing else changes.
   */
  readonly wizard = input(false);
  /** Read-only view: disables quiz behavior selects and hides point-splitting actions. */
  readonly readOnly = input(false, { transform: booleanAttribute });
  /** The sum of the points, in cents of the scale. */
  readonly totalCents = input.required<number>();
  /** The full score, in cents of the scale. */
  readonly fullScore = input.required<number>();
  /** Whether the total is within the tolerance of the full score: the bar is green then. */
  readonly withinTolerance = input(false);
  readonly totalLabel = input.required<string>();
  readonly fullScoreLabel = input.required<string>();
  /** Whether the quiz has questions to score: the bar shows only then. */
  readonly hasQuestions = input(false);
  readonly navigationOptions = input.required<GenericSelectOption[]>();
  readonly navigation = input.required<string>();
  /** Whether each attempt draws its own question order (HU100). */
  readonly randomOrder = input(false);
  readonly randomOrderHint = input('');
  /**
   * Question pool: each student gets some of the questions, in their own order. The order switch and
   * the even split have nothing left to do, so they go away.
   */
  readonly drawMode = input(false);
  /** Whether the quiz can draw at all: a wizard quiz never does, so it has no switch. */
  readonly drawAvailable = input(true);
  /** The switch shows but does not move: the quiz mixes fixed and drawn questions. */
  readonly drawDisabled = input(false);
  /** What the draw does, or why it cannot be turned on, in the "?" beside the switch. */
  readonly drawHelp = input('');
  readonly drawModeChange = output<boolean>();
  readonly canSave = input(false);
  /** Why the quiz cannot be saved yet; null when it can. */
  readonly blockedReason = input<string | null>(null);
  /** The question the reason talks about, to jump to it; null when it is about the whole quiz. */
  readonly blockedPosition = input<number | null>(null);
  readonly submitError = input<string | null>(null);
  /** Leaves out «Revisar y guardar»: a page that embeds the composer reviews and saves it itself. */
  readonly reviewHidden = input(false);

  /**
   * The bar's colour follows how much of the full score is given out: under half it is red, up to
   * the full score it is gold, exactly the full score it is green, and over it red again.
   */
  readonly tone = computed<ScoreTone>(() => {
    const tone = scoreTone(this.totalCents(), this.fullScore(), this.withinTolerance());
    // The wizard has no middle colour: a score that does not add up is red (Figma 2.8f).
    return this.wizard() && tone === 'gold' ? 'danger' : tone;
  });

  /** «Cómo se responde» in the wizard: each select with its options and the hint of its value. */
  readonly answerFields = computed(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`myQuiz.wizard.answer.${key}`);
    const field = (
      id: string,
      value: string,
      options: string[],
      disabled = false,
    ): {
      id: string;
      label: string;
      value: string;
      options: GenericSelectOption[];
      hint: string;
      disabled: boolean;
    } => ({
      id,
      label: t(`${id}.label`),
      value,
      options: options.map(option => ({ value: option, label: t(`${id}.${option}`) })),
      hint: t(`${id}.${value}Hint`),
      disabled,
    });
    const draw = this.drawMode();
    const locked = this.readOnly();
    return [
      field(
        'navigation',
        this.navigation() === 'FORWARD_ONLY' ? 'forward' : 'free',
        ['free', 'forward'],
        locked,
      ),
      // A draw gives each student their own order: the select says so and does not move.
      field(
        'order',
        draw || this.randomOrder() ? 'random' : 'same',
        ['same', 'random'],
        locked || draw,
      ),
      field('perStudent', draw ? 'draw' : 'all', ['all', 'draw'], locked || this.drawDisabled()),
    ];
  });

  /** A select of «Cómo se responde» changed: the same outputs the bar's controls emit. */
  onAnswerChange(id: string, value: string): void {
    if (this.readOnly()) return;
    if (id === 'navigation')
      this.navigationChange.emit(value === 'forward' ? 'FORWARD_ONLY' : 'FREE');
    else if (id === 'order') this.randomOrderChange.emit(value === 'random');
    else if (id === 'perStudent') this.drawModeChange.emit(value === 'draw');
  }

  readonly navigationChange = output<string>();
  readonly randomOrderChange = output<boolean>();
  /** "Revisar y guardar": on to the review. */
  readonly review = output<void>();
  /** Takes the professor to the question that blocks the save. */
  readonly jump = output<number>();
  /** Leaves the composer; the leave guard confirms first when the composition has unsaved work. */
  readonly exit = output<void>();
  /** Leaves out «Salir»: the page that embeds the composer owns the way out. */
  readonly exitHidden = input(false);

  /** The switch, to name its native input by the random order hint once it is rendered (HU100). */
  private readonly randomOrderSwitch = viewChild('randomOrderSwitch', {
    read: ElementRef,
  });

  constructor() {
    afterNextRender(() => {
      const host = this.randomOrderSwitch()?.nativeElement as HTMLElement | undefined;
      host?.querySelector('input')?.setAttribute('aria-describedby', 'random-order-hint');
    });
  }
}
