import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import {
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericIconButton,
  GenericInput,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';

/** Minimum pairs of a matching question: below two there is nothing to match. */
const MIN_PAIRS = 2;

/**
 * Matching editor view (HU122): one row per pair, the concept and its answer side by side, so
 * the professor writes each pair once instead of two lists and an assignment. The answers
 * after the pairs are the distractors. The form keeps the state and validates it.
 */
@Component({
  selector: 'app-theory-matching-editor',
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './theory-matching-editor.component.html',
  styleUrls: ['./editor-shared.css', './theory-matching-editor.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TheoryMatchingEditorComponent {
  readonly left = input.required<readonly string[]>();
  /** Client-only row ids of the pairs, same order as `left`. */
  readonly pairIds = input.required<readonly string[]>();
  /** Client-only row ids of the distractors, same order as `distractors()`. */
  readonly distractorIds = input.required<readonly string[]>();
  /** The answer of each concept in its position, then the distractors. */
  readonly right = input.required<readonly string[]>();
  readonly errors = input.required<Readonly<Record<string, string>>>();
  readonly pairAdded = output<void>();
  readonly pairRemoved = output<number>();
  readonly conceptChanged = output<{ index: number; value: string }>();
  readonly answerChanged = output<{ index: number; value: string }>();
  readonly distractorAdded = output<void>();
  readonly distractorRemoved = output<number>();
  readonly distractorChanged = output<{ index: number; value: string }>();

  readonly distractors = computed(() => this.right().slice(this.left().length));
  readonly canRemovePair = computed(() => this.left().length > MIN_PAIRS);

  error(field: string): string {
    return this.errors()[field] ?? '';
  }

  answerOf(index: number): string {
    return this.right()[index] ?? '';
  }
}
