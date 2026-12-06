import { createComponent, EnvironmentInjector, inject, Injectable } from '@angular/core';
import { GenericItemIcon, ItemIconVariant, ItemKind } from '@2026-p4-fe/ui';

/**
 * Where the wallet is on screen, in order of preference: the inventory tab of the course, or
 * else the account chip of the topbar, whose menu holds the student's inventory.
 */
const WALLET_TARGETS = ['.cohort-nav a[href$="/inventory"]', '[data-wallet-target]'];
const ICON_SIZE = 56;

/** Icon of the credited item, as `GenericItemIcon` draws it. */
export interface FlyingItem {
  readonly kind: ItemKind;
  readonly tier?: number;
  readonly variant?: ItemIconVariant;
}

/**
 * Decorative confirmation of a credited item: its icon flies from the centre of the screen to
 * the visible wallet link, which pulses on arrival. The result is already announced elsewhere,
 * so it does nothing under reduced motion or without a visible wallet link.
 */
@Injectable({ providedIn: 'root' })
export class WalletFlightService {
  private readonly environmentInjector = inject(EnvironmentInjector);

  /** `from` is where the item takes off, such as the card it was bought on; the screen centre if unseen. */
  fly(item: FlyingItem, from?: Element | null): void {
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;

    const wallet = WALLET_TARGETS.flatMap(selector =>
      Array.from(document.querySelectorAll<HTMLElement>(selector)),
    ).find(link => link.getBoundingClientRect().width > 0);
    if (!wallet || typeof wallet.animate !== 'function') return;

    const icon = createComponent(GenericItemIcon, {
      environmentInjector: this.environmentInjector,
    });
    icon.setInput('kind', item.kind);
    icon.setInput('tier', item.tier);
    icon.setInput('variant', item.variant ?? 'default');
    icon.setInput('size', ICON_SIZE);
    icon.changeDetectorRef.detectChanges();

    const token = icon.location.nativeElement as HTMLElement;
    const remove = (): void => {
      icon.destroy();
      token.remove();
    };
    token.classList.add('wallet-flight');
    token.setAttribute('aria-hidden', 'true');
    document.body.append(token);

    const rect = wallet.getBoundingClientRect();
    const origin = from?.getBoundingClientRect();
    const seen =
      origin &&
      origin.width > 0 &&
      origin.bottom > 0 &&
      origin.top < innerHeight &&
      origin.right > 0 &&
      origin.left < innerWidth;
    const startX = (seen ? origin.left + origin.width / 2 : innerWidth / 2) - ICON_SIZE / 2;
    const startY = (seen ? origin.top + origin.height / 2 : innerHeight / 2) - ICON_SIZE / 2;
    const endX = rect.left + rect.width / 2 - ICON_SIZE / 2;
    const endY = rect.top + rect.height / 2 - ICON_SIZE / 2;

    const flight = token.animate(
      [
        { transform: `translate(${startX}px, ${startY}px) scale(0.6)`, opacity: 0 },
        {
          transform: `translate(${startX}px, ${startY - 32}px) scale(1.15)`,
          opacity: 1,
          offset: 0.25,
        },
        { transform: `translate(${endX}px, ${endY}px) scale(0.4)`, opacity: 0.7 },
      ],
      { duration: 850, easing: 'ease-in-out' },
    );
    flight.oncancel = remove;
    flight.onfinish = (): void => {
      remove();
      wallet.animate(
        [{ transform: 'scale(1)' }, { transform: 'scale(1.25)' }, { transform: 'scale(1)' }],
        { duration: 240, easing: 'ease-out' },
      );
    };
  }
}
