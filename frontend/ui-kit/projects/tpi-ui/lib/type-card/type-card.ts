import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

/**
 * Large option card with an icon box, a title, a description and an "Elegir →" footer.
 * Use it for decisions that change the whole flow (e.g. the type of challenge to create).
 * The icon is projected in the `[icon]` slot; the card is a toggle button (`aria-pressed`).
 */
@Component({
  selector: 'generic-type-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './type-card.html',
  styleUrl: './type-card.css',
})
export class GenericTypeCard {
  /** Display-font title of the option. */
  readonly title = input.required<string>();
  /** Sentence explaining what the option does. */
  readonly description = input('');
  /** Highlights the card as the current choice. */
  readonly selected = input(false);
  /** Disables the card. */
  readonly disabled = input(false);
  /** Text of the footer link. */
  readonly actionLabel = input('Elegir');

  /** Emits when the card is activated. */
  readonly picked = output<void>();
}
