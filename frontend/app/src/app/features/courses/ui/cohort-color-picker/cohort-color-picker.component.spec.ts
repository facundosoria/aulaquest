import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ACCENT_PRESETS } from '../../../../core/accent/accent-color';
import { CohortColorPickerComponent } from './cohort-color-picker.component';

describe('CohortColorPickerComponent', () => {
  let fixture: ComponentFixture<CohortColorPickerComponent>;
  let component: CohortColorPickerComponent;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const hexInput = (): HTMLInputElement =>
    host().querySelector<HTMLInputElement>('.hex-input-label input')!;
  const paletteButtons = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('.palette-btn'));

  function render(color = '', disabled = false): void {
    fixture.componentRef.setInput('color', color);
    fixture.componentRef.setInput('disabled', disabled);
    fixture.detectChanges();
  }

  function typeHex(value: string): void {
    const input = hexInput();
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CohortColorPickerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CohortColorPickerComponent);
    component = fixture.componentInstance;
  });

  it('offers every recommended palette', () => {
    render();

    expect(paletteButtons()).toHaveLength(ACCENT_PRESETS.length);
  });

  it('hides the preview when showPreview is false', () => {
    fixture.componentRef.setInput('showPreview', false);
    render();

    expect(host().querySelector('app-cohort-color-preview')).toBeNull();
  });

  it('starts with no color and no palette pressed', () => {
    render();

    expect(component.color()).toBe('');
    expect(paletteButtons().every(button => button.getAttribute('aria-pressed') === 'false')).toBe(
      true,
    );
  });

  it('marks the palette of the current color as pressed', () => {
    render(ACCENT_PRESETS[2].hex);

    expect(paletteButtons()[2].getAttribute('aria-pressed')).toBe('true');
    expect(paletteButtons()[0].getAttribute('aria-pressed')).toBe('false');
  });

  it('picks a palette', () => {
    render();

    paletteButtons()[3].click();
    fixture.detectChanges();

    expect(component.color()).toBe(ACCENT_PRESETS[3].hex);
    expect(hexInput().value).toBe(ACCENT_PRESETS[3].hex.slice(1).toUpperCase());
  });

  it('takes a valid hex typed by hand, with or without the short form', () => {
    render();

    typeHex('ff0000');
    expect(component.color()).toBe('#ff0000');

    typeHex('0f0');
    expect(component.color()).toBe('#00ff00');
  });

  it('keeps only hex digits of what is typed', () => {
    render();

    typeHex('#zz12ab34');

    expect(hexInput().value).toBe('12AB34');
    expect(component.color()).toBe('#12ab34');
  });

  it('flags an incomplete hex without changing the color', () => {
    render('#0284c7');

    typeHex('12ab');

    expect(component.color()).toBe('#0284c7');
    expect(host().querySelector('.hex-error')).not.toBeNull();
    expect(hexInput().getAttribute('aria-invalid')).toBe('true');
  });

  it('clears the color', () => {
    render('#ef4444');
    const clear = Array.from(host().querySelectorAll<HTMLElement>('generic-button')).at(-1);

    clear?.querySelector('button')?.click();
    fixture.detectChanges();

    expect(component.color()).toBe('');
  });

  it('changes nothing while disabled', () => {
    render('#0284c7', true);

    paletteButtons()[1].click();
    typeHex('ff0000');

    expect(component.color()).toBe('#0284c7');
    expect(host().querySelector('.picker-container')?.classList).toContain('is-disabled');
  });

  it('moves the saturation and brightness with the arrow keys', () => {
    render('#0284c7');
    const spectrum = host().querySelector<HTMLElement>('.spectrum')!;
    const before = spectrum.getAttribute('aria-valuenow');

    const event = new KeyboardEvent('keydown', { key: 'ArrowLeft', cancelable: true });
    spectrum.dispatchEvent(event);
    fixture.detectChanges();

    expect(event.defaultPrevented).toBe(true);
    expect(Number(spectrum.getAttribute('aria-valuenow'))).toBeLessThan(Number(before));
    expect(component.color()).not.toBe('#0284c7');
  });

  it('ignores keys that do not move the color', () => {
    render('#0284c7');
    const spectrum = host().querySelector<HTMLElement>('.spectrum')!;

    const event = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });
    spectrum.dispatchEvent(event);

    expect(event.defaultPrevented).toBe(false);
    expect(component.color()).toBe('#0284c7');
  });

  it('changes the hue from the slider', () => {
    render('#ff0000');
    const slider = host().querySelector<HTMLInputElement>('.hue-slider')!;

    slider.value = '120';
    slider.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(component.color()).toBe('#00ff00');
    expect(slider.getAttribute('aria-valuetext')).toBe('120°');
  });
});
