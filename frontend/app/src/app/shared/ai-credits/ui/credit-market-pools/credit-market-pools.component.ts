import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericPagination,
  GenericSectionCard,
  GenericSkeleton,
  GenericStat,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE } from '../../../../core/pagination';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { formatCreditDecimal } from '../../data-access/ai-credit-format';
import {
  exceedsDistributable,
  multiplyCredits,
  wholeCredits,
} from '../../data-access/credit-distribution';
import type {
  CreditMarketPoolDetail,
  CreditMarketPoolRow,
} from '../../data-access/credit-market-pool.models';

/** A page of the pools the host is asked to read: the first pool and how many per page. */
export interface CreditMarketPoolsPage {
  offset: number;
  limit: number;
}

/** "Ampliar cupo" as the teacher confirmed it: a delta of packages on the version read. */
export interface CreditPoolReplenishRequest {
  readonly poolId: string;
  readonly offerId: string;
  readonly additionalPackages: number;
  readonly expectedVersion: number;
  /** `additionalPackages × packageCredits`, for the host's confirmation message. */
  readonly addedCredits: string;
}

/** The outcome of a replenishment the host tells back, so the card can close or say why not. */
export interface CreditPoolReplenishOutcome {
  readonly poolId: string;
  /** Translated failure; empty when the replenishment was applied. */
  readonly error: string;
  /** Distinguishes two equal outcomes in a row. */
  readonly at: number;
}

/** Pools per page: a grid of cards (ui-standardization §3). */
export const MARKET_POOL_CARDS_PAGE_SIZE = PAGE_SIZE.cards;

/** Most packages one replenishment adds (`MarketPoolReplenishmentRequest`). */
const MAX_PACKAGES = 100_000;

/** Status of a pool that is not open, in the shared family map (ui-standardization §12). */
const STATE_BADGES: Readonly<
  Record<string, { tone: 'gold' | 'neutral'; appearance: 'soft' | 'outline' }>
> = {
  CLOSING: { tone: 'gold', appearance: 'soft' },
  CLOSED: { tone: 'neutral', appearance: 'outline' },
};

/** One pool card: formatted figures, computed only as the guide defines them. */
interface PoolCard {
  readonly id: string;
  readonly offerId: string;
  readonly version: number;
  readonly packageCredits: string | null;
  readonly title: string;
  readonly available: string;
  /** "/ 200.000" beside the available credits. */
  readonly of: string;
  /** Total quota: `allocated + delivered` (what is committed now plus what was sold). */
  readonly capacity: string;
  /** Share of the total quota still available, 0 to 100. */
  readonly percent: number;
  /** Packages sold: `delivered ÷ package_credits`. */
  readonly sold: string;
  readonly badge: { key: string; tone: 'gold' | 'neutral'; appearance: 'soft' | 'outline' } | null;
  readonly replenishable: boolean;
}

/**
 * "Paquetes en Mercado" of the course credits screen: one card per Market pool with its package,
 * its total quota and what is still available, the packages sold, and "Ampliar cupo" for a teacher
 * who can write. The pool comes without the name of its Market offer, so a card is named after its
 * package; Market is not read for it.
 *
 * - The quota grows with a small form inside the card (no modal): packages to add, checked live
 *   against `distributable_credits`. The host sends the command and tells the outcome back.
 * - Server pagination of 12 cards; one view only (cards), since the pools are browsed, not
 *   compared (ui-standardization §2).
 * - A pool is created in Market ("Crear paquete en Mercado"), never here.
 */
