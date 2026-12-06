import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AiGradingStatusComponent } from './ai-grading-status.component';

describe('AiGradingStatusComponent', () => {
  let fixture: ComponentFixture<AiGradingStatusComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const render = (inputs: {
    canRetry?: boolean;
    busy?: boolean;
    state?: 'idle' | 'done' | 'error';
  }): void => {
    fixture.componentRef.setInput('canRetry', inputs.canRetry ?? false);
    fixture.componentRef.setInput('busy', inputs.busy ?? false);
    fixture.componentRef.setInput('state', inputs.state ?? 'idle');
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AiGradingStatusComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AiGradingStatusComponent);
  });

  it('draws nothing without a retry to offer', () => {
    render({});

    expect(host().querySelector('.status')).toBeNull();
  });

  it('asks to retry the AI now only while something is pending', () => {
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
    render({ canRetry: true });

    const button = host().querySelector<HTMLButtonElement>('generic-button button');
    expect(button?.textContent).toContain('Reintentar IA ahora');
    button?.click();
    expect(retries).toBe(1);
  });

  it('confirms the request and tells a failure', () => {
    render({ canRetry: true, state: 'done' });
    expect(host().querySelector('[role="status"]')?.textContent).toContain('Pedido enviado');

    render({ canRetry: true, state: 'error' });
    expect(host().textContent).toContain('No se pudo pedir el reintento de la IA');
  });
});
