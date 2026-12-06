import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { ArcadeSize } from '../types';
import { focusLeft } from '../forms/field-state';

/**
 * Star rating exposed as a slider. Supports hover preview, click and arrow keys,
 * or a read-only display.
 */
@Component({
  selector: 'generic-star-rating',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './star-rating.html',
  styleUrl: './star-rating.css',
  host: {
    '(focusout)': 'onFocusOut($event)',
    '[attr.role]': "'slider'",
    '[attr.tabindex]': 'readonly() ? null : 0',
    '[attr.aria-valuemin]': '0',
    '[attr.aria-valuemax]': 'maxStars()',
    '[attr.aria-valuenow]': 'value()',
    '[attr.aria-label]': 'label() || null',
    '(keydown)': 'onKeydown($event)',
    '(mouseleave)': 'onLeave()',
  },
})
export class GenericStarRating {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  /** Current rating (two-way). */
  readonly value = model(0);
  /** Highest rating, i.e. how many stars are drawn. */
  readonly max = input<number | undefined>(5);
  /** Renders the rating without interaction. */
  readonly readonly = input(false);
  /** Star size. */
  readonly size = input<ArcadeSize>('md');
  /** Accessible name of the slider. */
  readonly label = input('');

  protected readonly hovered = signal<number | null>(null);

  /** `max` with `undefined` (a Signal Forms field without a `max` rule) read as 5. */
  protected readonly maxStars = computed(() => this.max() ?? 5);

  protected readonly stars = computed(() =>
    Array.from({ length: this.maxStars() }, (_, i) => i + 1),
  );

  protected readonly starPx = computed(() => {
    if (this.size() === 'sm') return 16;
    if (this.size() === 'lg') return 28;
    return 22;
  });

  protected readonly previewValue = computed(() => this.hovered() ?? this.value());

  /** Previews a rating under the pointer. */
  onHover(star: number): void {
    if (this.readonly()) return;
    this.hovered.set(star);
  }

  /** Drops the hover preview. */
  onLeave(): void {
    this.hovered.set(null);
  }

  /** Commits the clicked rating. */
  onClick(star: number): void {
    if (this.readonly()) return;
    this.value.set(star);
  }

  /** Moves the rating one step with the left and right arrow keys. */
  onKeydown(event: KeyboardEvent): void {
    if (this.readonly()) return;
    if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return;

    event.preventDefault();
    const delta = event.key === 'ArrowRight' ? 1 : -1;
    const next = Math.min(Math.max(this.value() + delta, 0), this.maxStars());
    this.value.set(next);
  }
}
