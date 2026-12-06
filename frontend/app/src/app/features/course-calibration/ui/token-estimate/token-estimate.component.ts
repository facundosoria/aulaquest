import { formatNumber } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, GenericCallout, GenericProgress } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  CASES_COMPONENT,
  ContextEstimate,
  estimateTone,
  EstimateTone,
  SKILL_COMPONENT_PREFIX,
} from '../../data-access/evaluator-skills.models';

/** One line of the breakdown: what takes the tokens and how many. */
interface EstimateLine {
  readonly key: string;
  readonly label: string;
  readonly tokens: string;
}

const BADGE: Record<EstimateTone, 'success' | 'gold' | 'danger'> = {
  success: 'success',
  warning: 'gold',
  danger: 'danger',
};

/**
 * How much of the evaluator context a calibration would take: the total against the server's
 * limit, a bar, and the tokens of the Golden Set cases and of each skill. A UX aid: the final
 * check belongs to llm-service and the AI Gateway. Ported from llm-workbench's token estimate.
 */
@Component({
  selector: 'app-token-estimate',
  imports: [GenericBadge, GenericCallout, GenericProgress, TPipe],
  templateUrl: './token-estimate.component.html',
  styleUrl: './token-estimate.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TokenEstimateComponent {
  private readonly i18n = inject(I18nPort);

  readonly estimate = input.required<ContextEstimate>();
  /** Names of the skills by key, to label their lines. */
  readonly skillNames = input<Readonly<Record<string, string>>>({});

  readonly tone = computed(() => estimateTone(this.estimate()));
  readonly badgeTone = computed(() => BADGE[this.tone()]);
  /** The bar stops at the limit: past it the badge and the callout say so. */
  readonly percent = computed(() => {
    const { estimated_tokens: used, limit_tokens: limit } = this.estimate();
    return limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 100;
  });

  readonly total = computed(() => this.format(this.estimate().estimated_tokens));
  readonly limit = computed(() => this.format(this.estimate().limit_tokens));

  readonly lines = computed<EstimateLine[]>(() => {
    this.i18n.lang();
    return Object.entries(this.estimate().components).map(([key, tokens]) => ({
      key,
      label: this.label(key),
      tokens: this.format(tokens),
    }));
  });

  private label(key: string): string {
    if (key === CASES_COMPONENT) {
      return this.i18n.t('courses.calibration.context.estimate.cases');
    }
    if (key.startsWith(SKILL_COMPONENT_PREFIX)) {
      const skillKey = key.slice(SKILL_COMPONENT_PREFIX.length);
      return this.i18n.t('courses.calibration.context.estimate.skill', {
        name: this.skillNames()[skillKey] ?? this.i18n.t('common.unknownValue'),
      });
    }
    return this.i18n.t('common.unknownValue');
  }

  private format(value: number): string {
    return formatNumber(value, this.i18n.locale(), '1.0-0');
  }
}
