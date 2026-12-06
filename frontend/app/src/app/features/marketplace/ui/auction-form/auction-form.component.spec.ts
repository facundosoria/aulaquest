import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { expect } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { AuctionFormValue, AuctionOfferOption } from '../../data-access/auction-form';
import { ItemArtComponent } from '../item-art/item-art.component';
import { AuctionFormComponent, AuctionTemplateOption } from './auction-form.component';

const TEMPLATES: AuctionTemplateOption[] = [
  { templateId: 'shield', itemType: 'SHIELD', name: 'Escudo', description: 'Absorbe fallos' },
  { templateId: 'boost_xp', itemType: 'BOOST_XP', name: 'Potenciador de XP', description: 'XP' },
];

describe('AuctionFormComponent', () => {
  let fixture: ComponentFixture<AuctionFormComponent>;
  let submitted: AuctionFormValue[];
  let cancelled: number;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AuctionFormComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AuctionFormComponent);
    fixture.componentRef.setInput('templates', TEMPLATES);
    submitted = [];
    cancelled = 0;
    fixture.componentInstance.submitted.subscribe(value => submitted.push(value));
    fixture.componentInstance.cancelled.subscribe(() => cancelled++);
    fixture.detectChanges();
  });

  afterEach(() => TestBed.resetTestingModule());

  function text(): string {
    return textOf(fixture);
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => candidate.textContent?.trim() === label,
    );
  }

  function next(): void {
    button('Siguiente')?.click();
    fixture.detectChanges();
  }

  it('asks for the credits of an AI credits package with the same texts as the offer form', () => {
    fixture.componentRef.setInput('templates', [
      ...TEMPLATES,
      {
        templateId: 'tpl-ai-credits',
        itemType: 'AI_CREDITS',
        name: 'Paquete de Créditos de IA',
        defaultCreditsQuantity: 50,
      },
    ]);
    fixture.detectChanges();
    const option = Array.from(
      elementOf(fixture).querySelectorAll<HTMLInputElement>('input[type=radio]'),
    ).find(input => input.value === 'tpl-ai-credits');
    option?.click();
    fixture.detectChanges();
    next();

    expect(fixture.componentInstance.value().credits).toBe('50');
    expect(text()).toContain('Créditos de IA por paquete');
    expect(text()).toContain(
      'Cada compra le da al alumno 50 créditos para consultar a los tutores de IA.',
    );
    expect(text()).toContain('50 créditos de IA para consultar a los tutores');
    expect(text()).not.toContain('Desafíos que protege');

    fixture.componentInstance.patch({ credits: '15' });
    next();

    expect(fixture.componentInstance.step()).toBe(1);
    expect(text()).toContain('Los créditos tienen que ser un múltiplo de 10, hasta 10000.');
  });

  it('puts the opening error on the time field when the time is the part missing', () => {
    const form = fixture.componentInstance;
    form.patch({
      templateId: 'shield',
      itemType: 'SHIELD',
      finalPhase: '30',
      launch: 'SCHEDULED',
      start: '',
    });
    form.step.set(3);
    fixture.detectChanges();
    const date = elementOf(fixture).querySelector<HTMLInputElement>(
      'generic-date-field input.tpi-control',
    )!;
    date.value = '01/01/2030';
    date.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    button('Programar subasta')?.click();
    fixture.detectChanges();

    expect(submitted).toEqual([]);
    const time = elementOf(fixture).querySelector<HTMLElement>('generic-time-field')!;
    expect(time.querySelector('[aria-invalid="true"]')).not.toBeNull();
    expect(textOf(time)).toContain('Elegí una apertura en el futuro.');
    expect(date.getAttribute('aria-invalid')).toBeNull();
  });

  it('walks the four steps of the prototype', () => {
    const steps = Array.from(elementOf(fixture).querySelectorAll('generic-stepper li')).map(step =>
      textOf(step as HTMLElement).trim(),
    );
    expect(steps.join(' | ')).toContain('Tipo de ítem');
    expect(steps.join(' | ')).toContain('Apertura');
    expect(text()).toContain('Elegí qué vas a subastar');
    expect(elementOf(fixture).querySelector('app-help-hint')).not.toBeNull();
  });

  it('cancels from the first step and asks for a template before moving on', () => {
    button('Cancelar')?.click();
    expect(cancelled).toBe(1);

    next();
    expect(text()).toContain('Elegí una plantilla base.');
    expect(text()).toContain('Elegí qué vas a subastar');
  });

  it('shows the mechanics of the chosen type and only the visible rules for visible bidding', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'boost_xp', itemType: 'BOOST_XP' });
    next();
    expect(text()).toContain('Multiplicador');
    expect(text()).not.toContain('Cargas');

    next();
    expect(text()).toContain('Fase final ciega (minutos)');
    form.patch({ mode: 'BLIND' });
    fixture.detectChanges();
    expect(text()).not.toContain('Fase final ciega (minutos)');
    expect(text()).not.toContain('Incremento mínimo por puja');
  });

  it('lets the professor set and submit shield exam eligibility', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'shield', itemType: 'SHIELD', usableInExams: false });
    next();
    fixture.detectChanges();

    expect(text()).toContain('¿Se puede usar en exámenes?');
    const toggle = elementOf(fixture).querySelector<HTMLInputElement>(
      'generic-switch input[type="checkbox"]',
    );
    expect(toggle).not.toBeNull();
    expect(toggle?.checked).toBe(false);
    expect(form.value().usableInExams).toBe(false);

    toggle?.click();
    fixture.detectChanges();
    expect(form.value().usableInExams).toBe(true);
  });

  it('starts a shield from the exam eligibility its template defaults to', () => {
    fixture.componentRef.setInput('templates', [{ ...TEMPLATES[0], defaultUsableInExams: false }]);
    fixture.detectChanges();

    elementOf(fixture)
      .querySelector<HTMLInputElement>('generic-option-cards input[type="radio"]')
      ?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.value().templateId).toBe('shield');
    expect(fixture.componentInstance.value().usableInExams).toBe(false);
  });

  it('lets the professor choose where a booster applies and whether it works in exams', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'boost_xp', itemType: 'BOOST_XP', usableInExams: false });
    next();
    fixture.detectChanges();

    expect(text()).toContain('¿Se puede usar en exámenes?');
    const toggle = elementOf(fixture).querySelector<HTMLInputElement>(
      'generic-switch input[type="checkbox"]',
    );
    expect(toggle?.checked).toBe(false);
    toggle?.click();
    fixture.detectChanges();
    expect(form.value().usableInExams).toBe(true);
  });

  it('starts a booster from the scope and exam eligibility of its template', () => {
    fixture.componentRef.setInput('templates', [
      {
        ...TEMPLATES[1],
        defaultApplicableChallenges: 'PRACTICAL_ONLY',
        defaultUsableInExams: false,
      },
    ]);
    fixture.detectChanges();

    elementOf(fixture)
      .querySelector<HTMLInputElement>('generic-option-cards input[type="radio"]')
      ?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.value().templateId).toBe('boost_xp');
    expect(fixture.componentInstance.value().applies).toBe('PRACTICAL_ONLY');
    expect(fixture.componentInstance.value().usableInExams).toBe(false);
  });

  it('explains the re-bid switch with a help hint instead of a hint under it', () => {
    const form = fixture.componentInstance;
    const rebidHints = (): HelpHintComponent[] =>
      fixture.debugElement
        .queryAll(By.directive(HelpHintComponent))
        .map(hint => hint.componentInstance as HelpHintComponent)
        .filter(hint => hint.topic()?.id === 'auctionRebid');
    form.patch({ templateId: 'shield', itemType: 'SHIELD' });
    form.step.set(2);
    fixture.detectChanges();
    expect(rebidHints()).toHaveLength(0);

    form.patch({ mode: 'BLIND' });
    fixture.detectChanges();
    expect(rebidHints()).toHaveLength(1);
    const toggle = elementOf(fixture).querySelector('generic-switch');
    expect(toggle?.textContent).toContain('Permitir volver a ofertar tras retirar');
    expect(toggle?.textContent).not.toContain('Si un alumno retira su oferta');
    const help = elementOf(fixture).querySelector('.switch-help app-help-hint button');
    expect(help?.getAttribute('aria-label')).toBe('Ayuda: Volver a ofertar');
    expect(toggle?.contains(help ?? null)).toBe(false);
  });

  it('offers the re-bid after withdrawal switch only for a blind auction', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'shield', itemType: 'SHIELD' });
    form.step.set(2);
    fixture.detectChanges();
    expect(text()).not.toContain('Permitir volver a ofertar tras retirar');

    form.patch({ mode: 'BLIND' });
    fixture.detectChanges();
    expect(text()).toContain('Permitir volver a ofertar tras retirar');
    const toggle = elementOf(fixture).querySelector<HTMLInputElement>(
      'generic-switch input[type="checkbox"]',
    );
    expect(toggle?.checked).toBe(false);

    toggle?.click();
    fixture.detectChanges();
    expect(form.value().allowRebidAfterWithdrawal).toBe(true);

    form.patch({ launch: 'OPEN' });
    form.step.set(3);
    fixture.detectChanges();
    button('Abrir subasta')?.click();
    expect(submitted[0].allowRebidAfterWithdrawal).toBe(true);
  });

  it('says in words what the asterisk of the required fields means', () => {
    const note = 'Los campos con * son obligatorios.';
    expect(text()).not.toContain(note);

    fixture.componentInstance.patch({ templateId: 'shield', itemType: 'SHIELD' });
    next();
    expect(text()).toContain(note);

    next();
    expect(text()).toContain(note);
  });

  it('previews the lot as the students see it', () => {
    fixture.componentInstance.patch({
      templateId: 'shield',
      itemType: 'SHIELD',
      name: 'Escudo del final',
    });
    fixture.detectChanges();

    const preview = elementOf(fixture).querySelector('aside app-auction-card');
    expect(preview?.textContent).toContain('Escudo del final');
    expect(preview?.querySelector('button')).toBeNull();
    // The card name sits under the "Vista previa" heading, not next to it.
    expect(preview?.querySelector('h3')?.textContent).toContain('Escudo del final');
    expect(preview?.querySelector('h2')).toBeNull();
    // A long name wraps instead of hiding behind a mouse-only native tooltip.
    expect(preview?.querySelector('h3')?.hasAttribute('title')).toBe(false);
  });

  it('previews the re-bid after withdrawal rule of a blind auction as it is set', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'shield', itemType: 'SHIELD', mode: 'BLIND' });
    fixture.detectChanges();
    const rebid = (): string | undefined =>
      elementOf(fixture).querySelector('aside app-auction-card .rules-rebid')?.textContent?.trim();
    expect(rebid()).toBe('Retirar la oferta es definitivo');

    form.patch({ allowRebidAfterWithdrawal: true });
    fixture.detectChanges();
    expect(rebid()).toBe('Se puede volver a ofertar tras retirar');
  });

  it('submits the whole form with the chosen opening', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'shield', itemType: 'SHIELD' });
    next();
    next();
    next();
    expect(text()).toContain('Cuándo se abre');
    // "Abrir ahora" is offered next to the draft and the scheduled opening.
    expect(text()).toContain('Abrir ahora');
    form.patch({ launch: 'OPEN' });
    fixture.detectChanges();

    button('Abrir subasta')?.click();
    expect(submitted.length).toBe(1);
    expect(submitted[0].launch).toBe('OPEN');
    expect(submitted[0].templateId).toBe('shield');
  });

  it('offers no lot icon until tpi-market stores it, and submits none', () => {
    const form = fixture.componentInstance;
    const pick = (id: string): void =>
      (form as unknown as { pickTemplate(templateId: string): void }).pickTemplate(id);
    pick('shield');
    form.step.set(1);
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('app-item-icon-picker')).toBeNull();
    form.patch({ launch: 'OPEN' });
    form.step.set(3);
    fixture.detectChanges();

    button('Abrir subasta')?.click();

    expect(submitted[0]).toEqual(expect.objectContaining({ iconShape: 1, iconVariant: 'default' }));
    pick('boost_xp');
    expect(form.value()).toEqual(expect.objectContaining({ iconShape: 1, iconVariant: 'default' }));
  });

  it('keeps the submit button busy while saving', () => {
    fixture.componentRef.setInput('saving', true);
    fixture.componentInstance.step.set(3);
    fixture.detectChanges();

    expect(button('Guardando…')?.disabled).toBe(true);
  });
  function focusedStep(): string | undefined {
    const focused = document.activeElement;
    return focused?.matches('fieldset.pane')
      ? focused.querySelector('legend')?.textContent?.trim()
      : undefined;
  }

  it('moves the focus to the step it opens, or back to the step with errors', async () => {
    next();
    await fixture.whenStable();
    expect(focusedStep()).toBe('Elegí qué vas a subastar');

    fixture.componentInstance.patch({ templateId: 'shield', itemType: 'SHIELD' });
    next();
    await fixture.whenStable();
    expect(focusedStep()).toBe('Información y mecánica');

    button('Atrás')?.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(focusedStep()).toBe('Elegí qué vas a subastar');
  });
  it('names each group that has a help button by its title alone, not by the button', () => {
    const groups = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('fieldset'),
    ).filter(group => group.querySelector('legend app-help-hint'));
    expect(groups.length).toBeGreaterThan(0);
    for (const group of groups) {
      const id = group.getAttribute('aria-labelledby');
      const title = id ? group.ownerDocument.getElementById(id) : null;
      expect(title?.textContent?.trim()).toBeTruthy();
      expect(title?.textContent).not.toContain('Ayuda');
      expect(group.querySelector('legend')?.contains(title)).toBe(true);
    }
  });

  it('shows placeholder preview without fake boost mechanics before choosing a template (P10)', () => {
    const preview = elementOf(fixture).querySelector('aside app-auction-card');
    expect(preview?.textContent).toContain('Elegí un ítem para la subasta');
    expect(preview?.textContent).not.toContain('x1,5');
    expect(preview?.textContent).not.toContain('120 min');
  });

  it('validates charges on blur and never shows invalid charges in preview (R4, R5)', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'shield', itemType: 'SHIELD' });
    form.step.set(1);
    fixture.detectChanges();

    const chargesInput = Array.from(
      elementOf(fixture).querySelectorAll<HTMLElement>('generic-input'),
    )
      .find(el => el.textContent?.includes('Cargas'))
      ?.querySelector<HTMLInputElement>('input');
    expect(chargesInput).toBeTruthy();

    for (const bad of ['0', '100', '-1', '1.5', '1e1']) {
      chargesInput!.value = bad;
      chargesInput!.dispatchEvent(new Event('input'));
      chargesInput!.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
      fixture.detectChanges();

      expect(text()).toContain('Ingresá de 1 a 99 cargas.');
      const preview = elementOf(fixture).querySelector('aside app-auction-card');
      expect(preview?.textContent).not.toContain(`Cargas: ${bad}`);
    }
  });

  it('shows invalid date error for impossible closing date 31/02 and shows finalPhase errors (R6)', () => {
    const form = fixture.componentInstance;
    form.patch({ templateId: 'shield', itemType: 'SHIELD', finalPhase: '0' });
    form.step.set(2);
    fixture.detectChanges();

    const dateInput = elementOf(fixture).querySelector<HTMLInputElement>(
      'generic-date-field input.tpi-control',
    )!;
    dateInput.value = '31/02/2026';
    dateInput.dispatchEvent(new Event('input', { bubbles: true }));
    dateInput.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();

    expect(text()).toContain('Escribí una fecha real con el formato dd/mm/aaaa.');

    next();
    expect(form.step()).toBe(2);
    expect(text()).toContain('Ingresá los minutos de la fase final');
  });

  describe('lot from a shop offer', () => {
    const OFFERS: AuctionOfferOption[] = [
      {
        id: 120,
        name: 'Monedas',
        itemType: 'BOOST_COINS',
        coinPrice: 10,
        state: 'ACTIVE',
        configuration: {
          multiplier: 2,
          boostMode: 'PER_EXAM',
          attempts: 3,
          consumptionRule: 'CONSUME_ON_PASS_ONLY',
          applicableChallenges: 'ALL',
          usableInExams: true,
        },
        iconShape: 1,
        iconVariant: 'default',
      },
      {
        id: 121,
        name: 'Escudo viejo',
        itemType: 'SHIELD',
        coinPrice: 1,
        state: 'INACTIVE',
        configuration: {
          charges: 2,
          applicableChallenges: 'THEORETICAL_ONLY',
          usableInExams: true,
        },
        iconShape: 1,
        iconVariant: 'default',
      },
    ];

    function pickOfferSource(): void {
      fixture.componentRef.setInput('offers', OFFERS);
      fixture.detectChanges();
      button('Oferta de la tienda')?.click();
      fixture.detectChanges();
    }

    it('lists the shop offers with their type, price and state when not on sale', () => {
      pickOfferSource();

      expect(text()).toContain('Monedas');
      expect(text()).toContain('Potenciador de monedas · 10 monedas');
      expect(text()).toContain('Escudo · 1 moneda · pausada en la tienda');
      expect(text()).not.toContain('Potenciador de XP');
    });

    it('draws each offer in its shape and its shop colour, not the kit default', () => {
      fixture.componentRef.setInput('offers', [
        { ...OFFERS[0], iconShape: 3, iconVariant: 'emerald' },
      ]);
      fixture.detectChanges();
      button('Oferta de la tienda')?.click();
      fixture.detectChanges();
      fixture.detectChanges();

      const art = fixture.debugElement.query(By.directive(ItemArtComponent))
        .componentInstance as ItemArtComponent;
      expect(art.color()).toBe('emerald');
      expect(art.tier()).toBe(3);
      expect(art.kind()).toBe('coins-boost');
    });

    it('asks for an offer before moving on', () => {
      pickOfferSource();
      next();

      expect(fixture.componentInstance.step()).toBe(0);
      expect(text()).toContain('Elegí la oferta de la tienda que vas a subastar.');
    });

    it('shows the mechanics of the picked offer instead of their fields', () => {
      pickOfferSource();
      const option = Array.from(
        elementOf(fixture).querySelectorAll<HTMLInputElement>('input[type=radio]'),
      ).find(input => input.value === '120');
      option?.click();
      fixture.detectChanges();
      next();

      expect(fixture.componentInstance.value()).toMatchObject({
        source: 'OFFER',
        offerId: 120,
        itemType: 'BOOST_COINS',
      });
      expect(text()).toContain('Mecánica de la oferta');
      expect(text()).toContain('x2 · Por intento: 3 · Solo si aprueba');
      expect(text()).toContain('solo podés cambiar el nombre y la descripción del lote');
      expect(text()).not.toContain('Multiplicador');
    });

    it('keeps the source and the offer of a scheduled auction, saying why', () => {
      fixture.componentRef.setInput('offers', OFFERS);
      fixture.componentRef.setInput('sourceLocked', true);
      fixture.componentInstance.patch({ source: 'OFFER', offerId: 120, itemType: 'BOOST_COINS' });
      fixture.detectChanges();

      expect(button('Plantilla base')).toBeFalsy();
      expect(text()).toContain(
        'Origen del ítem: Oferta de la tienda. No se puede cambiar en una subasta programada.',
      );
      const radios = Array.from(
        elementOf(fixture).querySelectorAll<HTMLInputElement>('input[type=radio]'),
      );
      // The kit keeps a disabled card focusable and marks it with aria-disabled.
      expect(radios.find(input => input.value === '121')?.getAttribute('aria-disabled')).toBe(
        'true',
      );
      expect(radios.find(input => input.value === '120')?.hasAttribute('aria-disabled')).toBe(
        false,
      );

      radios.find(input => input.value === '121')?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value().offerId).toBe(120);
    });

    it('clears the picked offer when the professor goes back to a template', () => {
      pickOfferSource();
      fixture.componentInstance.patch({ source: 'OFFER', offerId: 120, itemType: 'BOOST_COINS' });
      fixture.detectChanges();
      button('Plantilla base')?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.value()).toMatchObject({
        source: 'TEMPLATE',
        offerId: null,
        itemType: '',
      });
      expect(text()).toContain('Potenciador de XP');
    });
  });
});
