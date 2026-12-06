import {
  FALLBACK_DATE_TIME_PATTERN,
  formatInstant,
  RegionalFormatService,
  RelativeTimeUnit,
  relativeTimeParts,
} from '../../../../../core/format';
import { I18nPort } from '../../../../../core/i18n';

import { DataFreshness, SourceFreshness } from '../../../data-access/reports.models';
import { translatedOr } from '../../../data-access/risk-labels';
import { teamName } from '../../../data-access/team-names';
import { reportSourceLabel } from './report-builder.models';

/**
 * Human-friendly presentation of a report's data freshness (filas 31+34).
 *
 * The backend reports, per run, how far in the past the data goes (`asOf`), whether any
 * source is late (`stale`), the threshold in minutes (`thresholdMinutes`) and one entry per
 * source theme. This module turns those numbers into the words the admin reads, always with
 * the same granularity and the same cutoff format, so every screen says "2 h ago" in the same
 * way instead of each one inventing its own wording or its own date shape.
 *
 * All functions here are pure and depend only on their parameters, so they are unit-tested
 * without a TestBed in `freshness.spec.ts`.
 */

/** How a duration is measured in words: minutes, hours or whole days. */
export type ElapsedUnit = 'minutes' | 'hours' | 'days';

/** A duration split for a sentence: how many units and which one. */
export interface ElapsedParts {
  value: number;
  unit: ElapsedUnit;
}

/** The unit of core each unit of this screen is written in. */
const ELAPSED_UNITS: Readonly<Partial<Record<RelativeTimeUnit, ElapsedUnit>>> = {
  minute: 'minutes',
  hour: 'hours',
  day: 'days',
};

/** Default zone used by pure helpers when no page formatter is supplied. */
const DEFAULT_TIME_ZONE = 'America/Argentina/Cordoba';

/** Date-time formatter supplied by the screen so the pure notice builder follows SYS-02..04. */
type RegionalFormatter = Pick<RegionalFormatService, 'dateTime'>;

/** Spanish sentence for a source that never published. */
export const NEVER_PUBLISHED_TEXT = 'sin eventos';

/** The one shape every freshness callout uses. */
export type FreshnessTone = 'warning' | 'info';

/** A single consolidated notice; a report shows at most one. */
export interface FreshnessNotice {
  /** Warning when something is late or missing; info for a friendly note. */
  tone: FreshnessTone;
  title: string;
  /** Paragraphs already assembled as sentences the screen reader can announce. */
  paragraphs: string[];
}

/** Title of the callout when any source is late. */
export const STALE_TITLE = 'Datos posiblemente desactualizados';

/** Title of the callout when only some metrics cannot be computed yet. */
// i18n-exempt: Spanish fallback; the dictionaries hold the translation
export const METRICS_PENDING_TITLE = 'Métricas sin datos todavía';

/**
 * Splits a number of minutes into the coarsest sensible unit, so 40 becomes
 * "40 minutes", 90 becomes "1 hour" and two days become "2 days".
 *
 * Minutes below the threshold keep their own unit; from one hour up they are rounded to
 * whole hours and from 24h up to whole days. A null or a broken value has no duration at
 * all, which the callers read as "never published".
 *
 * @param minutes minutes elapsed since the last event, or null when none arrived
 * @returns the unit/amount pair, or null when there is nothing to measure
 */
export function elapsedParts(minutes: number | null): ElapsedParts | null {
  if (minutes === null || Number.isNaN(minutes)) {
    return null;
  }
  // The unit and the count come from core; here only the bounds (minutes to days) and the shape
  // this screen reads are decided.
  const parts = relativeTimeParts(-Math.max(0, minutes) * 60, {
    smallestUnit: 'minute',
    largestUnit: 'day',
  });
  const unit = parts === null ? undefined : ELAPSED_UNITS[parts.unit];
  return parts === null || unit === undefined ? null : { value: Math.abs(parts.value), unit };
}

/**
 * Words for how long ago the data stopped: "hace 5 min", "hace 2 h", "hace 3 días".
 *
 * @param minutes minutes elapsed, or null when no event ever arrived
 * @param i18n active language for the duration and the no-events label
 * @returns the sentence, or "sin eventos" when there is no last event
 */
export function humanDuration(minutes: number | null, i18n?: I18nPort): string {
  const parts = elapsedParts(minutes);
  if (parts === null) {
    return translatedOr(i18n, 'admin.reportBuilder.freshness.never', NEVER_PUBLISHED_TEXT);
  }
  if (parts.unit === 'minutes') {
    return translatedOr(
      i18n,
      'admin.reportBuilder.freshness.minutesAgo',
      `hace ${parts.value} min`,
      { count: parts.value },
    );
  }
  if (parts.unit === 'hours') {
    return translatedOr(i18n, 'admin.reportBuilder.freshness.hoursAgo', `hace ${parts.value} h`, {
      count: parts.value,
    });
  }
  return translatedOr(
    i18n,
    `admin.reportBuilder.freshness.${parts.value === 1 ? 'oneDayAgo' : 'daysAgo'}`,
    // i18n-exempt: Spanish fallback; the dictionaries hold the translation
    parts.value === 1 ? 'hace 1 día' : `hace ${parts.value} días`,
    { count: parts.value },
  );
}

