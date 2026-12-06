import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GoalStudentView } from '../../data-access/course-goals-student.models';
import { GoalContributionConfirmComponent } from './goal-contribution-confirm.component';

const goal: GoalStudentView = {
  goalId: 7,
  title: 'Escudo para el parcial',
  status: 'OPEN',
  benefitType: 'ITEM',
  contributionMode: 'FREE',
  onFailure: 'REFUND',
  targetAmount: 1000,
  confirmedAmount: 400,
  progressPercent: 40,
  contributorsCount: 3,
  closesAt: '2026-11-20T12:00:00',
  remainingSeconds: 7200,
  myContribution: { confirmedAmount: 0, pendingAmount: 0, status: null, remainingAllowance: 200 },
};

describe('GoalContributionConfirmComponent', () => {
  let fixture: ComponentFixture<GoalContributionConfirmComponent>;
  let confirmed: Mock<(value: number) => void>;
  let cancelled: Mock<() => void>;

  const dialog = (): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('[role="alertdialog"]');
  const buttons = (): HTMLButtonElement[] =>
    Array.from(dialog()?.querySelectorAll<HTMLButtonElement>('generic-button button') ?? []);

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalContributionConfirmComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalContributionConfirmComponent);
    confirmed = vi.fn<(value: number) => void>();
    cancelled = vi.fn<() => void>();
    fixture.componentInstance.confirmed.subscribe(confirmed);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    fixture.componentRef.setInput('goal', goal);
    fixture.componentRef.setInput('amount', 120);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  it('is an alert dialog named after the action', () => {
    expect(dialog()).not.toBeNull();
    expect(dialog()?.getAttribute('aria-modal')).toBe('true');
    expect(dialog()?.textContent).toContain('Confirmar aporte');
  });

  it('states the amount, that it may cost less and that it cannot be withdrawn', () => {
    const text = dialog()?.textContent ?? '';
    expect(text).toContain(
      'Vas a aportar 120 monedas. Podés terminar pagando menos si otro alumno completa la meta antes.',
    );
    expect(text).toContain('Los aportes no se pueden retirar.');
    expect(text).not.toContain('perdés estas monedas');
  });

  it('warns about the loss with the closing date on a forfeit goal (BDD 1)', () => {
    fixture.componentRef.setInput('goal', { ...goal, onFailure: 'FORFEIT' });
    fixture.detectChanges();
    const text = dialog()?.textContent ?? '';
    expect(text).toContain('Si la meta no se completa antes del');
    expect(text).toContain('2026');
    expect(text).toContain('perdés estas monedas.');
  });

  it('emits the amount only when the student confirms', () => {
    const [cancel, accept] = buttons();
    expect(accept.textContent).toContain('Aportar 120 monedas');
    accept.click();
    fixture.detectChanges();
    expect(confirmed).toHaveBeenCalledExactlyOnceWith(120);
    expect(cancel).toBeDefined();
    expect(dialog()).toBeNull();
  });

  it('cancels without confirming', () => {
    buttons()[0].click();
    fixture.detectChanges();
    expect(cancelled).toHaveBeenCalledOnce();
    expect(confirmed).not.toHaveBeenCalled();
    expect(fixture.componentInstance.open()).toBe(false);
  });

  describe('accessibility (Taiga #9570)', () => {
    const press = (target: Element, key: string, shiftKey = false): KeyboardEvent => {
      const event = new KeyboardEvent('keydown', {
        key,
        shiftKey,
        bubbles: true,
        cancelable: true,
      });
      target.dispatchEvent(event);
      fixture.detectChanges();
      return event;
    };

    it('names and describes the dialog for screen readers', () => {
      const labelledBy = dialog()?.getAttribute('aria-labelledby') ?? '';
      const describedBy = dialog()?.getAttribute('aria-describedby') ?? '';
      expect(document.getElementById(labelledBy)?.textContent).toContain('Confirmar aporte');
      expect(document.getElementById(describedBy)?.textContent).toContain(
        'Los aportes no se pueden retirar.',
      );
    });

    it('moves the focus into the dialog, on the confirm button of a refund goal', async () => {
      await fixture.whenStable();
      expect(dialog()?.contains(document.activeElement)).toBe(true);
      expect(document.activeElement?.textContent).toContain('Aportar 120 monedas');
    });

    it('starts on the safe Cancel button of a forfeit goal', async () => {
      fixture.componentRef.setInput('open', false);
      fixture.detectChanges();
      fixture.componentRef.setInput('goal', { ...goal, onFailure: 'FORFEIT' });
      fixture.componentRef.setInput('open', true);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement?.textContent).toContain('Cancelar');
    });

    it('traps Tab and Shift+Tab inside the dialog', async () => {
      await fixture.whenStable();
      const [cancel, accept] = buttons();

      accept.focus();
      expect(press(accept, 'Tab').defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(cancel);

      expect(press(cancel, 'Tab', true).defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(accept);
    });

    it('cancels with Escape without confirming', () => {
      press(document.body, 'Escape');
      expect(cancelled).toHaveBeenCalledOnce();
      expect(confirmed).not.toHaveBeenCalled();
      expect(dialog()).toBeNull();
    });

    it('confirms only once on a double click', () => {
      const accept = buttons()[1];
      accept.click();
      accept.click();
      fixture.detectChanges();
      expect(confirmed).toHaveBeenCalledOnce();
    });

    it('gives the focus back to the button that opened it', async () => {
      fixture.componentRef.setInput('open', false);
      fixture.detectChanges();
      await fixture.whenStable();

      const opener = document.createElement('button');
      opener.textContent = 'Aportar';
      document.body.appendChild(opener);
      opener.focus();

      fixture.componentRef.setInput('open', true);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).not.toBe(opener);

      press(document.body, 'Escape');
      await fixture.whenStable();
      expect(document.activeElement).toBe(opener);
      opener.remove();
    });
  });
});
