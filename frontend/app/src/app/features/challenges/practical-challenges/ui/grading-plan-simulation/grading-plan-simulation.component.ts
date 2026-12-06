import { DecimalPipe } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import {
  GradingPlanDocument,
  GradingPlanSimulationResponse,
  GradingPlanItem,
  PlanSimulationCaseInput,
  PlanSimulationItemInput,
} from '../../data-access/grading-plan.models';

interface EditableSimulationItem {
  readonly itemId: string;
  readonly state: 'EVALUATED' | 'NOT_APPLICABLE';
  readonly score: string;
}

interface EditableSimulationCase {
  readonly caseId: string;
  readonly label: string;
  readonly items: readonly EditableSimulationItem[];
}

const scoreDecimalPlaces = (value: string): number => {
  const [coefficient, exponentText] = value.toLowerCase().split('e');
  const exponent = Number(exponentText ?? 0);
  const fractionalDigits = coefficient.split('.')[1]?.length ?? 0;
  return Math.max(0, fractionalDigits - exponent);
};

/** Score every item of a new case starts with: the "Cerca del mínimo" student. */
export const INITIAL_SCORE = '60';

/** Step of the score slider of a system item; an AI item moves in whole points. */
export const SCORE_STEP = 0.1;
export const AI_SCORE_STEP = 1;

/**
 * Snaps a score to the slider step and drops the floating point noise of the arithmetic
 * (a 0.1 step lands on 79.80000000000001, which the backend refuses past 12 decimals).
 * Text that is not a number is returned as typed, so the validation can still name it.
 */
export function quantizeScore(value: string | number, step: number): string {
  const score = Number(value);
  if (String(value).trim() === '' || !Number.isFinite(score)) return String(value);
  const decimals = scoreDecimalPlaces(String(step));
  return String(Number((Math.round(score / step) * step).toFixed(decimals)));
}

