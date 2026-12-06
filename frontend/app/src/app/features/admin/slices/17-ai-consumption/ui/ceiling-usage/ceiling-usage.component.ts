import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import {
  GenericProgress,
  GenericStatusIcon,
  GenericStatusTone,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { PercentString } from '../../data-access/ai-consumption.models';
import {
  CeilingLevel,
  FULL_BAR,
  barValueOf,
  ceilingLevelOf,
} from '../../data-access/ceiling-level';
import { DecimalUsd, formatPercent, formatUsdRounded } from '../../data-access/decimal-usd';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';

/** Tones a `GenericProgress` bar accepts for each level of the ceiling. */
const BAR_TONE: Readonly<Record<CeilingLevel, 'success' | 'gold' | 'danger' | 'primary'>> = {
  ok: 'success',
  warning: 'gold',
  critical: 'danger',
  exceeded: 'danger',
  unknown: 'primary',
};

/** Tones the icon next to the words takes, so the level is never told by color alone. */
const ICON_TONE: Readonly<Record<CeilingLevel, GenericStatusTone>> = {
  ok: 'success',
  warning: 'warning',
  critical: 'danger',
  exceeded: 'danger',
  unknown: 'info',
};

const SUMMARY = 'admin.aiConsumption.summary';

/**
 * The strip that opens the screen: what the month cost against its monthly ceiling. The cost is
 * written large, with the bar under it, the level in words with an icon (normal, warning,
 * critical, exceeded) beside the title, and the amounts behind the percentage. The service
 * only sends the percentage; the level comes from the thresholds in `ceiling-level`. The bar is
 * named by what it measures and by its amounts, and it is left out when there is no percentage to
 * draw: an empty bar would read as a usage of 0 %.
 */
@Component({
  selector: 'app-ceiling-usage',
  standalone: true,
  imports: [GenericProgress, GenericStatusIcon, GenericTitle, HelpHintComponent, TPipe],
  template: `
    <section class="ceiling" aria-labelledby="ceiling-usage-title">
      <div class="head">
        <div class="title-row">
          <generic-title id="ceiling-usage-title" [level]="2">
            {{ summary + '.ceiling.title' | t }}
          </generic-title>
          <app-help-hint [topic]="help.ceilingUsage" />
        </div>
        <p class="cost">
          <span class="cost-label">{{ summary + '.month.cost' | t }}</span>
          <span class="cost-figure">{{ costText() }}</span>
        </p>
        <p class="level" [attr.data-level]="level()">
          <span aria-hidden="true"><generic-status-icon [tone]="iconTone()" /></span>
          <strong>{{ levelKey() | t }}</strong>
          <span>
            {{
              summary + '.ceiling.percent' | t: { percent: percentText(), ceiling: ceilingText() }
            }}
          </span>
        </p>
      </div>
      @if (level() !== 'unknown') {
        <!--
          TODO(ui-kit#85): GenericProgress has no aria-valuetext, so aria-valuenow follows the
          clamped value (100 at most) even when the real usage is higher. Once it exposes it, bind
          it to percentText so a screen reader hears the real percentage past the ceiling, not a
          flat 100%.
        -->
        <generic-progress
          [value]="barValue()"
          [max]="fullBar"
          [tone]="barTone()"
          size="lg"
          [label]="summary + '.ceiling.barLabel' | t: { cost: costText(), ceiling: ceilingText() }"
        />
      }
    </section>
  `,
  styleUrl: './ceiling-usage.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CeilingUsageComponent {
  private readonly i18n = inject(I18nPort);

  /** Usage of the ceiling as the service sends it (`ceiling_used_pct`). */
  readonly usedPct = input.required<PercentString>();

  /** Cost of the month. */
  readonly costUsd = input.required<DecimalUsd>();

  /** Monthly ceiling. */
  readonly ceilingUsd = input.required<DecimalUsd>();

  protected readonly summary = SUMMARY;
  protected readonly fullBar = FULL_BAR;
  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  protected readonly level = computed(() => ceilingLevelOf(this.usedPct()));
  protected readonly barValue = computed(() => barValueOf(this.usedPct()));
  protected readonly barTone = computed(() => BAR_TONE[this.level()]);
  protected readonly iconTone = computed(() => ICON_TONE[this.level()]);
  protected readonly levelKey = computed(() => `${SUMMARY}.ceiling.levels.${this.level()}`);

  /** The percentage in the language of the user, or a dash when the service sent none. */
  protected readonly percentText = computed(() =>
    formatPercent(this.level() === 'unknown' ? null : this.usedPct(), this.i18n.locale()),
  );
  protected readonly costText = computed(() =>
    formatUsdRounded(this.costUsd(), this.i18n.locale()),
  );
  protected readonly ceilingText = computed(() =>
    formatUsdRounded(this.ceilingUsd(), this.i18n.locale()),
  );
}
