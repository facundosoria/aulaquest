import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  GoalContributorSummary,
  GoalMyContribution,
} from '../../data-access/course-goals-student.models';
import { GoalContributorsComponent } from './goal-contributors.component';

const NONE: GoalMyContribution = {
  confirmedAmount: 0,
  pendingAmount: 0,
  status: null,
} as GoalMyContribution;

const contributor = (
  displayName: string | null,
  amount: number,
  isMe = false,
): GoalContributorSummary => ({
  displayName,
  amount,
  isMe,
  contributedAt: `2026-11-10T10:0${amount % 10}:00`,
});

describe('GoalContributorsComponent', () => {
  let fixture: ComponentFixture<GoalContributorsComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalContributorsComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(GoalContributorsComponent);
    fixture.componentRef.setInput('count', 2);
    fixture.componentRef.setInput('mine', NONE);
  });

  const rows = (): HTMLElement[] =>
    Array.from((fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('.row'));

  it('lists every classmate with name and amount, oldest first (DEC-048)', () => {
    fixture.componentRef.setInput('contributors', [
      contributor('Ana Pérez', 100),
      contributor('Bruno Díaz', 51),
    ]);
    fixture.detectChanges();

    expect(rows().map(r => r.querySelector('.name')?.textContent?.trim())).toEqual([
      'Ana Pérez',
      'Bruno Díaz',
    ]);
    expect(rows()[0].querySelector('.amount')?.textContent).toContain('100');
    expect(rows()[1].querySelector('.amount')?.textContent).toContain('51');
    expect(rows().some(r => r.classList.contains('is-me'))).toBe(false);
  });

  it('marks the student own row and names it "Vos"', () => {
    fixture.componentRef.setInput('mine', { ...NONE, confirmedAmount: 30, status: 'HELD' });
    fixture.componentRef.setInput('contributors', [
      contributor('Ana Pérez', 100),
      contributor('Bruno Díaz', 30, true),
    ]);
    fixture.detectChanges();

    const own = rows()[1];
    expect(own.classList.contains('is-me')).toBe(true);
    expect(own.querySelector('.name')?.textContent).toContain('Vos');
    expect(own.querySelector('.name')?.textContent).toContain('Tu aporte');
    expect(own.querySelector('.name')?.textContent).not.toContain('Bruno');
  });

  it('names a classmate Cursos did not name', () => {
    fixture.componentRef.setInput('contributors', [contributor(null, 100)]);
    fixture.detectChanges();

    expect(rows()[0].querySelector('.name')?.textContent?.trim()).toBe('Alumno sin nombre');
  });

  it('names a classmate Cursos sent as whitespace only', () => {
    fixture.componentRef.setInput('contributors', [contributor('   ', 100)]);
    fixture.detectChanges();

    expect(rows()[0].querySelector('.name')?.textContent?.trim()).toBe('Alumno sin nombre');
  });

  it('hides the avatar from assistive technology so the name is not read twice', () => {
    fixture.componentRef.setInput('contributors', [contributor('Ana Pérez', 100)]);
    fixture.detectChanges();

    const avatar = rows()[0].querySelector('generic-avatar');
    expect(avatar?.getAttribute('aria-hidden')).toBe('true');
  });

  it('adds the student contribution in flight after the confirmed ones', () => {
    fixture.componentRef.setInput('mine', { ...NONE, pendingAmount: 40, status: 'HOLD_REQUESTED' });
    fixture.componentRef.setInput('contributors', [contributor('Ana Pérez', 100)]);
    fixture.detectChanges();

    expect(rows()).toHaveLength(2);
    expect(rows()[1].classList.contains('is-me')).toBe(true);
    expect(rows()[1].textContent).toContain('Tu aporte en proceso');
    expect(rows()[1].querySelector('.amount')?.textContent).toContain('40');
  });

  it('shows the student contribution in flight even if nobody else contributed yet', () => {
    fixture.componentRef.setInput('count', 1);
    fixture.componentRef.setInput('mine', { ...NONE, pendingAmount: 50, status: 'HOLD_REQUESTED' });
    fixture.componentRef.setInput('contributors', []);
    fixture.detectChanges();

    expect(rows()).toHaveLength(1);
    expect(rows()[0].classList.contains('is-me')).toBe(true);
    expect(rows()[0].textContent).toContain('Tu aporte en proceso');
    expect(rows()[0].querySelector('.amount')?.textContent).toContain('50');
  });

  it('shows only the student own contribution while the list is not available', () => {
    fixture.componentRef.setInput('mine', { ...NONE, confirmedAmount: 30, status: 'HELD' });
    fixture.componentRef.setInput('contributors', null);
    fixture.detectChanges();

    expect(rows()).toHaveLength(1);
    expect(rows()[0].classList.contains('is-me')).toBe(true);
  });

  it('draws no list when nobody contributed yet', () => {
    fixture.componentRef.setInput('count', 0);
    fixture.componentRef.setInput('contributors', []);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.list')).toBeNull();
  });
});
