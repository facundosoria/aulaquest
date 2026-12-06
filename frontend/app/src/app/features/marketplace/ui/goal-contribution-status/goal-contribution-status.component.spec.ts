import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ContributionState } from '../../data-access/goal-contribution-submission.service';
import { GoalContributionStatusComponent } from './goal-contribution-status.component';

describe('GoalContributionStatusComponent', () => {
  let fixture: ComponentFixture<GoalContributionStatusComponent>;
  let retry: Mock<() => void>;
  let refresh: Mock<() => void>;
  let dismiss: Mock<() => void>;

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const buttons = (): HTMLButtonElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('generic-button button'));
  const buttonNamed = (label: string): HTMLButtonElement | undefined =>
    buttons().find(button => button.textContent?.trim() === label);
  const show = (state: Partial<ContributionState>): void => {
    fixture.componentRef.setInput('state', {
      goalId: 10,
      requestedAmount: 100,
      phase: 'tracking',
      ...state,
    });
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalContributionStatusComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(GoalContributionStatusComponent);
    retry = vi.fn<() => void>();
    refresh = vi.fn<() => void>();
    dismiss = vi.fn<() => void>();
    fixture.componentInstance.retry.subscribe(retry);
    fixture.componentInstance.refresh.subscribe(refresh);
    fixture.componentInstance.dismiss.subscribe(dismiss);
  });

  it('shows the real amount while the contribution is in progress (BDD 2)', () => {
    show({ phase: 'tracking', effectiveAmount: 60 });
    expect(text()).toContain('Aporte en proceso');
    expect(text()).toContain('Estamos reservando tus 60 monedas');
    expect(text()).toContain('Pediste 100 monedas, pero solo podías aportar 60');
    expect(buttons()).toHaveLength(0);
  });

  it('does not mention an adjustment when the amount was kept', () => {
    show({ phase: 'tracking', effectiveAmount: 100 });
    expect(text()).not.toContain('Pediste');
  });

  it('announces the confirmation and lets the student close it', () => {
    show({ phase: 'confirmed', effectiveAmount: 60 });
    expect(text()).toContain('¡Aporte confirmado!');
    expect(text()).toContain('Aportaste 60 monedas a la meta.');
    buttons()[0].click();
    expect(dismiss).toHaveBeenCalledOnce();
  });

  it('explains a rejection by Accounting, e.g. not enough balance', () => {
    show({ phase: 'rejected', effectiveAmount: 60 });
    expect(text()).toContain('No pudimos reservar tus monedas');
    expect(text()).toContain('Revisá que tengas saldo suficiente');
  });

  it('offers to refresh a slow contribution without contributing again', () => {
    show({ phase: 'slow', effectiveAmount: 60 });
    expect(text()).toContain('No hace falta que vuelvas a aportar');
    buttonNamed('Actualizar')?.click();
    expect(refresh).toHaveBeenCalledOnce();
  });

  it('puts the ghost close before the action in the slow and the failed states', () => {
    show({ phase: 'slow', effectiveAmount: 60 });
    expect(buttons().map(b => b.textContent?.trim())).toEqual(['Cerrar', 'Actualizar']);
    expect(buttons()[0].classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons()[1].classList.contains('tpi-btn-secondary')).toBe(true);

    show({ phase: 'failed', message: 'No sabemos si tu aporte llegó.', retryable: true });
    expect(buttons().map(b => b.textContent?.trim())).toEqual(['Cerrar', 'Reintentar']);
  });

  it('offers to retry only a failure that may have reached the backend', () => {
    show({ phase: 'failed', message: 'No sabemos si tu aporte llegó.', retryable: true });
    expect(text()).toContain('No pudimos hacer el aporte');
    expect(text()).toContain('No sabemos si tu aporte llegó.');
    buttonNamed('Reintentar')?.click();
    expect(retry).toHaveBeenCalledOnce();

    show({ phase: 'failed', message: 'La meta ya no recibe aportes.', retryable: false });
    expect(buttons().map(b => b.textContent?.trim())).toEqual(['Cerrar']);
  });

  it('lives in a polite live region', () => {
    show({ phase: 'sending' });
    const live = (fixture.nativeElement as HTMLElement).querySelector(
      '[aria-live], [role="status"]',
    );
    expect(live).not.toBeNull();
  });
});
