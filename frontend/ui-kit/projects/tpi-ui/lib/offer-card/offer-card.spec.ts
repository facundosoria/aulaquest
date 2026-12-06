import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericOfferCard } from './offer-card';

describe('GenericOfferCard', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericOfferCard);
    fixture.componentRef.setInput('name', 'Escudo de Prácticos');
    fixture.componentRef.setInput('typeLabel', 'Protección');
    fixture.componentRef.setInput('price', 120);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture;
  }

  it('should render the name, the type badge and the price', () => {
    const el = setup().nativeElement;
    expect(el.querySelector('.tpi-offer-name').textContent).toContain('Escudo de Prácticos');
    expect(el.querySelector('.type').textContent).toContain('Protección');
    expect(el.querySelector('.tpi-offer-price').textContent).toContain('120');
  });

  it('should apply the tone as a class and grey out paused offers', () => {
    const article: HTMLElement = setup({ tone: 'gold', paused: true }).nativeElement.querySelector(
      'article',
    );
    expect(article.classList.contains('tone-gold')).toBe(true);
    expect(article.classList.contains('tpi-is-paused')).toBe(true);
  });

  it.each([
    ['primary', 'tpi-badge-primary'],
    ['secondary', 'tpi-badge-secondary'],
    ['danger', 'tpi-badge-danger'],
    ['success', 'tpi-badge-success'],
  ])('should give the %s type badge the toned soft style', (tone, cls) => {
    const badge: HTMLElement = setup({ tone }).nativeElement.querySelector('.type');
    expect(badge.classList.contains(cls)).toBe(true);
  });

  it('should tag the gold type badge and the card with the gold tone classes', () => {
    const el: HTMLElement = setup({ tone: 'gold' }).nativeElement;
    expect(el.querySelector('.type')?.classList.contains('tpi-badge-gold')).toBe(true);
    expect(el.querySelector('article')?.classList.contains('tone-gold')).toBe(true);
  });

  it('should leave the neutral type badge on the base badge style', () => {
    const badge: HTMLElement = setup({ tone: 'neutral' }).nativeElement.querySelector('.type');
    expect(badge.classList.contains('tpi-badge')).toBe(true);
    expect(badge.classList.contains('tpi-badge-neutral')).toBe(true);
  });

  it('should render the effect and the status only when provided', () => {
    expect(setup().nativeElement.querySelector('.tpi-offer-effect')).toBeNull();
    expect(setup().nativeElement.querySelector('.tpi-offer-state')).toBeNull();
    const full = setup({ effect: 'Evita una pérdida', status: 'Activa' }).nativeElement;
    expect(full.querySelector('.tpi-offer-effect').textContent).toContain('Evita una pérdida');
    expect(full.querySelector('.tpi-offer-state').textContent).toContain('Activa');
  });

  it('should accept facts in string and object form and flag the urgent ones', () => {
    const fixture = setup({ facts: ['10 de 10 disponibles', { text: 'Agotada', urgent: true }] });
    const facts: HTMLElement[] = Array.from(
      fixture.nativeElement.querySelectorAll('.tpi-offer-facts dd'),
    );
    const text = facts.map(f => f.textContent?.trim());
    expect(text).toContain('10 de 10 disponibles');
    expect(text).toContain('Agotada');
    expect(
      facts.find(f => f.textContent?.includes('Agotada'))?.classList.contains('tpi-urgent'),
    ).toBe(true);
    expect(
      facts.find(f => f.textContent?.includes('10 de 10'))?.classList.contains('tpi-urgent'),
    ).toBe(false);
  });

  it('should read a fact and its urgency whatever the form', () => {
    const component = setup().componentInstance;
    expect(component.factText('Suelto')).toBe('Suelto');
    expect(component.factText({ text: 'Objeto' })).toBe('Objeto');
    expect(component.isUrgent('Suelto')).toBe(false);
    expect(component.isUrgent({ text: 'Objeto', urgent: true })).toBe(true);
  });

  it('should allow overriding the screen-reader terms', () => {
    const terms = setup({ priceTerm: 'Price', factTerm: 'Detail' }).nativeElement.querySelectorAll(
      'dt',
    );
    expect(terms[0].textContent).toContain('Price');
    expect(terms[1]).toBeUndefined();
  });

  it('reserves an empty hint without adding accessible text and places details before actions', () => {
    const el: HTMLElement = setup({
      density: 'compact',
      view: 'list',
      facts: ['Available'],
    }).nativeElement;
    expect(el.querySelector('.tpi-offer-hint')).toBeNull();
    expect(el.querySelector('.tpi-offer-compact.tpi-offer-list')).not.toBeNull();
    const bottom = el.querySelector('.tpi-offer-bottom');
    expect(bottom?.firstElementChild?.tagName).toBe('DL');
    expect(bottom?.lastElementChild?.classList).toContain('tpi-offer-cta');
  });

  it('does not render empty groups inside the description list', () => {
    const el: HTMLElement = setup().nativeElement;
    expect(el.querySelector('.tpi-offer-info')).toBeNull();
    for (const group of el.querySelectorAll('dl > div')) {
      expect(group.querySelector('dt')).not.toBeNull();
      expect(group.querySelector('dd')).not.toBeNull();
    }
  });

  it.each([
    ['compact', { density: 'compact' }],
    ['list', { view: 'list' }],
  ])('does not reserve empty rows in %s', (_, inputs) => {
    const fixture = TestBed.createComponent(GenericOfferCard);
    fixture.componentRef.setInput('name', 'Premio');
    fixture.componentRef.setInput('typeLabel', 'Item');
    fixture.componentRef.setInput('price', 10);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.componentRef.setInput('hint', 'Pista');
    fixture.componentRef.setInput('facts', ['Dato']);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(getComputedStyle(el.querySelector('.tpi-offer-facts')!).gridTemplateRows).toBe('none');
    expect(getComputedStyle(el.querySelector('.tpi-offer-hint')!).gridRowStart).toBe('auto');
    expect(getComputedStyle(el.querySelector('.tpi-offer-info')!).gridRowStart).toBe('auto');
  });

  it('keeps the reserved rows in the comfortable card', () => {
    const fixture = TestBed.createComponent(GenericOfferCard);
    fixture.componentRef.setInput('name', 'Premio');
    fixture.componentRef.setInput('typeLabel', 'Item');
    fixture.componentRef.setInput('price', 10);
    fixture.detectChanges();
    const facts = fixture.nativeElement.querySelector('.tpi-offer-facts');
    expect(getComputedStyle(facts).gridTemplateRows).toContain('minmax(1.5em');
  });

  it('enables size containment only for list view and updates it when switching', () => {
    const fixture = setup();
    expect(fixture.nativeElement.classList.contains('tpi-offer-list-container')).toBe(false);
    fixture.componentRef.setInput('view', 'list');
    fixture.detectChanges();
    expect(fixture.nativeElement.classList.contains('tpi-offer-list-container')).toBe(true);
    fixture.componentRef.setInput('view', 'cards');
    fixture.detectChanges();
    expect(fixture.nativeElement.classList.contains('tpi-offer-list-container')).toBe(false);
  });

  it('does not mark a price reduction rounding to zero percent as a deal', () => {
    const el: HTMLElement = setup({ price: 224, discount: { was: 225 } }).nativeElement;
    expect(el.querySelector('del, .tpi-offer-deal, .tpi-badge-danger')).toBeNull();
    expect(el.querySelector('.tpi-offer-price')?.textContent).toContain('224');
  });

  it('renders a deal with semantic old price, percentage and a static deadline', () => {
    const el: HTMLElement = setup({
      price: 180,
      discount: { was: 225, endsLabel: 'Ends in 2 h' },
      hint: 'Missing 10 coins',
    }).nativeElement;
    expect(el.querySelector('del')?.textContent).toContain('225');
    expect(el.querySelector('.tpi-badge-danger')?.textContent).toContain('-20%');
    expect(el.querySelector('.tpi-offer-info')?.textContent).toContain('Ends in 2 h');
    expect(el.querySelector('.tpi-offer-hint')?.textContent).toContain('Missing 10 coins');
    expect(el.querySelector('[aria-live]')).toBeNull();
    expect(el.querySelector('.tpi-offer-deal')).not.toBeNull();
  });

  it.each([0, -10, 120, 100, Number.NaN, Number.POSITIVE_INFINITY])(
    'ignores invalid original prices: %s',
    was => {
      const el: HTMLElement = setup({ discount: { was } }).nativeElement;
      expect(el.querySelector('del')).toBeNull();
      expect(el.querySelector('.tpi-offer-deal')).toBeNull();
    },
  );

  describe('art-less layout, slots and pending values', () => {
    @Component({
      imports: [GenericOfferCard],
      template: `
        <generic-offer-card
          name="Poción"
          typeLabel="Consumible"
          [price]="price()"
          [showArt]="false"
        >
          <span heading class="icon">I</span>
          <button overlay type="button" aria-label="Ver Poción"></button>
          <span coin class="coin-icon">C</span>
          <p notes>Nota del profesor <a href="#x">ver</a></p>
          <button actions type="button">Comprar</button>
        </generic-offer-card>
      `,
    })
    class Host {
      readonly price = signal<number | null>(null);
    }

    it('drops the art column and projects heading, notes and overlay', () => {
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelector('.tpi-offer-art')).toBeNull();
      expect(el.querySelector('article')!.classList.contains('tpi-offer-plain')).toBe(true);
      expect(el.querySelector('.tpi-offer-heading .icon')).not.toBeNull();
      expect(el.querySelector('.tpi-offer-notes')!.textContent).toContain('Nota del profesor');
    });

    it('puts the overlay button first in keyboard order', () => {
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const buttons = fixture.nativeElement.querySelectorAll('button');
      expect(buttons[0].getAttribute('aria-label')).toBe('Ver Poción');
      expect(buttons[1].textContent).toContain('Comprar');
    });

    it('shows the pending label for a missing price and then the price', () => {
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const price = (): HTMLElement => fixture.nativeElement.querySelector('.tpi-offer-price');
      expect(price().textContent).toContain('Pendiente');
      expect(price().querySelector('.tpi-num')).toBeNull();
      expect(price().querySelector('.coin-icon')).toBeNull();

      fixture.componentInstance.price.set(40);
      fixture.detectChanges();
      expect(price().querySelector('.tpi-num')!.textContent).toContain('40');
      expect(price().querySelector('.coin-icon')).not.toBeNull();
    });

    it('lifts links projected in notes above the overlay', () => {
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();
      const link: HTMLElement = fixture.nativeElement.querySelector('.tpi-offer-notes a');
      expect(getComputedStyle(link).zIndex).toBe('1');
    });
  });

  it('lifts interactive content projected in art and coin above the overlay', () => {
    @Component({
      imports: [GenericOfferCard],
      template: `
        <generic-offer-card name="Poción" typeLabel="Consumible" [price]="10">
          <a art class="art-link" href="#art">Arte</a>
          <a coin class="coin-link" href="#coin">Moneda</a>
          <button overlay type="button" aria-label="Ver Poción"></button>
        </generic-offer-card>
      `,
    })
    class ArtHost {}

    const fixture = TestBed.createComponent(ArtHost);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(getComputedStyle(el.querySelector('.art-link')!).zIndex).toBe('1');
    expect(getComputedStyle(el.querySelector('.coin-link')!).zIndex).toBe('1');
    expect(getComputedStyle(el.querySelector('.tpi-offer-overlay button')!).zIndex).toBe('0');
  });

  it.each([['  '], [null], [undefined]])('shows the pending label for the name %j', name => {
    const el: HTMLElement = setup({ name }).nativeElement;
    const heading = el.querySelector('.tpi-offer-name')!;
    expect(heading.textContent!.trim()).toBe('Pendiente');
    expect(heading.classList.contains('tpi-offer-pending')).toBe(true);
  });

  it('keeps the art column by default and shows the pending label for an empty name', () => {
    const el: HTMLElement = setup({ name: '', pendingLabel: 'Sin nombre' }).nativeElement;
    expect(el.querySelector('.tpi-offer-art')).not.toBeNull();
    expect(el.querySelector('.tpi-offer-name')!.textContent!.trim()).toBe('Sin nombre');
  });

  it('does not compute a discount without a price', () => {
    const fixture = setup({ price: null, discount: { was: 100 } });
    expect(fixture.componentInstance.discountPercent()).toBeNull();
  });
});
