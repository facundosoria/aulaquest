import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericChoiceOption } from './multiple-choice.models';
import { focusLeft } from '../forms/field-state';

/**
 * Single-answer question. With `showResult` it marks the correct option and, when the
 * answer was wrong, the one that was picked.
 */
@Component({
  selector: 'generic-multiple-choice',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './multiple-choice.html',
  styleUrl: './multiple-choice.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericMultipleChoice {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  /** Question text. */
  readonly question = input.required<string>();
  /** Answers to choose from. */
  readonly options = input<GenericChoiceOption[]>([]);
  /** Id of the picked option (two-way). */
  readonly value = model<string | null>(null);
  /** Disables every option. */
  readonly disabled = input(false);
  /** Reveals which option was right and which was picked. */
  readonly showResult = input(false);
  /** Id of the right option, used only while `showResult` is true. */
  readonly correctOptionId = input<string | null>(null);
  /** Badge text marking the right answer. */
  readonly correctLabel = input('Correcta');
  /** Badge text marking the wrong answer that was picked. */
  readonly incorrectLabel = input('Incorrecta');

  protected readonly name = uniqueId('generic-multiple-choice');
  protected readonly questionId = `${this.name}-question`;

  protected readonly resultTone = computed(() => {
    const map: Record<string, 'correct' | 'incorrect' | null> = {};
    if (!this.showResult()) return map;
    const selected = this.value();
    const correct = this.correctOptionId();
    for (const option of this.options()) {
      if (option.id === correct) {
        map[option.id] = 'correct';
      } else if (option.id === selected) {
        map[option.id] = 'incorrect';
      } else {
        map[option.id] = null;
      }
    }
    return map;
  });

  /** DOM id of an option, unique per component instance. */
  optionId(option: GenericChoiceOption): string {
    return `${this.name}-${option.id}`;
  }

  /** Whether an option cannot be picked, by its own flag or the group's. */
  isDisabled(option: GenericChoiceOption): boolean {
    return this.disabled() || !!option.disabled;
  }

  /** Picks an option, ignoring disabled ones. */
  select(option: GenericChoiceOption): void {
    if (this.isDisabled(option)) return;
    this.value.set(option.id);
  }
}
