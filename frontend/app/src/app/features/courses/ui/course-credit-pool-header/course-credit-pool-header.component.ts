import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericSectionCard, GenericStat } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { formatCreditDecimal } from '../../../../shared/ai-credits/data-access/ai-credit-format';

/** The four figures of the course credits, as llm-service sends them. */
export interface CoursePoolFigures {
  /** `total`: the credits the administrator gave the course. */
  readonly total: string;
  /** `allocated`: given to students. */
  readonly allocated: string;
  /** Sum of `allocated_credits` of every open Market pool; null while unknown. */
  readonly market: string | null;
  /** `distributable_credits` as sent: what can still be given or put in Market. */
  readonly distributable: string;
}

/**
 * Header of the course credits: Total · Repartido · En Mercado · Disponible. Each figure is shown
 * as the service sent it; "Disponible" is never computed here. An unknown figure reads "—".
 */
@Component({
  selector: 'app-course-credit-pool-header',
  imports: [GenericSectionCard, GenericStat],
  template: `
    <generic-section-card [title]="title()" [headingLevel]="2">
      <div class="figures">
        @for (figure of figures(); track figure.key) {
          <generic-stat appearance="plain" [label]="figure.label" [value]="figure.value" />
        }
      </div>
    </generic-section-card>
  `,
  styleUrl: './course-credit-pool-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCreditPoolHeaderComponent {
  private readonly i18n = inject(I18nPort);

  readonly pool = input.required<CoursePoolFigures>();

  readonly title = computed(() => {
    this.i18n.lang();
    return this.i18n.t('courseAiCredits.pool.title');
  });

  readonly figures = computed(() => {
    this.i18n.lang();
    const pool = this.pool();
    const locale = this.i18n.locale();
    const value = (amount: string | null): string =>
      amount === null ? '—' : formatCreditDecimal(amount, locale);
    return (['total', 'allocated', 'market', 'distributable'] as const).map(key => ({
      key,
      label: this.i18n.t('courseAiCredits.pool.' + key),
      value: value(pool[key]),
    }));
  });
}
