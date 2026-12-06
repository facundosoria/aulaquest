import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericSkeleton } from '@2026-p4-fe/ui';

/**
 * Placeholder of the step strip of a creation screen: one circle per step joined by a line. It is
 * decorative (`aria-hidden`); the loading is announced by `app-form-skeleton`.
 *
 * TODO(ui-kit#582): replace with `GenericStepsSkeleton` once the kit ships it.
 *
 * Project it into the page header when the real strip lives there:
 *
 * ```html
 * <app-form-steps-skeleton actions [count]="3" />
 * ```
 */
@Component({
  selector: 'app-form-steps-skeleton',
  imports: [GenericSkeleton],
  template: `
    <div class="steps" aria-hidden="true">
      @for (n of slots(); track n; let last = $last) {
        <generic-skeleton variant="avatar" />
        @if (!last) {
          <span class="line"></span>
        }
      }
    </div>
  `,
  styleUrl: './form-steps-skeleton.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FormStepsSkeletonComponent {
  /** Number of steps. */
  readonly count = input(3);

  protected readonly slots = computed(() => Array.from({ length: this.count() }, (_, i) => i));
}
