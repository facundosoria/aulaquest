import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  numberAttribute,
} from '@angular/core';

/**
 * Decorative step-strip placeholder sized to project into a page header's `[actions]` slot while
 * a stepped creation form is loading.
 */
@Component({
  selector: 'generic-steps-skeleton',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './steps-skeleton.html',
  styleUrl: './steps-skeleton.css',
  host: { 'aria-hidden': 'true' },
})
export class GenericStepsSkeleton {
  /** Number of step indicators to display (clamped to at least 1). */
  readonly count = input(3, { transform: numberAttribute });

  protected readonly stepList = computed(() => {
    const raw = Number.isFinite(this.count()) ? Math.floor(this.count()) : 3;
    return Array.from({ length: Math.max(1, raw) }, (_, i) => i);
  });
}
