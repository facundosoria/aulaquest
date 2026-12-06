import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';

import { MechanicSound } from '../../../../../../core/services/mechanic-sound';
import { CalculatorPadComponent } from './calculator-pad.component';

describe('CalculatorPadComponent', () => {
  let fixture: ComponentFixture<CalculatorPadComponent>;
  let pad: CalculatorPadComponent;
  let host: HTMLElement;
  let confirmed: number[];
  let closed: number;
  let sound: Record<string, ReturnType<typeof vi.fn>>;

  const render = (inputs: { value?: string | null; locked?: boolean } = {}): void => {
    fixture = TestBed.createComponent(CalculatorPadComponent);
    if (inputs.value !== undefined) fixture.componentRef.setInput('value', inputs.value);
    if (inputs.locked !== undefined) fixture.componentRef.setInput('locked', inputs.locked);
    fixture.detectChanges();
    pad = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    confirmed = [];
    closed = 0;
    pad.confirm.subscribe(n => confirmed.push(n));
    pad.dismissed.subscribe(() => closed++);
  };

  const field = (): HTMLInputElement => host.querySelector<HTMLInputElement>('input')!;

  const press = (key: string): void => {
    field().dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    fixture.detectChanges();
  };

  const type = (keys: string): void => {
    for (const key of keys) press(key);
  };

  beforeEach(() => {
    sound = {
      unlock: vi.fn(),
      beep: vi.fn(),
      doubleBeep: vi.fn(),
      clac: vi.fn(),
      softClac: vi.fn(),
      bell: vi.fn(),
      carriageReturn: vi.fn(),
      backspace: vi.fn(),
      setEnabled: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [CalculatorPadComponent],
      providers: [{ provide: MechanicSound, useValue: sound }, provideFakeI18n()],
    });
  });

  it('takes the focus when it opens, so the student types without a click (H3)', () => {
    fixture = TestBed.createComponent(CalculatorPadComponent);
    document.body.appendChild(fixture.nativeElement as HTMLElement);
    fixture.detectChanges();

    expect(document.activeElement).toBe(
      (fixture.nativeElement as HTMLElement).querySelector('input'),
    );
    (fixture.nativeElement as HTMLElement).remove();
  });

  it('sends the number from the "Entregar" button of the machine, as Enter does', () => {
    render();
    type('42');

    pad.send();

    expect(confirmed).toEqual([42]);
  });

  it('$1', () => {
    render();

    type('12.5');
    press('Enter');

    expect(confirmed).toEqual([12.5]);
    expect(sound['doubleBeep']).toHaveBeenCalled();
  });

  it('removes the last character with backspace', () => {
    render();

    type('12');
    press('Backspace');
    press('Enter');

    expect(confirmed).toEqual([1]);
  });

  it('accepts a single decimal point', () => {
    render();

    type('1..5');
    press('Enter');

    expect(confirmed).toEqual([1.5]);
  });

  it('puts the minus sign at the start of the number', () => {
    render();

    type('5-');
    press('Enter');

    expect(confirmed).toEqual([-5]);
  });

  it('holds at most ten characters and ignores the rest', () => {
    render();

    type('12345678901234');
    press('Enter');

    expect(confirmed).toEqual([1234567890]);
  });

  it('confirms a clicked key sequence the same way', () => {
    render();

    const button = (label: string): HTMLButtonElement =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('.ckey')).find(
        b => b.textContent?.trim() === label,
      )!;
    button('7').click();
    button('=').click();

    expect(confirmed).toEqual([7]);
  });

  it('shows the saved value when it reopens and confirms it unchanged', () => {
    render({ value: '42' });

    expect(field().value).toBe('42');
    press('Enter');
    expect(confirmed).toEqual([42]);
  });

  it('emits nothing and takes no input while locked', () => {
    render({ value: '3.5', locked: true });

    type('9');
    press('Backspace');
    press('Enter');

    expect(confirmed).toEqual([]);
    expect(field().value).toBe('3.5');
    expect(field().readOnly).toBe(true);
  });

  it('closes on Escape when the display is empty', () => {
    render();

    press('Escape');

    expect(closed).toBe(1);
  });

  it('clears on Escape while there is a number, and stays open', () => {
    render();

    type('8');
    press('Escape');

    expect(closed).toBe(0);
    expect(field().value).toBe('0');
  });

  it('closes from the "Volver" button', () => {
    render();

    host.querySelector<HTMLButtonElement>('.back-btn')!.click();

    expect(closed).toBe(1);
  });

  it('names the icon-only keys with a translated aria-label (AGENTS rule 13)', () => {
    render();
    const icons = Array.from(host.querySelectorAll<HTMLButtonElement>('button.ckey')).filter(key =>
      ['−', 'C', '⌫', '='].includes(key.textContent.trim()),
    );

    expect(icons.length).toBe(4);
    for (const icon of icons) expect(icon.getAttribute('aria-label')).toBeTruthy();
  });
});
