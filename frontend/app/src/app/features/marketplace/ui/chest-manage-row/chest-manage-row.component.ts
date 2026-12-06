import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  CurrentButtonVariant,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericItemIcon,
  Tone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { chestPrizeCountText } from '../../data-access/chest-count.text';
import { chestIconOf } from '../../data-access/chest-icon';
import { chestPrizeIcons } from '../../data-access/chest-prize-icons';
import {
  ChestAction,
  ChestCommand,
  chestActionItems,
} from '../../data-access/chest-manage-display';
import { ChestResponse, ChestStatus } from '../../data-access/chest.models';
import {
  chestWarningCount,
  chestWarningCountText,
  chestWarningTexts,
} from '../../data-access/chest-warning.text';
import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { ItemArtComponent } from '../item-art/item-art.component';

const STATUS_TONES: Readonly<Record<ChestStatus, Tone>> = {
  DRAFT: 'neutral',
  PUBLISHED: 'success',
  DEACTIVATED: 'danger',
};

const ROW_VARIANTS: Readonly<Record<ChestAction, CurrentButtonVariant>> = {
  viewDetail: 'ghost',
  publish: 'primary',
  edit: 'secondary',
  discardDraft: 'danger',
  deactivate: 'danger',
  reactivate: 'primary',
};

/**
 * Presentational row representing a single course chest in the professor listing (US-12002).
 */
@Component({
  selector: 'app-chest-manage-row',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericItemIcon,
    TPipe,
    ItemArtComponent,
  ],
  template: `
    <article class="chest-row tpi-card tpi-studs" [attr.data-status]="chest().status">
      <div class="art">
        <app-item-art [kind]="icon().kind" [color]="icon().variant" [size]="36" />
      </div>

      <div class="main">
        <div class="meta">
          <generic-badge size="sm" [tone]="statusTone()">
            {{ 'marketplace.chests.manage.status.' + chest().status | t }}
          </generic-badge>
          @if (chest().warnings.length > 0) {
            <generic-badge size="sm" tone="gold" [explanation]="warningsExplanation()">
              {{ warningCountLabel() }}
            </generic-badge>
          }
        </div>

        <!-- Stretched link: the whole row opens the detail; the actions stay above it. -->
        <a class="chest-title-link" [routerLink]="openLink()">
          <h3 class="chest-title" [attr.title]="chest().name">{{ chest().name }}</h3>
        </a>

        @if (chest().description) {
          <p class="chest-description" [attr.title]="chest().description">
            {{ chest().description }}
          </p>
        }
      </div>

      <div class="facts">
        <div class="price-fact">
          <generic-item-icon kind="coin" [size]="16" />
          <strong class="tpi-num">{{ chest().coinPrice }}</strong>
        </div>

        <div class="prizes-fact">
          <!-- The sprites repeat what the count says, with the icon the professor chose. -->
          <span class="prize-icons" aria-hidden="true">
            <span class="prize-sprites">
              @for (prize of prizeIcons().icons; track prize.key) {
                <app-item-art
                  [kind]="prize.kind"
                  [tier]="prize.icon.shape"
                  [color]="prize.icon.variant"
                  [size]="20"
                />
              }
            </span>
            @if (prizeIcons().hidden > 0) {
              <span class="more-prizes">+{{ prizeIcons().hidden }}</span>
            }
          </span>
          <span>{{ prizesCountLabel() }}</span>
        </div>

        <div class="limit-fact">
          <generic-icon name="clock" [size]="13" />
          <span>{{ limitText() }}</span>
        </div>
      </div>

      <div class="actions">
        @for (item of actions(); track item.action) {
          @if (item.command; as command) {
            <generic-button
              size="sm"
              [variant]="variants[item.action]"
              [disabled]="busy()"
              [ariaLabel]="item.ariaLabel"
              (click)="request(command)"
            >
              {{ item.text }}
            </generic-button>
          } @else {
            <a
              genericButton
              size="sm"
              [variant]="variants[item.action]"
              [attr.aria-label]="item.ariaLabel"
              [routerLink]="item.action === 'edit' ? editLink() : detailLink()"
            >
              @if (item.action === 'edit') {
                <generic-icon name="edit" [size]="16" />
              }
              {{ item.text }}
            </a>
          }
        }
      </div>
    </article>
  `,
  styleUrl: './chest-manage-row.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestManageRowComponent {
  private readonly i18n = inject(I18nPort);
  private readonly link = injectManageMarketLink();

  /** The variants of `goal-row`; the two state changes Metas lacks follow publish and cancel. */
  protected readonly variants = ROW_VARIANTS;

  readonly courseId = input.required<string>();
  readonly chest = input.required<ChestResponse>();
  readonly readOnly = input(false);
  /** A change is in flight somewhere in the list: the commands wait for it. */
  readonly busy = input(false);
  /** The command in flight on this chest, whose button shows its busy text. */
  readonly running = input<ChestCommand | null>(null);

  readonly publish = output<ChestResponse>();
  readonly discard = output<ChestResponse>();
  readonly deactivate = output<ChestResponse>();
  readonly reactivate = output<ChestResponse>();

  protected readonly icon = computed(() => chestIconOf(this.chest()));

  protected readonly actions = computed(() => {
    this.i18n.lang();
    return chestActionItems(this.i18n, this.chest(), this.readOnly(), this.running());
  });

  protected request(command: ChestCommand): void {
    if (this.busy()) return;
    const chest = this.chest();
    if (command === 'publish') this.publish.emit(chest);
    else if (command === 'discardDraft') this.discard.emit(chest);
    else if (command === 'deactivate') this.deactivate.emit(chest);
    else this.reactivate.emit(chest);
  }

  protected readonly detailLink = computed(() =>
    this.link(this.courseId(), 'chests', this.chest().chestId),
  );

  protected readonly editLink = computed(() =>
    this.link(this.courseId(), 'chests', this.chest().chestId, 'edit'),
  );

  /** The row opens the editor in the side panel when the chest can be edited, its detail otherwise. */
  protected readonly openLink = computed(() =>
    this.actions().some(item => item.action === 'edit') ? this.editLink() : this.detailLink(),
  );

  protected readonly statusTone = computed<Tone>(
    () => STATUS_TONES[this.chest().status] ?? 'neutral',
  );

  protected readonly prizeIcons = computed(() => chestPrizeIcons(this.chest().prizes, this.i18n));

  protected readonly prizesCountLabel = computed(() =>
    chestPrizeCountText(this.chest().prizes.length, this.i18n),
  );

  protected readonly limitText = computed(() => {
    const limit = this.chest().purchaseLimit;
    if (!limit) {
      return this.i18n.t('marketplace.chests.manage.detail.unlimited');
    }
    const period = this.i18n.t(`marketplace.chests.manage.period.${limit.period}`);
    return this.i18n.t('marketplace.chests.manage.detail.limitText', {
      max: limit.maxPerStudent,
      period,
    });
  });

  protected readonly warningCountLabel = computed(() => {
    this.i18n.lang();
    return chestWarningCountText(chestWarningCount(this.chest().warnings), this.i18n);
  });

  protected readonly warningsExplanation = computed(() => {
    this.i18n.lang();
    const chest = this.chest();
    if (chest.warnings.length === 0) return '';
    const prizes = chest.prizes.map(prize => ({
      position: prize.position,
      name: prize.name ?? '',
      rarity: prize.rarity,
    }));
    return chestWarningTexts(chest.warnings, prizes, this.i18n).join(' · ');
  });
}
