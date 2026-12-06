import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { QuizAddPanelComponent } from './quiz-add-panel.component';

describe('QuizAddPanelComponent', () => {
  let fixture: ComponentFixture<QuizAddPanelComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [QuizAddPanelComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(QuizAddPanelComponent);
    fixture.detectChanges();
  });

  const set = (name: string, value: unknown): void => {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => document.body.textContent ?? '';
  const button = (label: string): HTMLButtonElement | undefined =>
    [...document.body.querySelectorAll<HTMLButtonElement>('button')].find(candidate =>
      candidate.textContent?.trim().startsWith(label),
    );

  it('starts with nothing picked and «Añadir al desafío (0)» disabled (Figma 2.11g)', () => {
    set('tab', 'bank');
    expect(text()).toContain('Elegidas (0)');
    expect(text()).toContain('Ninguna todavía');
    expect(button('Añadir al desafío (0)')?.disabled).toBe(true);
  });

  it('counts the question being written and enables «Añadir al desafío» with it, on any tab', () => {
    set('tab', 'write');
    set('written', 1);
    expect(button('Añadir al desafío (1)')?.disabled).toBe(false);

    set('picked', [{ key: 'bank-10', statement: '¿Qué es un JOIN?', origin: 'bank' }]);
    expect(button('Añadir al desafío (2)')?.disabled).toBe(false);

    set('adding', true);
    expect(button('Añadir al desafío (2)')?.disabled).toBe(true);
  });

  it('keeps «Añadir al desafío» off while the question being written has steps ahead', () => {
    set('written', 1);
    set('confirmBlocked', true);
    expect(button('Añadir al desafío (1)')?.disabled).toBe(true);

    set('confirmBlocked', false);
    expect(button('Añadir al desafío (1)')?.disabled).toBe(false);
  });

  it('says why «Añadir al desafío» waits, beside it and tied to it, on any tab', () => {
    const hint = (): HTMLElement | null => root().querySelector('.add-foot-hint');
    set('written', 1);
    expect(hint()).toBeNull();
    expect(button('Añadir al desafío (1)')?.getAttribute('aria-describedby')).toBeNull();

    set('tab', 'bank');
    set('confirmBlocked', true);
    expect(hint()?.textContent).toContain('Recorré todos los pasos de la pregunta de «Escribir»');
    expect(button('Añadir al desafío (1)')?.getAttribute('aria-describedby')).toBe(hint()?.id);
  });

  it('is a subscreen in place, not a drawer, with the way back at the top left', () => {
    expect(root().querySelector('generic-drawer')).toBeNull();
    const back = root().querySelector<HTMLButtonElement>('.add-back')!;
    expect(back.textContent).toContain('Volver a preguntas');
    expect(back.querySelector('generic-icon')).not.toBeNull();
    expect(root().querySelector('.add-head')!.firstElementChild).toBe(back);
  });

  it('moves the focus to the way back on opening, and gives it back to the trigger on closing', async () => {
    const trigger = document.createElement('button');
    document.body.append(trigger);
    trigger.focus();
    fixture.destroy();
    fixture = TestBed.createComponent(QuizAddPanelComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(root().querySelector('.add-back'));

    fixture.destroy();
    await Promise.resolve();
    expect(document.activeElement).toBe(trigger);
    trigger.remove();
  });

  it('asks to close with the way back and with «Cancelar»', () => {
    const closed = vi.fn();
    fixture.componentInstance.closed.subscribe(closed);
    root().querySelector<HTMLButtonElement>('.add-back')!.click();
    button('Cancelar')?.click();
    expect(closed).toHaveBeenCalledTimes(2);
  });

  it('offers the IA tab only when the course allows it', () => {
    expect(button('IA')).toBeUndefined();
    set('aiAvailable', true);
    expect(button('IA')).toBeDefined();
  });

  it('shows «Elegidas» only on the bank tab', () => {
    set('aiAvailable', true);
    const picked = (): HTMLElement | null => root().querySelector('generic-disclosure.picked');

    set('tab', 'write');
    expect(picked()).toBeNull();
    set('tab', 'ai');
    expect(picked()).toBeNull();
    set('tab', 'bank');
    expect(picked()).not.toBeNull();
  });

  it('keeps counting what was picked while «Elegidas» is out of sight', () => {
    set('picked', [{ key: 'draft-1', statement: '¿Qué es un JOIN?', origin: 'write' }]);
    set('tab', 'write');
    expect(button('Añadir al desafío (1)')?.disabled).toBe(false);
  });

  it('lists the picked questions with their origin and removes one with its ✕ (Figma 2.11e)', () => {
    const removed = vi.fn();
    fixture.componentInstance.remove.subscribe(removed);
    set('tab', 'bank');
    set('picked', [
      { key: 'draft-1', statement: '¿Qué es un JOIN?', origin: 'write' },
      { key: 'bank-10', statement: 'Una clave foránea puede ser nula.', origin: 'bank' },
    ]);

    expect(text()).toContain('Elegidas (2)');
    expect(button('Añadir al desafío (2)')?.disabled).toBe(false);
    document.body
      .querySelector<HTMLButtonElement>('[aria-label="Quitar «¿Qué es un JOIN?» de las elegidas"]')
      ?.click();
    expect(removed).toHaveBeenCalledWith('draft-1');
  });
});
