import { ComponentRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketBenefit } from '../../data-access/market-benefit';
import { itemIconKinds } from '../../../../testing/dom.testing';
import { MarketBenefitComponent } from './market-benefit.component';

describe('MarketBenefitComponent', () => {
  let fixture: ComponentFixture<MarketBenefitComponent>;
  let ref: ComponentRef<MarketBenefitComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [MarketBenefitComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(MarketBenefitComponent);
    ref = fixture.componentRef;
  });

  it('renders nothing when benefit is null or undefined', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit')).toBeNull();
  });

  it('renders an item benefit with art, name, summary and description in card layout', () => {
    const itemBenefit: MarketBenefit = {
      type: 'ITEM',
      name: 'Escudo Guardián',
      description: 'Protege contra fallos en teóricos',
      itemType: 'SHIELD',
      itemKind: 'shield',
      itemIcon: { shape: 1, variant: 'default' },
      summary: 'Cargas: 2 · Solo teóricos',
      lines: [
        { label: 'Protecciones', value: '2 protecciones' },
        { label: 'Dónde sirve', value: 'Sirve solo en cuestionarios teóricos' },
      ],
    };

    ref.setInput('benefit', itemBenefit);
    ref.setInput('layout', 'card');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit.is-card')).toBeTruthy();
    expect(host.querySelector('.name')?.textContent).toBe('Escudo Guardián');
    expect(host.querySelector('.summary')?.textContent).toBe('Cargas: 2 · Solo teóricos');
    expect(host.querySelector('.description')?.textContent).toBe(
      'Protege contra fallos en teóricos',
    );
    expect(host.querySelector('app-item-art')).toBeTruthy();
    // In card layout, detailed dl config-list is not rendered
    expect(host.querySelector('.config-list')).toBeNull();
  });

  it('renders detailed config lines in detail layout', () => {
    const itemBenefit: MarketBenefit = {
      type: 'ITEM',
      name: 'Potenciador de XP',
      description: 'Multiplica la experiencia',
      itemType: 'BOOST_XP',
      itemKind: 'xp-boost',
      itemIcon: { shape: 1, variant: 'default' },
      summary: 'x2 · Por tiempo: 60 min',
      lines: [
        { label: 'Efecto', value: 'Multiplica por 2 la XP que ganás' },
        { label: 'Cuándo aplica', value: 'Durante 60 minutos desde que lo equipás' },
      ],
    };

    ref.setInput('benefit', itemBenefit);
    ref.setInput('layout', 'detail');
    ref.setInput('use3d', true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit.is-detail')).toBeTruthy();
    expect(host.querySelector('app-item-icon-3d')).toBeTruthy();
    const configItems = host.querySelectorAll('.config-item');
    expect(configItems).toHaveLength(2);
    expect(configItems[0].querySelector('.config-label')?.textContent).toBe('Efecto');
    expect(configItems[0].querySelector('.config-value')?.textContent).toBe(
      'Multiplica por 2 la XP que ganás',
    );
  });

  it('renders one line in inline layout: name and summary, no art and no description', () => {
    ref.setInput('benefit', {
      type: 'ITEM',
      name: 'Escudo Base',
      description: 'Protege contra fallos',
      itemType: 'SHIELD',
      itemKind: 'shield',
      itemIcon: { shape: 1, variant: 'default' },
      summary: 'Cargas: 1 · Todos los desafíos',
      lines: [],
    } satisfies MarketBenefit);
    ref.setInput('layout', 'inline');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit.is-inline')).toBeTruthy();
    expect(host.querySelector('.art')).toBeNull();
    expect(host.querySelector('.description')).toBeNull();
    expect(host.querySelector('.name')?.textContent).toBe('Escudo Base');
    expect(host.querySelector('.info')?.getAttribute('title')).toBe(
      'Escudo Base · Cargas: 1 · Todos los desafíos',
    );
  });

  it('renders an external benefit with gold badge,trophy icon, title and description', () => {
    const externalBenefit: MarketBenefit = {
      type: 'EXTERNAL',
      title: 'Punto adicional en el trabajo práctico',
      description: 'Suma 1 punto a la nota final de la entrega',
      badgeLabel: 'Beneficio externo',
      icon: 'trophy',
    };

    ref.setInput('benefit', externalBenefit);
    ref.setInput('layout', 'row');
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit.is-row')).toBeTruthy();
    expect(host.querySelector('.badge-row generic-badge')?.textContent).toContain(
      'Beneficio externo',
    );
    expect(host.querySelector('.name')?.textContent).toBe('Punto adicional en el trabajo práctico');
    expect(host.querySelector('.description')?.textContent).toBe(
      'Suma 1 punto a la nota final de la entrega',
    );
    expect(itemIconKinds(fixture)).toEqual(['trophy']);
  });

  it('draws the picked icon of an external benefit instead of the trophy', () => {
    ref.setInput('benefit', {
      type: 'EXTERNAL',
      title: 'Pizza',
      badgeLabel: 'Beneficio externo',
      icon: 'fire',
    } satisfies MarketBenefit);
    ref.setInput('layout', 'row');
    fixture.detectChanges();

    expect(itemIconKinds(fixture, '.art')).toEqual(['fire']);
  });

  it('hides item art when showArt is false in card layout', () => {
    ref.setInput('benefit', {
      type: 'ITEM',
      name: 'Escudo Guardián',
      description: 'Protege contra fallos en teóricos',
      itemType: 'SHIELD',
      itemKind: 'shield',
      itemIcon: { shape: 1, variant: 'default' },
      summary: 'Cargas: 2 · Solo teóricos',
      lines: [],
    } satisfies MarketBenefit);
    ref.setInput('layout', 'card');
    ref.setInput('showArt', false);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit.is-card')).toBeTruthy();
    expect(host.querySelector('.art')).toBeNull();
    expect(host.querySelector('app-item-art')).toBeNull();
    expect(host.querySelector('.name')?.textContent).toBe('Escudo Guardián');
    expect(host.querySelector('.description')?.textContent).toBe(
      'Protege contra fallos en teóricos',
    );
  });

  it('hides trophy art when showArt is false for external benefit', () => {
    ref.setInput('benefit', {
      type: 'EXTERNAL',
      title: 'Punto adicional',
      description: 'Suma 1 punto',
      badgeLabel: 'Beneficio externo',
      icon: 'trophy',
    } satisfies MarketBenefit);
    ref.setInput('layout', 'card');
    ref.setInput('showArt', false);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.benefit.is-card')).toBeTruthy();
    expect(host.querySelector('.art')).toBeNull();
    expect(itemIconKinds(fixture)).toEqual([]);
    expect(host.querySelector('.name')?.textContent).toBe('Punto adicional');
    expect(host.querySelector('.description')?.textContent).toBe('Suma 1 punto');
  });
});
