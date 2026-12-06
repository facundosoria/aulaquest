import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButton, GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { QuizQuestionRow } from './quiz-composer.models';

/**
 * One question of the quiz being composed, in a single line: position, statement, type, its
 * points (shared out evenly by the page) and the edit and remove actions. The drag handle is
 * projected, so the page keeps owning the order.
 */
@Component({
  selector: 'li[app-quiz-question-row]',
  imports: [GenericBadge, GenericButton, GenericDropdown, TPipe],
  templateUrl: './quiz-question-row.component.html',
  styleUrl: './quiz-question-row.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.is-menu]': 'menuLayout()' },
})
export class QuizQuestionRowComponent {
  private readonly i18n = inject(I18nPort);

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.pulseTimer));
  }

  readonly row = input.required<QuizQuestionRow>();

  /** True for a moment after the points change, so the professor sees the share being recalculated. */
  protected readonly pointsChanged = signal(false);
  private lastPoints: string | null = null;
  private pulseTimer: ReturnType<typeof setTimeout> | undefined;

  readonly edit = output<void>();

  readonly remove = output<void>();

  /**
   * The new challenge wizard's row (Figma 2.8b): the type and categories as one line, the points
   * beside «Puntos», and the order and the edit in a ⋮ menu instead of their own buttons.
   */
  readonly menuLayout = input(false);

  /** Whether the question is the last one, so the menu does not offer to move it down. */
  readonly last = input(false);
  /** Read-only view: disables points editing and hides row actions. */
  readonly readOnly = input(false, { transform: booleanAttribute });

  /** The menu moved the question one place up (-1) or down (1). */
  readonly move = output<-1 | 1>();

  /** «Tipo · Categoría · …», the line under the statement in the menu layout. */
  readonly metaLine = computed(() =>
    [this.row().typeLabel, ...(this.row().categories ?? [])].join(' · '),
  );

  private readonly pulseOnChange = effect(() => {
    const points = this.row().pointsInput;
    const previous = this.lastPoints;
    this.lastPoints = points;
    if (previous === null || previous === points) return;
    clearTimeout(this.pulseTimer);
    this.pointsChanged.set(true);
    this.pulseTimer = setTimeout(() => this.pointsChanged.set(false), 700);
  });

  /** The entries of the ⋮ menu, in the order Figma's menu lists them. */
  readonly menuItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const current = this.row();
    return [
      { id: 'edit', label: this.i18n.t('myQuiz.actions.edit') },
      { id: 'up', label: this.i18n.t('myQuiz.wizard.moveUp'), disabled: current.position === 1 },
      { id: 'down', label: this.i18n.t('myQuiz.wizard.moveDown'), disabled: this.last() },
      { id: 'remove', label: this.i18n.t('myQuiz.actions.remove'), danger: true },
    ];
  });

  /** Runs the entry picked in the ⋮ menu. */
  onMenuSelect(item: GenericMenuItem): void {
    if (this.readOnly()) return;
    if (item.id === 'edit') this.edit.emit();
    else if (item.id === 'up') this.move.emit(-1);
    else if (item.id === 'down') this.move.emit(1);
    else if (item.id === 'remove') this.remove.emit();
  }
}
