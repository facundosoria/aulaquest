import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericCallout, GenericTable, GenericTableColumn } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { EffectSide, EffectView } from '../../data-access/calibration-effect-view';

/**
 * What the teacher's package (skills, instructions and rules) does to the evaluator: the same
 * cases evaluated with and without it, and how far each is from her reference. A package that
 * changes nothing or moves the evaluator away is warned about, but never blocks the activation.
 */
@Component({
  selector: 'app-effect-summary',
  imports: [GenericCallout, GenericTable, TPipe],
  templateUrl: './effect-summary.component.html',
  styleUrl: './effect-summary.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EffectSummaryComponent {
  private readonly i18n = inject(I18nPort);

  readonly effect = input.required<EffectView>();

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'who', header: '' },
      { key: 'distance', header: this.i18n.t('calibrationFlow.effect.distance'), align: 'right' },
      {
        key: 'agreement',
        header: this.i18n.t('calibrationFlow.effect.agreement'),
        align: 'right',
      },
    ];
  });

  protected readonly rows = computed(() => {
    this.i18n.lang();
    const { withPackage, withoutPackage } = this.effect();
    return [
      { id: 'with', who: this.i18n.t('calibrationFlow.effect.with'), ...this.numbers(withPackage) },
      {
        id: 'without',
        who: this.i18n.t('calibrationFlow.effect.without'),
        ...this.numbers(withoutPackage),
      },
    ];
  });

  private numbers(side: EffectSide): { distance: string; agreement: string } {
    return {
      distance: this.points(side.distance),
      agreement: side.agreementPercent === null ? '—' : `${side.agreementPercent} %`,
    };
  }

  /** @returns a distance as points, with at most one decimal */
  private points(value: number): string {
    const count = new Intl.NumberFormat(this.i18n.locale(), { maximumFractionDigits: 1 }).format(
      value,
    );
    return this.i18n.t(`calibrationFlow.history.points.${count === '1' ? 'one' : 'many'}`, {
      count,
    });
  }

  /** @returns the gain (or loss) in points, without sign: the verdict says which one it is */
  protected gain(): string {
    return this.points(Math.abs(this.effect().gain));
  }
}
