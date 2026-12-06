import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { ShopOffer, toShopOffer } from '../catalog-offer/shop-offer-view';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';
import { RobotSkinIconComponent } from '../robot-skin-icon/robot-skin-icon.component';
import { ShopCardComponent } from './shop-card.component';

function skinOffer(robotSkinId: string, name: string, price: number): MarketplaceOffer {
  return {
    id: 7,
    courseId: 'COURSE_PROG4_2026',
    templateId: 'tpl-skin',
    itemType: 'ROBOT_SKIN',
    robotSkinId,
    name,
    coinPrice: price,
    limitedStock: false,
    active: true,
    status: 'ACTIVE',
    configuration: { effectSummary: 'Skin del robot del IDE' },
  };
}

const SHIELD: MarketplaceOffer = {
  id: 1,
  courseId: 'COURSE_PROG4_2026',
  templateId: 'tpl-shield-base',
  itemType: 'SHIELD',
  name: 'Escudo protector',
  coinPrice: 350,
  limitedStock: true,
  availableStock: 4,
  active: true,
  status: 'ACTIVE',
};

describe('ShopCardComponent · robot skins', () => {
  function render(shop: ShopOffer): HTMLElement {
    const fixture = TestBed.createComponent(ShopCardComponent);
    fixture.componentRef.setInput('shop', shop);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function skinShop(id: string, name: string, owned = false, balance = 5000): ShopOffer {
    return toShopOffer(spanishI18n(), skinOffer(id, name, 400), balance, undefined, owned);
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [ShopCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents(),
  );

  it.each([
    ['ROBOT_SKIN_RED', 'Robot rojo'],
    ['ROBOT_SKIN_SILVER', 'Robot plateado'],
    ['ROBOT_SKIN_GOLD', 'Robot dorado'],
  ])('draws %s with its own robot icon and its name', (id, name) => {
    const root = render(skinShop(id, name));
    const svg = root.querySelector('app-robot-skin-icon svg');
    expect(svg?.getAttribute('data-skin')).toBe(id);
    expect(root.querySelector('.name')?.textContent).toContain(name);
    expect(root.querySelector('app-item-icon-3d')).toBeNull();
  });

  it('is buyable while the student does not own the skin', () => {
    const root = render(skinShop('ROBOT_SKIN_RED', 'Robot rojo'));
    const button = root.querySelector<HTMLButtonElement>('.cta button')!;
    expect(button.disabled).toBe(false);
    expect(button.textContent).toContain('Comprar');
  });

  it('says "Ya la tenés" and disables the button for an owned skin, without buying', () => {
    const fixture = TestBed.createComponent(ShopCardComponent);
    fixture.componentRef.setInput('shop', skinShop('ROBOT_SKIN_GOLD', 'Robot dorado', true));
    fixture.detectChanges();
    const bought = vi.fn();
    fixture.componentInstance.buy.subscribe(bought);
    const root = fixture.nativeElement as HTMLElement;

    const button = root.querySelector<HTMLButtonElement>('.cta button')!;
    expect(button.disabled).toBe(true);
    expect(button.textContent).toContain('Ya la tenés');
    expect(root.classList).not.toContain('can-buy');

    root.click();
    expect(bought).not.toHaveBeenCalled();
  });

  it('keeps the card buyable when the ownership is unknown', () => {
    const root = render(skinShop('ROBOT_SKIN_SILVER', 'Robot plateado', false));
    expect(root.querySelector<HTMLButtonElement>('.cta button')!.disabled).toBe(false);
  });

  it('leaves the other item types as they were', () => {
    const fixture = TestBed.createComponent(ShopCardComponent);
    fixture.componentRef.setInput('shop', toShopOffer(spanishI18n(), SHIELD, undefined));
    fixture.detectChanges();

    expect(fixture.debugElement.query(By.directive(RobotSkinIconComponent))).toBeNull();
    expect(fixture.debugElement.query(By.directive(ItemIcon3dComponent))).not.toBeNull();
    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.cta button',
    )!;
    expect(button.textContent).toContain('Comprar');
  });
});
