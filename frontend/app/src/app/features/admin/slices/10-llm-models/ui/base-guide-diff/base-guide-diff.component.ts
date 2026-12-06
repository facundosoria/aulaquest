import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericCallout, GenericSkeleton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';
import { BaseGuideDiff } from '../../data-access/evaluator-base-guide.models';
import { BASE_GUIDE_DIFF_STYLES } from '../../data-access/evaluator-base-guide.view';

/**
 * Lines that were added, removed or kept between two versions of the base guide. Each line says
 * what it is with a mark and a hidden text for screen readers, not only with its color.
 */
@Component({
  selector: 'app-base-guide-diff',
  imports: [GenericCallout, GenericSkeleton, TPipe],
  templateUrl: './base-guide-diff.component.html',
  styleUrl: './base-guide-diff.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BaseGuideDiffComponent {
  /** The comparison; undefined while it loads or when there is nothing to compare. */
  readonly diff = input<BaseGuideDiff | undefined>(undefined);
  readonly loading = input(false);
  /** Already translated; null when the comparison loaded. */
  readonly errorMessage = input<string | null>(null);
  /** True when the chosen version has no earlier one. */
  readonly noPrevious = input(false);

  protected readonly styles = BASE_GUIDE_DIFF_STYLES;

  protected readonly added = computed(
    () => this.diff()?.lines.filter(line => line.type === 'ADDED').length ?? 0,
  );
  protected readonly removed = computed(
    () => this.diff()?.lines.filter(line => line.type === 'REMOVED').length ?? 0,
  );
  protected readonly unchanged = computed(() => this.added() === 0 && this.removed() === 0);
}
