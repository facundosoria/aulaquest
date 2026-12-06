import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStat, Tone } from '@2026-p4-fe/ui';

import { formatRelativeTime, RegionalFormatService } from '../../../../../../core/format';
import { I18nPort } from '../../../../../../core/i18n';
import { errorRatePercent, MONITOR_KEY } from '../../data-access/ingestion-guidance';
import { IngestionOverview } from '../../data-access/ingestion-monitor.model';

/** One indicator of the summary: what it counts, its value and its semantic tone. */
interface SummaryStat {
  id: string;
  label: string;
  value: string;
  tone: Tone;
}

/**
 * Summary of the ingestion over the selected period. Every figure is the backend's: the counts of
 * the period come from the rows of the period, and the summary is the sum of the sources, so the
 * table below never disagrees with it.
 */
@Component({
  selector: 'app-ingestion-summary',
  standalone: true,
  imports: [GenericStat],
  template: `
    <ul class="summary-grid" role="list">
      @for (stat of stats(); track stat.id) {
        <li>
          <generic-stat [label]="stat.label" [value]="stat.value" [tone]="stat.tone" />
        </li>
      }
    </ul>
  `,
  styles: `
    :host {
      display: block;
    }

    .summary-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
      gap: var(--space-4);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    /* Every card is as tall as the tallest one: the cell and the host of GenericStat are grids,
       so the bordered box the kit draws inside stretches to the row. */
    .summary-grid > li,
    generic-stat {
      display: grid;
      min-width: 0;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IngestionSummaryComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly overview = input.required<IngestionOverview>();

  readonly stats = computed<SummaryStat[]>(() => {
    // Reads the language first: `t()` alone tracks no signal.
    this.i18n.lang();
    const overview = this.overview();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`${MONITOR_KEY}.summary.${key}`, params);
    const needAttention = overview.sourcesFailing + overview.sourcesDisconnected;
    const rate = errorRatePercent(overview.errorRate);
    return [
      {
        id: 'sources',
        label: t('sourcesLabel'),
        value: t('sourcesValue', { problems: needAttention, total: overview.sourcesTotal }),
        tone: needAttention > 0 ? 'danger' : 'success',
      },
      {
        id: 'processed',
        label: t('processedLabel'),
        value: this.format.number(overview.eventsProcessed),
        tone: 'primary',
      },
      {
        id: 'open',
        label: t('openLabel'),
        value: this.format.number(overview.openFailures),
        tone: overview.openFailures > 0 ? 'danger' : 'success',
      },
      {
        id: 'rate',
        label: t('rateLabel'),
        value: rate === null ? t('noData') : `${this.format.number(rate, '1.0-2')} %`,
        tone: rate === null ? 'neutral' : rate > 0 ? 'gold' : 'success',
      },
      {
        id: 'last',
        label: t('lastLabel'),
        value:
          overview.lastProcessedAt === null
            ? t('never')
            : formatRelativeTime(overview.lastProcessedAt, {
                locale: this.i18n.locale(),
                now: Date.parse(overview.generatedAt),
              }),
        tone: overview.lastProcessedAt === null ? 'neutral' : 'primary',
      },
    ];
  });
}
