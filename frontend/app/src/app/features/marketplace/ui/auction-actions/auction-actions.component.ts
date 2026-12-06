import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericButtonStyle,
  GenericDropdown,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  AuctionAction,
  AuctionButton,
  AuctionCardView,
  auctionActionsFor,
  auctionMenuAction,
  auctionMenuItems,
} from '../../data-access/auction-manage-view';

/**
 * The actions of one auction, shared by its card and its list row: the visible buttons of its
 * state (see `auctionActionsFor`) and, for a draft, the "more actions" menu. The host lays them
 * out (this component draws no box of its own). `labelled` names each button after the lot, for
 * a list where the same labels repeat on every row.
 */
@Component({
  selector: 'app-auction-actions',
  imports: [GenericButton, GenericButtonStyle, GenericDropdown, RouterLink, TPipe],
  template: `
    @for (button of part() === 'menu' ? [] : actions().buttons; track button) {
      @switch (button) {
        @case ('openNow') {
          <generic-button
            variant="primary"
            size="sm"
            [disabled]="busy()"
            [ariaLabel]="labels().get('openNow')"
            (click)="action.emit('openNow')"
          >
            {{ 'marketplace.professor.auctions.actions.openNow' | t }}
          </generic-button>
        }
        @case ('schedule') {
          <generic-button
            [variant]="actions().buttons.includes('openNow') ? 'secondary' : 'primary'"
            size="sm"
            [disabled]="busy()"
            [ariaLabel]="labels().get('schedule')"
            (click)="action.emit('schedule')"
          >
            {{ 'marketplace.professor.auctions.actions.schedule' | t }}
          </generic-button>
        }
        @case ('detail') {
          <a
            genericButton
            variant="secondary"
            size="sm"
            [attr.aria-label]="labels().get('detail') ?? null"
            [routerLink]="detailLink()"
          >
            {{ 'marketplace.professor.auctions.actions.detail' | t }}
          </a>
        }
        @case ('cancel') {
          <!-- ui-review: cancelling an auction cannot be undone and opens a confirmation first -->
          <generic-button
            variant="ghost"
            size="sm"
            destructive
            [disabled]="busy()"
            [ariaLabel]="labels().get('cancel')"
            (click)="action.emit('cancel')"
          >
            {{ 'marketplace.professor.auctions.actions.cancel' | t }}
          </generic-button>
        }
      }
    }
    @if (part() !== 'buttons' && menuItems().length > 0) {
      <generic-dropdown
        iconOnly
        align="right"
        [label]="'marketplace.professor.auctions.moreActions' | t: { name: auction().name }"
        [items]="menuItems()"
        (itemSelect)="pick($event)"
      />
    }
  `,
  styleUrl: './auction-actions.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionActionsComponent {
  private readonly i18n = inject(I18nPort);

  readonly auction = input.required<AuctionCardView>();
  /** Route of the auction detail. */
  readonly detailLink = input<readonly unknown[] | string>([]);
  readonly readOnly = input(false);
  /** An action on this auction is running: its buttons wait. */
  readonly busy = input(false);
  /** Names each button after the lot ("Programar: Escudo"), for rows that repeat the labels. */
  readonly labelled = input(false, { transform: booleanAttribute });
  /**
   * Which part to draw: everything (the list rows), only the visible buttons, or only the "more"
   * menu, so a card can put the menu in its top corner and the buttons at its foot.
   */
  readonly part = input<'all' | 'buttons' | 'menu'>('all');

  readonly action = output<AuctionAction>();

  protected readonly actions = computed(() => auctionActionsFor(this.auction(), this.readOnly()));

  protected readonly menuItems = computed((): GenericMenuItem[] => {
    this.i18n.lang();
    return auctionMenuItems(this.i18n, this.actions().menu);
  });

  /** Accessible names of the buttons shown, when `labelled`; none otherwise. */
  protected readonly labels = computed((): ReadonlyMap<AuctionButton, string> => {
    if (!this.labelled()) return new Map();
    this.i18n.lang();
    const name = this.auction().name;
    return new Map(
      this.actions().buttons.map(button => [
        button,
        this.i18n.t('marketplace.professor.auctions.actions.rowLabel', {
          action: this.i18n.t(`marketplace.professor.auctions.actions.${button}`),
          name,
        }),
      ]),
    );
  });

  protected pick(item: GenericMenuItem): void {
    const action = auctionMenuAction(item);
    if (action) this.action.emit(action);
  }
}
