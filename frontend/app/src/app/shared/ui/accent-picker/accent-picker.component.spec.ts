import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { ACCENT_PRESETS, DEFAULT_ACCENT, moderateAccent } from '../../../core/accent/accent-color';
import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { AccentPickerComponent } from './accent-picker.component';

describe('AccentPickerComponent', () => {
  let fixture: ComponentFixture<AccentPickerComponent>;
  let previews: string[];
  let saves: string[];
  let resets: number;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const query = <T extends HTMLElement>(selector: string): T => {
    const el = host().querySelector<T>(selector);
    if (!el) throw new Error(`Missing ${selector}`);
    return el;
  };
  const hexInput = (): HTMLInputElement =>
    query<HTMLInputElement>('generic-color-field input[type="text"]');
  const buttons = (): NodeListOf<HTMLButtonElement> =>
    host().querySelectorAll<HTMLButtonElement>('generic-button button');
  const resetButton = (): HTMLButtonElement => buttons()[0];
  const saveButton = (): HTMLButtonElement => buttons()[1];

  function type(value: string): void {
    const input = hexInput();
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AccentPickerComponent],
      providers: [provideFakeI18n({})],
    });
    fixture = TestBed.createComponent(AccentPickerComponent);
    previews = [];
    saves = [];
    resets = 0;
    fixture.componentInstance.previewColor.subscribe(hex => previews.push(hex));
    fixture.componentInstance.saveColor.subscribe(hex => saves.push(hex));
    fixture.componentInstance.resetColor.subscribe(() => resets++);
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('starts on the default accent and marks its preset as pressed', () => {
    expect(hexInput().value).toBe(DEFAULT_ACCENT.toUpperCase());
    const pressed = host().querySelectorAll('.palette[aria-pressed="true"]');
    expect(pressed.length).toBe(1);
  });

  it('hides the save button when the parent adopts every previewed colour', () => {
    fixture.componentRef.setInput('showSave', false);
    fixture.detectChanges();

    expect(buttons().length).toBe(1);
  });

  it('keeps a half-typed shorthand when the parent echoes the previewed colour back', () => {
    type('abc');
    fixture.componentRef.setInput('value', previews[previews.length - 1]);
    fixture.detectChanges();

    expect(hexInput().value).toBe('#ABC');
  });

  it('follows the saved value', () => {
    fixture.componentRef.setInput('value', '#10b981');
    fixture.detectChanges();
    expect(hexInput().value).toBe('#10B981');
    expect(previews).toEqual([]);
  });

  it('previews a preset when it is clicked', () => {
    const palettes = host().querySelectorAll<HTMLButtonElement>('.palette');
    expect(palettes.length).toBe(ACCENT_PRESETS.length);
    palettes[2].click();
    fixture.detectChanges();
    expect(previews).toEqual([moderateAccent(ACCENT_PRESETS[2].hex)]);
    expect(palettes[2].getAttribute('aria-pressed')).toBe('true');
  });

  it('previews a valid HEX and ignores non-hex characters', () => {
    type('#ef4444zz');
    expect(hexInput().value).toBe('#EF4444');
    expect(previews).toEqual([moderateAccent('#ef4444')]);
  });

  it('flags an incomplete HEX as invalid and does not save it', () => {
    type('12');
    expect(previews).toEqual([]);
    expect(query('generic-color-field .tpi-err').textContent).toContain(
      'profile.appearance.hexInvalid',
    );
    expect(hexInput().getAttribute('aria-invalid')).toBe('true');
    expect(saveButton().disabled).toBe(true);
    saveButton().click();
    expect(saves).toEqual([]);
  });

  it('previews the colour chosen with the system picker', () => {
    const swatch = query<HTMLInputElement>('generic-color-field input[type="color"]');
    swatch.value = '#10b981';
    swatch.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(previews).toEqual([moderateAccent('#10b981')]);
    expect(hexInput().value).toBe('#10B981');
  });

  it('moves the colour with the arrow keys of the spectrum', () => {
    const spectrum = query('.spectrum');
    spectrum.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    spectrum.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab' }));
    fixture.detectChanges();
    expect(previews.length).toBe(1);
    expect(previews[0]).not.toBe(DEFAULT_ACCENT);
  });

  it('emits the current colour on save and signals reset', () => {
    type('f59e0b');
    saveButton().click();
    expect(saves).toEqual([moderateAccent('#f59e0b')]);

    resetButton().click();
    expect(resets).toBe(1);
  });
});
