import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { ProviderTokens } from '../../data-access/systems-aggregate';

const KEY = 'admin.aiConsumption.systems';

/**
 * Tokens of each provider in the period: one row per provider with its calls and its input,
 * output and total tokens. The bar under the total says how much it is against the busiest
 * provider, so the chart and the table of before are one thing and nothing is said twice.
 */
@Component({
  selector: 'app-provider-tokens',
  standalone: true,
  imports: [HelpHintComponent, TPipe],
  template: `
    <section class="provider-tokens" aria-labelledby="provider-tokens-heading">
      <div class="section-head">
        <h2 id="provider-tokens-heading" class="section-title">
          {{ 'admin.aiConsumption.systems.providersTitle' | t }}
        </h2>
        <app-help-hint [title]="hintTitle()" [steps]="hintSteps()" />
      </div>
      <div class="card">
        <div
          class="table"
          role="table"
          [attr.aria-label]="'admin.aiConsumption.systems.providersCaption' | t"
        >
          <div class="row head" role="row">
            <span role="columnheader">{{ 'admin.aiConsumption.systems.provider' | t }}</span>
            <span class="num" role="columnheader">
              {{ 'admin.aiConsumption.systems.calls' | t }}
            </span>
            <span class="num" role="columnheader">
              {{ 'admin.aiConsumption.systems.tokensIn' | t }}
            </span>
            <span class="num" role="columnheader">
              {{ 'admin.aiConsumption.systems.tokensOut' | t }}
            </span>
            <span class="num" role="columnheader">
              {{ 'admin.aiConsumption.systems.tokensTotal' | t }}
            </span>
          </div>
          @for (row of rows(); track row.providerKey) {
            <div class="row" role="row">
              <span class="name" role="cell">{{ row.providerKey }}</span>
              <span class="num" role="cell">{{ row.calls }}</span>
              <span class="num" role="cell">{{ row.tokensIn }}</span>
              <span class="num" role="cell">{{ row.tokensOut }}</span>
              <span class="meter" role="cell">
                <span class="value">{{ row.tokens }}</span>
                <span class="bar" aria-hidden="true">
                  <span class="fill" [style.inline-size.%]="row.share"></span>
                </span>
              </span>
            </div>
          }
        </div>
      </div>
    </section>
  `,
  styleUrls: ['../systems-rows.css', './provider-tokens.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProviderTokensComponent {
  /** Providers, most tokens first. */
  readonly providers = input.required<readonly ProviderTokens[]>();

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly hintTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEY}.providersTitle`);
  });

  protected readonly hintSteps = computed(() => {
    this.i18n.lang();
    return [1, 2].map(step => this.i18n.t(`${KEY}.hints.providers.step${step}`));
  });

  protected readonly rows = computed(() => {
    const format = { format: (n: number): string => this.regionalFormat.number(n) };
    const top = Math.max(1, ...this.providers().map(provider => provider.tokens));
    return this.providers().map(provider => ({
      providerKey: provider.providerKey,
      calls: format.format(provider.calls),
      tokensIn: format.format(provider.tokensIn),
      tokensOut: format.format(provider.tokensOut),
      tokens: format.format(provider.tokens),
      share: Math.round((provider.tokens / top) * 100),
    }));
  });
}
