import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import type { EChartsOption } from 'echarts';

import type { GenericTimeChartSelection } from '@2026-p4-fe/ui';

/** Keeps domain/authorization tests independent of the separately verified SVG renderer. */
@Component({
  selector: 'generic-time-chart',
  template: '',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvidenceTimeChartStub {
  readonly options = input.required<EChartsOption>();
  readonly caption = input.required<string>();
  readonly description = input.required<string>();
  readonly syncGroup = input('');
  readonly pointSelected = output<GenericTimeChartSelection>();
}
