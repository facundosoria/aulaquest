import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it, vi, beforeEach } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { HudOptionCarouselComponent } from './hud-option-carousel.component';

describe('HudOptionCarouselComponent', () => {
  let fixture: ComponentFixture<HudOptionCarouselComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HudOptionCarouselComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(HudOptionCarouselComponent);
    fixture.componentRef.setInput('options', [
      { value: 'Knight', key: 'Knight' },
      { value: 'Mage', key: 'Mage' },
    ]);
    fixture.componentRef.setInput('selectedValue', 'Mage');
  });

  it('renders one card per option with pressed state', () => {
    fixture.detectChanges();

    const cards = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-item-card'),
    ] as HTMLButtonElement[];
    expect(cards.length).toBe(2);
    expect(cards[0].getAttribute('aria-pressed')).toBe('false');
    expect(cards[1].getAttribute('aria-pressed')).toBe('true');
    expect((fixture.nativeElement as HTMLElement).querySelector('.hud-item-icon')).toBeNull();
  });

  it('emits optionSelected on card click', () => {
    fixture.detectChanges();

    const selectedSpy = vi.fn();
    fixture.componentInstance.optionSelected.subscribe(selectedSpy);

    const cards = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-item-card'),
    ] as HTMLButtonElement[];
    cards[0].click();
    expect(selectedSpy).toHaveBeenCalledWith('Knight');
  });

  it('labels both scroll arrows for assistive tech', () => {
    fixture.detectChanges();

    const arrows = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-carousel-arrow'),
    ] as HTMLButtonElement[];
    expect(arrows.length).toBe(2);
    for (const arrow of arrows) expect(arrow.getAttribute('aria-label')).toBeTruthy();
  });
});
