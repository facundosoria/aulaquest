import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { domainLabelKey } from '../../data-access/ai-domain-labels';
import { DomainLatency } from '../../data-access/systems-aggregate';

const KEY = 'admin.aiConsumption.systems';

/**
 * p50 and p95 latency of each domain with calls, as the service measures them per domain. It is
 * not a distribution: the contract only gives these two percentiles. One row per domain; the bars
 * under p50 and p95 share one scale (the highest p95), so both compare at a glance, and each has
 * its own color so they are not told apart by position alone.
 */
@Component({
  selector: 'app-domain-latency',
  standalone: true,
  imports: [HelpHintComponent, TPipe],
  template: `
    <section class="domain-latency" aria-labelledby="domain-latency-heading">
      <div class="section-head">
        <h2 id="domain-latency-heading" class="section-title">
          {{ 'admin.aiConsumption.systems.latencyTitle' | t }}
        </h2>
        <app-help-hint [title]="hintTitle()" [steps]="hintSteps()" />
      </div>
      <div class="card">
        <div
          class="table"
          role="table"
          [attr.aria-label]="'admin.aiConsumption.systems.latencyCaption' | t"
        >
          <div class="row head" role="row">
            <span role="columnheader">{{ 'admin.aiConsumption.systems.domain' | t }}</span>
            <span class="num" role="columnheader">
              {{ 'admin.aiConsumption.systems.calls' | t }}
            </span>
            <span class="num" role="columnheader">{{ 'admin.aiConsumption.systems.p50' | t }}</span>
            <span class="num" role="columnheader">{{ 'admin.aiConsumption.systems.p95' | t }}</span>
          </div>
          @for (row of rows(); track row.domain) {
            <div class="row" role="row">
              <span class="name" role="cell">{{ row.domain }}</span>
              <span class="num" role="cell">{{ row.calls }}</span>
              <span class="meter" role="cell">
                <span class="value">{{ row.p50 }}</span>
                <span class="bar" aria-hidden="true">
                  <span class="fill" [style.inline-size.%]="row.p50Share"></span>
                </span>
              </span>
              <span class="meter" role="cell">
                <span class="value">{{ row.p95 }}</span>
                <span class="bar" aria-hidden="true">
                  <span class="fill alt" [style.inline-size.%]="row.p95Share"></span>
                </span>
              </span>
            </div>
          }
        </div>
      </div>
    </section>
  `,
  styleUrls: ['../systems-rows.css', './domain-latency.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainLatencyComponent {
  /** Domains with calls, in the order of the closed list. */
  readonly latency = input.required<readonly DomainLatency[]>();

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  protected readonly hintTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${KEY}.latencyTitle`);
  });

  protected readonly hintSteps = computed(() => {
    this.i18n.lang();
    return [1, 2].map(step => this.i18n.t(`${KEY}.hints.latency.step${step}`));
  });

  protected readonly rows = computed(() => {
    this.i18n.lang();
    const format = { format: (n: number): string => this.regionalFormat.number(n) };
    // Both bars share the highest p95, so p50 and p95 are comparable.
    const top = Math.max(1, ...this.latency().map(item => item.p95));
    return this.latency().map(item => ({
      domain: this.i18n.t(domainLabelKey(item.domain)),
      calls: format.format(item.calls),
      p50: format.format(item.p50),
      p95: format.format(item.p95),
      p50Share: Math.round((item.p50 / top) * 100),
      p95Share: Math.round((item.p95 / top) * 100),
    }));
  });
}
