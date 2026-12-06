import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { MandatoryConditionKind, ReferenceRunState } from '../../data-access/mandatory-conditions';

/**
 * Explains, read only, what a bug-fixing or refactoring attempt must satisfy whatever the rubric weighs.
 *
 * It sits above the rubric controls and changes none of them: the weights, criteria, presets and prompt
 * approval below stay exactly as they are, and the text says that scoring is additional to these conditions.
 * There is no switch on purpose, because no weight, preset, library profile or AI criterion can disable them.
 *
 * For refactoring it shows the thresholds the backend last reported (they live in `tests/refactoring.yml`)
 * and routes to the existing editor instead of offering a second form with its own unsaved state. It says
 * when no thresholds are known yet rather than guessing them. The state of the reference run is spelled out
 * in words, and a technical failure reads differently from a problem with the code.
 */
@Component({
  selector: 'app-mandatory-conditions-panel',
  imports: [GenericButton, GenericCallout, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-callout
      tone="info"
      [live]="false"
      [title]="'rubricAuthoring.mandatory.' + kind() + '.title' | t"
    >
      <p class="lead">{{ 'rubricAuthoring.mandatory.lead' | t }}</p>
      <ul class="conditions">
        <li>{{ 'rubricAuthoring.mandatory.' + kind() + '.condition1' | t }}</li>
        <li>{{ 'rubricAuthoring.mandatory.' + kind() + '.condition2' | t }}</li>
      </ul>
      <p>{{ 'rubricAuthoring.mandatory.cannotBeDisabled' | t }}</p>
      @if (referenceKey(); as key) {
        <p class="reference">
          <strong>{{ 'rubricAuthoring.mandatory.reference.label' | t }}</strong>
          {{ key | t }}
        </p>
      }
      @if (kind() === 'REFACTORING') {
        @if (hasThresholds()) {
          <p class="thresholds">
            {{ 'rubricAuthoring.mandatory.REFACTORING.thresholds' | t: thresholdParams() }}
          </p>
        } @else {
          <p class="thresholds">{{ 'rubricAuthoring.mandatory.REFACTORING.noThresholds' | t }}</p>
        }
        <generic-button action variant="secondary" size="sm" (click)="editPolicy.emit()">
          {{ 'rubricAuthoring.mandatory.REFACTORING.editPolicy' | t }}
        </generic-button>
      }
    </generic-callout>
  `,
  styleUrl: './mandatory-conditions-panel.component.css',
})
export class MandatoryConditionsPanelComponent {
  /** Which condition applies. */
  readonly kind = input.required<MandatoryConditionKind>();
  /** What is known of the reference run of the starter code. */
  readonly referenceRun = input<ReferenceRunState>('unknown');
  /** Minimum complexity improvement the backend last reported, in percent. */
  readonly minComplexityImprovementPct = input<number | null>(null);
  /** Maximum style regression the backend last reported, in percent. */
  readonly maxStyleRegressionPct = input<number | null>(null);
  /** Asks the page to open the existing policy editor. */
  readonly editPolicy = output<void>();

  /** Key of the sentence that spells out the reference run, or null when nothing is known. */
  readonly referenceKey = computed(() =>
    this.referenceRun() === 'unknown'
      ? null
      : `rubricAuthoring.mandatory.reference.${this.referenceRun()}`,
  );

  /** Values for the thresholds sentence; only read when both thresholds are known. */
  readonly thresholdParams = computed(() => ({
    improvement: this.minComplexityImprovementPct() ?? 0,
    regression: this.maxStyleRegressionPct() ?? 0,
  }));

  /** Whether both thresholds are known, so the summary can state them. */
  readonly hasThresholds = computed(
    () => this.minComplexityImprovementPct() !== null && this.maxStyleRegressionPct() !== null,
  );
}
