import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CapabilityLimitsInput } from '../../data-access/capability-limits.models';
import { LlmCapabilityLimitsModalComponent } from './llm-capability-limits-modal.component';

describe('LlmCapabilityLimitsModalComponent', () => {
  let fixture: ComponentFixture<LlmCapabilityLimitsModalComponent>;
  let saved: CapabilityLimitsInput[];
  let cleared: number;

  function render(mode: 'load' | 'clear', inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      imports: [LlmCapabilityLimitsModalComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LlmCapabilityLimitsModalComponent);
    fixture.componentRef.setInput('mode', mode);
    fixture.componentRef.setInput('modelId', 'deepseek-v4.1-flash');
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    saved = [];
    cleared = 0;
    fixture.componentInstance.saved.subscribe(value => saved.push(value));
    fixture.componentInstance.cleared.subscribe(() => cleared++);
    fixture.detectChanges();
  }

  // Protected state is driven the way the template does it.
  const api = (): {
    setWindow(v: string): void;
    setTokenizer(v: string): void;
    setReason(v: string): void;
    submit(): void;
    fieldError(f: 'contextWindow' | 'tokenizer' | 'reason'): string;
  } => fixture.componentInstance as never;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  afterEach(() => fixture?.destroy());

  it('showsTheHelpWithTheExampleOfTheWindow', () => {
    render('load');
    fixture.detectChanges();

    expect(document.body.textContent).toContain('deepseek-v4.1-flash: 1.000.000');
  });

  it('validatesLiveWithTheBackendRanges', () => {
    render('load');

    api().setWindow('10');
    api().setReason('corto');
    fixture.detectChanges();

    expect(api().fieldError('contextWindow')).toContain('1024');
    expect(api().fieldError('reason')).toContain('10');
    api().setWindow('1000000');
    expect(api().fieldError('contextWindow')).toBe('');
  });

  it('doesNotSaveWhileInvalidAndShowsEveryError', () => {
    render('load');

    api().submit();

    expect(saved).toEqual([]);
    expect(api().fieldError('contextWindow')).not.toBe('');
    expect(api().fieldError('tokenizer')).not.toBe('');
    expect(api().fieldError('reason')).not.toBe('');
  });

  it('savesTheTypedLimitsTrimmed', () => {
    render('load');

    api().setWindow(' 1000000 ');
    api().setTokenizer('utf8-codepoint/4');
    api().setReason('  Documentación oficial del modelo  ');
    api().submit();

    expect(saved).toEqual([
      {
        contextWindowTokens: 1_000_000,
        tokenizerId: 'utf8-codepoint/4',
        reason: 'Documentación oficial del modelo',
      },
    ]);
  });

  it('doesNotSaveTwiceWhileBusy', () => {
    render('load', { busy: true });

    api().setWindow('2000');
    api().setTokenizer('jtokkit:cl100k_base');
    api().setReason('Documentación oficial del modelo');
    api().submit();

    expect(saved).toEqual([]);
  });

  it('showsTheProblemTheHostReports', () => {
    render('load', { error: 'El proveedor ya publica este dato; no hace falta cargarlo.' });

    expect(document.body.textContent).toContain('El proveedor ya publica este dato');
  });

  it('clearAsksForConfirmationAndEmitsOnConfirm', () => {
    render('clear');
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-confirm-modal'),
    ).not.toBeNull();

    expect(document.body.textContent).toContain('Quitar los límites de deepseek-v4.1-flash');
    const danger = Array.from(document.querySelectorAll<HTMLElement>('generic-button button')).find(
      button => button.textContent?.includes('Quitar límites cargados a mano'),
    );
    danger?.click();

    expect(cleared).toBe(1);
    expect(text()).toBeDefined();
  });

  it('keeps the confirmation open and shows the failure while clearing', () => {
    render('clear', { error: 'No se pudieron quitar los límites.' });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('generic-callout')).not.toBeNull();
    expect(document.body.textContent).toContain('No se pudieron quitar los límites.');
    expect(document.body.textContent).toContain('Quitar los límites de deepseek-v4.1-flash');
  });
});
