import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericCodeBlock, GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ExternalAiPanelComponent } from './external-ai-panel.component';

describe('ExternalAiPanelComponent', () => {
  let fixture: ComponentFixture<ExternalAiPanelComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const button = (label: string): GenericButton | undefined =>
    fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.includes(label))
      ?.componentInstance as GenericButton | undefined;
  const show = (inputs: Record<string, unknown>): void => {
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ExternalAiPanelComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ExternalAiPanelComponent);
    fixture.detectChanges();
  });

  it('waits for the text to copy and cannot validate meanwhile', () => {
    expect(fixture.debugElement.query(By.directive(GenericCodeBlock))).toBeNull();
    show({ pasted: '{}' });
    expect(button('Validar')?.disabled()).toBe(true);
  });

  it('keeps long copy text in the wrapping code block', () => {
    show({ copyText: 'x'.repeat(500) });
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.copy pre')?.textContent,
    ).toContain('x'.repeat(500));
  });

  it('shows the text with a copy button and counts what was pasted', () => {
    show({ copyText: 'Instrucciones\n\nPlantilla JSON:\n{}', pasted: 'x'.repeat(1234) });
    const block = fixture.debugElement.query(By.directive(GenericCodeBlock))
      .componentInstance as GenericCodeBlock;
    expect(block.code()).toContain('Plantilla JSON:');
    expect(block.showCopyButton()).toBe(true);
    expect(text()).toContain('1.234 de 100.000 caracteres');
    expect(button('Validar')?.disabled()).toBe(false);
  });

  it('reports what was pasted and the validate click', () => {
    const pasted = vi.fn();
    const validate = vi.fn();
    fixture.componentInstance.pastedChange.subscribe(pasted);
    fixture.componentInstance.validate.subscribe(validate);
    show({ copyText: 'Texto', pasted: '{}' });
    (
      fixture.debugElement.query(By.directive(GenericTextarea)).componentInstance as GenericTextarea
    ).value.set('{"a":1}');
    const validar = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.includes('Validar'))!;
    (validar.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(pasted).toHaveBeenCalledWith('{"a":1}');
    expect(validate).toHaveBeenCalledTimes(1);
  });

  it('lists up to 8 problems and how many more', () => {
    const problems = Array.from({ length: 10 }, (_, n) => `Caso ${n + 1}: falta el puntaje`);
    show({ copyText: 'Texto', check: { valid: false, problems } });
    expect(text()).toContain('Encontramos 10 problemas en la respuesta');
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.problems li')).toHaveLength(8);
    expect(text()).toContain('y 2 más');
  });

  it('offers to review once the answer is valid', () => {
    const review = vi.fn();
    fixture.componentInstance.review.subscribe(review);
    show({ copyText: 'Texto', check: { valid: true } });
    expect(text()).toContain('La respuesta es válida.');
    expect(button('Validar')).toBeUndefined();
    const revisar = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.includes('Revisar'))!;
    (revisar.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(review).toHaveBeenCalledTimes(1);
  });

  it('offers to retry when the text could not be prepared', () => {
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);
    show({ loadError: 'No tenés permiso para hacer esto en este curso.' });
    expect(text()).toContain('No se pudo preparar el texto');
    const again = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item => (item.nativeElement as HTMLElement).textContent?.includes('Reintentar'))!;
    (again.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(retry).toHaveBeenCalledTimes(1);
  });
});
