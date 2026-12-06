import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { GenericBadge } from '@2026-p4-fe/ui';
import { TPipe } from '../../../../core/i18n';

/**
 * A textual, non-color-only count of open integrity alerts. Its explanation says what the alerts are and
 * where to review them: the correction queue is anonymous (HU56), so it cannot link to the attempt.
 */
@Component({
  selector: 'app-integrity-flags-badge',
  standalone: true,
  imports: [GenericBadge, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (count() > 0) {
      <generic-badge
        tone="gold"
        appearance="soft"
        size="sm"
        [explanation]="'integrity.flagsExplanation' | t"
      >
        {{
          (count() === 1 ? 'integrity.flagCount.one' : 'integrity.flagCount.many')
            | t: { count: count() }
        }}
      </generic-badge>
    }
  `,
})
export class IntegrityFlagsBadgeComponent {
  readonly count = input(0);
}
