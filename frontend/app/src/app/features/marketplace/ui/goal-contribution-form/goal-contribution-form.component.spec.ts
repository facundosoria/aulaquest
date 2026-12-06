import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Mock, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GoalMyContribution, GoalStudentView } from '../../data-access/course-goals-student.models';
import { GoalContributionFormComponent } from './goal-contribution-form.component';

const freeGoal: GoalStudentView = {
  goalId: 7,
  title: 'Escudo para el parcial',
  status: 'OPEN',
  benefitType: 'ITEM',
  contributionMode: 'FREE',
  minContribution: 20,
  maxPerStudent: 200,
  fixedAmount: null,
  onFailure: 'REFUND',
  targetAmount: 1000,
  confirmedAmount: 400,
  progressPercent: 40,
  contributorsCount: 3,
  closesAt: '2026-11-20T12:00:00',
  remainingSeconds: 7200,
  myContribution: { confirmedAmount: 0, pendingAmount: 0, status: null, remainingAllowance: 200 },
};

describe('GoalContributionFormComponent', () => {
  let fixture: ComponentFixture<GoalContributionFormComponent>;
  let requested: Mock<(value: number) => void>;

  const native = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const field = (): HTMLInputElement | null => native().querySelector('input');
  const submitButton = (): HTMLButtonElement | null =>
    native().querySelector('generic-button[type="submit"] button');

  const setGoal = (
    patch: Partial<GoalStudentView>,
    mine: Partial<GoalMyContribution> = {},
  ): void => {
    fixture.componentRef.setInput('goal', {
      ...freeGoal,
      ...patch,
      myContribution: { ...freeGoal.myContribution, ...mine },
    });
    fixture.detectChanges();
  };

  const type = (value: string): void => {
    const input = field();
    if (!input) throw new Error('no amount field');
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };

  const submit = (): void => {
    submitButton()?.click();
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalContributionFormComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalContributionFormComponent);
    requested = vi.fn<(value: number) => void>();
    fixture.componentInstance.contributeRequested.subscribe(requested);
    fixture.componentRef.setInput('goal', freeGoal);
    fixture.detectChanges();
  });

  it('shows a labelled numeric field with the cap and the first-contribution minimum', () => {
    expect(field()?.type).toBe('number');
    expect(field()?.getAttribute('inputmode')).toBe('numeric');
    expect(field()?.getAttribute('max')).toBe('200');
    expect(native().textContent).toContain('Monedas a aportar');
    expect(native().textContent).toContain('Podés aportar entre 20 y 200 monedas.');
  });

  it('clamps what the student types to the cap and says so (D6)', () => {
    type('500');
    expect(field()?.value).toBe('200');
    expect(native().textContent).toContain('Lo ajustamos a 200 monedas');
    expect(submitButton()?.textContent).toContain('Aportar 200 monedas');
  });

  it('caps by what the goal is missing', () => {
    setGoal({ confirmedAmount: 950 }, { remainingAllowance: 50 });
    type('80');
    expect(field()?.value).toBe('50');
  });

  it('asks to contribute the clamped amount, without sending anything itself', () => {
    type('120');
    submit();
    expect(requested).toHaveBeenCalledExactlyOnceWith(120);
  });

  it('requires an amount and focuses the field', () => {
    fixture.componentInstance.raw.set('');
    fixture.detectChanges();
    submit();
    expect(requested).not.toHaveBeenCalled();
    expect(native().textContent).toContain('Escribí cuántas monedas querés aportar.');
    expect(document.activeElement).toBe(field());
    expect(field()?.getAttribute('aria-invalid')).toBe('true');
  });

  it('enforces the minimum on a first contribution', () => {
    type('10');
    submit();
    expect(requested).not.toHaveBeenCalled();
    expect(native().textContent).toContain('al menos 20 monedas');
  });

  it('exempts the last contribution from the minimum (D14)', () => {
    setGoal({ confirmedAmount: 990 }, { remainingAllowance: 10 });
    expect(native().textContent).toContain('Podés aportar hasta 10 monedas.');
    type('10');
    submit();
    expect(requested).toHaveBeenCalledWith(10);
  });

  it('shows the quota in fixed mode, without a field', () => {
    setGoal(
      { contributionMode: 'FIXED', fixedAmount: 50, minContribution: null, maxPerStudent: null },
      { remainingAllowance: 50 },
    );
    expect(field()).toBeNull();
    expect(native().textContent).toContain('Cuota fija por aporte');
    expect(native().textContent).toContain('50');
    submit();
    expect(requested).toHaveBeenCalledWith(50);
  });

  it('says the student pays only what is missing of the quota (D8)', () => {
    setGoal(
      { contributionMode: 'FIXED', fixedAmount: 50, confirmedAmount: 970 },
      { remainingAllowance: 30 },
    );
    expect(native().textContent).toContain('Lo que falta de la cuota');
    expect(native().textContent).toContain('30');
  });

  it('replaces the action with the reason when the quota was paid', () => {
    setGoal(
      { contributionMode: 'FIXED', fixedAmount: 50 },
      { confirmedAmount: 50, status: 'HELD', remainingAllowance: 0 },
    );
    expect(submitButton()).toBeNull();
    expect(native().textContent).toContain('Ya pagaste tu cuota.');
  });

  it('blocks a new contribution while one is in flight (D15)', () => {
    setGoal({}, { pendingAmount: 20, status: 'HOLD_REQUESTED', remainingAllowance: 180 });
    expect(submitButton()).toBeNull();
    expect(native().textContent).toContain('Tenés un aporte en proceso.');
  });

  it('disables the action while busy (no double contribution)', () => {
    type('50');
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    expect(submitButton()?.disabled).toBe(true);
    expect(submitButton()?.textContent).toContain('Aportando...');
    fixture.componentInstance.onSubmit(new Event('submit'));
    expect(requested).not.toHaveBeenCalled();
  });

  it('starts empty again for another goal', () => {
    type('50');
    setGoal({ goalId: 8 });
    expect(fixture.componentInstance.raw()).toBe('100');
  });

  it('keeps what the student typed when the same goal reloads as a new object', () => {
    type('50');
    setGoal({ confirmedAmount: 450, contributorsCount: 4 });
    expect(fixture.componentInstance.raw()).toBe('50');
    expect(field()?.value).toBe('50');
  });

  it('keeps the error shown after a submit when the same goal reloads', () => {
    type('5');
    submit();
    const shownError = native().querySelector('.tpi-err')?.textContent;
    expect(shownError).toBeTruthy();

    setGoal({ confirmedAmount: 450 });

    expect(native().querySelector('.tpi-err')?.textContent).toBe(shownError);
  });

  it('keeps the adjustment notice when the same goal reloads with the same limits', () => {
    type('500');
    setGoal({ contributorsCount: 4 });
    expect(native().textContent).toContain('Lo ajustamos a 200 monedas');
  });

  describe('available balance (Task-11814)', () => {
    const setAvailable = (available: number | null | undefined): void => {
      fixture.componentRef.setInput('available', available);
      fixture.detectChanges();
    };
    const fixedQuota = {
      contributionMode: 'FIXED',
      fixedAmount: 50,
      minContribution: null,
    } as const;

    it('shows the balance as the cap when it is lower than the goal rule', () => {
      setGoal({ maxPerStudent: 150 }, { remainingAllowance: 150 });
      setAvailable(94);
      expect(field()?.getAttribute('max')).toBe('94');
      expect(native().textContent).toContain('Podés aportar entre 20 y 94 monedas.');
      expect(native().textContent).not.toContain('150 monedas');
    });

    it('lowers what the student types to the balance and says so', () => {
      setGoal({ maxPerStudent: 150 }, { remainingAllowance: 150 });
      setAvailable(94);
      type('200');
      expect(field()?.value).toBe('94');
      expect(native().textContent).toContain('Lo ajustamos a 94 monedas');
      expect(submitButton()?.textContent).toContain('Aportar 94 monedas');
    });

    it('clears the adjustment notice when the balance changes', () => {
      setAvailable(94);
      type('200');
      expect(native().textContent).toContain('Lo ajustamos a 94 monedas');
      setAvailable(60);
      expect(native().textContent).not.toContain('Lo ajustamos');
    });

    it('behaves as before while the balance is unknown', () => {
      for (const unknown of [undefined, null]) {
        setAvailable(unknown);
        expect(field()?.getAttribute('max')).toBe('200');
        expect(native().textContent).toContain('Podés aportar entre 20 y 200 monedas.');
      }
    });

    it('replaces the field with the blocking message when there are no coins', () => {
      setAvailable(0);
      expect(field()).toBeNull();
      expect(submitButton()).toBeNull();
      expect(native().textContent).toContain(
        'No tenés monedas suficientes para aportar a esta meta. Tenés 0 disponibles.',
      );
    });

    it('blocks when the balance does not reach the first-contribution minimum', () => {
      setAvailable(15);
      expect(field()).toBeNull();
      expect(native().textContent).toContain('Tenés 15 disponibles.');
    });

    it('blocks a fixed quota the balance cannot cover, with no button', () => {
      setGoal(fixedQuota, { remainingAllowance: 50 });
      setAvailable(30);
      expect(submitButton()).toBeNull();
      expect(native().textContent).not.toContain('Tu aporte es de');
      expect(native().textContent).toContain('Tenés 30 disponibles.');
    });

    it('keeps the button when the balance covers the fixed quota', () => {
      setGoal(fixedQuota, { remainingAllowance: 50 });
      setAvailable(50);
      expect(submitButton()).not.toBeNull();
      submit();
      expect(requested).toHaveBeenCalledWith(50);
    });
  });

  describe('clamp (Taiga #9570)', () => {
    it('clamps to what the goal is missing when there is no per-student cap', () => {
      setGoal({ maxPerStudent: null, confirmedAmount: 700 }, { remainingAllowance: 300 });
      expect(native().textContent).toContain('Podés aportar entre 20 y 300 monedas.');
      type('1000');
      expect(field()?.value).toBe('300');
      submit();
      expect(requested).toHaveBeenCalledWith(300);
    });

    it('keeps an amount below the cap untouched', () => {
      setGoal({ maxPerStudent: null }, { remainingAllowance: 600 });
      type('250');
      expect(field()?.value).toBe('250');
      expect(native().textContent).not.toContain('Lo ajustamos');
    });

    it('clamps to the remaining per-student cap after a previous contribution', () => {
      setGoal({}, { confirmedAmount: 150, status: 'HELD', remainingAllowance: 50 });
      expect(native().textContent).toContain('Podés aportar hasta 50 monedas.');
      type('80');
      expect(field()?.value).toBe('50');
    });

    it('links the error to the field for screen readers', () => {
      fixture.componentInstance.raw.set('');
      fixture.detectChanges();
      submit();
      const input = field();
      const describedBy = input?.getAttribute('aria-describedby') ?? '';
      expect(describedBy).not.toBe('');
      const texts = describedBy.split(' ').map(id => document.getElementById(id)?.textContent);
      expect(texts.join(' ')).toContain('Escribí cuántas monedas querés aportar.');
    });
  });
});
