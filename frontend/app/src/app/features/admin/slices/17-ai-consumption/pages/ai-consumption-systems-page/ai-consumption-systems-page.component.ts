import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { todayIsoDate, weekAgoIsoDate } from '../../../../utils/date-range.util';

import {
  ConsumptionFilters,
  normalizeConsumptionFilters,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import { domainLabelKey } from '../../data-access/ai-domain-labels';
import { toConsumptionProblem } from '../../data-access/consumption-error';
import { aggregateSystems, SystemsOverview } from '../../data-access/systems-aggregate';
import { AI_CONSUMPTION_HELP_TOPICS } from '../../help-topics';
import { ConsumptionPageHeadComponent } from '../../ui/consumption-page-head/consumption-page-head.component';
import { ConsumptionStateComponent } from '../../ui/consumption-state/consumption-state.component';
import { DomainLatencyComponent } from '../../ui/domain-latency/domain-latency.component';
import { DomainModelsTableComponent } from '../../ui/domain-models-table/domain-models-table.component';
import { ProviderTokensComponent } from '../../ui/provider-tokens/provider-tokens.component';

/**
 * "Systems" tab of the AI consumption (HU21, S3-21): the technical metrics of the period, with no
 * data of users, students or courses. Tokens by provider, consumption by provider and model, and
 * the p50 / p95 latency of each domain. They come from the detail of every domain (the only
 * answer with models and latency an ADMIN may read), joined by `aggregateSystems`. A domain that
 * fails does not blank the tab: the rest is shown with a notice that names what is missing.
 */
@Component({
  selector: 'app-ai-consumption-systems-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericTitle,
    HelpHintComponent,
    TPipe,
    ConsumptionPageHeadComponent,
    ConsumptionStateComponent,
    DomainLatencyComponent,
    DomainModelsTableComponent,
    ProviderTokensComponent,
  ],
  template: `
    <section class="systems-page" aria-labelledby="systems-page-title">
      <app-consumption-page-head>
        <generic-title id="systems-page-title" [level]="1">
          {{ 'admin.aiConsumption.systems.title' | t }}
        </generic-title>
        <app-help-hint [topic]="help.systems" />
        <div
          filters
          class="toolbar-row"
          role="search"
          [attr.aria-label]="'admin.aiConsumption.systems.filtersAria' | t"
        >
          <generic-input
            type="date"
            [label]="'admin.aiConsumption.systems.filterFrom' | t"
            labelHidden
            [prefix]="'admin.aiConsumption.systems.filterFrom' | t"
            [value]="from()"
            [max]="to()"
            (valueChange)="onFromChange($event)"
          />
          <generic-input
            type="date"
            [label]="'admin.aiConsumption.systems.filterTo' | t"
            labelHidden
            [prefix]="'admin.aiConsumption.systems.filterTo' | t"
            [value]="to()"
            [min]="from()"
            [max]="today"
            (valueChange)="onToChange($event)"
          />
        </div>
      </app-consumption-page-head>

      <app-consumption-state
        [loading]="query.isLoading()"
        [problem]="problem()"
        [empty]="isEmpty()"
        [emptyTitleKey]="'admin.aiConsumption.systems.emptyTitle'"
        [emptyDescriptionKey]="'admin.aiConsumption.systems.emptyDescription'"
        (retry)="query.reload()"
      >
        @if (overview(); as data) {
          @if (data.failedDomains.length > 0) {
            <generic-callout tone="danger" [title]="'admin.aiConsumption.systems.partialTitle' | t">
              <p>
                {{ 'admin.aiConsumption.systems.partialBody' | t: { domains: failedLabels() } }}
              </p>
              <generic-button action variant="secondary" size="sm" (click)="query.reload()">
                {{ 'admin.aiConsumption.systems.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          @if (data.latency.length > 0) {
            <div class="blocks">
              <div class="column">
                <app-provider-tokens [providers]="data.providers" />
                <app-domain-models-table [models]="data.models" />
              </div>
              <app-domain-latency [latency]="data.latency" />
            </div>
          } @else {
            <generic-empty-state
              [title]="'admin.aiConsumption.systems.emptyTitle' | t"
              [description]="'admin.aiConsumption.systems.emptyDescription' | t"
            />
          }
        }
      </app-consumption-state>
    </section>
  `,
  styleUrl: './ai-consumption-systems-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiConsumptionSystemsPageComponent {
  private readonly service = inject(AiConsumptionService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);

  protected readonly help = AI_CONSUMPTION_HELP_TOPICS;

  private readonly queryParamMap = toSignal(this.route.queryParamMap, { requireSync: true });

  readonly today = todayIsoDate();

  readonly from = computed(() => this.queryParamMap().get('from') ?? weekAgoIsoDate());
  readonly to = computed(() => this.queryParamMap().get('to') ?? this.today);

  readonly filters = computed<ConsumptionFilters>(() =>
    normalizeConsumptionFilters({ from: this.from(), to: this.to(), includeNonAi: false }),
  );

  readonly query = this.service.allDomainDetailsResource(this.filters);

  /** Metrics of the domains that loaded; null while loading or when the request failed. */
  readonly overview = computed<SystemsOverview | null>(() => {
    const outcomes = this.query.hasValue() ? this.query.value() : undefined;
    return outcomes ? aggregateSystems(outcomes) : null;
  });

  /** A failure blanks the tab only when no domain loaded at all. */
  readonly problem = computed(() => {
    const error = this.query.error();
    if (error) {
      return toConsumptionProblem(error);
    }
    const data = this.overview();
    const nothingLoaded = data !== null && data.failedDomains.length === this.query.value()?.length;
    return nothingLoaded ? toConsumptionProblem(data.firstError) : null;
  });

  /** Every domain loaded and none had calls. With missing domains the notice says why instead. */
  readonly isEmpty = computed(() => {
    const data = this.overview();
    return data !== null && data.failedDomains.length === 0 && data.latency.length === 0;
  });

  readonly failedLabels = computed(() => {
    this.i18n.lang();
    return (this.overview()?.failedDomains ?? [])
      .map(domain => this.i18n.t(domainLabelKey(domain)))
      .join(', ');
  });

  onFromChange(value: string): void {
    if (value) {
      const from = value > this.today ? this.today : value;
      this.setRange(from, from > this.to() ? from : this.to());
    }
  }

  onToChange(value: string): void {
    if (value) {
      const to = value > this.today ? this.today : value;
      this.setRange(to < this.from() ? to : this.from(), to);
    }
  }

  private setRange(from: string, to: string): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { from, to },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
