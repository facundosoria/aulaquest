import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericStat } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import { TechnicalState } from '../../data-access/attempt-feedback.rules';

type StatTone = 'primary' | 'success' | 'danger' | 'gold' | 'neutral';

interface Metric {
  id: string;
  label: string;
  value: string;
  of?: string;
  hint: string;
  tone: StatTone;
}

/**
 * Metrics band. The academic grade (Motor) and the technical quality (Practical) are separate
 * numbers with their own labels: quality is never shown as the grade. A metric whose source
 * did not send a value is left out instead of guessed.
 */
@Component({
  selector: 'app-review-metrics',
  imports: [GenericStat, TPipe],
  templateUrl: './review-metrics.component.html',
  styleUrl: './review-metrics.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReviewMetricsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  /** Score Motor counts for the challenge, when its progress sends one. */
  readonly countedScore = input<number | null>(null);
  /** Score after the retry penalty (Motor). */
  readonly effectiveScore = input<number | null>(null);
  /** Score before the penalty (Motor). */
  readonly originalScore = input<number | null>(null);
  readonly verdict = input<string | null>(null);
  /** Technical quality 0-100 (Practical). */
  readonly quality = input<number | null>(null);
  /** Null while the technical feedback has not arrived, so no claim is made about it. */
  readonly technical = input<TechnicalState | null>(null);
  /** Null when the attempt list did not say. */
  readonly late = input<boolean | null>(null);
  readonly technicalLoading = input<boolean>(false);
  readonly mode = input<'summary' | 'details'>('summary');
  readonly showTechnicalQuality = input(true);

  readonly visibleMetrics = computed(() =>
    this.metrics().filter(metric => {
      const primary =
        metric.id === 'attempt' || metric.id === 'original' || metric.id === 'verdict';
      return this.mode() === 'summary' ? primary : !primary;
    }),
  );

  readonly metrics = computed<Metric[]>(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string | number>): string =>
      this.i18n.t(`practicalReview.metrics.${key}`, params);
    const metrics: Metric[] = [];

    const counted = this.countedScore();
    if (counted !== null) {
      metrics.push({
        id: 'counted',
        label: t('counted.label'),
        value: this.regional.number(counted, '1.0-2'),
        hint: t('counted.hint'),
        tone: 'primary',
      });
    }

    const effective = this.effectiveScore();
    const original = this.originalScore();
    if (effective !== null) {
      metrics.push({
        id: 'attempt',
        label: t('attempt.label'),
        value: this.regional.number(effective, '1.0-2'),
        hint:
          original !== null && original !== effective
            ? t('attempt.penalized', { original: this.regional.number(original, '1.0-2') })
            : t('attempt.hint'),
        tone: 'primary',
      });
    } else if (original !== null) {
      // Without the penalized score the original one is shown, labelled as such, never as the
      // score that counts.
      metrics.push({
        id: 'original',
        label: t('original.label'),
        value: this.regional.number(original, '1.0-2'),
        hint: t('original.hint'),
        tone: 'primary',
      });
    }

    const verdict = this.verdict();
    if (verdict !== null) {
      const known = verdict === 'PASSED' || verdict === 'FAILED';
      metrics.push({
        id: 'verdict',
        label: t('verdict.label'),
        value: known ? t(`verdict.${verdict}`) : verdict,
        hint: t('verdict.hint'),
        tone: verdict === 'PASSED' ? 'success' : verdict === 'FAILED' ? 'danger' : 'neutral',
      });
    }

    if (this.showTechnicalQuality()) metrics.push(this.qualityMetric(t));

    const late = this.late();
    if (late !== null) {
      metrics.push({
        id: 'delivery',
        label: t('delivery.label'),
        value: late ? t('delivery.late') : t('delivery.onTime'),
        hint: t('delivery.hint'),
        tone: late ? 'gold' : 'success',
      });
    }
    return metrics;
  });

  private qualityMetric(
    t: (key: string, params?: Record<string, string | number>) => string,
  ): Metric {
    const quality = this.quality();
    const base = { id: 'quality', label: t('quality.label'), tone: 'neutral' as const };
    if (quality !== null) {
      return {
        ...base,
        value: this.regional.number(quality, '1.0-2'),
        of: '/ 100',
        hint: t('quality.hint'),
      };
    }
    if (this.technicalLoading() || this.technical() === null) {
      return { ...base, value: t('quality.loading'), hint: t('quality.hint') };
    }
    const reason = this.technical();
    const key =
      reason === 'noCompile'
        ? 'quality.noCompile'
        : reason === 'notScored'
          ? 'quality.notScored'
          : reason === 'error'
            ? 'quality.error'
            : 'quality.pending';
    return { ...base, value: t('quality.none'), hint: t(key) };
  }
}
