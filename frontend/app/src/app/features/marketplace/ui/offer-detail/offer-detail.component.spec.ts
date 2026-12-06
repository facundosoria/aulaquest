import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericItemIcon } from '@2026-p4-fe/ui';

import { StorefrontOffer } from '../../data-access/offer-detail.models';
import { OfferDetailComponent } from './offer-detail.component';

function offer(overrides: Partial<StorefrontOffer> = {}): StorefrontOffer {
  return {
    id: 1,
    courseId: 'COURSE_PROG4_2026',
    templateId: 'tpl-shield-base',
    itemType: 'SHIELD',
    name: 'Escudo Rúnico de Laboratorio',
    description: 'Te protege cuando un desafío te sale mal.',
    coinPrice: 350,
    totalStock: 10,
    availableStock: 8,
    limitedStock: true,
    active: true,
    configuration: { charges: 2, applicableChallenges: 'ALL' },
    ...overrides,
  };
}

describe('OfferDetailComponent', () => {
  let fixture: ComponentFixture<OfferDetailComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OfferDetailComponent],
      providers: [provideSpanishI18n(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(OfferDetailComponent);
    host = fixture.nativeElement as HTMLElement;
    show(offer());
  });

  function show(value: StorefrontOffer): void {
    fixture.componentRef.setInput('offer', value);
    fixture.detectChanges();
  }

  /** Term/definition pairs of the definition list, in the order they are read. */
  function definitions(): [string, string][] {
    return Array.from(host.querySelectorAll('dl dt')).map(term => [
      term.textContent?.trim() ?? '',
      term.nextElementSibling?.textContent?.trim() ?? '',
    ]);
  }

  function definitionOf(term: string): string | undefined {
    return definitions().find(([label]) => label === term)?.[1];
  }

  it('shows the offer name as the page heading and the item type in a badge', () => {
    expect(host.querySelector('h1')?.textContent?.trim()).toBe('Escudo Rúnico de Laboratorio');
    expect(host.querySelector('generic-badge')?.textContent?.trim()).toBe('Escudo');
    expect(host.querySelector('generic-item-icon')).not.toBeNull();

    show(offer({ itemType: 'BOOST_COINS', configuration: {} }));

    expect(host.querySelector('generic-badge')?.textContent?.trim()).toBe('Potenciador de monedas');
  });

  it('draws the stored icon, not the deprecated icon text', () => {
    show(offer({ icon: 'potion-violet', iconShape: 3, iconVariant: 'crimson' }));

    const icon = fixture.debugElement.query(By.directive(GenericItemIcon))
      .componentInstance as GenericItemIcon;
    expect([icon.kind(), icon.tier(), icon.variant()]).toEqual(['shield', 3, 'crimson']);
  });

  it('prefers badgeLabel over itemTypeLabel when provided', () => {
    show(offer({ badgeLabel: 'Destacada' }));

    expect(host.querySelector('generic-badge')?.textContent?.trim()).toBe('Destacada');
  });

  it('shows the description when the offer has one', () => {
    expect(host.querySelector('p.description')?.textContent?.trim()).toBe(
      'Te protege cuando un desafío te sale mal.',
    );
  });

  it('does not leave an empty paragraph when the offer has no description', () => {
    show(offer({ description: null }));

    expect(host.querySelector('p.description')).toBeNull();
    const paragraphs = Array.from(host.querySelectorAll('p'));
    expect(paragraphs.every(paragraph => (paragraph.textContent ?? '').trim() !== '')).toBe(true);

    show(offer({ description: '   ' }));

    expect(host.querySelector('p.description')).toBeNull();
  });

  it('shows the price and the availability in the definition list', () => {
    expect(definitionOf('Precio')).toBe('350 monedas');
    expect(definitionOf('Disponibilidad')).toBe('Quedan 8 de 10');

    show(offer({ limitedStock: false, totalStock: null, availableStock: null }));

    expect(definitionOf('Disponibilidad')).toBe('Sin límite de unidades');

    show(offer({ totalStock: 5, availableStock: 1 }));

    expect(definitionOf('Disponibilidad')).toBe('Queda 1 de 5');

    show(
      offer({
        itemType: 'AI_CREDITS',
        limitedStock: false,
        totalStock: null,
        availableStock: null,
        configuration: { creditsQuantity: 50, packagesAvailable: 1500 },
      }),
    );

    expect(definitionOf('Disponibilidad')).toBe('Quedan 1.500 paquetes');

    show(
      offer({
        itemType: 'AI_CREDITS',
        limitedStock: false,
        totalStock: null,
        availableStock: null,
        configuration: { creditsQuantity: 50 },
      }),
    );

    expect(definitionOf('Disponibilidad')).toBe('Cupo de paquetes sin informar');
  });

  it('shows every effect line as a term and its definition', () => {
    show(
      offer({
        itemType: 'BOOST_XP',
        configuration: {
          multiplier: 2,
          boostMode: 'TTL',
          durationMinutes: 60,
          consumptionRule: 'CONSUME_ON_PASS_ONLY',
        },
      }),
    );

    expect(definitions()).toEqual([
      ['Precio', '350 monedas'],
      ['Disponibilidad', 'Quedan 8 de 10'],
      ['Efecto', 'Multiplica por 2 la XP que ganás'],
      ['Cuándo aplica', 'Durante 60 minutos desde que lo equipás'],
      ['Consumo', 'Solo se gasta si aprobás'],
    ]);
  });

  it('pairs every term with a definition so a screen reader reads them together', () => {
    const terms = Array.from(host.querySelectorAll('dl dt'));

    expect(terms.length).toBeGreaterThan(0);
    expect(terms.every(term => term.nextElementSibling?.tagName === 'DD')).toBe(true);
  });

  it('shows the summary only when the backend sends one', () => {
    expect(definitionOf('Resumen')).toBeUndefined();

    show(
      offer({
        configuration: {
          charges: 2,
          applicableChallenges: 'ALL',
          effectSummary: 'Bloquea 2 fallos.',
        },
      }),
    );

    expect(definitionOf('Resumen')).toBe('Bloquea 2 fallos.');

    show(offer({ configuration: { charges: 2, effectSummary: '  ' } }));

    expect(definitionOf('Resumen')).toBeUndefined();
  });

  it('shows the publication expiration when present and omits it otherwise', () => {
    expect(definitionOf('Vigencia')).toBeUndefined();

    show(offer({ publicationExpiresAt: '2026-11-30T23:59:59Z' }));

    expect(definitionOf('Vigencia')).toBe('Disponible hasta 30/11/2026');
  });

  it('shows max lives warning callout when maxLivesReached is true', () => {
    fixture.componentRef.setInput('maxLivesReached', true);
    fixture.detectChanges();

    const callout = host.querySelector('generic-callout[tone="warning"]');
    expect(callout).not.toBeNull();
    expect(callout?.textContent).toContain('Ya tenés el máximo de vidas de este curso');
  });

  it('warns that the offer cannot be bought when it grants more lives than are left', () => {
    fixture.componentRef.setInput('livesRoom', 1);
    fixture.detectChanges();

    const callout1 = host.querySelector('generic-callout[tone="warning"]');
    expect(callout1).not.toBeNull();
    expect(callout1?.textContent).toContain('(te falta 1), así que no podés comprarla');

    fixture.componentRef.setInput('livesRoom', 2);
    fixture.detectChanges();

    const callout2 = host.querySelector('generic-callout[tone="warning"]');
    expect(callout2?.textContent).toContain('(te faltan 2), así que no podés comprarla');
  });

  it('does not leave a static title attribute on any element, which browsers show as a tooltip', () => {
    expect(host.querySelectorAll('[title]').length).toBe(0);
  });
});
