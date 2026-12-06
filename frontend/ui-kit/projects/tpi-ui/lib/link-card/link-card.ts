import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
} from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/**
 * Compact navigational card rendered as a native `<button type="button">`: leading icon, title,
 * a muted meta ("· Línea 12"), a secondary hint revealed on hover and keyboard focus (always
 * shown on devices without hover), and trailing icons (by default a comment and an arrow). It
 * emits `activate` and leaves the action to the consumer. The hint is never the only cue: it
 * shows on `:focus-visible` too, and the accessible name comes from `ariaLabel` (or, if empty,
 * from title, meta and hint).
 */
@Component({
  selector: 'generic-link-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  templateUrl: './link-card.html',
  styleUrl: './link-card.css',
})
export class GenericLinkCard {
  /** Main text, e.g. a file name. */
  readonly title = input.required<string>();
  /** Muted text after the title, shown as "· {meta}" (e.g. "Línea 12"). */
  readonly meta = input('');
  /** Secondary line revealed on hover and keyboard focus (always visible when hover is unavailable). */
  readonly hint = input('');
  /** Leading icon. */
  readonly icon = input<GenericIconName>('terminal');
  /** Decorative icons at the end of the card. */
  readonly trailingIcons = input<readonly GenericIconName[]>(['chat', 'arrow-right']);
  /** Accessible name. Falls back to "title, meta, hint" when empty. */
  readonly ariaLabel = input('');
  /** Optional CSS max-width of the card (e.g. `320px`). */
  readonly maxWidth = input<string>();
  /** Disables the button. Accepts the bare boolean attribute `<generic-link-card disabled />`. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Emits when the card is activated by click, Enter or Space. */
  readonly activate = output<void>();

  protected readonly label = computed(
    () => this.ariaLabel() || [this.title(), this.meta(), this.hint()].filter(Boolean).join(', '),
  );
}
