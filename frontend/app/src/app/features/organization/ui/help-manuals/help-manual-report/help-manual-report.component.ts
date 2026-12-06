import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { HelpManualReport } from '../../../data-access/help-manuals.models';

/**
 * Publish report of a Markdown manual: how many features were published, left out or published
 * with a warning, and the list of those that need attention (number, title and reason, as the
 * backend writes them). Presentational: it only receives the report.
 *
 * It is shown only in the detail drawer that the «View report» action of the row menu opens, so
 * a manual with many skipped features does not push the cards or the table around. Each line names its kind in text, not only by color.
 */
@Component({
  selector: 'app-help-manual-report',
  standalone: true,
  imports: [GenericBadge, TPipe],
  templateUrl: './help-manual-report.component.html',
  styleUrl: './help-manual-report.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpManualReportComponent {
  /** Report of one Markdown manual. */
  readonly report = input.required<HelpManualReport>();

  /** Entries to list, as the backend ordered them. */
  protected readonly entries = computed(() => this.report().entries);

  /** The backend caps the list at 300; the totals keep the real count. */
  protected readonly truncated = computed(() => {
    const report = this.report();
    return report.skippedFeatures + report.warningCount > report.entries.length;
  });
}
