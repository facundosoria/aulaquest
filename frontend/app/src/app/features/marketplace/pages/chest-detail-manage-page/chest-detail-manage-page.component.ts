import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericIcon,
  GenericItemIcon,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTableSeparator,
  ItemKind,
  Tone,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { PageComponent } from '../../../../core/layout/page/page.component';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { chestIconOf } from '../../data-access/chest-icon';
import { ChestManageService } from '../../data-access/chest-manage.service';
import {
  ChestPrizeResponse,
  ChestRarity,
  ChestStatus,
  formatProbability,
  isCoinsPrize,
  isXpPrize,
} from '../../data-access/chest.models';
import { chestPrizeKind, chestPrizeLabel } from '../../data-access/chest-prize-display';
import { ChestPrizeGroup, chestPrizeSummary } from '../../data-access/chest-prize-groups';
import { chestPrizeCountText } from '../../data-access/chest-count.text';
import { currentOfferIcons } from '../../data-access/current-offer-icons';
import { ItemIcon, itemIconOf } from '../../data-access/item-icon';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { chestWarningTexts } from '../../data-access/chest-warning.text';
import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { chestErrorMessage, isMarketForbidden } from '../../data-access/market-api-error';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { chestRarityBadgeStyle, chestRarityLabelKey, chestRarityTone } from '../../ui/chest-rarity';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { ItemArtComponent } from '../../ui/item-art/item-art.component';

/** Below this width the prizes table hides its secondary columns (type and store price). */
const NARROW_QUERY = '(width <= 640px)';

/** Rarities from Legendary to Common, the order of the prize groups. */
const RARITIES_DESC: readonly ChestRarity[] = ['LEGENDARY', 'EPIC', 'RARE', 'COMMON'];

const STATUS_TONES: Readonly<Record<ChestStatus, Tone>> = {
  DRAFT: 'neutral',
  PUBLISHED: 'success',
  DEACTIVATED: 'danger',
};

/**
 * Container page for professor chest detail view (US-12002).
 */
