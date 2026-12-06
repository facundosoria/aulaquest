import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDataList,
  GenericSkeleton,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  RefactoringEvidenceView,
  RefactoringMetricKey,
} from '../../data-access/attempt-feedback.rules';

interface MetricItem {
  readonly key: string;
  readonly label: string;
  readonly value: string;
}

const KEY = 'practicalReview.refactoring';

const METRIC_LABEL_KEYS: Readonly<Record<RefactoringMetricKey, string>> = {
  complexityScore: `${KEY}.metrics.complexityScore`,
  styleScore: `${KEY}.metrics.styleScore`,
  cyclomaticComplexity: `${KEY}.metrics.cyclomaticComplexity`,
  maxNestingDepth: `${KEY}.metrics.maxNestingDepth`,
  complexityIssueCount: `${KEY}.metrics.complexityIssueCount`,
  styleIssueCount: `${KEY}.metrics.styleIssueCount`,
};

/**
 * Refactoring correction of a reviewed attempt: the behavior gate, the maintainability gate and
 * the frozen/delta metrics the backend compared against the pinned baseline. The page owns the
 * read, its loading and its failure; this component only presents them.
 */
@Component({
  selector: 'app-refactoring-evidence',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDataList,
    GenericSkeleton,
    GenericText,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './refactoring-evidence.component.html',
  styleUrl: './refactoring-evidence.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RefactoringEvidenceComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  readonly evidence = input<RefactoringEvidenceView | null>(null);
  readonly loading = input(false);
  readonly error = input(false);
  readonly showAudit = input(false);
  /** Whether the published grade is the LLM one: its gates cap nothing, unlike the internal one. */
  readonly llmGraded = input(false);

  readonly retry = output<void>();

  readonly behaviorTextKey = computed(() => {
    const preserved = this.evidence()?.behavior?.preserved;
    return preserved === true
      ? `${KEY}.behavior.preserved`
      : preserved === false
        ? `${KEY}.behavior.broken`
        : `${KEY}.behavior.unknown`;
  });

  readonly behaviorTone = computed<'success' | 'danger' | 'neutral'>(() => {
    const preserved = this.evidence()?.behavior?.preserved;
    return preserved === true ? 'success' : preserved === false ? 'danger' : 'neutral';
  });

  readonly behaviorTests = computed<string | null>(() => {
    this.i18n.lang();
    const behavior = this.evidence()?.behavior;
    const passed = behavior?.testsPassed ?? null;
    const total = behavior?.testsTotal ?? null;
    if (passed === null || total === null) return null;
    return this.i18n.t(`${KEY}.behavior.tests`, { passed, total });
  });

  readonly maintainabilityTone = computed<'success' | 'gold' | 'danger' | 'neutral'>(() => {
    const improved = this.evidence()?.maintainability?.improved;
    if (improved === true) return 'success';
    if (improved === false) return this.llmGraded() ? 'gold' : 'danger';
    return 'neutral';
  });

  readonly maintainabilityLabelKey = computed(() => {
    const improved = this.evidence()?.maintainability?.improved;
    return improved === true
      ? `${KEY}.maintainability.improved`
      : improved === false
        ? `${KEY}.maintainability.notImproved`
        : `${KEY}.maintainability.unknown`;
  });

  readonly baselineItems = computed<MetricItem[]>(() => this.metricItems('baseline'));
  readonly submittedItems = computed<MetricItem[]>(() => this.metricItems('submitted'));

  readonly deltaItems = computed<MetricItem[]>(() => {
    this.i18n.lang();
    const maintainability = this.evidence()?.maintainability;
    return [
      {
        key: 'complexity-improvement',
        label: this.i18n.t(`${KEY}.metrics.complexityImprovement`),
        value: this.formatDelta(
          maintainability?.complexityImprovementPct ?? null,
          maintainability?.minComplexityImprovementPct ?? null,
          `${KEY}.metrics.minimum`,
        ),
      },
      {
        key: 'style-regression',
        label: this.i18n.t(`${KEY}.metrics.styleRegression`),
        value: this.formatDelta(
          maintainability?.styleRegressionPct ?? null,
          maintainability?.maxStyleRegressionPct ?? null,
          `${KEY}.metrics.maximum`,
        ),
      },
    ];
  });

  readonly auditItems = computed<MetricItem[]>(() => {
    this.i18n.lang();
    const evidence = this.evidence();
    if (!evidence) return [];
    const items: MetricItem[] = [];
    if (evidence.policyVersion !== null) {
      items.push({
        key: 'policy-version',
        label: this.i18n.t(`${KEY}.audit.policyVersion`),
        value: String(evidence.policyVersion),
      });
    }
    if (evidence.testsSha) {
      items.push({
        key: 'tests-sha',
        label: this.i18n.t(`${KEY}.audit.testsSha`),
        value: evidence.testsSha.slice(0, 7),
      });
    }
    return items;
  });

  private metricItems(column: 'baseline' | 'submitted'): MetricItem[] {
    this.i18n.lang();
    const rows = this.evidence()?.maintainability?.rows ?? [];
    return rows.map(row => ({
      key: `${column}-${row.key}`,
      label: this.i18n.t(METRIC_LABEL_KEYS[row.key]),
      value: this.formatMetric(row[column]),
    }));
  }

  private formatMetric(value: number | null): string {
    if (value === null) return this.i18n.t(`${KEY}.metrics.unavailable`);
    return this.formatDecimal(value, Number.isInteger(value) ? 0 : 1);
  }

  private formatDelta(
    value: number | null,
    threshold: number | null,
    thresholdLabel: string,
  ): string {
    if (value === null) return this.i18n.t(`${KEY}.metrics.unavailable`);
    const percentage = `${this.formatDecimal(value, 2)} %`;
    if (threshold === null) return percentage;
    const comparison = this.i18n.t(thresholdLabel, {
      value: this.formatDecimal(threshold, Number.isInteger(threshold) ? 0 : 2),
    });
    return `${percentage} (${comparison})`;
  }

  private formatDecimal(value: number, digits: number): string {
    return this.regional.number(value, `1.${digits}-${digits}`);
  }
}
