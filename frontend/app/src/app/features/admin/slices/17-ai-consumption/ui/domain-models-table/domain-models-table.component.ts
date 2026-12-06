import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { ModelConsumption } from '../../data-access/ai-consumption.models';
import { formatUsd } from '../../data-access/decimal-usd';

const KEY = 'admin.aiConsumption.systems';

/**
 * Models used in the period and what each one consumed: one compact row per model, with its
 * provider under the name, so the table is not wider than what it says.
 */
@Component({
  selector: 'app-domain-models-table',
  standalone: true,
  imports: [HelpHintComponent, TPipe],
  template: `
    <section class="models-section" aria-labelledby="models-heading">
      <div class="section-head">
        <h2 id="models-heading" class="section-title">
          {{ 'admin.aiConsumption.domainDetail.modelsTitle' | t }}
        </h2>
        <app-help-hint [title]="hintTitle()" [steps]="hintSteps()" />
      </div>

      @if (models().length > 0) {
        <div class="card">
          <div
            class="table"
            role="table"
            [attr.aria-label]="'admin.aiConsumption.domainDetail.modelsCaption' | t"
          >
            <div class="row head" role="row">
              <span role="columnheader">{{ 'admin.aiConsumption.domainDetail.model' | t }}</span>
              <span class="num" role="columnheader">
                {{ 'admin.aiConsumption.domainsRanking.calls' | t }}
              </span>
              <span class="num" role="columnheader">
                {{ 'admin.aiConsumption.systems.tokensInOut' | t }}
              </span>
              <span class="num" role="columnheader">
                {{ 'admin.aiConsumption.domainsRanking.cost' | t }}
              </span>
              <span class="num" role="columnheader">
                {{ 'admin.aiConsumption.domainsRanking.errors' | t }}
              </span>
            </div>
            @for (row of rows(); track row.key) {
              <div class="row" role="row">
                <span class="name" role="cell">
                  {{ row.model }}
                  <span class="sub">{{ row.providerKey }}</span>
                </span>
                <span class="num" role="cell">{{ row.calls }}</span>
                <span class="num" role="cell">{{ row.tokens }}</span>
                <span class="num cost" role="cell">{{ row.cost }}</span>
                <span class="num" role="cell" [class.has-errors]="row.hasErrors">
                  {{ row.errors }}
                </span>
              </div>
            }
          </div>
        </div>
      } @else {
        <p class="empty">{{ 'admin.aiConsumption.domainDetail.noModels' | t }}</p>
      }
    </section>
  `,
  styleUrls: ['../systems-rows.css', './domain-models-table.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainModelsTableComponent {
  readonly models = input.required<readonly ModelConsumption[]>();

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly hintTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t('admin.aiConsumption.domainDetail.modelsTitle');
  });

  protected readonly hintSteps = computed(() => {
    this.i18n.lang();
    return [1, 2].map(step => this.i18n.t(`${KEY}.hints.models.step${step}`));
  });

  protected readonly rows = computed(() => {
    const locale = this.i18n.locale();
    const format = { format: (n: number): string => this.regionalFormat.number(n) };
    return this.models().map(item => ({
      key: `${item.providerKey}-${item.model}`,
      providerKey: item.providerKey,
      model: item.model,
      calls: format.format(item.calls),
      tokens: `${format.format(item.tokensIn)} / ${format.format(item.tokensOut)}`,
      cost: formatUsd(item.costUsd, locale),
      errors: format.format(item.errors),
      hasErrors: item.errors > 0,
    }));
  });
}
