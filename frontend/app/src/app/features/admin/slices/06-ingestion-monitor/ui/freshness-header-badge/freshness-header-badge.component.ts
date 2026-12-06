import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericTooltip, Tone } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { SourceIngestionStats } from '../../data-access/ingestion-event.model';
import { sourceLabel } from '../../data-access/ingestion-labels';

/** Threshold assumed when the backend does not send one (PAR-23 default). */
export const DEFAULT_THRESHOLD_MINUTES = 15;

/** Delayed sources named in the tooltip before summarizing the rest as "y N más". */
export const MAX_LISTED_SOURCES = 3;

/** Overall freshness shown in a report header; the label always carries text, never color alone. */
export interface FreshnessHeaderStatus {
  tone: Tone;
  label: string;
  /** Detail shown in the tooltip: which sources are behind and the threshold. */
  detail: string;
}

/**
 * Collapses the per-source freshness (HU10) into a single header status.
 * The data is stale when at least one source is stale; the minutes shown are
 * those of the most delayed source. A source that never published counts as
 * stale, as the backend already flags it.
 *
 * When the latest reload failed the stats on screen are old, so the status
 * turns neutral instead of keeping a green "synced" for data that could not
 * be refreshed; the last known status stays in the detail.
 */
export function summarizeFreshness(
  stats: SourceIngestionStats[],
  i18n: I18nPort,
  refreshFailed = false,
): FreshnessHeaderStatus {
  const status = summarizeStats(stats, i18n);
  if (!refreshFailed) {
    return status;
  }
  return {
    tone: 'neutral',
    label: i18n.t('admin.backoffice.ingestion.freshnessBadge.notUpdated'),
    detail: i18n.t('admin.backoffice.ingestion.freshnessBadge.refreshFailed', {
      status: status.label,
    }),
  };
}

/** Status of the stats as they were received, regardless of the reload outcome. */
function summarizeStats(stats: SourceIngestionStats[], i18n: I18nPort): FreshnessHeaderStatus {
  if (stats.length === 0) {
    return {
      tone: 'neutral',
      label: i18n.t('admin.backoffice.ingestion.freshnessBadge.noData'),
      detail: i18n.t('admin.backoffice.ingestion.freshnessBadge.noSources'),
    };
  }

  // PAR-23 is a single global parameter: the backend sends the same threshold
  // in every source, so the first one stands for all of them.
  const thresholdMinutes = stats[0]?.thresholdMinutes ?? DEFAULT_THRESHOLD_MINUTES;
  const staleSources = stats.filter(source => source.stale);
  if (staleSources.length === 0) {
    return {
      tone: 'success',
      label: i18n.t('admin.backoffice.ingestion.freshnessBadge.synced'),
      detail: i18n.t('admin.backoffice.ingestion.freshnessBadge.syncedDetail', {
        minutes: thresholdMinutes,
      }),
    };
  }

  const delays = staleSources.map(source => source.minutesSinceLastEvent).filter(isKnownMinutes);
  const label =
    delays.length > 0
      ? i18n.t('admin.backoffice.ingestion.freshnessBadge.stale', { minutes: Math.max(...delays) })
      : i18n.t('admin.backoffice.ingestion.freshnessBadge.staleNoEvents');
  return {
    tone: 'gold',
    label,
    detail: i18n.t('admin.backoffice.ingestion.freshnessBadge.staleDetail', {
      sources: listDelayedSources(staleSources, i18n),
      minutes: thresholdMinutes,
    }),
  };
}

/** Guards against a partial payload: `undefined` or `NaN` minutes count as unknown. */
function isKnownMinutes(minutes: number | null | undefined): minutes is number {
  return typeof minutes === 'number' && !Number.isNaN(minutes);
}

/** Names the first delayed sources and summarizes the rest, so the tooltip stays short. */
function listDelayedSources(sources: SourceIngestionStats[], i18n: I18nPort): string {
  const listed = sources
    .slice(0, MAX_LISTED_SOURCES)
    .map(source => describeDelay(source, i18n))
    .join(', ');
  const remaining = sources.length - MAX_LISTED_SOURCES;
  return remaining > 0
    ? i18n.t('admin.backoffice.ingestion.freshnessBadge.more', { listed, remaining })
    : listed;
}

/** Describes how far behind a single stale source is. */
function describeDelay(source: SourceIngestionStats, i18n: I18nPort): string {
  const name = sourceLabel(source.sourceTeam, i18n);
  return isKnownMinutes(source.minutesSinceLastEvent)
    ? i18n.t('admin.backoffice.ingestion.freshnessBadge.delay', {
        name,
        minutes: source.minutesSinceLastEvent,
      })
    : i18n.t('admin.backoffice.ingestion.freshnessBadge.delayNoEvents', { name });
}

/**
 * Freshness badge for report headers (HU10): green when every source is up to
 * date, yellow with the delay when any of them is stale, neutral when the
 * latest reload failed.
 *
 * The badge sits in a quiet kit button so it is focusable on keyboard and touch;
 * its visible text is the accessible name and the detail is its description.
 * The tooltip opens on hover or focus and Escape dismisses it (WCAG 1.4.13)
 * until the pointer or the focus comes back.
 */
@Component({
  selector: 'app-freshness-header-badge',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericTooltip],
  template: `
    <generic-tooltip
      [text]="status().detail"
      [disabled]="dismissed()"
      position="bottom"
      (mouseenter)="dismissed.set(false)"
      (focusin)="dismissed.set(false)"
    >
      <button
        genericButton
        variant="quiet"
        size="sm"
        type="button"
        class="trigger"
        [attr.aria-describedby]="detailId"
        (keydown.escape)="dismissed.set(true)"
      >
        <generic-badge [tone]="status().tone">{{ status().label }}</generic-badge>
      </button>
    </generic-tooltip>
    <span class="tpi-sr-only" [id]="detailId">{{ status().detail }}</span>
  `,
  styleUrl: './freshness-header-badge.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FreshnessHeaderBadgeComponent {
  private static nextId = 0;

  readonly stats = input.required<SourceIngestionStats[]>();
  /** True when the latest reload failed and `stats` are the last ones that loaded. */
  readonly refreshFailed = input(false);

  private readonly i18n = inject(I18nPort);

  readonly status = computed(() => {
    this.i18n.lang();
    return summarizeFreshness(this.stats(), this.i18n, this.refreshFailed());
  });
  /** True after Escape hides the tooltip; hovering or focusing again shows it. */
  readonly dismissed = signal(false);
  readonly detailId = `freshness-detail-${FreshnessHeaderBadgeComponent.nextId++}`;
}
