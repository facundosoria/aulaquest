import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { MarketAccessComponent } from './market-access.component';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

@Component({
  standalone: true,
  imports: [MarketAccessComponent],
  template: `
    <app-market-access mode="enter-shop" (enterShop)="countEnter()" (openMarket)="countOpen()" />
  `,
})
class WorldEntranceHost {
  entered = 0;
  opened = 0;

  protected countEnter(): void {
    this.entered++;
  }

  protected countOpen(): void {
    this.opened++;
  }
}

@Component({
  standalone: true,
  imports: [MarketAccessComponent],
  template: `
    <app-market-access mode="open-market" (enterShop)="countEnter()" (openMarket)="countOpen()" />
  `,
})
class ShopInteriorHost {
  entered = 0;
  opened = 0;

  protected countEnter(): void {
    this.entered++;
  }

  protected countOpen(): void {
    this.opened++;
  }
}

describe('MarketAccessComponent', () => {
  let fixture: ComponentFixture<WorldEntranceHost | ShopInteriorHost>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [WorldEntranceHost, ShopInteriorHost],
      providers: [provideSpanishI18n()],
    }).compileComponents();
  });

  function banner(): HTMLElement {
    const root = fixture.nativeElement as HTMLElement;
    return root.querySelector<HTMLElement>('app-market-access')!;
  }

  it('at the world entrance the call to action opens the 3D shop interior', () => {
    fixture = TestBed.createComponent(WorldEntranceHost);
    fixture.detectChanges();

    const cta = banner().querySelector<HTMLElement>('.market-access-cta');
    expect(cta).toBeTruthy();
    expect(cta!.textContent).toContain('Entrar a la tienda');

    cta!.click();

    expect(fixture.componentInstance.entered).toBe(1);
    expect(fixture.componentInstance.opened).toBe(0);
  });

  it('inside the shop the call to action asks for the Market screen (T-40.4)', () => {
    fixture = TestBed.createComponent(ShopInteriorHost);
    fixture.detectChanges();

    const cta = banner().querySelector<HTMLElement>('.market-access-cta');
    expect(cta).toBeTruthy();
    // The Market screen is called Tienda in the interface.
    expect(cta!.textContent).toContain('Ir a la tienda');

    cta!.click();

    expect(fixture.componentInstance.opened).toBe(1);
    expect(fixture.componentInstance.entered).toBe(0);
  });

  it('offers no local commerce: no prices and no buy control (T-40.4)', () => {
    fixture = TestBed.createComponent(WorldEntranceHost);
    fixture.detectChanges();

    const text = banner().textContent ?? '';

    expect(text).not.toContain('Comprar');
    expect(text).not.toContain('🪙');
    expect(text).not.toContain('Monedas');
    expect(banner().querySelector('.market-access-hint')?.textContent).toContain('tienda');
  });

  it('tells the student that E is the keyboard shortcut to reach the Market', () => {
    fixture = TestBed.createComponent(WorldEntranceHost);
    fixture.detectChanges();

    expect(banner().querySelector('kbd')?.textContent).toContain('E');
    expect(banner().textContent).toContain('para entrar a la tienda');
  });
});