@Component({
  selector: 'app-credit-market-pools',
  imports: [
    TPipe,
    RouterLink,
    AnnouncePaginationDirective,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericPagination,
    GenericSectionCard,
    GenericSkeleton,
    GenericStat,
  ],
  templateUrl: './credit-market-pools.component.html',
  styleUrl: './credit-market-pools.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CreditMarketPoolsComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** The pools page read by the host. */
  readonly detail = input<CreditMarketPoolDetail>({ kind: 'pending' });
  /** Whether the teacher can write in the course: only then "Ampliar cupo" and "Crear paquete". */
  readonly canWrite = input(false);
  /** Route of Market's "publish offer" for this course; null hides the link. */
  readonly createLink = input<readonly string[] | null>(null);
  /** The link opens Market's form already on the AI credits type: the package is what is created. */
  protected readonly createParams = { type: 'AI_CREDITS' } as const;
  /** `distributable_credits` as sent; null while unknown (never blocks). */
  readonly distributable = input<string | null>(null);
  /** Pool whose replenishment the host is sending. */
  readonly replenishing = input<string | null>(null);
  /** Outcome of the last replenishment the host sent. */
  readonly outcome = input<CreditPoolReplenishOutcome | null>(null);

  /** Read the pools again after a failure that may pass. */
  readonly retry = output<void>();
  /** Read another page of the pools. */
  readonly pageChange = output<CreditMarketPoolsPage>();
  /** Send a replenishment the teacher submitted. */
  readonly replenish = output<CreditPoolReplenishRequest>();

  protected readonly skeletons = Array.from({ length: MARKET_POOL_CARDS_PAGE_SIZE }, (_, i) => i);

  /** The ready page, or null in every other state. */
  readonly page = computed(() => {
    const detail = this.detail();
    return detail.kind === 'ready' ? detail : null;
  });
  readonly pageIndex = computed(() => {
    const page = this.page();
    return page && page.limit > 0 ? Math.floor(page.offset / page.limit) : 0;
  });
  /** Pager only past one page, or to come back from a page left out of range. */
  readonly showPager = computed(() => {
    const page = this.page();
    return !!page && (page.total > page.limit || page.offset > 0);
  });

  readonly cards = computed<PoolCard[]>(() => {
    const page = this.page();
    if (!page) return [];
    this.i18n.lang();
    return page.pools.map(pool => this.card(pool));
  });

  /** Pool whose "Ampliar cupo" form is open; one at a time. */
  readonly openPool = signal<string | null>(null);
  /** Packages typed in the open form. */
  readonly packages = signal('');
  /** The open form was submitted once: an empty field is said from then on. */
  readonly submitted = signal(false);
  /** Packages typed and not sent: leaving would drop them, so the page asks first. */
  readonly dirty = computed(() => this.openPool() !== null && this.packages().trim() !== '');

  /** Error of the field of the open form, said as it is typed. */
  readonly packagesError = computed(() => {
    const card = this.cards().find(c => c.id === this.openPool());
    if (!card) return '';
    const typed = this.packages().trim();
    if (!typed) return this.submitted() ? this.t('packagesRequired') : '';
    const count = wholeCredits(typed);
    if (count === null || count < 1n || count > BigInt(MAX_PACKAGES))
      return this.t('packagesInvalid', { max: this.format(String(MAX_PACKAGES)) });
    if (!card.packageCredits) return '';
    return exceedsDistributable(card.packageCredits, Number(count), this.distributable())
      ? this.t('packagesExceeds', {
          total: this.format(multiplyCredits(card.packageCredits, typed) ?? ''),
          available: this.format(this.distributable() ?? ''),
        })
      : '';
  });
  /** What the typed packages add, while they are valid. */
  readonly packagesHint = computed(() => {
    const card = this.cards().find(c => c.id === this.openPool());
    const added = card?.packageCredits
      ? multiplyCredits(card.packageCredits, this.packages().trim())
      : null;
    return added && !this.packagesError() && wholeCredits(this.packages()) !== 0n
      ? this.t('packagesHint', { total: this.format(added) })
      : '';
  });
  /** Failure the host told for the open form. */
  readonly formError = signal('');

  constructor() {
    // The host tells how the replenishment ended: applied closes the form, a failure stays in it.
    effect(() => {
      const outcome = this.outcome();
      if (!outcome) return;
      untracked(() => {
        if (outcome.poolId !== this.openPool()) return;
        if (outcome.error) this.formError.set(outcome.error);
        else this.close(outcome.poolId);
      });
    });
    // A pool that leaves the page (another page, closed meanwhile) closes its form.
    effect(() => {
      const open = this.openPool();
      if (open && !this.cards().some(card => card.id === open)) untracked(() => this.reset());
    });
  }

  /** Opens "Ampliar cupo" of a pool, with the field ready to type. */
  openReplenish(poolId: string): void {
    if (!this.canWrite() || this.replenishing()) return;
    this.reset();
    this.openPool.set(poolId);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLInputElement>(`[data-pool-packages="${poolId}"] input`)
          ?.focus(),
      { injector: this.injector },
    );
  }

  /** Closes the form and gives the focus back to its "Ampliar cupo". */
  close(poolId: string): void {
    if (this.replenishing() === poolId) return;
    this.reset();
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(`[data-pool-action="${poolId}"] button`)
          ?.focus(),
      { injector: this.injector },
    );
  }

  /** Sends a valid replenishment; an invalid one shows its error and keeps the focus there. */
  submit(card: PoolCard): void {
    if (this.replenishing()) return;
    this.submitted.set(true);
    this.formError.set('');
    const typed = this.packages().trim();
    const added = card.packageCredits ? multiplyCredits(card.packageCredits, typed) : null;
    if (this.packagesError() || !typed || !added) {
      this.host.nativeElement
        .querySelector<HTMLInputElement>(`[data-pool-packages="${card.id}"] input`)
        ?.focus();
      return;
    }
    this.replenish.emit({
      poolId: card.id,
      offerId: card.offerId,
      additionalPackages: Number(typed),
      expectedVersion: card.version,
      addedCredits: added,
    });
  }

  /** Asks the host for another page and takes the focus to the top of the list. */
  goTo(index: number): void {
    const page = this.page();
    if (!page) return;
    this.pageChange.emit({ offset: Math.max(0, index) * page.limit, limit: page.limit });
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>('.pools')?.focus(), {
      injector: this.injector,
    });
  }

  t(key: string, params?: Record<string, string | number>): string {
    return this.i18n.t('aiCredits.marketPools.' + key, params);
  }

  private reset(): void {
    this.openPool.set(null);
    this.packages.set('');
    this.submitted.set(false);
    this.formError.set('');
  }

  private format(value: string): string {
    return formatCreditDecimal(value, this.i18n.locale());
  }

  private card(pool: CreditMarketPoolRow): PoolCard {
    const allocated = wholeCredits(pool.allocated) ?? 0n;
    const delivered = wholeCredits(pool.delivered) ?? 0n;
    const available = wholeCredits(pool.available) ?? 0n;
    const packageCredits = wholeCredits(pool.packageCredits);
    const capacity = allocated + delivered;
    const badge = STATE_BADGES[pool.state];
    return {
      id: pool.poolId,
      offerId: pool.offerId,
      version: pool.version,
      packageCredits: pool.packageCredits,
      title: pool.packageCredits
        ? this.t('packageTitle', { credits: this.format(pool.packageCredits) })
        : this.t('packageUnknown'),
      available: this.format(pool.available),
      of: '/ ' + this.format(capacity.toString()),
      capacity: this.format(capacity.toString()),
      percent: capacity > 0n ? Number((available * 100n) / capacity) : 0,
      sold:
        packageCredits && packageCredits > 0n
          ? this.t('soldValue', { count: this.format((delivered / packageCredits).toString()) })
          : '—',
      badge: badge ? { key: `aiCredits.marketPools.state.${pool.state}`, ...badge } : null,
      replenishable: pool.replenishable && !!pool.packageCredits,
    };
  }
}
