import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCard, GenericEmptyState, GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import type {
  WellbeingComponent,
  WellbeingPillarBalance,
} from '../../data-access/wellbeing.models';
import {
  averagePillars,
  formatNumber,
  localeOf,
  radarValues,
  type WellbeingRadarValue,
} from '../../data-access/wellbeing.view';

interface RadarLabel {
  key: string;
  labelKey: string;
  x: number;
  y: number;
  anchor: 'start' | 'middle' | 'end';
}

interface RadarPoint {
  key: string;
  x: number;
  y: number;
}

const CENTER = 120;
const RADIUS = 78;

/** Radar of the four pillars, built from the notes the API already returns. */
@Component({
  selector: 'app-wellbeing-radar',
  standalone: true,
  imports: [GenericCard, GenericEmptyState, GenericTitle, TPipe],
  template: `
    <generic-card padding="md">
      <header class="card-head">
        <div class="card-title">
          <p class="eyebrow">{{ 'wellbeing.balance.title' | t }}</p>
          <generic-title [level]="3">{{ 'wellbeing.balance.heading' | t }}</generic-title>
        </div>
      </header>

      @if (hasData()) {
        <svg class="radar" viewBox="0 0 240 240" role="img" [attr.aria-label]="ariaLabel()">
          @for (grid of gridPoints(); track $index) {
            <polygon class="radar__grid" [attr.points]="grid" />
          }

          @for (axis of axisPoints(); track $index) {
            <line
              class="radar__axis"
              [attr.x1]="center"
              [attr.y1]="center"
              [attr.x2]="axis.x"
              [attr.y2]="axis.y"
            />
          }

          <polygon class="radar__area" [attr.points]="dataPolygon()" />

          @for (point of dataPoints(); track point.key) {
            <circle class="radar__point" [attr.cx]="point.x" [attr.cy]="point.y" r="3.5" />
          }

          @for (label of labels(); track label.key) {
            <text
              class="radar__label"
              [attr.x]="label.x"
              [attr.y]="label.y"
              [attr.text-anchor]="label.anchor"
            >
              {{ label.labelKey | t }}
            </text>
          }

          <text class="radar__value" x="120" y="116" text-anchor="middle">
            {{ averageLabel() }}
          </text>
          <text class="radar__caption" x="120" y="134" text-anchor="middle">
            {{ 'wellbeing.balance.average' | t }}
          </text>
        </svg>

        @if (aboveLabel(); as above) {
          <p class="caption">{{ above.key | t: above.params }}</p>
        } @else if (average() !== null) {
          <p class="caption">{{ 'wellbeing.balance.available' | t }}</p>
        }

        @if (hasExcluded()) {
          <p class="caption caption--muted">{{ 'wellbeing.balance.excluded' | t }}</p>
        }
      } @else {
        <generic-empty-state [description]="'wellbeing.balance.empty' | t" />
      }
    </generic-card>
  `,
  styles: `
    :host {
      display: block;
      height: 100%;
    }

    generic-card {
      display: grid;
      grid-template: 1fr / 1fr;
      height: 100%;
    }

    .card-head {
      margin-bottom: 0.5rem;
    }

    .card-title {
      display: grid;
      gap: 0.2rem;
    }

    .eyebrow {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: 0.68rem;
      font-weight: 700;
      letter-spacing: 0.12em;
      text-transform: uppercase;
    }

    .radar {
      display: block;
      width: 100%;
      max-width: 16rem;
      margin: 0 auto;
    }

    .radar__grid {
      fill: none;
      stroke: var(--tpi-border);
      stroke-width: 1;
    }

    .radar__axis {
      stroke: var(--tpi-border);
      stroke-width: 1;
    }

    .radar__area {
      fill: color-mix(in srgb, var(--tpi-secondary) 22%, transparent);
      stroke: var(--tpi-secondary);
      stroke-width: 2;
    }

    .radar__point {
      fill: var(--tpi-secondary);
    }

    .radar__label {
      fill: var(--tpi-text-secondary);
      font-family: var(--font-ui);
      font-size: 9px;
      font-weight: 700;
    }

    .radar__value {
      fill: var(--tpi-text);
      font-family: var(--font-display, var(--font-ui));
      font-size: 26px;
      font-weight: 800;
    }

    .radar__caption {
      fill: var(--tpi-text-secondary);
      font-family: var(--font-ui);
      font-size: 8px;
      font-weight: 700;
      letter-spacing: 0.08em;
      text-transform: uppercase;
    }

    .caption {
      margin: 0.35rem 0 0;
      color: var(--tpi-text-secondary);
      font-size: 0.8rem;
      text-align: center;
    }

    .caption--muted {
      margin-top: 0.2rem;
      font-size: 0.75rem;
      opacity: 0.8;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WellbeingRadarComponent {
  readonly components = input.required<readonly WellbeingComponent[]>();
  readonly balance = input<WellbeingPillarBalance | null>(null);

  private readonly i18n = inject(I18nPort);

  readonly center = CENTER;
  readonly locale = computed(() => localeOf(this.i18n.lang()));
  readonly values = computed<WellbeingRadarValue[]>(() => radarValues(this.components()));
  readonly hasData = computed(() => this.values().length > 0);
  readonly average = computed(() => this.balance()?.average ?? averagePillars(this.components()));
  readonly averageLabel = computed(() => {
    const average = this.average();
    return average === null ? '—' : formatNumber(average, this.locale(), 1);
  });
  readonly hasExcluded = computed(() => this.values().some(value => value.excluded));
  readonly aboveLabel = computed(() => {
    const balance = this.balance();
    if (balance?.aboveObjective == null || balance.total == null) {
      return null;
    }
    return {
      key: balance.aboveObjective === 1 ? 'wellbeing.balance.aboveOne' : 'wellbeing.balance.above',
      params: {
        count: balance.aboveObjective,
        total: balance.total,
      },
    };
  });
  readonly ariaLabel = computed(() => {
    this.i18n.lang();
    const values = this.values()
      .map(value => {
        const label = this.i18n.t(value.labelKey);
        return value.excluded
          ? `${label}: ${this.i18n.t('wellbeing.pillars.excluded')}`
          : `${label}: ${formatNumber(value.value, this.locale())}`;
      })
      .join(', ');
    return this.i18n.t('wellbeing.balance.aria', { values });
  });
  readonly gridPoints = computed(() => {
    const count = this.values().length;
    if (count === 0) {
      return [];
    }
    return [0.25, 0.5, 0.75, 1].map(scale => this.polygon(count, scale));
  });
  readonly axisPoints = computed(() => {
    const count = this.values().length;
    return this.values().map((_, index) => this.point(index, count, 1));
  });
  readonly dataPolygon = computed(() => {
    const count = this.values().length;
    return this.values()
      .map((value, index) => this.point(index, count, value.value / 100))
      .map(point => `${point.x},${point.y}`)
      .join(' ');
  });
  readonly dataPoints = computed<RadarPoint[]>(() => {
    const count = this.values().length;
    return this.values().map((value, index) => {
      const point = this.point(index, count, value.value / 100);
      return { key: value.key, ...point };
    });
  });
  readonly labels = computed<RadarLabel[]>(() => {
    const count = this.values().length;
    return this.values().map((value, index) => {
      const point = this.point(index, count, 1.24);
      return {
        key: value.key,
        labelKey: value.labelKey,
        x: point.x,
        y: point.y,
        anchor: point.x < CENTER - 8 ? 'end' : point.x > CENTER + 8 ? 'start' : 'middle',
      };
    });
  });

  private point(index: number, count: number, scale: number): { x: number; y: number } {
    const angle = -Math.PI / 2 + (index * 2 * Math.PI) / count;
    return {
      x: Math.round((CENTER + Math.cos(angle) * RADIUS * scale) * 100) / 100,
      y: Math.round((CENTER + Math.sin(angle) * RADIUS * scale) * 100) / 100,
    };
  }

  private polygon(count: number, scale: number): string {
    return Array.from({ length: count }, (_, index) => this.point(index, count, scale))
      .map(point => `${point.x},${point.y}`)
      .join(' ');
  }
}
