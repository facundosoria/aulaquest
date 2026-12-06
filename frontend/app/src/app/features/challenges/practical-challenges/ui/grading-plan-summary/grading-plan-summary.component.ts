import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericInput,
  GenericStatusIcon,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import { PERCENT_FIELD, decimalSeparator, numericText } from '../../data-access/numeric-field';
import { NumericFieldDirective } from '../numeric-field/numeric-field.directive';
import { PlanTotalComponent } from '../plan-total/plan-total.component';
import {
  RubricSplitSummaryComponent,
  SplitPart,
} from '../rubric-split-summary/rubric-split-summary.component';

/** One line of "Antes de guardar". */
export interface SummaryCheck {
  readonly id: string;
  readonly tone: 'success' | 'warning' | 'danger' | 'neutral';
  readonly label: string;
  readonly value: string;
}

/** A problem to fix, with the place it belongs to; `target` is the row it jumps to, if any. */
export interface SummaryIssue {
  readonly where: string;
  readonly text: string;
  readonly target: string | null;
}

/**
 * Right column of the grading plan: the passing grade, how the grade is split (bar, legend, total
 * and the "keep at 100 %" switch), what is still missing before saving, what saving does, the
 * simulation and the advanced options. Presentational.
 */
@Component({
  selector: 'app-grading-plan-summary',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericInput,
    GenericStatusIcon,
    GenericSwitch,
    NumericFieldDirective,
    PlanTotalComponent,
    RubricSplitSummaryComponent,
    TPipe,
  ],
  template: `
    <aside class="side" [attr.aria-label]="'rubricAuthoring.gradingPlan.summary.title' | t">
      <section class="block">
        <div class="title">
          <h2>{{ 'rubricAuthoring.gradingPlan.summary.title' | t }}</h2>
        </div>
        <div class="pass">
          <div>
            <h3>{{ 'rubricAuthoring.plan.approveTitle' | t }}</h3>
            <span>{{ 'rubricAuthoring.gradingPlan.summary.passHint' | t }}</span>
          </div>
          <generic-input
            class="number"
            inputmode="decimal"
            unit="%"
            labelHidden
            [label]="'rubricAuthoring.gradingPlan.threshold.label' | t"
            [chars]="5"
            [value]="thresholdText()"
            [error]="thresholdError()"
            [disabled]="disabled()"
            [appNumericField]="percentRule"
            [appNumericFieldFallback]="thresholdFallback()"
            (numericCommit)="commitThreshold($event)"
          />
        </div>
      </section>

      <section class="block">
        <h3>{{ 'rubricAuthoring.gradingPlan.summary.split' | t }}</h3>
        @if (parts().length > 0) {
          <app-rubric-split-summary
            palette="plan"
            [interactive]="true"
            [heading]="false"
            [parts]="parts()"
            [legend]="legend()"
            (pick)="jump.emit($event)"
          />
          <app-plan-total [total]="total()" [adjustable]="!disabled()" (adjust)="adjust.emit()" />
          @if (autoBalance() && total() !== 100) {
            <p class="note">{{ 'rubricAuthoring.gradingPlan.summary.autoBalanceNote' | t }}</p>
          }
          <generic-switch
            [label]="'rubricAuthoring.gradingPlan.summary.autoBalance' | t"
            [hint]="'rubricAuthoring.gradingPlan.summary.autoBalanceHint' | t"
            [disabled]="disabled()"
            [(checked)]="autoBalance"
          />
        } @else {
          <p class="note">{{ 'rubricAuthoring.gradingPlan.summary.nothingToSplit' | t }}</p>
        }
      </section>

      <section class="block">
        <h3>{{ 'rubricAuthoring.gradingPlan.summary.beforeSave' | t }}</h3>
        <ul class="checks">
          @for (check of checks(); track check.id) {
            <li>
              <generic-status-icon [tone]="check.tone" [size]="18" />
              <span>
                <strong>{{ check.label }}:</strong>
                {{ check.value }}
              </span>
            </li>
          }
        </ul>
        @if (issues().length > 0) {
          <ul class="issues" [attr.aria-label]="'rubricAuthoring.validation.summaryTitle' | t">
            @for (issue of issues(); track $index) {
              <li>
                @if (issue.target) {
                  <button
                    genericButton
                    variant="link"
                    size="sm"
                    type="button"
                    class="issue-pick"
                    (click)="jump.emit(issue.target)"
                  >
                    @if (issue.where) {
                      <strong>{{ issue.where }}:</strong>
                    }
                    {{ issue.text }}
                  </button>
                } @else {
                  @if (issue.where) {
                    <strong>{{ issue.where }}:</strong>
                  }
                  {{ issue.text }}
                }
              </li>
            }
          </ul>
        }
        <p class="status" aria-live="polite">{{ status() }}</p>
        @if (promptAction()) {
          <generic-button variant="secondary" size="sm" (click)="openPrompt.emit()">
            {{ 'rubricAuthoring.gradingPlan.prompt.review' | t }}
          </generic-button>
        }
        @if (saveSentence()) {
          <div class="saves">
            <h3>{{ 'rubricAuthoring.gradingPlan.publish.title' | t }}</h3>
            <p>{{ saveSentence() }}</p>
          </div>
        }
        <generic-button
          variant="secondary"
          icon="eye"
          [block]="true"
          [disabled]="!canSimulate()"
          (click)="simulate.emit()"
        >
          {{ 'rubricAuthoring.gradingPlan.summary.simulate' | t }}
        </generic-button>
      </section>

      <section class="block">
        <generic-switch
          [label]="'rubricAuthoring.gradingPlan.summary.advanced' | t"
          [hint]="'rubricAuthoring.gradingPlan.summary.advancedHint' | t"
          [(checked)]="advanced"
        />
      </section>
    </aside>
  `,
  styleUrl: './grading-plan-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingPlanSummaryComponent {
  /** The passing grade of the plan; NaN while the field holds no number. */
  readonly threshold = input.required<number>();
  readonly thresholdError = input('');
  readonly disabled = input(false);
  /** One segment per item, in plan order. */
  readonly parts = input<readonly SplitPart[]>([]);
  /** Rows of the legend: the quality group and, while it is open, its members. */
  readonly legend = input<readonly SplitPart[] | null>(null);
  /** Sum of the weights. */
  readonly total = input(0);
  readonly checks = input<readonly SummaryCheck[]>([]);
  readonly issues = input<readonly SummaryIssue[]>([]);
  /** Polite live sentence about the problems to fix. */
  readonly status = input('');
  /** What saving does now; empty when there is nothing to say. */
  readonly saveSentence = input('');
  readonly canSimulate = input(false);
  /** A saved prompt waits for the teacher: the checklist offers to review it. */
  readonly promptAction = input(false);
  /** Keep the total at 100 when a weight moves. */
  readonly autoBalance = model(true);
  /** Show the advanced options (priority) of every row. */
  readonly advanced = model(false);

  readonly thresholdChange = output<number>();
  /** A legend name or an issue was picked: the key of its row. */
  readonly jump = output<string>();
  readonly adjust = output<void>();
  readonly simulate = output<void>();
  readonly openPrompt = output<void>();

  protected readonly percentRule = PERCENT_FIELD;
  private readonly i18n = inject(I18nPort);
  protected readonly thresholdText = computed(() =>
    numericText(this.threshold(), decimalSeparator(this.i18n.locale())),
  );
  protected readonly thresholdFallback = computed(() =>
    Number.isNaN(this.threshold()) ? null : this.threshold(),
  );

  protected commitThreshold(value: number | null): void {
    if (value !== null && value !== this.threshold()) this.thresholdChange.emit(value);
  }
}
