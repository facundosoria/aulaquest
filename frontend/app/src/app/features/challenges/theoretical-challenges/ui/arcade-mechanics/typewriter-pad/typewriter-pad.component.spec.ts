import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import { MechanicSound } from '../../../../../../core/services/mechanic-sound';
import { TypewriterPadComponent } from './typewriter-pad.component';

describe('TypewriterPadComponent', () => {
  let fixture: ComponentFixture<TypewriterPadComponent>;
  let pad: TypewriterPadComponent;
  let host: HTMLElement;
  let confirmed: string[];
  let closed: number;
  let sound: Record<string, ReturnType<typeof vi.fn>>;

  const render = (inputs: { value?: string | null; locked?: boolean } = {}): void => {
    fixture = TestBed.createComponent(TypewriterPadComponent);
    if (inputs.value !== undefined) fixture.componentRef.setInput('value', inputs.value);
    if (inputs.locked !== undefined) fixture.componentRef.setInput('locked', inputs.locked);
    fixture.detectChanges();
    pad = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    confirmed = [];
    closed = 0;
    pad.confirm.subscribe(text => confirmed.push(text));
    pad.dismissed.subscribe(() => closed++);
  };

  const field = (): HTMLInputElement => host.querySelector<HTMLInputElement>('input')!;

  const press = (key: string): void => {
    field().dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    fixture.detectChanges();
  };

  const type = (text: string): void => {
    for (const ch of text) press(ch);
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
      imports: [TypewriterPadComponent],
      providers: [{ provide: MechanicSound, useValue: sound }, provideFakeI18n()],
    });
  });

  it('takes the focus when it opens, so the student types without a click (H3)', () => {
    fixture = TestBed.createComponent(TypewriterPadComponent);
    document.body.appendChild(fixture.nativeElement as HTMLElement);
    fixture.detectChanges();

    expect(document.activeElement).toBe(
      (fixture.nativeElement as HTMLElement).querySelector('input'),
    );
    (fixture.nativeElement as HTMLElement).remove();
  });

  it('sends the text from the "Entregar" button of the machine, as Enter does', () => {
    render();
    type('Hola');

    pad.send();

    expect(confirmed).toEqual(['Hola']);
  });

  it('does not send anything from "Entregar" when it is locked', () => {
    render({ value: 'Hola', locked: true });

    pad.send();

    expect(confirmed).toEqual([]);
  });

  it('confirms the typed text with Enter', () => {
    render();

    type('hola');
    press('Enter');

    expect(confirmed).toEqual(['hola']);
    expect(field().value).toBe('hola');
    expect(sound['clac']).toHaveBeenCalledTimes(4);
  });

  it('erases the last character with backspace', () => {
    render();

    type('ab');
    press('Backspace');
    press('Enter');

    expect(confirmed).toEqual(['a']);
    expect(sound['backspace']).toHaveBeenCalledTimes(1);
  });

  it('takes at most sixty characters and no more', () => {
    render();

    type('x'.repeat(61));
    press('Enter');

    expect(confirmed).toEqual(['x'.repeat(60)]);
  });

  it('rings the bell when the line reaches fifty-five characters', () => {
    render();

    type('y'.repeat(54));
    expect(sound['bell']).not.toHaveBeenCalled();
    type('y');

    expect(sound['bell']).toHaveBeenCalledTimes(1);
  });

  it('uses a softer sound for the space', () => {
    render();

    type('a b');

    expect(sound['softClac']).toHaveBeenCalledTimes(1);
    expect(sound['clac']).toHaveBeenCalledTimes(2);
  });

  it('shows the saved text when it reopens and confirms it unchanged', () => {
    render({ value: 'respuesta' });

    expect(host.querySelector('.tw-text')!.textContent).toContain('respuesta');
    press('Enter');
    expect(confirmed).toEqual(['respuesta']);
  });

  it('shows the sheet without taking input while locked', () => {
    render({ value: 'fijo', locked: true });

    type('zz');
    press('Backspace');
    press('Enter');

    expect(confirmed).toEqual([]);
    expect(field().value).toBe('fijo');
    expect(field().readOnly).toBe(true);
  });

  it('closes on Escape when the sheet is empty', () => {
    render();

    press('Escape');

    expect(closed).toBe(1);
  });

  it('does not close on Escape while there is text', () => {
    render();

    type('a');
    press('Escape');

    expect(closed).toBe(0);
  });

  it('closes from the "Volver" button', () => {
    render();

    host.querySelector<HTMLButtonElement>('.back-btn')!.click();

    expect(closed).toBe(1);
  });
});