/**
 * The cut-off instant as the admin reads it, using the active regional settings.
 *
 * The page supplies the regional formatter; the default keeps this pure helper safe for callers
 * and tests that do not have Angular injection available.
 *
 * @param asOf ISO instant of the last event covered by the report, or null
 * @returns the formatted instant, or null when it is absent or not parseable
 */
export function formatCutoff(asOf: string | null, formatter?: RegionalFormatter): string | null {
  if (asOf === null) {
    return null;
  }
  const instant = new Date(asOf);
  if (Number.isNaN(instant.getTime())) {
    return null;
  }
  return (
    formatter?.dateTime(asOf) ??
    formatInstant(asOf, FALLBACK_DATE_TIME_PATTERN, 'es-AR', DEFAULT_TIME_ZONE)
  );
}

/**
 * Sources a report should mention: the ones that are late and the ones that never published.
 * Fresh sources carry no news and are left out.
 *
 * @param sources per-source freshness entries of the run
 * @returns the stale and never-published ones, in the original order
 */
export function sourcesNeedingAttention(sources: readonly SourceFreshness[]): SourceFreshness[] {
  return sources.filter(source => source.status === 'STALE' || source.status === 'NO_EVENTS');
}

/**
 * Sentence naming each late source with how long it has been silent:
 * "Fuentes atrasadas: Desafíos (hace 2 h), Prácticos (sin eventos)."
 *
 * @param sources stale or never-published sources
 * @returns the joined sentence, or an empty string when none were given
 */
export function delayedSourcesSentence(
  sources: readonly SourceFreshness[],
  i18n?: I18nPort,
): string {
  if (sources.length === 0) {
    return '';
  }
  const named = sources.map(source => {
    const name =
      reportSourceLabel(source.sourceTeam, i18n) ??
      (i18n ? i18n.t('admin.reportBuilder.freshness.unknownSource') : teamName(source.sourceTeam));
    return `${name} (${humanDuration(source.minutesSinceLastEvent, i18n)})`;
  });
  return translatedOr(
    i18n,
    'admin.reportBuilder.freshness.delayedSources',
    `Fuentes atrasadas: ${named.join(', ')}.`,
    { sources: named.join(', ') },
  );
}

/**
 * Builds the single freshness notice of a run. It consolidates, in one callout, the data
 * cut-off, the late sources and the metrics whose source contract is not available yet,
 * instead of showing several overlapping warnings that can contradict each other.
 *
 * @param freshness freshness of the run as the backend sent it, or null when not reported
 * @param unavailableLabels UI labels of the metrics the reporting engine cannot compute yet
 * @param i18n active translation port, when the caller has one
 * @param formatter active regional date-time formatter, when the caller has one
 * @returns the notice to render, or null when there is nothing to say (fresh and complete)
 */
export function buildFreshnessNotice(
  freshness: DataFreshness | null,
  unavailableLabels: readonly string[],
  i18n?: I18nPort,
  formatter?: RegionalFormatter,
): FreshnessNotice | null {
  const paragraphs: string[] = [];

  // A run without freshness says nothing about it: there is no "not reported" notice.
  if (freshness?.stale) {
    const cutoff = formatCutoff(freshness.asOf, formatter);
    paragraphs.push(
      cutoff === null
        ? translatedOr(
            i18n,
            'admin.reportBuilder.freshness.noEvents',
            // i18n-exempt: Spanish fallback; the dictionaries hold the translation
            'Ninguna de las fuentes publicó eventos todavía.',
          )
        : translatedOr(
            i18n,
            'admin.reportBuilder.freshness.cutoff',
            `El reporte incluye los eventos recibidos hasta el ${cutoff}.`,
            { cutoff },
          ),
    );
    paragraphs.push(
      translatedOr(
        i18n,
        'admin.reportBuilder.freshness.threshold',
        // i18n-exempt: Spanish fallback; the dictionaries hold the translation
        `Alguna fuente superó los ${freshness.thresholdMinutes} minutos sin novedades.`,
        { minutes: freshness.thresholdMinutes },
      ),
    );
    const named = delayedSourcesSentence(sourcesNeedingAttention(freshness.sources), i18n);
    if (named !== '') {
      paragraphs.push(named);
    }
  }

  if (unavailableLabels.length > 0) {
    paragraphs.push(
      translatedOr(
        i18n,
        'admin.reportBuilder.freshness.unavailable',
        // i18n-exempt: Spanish fallback; the dictionaries hold the translation
        `Las siguientes métricas aún no se encuentran disponibles para este período o integración: ${unavailableLabels.join(', ')}.`,
        { metrics: unavailableLabels.join(', ') },
      ),
    );
  }

  if (paragraphs.length === 0) {
    return null;
  }

  const title = freshness?.stale
    ? translatedOr(i18n, 'admin.reportBuilder.freshness.staleTitle', STALE_TITLE)
    : translatedOr(i18n, 'admin.reportBuilder.freshness.pendingTitle', METRICS_PENDING_TITLE);
  return { tone: 'warning', title, paragraphs };
}
