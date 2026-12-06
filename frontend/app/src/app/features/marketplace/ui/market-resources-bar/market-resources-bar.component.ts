import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericCard, GenericItemIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** The student's resources in one slim bar: lives, shields and items. */
@Component({
  selector: 'app-market-resources-bar',
  imports: [GenericCard, GenericItemIcon, TPipe],
  template: `
    <generic-card padding="sm">
      <dl class="kpis" [attr.aria-label]="'marketplace.resources.summary' | t">
        <div class="kpi">
          <generic-item-icon kind="heart" [size]="28" />
          <dt>{{ 'marketplace.resources.lives' | t }}</dt>
          <dd class="tpi-num lives">
            {{ lives() }}
            <span class="of">/{{ maxLives() }}</span>
          </dd>
        </div>
        <div class="kpi">
          <generic-item-icon kind="shield" [size]="28" />
          <dt>{{ 'marketplace.resources.shields' | t }}</dt>
          <dd class="tpi-num shields">{{ shields() }}</dd>
        </div>
        <div class="kpi">
          <generic-item-icon kind="chest" [size]="28" />
          <dt>{{ 'marketplace.resources.items' | t }}</dt>
          <dd class="tpi-num items">{{ items() }}</dd>
        </div>
      </dl>
    </generic-card>
  `,
  styleUrl: './market-resources-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketResourcesBarComponent {
  readonly lives = input.required<number>();
  readonly maxLives = input.required<number>();
  readonly shields = input.required<number>();
  readonly items = input.required<number>();
}
