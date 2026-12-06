import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it, vi, beforeEach } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { HudTrayHeadComponent } from './hud-tray-head.component';

describe('HudTrayHeadComponent', () => {
  let fixture: ComponentFixture<HudTrayHeadComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HudTrayHeadComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(HudTrayHeadComponent);
    fixture.componentRef.setInput('subtabs', [
      { key: 'headStyle', labelKey: 'Head' },
      { key: 'hairStyle', labelKey: 'Hair' },
    ]);
    fixture.componentRef.setInput('current', 'headStyle');
    fixture.componentRef.setInput('groupLabel', 'Head options');
  });

  it('makes the first custom color reachable from a named preset', () => {
    fixture.componentRef.setInput('palette', {
      prop: 'hairColor',
      current: 'brown',
      swatches: [{ hex: '#654321', val: 'brown', key: 'Brown' }],
    });
    fixture.detectChanges();
    const picker = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type=color]',
    );
    expect(picker).not.toBeNull();
    expect(picker?.value).toBe('#654321');
    const picked = vi.fn();
    fixture.componentInstance.colorPicked.subscribe(picked);
    picker!.value = '#a12bc3';
    picker!.dispatchEvent(new Event('input'));
    expect(picked).toHaveBeenCalledWith({ prop: 'hairColor', val: '#a12bc3' });
  });

  it('keeps texture variants explicit instead of offering unsupported custom colors', () => {
    fixture.componentRef.setInput('palette', {
      prop: 'guitarColor',
      current: 'A',
      customColor: false,
      swatches: [{ hex: '#ec4899', val: 'A', key: 'Variant A' }],
    });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('input[type=color]')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.hud-swatch')).toHaveLength(1);
  });

  it('emits arbitrary custom colors through the active palette property', () => {
    fixture.componentRef.setInput('palette', {
      prop: 'shoesColor',
      current: '#ffffff',
      swatches: [],
    });
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('generic-input')).not.toBeNull();
    const picked = vi.fn();
    fixture.componentInstance.colorPicked.subscribe(picked);
    const picker = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type=color]',
    )!;
    picker.value = '#a12bc3';
    picker.dispatchEvent(new Event('input'));
    expect(picked).toHaveBeenCalledWith({ prop: 'shoesColor', val: '#a12bc3' });
  });
  it('renders one chip per subtab with pressed state', () => {
    fixture.detectChanges();

    const chips = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-chip'),
    ] as HTMLButtonElement[];
    expect(chips.length).toBe(2);
    expect(chips[0].getAttribute('aria-pressed')).toBe('true');
  });

  it('emits subtabSelected on chip click', () => {
    fixture.detectChanges();

    const selectedSpy = vi.fn();
    fixture.componentInstance.subtabSelected.subscribe(selectedSpy);

    const chips = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-chip'),
    ] as HTMLButtonElement[];
    chips[1].click();
    expect(selectedSpy).toHaveBeenCalledWith('hairStyle');
  });

  it('renders swatches and emits colorPicked with the palette property', () => {
    fixture.componentRef.setInput('palette', {
      prop: 'hairColor',
      current: '#ffffff',
      swatches: [{ hex: '#ffffff', key: 'White', val: '#ffffff' }],
    });
    fixture.detectChanges();

    const pickedSpy = vi.fn();
    fixture.componentInstance.colorPicked.subscribe(pickedSpy);

    const swatches = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.hud-swatch'),
    ] as HTMLButtonElement[];
    expect(swatches.length).toBe(1);
    swatches[0].click();
    expect(pickedSpy).toHaveBeenCalledWith({ prop: 'hairColor', val: '#ffffff' });
  });
});
