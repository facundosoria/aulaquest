import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { ParchmentPadComponent } from './parchment-pad.component';

describe('ParchmentPadComponent', () => {
  let fixture: ComponentFixture<ParchmentPadComponent>;
  let host: HTMLElement;
  let confirmed: string[];
  let closed: number;

  const render = (inputs: { value?: string | null; locked?: boolean } = {}): void => {
    fixture = TestBed.createComponent(ParchmentPadComponent);
    if (inputs.value !== undefined) fixture.componentRef.setInput('value', inputs.value);
    if (inputs.locked !== undefined) fixture.componentRef.setInput('locked', inputs.locked);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
    confirmed = [];
    closed = 0;
    fixture.componentInstance.confirm.subscribe(text => confirmed.push(text));
    fixture.componentInstance.dismissed.subscribe(() => closed++);
  };

  const field = (): HTMLTextAreaElement => host.querySelector<HTMLTextAreaElement>('textarea')!;

  const seal = (): HTMLButtonElement => host.querySelector<HTMLButtonElement>('button.seal')!;

  /** Writes the text as the student does: the field gets it and fires its input event. */
  const write = (text: string): void => {
    field().value = text;
    field().dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const pressKey = (key: string, options: KeyboardEventInit = {}): void => {
    field().dispatchEvent(
      new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...options }),
    );
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ParchmentPadComponent],
      providers: [provideSpanishI18n()],
    });
  });

  it('confirms the written text with Ctrl+Enter', () => {
    render();

    write('Una clase abstracta no se instancia.');
    pressKey('Enter', { ctrlKey: true });

    expect(confirmed).toEqual(['Una clase abstracta no se instancia.']);
  });

  it('confirms the written text with the seal', () => {
    render();

    write('Sirve para definir un contrato común.');
    seal().click();
    fixture.detectChanges();

    expect(confirmed).toEqual(['Sirve para definir un contrato común.']);
  });

  it('keeps a plain Enter as a new line, not as a confirmation', () => {
    render();

    write('primera línea');
    pressKey('Enter');

    expect(confirmed).toEqual([]);
  });

  it('does not confirm a blank parchment, from the keys or the seal', () => {
    render();

    pressKey('Enter', { ctrlKey: true });
    write('   ');
    pressKey('Enter', { ctrlKey: true });
    seal().click();

    expect(confirmed).toEqual([]);
    expect(host.querySelector('.saved')!.textContent).toContain('Escribí algo antes de sellar');
  });

  it('leaves on Escape without confirming', () => {
    render();

    write('a medio escribir');
    pressKey('Escape');

    expect(closed).toBe(1);
    expect(confirmed).toEqual([]);
  });

  it('writes the saved answer when the pad opens on it', () => {
    render({ value: 'respuesta guardada' });

    expect(field().value).toBe('respuesta guardada');
  });

  it('writes in the ink of the skin, light on the chrome datapad', () => {
    render();
    fixture.componentRef.setInput('skin', 'chrome');
    fixture.detectChanges();

    const stage = host.querySelector<HTMLElement>('.stage')!;
    expect(stage.style.getPropertyValue('--ink')).toBe('#d6f9ff');
  });

  it('shows the sheet read-only and takes no writing while locked', () => {
    render({ value: 'fijo', locked: true });

    expect(field().readOnly).toBe(true);
    expect(field().value).toBe('fijo');

    write('nuevo texto');
    expect(field().value).toBe('fijo');
  });

  it('does not confirm while locked, from the keys or the seal', () => {
    render({ value: 'fijo', locked: true });

    pressKey('Enter', { ctrlKey: true });
    seal().click();

    expect(confirmed).toEqual([]);
    expect(seal().disabled).toBe(true);
  });

  it('still leaves a locked parchment with Escape', () => {
    render({ value: 'fijo', locked: true });

    pressKey('Escape');

    expect(closed).toBe(1);
  });

  it('names the icon-only seal with a translated aria-label (AGENTS rule 13)', () => {
    render();
    expect(seal().getAttribute('aria-label')).toBeTruthy();
  });
});
