import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Display size of {@link GenericStatNumber}, mapped to the `.t-num-*` scale. */
export type GenericStatNumberSize = 'sm' | 'md' | 'lg' | 'xl';

/** Colour role of {@link GenericStatNumber}. */
export type GenericStatNumberTone = 'default' | 'accent' | 'warn' | 'danger' | 'success' | 'muted';

/**
 * Large tabular statistic with an optional inline or stacked unit (e.g. "2 días", "67%", "8 de 12").
 *
 * Uses `tabular-nums` so numbers align cleanly and never jitter when values update.
 *
 * @example
 * ```html
 * <generic-stat-number value="2" unit="días" size="xl" tone="accent" />
 * ```
 */
@Component({
  selector: 'generic-stat-number',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span
      class="sn-wrap"
      [class.is-stacked]="unitPosition() === 'below'"
      [attr.role]="ariaLabel() ? 'img' : null"
      [attr.aria-label]="ariaLabel() || null"
    >
      <span class="sn-value" [class]="sizeClass()" [attr.data-tone]="tone()">{{ value() }}</span>
      @if (unit()) {
        <span class="sn-unit" [attr.data-tone]="unitTone()">{{ unit() }}</span>
      }
    </span>
  `,
  styles: `
    :host {
      display: inline-flex;
      min-width: 0;
    }

    .sn-wrap {
      display: inline-flex;
      align-items: baseline;
      gap: var(--space-1, 4px);
      font-variant-numeric: tabular-nums;
    }

    .sn-wrap.is-stacked {
      flex-direction: column;
      align-items: flex-start;
      gap: var(--space-1, 4px);
    }

    .sn-value {
      letter-spacing: -0.03em;
      color: var(--text);
    }

    .sn-value[data-tone='accent'] {
      color: var(--accent-ink);
    }

    .sn-value[data-tone='warn'] {
      color: var(--warn);
    }

    .sn-value[data-tone='danger'] {
      color: var(--danger);
    }

    .sn-value[data-tone='success'] {
      color: var(--success);
    }

    .sn-value[data-tone='muted'] {
      color: var(--muted);
    }

    .sn-unit {
      font-family: var(--font-sans);
      font-size: 14px;
      line-height: 18px;
      font-weight: 500;
      color: var(--muted);
      white-space: nowrap;
    }

    .sn-unit[data-tone='accent'] {
      color: var(--accent-ink);
      font-weight: 600;
    }

    .sn-unit[data-tone='warn'] {
      color: var(--warn);
      font-weight: 600;
    }
  `,
})
export class GenericStatNumber {
  /** Main numeric or short formatted value (e.g. `2`, `'67%'`, `'8 de 12'`). */
  readonly value = input.required<string | number>();
  /** Optional unit shown beside or below the number (e.g. `'días'`, `'entregas'`). */
  readonly unit = input('');
  /** Typography step of the value (`'sm' | 'md' | 'lg' | 'xl'`). */
  readonly size = input<GenericStatNumberSize>('lg');
  /** Semantic colour role of the number. */
  readonly tone = input<GenericStatNumberTone>('default');
  /** Whether the unit sits inline beside the value or stacked below it. */
  readonly unitPosition = input<'inline' | 'below'>('inline');
  /** Optional colour override for the unit; defaults to `'muted'`. */
  readonly unitTone = input<'muted' | 'accent' | 'warn'>('muted');
  /** Optional spoken summary for screen readers when value and unit read better together. */
  readonly ariaLabel = input('');

  protected readonly sizeClass = computed(() => `t-num-${this.size()}`);
}
