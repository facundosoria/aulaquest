import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButtonStyle, GenericIcon, type GenericIconName } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

export interface GraphOverviewCounts {
  readonly nodes: number;
  readonly relations: number;
  readonly sections: number;
}

export interface GraphOverviewReviewItem {
  readonly id: string;
  readonly kind: 'section' | 'node';
  readonly name: string;
  /** `empty`: a section without nodes; `unconnected`: a node with no relation. */
  readonly reason: 'empty' | 'unconnected';
}

/** Pairs a how-to sentence with its icon. */
export const OVERVIEW_HOWTO: readonly { icon: GenericIconName; key: string }[] = [
  { icon: 'link', key: 'graphEditor.overview.howto.relate' },
  { icon: 'arrow-right', key: 'graphEditor.overview.howto.dropEmpty' },
  { icon: 'plus', key: 'graphEditor.overview.howto.add' },
  { icon: 'sort', key: 'graphEditor.overview.howto.move' },
];

/** Inspector content while nothing is selected: the map at a glance, what to review, how it works. */
@Component({
  selector: 'app-graph-overview-panel',
  imports: [GenericButtonStyle, GenericIcon, TPipe],
  templateUrl: './graph-overview-panel.component.html',
  styleUrl: './graph-overview-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GraphOverviewPanelComponent {
  /** «Roadmap · Commission». */
  readonly kicker = input('');
  /** Course name. */
  readonly heading = input('');
  readonly counts = input.required<GraphOverviewCounts>();
  readonly reviewItems = input.required<readonly GraphOverviewReviewItem[]>();
  /** «Agregar» on an empty section, «Ver» on an unconnected node. */
  readonly reviewItemSelected = output<Pick<GraphOverviewReviewItem, 'id' | 'kind'>>();
  readonly reviewItemAdd = output<string>();

  protected readonly howto = OVERVIEW_HOWTO;
}
