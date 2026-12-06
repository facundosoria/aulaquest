import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { ShopOfferCardComponent } from '../shop-offer-card/shop-offer-card.component';
import { toShopOffer } from './shop-offer-view';

const SKIN: MarketplaceOffer = {
  id: 9,
  courseId: 'COURSE_PROG4_2026',
  templateId: 'tpl-skin-robot-gold',
  itemType: 'ROBOT_SKIN',
  robotSkinId: 'ROBOT_SKIN_GOLD',
  name: 'Robot dorado',
  coinPrice: 900,
  limitedStock: false,
  active: true,
  status: 'ACTIVE',
};

describe('toShopOffer · robot skins', () => {
  it('carries the skin id and is not owned by default', () => {
    const shop = toShopOffer(spanishI18n(), SKIN, 5000);
    expect(shop.view.robotSkinId).toBe('ROBOT_SKIN_GOLD');
    expect(shop.owned).toBe(false);
  });

  it('marks the skin as owned only for a ROBOT_SKIN offer', () => {
    expect(toShopOffer(spanishI18n(), SKIN, 5000, undefined, true).owned).toBe(true);
    const shield: MarketplaceOffer = { ...SKIN, itemType: 'SHIELD', robotSkinId: null };
    const shop = toShopOffer(spanishI18n(), shield, 5000, undefined, true);
    expect(shop.owned).toBe(false);
    expect(shop.view.robotSkinId).toBeNull();
  });

  it('ignores an unknown skin id', () => {
    const shop = toShopOffer(spanishI18n(), { ...SKIN, robotSkinId: 'ROBOT_SKIN_PURPLE' }, 5000);
    expect(shop.view.robotSkinId).toBeNull();
  });
});

describe('ShopOfferCardComponent · robot skins', () => {
  function render(owned: boolean, view: 'cards' | 'list'): HTMLElement {
    TestBed.configureTestingModule({
      imports: [ShopOfferCardComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(ShopOfferCardComponent);
    fixture.componentRef.setInput('offer', toShopOffer(spanishI18n(), SKIN, 5000).view);
    fixture.componentRef.setInput('owned', owned);
    fixture.componentRef.setInput('view', view);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it.each(['cards', 'list'] as const)('draws the robot and blocks an owned skin in %s', view => {
    const root = render(true, view);
    expect(root.querySelector('app-robot-skin-icon svg')?.getAttribute('data-skin')).toBe(
      'ROBOT_SKIN_GOLD',
    );
    const button = root.querySelector<HTMLButtonElement>('generic-button button')!;
    expect(button.disabled).toBe(true);
    expect(button.textContent).toContain('Ya la tenés');
    expect(root.querySelector('.open-buy')).toBeNull();
  });
});
