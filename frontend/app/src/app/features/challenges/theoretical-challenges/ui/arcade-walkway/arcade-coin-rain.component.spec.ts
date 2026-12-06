import { ComponentFixture, TestBed } from '@angular/core/testing';

import {
  ArcadeCoinRainComponent,
  MAX_RAIN_COINS,
  MIN_RAIN_COINS,
} from './arcade-coin-rain.component';

describe('ArcadeCoinRainComponent', () => {
  let fixture: ComponentFixture<ArcadeCoinRainComponent>;

  const rain = (amount: number): number => {
    fixture = TestBed.createComponent(ArcadeCoinRainComponent);
    fixture.componentRef.setInput('amount', amount);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).querySelectorAll('.coin').length;
  };

  it('rains as many coins as the prize, between the least and the most', () => {
    expect(rain(15)).toBe(15);
    expect(rain(3)).toBe(MIN_RAIN_COINS);
    expect(rain(500)).toBe(MAX_RAIN_COINS);
  });

  it('hides the coins from assistive technology: the sign tells the amount', () => {
    rain(12);

    const coins = (fixture.nativeElement as HTMLElement).querySelectorAll('.coin');
    expect(Array.from(coins).every(coin => coin.getAttribute('aria-hidden') === 'true')).toBe(true);
  });
});
