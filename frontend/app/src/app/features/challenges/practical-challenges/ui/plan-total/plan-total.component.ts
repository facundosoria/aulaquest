import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../core/format';

/** Weight the plan must add up to. */
const PLAN_TOTAL = 100;

/**
 * Total weight assigned in the plan. It always shows the number and says in words how much is
 * missing or over (never color alone), and offers to scale the weights to 100 when it can.
 */
@Component({
  selector: 'app-plan-total',
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  template: `
    <div class="total" [attr.data-state]="balanced() ? 'ok' : 'bad'">
      <span>{{ 'rubricAuthoring.plan.assigned' | t }}</span>
      <span class="total-value">
        <generic-icon [name]="balanced() ? 'check' : 'alert'" [size]="14" />
        <strong>
          {{ 'rubricAuthoring.plan.assignedValue' | t: { total: format()(total()) } }}
        </strong>
      </span>
    </div>
    <div class="fix" role="status">
      @if (!balanced()) {
        <span class="fix-text">
          {{
            (difference() > 0 ? 'rubricAuthoring.plan.over' : 'rubricAuthoring.plan.under')
              | t: { n: format()(amount()) }
          }}
        </span>
        @if (adjustable() && total() > 0) {
          <button genericButton variant="quiet" size="sm" type="button" (click)="adjust.emit()">
            {{ 'rubricAuthoring.plan.adjust' | t }}
          </button>
        }
      }
    </div>
  `,
  styleUrl: './plan-total.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlanTotalComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  /** Writes a percentage with the separators of the active language ("63,64" in Spanish). */
  readonly format = computed(() => {
    return (value: number): string => this.regionalFormat.number(value, '1.0-2');
  });

  /** Sum of the weights assigned so far. */
  readonly total = input.required<number>();
  /** Whether the weights can be scaled to 100 from here. */
  readonly adjustable = input(false);
  /** Asks the host to scale the weights so they add up to 100. */
  readonly adjust = output<void>();

  readonly difference = computed(() => this.total() - PLAN_TOTAL);
  readonly balanced = computed(() => this.difference() === 0);
  /** Distance to 100, rounded to the two decimals the weights carry. */
  readonly amount = computed(() => Math.round(Math.abs(this.difference()) * 100) / 100);
}