/** Collects hypothetical scores and presents the calculator response without changing the draft. */
@Component({
  selector: 'app-grading-plan-simulation',
  imports: [
    DecimalPipe,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericSegmented,
    GenericSelect,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './grading-plan-simulation.component.html',
  // Two sheets so each stays under the per-stylesheet budget.
  styleUrls: ['./grading-plan-simulation.component.css', './grading-plan-simulation.results.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanSimulationComponent {
  readonly document = input.required<GradingPlanDocument>();
  readonly result = input<GradingPlanSimulationResponse | null>(null);
  readonly busy = input(false);
  readonly failed = input(false);
  readonly planValid = input(true);
  /** Shows the title and its help; off when a drawer already titles the simulation. */
  readonly showTitle = input(true);

  readonly simulate = output<readonly PlanSimulationCaseInput[]>();
  readonly invalidateResult = output<void>();

  private readonly i18n = inject(I18nPort);
  private nextCaseNumber = 1;
  readonly cases = signal<readonly EditableSimulationCase[]>([]);
  readonly activeCaseId = signal('case-1');
  readonly activeScenario = signal(INITIAL_SCORE);
  readonly activeCase = computed(
    () => this.cases().find(testCase => testCase.caseId === this.activeCaseId()) ?? this.cases()[0],
  );
  readonly caseOptions = computed<GenericSegmentedOption[]>(() =>
    this.cases().map((testCase, index) => ({ value: testCase.caseId, label: `${index + 1}` })),
  );
  readonly scoreScenarios = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '100', label: this.i18n.t('rubricAuthoring.gradingPlan.simulation.scenarioHigh') },
      {
        value: '60',
        label: this.i18n.t('rubricAuthoring.gradingPlan.simulation.scenarioBorderline'),
      },
      { value: '30', label: this.i18n.t('rubricAuthoring.gradingPlan.simulation.scenarioLow') },
    ];
  });
  readonly stateOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'EVALUATED',
        label: this.i18n.t('rubricAuthoring.gradingPlan.simulation.evaluated'),
      },
      {
        value: 'NOT_APPLICABLE',
        label: this.i18n.t('rubricAuthoring.gradingPlan.simulation.notApplicable'),
      },
    ];
  });
  readonly validationMessage = computed(() => {
    this.i18n.lang();
    const cases = this.cases();
    if (this.document().items.length === 0) {
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.noPlanItems');
    }
    if (!this.planValid()) {
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.fixPlanFirst');
    }
    if (cases.length < 1)
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.oneCaseRequired');
    for (const testCase of cases) {
      for (const entry of testCase.items) {
        if (entry.state !== 'EVALUATED') continue;
        const score = Number(entry.score);
        if (entry.score.trim() === '' || !Number.isFinite(score) || score < 0 || score > 100) {
          return this.i18n.t('rubricAuthoring.gradingPlan.simulation.scoreRange');
        }
        if (scoreDecimalPlaces(entry.score) > 12) {
          return this.i18n.t('rubricAuthoring.gradingPlan.simulation.scorePrecision');
        }
        const planItem = this.document().items.find(item => item.itemId === entry.itemId);
        if (planItem?.source === 'NON_DETERMINISTIC' && !Number.isInteger(score)) {
          return this.i18n.t('rubricAuthoring.gradingPlan.simulation.aiInteger');
        }
      }
    }
    return '';
  });
  readonly canAddCase = computed(() => this.cases().length < 20 && !this.busy());
  readonly canRun = computed(
    () =>
      this.document().items.length > 0 &&
      this.cases().length > 0 &&
      !this.validationMessage() &&
      !this.busy(),
  );

  constructor() {
    effect(() => {
      const items = this.document().items;
      untracked(() => this.syncCases(items));
    });
  }

  itemLabel(item: GradingPlanItem): string {
    this.i18n.lang();
    const dimensionId = item.refId.toLowerCase();
    if (
      item.refType === 'DIMENSION' ||
      dimensionId === 'correctness' ||
      dimensionId === 'complexity' ||
      dimensionId === 'style'
    ) {
      return this.i18n.t(`rubricAuthoring.dimensions.${dimensionId}`);
    }
    return item.configuration.label.trim() || item.refId;
  }

  planItemLabel(itemId: string): string {
    const item = this.document().items.find(candidate => candidate.itemId === itemId);
    return item ? this.itemLabel(item) : itemId;
  }

  /** Reuses the plan sidebar's stable item-tone order for simulation contribution segments. */
  toneOf(itemId: string): number {
    return (
      Math.max(
        0,
        this.document().items.findIndex(item => item.itemId === itemId),
      ) % 9
    );
  }

  /**
   * Width (in % of the track) of each contribution segment, on the same 0-100 scale as the
   * threshold marker. Each width is clamped so the cumulative total never exceeds 100.
   */
  contributionWidths(
    items: readonly { itemId: string; contribution: number | null }[],
  ): ReadonlyMap<string, number> {
    const widths = new Map<string, number>();
    let used = 0;
    for (const row of items) {
      if (row.contribution === null || row.contribution <= 0) continue;
      const width = Math.min(row.contribution, 100 - used);
      widths.set(row.itemId, width);
      used += width;
    }
    return widths;
  }

  scoreError(item: GradingPlanItem, rawScore: string): string {
    if (rawScore.trim() === '')
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.scoreRequired');
    const score = Number(rawScore);
    if (!Number.isFinite(score) || score < 0 || score > 100) {
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.scoreRange');
    }
    if (scoreDecimalPlaces(rawScore) > 12) {
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.scorePrecision');
    }
    if (item.source === 'NON_DETERMINISTIC' && !Number.isInteger(score)) {
      return this.i18n.t('rubricAuthoring.gradingPlan.simulation.aiInteger');
    }
    return '';
  }

  addCase(): void {
    if (!this.canAddCase()) return;
    const document = this.document();
    const testCase = this.createCase(document.items);
    this.cases.update(current => [...current, testCase]);
    this.activeCaseId.set(testCase.caseId);
    this.activeScenario.set(INITIAL_SCORE);
    this.invalidateResult.emit();
  }

  removeCase(caseId: string): void {
    if (this.busy() || this.cases().length <= 1) return;
    this.cases.update(current => current.filter(testCase => testCase.caseId !== caseId));
    if (this.activeCaseId() === caseId) this.activeCaseId.set(this.cases()[0]?.caseId ?? '');
    this.invalidateResult.emit();
  }

  selectCase(caseId: string): void {
    const selected = this.cases().find(testCase => testCase.caseId === caseId);
    if (!selected) return;
    this.activeCaseId.set(caseId);
    const scores = new Set(selected.items.map(entry => entry.score));
    this.activeScenario.set(
      scores.size === 1 && ['100', '60', '30'].includes(selected.items[0]?.score ?? '')
        ? (selected.items[0]?.score ?? '')
        : '',
    );
  }

  applyScenario(score: number): void {
    const testCase = this.activeCase();
    if (!testCase || this.busy()) return;
    this.activeScenario.set(['100', '60', '30'].includes(String(score)) ? String(score) : '');
    this.cases.update(current =>
      current.map(candidate =>
        candidate.caseId === testCase.caseId
          ? {
              ...candidate,
              items: candidate.items.map(entry => ({
                ...entry,
                state: 'EVALUATED',
                score: String(score),
              })),
            }
          : candidate,
      ),
    );
    this.invalidateResult.emit();
  }

  chooseScenario(score: string): void {
    if (!['100', '60', '30'].includes(score)) return;
    this.activeScenario.set(score);
    this.applyScenario(Number(score));
  }

  resetActiveCase(): void {
    this.activeScenario.set(INITIAL_SCORE);
    this.applyScenario(Number(INITIAL_SCORE));
  }

  setActiveScore(itemId: string, score: string): void {
    const testCase = this.activeCase();
    if (testCase) {
      this.activeScenario.set('');
      const source = this.document().items.find(item => item.itemId === itemId)?.source;
      const step = source === 'NON_DETERMINISTIC' ? AI_SCORE_STEP : SCORE_STEP;
      this.changeScore(testCase.caseId, itemId, quantizeScore(score, step));
    }
  }

  setActiveState(itemId: string, state: string): void {
    const testCase = this.activeCase();
    if (testCase) {
      this.activeScenario.set('');
      this.changeState(testCase.caseId, itemId, state);
    }
  }

  changeLabel(caseId: string, label: string): void {
    this.cases.update(current =>
      current.map(testCase => (testCase.caseId === caseId ? { ...testCase, label } : testCase)),
    );
    this.invalidateResult.emit();
  }

  changeState(caseId: string, itemId: string, state: string): void {
    if (state !== 'EVALUATED' && state !== 'NOT_APPLICABLE') return;
    this.updateItem(caseId, itemId, entry => ({ ...entry, state }));
  }

  changeScore(caseId: string, itemId: string, score: string): void {
    this.updateItem(caseId, itemId, entry => ({ ...entry, score }));
  }

  itemOf(testCase: EditableSimulationCase, itemId: string): EditableSimulationItem | undefined {
    return testCase.items.find(entry => entry.itemId === itemId);
  }

  run(): void {
    if (!this.canRun()) return;
    const cases = this.cases().map(testCase => ({
      caseId: testCase.caseId,
      label: testCase.label.trim() || undefined,
      items: testCase.items.map(entry => {
        const item: PlanSimulationItemInput =
          entry.state === 'NOT_APPLICABLE'
            ? { itemId: entry.itemId, state: entry.state }
            : { itemId: entry.itemId, state: entry.state, score: Number(entry.score) };
        return item;
      }),
    }));
    this.simulate.emit(cases);
  }

  resultReason(reason: string): string {
    const key: Record<string, string> = {
      PASSED: 'passed',
      BELOW_THRESHOLD: 'belowThreshold',
      MINIMUM_NOT_MET: 'minimumNotMet',
      BELOW_THRESHOLD_AND_MINIMUM_NOT_MET: 'combinedFailure',
      ALL_NOT_APPLICABLE: 'allNotApplicable',
    };
    return this.i18n.t(`rubricAuthoring.gradingPlan.simulation.reason.${key[reason] ?? 'unknown'}`);
  }

  private updateItem(
    caseId: string,
    itemId: string,
    change: (entry: EditableSimulationItem) => EditableSimulationItem,
  ): void {
    this.cases.update(current =>
      current.map(testCase =>
        testCase.caseId === caseId
          ? {
              ...testCase,
              items: testCase.items.map(entry => (entry.itemId === itemId ? change(entry) : entry)),
            }
          : testCase,
      ),
    );
    this.invalidateResult.emit();
  }

  private syncCases(items: readonly GradingPlanItem[]): void {
    this.cases.update(current => {
      if (current.length === 0) return [this.createCase(items)];
      return current.map(testCase => ({
        ...testCase,
        items: items.map(item => {
          const existing = testCase.items.find(entry => entry.itemId === item.itemId);
          return (
            existing ?? { itemId: item.itemId, state: 'EVALUATED' as const, score: INITIAL_SCORE }
          );
        }),
      }));
    });
    if (!this.cases().some(testCase => testCase.caseId === this.activeCaseId())) {
      this.activeCaseId.set(this.cases()[0]?.caseId ?? '');
    }
  }

  private createCase(items: readonly GradingPlanItem[]): EditableSimulationCase {
    const number = this.nextCaseNumber++;
    return {
      caseId: `case-${number}`,
      label: this.i18n.t('rubricAuthoring.gradingPlan.simulation.caseDefault', { number }),
      items: items.map(item => ({ itemId: item.itemId, state: 'EVALUATED', score: INITIAL_SCORE })),
    };
  }
}
