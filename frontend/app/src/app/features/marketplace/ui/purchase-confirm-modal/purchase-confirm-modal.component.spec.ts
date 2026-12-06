import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MascotVisibilityService } from '../../../../core/mascot/mascot-visibility.service';
import type { MascotKind } from '../../../../core/mascot/mascot.models';
import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { PurchaseConfirmModalComponent } from './purchase-confirm-modal.component';

const OFFER: MarketplaceOffer = {
  id: 7,
  courseId: 'course-1',
  templateId: 'tpl-shield',
  itemType: 'SHIELD',
  name: 'Escudo Rúnico',
  description: 'Protege tu racha.',
  coinPrice: 350,
  limitedStock: true,
  availableStock: 3,
  configuration: { effectSummary: 'Absorbe 2 golpes' },
};

@Component({
  standalone: true,
  imports: [PurchaseConfirmModalComponent],
  template: `
    <app-purchase-confirm-modal
      [offer]="offer()"
      [balance]="balance()"
      [failed]="failed()"
      [processing]="processing()"
      [success]="success()"
      [(open)]="isOpen"
      (successAnimationDone)="animationDone = animationDone + 1"
      (stampImpact)="impacts = impacts + 1"
    >
      @if (!success()) {
        <button footer type="button" class="projected-action">Acción</button>
      }
    </app-purchase-confirm-modal>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
class ModalHostComponent {
  readonly offer = signal<MarketplaceOffer>(OFFER);
  readonly balance = signal<number | null | undefined>(1240);
  readonly isOpen = signal(false);
  readonly failed = signal(false);
  readonly processing = signal(false);
  readonly success = signal<{ name: string } | null>(null);
  animationDone = 0;
  impacts = 0;
}

describe('PurchaseConfirmModalComponent', () => {
  let fixture: ComponentFixture<ModalHostComponent>;
  let host: HTMLElement;
  const appMascot = signal<MascotKind>('ROBOT');

  beforeEach(async () => {
    appMascot.set('ROBOT');
    await TestBed.configureTestingModule({
      imports: [ModalHostComponent],
      providers: [
        provideSpanishI18n(),
        provideSpanishI18n(),
        { provide: MascotVisibilityService, useValue: { appMascot } },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ModalHostComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function open(): void {
    fixture.componentInstance.isOpen.set(true);
    fixture.detectChanges();
  }

  it('renders nothing while closed', () => {
    expect(host.querySelector('[role="dialog"]')).toBeNull();
    expect(host.querySelector('.projected-action')).toBeNull();
  });

  it('renders the offer it confirms when open', () => {
    open();

    expect(host.querySelector('[role="dialog"]')?.textContent).toContain('Escudo Rúnico');
  });

  function setOffer(patch: Partial<MarketplaceOffer>): void {
    fixture.componentInstance.offer.set({ ...OFFER, ...patch });
    open();
  }

  function balanceText(): string {
    return Array.from(host.querySelector('.balance')?.children ?? [])
      .map(child => child.textContent?.replace('menos', '').replace(/\s+/g, ' ').trim())
      .join(' ');
  }

  function fact(label: string): string {
    const row = Array.from(host.querySelectorAll('.facts div')).find(
      item => item.querySelector('dt')?.textContent?.trim() === label,
    );
    return row?.querySelector('dd')?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  }

  it('stamps the purchased item inside the success step', () => {
    open();
    expect(host.querySelector('.stamp')).toBeNull();

    fixture.componentInstance.success.set({ name: 'Escudo Rúnico' });
    fixture.detectChanges();

    const stage = host.querySelector('[role="dialog"] .result .stage');
    expect(stage?.getAttribute('aria-hidden')).toBe('true');
    expect(stage?.querySelector('.art app-item-icon-3d')).not.toBeNull();
    expect(stage?.querySelector('.stamp')?.textContent).toContain('Comprado');
    expect(stage?.querySelectorAll('.coin generic-item-icon').length).toBe(12);
    expect(stage?.querySelector('.wave')).not.toBeNull();
  });

  it('is titled "Confirmar compra" and can be closed', () => {
    open();

    expect(host.querySelector('[role="dialog"] h2')?.textContent).toContain('Confirmar compra');

    host.querySelector<HTMLButtonElement>('[role="dialog"] header button')?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.isOpen()).toBe(false);
    expect(host.querySelector('[role="dialog"]')).toBeNull();
  });

  it('shows the item block with its type badge, name, description and art', () => {
    open();

    const item = host.querySelector('.item');
    expect(item?.querySelector('generic-badge')?.textContent).toContain('Escudo');
    expect(item?.querySelector('h3')?.textContent).toContain('Escudo Rúnico');
    expect(item?.querySelector('p')?.textContent).toContain('Protege tu racha.');
    // The item turns in 3D, as on its offer card.
    expect(item?.querySelector('.art app-item-icon-3d')).not.toBeNull();
  });

  it('uses the shared type labels or a custom badgeLabel when present', () => {
    setOffer({ itemType: 'BOOST_XP' });
    expect(host.querySelector('.item generic-badge')?.textContent).toContain('Potenciador de XP');

    setOffer({ itemType: 'LIFE' });
    expect(host.querySelector('.item generic-badge')?.textContent).toContain('Vida extra');

    setOffer({ itemType: 'SHIELD', badgeLabel: 'Épico' });
    expect(host.querySelector('.item generic-badge')?.textContent).toContain('Épico');
  });

  it('shows the effect summary and stock availability in the item facts', () => {
    setOffer({ totalStock: 10 });

    expect(fact('Efecto')).toBe('Absorbe 2 golpes');
    expect(fact('Disponibilidad')).toBe('Quedan 3 de 10');

    setOffer({ limitedStock: false, availableStock: null });
    expect(fact('Disponibilidad')).toBe('Sin límite de unidades');
  });

  it('shows shield charges (uses) and challenge applicability when present in the model', () => {
    setOffer({
      itemType: 'SHIELD',
      configuration: {
        charges: 2,
        applicableChallenges: 'THEORETICAL_ONLY',
        effectSummary: 'Absorbe 2 golpes',
      },
    });

    expect(fact('Efecto')).toBe('Absorbe 2 golpes');
    expect(fact('Protecciones')).toBe('2 protecciones');
    expect(fact('Dónde sirve')).toBe('Sirve solo en cuestionarios teóricos');
  });

  it('shows boost multiplier, duration or exam uses, consumption rule and summary', () => {
    setOffer({
      itemType: 'BOOST_XP',
      configuration: {
        multiplier: 2,
        boostMode: 'TTL',
        durationMinutes: 30,
        consumptionRule: 'ALWAYS_CONSUME',
        effectSummary: 'Doble XP durante media hora',
      },
    });

    expect(fact('Efecto')).toBe('Multiplica por 2 la XP que ganás');
    expect(fact('Cuándo aplica')).toBe('Durante 30 minutos desde que lo equipás');
    expect(fact('Consumo')).toBe('Se gasta en cada intento, apruebes o no');
    expect(fact('Resumen')).toBe('Doble XP durante media hora');

    setOffer({
      itemType: 'BOOST_COINS',
      configuration: {
        multiplier: 1.5,
        boostMode: 'PER_EXAM',
        attempts: 3,
        consumptionRule: 'CONSUME_ON_PASS_ONLY',
      },
    });

    expect(fact('Efecto')).toBe('Multiplica por 1,5 las monedas que ganás');
    expect(fact('Cuándo aplica')).toBe('En tus próximos 3 intentos');
    expect(fact('Consumo')).toBe('Solo se gasta si aprobás');
  });

  it('shows extra lives granted for LIFE offers', () => {
    setOffer({
      itemType: 'LIFE',
      configuration: { livesGranted: 2 },
    });

    expect(fact('Vidas')).toBe('Te da 2 vidas extra');
  });

  it('omits the validity row without a publication expiry', () => {
    open();

    expect(host.querySelector('[role="dialog"]')).not.toBeNull();
    expect(fact('Vigencia')).toBe('');
  });

  it('shows a validity row when publicationExpiresAt is present', () => {
    setOffer({ publicationExpiresAt: '2026-11-30T23:59:59Z' });

    expect(fact('Vigencia')).toBe('Disponible hasta 30/11/2026');
  });

  it('shows the balance, the price and what is left', () => {
    setOffer({ coinPrice: 400 });

    expect(balanceText()).toBe('Tu saldo 1.240 monedas Precio − 400 monedas Te quedan 840 monedas');
    expect(host.querySelector('.balance .neg')?.textContent).toContain('400');
  });

  it('shows "Te quedan 0 monedas" when the balance equals the price', () => {
    fixture.componentInstance.balance.set(400);
    setOffer({ coinPrice: 400 });

    expect(balanceText()).toContain('Te quedan 0 monedas');
  });

  it('says "Te falta 1 moneda" when exactly one coin is missing', () => {
    fixture.componentInstance.balance.set(399);
    setOffer({ coinPrice: 400 });

    expect(balanceText()).toContain('Te falta 1 moneda');
  });

  it('is a description list and keeps the minus sign for screen readers', () => {
    setOffer({ coinPrice: 400 });

    const list = host.querySelector('dl.balance');
    expect(list?.querySelectorAll(':scope > dt').length).toBe(3);
    expect(list?.querySelectorAll(':scope > dd').length).toBe(3);
    expect(list?.querySelector('.neg .visually-hidden')?.textContent).toContain('menos');
  });

  it('says how many coins are missing when the balance does not reach', () => {
    fixture.componentInstance.balance.set(100);
    setOffer({ coinPrice: 400 });

    expect(balanceText()).toContain('Te faltan 300 monedas');
    expect(balanceText()).not.toContain('Te quedan');
  });

  it('hides the balance block while the balance is unknown and still shows the item price in facts', () => {
    fixture.componentInstance.balance.set(null);
    open();
    expect(host.querySelector('.balance')).toBeNull();
    expect(fact('Precio')).toBe('350 monedas');

    fixture.componentInstance.balance.set(undefined);
    fixture.detectChanges();
    expect(host.querySelector('.balance')).toBeNull();
    expect(fact('Precio')).toBe('350 monedas');
  });

  it('projects [footer] content into the modal footer slot', () => {
    open();

    const action = host.querySelector('.projected-action');
    expect(action).not.toBeNull();
    expect(action?.closest('[role="dialog"] footer')).not.toBeNull();
    expect(action?.closest('.tpi-modal-body')).toBeNull();
  });

  function mood(): string | null {
    return host.querySelector('generic-mascot [data-mood]')?.getAttribute('data-mood') ?? null;
  }

  it('stages the mascot only when open, centred at rest, and tracks the pointer inside the modal', () => {
    vi.useFakeTimers();
    try {
      // Closed modal: mascot is not mounted, so pointer movement on the page does not affect it.
      expect(host.querySelector('generic-mascot')).toBeNull();
      window.dispatchEvent(new PointerEvent('pointermove', { clientX: 800, clientY: 600 }));
      vi.advanceTimersByTime(500);

      open();

      const rig = host.querySelector('[role="dialog"] .rig');
      const mascot = rig?.querySelector('generic-mascot');
      const pupils = mascot?.querySelector<SVGGElement>('.m-pupil-g');
      const body = mascot?.querySelector<SVGRectElement>('.m-body');
      expect(mascot).not.toBeNull();
      expect(rig?.querySelector('generic-card .item h3')?.textContent).toContain('Escudo Rúnico');
      expect(mood()).toBe('idle');
      expect(pupils?.style.transform).toBe('');

      vi.spyOn(body!, 'getBoundingClientRect').mockReturnValue({
        left: 200,
        top: 80,
        width: 100,
        height: 80,
      } as DOMRect);

      window.dispatchEvent(new PointerEvent('pointermove', { clientX: 500, clientY: 220 }));
      vi.advanceTimersByTime(1500);
      expect(pupils?.style.transform).toContain('translate(');
    } finally {
      vi.useRealTimers();
    }
  });

  it('opens the modal without a mascot when the organization has none', () => {
    appMascot.set('NONE');
    open();

    expect(host.querySelector('[role="dialog"]')).not.toBeNull();
    expect(host.querySelector('app-platform-mascot')).toBeNull();
    expect(host.querySelector('generic-mascot')).toBeNull();
  });

  it('makes the mascot react to a failed purchase request', () => {
    fixture.componentInstance.failed.set(true);
    open();

    expect(mood()).toBe('oops');
  });

  describe('processing step', () => {
    it('keeps the item and the details, and says it is processing in place of the description', () => {
      fixture.componentInstance.processing.set(true);
      setOffer({ publicationExpiresAt: '2026-11-30T23:59:59Z' });

      const dialog = host.querySelector('[role="dialog"]');
      const item = dialog?.querySelector('.rig generic-card .item');
      const status = item?.querySelector('.processing');
      expect(status?.getAttribute('role')).toBe('status');
      expect(status?.textContent).toContain('Procesando la compra');
      expect(item?.textContent).toContain('Escudo Rúnico');
      expect(dialog?.querySelector('.facts')).not.toBeNull();
    });

    it('hops a coin to the price and sparkles the item only while it processes', () => {
      open();
      expect(host.querySelector('.balance .pay-coin')).toBeNull();
      expect(host.querySelector('.twinkle')).toBeNull();

      fixture.componentInstance.processing.set(true);
      fixture.detectChanges();

      const coin = host.querySelector('[role="dialog"] .detail.busy .balance .pay-coin');
      expect(coin?.getAttribute('aria-hidden')).toBe('true');
      expect(coin?.querySelector('generic-item-icon')).not.toBeNull();
      const twinkles = host.querySelectorAll('.item .art-slot .twinkle');
      expect(twinkles.length).toBe(6);
      expect(twinkles[0]?.getAttribute('aria-hidden')).toBe('true');
      // The balance keeps its three rows: the coin is not one of them.
      expect(host.querySelectorAll('.balance > dt').length).toBe(3);
    });

    it('makes the mascot think', () => {
      fixture.componentInstance.processing.set(true);
      open();

      expect(mood()).toBe('thinking');
    });

    it('shows the item, the details and an idle mascot when it is not processing', () => {
      setOffer({ publicationExpiresAt: '2026-11-30T23:59:59Z' });

      const dialog = host.querySelector('[role="dialog"]');
      expect(dialog?.querySelector('.item')).not.toBeNull();
      expect(dialog?.querySelector('.facts')).not.toBeNull();
      expect(dialog?.textContent).not.toContain('Procesando la compra');
      expect(mood()).toBe('idle');
    });
  });

  describe('success step', () => {
    beforeEach(() => {
      fixture.componentInstance.success.set({ name: 'Escudo Rúnico' });
      open();
    });

    it('is titled "¡Compra exitosa!" and says where the item went', () => {
      const dialog = host.querySelector('[role="dialog"]');
      expect(dialog?.querySelector('h2')?.textContent).toContain('¡Compra exitosa!');
      const result = dialog?.querySelector('.rig generic-card .result');
      expect(result?.querySelector('.stage')?.getAttribute('aria-hidden')).toBe('true');
      expect(result?.querySelector('h3')?.textContent).toContain('Escudo Rúnico');
      expect(result?.textContent).toContain('Escudo Rúnico ya está en tu inventario.');
      const receipt = result?.querySelector('.receipt');
      expect(receipt?.textContent).toContain('Pagaste');
      expect(receipt?.querySelector('.neg')?.textContent).toContain('350');
      expect(mood()).toBe('happy');
    });

    it('announces the success politely, since the page closes the dialog by itself', () => {
      const result = host.querySelector('[role="dialog"] .result');
      expect(result?.getAttribute('role')).toBe('status');
      expect(result?.getAttribute('aria-live')).toBe('polite');
    });

    it('leaves out the confirmation details and has no footer action', () => {
      const dialog = host.querySelector('[role="dialog"]');
      expect(dialog?.querySelector('.item')).toBeNull();
      expect(dialog?.querySelector('.balance')).toBeNull();
      expect(dialog?.querySelector('footer button')).toBeNull();
      expect(dialog?.textContent).not.toContain('Listo');
    });

    it('says the stamp is done when its own animation ends, not when one inside it does', () => {
      const stamp = host.querySelector<HTMLElement>('[role="dialog"] .result .stamp');
      const inner = document.createElement('span');
      stamp?.appendChild(inner);
      inner.dispatchEvent(new Event('animationend', { bubbles: true }));
      expect(fixture.componentInstance.animationDone).toBe(0);

      stamp?.dispatchEvent(new Event('animationend', { bubbles: true }));
      expect(fixture.componentInstance.animationDone).toBe(1);
    });

    it('can still be closed early with the X', () => {
      host.querySelector<HTMLButtonElement>('[role="dialog"] header button')?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.isOpen()).toBe(false);
    });

    function receiptText(): string {
      return host.querySelector('.receipt')?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
    }

    it('lists the item effect in the receipt', () => {
      expect(receiptText()).toContain('Absorbe 2 golpes');
    });

    it('lists the effect of an item whose type labels it its own way, without a summary', () => {
      setOffer({ configuration: { charges: 2 } });

      expect(receiptText()).toContain('Protecciones');
      expect(receiptText()).toContain('2 protecciones');
      expect(receiptText()).not.toContain('Disponibilidad');
    });

    it('leaves the effect out of the receipt for an item without one, never its stale stock', () => {
      setOffer({ configuration: undefined });

      expect(receiptText()).toContain('Pagaste');
      expect(host.querySelectorAll('.receipt dt').length).toBe(1);
      expect(receiptText()).not.toContain('Disponibilidad');
    });

    it('waits for the wave animation before the stamp impact', () => {
      expect(fixture.componentInstance.impacts).toBe(0);

      host
        .querySelector('[role="dialog"] .result .wave')
        ?.dispatchEvent(new Event('animationstart'));
      expect(fixture.componentInstance.impacts).toBe(1);
    });
  });

  describe('success step with reduced motion', () => {
    afterEach(() => vi.unstubAllGlobals());

    it('hits the stamp right away, since the wave that marks the impact is not drawn', () => {
      vi.stubGlobal('matchMedia', (query: string) => ({
        matches: query.includes('reduce'),
        media: query,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
        addListener: vi.fn(),
        removeListener: vi.fn(),
      }));

      fixture.componentInstance.success.set({ name: 'Escudo Rúnico' });
      open();

      expect(fixture.componentInstance.impacts).toBe(1);
    });
  });
});
