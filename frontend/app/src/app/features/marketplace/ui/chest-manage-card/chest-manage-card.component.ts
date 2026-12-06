import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  CurrentButtonVariant,
  GenericBadge,
  GenericButton,
  GenericDropdown,
  GenericCard,
  GenericIcon,
  GenericItemIcon,
  GenericMenuItem,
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

const CARD_VARIANTS: Readonly<Record<ChestAction, CurrentButtonVariant>> = {
  viewDetail: 'secondary',
  publish: 'primary',
  edit: 'ghost',
  discardDraft: 'danger',
  deactivate: 'danger',
  reactivate: 'primary',
};

/**
 * Presentational card representing a single course chest in the professor listing (US-12002).
 */
@Component({
  selector: 'app-chest-manage-card',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericDropdown,
    GenericCard,
    GenericIcon,
    GenericItemIcon,
    TPipe,
    ItemArtComponent,
  ],
  template: `
    <generic-card [attr.data-status]="chest().status" [topAccent]="cardAccent()">
      <article class="chest-card">
        <header class="card-header">
          <div class="badges">
            <generic-badge size="sm" [tone]="statusTone()">
              {{ 'marketplace.chests.manage.status.' + chest().status | t }}
            </generic-badge>
            @if (chest().warnings.length > 0) {
              <generic-badge size="sm" tone="gold" [explanation]="warningsExplanation()">
                {{ warningCountLabel() }}
              </generic-badge>
            }
            <!-- Seeing and editing the chest: the "more" menu in the top right corner. -->
            @if (menuItems().length > 0) {
              <div class="card-menu">
                <generic-dropdown
                  iconOnly
                  align="right"
                  [disabled]="busy()"
                  [label]="'marketplace.professor.auctions.moreActions' | t: { name: chest().name }"
                  [items]="menuItems()"
                  (itemSelect)="pick($event)"
                />
              </div>
            }
          </div>

          <div class="identity">
            <span class="chest-art" aria-hidden="true">
              <app-item-art [kind]="icon().kind" [color]="icon().variant" [size]="40" />
            </span>
            <div class="identity-text">
              <!-- Stretched link: the whole card opens the detail; the actions stay above it. -->
              <a class="chest-title-link" [routerLink]="openLink()">
                <!-- ui-review: a long name is clamped to two lines; the hover shows it whole and the heading keeps it for screen readers -->
                <h3 class="chest-title" [attr.title]="chest().name">{{ chest().name }}</h3>
              </a>
              @if (chest().description) {
                <!-- ui-review: the description is clamped to two lines; the hover shows it whole -->
                <p class="chest-description" [attr.title]="chest().description">
                  {{ chest().description }}
                </p>
              }
            </div>
          </div>
        </header>

        <dl class="card-body">
          <div class="metric">
            <dt class="metric-label">{{ 'marketplace.chests.manage.form.priceLabel' | t }}</dt>
            <dd class="price-value">
              <generic-item-icon kind="coin" [size]="18" />
              <strong class="tpi-num">{{ chest().coinPrice }}</strong>
            </dd>
          </div>

          <div class="metric">
            <dt class="metric-label">{{ 'marketplace.chests.manage.detail.prizesTitle' | t }}</dt>
            <dd class="prizes-value">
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
            </dd>
          </div>
        </dl>

        <footer class="card-footer">
          <p class="limit-text">
            <generic-icon name="clock" [size]="13" />
            <span>{{ limitText() }}</span>
          </p>

          <!-- The actions that change the chest stay as buttons. -->
          <div class="card-actions">
            @for (item of commandActions(); track item.action) {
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
              }
            }
          </div>
        </footer>
      </article>
    </generic-card>
  `,
  styleUrl: './chest-manage-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestManageCardComponent {
  private readonly i18n = inject(I18nPort);
  private readonly link = injectManageMarketLink();

  /** The variants of `goal-card`; the two state changes Metas lacks follow publish and cancel. */
  protected readonly variants = CARD_VARIANTS;

  readonly courseId = input.required<string>();
  readonly chest = input.required<ChestResponse>();
  readonly readOnly = input(false);
  /** A change is in flight somewhere in the list: the commands wait for it. */
  readonly busy = input(false);
  /** The command in flight on this chest, whose button shows its busy text. */
  readonly running = input<ChestCommand | null>(null);

  readonly viewDetail = output<ChestResponse>();
  readonly edit = output<ChestResponse>();
  readonly publish = output<ChestResponse>();
  readonly discard = output<ChestResponse>();
  readonly deactivate = output<ChestResponse>();
  readonly reactivate = output<ChestResponse>();

  protected readonly actions = computed(() => {
    this.i18n.lang();
    return chestActionItems(this.i18n, this.chest(), this.readOnly(), this.running());
  });

  /** Non-destructive primary buttons kept in view (publish, reactivate). */
  protected readonly commandActions = computed(() =>
    this.actions().filter(item => item.command === 'publish' || item.command === 'reactivate'),
  );

  /** Links (see the detail, edit) and destructive actions (deactivate, discard draft) in the ⋮ menu. */
  readonly menuItems = computed((): GenericMenuItem[] =>
    this.actions()
      .filter(
        item => !item.command || item.command === 'deactivate' || item.command === 'discardDraft',
      )
      .map(item => ({
        id: item.action,
        label: item.text,
        ...(item.command === 'deactivate' || item.command === 'discardDraft'
          ? { danger: true }
          : {}),
      })),
  );

  pick(item: GenericMenuItem): void {
    if (item.id === 'viewDetail') this.viewDetail.emit(this.chest());
    else if (item.id === 'edit') this.edit.emit(this.chest());
    else if (item.id === 'deactivate') this.request('deactivate');
    else if (item.id === 'discardDraft') this.request('discardDraft');
  }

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

  /** The card opens the editor in the side panel when the chest can be edited, its detail otherwise. */
  protected readonly openLink = computed(() =>
    this.actions().some(item => item.action === 'edit')
      ? this.link(this.courseId(), 'chests', this.chest().chestId, 'edit')
      : this.detailLink(),
  );

  /**
   * Strip of colour on top of the card: green once on sale, amber for a draft with warnings.
   * Decorative: the status and warning badges say the same in words.
   */
  protected readonly cardAccent = computed((): 'success' | 'gold' | null => {
    const chest = this.chest();
    if (chest.status === 'PUBLISHED') return 'success';
    return chest.status === 'DRAFT' && chest.warnings.length > 0 ? 'gold' : null;
  });

  protected readonly statusTone = computed<Tone>(
    () => STATUS_TONES[this.chest().status] ?? 'neutral',
  );

  protected readonly icon = computed(() => chestIconOf(this.chest()));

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
