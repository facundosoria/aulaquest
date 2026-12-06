import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import { GenericButton, GenericEmptyState, GenericSectionCard, GenericStat } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../../core/format';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../../../../core/organization/organization-route.util';

import {
  AiDomain,
  ConsumptionFilters,
  isAiDomain,
  normalizeConsumptionFilters,
} from '../../data-access/ai-consumption.models';
import { domainLabel } from '../../data-access/ai-domain-labels';
import { AiConsumptionService, toFilterParams } from '../../data-access/ai-consumption.service';
import { toConsumptionProblem } from '../../data-access/consumption-error';
import { formatPercent, formatUsd } from '../../data-access/decimal-usd';
import { PageComponent } from '../../../../../../core/layout/page/page.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { DomainModelsTableComponent } from '../../ui/domain-models-table/domain-models-table.component';
import { EstimatedAmountsNoteComponent } from '../../ui/estimated-amounts-note/estimated-amounts-note.component';

/**
 * Container page for the detailed consumption view of a specific AI domain (Prompt 3).
 * Displays key KPIs (cost, calls, latency percentiles) and the breakdown of models used.
 */
@Component({
  selector: 'app-domain-detail-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericEmptyState,
    GenericSectionCard,
    GenericStat,
    PageComponent,
    TPipe,
    ConsumptionStateComponent,
    DomainModelsTableComponent,
    EstimatedAmountsNoteComponent,
  ],
  template: `
    <app-page
      [title]="
        isValidDomain() ? domainLabel() : ('admin.aiConsumption.domainDetail.notFoundTitle' | t)
      "
      [subtitle]="isValidDomain() ? ('admin.aiConsumption.domainDetail.subtitle' | t) : undefined"
      [backLink]="backTree()"
      [backLabel]="'admin.aiConsumption.domainDetail.rankingName' | t"
    >
      @if (!isValidDomain()) {
        <generic-empty-state
          [description]="'admin.aiConsumption.domainDetail.notFoundDescription' | t"
        >
          <div action>
            <generic-button variant="secondary" size="sm" (click)="goToRanking()">
              {{ 'admin.aiConsumption.domainDetail.backToRanking' | t }}
            </generic-button>
          </div>
        </generic-empty-state>
      } @else {
        <app-consumption-state
          [loading]="query.isLoading()"
          [problem]="problem()"
          [empty]="isEmpty()"
          [emptyTitleKey]="'admin.aiConsumption.domainDetail.periodEmptyTitle'"
          [emptyDescriptionKey]="'admin.aiConsumption.domainDetail.periodEmptyDescription'"
          (retry)="query.reload()"
        >
          <app-estimated-amounts-note />

          @if (detail(); as data) {
            <section class="kpi-section" aria-labelledby="kpi-heading">
              <h2 id="kpi-heading" class="tpi-sr-only">
                {{ 'admin.aiConsumption.domainDetail.metricsTitle' | t }}
              </h2>

              <div class="kpi-grid">
                <generic-stat
                  [label]="'admin.aiConsumption.domainDetail.totalCost' | t"
                  [value]="formatCost(data.costUsd)"
                  tone="primary"
                />

                <generic-stat
                  [label]="'admin.aiConsumption.domainDetail.totalCalls' | t"
                  [value]="formatNumber(data.calls)"
                />

                <generic-stat
                  [label]="'admin.aiConsumption.domainDetail.avgCostPerCall' | t"
                  [value]="formatCost(data.avgCostPerCallUsd)"
                />

                <generic-stat
                  [label]="'admin.aiConsumption.domainDetail.errorRate' | t"
                  [value]="formatErrorRate(data.errorRatePct)"
                  [hint]="'(' + formatNumber(data.errors) + ')'"
                  [tone]="data.errors > 0 ? 'danger' : 'neutral'"
                />
              </div>
            </section>

            <generic-section-card
              class="latency-section"
              [title]="'admin.aiConsumption.domainDetail.latencyTitle' | t"
              [headingLevel]="3"
            >
              <div class="latency-grid">
                <div class="latency-item">
                  <span class="latency-label">
                    {{ 'admin.aiConsumption.domainDetail.latencyP50' | t }}
                  </span>
                  <span class="latency-val font-mono">
                    {{
                      'admin.aiConsumption.domainDetail.latencyUnit'
                        | t: { value: formatNumber(data.latencyMs.p50) }
                    }}
                  </span>
                </div>

                <div class="latency-item">
                  <span class="latency-label">
                    {{ 'admin.aiConsumption.domainDetail.latencyP95' | t }}
                  </span>
                  <span class="latency-val font-mono">
                    {{
                      'admin.aiConsumption.domainDetail.latencyUnit'
                        | t: { value: formatNumber(data.latencyMs.p95) }
                    }}
                  </span>
                </div>
              </div>
            </generic-section-card>

            <app-domain-models-table [models]="data.models" />
          }
        </app-consumption-state>
      }
    </app-page>
  `,
  styleUrl: './domain-detail-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DomainDetailPageComponent {
  private readonly service = inject(AiConsumptionService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  private readonly paramMap = toSignal(this.route.paramMap, { requireSync: true });
  private readonly queryParamMap = toSignal(this.route.queryParamMap, { requireSync: true });

  readonly rawDomain = computed(() => {
    return this.paramMap().get('domain') ?? '';
  });

  readonly isValidDomain = computed(() => {
    return isAiDomain(this.rawDomain());
  });

  readonly targetDomain = computed<AiDomain | undefined>(() => {
    const raw = this.rawDomain();
    return isAiDomain(raw) ? raw : undefined;
  });

  readonly domainLabel = computed(() => {
    const d = this.targetDomain();
    return d ? domainLabel(d, this.i18n) : '';
  });

  readonly filters = computed<ConsumptionFilters>(() => {
    const q = this.queryParamMap();
    return normalizeConsumptionFilters({
      from: q.get('from') ?? undefined,
      to: q.get('to') ?? undefined,
      // Same default as the ranking it opens from: courses without AI count unless the URL says not.
      includeNonAi: q.get('include_non_ai') !== 'false',
    });
  });

  readonly queryParams = computed(() => {
    const view = this.queryParamMap().get('view');
    const search = this.queryParamMap().get('q');
    return {
      ...toFilterParams(this.filters()),
      ...(view ? { view } : {}),
      ...(search ? { q: search } : {}),
    };
  });

  /** Back to the ranking with the period, filter and view it was opened from (the crumb drops them). */
  readonly backTree = computed(() =>
    this.router.createUrlTree(['/admin/ai-consumption/domains'], {
      queryParams: this.queryParams(),
    }),
  );

  readonly query = this.service.domainDetailResource(this.targetDomain, this.filters);

  readonly detail = computed(() => (this.query.hasValue() ? this.query.value() : undefined));

  readonly isEmpty = computed(() => {
    const d = this.detail();
    return d?.calls === 0;
  });

  readonly problem = computed(() => {
    const error = this.query.error();
    return error ? toConsumptionProblem(error) : null;
  });

  protected goToRanking(): void {
    const path = scopeOrganizationPath(
      organizationPathPrefix(this.router.url),
      '/admin/ai-consumption/domains',
    );
    void this.router.navigate([path], {
      queryParams: this.queryParams(),
    });
  }

  protected formatCost(val: string): string {
    return formatUsd(val, this.i18n.locale());
  }

  protected formatErrorRate(val: string): string {
    return formatPercent(val, this.i18n.locale());
  }

  protected formatNumber(num: number): string {
    return this.regionalFormat.number(num);
  }
}
