import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import {
  GenericColorPreset,
  GenericPalettePicker,
  hexToRgb,
  hsvToHex,
  hsvToRgb,
  rgbToHex,
  rgbToHsv,
} from './palette-picker';

const MOCK_PRESETS: GenericColorPreset[] = [
  { id: 'indigo', hex: '#6366f1', label: 'Índigo institucional' },
  { id: 'emerald', hex: '#10b981', label: 'Esmeralda' },
  { id: 'amber', hex: '#f59e0b', label: 'Ámbar' },
];

describe('GenericPalettePicker', () => {
  let fixture: ComponentFixture<GenericPalettePicker>;
  let component: GenericPalettePicker;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericPalettePicker],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericPalettePicker);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('value', '#6366f1');
    fixture.componentRef.setInput('presets', MOCK_PRESETS);
    fixture.componentRef.setInput('ariaLabel', 'Selector de color de cohorte');
    fixture.detectChanges();
  });

  it('renders presets and marks the active preset as checked', () => {
    const swatches = fixture.nativeElement.querySelectorAll(
      '.tpi-palette-swatch',
    ) as NodeListOf<HTMLButtonElement>;
    expect(swatches.length).toBe(3);
    expect(swatches[0].getAttribute('aria-checked')).toBe('true');
    expect(swatches[1].getAttribute('aria-checked')).toBe('false');

    const checkIcon = swatches[0].querySelector('.tpi-swatch-check');
    expect(checkIcon).toBeTruthy();
  });

  it('selects preset on click and updates value model', () => {
    let emittedValue: string | undefined;
    component.value.subscribe(v => (emittedValue = v));

    const swatches = fixture.nativeElement.querySelectorAll(
      '.tpi-palette-swatch',
    ) as NodeListOf<HTMLButtonElement>;
    swatches[1].click();
    fixture.detectChanges();

    expect(component.value()).toBe('#10b981');
    expect(emittedValue).toBe('#10b981');
    expect(swatches[1].getAttribute('aria-checked')).toBe('true');
  });

  it('updates saturation and brightness on 2D spectrum keyboard navigation', () => {
    const spectrum = fixture.nativeElement.querySelector('.tpi-spectrum-area') as HTMLElement;
    expect(spectrum).toBeTruthy();
    expect(spectrum.getAttribute('role')).toBe('slider');

    // Initial saturation & brightness
    const initialS = component.saturation();
    const initialV = component.valueBrightness();

    // ArrowLeft reduces saturation
    spectrum.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', cancelable: true }));
    fixture.detectChanges();
    expect(component.saturation()).toBe(Math.max(0, initialS - 5));

    // ArrowDown reduces brightness/value
    spectrum.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    expect(component.valueBrightness()).toBe(Math.max(0, initialV - 5));
  });

  it('updates hue and color value when hue slider changes', () => {
    const hueSlider = fixture.nativeElement.querySelector('.tpi-hue-slider') as HTMLInputElement;
    expect(hueSlider).toBeTruthy();

    hueSlider.value = '180';
    hueSlider.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(component.hue()).toBe(180);
    expect(component.value().startsWith('#')).toBe(true);
  });

  it('updates color when typing a valid hex code', () => {
    const hexInput = fixture.nativeElement.querySelector('.tpi-hex-input') as HTMLInputElement;
    expect(hexInput).toBeTruthy();

    hexInput.value = '#ff0055';
    hexInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(component.value()).toBe('#ff0055');
  });

  it('clears color when clear button is clicked', () => {
    fixture.componentRef.setInput('clearable', true);
    fixture.detectChanges();

    component.clear();
    fixture.detectChanges();

    expect(component.value()).toBe('');
  });

  it('disables user interaction when disabled input is true', () => {
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    const swatches = fixture.nativeElement.querySelectorAll(
      '.tpi-palette-swatch',
    ) as NodeListOf<HTMLButtonElement>;
    expect(swatches[0].disabled).toBe(true);

    const hueSlider = fixture.nativeElement.querySelector('.tpi-hue-slider') as HTMLInputElement;
    expect(hueSlider.disabled).toBe(true);

    // Clicking when disabled should not change value
    component.selectPreset(MOCK_PRESETS[1]);
    expect(component.value()).toBe('#6366f1');
  });

  describe('Color Math Utilities', () => {
    it('converts hex to rgb correctly', () => {
      expect(hexToRgb('#ff0000')).toEqual({ r: 255, g: 0, b: 0 });
      expect(hexToRgb('#00ff00')).toEqual({ r: 0, g: 255, b: 0 });
      expect(hexToRgb('#0000ff')).toEqual({ r: 0, g: 0, b: 255 });
      expect(hexToRgb('#fff')).toEqual({ r: 255, g: 255, b: 255 });
      expect(hexToRgb('invalid')).toBeNull();
    });

    it('converts rgb to hex correctly', () => {
      expect(rgbToHex(255, 0, 0)).toBe('#ff0000');
      expect(rgbToHex(0, 0, 0)).toBe('#000000');
      expect(rgbToHex(255, 255, 255)).toBe('#ffffff');
    });

    it('converts rgb to hsv and back to hex accurately', () => {
      const hsvRed = rgbToHsv(255, 0, 0);
      expect(hsvRed).toEqual({ h: 0, s: 100, v: 100 });
      expect(hsvToHex(hsvRed.h, hsvRed.s, hsvRed.v)).toBe('#ff0000');

      const hsvGreen = rgbToHsv(0, 255, 0);
      expect(hsvGreen.h).toBe(120);
      expect(hsvGreen.s).toBe(100);
      expect(hsvGreen.v).toBe(100);

      const rgb = hsvToRgb(120, 100, 100);
      expect(rgb).toEqual({ r: 0, g: 255, b: 0 });
    });
  });

  it('lets the consumer translate the texts', () => {
    fixture.componentRef.setInput('labels', { hue: 'Color tone', hex: 'Hex code' });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('input[type="range"]')?.getAttribute('aria-label')).toBe('Color tone');
    expect(el.querySelector('.tpi-hex-input')?.getAttribute('aria-label')).toBe('Hex code');
  });

  it('keeps the hue the user picked while saturation is low', () => {
    fixture.componentRef.setInput('value', '#808080');
    fixture.detectChanges();
    component.hue.set(200);
    component.saturation.set(2);
    component.valueBrightness.set(60);
    fixture.componentRef.setInput('value', '#989a9b');
    fixture.detectChanges();
    const slider = fixture.nativeElement.querySelector('.tpi-hue-slider') as HTMLInputElement;
    slider.value = '200';
    slider.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(component.hue()).toBe(200);
  });
});
