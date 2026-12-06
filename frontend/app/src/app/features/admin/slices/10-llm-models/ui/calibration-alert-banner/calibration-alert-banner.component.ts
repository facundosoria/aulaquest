import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { injectVerdictView } from '../../data-access/calibration-verdict-view';
import { CalibrationVerdictView } from '../../data-access/calibration-verdict.models';

// The task was planned as an "automatic switch" banner, but llm-service never activates a model
// on its own (T07 contract: activation is always explicit). So the banner raises the out of
// tolerance verdict and hands the switch to the admin, who confirms it in the switch modal.
/**
 * Banner shown while the active evaluator is out of tolerance (#284). It says which PAR-14 limit
 * was crossed and offers to review the reserve models; nothing is switched without the admin.
 */
@Component({
  selector: 'app-calibration-alert-banner',
  imports: [GenericButton, GenericCallout, TPipe],
  template: `
    @if (visible()) {
      <!-- Empty kit title: its default "Error" fails WCAG AA contrast on the dark theme. -->
      <generic-callout tone="danger" [title]="''">
        <p role="alert">
          <strong>{{ 'admin.calibration.verdict.outOfToleranceTitle' | t }}</strong>
          {{ details() }}
        </p>
        <generic-button variant="ghost" size="sm" (click)="reviewReserves.emit()">
          {{ 'admin.calibration.verdict.reviewReserves' | t }}
        </generic-button>
      </generic-callout>
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationAlertBannerComponent {
  private readonly i18n = inject(I18nPort);

  /** Verdict of the last run of the active evaluator. */
  readonly view = input.required<CalibrationVerdictView>();

  /** Emits when the admin asks to see the models a switch can go to. */
  readonly reviewReserves = output<void>();

  /** The verdict in the active language and SYS-04 number format. */
  private readonly resolvedView = injectVerdictView(this.view);

  readonly visible = computed(() => this.resolvedView().verdict === 'OUT_OF_TOLERANCE');

  /**
   * What follows the title: "Error promedio: 6,2 puntos (máximo 5 puntos)." for each crossed
   * limit, then what the admin can do. Each sentence comes whole from the dictionary, so a
   * translation can reorder it, and a verdict without measures leaves no double space.
   */
  readonly details = computed(() => {
    const crossed = this.resolvedView()
      .measures.filter(measure => measure.exceeded)
      .map(measure =>
        this.i18n.t('admin.calibration.verdict.crossedLimit', {
          label: measure.label,
          value: measure.value,
          limit: measure.limit,
        }),
      );
    return [...crossed, this.i18n.t('admin.calibration.verdict.outOfToleranceBody')].join(' ');
  });
}
