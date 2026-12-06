import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { MarketBenefit } from '../../data-access/market-benefit';
import { ItemArtComponent } from '../item-art/item-art.component';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';

/**
 * Presentational component that renders a marketplace benefit (catalog item or external reward)
 * for collaborative goals and auctions across card, row, and detail views.
 */
@Component({
  selector: 'app-market-benefit',
  imports: [GenericBadge, ItemArtComponent, ItemIcon3dComponent],
  template: `
    @if (benefit(); as b) {
      <div class="benefit" [class]="'is-' + layout()">
        @if (b.type === 'ITEM') {
          <div class="item-benefit">
            @if (showArt() && layout() !== 'inline') {
              <div class="art" aria-hidden="true">
                @if (use3d()) {
                  <app-item-icon-3d
                    [kind]="b.itemKind"
                    [tier]="b.itemIcon.shape"
                    [variant]="b.itemIcon.variant"
                    [size]="computedIconSize()"
                  />
                } @else {
                  <app-item-art
                    [kind]="b.itemKind"
                    [tier]="b.itemIcon.shape"
                    [color]="b.itemIcon.variant"
                    [size]="computedIconSize()"
                  />
                }
              </div>
            }
            <div class="info" [attr.title]="inlineTitle()">
              <span class="name">{{ b.name }}</span>
              @if (b.summary) {
                <span class="summary">{{ b.summary }}</span>
              }
              @if (b.description && layout() !== 'inline') {
                <p class="description">{{ b.description }}</p>
              }
              @if (layout() === 'detail' && b.lines.length > 0) {
                <dl class="config-list">
                  @for (line of b.lines; track line.label) {
                    <div class="config-item">
                      <dt class="config-label">{{ line.label }}</dt>
                      <dd class="config-value">{{ line.value }}</dd>
                    </div>
                  }
                </dl>
              }
            </div>
          </div>
        } @else if (b.type === 'EXTERNAL') {
          <div class="external-benefit">
            @if (showArt() && layout() !== 'inline') {
              <div class="art" aria-hidden="true">
                <app-item-art [kind]="b.icon" [size]="computedIconSize()" />
              </div>
            }
            <div class="info" [attr.title]="inlineTitle()">
              <div class="badge-row">
                <generic-badge tone="gold" appearance="soft" size="sm">
                  {{ b.badgeLabel }}
                </generic-badge>
              </div>
              <span class="name">{{ b.title }}</span>
              @if (b.description && layout() !== 'inline') {
                <p class="description">{{ b.description }}</p>
              }
            </div>
          </div>
        }
      </div>
    }
  `,
  styleUrl: './market-benefit.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarketBenefitComponent {
  readonly benefit = input<MarketBenefit | null | undefined>();
  /** `inline` is one line (no art, no description) for dense list rows. */
  readonly layout = input<'card' | 'row' | 'detail' | 'inline'>('card');
  /** false hides the art when the host already shows the reward icon. */
  readonly showArt = input(true);
  readonly use3d = input(false);
  readonly iconSize = input<number | undefined>(undefined);

  /** Full text of the `inline` layout, as the native tooltip for when the line is cut. */
  protected readonly inlineTitle = computed(() => {
    const b = this.benefit();
    if (this.layout() !== 'inline' || !b) return null;
    return b.type === 'ITEM' ? [b.name, b.summary].filter(Boolean).join(' · ') : b.title;
  });

  protected readonly computedIconSize = computed(() => {
    const custom = this.iconSize();
    if (custom) return custom;
    switch (this.layout()) {
      case 'detail':
        return this.use3d() ? 72 : 48;
      case 'row':
        return 32;
      default:
        return 36;
    }
  });
}
