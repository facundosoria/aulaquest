import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { PromptDialogComponent } from './prompt-dialog.component';

describe('PromptDialogComponent', () => {
  let fixture: ComponentFixture<PromptDialogComponent>;
  const text = (): string => document.body.textContent ?? '';
  const modal = (): GenericModal =>
    fixture.debugElement.query(By.directive(GenericModal)).componentInstance as GenericModal;
  const buttons = (): string[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(item => ((item.nativeElement as HTMLElement).textContent ?? '').trim());

  const show = (inputs: Record<string, unknown>): void => {
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PromptDialogComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(PromptDialogComponent);
    show({ phase: 'edit', prompt: 'Armá una rúbrica', attemptsUsed: 1 });
  });

  it('edits the prompt with Cancel and Send on the right, Send last', () => {
    expect(modal().title()).toBe('Pedido a la IA');
    expect(text()).toContain('Intentos sin información suficiente: 1 de 3.');
    expect(buttons().slice(-2)).toEqual(['Cancelar', 'Enviar']);
    const send = vi.fn();
    fixture.componentInstance.send.subscribe(send);
    const enviar = fixture.debugElement.queryAll(By.directive(GenericButton)).at(-1)!;
    (enviar.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(send).toHaveBeenCalledTimes(1);
  });

  it('keeps one editable text with the whole prompt', () => {
    expect(document.body.querySelectorAll('textarea')).toHaveLength(1);
    const changes: string[] = [];
    fixture.componentInstance.promptChange.subscribe(value => changes.push(value));
    const area = document.body.querySelector('textarea')!;
    area.value = 'Armá otra rúbrica';
    area.dispatchEvent(new Event('input'));
    expect(changes).toEqual(['Armá otra rúbrica']);
  });

  it('warns about other weights on send, with Regenerar and Enviar igual', () => {
    show({ weightsWarning: 'send' });
    expect(document.body.querySelector('[data-testid="prompt-weights-warning"]')).not.toBeNull();
    expect(buttons()).toContain('Regenerar con los pesos actuales');
    expect(buttons().at(-1)).toBe('Enviar igual');
    const anyway = vi.fn();
    const regenerate = vi.fn();
    fixture.componentInstance.sendAnyway.subscribe(anyway);
    fixture.componentInstance.regenerate.subscribe(regenerate);
    const all = fixture.debugElement.queryAll(By.directive(GenericButton));
    const click = (label: string): void =>
      (
        all.find(item => (item.nativeElement as HTMLElement).textContent?.trim() === label)!
          .nativeElement as HTMLElement
      )
        .querySelector('button')!
        .click();
    click('Regenerar con los pesos actuales');
    click('Enviar igual');
    expect(regenerate).toHaveBeenCalledTimes(1);
    expect(anyway).toHaveBeenCalledTimes(1);
  });

  it('asks before replacing a saved prompt made for other weights', () => {
    show({ weightsWarning: 'loaded', preloaded: true });
    expect(text()).toContain('último pedido que guardaste');
    expect(buttons()).toContain('Mantener mi texto');
    expect(buttons().at(-1)).toBe('Enviar');
  });

  it('says when the saved prompt could not be read and the text is a suggestion', () => {
    show({ savedFailed: true });
    expect(text()).toContain('No pudimos leer el prompt guardado');
  });

  it('cannot be closed while the AI works, and says how long it has been', () => {
    show({ phase: 'checking', sentAt: 0, now: 75_000 });
    expect(modal().title()).toBe('Prompt enviado');
    expect(modal().dismissable()).toBe(false);
    expect(text()).toContain('La IA está revisando tu pedido.');
    expect(text()).toContain('Lleva 01:15');
    show({ phase: 'proposing' });
    expect(text()).toContain('La IA está armando la propuesta.');
  });

  it('lists what is missing per criterion and offers to fix the criteria', () => {
    show({
      phase: 'missing',
      attemptsUsed: 2,
      missing: [{ name: 'Claridad', reason: 'No dice qué se observa en el alumno.' }],
    });
    expect(modal().title()).toBe('La IA necesita más datos');
    expect(text()).toContain('Claridad');
    expect(text()).toContain('2 / 3');
    expect(buttons().slice(-2)).toEqual(['Editar el pedido', 'Corregir criterios']);
  });

  it('counts down the block and lets the teacher try again when it is over', () => {
    show({ phase: 'blocked', blockedUntil: 125_000, now: 0 });
    expect(text()).toContain('02:05');
    expect(buttons()).not.toContain('Volver a intentar');
    show({ now: 125_000 });
    expect(text()).toContain('Ya podés volver a intentar.');
    expect(buttons()).toContain('Volver a intentar');
  });

  it('explains a failure in plain words, never as the teacher’s fault for a server error', () => {
    show({ phase: 'failed', failure: 'BUDGET_EXHAUSTED' });
    expect(text()).toContain('El curso no tiene presupuesto de IA disponible.');
    show({ failure: 'UNKNOWN' });
    expect(text()).toContain('No es por tu rúbrica');
  });
});