@Component({
  selector: 'app-chest-detail-manage-page',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericIcon,
    GenericItemIcon,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTableSeparator,
    ErrorStateComponent,
    PageComponent,
    CourseClosedNoticeComponent,
    ManageForbiddenStateComponent,
    TPipe,
    ItemArtComponent,
  ],
  templateUrl: './chest-detail-manage-page.component.html',
  styleUrl: './chest-detail-manage-page.component.css',
  host: { '[class.is-embedded]': 'embedded()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestDetailManagePageComponent {
  private readonly i18n = inject(I18nPort);
  private readonly chestService = inject(ChestManageService);
  private readonly contextService = inject(CourseMarketContextService);
  private readonly permissions = inject(PermissionsService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  protected readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly chestId = input.required<string>();
  /** Rendered inside the section's side panel (route data), not as a page of its own. */
  readonly embedded = input(false);
  /** Section to return to after the chest is deleted (`chests`, or empty for catalog). */
  readonly returnTo = input<string | undefined>(undefined);

  /** The icon each course offer shows today, so the prizes read as the shop shows them. */
  private readonly offerIcons = currentOfferIcons(() => this.courseId());

  /** Where leaving the detail lands: the panel's section, or the chests list. */
  protected returnTarget(): (string | number)[] {
    const section = this.returnTo();
    if (section !== undefined) {
      return section ? this.link(this.courseId(), section) : this.link(this.courseId());
    }
    return this.link(this.courseId(), 'chests');
  }

  // Modals state
  readonly publishModalOpen = signal(false);
  readonly deactivateModalOpen = signal(false);
  readonly deleteModalOpen = signal(false);
  readonly actionInFlight = signal(false);
  readonly actionKind = signal<'publish' | 'deactivate' | 'discard' | null>(null);

  // Context & permissions
  readonly closed = this.contextService.courseClosed(() => this.courseId());
  readonly courseName = this.contextService.courseName(() => this.courseId());
  readonly professorReadOnly = this.contextService.professorReadOnly(() => this.courseId());
  readonly canManage = computed(
    () =>
      !this.closed() && !this.professorReadOnly() && this.permissions.can('manageCourseCatalog'),
  );

  // Chest resource
  readonly chestResource = this.chestService.chest(
    () => this.courseId(),
    () => this.chestId(),
  );

  readonly chest = computed(() => this.chestResource.value());
  protected readonly chestIcon = computed(() => chestIconOf(this.chest()));

  readonly forbidden = computed(() => isMarketForbidden(this.chestResource.error()));

  protected readonly loadErrorMessage = computed(() => {
    const error = this.chestResource.error();
    return error
      ? chestErrorMessage(
          this.i18n,
          error,
          this.i18n.t('marketplace.chests.manage.loadFailedTitle'),
        )
      : null;
  });

  /** Warnings in the professor's own words, naming the prize that causes each one. */
  protected readonly warningTexts = computed(() => {
    const chest = this.chest();
    if (!chest) return [];
    const prizes = chest.prizes.map(prize => ({ ...prize, name: this.prizeLabel(prize) }));
    return chestWarningTexts(chest.warnings, prizes, this.i18n);
  });

  protected readonly pageTitle = computed(
    () => this.chest()?.name ?? this.i18n.t('marketplace.chests.manage.detail.titleFallback'),
  );

  protected readonly statusTone = computed<Tone>(() => {
    const status = this.chest()?.status;
    return status ? (STATUS_TONES[status] ?? 'neutral') : 'neutral';
  });

  protected readonly limitText = computed(() => {
    const limit = this.chest()?.purchaseLimit;
    if (!limit) {
      return this.i18n.t('marketplace.chests.manage.detail.unlimited');
    }
    const period = this.i18n.t(`marketplace.chests.manage.period.${limit.period}`);
    return this.i18n.t('marketplace.chests.manage.detail.limitText', {
      max: limit.maxPerStudent,
      period,
    });
  });

  protected readonly editLink = computed(() =>
    this.link(this.courseId(), 'chests', this.chestId(), 'edit'),
  );

  /** Prizes grouped by rarity and the average value of a draw; the page only paints it. */
  protected readonly prizeSummary = computed(() => {
    const chest = this.chest();
    return chest ? chestPrizeSummary(chest) : null;
  });

  /** "6 premios en 3 rarezas". */
  protected readonly prizesValue = computed(() => {
    const chest = this.chest();
    const groups = this.prizeSummary()?.groups.length ?? 0;
    if (!chest) {
      return '';
    }
    return this.i18n.t('marketplace.chests.manage.detail.groups.prizesInRarities', {
      prizes: chestPrizeCountText(chest.prizes.length, this.i18n),
      rarities:
        groups === 1
          ? this.i18n.t('marketplace.chests.manage.detail.groups.raritiesOne')
          : this.i18n.t('marketplace.chests.manage.detail.groups.raritiesMany', { count: groups }),
    });
  });

  protected readonly priceValue = computed(() =>
    formatCoinAmount(this.i18n, this.chest()?.coinPrice ?? 0),
  );

  /** Average value in coins and against the price, or null when there is no draw to average. */
  protected readonly averageView = computed(() => {
    const average = this.prizeSummary()?.average;
    if (!average) {
      return null;
    }
    return {
      value: formatCoinAmount(this.i18n, average.valueHundredths / 100),
      ofPrice: this.i18n.t('marketplace.chests.manage.detail.groups.averageOfPrice', {
        percent: formatProbability(average.percentOfPriceHundredths / 100, this.i18n.locale()),
      }),
      abovePrice: average.abovePrice,
    };
  });

  /** The four weights from Legendary to Common, named, so no number stands alone. */
  protected readonly weightsValue = computed(() => {
    const weights = this.chest()?.rarityWeights;
    if (!weights) {
      return '';
    }
    const byRarity: Record<ChestRarity, number> = {
      LEGENDARY: weights.legendary,
      EPIC: weights.epic,
      RARE: weights.rare,
      COMMON: weights.common,
    };
    return RARITIES_DESC.map(r => `${this.rarityLabel(r)} ${byRarity[r]}`).join(' · ');
  });

  private readonly groupsByRarity = computed(
    () => new Map((this.prizeSummary()?.groups ?? []).map(g => [g.rarity, g])),
  );

  private readonly prizesById = computed(
    () => new Map((this.chest()?.prizes ?? []).map(p => [p.prizeId, p])),
  );

  /** One separator row per rarity group, followed by its prizes. */
  protected readonly prizeRows = computed<GenericTableRow[]>(() =>
    (this.prizeSummary()?.groups ?? []).flatMap(group => [
      { id: `group-${group.rarity}`, group: group.rarity },
      ...group.prizes.map(prize => ({
        id: `prize-${prize.prizeId}`,
        prizeId: prize.prizeId,
        name: this.prizeLabel(prize),
        type: this.prizeTypeText(prize),
        value:
          prize.itemValue == null
            ? this.i18n.t('marketplace.chests.manage.noCoinValue')
            : formatCoinAmount(this.i18n, prize.itemValue),
        hasCoinValue: prize.itemValue != null,
        probability: this.probabilityText(prize.probability),
      })),
    ]),
  );

  protected readonly prizeColumns = computed<GenericTableColumn[]>(() => [
    { key: 'name', header: this.i18n.t('marketplace.chests.manage.detail.groups.columnPrize') },
    {
      key: 'type',
      header: this.i18n.t('marketplace.chests.manage.detail.groups.columnType'),
      priority: 'secondary',
    },
    {
      key: 'value',
      header: this.i18n.t('marketplace.chests.manage.detail.groups.columnValue'),
      align: 'right',
      priority: 'secondary',
    },
    {
      key: 'probability',
      header: this.i18n.t('marketplace.chests.manage.detail.groups.columnProbability'),
      align: 'right',
    },
  ]);

  protected readonly prizeCount = computed(() => this.chest()?.prizes.length ?? 0);

  protected readonly isSeparatorRow = (row: GenericTableRow): boolean => row['group'] != null;

  protected isRunning(action: 'publish' | 'deactivate' | 'discard'): boolean {
    return this.actionInFlight() && this.actionKind() === action;
  }

  /** Phones hide the secondary columns instead of scrolling the table sideways. */
  protected readonly narrow = signal(false);

  constructor() {
    const media = globalThis.matchMedia?.(NARROW_QUERY);
    if (media) {
      this.narrow.set(media.matches);
      const onChange = (event: MediaQueryListEvent): void => this.narrow.set(event.matches);
      media.addEventListener('change', onChange);
      inject(DestroyRef).onDestroy(() => media.removeEventListener('change', onChange));
    }
  }

  protected groupOf(row: GenericTableRow): ChestPrizeGroup<ChestPrizeResponse> | undefined {
    return this.groupsByRarity().get(row['group'] as ChestRarity);
  }

  protected prizeOf(row: GenericTableRow): ChestPrizeResponse | undefined {
    return this.prizesById().get(row['prizeId'] as number);
  }

  /** Sprite of a prize: a coin for a coins prize, its item type's otherwise. */
  protected prizeKind(prize: ChestPrizeResponse): ItemKind {
    return chestPrizeKind(prize);
  }

  /**
   * Shape and colour of the prize's offer as the shop shows it today; the icon the chest kept when
   * the offer is no longer listed, or the derived shape while the backend omits it.
   */
  protected prizeIcon(prize: ChestPrizeResponse): ItemIcon {
    const current =
      prize.sourceOfferId == null ? undefined : this.offerIcons().get(prize.sourceOfferId);
    return current ?? itemIconOf(prize.itemType, prize, prize);
  }

  /** Name of a prize in the active language; a coins or XP prize is named by its amount. */
  protected prizeLabel(prize: ChestPrizeResponse): string {
    return chestPrizeLabel(prize, prize.name, this.i18n);
  }

  /** Type column: "Monedas", "XP" or the item type. */
  private prizeTypeText(prize: ChestPrizeResponse): string {
    if (isCoinsPrize(prize)) return this.i18n.t('marketplace.chests.coinsPrize.type');
    if (isXpPrize(prize)) return this.i18n.t('marketplace.chests.xpPrize.type');
    return this.i18n.t(`marketplace.professor.itemType.${prize.itemType}`);
  }

  /** "Peso 25 · 25 % del sorteo", or that a rarity with weight 0 never comes out. */
  protected groupShareText(group: ChestPrizeGroup<ChestPrizeResponse>): string {
    return group.drawable
      ? this.i18n.t('marketplace.chests.manage.detail.groups.share', {
          weight: group.weight,
          share: formatProbability(group.shareHundredths / 100, this.i18n.locale()),
        })
      : this.i18n.t('marketplace.chests.manage.detail.groups.notDrawn');
  }

  protected rarityTone(rarity: ChestRarity): Tone {
    return chestRarityTone(rarity);
  }

  protected readonly rarityBadgeStyle = chestRarityBadgeStyle;

  protected probabilityText(probability: number): string {
    return formatProbability(probability, this.i18n.locale());
  }

  protected rarityLabel(rarity: ChestRarity): string {
    return this.i18n.t(chestRarityLabelKey(rarity));
  }

  onPublish(): void {
    this.actionInFlight.set(true);
    this.actionKind.set('publish');
    this.chestService.publish(this.courseId(), this.chestId()).subscribe({
      next: () => {
        this.actionInFlight.set(false);
        this.actionKind.set(null);
        this.publishModalOpen.set(false);
        this.toast.show(
          'success',
          this.i18n.t('marketplace.chests.manage.detail.publishedSuccess'),
        );
        this.chestResource.reload();
      },
      error: err => {
        this.actionInFlight.set(false);
        this.actionKind.set(null);
        this.toast.show('error', chestErrorMessage(this.i18n, err));
      },
    });
  }

  onDeactivate(): void {
    this.actionInFlight.set(true);
    this.actionKind.set('deactivate');
    this.chestService.deactivate(this.courseId(), this.chestId()).subscribe({
      next: () => {
        this.actionInFlight.set(false);
        this.actionKind.set(null);
        this.deactivateModalOpen.set(false);
        this.toast.show(
          'success',
          this.i18n.t('marketplace.chests.manage.detail.deactivatedSuccess'),
        );
        this.chestResource.reload();
      },
      error: err => {
        this.actionInFlight.set(false);
        this.actionKind.set(null);
        this.toast.show('error', chestErrorMessage(this.i18n, err));
      },
    });
  }

  onDelete(): void {
    this.actionInFlight.set(true);
    this.actionKind.set('discard');
    this.chestService.delete(this.courseId(), this.chestId()).subscribe({
      next: () => {
        this.actionInFlight.set(false);
        this.actionKind.set(null);
        this.deleteModalOpen.set(false);
        this.toast.show('success', this.i18n.t('marketplace.chests.manage.detail.deletedSuccess'));
        void this.router.navigate(this.returnTarget());
      },
      error: err => {
        this.actionInFlight.set(false);
        this.actionKind.set(null);
        this.toast.show('error', chestErrorMessage(this.i18n, err));
      },
    });
  }
}
