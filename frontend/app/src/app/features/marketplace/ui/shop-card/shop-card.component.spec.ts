import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { ShopOffer, toShopOffer } from '../catalog-offer/shop-offer-view';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';
import { ShopCardComponent } from './shop-card.component';

const OFFER: MarketplaceOffer = {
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

const SHOP: ShopOffer = toShopOffer(spanishI18n(), OFFER, undefined);

describe('ShopCardComponent', () => {
  let fixture: ComponentFixture<ShopCardComponent>;

  function render(inputs: Record<string, unknown> = {}, shop: ShopOffer = SHOP): HTMLElement {
    fixture = TestBed.createComponent(ShopCardComponent);
    fixture.componentRef.setInput('shop', shop);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function button(root: HTMLElement): HTMLButtonElement {
    return root.querySelector<HTMLButtonElement>('.cta button')!;
  }

  function subscribeBuy(): ReturnType<typeof vi.fn> {
    const bought = vi.fn();
    fixture.componentInstance.buy.subscribe(bought);
    return bought;
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [ShopCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents(),
  );

  describe('frame', () => {
    it.each([{}, { manage: true }])('wears the kit card frame with its studs (%o)', inputs => {
      const card = render(inputs).querySelector('.shop-card');

      expect(card?.classList).toContain('tpi-card');
      expect(card?.classList).toContain('tpi-studs');
    });
  });

  describe('item art', () => {
    function art(): ItemIcon3dComponent {
      return fixture.debugElement.query(By.directive(ItemIcon3dComponent))
        .componentInstance as ItemIcon3dComponent;
    }

    it('turns the item on the student shop card', () => {
      render();
      expect(art().animated()).toBe(true);
    });

    it('turns the item on the staff catalog card too, paused offers included', () => {
      render({ manage: true });
      expect(art().animated()).toBe(true);

      render({ manage: true }, { ...SHOP, view: { ...SHOP.view, paused: true } });
      expect(art().animated()).toBe(true);
    });
  });

  describe('status chip (manage only)', () => {
    function chip(state: 'ACTIVE' | 'INACTIVE' | 'EXPIRED', label: string): HTMLElement | null {
      const root = render(
        { manage: true },
        { ...SHOP, view: { ...SHOP.view, state, statusLabel: label } },
      );
      return root.querySelector<HTMLElement>('.state');
    }

    it('shows the label with a state modifier per state', () => {
      const active = chip('ACTIVE', 'Activa');
      expect(active?.textContent?.trim()).toBe('Activa');
      expect(active?.classList).toContain('state-active');

      const paused = chip('INACTIVE', 'Pausada');
      expect(paused?.textContent?.trim()).toBe('Pausada');
      expect(paused?.classList).toContain('state-paused');

      const expired = chip('EXPIRED', 'Vencida');
      expect(expired?.textContent?.trim()).toBe('Vencida');
      expect(expired?.classList).toContain('state-expired');
    });

    it('is not an outline badge, and the student card has none', () => {
      const manage = render({ manage: true });
      expect(manage.querySelectorAll('.badges generic-badge').length).toBe(1);

      const student = render();
      expect(student.querySelector('.state')).toBeNull();
      expect(student.querySelectorAll('.badges generic-badge').length).toBe(1);
    });

    it('shares a full-width row with the type badge, above the icon and the name', () => {
      const card = render({ manage: true }).querySelector('.shop-card');
      const row = card?.firstElementChild;
      expect(row?.classList).toContain('tags');
      expect(row?.querySelector('.badges generic-badge')).not.toBeNull();
      expect(row?.querySelector('.state')).not.toBeNull();
      expect(card?.querySelector('.head .badges')).toBeNull();
    });

    it('tags the type badge with its tone, in both cards, so a secondary type gets its own colour', () => {
      const secondary = { ...SHOP, view: { ...SHOP.view, tone: 'secondary' as const } };
      for (const inputs of [{}, { manage: true }]) {
        const badges = render(inputs, secondary).querySelector<HTMLElement>('.badges');
        expect(badges?.dataset['tone']).toBe('secondary');
      }
    });

    it('leaves the student type badge beside the icon, as before', () => {
      const root = render();
      expect(root.querySelector('.tags')).toBeNull();
      expect(root.querySelector('.head-text > .badges generic-badge')).not.toBeNull();
    });
  });

  describe('days left under the price', () => {
    const WITH_EXPIRY = (days: number | null): ShopOffer => ({
      ...SHOP,
      view: {
        ...SHOP.view,
        publicationExpiry: 'Disponible hasta 30/11/2026',
        publicationDaysLeft: days,
      },
    });
    const expiry = (root: HTMLElement): string =>
      root.querySelector('.expiry')?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

    it('adds the days in parentheses in manage mode', () => {
      expect(expiry(render({ manage: true }, WITH_EXPIRY(9)))).toBe(
        'Disponible hasta 30/11/2026 (9 días)',
      );
      expect(expiry(render({ manage: true }, WITH_EXPIRY(1)))).toBe(
        'Disponible hasta 30/11/2026 (1 día)',
      );
      expect(expiry(render({ manage: true }, WITH_EXPIRY(0)))).toBe(
        'Disponible hasta 30/11/2026 (vence hoy)',
      );
    });

    it('shows no parenthesis without days left', () => {
      expect(expiry(render({ manage: true }, WITH_EXPIRY(null)))).toBe(
        'Disponible hasta 30/11/2026',
      );
    });

    it('leaves the student card expiry as it was', () => {
      expect(expiry(render({}, WITH_EXPIRY(9)))).toBe('Disponible hasta 30/11/2026');
    });
  });

  describe('paused look', () => {
    const PAUSED: ShopOffer = { ...SHOP, view: { ...SHOP.view, paused: true } };

    it('marks a paused offer as off in manage mode only', () => {
      expect(render({ manage: true }, PAUSED).classList).toContain('is-off');
      expect(render({}, PAUSED).classList).not.toContain('is-off');
      expect(render({ manage: true }).classList).not.toContain('is-off');
    });
  });

  describe('name', () => {
    it('is plain text for a buyable offer', () => {
      const root = render();

      expect(root.querySelector('.name a')).toBeNull();
      expect(root.querySelector('.name')?.textContent?.trim()).toBe('Escudo protector');
    });

    const BLOCKED: readonly [string, Record<string, unknown>, Partial<ShopOffer>][] = [
      ['insufficient balance', {}, { lack: 10 }],
      ['max lives reached', { maxLivesReached: true }, {}],
      ['sold out', {}, { soldOut: true }],
    ];

    for (const [reason, inputs, overrides] of BLOCKED) {
      it(`is plain text with no link when blocked by ${reason}`, () => {
        const root = render(inputs, { ...SHOP, ...overrides });

        expect(root.querySelector('.name a')).toBeNull();
        expect(root.querySelector('a')).toBeNull();
        expect(root.querySelector('.name')?.textContent?.trim()).toBe('Escudo protector');
      });

      it(`does not emit buy from a click on the card when blocked by ${reason}`, () => {
        const root = render(inputs, { ...SHOP, ...overrides });
        const bought = subscribeBuy();

        root.click();
        root.querySelector<HTMLElement>('.name')!.click();

        expect(bought).not.toHaveBeenCalled();
      });
    }
  });

  describe('blocked label', () => {
    const label = (root: HTMLElement): string => button(root).textContent?.trim() ?? '';

    it('says "Comprar" and stays active when nothing blocks the offer', () => {
      const root = render();

      expect(label(root)).toBe('Comprar');
      expect(button(root).disabled).toBe(false);
      expect(root.classList).toContain('can-buy');
      expect(button(root).getAttribute('aria-label')).toBe('Comprar Escudo protector');
    });

    it('names the missing coins: "Saldo insuficiente" and the amount in the notes', () => {
      const root = render({}, { ...SHOP, lack: 1250 });

      expect(label(root)).toBe('Saldo insuficiente');
      expect(button(root).disabled).toBe(true);
      expect(root.querySelector('.lack')?.textContent?.trim()).toBe('Te faltan 1.250 monedas');
      expect(button(root).getAttribute('aria-label')).toBe('Escudo protector: Saldo insuficiente');
      expect(root.classList).not.toContain('can-buy');
    });

    it('uses the singular for exactly one coin', () => {
      const root = render({}, { ...SHOP, lack: 1 });

      expect(root.querySelector('.lack')?.textContent?.trim()).toBe('Te falta 1 moneda');
    });

    it('puts the lives cap before the missing coins and hides the missing-coins note (A19)', () => {
      const maxed = render({ maxLivesReached: true }, { ...SHOP, lack: 10 });
      expect(label(maxed)).toBe('Máximo de vidas');
      expect(maxed.querySelector('.notes')?.textContent).toContain(
        'Ya tenés el máximo de vidas de este curso',
      );
      expect(maxed.querySelector('.lack')).toBeNull();

      const room = render({ livesRoom: 2 }, { ...SHOP, lack: 10 });
      expect(label(room)).toBe('Máximo de vidas');
      expect(room.querySelector('.lack')).toBeNull();
    });

    it('explains the lives cap in the notes', () => {
      const reached = render({ maxLivesReached: true });
      expect(reached.querySelector('.notes')?.textContent).toContain(
        'Ya tenés el máximo de vidas de este curso',
      );
      expect(render({ livesRoom: 1 }).querySelector('.notes')?.textContent).toContain(
        'Solo te falta 1 vida para el máximo',
      );
      expect(render({ livesRoom: 3 }).querySelector('.notes')?.textContent).toContain(
        'Solo te faltan 3 vidas para el máximo',
      );
    });

    it('puts "No disponible" before the lives cap', () => {
      const root = render({ maxLivesReached: true }, { ...SHOP, unavailable: true });

      expect(label(root)).toBe('No disponible');
    });

    it('puts "Agotada" before everything else, and hides the missing coins', () => {
      const root = render(
        { maxLivesReached: true },
        { ...SHOP, soldOut: true, unavailable: true, lack: 10 },
      );

      expect(label(root)).toBe('Agotada');
      expect(root.querySelector('.lack')).toBeNull();
    });

    it('puts a closed course before every other reason', () => {
      const root = render({ courseClosed: true }, { ...SHOP, soldOut: true });

      expect(label(root)).toBe('Curso cerrado');
      expect(button(root).disabled).toBe(true);
    });
  });

  describe('buying', () => {
    it('emits buy from a click anywhere on the card', () => {
      const root = render();
      const bought = subscribeBuy();

      root.querySelector<HTMLElement>('.name')!.click();

      expect(bought).toHaveBeenCalledTimes(1);
    });

    it('emits buy once from the button, which Enter and Space click', () => {
      const root = render();
      const bought = subscribeBuy();

      button(root).click();

      expect(bought).toHaveBeenCalledTimes(1);
    });

    it('emits nothing while the offer is blocked', () => {
      const root = render({}, { ...SHOP, lack: 5 });
      const bought = subscribeBuy();

      root.click();
      root.querySelector<HTMLElement>('.name')!.click();
      button(root).click();

      expect(bought).not.toHaveBeenCalled();
    });

    it('emits nothing for a closed course', () => {
      const root = render({ courseClosed: true });
      const bought = subscribeBuy();

      root.click();

      expect(bought).not.toHaveBeenCalled();
    });
  });

  describe('content', () => {
    it('shows the effect, the price grouped by thousands and the publication expiry', () => {
      const shop: ShopOffer = {
        ...SHOP,
        view: {
          ...SHOP.view,
          price: 2000000,
          effect: 'Absorbe 2 fallos',
          publicationExpiry: 'Disponible hasta 01/12/2026',
        },
      };
      const root = render({}, shop);

      expect(root.querySelector('.effect')?.textContent).toBe('Absorbe 2 fallos');
      expect(root.querySelector('.price .tpi-num')?.textContent).toBe('2.000.000');
      expect(root.querySelector('.expiry')?.textContent?.trim()).toBe(
        'Disponible hasta 01/12/2026',
      );
    });

    it('leaves the effect and the expiry out when the offer has none', () => {
      const root = render();

      expect(root.querySelector('.effect')).toBeNull();
      expect(root.querySelector('.expiry')).toBeNull();
    });

    it('marks an urgent stock line', () => {
      const root = render(
        {},
        {
          ...SHOP,
          soldOut: true,
          view: { ...SHOP.view, stock: { text: 'Agotada', urgent: true } },
        },
      );

      expect(root.querySelector('.notes .urgent')?.textContent).toBe('Agotada');
    });
  });
});
